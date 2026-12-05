#!/bin/bash

# ============================================
# SRS 流媒体服务器启动脚本
# ============================================

set -e

# 颜色定义
GREEN='\033[0;32m'
YELLOW='\033[1;33m'
RED='\033[0;31m'
NC='\033[0m' # No Color

info() {
    echo -e "${GREEN}[INFO]${NC} $1"
}

warn() {
    echo -e "${YELLOW}[WARN]${NC} $1"
}

error() {
    echo -e "${RED}[ERROR]${NC} $1"
}

SRS_OBJS_DIR="/usr/local/src/srs/trunk/objs"
SRS_CONFIG_FILE="/usr/local/src/srs/trunk/conf/my.conf"
# 如果 my.conf 不存在，使用默认的 srs.conf
if [ ! -f "$SRS_CONFIG_FILE" ]; then
    SRS_CONFIG_FILE="/usr/local/src/srs/trunk/conf/srs.conf"
fi

info "=========================================="
info "启动 SRS 流媒体服务器"
info "=========================================="
echo ""

# 检查 SRS 是否已安装
if [ ! -f "$SRS_OBJS_DIR/srs" ]; then
    error "SRS 未安装！"
    error "请先运行安装脚本: ./install-srs.sh"
    exit 1
fi

# 检查配置文件
if [ ! -f "$SRS_CONFIG_FILE" ]; then
    error "配置文件不存在: $SRS_CONFIG_FILE"
    error "请确保配置文件存在，或运行安装脚本创建配置"
    exit 1
fi

info "使用配置文件: $SRS_CONFIG_FILE"

# 检查是否已在运行
if [ -f "$SRS_OBJS_DIR/srs.pid" ]; then
    PID=$(cat "$SRS_OBJS_DIR/srs.pid")
    if ps -p $PID > /dev/null 2>&1; then
        warn "SRS 已在运行 (PID: $PID)"
        info "如需重启，请先停止: ./srs-stop.sh"
        exit 0
    else
        warn "发现无效的 PID 文件，清理中..."
        rm -f "$SRS_OBJS_DIR/srs.pid"
    fi
fi

# 启动 SRS
info "正在启动 SRS..."
cd "$SRS_OBJS_DIR"

# 尝试使用 systemd
if systemctl is-enabled srs > /dev/null 2>&1; then
    info "使用 systemd 启动..."
    systemctl start srs
    sleep 2
    
    if systemctl is-active srs > /dev/null 2>&1; then
        PID=$(cat "$SRS_OBJS_DIR/srs.pid" 2>/dev/null || echo "N/A")
        info "✅ SRS 已启动 (PID: $PID)"
    else
        error "❌ SRS 启动失败"
        error "查看日志: tail -f $SRS_OBJS_DIR/srs.log"
        systemctl status srs
        exit 1
    fi
else
    # 直接启动
    info "直接启动 SRS（使用配置文件: $SRS_CONFIG_FILE）..."
    nohup ./srs -c "$SRS_CONFIG_FILE" > /dev/null 2>&1 &
    sleep 3
    
    if [ -f "$SRS_OBJS_DIR/srs.pid" ]; then
        PID=$(cat "$SRS_OBJS_DIR/srs.pid")
        if ps -p $PID > /dev/null 2>&1; then
            info "✅ SRS 已启动 (PID: $PID)"
        else
            error "❌ SRS 启动失败，请查看日志: $SRS_OBJS_DIR/srs.log"
            exit 1
        fi
    else
        error "❌ SRS 启动失败，未生成 PID 文件"
        error "查看日志: tail -f $SRS_OBJS_DIR/srs.log"
        exit 1
    fi
fi

echo ""
info "=========================================="
info "服务状态:"
info "=========================================="

# 检查端口
info "检查端口监听状态..."
netstat -tlnp | grep -E "1935|1985|7001|7999" | while read line; do
    echo "  $line"
done

echo ""
info "服务访问地址:"
info "  RTMP 推流: rtmp://8.162.11.163:1935/live/stream"
info "  RTMP 拉流: rtmp://8.162.11.163:1935/live/stream"
info "  HTTP API: http://8.162.11.163:1985/api/v1/versions"
info "  HTTP Server: http://8.162.11.163:7001"
info "  WebRTC: rtc://8.162.11.163:7999/live/stream"
echo ""

# 测试 API
info "测试 HTTP API..."
API_RESPONSE=$(curl -s http://localhost:1985/api/v1/versions 2>/dev/null || echo "")
if [ -n "$API_RESPONSE" ]; then
    info "✅ API 响应正常"
    echo "$API_RESPONSE" | head -c 200
    echo ""
else
    warn "⚠️  API 未响应（可能还在启动中）"
fi

echo ""
info "=========================================="
info "启动完成！"
info "=========================================="
info "查看日志: tail -f $SRS_OBJS_DIR/srs.log"
info "停止服务: ./srs-stop.sh"
info "查看状态: systemctl status srs"
info "=========================================="
