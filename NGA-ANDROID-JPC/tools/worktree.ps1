# 多 Agent 工作区自助接入（worktree 隔离 + 设备串行）
#
# 任何 Agent 都可以自己跑 join 加入，不需要 main 代为创建：
#   pwsh NGA-ANDROID-JPC/tools/worktree.ps1 join <你的名字>
#
# 常用命令：
#   pwsh tools/worktree.ps1 join     codearts        # 建自己的分支 agent/codearts + 工作区
#   pwsh tools/worktree.ps1 list                     # 看现在有哪些 Agent、各自分支与提交
#   pwsh tools/worktree.ps1 status                   # 各工作区是否有未提交改动
#   pwsh tools/worktree.ps1 sync     codearts        # 跟上基线 android/base（快进）
#   pwsh tools/worktree.ps1 merge    codearts        # 交付：把自己的分支合进 android/base（--no-ff）
#   pwsh tools/worktree.ps1 remove   codearts        # 退场：删工作区与分支（要求干净）
#   pwsh tools/worktree.ps1 device-status            # 模拟器现在谁在用
#   pwsh tools/worktree.ps1 device-acquire qa "验收 9.1"   # 只有 qa 能拿（40 分钟租约）
#   pwsh tools/worktree.ps1 device-release qa        # 释放
#
# 约定：
#   - 主工作区（仓库根）永远是 main 分支，只装文档；源码在 android/base。
#   - 每个 Agent 一个工作区：<repo>/worktrees/NGA-Next-<name>，分支 agent/<name>。
#     放仓库内是为了不跨目录、不触发文件授权；worktrees/ 已在 .gitignore。
#   - 工作区从 android/base 起（含全部源码），不从 main 起（main 里没有源码）。
#   - 分支长驻不删，任务边界靠 commit message 前缀区分。删分支要重建工作区，
#     build/ 增量缓存一起丢，一次冷编译 50 秒起步。
#   - 模拟器只有一台，是独占资源，且**只给测试（qa）用**：开发 Agent 装自己的 APK 会互相
#     打断，让验收结果不可复现。qa 用 adb 前要租约；开发 Agent 一律不许 adb 操作设备。
#   - 多个 Agent 同时编译会抢内存（每个 Gradle daemon 2 GB 堆），建议同时编译不超过 2 个。

param(
  [Parameter(Position = 0)][string]$Cmd = 'list',
  [Parameter(Position = 1)][string]$Target,
  [Parameter(Position = 2)][string]$Note
)

$ErrorActionPreference = 'Stop'

# git 的输出是 UTF-8，而 PS 5.1 捕获原生命令输出时按**本地代码页**（GBK）解码，
# 于是 `git log --oneline` 里的中文提交信息被捕获后再打印就成乱码（Invoke-Git 正是
# 先捕获再输出）。这里把控制台输出编码对齐 UTF-8，只影响本进程。
try { [Console]::OutputEncoding = [Text.Encoding]::UTF8 } catch { }

# ---------- git 调用包装（PS 5.1 下必须）----------
# 为什么需要：PowerShell 5.1 在 $ErrorActionPreference='Stop' 下，把原生命令**写往 stderr 的
# 每一行**都当成终止错误（NativeCommandError）。而 git 恰好爱把正常信息写 stderr：
# `worktree add` 的 "Preparing worktree…"、"HEAD is now at …"，`merge` 的 "Already up to date."，
# `checkout` 的 "Switched to branch …" 全在 stderr——于是脚本会在「成功的那一步」被中断：
# merge 就死在第 223 行的 worktree add 上，android/base 指针根本没动，表面上却像合并失败。
#
# 这里统一把 stdout+stderr 收进返回对象，由调用方按 ExitCode 判断成败，不再受 EA 影响。
function Invoke-Git {
  param(
    [Parameter(Mandatory = $true, Position = 0)][string]$RepoPath,
    [Parameter(Mandatory = $true, Position = 1)][string[]]$GitArgs
  )
  $prev = $ErrorActionPreference
  $ErrorActionPreference = 'Continue'
  try {
    $out = & git -C $RepoPath @GitArgs 2>&1
    $code = $LASTEXITCODE
  } finally {
    $ErrorActionPreference = $prev
  }
  $lines = @($out | ForEach-Object { "$_" })
  return [pscustomobject]@{
    ExitCode = $code
    Lines    = $lines
    Text     = ($lines -join "`n")
  }
}

