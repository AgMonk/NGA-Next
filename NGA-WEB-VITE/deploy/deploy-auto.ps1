#requires -Version 5.1
<#
.SYNOPSIS
    NGA-WEB-VITE Windows 自动部署：下载 nginx + 下载 GitHub Release 前端包 + 渲染配置 + 启动。

.DESCRIPTION
    脚本位于 NGA-WEB-VITE/deploy。默认把 nginx / www / tmp 直接安装在脚本所在目录：
      deploy/nginx/    nginx 程序与配置
      deploy/www/      前端静态文件
      deploy/tmp/      下载与解压临时目录

    默认通过 https://v4.gh-proxy.org/ 访问 GitHub；代理失败会自动回退 GitHub 直连。
    不带参数运行时，会依次询问安装目录、端口、上游模式和 Release 版本。

.EXAMPLE
    powershell -ExecutionPolicy Bypass -File .\deploy-auto.ps1

.EXAMPLE
    .\deploy-auto.ps1 -Port 8080 -UpstreamMode direct -NonInteractive

.EXAMPLE
    .\deploy-auto.ps1 -ReleaseVersion 0.1.0 -Force
#>
[CmdletBinding()]
param(
    [string]$InstallDir = $PSScriptRoot,
    [ValidateRange(1, 65535)]
    [int]$Port = 20635,
    [string]$NginxVersion = '1.28.0',
    [string]$NginxUrl = '',
    [ValidateSet('bypass', 'direct')]
    [string]$UpstreamMode = 'bypass',
    [string]$ReleaseVersion = '',
    [string]$ReleaseAssetUrl = '',
    [string]$GitHubRepo = 'AgMonk/NGA-Next',
    [string]$GitHubProxy = 'https://v4.gh-proxy.org/',
    [switch]$NoGitHubProxy,
    [switch]$Force,
    [switch]$NoStart,
    [switch]$NonInteractive
)

$ErrorActionPreference = 'Stop'
$ProgressPreference = 'SilentlyContinue'
[Net.ServicePointManager]::SecurityProtocol = [Net.SecurityProtocolType]::Tls12

function Write-Step {
    param([string]$Message)
    Write-Host "`n==> $Message" -ForegroundColor Cyan
}

function Get-Download {
    param(
        [Parameter(Mandatory)][string]$Uri,
        [Parameter(Mandatory)][string]$OutFile,
        [hashtable]$Headers
    )
    $lastError = $null
    for ($attempt = 1; $attempt -le 3; $attempt++) {
        try {
            if (Test-Path -LiteralPath $OutFile) {
                Remove-Item -LiteralPath $OutFile -Force
            }
            Write-Host "    下载 $Uri"
            $request = @{
                Uri             = $Uri
                OutFile         = $OutFile
                UseBasicParsing = $true
                TimeoutSec      = 300
            }
            if ($Headers) { $request.Headers = $Headers }
            Invoke-WebRequest @request
            return
        }
        catch {
            $lastError = $_
            if ($attempt -lt 3) {
                $delay = 2 * $attempt
                Write-Warning "    第 $attempt 次下载失败，${delay}s 后重试：$($_.Exception.Message)"
                Start-Sleep -Seconds $delay
            }
        }
    }
    throw "下载失败（已重试 3 次）：$Uri`n$($lastError.Exception.Message)"
}

function Get-GitHubProxyUrl {
    param([Parameter(Mandatory)][string]$Uri)
    if ($NoGitHubProxy -or [string]::IsNullOrWhiteSpace($GitHubProxy)) {
        return $Uri
    }
    $prefix = $GitHubProxy.Trim()
    if (-not $prefix.EndsWith('/')) { $prefix += '/' }
    if ($Uri.StartsWith($prefix, [StringComparison]::OrdinalIgnoreCase)) {
        return $Uri
    }
    return $prefix + $Uri
}

function Invoke-GitHubApi {
    param([Parameter(Mandatory)][string]$Path)
    $headers = @{
        'User-Agent' = 'NGA-Next-Deploy'
        'Accept'     = 'application/vnd.github+json'
    }
    $direct = "https://api.github.com$Path"
    $proxied = Get-GitHubProxyUrl $direct
    $urls = @()
    if ($proxied -ne $direct) { $urls += $proxied }
    $urls += $direct

    $lastError = $null
    foreach ($uri in ($urls | Select-Object -Unique)) {
        try {
            return Invoke-RestMethod -Uri $uri -Headers $headers -TimeoutSec 60
        }
        catch {
            $lastError = $_
            Write-Warning "GitHub API 请求失败（$uri）：$($_.Exception.Message)"
        }
    }
    throw "GitHub API 请求失败：$($lastError.Exception.Message)"
}

