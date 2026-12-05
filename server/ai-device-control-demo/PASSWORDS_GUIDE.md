# 数据库和 Redis 密码查看指南

## 📋 概述

部署脚本会自动生成强密码（64位），所有密码存储在服务器的 `.env` 文件中。

---

## 🔍 查看密码方法

### 方法 1: 使用查看脚本（推荐）

```bash
cd /opt/ai-device-control-demo
chmod +x show-passwords.sh
./show-passwords.sh
```

脚本会显示所有密码和连接命令。

### 方法 2: 直接查看 .env 文件

```bash
cd /opt/ai-device-control-demo
cat .env
```

或只查看密码部分：

```bash
grep -E "PASSWORD|SECRET" .env
```

### 方法 3: 查看特定密码

```bash
# MySQL Root 密码
grep "^MYSQL_ROOT_PASSWORD=" .env | cut -d '=' -f2

# MySQL 应用用户密码
grep "^MYSQL_PASSWORD=" .env | cut -d '=' -f2

# Redis 密码
grep "^REDIS_PASSWORD=" .env | cut -d '=' -f2

# MongoDB Root 密码
grep "^MONGO_ROOT_PASSWORD=" .env | cut -d '=' -f2

# MongoDB 应用用户密码
grep "^MONGO_PASSWORD=" .env | cut -d '=' -f2
```

---

## 🔌 连接数据库

### MySQL 连接

#### 从服务器本地连接（容器内）

```bash
# Root 用户
docker exec -it ai-device-mysql mysql -uroot -p

# 应用用户
docker exec -it ai-device-mysql mysql -uyinyuan -p ai_device_control
```

#### 从本机连接（远程）

**前提**: 需要安全组开放 3306 端口，且允许你的 IP 访问

```bash
# 1. 先查看密码
cd /opt/ai-device-control-demo
MYSQL_ROOT_PASSWORD=$(grep "^MYSQL_ROOT_PASSWORD=" .env | cut -d '=' -f2)
MYSQL_PASSWORD=$(grep "^MYSQL_PASSWORD=" .env | cut -d '=' -f2)

# 2. Root 用户连接
mysql -h 8.162.11.163 -P 3306 -u root -p"$MYSQL_ROOT_PASSWORD"

# 3. 应用用户连接
mysql -h 8.162.11.163 -P 3306 -u yinyuan -p"$MYSQL_PASSWORD" ai_device_control
```

**Windows 本机连接**:

```cmd
mysql -h 8.162.11.163 -P 3306 -u root -p
# 输入密码（从 .env 文件获取）
```

**使用 Navicat / DBeaver 等工具**:

```
主机: 8.162.11.163
端口: 3306
用户名: root 或 yinyuan
密码: [从 .env 文件获取]
数据库: ai_device_control
```

### Redis 连接

#### 从服务器本地连接（容器内）

```bash
docker exec -it ai-device-redis redis-cli -a "$REDIS_PASSWORD"
```

#### 从本机连接（远程）

**前提**: 需要安全组开放 5733 端口，且允许你的 IP 访问

```bash
# 1. 先查看密码
cd /opt/ai-device-control-demo
REDIS_PASSWORD=$(grep "^REDIS_PASSWORD=" .env | cut -d '=' -f2)

# 2. 连接 Redis
redis-cli -h 8.162.11.163 -p 5733 -a "$REDIS_PASSWORD"
```

**Windows 本机连接**:

1. 下载 Redis 客户端: https://github.com/microsoftarchive/redis/releases
2. 或使用 Redis Desktop Manager
3. 连接信息:
   ```
   主机: 8.162.11.163
   端口: 5733
   密码: [从 .env 文件获取]
   ```

### MongoDB 连接

#### 从服务器本地连接（容器内）

```bash
docker exec -it ai-device-mongodb mongosh -u aiuser -p
# 输入密码
```

#### 从本机连接（远程）

**前提**: 需要安全组开放 27017 端口，且允许你的 IP 访问

```bash
# 1. 先查看密码
cd /opt/ai-device-control-demo
MONGO_USER=$(grep "^MONGO_USER=" .env | cut -d '=' -f2)
MONGO_PASSWORD=$(grep "^MONGO_PASSWORD=" .env | cut -d '=' -f2)
MONGO_DATABASE=$(grep "^MONGO_DATABASE=" .env | cut -d '=' -f2)

# 2. 连接 MongoDB
mongosh "mongodb://$MONGO_USER:$MONGO_PASSWORD@8.162.11.163:27017/$MONGO_DATABASE?authSource=admin"
```

