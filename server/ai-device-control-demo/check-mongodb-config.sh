#!/bin/bash

# ============================================
# 检查 MongoDB 配置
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

info "=========================================="
info "检查 MongoDB 配置"
info "=========================================="
echo ""

# 检查 .env 文件
if [ ! -f ".env" ]; then
    error ".env 文件不存在"
    exit 1
fi

# 读取环境变量（处理 Windows 换行符）
if command -v dos2unix >/dev/null 2>&1; then
    dos2unix .env >/dev/null 2>&1 || true
elif command -v sed >/dev/null 2>&1; then
    sed -i 's/\r$//' .env 2>/dev/null || true
fi

# 读取环境变量
set -a
source .env
set +a

echo ""
title "当前配置："
echo ""
info "MongoDB Root 用户:"
info "  用户名: ${MONGO_ROOT_USERNAME}"
info "  密码: ${MONGO_ROOT_PASSWORD:0:20}..."
echo ""
info "MongoDB 应用用户:"
info "  用户名: ${MONGO_USER}"
info "  密码: ${MONGO_PASSWORD:0:20}..."
echo ""

# 检查用户名和密码是否一致
if [ "${MONGO_ROOT_USERNAME}" = "${MONGO_USER}" ] && [ "${MONGO_ROOT_PASSWORD}" = "${MONGO_PASSWORD}" ]; then
    info "✅ 用户名和密码一致，可以直接使用 root 用户"
    echo ""
    info "解决方案："
    info "  应用已经配置为使用 root 用户，如果仍然失败，"
    info "  可能是 MongoDB 容器需要重新初始化"
    echo ""
    warn "如果问题仍然存在，请运行:"
    warn "  ./fix-mongodb-auth.sh"
else
    warn "⚠️  用户名或密码不一致"
    echo ""
    info "解决方案 1: 统一用户名和密码（推荐）"
    info "  修改 .env 文件，让 MONGO_USER 和 MONGO_PASSWORD"
    info "  与 MONGO_ROOT_USERNAME 和 MONGO_ROOT_PASSWORD 相同"
    echo ""
    info "解决方案 2: 创建应用用户"
    info "  运行: ./fix-mongodb-auth.sh"
fi

echo ""
info "=========================================="
title "快速修复命令："
echo ""
info "1. 创建应用用户（推荐）:"
echo "   ./fix-mongodb-auth.sh"
echo ""
info "2. 重启应用:"
echo "   docker-compose restart app"
echo ""
info "3. 查看日志:"
echo "   docker logs -f ai-device-app"
echo ""
