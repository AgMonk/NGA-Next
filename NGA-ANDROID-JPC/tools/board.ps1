# 功能追踪表看板工具（多 Agent 并行开发共用）
#
# 为什么需要它：多个 Agent 会同时改 功能追踪表.md。各自「读全文 → 改 → 整表写回」
# 会互相覆盖（后写者赢，先写者的状态全丢）。本脚本只用独占文件锁 + 行级替换，
# 每次只改目标行的一个单元格，不会碰其他行。
#
# 用法（在 NGA-ANDROID-JPC 目录下）：
#   pwsh tools/board.ps1 list                  # 看谁在干什么
#   pwsh tools/board.ps1 list waiting          # 只看待领取
#   pwsh tools/board.ps1 claim   6.6  main     # ⬜ → 🚧，登记负责
#   pwsh tools/board.ps1 submit  6.6  main     # 🚧 → 🧪 开发完成，交测试
#   pwsh tools/board.ps1 pass    6.6  qa       # 🧪 → ✅ 测试通过
#   pwsh tools/board.ps1 reject  6.6  qa "长按菜单缺失"   # 🧪 → 🚧 打回
#   pwsh tools/board.ps1 note    6.6  "补了全屏查看"
#   pwsh tools/board.ps1 show    6.6
#   pwsh tools/board.ps1 stats
#   pwsh tools/board.ps1 init                  # 一次性：给表加 状态/负责 两列
#
# 纪律：
#   - 只有 qa 能 pass/reject 别人提交的任务；自己提交的任务由 qa 验。
#   - 一个 id 同一时刻只允许一个 agent 持有（claim 时若已被别人持有会拒绝）。
#   - 不要用文本编辑器直接改这张表的状态列，会绕过锁导致写丢。

param(
  [Parameter(Position = 0)][string]$Cmd = 'list',
  [Parameter(Position = 1)][string]$Id,
  [Parameter(Position = 2)][string]$Arg,
  [Parameter(Position = 3)][string]$Arg2
)

$ErrorActionPreference = 'Stop'

# 看板是跨 worktree 的共享件：一律锚到仓库根（git common dir 的父目录）。
# 否则在某个 worktree 里跑本脚本会改到那份私有副本：别人看不见你的状态，
# 两边也不争同一把文件锁，并发更新会静默丢失。
function Resolve-RepoRoot {
  param([string]$Start)
  try {
    $common = git -C $Start rev-parse --path-format=absolute --git-common-dir 2>$null
    if ($LASTEXITCODE -eq 0 -and $common) {
      $root = Split-Path -Parent (Resolve-Path -LiteralPath $common.Trim()).Path
      if (Test-Path -LiteralPath (Join-Path $root 'NGA-ANDROID-JPC')) { return $root }
    }
  } catch { }
  return (Resolve-Path (Join-Path $Start '..\..')).Path
}

$RepoRoot = Resolve-RepoRoot $PSScriptRoot
$BoardPath = Join-Path $RepoRoot 'NGA-ANDROID-JPC\功能追踪表.md'
if (-not (Test-Path -LiteralPath $BoardPath)) { throw "找不到看板：$BoardPath" }

$S_WAIT = '⬜'   # 待领取
$S_DEV = '🚧'   # 开发中
$S_TEST = '🧪'   # 待测试
$S_DONE = '✅'   # 完成
$S_NA = '➖'    # 不适用

# ---------- 基础 ----------

function Get-Cells([string]$line) {
  # 按未转义的 | 切分，首尾各有一个空元素
  return [regex]::Split($line.Trim(), '(?<!\\)\|')
}

function Join-Cells($cells) {
  if ($cells.Count -lt 3) { return $cells -join '|' }
  return ($cells[0..($cells.Count - 2)] -join '|') + '|'
}

