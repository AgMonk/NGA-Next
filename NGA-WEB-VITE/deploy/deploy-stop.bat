@echo off
setlocal
chcp 65001 >nul
cd /d "%~dp0"

powershell -NoProfile -ExecutionPolicy Bypass -File "%~dp0deploy-stop.ps1" %*
set "RC=%ERRORLEVEL%"

echo.
if not "%RC%"=="0" (
    echo [ERROR] stop failed, exit code %RC%.
) else (
    echo [OK] stop finished.
)

if "%~1"=="" pause
exit /b %RC%
