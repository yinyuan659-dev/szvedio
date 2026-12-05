# Windows 本地部署指南

## 🚀 快速开始

### 方式一：使用上传脚本（最简单）

1. **双击运行** `upload-to-server.bat`
2. 输入服务器密码
3. 等待上传完成
4. 使用 PuTTY 连接服务器执行部署

### 方式二：手动上传（推荐）

#### 步骤 1: 压缩项目文件

在项目根目录打开 PowerShell：

```powershell
Compress-Archive -Path * -DestinationPath ..\ai-device-control-demo.zip -Force
```

#### 步骤 2: 使用 WinSCP 上传

1. 打开 WinSCP
2. 新建会话：
   - 主机名: `8.162.11.163`
   - 用户名: `root`
   - 密码: [你的服务器密码]
3. 登录后，左侧选择本地的 `ai-device-control-demo.zip`
4. 右侧进入 `/opt` 目录
5. 拖拽上传文件

#### 步骤 3: 连接服务器并部署

使用 PuTTY 或 Windows Terminal：

```bash
# 连接服务器
ssh root@8.162.11.163

# 解压文件
cd /opt
unzip ai-device-control-demo.zip -d ai-device-control-demo

# 进入项目目录
cd ai-device-control-demo

# 运行部署脚本
chmod +x deploy.sh
./deploy.sh
```

---

## 📦 需要安装的工具

- **WinSCP**: https://winscp.net/eng/download.php
- **PuTTY**: https://www.putty.org/
- 或使用 **Windows Terminal** (Windows 10/11 自带)

---

## 📖 详细文档

查看 `DEPLOY_WINDOWS_TO_CENTOS.md` 获取完整部署指南。

---

## ⚠️ 注意事项

1. 确保服务器安全组已开放端口
2. 确保你的 IP (171.217.75.48) 在白名单中
3. 上传前检查文件完整性
4. 部署后妥善保管 `.env` 文件中的密码

---

## 🔍 验证部署

部署完成后，访问以下地址验证：

- API 服务: http://8.162.11.163:9999/actuator/health
- 总代理后台: http://8.162.11.163:10001
- 代理后台: http://8.162.11.163:10002
- 文件服务: http://8.162.11.163:10003
- 软件更新: http://8.162.11.163:10004
