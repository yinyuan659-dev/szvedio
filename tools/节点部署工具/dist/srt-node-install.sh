#!/bin/bash
# ============================================================================
# 金凤凰 SRT直推节点（MediaMTX）一键部署脚本（Ubuntu 22.04/24.04，在【新机】上以 root 运行）
#
# 和 SRS 节点（srs-node-install.sh）是两套独立的池子：本机只装 MediaMTX，不装 SRS。
# 依赖主服务器后端已部署 §134/§137（/api/mediamtx/auth|hook|stats、srt_node 表）。
#
# 做什么：
#   1. apt 装运行依赖（curl python3 sshpass tcpdump ufw ca-certificates）
#   2. MediaMTX 二进制（默认 v1.21.1）：优先用 /root/ 下已上传的 tarball，没有再从 GitHub 下；内置 sha256 校验
#   3. 生成配置：SRT 8890/udp + WebRTC（WHEP 8889/tcp + 媒体 8189/udp+tcp；§147 起默认开，PC 默认用它拉流，
#      WEBRTC=0 只开 SRT）；RTSP/RTMP/HLS/MoQ 全关；
#      本机 API 127.0.0.1:9997；鉴权 = HTTP 回调主服务器 /api/mediamtx/auth；
#      推流上/下线、观看开始/结束 curl 回调 /api/mediamtx/hook
#   4. systemd：mediamtx + mediamtx-stats-report（每 10s 把网卡流量/每路流/SRT 连接上报 /api/mediamtx/stats）
#   5. sysctl UDP 缓冲 + 防火墙（ufw 已开 → 加规则；没开且本机没有别的对外服务 → 放行 SSH 后启用）
#   6. 登录主服务器：srt_node 表登记本节点（幂等，已登记则跳过）→ 回调白名单自动生效
#      （表还是空的 = 后端还没种入当前在用的 118：先不登记，提示到总后台打开一次「节点管理」再 verify）
#   7. 自检（版本/服务/监听/配置/本机 API/后端可达/鉴权接口/流量上报已到后端；开了 WebRTC 再查 8889/8189 + 本机 WHEP 接口）
#   8. 借主服务器从外网探测：UDP 8890（tcpdump 核对）；开了 WebRTC 再探 TCP 8889（WHEP）、UDP 8189、TCP 8189
#
# 用法（在新机上；本机 root 密码脚本不需要，只需要主服务器的 root 密码）：
#   MAIN_PW='主服务器root密码' bash srt-node-install.sh                    # 全自动
#   MAIN_PW='...' NODE_NAME='香港-SRT' PRIORITY=100 MAX_STREAMS=10 BANDWIDTH_MBPS=100 REMARK='...' bash srt-node-install.sh
#   MAIN_PW='...' PUBLIC_IP=1.2.3.4 bash srt-node-install.sh               # 公网 IP 自动探测不准时手工指定
#   MAIN_PW='...' WEBRTC=0 bash srt-node-install.sh                        # 不开 WebRTC（PC 只能 SRT 拉；§147 起默认开）
#   MAIN_PW='...' bash srt-node-install.sh verify                          # 只做自检 + 登记 + 外网探测（不改本机配置）
#   bash srt-node-install.sh uninstall                                     # 停用并移除两个服务（保留 /opt/mediamtx）
#   FORCE_REINSTALL=1 ...                                                  # 本机已有 MediaMTX 时强制重装（旧配置自动备份）
#
# 本机已经在跑 MediaMTX 的老测试节点（如 118.178.33.144）不要用本脚本重装，用 tools\mediamtx\apply-srtdirect-auth.sh 切换。
# 不写密码进脚本：没设 MAIN_PW 会交互式提问一次。
# 云控制台若有独立防火墙（阿里云安全组/轻量防火墙）仍需手动放行 UDP 8890 + TCP 8889 + UDP 8189 + TCP 8189
#   ——脚本最后的外网探测会逐个告诉你通没通。
# ============================================================================
if grep -q $'\r' "$0" 2>/dev/null; then sed -i 's/\r$//' "$0"; exec bash "$0" "$@"; fi
set -o pipefail

# ---------- 可覆盖参数 ----------
MAIN_SRV="${MAIN_SRV:-116.62.108.92}"          # Java 后端主服务器公网 IP（2026-11-05 起；原 47.99.177.3）
MAIN_HOST="${MAIN_HOST:-yql-main}"             # 回调写主机名，/etc/hosts 指到 MAIN_SRV；主服务器换 IP 只改 hosts、不重载 MediaMTX
BACKEND="${BACKEND:-http://$MAIN_HOST:9999}"   # 回调地址（与 SRS http_hooks 同一个端口）
BACKEND="${BACKEND%/}"
MTX_VERSION="${MTX_VERSION:-v1.21.1}"
SRT_PORT=8890
PRIORITY="${PRIORITY:-100}"                     # srt_node.priority（越小越优先）
MAX_STREAMS="${MAX_STREAMS:-0}"                 # srt_node.max_streams（0=不限；满了新设备分到下一台）
BANDWIDTH_MBPS="${BANDWIDTH_MBPS:-0}"           # srt_node.bandwidth_mbps（只用于后台显示占用率）
NODE_LEVEL="${NODE_LEVEL:-1}"                   # srt_node.node_level 位相加：1=会员级别1，2=会员级别2，4=非会员（含日试用）；只在新登记时写，已登记的到总后台改
WEBRTC="${WEBRTC:-1}"                           # 1=开 WebRTC（PC WHEP 拉流 + 浏览器网页播放）8889/tcp 8189/udp+tcp；0=只开 SRT
FORCE_REINSTALL="${FORCE_REINSTALL:-0}"
MTX_DIR=/opt/mediamtx
MARK=$MTX_DIR/.srt-node-install                  # 本脚本装过的标记（有它才允许直接重跑 install）
YML=$MTX_DIR/mediamtx.yml
REPORTER=$MTX_DIR/mediamtx-stats-report.py
PWF_MAIN=/root/.srt_deploy_pw_main
SSHOPT="-o StrictHostKeyChecking=no -o UserKnownHostsFile=/dev/null -o LogLevel=ERROR -o ConnectTimeout=15"
LOG=/root/srt-node-install.log

