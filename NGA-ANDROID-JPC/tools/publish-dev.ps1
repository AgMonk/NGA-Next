#Requires -Version 7.0
<#
.SYNOPSIS
    本地构建 Android Debug APK，并发布（或更新）GitHub Release 的「开发版」。

.DESCRIPTION
    流程：
      1. 调用 gradlew :app:assembleDebug 出包（-SkipBuild 时复用现有最新包）；
      2. 生成 Release notes（构建时间、本地提交、未提交改动、自上次开发版以来的提交）；
      3. 创建独立时间戳 tag（默认 android-jpc-dev-yyyyMMdd-HHmmss）的预发布 Release（prerelease），
         资产固定命名为 NGA-Next-dev.apk；
      4. 发布后清理历史开发版，只保留最新 5 个时间戳 tag 的 Release 与 tag（并清理旧固定标签 android-jpc-dev）。

    Token 获取顺序：-Token 参数 → GH_TOKEN → GITHUB_TOKEN → `gh auth token`
    → `git credential fill`（Windows 凭据管理器）。

.EXAMPLE
    pwsh NGA-ANDROID-JPC/tools/publish-dev.ps1

.EXAMPLE
    pwsh NGA-ANDROID-JPC/tools/publish-dev.ps1 -SkipBuild

.EXAMPLE
    pwsh NGA-ANDROID-JPC/tools/publish-dev.ps1 -DryRun
#>
[CmdletBinding()]
param(
    # Release tag；留空时按打包时间自动生成 android-jpc-dev-yyyyMMdd-HHmmss
    [string]$Tag = '',
    # Release 资产名（固定文件名，保证下载链接稳定）
    [string]$AssetName = 'NGA-Next-dev.apk',
    # GitHub Token（缺省按环境变量 / gh / git 凭据顺序获取）
    [string]$Token,
    # 跳过 Gradle 构建，直接发布现有最新 debug APK
    [switch]$SkipBuild,
    # 不用 --offline 构建（新增依赖时用）
    [switch]$Online,
    # 只构建并打印将要发布的 notes，不写 GitHub
    [switch]$DryRun
)

Set-StrictMode -Version Latest
$ErrorActionPreference = 'Stop'

$moduleDir = Split-Path -Parent $PSScriptRoot          # NGA-ANDROID-JPC
$repoRoot = Split-Path -Parent $moduleDir              # 仓库根
$watchPaths = @('NGA-ANDROID-JPC', 'NGA-WEB-API/kotlin', 'NGA-BBSCODE-TO-JSON/kotlin')
# 只统计会影响 APK 产物的路径（文档/脚本改动不算「APK 含未提交内容」）
$dirtyPaths = @(
    'NGA-ANDROID-JPC/app/src',
    'NGA-ANDROID-JPC/app/build.gradle.kts',
    'NGA-ANDROID-JPC/app/proguard-rules.pro',
    'NGA-ANDROID-JPC/build.gradle.kts',
    'NGA-ANDROID-JPC/settings.gradle.kts',
    'NGA-ANDROID-JPC/gradle',
    'NGA-ANDROID-JPC/gradle.properties',
    'NGA-WEB-API/kotlin/src',
    'NGA-BBSCODE-TO-JSON/kotlin/src'
)

function Write-Step([string]$Message) {
    Write-Host "==> $Message" -ForegroundColor Cyan
}

# ---------------------------------------------------------------------------
# 1. 构建环境与出包
# ---------------------------------------------------------------------------

