@echo off
REM Backend: mvn package -> upload app.jar -> restart ai-device-app (47.99.177.3 /opt/yql)
REM Usage: deploy-backend.bat            (build + deploy)
REM        deploy-backend.bat -SkipBuild (deploy existing target\app.jar)
chcp 65001 >nul
cd /d "%~dp0"
powershell -NoProfile -ExecutionPolicy Bypass -File "%~dp0deploy-backend.ps1" %*
echo.
if %errorlevel% neq 0 (echo [FAILED] exit=%errorlevel%) else (echo [OK])
pause
