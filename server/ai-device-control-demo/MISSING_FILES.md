# 缺少文件检查清单

## 📋 当前已上传文件

- ✅ `app.jar`
- ✅ `docker-compose.yml`
- ✅ `env.example`
- ✅ `quick-deploy.sh`

---

## ⚠️ 还缺少的文件

### 必需文件（1个）

1. **`ip2region.xdb`** ⚠️ **必需**
   - 位置: 项目 `src/main/resources/ip2region.xdb`
   - 用途: IP 位置查询数据库
   - 影响: 如果没有，应用可能无法正常查询IP位置，但可以继续运行
   - 操作: 从项目 `src/main/resources/` 目录复制并上传

### 可选文件（脚本会自动创建）

以下文件如果不上传，脚本会自动创建最小配置：

2. **`docker/nginx/nginx.conf`** - 可选
   - 脚本会自动创建最小配置

3. **`docker/nginx/conf.d/default.conf`** - 可选
   - 脚本会自动创建最小配置

4. **`docker/mysql/init.sql`** - 可选
   - 脚本会自动创建空文件

---

## 🚀 两种部署方案

### 方案 1: 立即部署（推荐）

即使缺少 `ip2region.xdb`，也可以先部署，脚本会提示但允许继续：

```bash
cd /opt/yql

# 创建目录
mkdir -p docker/nginx/conf.d docker/mysql

# 运行部署
chmod +x quick-deploy.sh
./quick-deploy.sh
```

脚本会：
- ✅ 自动创建 Nginx 配置
- ✅ 自动创建 MySQL 初始化脚本
- ⚠️ 提示缺少 ip2region.xdb，但允许继续

### 方案 2: 完整上传后部署

先上传 `ip2region.xdb`，然后部署：

1. 从项目 `src/main/resources/ip2region.xdb` 复制文件
2. 使用 HexHub 上传到 `/opt/yql` 目录
3. 运行部署脚本

---

## 📤 上传 ip2region.xdb 文件

### 在 Windows 本地

```powershell
# 找到文件位置
Get-Item src\main\resources\ip2region.xdb

# 文件路径应该是：
# D:\soft\end\wode\ai-device-control-demo\src\main\resources\ip2region.xdb
```

### 使用 HexHub 上传

1. 在 HexHub 中找到项目目录
2. 进入 `src/main/resources/` 目录
3. 找到 `ip2region.xdb` 文件
4. 拖拽上传到服务器 `/opt/yql` 目录

---

## ✅ 快速检查命令

在服务器上执行：

```bash
cd /opt/yql

# 检查当前文件
ls -la

# 检查 ip2region.xdb
ls -lh ip2region.xdb

# 如果不存在，创建目录（脚本需要）
mkdir -p docker/nginx/conf.d docker/mysql
```

---

## 🎯 建议操作

### 立即部署（推荐）

即使缺少 `ip2region.xdb`，也可以先部署：

```bash
cd /opt/yql
mkdir -p docker/nginx/conf.d docker/mysql
chmod +x quick-deploy.sh
./quick-deploy.sh
```

部署完成后，再上传 `ip2region.xdb` 并重启应用：

```bash
# 上传 ip2region.xdb 后
docker-compose restart app
```

---

## 📝 文件清单总结

### 必需文件（部署前）

- ✅ app.jar
- ✅ docker-compose.yml
- ✅ env.example
- ✅ quick-deploy.sh
- ⚠️ ip2region.xdb（可选，但建议上传）

### 自动创建的文件

- docker/nginx/nginx.conf（脚本自动创建）
- docker/nginx/conf.d/default.conf（脚本自动创建）
- docker/mysql/init.sql（脚本自动创建空文件）

---

**结论**: 可以立即部署，`ip2region.xdb` 可以后续补充！
