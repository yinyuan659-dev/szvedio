# Windows 本地部署到 CentOS 8.2 服务器指南

## 📋 前置准备

### Windows 本地需要安装的工具

1. **Git** (可选，用于克隆代码)
   - 下载: https://git-scm.com/download/win
   - 或使用 GitHub Desktop

2. **WinSCP** 或 **FileZilla** (用于文件传输)
   - WinSCP: https://winscp.net/eng/download.php
   - FileZilla: https://filezilla-project.org/download.php?type=client

3. **PuTTY** 或 **Windows Terminal** (用于 SSH 连接)
   - PuTTY: https://www.putty.org/
   - Windows Terminal: Windows 10/11 自带

4. **7-Zip** (用于压缩文件，可选)
   - 下载: https://www.7-zip.org/

---

## 🚀 部署步骤

### 方法一：使用 WinSCP + PuTTY（推荐）

#### 步骤 1: 准备项目文件

在 Windows 本地：

```powershell
# 1. 进入项目目录
cd D:\soft\end\wode\ai-device-control-demo

# 2. 确保所有文件都在（检查关键文件）
dir Dockerfile
dir docker-compose.yml
dir deploy.sh
dir .env.example
```

#### 步骤 2: 打包项目文件

**选项 A: 使用 PowerShell 压缩**

```powershell
# 在项目根目录执行
Compress-Archive -Path * -DestinationPath ai-device-control-demo.zip -Force
```

**选项 B: 使用 7-Zip**

1. 右键点击项目文件夹
2. 选择 "7-Zip" -> "添加到压缩包..."
3. 压缩格式选择 "zip"
4. 点击确定

#### 步骤 3: 上传文件到服务器

**使用 WinSCP:**

1. 打开 WinSCP
2. 新建会话，填写服务器信息：
   ```
   文件协议: SFTP
   主机名: 8.162.11.163
   端口: 22
   用户名: root
   密码: [你的服务器密码]
   ```
3. 点击"登录"
4. 左侧窗口：选择本地的 `ai-device-control-demo.zip`
5. 右侧窗口：进入 `/opt` 目录
6. 拖拽 zip 文件到右侧，或右键 -> 上传

**使用 FileZilla:**

1. 打开 FileZilla
2. 顶部输入：
   ```
   主机: sftp://8.162.11.163
   用户名: root
   密码: [你的服务器密码]
   端口: 22
   ```
3. 点击"快速连接"
4. 左侧：本地文件，找到 zip 文件
5. 右侧：远程目录，进入 `/opt`
6. 拖拽 zip 文件上传

#### 步骤 4: 连接服务器并解压

**使用 PuTTY:**

1. 打开 PuTTY
2. 填写：
   ```
   Host Name: 8.162.11.163
   Port: 22
   Connection type: SSH
   ```
3. 点击 "Open"
4. 输入用户名: `root`
5. 输入密码（输入时不会显示，直接输入后回车）

**使用 Windows Terminal (推荐):**

```powershell
# 直接 SSH 连接
ssh root@8.162.11.163
```

#### 步骤 5: 在服务器上解压和部署

```bash
# 1. 进入 /opt 目录
cd /opt

# 2. 解压文件
unzip ai-device-control-demo.zip -d ai-device-control-demo
# 如果没有 unzip，先安装: yum install -y unzip

# 或使用 tar (如果压缩为 tar.gz)
# tar -xzf ai-device-control-demo.tar.gz

# 3. 进入项目目录
cd ai-device-control-demo

# 4. 给脚本执行权限
chmod +x deploy.sh

# 5. 运行部署脚本
./deploy.sh
```

---

### 方法二：使用 Git（如果代码在 Git 仓库）

#### 步骤 1: 在服务器上克隆代码

```bash
# SSH 连接到服务器
ssh root@8.162.11.163

# 安装 Git（如果没有）
yum install -y git

# 克隆项目
cd /opt
git clone <your-repo-url> ai-device-control-demo
cd ai-device-control-demo

# 运行部署脚本
chmod +x deploy.sh
./deploy.sh
```

---

### 方法三：使用 VS Code Remote SSH（推荐给开发者）

#### 步骤 1: 安装 VS Code 扩展

1. 打开 VS Code
2. 安装扩展: "Remote - SSH"
3. 安装扩展: "Remote - SSH: Editing Configuration Files"

#### 步骤 2: 连接服务器

1. 按 `F1` 或 `Ctrl+Shift+P`
2. 输入: "Remote-SSH: Connect to Host"
3. 选择 "Add New SSH Host"
4. 输入: `root@8.162.11.163`
5. 选择配置文件位置（默认即可）
6. 点击连接

#### 步骤 3: 上传文件

1. 在 VS Code 中打开项目文件夹
2. 右键项目根目录 -> "Upload..."
3. 选择要上传的文件/文件夹
4. 或直接拖拽文件到 VS Code 文件浏览器

#### 步骤 4: 在 VS Code 终端中运行

```bash
# 在 VS Code 的集成终端中
cd /opt/ai-device-control-demo
chmod +x deploy.sh
./deploy.sh
```

---

## 📝 详细操作示例

### 完整流程（WinSCP + PuTTY）

#### 1. Windows 本地操作

