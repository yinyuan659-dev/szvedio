#!/bin/bash
# ============================================================================
# 金凤凰 ToDesk 节点（PC 远程控制的打洞 / 中转，coturn）一键部署脚本
# Ubuntu 22.04/24.04，在【节点】上以 root 运行。
#
# 可以和 SRS / MediaMTX 装在同一台机器上，端口不重叠：
#   SRS       1935 1985 7001/tcp  7999 10080/udp
#   MediaMTX  8889/tcp  8890 8189/udp  8189/tcp
#   coturn    3478/tcp+udp（打洞 + 中转入口）  49160-49999/udp（中转用）
# 但带宽是共用的：两台电脑打洞不通、走中转时，画面流量一进一出都过本机。
#
# 做什么：
#   1. apt 装 coturn
#   2. 写 /etc/turnserver.conf：
#        - 账号 = 后端按次发的临时账号（use-auth-secret），密钥来自总后台「ToDesk 节点」卡片
#        - 只中转 UDP，不许转发到本机回环 / 内网地址（防止有人借中转碰到本机只对内开放的接口）
#        - 每个会话限速（默认 12Mbps，高清档 10Mbps 够用）+ 同时会话数上限
#   3. systemd 开机自启；ufw 开着就放行端口（没开不动它）
#   4. 自检：服务 / 监听 / 本机 STUN 应答 / 用临时账号申请一次中转地址
#
# 用法：
#   TURN_SECRET='总后台显示的中转密钥' bash todesk-node-install.sh          # 安装（没设 TURN_SECRET 会不回显地问一次）
#   TURN_SECRET='...' PUBLIC_IP=1.2.3.4 bash todesk-node-install.sh        # 公网 IP 自动探测不准时手工指定
#   TURN_SECRET='...' MAX_MBPS=20 MAX_SESSIONS=100 bash todesk-node-install.sh
#   TURN_SECRET='...' bash todesk-node-install.sh verify                   # 只自检，不改配置
#   bash todesk-node-install.sh uninstall                                  # 停用 coturn（配置留着）
#   FORCE_REINSTALL=1 ...                                                  # 本机 coturn 已有别的配置时强制覆盖（旧配置自动备份）
#
# 密钥只写进 /etc/turnserver.conf（权限 640），不打印、不进日志。
# 装完到总后台「SRS节点管理」或「SRT管理 → 节点管理」把这台节点勾上「ToDesk」才会下发给 PC 端。
# 云厂商的安全组 / 轻量防火墙要另外手动放行：TCP 3478、UDP 3478、UDP 49160-49999。
# ============================================================================
if grep -q $'\r' "$0" 2>/dev/null; then sed -i 's/\r$//' "$0"; exec bash "$0" "$@"; fi
set -o pipefail

# ---------- 可覆盖参数 ----------
TURN_PORT=3478
MIN_PORT="${MIN_PORT:-49160}"
MAX_PORT="${MAX_PORT:-49999}"
MAX_MBPS="${MAX_MBPS:-12}"                 # 每个会话的限速（Mbps，上下行分开算）；0 = 不限
MAX_SESSIONS="${MAX_SESSIONS:-200}"        # 同时中转的会话数上限（一次远程控制占 2 个）
REALM="${REALM:-jinfenghuang-todesk}"
FORCE_REINSTALL="${FORCE_REINSTALL:-0}"
CONF=/etc/turnserver.conf
MARK=/etc/turnserver.todesk-node             # 本脚本装过的标记（有它才允许直接重跑覆盖配置）
LOGDIR=/var/log/turnserver
LOG=/root/todesk-node-install.log

G='\033[0;32m'; Y='\033[1;33m'; R='\033[0;31m'; N='\033[0m'
info(){ echo -e "${G}[INFO]${N} $*" | tee -a $LOG; }
warn(){ echo -e "${Y}[WARN]${N} $*" | tee -a $LOG; }
fail(){ echo -e "${R}[FAIL]${N} $*" | tee -a $LOG; }
die(){ fail "$*"; echo "详细日志: $LOG"; exit 1; }
OK=(); BAD=()
pass(){ OK+=("$1"); info "✅ $1"; }
nope(){ BAD+=("$1"); fail "❌ $1"; }

