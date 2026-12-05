# CentOS 8.2 安装 Docker 和 Docker Compose 指南

## 一、安装 Docker

### 1. 卸载旧版本（如果有）
```bash
sudo yum remove docker \
                  docker-client \
                  docker-client-latest \
                  docker-common \
                  docker-latest \
                  docker-latest-logrotate \
                  docker-logrotate \
                  docker-engine
```

### 2. 安装必要的工具
```bash
yum install -y yum-utils device-mapper-persistent-data lvm2
```

### 3. 添加 Docker 官方仓库
```bash
yum-config-manager --add-repo https://download.docker.com/linux/centos/docker-ce.repo
```

### 4. 安装 Docker Engine
```bash
yum install -y docker-ce docker-ce-cli containerd.io docker-buildx-plugin docker-compose-plugin
```

### 5. 启动 Docker 服务
```bash
systemctl start docker
systemctl enable docker
```

### 6. 验证 Docker 安装
```bash
docker --version
docker run hello-world
```

---

## 二、安装 Docker Compose（独立版本）

如果上面的 `docker-compose-plugin` 安装失败，可以安装独立的 Docker Compose：

### 方法1：使用 pip 安装（推荐）
```bash
# 安装 pip（如果没有）
yum install -y python3-pip

# 安装 Docker Compose
pip3 install docker-compose
```

### 方法2：直接下载二进制文件
```bash
# 下载最新版本的 Docker Compose
curl -L "https://github.com/docker/compose/releases/latest/download/docker-compose-$(uname -s)-$(uname -m)" -o /usr/local/bin/docker-compose

# 添加执行权限
chmod +x /usr/local/bin/docker-compose

# 创建软链接（可选）
ln -s /usr/local/bin/docker-compose /usr/bin/docker-compose
```

### 验证 Docker Compose 安装
```bash
docker-compose --version
```

---

## 三、配置 Docker（可选但推荐）

### 1. 配置 Docker 镜像加速（国内服务器推荐）
```bash
mkdir -p /etc/docker
cat > /etc/docker/daemon.json <<EOF
{
  "registry-mirrors": [
    "https://docker.mirrors.ustc.edu.cn",
    "https://hub-mirror.c.163.com"
  ]
}
EOF

# 重启 Docker
systemctl daemon-reload
systemctl restart docker
```

### 2. 配置 Docker 日志大小限制（防止日志过大）
编辑 `/etc/docker/daemon.json`，添加：
```json
{
  "log-driver": "json-file",
  "log-opts": {
    "max-size": "10m",
    "max-file": "3"
  }
}
```

然后重启：
```bash
systemctl restart docker
```

---

## 四、常见问题解决

### 问题1：CentOS 8 仓库不可用
如果遇到仓库不可用的问题，可以使用阿里云镜像：

```bash
# 备份原仓库配置
mv /etc/yum.repos.d/CentOS-Base.repo /etc/yum.repos.d/CentOS-Base.repo.backup

# 下载阿里云镜像配置
curl -o /etc/yum.repos.d/CentOS-Base.repo https://mirrors.aliyun.com/repo/Centos-vault-8.5.2111.repo

# 清理并重建缓存
yum clean all
yum makecache
```

### 问题2：Docker 仓库连接失败
如果 Docker 官方仓库连接失败，可以使用阿里云镜像：

```bash
yum-config-manager --add-repo https://mirrors.aliyun.com/docker-ce/linux/centos/docker-ce.repo
```

### 问题3：containerd.io 版本冲突
如果遇到 containerd.io 版本冲突，可以尝试：

```bash
# 先安装 containerd.io
yum install -y https://download.docker.com/linux/centos/8/x86_64/stable/Packages/containerd.io-1.6.9-3.1.el8.x86_64.rpm

# 再安装其他组件
yum install -y docker-ce docker-ce-cli
```

---

## 五、快速安装脚本（一键安装）

将以下内容保存为 `install-docker.sh`，然后运行：

```bash
#!/bin/bash

echo "开始安装 Docker..."

# 卸载旧版本
yum remove -y docker docker-client docker-client-latest docker-common docker-latest docker-latest-logrotate docker-logrotate docker-engine 2>/dev/null

# 安装必要工具
yum install -y yum-utils device-mapper-persistent-data lvm2

# 添加 Docker 仓库（使用阿里云镜像）
yum-config-manager --add-repo https://mirrors.aliyun.com/docker-ce/linux/centos/docker-ce.repo

# 安装 Docker
yum install -y docker-ce docker-ce-cli containerd.io

# 启动 Docker
systemctl start docker
systemctl enable docker

# 安装 Docker Compose（使用 pip）
yum install -y python3-pip
pip3 install docker-compose -i https://pypi.tuna.tsinghua.edu.cn/simple

# 验证安装
echo ""
echo "Docker 版本:"
docker --version

echo ""
echo "Docker Compose 版本:"
docker-compose --version

echo ""
echo "Docker 安装完成！"
```

---

## 六、验证安装

运行以下命令验证：

```bash
# 检查 Docker 版本
docker --version

# 检查 Docker Compose 版本
docker-compose --version

# 检查 Docker 服务状态
systemctl status docker

# 测试 Docker（运行 hello-world）
docker run hello-world
```

如果所有命令都成功执行，说明安装完成！

---

## 七、安装完成后

安装完成后，回到 `/opt/yql` 目录，运行部署脚本：

```bash
cd /opt/yql
./quick-deploy.sh
```
