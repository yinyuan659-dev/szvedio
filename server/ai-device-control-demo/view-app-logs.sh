#!/bin/bash

# ============================================
# 查看 Docker Java 应用日志
# ============================================

set -e

# 颜色定义
GREEN='\033[0;32m'
YELLOW='\033[1;33m'
RED='\033[0;31m'
BLUE='\033[0;34m'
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

title() {
    echo -e "${BLUE}[TITLE]${NC} $1"
}

CONTAINER_NAME="ai-device-app"
LOG_DIR="./logs"

info "=========================================="
info "查看 Docker Java 应用日志"
info "=========================================="
echo ""

# 检查容器是否存在
if ! docker ps -a --format '{{.Names}}' | grep -q "^${CONTAINER_NAME}$"; then
    error "容器 ${CONTAINER_NAME} 不存在"
    echo ""
    info "请先启动容器: docker-compose up -d"
    exit 1
fi

# 检查容器是否运行
if ! docker ps --format '{{.Names}}' | grep -q "^${CONTAINER_NAME}$"; then
    warn "容器 ${CONTAINER_NAME} 未运行"
    echo ""
    info "启动容器: docker-compose up -d"
    exit 1
fi

echo ""
title "日志查看方式："
echo ""
info "方式 1: Docker 容器日志（实时，推荐）"
info "  命令: docker logs -f ${CONTAINER_NAME}"
info "  说明: 查看容器标准输出/错误，实时跟踪"
echo ""

info "方式 2: 应用日志文件（本地）"
if [ -d "$LOG_DIR" ]; then
    info "  目录: $LOG_DIR"
    info "  查看最新日志: tail -f $LOG_DIR/*.log"
    info "  查看所有日志: ls -lh $LOG_DIR/"
    echo ""
    info "  当前日志文件:"
    ls -lh "$LOG_DIR"/*.log 2>/dev/null | head -5 || warn "  暂无日志文件"
else
    warn "  日志目录不存在: $LOG_DIR"
    info "  容器内日志路径: /app/logs"
fi
echo ""

info "方式 3: 进入容器查看"
info "  命令: docker exec -it ${CONTAINER_NAME} sh"
info "  然后: ls -la /app/logs/"
echo ""

info "=========================================="
title "快速命令："
echo ""
info "实时查看容器日志:"
echo "  docker logs -f ${CONTAINER_NAME}"
echo ""
info "查看最近 100 行:"
echo "  docker logs --tail 100 ${CONTAINER_NAME}"
echo ""
info "查看最近 1 小时的日志:"
echo "  docker logs --since 1h ${CONTAINER_NAME}"
echo ""
info "查看指定时间段的日志:"
echo "  docker logs --since '2024-01-01T00:00:00' --until '2024-01-01T23:59:59' ${CONTAINER_NAME}"
echo ""
info "查看应用日志文件（如果存在）:"
if [ -d "$LOG_DIR" ]; then
    echo "  tail -f $LOG_DIR/*.log"
else
    echo "  docker exec -it ${CONTAINER_NAME} tail -f /app/logs/*.log"
fi
echo ""

info "=========================================="
title "现在执行："
echo ""
read -p "是否立即查看实时日志？(y/n): " -n 1 -r
echo ""
if [[ $REPLY =~ ^[Yy]$ ]]; then
    info "开始查看实时日志（按 Ctrl+C 退出）..."
    echo ""
    docker logs -f ${CONTAINER_NAME}
else
    info "使用上面的命令查看日志"
fi
