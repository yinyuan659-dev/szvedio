# SRS 流媒体服务器安装说明

## 📋 准备工作

### 1. 下载 SRS 安装包

**方式一：从官网下载**
```bash
# SRS 6.0.48 版本
wget https://github.com/ossrs/srs/releases/download/v6.0.48/srs-6.0.48.tar.gz
```

**方式二：本地下载后上传**
- 下载 `srs-6.0.48.tar.gz` 到本地
- 上传到服务器的 `/usr/local/src/srs/` 目录

### 2. 准备文件

需要上传到服务器的文件：
- ✅ `install-srs.sh` - 安装脚本
- ✅ `srs-start.sh` - 启动脚本
- ✅ `srs-stop.sh` - 停止脚本
- ✅ `srs-6.0.48.tar.gz` - SRS 安装包（或源码目录）

---

## 🚀 安装步骤

### 1. 上传文件到服务器

```bash
# 创建目录
mkdir -p /opt/srs-install
cd /opt/srs-install

# 上传以下文件：
# - install-srs.sh
# - srs-start.sh
# - srs-stop.sh
# - srs-6.0.48.tar.gz（或源码目录）
```

### 2. 添加执行权限

```bash
chmod +x install-srs.sh srs-start.sh srs-stop.sh
```

### 3. 准备安装包

**如果上传的是 tar.gz 文件：**
```bash
# 将安装包移动到安装目录
mkdir -p /usr/local/src/srs
mv srs-6.0.48.tar.gz /usr/local/src/srs/
```

**如果上传的是源码目录：**
```bash
# 将源码目录移动到安装目录
mkdir -p /usr/local/src/srs
mv srs-trunk /usr/local/src/srs/trunk
```

### 4. 执行安装

```bash
cd /opt/srs-install
./install-srs.sh
```

**安装过程：**
- ✅ 安装依赖（gcc, make, git 等）
- ✅ 编译 SRS
- ✅ 创建配置文件
- ✅ 创建 systemd 服务
- ✅ 创建管理脚本

---

## 🔧 配置文件说明

配置文件位置：`/usr/local/src/srs/trunk/conf/srs.conf`

**配置的端口：**
- **RTMP**: 1935（推流/拉流）
- **HTTP API**: 1985（管理接口）
- **HTTP Server**: 7001（静态文件服务）
- **WebRTC**: 7999（WebRTC 推流）

**服务器 IP**: `8.162.11.163`（已自动配置）

---

## 🎮 使用管理脚本

### 启动 SRS

```bash
# 方式一：使用脚本
./srs-start.sh

# 方式二：使用 systemd
systemctl start srs

# 方式三：使用全局命令
/usr/local/bin/srs-start.sh
```

### 停止 SRS

```bash
# 方式一：使用脚本
./srs-stop.sh

# 方式二：使用 systemd
systemctl stop srs

# 方式三：使用全局命令
/usr/local/bin/srs-stop.sh
```

### 查看状态

```bash
# 查看 systemd 状态
systemctl status srs

# 查看进程
ps aux | grep srs

# 查看端口
netstat -tlnp | grep -E "1935|1985|7001|7999"
```

### 查看日志

```bash
# 实时查看日志
tail -f /usr/local/src/srs/trunk/objs/srs.log

# 查看最后 100 行
tail -n 100 /usr/local/src/srs/trunk/objs/srs.log
```

---

## ✅ 验证安装

### 1. 检查版本

```bash
# 通过 API 查询
curl http://localhost:1985/api/v1/versions

# 应该返回：
# {"code":0,"data":{"major":6,"minor":0,"revision":48,"version":"6.0.48"}}
```

### 2. 检查端口

```bash
# 检查所有端口是否监听
netstat -tlnp | grep -E "1935|1985|7001|7999"
```

### 3. 测试推流

```bash
# 使用 ffmpeg 测试推流
ffmpeg -re -i test.mp4 -c copy -f flv rtmp://8.162.11.163:1935/live/test
```

---

## 📝 服务访问地址

- **RTMP 推流**: `rtmp://8.162.11.163:1935/live/stream`
- **RTMP 拉流**: `rtmp://8.162.11.163:1935/live/stream`
- **HTTP API**: `http://8.162.11.163:1985/api/v1/versions`
- **HTTP Server**: `http://8.162.11.163:7001`
- **WebRTC**: `rtc://8.162.11.163:7999/live/stream`

---

## 🔥 常用命令

```bash
# 启动服务
./srs-start.sh

# 停止服务
./srs-stop.sh

# 重启服务
./srs-stop.sh && ./srs-start.sh

# 查看日志
tail -f /usr/local/src/srs/trunk/objs/srs.log

# 查看状态
systemctl status srs

# 查看版本
curl http://localhost:1985/api/v1/versions

# 查看端口
netstat -tlnp | grep srs
```

---

## ⚠️ 注意事项

1. **防火墙配置**
   - 确保开放端口：1935, 1985, 7001, 7999
   ```bash
   firewall-cmd --permanent --add-port=1935/tcp
   firewall-cmd --permanent --add-port=1985/tcp
   firewall-cmd --permanent --add-port=7001/tcp
   firewall-cmd --permanent --add-port=7999/tcp
   firewall-cmd --reload
   ```

2. **阿里云安全组**
   - 在阿里云控制台开放以上端口

3. **配置文件修改**
   - 配置文件位置：`/usr/local/src/srs/trunk/conf/srs.conf`
   - 修改后需要重启服务：`./srs-stop.sh && ./srs-start.sh`

4. **日志文件**
   - 日志位置：`/usr/local/src/srs/trunk/objs/srs.log`
   - 定期清理日志文件，避免占用过多磁盘空间

---

## 🐛 故障排查

### 问题1：启动失败

```bash
# 查看日志
tail -f /usr/local/src/srs/trunk/objs/srs.log

# 检查配置文件
cat /usr/local/src/srs/trunk/conf/srs.conf

# 检查端口占用
netstat -tlnp | grep -E "1935|1985|7001|7999"
```

### 问题2：端口被占用

```bash
# 查找占用端口的进程
lsof -i :1935
lsof -i :1985

# 停止占用进程
kill -9 <PID>
```

### 问题3：编译失败

```bash
# 检查依赖是否安装
yum install -y gcc gcc-c++ make git

# 重新编译
cd /usr/local/src/srs/trunk
make clean
./configure
make -j$(nproc)
```

---

## 📞 相关文件

- **安装脚本**: `install-srs.sh`
- **启动脚本**: `srs-start.sh`
- **停止脚本**: `srs-stop.sh`
- **配置文件**: `/usr/local/src/srs/trunk/conf/srs.conf`
- **日志文件**: `/usr/local/src/srs/trunk/objs/srs.log`
- **PID 文件**: `/usr/local/src/srs/trunk/objs/srs.pid`

---

**安装完成！🎉**
