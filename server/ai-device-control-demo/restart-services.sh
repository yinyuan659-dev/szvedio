#!/bin/bash

# ============================================
# 重启所有服务脚本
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

# 检查是否为 root 用户
if [ "$EUID" -ne 0 ]; then 
    error "请使用 root 用户运行此脚本"
    exit 1
fi

# 检查 docker-compose.yml 是否存在
if [ ! -f docker-compose.yml ]; then
    error "docker-compose.yml 文件不存在！"
    error "请确保在正确的目录（/opt/yql）运行此脚本"
    exit 1
fi

info "=========================================="
info "重启所有服务"
info "=========================================="
echo ""

# 重启所有服务
info "正在重启所有服务..."
docker-compose restart

# 等待服务启动
info "等待服务启动（15秒）..."
sleep 15

# 检查服务状态
info "检查服务状态..."
docker-compose ps

echo ""
info "=========================================="
info "服务访问地址:"
info "=========================================="
info "  总代理后台: http://8.162.11.163:10001"
info "  代理后台:    http://8.162.11.163:10002"
info "  文件服务:    http://8.162.11.163:10003"
info "  软件更新:    http://8.162.11.163:10004"
info "  API 服务:    http://8.162.11.163:9999"
info "  健康检查:    http://8.162.11.163:9999/actuator/health"
echo ""

# 检查应用日志
info "应用启动日志（最后20行）:"
docker logs ai-device-app --tail 20 2>/dev/null || warn "无法获取应用日志"

echo ""
info "=========================================="
info "重启完成！"
info "=========================================="
info "查看实时日志: docker logs -f ai-device-app"
info "查看所有日志: docker-compose logs -f"
info "停止服务: ./stop-services.sh"
info "启动服务: ./start-services.sh"
info "=========================================="
