# 一键部署命令（可直接复制）

## 前提：已上传文件到 /opt/yql/
```
app.jar, ip2region.xdb, docker-compose.yml, env.example, 
all-images.tar, *.sh (6个脚本), www/admin/, www/agent/
```

---

## 完整部署命令

```bash
# 1. 进入目录并添加执行权限
cd /opt/yql
chmod +x *.sh

# 2. 安装 Docker
./install-docker.sh

# 3. 修复 docker-compose（安装后必须执行）
yum reinstall docker-ce-cli -y
cat > /usr/local/bin/docker-compose << 'EOF'
#!/bin/bash
/usr/bin/docker compose "$@"
EOF
chmod +x /usr/local/bin/docker-compose

# 4. 验证 Docker
docker --version
docker-compose --version

# 5. 一键部署
./quick-deploy.sh

# 6. 查看服务状态
docker-compose ps
```

---

## 一键复制版（合并命令）

```bash
cd /opt/yql && chmod +x *.sh && ./install-docker.sh && yum reinstall docker-ce-cli -y && cat > /usr/local/bin/docker-compose << 'EOF'
#!/bin/bash
/usr/bin/docker compose "$@"
EOF
chmod +x /usr/local/bin/docker-compose && ./quick-deploy.sh && docker-compose ps
```
