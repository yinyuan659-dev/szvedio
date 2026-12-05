# ============================================================================
# 后端回滚到上一版（rollback-backend.bat 调用）：app.jar.bak ↔ app.jar 互换后重启 app
# ============================================================================
. (Join-Path $PSScriptRoot "_common.ps1")

Section "0. 连接服务器"
Ensure-Connection

Section "1. 不停机回滚到 app.jar.bak（zero-deploy.sh，当前包互换成 app.jar.bak）"
$out = Invoke-Remote (@'
cd {RD}
[ -f app.jar.bak ] || { echo "没有 app.jar.bak，无法回滚"; echo ZERO_EXIT=1; exit 0; }
echo "当前  app.jar     $(md5sum app.jar | cut -d' ' -f1)  $(ls -la app.jar | awk '{print $6,$7,$8}')"
echo "备份  app.jar.bak $(md5sum app.jar.bak | cut -d' ' -f1)  $(ls -la app.jar.bak | awk '{print $6,$7,$8}')"
bash {RD}/zero-deploy.sh {RD}/app.jar.bak 2>&1; echo ZERO_EXIT=$?
'@.Replace('{RD}', $RemoteDir)) -AllowFail
$ok = $out -match 'ZERO_EXIT=0'
Invoke-Remote "docker logs ai-device-app --tail 15 2>&1" -AllowFail | Out-Null
if ($ok) { Write-Host "`n 回滚完成，健康检查 UP" -ForegroundColor Green } else { Write-Host "`n 回滚后 180s 未就绪，请看日志" -ForegroundColor Red; exit 1 }
