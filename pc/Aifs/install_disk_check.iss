// 安装盘检查：不能装到虚拟盘（两个安装包共用：pc\Aifs\installer.iss 和 pc\aifs-pc-otg\installer.iss 都 #include 它）。
//
// 虚拟盘 = 重启 / 还原后东西可能没了的盘：网吧无盘系统的网络盘、挂载的 VHD、iSCSI、内存盘、subst 映射、网络驱动器。
// 规则（2026-12-24 定的）：
//   - 电脑上有真硬盘：只能装到真硬盘，选了虚拟盘不让往下走；默认安装位置也跳过虚拟盘。
//   - 一块真硬盘都没有（无盘机）：提醒一句，用户确认后可以继续装。
//
// 怎么认：盘符 → 它在哪块磁盘（WMI）→ 顺着设备树往上找这块磁盘接在哪（cfgmgr32）。真硬盘的上级一定是 PCI / USB / ACPI
// 上的控制器；虚拟磁盘不管是哪家软件做的，上级都是软件造出来的设备（ROOT\...）。不靠厂商名字，换一家无盘软件也认得。
// 查不出来的（动态磁盘、WMI 坏了）按「不确定」处理：不拦。

const
  DISK_REAL      = 1;
  DISK_UNKNOWN   = 2;   // 固定盘，但查不出接在哪：不拦，也可以当默认位置
  DISK_REMOVABLE = 3;   // U 盘之类：不拦，但不当默认位置
  DISK_VIRTUAL   = 4;
  DISK_NONE      = 5;   // 没有这个盘符 / 光驱
  MIN_FREE_MB    = 2048; // 真硬盘剩余空间不到这么多就不算「有真硬盘可装」

function DcGetDriveType(Root: String): LongWord;
  external 'GetDriveTypeW@kernel32.dll stdcall setuponly';
function DcQueryDosDevice(DeviceName, Buffer: String; BufferLen: LongWord): LongWord;
  external 'QueryDosDeviceW@kernel32.dll stdcall setuponly';
function DcLocateDevNode(var DevInst: LongWord; DeviceId: String; Flags: LongWord): LongWord;
  external 'CM_Locate_DevNodeW@cfgmgr32.dll stdcall setuponly';
function DcGetParent(var Parent: LongWord; DevInst, Flags: LongWord): LongWord;
  external 'CM_Get_Parent@cfgmgr32.dll stdcall setuponly';
function DcGetDeviceId(DevInst: LongWord; Buffer: String; BufferLen, Flags: LongWord): LongWord;
  external 'CM_Get_Device_IDW@cfgmgr32.dll stdcall setuponly';

var
  DcReady: Boolean;
  DcKinds: array [0..25] of Integer;       // A..Z
  DcDiskIds: array [0..25] of String;      // 盘符所在磁盘的设备 ID；空 = 查不到

// 截到第一个 #0（API 往缓冲区里写的是以 0 结尾的串）
function DcTrimZ(S: String): String;
var
  P: Integer;
