@echo off
setlocal
chcp 65001 >nul
cd /d "%~dp0"

where docker >nul 2>nul
if errorlevel 1 (
    echo [ERROR] docker not found in PATH. Install Docker Desktop first.
    exit /b 1
)

if not exist ".env" (
    copy /y ".env.example" ".env" >nul
    echo [INFO] created .env from .env.example
)

docker compose -f compose.yaml up -d --build
set "RC=%ERRORLEVEL%"
echo.
if not "%RC%"=="0" (
    echo [ERROR] docker compose up failed, exit code %RC%.
) else (
    echo [OK] container started. Open http://127.0.0.1:20635/ after healthy.
)
if "%~1"=="" pause
exit /b %RC%