# GitHub Release 公布的 sha256（v1.21.1；换版本时请同步更新，或设 SKIP_SHA=1 跳过校验）
declare -A MTX_SHA=(
  [v1.21.1_amd64]=653abc672a3e693f8d3b2717752492fdcfb8072291ec108d03d3dd857411b0ee
  [v1.21.1_arm64]=6a3aa635fb60ea9b8d566ec306f0a42ff1b6b52a3942bc2baffbe55880d4c3dd
  [v1.21.1_armv7]=d032bc572a07a139417db9584a33b91d48c7eb8f27e447645f25c259447e9c07
)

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

# ---------- 卸载（不需要密码） ----------
if [ "$MODE" = "uninstall" ]; then
  systemctl disable --now mediamtx-stats-report >>$LOG 2>&1 || true
  systemctl disable --now mediamtx >>$LOG 2>&1 || true
  rm -f /etc/systemd/system/mediamtx-stats-report.service /etc/systemd/system/mediamtx.service
  systemctl daemon-reload
  info "已停用并移除 mediamtx / mediamtx-stats-report 服务（$MTX_DIR 保留，配置备份也在里面）"
  info "记得到总后台「SRT管理 → 节点管理」把本节点停用或删除，否则还会分配新设备过来"
  exit 0
fi

# ---------- install 先查重 + 装依赖（后面探测公网 IP、处理名称、登记节点都要 curl / python3 / sshpass） ----------
if [ "$MODE" = "install" ]; then
  # 本脚本装过的机器（有标记文件）可以直接重跑；别的方式装的 MediaMTX（如 118 老节点）不覆盖
  if { [ -x $MTX_DIR/mediamtx ] || [ -f /etc/systemd/system/mediamtx.service ] || command -v mediamtx >/dev/null 2>&1; } \
     && [ ! -f $MARK ] && [ "$FORCE_REINSTALL" != "1" ]; then
    OLD=$(systemctl show -p ExecStart --value mediamtx 2>/dev/null | grep -o 'path=[^ ;]*' | head -1 | cut -d= -f2)
    die "本机已有不是本脚本装的 MediaMTX（${OLD:-$(command -v mediamtx || echo $MTX_DIR/mediamtx)}）。老节点请用 apply-srtdirect-auth.sh 切换；确定要重装请加 FORCE_REINSTALL=1（旧配置自动备份）"
  fi
  export DEBIAN_FRONTEND=noninteractive
  info "[1/7] apt 依赖"
  APT="apt-get -o DPkg::Lock::Timeout=300"   # 新机开机常有 unattended-upgrades 占锁，最多等 5 分钟
  $APT update -qq >>$LOG 2>&1
  $APT install -y -qq curl python3 sshpass tcpdump ufw ca-certificates tar >>$LOG 2>&1 || die "apt 安装失败，看 $LOG"
elif [ "$MODE" = "verify" ]; then
  for c in curl python3 sshpass tcpdump; do command -v $c >/dev/null 2>&1 || die "缺少 $c（本机还没跑过 install？）"; done
else
  die "未知模式 $MODE（install | verify | uninstall）"
fi

# ---------- 架构 / 公网 IP / 网卡 ----------
case "$(uname -m)" in
  x86_64|amd64) ARCH=amd64 ;;
  aarch64|arm64) ARCH=arm64 ;;
  armv7l|armv7) ARCH=armv7 ;;
  *) die "不支持的 CPU 架构 $(uname -m)" ;;