function Read-BoardLocked {
  param([scriptblock]$Mutate)
  $fs = $null
  for ($i = 0; $i -lt 40; $i++) {
    try { $fs = [IO.File]::Open($BoardPath, 'Open', 'ReadWrite', 'None'); break }
    catch { Start-Sleep -Milliseconds 120 }
  }
  if (-not $fs) { throw '看板被其他 Agent 占用，重试 5 秒仍失败，请稍后再试' }
  try {
    $sr = [IO.StreamReader]::new($fs, [Text.Encoding]::UTF8, $true, 4096, $true)
    $text = $sr.ReadToEnd()
    $sr.Dispose()
    $out = & $Mutate $text
    $bytes = [Text.UTF8Encoding]::new($false).GetBytes($out)
    $fs.SetLength(0)
    [void]$fs.Seek(0, 'Begin')
    $fs.Write($bytes, 0, $bytes.Length)
    $fs.Flush()
    return $true
  }
  finally { if ($fs) { $fs.Dispose() } }
}

function Find-RowIndex($lines, [string]$target) {
  # 返回该 id 所在行下标；判定依据是第 1 个单元格严格等于 id（避免 1.1 命中 1.10）
  for ($i = 0; $i -lt $lines.Count; $i++) {
    $l = $lines[$i]
    if ($l -notmatch '^\s*\|') { continue }
    $c = Get-Cells $l
    if ($c.Count -ge 4 -and $c[1].Trim() -eq $target) { return $i }
  }
  return -1
}

function Get-RowShape($lines, [int]$rowIndex) {
  # 向上找最近的表头，判断这张表有几列、状态/负责在第几个单元格
  for ($i = $rowIndex - 1; $i -ge 0; $i--) {
    $l = $lines[$i]
    if ($l -match '^\s*\|') {
      if ($l -match '功能点') { return @{ Kind = 'main'; Status = 5; Owner = 6; MinCols = 9 } }
      if ($l -match '能力') { return @{ Kind = 'a'; Status = 6; Owner = 7; MinCols = 7 } }
      continue
    }
    if ($l.Trim() -ne '') { break }
  }
  return @{ Kind = 'unknown'; Status = 0; Owner = 0; MinCols = 0 }
}

function Get-Row($lines, [string]$target) {
  $idx = Find-RowIndex $lines $target
  if ($idx -lt 0) { throw "看板里没有 id = $target 的行" }
  $cells = Get-Cells $lines[$idx]
  $shape = Get-RowShape $lines $idx
  if ($cells.Count -lt $shape.MinCols) { throw "id = $target 的行列数异常（$($cells.Count) 列），先跑 init" }
  return @{
    Index = $idx; Cells = $cells; Shape = $shape
    Status = $cells[$shape.Status].Trim()
    Owner = $cells[$shape.Owner].Trim()
    Name = $cells[2].Trim()
  }
}

function Set-Cell($lines, [int]$rowIndex, [int]$cellIndex, [string]$value) {
  $cells = Get-Cells $lines[$rowIndex]
  $cells[$cellIndex] = " $value "
  $lines[$rowIndex] = Join-Cells $cells
}

function Update-Row([string]$target, [scriptblock]$Change) {
  $sink = @{ Msg = $null }
  [void](Read-BoardLocked {
      param($text)
      $nl = if ($text -match "`r`n") { "`r`n" } else { "`n" }
      $lines = [Collections.Generic.List[string]]::new()
      $text -split "`r?`n" | ForEach-Object { $lines.Add($_) }
      $row = Get-Row $lines $target
      $sink.Msg = & $Change $lines $row
      ($lines -join $nl)
    })
  return $sink.Msg
}

function Assert-Owner($row, [string]$agent, [switch]$AllowTakeover) {
  if ($row.Owner -eq '' -or $row.Owner -eq '-') { return }
  if ($row.Owner -eq $agent) { return }
  if ($AllowTakeover) { return }
  throw "id 已被 $($row.Owner) 持有（状态 $($row.Status)）；要接管请先让对方交接，或由 main 用 claim -force"
}

