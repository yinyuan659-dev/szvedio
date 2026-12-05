# 安装已上传的 Docker Compose

## 当前状态
- 文件已上传到：`/opt/yql/docker-compose-linux-x86_64`
- 需要安装到系统目录

## 安装命令（复制执行）

```bash
# 移动到系统目录并重命名
mv /opt/yql/docker-compose-linux-x86_64 /usr/local/bin/docker-compose

# 添加执行权限
chmod +x /usr/local/bin/docker-compose

# 创建软链接（方便使用）
ln -sf /usr/local/bin/docker-compose /usr/bin/docker-compose

# 验证安装
docker-compose --version
```

## 一键执行（复制粘贴）

```bash
mv /opt/yql/docker-compose-linux-x86_64 /usr/local/bin/docker-compose && chmod +x /usr/local/bin/docker-compose && ln -sf /usr/local/bin/docker-compose /usr/bin/docker-compose && docker-compose --version
```

## 验证安装

```bash
docker --version
docker-compose --version
```

如果两个命令都显示版本号，说明安装成功！

## 安装完成后

继续运行部署脚本：

```bash
cd /opt/yql
./quick-deploy.sh
```
