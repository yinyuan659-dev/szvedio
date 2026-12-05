@echo off
REM ============================================
REM Windows 批量上传脚本
REM 使用 WinSCP 命令行工具上传文件到服务器
REM ============================================

setlocal enabledelayedexpansion

echo ============================================
echo AI Device Control Demo - 文件上传脚本
echo ============================================
echo.

REM 配置服务器信息
set SERVER_IP=8.162.11.163
set SERVER_USER=root
set SERVER_PATH=/opt

REM 检查 WinSCP 是否安装
where winscp.exe >nul 2>&1
if %errorlevel% neq 0 (
    echo [错误] 未找到 WinSCP，请先安装 WinSCP
    echo 下载地址: https://winscp.net/eng/download.php
    echo.
    echo 或者手动使用 WinSCP GUI 上传文件
    pause
    exit /b 1
)

echo [信息] 准备上传文件到服务器...
echo 服务器: %SERVER_USER%@%SERVER_IP%
echo 目标路径: %SERVER_PATH%
echo.

REM 提示输入密码
set /p SERVER_PASSWORD=请输入服务器密码: 

echo.
echo [信息] 正在压缩项目文件...

REM 压缩当前目录（排除不必要的文件）
if exist "..\ai-device-control-demo.zip" del "..\ai-device-control-demo.zip"

powershell -Command "Compress-Archive -Path * -DestinationPath ..\ai-device-control-demo.zip -Force"

if not exist "..\ai-device-control-demo.zip" (
    echo [错误] 压缩文件失败
    pause
    exit /b 1
)

echo [信息] 文件压缩完成
echo.

REM 创建 WinSCP 脚本
set SCRIPT_FILE=%TEMP%\winscp_upload.txt
(
echo open sftp://%SERVER_USER%:%SERVER_PASSWORD%@%SERVER_IP%:22
echo cd %SERVER_PATH%
echo put "..\ai-device-control-demo.zip"
echo exit
) > "%SCRIPT_FILE%"

echo [信息] 正在上传文件...
echo 这可能需要几分钟，请耐心等待...
echo.

REM 执行上传（静默模式）
winscp.exe /script="%SCRIPT_FILE%" /log="%TEMP%\winscp_upload.log"

if %errorlevel% equ 0 (
    echo.
    echo [成功] 文件上传完成！
    echo.
    echo 下一步操作:
    echo 1. 使用 PuTTY 或 Windows Terminal 连接服务器
    echo 2. 执行以下命令:
    echo    cd /opt
    echo    unzip ai-device-control-demo.zip -d ai-device-control-demo
    echo    cd ai-device-control-demo
    echo    chmod +x deploy.sh
    echo    ./deploy.sh
    echo.
) else (
    echo.
    echo [错误] 文件上传失败
    echo 请查看日志: %TEMP%\winscp_upload.log
    echo.
    echo 建议手动使用 WinSCP GUI 上传文件
    echo.
)

REM 清理临时文件
del "%SCRIPT_FILE%" >nul 2>&1

pause
