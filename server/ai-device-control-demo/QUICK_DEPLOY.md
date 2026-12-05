# 快速部署文档 - JAR 文件一键部署

## 📋 概述

本部署方案适用于已打包的 JAR 文件，使用 Docker Compose 一键部署所有服务。

**特点**:
- ✅ 只需上传 JAR 文件
- ✅ 自动生成强密码（64位）
- ✅ 一键启动所有服务
- ✅ 支持数据库和 Redis 远程连接（强密码保护）

---

## 🚀 快速开始

### 前置要求

1. **服务器**: CentOS 8.2，已安装 Docker 和 Docker Compose
2. **本地**: IntelliJ IDEA（用于打包）
3. **工具**: HexHub（SSH 连接和文件传输）

---

## 📦 步骤 1: 在 IDEA 中打包 JAR

### 1.1 打开项目

在 IntelliJ IDEA 中打开项目

### 1.2 打包 JAR

**方法一: 使用 Maven 打包**

1. 打开右侧 `Maven` 工具窗口
2. 展开项目 → `Lifecycle`
3. 双击 `package`
4. 等待打包完成

**方法二: 使用 IDEA 构建**

1. 菜单: `Build` → `Build Project`
2. 菜单: `Build` → `Build Artifacts` → `Build`

### 1.3 找到打包文件

打包完成后，JAR 文件位置：
```
target/ai-device-control-demo-0.1.0.jar
```

### 1.4 重命名 JAR 文件

将 JAR 文件重命名为 `app.jar`（方便部署）

---

## 📤 步骤 2: 上传文件到服务器

### 2.1 使用 HexHub 连接服务器

1. 打开 HexHub
2. 新建 SSH 连接：
   - 主机: `8.162.11.163`
   - 端口: `22`
   - 用户名: `root`
   - 密码: [你的服务器密码]
3. 连接成功

### 2.2 创建项目目录

在服务器上创建部署目录：

```bash
mkdir -p /opt/ai-device-control-demo
cd /opt/ai-device-control-demo
```

### 2.3 上传必要文件

使用 HexHub 拖拽上传以下文件到 `/opt/ai-device-control-demo`：

**必需文件**:
- ✅ `app.jar` (重命名后的 JAR 文件)
- ✅ `docker-compose.yml`
- ✅ `quick-deploy.sh`
- ✅ `env.example`
- ✅ `ip2region.xdb` (从 `src/main/resources/` 目录)

**可选文件** (如果需要自定义配置):
- `docker/nginx/nginx.conf`
- `docker/nginx/conf.d/default.conf`
- `docker/mysql/init.sql`

---

## 🔧 步骤 3: 运行部署脚本

### 3.1 给脚本执行权限

```bash
cd /opt/ai-device-control-demo
chmod +x quick-deploy.sh
```

### 3.2 运行部署脚本

```bash
./quick-deploy.sh
```

脚本会自动：
1. ✅ 检查 Docker 环境
2. ✅ 检查 JAR 文件
3. ✅ 生成强密码（64位）
4. ✅ 创建 `.env` 配置文件
5. ✅ 创建必要目录
6. ✅ 启动所有服务

### 3.3 等待部署完成

部署过程约 2-5 分钟，等待所有服务启动完成。

---

## 🔒 步骤 4: 配置阿里云安全组

### 4.1 登录阿里云控制台

1. 登录阿里云控制台
2. 进入 **云服务器 ECS** → **网络与安全** → **安全组**

### 4.2 添加入站规则

选择你的安全组，添加以下规则：

#### 必需开放的端口（公网访问）

| 端口 | 协议 | 授权对象 | 说明 |
|------|------|----------|------|
| 9999 | TCP | 0.0.0.0/0 | 应用API服务 |
| 10001 | TCP | 0.0.0.0/0 | 总代理后台 |
| 10002 | TCP | 0.0.0.0/0 | 代理后台 |
| 10003 | TCP | 0.0.0.0/0 | 文件服务 |
| 10004 | TCP | 0.0.0.0/0 | 软件更新服务 |

#### 数据库端口（建议仅内网或白名单）

| 端口 | 协议 | 授权对象 | 说明 |
|------|------|----------|------|
| 3306 | TCP | 你的IP/32 或 内网 | MySQL（如需远程连接） |
| 5733 | TCP | 你的IP/32 或 内网 | Redis（如需远程连接） |
| 27017 | TCP | 你的IP/32 或 内网 | MongoDB（如需远程连接） |

**安全建议**:
- 数据库端口建议只允许你的 IP 访问（白名单）
- 或使用内网 IP 访问（更安全）

---

## ✅ 步骤 5: 验证部署

### 5.1 检查服务状态

```bash
cd /opt/ai-device-control-demo
docker-compose ps
```

所有服务应该显示 `Up` 状态。

### 5.2 查看日志

```bash
# 查看所有服务日志
docker-compose logs -f

# 查看应用日志
docker-compose logs -f app

# 查看数据库日志
docker-compose logs -f mysql
```

### 5.3 测试服务

#### 测试应用健康检查

```bash
curl http://localhost:9999/actuator/health
```

应该返回：
```json
{"status":"UP"}
```

#### 测试 Web 服务

在浏览器中访问：

- 总代理后台: http://8.162.11.163:10001
- 代理后台: http://8.162.11.163:10002
- 文件服务: http://8.162.11.163:10003
- 软件更新: http://8.162.11.163:10004