function Initialize-BuildEnvironment {
    # JAVA_HOME：未设置或无效时，从用户目录下的 .jdks 里找 ms-17*
    $javaOk = $false
    if ($env:JAVA_HOME) {
        $javaOk = Test-Path (Join-Path $env:JAVA_HOME 'bin\java.exe')
    }
    if (-not $javaOk) {
        $jdkRoot = Join-Path $env:USERPROFILE '.jdks'
        $candidates = @()
        if (Test-Path $jdkRoot) {
            $candidates += Get-ChildItem $jdkRoot -Directory -Filter 'ms-17*' -ErrorAction SilentlyContinue |
                Sort-Object Name -Descending | ForEach-Object { $_.FullName }
        }
        $candidates += 'C:\Users\hjg71\.jdks\ms-17.0.18'
        $jdk = $candidates | Where-Object { $_ -and (Test-Path (Join-Path $_ 'bin\java.exe')) } | Select-Object -First 1
        if ($jdk) {
            $env:JAVA_HOME = $jdk
        }
        elseif (-not (Get-Command java -ErrorAction SilentlyContinue)) {
            throw '未找到 JDK：请设置 JAVA_HOME（需要 JDK 17+）'
        }
    }

    # ANDROID_HOME：未设置时回退读取 local.properties 的 sdk.dir
    if (-not $env:ANDROID_HOME) {
        $localProps = Join-Path $moduleDir 'local.properties'
        if (Test-Path $localProps) {
            $sdkLine = Get-Content $localProps | Where-Object { $_ -match '^\s*sdk\.dir\s*=' } | Select-Object -First 1
            if ($sdkLine) {
                $sdkDir = ($sdkLine -split '=', 2)[1].Trim()
                if ($sdkDir -and (Test-Path $sdkDir)) {
                    $env:ANDROID_HOME = $sdkDir
                }
            }
        }
    }
}

function Invoke-DebugBuild {
    Initialize-BuildEnvironment
    $gradleArgs = @(':app:assembleDebug', '--console=plain')
    if (-not $Online) { $gradleArgs = @('--offline') + $gradleArgs }

    Write-Step "构建 Debug APK：gradlew.bat $($gradleArgs -join ' ')"
    Push-Location $moduleDir
    try {
        & (Join-Path $moduleDir 'gradlew.bat') @gradleArgs
        if ($LASTEXITCODE -ne 0) {
            throw "Gradle 构建失败（exit $LASTEXITCODE）"
        }
    }
    finally {
        Pop-Location
    }
}

# ---------------------------------------------------------------------------
# 2. 本地 Git 与产物信息
# ---------------------------------------------------------------------------

function Get-LatestDebugApk {
    $apkDir = Join-Path $moduleDir 'app\build\outputs\apk\debug'
    $apk = Get-ChildItem $apkDir -Filter 'NGA-Next-debug-*.apk' -File -ErrorAction SilentlyContinue |
        Sort-Object LastWriteTime -Descending | Select-Object -First 1
    if (-not $apk) {
        throw "未找到 debug APK：$apkDir"
    }
    return $apk
}

function Get-RepoInfo {
    $remoteUrl = (& git -C $repoRoot remote get-url origin 2>$null | Select-Object -First 1)
    if (-not $remoteUrl) { throw '读取 git remote origin 失败' }
    $remoteUrl = $remoteUrl.Trim()
    if ($remoteUrl -notmatch 'github\.com[:/](?<owner>[^/]+)/(?<repo>[^/]+?)(\.git)?$') {
        throw "无法从 origin 解析 GitHub owner/repo：$remoteUrl"
    }
    return @{ Owner = $Matches.owner; Repo = $Matches.repo }
}

