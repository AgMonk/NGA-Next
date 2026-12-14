# 多 Agent 工作区与设备调度（worktree 隔离 + 串行化）
#
# 背景：多个 Agent 共用一台机器和一个 AVD。git worktree 能隔离文件，但隔离不了模拟器：
# 两个人同时 adb install / am start 会互相踢掉。所以文件用 worktree 分，设备用租约分。
#
# 用法（在 NGA-ANDROID-JPC 目录或任意位置执行，脚本会自己定位仓库）：
#   pwsh tools/worktree.ps1 list                  # 列所有 worktree 与分支
#   pwsh tools/worktree.ps1 create codearts       # 建 agent/codearts + <repo>/worktrees/NGA-Next-codearts
#   pwsh tools/worktree.ps1 sync   codearts       # 把 main 快进合并进 agent 分支（qa 常用）
#   pwsh tools/worktree.ps1 status                # 各 worktree 是否有未提交改动
#   pwsh tools/worktree.ps1 remove codearts       # 删 worktree + 删分支（要求工作区干净）
#   pwsh tools/worktree.ps1 device-status              # 谁占着模拟器
#   pwsh tools/worktree.ps1 device-acquire main "调试 7.17"   # 抢占（40 分钟租约，重新 acquire 即续租）
#   pwsh tools/worktree.ps1 device-release main        # 释放（只有属主能释放）
#
# 约定：
#   - 主工作区（E:\source_code\mixed\NGA-Next）永远是 main 分支，不再另建 main 的 worktree。
#   - 每个 Agent 一个工作区，目录在仓库内 worktrees/（已在 .gitignore 排除）。放仓库内是为了不跨目录，避免触发文件授权。
#   - 分支名固定 agent/<name>，长驻不删；任务边界用 commit message 区分，不靠分支。
#     理由：删分支就要重建 worktree，Android 的 build/ 增量编译缓存会一起丢掉。
#   - qa 的工作区分支跟 android/base 走（merge --ff-only），测的是合并后的产物，不是开发分支。

param(
  [Parameter(Position = 0)][string]$Cmd = 'list',
  [Parameter(Position = 1)][string]$Target,
  [Parameter(Position = 2)][string]$Note
)

$ErrorActionPreference = 'Stop'

# 仓库根：本脚本在 <repo>/NGA-ANDROID-JPC/tools/ 下
$RepoRoot = (Resolve-Path (Join-Path $PSScriptRoot '..\..')).Path
$WtRoot = Join-Path $RepoRoot 'worktrees'
$DeviceLock = Join-Path $WtRoot '.device.lock'
$LeaseMinutes = 40

