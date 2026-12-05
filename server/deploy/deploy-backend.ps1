# ============================================================================
# 后端一键打包 + 部署（deploy-backend.bat 调用）
#   1. 本地 mvn clean package -DskipTests  → target\app.jar
#   2. pscp 上传到 /opt/yql/app.jar.new，服务器端校 md5
#   3. 服务器 zero-deploy.sh 不停机部署（2026-11-04 起：9999 由宿主机 nginx 监听，
#      后端 ai-device-app = 127.0.0.1:19999，部署时临时起 ai-device-app-green = 127.0.0.1:29999）
#   4. 打印最后 20 行日志
# 失败回滚：deploy\rollback-backend.bat
# ============================================================================
. (Join-Path $PSScriptRoot "_common.ps1")

$Proj   = Join-Path $AicRoot "ai-device-control-demo"
$Target = Join-Path $Proj "target"
$Jar    = Join-Path $Target "app.jar"

# mvn：PATH 里有就用，没有用本机 maven-tools
$Mvn = (Get-Command mvn.cmd -ErrorAction SilentlyContinue | Select-Object -First 1 -ExpandProperty Source)
if (-not $Mvn) { $Mvn = "E:\game\tools\apache-maven-3.9.9\bin\mvn.cmd" }   # 重装系统后 Maven 放这里（2026-12-02），依赖缓存在 E:\game\tools\m2-repo（见它的 conf\settings.xml）
if (-not (Test-Path $Mvn)) { throw "找不到 mvn.cmd，请安装 Maven 或修改 deploy-backend.ps1 里的 `$Mvn 路径" }

$SkipBuild = $args -contains "-SkipBuild"   # deploy-backend.bat -SkipBuild = 直接部署现有 target\app.jar

Section "0. 连接服务器"
Ensure-Connection

if (-not $SkipBuild) {
    Section "1. 本地打包 (mvn clean package -DskipTests)"
    Write-Host "  项目: $Proj"
    Write-Host "  Maven: $Mvn"
    $sw = [Diagnostics.Stopwatch]::StartNew()
    Push-Location $Proj
    try {
        & $Mvn -q -B clean package -DskipTests "-Dmaven.test.skip=true"
        if ($LASTEXITCODE -ne 0) { throw "mvn 打包失败 (exit=$LASTEXITCODE)，看上面的报错" }
    } finally { Pop-Location }
    $built = Get-ChildItem $Target -Filter "ai-device-control-demo-*.jar" | Where-Object { $_.Name -notmatch '\.original$' } | Select-Object -First 1
    if (-not $built) { throw "target 下没找到 ai-device-control-demo-*.jar" }
    Copy-Item $built.FullName $Jar -Force
    Write-Host "  打包完成 $([math]::Round($sw.Elapsed.TotalSeconds))s → $Jar ($([math]::Round((Get-Item $Jar).Length/1MB,1)) MB)" -ForegroundColor Green
} else {
    Section "1. 跳过打包，使用现有 target\app.jar"
    if (-not (Test-Path $Jar)) { throw "target\app.jar 不存在" }
    Write-Host "  $Jar  $((Get-Item $Jar).LastWriteTime)"
}
$md5 = Local-Md5 $Jar
Write-Host "  本地 md5: $md5"

Section "2. 上传 app.jar"
Upload-File $Jar "$RemoteDir/app.jar.new"
$remoteMd5 = (Invoke-Remote "cd $RemoteDir && md5sum app.jar.new | cut -d' ' -f1").Trim()
if ($remoteMd5 -ne $md5) { Invoke-Remote "rm -f $RemoteDir/app.jar.new" -AllowFail | Out-Null; throw "md5 不一致（本地 $md5 / 服务器 $remoteMd5），已删服务器临时文件，请重试" }
Write-Host "  md5 校验通过" -ForegroundColor Green

Section "3. 不停机部署（服务器 /opt/yql/zero-deploy.sh，约 3 分钟）"
# 新包先起 ai-device-app-green → nginx 9999 切过去 → 重建 ai-device-app → 切回 → 停 green。
# 客户端 WebSocket 只重连两次、每次几秒；app.jar 旧包自动备份成 app.jar.bak。
$out = Invoke-Remote "bash $RemoteDir/zero-deploy.sh $RemoteDir/app.jar.new 2>&1; echo ZERO_EXIT=`$?" -AllowFail
$ok = $out -match 'ZERO_EXIT=0'
if ($out -match 'ZERO_EXIT=2') { Write-Host "  ai-device-app 没起来，流量暂留在 ai-device-app-green（已是新包），先看日志" -ForegroundColor Yellow }

Section "4. 应用日志（最后 20 行）"
Invoke-Remote "docker logs ai-device-app --tail 20 2>&1" -AllowFail | Out-Null

Write-Host ""
if ($ok) {
    Write-Host "==========================================" -ForegroundColor Green
    Write-Host " 后端部署完成，健康检查 UP" -ForegroundColor Green
    Write-Host " 回滚: deploy\rollback-backend.bat" -ForegroundColor Green
    Write-Host "==========================================" -ForegroundColor Green
} else {
    Write-Host "==========================================" -ForegroundColor Red
    Write-Host " 部署没完成！看上面 zero-deploy.sh 的输出和日志。" -ForegroundColor Red
    Write-Host " 回滚到上一版: deploy\rollback-backend.bat" -ForegroundColor Red
    Write-Host " 实时日志: plink root@$Server docker logs -f ai-device-app" -ForegroundColor Red
    Write-Host "==========================================" -ForegroundColor Red
    exit 1
}
