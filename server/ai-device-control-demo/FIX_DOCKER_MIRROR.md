# 配置 Docker 镜像加速器

## 问题
Docker 从 Docker Hub 下载镜像超时，需要配置国内镜像加速器。

## 解决方案

### 方法1：配置 Docker 镜像加速器（推荐）

```bash
# 1. 创建或编辑 Docker 配置文件
mkdir -p /etc/docker
cat > /etc/docker/daemon.json <<EOF
{
  "registry-mirrors": [
    "https://docker.mirrors.ustc.edu.cn",
    "https://hub-mirror.c.163.com",
    "https://mirror.baidubce.com"
  ],
  "log-driver": "json-file",
  "log-opts": {
    "max-size": "10m",
    "max-file": "3"
  }
}
EOF

# 2. 重启 Docker 服务
systemctl daemon-reload
systemctl restart docker

# 3. 验证配置
docker info | grep -A 10 "Registry Mirrors"
```

### 方法2：如果方法1失败，使用阿里云镜像加速器

1. 登录阿里云控制台：https://cr.console.aliyun.com/cn-hangzhou/instances/mirrors
2. 获取你的专属加速地址（格式：https://xxxxx.mirror.aliyuncs.com）
3. 配置：

```bash
mkdir -p /etc/docker
cat > /etc/docker/daemon.json <<EOF
{
  "registry-mirrors": [
    "https://xxxxx.mirror.aliyuncs.com"
  ]
}
EOF

systemctl daemon-reload
systemctl restart docker
```

### 方法3：手动拉取镜像（如果镜像加速器配置后还是慢）

```bash
# 拉取所有需要的镜像
docker pull eclipse-temurin:17-jre-alpine
docker pull mysql:8.0
docker pull redis:7-alpine
docker pull mongo:7.0
docker pull nginx:alpine

# 然后重新运行部署脚本
cd /opt/yql
./quick-deploy.sh
```

## 配置完成后

重新运行部署脚本：

```bash
cd /opt/yql
./quick-deploy.sh
```
