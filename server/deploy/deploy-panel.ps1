# ============================================================================
# 前端一键构建 + 部署（deploy-admin.bat / deploy-agent.bat 调用）
#   参数: admin | agent
#   1. 本地 npm run build (vite)  → dist\
#   2. dist 打成 tar.gz 上传到 /opt/yql/www/<name>-dist.tar.gz
#   3. 服务器：整目录备份成 <name>.bak.tar.gz → 清空 www/<name>/ → 原地解压
#      （原地替换而不是 mv 换目录：nginx 容器是 bind mount，换目录 inode 会让容器继续读旧目录）
#   4. curl 本机端口确认 200
# ============================================================================
param([Parameter(Mandatory = $true)][ValidateSet("admin", "agent")][string]$Which)
. (Join-Path $PSScriptRoot "_common.ps1")

$map = @{
    admin = @{ dir = "admin-panel"; title = "总后台 (admin-panel)"; port = 10001 }
    agent = @{ dir = "agent-panel"; title = "子代理后台 (agent-panel)"; port = 10002 }
}
$cfg  = $map[$Which]
$Proj = Join-Path $AicRoot $cfg.dir
$Dist = Join-Path $Proj "dist"
$Tar  = Join-Path $env:TEMP "$Which-dist.tar.gz"
$SkipBuild = $args -contains "-SkipBuild"

Section "0. 连接服务器"
Ensure-Connection

if (-not $SkipBuild) {
    Section "1. 本地构建 $($cfg.title)  (npm run build)"
    Push-Location $Proj
    try {
        if (-not (Test-Path (Join-Path $Proj "node_modules"))) {
            Write-Host "  node_modules 不存在，先 npm install ..." -ForegroundColor Yellow
            cmd /c npm install
            if ($LASTEXITCODE -ne 0) { throw "npm install 失败" }
        }
        cmd /c npm run build
        if ($LASTEXITCODE -ne 0) { throw "vite build 失败 (exit=$LASTEXITCODE)" }
    } finally { Pop-Location }
} else {
    Section "1. 跳过构建，使用现有 dist\"
}
if (-not (Test-Path (Join-Path $Dist "index.html"))) { throw "dist\index.html 不存在，构建没成功？" }
$n = (Get-ChildItem $Dist -Recurse -File).Count
Write-Host "  dist: $n 个文件，index.html $((Get-Item (Join-Path $Dist 'index.html')).LastWriteTime)" -ForegroundColor Green

Section "2. 打包上传 dist"
if (Test-Path $Tar) { Remove-Item $Tar -Force }
& tar -czf $Tar -C $Dist .
if ($LASTEXITCODE -ne 0) { throw "tar 打包失败" }
Upload-File $Tar "$RemoteDir/www/$Which-dist.tar.gz"
$localMd5  = Local-Md5 $Tar
$remoteMd5 = (Invoke-Remote "md5sum $RemoteDir/www/$Which-dist.tar.gz | cut -d' ' -f1").Trim()
if ($remoteMd5 -ne $localMd5) { throw "md5 不一致（本地 $localMd5 / 服务器 $remoteMd5），请重试" }
Write-Host "  md5 校验通过" -ForegroundColor Green

Section "3. 服务器备份旧版并原地替换 /opt/yql/www/$Which/"
# 远程脚本用单引号 here-string，$(...) 交给服务器 bash，不被 PowerShell 展开
Invoke-Remote (@'
set -e
cd {RD}/www
W={W}
mkdir -p $W
# 先验包能解开
rm -rf .$W.verify && mkdir .$W.verify && tar xzf $W-dist.tar.gz -C .$W.verify
[ -f .$W.verify/index.html ] || { echo "包里没有 index.html，中止"; rm -rf .$W.verify; exit 1; }
rm -rf .$W.verify
# 备份旧版（整目录 tar，只留一份）
if [ -n "$(ls -A $W 2>/dev/null)" ]; then
  tar czf $W.bak.tar.gz -C $W . && echo "旧版已备份 -> www/$W.bak.tar.gz ($(du -h $W.bak.tar.gz | cut -f1))"
fi
# 原地清空并解压（nginx 是 bind mount，目录本身不能换）
find $W -mindepth 1 -delete
tar xzf $W-dist.tar.gz -C $W
chmod -R a+rX $W
rm -f $W-dist.tar.gz
echo "已部署: $(find $W -type f | wc -l) 个文件"
ls -la $W | head -8
'@.Replace('{RD}', $RemoteDir).Replace('{W}', $Which)) | Out-Null

Section "4. 验证 http://127.0.0.1:$($cfg.port)/"
$code = (Invoke-Remote "curl -s -o /dev/null -w '%{http_code}' -m 5 http://127.0.0.1:$($cfg.port)/" -AllowFail).Trim()
Remove-Item $Tar -Force -ErrorAction SilentlyContinue
if ($code -eq "200") {
    Write-Host ""
    Write-Host "==========================================" -ForegroundColor Green
    Write-Host " $($cfg.title) 部署完成 (HTTP $code)" -ForegroundColor Green
    Write-Host " 浏览器强刷 (Ctrl+F5) 即可看到新版" -ForegroundColor Green
    Write-Host " 回滚: 服务器 /opt/yql/www/$Which.bak.tar.gz 解压回 www/$Which/" -ForegroundColor Green
    Write-Host "==========================================" -ForegroundColor Green
} else {
    Write-Host "`n nginx 返回 $code，请检查 docker logs ai-device-nginx" -ForegroundColor Red
    exit 1
}