function Render-Template {
    param(
        [Parameter(Mandatory)][string]$Template,
        [Parameter(Mandatory)][string]$Output,
        [Parameter(Mandatory)][hashtable]$Tokens
    )
    $text = Get-Content -LiteralPath $Template -Raw -Encoding UTF8
    foreach ($key in $Tokens.Keys) {
        $text = $text.Replace($key, [string]$Tokens[$key])
    }
    # nginx 不接受 UTF-8 BOM，必须无 BOM 写出
    $utf8NoBom = New-Object System.Text.UTF8Encoding($false)
    [IO.File]::WriteAllText($Output, $text, $utf8NoBom)
}

function Stop-Nginx {
    param([string]$Prefix)
    $exe = Join-Path $Prefix 'nginx.exe'
    if (-not (Test-Path -LiteralPath $exe)) { return }

    Push-Location $Prefix
    try {
        & $exe -s quit 2>$null | Out-Null
    }
    catch {
        # 未运行时 nginx 会返回非零；继续尝试按 pid 兜底
    }
    finally {
        Pop-Location
    }
    Start-Sleep -Seconds 1

    $pidFile = Join-Path $Prefix 'logs\nginx.pid'
    if (Test-Path -LiteralPath $pidFile) {
        $nginxPid = 0
        [void][int]::TryParse((Get-Content -LiteralPath $pidFile -ErrorAction SilentlyContinue | Select-Object -First 1), [ref]$nginxPid)
        if ($nginxPid -gt 0) {
            $proc = Get-Process -Id $nginxPid -ErrorAction SilentlyContinue
            if ($proc -and $proc.ProcessName -eq 'nginx') {
                Stop-Process -Id $nginxPid -Force -ErrorAction SilentlyContinue
                Start-Sleep -Seconds 1
            }
        }
    }
}

function Resolve-Release {
    if ($ReleaseAssetUrl) {
        $assetName = [IO.Path]::GetFileName(([Uri]$ReleaseAssetUrl).AbsolutePath)
        if ($assetName -notlike '*.zip') {
            throw "-ReleaseAssetUrl 必须指向一个 .zip 资产：$ReleaseAssetUrl"
        }
        return [pscustomobject]@{
            Tag    = 'direct-url'
            Name   = $assetName
            Url    = $ReleaseAssetUrl
            ApiUrl = ''
            Source = 'direct'
        }
    }

    if ($ReleaseVersion) {
        $tag = $ReleaseVersion.Trim()
        if (-not $tag.StartsWith('web-')) { $tag = "web-$tag" }
        Write-Host "    查询 Release：$tag"
        $release = Invoke-GitHubApi "/repos/$GitHubRepo/releases/tags/$tag"
        $asset = $release.assets | Where-Object { $_.name -like 'NGA-Next-Web-*.zip' } | Select-Object -First 1
        if (-not $asset) { throw "Release $tag 中没有 NGA-Next-Web-*.zip 资产。" }
        return [pscustomobject]@{
            Tag    = $release.tag_name
            Name   = $asset.name
            Url    = $asset.browser_download_url
            ApiUrl = $asset.url
            Source = 'tag'
        }
    }

    Write-Host "    查询最新 web-* Release：$GitHubRepo"
    $releases = @(Invoke-GitHubApi "/repos/$GitHubRepo/releases?per_page=30")
    foreach ($release in $releases) {
        if ($release.tag_name -notlike 'web-*') { continue }
        if ($release.draft) { continue }
        $asset = $release.assets | Where-Object { $_.name -like 'NGA-Next-Web-*.zip' } | Select-Object -First 1
        if ($asset) {
            return [pscustomobject]@{
                Tag    = $release.tag_name
                Name   = $asset.name
                Url    = $asset.browser_download_url
                ApiUrl = $asset.url
                Source = 'latest'
            }
        }
    }
    throw "没有找到含 NGA-Next-Web-*.zip 的 web-* Release。请先运行 web-vite-release 工作流，或改用 -ReleaseAssetUrl。"
}

