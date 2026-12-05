# JAR 文件打包指南

## 📦 使用 Maven 打包 JAR

### 方法一：使用 IntelliJ IDEA（推荐）

#### 步骤 1: 打开 Maven 工具窗口

1. 在 IDEA 右侧找到 **Maven** 工具窗口
2. 如果没有，点击菜单：`View` → `Tool Windows` → `Maven`

#### 步骤 2: 执行打包

1. 在 Maven 工具窗口中，展开项目名称
2. 展开 `Lifecycle`
3. 双击 `package`
4. 等待打包完成

#### 步骤 3: 查看打包结果

打包完成后，JAR 文件位置：
```
target/ai-device-control-demo-0.1.0.jar
```

#### 步骤 4: 重命名 JAR 文件

将 JAR 文件重命名为 `app.jar`（方便部署）：

**Windows PowerShell**:
```powershell
cd target
Copy-Item ai-device-control-demo-0.1.0.jar app.jar
```

**或手动重命名**:
- 右键文件 → 重命名 → `app.jar`

---

### 方法二：使用命令行

#### Windows PowerShell

```powershell
# 进入项目目录
cd D:\soft\end\wode\ai-device-control-demo

# 执行 Maven 打包
mvn clean package -DskipTests

# 打包完成后，重命名文件
cd target
Copy-Item ai-device-control-demo-0.1.0.jar app.jar
```

#### Linux/Mac

```bash
# 进入项目目录
cd /path/to/ai-device-control-demo

# 执行 Maven 打包
mvn clean package -DskipTests

# 打包完成后，重命名文件
cd target
cp ai-device-control-demo-0.1.0.jar app.jar
```

---

## ✅ 打包检查清单

打包完成后，检查以下内容：

- [ ] JAR 文件已生成：`target/ai-device-control-demo-0.1.0.jar`
- [ ] 文件大小合理（通常 50-100MB）
- [ ] 已重命名为 `app.jar`
- [ ] 文件可以正常使用

---

## 📝 打包参数说明

### 常用 Maven 命令

```bash
# 清理并打包（跳过测试）
mvn clean package -DskipTests

# 清理并打包（运行测试）
mvn clean package

# 只打包（不清理）
mvn package -DskipTests

# 打包并安装到本地仓库
mvn clean install -DskipTests
```

### 参数说明

- `clean`: 清理之前的构建产物
- `package`: 打包成 JAR 文件
- `-DskipTests`: 跳过测试（加快打包速度）
- `install`: 安装到本地 Maven 仓库

---

## 🔍 验证打包结果

### 检查文件

```powershell
# Windows PowerShell
Get-Item target\app.jar | Select-Object Name, Length, LastWriteTime
```

### 查看文件内容（可选）

```powershell
# 查看 JAR 文件内容（确认包含必要的类文件）
jar -tf target\app.jar | Select-String "Application.class"
```

---

## ⚠️ 常见问题

### 问题 1: 打包失败

**错误**: `BUILD FAILURE`

**解决**:
1. 检查 Maven 配置是否正确
2. 检查依赖是否下载完整
3. 查看错误日志，根据提示修复

### 问题 2: 找不到 Maven

**错误**: `'mvn' 不是内部或外部命令`

**解决**:
- 使用 IDEA 的 Maven 工具窗口（推荐）
- 或安装 Maven 并配置环境变量

### 问题 3: 打包很慢

**解决**:
- 使用 `-DskipTests` 跳过测试
- 使用 `mvn package` 而不是 `mvn clean package`（如果之前已清理过）

---

## 📤 下一步：上传到服务器

打包完成后，下一步是上传文件到服务器：

1. **上传文件**:
   - `app.jar` (打包好的 JAR 文件)
   - `docker-compose.yml`
   - `quick-deploy.sh`
   - `env.example`
   - `ip2region.xdb` (从 `src/main/resources/` 目录)

2. **运行部署脚本**:
   ```bash
   cd /opt/ai-device-control-demo
   chmod +x quick-deploy.sh
   ./quick-deploy.sh
   ```

详细步骤请查看 `QUICK_DEPLOY.md`

---

**最后更新**: 2025-01-XX
