#!/usr/bin/env bash
###############################################################################
# install-coturn.sh  —  CentOS 一键部署 TURN/STUN(coturn) 服务器
#
# 适配本项目后端约定（参见 连接方式-SRS-P2P-后端核对与优化文档.md / AuthController.java）：
#   - 登录接口下发 iceServers（标准 WebRTC 格式 urls/username/credential）
#   - 后台「STUN/TURN 节点管理」把节点存进 system_config.p2p.ice.servers (JSON)
#   - 采用【静态长期凭证 lt-cred-mech】(user=用户名:密码)，与后台默认 p2puser 一致
#     客户端拿到固定 username/credential 即可中继，无需 REST/HMAC 时效凭证。
#
# 用法：
#   1) 上传到 CentOS 服务器，例如 /root/install-coturn.sh
#   2) chmod +x install-coturn.sh
#   3) 直接运行（交互式询问公网IP/账号/密码）：
#        ./install-coturn.sh
#      或非交互（推荐，参数化）：
#        PUBLIC_IP=1.2.3.4 TURN_USER=p2puser TURN_PASS='强密码' REALM=acard.turn ./install-coturn.sh
#
# 运行结束会打印：① 服务状态 ② 自检结果 ③ 直接粘进后台的 iceServers JSON
###############################################################################
set -euo pipefail

# ----------------------------- 可调参数 --------------------------------------
PUBLIC_IP="${PUBLIC_IP:-}"                 # 服务器公网IP（阿里云公网/弹性IP）。留空则尝试自动探测
LISTEN_PORT="${LISTEN_PORT:-3478}"         # STUN/TURN 主端口 (UDP+TCP)
TLS_PORT="${TLS_PORT:-5349}"               # TURNS/TLS 端口 (可选)
ENABLE_TLS="${ENABLE_TLS:-0}"              # 1=启用 turns(TLS)，需要证书；0=只用明文 turn
MIN_PORT="${MIN_PORT:-49152}"             # 中继端口范围下限
MAX_PORT="${MAX_PORT:-49500}"             # 中继端口范围上限（范围越大并发越高，阿里云安全组要全开）
TURN_USER="${TURN_USER:-p2puser}"          # 静态长期凭证用户名（与后台保持一致）
TURN_PASS="${TURN_PASS:-}"                 # 静态长期凭证密码（留空则自动生成）
REALM="${REALM:-acard.turn}"               # TURN realm，可随意，建议用域名风格
TURN_REGION="${TURN_REGION:-cn}"           # 仅用于生成后台 JSON 的 region 字段 (cn/hk/sg/us/jp/global)
TLS_CERT="${TLS_CERT:-/etc/coturn/turn.crt}"
TLS_KEY="${TLS_KEY:-/etc/coturn/turn.key}"
# -----------------------------------------------------------------------------

log()  { printf '\033[1;32m[+]\033[0m %s\n' "$*"; }
warn() { printf '\033[1;33m[!]\033[0m %s\n' "$*"; }
err()  { printf '\033[1;31m[x]\033[0m %s\n' "$*" >&2; }
die()  { err "$*"; exit 1; }

[ "$(id -u)" -eq 0 ] || die "请用 root 运行（sudo -i 后再执行）。"

# ------------------------- 1. 探测公网 IP -------------------------------------
detect_public_ip() {
  local ip=""
  for url in "http://100.100.100.200/latest/meta-data/eipv4" \
             "http://100.100.100.200/latest/meta-data/public-ipv4" \
             "https://api.ipify.org" "https://ifconfig.me"; do
    ip="$(curl -fsS --max-time 4 "$url" 2>/dev/null || true)"
    if printf '%s' "$ip" | grep -Eq '^[0-9]+(\.[0-9]+){3}$'; then
      printf '%s' "$ip"; return 0
    fi
  done
  return 1
}

if [ -z "$PUBLIC_IP" ]; then
  log "未指定 PUBLIC_IP，尝试自动探测公网IP..."
  if PUBLIC_IP="$(detect_public_ip)"; then
    log "探测到公网IP: $PUBLIC_IP"
  else
    if [ -t 0 ]; then
      read -r -p "无法自动探测，请输入服务器公网IP: " PUBLIC_IP
    fi
  fi
