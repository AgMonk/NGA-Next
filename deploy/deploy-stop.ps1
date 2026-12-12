#requires -Version 5.1
<#
.SYNOPSIS
    停止 deploy-auto.ps1 启动的 nginx。

.EXAMPLE
    powershell -ExecutionPolicy Bypass -File .\deploy-stop.ps1

.EXAMPLE
    .\deploy-stop.ps1 -InstallDir D:\NGA-Next\deploy\runtime
#>
[CmdletBinding()]
param(
    [string]$InstallDir = (Join-Path $PSScriptRoot 'runtime')
)

$ErrorActionPreference = 'Stop'
$nginxDir = Join-Path $InstallDir 'nginx'
$nginxExe = Join-Path $nginxDir 'nginx.exe'

if (-not (Test-Path -LiteralPath $nginxExe)) {
    Write-Host "未找到 nginx：$nginxExe" -ForegroundColor Yellow
    exit 0
}

Push-Location $nginxDir
try {
    & $nginxExe -s quit 2>$null | Out-Null
    Write-Host "已发送停止指令：$nginxDir" -ForegroundColor Green
}
catch {
    Write-Warning "nginx -s quit 失败：$($_.Exception.Message)"
}
finally {
    Pop-Location
}

Start-Sleep -Seconds 1

$pidFile = Join-Path $nginxDir 'logs\nginx.pid'
if (Test-Path -LiteralPath $pidFile) {
    $nginxPid = 0
    [void][int]::TryParse((Get-Content -LiteralPath $pidFile -ErrorAction SilentlyContinue | Select-Object -First 1), [ref]$nginxPid)
    if ($nginxPid -gt 0) {
        $proc = Get-Process -Id $nginxPid -ErrorAction SilentlyContinue
        if ($proc -and $proc.ProcessName -eq 'nginx') {
            Write-Warning "nginx 仍在运行（PID $nginxPid），强制结束。"
            Stop-Process -Id $nginxPid -Force
        }
    }
}

Write-Host "停止流程结束。"
exit 0
