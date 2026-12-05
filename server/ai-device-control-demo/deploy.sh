#!/bin/bash

# ============================================
# AI Device Control Demo - Docker 一键部署脚本
# 适用于 CentOS 8.2 / 阿里云服务器
# ============================================

set -e

# 颜色定义
RED='\033[0;31m'
GREEN='\033[0;32m'
YELLOW='\033[1;33m'
NC='\033[0m' # No Color

# 打印信息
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
check_root() {
    if [ "$EUID" -ne 0 ]; then 
        error "请使用 root 用户运行此脚本"
        exit 1
    fi
}

# 检查系统版本
check_system() {
    info "检查系统版本..."
    if [ -f /etc/centos-release ]; then
        CENTOS_VERSION=$(cat /etc/centos-release)
        info "系统版本: $CENTOS_VERSION"
    else
        warn "未检测到 CentOS 系统，继续执行..."
    fi
}

# 安装 Docker
install_docker() {
    if command -v docker &> /dev/null; then
        info "Docker 已安装: $(docker --version)"
    else
        info "安装 Docker..."
        # 卸载旧版本
        yum remove -y docker docker-client docker-client-latest docker-common \
            docker-latest docker-latest-logrotate docker-logrotate docker-engine
        
        # 安装依赖
        yum install -y yum-utils device-mapper-persistent-data lvm2
        
        # 添加 Docker 仓库
        yum-config-manager --add-repo https://download.docker.com/linux/centos/docker-ce.repo
        
        # 安装 Docker
        yum install -y docker-ce docker-ce-cli containerd.io
        
        # 启动 Docker
        systemctl start docker
        systemctl enable docker
        
        info "Docker 安装完成"
    fi
}

# 安装 Docker Compose
install_docker_compose() {
    if command -v docker-compose &> /dev/null; then
        info "Docker Compose 已安装: $(docker-compose --version)"
    else
        info "安装 Docker Compose..."
        curl -L "https://github.com/docker/compose/releases/download/v2.24.0/docker-compose-$(uname -s)-$(uname -m)" -o /usr/local/bin/docker-compose
        chmod +x /usr/local/bin/docker-compose
        
        # 创建软链接（兼容 docker compose 命令）
        ln -sf /usr/local/bin/docker-compose /usr/bin/docker-compose
        
        info "Docker Compose 安装完成"
    fi
}

# 生成随机密码
generate_password() {
    openssl rand -base64 32 | tr -d "=+/" | cut -c1-32
}

# 初始化环境变量文件
init_env_file() {
    if [ ! -f .env ]; then
        info "创建 .env 文件..."
        if [ -f .env.example ]; then
            cp .env.example .env
        elif [ -f env.example ]; then
            cp env.example .env
        else
            error ".env.example 或 env.example 文件不存在"
            exit 1
        fi
        
        # 生成强密码
        info "生成随机密码..."
        MYSQL_ROOT_PWD=$(generate_password)
        MYSQL_PWD=$(generate_password)
        REDIS_PWD=$(generate_password)
        MONGO_ROOT_PWD=$(generate_password)
        MONGO_PWD=$(generate_password)
        JWT_SECRET=$(openssl rand -base64 48 | tr -d "=+/")
        ACTIVATION_SECRET=$(openssl rand -base64 48 | tr -d "=+/")
        
        # 替换密码
        sed -i "s|MYSQL_ROOT_PASSWORD=.*|MYSQL_ROOT_PASSWORD=$MYSQL_ROOT_PWD|g" .env
        sed -i "s|MYSQL_PASSWORD=.*|MYSQL_PASSWORD=$MYSQL_PWD|g" .env
        sed -i "s|REDIS_PASSWORD=.*|REDIS_PASSWORD=$REDIS_PWD|g" .env
        sed -i "s|MONGO_ROOT_PASSWORD=.*|MONGO_ROOT_PASSWORD=$MONGO_ROOT_PWD|g" .env
        sed -i "s|MONGO_PASSWORD=.*|MONGO_PASSWORD=$MONGO_PWD|g" .env
        sed -i "s|JWT_SECRET=.*|JWT_SECRET=$JWT_SECRET|g" .env
        sed -i "s|ACTIVATION_MASTER_SECRET=.*|ACTIVATION_MASTER_SECRET=$ACTIVATION_SECRET|g" .env
        
        info ".env 文件已创建，密码已自动生成"
        warn "请妥善保管 .env 文件中的密码！"
    else
        warn ".env 文件已存在，跳过创建"
    fi
}

# 创建必要的目录
create_directories() {
    info "创建必要的目录..."
    mkdir -p uploads
    mkdir -p logs
    mkdir -p www/admin
    mkdir -p www/agent
    mkdir -p www/soft
    mkdir -p docker/nginx/conf.d
    mkdir -p docker/mysql
    
    # 设置权限
    chmod -R 755 uploads
    chmod -R 755 www
    
    info "目录创建完成"
}

# 构建和启动服务
start_services() {
    info "构建和启动 Docker 服务..."
    
    # 停止旧容器（如果存在）
    docker-compose down 2>/dev/null || true
    
    # 构建镜像
    info "构建应用镜像..."
    docker-compose build --no-cache app
    
    # 启动服务
    info "启动所有服务..."
    docker-compose up -d
    
    # 等待服务启动
    info "等待服务启动..."
    sleep 10
    
    # 检查服务状态
    info "检查服务状态..."
    docker-compose ps
}

# 显示部署信息
show_info() {
    echo ""
    info "=========================================="
    info "部署完成！"
    info "=========================================="
    echo ""
    info "服务状态:"
    docker-compose ps
    echo ""
    info "访问地址:"
    echo "  总代理后台: http://8.162.11.163:10001"
    echo "  代理后台:    http://8.162.11.163:10002"
    echo "  文件服务:    http://8.162.11.163:10003"
    echo "  软件更新:    http://8.162.11.163:10004"
    echo ""
    info "API 服务: http://8.162.11.163:9999"
    echo ""
    warn "重要提示:"
    echo "  1. 请妥善保管 .env 文件中的密码"
    echo "  2. 建议修改 .env 文件中的默认密码"
    echo "  3. 查看日志: docker-compose logs -f"
    echo "  4. 停止服务: docker-compose down"
    echo "  5. 重启服务: docker-compose restart"
    echo ""
}

# 主函数
main() {
    info "=========================================="
    info "AI Device Control Demo - Docker 部署脚本"
    info "=========================================="
    echo ""
    
    check_root
    check_system
    install_docker
    install_docker_compose
    init_env_file
    create_directories
    start_services
    show_info
}

# 执行主函数
main