# 分支是否存在（空输出 = 不存在）
function Test-GitBranch {
  param([string]$RepoPath, [string]$Branch)
  $r = Invoke-Git $RepoPath @('branch', '--list', $Branch)
  return ($r.ExitCode -eq 0 -and $r.Text.Trim() -ne '')
}

# 未提交改动条数
function Get-DirtyCount {
  param([string]$RepoPath)
  $r = Invoke-Git $RepoPath @('status', '--porcelain=v1')
  return @($r.Lines | Where-Object { $_ -ne '' }).Count
}

# 仓库根：一律锚到 git common dir 的父目录，而不是脚本所在位置。
# 在某个 worktree 里跑本脚本时，两种算法差别很大：按脚本位置算会把租约/工作区
# 建到 <worktree>\worktrees 下，和别的 Agent 各租各的模拟器。
function Resolve-RepoRoot {
  param([string]$Start)
  try {
    $common = (Invoke-Git $Start @('rev-parse', '--path-format=absolute', '--git-common-dir')).Text
    if ($common) {
      $root = Split-Path -Parent (Resolve-Path -LiteralPath $common.Trim()).Path
      if (Test-Path -LiteralPath (Join-Path $root 'NGA-ANDROID-JPC')) { return $root }
    }
  } catch { }
  return (Resolve-Path (Join-Path $Start '..\..')).Path
}

$RepoRoot = Resolve-RepoRoot $PSScriptRoot
$WtRoot = Join-Path $RepoRoot 'worktrees'
$DeviceLock = Join-Path $WtRoot '.device.lock'
$OpLock = Join-Path $WtRoot '.git-op.lock'
$LeaseMinutes = 40
# 模拟器只给测试用；其余 Agent 不许碰设备，避免互相打断、验收不可复现
$DeviceAgents = @('qa')

function Ensure-WtRoot {
  if (-not (Test-Path -LiteralPath $WtRoot)) {
    New-Item -ItemType Directory -Force -Path $WtRoot | Out-Null
  }
}

# git 的 index.lock 不支持并发：多个 Agent 同时 join 会撞车，这里先串行化
function Invoke-WithRepoLock {
  param([scriptblock]$Action)
  Ensure-WtRoot
  $fs = $null
  for ($i = 0; $i -lt 60; $i++) {
    try {
      $fs = [IO.File]::Open($OpLock, 'CreateNew', 'Write', 'None')
      break
    } catch {
      # 超过 2 分钟的锁视为崩溃残留
      if (Test-Path -LiteralPath $OpLock) {
        if (((Get-Date) - (Get-Item -LiteralPath $OpLock).LastWriteTime).TotalMinutes -gt 2) {
          Remove-Item -LiteralPath $OpLock -Force -ErrorAction SilentlyContinue
        }
      }
      Start-Sleep -Milliseconds 200
    }
  }
  if (-not $fs) { throw '另一个 Agent 正在建/删工作区，重试 12 秒仍失败，请稍后再试' }
  try { & $Action } finally { $fs.Dispose(); Remove-Item -LiteralPath $OpLock -Force -ErrorAction SilentlyContinue }
}

function Get-Worktrees {
  $raw = (Invoke-Git $RepoRoot @('worktree', 'list', '--porcelain')).Lines
  $list = [Collections.Generic.List[object]]::new()
  $cur = @{}
  foreach ($line in $raw) {
    if ($line -match '^worktree (.+)$') {
      if ($cur.Count) { $list.Add([pscustomobject]$cur) }
      $cur = @{ Path = $Matches[1] }
    }
    elseif ($line -match '^branch (.+)$') { $cur.Branch = $Matches[1] -replace '^refs/heads/', '' }
    elseif ($line -match '^HEAD (.+)$') { $cur.Commit = $Matches[1].Substring(0, 7) }
    elseif ($line -match '^detached') { $cur.Branch = '(detached)' }
  }
  if ($cur.Count) { $list.Add([pscustomobject]$cur) }
  return $list
}

