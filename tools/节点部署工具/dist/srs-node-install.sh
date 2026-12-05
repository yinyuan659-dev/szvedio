#!/bin/bash
# ============================================================================
# 金凤凰 SRS 流媒体节点一键部署脚本（Ubuntu 22.04，在【新机】上以 root 运行）
#
# 做什么（与 §96 手工部署 8.148.27.213 的流程完全一致）：
#   1. apt 装编译/运行依赖（cmake nasm nginx sshpass sysstat ...）
#   2. 从源节点(默认 110.42.9.179 快快连；8.148.27.213 已停用，没打 RTCP 补丁，别再用) rsync 源码 trunk/
#      + 测试页 + /opt/srs-install 脚本 + nginx 1985 代理规则 + systemd 单元
#      → 保证版本(6.0.184)与配置逐字一致
#   3. 用与主节点相同的功能开关 configure + make（2 核约 8~10 分钟；已编译则跳过）
#   4. srs.conf 仅改 rtc_server.candidate = 本机公网 IP；http_hooks 仍指向主服务器
#   5. systemd 托管 + nginx 1985（只放行 /rtc/，禁 /api/，限速）+ sysctl UDP 缓冲
#      + ufw 放行 SSH（22 + sshd 实际在用的端口）/1935/1985/7001 tcp、7999/10080 udp + sysstat 1 分钟粒度采集
#   6. 本机自检（版本 / 端口监听 / nginx 403 规则 / 回调能到主服务器）
#   7. 登录主服务器(116.62.108.92，原 47.99.177.3)：system_config.srs_allowed_ips 追加本机 IP、
#      stream_ip_config 插入本节点（幂等，已存在则跳过）
#   8. 借源节点从外网探测本机 TCP 端口 + UDP 7999/10080（本机 tcpdump 抓包核对）
#   9. 打印核对表 + 后续灰度步骤
#
# 用法（在新机上；本机 root 密码脚本不需要，只需要"源节点 + 主服务器"的 root 密码）：
#   SRS_PW='源节点与主服务器的root密码' bash srs-node-install.sh          # 全自动
#   SRS_PW='...' PUBLIC_IP=1.2.3.4 bash srs-node-install.sh               # 公网 IP 自动探测不准时手工指定
#   SRS_PW='...' PRIORITY=200 MAX_CONN=40 REMARK='香港CN2' bash srs-node-install.sh
#   SRC_PW='...' MAIN_PW='...' bash srs-node-install.sh                   # 源节点与主服务器密码不同时分开给
#   OLD_NODE=110.42.9.179 ...                                             # 换源节点（默认就是它；源码必须带 RTCP 补丁，否则脚本会停）
#   bash srs-node-install.sh verify                                       # 只跑自检 + 外网探测（需密码）
#   FORCE_BUILD=1 ...                                                     # 强制重新编译
#
# 不写密码进脚本：没设 SRS_PW/SRC_PW/MAIN_PW 会交互式提问一次。
# 云控制台若有独立防火墙（阿里云轻量/安全组）仍需手动放行同样端口——脚本最后会用外网探测告诉你通没通。
# ============================================================================
# 从 Windows 传上来常带 CRLF，自动修复后重新执行
if grep -q $'\r' "$0" 2>/dev/null; then sed -i 's/\r$//' "$0"; exec bash "$0" "$@"; fi
set -o pipefail

