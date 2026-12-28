#requires -Version 5.1
<#
.SYNOPSIS
    生成 NGA-Next Windows 安装包（仅含安装脚本）。

.DESCRIPTION
    从 install.ps1.template 生成 install.ps1，并把 deploy/config 下的
    nginx 配置模板以 Base64 形式嵌入脚本。压缩包只包含：
      install.bat
      install.ps1

    安装器运行时再下载 nginx 和最新 Web Release，因此安装包不包含
    nginx、前端静态文件或独立 config 目录。

.EXAMPLE
    .\build-installer.ps1

.EXAMPLE
    .\build-installer.ps1 -OutputDir ..\..\release
#>
[CmdletBinding()]
param(
    [string]$OutputDir = (Join-Path $PSScriptRoot 'out')
)

$ErrorActionPreference = 'Stop'

$installerDir = $PSScriptRoot
$deployDir = Split-Path -Parent $installerDir
$configDir = Join-Path $deployDir 'config'
$templatePath = Join-Path $installerDir 'install.ps1.template'
$installBat = Join-Path $installerDir 'install.bat'
$generatedPs1 = Join-Path $installerDir 'install.ps1'
$normalizedBat = Join-Path ([IO.Path]::GetTempPath()) ("nga-install-{0}.bat" -f [Guid]::NewGuid().ToString('N'))

$configFiles = @{
    'nginx.windows.conf.template' = '__CFG_NGINX_WINDOWS_CONF_TEMPLATE__'
    'server.conf.template'         = '__CFG_SERVER_CONF_TEMPLATE__'
    'upstreams.bypass.conf'        = '__CFG_UPSTREAMS_BYPASS_CONF__'
    'upstreams.direct.conf'        = '__CFG_UPSTREAMS_DIRECT_CONF__'
    'edge-ip-web.inc'              = '__CFG_EDGE_IP_WEB_INC__'
    'edge-ip-img.inc'              = '__CFG_EDGE_IP_IMG_INC__'
    'edge-ip-res.inc'              = '__CFG_EDGE_IP_RES_INC__'
}

foreach ($required in @($templatePath, $installBat)) {
    if (-not (Test-Path -LiteralPath $required)) {
        throw "缺少安装器文件：$required"
    }
}

$text = Get-Content -LiteralPath $templatePath -Raw -Encoding UTF8
foreach ($name in $configFiles.Keys) {
    $source = Join-Path $configDir $name
    if (-not (Test-Path -LiteralPath $source)) {
        throw "缺少配置模板：$source"
    }
    $bytes = [IO.File]::ReadAllBytes($source)
    $base64 = [Convert]::ToBase64String($bytes)
    $token = $configFiles[$name]
    if (-not $text.Contains($token)) {
        throw "模板中找不到占位符：$token"
    }
    $text = $text.Replace($token, $base64)
}

if ($text -match '__CFG_[A-Z0-9_]+__') {
    throw '仍有未替换的配置占位符，请检查 install.ps1.template。'
}

# Windows PowerShell 5.1 读取无 BOM 的 UTF-8 脚本时可能把中文当成 ANSI，
# 因此生成的 install.ps1 固定写 UTF-8 BOM。
$utf8Bom = New-Object System.Text.UTF8Encoding($true)
[IO.File]::WriteAllText($generatedPs1, $text, $utf8Bom)

# git 在 Linux runner 上可能把 install.bat 检出为 LF；cmd.exe 对 LF 批处理
# 兼容性很差，因此打包前单独生成一个 CRLF 副本，压缩包里仍叫 install.bat。
$batText = Get-Content -LiteralPath $installBat -Raw -Encoding UTF8
$batText = $batText -replace "`r?`n", "`r`n"
$batUtf8 = New-Object System.Text.UTF8Encoding($false)
[IO.File]::WriteAllText($normalizedBat, $batText, $batUtf8)

New-Item -ItemType Directory -Path $OutputDir -Force | Out-Null
$zipPath = Join-Path $OutputDir 'NGA-Next-Installer.zip'
if (Test-Path -LiteralPath $zipPath) {
    Remove-Item -LiteralPath $zipPath -Force
}

# 用 ZipFile 直接写两个根级文件，避免 Compress-Archive 在不同平台上
# 产生目录条目或路径分隔符差异。
Add-Type -AssemblyName System.IO.Compression.FileSystem
$archive = [System.IO.Compression.ZipFile]::Open(
    $zipPath,
    [System.IO.Compression.ZipArchiveMode]::Create
)
try {
    [void][System.IO.Compression.ZipFileExtensions]::CreateEntryFromFile(
        $archive, $normalizedBat, 'install.bat'
    )
    [void][System.IO.Compression.ZipFileExtensions]::CreateEntryFromFile(
        $archive, $generatedPs1, 'install.ps1'
    )
}
finally {
    $archive.Dispose()
    if (Test-Path -LiteralPath $normalizedBat) {
        Remove-Item -LiteralPath $normalizedBat -Force -ErrorAction SilentlyContinue
    }
}

$hash = (Get-FileHash -LiteralPath $zipPath -Algorithm SHA256).Hash
$size = (Get-Item -LiteralPath $zipPath).Length

Write-Host '安装包已生成：' -ForegroundColor Green
Write-Host "  文件：$zipPath"
Write-Host "  大小：$size 字节"
Write-Host "  SHA256：$hash"
Write-Host '  内容：install.bat、install.ps1（配置模板已内嵌，无独立 payload）'