begin
  P := Pos(#0, S);
  if P > 0 then
    Result := Copy(S, 1, P - 1)
  else
    Result := S;
end;

function DcStartsWith(S, Prefix: String): Boolean;
begin
  Result := CompareText(Copy(S, 1, Length(Prefix)), Prefix) = 0;
end;

// 'D:' → 3；不是盘符开头（\\服务器\共享）→ -1
function DcLetterIndex(S: String): Integer;
begin
  Result := Pos(Uppercase(Copy(S, 1, 1)), 'ABCDEFGHIJKLMNOPQRSTUVWXYZ') - 1;
end;

// 每个盘符在哪块磁盘上：Antecedent = ...DeviceID="Disk #1, Partition #0"，Dependent = ...DeviceID="D:"
procedure DcLoadDiskIds;
var
  Locator, Service, Links, Disks, Link, Disk: Variant;
  I, J, P, Letter: Integer;
  Part, Vol, Num: String;
begin
  try
    Locator := CreateOleObject('WbemScripting.SWbemLocator');
    Service := Locator.ConnectServer('.', 'root\CIMV2');
    Links := Service.ExecQuery('SELECT * FROM Win32_LogicalDiskToPartition');
    Disks := Service.ExecQuery('SELECT Index, PNPDeviceID FROM Win32_DiskDrive');
    for I := 0 to Links.Count - 1 do
    begin
      Link := Links.ItemIndex(I);
      Part := Link.Antecedent;
      Vol := Link.Dependent;
      P := Pos('DeviceID="', Vol);
      if P = 0 then Continue;
      Letter := DcLetterIndex(Copy(Vol, P + 10, 1));
      P := Pos('Disk #', Part);
      if (P = 0) or (Letter < 0) then Continue;
      Num := Copy(Part, P + 6, 10);
      P := Pos(',', Num);
      if P = 0 then Continue;
      Num := Copy(Num, 1, P - 1);
      for J := 0 to Disks.Count - 1 do
      begin
        Disk := Disks.ItemIndex(J);
        if (IntToStr(Disk.Index) = Num) and not VarIsNull(Disk.PNPDeviceID) then
          DcDiskIds[Letter] := Disk.PNPDeviceID;
      end;
    end;
  except
    Log('安装盘检查：查磁盘信息失败：' + GetExceptionMessage);
  end;
end;

// 这块磁盘接在哪：顺着设备树往上走，先碰到真实总线 = 真硬盘，先碰到 ROOT = 软件造的
function DcDiskKind(DeviceId: String): Integer;
var
  Node, Up: LongWord;
  Id: String;
  I: Integer;
begin
  Result := DISK_UNKNOWN;
  if DeviceId = '' then Exit;
  Node := 0;
  if DcLocateDevNode(Node, DeviceId, 0) <> 0 then Exit;
  for I := 1 to 12 do
  begin
    Up := 0;
    if DcGetParent(Up, Node, 0) <> 0 then Exit;
    Node := Up;
    Id := StringOfChar(#0, 260);
    if DcGetDeviceId(Node, Id, 259, 0) <> 0 then Exit;
    Id := DcTrimZ(Id);
    Log('安装盘检查：  上级 ' + Id);
    if DcStartsWith(Id, 'PCI\') or DcStartsWith(Id, 'USB\') or DcStartsWith(Id, 'ACPI\')
       or DcStartsWith(Id, 'ROOT\SPACEPORT') then   // Windows 自带的「存储空间」：底下是真硬盘
    begin
      Result := DISK_REAL;
      Exit;
    end;
    if DcStartsWith(Id, 'ROOT\') or DcStartsWith(Id, 'HTREE\') then
    begin
      Result := DISK_VIRTUAL;
      Exit;
    end;
  end;
end;

function DcDriveKind(Index: Integer): Integer;
var
  Letter, Target: String;
begin
  Letter := Chr(65 + Index) + ':';
  case DcGetDriveType(Letter + '\') of
    2: begin Result := DISK_REMOVABLE; Exit; end;
    3: Result := DISK_UNKNOWN;
    4, 6: begin Result := DISK_VIRTUAL; Exit; end;   // 网络驱动器 / 内存盘
  else
    begin Result := DISK_NONE; Exit; end;
  end;
  // 真正的磁盘分区是 \Device\HarddiskVolumeN（动态磁盘可能是 HarddiskDmVolumes）；subst 是 \??\C:\...，
  // ImDisk 这类虚拟盘软件是它自己的名字
  Target := StringOfChar(#0, 1024);
  if DcQueryDosDevice(Letter, Target, 1023) <> 0 then
  begin
    Target := DcTrimZ(Target);
    if not DcStartsWith(Target, '\Device\Harddisk') then
    begin
      Log('安装盘检查：' + Letter + ' 指向 ' + Target);
      Result := DISK_VIRTUAL;
      Exit;
    end;
  end;
  Log('安装盘检查：' + Letter + ' 在磁盘 ' + DcDiskIds[Index]);
  Result := DcDiskKind(DcDiskIds[Index]);
end;

procedure DcScan;
var
  I: Integer;
begin
  if DcReady then Exit;
  DcReady := True;
  DcLoadDiskIds;
  for I := 0 to 25 do
  begin
    DcKinds[I] := DcDriveKind(I);
    if DcKinds[I] <> DISK_NONE then
      Log('安装盘检查：' + Chr(65 + I) + ': 类型 ' + IntToStr(DcKinds[I]) + '（1 真硬盘 2 不确定 3 可移动 4 虚拟盘）');
  end;
end;

function DcHasRoom(Index: Integer): Boolean;
var
  Free, Total: Cardinal;
begin
  Result := GetSpaceOnDisk(Chr(65 + Index) + ':\', True, Free, Total) and (Free >= MIN_FREE_MB);
end;

// 默认安装位置：优先非 C 盘的根目录，跳过虚拟盘、U 盘；没有就 C 盘
function DcPickInstallDir(DirName: String): String;
var
  I: Integer;
begin
  DcScan;
  for I := 3 to 25 do
    if ((DcKinds[I] = DISK_REAL) or (DcKinds[I] = DISK_UNKNOWN)) and DcHasRoom(I) then
    begin
      Result := Chr(65 + I) + ':\' + DirName;
      Exit;
    end;
  if DcKinds[2] = DISK_VIRTUAL then
    for I := 3 to 25 do   // C 盘也是虚拟的（无盘机）：和以前一样优先非系统盘，装之前会提醒
      if (DcKinds[I] = DISK_VIRTUAL) and DcHasRoom(I) then
      begin
        Result := Chr(65 + I) + ':\' + DirName;
        Exit;
      end;
  Result := 'C:\' + DirName;
end;

function DcRealDrives: String;
var
  I: Integer;
begin
  DcScan;
  Result := '';
  for I := 0 to 25 do
    if (DcKinds[I] = DISK_REAL) and DcHasRoom(I) then
      Result := Result + ' ' + Chr(65 + I) + ':';
end;

// 「选择安装位置」点下一步时调：True = 可以装在这
function DcCheckInstallDir(Dir: String): Boolean;
var
  Drive, RealOnes: String;
  Index: Integer;
begin
  Result := True;
  DcScan;
  Drive := ExtractFileDrive(Dir);
  if Drive = '' then Exit;
  Index := DcLetterIndex(Drive);
  if Index >= 0 then
    if DcKinds[Index] <> DISK_VIRTUAL then Exit;
  // 走到这里：虚拟盘，或者 \\服务器\共享
  RealOnes := DcRealDrives;
  if RealOnes <> '' then
  begin
    SuppressibleMsgBox(Drive + ' 是虚拟盘或网络盘，重启后里面的东西可能会丢，不能装在这里。' + #13#10#13#10
      + '请改到本机硬盘：' + RealOnes, mbError, MB_OK, IDOK);
    Result := False;
  end
  else
    Result := SuppressibleMsgBox('这台电脑上没有找到可用的本机硬盘，' + Drive + ' 是虚拟盘（网吧无盘系统就是这样）。' + #13#10#13#10
      + '重启后程序可能会消失，需要重新安装。仍然要装在这里吗？', mbConfirmation, MB_YESNO, IDYES) = IDYES;
end;