# ---------- 可覆盖参数 ----------
OLD_NODE="${OLD_NODE:-110.42.9.179}"          # 源码/配置来源（快快连；2026-11-04 起，8.148.27.213 已停用）
MAIN_SRV="${MAIN_SRV:-116.62.108.92}"         # Java 后端主服务器公网 IP（2026-11-05 起；原 47.99.177.3）
MAIN_HOST="${MAIN_HOST:-yql-main}"            # 回调写主机名，/etc/hosts 指到 MAIN_SRV；主服务器换 IP 只改 hosts、不重载 SRS
PRIORITY="${PRIORITY:-200}"                    # stream_ip_config.priority（越小越优先；老节点 100）
MAX_CONN="${MAX_CONN:-40}"                     # stream_ip_config.max_connections
NODE_LEVEL="${NODE_LEVEL:-1}"                   # stream_ip_config.node_level 位相加：1=会员级别1，2=会员级别2，4=非会员（含日试用）；如 3=会员两档、4=只给非会员；只在新登记时写
[[ "$NODE_LEVEL" =~ ^[1-7]$ ]] || { echo "NODE_LEVEL 只能是 1~7（1 会员级别1 / 2 会员级别2 / 4 非会员，可相加；当前 $NODE_LEVEL）"; exit 1; }
REMARK="${REMARK:-新SRS节点 $(date +%F)}"
FORCE_BUILD="${FORCE_BUILD:-0}"
EXPECT_VER="6.0.184"
SRS_ROOT=/usr/local/src/srs
T=$SRS_ROOT/trunk
# ⚠️ SRS6 configure 在 x86_64 默认 --sanitizer=on（AddressSanitizer，CPU/内存翻倍），生产必须显式关掉；老机就是 off
CFG_FLAGS="--prefix=$T/objs --hls=on --hds=off --dvr=on --ssl=on --https=on --transcode=on --ingest=on --stat=on --http-callback=on --http-server=on --stream-converter=on --http-api=on --utest=off --srt=on --rtc=on --h265=on --gb28181=off --ffmpeg-fit=on --nasm=on --srtp-nasm=on --backtrace=on --log-trace=on --log-level_v2=on --apm=off --sanitizer=off --sanitizer-static=off --sanitizer-log=off"
# 2026-11-04：源码要带上游 GHSA-qr8h-p53p-x564（aeb73209d）RTCP 越界补丁，畸形 RTCP 包会把 6.0.184 打崩
RTCP_FIX_MARK='require length for ssrc'
rtcp_fixed_src(){ grep -q "$RTCP_FIX_MARK" $T/src/kernel/srs_kernel_rtc_rtcp.cpp 2>/dev/null; }
rtcp_fixed_bin(){ grep -aq "$RTCP_FIX_MARK" $T/objs/srs 2>/dev/null; }   # 不用 strings | grep -q：pipefail 下 grep 提前退出 strings 吃 SIGPIPE，整条判失败
built_ok(){ [ -x $T/objs/srs ] && [ "$($T/objs/srs -v 2>&1)" = "$EXPECT_VER" ] && grep -q 'SRS_SANITIZER_BOOL false' $T/objs/srs_auto_headers.hpp 2>/dev/null && rtcp_fixed_bin; }
PWF_SRC=/root/.srs_deploy_pw_src
PWF_MAIN=/root/.srs_deploy_pw_main
SSHOPT="-o StrictHostKeyChecking=no -o UserKnownHostsFile=/dev/null -o LogLevel=ERROR -o ConnectTimeout=15"
LOG=/root/srs-node-install.log

G='\033[0;32m'; Y='\033[1;33m'; R='\033[0;31m'; N='\033[0m'
info(){ echo -e "${G}[INFO]${N} $*" | tee -a $LOG; }
warn(){ echo -e "${Y}[WARN]${N} $*" | tee -a $LOG; }
fail(){ echo -e "${R}[FAIL]${N} $*" | tee -a $LOG; }
die(){ fail "$*"; echo "详细日志: $LOG"; exit 1; }
OK=(); BAD=()
pass(){ OK+=("$1"); info "✅ $1"; }
nope(){ BAD+=("$1"); fail "❌ $1"; }

[ "$EUID" -eq 0 ] || die "请用 root 运行"
MODE="${1:-install}"
echo "==== $(date) mode=$MODE ====" >> $LOG

# ---------- 密码（源节点 / 主服务器；本机不需要） ----------
SRC_PW="${SRC_PW:-$SRS_PW}"; MAIN_PW="${MAIN_PW:-$SRS_PW}"
if [ -z "$SRC_PW" ]; then read -rsp "请输入源节点 $OLD_NODE 的 root 密码: " SRC_PW; echo; fi
if [ -z "$MAIN_PW" ]; then read -rsp "请输入主服务器 $MAIN_SRV 的 root 密码（回车=与源节点相同）: " MAIN_PW; echo; MAIN_PW="${MAIN_PW:-$SRC_PW}"; fi
[ -n "$SRC_PW" ] || die "密码为空"
umask 077; printf '%s' "$SRC_PW" > $PWF_SRC; printf '%s' "$MAIN_PW" > $PWF_MAIN; umask 022
trap 'rm -f $PWF_SRC $PWF_MAIN /tmp/srs_udp_probe.py /tmp/srs_register.sh' EXIT
pwf_for(){ [ "$1" = "$MAIN_SRV" ] && echo $PWF_MAIN || echo $PWF_SRC; }
rssh(){ sshpass -f "$(pwf_for "$1")" ssh $SSHOPT "root@$1" "${@:2}"; }   # rssh <host> <cmd>
PWF=$PWF_SRC   # rsync/scp 只对源节点用

