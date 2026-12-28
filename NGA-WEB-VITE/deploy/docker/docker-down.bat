@echo off
setlocal
chcp 65001 >nul
cd /d "%~dp0"

docker compose -f compose.yaml down
set "RC=%ERRORLEVEL%"
echo.
if not "%RC%"=="0" (
    echo [ERROR] docker compose down failed, exit code %RC%.
) else (
    echo [OK] container stopped.
)
if "%~1"=="" pause
exit /b %RC%
