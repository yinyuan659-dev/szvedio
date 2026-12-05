# 修复 Docker 网络连接问题

## 问题诊断

镜像加速器配置了但还是无法连接，可能是：
1. Docker 服务没有完全重启
2. 配置格式有问题
3. 网络连接问题

## 解决方案

### 步骤1：检查当前配置

```bash
cat /etc/docker/daemon.json
```

### 步骤2：重新配置镜像加速器（使用更可靠的配置）

```bash
# 备份原配置
cp /etc/docker/daemon.json /etc/docker/daemon.json.bak

# 重新创建配置（使用更多镜像源）
cat > /etc/docker/daemon.json <<EOF
{
  "registry-mirrors": [
    "https://docker.mirrors.ustc.edu.cn",
    "https://hub-mirror.c.163.com",
    "https://mirror.baidubce.com",
    "https://dockerhub.azk8s.cn",
    "https://reg-mirror.qiniu.com"
  ],
  "log-driver": "json-file",
  "log-opts": {
    "max-size": "10m",
    "max-file": "3"
  }
}
EOF

# 重启 Docker
systemctl daemon-reload
systemctl restart docker

# 等待几秒让服务完全启动
sleep 5

# 验证配置
docker info | grep -A 10 "Registry Mirrors"
```

### 步骤3：测试连接

```bash
docker pull hello-world
```

### 步骤4：如果还是失败，检查网络

```bash
# 测试网络连接
ping -c 3 docker.mirrors.ustc.edu.cn
ping -c 3 registry-1.docker.io

# 检查 DNS
nslookup registry-1.docker.io
```

### 步骤5：如果网络正常但镜像加速器不工作

可以尝试直接修改 docker-compose.yml，使用国内镜像仓库的镜像。
