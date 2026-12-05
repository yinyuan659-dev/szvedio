#!/bin/bash

# ============================================
# MySQL 快速连接脚本
# ============================================

if [ ! -f .env ]; then
    echo "❌ .env 文件不存在！"
    exit 1
fi

# 读取密码
MYSQL_ROOT_PASSWORD=$(grep "^MYSQL_ROOT_PASSWORD=" .env | cut -d '=' -f2)
MYSQL_USER=$(grep "^MYSQL_USER=" .env | cut -d '=' -f2)
MYSQL_PASSWORD=$(grep "^MYSQL_PASSWORD=" .env | cut -d '=' -f2)

echo "选择连接方式:"
echo "1. Root 用户"
echo "2. 应用用户 ($MYSQL_USER)"
read -p "请选择 (1/2): " choice

case $choice in
    1)
        echo "连接 MySQL (Root)..."
        mysql -h 8.162.11.163 -P 3306 -u root -p"$MYSQL_ROOT_PASSWORD"
        ;;
    2)
        echo "连接 MySQL ($MYSQL_USER)..."
        mysql -h 8.162.11.163 -P 3306 -u "$MYSQL_USER" -p"$MYSQL_PASSWORD" ai_device_control
        ;;
    *)
        echo "无效选择"
        exit 1
        ;;
esac
