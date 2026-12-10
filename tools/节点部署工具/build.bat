@echo off
REM Build the node one-click deploy GUI (SRS node / SRT-direct MediaMTX node / ToDesk coturn node) into a single exe.
REM Requires: python 3.11 + pip install paramiko pyinstaller
cd /d %~dp0
REM The master copies live one level up on the original PC; elsewhere the copies in this folder are used as they are.
if exist ..\srs-node-install.sh copy /y ..\srs-node-install.sh srs-node-install.sh >nul
if exist ..\srt-node-install.sh copy /y ..\srt-node-install.sh srt-node-install.sh >nul
pyinstaller --noconfirm --clean --onefile --windowed --name "SRS-SRT-Node-Deploy" --icon "srs-node-deploy.ico" --add-data "srs-node-deploy.ico;." --add-data "srs-node-install.sh;." --add-data "srt-node-install.sh;." --add-data "todesk-node-install.sh;." --hidden-import paramiko srs_deploy_gui.py
if errorlevel 1 ( echo BUILD FAILED & exit /b 1 )
copy /y srs-node-install.sh dist\srs-node-install.sh >nul
copy /y srt-node-install.sh dist\srt-node-install.sh >nul
copy /y todesk-node-install.sh dist\todesk-node-install.sh >nul
REM MediaMTX tarballs are not embedded (~28MB each); keep them next to the exe so new SRT nodes need not reach GitHub
set MTX=E:\sb\ios-android\tools\mediamtx
for %%A in (amd64 arm64) do if exist "%MTX%\mediamtx_v1.21.1_linux_%%A.tar.gz" copy /y "%MTX%\mediamtx_v1.21.1_linux_%%A.tar.gz" dist\ >nul
echo.
echo OUTPUT: %~dp0dist\SRS-SRT-Node-Deploy.exe   (scripts placed next to the exe override the embedded ones)