function Get-AgentName([string]$Branch) {
  if ($Branch -match '^agent/(.+)$') { return $Matches[1] }
  return '-'
}

function Cmd-List {
  $rows = foreach ($wt in Get-Worktrees) {
    [pscustomobject]@{
      Agent  = Get-AgentName $wt.Branch
      Branch = $wt.Branch
      Commit = $wt.Commit
      Path   = $wt.Path
    }
  }
  $rows | Format-Table -AutoSize | Out-String -Width 140
  $n = @($rows | Where-Object { $_.Agent -ne '-' }).Count
  Write-Output "开发工作区 $n 个。模拟器只有 1 台，测试请排队（device-acquire）。"
}

function Cmd-Join {
  if (-not $Target) { throw '用法: join <你的名字>（小写字母/数字/下划线，2–20 位）' }
  $agent = $Target
  if ($agent -notmatch '^[a-z0-9][a-z0-9_-]{1,19}$') {
    throw "名字不合法：$agent。只允许小写字母/数字/下划线/连字符，2–20 位（它会变成分支名 agent/$agent）"
  }
  $wtPath = Join-Path $WtRoot "NGA-Next-$agent"
  $branch = "agent/$agent"

  Invoke-WithRepoLock {
    if (Test-Path -LiteralPath $wtPath) {
      throw "工作区已存在：$wtPath（若确认是你的，直接在那里开发；要重建先 remove $agent）"
    }
    if (Test-GitBranch $RepoRoot $branch) {
      $r = Invoke-Git $RepoRoot @('worktree', 'add', $wtPath, $branch)
    } else {
      $base = if (Test-GitBranch $RepoRoot 'android/base') { 'android/base' } else { 'main' }
      $r = Invoke-Git $RepoRoot @('worktree', 'add', '-b', $branch, $wtPath, $base)
    }
    if ($r.ExitCode -ne 0) { throw "git worktree add 失败：`n$($r.Text)" }
  }

  $lp = Join-Path $RepoRoot 'NGA-ANDROID-JPC\local.properties'
  if (Test-Path $lp) {
    Copy-Item $lp (Join-Path $wtPath 'NGA-ANDROID-JPC\local.properties') -Force
  }

  Write-Output ''
  Write-Output "  你的工作区 : $wtPath"
  Write-Output "  你的分支   : $branch"
  Write-Output "  构建目录   : $wtPath\NGA-ANDROID-JPC"
  Write-Output ''
  Write-Output '  构建环境（所有工作区共享依赖缓存）：'
  Write-Output "    `$env:JAVA_HOME='E:\repository\jdks\eclipse_adoptium-21-amd64-windows.2'"
  Write-Output "    `$env:GRADLE_USER_HOME='E:\repository'"
  Write-Output ''
  Write-Output '  纪律（详见仓库根 AGENTS.md）：'
  Write-Output '    1. 只 commit 到自己的分支，不要 commit/push 到 main'
  Write-Output '    2. 共享文件（HomeScreen/AppContainer/libs.versions.toml/build.gradle.kts）只登记不改'
  Write-Output '    3. 任务状态走 tools/board.ps1 claim/submit'
  Write-Output '    4. 动模拟器前 device-acquire，用完 device-release'
}

function Cmd-Sync {
  if (-not $Target) { throw '用法: sync <你的名字>' }
  $wtPath = Join-Path $WtRoot "NGA-Next-$Target"
  if (-not (Test-Path -LiteralPath $wtPath)) { throw "$wtPath 不存在" }
  $up = if (Test-GitBranch $RepoRoot 'android/base') { 'android/base' } else { 'main' }
  $r = Invoke-Git $wtPath @('merge', $up, '--ff-only')
  Write-Output $r.Text
  if ($r.ExitCode -ne 0) {
    throw "快进失败（多半是工作区还有未提交改动或本地提交）：先 commit/stash，再 sync $Target"
  }
}

