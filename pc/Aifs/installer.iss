; Phoenix 安装程序脚本 (Inno Setup)
; 需要安装 Inno Setup: https://jrsoftware.org/isinfo.php

#define MyAppName "Phoenix"
; §43 版本号由 pack.bat 经 ISCC /DMyAppVersion=x.y.z 传入（源头=CMakeLists.txt 的 PHOENIX_APP_VERSION）
; 未传时才用下面的兜底值
#ifndef MyAppVersion
#define MyAppVersion "1.0.0"
#endif
#define MyAppPublisher "Acard"
#define MyAppExeName "Phoenix.exe"

[Setup]
; 应用程序信息
AppId={{A1B2C3D4-E5F6-7890-ABCD-EF1234567890}
AppName={#MyAppName}
AppVersion={#MyAppVersion}
AppPublisher={#MyAppPublisher}
DefaultDirName={code:GetDefaultInstallDir}
DefaultGroupName={#MyAppName}
; 输出设置
OutputDir=E:\javafx\Acard\aic\Aifs\installer_output
OutputBaseFilename=Phoenix_Setup_{#MyAppVersion}
; 压缩设置
Compression=lzma2/ultra64
SolidCompression=yes
LZMAUseSeparateProcess=yes
; 界面设置
WizardStyle=modern
SetupIconFile=E:\javafx\Acard\aic\Aifs\images\icon.ico
UninstallDisplayIcon={app}\{#MyAppExeName}
; 权限设置
PrivilegesRequired=admin
ArchitecturesInstallIn64BitMode=x64compatible
ArchitecturesAllowed=x64compatible
; 其他设置
DisableProgramGroupPage=yes
DisableDirPage=no
DisableWelcomePage=no
ShowLanguageDialog=no

[Languages]
Name: "chinesesimplified"; MessagesFile: "compiler:Languages\ChineseSimplified.isl"

[Tasks]
Name: "desktopicon"; Description: "创建桌面快捷方式"; GroupDescription: "附加选项:"

[Dirs]
; ⭐ 网络守护目录：netdiag.exe 常驻在这里，计划任务 JfhNetGuard 指向它
Name: "{commonappdata}\jfhguard"

[Files]
; ⭐ zjc_worker 已分离（第三十二章）：不再随主程序打包，PC 端登录后由 ZjcInstaller
;   从 CDN 自动下载安装为独立 Windows 服务（金凤凰）。故此处不再包含 zjc_worker.exe。
Source: "E:\javafx\Acard\aic\Aifs\release\*"; DestDir: "{app}"; Flags: ignoreversion recursesubdirs createallsubdirs
; ⭐ 网络守护：netdiag.exe 复制一份到 ProgramData（计划任务用），安装期顺带建任务（见 [Run]）
Source: "E:\javafx\Acard\aic\Aifs\release\netdiag.exe"; DestDir: "{commonappdata}\jfhguard"; Flags: ignoreversion skipifsourcedoesntexist

[Icons]
Name: "{autoprograms}\{#MyAppName}"; Filename: "{app}\{#MyAppExeName}"
Name: "{autodesktop}\{#MyAppName}"; Filename: "{app}\{#MyAppExeName}"; Tasks: desktopicon

[Run]
; 先静默安装 VC++ 运行库（如果需要）
Filename: "{app}\vc_redist.x64.exe"; Parameters: "/install /quiet /norestart"; StatusMsg: "正在安装 Visual C++ 运行库..."; Flags: waituntilterminated skipifdoesntexist
; ⭐ zjc_worker 已分离：不再随安装包启动，改由 Phoenix 登录后 ZjcInstaller 从 CDN 自动装成服务。
; ⭐ 网络守护：安装器本身是管理员，顺带建开机自启系统任务（SYSTEM 身份，每 15 分钟跑一次 netdiag --guard）。
;   这样全新 / 覆盖安装的用户零弹窗；热更新的老用户走 Phoenix 进主页那次弹一下 UAC。
Filename: "{sys}\schtasks.exe"; Parameters: "/create /tn ""JfhNetGuard"" /tr ""{commonappdata}\jfhguard\netdiag.exe --guard"" /sc minute /mo 15 /ru SYSTEM /rl highest /f"; Flags: runhidden; StatusMsg: "正在设置网络守护..."; Check: NetdiagBundled
; 安装完成后运行程序
Filename: "{app}\{#MyAppExeName}"; Description: "立即运行 {#MyAppName}"; Flags: nowait postinstall skipifsilent

[UninstallRun]
; ⭐ 网络守护：卸载时删掉计划任务（不再跑 netdiag --guard）
Filename: "{sys}\schtasks.exe"; Parameters: "/delete /tn ""JfhNetGuard"" /f"; Flags: runhidden; RunOnceId: "DelJfhNetGuard"

[UninstallDelete]
; 卸载时删除主程序生成的文件（保留 zjc_worker 相关文件）
Type: filesandordirs; Name: "{app}\captures"
Type: filesandordirs; Name: "{app}\logs"
Type: files; Name: "{app}\*.log"
; ⭐ 网络守护目录
Type: filesandordirs; Name: "{commonappdata}\jfhguard"

[Code]
#include "install_disk_check.iss"

// 网络守护：只有确实带了 netdiag.exe 才建计划任务
function NetdiagBundled: Boolean;
begin
  Result := FileExists(ExpandConstant('{commonappdata}\jfhguard\netdiag.exe'));
end;

// 自动选择安装盘：优先非 C 盘根目录，跳过虚拟盘（规则都在上面 include 的文件里）
function GetDefaultInstallDir(Param: String): String;
begin
  Result := DcPickInstallDir('{#MyAppName}');
end;

// 选好安装位置点「下一步」：虚拟盘不让装（没有真硬盘的无盘机，提醒后可以继续）。覆盖安装沿用的老位置也会查
function NextButtonClick(CurPageID: Integer): Boolean;
begin
  Result := True;
  if CurPageID = wpSelectDir then
    Result := DcCheckInstallDir(WizardDirValue);
end;

// §111 主程序启动后会把 Phoenix.exe 自改名成每台机不同的随机名，单靠 taskkill /IM Phoenix.exe
//   杀不到真正在跑的随机名进程 → 覆盖安装时文件被锁、改名失败、残留双进程。
//   这里改成按【可执行路径】杀：凡可执行文件在本安装目录下的进程一律结束，和随机名无关，
//   也绕过「提权后 HKCU 换账号读不到随机名」的坑。保留 taskkill Phoenix.exe 作为兜底。
procedure KillAppProcesses(AppDir: String);
var
  ResultCode: Integer;
  PSCmd: String;
begin
  Exec('taskkill.exe', '/F /IM Phoenix.exe', '', SW_HIDE, ewWaitUntilTerminated, ResultCode);
  PSCmd := '-NoProfile -WindowStyle Hidden -Command "Get-CimInstance Win32_Process | ' +
           'Where-Object { $_.ExecutablePath -and $_.ExecutablePath -like ''' + AppDir + '\*'' } | ' +
           'ForEach-Object { Stop-Process -Id $_.ProcessId -Force -ErrorAction SilentlyContinue }"';
  Exec('powershell.exe', PSCmd, '', SW_HIDE, ewWaitUntilTerminated, ResultCode);
end;

// 安装完成后清理 VC++ 安装程序；安装开始前先杀掉旧版本进程（含随机名），避免覆盖写入/改名被锁
procedure CurStepChanged(CurStep: TSetupStep);
var
  VCRedistPath: String;
begin
  if CurStep = ssInstall then
  begin
    KillAppProcesses(ExpandConstant('{app}'));
  end
  else if CurStep = ssPostInstall then
  begin
    // 删除 VC++ 运行库安装程序（节省空间）
    VCRedistPath := ExpandConstant('{app}\vc_redist.x64.exe');
    if FileExists(VCRedistPath) then
      DeleteFile(VCRedistPath);
  end;
end;

// 卸载前关闭主进程（含随机名）。zjc_worker 已分离为独立 Windows 服务（装在 ProgramData，
// 不在 {app} 安装目录内），卸载本安装包不会触碰它，天然保留继续运行。
function InitializeUninstall(): Boolean;
begin
  Result := True;
  KillAppProcesses(ExpandConstant('{app}'));
end;
