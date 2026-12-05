#!/bin/bash

# ============================================
# 显示数据库和 Redis 密码脚本
# ============================================

set -e

# 颜色定义
GREEN='\033[0;32m'
YELLOW='\033[1;33m'
NC='\033[0m' # No Color

echo "=========================================="
echo "数据库和 Redis 密码查看工具"
echo "=========================================="
echo ""

# 检查 .env 文件是否存在
if [ ! -f .env ]; then
    echo "❌ .env 文件不存在！"
    echo "请先运行部署脚本生成 .env 文件"
    exit 1
fi

echo "📋 密码信息："
echo ""

# 读取密码
MYSQL_ROOT_PASSWORD=$(grep "^MYSQL_ROOT_PASSWORD=" .env | cut -d '=' -f2)
MYSQL_PASSWORD=$(grep "^MYSQL_PASSWORD=" .env | cut -d '=' -f2)
REDIS_PASSWORD=$(grep "^REDIS_PASSWORD=" .env | cut -d '=' -f2)
MONGO_ROOT_PASSWORD=$(grep "^MONGO_ROOT_PASSWORD=" .env | cut -d '=' -f2)
MONGO_PASSWORD=$(grep "^MONGO_PASSWORD=" .env | cut -d '=' -f2)

echo "━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━"
echo "🔐 MySQL 数据库密码"
echo "━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━"
echo "Root 用户密码:"
echo -e "${GREEN}$MYSQL_ROOT_PASSWORD${NC}"
echo ""
echo "应用用户密码 (yinyuan):"
echo -e "${GREEN}$MYSQL_PASSWORD${NC}"
echo ""
echo "连接命令:"
echo "  mysql -h 8.162.11.163 -P 3306 -u root -p"
echo "  或"
echo "  mysql -h 8.162.11.163 -P 3306 -u yinyuan -p"
echo ""

echo "━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━"
echo "🔐 Redis 密码"
echo "━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━"
echo "Redis 密码:"
echo -e "${GREEN}$REDIS_PASSWORD${NC}"
echo ""
echo "连接命令:"
echo "  redis-cli -h 8.162.11.163 -p 5733 -a '$REDIS_PASSWORD'"
echo ""

echo "━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━"
echo "🔐 MongoDB 数据库密码"
echo "━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━"
echo "Root 用户密码:"
echo -e "${GREEN}$MONGO_ROOT_PASSWORD${NC}"
echo ""
echo "应用用户密码 (aiuser):"
echo -e "${GREEN}$MONGO_PASSWORD${NC}"
echo ""
echo "连接命令:"
echo "  mongosh 'mongodb://aiuser:$MONGO_PASSWORD@8.162.11.163:27017/device_control?authSource=admin'"
echo ""

echo "━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━"
echo "⚠️  安全提示"
echo "━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━"
echo "1. 请妥善保管这些密码"
echo "2. 不要将密码分享给他人"
echo "3. 建议定期更换密码"
echo "4. 数据库端口建议仅允许你的 IP 访问"
echo ""

echo "━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━"
echo "📝 快速连接脚本"
echo "━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━"
echo ""
echo "MySQL 连接:"
echo "  ./connect-mysql.sh"
echo ""
echo "Redis 连接:"
echo "  ./connect-redis.sh"
echo ""
echo "MongoDB 连接:"
echo "  ./connect-mongodb.sh"
echo ""
