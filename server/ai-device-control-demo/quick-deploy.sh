#!/bin/bash

# ============================================
# AI Device Control Demo - 快速部署脚本
# 适用于已打包的 jar 文件一键部署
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

# 检查 Docker 和 Docker Compose
check_docker() {
    if ! command -v docker &> /dev/null; then
        error "Docker 未安装，请先安装 Docker"
        exit 1
    fi
    
    if ! command -v docker-compose &> /dev/null; then
        error "Docker Compose 未安装，请先安装 Docker Compose"
        exit 1
    fi
    
    info "Docker 版本: $(docker --version)"
    info "Docker Compose 版本: $(docker-compose --version)"
}

# 生成强密码（64位）- 只使用字母和数字，避免特殊字符导致 sed 替换失败
generate_strong_password() {
    openssl rand -hex 32 | tr -d '\n'
}

# 初始化环境变量文件
init_env_file() {
    if [ ! -f .env ]; then
        info "创建 .env 文件..."
        if [ -f env.example ]; then
            cp env.example .env
        else
            error "env.example 文件不存在"
            exit 1
        fi
        
        # 生成强密码（64位）
        info "生成强密码（64位）..."
        MYSQL_ROOT_PWD=$(generate_strong_password)
        MYSQL_PWD=$(generate_strong_password)
        REDIS_PWD=$(generate_strong_password)
        MONGO_ROOT_PWD=$(generate_strong_password)
        MONGO_PWD=$(generate_strong_password)
        JWT_SECRET=$(openssl rand -hex 64)
        ACTIVATION_SECRET=$(openssl rand -hex 64)
        
        # 替换密码（使用 # 作为分隔符，密码只包含十六进制字符，安全）
        sed -i "s#MYSQL_ROOT_PASSWORD=.*#MYSQL_ROOT_PASSWORD=$MYSQL_ROOT_PWD#g" .env
        sed -i "s#MYSQL_PASSWORD=.*#MYSQL_PASSWORD=$MYSQL_PWD#g" .env
        sed -i "s#REDIS_PASSWORD=.*#REDIS_PASSWORD=$REDIS_PWD#g" .env
        sed -i "s#MONGO_ROOT_PASSWORD=.*#MONGO_ROOT_PASSWORD=$MONGO_ROOT_PWD#g" .env
        sed -i "s#MONGO_PASSWORD=.*#MONGO_PASSWORD=$MONGO_PWD#g" .env
        sed -i "s#JWT_SECRET=.*#JWT_SECRET=$JWT_SECRET#g" .env
        sed -i "s#ACTIVATION_MASTER_SECRET=.*#ACTIVATION_MASTER_SECRET=$ACTIVATION_SECRET#g" .env
        
        info ".env 文件已创建，密码已自动生成（64位强密码）"
        warn "请妥善保管 .env 文件中的密码！"
    else
        warn ".env 文件已存在，跳过创建"
    fi
}

# 检查 jar 文件
check_jar_file() {
    if [ ! -f app.jar ]; then
        error "app.jar 文件不存在！"
        error "请将打包好的 jar 文件重命名为 app.jar 并放在当前目录"
        exit 1
    fi
    
    info "找到 jar 文件: app.jar ($(du -h app.jar | cut -f1))"
}

# 检查 ip2region.xdb 文件
check_ip2region() {
    if [ ! -f ip2region.xdb ]; then
        warn "ip2region.xdb 文件不存在！"
        warn "请从项目 src/main/resources/ 目录上传 ip2region.xdb 文件"
        warn "如果没有此文件，应用可能无法正常查询IP位置，但可以继续部署"
        read -p "是否继续部署？(y/n): " -n 1 -r
        echo
        if [[ ! $REPLY =~ ^[Yy]$ ]]; then
            error "部署已取消，请先上传 ip2region.xdb 文件"
            exit 1
        fi
    else
        info "找到 ip2region.xdb 文件"
    fi
}

