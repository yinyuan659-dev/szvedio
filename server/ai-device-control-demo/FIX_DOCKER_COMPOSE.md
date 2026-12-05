# 解决 Docker Compose 安装问题

## 问题原因
- Python 3.6 版本较旧
- `cryptography` 新版本需要 Rust 编译工具
- pip 依赖安装失败

## 解决方案：直接下载二进制文件（推荐）

在服务器上执行以下命令：

```bash
# 1. 下载 Docker Compose 二进制文件（最新版本）
curl -L "https://github.com/docker/compose/releases/latest/download/docker-compose-linux-x86_64" -o /usr/local/bin/docker-compose

# 2. 添加执行权限
chmod +x /usr/local/bin/docker-compose

# 3. 创建软链接（可选，方便使用）
ln -sf /usr/local/bin/docker-compose /usr/bin/docker-compose

# 4. 验证安装
docker-compose --version
```

如果上面的命令失败（网络问题），可以尝试：

```bash
# 使用特定版本（v2.24.5）
curl -L "https://github.com/docker/compose/releases/download/v2.24.5/docker-compose-linux-x86_64" -o /usr/local/bin/docker-compose
chmod +x /usr/local/bin/docker-compose
ln -sf /usr/local/bin/docker-compose /usr/bin/docker-compose
docker-compose --version
```

## 如果还是失败（使用国内镜像）

```bash
# 使用国内镜像下载
curl -L "https://get.daocloud.io/docker/compose/releases/download/v2.24.5/docker-compose-linux-x86_64" -o /usr/local/bin/docker-compose
chmod +x /usr/local/bin/docker-compose
ln -sf /usr/local/bin/docker-compose /usr/bin/docker-compose
docker-compose --version
```

## 验证安装

运行以下命令验证：

```bash
docker --version
docker-compose --version
```

如果两个命令都显示版本号，说明安装成功！

## 安装完成后

回到部署目录运行部署脚本：

```bash
cd /opt/yql
./quick-deploy.sh
```
