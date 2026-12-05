@echo off
REM Backend rollback: swap /opt/yql/app.jar <-> app.jar.bak and restart ai-device-app
chcp 65001 >nul
cd /d "%~dp0"
powershell -NoProfile -ExecutionPolicy Bypass -File "%~dp0rollback-backend.ps1" %*
echo.
if %errorlevel% neq 0 (echo [FAILED] exit=%errorlevel%) else (echo [OK])
pause
