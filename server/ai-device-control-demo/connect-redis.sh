#!/bin/bash

# ============================================
# Redis 快速连接脚本
# ============================================

if [ ! -f .env ]; then
    echo "❌ .env 文件不存在！"
    exit 1
fi

# 读取密码
REDIS_PASSWORD=$(grep "^REDIS_PASSWORD=" .env | cut -d '=' -f2)

echo "连接 Redis..."
redis-cli -h 8.162.11.163 -p 5733 -a "$REDIS_PASSWORD"