```powershell
# PowerShell 中执行
cd D:\soft\end\wode\ai-device-control-demo

# 检查文件
ls Dockerfile, docker-compose.yml, deploy.sh, .env.example

# 压缩（排除不必要的文件）
Compress-Archive -Path * -DestinationPath ..\ai-device-control-demo.zip -Force
```

#### 2. 使用 WinSCP 上传

1. 打开 WinSCP
2. 登录服务器 (8.162.11.163)
3. 左侧：找到 `ai-device-control-demo.zip`
4. 右侧：进入 `/opt`
5. 拖拽上传

#### 3. 使用 PuTTY 连接

1. 打开 PuTTY，连接 8.162.11.163
2. 登录后执行：

```bash
# 检查文件是否上传成功
ls -lh /opt/ai-device-control-demo.zip

# 解压
cd /opt
unzip -q ai-device-control-demo.zip -d ai-device-control-demo

# 如果提示没有 unzip，先安装
# yum install -y unzip

# 进入项目目录
cd ai-device-control-demo

# 查看文件
ls -la

# 给脚本执行权限
chmod +x deploy.sh

# 运行部署脚本
./deploy.sh
```

---

## 🔧 常见问题解决

### 问题 1: 无法连接服务器

**检查项：**
- [ ] 服务器 IP 是否正确: 8.162.11.163
- [ ] 安全组是否开放 22 端口
- [ ] 你的 IP (171.217.75.48) 是否在白名单中
- [ ] 服务器是否运行中

**测试连接：**
```powershell
# Windows PowerShell 中测试
Test-NetConnection -ComputerName 8.162.11.163 -Port 22
```

### 问题 2: 上传文件失败

**解决方案：**
- 检查磁盘空间: `df -h`
- 检查权限: 确保 `/opt` 目录可写
- 尝试使用 SFTP 而不是 FTP

### 问题 3: 解压失败

```bash
# 安装 unzip
yum install -y unzip

# 或使用 tar
yum install -y tar
```

### 问题 4: 脚本执行失败

```bash
# 检查脚本权限
ls -l deploy.sh

# 如果没有执行权限
chmod +x deploy.sh

# 检查脚本格式（Windows 换行符问题）
file deploy.sh

# 如果是 DOS 格式，转换
yum install -y dos2unix
dos2unix deploy.sh
```

### 问题 5: Docker 安装失败

```bash
# 手动安装 Docker（如果脚本失败）
yum install -y yum-utils
yum-config-manager --add-repo https://download.docker.com/linux/centos/docker-ce.repo
yum install -y docker-ce docker-ce-cli containerd.io
systemctl start docker
systemctl enable docker
```

---

## 📋 部署检查清单

### Windows 本地准备

- [ ] 项目文件完整（Dockerfile, docker-compose.yml, deploy.sh 等）
- [ ] 已安装 WinSCP 或 FileZilla
- [ ] 已安装 PuTTY 或 Windows Terminal
- [ ] 已压缩项目文件

### 服务器连接

- [ ] 可以 SSH 连接到服务器
- [ ] 文件已上传到服务器
- [ ] 文件已解压到 `/opt/ai-device-control-demo`

### 部署执行

- [ ] `deploy.sh` 脚本有执行权限
- [ ] 脚本运行无错误
- [ ] 所有 Docker 容器启动成功
- [ ] 服务可以访问

### 验证服务

   - [ ] API 服务: `http://8.162.11.163:9999/actuator/health`
   - [ ] 总代理后台: `http://8.162.11.163:10001`
   - [ ] 代理后台: `http://8.162.11.163:10002`
   - [ ] 文件服务: `http://8.162.11.163:10003`
   - [ ] 软件更新: `http://8.162.11.163:10004`

---

## 🎯 快速命令参考

### Windows PowerShell

```powershell
# 压缩项目
Compress-Archive -Path * -DestinationPath ..\ai-device-control-demo.zip -Force

# 测试服务器连接
Test-NetConnection -ComputerName 8.162.11.163 -Port 22

# SSH 连接（Windows 10/11）
ssh root@8.162.11.163
```

### Linux 服务器

```bash
# 解压文件
unzip ai-device-control-demo.zip -d ai-device-control-demo

# 进入项目目录
cd /opt/ai-device-control-demo

# 运行部署
chmod +x deploy.sh && ./deploy.sh

# 查看服务状态
docker-compose ps

# 查看日志
docker-compose logs -f
```

---

## 💡 推荐工作流程

### 第一次部署

1. **Windows 本地**: 压缩项目文件
2. **WinSCP**: 上传 zip 到服务器 `/opt`
3. **PuTTY**: SSH 连接服务器
4. **服务器**: 解压、运行部署脚本
5. **验证**: 检查所有服务是否正常

### 后续更新

1. **Windows 本地**: 修改代码
2. **Git**: 提交并推送到仓库（如果使用 Git）
3. **服务器**: `git pull` 或重新上传文件
4. **服务器**: `docker-compose build && docker-compose up -d`

---

## 📞 需要帮助？

如果遇到问题：

1. 查看部署日志: `docker-compose logs -f`
2. 检查服务状态: `docker-compose ps`
3. 查看本文档的"常见问题解决"部分
4. 查看 `DEPLOY.md` 获取更多信息

---

**最后更新**: 2025-01-XX
