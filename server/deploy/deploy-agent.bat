@echo off
REM Agent panel: npm run build -> upload dist -> /opt/yql/www/agent (port 10002)
REM Usage: deploy-agent.bat            (build + deploy)
REM        deploy-agent.bat -SkipBuild (deploy existing dist\)
chcp 65001 >nul
cd /d "%~dp0"
powershell -NoProfile -ExecutionPolicy Bypass -File "%~dp0deploy-panel.ps1" -Which agent %*
echo.
if %errorlevel% neq 0 (echo [FAILED] exit=%errorlevel%) else (echo [OK])
pause
