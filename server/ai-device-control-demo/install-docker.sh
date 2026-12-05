#!/bin/bash

# ============================================
# CentOS 8.2 Docker 和 Docker Compose 一键安装脚本
# ============================================

set -e

# 颜色定义
RED='\033[0;31m'
GREEN='\033[0;32m'
YELLOW='\033[1;33m'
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

info "=========================================="
info "开始安装 Docker 和 Docker Compose"
info "=========================================="
echo ""

# 1. 卸载旧版本
info "步骤 1/7: 卸载旧版本 Docker（如果有）..."
yum remove -y docker docker-client docker-client-latest docker-common \
              docker-latest docker-latest-logrotate docker-logrotate \
              docker-engine 2>/dev/null || true

# 2. 安装必要工具
info "步骤 2/7: 安装必要工具..."
yum install -y yum-utils device-mapper-persistent-data lvm2

# 3. 添加 Docker 仓库（使用阿里云镜像，国内更快）
info "步骤 3/7: 添加 Docker 仓库（阿里云镜像）..."
yum-config-manager --add-repo https://mirrors.aliyun.com/docker-ce/linux/centos/docker-ce.repo || \
yum-config-manager --add-repo https://download.docker.com/linux/centos/docker-ce.repo

# 4. 安装 Docker
info "步骤 4/7: 安装 Docker Engine..."
yum install -y docker-ce docker-ce-cli containerd.io

# 5. 启动 Docker 服务
info "步骤 5/7: 启动 Docker 服务..."
systemctl start docker
systemctl enable docker

# 6. 安装 Docker Compose
info "步骤 6/7: 安装 Docker Compose..."
# 优先使用直接下载二进制文件（避免 Python 依赖问题）
info "方法1: 直接下载二进制文件（推荐）..."
COMPOSE_VERSION=$(curl -s https://api.github.com/repos/docker/compose/releases/latest | grep 'tag_name' | cut -d\" -f4)
if [ -z "$COMPOSE_VERSION" ]; then
    COMPOSE_VERSION="v2.24.5"  # 备用版本
fi

# 检测系统架构
ARCH=$(uname -m)
if [ "$ARCH" = "x86_64" ]; then
    COMPOSE_ARCH="x86_64"
elif [ "$ARCH" = "aarch64" ]; then
    COMPOSE_ARCH="aarch64"
else
    COMPOSE_ARCH="x86_64"  # 默认
fi

# 下载 Docker Compose
if curl -L "https://github.com/docker/compose/releases/download/${COMPOSE_VERSION}/docker-compose-linux-${COMPOSE_ARCH}" -o /usr/local/bin/docker-compose 2>/dev/null; then
    chmod +x /usr/local/bin/docker-compose
    ln -sf /usr/local/bin/docker-compose /usr/bin/docker-compose
    info "✓ Docker Compose 二进制文件安装成功"
else
    warn "二进制文件下载失败，尝试使用 pip3 安装..."
    # 备用方案：使用 pip3（可能需要安装编译工具）
    if ! command -v pip3 &> /dev/null; then
        yum install -y python3-pip
    fi
    # 升级 pip 和安装编译工具
    pip3 install --upgrade pip setuptools wheel 2>/dev/null || true
    yum install -y gcc python3-devel openssl-devel libffi-devel 2>/dev/null || true
    # 尝试安装旧版本的 docker-compose（避免新版本依赖问题）
    pip3 install docker-compose==1.29.2 -i https://pypi.tuna.tsinghua.edu.cn/simple || {
        error "Docker Compose 安装失败，请手动安装"
        exit 1
    }
fi

# 7. 配置 Docker 镜像加速（可选）
info "步骤 7/7: 配置 Docker 镜像加速..."
mkdir -p /etc/docker
cat > /etc/docker/daemon.json <<EOF
{
  "registry-mirrors": [
    "https://docker.mirrors.ustc.edu.cn",
    "https://hub-mirror.c.163.com"
  ],
  "log-driver": "json-file",
  "log-opts": {
    "max-size": "10m",
    "max-file": "3"
  }
}
EOF

systemctl daemon-reload
systemctl restart docker

# 验证安装
echo ""
info "=========================================="
info "验证安装结果"
info "=========================================="

if command -v docker &> /dev/null; then
    info "✓ Docker 版本: $(docker --version)"
else
    error "✗ Docker 安装失败"
    exit 1
fi

if command -v docker-compose &> /dev/null; then
    info "✓ Docker Compose 版本: $(docker-compose --version)"
else
    error "✗ Docker Compose 安装失败"
    exit 1
fi

# 测试 Docker
info "测试 Docker（运行 hello-world）..."
docker run --rm hello-world > /dev/null 2>&1 && info "✓ Docker 测试成功" || warn "⚠ Docker 测试失败（可能不影响使用）"

echo ""
info "=========================================="
info "安装完成！"
info "=========================================="
echo ""
info "现在可以运行部署脚本了："
echo "  cd /opt/yql"
echo "  ./quick-deploy.sh"
echo ""
