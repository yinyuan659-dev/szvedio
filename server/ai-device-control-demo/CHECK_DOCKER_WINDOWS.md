# 检查 Docker Desktop 安装和启动

## 问题
Docker 命令无法识别，说明 Docker Desktop 可能：
1. 没有安装
2. 已安装但未启动
3. 已安装但未添加到 PATH

## 检查步骤

### 步骤1：检查 Docker Desktop 是否安装

1. **查看已安装程序**
   - 按 `Win + R`，输入 `appwiz.cpl`，回车
   - 在列表中找到 "Docker Desktop"

2. **或者检查安装目录**
   - 通常安装在：`C:\Program Files\Docker\Docker\`
   - 检查该目录是否存在

### 步骤2：检查 Docker Desktop 是否运行

1. **查看任务栏**
   - 右下角系统托盘是否有 Docker 图标（鲸鱼图标）
   - 如果有，右键点击，选择 "Settings" 或 "Open Dashboard"

2. **查看任务管理器**
   - 按 `Ctrl + Shift + Esc` 打开任务管理器
   - 查看是否有 "Docker Desktop" 进程

### 步骤3：启动 Docker Desktop

如果已安装但未运行：
1. 按 `Win` 键，搜索 "Docker Desktop"
2. 点击启动
3. 等待 Docker Desktop 完全启动（任务栏图标不再闪烁）

### 步骤4：验证 Docker 是否可用

在 PowerShell 中执行：
```powershell
docker --version
docker info
```

如果显示版本信息，说明 Docker 已就绪。

## 如果没有安装 Docker Desktop

### 下载和安装

1. **下载 Docker Desktop**
   - 访问：https://www.docker.com/products/docker-desktop
   - 点击 "Download for Windows"
   - 下载安装程序（约 500MB）

2. **安装步骤**
   - 运行下载的安装程序
   - 按照向导完成安装
   - 安装完成后重启电脑（如果需要）

3. **首次启动**
   - 启动 Docker Desktop
   - 接受服务条款
   - 等待 Docker 引擎启动完成

4. **验证安装**
   ```powershell
   docker --version
   docker run hello-world
   ```

## 常见问题

### 问题1：Docker Desktop 启动失败
- 确保已启用虚拟化（在 BIOS 中）
- 确保 Windows 功能中启用了 WSL 2
- 检查是否有杀毒软件阻止

### 问题2：Docker 命令找不到
- 重启 PowerShell 或电脑
- 检查环境变量 PATH 中是否包含 Docker 路径
- 重新安装 Docker Desktop

### 问题3：需要管理员权限
- 右键 Docker Desktop，选择"以管理员身份运行"
