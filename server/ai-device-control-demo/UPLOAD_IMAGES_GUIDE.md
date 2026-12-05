# Docker 镜像下载和上传指南

## 步骤1：在能访问 Docker Hub 的机器上下载镜像

### 方法1：在本地 Windows 上（使用 Docker Desktop）

1. **安装 Docker Desktop**（如果还没有）
   - 下载地址：https://www.docker.com/products/docker-desktop

2. **打开 PowerShell 或 CMD**，执行以下命令：

```powershell
# 拉取所有需要的镜像
docker pull mysql:8.0
docker pull redis:7-alpine
docker pull mongo:7.0
docker pull nginx:alpine
docker pull eclipse-temurin:17-jre-alpine

# 保存为单个 tar 文件（推荐，方便上传）
docker save mysql:8.0 redis:7-alpine mongo:7.0 nginx:alpine eclipse-temurin:17-jre-alpine -o all-images.tar

# 或者保存为多个文件
docker save mysql:8.0 -o mysql-8.0.tar
docker save redis:7-alpine -o redis-7-alpine.tar
docker save mongo:7.0 -o mongo-7.0.tar
docker save nginx:alpine -o nginx-alpine.tar
docker save eclipse-temurin:17-jre-alpine -o eclipse-temurin-17-jre-alpine.tar
```

3. **文件位置**
   - 文件会保存在当前目录（通常是 `C:\Users\你的用户名\`）
   - 单个文件：`all-images.tar`（约 1-2GB）
   - 多个文件：`mysql-8.0.tar`, `redis-7-alpine.tar` 等

### 方法2：在另一台能访问 Docker Hub 的 Linux 服务器上

```bash
# 拉取镜像
docker pull mysql:8.0 redis:7-alpine mongo:7.0 nginx:alpine eclipse-temurin:17-jre-alpine

# 保存为单个文件
docker save mysql:8.0 redis:7-alpine mongo:7.0 nginx:alpine eclipse-temurin:17-jre-alpine -o all-images.tar

# 或者保存为多个文件
docker save mysql:8.0 -o mysql-8.0.tar
docker save redis:7-alpine -o redis-7-alpine.tar
docker save mongo:7.0 -o mongo-7.0.tar
docker save nginx:alpine -o nginx-alpine.tar
docker save eclipse-temurin:17-jre-alpine -o eclipse-temurin-17-jre-alpine.tar
```

---

## 步骤2：上传镜像文件到服务器

### 使用 HexHub 上传

1. **打开 HexHub**，连接到服务器
2. **上传文件到 `/opt/yql/` 目录**：
   - 如果是一个文件：上传 `all-images.tar`
   - 如果是多个文件：上传所有 `.tar` 文件

### 文件命名要求

脚本会自动识别以下文件名：
- `all-images.tar`（单个合并文件，推荐）
- `mysql-8.0.tar`
- `redis-7-alpine.tar`
- `mongo-7.0.tar`
- `nginx-alpine.tar`
- `eclipse-temurin-17-jre-alpine.tar`

---

## 步骤3：在服务器上运行部署脚本

```bash
cd /opt/yql
./quick-deploy.sh
```

脚本会自动：
1. 检测镜像文件
2. 自动加载镜像
3. 启动所有服务

---

## 文件大小参考

- `mysql-8.0.tar`: 约 400-500MB
- `redis-7-alpine.tar`: 约 30-50MB
- `mongo-7.0.tar`: 约 300-400MB
- `nginx-alpine.tar`: 约 20-30MB
- `eclipse-temurin-17-jre-alpine.tar`: 约 200-300MB
- `all-images.tar`（合并）: 约 1-1.5GB

---

## 验证镜像是否加载成功

上传并运行脚本后，可以验证：

```bash
docker images | grep -E "mysql|redis|mongo|nginx|eclipse-temurin"
```

应该能看到 5 个镜像。

---

## 注意事项

1. **文件大小**：单个合并文件约 1-2GB，上传可能需要一些时间
2. **磁盘空间**：确保服务器有足够的磁盘空间（至少 5GB）
3. **网络**：如果上传很慢，可以分多个文件上传，脚本会逐个加载

---

## 快速命令总结

### Windows 上（PowerShell）

```powershell
# 拉取并保存
docker pull mysql:8.0 redis:7-alpine mongo:7.0 nginx:alpine eclipse-temurin:17-jre-alpine
docker save mysql:8.0 redis:7-alpine mongo:7.0 nginx:alpine eclipse-temurin:17-jre-alpine -o all-images.tar
```

### Linux 上

```bash
# 拉取并保存
docker pull mysql:8.0 redis:7-alpine mongo:7.0 nginx:alpine eclipse-temurin:17-jre-alpine
docker save mysql:8.0 redis:7-alpine mongo:7.0 nginx:alpine eclipse-temurin:17-jre-alpine -o all-images.tar
```

### 服务器上

```bash
# 上传文件后，运行部署脚本
cd /opt/yql
./quick-deploy.sh
```
