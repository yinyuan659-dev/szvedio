#!/bin/bash
# 不停机部署后端（2026-11-04）：
#   1. 新包起 ai-device-app-green（127.0.0.1:29999），健康 UP
#   2. 宿主机 nginx 9999 切到 green（reload，已有连接不断）
#   3. ai-device-app 在 40 秒内分批关 WebSocket（客户端分散重连到 green），再用新包重建（127.0.0.1:19999）
#   4. 健康 UP 后切回 ai-device-app，green 同样 40 秒分批关连接后停掉
# 用法: zero-deploy.sh <jar>   回滚: zero-deploy.sh /opt/yql/app.jar.bak
# green 没起来 → blue 不动、退出 1；blue 没起来 → 流量留在 green（已是新包）、退出 2
set -euo pipefail
cd /opt/yql
NEW=${1:?用法: zero-deploy.sh <jar>}
[ -f "$NEW" ] || { echo "找不到 $NEW"; exit 1; }
exec 9>/run/yql-zero-deploy.lock
flock -n 9 || { echo "另一个部署正在进行，退出"; exit 3; }
UPC=/etc/nginx/conf.d/yql-app.conf
GREEN="docker compose -p yql-green -f docker-compose.green.yml"

health() {
  for i in $(seq 1 60); do
    s=$(curl -s -m 3 "http://127.0.0.1:$1/actuator/health" || true)
    case "$s" in *'"UP"'*) echo "  127.0.0.1:$1 健康 UP（$((i * 4))s）"; return 0;; esac
    sleep 4
  done
  return 1
}
switch() {
  sed -i -E "s#server 127\.0\.0\.1:(19999|29999);#server 127.0.0.1:$1;#" "$UPC"
  nginx -t -q && systemctl reload nginx
  echo "  nginx 9999 → 127.0.0.1:$1"
}
# 已经切走流量的容器在 DRAIN 秒内分批关 WebSocket，客户端分散重连（老包没有这个接口就跳过，照旧一次性断）
DRAIN=40
drain() {
  r=$(curl -s -m 20 -X POST "http://127.0.0.1:$1/internal/ws/drain?seconds=$DRAIN" || true)
  case "$r" in
    *draining*) echo "  127.0.0.1:$1 分批断开 WebSocket：$r"; sleep $((DRAIN + 5));;
    *) echo "  127.0.0.1:$1 不支持分批断开（老包），直接停";;
  esac
}

cp -f "$NEW" app.jar.incoming
echo "== 1. 新包起 green（$(md5sum app.jar.incoming | cut -c1-8)）"
cp -f app.jar.incoming app-green.jar.tmp && mv -f app-green.jar.tmp app-green.jar
mkdir -p logs-green
$GREEN up -d --force-recreate
if ! health 29999; then
  echo "!! green 240s 没起来，blue 没动"; $GREEN logs --tail 40 || true; $GREEN stop -t 10 || true; exit 1
fi

echo "== 2. 切到 green"
switch 29999
sleep 3
drain 19999

echo "== 3. 新包重建 ai-device-app"
if [ -f app.jar ] && ! cmp -s app.jar app.jar.incoming; then cp -pf app.jar app.jar.bak; echo "  旧包 → app.jar.bak（$(md5sum app.jar.bak | cut -c1-8)）"; fi
mv -f app.jar.incoming app.jar
chmod 666 app.jar
[ "$(basename "$NEW")" = "app.jar.new" ] && rm -f "$NEW"
docker compose up -d --no-deps --force-recreate app
if ! health 19999; then
  echo "!! ai-device-app 240s 没起来，流量留在 green（新包），查: docker logs ai-device-app"; exit 2
fi

echo "== 4. 切回 ai-device-app，停 green"
switch 19999
sleep 3
drain 29999
$GREEN stop -t 30
echo "完成: app.jar $(md5sum app.jar | cut -c1-8)"
