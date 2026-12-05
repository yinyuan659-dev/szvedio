@echo off
REM Admin panel: npm run build -> upload dist -> /opt/yql/www/admin (port 10001)
REM Usage: deploy-admin.bat            (build + deploy)
REM        deploy-admin.bat -SkipBuild (deploy existing dist\)
chcp 65001 >nul
cd /d "%~dp0"
powershell -NoProfile -ExecutionPolicy Bypass -File "%~dp0deploy-panel.ps1" -Which admin %*
echo.
if %errorlevel% neq 0 (echo [FAILED] exit=%errorlevel%) else (echo [OK])
pause
