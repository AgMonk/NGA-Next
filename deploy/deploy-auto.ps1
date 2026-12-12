#requires -Version 5.1
<#
.SYNOPSIS
    NGA-WEB-VITE Windows 自动部署：下载 nginx + 下载 GitHub Release 前端包 + 渲染配置 + 启动。

.DESCRIPTION
    默认安装到 deploy/runtime，完全自包含，不会动系统里的其他 nginx：
      deploy/runtime/nginx/    nginx 程序与配置
      deploy/runtime/www/      前端静态文件（Release 包内容）
      deploy/runtime/tmp/      下载与解压临时目录

    默认从 GitHub Releases 选择最新的 web-* 版本（资产 NGA-Next-Web-*.zip）。
    如果 API 被限流或需要固定版本，可用 -ReleaseVersion 或 -ReleaseAssetUrl。

.EXAMPLE
    powershell -ExecutionPolicy Bypass -File .\deploy-auto.ps1

.EXAMPLE
    .\deploy-auto.ps1 -Port 8080 -UpstreamMode direct

.EXAMPLE
    .\deploy-auto.ps1 -ReleaseVersion 0.1.0 -Force
#>
[CmdletBinding()]
param(
    [string]$InstallDir = (Join-Path $PSScriptRoot 'runtime'),
    [ValidateRange(1, 65535)]
    [int]$Port = 20635,
    [string]$NginxVersion = '1.28.0',
    [string]$NginxUrl = '',
    [ValidateSet('bypass', 'direct')]
    [string]$UpstreamMode = 'bypass',
    [string]$ReleaseVersion = '',
    [string]$ReleaseAssetUrl = '',
    [string]$GitHubRepo = 'AgMonk/NGA-Next',
    [switch]$Force,
    [switch]$NoStart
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

    $headers = @{
        'User-Agent' = 'NGA-Next-Deploy'
        'Accept'     = 'application/vnd.github+json'
    }

    if ($ReleaseVersion) {
        $tag = $ReleaseVersion.Trim()
        if (-not $tag.StartsWith('web-')) { $tag = "web-$tag" }
        Write-Host "    查询 Release：$tag"
        $release = Invoke-RestMethod -Uri "https://api.github.com/repos/$GitHubRepo/releases/tags/$tag" -Headers $headers -TimeoutSec 60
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
    $releases = @(Invoke-RestMethod -Uri "https://api.github.com/repos/$GitHubRepo/releases?per_page=30" -Headers $headers -TimeoutSec 60)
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

# ---------------------------------------------------------------------------
Write-Host "NGA-WEB-VITE 自动部署" -ForegroundColor Green
Write-Host "  安装目录 : $InstallDir"
Write-Host "  监听端口 : $Port"
Write-Host "  上游模式 : $UpstreamMode"
Write-Host "  nginx    : $NginxVersion"

$repoRoot = Split-Path -Parent $PSScriptRoot
if (-not (Test-Path -LiteralPath (Join-Path $repoRoot 'NGA-WEB-VITE\package.json'))) {
    throw "deploy 目录必须位于 NGA-Next 仓库根目录下。当前推断的仓库根：$repoRoot"
}

$templateDir = Join-Path $PSScriptRoot 'nginx'
foreach ($required in @('nginx.windows.conf.template', 'server.conf.template', 'upstreams.bypass.conf', 'upstreams.direct.conf')) {
    if (-not (Test-Path -LiteralPath (Join-Path $templateDir $required))) {
        throw "缺少部署模板：deploy\nginx\$required"
    }
}

$nginxDir = Join-Path $InstallDir 'nginx'
$wwwDir = Join-Path $InstallDir 'www'
$tmpDir = Join-Path $InstallDir 'tmp'
foreach ($dir in @($InstallDir, $tmpDir)) {
    New-Item -ItemType Directory -Path $dir -Force | Out-Null
}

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
try {
    Get-Download -Uri $release.Url -OutFile $releaseZip
}
catch {
    if (-not $release.ApiUrl) { throw }
    Write-Warning "Release 资产直连下载失败，改走 GitHub API 资产地址。"
    Get-Download -Uri $release.ApiUrl -OutFile $releaseZip -Headers @{
        'User-Agent' = 'NGA-Next-Deploy'
        'Accept'     = 'application/octet-stream'
    }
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
Render-Template -Template (Join-Path $templateDir 'server.conf.template') `
    -Output (Join-Path $confDir 'server.conf.inc') `
    -Tokens @{
        '__LISTEN_PORT__' = [string]$Port
        '__WEB_ROOT__'    = $webRoot
    }
Render-Template -Template (Join-Path $templateDir 'nginx.windows.conf.template') `
    -Output (Join-Path $confDir 'nginx.conf') `
    -Tokens @{
        '__UPSTREAM_INCLUDE__' = "upstreams.$UpstreamMode.conf"
    }

foreach ($name in @('upstreams.bypass.conf', 'upstreams.direct.conf', 'edge-ip-web.inc', 'edge-ip-img.inc', 'edge-ip-res.inc')) {
    Copy-Item -LiteralPath (Join-Path $templateDir $name) -Destination (Join-Path $confDir $name) -Force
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
