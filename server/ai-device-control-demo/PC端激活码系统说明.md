# PC端激活码系统说明

## 概述

本系统为PC端（控制端/Windows客户端）添加了独立的激活码体系，与设备端（iOS/Android）的激活码系统分开管理。

## 等级说明

| 等级 | 名称 | 默认时长 | 说明 |
|------|------|----------|------|
| 1 | 豪华版 | 1个月 | 基础版本，至尊版到期后自动降为此等级 |
| 2 | 至尊版 | 12个月 | 高级版本，注册默认等级 |

### 等级逻辑

1. **注册后默认至尊版**：PC端用户注册成功后自动激活为至尊版，有效期1个月
2. **至尊版到期自动降级**：至尊版到期后，系统自动降级为豪华版
3. **豪华版永不降级**：豪华版到期后仍然是豪华版（过期状态）
4. **使用激活码续期**：可使用激活码续期或升级

## 激活码格式

- PC端激活码以 `PC` 开头，便于区分
- 格式：`PCXX-XXXX-XXXX-XXXX`
- 有效期：生成后30天内必须使用

## 新增数据库表

### 1. pc_activation_codes（PC端激活码表）

```sql
CREATE TABLE pc_activation_codes (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    code VARCHAR(32) NOT NULL UNIQUE,       -- PC端激活码
    level INT NOT NULL,                     -- 等级: 1=豪华版, 2=至尊版
    duration_months INT NOT NULL,           -- 激活时长（月）
    agent_id BIGINT NOT NULL,               -- 生成此码的代理ID
    agent_username VARCHAR(50),             -- 代理账号
    status INT NOT NULL DEFAULT 0,          -- 状态: 0=未使用, 1=已使用, 2=已过期
    used_by_user_id BIGINT,                 -- 使用者ID
    used_by_username VARCHAR(50),           -- 使用者用户名
    used_at DATETIME,                       -- 使用时间
    expire_at DATETIME NOT NULL,            -- 激活码过期时间
    signature VARCHAR(64),                  -- HMAC签名
    created_at DATETIME
);
```

### 2. pc_activation_logs（PC端激活日志表）

```sql
CREATE TABLE pc_activation_logs (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    user_id BIGINT NOT NULL,                -- PC端用户ID
    username VARCHAR(50),                   -- 用户名
    code_id BIGINT,                         -- 激活码ID
    code VARCHAR(32),                       -- 激活码
    agent_id BIGINT,                        -- 代理ID
    agent_username VARCHAR(50),             -- 代理账号
    operation_type INT NOT NULL,            -- 操作类型: 1=激活, 2=续期, 3=管理员修改
    old_level INT,                          -- 原等级
    new_level INT NOT NULL,                 -- 新等级
    old_expire_at DATETIME,                 -- 原到期时间
    new_expire_at DATETIME NOT NULL,        -- 新到期时间
    duration_months INT,                    -- 时长
    operator VARCHAR(50),                   -- 操作人
    remark VARCHAR(200),                    -- 备注
    created_at DATETIME
);
```

### 3. users表新增字段

```sql
ALTER TABLE users ADD COLUMN pc_activated INT NOT NULL DEFAULT 0;           -- PC端是否已激活
ALTER TABLE users ADD COLUMN pc_activation_level INT;                       -- PC端等级
ALTER TABLE users ADD COLUMN pc_activation_time DATETIME;                   -- PC端激活时间
ALTER TABLE users ADD COLUMN pc_activation_expire_at DATETIME;              -- PC端到期时间
ALTER TABLE users ADD COLUMN pc_activation_code_id BIGINT;                  -- 使用的激活码ID
```

## API接口

### 总代理后台（AdminController）

| 方法 | 路径 | 说明 |
|------|------|------|
| GET | /api/admin/pc-codes/config | 获取PC端激活码配置 |
| GET | /api/admin/pc-codes/stats | 获取PC端激活码统计 |
| POST | /api/admin/pc-codes/generate | 生成PC端激活码 |
| GET | /api/admin/pc-codes | 查询PC端激活码列表 |
| GET | /api/admin/pc-codes/logs | 查询PC端激活日志 |
| POST | /api/admin/pc-codes/change-level | 直接修改PC端用户等级（无需激活码） |
| POST | /api/admin/pc-codes/change-expire | 直接修改PC端用户到期时间 |

### 代理后台（AgentController）

| 方法 | 路径 | 说明 |
|------|------|------|
| GET | /api/agent/pc-codes/config | 获取PC端激活码配置 |
| GET | /api/agent/pc-codes/stats | 获取代理的PC端激活码统计 |
| POST | /api/agent/pc-codes/generate | 生成PC端激活码 |
| GET | /api/agent/pc-codes | 查询代理的PC端激活码列表 |
| GET | /api/agent/pc-codes/logs | 查询代理的PC端激活日志 |

## 配置项

在 `application.yml` 中：

```yaml
# PC端激活码配置（控制端）
pc:
  activation:
    luxury:
      months: 1             # 豪华版默认时长（月）
    supreme:
      months: 12            # 至尊版默认时长（月）
    code:
      expire:
        days: 30            # PC端激活码有效期（天）
```

## 前端页面

### 总代理后台

- 新增页面：`/pc-codes` - PC端激活码管理
- 功能：
  - 生成激活码（豪华版/至尊版）
  - 查看激活码列表
  - 查看激活日志
  - PC用户管理（直接修改等级/到期时间）

### 代理后台

- 新增页面：`/pc-codes` - PC端激活码
- 功能：
  - 生成激活码
  - 查看激活码列表
  - 查看激活日志

## 部署步骤

### 1. 执行数据库升级脚本

```bash
# 连接MySQL容器
docker exec -it ai-device-mysql mysql -u yinyuan -p

# 执行升级脚本
source /docker-entrypoint-initdb.d/upgrade_pc_activation.sql
```

或直接执行：

```bash
docker exec -i ai-device-mysql mysql -u yinyuan -pyin@yuan2025 ai_device_control < docker/mysql/upgrade_pc_activation.sql
```

### 2. 更新后端JAR包

```bash
# 本地打包
mvn clean package -DskipTests

# 上传到服务器
scp target/app.jar root@server:/path/to/app.jar

# 重启服务
docker-compose restart app
```

### 3. 更新前端

```bash
# 总代理后台
cd admin-panel
npm run build
# 将 dist 文件夹上传到服务器

# 代理后台
cd agent-panel  
npm run build
# 将 dist 文件夹上传到服务器
```

## 与设备端激活码的区别

| 对比项 | 设备端激活码 | PC端激活码 |
|--------|-------------|-----------|
| 适用对象 | iOS/Android设备 | PC/Windows控制端 |
| 等级 | 标清/高清/超清/4K | 豪华版/至尊版 |
| 表 | activation_codes | pc_activation_codes |
| 日志表 | activation_logs | pc_activation_logs |
| 用户字段 | activated, activation_level | pc_activated, pc_activation_level |
| 前缀 | 无 | PC |

## 注意事项

1. **用户类型判断**：PC端激活码仅限 `UserType.VIP_CONTROL` 类型用户使用
2. **续期逻辑**：如果用户已激活且未过期，新激活码时长会累加到原到期时间
3. **管理员权限**：总代理后台可直接修改用户等级，无需激活码
4. **代理权限**：代理只能生成和查看自己的激活码，无法直接修改用户等级
