# 手动拉取 Docker 镜像（国内服务器）

## 问题
即使配置了镜像加速器，Docker Compose 可能还是从 Docker Hub 拉取，导致超时。

## 解决方案：手动拉取镜像

### 方法1：使用国内镜像源手动拉取

```bash
# 1. 先尝试从国内镜像源拉取
docker pull registry.cn-hangzhou.aliyuncs.com/library/mysql:8.0
docker pull registry.cn-hangzhou.aliyuncs.com/library/redis:7-alpine
docker pull registry.cn-hangzhou.aliyuncs.com/library/mongo:7.0
docker pull registry.cn-hangzhou.aliyuncs.com/library/nginx:alpine
docker pull registry.cn-hangzhou.aliyuncs.com/library/eclipse-temurin:17-jre-alpine

# 2. 给镜像打标签（让 docker-compose 识别）
docker tag registry.cn-hangzhou.aliyuncs.com/library/mysql:8.0 mysql:8.0
docker tag registry.cn-hangzhou.aliyuncs.com/library/redis:7-alpine redis:7-alpine
docker tag registry.cn-hangzhou.aliyuncs.com/library/mongo:7.0 mongo:7.0
docker tag registry.cn-hangzhou.aliyuncs.com/library/nginx:alpine nginx:alpine
docker tag registry.cn-hangzhou.aliyuncs.com/library/eclipse-temurin:17-jre-alpine eclipse-temurin:17-jre-alpine
```

### 方法2：直接拉取（使用已配置的镜像加速器）

```bash
# 直接拉取，使用已配置的镜像加速器
docker pull mysql:8.0
docker pull redis:7-alpine
docker pull mongo:7.0
docker pull nginx:alpine
docker pull eclipse-temurin:17-jre-alpine
```

### 方法3：修改 docker-compose.yml 使用国内镜像

如果上面方法都不行，可以修改 docker-compose.yml 中的镜像地址。

## 拉取完成后

重新运行部署脚本：

```bash
cd /opt/yql
./quick-deploy.sh
```