esac
NIC=$(ip -o -4 route show to default | awk '{print $5}' | head -1)
if [ -z "$PUBLIC_IP" ]; then
  PUBLIC_IP=$(curl -s -m 3 http://100.100.100.200/latest/meta-data/eipv4 2>/dev/null | grep -E '^[0-9.]+$')
  [ -n "$PUBLIC_IP" ] || PUBLIC_IP=$(curl -4 -s -m 5 https://ifconfig.me 2>/dev/null | grep -E '^[0-9.]+$')
  [ -n "$PUBLIC_IP" ] || PUBLIC_IP=$(curl -4 -s -m 5 https://api.ipify.org 2>/dev/null | grep -E '^[0-9.]+$')
fi
[ -n "$PUBLIC_IP" ] || die "探测不到公网 IP，请用 PUBLIC_IP=x.x.x.x 指定"
# 名称/备注写进数据库：去掉引号、反斜杠、反引号、$（要过两层 shell + SQL），按字符截断（中文不会被截半个）
clean(){ python3 -c 'import sys; s=sys.argv[1]; print("".join(c for c in s if c not in "\"\x27\\`$\r\n")[:int(sys.argv[2])])' "$1" "$2"; }
NODE_NAME=$(clean "${NODE_NAME:-SRT节点-$PUBLIC_IP}" 60)
REMARK=$(clean "${REMARK:-一键部署 $(date +%F) $(nproc)核 $(awk '/MemTotal/{print int($2/1024)}' /proc/meminfo)MB}" 200)
for v in PRIORITY MAX_STREAMS BANDWIDTH_MBPS; do [[ "${!v}" =~ ^[0-9]+$ ]] || die "$v 必须是非负整数（当前 ${!v}）"; done
[[ "$NODE_LEVEL" =~ ^[1-7]$ ]] || die "NODE_LEVEL 只能是 1~7（1 会员级别1 / 2 会员级别2 / 4 非会员，可相加；当前 $NODE_LEVEL）"
info "本机公网 IP=$PUBLIC_IP  架构=$ARCH  网卡=$NIC  主服务器=$MAIN_SRV  回调=$BACKEND  节点名=$NODE_NAME"

# ---------- 主服务器密码（登记节点 + 外网探测用；本机不需要） ----------
if [ -z "$MAIN_PW" ]; then read -rsp "请输入主服务器 $MAIN_SRV 的 root 密码: " MAIN_PW; echo; fi
[ -n "$MAIN_PW" ] || die "密码为空"
umask 077; printf '%s' "$MAIN_PW" > $PWF_MAIN; umask 022
trap 'rm -f $PWF_MAIN /tmp/srt_register.sh /tmp/srt_udp_cap.log' EXIT
rssh(){ sshpass -f $PWF_MAIN ssh $SSHOPT "root@$MAIN_SRV" "$@"; }
# 回调主机名 → 主服务器 IP（BACKEND 是 http://$MAIN_HOST:… 时才需要）
if [[ "$BACKEND" == *"//$MAIN_HOST:"* ]]; then
  sed -i -E "/^[0-9.]+[[:space:]]+$MAIN_HOST([[:space:]]|$)/d" /etc/hosts && echo "$MAIN_SRV $MAIN_HOST" >> /etc/hosts
  [ "$(getent hosts $MAIN_HOST | awk '{print $1}')" = "$MAIN_SRV" ] || die "/etc/hosts 写 $MAIN_HOST → $MAIN_SRV 失败"
fi

# =============================== 安装部分 ===============================
if [ "$MODE" = "install" ]; then

info "[2/7] MediaMTX $MTX_VERSION ($ARCH)"
TARBALL="mediamtx_${MTX_VERSION}_linux_${ARCH}.tar.gz"
TB=/root/$TARBALL
if [ -s "$TB" ]; then
  info "使用已上传的 $TB"
else
  info "从 GitHub 下载 $TARBALL（服务器连不上 GitHub 时，把 tarball 放在部署工具 exe 旁边或手工传到 /root/ 再跑）"
  curl -fL --retry 3 --connect-timeout 15 -m 600 -o "$TB.part" \
    "https://github.com/bluenviron/mediamtx/releases/download/${MTX_VERSION}/${TARBALL}" >>$LOG 2>&1 \
    && mv "$TB.part" "$TB" || { rm -f "$TB.part"; die "下载失败（GitHub 不通？）"; }
fi
WANT_SHA="${MTX_SHA[${MTX_VERSION}_${ARCH}]}"
GOT_SHA=$(sha256sum "$TB" | awk '{print $1}')
if [ "$SKIP_SHA" = "1" ]; then
  warn "SKIP_SHA=1，跳过 sha256 校验（$GOT_SHA）"
elif [ -n "$WANT_SHA" ]; then
  [ "$GOT_SHA" = "$WANT_SHA" ] || { rm -f "$TB"; die "sha256 不符（$GOT_SHA ≠ $WANT_SHA），已删除，请重新上传/下载"; }
  info "sha256 校验通过"
else
  die "脚本里没有 $MTX_VERSION/$ARCH 的 sha256，请补到 MTX_SHA 或设 SKIP_SHA=1"
fi

TS=$(date +%Y%m%d_%H%M%S)
mkdir -p $MTX_DIR
[ -f $YML ] && cp -a $YML $YML.bak.$TS && info "旧配置备份 → $YML.bak.$TS"
systemctl stop mediamtx >>$LOG 2>&1 || true
TMPX=$(mktemp -d)
tar -xzf "$TB" -C "$TMPX" || die "解压失败"
install -m 0755 "$TMPX/mediamtx" $MTX_DIR/mediamtx
install -m 0644 "$TMPX/mediamtx.yml" $MTX_DIR/mediamtx.yml.dist
[ -f "$TMPX/LICENSE" ] && install -m 0644 "$TMPX/LICENSE" $MTX_DIR/LICENSE
rm -rf "$TMPX"
echo "$(date '+%F %T') srt-node-install $MTX_VERSION $ARCH" > $MARK
info "二进制: $($MTX_DIR/mediamtx --version 2>&1)"

info "[3/7] 生成配置（SRT$([ "$WEBRTC" = "1" ] && echo ' + WebRTC 8889/8189' || echo '，不开 WebRTC')；鉴权/回调 → $BACKEND）"
python3 - "$MTX_DIR/mediamtx.yml.dist" "$YML" "$BACKEND" "$PUBLIC_IP" "$WEBRTC" <<'PY' >>$LOG 2>&1 || die "生成配置失败（看 $LOG）"
import re, sys
src, dst, backend, pub, webrtc = sys.argv[1:6]
s = open(src, encoding='utf-8').read()

def top(key, value, required=True):
    global s
    pat = re.compile(r'^' + re.escape(key) + r':.*$', re.M)
    if not pat.search(s):
        if required:
            raise SystemExit('默认配置里找不到顶层键 ' + key + '（MediaMTX 版本不对？）')
        return
    s = pat.sub(lambda m: key + ': ' + value, s, count=1)

def block(key, body):
    """替换顶层键及其下面的缩进/列表/注释行，直到下一个顶层键"""
    global s
    pat = re.compile(r'^' + re.escape(key) + r':.*\n(?:(?:[ #-].*)?\n)*', re.M)
    if not pat.search(s):
        raise SystemExit('默认配置里找不到 ' + key)
    s = pat.sub(lambda m: body, s, count=1)

def path_default(key, value):
    global s
    pat = re.compile(r'^  ' + re.escape(key) + r':.*$', re.M)   # pathDefaults 下两格缩进
    if not pat.search(s):
        raise SystemExit('pathDefaults 里找不到 ' + key)
    s = pat.sub(lambda m: '  ' + key + ': ' + value, s, count=1)

top('logLevel', 'info')
top('logDestinations', '[stdout]')
# 鉴权：全部交给后端；内部用户表只留本机 API（万一有人把 authMethod 改回 internal 也不会变成谁都能推）
top('authMethod', 'http')
block('authInternalUsers',
      'authInternalUsers:\n'
      '  - user: any\n'
      '    pass:\n'
      '    ips: ["127.0.0.1", "::1"]\n'
      '    permissions:\n'
      '      - action: api\n'
      '      - action: metrics\n'
      '      - action: pprof\n\n')
top('authHTTPAddress', backend + '/api/mediamtx/auth')
block('authHTTPExclude', 'authHTTPExclude:\n  - action: api\n  - action: metrics\n  - action: pprof\n\n')
# 本机 API 只给流量上报脚本用
top('api', 'true')
top('apiAddress', '127.0.0.1:9997')
top('metrics', 'false')
top('pprof', 'false')
top('playback', 'false')
# 协议：只留 SRT（RTMP 默认也占 1935，和同机 SRS 冲突，必须关）
top('rtsp', 'false')
top('rtmp', 'false')
top('hls', 'false')
top('moq', 'false', required=False)
top('srt', 'true')
top('srtAddress', ':8890')
if webrtc == '1':
    top('webrtc', 'true')
    top('webrtcAdditionalHosts', '[' + pub + ']')
    top('webrtcLocalTCPAddress', ':8189')
else:
    top('webrtc', 'false')
# 同流名重连：新推流顶掉旧会话（手机断线重连靠它）
path_default('overridePublisher', 'true')
hook = backend + '/api/mediamtx/hook'
path_default('runOnOnline',  'curl -s -m 3 -X POST "%s?event=ready&path=$MTX_PATH&type=$MTX_SOURCE_TYPE&id=$MTX_SOURCE_ID"' % hook)
path_default('runOnOffline', 'curl -s -m 3 -X POST "%s?event=notready&path=$MTX_PATH&type=$MTX_SOURCE_TYPE&id=$MTX_SOURCE_ID"' % hook)
path_default('runOnRead',    'curl -s -m 3 -X POST "%s?event=read&path=$MTX_PATH&type=$MTX_READER_TYPE&id=$MTX_READER_ID"' % hook)
path_default('runOnUnread',  'curl -s -m 3 -X POST "%s?event=unread&path=$MTX_PATH&type=$MTX_READER_TYPE&id=$MTX_READER_ID"' % hook)
open(dst, 'w', encoding='utf-8').write(s)
print('config ok')
PY
chmod 640 $YML

info "[4/7] systemd：mediamtx + 流量上报"
cat > /etc/systemd/system/mediamtx.service <<EOF
[Unit]
Description=MediaMTX (SRT直推节点)
Wants=network-online.target
After=network-online.target

[Service]
WorkingDirectory=$MTX_DIR
ExecStart=$MTX_DIR/mediamtx $YML
Restart=always
RestartSec=3
LimitNOFILE=65535

[Install]
WantedBy=multi-user.target
EOF

cat > $REPORTER <<'PYR'
#!/usr/bin/env python3
# -*- coding: utf-8 -*-
# §137 MediaMTX 节点流量上报（srt-node-install.sh 安装；源文件 tools/mediamtx/mediamtx-stats-report.py）
# 每 SRT_STATS_INTERVAL 秒把 网卡累计收/发字节 + 负载/内存 + MediaMTX /v3/paths/list + /v3/srtconns/list
# POST 到 <后端>/api/mediamtx/stats（总后台 SRT管理 → 流量统计）。只用标准库。
import json, os, subprocess, sys, time, urllib.request
BACKEND = os.environ.get("SRT_STATS_BACKEND", "http://yql-main:9999").rstrip("/")
NODE = os.environ.get("SRT_STATS_NODE", "").strip()
API = os.environ.get("MTX_API", "http://127.0.0.1:9997").rstrip("/")
IFACE = os.environ.get("SRT_STATS_IFACE", "").strip()
INTERVAL = max(3, int(os.environ.get("SRT_STATS_INTERVAL", "10")))
def log(m):
    sys.stderr.write(time.strftime("%H:%M:%S ") + m + "\n"); sys.stderr.flush()
def default_iface():
    try:
        with open("/proc/net/route") as f:
            for line in f.readlines()[1:]:
                p = line.split()
                if len(p) > 1 and p[1] == "00000000":
                    return p[0]
    except Exception:
        pass
    return "eth0"
def iface_bytes(iface):
    with open("/proc/net/dev") as f:
        for line in f:
            if ":" in line:
                name, data = line.split(":", 1)
                if name.strip() == iface:
                    v = data.split()
                    return int(v[0]), int(v[8])
    return 0, 0
def meminfo():
    t = a = 0
    with open("/proc/meminfo") as f:
        for line in f:
            if line.startswith("MemTotal:"): t = int(line.split()[1])
            elif line.startswith("MemAvailable:"): a = int(line.split()[1])
    return t, a
def first_float(path):
    try:
        with open(path) as f:
            return float(f.read().split()[0])
    except Exception:
        return 0.0
def get_json(url):
    with urllib.request.urlopen(url, timeout=3) as r:
        return json.loads(r.read().decode("utf-8"))
def version():
    try:
        out = subprocess.run(["/opt/mediamtx/mediamtx", "--version"], capture_output=True, text=True, timeout=5)
        v = (out.stdout or out.stderr).strip().splitlines()
        return v[0].strip() if v else ""
    except Exception:
        return ""
def main():
    if not NODE:
        log("SRT_STATS_NODE 未设置，退出"); sys.exit(2)
    iface = IFACE or default_iface(); ver = version(); url = BACKEND + "/api/mediamtx/stats"
    log("开始上报 node=%s iface=%s backend=%s interval=%ss mediamtx=%s" % (NODE, iface, url, INTERVAL, ver))
    fails = 0
    while True:
        t0 = time.time()
        p = {"node": NODE, "iface": iface, "mediamtxVersion": ver}
        try:
            rx, tx = iface_bytes(iface); p["rxBytes"] = rx; p["txBytes"] = tx
            p["load1"] = round(first_float("/proc/loadavg"), 2); p["cpus"] = os.cpu_count() or 1
            t, a = meminfo(); p["memTotalKb"] = t; p["memAvailKb"] = a
            p["uptimeSec"] = int(first_float("/proc/uptime"))
        except Exception as e:
            log("读本机指标失败: %s" % e)
        try:
            p["paths"] = get_json(API + "/v3/paths/list?itemsPerPage=1000")
        except Exception as e:
            p["paths"] = {"items": []}; p["apiError"] = str(e)
        try:
            p["srtconns"] = get_json(API + "/v3/srtconns/list?itemsPerPage=1000")
        except Exception:
            p["srtconns"] = {"items": []}
        try:
            req = urllib.request.Request(url, data=json.dumps(p).encode("utf-8"),
                                         headers={"Content-Type": "application/json"}, method="POST")
            with urllib.request.urlopen(req, timeout=5) as r:
                r.read()
            if fails:
                log("上报恢复（之前失败 %d 次）" % fails)
            fails = 0
        except Exception as e:
            fails += 1
            if fails in (1, 3, 10) or fails % 60 == 0:
                log("上报失败 #%d: %s" % (fails, e))
        time.sleep(max(1.0, INTERVAL - (time.time() - t0)))
if __name__ == "__main__":
    main()
PYR
chmod 755 $REPORTER

cat > /etc/systemd/system/mediamtx-stats-report.service <<EOF
[Unit]
Description=MediaMTX stats reporter (SRT管理-流量统计)
After=network-online.target mediamtx.service
Wants=network-online.target

[Service]
Environment=SRT_STATS_NODE=$PUBLIC_IP
Environment=SRT_STATS_BACKEND=$BACKEND
Environment=PYTHONUNBUFFERED=1
ExecStart=/usr/bin/python3 $REPORTER
Restart=always
RestartSec=5
Nice=10

[Install]
WantedBy=multi-user.target
EOF
systemctl daemon-reload
systemctl enable mediamtx >>$LOG 2>&1; systemctl restart mediamtx
sleep 3
if [ "$(systemctl is-active mediamtx)" != active ]; then
  journalctl -u mediamtx -n 30 --no-pager | tee -a $LOG
  die "mediamtx 启动失败（配置见 $YML，原始默认配置 $YML.dist）"
fi
journalctl -u mediamtx -n 30 --no-pager 2>/dev/null | grep -E 'ERR|WAR' | tee -a $LOG
systemctl enable --now mediamtx-stats-report >>$LOG 2>&1

info "[5/7] sysctl UDP 缓冲 + 防火墙"
cat > /etc/sysctl.d/90-mediamtx.conf <<EOF
net.core.rmem_max = 16777216
net.core.wmem_max = 16777216
net.core.rmem_default = 1048576
net.core.wmem_default = 1048576
EOF
sysctl -p /etc/sysctl.d/90-mediamtx.conf >>$LOG 2>&1
PORTS="$SRT_PORT/udp"
[ "$WEBRTC" = "1" ] && PORTS="$PORTS 8889/tcp 8189/udp 8189/tcp"
SSH_PORTS=$(ss -lntpH 2>/dev/null | awk '/"sshd"/{n=split($4,a,":"); print a[n]}' | sort -u)
[ -n "$SSH_PORTS" ] || SSH_PORTS=22
if ufw status 2>/dev/null | grep -q "Status: active"; then
  for p in $SSH_PORTS; do ufw allow "$p/tcp" >>$LOG 2>&1; done
  for p in $PORTS; do ufw allow "$p" >>$LOG 2>&1; done
  info "ufw 已启用，追加放行: $PORTS（SSH $SSH_PORTS）"
else
  # 本机只有 SSH 和我们自己的端口时才自动启用 ufw；有别的对外服务就不碰，免得把它们挡掉
  OTHERS=$(ss -lntuH 2>/dev/null | awk '{print $1" "$5}' | grep -vE ' (127\.|\[::1\]|::1)' \
    | awk '{n=split($2,a,":"); print $1"/"a[n]}' | sort -u \
    | grep -vE "^(tcp/($(echo $SSH_PORTS | tr ' ' '|')|8889|8189)|udp/($SRT_PORT|8189|68|546|323))$")
  if [ -z "$OTHERS" ]; then
    ufw default deny incoming >>$LOG 2>&1; ufw default allow outgoing >>$LOG 2>&1
    for p in $SSH_PORTS; do ufw allow "$p/tcp" >>$LOG 2>&1; done
    for p in $PORTS; do ufw allow "$p" >>$LOG 2>&1; done
    ufw --force enable >>$LOG 2>&1
    info "ufw 已启用：放行 SSH $SSH_PORTS/tcp + $PORTS，其余入站拒绝"
  else
    warn "ufw 未启用，且本机还有其它对外服务（$(echo $OTHERS | tr '\n' ' ')），不自动启用；请自行放行 $PORTS"
  fi
fi
fi   # ---- install 结束 ----

# =============================== 主服务器登记（install / verify 都做，幂等） ===============================
info "[6/7] 主服务器 $MAIN_SRV：srt_node 登记"
cat > /tmp/srt_register.sh <<EOF
M='mysql --default-character-set=utf8mb4 -uroot -p"\$MYSQL_ROOT_PASSWORD" ai_device_control'
if ! docker exec ai-device-mysql sh -c "\$M -N -e \"SHOW TABLES LIKE 'srt_node';\"" 2>/dev/null | grep -q srt_node; then
  echo "NO_TABLE"; exit 0
fi
# 表还是空的 = 后端还没种入当前在用的节点（118）；这时插进去会让后端不再种它，自动分配全跑到新节点 → 先不登记
CNT=\$(docker exec ai-device-mysql sh -c "\$M -N -e \"SELECT COUNT(*) FROM srt_node;\"" 2>/dev/null)
if [ "\$CNT" = "0" ]; then echo "EMPTY_TABLE"; exit 0; fi
# 节点级别列（后端节点级别版本部署后才有）：有就写进新登记的那行，没有就先不写（读出来按级别1，部署后到总后台改）
LV_COL=\$(docker exec ai-device-mysql sh -c "\$M -N -e \"SHOW COLUMNS FROM srt_node LIKE 'node_level';\"" 2>/dev/null)
if [ -n "\$LV_COL" ]; then
  docker exec ai-device-mysql sh -c "\$M -e \"INSERT INTO srt_node (name,host,port,enabled,priority,max_streams,bandwidth_mbps,node_level,remark,created_at,updated_at) SELECT '$NODE_NAME','$PUBLIC_IP',$SRT_PORT,1,$PRIORITY,$MAX_STREAMS,$BANDWIDTH_MBPS,$NODE_LEVEL,'$REMARK',NOW(),NOW() FROM DUAL WHERE NOT EXISTS (SELECT 1 FROM srt_node WHERE host='$PUBLIC_IP');\"" 2>/dev/null
else
  echo "（主服务器后端还没有节点级别 node_level 列：本节点先按级别1 登记，后端部署后到总后台「SRT管理 → 节点管理」改级别）"
  docker exec ai-device-mysql sh -c "\$M -e \"INSERT INTO srt_node (name,host,port,enabled,priority,max_streams,bandwidth_mbps,remark,created_at,updated_at) SELECT '$NODE_NAME','$PUBLIC_IP',$SRT_PORT,1,$PRIORITY,$MAX_STREAMS,$BANDWIDTH_MBPS,'$REMARK',NOW(),NOW() FROM DUAL WHERE NOT EXISTS (SELECT 1 FROM srt_node WHERE host='$PUBLIC_IP');\"" 2>/dev/null
fi
echo "--- srt_node ---"
if [ -n "\$LV_COL" ]; then
  docker exec ai-device-mysql sh -c "\$M -e \"SELECT id,name,host,port,CAST(enabled AS UNSIGNED) AS enabled,priority,max_streams,bandwidth_mbps,IFNULL(node_level,1) AS level FROM srt_node ORDER BY priority,id;\"" 2>/dev/null
else
  docker exec ai-device-mysql sh -c "\$M -e \"SELECT id,name,host,port,CAST(enabled AS UNSIGNED) AS enabled,priority,max_streams,bandwidth_mbps FROM srt_node ORDER BY priority,id;\"" 2>/dev/null
fi
EOF
REG_OUT=$(rssh 'bash -s' < /tmp/srt_register.sh 2>&1) || warn "主服务器命令有报错，见下"
# 后端收到上报时会刷新 srt_traffic_daily.updated_at：登记后取一次，自检末尾再取一次，变了=上报链路通（不依赖两边时区）
last_report(){ rssh "docker exec ai-device-mysql sh -c 'mysql -uroot -p\"\$MYSQL_ROOT_PASSWORD\" -N ai_device_control -e \"SELECT MAX(updated_at) FROM srt_traffic_daily WHERE node_host=\\\"$PUBLIC_IP\\\";\"' 2>/dev/null" 2>/dev/null | grep -vi null | tail -1; }
ST1=$(last_report)
echo "$REG_OUT" | tee -a $LOG
if echo "$REG_OUT" | grep -q NO_TABLE; then
  nope "主服务器还没有 srt_node 表（后端 §137 没部署？）——部署后端后执行: MAIN_PW='...' bash $0 verify"
elif echo "$REG_OUT" | grep -q EMPTY_TABLE; then
  nope "srt_node 表还是空的：先在总后台打开一次「SRT管理 → 节点管理」（后端会自动种入当前在用的节点），再执行: MAIN_PW='...' bash $0 verify"
elif echo "$REG_OUT" | grep -q "$PUBLIC_IP"; then
  pass "主服务器节点表已登记 $PUBLIC_IP（已存在的不会重复插入，改参数去总后台）"
else
  nope "主服务器上没看到 $PUBLIC_IP（SSH/MySQL 出错？看上面输出）"
fi

# =============================== 自检 + 外网验证 ===============================
info "[7/7] 本机自检"
V=$($MTX_DIR/mediamtx --version 2>&1 | head -1)
[ -x $MTX_DIR/mediamtx ] && pass "MediaMTX $V" || nope "没有 $MTX_DIR/mediamtx"
[ "$(systemctl is-active mediamtx)" = active ] && pass "mediamtx.service active" || nope "mediamtx.service 未运行（journalctl -u mediamtx）"
[ "$(systemctl is-active mediamtx-stats-report)" = active ] && pass "mediamtx-stats-report.service active" || nope "流量上报服务未运行"
grep -qE '^authMethod: http' $YML && pass "鉴权 = HTTP 回调" || nope "authMethod 不是 http"
grep -qF "authHTTPAddress: $BACKEND/api/mediamtx/auth" $YML && pass "authHTTPAddress → $BACKEND" || nope "authHTTPAddress 不是 $BACKEND/api/mediamtx/auth"
grep -qE '^  runOnUnread: curl ' $YML && pass "生命周期回调已配" || nope "runOnRead/Unread 回调没配"
grep -qE '^rtmp: false' $YML && pass "RTMP 已关（不和 SRS 抢 1935）" || nope "RTMP 没关"
L=$(ss -lntuH 2>/dev/null)
echo "$L" | grep -qE "^udp .*:$SRT_PORT " && pass "监听 UDP $SRT_PORT（SRT）" || nope "未监听 UDP $SRT_PORT"
echo "$L" | grep -qE "^tcp .*127\.0\.0\.1:9997 " && pass "本机 API 127.0.0.1:9997" || nope "本机 API 未监听"
C=$(curl -s -m 3 -o /dev/null -w '%{http_code}' http://127.0.0.1:9997/v3/paths/list)
[ "$C" = 200 ] && pass "本机 API 可用 (http 200)" || nope "本机 API 返回 $C"
# §147 WebRTC（PC WHEP 拉流）：按实际配置判断（verify 模式不改配置，也照样核对）
WEBRTC_ON=0; grep -qE '^webrtc: (true|yes)' $YML && WEBRTC_ON=1
if [ "$WEBRTC_ON" = 1 ]; then
  grep -qE "^webrtcAdditionalHosts: \[$PUBLIC_IP\]" $YML && pass "WebRTC 公网候选 = $PUBLIC_IP" \
    || nope "webrtcAdditionalHosts 不是 [$PUBLIC_IP]（PC/浏览器拿不到公网候选，ICE 会失败）"
  echo "$L" | grep -qE "^tcp .*:8889 " && pass "监听 TCP 8889（WHEP 信令）" || nope "未监听 TCP 8889（WebRTC 没起来？journalctl -u mediamtx）"
  echo "$L" | grep -qE "^udp .*:8189 " && pass "监听 UDP 8189（WebRTC 媒体）" || nope "未监听 UDP 8189"
  echo "$L" | grep -qE "^tcp .*:8189 " && pass "监听 TCP 8189（WebRTC 媒体 TCP 兜底）" || nope "未监听 TCP 8189"
  # 假 Offer 打本机 WHEP：鉴权回调放行匿名读后因「没有这路流」回 404（关了匿名读则 401）；000 = 8889 没在服务
  C=$(curl -s -m 5 -o /dev/null -w '%{http_code}' -X POST -H 'Content-Type: application/sdp' --data-binary 'v=0' \
      http://127.0.0.1:8889/srt_install_probe/whep)
  case "$C" in
    400|401|404) pass "本机 WHEP 接口应答 HTTP $C（8889 在服务 WHEP）" ;;
    *)           nope "本机 WHEP 接口返回 ${C:-无响应}（期望 404/401）" ;;
  esac
else
  warn "本机没开 WebRTC（WEBRTC=0）：PC 只能 SRT 拉（PC 默认先试 WebRTC，连不上会自动回退 SRT）"
fi
C=$(curl -s -m 5 -o /dev/null -w '%{http_code}' "$BACKEND/actuator/health")
[ "$C" = 200 ] && pass "后端可达 $BACKEND (health 200)" || nope "后端不可达 $BACKEND (http $C)"
# 后端拒绝一律 401，靠 msg 区分：forbidden source = 本机不在回调白名单；user required = 正常拒绝匿名推流
R=$(curl -s -m 5 -w '\n%{http_code}' -X POST -H 'Content-Type: application/json' \
   -d '{"action":"publish","path":"srt_install_probe","protocol":"srt","ip":"127.0.0.1"}' "$BACKEND/api/mediamtx/auth")
C=$(echo "$R" | tail -1); MSG=$(echo "$R" | head -n -1 | grep -o '"msg":"[^"]*"' | head -1)
case "$C" in
  401) if echo "$MSG" | grep -q 'forbidden source'; then
         nope "鉴权接口拒绝本机来源（$MSG）：本机不在回调白名单——节点没登记成功？"
       else
         pass "鉴权接口正常（匿名推流被拒 401 $MSG）"
       fi ;;
  403|404) nope "鉴权接口 $C：后端还没部署 §134/§137（老版本没有 /api/mediamtx/auth）" ;;
  200) nope "鉴权接口放行了匿名推流（mediamtx.publish.allow_anonymous 被打开了？）" ;;
  *)   nope "鉴权接口返回 ${C:-无响应}" ;;