MODE="${1:-install}"
[ "$(id -u)" = 0 ] || die "请用 root 运行"
echo "===== $(date '+%F %T') todesk-node-install $MODE =====" >> $LOG

# ---------- 卸载 ----------
if [ "$MODE" = uninstall ]; then
  systemctl disable --now coturn >>$LOG 2>&1
  rm -f $MARK
  info "coturn 已停用（配置 $CONF 留着，重新安装会覆盖）。记得到总后台把这台节点的「ToDesk」勾掉。"
  exit 0
fi
[ "$MODE" = install ] || [ "$MODE" = verify ] || die "用法: bash todesk-node-install.sh [install|verify|uninstall]"

# ---------- 密钥（不回显、不落日志）----------
if [ -z "$TURN_SECRET" ] && [ "$MODE" = verify ] && [ -r $CONF ]; then
  TURN_SECRET="$(sed -n 's/^static-auth-secret=//p' $CONF | head -1)"
fi
if [ -z "$TURN_SECRET" ]; then
  [ -t 0 ] || die "没有 TURN_SECRET（总后台「ToDesk 节点」卡片里的中转密钥）"
  read -rs -p "中转密钥（总后台「ToDesk 节点」卡片里显示的，输入不回显）: " TURN_SECRET; echo
fi
[ "${#TURN_SECRET}" -ge 16 ] || die "中转密钥太短（应该是总后台显示的那一长串）"
case "$TURN_SECRET" in *[!A-Za-z0-9_-]*) die "中转密钥里有意外的字符，请原样复制总后台显示的那一串";; esac

# ---------- 公网 / 内网 IP ----------
is_ip(){ [[ "$1" =~ ^[0-9]+\.[0-9]+\.[0-9]+\.[0-9]+$ ]]; }
if [ -z "$PUBLIC_IP" ]; then
  for u in https://api.ipify.org https://ifconfig.me http://members.3322.org/dyndns/getip; do
    PUBLIC_IP="$(curl -fsS --max-time 6 "$u" 2>/dev/null | tr -d '[:space:]')"
    is_ip "$PUBLIC_IP" && break
    PUBLIC_IP=""
  done
fi
is_ip "$PUBLIC_IP" || die "公网 IP 探测失败，请用 PUBLIC_IP=x.x.x.x 指定"
LOCAL_IP="$(ip -4 route get 1.1.1.1 2>/dev/null | sed -n 's/.* src \([0-9.]*\).*/\1/p' | head -1)"
is_ip "$LOCAL_IP" || LOCAL_IP="$PUBLIC_IP"
info "公网 IP $PUBLIC_IP，本机网卡 IP $LOCAL_IP"