function Read-Default {
    param(
        [Parameter(Mandatory)][string]$Prompt,
        [Parameter(Mandatory)][string]$Default
    )
    $value = Read-Host "$Prompt（默认：$Default，直接回车使用默认）"
    if ([string]::IsNullOrWhiteSpace($value)) { return $Default }
    return $value.Trim()
}

function Read-Port {
    param([Parameter(Mandatory)][int]$Default)
    while ($true) {
        $value = Read-Host "监听端口（默认：$Default，直接回车使用默认）"
        if ([string]::IsNullOrWhiteSpace($value)) { return $Default }
        $portValue = 0
        if ([int]::TryParse($value.Trim(), [ref]$portValue) -and $portValue -ge 1 -and $portValue -le 65535) {
            return $portValue
        }
        Write-Warning "端口必须是 1-65535 的整数。"
    }
}

# ---------------------------------------------------------------------------
# 交互式参数：双击 bat / 不带参数运行时可手动确认安装位置与端口。
# 自动化调用请加 -NonInteractive，或显式传入参数。
# ---------------------------------------------------------------------------
$canPrompt = (-not $NonInteractive) -and [Environment]::UserInteractive
if ($canPrompt) {
    Write-Host "NGA-WEB-VITE 自动部署（直接回车使用默认值）" -ForegroundColor Green
    if (-not $PSBoundParameters.ContainsKey('InstallDir')) {
        $InstallDir = Read-Default '安装目录' $InstallDir
    }
    if (-not $PSBoundParameters.ContainsKey('Port')) {
        $Port = Read-Port $Port
    }
    if (-not $PSBoundParameters.ContainsKey('UpstreamMode')) {
        while ($true) {
            $value = Read-Host "上游模式 bypass/direct（默认：bypass，直接回车使用默认）"
            if ([string]::IsNullOrWhiteSpace($value)) { $UpstreamMode = 'bypass'; break }
            $value = $value.Trim().ToLowerInvariant()
            if ($value -in @('bypass', 'direct')) { $UpstreamMode = $value; break }
            Write-Warning "只能输入 bypass 或 direct。"
        }
    }
    if (-not $PSBoundParameters.ContainsKey('ReleaseVersion')) {
        $value = Read-Host 'Release 版本（留空=最新 web-*，直接回车使用默认）'
        if (-not [string]::IsNullOrWhiteSpace($value)) { $ReleaseVersion = $value.Trim() }
    }
}

if (-not [IO.Path]::IsPathRooted($InstallDir)) {
    $InstallDir = Join-Path (Get-Location).Path $InstallDir
}
$InstallDir = [IO.Path]::GetFullPath($InstallDir)

$moduleRoot = Split-Path -Parent $PSScriptRoot
if (-not (Test-Path -LiteralPath (Join-Path $moduleRoot 'package.json'))) {
    throw "deploy 必须位于 NGA-WEB-VITE/deploy 下。当前推断的模块根：$moduleRoot"
}

$configDir = Join-Path $PSScriptRoot 'config'
foreach ($required in @('nginx.windows.conf.template', 'server.conf.template', 'upstreams.bypass.conf', 'upstreams.direct.conf')) {
    if (-not (Test-Path -LiteralPath (Join-Path $configDir $required))) {
        throw "缺少部署配置：deploy\config\$required"
    }
}

$nginxDir = Join-Path $InstallDir 'nginx'
$wwwDir = Join-Path $InstallDir 'www'
$tmpDir = Join-Path $InstallDir 'tmp'
foreach ($dir in @($InstallDir, $tmpDir)) {
    New-Item -ItemType Directory -Path $dir -Force | Out-Null
}

Write-Host "`nNGA-WEB-VITE 自动部署" -ForegroundColor Green
Write-Host "  安装目录 : $InstallDir"
Write-Host "  监听端口 : $Port"
Write-Host "  上游模式 : $UpstreamMode"
Write-Host "  nginx    : $NginxVersion"
Write-Host "  GitHub   : $(if ($NoGitHubProxy) { '直连' } else { $GitHubProxy })"