function Get-BuildNotes {
    param(
        [string]$PreviousSha,
        [string]$AssetName,
        [string]$Branch,
        [string]$CommitShort,
        [string]$CommitFull,
        [bool]$Dirty,
        [int]$DirtyCount,
        [double]$SizeMb,
        [datetime]$Now
    )

    $commitLines = @()
    if ($PreviousSha) {
        $commitLines = @(& git -C $repoRoot log --no-merges --pretty=format:'- %s (%h)' "$PreviousSha..HEAD" -- @watchPaths 2>$null)
        $shortPrev = $PreviousSha.Substring(0, [Math]::Min(7, $PreviousSha.Length))
        $commitHeader = "自上次开发版（``$shortPrev``）以来的提交"
        if ($commitLines.Count -eq 0) { $commitLines = @('（无新提交）') }
    }
    else {
        $commitLines = @(& git -C $repoRoot log -n 10 --no-merges --pretty=format:'- %s (%h)' -- @watchPaths 2>$null)
        $commitHeader = '最近 10 条提交（首次发布开发版）'
        if ($commitLines.Count -eq 0) { $commitLines = @('（无）') }
    }

    $dirtyText = if ($Dirty) { "是（$DirtyCount 处改动，APK 含未提交内容）" } else { '否' }
    $commitsMd = $commitLines -join "`n"

    return @"
## 本地开发版构建

- 构建时间：$($Now.ToString('yyyy-MM-dd HH:mm'))（UTC+8）
- 本地提交：``$CommitShort`` @ ``$Branch``
- 未提交改动：$dirtyText
- 构建类型：Debug（本地 debug 签名，可覆盖安装并保留登录态）
- 产物：``$AssetName``（$SizeMb MB）

### $commitHeader

$commitsMd

<!-- dev-sha: $CommitFull -->
"@
}

# ---------------------------------------------------------------------------
# 3. GitHub API
# ---------------------------------------------------------------------------

function Resolve-GitHubToken {
    param([string]$Explicit)
    if ($Explicit) { return $Explicit }
    if ($env:GH_TOKEN) { return $env:GH_TOKEN }
    if ($env:GITHUB_TOKEN) { return $env:GITHUB_TOKEN }

    $gh = Get-Command gh -ErrorAction SilentlyContinue
    if ($gh) {
        $t = (& gh auth token 2>$null | Select-Object -First 1)
        if ($t) { return $t.Trim() }
    }

    try {
        $in = "protocol=https`nhost=github.com`n`n"
        $out = $in | & git credential fill 2>$null
        $pwLine = $out | Where-Object { $_ -like 'password=*' } | Select-Object -First 1
        if ($pwLine) { return ($pwLine -replace '^password=', '') }
    }
    catch {
        # 忽略，走下面的统一报错
    }

    throw '未找到 GitHub Token：请设置 GH_TOKEN / GITHUB_TOKEN，或先用 git 凭据登录 github.com'
}

$script:ghHeaders = $null

function Invoke-GitHubApi {
    param(
        [Parameter(Mandatory)][string]$Method,
        [Parameter(Mandatory)][string]$Path,
        $Body,
        [switch]$AllowNotFound
    )
    $uri = if ($Path -match '^https?://') { $Path } else { "https://api.github.com$Path" }
    $request = @{
        Method      = $Method
        Uri         = $uri
        Headers     = $script:ghHeaders
        ErrorAction = 'Stop'
    }
    if ($null -ne $Body) {
        $request.Body = ($Body | ConvertTo-Json -Depth 8)
        $request.ContentType = 'application/json; charset=utf-8'
    }
    try {
        return Invoke-RestMethod @request
    }
    catch {
        $status = 0
        if ($_.Exception.Response) { $status = [int]$_.Exception.Response.StatusCode }
        if ($AllowNotFound -and $status -eq 404) { return $null }
        $detail = $_.ErrorDetails.Message
        if ($detail) {
            throw "GitHub API $Method $Path 失败（HTTP $status）：$detail"
        }
        throw "GitHub API $Method $Path 失败（HTTP $status）：$($_.Exception.Message)"
    }
}

# ---------------------------------------------------------------------------
# 主流程
# ---------------------------------------------------------------------------

if (-not $SkipBuild) {
    Invoke-DebugBuild
}
else {
    Write-Step '跳过构建，使用现有最新 debug APK'
}

$apk = Get-LatestDebugApk
$repoInfo = Get-RepoInfo
$owner = $repoInfo.Owner
$repo = $repoInfo.Repo

$now = Get-Date
if ([string]::IsNullOrWhiteSpace($Tag)) {
    $Tag = "android-jpc-dev-$($now.ToString('yyyyMMdd-HHmmss'))"
}
$commitFull = (& git -C $repoRoot rev-parse HEAD).Trim()
$commitShort = $commitFull.Substring(0, [Math]::Min(7, $commitFull.Length))
$branch = (& git -C $repoRoot branch --show-current).Trim()
$statusLines = @(& git -C $repoRoot status --porcelain -- @dirtyPaths 2>$null)
$dirty = $statusLines.Count -gt 0
$sizeMb = [Math]::Round($apk.Length / 1MB, 1)

