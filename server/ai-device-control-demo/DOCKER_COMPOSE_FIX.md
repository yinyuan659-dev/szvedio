# Docker Compose 安装问题修复文档

## 问题描述

在 CentOS 8 服务器上安装 Docker 后，执行 `docker-compose --version` 或 `docker compose version` 时出现以下错误：

```
/bin/bash: warning: shell level (1000) too high, resetting to 1
```

## 问题原因

在尝试创建 `docker-compose` 兼容脚本时，**误将 `/usr/bin/docker` 二进制文件覆盖成了 shell 脚本**：

```bash
# 错误的文件内容（被覆盖后）
#!/bin/bash
docker compose "$@"
```

这导致了无限递归：
1. 执行 `docker compose` 
2. 调用 `/usr/bin/docker` 
3. `/usr/bin/docker` 是脚本，又调用 `docker compose`
4. 无限循环...

## 诊断方法

```bash
# 检查 docker 是什么类型的文件
file /usr/bin/docker

# 正常应该显示：
# /usr/bin/docker: ELF 64-bit LSB shared object...

# 如果显示：
# /usr/bin/docker: Bourne-Again shell script, ASCII text executable
# 说明被覆盖成脚本了！

# 查看文件内容
head -5 /usr/bin/docker
```

## 解决方案

### 方法：重新安装 docker-ce-cli

```bash
# 重新安装 docker-ce-cli 包，恢复 /usr/bin/docker 二进制文件
yum reinstall docker-ce-cli -y

# 验证恢复正常
file /usr/bin/docker
# 应显示：ELF 64-bit LSB shared object...

docker --version
# 应显示：Docker version 26.1.3, build b72abbb

docker compose version
# 应显示：Docker Compose version v2.27.0
```

## 正确创建 docker-compose 兼容命令

新版 Docker 使用 `docker compose`（空格），如果脚本需要 `docker-compose`（横杠），正确的创建方式：

```bash
# 确保 /usr/bin/docker 是正常的二进制文件
file /usr/bin/docker

# 创建兼容脚本到 /usr/local/bin（不是 /usr/bin）
cat > /usr/local/bin/docker-compose << 'EOF'
#!/bin/bash
/usr/bin/docker compose "$@"
EOF

# 添加执行权限
chmod +x /usr/local/bin/docker-compose

# 验证
docker-compose --version
```

**注意事项：**
- 脚本要放在 `/usr/local/bin/`，不要动 `/usr/bin/`
- 脚本里要用**完整路径** `/usr/bin/docker`，避免递归

## 预防措施

1. **不要修改 `/usr/bin/` 目录下的系统文件**
2. 自定义脚本放在 `/usr/local/bin/`
3. 创建脚本时使用完整路径调用命令
4. 修改前先备份：`cp /usr/bin/docker /usr/bin/docker.bak`

## 版本信息

- 系统：CentOS 8.2
- Docker：26.1.3
- Docker Compose：v2.27.0（作为 Docker 插件）

## 相关命令对比

| 旧版命令 | 新版命令 |
|---------|---------|
| `docker-compose up -d` | `docker compose up -d` |
| `docker-compose down` | `docker compose down` |
| `docker-compose ps` | `docker compose ps` |
| `docker-compose logs` | `docker compose logs` |

新版 Docker（20.10+）自带 compose 插件，使用空格而非横杠。

---

**修复完成后继续部署：**
```bash
cd /opt/yql
chmod +x *.sh
./quick-deploy.sh
```
