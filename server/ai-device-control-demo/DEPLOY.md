# AI Device Control Demo - Docker 一键部署文档

## 📋 目录

- [系统要求](#系统要求)
- [快速开始](#快速开始)
- [详细步骤](#详细步骤)
- [配置说明](#配置说明)
- [服务管理](#服务管理)
- [安全加固](#安全加固)
- [故障排查](#故障排查)
- [验证清单](#验证清单)

---

## 🖥️ 系统要求

- **操作系统**: CentOS 8.2 或更高版本
- **内存**: 至少 2GB RAM（推荐 4GB+）
- **磁盘**: 至少 20GB 可用空间
- **网络**: 可访问互联网（用于下载 Docker 镜像）
- **权限**: root 用户权限

### 端口要求

确保以下端口未被占用：
- `3306` - MySQL
- `5733` - Redis
- `27017` - MongoDB
- `9999` - Spring Boot 应用
- `10001` - 总代理后台（Nginx）
- `10002` - 代理后台（Nginx）
- `10003` - 文件服务（Nginx）
- `10004` - 软件更新服务（Nginx）

---

## 🚀 快速开始

### 一键部署

```bash
# 1. 克隆或上传项目到服务器
cd /opt
git clone <your-repo-url> ai-device-control-demo
cd ai-device-control-demo

# 2. 给脚本执行权限
chmod +x deploy.sh

# 3. 运行部署脚本
./deploy.sh
```

脚本会自动完成：
- ✅ 安装 Docker 和 Docker Compose
- ✅ 生成强密码并创建 .env 文件
- ✅ 创建必要的目录
- ✅ 构建 Docker 镜像
- ✅ 启动所有服务

---

## 📝 详细步骤

### 1. 准备服务器

#### 1.1 更新系统

```bash
yum update -y
```

#### 1.2 安装必要工具

```bash
yum install -y wget curl git
```

### 2. 上传项目文件

将项目文件上传到服务器，例如：

```bash
# 使用 scp 上传
scp -r ai-device-control-demo root@171.80.4.72:/opt/

# 或使用 git clone
cd /opt
git clone <your-repo-url> ai-device-control-demo
cd ai-device-control-demo
```

### 3. 运行部署脚本

```bash
chmod +x deploy.sh
./deploy.sh
```

### 4. 等待部署完成

脚本会自动：
- 检查系统环境
- 安装 Docker 和 Docker Compose
- 生成随机密码
- 创建配置文件
- 构建和启动服务

部署时间约 5-10 分钟（取决于网络速度）。

---

## ⚙️ 配置说明

### 环境变量配置 (.env)

部署脚本会自动生成 `.env` 文件，包含以下配置：

```bash
# 服务器IP
SERVER_IP=171.80.4.72

# MySQL 配置
MYSQL_ROOT_PASSWORD=<自动生成>
MYSQL_DATABASE=ai_device_control
MYSQL_USER=yinyuan
MYSQL_PASSWORD=<自动生成>

# Redis 配置
REDIS_PASSWORD=<自动生成>

# MongoDB 配置
MONGO_ROOT_USERNAME=aiuser
MONGO_ROOT_PASSWORD=<自动生成>
MONGO_DATABASE=device_control
MONGO_USER=aiuser
MONGO_PASSWORD=<自动生成>

# JWT 密钥
JWT_SECRET=<自动生成>

# 激活码主密钥
ACTIVATION_MASTER_SECRET=<自动生成>
```

**重要**: 部署后请妥善保管 `.env` 文件，建议备份到安全位置。

### 修改配置

如果需要修改配置：

```bash
# 编辑 .env 文件
vi .env

# 修改后重启服务
docker-compose restart
```

### 连接池配置（长连接/短连接）

#### MySQL 连接池（HikariCP）

配置文件: `docker-compose.yml`

```yaml
SPRING_DATASOURCE_HIKARI_MAXIMUM_POOL_SIZE: 20      # 最大连接数
SPRING_DATASOURCE_HIKARI_MINIMUM_IDLE: 5           # 最小空闲连接
SPRING_DATASOURCE_HIKARI_CONNECTION_TIMEOUT: 30000  # 连接超时（毫秒）
SPRING_DATASOURCE_HIKARI_IDLE_TIMEOUT: 600000       # 空闲连接超时（10分钟）
SPRING_DATASOURCE_HIKARI_MAX_LIFETIME: 1800000      # 连接最大生命周期（30分钟）
SPRING_DATASOURCE_HIKARI_KEEPALIVE_TIME: 300000    # Keepalive 时间（5分钟）
```

**说明**:
- `idle-timeout`: 空闲连接在 10 分钟后关闭（短连接行为）
- `max-lifetime`: 连接最多存活 30 分钟（长连接）
- `keepalive-time`: 每 5 分钟发送 keepalive 保持连接

#### Redis 连接池（Lettuce）

```yaml
SPRING_DATA_REDIS_LETTUCE_POOL_MAX_ACTIVE: 20   # 最大连接数
SPRING_DATA_REDIS_LETTUCE_POOL_MAX_IDLE: 10     # 最大空闲连接
SPRING_DATA_REDIS_LETTUCE_POOL_MIN_IDLE: 5      # 最小空闲连接
SPRING_DATA_REDIS_LETTUCE_POOL_MAX_WAIT: 2000ms # 最大等待时间
```

Redis 配置（redis.conf）:
```yaml
--tcp-keepalive 60    # TCP keepalive（秒）
--timeout 300         # 客户端超时（秒）
```

---

## 🛠️ 服务管理

### 查看服务状态

```bash
docker-compose ps
```

### 查看日志

```bash
# 查看所有服务日志
docker-compose logs -f

# 查看特定服务日志
docker-compose logs -f app
docker-compose logs -f mysql
docker-compose logs -f redis
docker-compose logs -f mongodb
docker-compose logs -f nginx
```

### 重启服务

```bash
# 重启所有服务
docker-compose restart

# 重启特定服务
docker-compose restart app
```

### 停止服务

```bash
# 停止所有服务（保留数据）
docker-compose stop

# 停止并删除容器（保留数据卷）
docker-compose down

# 停止并删除所有（包括数据卷，危险！）
docker-compose down -v
```

### 更新服务

```bash
# 1. 拉取最新代码
git pull

# 2. 重新构建镜像
docker-compose build --no-cache app

# 3. 重启服务
docker-compose up -d
```

---

## 🔒 安全加固

### 1. 修改默认密码

部署后立即修改 `.env` 文件中的密码：

```bash
vi .env
# 修改所有 ChangeMe_ 开头的密码
```

### 2. 防火墙配置

```bash
# 开放必要端口
firewall-cmd --permanent --add-port=9999/tcp
firewall-cmd --permanent --add-port=10001/tcp
firewall-cmd --permanent --add-port=10002/tcp
firewall-cmd --permanent --add-port=10003/tcp
firewall-cmd --permanent --add-port=10004/tcp

# 限制数据库端口访问（仅本地）
# MySQL、Redis、MongoDB 端口不对外开放

# 重载防火墙
firewall-cmd --reload
```

### 3. 数据库安全

#### MySQL

```bash
# 进入 MySQL 容器
docker exec -it ai-device-mysql mysql -uroot -p

# 创建只读用户（如果需要）
CREATE USER 'readonly'@'%' IDENTIFIED BY 'strong_password';
GRANT SELECT ON ai_device_control.* TO 'readonly'@'%';
FLUSH PRIVILEGES;
```

#### Redis

Redis 已配置密码保护，密码在 `.env` 文件中。

#### MongoDB

MongoDB 已启用认证，用户名和密码在 `.env` 文件中。

### 4. 定期备份

```bash
# 创建备份脚本
cat > /opt/backup.sh << 'EOF'
#!/bin/bash
BACKUP_DIR="/opt/backups"
DATE=$(date +%Y%m%d_%H%M%S)

mkdir -p $BACKUP_DIR

# 备份 MySQL
docker exec ai-device-mysql mysqldump -uroot -p$MYSQL_ROOT_PASSWORD ai_device_control > $BACKUP_DIR/mysql_$DATE.sql

# 备份 MongoDB
docker exec ai-device-mongodb mongodump --archive --gzip > $BACKUP_DIR/mongodb_$DATE.archive.gz

# 删除 7 天前的备份
find $BACKUP_DIR -type f -mtime +7 -delete
EOF

chmod +x /opt/backup.sh

# 添加到 crontab（每天凌晨 2 点备份）
echo "0 2 * * * /opt/backup.sh" | crontab -
```

---

## 🔍 故障排查

### 1. 服务无法启动

```bash
# 查看服务状态
docker-compose ps

# 查看错误日志
docker-compose logs app

# 检查端口占用
netstat -tlnp | grep 9999
```

### 2. 数据库连接失败

```bash
# 检查数据库容器状态
docker-compose ps mysql redis mongodb

# 测试 MySQL 连接
docker exec -it ai-device-mysql mysql -uroot -p

# 测试 Redis 连接
docker exec -it ai-device-redis redis-cli -a $REDIS_PASSWORD ping

# 测试 MongoDB 连接
docker exec -it ai-device-mongodb mongosh -u aiuser -p
```

### 3. 应用无法访问

```bash
# 检查应用健康状态
curl http://localhost:9999/actuator/health

# 检查 Nginx 配置
docker exec -it ai-device-nginx nginx -t

# 查看 Nginx 日志
docker-compose logs nginx
```

### 4. 内存不足

```bash
# 查看容器资源使用
docker stats

# 调整 Java 内存参数（在 docker-compose.yml 中）
JAVA_OPTS: >-
  -Xms256m
  -Xmx512m
```

### 5. 磁盘空间不足

```bash
# 清理未使用的镜像
docker system prune -a

# 清理未使用的数据卷
docker volume prune
```

---

## ✅ 验证清单

部署完成后，请按以下清单验证：

### 基础服务

- [ ] Docker 和 Docker Compose 已安装
- [ ] 所有容器正常运行 (`docker-compose ps`)
- [ ] `.env` 文件已创建且密码已修改

### 数据库服务

- [ ] MySQL 容器运行正常
- [ ] Redis 容器运行正常
- [ ] MongoDB 容器运行正常
- [ ] 可以连接到数据库

### 应用服务

- [ ] Spring Boot 应用容器运行正常
- [ ] 应用健康检查通过: `curl http://localhost:9999/actuator/health`
- [ ] API 可以访问: `curl http://localhost:9999/api/...`

### Web 服务

- [ ] 总代理后台可访问: `http://171.80.4.72:10001`
- [ ] 代理后台可访问: `http://171.80.4.72:10002`
- [ ] 文件服务可访问: `http://171.80.4.72:10003`
- [ ] 软件更新服务可访问: `http://171.80.4.72:10004`

### 安全验证

- [ ] 数据库密码已修改为强密码
- [ ] Redis 密码已设置
- [ ] JWT 密钥已修改
- [ ] 防火墙已配置
- [ ] `.env` 文件权限已设置（建议 600）

### 功能验证

- [ ] 用户注册功能正常
- [ ] 用户登录功能正常
- [ ] 设备绑定功能正常
- [ ] 文件上传功能正常
- [ ] WebSocket 连接正常

---

## 📞 支持

如遇到问题，请：

1. 查看日志: `docker-compose logs -f`
2. 检查服务状态: `docker-compose ps`
3. 查看本文档的故障排查部分
4. 联系技术支持

---

## 📄 许可证

[您的许可证信息]

---

**最后更新**: 2025-01-XX