fi
printf '%s' "$PUBLIC_IP" | grep -Eq '^[0-9]+(\.[0-9]+){3}$' \
  || die "公网IP无效: '$PUBLIC_IP'。请用 PUBLIC_IP=x.x.x.x 重新运行。"

# ------------------------- 2. 凭证 --------------------------------------------
if [ -z "$TURN_PASS" ]; then
  TURN_PASS="$(tr -dc 'A-Za-z0-9' </dev/urandom | head -c 20)"
  warn "未指定 TURN_PASS，已自动生成随机密码：$TURN_PASS"
fi

# ------------------------- 3. 安装 coturn -------------------------------------
install_pkg() {
  if command -v dnf >/dev/null 2>&1; then
    log "使用 dnf 安装 coturn ..."
    dnf install -y epel-release || true
    dnf install -y coturn curl
  elif command -v yum >/dev/null 2>&1; then
    log "使用 yum 安装 coturn ..."
    yum install -y epel-release || true
    yum install -y coturn curl
  else
    die "未找到 dnf/yum，当前似乎不是 CentOS/RHEL 系。"
  fi
}
if command -v turnserver >/dev/null 2>&1; then
  log "coturn 已安装，跳过安装步骤。"
else
  install_pkg
fi
command -v turnserver >/dev/null 2>&1 || die "coturn 安装失败。"

# ------------------------- 4. 写配置 -----------------------------------------
CONF="/etc/coturn/turnserver.conf"
[ -d /etc/coturn ] || mkdir -p /etc/coturn
if [ -f "$CONF" ]; then
  cp -f "$CONF" "${CONF}.bak.$(date +%Y%m%d%H%M%S)"
  log "已备份原配置到 ${CONF}.bak.*"
fi

# 同时维护 /etc/sysconfig/coturn 让 systemd 服务读到这份配置
if [ -f /etc/sysconfig/coturn ]; then
  sed -i 's/^#\?CONFIG=.*/CONFIG=\/etc\/coturn\/turnserver.conf/' /etc/sysconfig/coturn || true
else
  echo 'CONFIG=/etc/coturn/turnserver.conf' > /etc/sysconfig/coturn
fi

{
  echo "# coturn 配置 —— 由 install-coturn.sh 生成于 $(date '+%F %T')"
  echo "listening-port=${LISTEN_PORT}"
  echo "fingerprint"
  echo "lt-cred-mech"
  echo "user=${TURN_USER}:${TURN_PASS}"
  echo "realm=${REALM}"
  echo "listening-ip=0.0.0.0"
  echo "relay-ip=${PUBLIC_IP}"
  echo "external-ip=${PUBLIC_IP}"
  echo "min-port=${MIN_PORT}"
  echo "max-port=${MAX_PORT}"
  echo "no-multicast-peers"
  echo "no-loopback-peers"
  echo "stale-nonce=600"
  echo "max-bps=0"
  echo "no-cli"
  echo "pidfile=/var/run/turnserver.pid"
  echo "log-file=/var/log/turnserver.log"
  echo "simple-log"
  if [ "$ENABLE_TLS" = "1" ]; then
    echo "tls-listening-port=${TLS_PORT}"
    echo "cert=${TLS_CERT}"
    echo "pkey=${TLS_KEY}"
  else
    echo "no-tls"
    echo "no-dtls"
  fi
} > "$CONF"
log "配置已写入 $CONF"

# ------------------------- 5. 开机自启 + 启动 --------------------------------
systemctl enable coturn >/dev/null 2>&1 || true
systemctl restart coturn
sleep 1
if systemctl is-active --quiet coturn; then
  log "coturn 已启动并设为开机自启。"
else
  err "coturn 启动失败，最近日志："
  journalctl -u coturn -n 30 --no-pager || true
  die "请检查端口占用 / 配置后重试。"
fi

