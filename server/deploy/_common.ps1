# ============================================================================
# 一键部署公共配置（被 deploy-backend.ps1 / deploy-panel.ps1 / rollback-backend.ps1 引用）
#
# 服务器：116.62.108.92（2026-11-05 起；原 47.99.177.3）  /opt/yql  docker 栈（ai-device-app / ai-device-nginx ...）
#   后端  app.jar        → /opt/yql/app.jar            （docker-compose stop/up app）
#   总后台 admin-panel   → /opt/yql/www/admin/         （nginx 静态目录，不用重启）
#   子代理 agent-panel   → /opt/yql/www/agent/         （nginx 静态目录，不用重启）
#
# 密码不写进脚本：放在本目录 deploy_pass.txt（本目录不在任何 git 仓里）。
# 首次运行没有该文件会提示输入并保存。
# ============================================================================
$ErrorActionPreference = "Stop"

$Server    = "116.62.108.92"
$User      = "root"
$RemoteDir = "/opt/yql"
# plink / pscp：重装系统后放在 E:\yql\tools（2026-12-02）；PATH 里有、或装了 PuTTY 也认
function Find-Tool([string]$name) {
    foreach ($p in @("E:\yql\tools\$name", "E:\game\tools\putty\$name", "C:\Program Files\PuTTY\$name")) {
        if (Test-Path $p) { return $p }
    }
    $c = Get-Command $name -ErrorAction SilentlyContinue | Select-Object -First 1
    if ($c) { return $c.Source }
    return "E:\yql\tools\$name"
}
$Plink     = Find-Tool "plink.exe"
$Pscp      = Find-Tool "pscp.exe"
# 服务器指纹写死在这里，每次连接只认它（不依赖本机 PuTTY 的指纹缓存，重装系统后也不用再手动确认）。
# 换服务器 / 服务器重装后在服务器上 `ssh-keygen -lf /etc/ssh/ssh_host_ed25519_key.pub` 看新指纹，改这一行。
$HostKey   = "SHA256:H6UHbv0W5MPmEv5Lwa+DB/xEPIXrfESAoMudoOmN7k4"

# 工作区根目录（deploy 的上级 = aic）
$AicRoot = Split-Path $PSScriptRoot -Parent

# ---------- 密码文件 ----------
$PassFile = Join-Path $PSScriptRoot "deploy_pass.txt"
# 2026-12-05 起只维护合并仓库 szvedio：密码文件不进仓库，这台电脑上还在原来的 deploy 目录，本目录没有就读那一份（不复制）
$OldPassFile = "E:\javafx\Acard\aic\deploy\deploy_pass.txt"
if (-not (Test-Path $PassFile) -and (Test-Path $OldPassFile)) { $PassFile = $OldPassFile }
if (-not (Test-Path $PassFile)) {
    $p = Read-Host "首次使用：请输入服务器 ${User}@${Server} 的 root 密码"
    if ([string]::IsNullOrWhiteSpace($p)) { throw "密码不能为空" }
    [System.IO.File]::WriteAllText($PassFile, $p.Trim(), (New-Object System.Text.UTF8Encoding($false)))
    Write-Host "  已保存到 deploy_pass.txt（本目录不在 git 仓里）" -ForegroundColor DarkGray
}
# plink/pscp 用 -pwfile 读密码，避免 $ # & ! 这类字符在命令行里被吃掉
$PwFile = Join-Path $env:TEMP "yql_deploy.pw"
[System.IO.File]::WriteAllText($PwFile, (Get-Content $PassFile -Raw).Trim(), (New-Object System.Text.UTF8Encoding($false)))

foreach ($t in @($Plink, $Pscp)) {
    if (-not (Test-Path $t)) { throw "缺少 PuTTY 工具: $t" }
}

function Section([string]$title) {
    Write-Host ""
    Write-Host "======== $title ========" -ForegroundColor Cyan
}

# 远程执行一段 bash（多行也行），返回输出；非 0 退出码抛异常
function Invoke-Remote([string]$bash, [switch]$AllowFail) {
    $script = $bash -replace "`r`n", "`n"
    # 用 base64 传脚本，绕开引号/换行转义问题；远端 2>&1 合并，避免 docker-compose 的进度
    # 输出（走 stderr）被 PowerShell 当成 NativeCommandError 在 $ErrorActionPreference=Stop 下中断脚本
    $b64 = [Convert]::ToBase64String([Text.Encoding]::UTF8.GetBytes($script))
    $prev = $ErrorActionPreference; $ErrorActionPreference = "Continue"
    $out = & $Plink -batch -ssh -hostkey $HostKey -pwfile $PwFile "$User@$Server" "echo $b64 | base64 -d | bash 2>&1" 2>&1 | ForEach-Object { "$_" }
    $code = $LASTEXITCODE
    $ErrorActionPreference = $prev
    $out | ForEach-Object { Write-Host "  | $_" }
    if ($code -ne 0 -and -not $AllowFail) { throw "远程命令失败 (exit=$code)" }
    return ($out -join "`n")
}

function Upload-File([string]$local, [string]$remote) {
    if (-not (Test-Path $local)) { throw "本地文件不存在: $local" }
    $size = [math]::Round((Get-Item $local).Length / 1MB, 1)
    Write-Host "  上传 $([IO.Path]::GetFileName($local)) (${size} MB) -> ${remote}" -ForegroundColor Gray
    $prev = $ErrorActionPreference; $ErrorActionPreference = "Continue"
    & $Pscp -batch -hostkey $HostKey -pwfile $PwFile "$local" "${User}@${Server}:$remote" 2>&1 | ForEach-Object { "$_" } | Out-Host
    $code = $LASTEXITCODE
    $ErrorActionPreference = $prev
    if ($code -ne 0) { throw "上传失败: $local -> $remote" }
}

function Ensure-Connection {
    $prev = $ErrorActionPreference; $ErrorActionPreference = "Continue"
    $o = & $Plink -batch -ssh -hostkey $HostKey -pwfile $PwFile "$User@$Server" "echo CONN_OK" 2>&1 | ForEach-Object { "$_" }
    $ok = ($LASTEXITCODE -eq 0)
    $ErrorActionPreference = $prev
    if ($ok) { Write-Host "  服务器连接 OK ($Server)" -ForegroundColor Green; return }
    $o | ForEach-Object { Write-Host "  | $_" }
    throw "无法连接服务器 $Server：检查 deploy_pass.txt 里的密码、网络；如果提示指纹不符（host key），说明服务器指纹变了，核实后改 _common.ps1 的 `$HostKey"
}

function Local-Md5([string]$path) {
    return (Get-FileHash -Algorithm MD5 $path).Hash.ToLower()
}
