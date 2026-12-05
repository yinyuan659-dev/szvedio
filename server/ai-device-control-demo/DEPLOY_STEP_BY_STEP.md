# 部署步骤 - 已上传 app.jar

## 📋 当前状态

- ✅ app.jar 已上传到 `/opt/yql` 目录
- ⏭️ 需要上传其他必要文件
- ⏭️ 运行部署脚本

---

## 🚀 部署步骤

### 步骤 1: 检查当前文件

```bash
cd /opt/yql
ls -la
```

应该看到 `app.jar` 文件。

### 步骤 2: 上传其他必要文件

使用 HexHub 拖拽上传以下文件到 `/opt/yql` 目录：

**必需文件**:
- ✅ `app.jar` (已上传)
- ⏭️ `docker-compose.yml`
- ⏭️ `quick-deploy.sh`
- ⏭️ `env.example`
- ⏭️ `ip2region.xdb` (从 `src/main/resources/` 目录)

**可选文件** (如果需要自定义配置):
- `docker/nginx/nginx.conf`
- `docker/nginx/conf.d/default.conf`
- `docker/mysql/init.sql`

### 步骤 3: 创建必要目录

```bash
cd /opt/yql
mkdir -p docker/nginx/conf.d docker/mysql www/admin www/agent www/soft
```

### 步骤 4: 上传 Nginx 配置文件（如果还没上传）

如果已上传 `docker/nginx/conf.d/default.conf`，跳过此步。

### 步骤 5: 给脚本执行权限

```bash
chmod +x quick-deploy.sh
```

### 步骤 6: 运行部署脚本

```bash
./quick-deploy.sh
```

脚本会自动：
- ✅ 检查 Docker 环境
- ✅ 生成强密码（64位）
- ✅ 创建 `.env` 文件
- ✅ 启动所有服务

### 步骤 7: 等待部署完成

部署过程约 2-5 分钟，等待所有服务启动。

### 步骤 8: 检查服务状态

```bash
docker-compose ps
```

所有服务应该显示 `Up` 状态。

### 步骤 9: 查看日志（如有问题）

```bash
# 查看所有服务日志
docker-compose logs -f

# 查看应用日志
docker-compose logs -f app
```

---

## ✅ 验证部署

### 测试应用健康检查

```bash
curl http://localhost:9999/actuator/health
```

应该返回：`{"status":"UP"}`

### 浏览器访问

- 总代理后台: http://8.162.11.163:10001
- 代理后台: http://8.162.11.163:10002
- 文件服务: http://8.162.11.163:10003
- 软件更新: http://8.162.11.163:10004

---

## 🔧 如果遇到问题

### 问题 1: 缺少文件

**错误**: `docker-compose.yml: No such file or directory`

**解决**: 确保所有必需文件都已上传

### 问题 2: Docker 未安装

**错误**: `docker: command not found`

**解决**: 需要先安装 Docker 和 Docker Compose

### 问题 3: 端口被占用

**错误**: `port is already allocated`

**解决**: 
```bash
# 检查端口占用
netstat -tlnp | grep 9999

# 停止占用端口的服务
docker-compose down
```

---

## 📝 快速命令参考

```bash
# 进入项目目录
cd /opt/yql

# 检查文件
ls -la

# 运行部署
chmod +x quick-deploy.sh
./quick-deploy.sh

# 查看服务状态
docker-compose ps

# 查看日志
docker-compose logs -f

# 停止服务
docker-compose down

# 重启服务
docker-compose restart
```

---

**最后更新**: 2025-01-XX
