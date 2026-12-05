# 拉取 Docker 镜像的正确方法

## 方法1：直接拉取（使用已配置的镜像加速器）

虽然配置了镜像加速器，但可能需要等待一下生效，或者直接拉取：

```bash
# 直接拉取，应该会使用已配置的镜像加速器
docker pull mysql:8.0
docker pull redis:7-alpine
docker pull mongo:7.0
docker pull nginx:alpine
docker pull eclipse-temurin:17-jre-alpine
```

## 方法2：使用 DaoCloud 镜像（如果方法1慢）

```bash
# 使用 DaoCloud 镜像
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
```

## 方法3：逐个拉取，看哪个快

先测试一个镜像的速度：

```bash
# 测试拉取一个镜像
time docker pull mysql:8.0
```

如果速度可以接受，继续拉取其他的。

## 方法4：检查网络和镜像加速器

```bash
# 检查 Docker 配置
cat /etc/docker/daemon.json

# 测试镜像加速器是否工作
docker pull hello-world
```

如果 hello-world 能拉取成功，说明镜像加速器工作正常。