# ---------- 命令 ----------

function Cmd-List {
  param([string]$Filter)
  $lines = Get-Content -LiteralPath $BoardPath -Encoding UTF8
  $rows = [Collections.Generic.List[object]]::new()
  for ($i = 0; $i -lt $lines.Count; $i++) {
    if ($lines[$i] -notmatch '^\s*\|') { continue }
    $c = Get-Cells $lines[$i]
    if ($c.Count -lt 6) { continue }
    if ($c[1].Trim() -match '^#?$|^-+$') { continue }
    $shape = Get-RowShape $lines $i
    if ($shape.Kind -eq 'unknown' -or $c.Count -lt $shape.MinCols) { continue }
    $st = $c[$shape.Status].Trim()
    $ow = $c[$shape.Owner].Trim()
    if ($st -eq $S_NA) { continue }
    if ($Filter) {
      if ($Filter -eq 'waiting' -and $st -ne $S_WAIT) { continue }
      if ($Filter -eq 'dev' -and $st -ne $S_DEV) { continue }
      if ($Filter -eq 'test' -and $st -ne $S_TEST) { continue }
      if ($Filter -eq 'done' -and $st -ne $S_DONE) { continue }
    }
    $name = $c[2].Trim()
    if ($name.Length -gt 46) { $name = $name.Substring(0, 44) + '…' }
    $rows.Add([pscustomobject]@{ Id = $c[1].Trim(); 状态 = $st; 负责 = $ow; 功能 = $name })
  }
  if (-not $rows.Count) { Write-Output '（没有匹配的行）'; return }
  $rows | Format-Table -AutoSize -Wrap | Out-String -Width 140
}

function Cmd-Show {
  $lines = Get-Content -LiteralPath $BoardPath -Encoding UTF8
  $row = Get-Row $lines $Id
  Write-Output "id      : $Id"
  Write-Output "功能    : $($row.Name)"
  Write-Output "状态    : $($row.Status)"
  Write-Output "负责    : $($row.Owner)"
}

function Cmd-Claim {
  if (-not $Id -or -not $Arg) { throw '用法: claim <id> <agent> [-force]' }
  $agent = $Arg
  $force = $false
  if ("$Arg2" -eq '-force') { $force = $true }
  Update-Row $Id {
    param($lines, $row)
    if ($row.Status -eq $S_DONE) { throw "$Id 已完成，无需认领" }
    if ($row.Status -eq $S_NA) { throw "$Id 标记为不适用" }
    if ($row.Status -eq $S_DEV -and $row.Owner -and $row.Owner -ne '-' -and $row.Owner -ne $agent -and -not $force) {
      throw "$Id 正在由 $($row.Owner) 开发中；如需接管加 -force"
    }
    if ($row.Status -in @($S_DEV, $S_TEST) -and $row.Owner -and $row.Owner -ne '-' -and $row.Owner -ne $agent -and -not $force) {
      throw "$Id 由 $($row.Owner) 持有（$($row.Status)）"
    }
    Set-Cell $lines $row.Index $row.Shape.Status $S_DEV
    Set-Cell $lines $row.Index $row.Shape.Owner $agent
    "claim ok: $Id -> 🚧 @$agent"
  }
}