**Windows 本机连接**:

使用 MongoDB Compass:
```
连接字符串: mongodb://aiuser:<密码>@8.162.11.163:27017/device_control?authSource=admin
```

---

## 🚀 快速连接脚本

已提供快速连接脚本，使用前先给执行权限：

```bash
cd /opt/ai-device-control-demo
chmod +x connect-mysql.sh connect-redis.sh connect-mongodb.sh

# 连接 MySQL
./connect-mysql.sh

# 连接 Redis
./connect-redis.sh

# 连接 MongoDB
./connect-mongodb.sh
```

---

## 📝 密码说明

| 密码类型 | 变量名 | 用途 | 默认用户 |
|----------|--------|------|----------|
| MySQL Root | `MYSQL_ROOT_PASSWORD` | MySQL root 用户 | root |
| MySQL 应用 | `MYSQL_PASSWORD` | 应用数据库用户 | yinyuan |
| Redis | `REDIS_PASSWORD` | Redis 访问密码 | - |
| MongoDB Root | `MONGO_ROOT_PASSWORD` | MongoDB root 用户 | aiuser |
| MongoDB 应用 | `MONGO_PASSWORD` | 应用数据库用户 | aiuser |

---

## 🔒 安全建议

### 1. 安全组配置

**数据库端口建议仅允许你的 IP 访问**:

在阿里云安全组中配置：

| 端口 | 协议 | 授权对象 | 说明 |
|------|------|----------|------|
| 3306 | TCP | 你的IP/32 | MySQL（仅你的IP） |
| 5733 | TCP | 你的IP/32 | Redis（仅你的IP） |
| 27017 | TCP | 你的IP/32 | MongoDB（仅你的IP） |

**你的 IP**: `171.217.75.48`（成都电信）

### 2. 密码管理

- ✅ 密码已自动生成为 64 位强密码
- ✅ 密码存储在 `.env` 文件中
- ⚠️ 请妥善保管 `.env` 文件
- ⚠️ 建议备份 `.env` 文件到安全位置
- ⚠️ 不要将 `.env` 文件提交到 Git

### 3. 定期更换密码

如需更换密码：

```bash
# 1. 编辑 .env 文件
vi /opt/ai-device-control-demo/.env

# 2. 修改密码（生成新密码）
# 可以使用 openssl 生成:
openssl rand -base64 48 | tr -d "=+/" | cut -c1-64

# 3. 重启服务
docker-compose restart mysql redis mongodb
```

---

## 🛠️ 常用操作

### 查看所有密码

```bash
./show-passwords.sh
```

### 备份密码

```bash
# 备份 .env 文件（包含所有密码）
cp .env .env.backup.$(date +%Y%m%d)
```

### 测试连接

```bash
# 测试 MySQL
mysql -h 8.162.11.163 -P 3306 -u root -p"$MYSQL_ROOT_PASSWORD" -e "SELECT 1"

# 测试 Redis
redis-cli -h 8.162.11.163 -p 5733 -a "$REDIS_PASSWORD" ping

# 测试 MongoDB
mongosh "mongodb://$MONGO_USER:$MONGO_PASSWORD@8.162.11.163:27017/$MONGO_DATABASE?authSource=admin" --eval "db.adminCommand('ping')"
```

---

## ❓ 常见问题

### Q: 忘记密码怎么办？

A: 密码存储在 `.env` 文件中，可以随时查看：
```bash
cat /opt/ai-device-control-demo/.env
```

### Q: 如何重置密码？

A: 修改 `.env` 文件中的密码，然后重启对应的服务：
```bash
vi .env  # 修改密码
docker-compose restart mysql  # 重启 MySQL
```

### Q: 本机无法连接数据库？

A: 检查：
1. 安全组是否开放端口
2. 你的 IP 是否在白名单中
3. 密码是否正确
4. 服务是否运行: `docker-compose ps`

### Q: 如何导出密码到本地？

A: 可以通过 SSH 查看，或使用 `show-passwords.sh` 脚本输出。

---

**最后更新**: 2025-01-XX
