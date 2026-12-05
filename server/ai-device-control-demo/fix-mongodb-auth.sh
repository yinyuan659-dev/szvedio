#!/bin/bash

# ============================================
# 修复 MongoDB 认证问题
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

CONTAINER_NAME="ai-device-mongodb"

info "=========================================="
info "修复 MongoDB 认证问题"
info "=========================================="
echo ""

# 检查 .env 文件
if [ ! -f ".env" ]; then
    error ".env 文件不存在"
    info "请先运行部署脚本生成 .env 文件"
    exit 1
fi

# 读取环境变量（处理 Windows 换行符）
# 先转换 .env 文件为 Unix 格式（临时）
if command -v dos2unix >/dev/null 2>&1; then
    dos2unix .env >/dev/null 2>&1 || true
elif command -v sed >/dev/null 2>&1; then
    sed -i 's/\r$//' .env 2>/dev/null || true
fi

# 读取环境变量
set -a
source .env
set +a

info "方案 1: 在 MongoDB 中创建应用用户（推荐）"
echo ""
info "正在连接 MongoDB 并创建用户..."
echo ""

# 检查容器是否运行
if ! docker ps --format '{{.Names}}' | grep -q "^${CONTAINER_NAME}$"; then
    error "MongoDB 容器未运行"
    info "请先启动: docker-compose up -d mongodb"
    exit 1
fi

# 使用 root 用户创建应用用户
info "使用 root 用户创建应用用户..."
docker exec -i ${CONTAINER_NAME} mongosh -u "${MONGO_ROOT_USERNAME}" -p "${MONGO_ROOT_PASSWORD}" --authenticationDatabase admin <<EOF
// 切换到 admin 数据库
use admin

// 检查用户是否已存在
var user = db.getUser("${MONGO_USER}");
if (user) {
    print("用户 ${MONGO_USER} 已存在，正在更新密码...");
    db.changeUserPassword("${MONGO_USER}", "${MONGO_PASSWORD}");
    print("✅ 用户密码已更新");
} else {
    // 创建应用用户
    db.createUser({
        user: "${MONGO_USER}",
        pwd: "${MONGO_PASSWORD}",
        roles: [
            {
                role: "readWrite",
                db: "${MONGO_DATABASE}"
            },
            {
                role: "readWrite",
                db: "admin"
            }
        ]
    });
    print("✅ 应用用户 ${MONGO_USER} 创建成功");
}

// 测试连接
use ${MONGO_DATABASE}
db.test.insertOne({test: "connection"})
db.test.deleteOne({test: "connection"})
print("✅ 用户权限测试成功");
EOF

if [ $? -eq 0 ]; then
    echo ""
    info "=========================================="
    info "✅ MongoDB 用户创建成功！"
    info "=========================================="
    echo ""
    info "现在重启应用容器以使用新用户:"
    info "  docker-compose restart app"
    echo ""
else
    error "创建用户失败，请检查错误信息"
    exit 1
fi