# ---------- 公网 IP / 网卡 ----------
NIC=$(ip -o -4 route show to default | awk '{print $5}' | head -1)
if [ -z "$PUBLIC_IP" ]; then
  PUBLIC_IP=$(curl -s -m 3 http://100.100.100.200/latest/meta-data/eipv4 2>/dev/null | grep -E '^[0-9.]+$')
  [ -n "$PUBLIC_IP" ] || PUBLIC_IP=$(curl -4 -s -m 5 https://ifconfig.me 2>/dev/null | grep -E '^[0-9.]+$')
  [ -n "$PUBLIC_IP" ] || PUBLIC_IP=$(curl -4 -s -m 5 https://api.ipify.org 2>/dev/null | grep -E '^[0-9.]+$')
fi
[ -n "$PUBLIC_IP" ] || die "探测不到公网 IP，请用 PUBLIC_IP=x.x.x.x 指定"
info "本机公网 IP=$PUBLIC_IP  网卡=$NIC  源节点=$OLD_NODE  主服务器=$MAIN_SRV"

# =============================== 安装部分 ===============================
if [ "$MODE" = "install" ]; then
export DEBIAN_FRONTEND=noninteractive

info "[1/8] apt 依赖"
apt-get update -qq >>$LOG 2>&1
apt-get install -y -qq gcc g++ make cmake nasm patch autoconf automake libtool pkg-config unzip tcl \
  nginx sshpass rsync tcpdump sysstat net-tools python3 curl >>$LOG 2>&1 || die "apt 安装失败，看 $LOG"
# 小内存机（<3GB）编译 ffmpeg/srs 可能 OOM，没有 swap 就补 2G
MEM_MB=$(awk '/MemTotal/{print int($2/1024)}' /proc/meminfo)
if [ "$MEM_MB" -lt 3000 ] && [ "$(swapon --noheadings | wc -l)" -eq 0 ]; then
  info "内存 ${MEM_MB}MB 且无 swap，创建 /swapfile 2G"
  if fallocate -l 2G /swapfile && chmod 600 /swapfile && mkswap /swapfile >>$LOG 2>&1 && swapon /swapfile; then
    grep -q '^/swapfile' /etc/fstab || echo '/swapfile none swap sw 0 0' >> /etc/fstab
  else
    warn "swap 创建失败，继续（编译若 OOM 请手工加 swap 后 FORCE_BUILD=1 重跑）"
  fi
fi

info "[2/8] 从源节点 $OLD_NODE 同步源码与配置"
mkdir -p $SRS_ROOT /opt/srs-install $T/objs/nginx
sshpass -f $PWF rsync -a --delete -e "ssh $SSHOPT" --exclude='objs/' "root@$OLD_NODE:$T/" "$T/" >>$LOG 2>&1 || die "rsync 源码失败（密码/网络？）"
sshpass -f $PWF rsync -a -e "ssh $SSHOPT" "root@$OLD_NODE:$T/objs/nginx/html/" "$T/objs/nginx/html/" >>$LOG 2>&1
sshpass -f $PWF rsync -a -e "ssh $SSHOPT" "root@$OLD_NODE:/opt/srs-install/" /opt/srs-install/ >>$LOG 2>&1
sshpass -f $PWF scp $SSHOPT "root@$OLD_NODE:/etc/nginx/conf.d/nginx-srs-proxy.conf" /root/nginx-srs-proxy.conf >>$LOG 2>&1 || die "取 nginx 代理规则失败"
sshpass -f $PWF scp $SSHOPT "root@$OLD_NODE:/etc/systemd/system/srs.service" /root/srs.service >>$LOG 2>&1 || die "取 systemd 单元失败"
SRC_VER=$(grep -m1 VERSION_REVISION $T/src/core/srs_core_version6.hpp | awk '{print $3}')
info "源码版本 6.0.$SRC_VER（期望 $EXPECT_VER）"
rtcp_fixed_src || die "源节点 $OLD_NODE 的源码没打 RTCP 越界补丁（srs_kernel_rtc_rtcp.cpp 里没有「$RTCP_FIX_MARK」），换已打补丁的源节点（默认 110.42.9.179）"
info "源码已带 RTCP 越界补丁"

info "[3/8] 编译"
if [ "$FORCE_BUILD" != "1" ] && built_ok; then
  info "已存在 $EXPECT_VER（无 ASan）二进制，跳过编译（FORCE_BUILD=1 可强制）"
else
  cd $T || die "无 trunk"
  # ⚠️ 不要把主节点 srs_auto_headers.hpp 里的 --cc/--cxx/--ar/--ld/--randlib 传进来，新 configure 会判成交叉编译要求装 brew
  # 换过编译参数后 SRS 自身 .o 不会自动重编（3rdparty 缓存在 objs/Platform-* 保留，几分钟即可）
  rm -rf $T/objs/src $T/objs/srs $T/objs/srs_auto_headers.hpp
  info "configure $CFG_FLAGS --jobs=$(nproc)  （日志 $LOG，首次约 8~10 分钟）"
  ./configure $CFG_FLAGS --jobs=$(nproc) >>$LOG 2>&1 || die "configure 失败"
  make -j"$(nproc)" >>$LOG 2>&1 || die "make 失败"
fi
built_ok || die "二进制不合格: 版本=$($T/objs/srs -v 2>&1) sanitizer=$(grep -o 'SRS_SANITIZER_BOOL [a-z]*' $T/objs/srs_auto_headers.hpp)"

info "[4/8] srs.conf：只改 candidate"
[ -f /root/srs.conf.from_old.bak ] || cp $T/conf/srs.conf /root/srs.conf.from_old.bak
sed -i -E "s/^(\s*candidate\s+)[0-9.]+;/\1$PUBLIC_IP;/" $T/conf/srs.conf
grep -qE "candidate\s+$PUBLIC_IP;" $T/conf/srs.conf || die "candidate 替换失败，请检查 $T/conf/srs.conf"
# 回调统一走主机名（源节点配置里可能是旧 IP 或已是主机名）
sed -i -E "/^[0-9.]+[[:space:]]+$MAIN_HOST([[:space:]]|$)/d" /etc/hosts && echo "$MAIN_SRV $MAIN_HOST" >> /etc/hosts
sed -i -E "s#http://[^/: ]+:9999/api/srs/#http://$MAIN_HOST:9999/api/srs/#g" $T/conf/srs.conf
grep -q "on_publish http://$MAIN_HOST:9999" $T/conf/srs.conf || die "http_hooks 改成 $MAIN_HOST 失败"
# 不能只看返回码：带 ASan 的构建退出时 LeakSanitizer 会把 rc 变非零，以输出文字为准
ASAN_OPTIONS=detect_leaks=0 $T/objs/srs -t -c $T/conf/srs.conf 2>&1 | tee -a $LOG | grep -q "test is successful" || die "srs.conf 语法检查失败（看 $LOG）"

info "[5/8] systemd / nginx / sysctl / ufw / sysstat"
cp /root/srs.service /etc/systemd/system/srs.service
systemctl daemon-reload; systemctl enable srs >>$LOG 2>&1; systemctl restart srs; sleep 3
cp /root/nginx-srs-proxy.conf /etc/nginx/conf.d/nginx-srs-proxy.conf
rm -f /etc/nginx/sites-enabled/default
nginx -t >>$LOG 2>&1 || die "nginx -t 失败"
systemctl enable nginx >>$LOG 2>&1; systemctl restart nginx
cat > /etc/sysctl.d/90-srs.conf <<EOF
net.core.rmem_max = 16777216
net.core.wmem_max = 16777216
net.core.rmem_default = 1048576
net.core.wmem_default = 1048576
EOF
sysctl -p /etc/sysctl.d/90-srs.conf >>$LOG 2>&1
ufw --force reset >>$LOG 2>&1; ufw default deny incoming >>$LOG 2>&1; ufw default allow outgoing >>$LOG 2>&1
# SSH：除 22 外，把 sshd 实际在用的端口也放行（机房把 SSH 放在别的端口时，只放 22 会在 ufw 启用后把自己锁在外面）
SSH_PORTS=$( { ss -lntpH 2>/dev/null | awk '/"sshd"/{n=split($4,a,":"); print a[n]}'; sshd -T 2>/dev/null | awk '$1=="port"{print $2}'; echo "$SSH_CONNECTION" | awk '{print $4}'; echo 22; } | grep -E '^[0-9]+$' | sort -un | tr '\n' ' ')
info "ufw 放行 SSH 端口: $SSH_PORTS"
for p in $(for s in $SSH_PORTS; do echo "$s/tcp"; done) 1935/tcp 1985/tcp 7001/tcp 7999/udp 10080/udp 8890/udp 8889/tcp 8189/udp 8189/tcp; do ufw allow $p >>$LOG 2>&1; done   # 后 4 个给同机 SRT（MediaMTX）
ufw --force enable >>$LOG 2>&1
sed -i 's/^ENABLED="false"/ENABLED="true"/' /etc/default/sysstat
mkdir -p /etc/systemd/system/sysstat-collect.timer.d
printf '[Timer]\nOnCalendar=\nOnCalendar=*:00/1\n' > /etc/systemd/system/sysstat-collect.timer.d/override.conf
systemctl daemon-reload; systemctl enable --now sysstat >>$LOG 2>&1; systemctl restart sysstat

info "[6/8] 主服务器 $MAIN_SRV：白名单 + 节点表（幂等）"
cat > /tmp/srs_register.sh <<EOF
M='mysql -uroot -p"\$MYSQL_ROOT_PASSWORD" --default-character-set=utf8mb4 ai_device_control'
docker exec ai-device-mysql sh -c "\$M -e \"UPDATE system_config SET config_value=CONCAT(config_value,',$PUBLIC_IP') WHERE config_key='srs_allowed_ips' AND FIND_IN_SET('$PUBLIC_IP',config_value)=0;\"" 2>/dev/null
# 节点级别列（后端节点级别版本部署后才有）：有就写进新登记的那行，没有就先不写（读出来按级别1，部署后到总后台改）
LV_COL=\$(docker exec ai-device-mysql sh -c "\$M -N -e \"SHOW COLUMNS FROM stream_ip_config LIKE 'node_level';\"" 2>/dev/null)
if [ -n "\$LV_COL" ]; then
  docker exec ai-device-mysql sh -c "\$M -e \"INSERT INTO stream_ip_config (ip_address,port,carrier_type,priority,remark,enabled,max_connections,node_level,created_at,updated_at) SELECT '$PUBLIC_IP',1935,'ALL',$PRIORITY,'$REMARK',1,$MAX_CONN,$NODE_LEVEL,NOW(),NOW() FROM DUAL WHERE NOT EXISTS (SELECT 1 FROM stream_ip_config WHERE ip_address='$PUBLIC_IP');\"" 2>/dev/null
else
  echo "（主服务器后端还没有节点级别 node_level 列：本节点先按级别1 登记，后端部署后到总后台「SRS节点管理」改级别）"
  docker exec ai-device-mysql sh -c "\$M -e \"INSERT INTO stream_ip_config (ip_address,port,carrier_type,priority,remark,enabled,max_connections,created_at,updated_at) SELECT '$PUBLIC_IP',1935,'ALL',$PRIORITY,'$REMARK',1,$MAX_CONN,NOW(),NOW() FROM DUAL WHERE NOT EXISTS (SELECT 1 FROM stream_ip_config WHERE ip_address='$PUBLIC_IP');\"" 2>/dev/null
fi
echo "--- srs_allowed_ips ---"
docker exec ai-device-mysql sh -c "\$M -N -e \"SELECT config_value FROM system_config WHERE config_key='srs_allowed_ips';\"" 2>/dev/null
echo "--- stream_ip_config ---"
if [ -n "\$LV_COL" ]; then
  docker exec ai-device-mysql sh -c "\$M -e \"SELECT id,ip_address,port,priority,enabled,max_connections,IFNULL(node_level,1) AS level,remark FROM stream_ip_config ORDER BY priority,id;\"" 2>/dev/null
else
  docker exec ai-device-mysql sh -c "\$M -e \"SELECT id,ip_address,port,priority,enabled,max_connections,remark FROM stream_ip_config ORDER BY priority,id;\"" 2>/dev/null
fi
EOF
REG_OUT=$(rssh $MAIN_SRV 'bash -s' < /tmp/srs_register.sh 2>&1) || warn "主服务器注册命令有报错，见下"
echo "$REG_OUT" | tee -a $LOG
echo "$REG_OUT" | grep -q "$PUBLIC_IP" || die "主服务器上没看到 $PUBLIC_IP，注册失败"
fi   # ---- install 结束 ----

# =============================== 自检 + 外网验证 ===============================
info "[7/8] 本机自检"
[ "$($T/objs/srs -v 2>&1)" = "$EXPECT_VER" ] && pass "SRS 版本 $EXPECT_VER" || nope "SRS 版本不对: $($T/objs/srs -v 2>&1)"
rtcp_fixed_bin && pass "RTCP 越界补丁已编进二进制" || nope "二进制没有 RTCP 越界补丁，换已打补丁的源节点后 FORCE_BUILD=1 重跑"
grep -q 'SRS_SANITIZER_BOOL false' $T/objs/srs_auto_headers.hpp 2>/dev/null && pass "未启用 AddressSanitizer（生产构建）" || nope "构建带 AddressSanitizer（CPU/内存翻倍），需 FORCE_BUILD=1 重编"
grep -qE "candidate\s+$PUBLIC_IP;" $T/conf/srs.conf && pass "candidate=$PUBLIC_IP" || nope "candidate 不是 $PUBLIC_IP"
grep -q "on_publish http://$MAIN_HOST:9999" $T/conf/srs.conf && pass "http_hooks → $MAIN_HOST:9999" || nope "http_hooks 不指向 $MAIN_HOST"
[ "$(getent hosts $MAIN_HOST | awk '{print $1}')" = "$MAIN_SRV" ] && pass "$MAIN_HOST → $MAIN_SRV（/etc/hosts）" || nope "/etc/hosts 里 $MAIN_HOST 不是 $MAIN_SRV"
[ "$(systemctl is-active srs)" = active ] && pass "srs.service active" || nope "srs.service 未运行"
[ "$(systemctl is-active nginx)" = active ] && pass "nginx active" || nope "nginx 未运行"
[ "$(systemctl is-active sysstat-collect.timer 2>/dev/null)" = active ] && pass "sysstat 1 分钟采集" || warn "sysstat 定时器未激活"
L=$(ss -lntup 2>/dev/null)
for e in "udp.*:7999" "udp.*:10080" "tcp.*:1935" "tcp.*127.0.0.1:1986" "tcp.*:7001" "tcp.*:1985"; do
  echo "$L" | grep -qE "$e" && pass "监听 $e" || nope "未监听 $e"
done
V=$(curl -s -m 5 http://127.0.0.1:1986/api/v1/versions | grep -o '"version":"[0-9.]*"')
[ -n "$V" ] && pass "本地 API $V" || nope "本地 1986 API 无响应"
C=$(curl -s -m 5 -o /dev/null -w '%{http_code}' http://127.0.0.1:1985/api/v1/versions)
[ "$C" = 403 ] && pass "nginx 1985 拦管理 API (403)" || nope "nginx 1985 /api 返回 $C（应 403）"
C=$(curl -s -m 5 -o /dev/null -w '%{http_code}' -X POST http://127.0.0.1:1985/rtc/v1/whep/)
[ "$C" != 403 ] && [ "$C" != 000 ] && pass "nginx 1985 放行 /rtc/ (http $C)" || nope "nginx 1985 /rtc/ 返回 $C"
C=$(curl -s -m 6 -o /dev/null -w '%{http_code}' -X POST -H 'Content-Type: application/json' \
   -d '{"action":"on_play","ip":"1.1.1.1","vhost":"__defaultVhost__","app":"tenantA","stream":"probe_test","param":""}' \
   http://$MAIN_HOST:9999/api/srs/on_play)
[ "$C" = 200 ] || [ "$C" = 403 ] && pass "回调可达主服务器 (http $C；403=业务拒假流名，属正常)" || nope "回调打不到 $MAIN_HOST:9999 (http $C)"
WL=$(rssh $MAIN_SRV "docker exec ai-device-mysql sh -c 'mysql -uroot -p\"\$MYSQL_ROOT_PASSWORD\" -N ai_device_control -e \"SELECT config_value FROM system_config WHERE config_key=\\\"srs_allowed_ips\\\";\"' 2>/dev/null")
echo "$WL" | grep -q "$PUBLIC_IP" && pass "主服务器白名单含 $PUBLIC_IP" || nope "主服务器白名单不含 $PUBLIC_IP（当前: $WL）"
NODE=$(rssh $MAIN_SRV "docker exec ai-device-mysql sh -c 'mysql -uroot -p\"\$MYSQL_ROOT_PASSWORD\" -N ai_device_control -e \"SELECT CONCAT(id,\\\":prio=\\\",priority,\\\":max=\\\",max_connections,\\\":enabled=\\\",CAST(enabled AS UNSIGNED)) FROM stream_ip_config WHERE ip_address=\\\"$PUBLIC_IP\\\";\"' 2>/dev/null")
[ -n "$NODE" ] && pass "主服务器节点表已登记 id$NODE" || nope "主服务器 stream_ip_config 无 $PUBLIC_IP"

info "[8/8] 借源节点 $OLD_NODE 从外网探测本机端口"
cat > /tmp/srs_udp_probe.py <<EOF
import socket,time
s=socket.socket(socket.AF_INET,socket.SOCK_DGRAM)
for p in (7999,7999,7999,10080,10080,10080):
    s.sendto(b'udp-probe-from-old-node',('$PUBLIC_IP',p)); time.sleep(0.25)
print('sent')
EOF
# 只抓来源=老机的包：节点上若已有真实媒体流，7999 会瞬间把 -c 名额吃光导致 10080 误报
timeout 25 tcpdump -ni "$NIC" "udp and src host $OLD_NODE and (dst port 7999 or dst port 10080)" -c 6 > /tmp/srs_udp_cap.log 2>&1 &
TD=$!; sleep 2
TCP_OUT=$(rssh $OLD_NODE "for p in 1935 1985 7001; do timeout 4 bash -c \"cat < /dev/null > /dev/tcp/$PUBLIC_IP/\$p\" 2>/dev/null && echo \"tcp \$p open\" || echo \"tcp \$p CLOSED\"; done" 2>/dev/null)
echo "$TCP_OUT" | tee -a $LOG
for p in 1935 1985 7001; do echo "$TCP_OUT" | grep -q "tcp $p open" && pass "外网 TCP $p 可达" || nope "外网 TCP $p 不通（云控制台防火墙/安全组未放行？）"; done
rssh $OLD_NODE 'python3 -' < /tmp/srs_udp_probe.py >/dev/null 2>&1
sleep 3; kill $TD 2>/dev/null; wait $TD 2>/dev/null
grep -q "\.7999: UDP" /tmp/srs_udp_cap.log 2>/dev/null && pass "外网 UDP 7999 可达" || nope "外网 UDP 7999 不通（WebRTC 媒体口，必须放行！）"
grep -q "\.10080: UDP" /tmp/srs_udp_cap.log 2>/dev/null && pass "外网 UDP 10080 可达" || nope "外网 UDP 10080 不通（SRT 推流口）"
C=$(curl -s -m 6 -o /dev/null -w '%{http_code}' "http://$PUBLIC_IP:1985/api/v1/versions")
[ "$C" = 403 ] && pass "公网 $PUBLIC_IP:1985 走 nginx 规则 (403)" || warn "公网 1985 返回 $C"

# =============================== 汇总 ===============================
echo; echo "==================== 核对表 ($PUBLIC_IP) ===================="
for x in "${OK[@]}";  do echo -e "  ${G}✅${N} $x"; done
for x in "${BAD[@]}"; do echo -e "  ${R}❌${N} $x"; done
echo "============================================================="
if [ ${#BAD[@]} -eq 0 ]; then
  info "全部通过。节点已就位，等待灰度点名。"
else
  warn "${#BAD[@]} 项未通过。若只是外网端口不通 → 去云控制台防火墙/安全组放行 TCP 1935/1985/7001、UDP 7999/10080，然后执行:  SRS_PW='...' bash $0 verify"
fi
cat <<EOF

后续步骤：
  1. 灰度点名：总后台 用户管理 → 测试账号（iOS/Android 都行）→ 操作 → 推流IP → 选 $PUBLIC_IP；改回「自动匹配」即取消指定
  2. 首次推拉流后核对：本机  curl -s 127.0.0.1:1986/api/v1/streams/   能看到流与 kbps
                      主服务器 docker logs --since 10m ai-device-app | grep $PUBLIC_IP   有 on_publish/on_play
  3. 观察 2~4 周：sar -n DEV -f /var/log/sysstat/saDD（1 分钟粒度）晚高峰是否被平切；tail objs/srs.log 看 NACK/DTLS
  4. 通过后到 stream_ip_config 把本节点 priority 调到老节点(100)之前、max_connections 调大，逐步迁流量
日志: $LOG    原始 srs.conf 备份: /root/srs.conf.from_old.bak
EOF
[ ${#BAD[@]} -eq 0 ]
