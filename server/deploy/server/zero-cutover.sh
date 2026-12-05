#!/bin/bash
# 一次性切换：9999 从 docker 直接映射改成宿主机 nginx 监听，后端容器改到 127.0.0.1:19999（2026-11-04）
# 前提：nginx_strip.py 已跑过；app.jar.new 是带 PeerIpFilter 的新包
set -euo pipefail
cd /opt/yql
B=/opt/yql/backup/zero_20261104
mkdir -p "$B"
exec 9>/run/yql-zero-deploy.lock
flock -n 9 || { echo "另一个部署正在进行，退出"; exit 3; }
[ -f app.jar.new ] || { echo "没有 app.jar.new"; exit 1; }
grep -q 'X-Peer-IP' /etc/nginx/conf.d/yql-ssl.conf || { echo "先跑 nginx_strip.py"; exit 1; }
GREEN="docker compose -p yql-green -f docker-compose.green.yml"
health() {
  for i in $(seq 1 60); do
    s=$(curl -s -m 3 "http://127.0.0.1:$1/actuator/health" || true)
    case "$s" in *'"UP"'*) echo "  127.0.0.1:$1 健康 UP（$((i * 4))s）"; return 0;; esac
    sleep 4
  done
  return 1
}

cp -p docker-compose.yml "$B/docker-compose.yml"
cp -p app.jar "$B/app.jar.before"
python3 gen-green.py
cp -f app.jar.new app-green.jar
mkdir -p logs-green
echo "== 1. 新包起 green"
$GREEN up -d --force-recreate
health 29999 || { echo "!! green 没起来"; $GREEN logs --tail 40 || true; $GREEN stop -t 10 || true; exit 1; }

echo "== 2. 9999 交给宿主机 nginx（指向 green）"
sed -i 's#- "9999:9999"#- "127.0.0.1:19999:9999"#' docker-compose.yml
grep -q '"127.0.0.1:19999:9999"' docker-compose.yml || { echo "!! 改端口失败"; exit 1; }
sed 's#server 127.0.0.1:19999;#server 127.0.0.1:29999;#' yql-app.conf > /etc/nginx/conf.d/yql-app.conf
nginx -t -q || { echo "!! nginx 配置有误，恢复"; rm -f /etc/nginx/conf.d/yql-app.conf; cp -p "$B/docker-compose.yml" docker-compose.yml; $GREEN stop -t 10; exit 1; }
docker stop -t 15 ai-device-app
for i in $(seq 1 40); do ss -ltn '( sport = :9999 )' | grep -q LISTEN || break; sleep 0.5; done
nginx -t -q && systemctl reload nginx
sleep 2
if ! ss -ltnp '( sport = :9999 )' | grep -q nginx; then
  echo "!! nginx 没接管 9999，恢复原状"
  rm -f /etc/nginx/conf.d/yql-app.conf; systemctl reload nginx
  cp -p "$B/docker-compose.yml" docker-compose.yml; docker start ai-device-app; exit 1
fi
curl -s -m 3 http://127.0.0.1:9999/actuator/health; echo

echo "== 3. 新包重建 ai-device-app（127.0.0.1:19999）"
cp -pf app.jar app.jar.bak
mv -f app.jar.new app.jar
chmod 666 app.jar
docker compose up -d --no-deps --force-recreate app
health 19999 || { echo "!! ai-device-app 没起来，流量留在 green"; exit 2; }

echo "== 4. 切回 ai-device-app，停 green"
sed -i -E 's#server 127\.0\.0\.1:(19999|29999);#server 127.0.0.1:19999;#' /etc/nginx/conf.d/yql-app.conf
nginx -t -q && systemctl reload nginx
sleep 8
$GREEN stop -t 30
ss -ltnp | grep -E ':(9999|19999|29999) ' | cut -c1-100
echo "完成"
