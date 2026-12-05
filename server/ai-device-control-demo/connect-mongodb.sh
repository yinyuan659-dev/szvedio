#!/bin/bash

# ============================================
# MongoDB 快速连接脚本
# ============================================

if [ ! -f .env ]; then
    echo "❌ .env 文件不存在！"
    exit 1
fi

# 读取密码
MONGO_USER=$(grep "^MONGO_USER=" .env | cut -d '=' -f2)
MONGO_PASSWORD=$(grep "^MONGO_PASSWORD=" .env | cut -d '=' -f2)
MONGO_DATABASE=$(grep "^MONGO_DATABASE=" .env | cut -d '=' -f2)

echo "连接 MongoDB..."
mongosh "mongodb://$MONGO_USER:$MONGO_PASSWORD@8.162.11.163:27017/$MONGO_DATABASE?authSource=admin"
