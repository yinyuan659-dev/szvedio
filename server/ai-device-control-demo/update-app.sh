#!/bin/bash

# ============================================
# 应用更新脚本
# 用于快速更新 app.jar 并重启服务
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

# 检查 app.jar 是否存在
if [ ! -f app.jar ]; then
    error "app.jar 文件不存在！"
    error "请将新的 app.jar 文件上传到 /opt/yql/ 目录"
    exit 1
fi

info "找到 app.jar 文件: $(du -h app.jar | cut -f1)"

# 备份旧文件（可选）
if [ -f app.jar.bak ]; then
    warn "删除旧备份文件..."
    rm -f app.jar.bak
fi

if [ -f app.jar ]; then
    info "备份当前 app.jar..."
    cp app.jar app.jar.bak
    info "备份完成: app.jar.bak"
fi

# 停止应用容器
info "停止应用容器..."
docker-compose stop app

# 清空日志
info "清空应用日志..."
rm -rf ./logs/*
# 清空 Docker 容器日志
DOCKER_LOG=$(docker inspect --format='{{.LogPath}}' ai-device-app 2>/dev/null || echo "")
if [ -n "$DOCKER_LOG" ] && [ -f "$DOCKER_LOG" ]; then
    truncate -s 0 "$DOCKER_LOG"
    info "Docker 日志已清空"
fi

# 启动应用容器（使用 up -d 让 docker-compose.yml 新配置生效）
info "启动应用容器（应用最新配置）..."
docker-compose up -d app

# 等待容器启动
info "等待应用启动（10秒）..."
sleep 10

# 检查容器状态
info "检查容器状态..."
if docker ps | grep -q ai-device-app; then
    info "✅ 容器运行中"
else
    error "❌ 容器未运行，请检查日志: docker logs ai-device-app"
    exit 1
fi

# 查看日志（最后20行）
info "应用日志（最后20行）:"
docker logs ai-device-app --tail 20

echo ""
info "=========================================="
info "更新完成！"
info "=========================================="
info "查看实时日志: docker logs -f ai-device-app"
info "测试健康检查: curl http://localhost:9999/actuator/health"
info "=========================================="
