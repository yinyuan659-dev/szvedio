#!/bin/bash

# ============================================
# 停止所有服务脚本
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
info "停止所有服务"
info "=========================================="
echo ""

# 停止所有服务
info "正在停止所有服务..."
docker-compose down

# 检查是否停止成功
if [ $? -eq 0 ]; then
    info "✅ 所有服务已停止"
else
    error "❌ 停止服务时出现错误"
    exit 1
fi

echo ""
info "=========================================="
info "服务状态:"
info "=========================================="
docker-compose ps

echo ""
info "=========================================="
info "停止完成！"
info "=========================================="
info "启动服务: ./start-services.sh"
info "重启服务: ./restart-services.sh"
info "=========================================="