esac
sleep 13
ST2=$(last_report)
if [ -n "$ST2" ] && [ "$ST2" != "$ST1" ]; then
  pass "后端在收流量上报（最近一次 $ST2）"
elif [ -n "$ST2" ]; then
  nope "后端流量记录停在 $ST2 没更新（journalctl -u mediamtx-stats-report 看原因）"
else
  nope "后端还没收到流量上报（节点没登记/后端未部署 §137？journalctl -u mediamtx-stats-report）"
fi

# 主服务器往本机某个 UDP 端口发 5 个带随机串的包，本机 tcpdump 抓到 = 云安全组放行（tcpdump 在 ufw 之前，只验云防火墙）
udp_probe(){   # $1=端口 $2=用途
  local port=$1 what=$2 token="srt-probe-$RANDOM$RANDOM" td
  info "借主服务器 $MAIN_SRV 从外网探测 UDP $port"
  timeout 15 tcpdump -ni "$NIC" -A "udp and dst port $port" > /tmp/srt_udp_cap.log 2>&1 &
  td=$!; sleep 2
  rssh "for i in 1 2 3 4 5; do echo $token > /dev/udp/$PUBLIC_IP/$port; sleep 0.3; done" >/dev/null 2>&1
  sleep 2; kill $td 2>/dev/null; wait $td 2>/dev/null
  grep -q "$token" /tmp/srt_udp_cap.log 2>/dev/null && pass "外网 UDP $port 可达（$what）" \
    || nope "外网 UDP $port 不通（云控制台防火墙/安全组没放行 UDP $port？）"
}
udp_probe $SRT_PORT "SRT 推/拉口"
if [ "$WEBRTC_ON" = 1 ]; then
  # TCP 是真连（云安全组 + ufw 都要放行）：WHEP 8889 回 HTTP 码即通；8189 能建 TCP 连接即通
  C=$(rssh "curl -s -m 6 -o /dev/null -w '%{http_code}' -X POST -H 'Content-Type: application/sdp' --data-binary v=0 http://$PUBLIC_IP:8889/srt_install_probe/whep" 2>/dev/null)
  case "$C" in
    400|401|404) pass "外网 TCP 8889 可达（WHEP，HTTP $C）" ;;
    *)           nope "外网 TCP 8889 不通（HTTP ${C:-无响应}；云安全组/ufw 没放行 TCP 8889？PC 会回退 SRT 拉）" ;;
  esac
  udp_probe 8189 "WebRTC 媒体"
  if rssh "timeout 6 bash -c '</dev/tcp/$PUBLIC_IP/8189'" >/dev/null 2>&1; then
    pass "外网 TCP 8189 可达（WebRTC 媒体 TCP 兜底）"
  else
    nope "外网 TCP 8189 不通（云安全组/ufw 没放行 TCP 8189？UDP 通的话不影响 PC 拉流）"
  fi