function Cmd-Status {
  $rows = foreach ($wt in Get-Worktrees) {
    [pscustomobject]@{
      Agent  = Get-AgentName $wt.Branch
      未提交 = Get-DirtyCount $wt.Path
      Path   = $wt.Path
    }
  }
  $rows | Format-Table -AutoSize | Out-String -Width 140
}

function Cmd-Remove {
  if (-not $Target) { throw '用法: remove <名字>' }
  $wtPath = Join-Path $WtRoot "NGA-Next-$Target"
  $branch = "agent/$Target"
  Invoke-WithRepoLock {
    if (Test-Path -LiteralPath $wtPath) {
      $dirty = Get-DirtyCount $wtPath
      if ($dirty -gt 0) { throw "$wtPath 还有 $dirty 个未提交改动，先提交或丢弃" }
      $r = Invoke-Git $RepoRoot @('worktree', 'remove', $wtPath)
      if ($r.ExitCode -ne 0) { throw "worktree remove 失败：`n$($r.Text)" }
    }
    if (Test-GitBranch $RepoRoot $branch) {
      $r = Invoke-Git $RepoRoot @('branch', '-D', $branch)
      if ($r.ExitCode -ne 0) { throw "删除分支失败：`n$($r.Text)" }
    }
  }
  if (Test-Path -LiteralPath $wtPath) {
    Remove-Item -LiteralPath $wtPath -Recurse -Force -ErrorAction SilentlyContinue
  }
  Write-Output "已退出：$branch"
}

# ---------- 合入集成分支 ----------

# 交付方自己把自己的分支合进 android/base：谁交付谁合，qa 只验合并后的产物。
# android/base 不能直接在仓库根 checkout（根是 main，且里面全是未跟踪的源码目录），
# 所以开一个临时 detached 工作区做合并，再把 android/base 指过去。
function Cmd-Merge {
  if (-not $Target) { throw '用法: merge <你的名字>（把 agent/<名字> 合进 android/base，提交后会自动快进你的工作区）' }
  $agent = $Target
  $branch = "agent/$agent"
  if (-not (Test-GitBranch $RepoRoot $branch)) { throw "找不到分支 $branch（先 join/commit）" }
  if (-not (Test-GitBranch $RepoRoot 'android/base')) { throw '找不到 android/base' }
  $wtPath = Join-Path $WtRoot "NGA-Next-$agent"
  if (Test-Path -LiteralPath $wtPath) {
    $dirty = Get-DirtyCount $wtPath
    if ($dirty -gt 0) { throw "工作区还有 $dirty 个未提交改动，先 commit 再 merge" }
  }
  $tmp = Join-Path $WtRoot '.base-merge'
  Invoke-WithRepoLock {
    if (Test-Path -LiteralPath $tmp) {
      Invoke-Git $RepoRoot @('worktree', 'remove', $tmp, '--force') | Out-Null
      Remove-Item -LiteralPath $tmp -Recurse -Force -ErrorAction SilentlyContinue
    }
    $r = Invoke-Git $RepoRoot @('worktree', 'add', '--detach', $tmp, 'android/base')
    if ($r.ExitCode -ne 0) { throw "临时工作区创建失败：$tmp`n$($r.Text)" }
    $r = Invoke-Git $tmp @('merge', '--no-ff', $branch, '-m', "android-jpc: 合并 $branch 到 android/base")
    if ($r.ExitCode -ne 0) {
      throw "合并有冲突，已留在 $tmp：`n$($r.Text)`n进去解决后 commit，再跑一次 merge $agent；放弃就 git -C `"$RepoRoot`" worktree remove --force `"$tmp`""
    }
    $head = (Invoke-Git $tmp @('rev-parse', 'HEAD')).Text.Trim()
    if (-not $head) { throw '取合并结果失败（rev-parse HEAD 无输出）' }
    $r = Invoke-Git $RepoRoot @('branch', '-f', 'android/base', $head)
    if ($r.ExitCode -ne 0) { throw "更新 android/base 失败（可能被别的 Agent 同时改动），重试一次：`n$($r.Text)" }
    Invoke-Git $RepoRoot @('worktree', 'remove', $tmp, '--force') | Out-Null
  }
  if (Test-Path -LiteralPath $wtPath) {
    Invoke-Git $wtPath @('merge', 'android/base', '--ff-only') | Out-Null
  }
  Write-Output "已合并：$branch -> android/base"
  Write-Output (Invoke-Git $RepoRoot @('log', '--oneline', '-1', 'android/base')).Text
  Write-Output '现在可以 board.ps1 submit <id> <你的名字> 了。'
}