function Get-Worktrees {
  $raw = git -C $RepoRoot worktree list --porcelain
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

function Cmd-List {
  Get-Worktrees | Format-Table -AutoSize Path, Branch, Commit | Out-String -Width 120
}

function Cmd-Create {
  if (-not $Target) { throw '用法: create <agent>' }
  $agent = $Target
  $wtPath = Join-Path $WtRoot "NGA-Next-$agent"
  $branch = "agent/$agent"
  if (Test-Path -LiteralPath $wtPath) { throw "$wtPath 已存在；先 remove 或换名字" }
  $exists = (git -C $RepoRoot branch --list $branch)
  # Android 源码在 android/base 上（不进远程、不进 main），新工作区必须从它起
  $base = if (git -C $RepoRoot branch --list 'android/base') { 'android/base' } else { 'main' }
  if ($exists) {
    git -C $RepoRoot worktree add $wtPath $branch
  } else {
    git -C $RepoRoot worktree add -b $branch $wtPath $base
  }
  if ($LASTEXITCODE -ne 0) { throw "建 worktree 失败" }
  # 本地配置不入库，每个 worktree 各来一份
  $lp = Join-Path $RepoRoot 'NGA-ANDROID-JPC\local.properties'
  if (Test-Path $lp) {
    Copy-Item $lp (Join-Path $wtPath 'NGA-ANDROID-JPC\local.properties') -Force
    Write-Output "已复制 local.properties"
  }
  Write-Output "worktree: $wtPath  分支: $branch"
  Write-Output "构建前记得：`$env:JAVA_HOME='E:\repository\jdks\eclipse_adoptium-21-amd64-windows.2'; `$env:GRADLE_USER_HOME='E:\repository'"
}

function Cmd-Sync {
  if (-not $Target) { throw '用法: sync <agent>' }
  $wtPath = Join-Path $WtRoot "NGA-Next-$Target"
  if (-not (Test-Path -LiteralPath $wtPath)) { throw "$wtPath 不存在" }
  $up = if (git -C $RepoRoot branch --list 'android/base') { 'android/base' } else { 'main' }
  git -C $wtPath merge $up --ff-only
}

function Cmd-Status {
  $rows = foreach ($wt in Get-Worktrees) {
    $dirty = (git -C $wt.Path status --porcelain=v1 | Measure-Object -Line).Lines
    [pscustomobject]@{ Branch = $wt.Branch; 未提交文件 = $dirty; Path = $wt.Path }
  }
  $rows | Format-Table -AutoSize | Out-String -Width 120
}

function Cmd-Remove {
  if (-not $Target) { throw '用法: remove <agent>' }
  $wtPath = Join-Path $WtRoot "NGA-Next-$Target"
  $branch = "agent/$Target"
  if (Test-Path -LiteralPath $wtPath) {
    $dirty = (git -C $wtPath status --porcelain=v1 | Measure-Object -Line).Lines
    if ($dirty -gt 0) { throw "$wtPath 还有 $dirty 个未提交改动，先提交或丢弃" }
    git -C $RepoRoot worktree remove $wtPath
    if ($LASTEXITCODE -ne 0) { throw 'worktree remove 失败' }
  }
  if (git -C $RepoRoot branch --list $branch) {
    git -C $RepoRoot branch -D $branch
  }
  Write-Output "已移除 $branch"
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
  if (-not $l) { Write-Output '设备空闲'; return }
  $flag = if ($l.expired) { '（已过期，可被抢占）' } else { '' }
  Write-Output "持有者: $($l['agent'])  已用 $($l['minutes']) 分钟 / 租约 $LeaseMinutes 分钟  备注: $($l['note']) $flag"
}

function Cmd-DeviceAcquire {
  if (-not $Target) { throw '用法: device-acquire <agent> [备注]' }
  $l = Get-DeviceLease
  if ($l -and -not $l.expired -and $l['agent'] -ne $Target) {
    throw "模拟器被 $($l['agent']) 占用（已用 $($l['minutes']) 分钟）；等它释放，或等租约过期"
  }
  New-Item -ItemType Directory -Force -Path $WtRoot | Out-Null
  @(
    "agent=$Target"
    "since=$((Get-Date).ToString('yyyy-MM-dd HH:mm:ss'))"
    "note=$Note"
  ) | Set-Content -LiteralPath $DeviceLock -Encoding UTF8
  Write-Output "设备租约已获取：$Target（$LeaseMinutes 分钟，过期需重新 acquire 续租）"
}

function Cmd-DeviceRelease {
  if (-not $Target) { throw '用法: device-release <agent>' }
  $l = Get-DeviceLease
  if (-not $l) { Write-Output '设备本来空闲'; return }
  if ($l['agent'] -ne $Target) { throw "当前持有者是 $($l['agent'])，不能替它释放" }
  Remove-Item -LiteralPath $DeviceLock -Force
  Write-Output '设备已释放'
}

switch ($Cmd.ToLower()) {
  'list' { Cmd-List }
  'create' { Cmd-Create }
  'sync' { Cmd-Sync }
  'status' { Cmd-Status }
  'remove' { Cmd-Remove }
  'device-status' { Cmd-DeviceStatus }
  'device-acquire' { Cmd-DeviceAcquire }
  'device-release' { Cmd-DeviceRelease }
  default {
    Get-Content -LiteralPath $PSCommandPath -Encoding UTF8 | Select-Object -First 26
  }
}