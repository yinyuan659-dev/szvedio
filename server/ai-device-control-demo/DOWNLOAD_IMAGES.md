# Docker 镜像下载地址

## 镜像下载链接（Docker Hub 官方）

### 方法1：使用 docker save 命令（在能访问 Docker Hub 的机器上）

如果你有另一台能访问 Docker Hub 的机器（比如本地 Windows 或另一台服务器），可以：

```bash
# 拉取镜像
docker pull mysql:8.0
docker pull redis:7-alpine
docker pull mongo:7.0
docker pull nginx:alpine
docker pull eclipse-temurin:17-jre-alpine

# 保存为 tar 文件
docker save mysql:8.0 -o mysql-8.0.tar
docker save redis:7-alpine -o redis-7-alpine.tar
docker save mongo:7.0 -o mongo-7.0.tar
docker save nginx:alpine -o nginx-alpine.tar
docker save eclipse-temurin:17-jre-alpine -o eclipse-temurin-17-jre-alpine.tar
```

### 方法2：直接下载链接（如果支持）

Docker Hub 不提供直接下载链接，但可以使用以下方式：

1. 使用 Docker Desktop（Windows/Mac）
2. 使用另一台能访问 Docker Hub 的服务器
3. 使用代理或 VPN

### 方法3：使用镜像导出工具

如果有另一台能访问 Docker Hub 的 Linux 机器：

```bash
# 一次性保存所有镜像
docker pull mysql:8.0 redis:7-alpine mongo:7.0 nginx:alpine eclipse-temurin:17-jre-alpine
docker save mysql:8.0 redis:7-alpine mongo:7.0 nginx:alpine eclipse-temurin:17-jre-alpine -o all-images.tar
```

## 上传到服务器

将下载的 tar 文件上传到服务器的 `/opt/yql/` 目录：
- mysql-8.0.tar
- redis-7-alpine.tar
- mongo-7.0.tar
- nginx-alpine.tar
- eclipse-temurin-17-jre-alpine.tar

或者如果是一个文件：
- all-images.tar

## 在服务器上加载镜像

```bash
cd /opt/yql

# 如果是一个文件
docker load -i all-images.tar

# 如果是多个文件
docker load -i mysql-8.0.tar
docker load -i redis-7-alpine.tar
docker load -i mongo-7.0.tar
docker load -i nginx-alpine.tar
docker load -i eclipse-temurin-17-jre-alpine.tar

# 验证
docker images
```