# ---------- 设备租约 ----------

function Get-DeviceLease {
  if (-not (Test-Path -LiteralPath $DeviceLock)) { return $null }
  $c = Get-Content -LiteralPath $DeviceLock -Raw -Encoding UTF8
  $o = @{}
  foreach ($line in ($c -split "`r?`n")) { if ($line -match '^(\w+)=(.*)$') { $o[$Matches[1]] = $Matches[2] } }
  if (-not $o.ContainsKey('agent')) { return $null }
  $age = (Get-Date) - [datetime]::ParseExact($o['since'], 'yyyy-MM-dd HH:mm:ss', $null)
  $o['minutes'] = [int]$age.TotalMinutes
  $o['expired'] = $age.TotalMinutes -gt $LeaseMinutes
  return $o
}

function Cmd-DeviceStatus {
  $l = Get-DeviceLease
  if (-not $l) { Write-Output '模拟器空闲'; return }
  $flag = if ($l.expired) { '（已过期，可被抢占）' } else { '' }
  Write-Output "持有者: $($l['agent'])  已用 $($l['minutes']) 分钟 / 租约 $LeaseMinutes 分钟  备注: $($l['note']) $flag"
}

function Cmd-DeviceAcquire {
  if (-not $Target) { throw '用法: device-acquire qa [用途]' }
  if ($DeviceAgents -notcontains $Target.ToLower()) {
    throw "模拟器只给测试用：只有 qa 能操作设备，$Target 不许 adb install/截图。自测请靠单测和编译，界面留给人看，把「待目视的路径」写进 submit 后的交接说明"
  }
  $l = Get-DeviceLease
  if ($l -and -not $l.expired -and $l['agent'] -ne $Target) {
    if ($DeviceAgents -notcontains $l['agent'].ToLower()) {
      Write-Output "忽略 $($l['agent']) 的不合规租约（只有 qa 能动模拟器），由 $Target 接管"
    } else {
      throw "模拟器被 $($l['agent']) 占用（已用 $($l['minutes']) 分钟）；等它释放，或等租约过期"
    }
  }
  Ensure-WtRoot
  @(
    "agent=$Target"
    "since=$((Get-Date).ToString('yyyy-MM-dd HH:mm:ss'))"
    "note=$Note"
  ) | Set-Content -LiteralPath $DeviceLock -Encoding UTF8
  Write-Output "模拟器租约已获取：$Target（$LeaseMinutes 分钟，重新 acquire 即续租）"
}

function Cmd-DeviceRelease {
  if (-not $Target) { throw '用法: device-release qa' }
  $l = Get-DeviceLease
  if (-not $l) { Write-Output '模拟器本来空闲'; return }
  if ($l['agent'] -ne $Target) { throw "当前持有者是 $($l['agent'])，不能替它释放" }
  Remove-Item -LiteralPath $DeviceLock -Force
  Write-Output '模拟器已释放'
}

switch ($Cmd.ToLower()) {
  'list' { Cmd-List }
  'join' { Cmd-Join }
  'create' { Cmd-Join }
  'sync' { Cmd-Sync }
  'merge' { Cmd-Merge }
  'status' { Cmd-Status }
  'remove' { Cmd-Remove }
  'device-status' { Cmd-DeviceStatus }
  'device-acquire' { Cmd-DeviceAcquire }
  'device-release' { Cmd-DeviceRelease }
  default {
    Get-Content -LiteralPath $PSCommandPath -Encoding UTF8 | Select-Object -First 26
  }
}