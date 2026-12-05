# Docker Compose 手动安装指南

## 下载链接

### 方法1：GitHub 官方（推荐，最新版本）
- **最新版本**: https://github.com/docker/compose/releases/latest/download/docker-compose-linux-x86_64
- **v2.24.5 版本**: https://github.com/docker/compose/releases/download/v2.24.5/docker-compose-linux-x86_64
- **v2.23.3 版本**: https://github.com/docker/compose/releases/download/v2.23.3/docker-compose-linux-x86_64

### 方法2：国内镜像（如果 GitHub 无法访问）
- **DaoCloud 镜像**: https://get.daocloud.io/docker/compose/releases/download/v2.24.5/docker-compose-linux-x86_64
- **阿里云镜像**: 暂无官方镜像，建议使用 DaoCloud

### 方法3：备用版本（如果最新版本有问题）
- **v2.20.2**: https://github.com/docker/compose/releases/download/v2.20.2/docker-compose-linux-x86_64
- **v2.18.1**: https://github.com/docker/compose/releases/download/v2.18.1/docker-compose-linux-x86_64

---

## 安装步骤

### 1. 在本地下载文件
选择一个链接，在浏览器中下载，文件名保存为：`docker-compose`

### 2. 上传到服务器
使用 HexHub 或其他工具，将 `docker-compose` 文件上传到服务器的 `/opt/yql/` 目录

### 3. 在服务器上执行安装命令

```bash
# 进入上传目录
cd /opt/yql

# 移动文件到系统目录
mv docker-compose /usr/local/bin/docker-compose

# 添加执行权限
chmod +x /usr/local/bin/docker-compose

# 创建软链接（方便使用）
ln -sf /usr/local/bin/docker-compose /usr/bin/docker-compose

# 验证安装
docker-compose --version
```

---

## 完整命令（复制粘贴）

```bash
cd /opt/yql && \
mv docker-compose /usr/local/bin/docker-compose && \
chmod +x /usr/local/bin/docker-compose && \
ln -sf /usr/local/bin/docker-compose /usr/bin/docker-compose && \
docker-compose --version
```

---

## 验证安装

运行以下命令确认：

```bash
docker --version
docker-compose --version
```

如果两个命令都显示版本号，说明安装成功！

---

## 安装完成后

回到部署目录运行部署脚本：

```bash
cd /opt/yql
./quick-deploy.sh
```

---

## 如果遇到权限问题

如果提示权限不足，使用 root 用户执行：

```bash
sudo mv docker-compose /usr/local/bin/docker-compose
sudo chmod +x /usr/local/bin/docker-compose
sudo ln -sf /usr/local/bin/docker-compose /usr/bin/docker-compose
```