Write-Step "APK：$($apk.Name)（$sizeMb MB，$($apk.LastWriteTime.ToString('yyyy-MM-dd HH:mm:ss'))）"
Write-Step "仓库：$owner/$repo  Tag：$Tag  本地提交：$commitShort @ $branch（未提交改动：$dirty）"

# 先查已有 Release（目标 tag 与最新开发版，取上次构建的 commit 用于生成增量提交列表）
$release = $null
$latestDevRelease = $null
if (-not $DryRun) {
    $token = Resolve-GitHubToken -Explicit $Token
    $script:ghHeaders = @{
        Authorization          = "Bearer $token"
        Accept                 = 'application/vnd.github+json'
        'X-GitHub-Api-Version' = '2022-11-28'
        'User-Agent'           = 'NGA-Next-publish-dev'
    }
    $release = Invoke-GitHubApi -Method Get -Path "/repos/$owner/$repo/releases/tags/$Tag" -AllowNotFound
    $allReleases = @(Invoke-GitHubApi -Method Get -Path "/repos/$owner/$repo/releases?per_page=100")
}
else {
    # DryRun：公开仓库可匿名读；失败则按首次发布处理
    $script:ghHeaders = @{ Accept = 'application/vnd.github+json'; 'User-Agent' = 'NGA-Next-publish-dev' }
    try {
        $release = Invoke-GitHubApi -Method Get -Path "/repos/$owner/$repo/releases/tags/$Tag" -AllowNotFound
        $allReleases = @(Invoke-GitHubApi -Method Get -Path "/repos/$owner/$repo/releases?per_page=100")
    }
    catch {
        $release = $null
        $allReleases = @()
    }
}
$latestDevRelease = @($allReleases | Where-Object {
        $_.prerelease -and [string]$_.tag_name -match '^android-jpc-dev-\d{8}-\d{6}$'
    } | Sort-Object { [string]$_.tag_name } -Descending | Select-Object -First 1)
if (-not $latestDevRelease) {
    $latestDevRelease = @($allReleases | Where-Object { [string]$_.tag_name -eq 'android-jpc-dev' } | Select-Object -First 1)
}

$prevSha = $null
if ($latestDevRelease -and $latestDevRelease.body) {
    $m = [regex]::Match([string]$latestDevRelease.body, '<!--\s*dev-sha:\s*([0-9a-fA-F]{7,40})\s*-->')
    if ($m.Success) { $prevSha = $m.Groups[1].Value }
}

$bodyText = Get-BuildNotes -PreviousSha $prevSha -AssetName $AssetName -Branch $branch `
    -CommitShort $commitShort -CommitFull $commitFull -Dirty $dirty -DirtyCount $statusLines.Count `
    -SizeMb $sizeMb -Now $now

$title = "Android 开发版 $($now.ToString('yyyy-MM-dd HH:mm:ss'))"

Write-Host ''
Write-Host '---------- Release notes ----------'
Write-Host $bodyText
Write-Host '-----------------------------------'
Write-Host ''

if ($DryRun) {
    Write-Host "[DryRun] 目标 Release：tag=$Tag，资产=$AssetName，$(if ($release) { '更新已有 Release' } else { '新建预发布 Release' })"
    Write-Host '[DryRun] 未执行任何 GitHub 写入'
    exit 0
}