# 加载本地 Docker 镜像文件
load_docker_images() {
    info "检查本地 Docker 镜像文件..."
    
    # 检查是否有单个合并的镜像文件
    if [ -f all-images.tar ]; then
        info "找到 all-images.tar，开始加载..."
        docker load -i all-images.tar
        info "镜像加载完成"
        return 0
    fi
    
    # 检查是否有单独的镜像文件
    local images_loaded=0
    local images_to_load=(
        "mysql-8.0.tar:mysql:8.0"
        "redis-7-alpine.tar:redis:7-alpine"
        "mongo-7.0.tar:mongo:7.0"
        "nginx-alpine.tar:nginx:alpine"
        "eclipse-temurin-17-jre-alpine.tar:eclipse-temurin:17-jre-alpine"
    )
    
    for image_info in "${images_to_load[@]}"; do
        IFS=':' read -r tar_file image_name <<< "$image_info"
        if [ -f "$tar_file" ]; then
            info "找到 $tar_file，开始加载..."
            docker load -i "$tar_file"
            images_loaded=$((images_loaded + 1))
        fi
    done
    
    if [ $images_loaded -gt 0 ]; then
        info "已加载 $images_loaded 个镜像文件"
        return 0
    fi
    
    # 如果没有找到镜像文件，检查镜像是否已存在
    info "未找到本地镜像文件，检查 Docker 中是否已有镜像..."
    local required_images=("mysql:8.0" "redis:7-alpine" "mongo:7.0" "nginx:alpine" "eclipse-temurin:17-jre-alpine")
    local missing_images=()
    
    for img in "${required_images[@]}"; do
        if ! docker images --format "{{.Repository}}:{{.Tag}}" | grep -q "^${img}$"; then
            missing_images+=("$img")
        fi
    done
    
    if [ ${#missing_images[@]} -eq 0 ]; then
        info "所有需要的镜像都已存在"
        return 0
    else
        warn "以下镜像缺失: ${missing_images[*]}"
        warn "将尝试从网络拉取（如果网络不可用，请先上传镜像文件）"
        return 1
    fi
}

# 创建必要的目录
create_directories() {
    info "创建必要的目录..."
    mkdir -p uploads logs www/admin www/agent www/soft
    mkdir -p docker/nginx/conf.d docker/mysql
    chmod -R 755 uploads www
    
    # 如果 Nginx 配置文件不存在，创建最小配置
    if [ ! -f docker/nginx/nginx.conf ]; then
        warn "docker/nginx/nginx.conf 不存在，创建最小配置..."
        cat > docker/nginx/nginx.conf << 'EOF'
user nginx;
worker_processes auto;
error_log /var/log/nginx/error.log warn;
pid /var/run/nginx.pid;

events {
    worker_connections 1024;
}

http {
    include /etc/nginx/mime.types;
    default_type application/octet-stream;
    sendfile on;
    keepalive_timeout 65;
    client_max_body_size 500M;
    include /etc/nginx/conf.d/*.conf;
}
EOF
        info "已创建最小 Nginx 配置"
    fi
    
    # 如果 Nginx 站点配置不存在，创建最小配置
    if [ ! -f docker/nginx/conf.d/default.conf ]; then
        warn "docker/nginx/conf.d/default.conf 不存在，创建最小配置..."
        cat > docker/nginx/conf.d/default.conf << 'EOF'
# 总代理后台 - 10001
server {
    listen 10001;
    server_name 8.162.11.163;
    root /var/www/admin;
    index index.html;
    location / {
        try_files $uri $uri/ /index.html;
    }
    location /api/ {
        proxy_pass http://app:9999;
        proxy_set_header Host $host;
        proxy_set_header X-Real-IP $remote_addr;
        proxy_set_header X-Forwarded-For $proxy_add_x_forwarded_for;
    }
}

# 代理后台 - 10002
server {
    listen 10002;
    server_name 8.162.11.163;
    root /var/www/agent;
    index index.html;
    location / {
        try_files $uri $uri/ /index.html;
    }
    location /api/ {
        proxy_pass http://app:9999;
        proxy_set_header Host $host;
        proxy_set_header X-Real-IP $remote_addr;
        proxy_set_header X-Forwarded-For $proxy_add_x_forwarded_for;
    }
}

# 文件服务 - 10003
server {
    listen 10003;
    server_name 8.162.11.163;
    location /uploads/ {
        alias /var/www/uploads/;
        expires 30d;
        client_max_body_size 500M;
    }
}

# 软件更新服务 - 10004
server {
    listen 10004;
    server_name 8.162.11.163;
    location /updatesoft/ {
        alias /var/www/soft/;
        autoindex on;
        client_max_body_size 500M;
        add_header Accept-Ranges bytes;
        add_header Access-Control-Allow-Origin *;
    }
}
EOF
        info "已创建最小 Nginx 站点配置"
    fi
    
    # 如果 MySQL 初始化脚本不存在，创建空文件
    if [ ! -f docker/mysql/init.sql ]; then
        warn "docker/mysql/init.sql 不存在，创建空文件..."
        touch docker/mysql/init.sql
        info "已创建空 MySQL 初始化脚本"
    fi
    
    info "目录创建完成"
}

# 停止旧服务
stop_old_services() {
    info "停止旧服务（如果存在）..."
    docker-compose down 2>/dev/null || true
}

# 启动服务
start_services() {
    info "启动所有服务..."
    docker-compose up -d
    
    info "等待服务启动..."
    sleep 15
    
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
    echo "  1. 数据库和 Redis 密码已自动生成（64位强密码）"
    echo "  2. 请妥善保管 .env 文件中的密码"
    echo "  3. 查看日志: docker-compose logs -f"
    echo "  4. 停止服务: docker-compose down"
    echo "  5. 重启服务: docker-compose restart"
    echo ""
    info "阿里云安全组需要开放以下端口:"
    echo "  - 9999 (应用API)"
    echo "  - 10001-10004 (Nginx服务)"
    echo "  - 3306 (MySQL，建议仅内网访问)"
    echo "  - 5733 (Redis，建议仅内网访问)"
    echo "  - 27017 (MongoDB，建议仅内网访问)"
    echo ""
}

# 主函数
main() {
    info "=========================================="
    info "AI Device Control Demo - 快速部署"
    info "=========================================="
    echo ""
    
    check_root
    check_docker
    check_jar_file
    check_ip2region
    init_env_file
    create_directories
    load_docker_images
    stop_old_services
    start_services
    show_info
}

# 执行主函数
main