# ---------------------------------------------------------------------------
Write-Step '1/4 准备 nginx'
$nginxExe = Join-Path $nginxDir 'nginx.exe'
if ((Test-Path -LiteralPath $nginxExe) -and -not $Force) {
    Write-Host "    已存在，跳过下载：$nginxDir"
}
else {
    if (-not $NginxUrl) {
        $NginxUrl = "https://nginx.org/download/nginx-$NginxVersion.zip"
    }
    $nginxZip = Join-Path $tmpDir "nginx-$NginxVersion.zip"
    Get-Download -Uri $NginxUrl -OutFile $nginxZip

    $extractDir = Join-Path $tmpDir "nginx-$NginxVersion"
    if (Test-Path -LiteralPath $extractDir) {
        Remove-Item -LiteralPath $extractDir -Recurse -Force
    }
    Expand-Archive -LiteralPath $nginxZip -DestinationPath $tmpDir -Force
    $sourceDir = Join-Path $tmpDir "nginx-$NginxVersion"
    if (-not (Test-Path -LiteralPath (Join-Path $sourceDir 'nginx.exe'))) {
        throw "nginx 压缩包结构不符合预期，未找到 nginx-$NginxVersion\nginx.exe"
    }

    if (Test-Path -LiteralPath $nginxDir) {
        Stop-Nginx -Prefix $nginxDir
        $backup = "$nginxDir.bak-$(Get-Date -Format yyyyMMddHHmmss)"
        Write-Host "    备份旧 nginx 到：$backup"
        Move-Item -LiteralPath $nginxDir -Destination $backup
    }
    Move-Item -LiteralPath $sourceDir -Destination $nginxDir
    Write-Host "    已安装：$nginxDir"
}

# ---------------------------------------------------------------------------
Write-Step '2/4 下载前端 Release'
$release = Resolve-Release
Write-Host "    版本：$($release.Tag)"
Write-Host "    资产：$($release.Name)"
$releaseZip = Join-Path $tmpDir $release.Name

$downloaded = $false
$lastDownloadError = $null
$downloadUrls = @()
$proxiedRelease = Get-GitHubProxyUrl $release.Url
if ($proxiedRelease -ne $release.Url) { $downloadUrls += $proxiedRelease }
$downloadUrls += $release.Url
foreach ($uri in ($downloadUrls | Select-Object -Unique)) {
    try {
        Get-Download -Uri $uri -OutFile $releaseZip
        $downloaded = $true
        break
    }
    catch {
        $lastDownloadError = $_
        Write-Warning "Release 下载失败，尝试下一个地址：$uri"
    }
}

if (-not $downloaded -and $release.ApiUrl) {
    $apiHeaders = @{
        'User-Agent' = 'NGA-Next-Deploy'
        'Accept'     = 'application/octet-stream'
    }
    $apiUrls = @()
    $proxiedApi = Get-GitHubProxyUrl $release.ApiUrl
    if ($proxiedApi -ne $release.ApiUrl) { $apiUrls += $proxiedApi }
    $apiUrls += $release.ApiUrl
    foreach ($uri in ($apiUrls | Select-Object -Unique)) {
        try {
            Get-Download -Uri $uri -OutFile $releaseZip -Headers $apiHeaders
            $downloaded = $true
            break
        }
        catch {
            $lastDownloadError = $_
            Write-Warning "Release API 资产下载失败，尝试下一个地址：$uri"
        }
    }
}

if (-not $downloaded) {
    throw "Release 下载失败：$($lastDownloadError.Exception.Message)"
}

$stageDir = Join-Path $InstallDir 'www.new'
if (Test-Path -LiteralPath $stageDir) {
    Remove-Item -LiteralPath $stageDir -Recurse -Force
}
Expand-Archive -LiteralPath $releaseZip -DestinationPath $stageDir -Force

# Release 包正常是 dist 根层；兼容外面多包一层目录的情况
$stageRoot = $stageDir
if (-not (Test-Path -LiteralPath (Join-Path $stageRoot 'index.html'))) {
    $inner = Get-ChildItem -LiteralPath $stageDir -Directory |
        Where-Object { Test-Path -LiteralPath (Join-Path $_.FullName 'index.html') } |
        Select-Object -First 1
    if ($inner) {
        $stageRoot = $inner.FullName
    }
    else {
        throw "Release 包解压后没有 index.html：$releaseZip"
    }
}