if ($release) {
    Write-Step "更新已有 Release（id=$($release.id)）"
    $null = Invoke-GitHubApi -Method Patch -Path "/repos/$owner/$repo/releases/$($release.id)" -Body @{
        name       = $title
        body       = $bodyText
        prerelease = $true
    }
    foreach ($asset in @($release.assets)) {
        if ($asset.name -like '*.apk') {
            $null = Invoke-GitHubApi -Method Delete -Path "/repos/$owner/$repo/releases/assets/$($asset.id)"
            Write-Host "    删除旧资产：$($asset.name)"
        }
    }
}
else {
    Write-Step "创建预发布 Release：$Tag"
    $release = Invoke-GitHubApi -Method Post -Path "/repos/$owner/$repo/releases" -Body @{
        tag_name   = $Tag
        name       = $title
        body       = $bodyText
        draft      = $false
        prerelease = $true
        make_latest = 'false'
    }
}

Write-Step "上传资产：$AssetName（$sizeMb MB）"
$uploadUrl = ([string]$release.upload_url) -replace '\{.*$', ''
$uploadUri = "${uploadUrl}?name=$([uri]::EscapeDataString($AssetName))"
$uploadHeaders = $script:ghHeaders.Clone()
$uploadHeaders['Content-Type'] = 'application/vnd.android.package-archive'
$asset = Invoke-RestMethod -Method Post -Uri $uploadUri -Headers $uploadHeaders -InFile $apk.FullName -ErrorAction Stop

# 上传后校验
$final = Invoke-GitHubApi -Method Get -Path "/repos/$owner/$repo/releases/tags/$Tag"
$uploaded = @($final.assets) | Where-Object { $_.name -eq $AssetName } | Select-Object -First 1
if (-not $uploaded) {
    throw "上传校验失败：Release 中找不到资产 $AssetName"
}
if ([int64]$uploaded.size -ne [int64]$apk.Length) {
    throw "上传校验失败：远端大小 $($uploaded.size) 与本地 $($apk.Length) 不一致"
}

Write-Host ''
Write-Host "开发版已发布：$($final.html_url)" -ForegroundColor Green
Write-Host "下载地址：$($uploaded.browser_download_url)"
Write-Host "资产大小：$($uploaded.size) 字节（已校验与本地一致）"

# 清理历史开发版：只保留最新 5 个时间戳 tag 的 Release 与 tag；同时清理旧固定标签 android-jpc-dev
$allReleasesAfter = @(Invoke-GitHubApi -Method Get -Path "/repos/$owner/$repo/releases?per_page=100")
$devTimestampReleases = @($allReleasesAfter | Where-Object {
        [string]$_.tag_name -match '^android-jpc-dev-\d{8}-\d{6}$'
    } | Sort-Object { [string]$_.tag_name } -Descending)
$keepTags = @($devTimestampReleases | Select-Object -First 5 | ForEach-Object { [string]$_.tag_name })
if ($keepTags -notcontains $Tag) {
    # 目标 tag 不在最新 5 个内时也保留本次刚发布的 tag，避免刚发完就被清理
    $keepTags = @($Tag) + @($keepTags | Where-Object { $_ -ne $Tag } | Select-Object -First 4)
}
foreach ($old in $devTimestampReleases) {
    $oldTag = [string]$old.tag_name
    if ($keepTags -contains $oldTag) { continue }
    Write-Step "清理旧开发版：$oldTag"
    $null = Invoke-GitHubApi -Method Delete -Path "/repos/$owner/$repo/releases/$($old.id)"
    try {
        $null = Invoke-GitHubApi -Method Delete -Path "/repos/$owner/$repo/git/refs/tags/$oldTag"
    }
    catch {
        Write-Host "    标签 $oldTag 可能已被清理：$($_.Exception.Message)"
    }
}
foreach ($legacy in @($allReleasesAfter | Where-Object { [string]$_.tag_name -eq 'android-jpc-dev' })) {
    Write-Step "清理旧固定开发版：android-jpc-dev"
    $null = Invoke-GitHubApi -Method Delete -Path "/repos/$owner/$repo/releases/$($legacy.id)"
    try {
        $null = Invoke-GitHubApi -Method Delete -Path "/repos/$owner/$repo/git/refs/tags/android-jpc-dev"
    }
    catch {
        Write-Host "    旧固定标签可能已被清理：$($_.Exception.Message)"
    }
}