# ------------------------- 6. 放行本机防火墙 ---------------------------------
if command -v firewall-cmd >/dev/null 2>&1 && systemctl is-active --quiet firewalld; then
  log "检测到 firewalld，放行 TURN 端口 ..."
  firewall-cmd --permanent --add-port=${LISTEN_PORT}/udp >/dev/null
  firewall-cmd --permanent --add-port=${LISTEN_PORT}/tcp >/dev/null
  firewall-cmd --permanent --add-port=${MIN_PORT}-${MAX_PORT}/udp >/dev/null
  [ "$ENABLE_TLS" = "1" ] && firewall-cmd --permanent --add-port=${TLS_PORT}/tcp >/dev/null
  firewall-cmd --reload >/dev/null
  log "firewalld 已放行。"
else
  warn "未启用 firewalld（或用 iptables/安全组）。请确保下方端口在阿里云安全组放行。"
fi

# ------------------------- 7. 自检 -------------------------------------------
log "本机端口监听情况："
(ss -lunp 2>/dev/null | grep -E ":${LISTEN_PORT}\b" || true)
(ss -ltnp 2>/dev/null | grep -E ":${LISTEN_PORT}\b" || true)

# ------------------------- 8. 输出后台 JSON + 操作指引 ------------------------
TURN_URLS="\"turn:${PUBLIC_IP}:${LISTEN_PORT}?transport=udp\",\"turn:${PUBLIC_IP}:${LISTEN_PORT}?transport=tcp\""
[ "$ENABLE_TLS" = "1" ] && TURN_URLS="${TURN_URLS},\"turns:${PUBLIC_IP}:${TLS_PORT}?transport=tcp\""

ICE_JSON=$(cat <<JSON
[
  { "urls": [${TURN_URLS}], "username": "${TURN_USER}", "credential": "${TURN_PASS}", "region": "${TURN_REGION}" }
]
JSON
)

cat <<EOF

=============================================================================
 ✅ coturn 部署完成
=============================================================================
 公网IP      : ${PUBLIC_IP}
 主端口      : ${LISTEN_PORT} (UDP + TCP)
 中继端口段  : ${MIN_PORT}-${MAX_PORT} (UDP)
 TLS         : $([ "$ENABLE_TLS" = "1" ] && echo "开启(${TLS_PORT}/tcp)" || echo "关闭")
 用户名      : ${TURN_USER}
 密码        : ${TURN_PASS}
 realm       : ${REALM}

-----------------------------------------------------------------------------
 阿里云安全组 / 防火墙 必须放行的端口（入方向）：
   - ${LISTEN_PORT}/UDP   （TURN/STUN 主端口，必开）
   - ${LISTEN_PORT}/TCP   （TURN over TCP，建议开，弱网/防火墙穿透）
   - ${MIN_PORT}-${MAX_PORT}/UDP  （中继数据端口段，必开，否则连得上但中继不了）
$([ "$ENABLE_TLS" = "1" ] && echo "   - ${TLS_PORT}/TCP   （TURNS/TLS）")
-----------------------------------------------------------------------------
 把下面这段贴进【总后台 → 系统配置 → STUN/TURN 节点管理】
 （或直接写库 system_config.p2p.ice.servers）。新登录的用户即生效：

${ICE_JSON}

 ⚠️ 关于「去掉公共节点」：
   后端默认只兜底两个公共 STUN(stun.qq.com / stun.l.google.com)，仅在
   p2p.ice.servers 为空时才用。只要后台保存了上面这段（非空），就【完全
   替换】兜底，公共节点不再下发。如想保留打洞能力又不暴露公共节点，可在
   上面数组里自行追加你自建的 STUN 项。
-----------------------------------------------------------------------------
 自检命令（在本机或任意带 turnutils 的机器上跑）：
   turnutils_uclient -v -u ${TURN_USER} -w '${TURN_PASS}' ${PUBLIC_IP} -p ${LISTEN_PORT}
 或用在线工具 https://icetest.info / trickle-ice 填：
   turn:${PUBLIC_IP}:${LISTEN_PORT}  用户:${TURN_USER}  密码:${TURN_PASS}
 看到 "relay" 候选即代表中继通。
-----------------------------------------------------------------------------
 常用运维：
   systemctl status coturn        # 状态
   systemctl restart coturn       # 重启
   tail -f /var/log/turnserver.log  # 实时日志
   vi ${CONF}                     # 改配置后 systemctl restart coturn
=============================================================================
EOF