---

## 🔐 密码管理

### 查看生成的密码

```bash
cat /opt/ai-device-control-demo/.env
```

**重要**: 
- 密码已自动生成（64位强密码）
- 请妥善保管 `.env` 文件
- 建议备份到安全位置

### 密码说明

| 密码类型 | 变量名 | 说明 |
|----------|--------|------|
| MySQL Root | `MYSQL_ROOT_PASSWORD` | MySQL root 用户密码 |
| MySQL 用户 | `MYSQL_PASSWORD` | 应用数据库用户密码 |
| Redis | `REDIS_PASSWORD` | Redis 访问密码 |
| MongoDB Root | `MONGO_ROOT_PASSWORD` | MongoDB root 用户密码 |
| MongoDB 用户 | `MONGO_PASSWORD` | 应用数据库用户密码 |
| JWT 密钥 | `JWT_SECRET` | JWT Token 签名密钥 |
| 激活码密钥 | `ACTIVATION_MASTER_SECRET` | 激活码生成密钥 |

---

## 🛠️ 常用命令

### 服务管理

```bash
# 查看服务状态
docker-compose ps

# 启动服务
docker-compose up -d

# 停止服务
docker-compose stop

# 重启服务
docker-compose restart

# 停止并删除容器
docker-compose down

# 查看日志
docker-compose logs -f [服务名]
```

### 更新应用

```bash
# 1. 停止应用
docker-compose stop app

# 2. 上传新的 app.jar（替换旧文件）

# 3. 重启应用
docker-compose start app

# 或重新构建
docker-compose up -d app
```

### 数据库连接

#### MySQL 连接

```bash
# 进入 MySQL 容器
docker exec -it ai-device-mysql mysql -uroot -p

# 或从外部连接（需要安全组开放端口）
mysql -h 8.162.11.163 -P 3306 -u root -p
```

#### Redis 连接

```bash
# 进入 Redis 容器
docker exec -it ai-device-redis redis-cli -a $REDIS_PASSWORD

# 或从外部连接（需要安全组开放端口）
redis-cli -h 8.162.11.163 -p 5733 -a <密码>
```

#### MongoDB 连接

```bash
# 进入 MongoDB 容器
docker exec -it ai-device-mongodb mongosh -u aiuser -p

# 或从外部连接（需要安全组开放端口）
mongosh "mongodb://aiuser:<密码>@8.162.11.163:27017/device_control?authSource=admin"
```

---

## 📁 目录结构

部署后的目录结构：

```
/opt/ai-device-control-demo/
├── app.jar                    # 应用 JAR 文件
├── docker-compose.yml        # Docker 编排配置
├── quick-deploy.sh           # 部署脚本
├── .env                      # 环境变量（自动生成，包含密码）
├── env.example               # 环境变量模板
├── ip2region.xdb            # IP 位置数据库
├── uploads/                  # 文件上传目录
├── logs/                     # 应用日志目录
├── www/                      # Web 前端文件
│   ├── admin/               # 总代理后台
│   ├── agent/               # 代理后台
│   └── soft/                # 软件更新文件
└── docker/                   # Docker 配置文件
    ├── nginx/
    └── mysql/
```

---

## 🔍 故障排查

### 问题 1: JAR 文件不存在

**错误**: `app.jar 文件不存在！`

**解决**:
```bash
# 检查文件是否存在
ls -lh app.jar

# 如果文件名称不同，重命名
mv ai-device-control-demo-0.1.0.jar app.jar
```

### 问题 2: 服务启动失败

**查看日志**:
```bash
docker-compose logs app
docker-compose logs mysql
docker-compose logs redis
```

**常见原因**:
- 端口被占用
- 内存不足
- 配置文件错误

### 问题 3: 数据库连接失败

**检查**:
```bash
# 检查数据库容器状态
docker-compose ps mysql

# 检查数据库日志
docker-compose logs mysql

# 测试连接
docker exec -it ai-device-mysql mysql -uroot -p
```

### 问题 4: 无法访问服务

**检查**:
1. 服务是否运行: `docker-compose ps`
2. 端口是否开放: `netstat -tlnp | grep 9999`
3. 防火墙是否允许: `firewall-cmd --list-ports`
4. 安全组是否配置正确

---

## 📝 部署检查清单

### 部署前

- [ ] IDEA 已打包 JAR 文件
- [ ] JAR 文件已重命名为 `app.jar`
- [ ] HexHub 已连接服务器
- [ ] 所有文件已上传到服务器

### 部署中

- [ ] 运行 `quick-deploy.sh` 脚本
- [ ] 脚本执行无错误
- [ ] 所有服务启动成功

### 部署后

- [ ] 所有服务状态为 `Up`
- [ ] 应用健康检查通过
- [ ] Web 服务可以访问
- [ ] 阿里云安全组已配置
- [ ] `.env` 文件已备份

---

## 🎯 快速命令参考

```bash
# 进入项目目录
cd /opt/ai-device-control-demo

# 运行部署
./quick-deploy.sh

# 查看服务状态
docker-compose ps

# 查看日志
docker-compose logs -f

# 重启服务
docker-compose restart

# 停止服务
docker-compose down
```

---

## 📞 需要帮助？

如遇到问题：

1. 查看日志: `docker-compose logs -f`
2. 检查服务状态: `docker-compose ps`
3. 查看本文档的"故障排查"部分

---

**最后更新**: 2025-01-XX
