# Docker 镜像拉取最终解决方案

## 问题
镜像加速器已配置，但仍无法连接 Docker Hub。

## 解决方案：使用国内镜像仓库直接拉取

### 方法1：使用 DaoCloud 镜像（推荐）

```bash
# 拉取镜像
docker pull daocloud.io/library/mysql:8.0
docker pull daocloud.io/library/redis:7-alpine
docker pull daocloud.io/library/mongo:7.0
docker pull daocloud.io/library/nginx:alpine
docker pull daocloud.io/library/eclipse-temurin:17-jre-alpine

# 打标签
docker tag daocloud.io/library/mysql:8.0 mysql:8.0
docker tag daocloud.io/library/redis:7-alpine redis:7-alpine
docker tag daocloud.io/library/mongo:7.0 mongo:7.0
docker tag daocloud.io/library/nginx:alpine nginx:alpine
docker tag daocloud.io/library/eclipse-temurin:17-jre-alpine eclipse-temurin:17-jre-alpine

# 验证
docker images | grep -E "mysql|redis|mongo|nginx|eclipse-temurin"
```

### 方法2：修改 docker-compose.yml 直接使用国内镜像

如果方法1不行，可以修改 docker-compose.yml 中的镜像地址。

### 方法3：检查网络和 DNS

```bash
# 测试网络
ping -c 3 docker.mirrors.ustc.edu.cn
ping -c 3 daocloud.io

# 检查 DNS
nslookup registry-1.docker.io
nslookup daocloud.io
```
