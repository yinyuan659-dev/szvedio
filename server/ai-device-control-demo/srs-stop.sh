#!/bin/bash

# ============================================
# SRS 流媒体服务器停止脚本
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

info "=========================================="
info "停止 SRS 流媒体服务器"
info "=========================================="
info "服务器 IP: 8.162.11.163"
echo ""

# 检查 PID 文件
if [ ! -f "$SRS_OBJS_DIR/srs.pid" ]; then
    # 检查是否有 SRS 进程在运行（支持 my.conf 和 srs.conf）
    SRS_PID=$(pgrep -f "srs.*conf" || pgrep -f "/objs/srs" || echo "")
    if [ -z "$SRS_PID" ]; then
        info "SRS 未运行"
        exit 0
    else
        warn "未找到 PID 文件，但检测到 SRS 进程 (PID: $SRS_PID)"
        info "正在停止进程..."
        kill $SRS_PID 2>/dev/null || true
        sleep 2
        if ps -p $SRS_PID > /dev/null 2>&1; then
            kill -9 $SRS_PID 2>/dev/null || true
        fi
        info "✅ SRS 已停止"
        exit 0
    fi
fi

PID=$(cat "$SRS_OBJS_DIR/srs.pid")

# 检查进程是否存在
if ! ps -p $PID > /dev/null 2>&1; then
    warn "PID 文件存在但进程不存在，清理 PID 文件"
    rm -f "$SRS_OBJS_DIR/srs.pid"
    exit 0
fi

info "正在停止 SRS (PID: $PID)..."

# 尝试使用 systemd
if systemctl is-enabled srs > /dev/null 2>&1; then
    info "使用 systemd 停止..."
    systemctl stop srs
    sleep 2
else
    # 直接停止
    info "发送停止信号..."
    kill $PID 2>/dev/null || true
    sleep 2
    
    # 如果还在运行，强制停止
    if ps -p $PID > /dev/null 2>&1; then
        warn "进程未响应，强制停止..."
        kill -9 $PID 2>/dev/null || true
        sleep 1
    fi
fi

# 验证是否已停止
if ps -p $PID > /dev/null 2>&1; then
    error "❌ 停止失败，进程仍在运行"
    exit 1
else
    info "✅ SRS 已停止 (PID: $PID)"
    rm -f "$SRS_OBJS_DIR/srs.pid"
fi

echo ""
info "=========================================="
info "检查端口释放状态:"
info "=========================================="

# 检查端口
PORTS=(1935 1985 7001 7999)
for port in "${PORTS[@]}"; do
    if netstat -tlnp | grep -q ":$port "; then
        warn "⚠️  端口 $port 仍被占用"
    else
        info "✅ 端口 $port 已释放"
    fi
done

echo ""
info "=========================================="
info "停止完成！"
info "=========================================="
info "启动服务: ./srs-start.sh"
info "查看日志: tail -f $SRS_OBJS_DIR/srs.log"
info "=========================================="
