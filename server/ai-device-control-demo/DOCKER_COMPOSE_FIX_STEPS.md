# Docker Compose 无限循环问题 - 快速修复步骤

## 问题症状
```
/bin/bash: warning: shell level (1000) too high, resetting to 1
```

---

## 修复步骤

### 1. 诊断问题
```bash
file /usr/bin/docker
```
如果显示 `Bourne-Again shell script`，说明被覆盖了。

### 2. 重新安装恢复
```bash
yum reinstall docker-ce-cli -y
```

### 3. 验证恢复成功
```bash
file /usr/bin/docker
docker --version
docker compose version
```

### 4. 创建 docker-compose 兼容命令
```bash
cat > /usr/local/bin/docker-compose << 'EOF'
#!/bin/bash
/usr/bin/docker compose "$@"
EOF
chmod +x /usr/local/bin/docker-compose
```

### 5. 验证
```bash
docker-compose --version
```

---

## 一键复制版

```bash
# 修复并创建兼容命令
yum reinstall docker-ce-cli -y
cat > /usr/local/bin/docker-compose << 'EOF'
#!/bin/bash
/usr/bin/docker compose "$@"
EOF
chmod +x /usr/local/bin/docker-compose
docker --version
docker compose version
docker-compose --version
```