if [ "$MODE" = install ]; then
  # ---------- 1. 安装 ----------
  command -v apt-get >/dev/null 2>&1 || die "只支持 Ubuntu / Debian（apt）"
  if [ -f $CONF ] && [ ! -f $MARK ] && grep -qE '^(lt-cred-mech|user=|static-auth-secret=)' $CONF && [ "$FORCE_REINSTALL" != 1 ]; then
    die "本机 coturn 已经有别的配置（不是本脚本装的）。确认可以覆盖再加 FORCE_REINSTALL=1 重跑，旧配置会自动备份"
  fi
  info "[1/4] 安装 coturn"
  export DEBIAN_FRONTEND=noninteractive
  apt-get update -y >>$LOG 2>&1
  apt-get install -y coturn curl openssl >>$LOG 2>&1 || die "apt 安装 coturn 失败，看 $LOG"
  command -v turnserver >/dev/null 2>&1 || die "装完找不到 turnserver"

  # ---------- 2. 配置 ----------
  info "[2/4] 写配置 $CONF"
  [ -f $CONF ] && cp -f $CONF "$CONF.bak.$(date +%Y%m%d%H%M%S)"
  EXTERNAL="$PUBLIC_IP"
  [ "$LOCAL_IP" != "$PUBLIC_IP" ] && EXTERNAL="$PUBLIC_IP/$LOCAL_IP"     # 云上常见：网卡是内网 IP，公网 IP 由云做映射
  umask 027
  {
    echo "# 金凤凰 ToDesk 节点（PC 远程控制打洞 / 中转）—— todesk-node-install.sh 生成于 $(date '+%F %T')"
    echo "listening-port=$TURN_PORT"
    echo "listening-ip=0.0.0.0"
    echo "external-ip=$EXTERNAL"
    echo "min-port=$MIN_PORT"
    echo "max-port=$MAX_PORT"
    echo "realm=$REALM"
    echo "fingerprint"
    echo "# 账号：后端按次发的临时账号（用户名 = 到期时间:标识，密码 = HMAC），不用固定账号"
    echo "use-auth-secret"
    echo "static-auth-secret=$TURN_SECRET"
    echo "stale-nonce=600"
    echo "# 只做 UDP 中转；不开 TLS / DTLS / 管理口"
    echo "no-tcp-relay"
    echo "no-tls"
    echo "no-dtls"
    echo "no-cli"
    echo "no-multicast-peers"
    echo "# 不许把流量转发到本机回环 / 内网 / 保留地址（防止借中转碰到只对内开放的接口）"
    echo "denied-peer-ip=0.0.0.0-0.255.255.255"
    echo "denied-peer-ip=10.0.0.0-10.255.255.255"
    echo "denied-peer-ip=100.64.0.0-100.127.255.255"
    echo "denied-peer-ip=127.0.0.0-127.255.255.255"
    echo "denied-peer-ip=169.254.0.0-169.254.255.255"
    echo "denied-peer-ip=172.16.0.0-172.31.255.255"
    echo "denied-peer-ip=192.168.0.0-192.168.255.255"
    echo "denied-peer-ip=224.0.0.0-255.255.255.255"
    echo "denied-peer-ip=::1"
    echo "denied-peer-ip=fc00::-fdff:ffff:ffff:ffff:ffff:ffff:ffff:ffff"
    echo "denied-peer-ip=fe80::-febf:ffff:ffff:ffff:ffff:ffff:ffff:ffff"
    if [ "$LOCAL_IP" != "$PUBLIC_IP" ]; then
      echo "# 两台电脑都只能走中转时，流量是「本机中转地址 → 本机中转地址」，要放行本机自己的网卡 IP"
      echo "allowed-peer-ip=$LOCAL_IP"
    fi
    echo "# 限速 / 限量"
    [ "$MAX_MBPS" -gt 0 ] 2>/dev/null && echo "max-bps=$((MAX_MBPS * 125000))"
    echo "total-quota=$MAX_SESSIONS"
    echo "user-quota=4"
    echo "log-file=$LOGDIR/turnserver.log"
    echo "simple-log"
    echo "new-log-timestamp"
  } > $CONF
  umask 022
  chown root:turnserver $CONF 2>/dev/null || chmod 644 $CONF      # turnserver 用户要能读；没有这个组就退回 644
  mkdir -p $LOGDIR && chown turnserver:turnserver $LOGDIR 2>/dev/null
  [ -f /etc/default/coturn ] && sed -i 's/^#\?TURNSERVER_ENABLED=.*/TURNSERVER_ENABLED=1/' /etc/default/coturn
  touch $MARK

  # ---------- 3. 服务 / 防火墙 ----------
  info "[3/4] 启动 coturn + 防火墙"
  systemctl enable coturn >>$LOG 2>&1
  systemctl restart coturn >>$LOG 2>&1 || die "coturn 启动失败：journalctl -u coturn -n 50"
  sleep 2
  if command -v ufw >/dev/null 2>&1 && ufw status 2>/dev/null | grep -q "Status: active"; then
    for p in $TURN_PORT/tcp $TURN_PORT/udp $MIN_PORT:$MAX_PORT/udp; do ufw allow "$p" >>$LOG 2>&1; done
    info "ufw 已放行 $TURN_PORT/tcp $TURN_PORT/udp $MIN_PORT:$MAX_PORT/udp"
  else
    warn "ufw 没开，本脚本不动防火墙；如果有别的防火墙请自己放行 $TURN_PORT/tcp $TURN_PORT/udp $MIN_PORT:$MAX_PORT/udp"
  fi
fi