# ---------------------------------------------------------------------------
Write-Step '3/4 安装配置并切换静态文件'
Stop-Nginx -Prefix $nginxDir

$confDir = Join-Path $nginxDir 'conf'
New-Item -ItemType Directory -Path $confDir -Force | Out-Null

$webRoot = '"' + ($wwwDir -replace '\\', '/') + '"'
Render-Template -Template (Join-Path $configDir 'server.conf.template') `
    -Output (Join-Path $confDir 'server.conf.inc') `
    -Tokens @{
        '__LISTEN_PORT__' = [string]$Port
        '__WEB_ROOT__'    = $webRoot
    }
Render-Template -Template (Join-Path $configDir 'nginx.windows.conf.template') `
    -Output (Join-Path $confDir 'nginx.conf') `
    -Tokens @{
        '__UPSTREAM_INCLUDE__' = "upstreams.$UpstreamMode.conf"
    }

foreach ($name in @('upstreams.bypass.conf', 'upstreams.direct.conf', 'edge-ip-web.inc', 'edge-ip-img.inc', 'edge-ip-res.inc')) {
    Copy-Item -LiteralPath (Join-Path $configDir $name) -Destination (Join-Path $confDir $name) -Force
}

if (Test-Path -LiteralPath $wwwDir) {
    $wwwBackup = "$wwwDir.bak-$(Get-Date -Format yyyyMMddHHmmss)"
    Write-Host "    备份旧前端到：$wwwBackup"
    Move-Item -LiteralPath $wwwDir -Destination $wwwBackup
}
Move-Item -LiteralPath $stageRoot -Destination $wwwDir
if (Test-Path -LiteralPath $stageDir) {
    Remove-Item -LiteralPath $stageDir -Recurse -Force -ErrorAction SilentlyContinue
}

# ---------------------------------------------------------------------------
Write-Step '4/4 校验并启动'
Push-Location $nginxDir
try {
    & $nginxExe -t
    if ($LASTEXITCODE -ne 0) {
        throw "nginx 配置校验失败，请查看上方输出与 $nginxDir\logs\error-nga-web.log"
    }
}
finally {
    Pop-Location
}

if ($NoStart) {
    Write-Host "`n配置已就绪；按 -NoStart 要求未启动。" -ForegroundColor Yellow
    Write-Host "启动：cd `"$nginxDir`"; Start-Process .\nginx.exe"
}
else {
    # nginx.exe 是控制台程序；直接 & 调用会让 PowerShell 一直等它退出。
    # 必须用 Start-Process 让 master 进程后台驻留。
    $nginxProc = Start-Process -FilePath $nginxExe `
        -WorkingDirectory $nginxDir `
        -WindowStyle Hidden `
        -PassThru
    Start-Sleep -Seconds 1
    if ($nginxProc.HasExited -and $nginxProc.ExitCode -ne 0) {
        throw "nginx 启动失败（exit $($nginxProc.ExitCode)），请查看 $nginxDir\logs\error-nga-web.log"
    }

    $healthy = $false
    for ($i = 0; $i -lt 20; $i++) {
        try {
            $resp = Invoke-WebRequest -Uri "http://127.0.0.1:$Port/__nga_health" -UseBasicParsing -TimeoutSec 3
            if ($resp.StatusCode -eq 200 -and $resp.Content -match 'proxy ok') {
                $healthy = $true
                break
            }
        }
        catch {
            Start-Sleep -Milliseconds 500
        }
    }

    if (-not $healthy) {
        throw "nginx 已启动，但健康检查失败：http://127.0.0.1:$Port/__nga_health（查看 $nginxDir\logs\error-nga-web.log）"
    }

    Write-Host "`n部署完成" -ForegroundColor Green
    Write-Host "  入口      : http://127.0.0.1:$Port/"
    Write-Host "  健康检查  : http://127.0.0.1:$Port/__nga_health"
    Write-Host "  nginx 前缀: $nginxDir"
    Write-Host "  前端目录  : $wwwDir"
    Write-Host "  前端版本  : $($release.Tag) / $($release.Name)"
    Write-Host "  上游模式  : $UpstreamMode"
    Write-Host "`n停止：powershell -ExecutionPolicy Bypass -File .\deploy-stop.ps1 -InstallDir `"$InstallDir`""
}
