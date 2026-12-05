# 下一步操作指南

## 📋 当前状态

- ✅ `app.jar` - 已上传
- ✅ `docker-compose.yml` - 已上传
- ⏭️ 还需要上传其他文件

---

## 📤 步骤 1: 上传剩余必需文件

使用 HexHub 拖拽上传以下文件到 `/opt/yql` 目录：

### 必需文件

1. **`quick-deploy.sh`** - 部署脚本
2. **`env.example`** - 环境变量模板
3. **`ip2region.xdb`** - IP 位置数据库（从项目 `src/main/resources/` 目录）

### 可选文件（如果需要自定义配置）

4. **`docker/nginx/nginx.conf`** - Nginx 主配置
5. **`docker/nginx/conf.d/default.conf`** - Nginx 站点配置
6. **`docker/mysql/init.sql`** - MySQL 初始化脚本

---

## 🔧 步骤 2: 在服务器上创建目录结构

上传文件后，在服务器上执行：

```bash
cd /opt/yql

# 创建必要的目录
mkdir -p docker/nginx/conf.d docker/mysql www/admin www/agent www/soft uploads logs

# 检查文件
ls -la
```

---

## 🚀 步骤 3: 运行部署脚本

```bash
# 给脚本执行权限
chmod +x quick-deploy.sh

# 运行部署脚本
./quick-deploy.sh
```

脚本会自动：
- ✅ 检查 Docker 环境
- ✅ 生成强密码（64位）
- ✅ 创建 `.env` 文件
- ✅ 启动所有服务

---

## ⏱️ 步骤 4: 等待部署完成

部署过程约 2-5 分钟，等待所有服务启动。

---

## ✅ 步骤 5: 检查服务状态

```bash
# 查看服务状态
docker-compose ps

# 应该看到所有服务都是 Up 状态
```

---

## 🔍 步骤 6: 验证部署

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

## 📝 如果缺少文件

如果某些文件未上传，可以：

### 方案 1: 手动创建最小配置

如果 Nginx 配置文件未上传，可以创建最小配置：

```bash
# 创建 Nginx 配置目录
mkdir -p docker/nginx/conf.d

# 创建最小 Nginx 配置（如果需要）
cat > docker/nginx/nginx.conf << 'EOF'
user nginx;
worker_processes auto;
events {
    worker_connections 1024;
}
http {
    include /etc/nginx/conf.d/*.conf;
}
EOF
```

### 方案 2: 继续上传文件

使用 HexHub 继续上传剩余文件。

---

## 🆘 常见问题

### 问题 1: ip2region.xdb 文件找不到

**解决**: 从项目 `src/main/resources/ip2region.xdb` 复制并上传

### 问题 2: 缺少 Nginx 配置

**解决**: 可以暂时跳过，应用服务仍可正常运行（端口 9999）

### 问题 3: Docker 未安装

**解决**: 部署脚本会自动检测，如果未安装会提示

---

## 🎯 快速命令

```bash
# 进入目录
cd /opt/yql

# 检查文件
ls -la

# 创建目录
mkdir -p docker/nginx/conf.d docker/mysql www/admin www/agent www/soft uploads logs

# 运行部署
chmod +x quick-deploy.sh && ./quick-deploy.sh

# 查看状态
docker-compose ps

# 查看日志
docker-compose logs -f
```

---

**准备好后，上传剩余文件并运行部署脚本！** 🚀