# ---------- 4. 自检 ----------
info "[4/4] 自检"
[ "$(systemctl is-active coturn 2>/dev/null)" = active ] && pass "coturn 服务在运行" || nope "coturn 服务没在运行（journalctl -u coturn -n 50）"
[ "$(systemctl is-enabled coturn 2>/dev/null)" = enabled ] && pass "开机自启" || nope "没设开机自启"
ss -lun 2>/dev/null | grep -q ":$TURN_PORT " && pass "UDP $TURN_PORT 在监听" || nope "UDP $TURN_PORT 没在监听"
ss -ltn 2>/dev/null | grep -q ":$TURN_PORT " && pass "TCP $TURN_PORT 在监听" || nope "TCP $TURN_PORT 没在监听"
grep -q '^use-auth-secret' $CONF 2>/dev/null && grep -q '^static-auth-secret=' $CONF 2>/dev/null \
  && pass "账号方式 = 后端按次发的临时账号" || nope "$CONF 里没有 use-auth-secret / static-auth-secret"
[ "$(sed -n 's/^static-auth-secret=//p' $CONF 2>/dev/null | head -1)" = "$TURN_SECRET" ] \
  && pass "密钥和这次给的一致" || nope "配置里的密钥和这次给的不一样（总后台的密钥变过？重新 install）"
grep -q '^denied-peer-ip=127.0.0.0' $CONF 2>/dev/null && grep -q '^no-tcp-relay' $CONF 2>/dev/null \
  && pass "禁止转发到回环 / 内网，只中转 UDP" || nope "$CONF 里缺转发限制"
if command -v turnutils_stunclient >/dev/null 2>&1; then
  turnutils_stunclient -p $TURN_PORT 127.0.0.1 2>&1 | grep -qi "reflexive" && pass "本机 STUN 有应答" || nope "本机 STUN 没应答"
fi
if command -v turnutils_uclient >/dev/null 2>&1 && command -v openssl >/dev/null 2>&1; then
  # 和后端同一个算法现算一个 10 分钟有效的临时账号，申请一次中转地址（-x 不真的收发数据）
  U="$(( $(date +%s) + 600 )):selftest"
  P="$(printf '%s' "$U" | openssl dgst -sha1 -hmac "$TURN_SECRET" -binary | base64)"
  OUT="$(timeout 20 turnutils_uclient -u "$U" -w "$P" -p $TURN_PORT -n 1 -m 1 -c -y "$LOCAL_IP" 2>&1)"
  if echo "$OUT" | grep -qiE "allocate.*success|tot_send_msgs|Total transmit time"; then pass "用临时账号申请中转地址成功"
  elif echo "$OUT" | grep -qiE "401|Unauthorized|error 401"; then nope "临时账号被拒（密钥不对，或本机时间不准：$(date '+%F %T')）"
  else warn "中转地址申请的结果没看懂，不算通过也不算失败（请以 PC 端 rc.txt 里有没有 relay 候选为准）"; fi
  WRONG="$(timeout 10 turnutils_uclient -u "$U" -w "wrong-password" -p $TURN_PORT -n 1 -m 1 -c -y "$LOCAL_IP" 2>&1)"
  echo "$WRONG" | grep -qiE "allocate.*success" && nope "错的密码也能申请到中转地址（鉴权没生效！）"
fi
date -u '+%s' >/dev/null && info "本机时间 $(date '+%F %T %Z')（临时账号按到期时间验证，本机时间差太多会全部被拒）"

echo
info "通过 ${#OK[@]} 项，失败 ${#BAD[@]} 项"
for b in "${BAD[@]}"; do fail "  - $b"; done
echo
echo "接下来："
echo "  1. 云厂商安全组 / 轻量防火墙放行：TCP $TURN_PORT、UDP $TURN_PORT、UDP $MIN_PORT-$MAX_PORT（脚本管不到云上的防火墙）"
echo "  2. 总后台「SRS节点管理」或「SRT管理 → 节点管理」把这台节点（$PUBLIC_IP）勾上「ToDesk」"
echo "  3. 两台电脑连一次，看 PC 端程序目录下 rc.txt：启动那行写着「STUN $PUBLIC_IP:$TURN_PORT」且候选里有「typ srflx」= 打洞可用；候选里有「typ relay」= 中转可用"
echo "详细日志: $LOG"
[ ${#BAD[@]} -eq 0 ]