function Cmd-Submit {
  if (-not $Id -or -not $Arg) { throw '用法: submit <id> <agent>' }
  $agent = $Arg
  # 交付前必须自己把 agent/<name> 合进 android/base：否则 qa 手上没有产物，提交也是空转。
  $merged = $false
  try {
    git -C $RepoRoot merge-base --is-ancestor "agent/$agent" 'android/base' 2>$null
    $merged = ($LASTEXITCODE -eq 0)
  } catch { $merged = $false }
  if (-not $merged) {
    throw "agent/$agent 还没并进 android/base，qa 拿不到可测产物。先跑 `"pwsh tools/worktree.ps1 merge $agent`"，再 submit $Id $agent"
  }
  Update-Row $Id {
    param($lines, $row)
    Assert-Owner $row $agent
    if ($row.Status -ne $S_DEV) { throw "$Id 当前是 $($row.Status)，只有 🚧 能提交测试" }
    Set-Cell $lines $row.Index $row.Shape.Status $S_TEST
    Set-Cell $lines $row.Index $row.Shape.Owner $agent
    "submit ok: $Id -> 🧪（等 qa 验收，仍记 $agent 交付）"
  }
}

function Cmd-Pass {
  if (-not $Id) { throw '用法: pass <id> <qa>' }
  $agent = if ($Arg) { $Arg } else { 'qa' }
  Update-Row $Id {
    param($lines, $row)
    if ($row.Status -ne $S_TEST) { throw "$Id 当前是 $($row.Status)，只有 🧪 能验收通过" }
    Set-Cell $lines $row.Index $row.Shape.Status $S_DONE
    Set-Cell $lines $row.Index $row.Shape.Owner 'qa'
    "pass ok: $Id -> ✅（验收人 $agent）"
  }
}

function Cmd-Reject {
  if (-not $Id -or -not $Arg) { throw '用法: reject <id> <qa> <原因>' }
  $agent = $Arg
  $reason = if ($Arg2) { $Arg2 } else { '未说明原因' }
  Update-Row $Id {
    param($lines, $row)
    if ($row.Status -ne $S_TEST) { throw "$Id 当前是 $($row.Status)，只有 🧪 能打回" }
    Set-Cell $lines $row.Index $row.Shape.Status $S_DEV
    $owner = if ($row.Owner -and $row.Owner -ne '-') { $row.Owner } else { '待定' }
    Set-Cell $lines $row.Index $row.Shape.Owner $owner
    $stamp = (Get-Date).ToString('MM-dd HH:mm')
    $cells = Get-Cells $lines[$row.Index]
    $last = $cells.Count - 2
    $cells[$last] = $cells[$last].TrimEnd() + " 〔打回 $stamp @$agent：$reason〕"
    $lines[$row.Index] = Join-Cells $cells
    "reject ok: $Id -> 🚧（打回原因已写入末列）"
  }
}

function Cmd-Note {
  if (-not $Id -or -not $Arg) { throw '用法: note <id> <文本>' }
  $note = $Arg
  Update-Row $Id {
    param($lines, $row)
    $stamp = (Get-Date).ToString('MM-dd HH:mm')
    $cells = Get-Cells $lines[$row.Index]
    $last = $cells.Count - 2
    $cells[$last] = $cells[$last].TrimEnd() + " 〔$stamp：$note〕"
    $lines[$row.Index] = Join-Cells $cells
    "note ok: $Id"
  }
}

function Cmd-Set {
  # 纠错通道：绕过所有权检查强制设状态，只给 main 用（误标、回滚）
  if (-not $Id -or -not $Arg) { throw '用法: set <id> <状态符号> [agent]' }
  $st = $Arg
  if ($st -notin @($S_WAIT, $S_DEV, $S_TEST, $S_DONE, $S_NA)) { throw "未知状态：$st" }
  $owner = if ($Arg2) { $Arg2 } else { '-' }
  Update-Row $Id {
    param($lines, $row)
    Set-Cell $lines $row.Index $row.Shape.Status $st
    Set-Cell $lines $row.Index $row.Shape.Owner $owner
    "set ok: $Id -> $st @$owner"
  }
}

function Cmd-Stats {
  $lines = Get-Content -LiteralPath $BoardPath -Encoding UTF8
  $tally = @{}
  for ($i = 0; $i -lt $lines.Count; $i++) {
    if ($lines[$i] -notmatch '^\s*\|') { continue }
    $c = Get-Cells $lines[$i]
    if ($c.Count -lt 6) { continue }
    if ($c[1].Trim() -match '^#?$|^-+$') { continue }
    $shape = Get-RowShape $lines $i
    if ($shape.Kind -eq 'unknown' -or $c.Count -lt $shape.MinCols) { continue }
    $st = $c[$shape.Status].Trim()
    $tally[$st] = 1 + [int]$tally[$st]
  }
  $total = 0; $tally.Values | ForEach-Object { $total += $_ }
  Write-Output "总计 $total 项"
  foreach ($k in @($S_DONE, $S_NA, $S_TEST, $S_DEV, $S_WAIT)) {
    $n = if ($tally.ContainsKey($k)) { $tally[$k] } else { 0 }
    $pct = if ($total) { [math]::Round(100.0 * $n / $total, 1) } else { 0 }
    Write-Output ("  {0}  {1,4} 项  {2,5}%" -f $k, $n, $pct)
  }
}

function Cmd-Init {
  $changed = 0
  # 注意：mutate 块的返回值就是整个写回文件的内容，只能返回正文。
  # 提示语走 Script 作用域变量，否则消息会被拼进文件首行（曾把标题行污染成 "init 改动 N 行 # …"）。
  $script:InitMsg = ''
  [void](Read-BoardLocked {
      param($text)
      $nl = if ($text -match "`r`n") { "`r`n" } else { "`n" }
      $lines = [Collections.Generic.List[string]]::new()
      $text -split "`r?`n" | ForEach-Object { $lines.Add($_) }
      $kind = 'none'
      for ($i = 0; $i -lt $lines.Count; $i++) {
        $l = $lines[$i]
        if ($l -notmatch '^\s*\|') {
          if ($l.Trim() -ne '') { $kind = 'none' }
          continue
        }
        if ($l -match '^\s*\|\s*#\s*\|\s*功能点') { $kind = 'main'; $lines[$i] = '| # | 功能点 | web-vite | Android | 状态 | 负责 | 阶段 | 落点 | 上游说明 |'; $changed++; continue }
        if ($l -match '^\s*\|\s*#\s*\|\s*能力') { $kind = 'a'; $lines[$i] = '| # | 能力 | 阶段 | 来源 | 依赖 | 状态 | 负责 |'; $changed++; continue }
        if ($kind -eq 'main' -and $l -match '^\s*\|(\s*-{3,}\s*\|)+\s*$') { $lines[$i] = '|---|---|---|---|---|---|---|---|---|'; continue }
        if ($kind -eq 'a' -and $l -match '^\s*\|(\s*-{3,}\s*\|)+\s*$') { $lines[$i] = '|---|---|---|---|---|---|---|'; continue }
        $c = Get-Cells $l
        if ($kind -eq 'main' -and $c.Count -eq 9) {
          $st = if ($c[4].Trim() -eq $S_DONE) { $S_DONE } else { $S_WAIT }
          $lines[$i] = ($c[0..4] -join '|') + "| $st | - |" + ($c[5..($c.Count - 1)] -join '|')
          $changed++
        }
        elseif ($kind -eq 'a' -and $c.Count -eq 8) {
          $lines[$i] = ($c[0..($c.Count - 2)] -join '|') + '| - |'
          $changed++
        }
      }
      $script:InitMsg = "init 改动 $changed 行"
      ($lines -join $nl)
    })
  Write-Output $script:InitMsg
}

switch ($Cmd.ToLower()) {
  'list' { Cmd-List $Id }
  'show' { Cmd-Show }
  'claim' { Cmd-Claim }
  'submit' { Cmd-Submit }
  'pass' { Cmd-Pass }
  'reject' { Cmd-Reject }
  'note' { Cmd-Note }
  'set' { Cmd-Set }
  'stats' { Cmd-Stats }
  'init' { Cmd-Init }
  default { Get-Content -LiteralPath $PSCommandPath -Encoding UTF8 | Select-Object -First 30 }
}