fi

# =============================== 汇总 ===============================
echo; echo "==================== 核对表 ($PUBLIC_IP · SRT) ===================="
for x in "${OK[@]}";  do echo -e "  ${G}✅${N} $x"; done
for x in "${BAD[@]}"; do echo -e "  ${R}❌${N} $x"; done
echo "=================================================================="
if [ ${#BAD[@]} -eq 0 ]; then
  info "全部通过。节点已就位：总后台「SRT管理 → 节点管理」能看到它在线。"
else
  warn "${#BAD[@]} 项未通过。外网端口不通 → 去云控制台放行 UDP $SRT_PORT$([ "$WEBRTC_ON" = 1 ] && echo ' + TCP 8889 + UDP 8189 + TCP 8189')；后端没部署 → 部署后执行:  MAIN_PW='...' bash $0 verify"
fi
cat <<EOF

后续步骤：
  1. 总后台「SRT管理 → 节点管理」：确认本节点（$NODE_NAME）在线，按机器能力填「最大推流数」「出口带宽」
  2. 灰度：同页「账号指定节点」（或 用户管理 → 推流节点 → SRT 节点）把测试 Android 账号指到本节点，重新登录推流
  3. 核对：本机  curl -s 127.0.0.1:9997/v3/paths/list   能看到流；总后台「流量统计」有这一路的入/出 kbps
           主服务器 docker logs --since 10m ai-device-app | grep MediaMTX   有 ✅ publish / read（PC WebRTC 拉 = proto=webrtc）
           本机  curl -s 127.0.0.1:9997/v3/webrtcsessions/list   能看到 PC 的 WebRTC 读会话
  4. 没问题后调优先级，让自动分配也用上本节点
日志: $LOG   配置: $YML（默认配置 $YML.dist）
EOF
[ ${#BAD[@]} -eq 0 ]
