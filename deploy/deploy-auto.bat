@echo off
setlocal
chcp 65001 >nul
cd /d "%~dp0"

powershell -NoProfile -ExecutionPolicy Bypass -File "%~dp0deploy-auto.ps1" %*
set "RC=%ERRORLEVEL%"

echo.
if not "%RC%"=="0" (
    echo [ERROR] deploy failed, exit code %RC%.
) else (
    echo [OK] deploy finished.
)

rem Keep the window open when double-clicked without arguments.
if "%~1"=="" pause
exit /b %RC%
