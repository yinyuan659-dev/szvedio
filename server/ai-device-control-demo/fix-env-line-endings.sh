#!/bin/bash

# ============================================
# 修复 .env 文件换行符问题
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

info "=========================================="
info "修复 .env 文件换行符"
info "=========================================="
echo ""

# 检查 .env 文件
if [ ! -f ".env" ]; then
    error ".env 文件不存在"
    exit 1
fi

# 备份原文件
if [ ! -f ".env.backup" ]; then
    cp .env .env.backup
    info "已备份 .env 文件为 .env.backup"
fi

# 转换换行符
if command -v dos2unix >/dev/null 2>&1; then
    info "使用 dos2unix 转换..."
    dos2unix .env
    info "✅ 转换完成"
elif command -v sed >/dev/null 2>&1; then
    info "使用 sed 转换..."
    sed -i 's/\r$//' .env
    info "✅ 转换完成"
else
    error "未找到 dos2unix 或 sed 命令"
    info "请手动安装: yum install -y dos2unix"
    exit 1
fi

echo ""
info "=========================================="
info "✅ 修复完成！"
info "=========================================="
echo ""
info "现在可以运行: ./fix-mongodb-auth.sh"
