# 账号激活与试用功能说明

## 功能概述

### 1. 试用功能
- 每天免费使用时间片段
- 第1次试用：30分钟
- 第2-6次试用：各5分钟
- 每天0点自动重置所有用户的试用状态
- 试用到期会推送 `TryDisconnect` 消息强制断开连接

### 2. 激活功能
- 两个激活等级：白银（标清/高清）、黄金（超清/4K）
- 激活有效期：1年
- 到期后需要再次激活

## 数据库新增表

### agents（代理表）
```sql
CREATE TABLE agents (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    username VARCHAR(50) NOT NULL UNIQUE,
    password VARCHAR(255) NOT NULL,
    nickname VARCHAR(50),
    phone VARCHAR(20),
    quota_silver INT DEFAULT 0,
    quota_gold INT DEFAULT 0,
    total_silver INT DEFAULT 0,
    total_gold INT DEFAULT 0,
    status INT DEFAULT 1,
    created_by BIGINT,
    created_at DATETIME,
    updated_at DATETIME
);
```

### admins（管理员表）
```sql
CREATE TABLE admins (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    username VARCHAR(50) NOT NULL UNIQUE,
    password VARCHAR(255) NOT NULL,
    nickname VARCHAR(50),
    role INT DEFAULT 1,
    status INT DEFAULT 1,
    created_at DATETIME,
    updated_at DATETIME,
    last_login_at DATETIME
);
```

### activation_codes（激活码表）
```sql
CREATE TABLE activation_codes (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    code VARCHAR(32) NOT NULL UNIQUE,
    level INT NOT NULL,
    agent_id BIGINT NOT NULL,
    status INT DEFAULT 0,
    used_by_user_id BIGINT,
    used_by_username VARCHAR(50),
    used_at DATETIME,
    expire_at DATETIME NOT NULL,
    signature VARCHAR(64),
    created_at DATETIME
);
```

### quota_logs（配额日志表）
```sql
CREATE TABLE quota_logs (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    agent_id BIGINT NOT NULL,
    level INT NOT NULL,
    amount INT NOT NULL,
    reason VARCHAR(100),
    admin_id BIGINT,
    admin_username VARCHAR(50),
    created_at DATETIME
);
```

### activation_logs（激活日志表）
```sql
CREATE TABLE activation_logs (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    user_id BIGINT,
    username VARCHAR(50),
    activation_code VARCHAR(32),
    activation_code_id BIGINT,
    level INT,
    agent_id BIGINT,
    ip_address VARCHAR(50),
    device_info VARCHAR(255),
    success INT DEFAULT 0,
    fail_reason VARCHAR(255),
    created_at DATETIME
);
```

### users 表新增字段
```sql
ALTER TABLE users ADD COLUMN activated INT DEFAULT 0;
ALTER TABLE users ADD COLUMN activation_level INT;
ALTER TABLE users ADD COLUMN activation_time DATETIME;
ALTER TABLE users ADD COLUMN activation_expire_at DATETIME;
ALTER TABLE users ADD COLUMN activation_code_id BIGINT;
ALTER TABLE users ADD COLUMN trial_stage INT DEFAULT 1;
ALTER TABLE users ADD COLUMN trial_used_seconds INT DEFAULT 0;
ALTER TABLE users ADD COLUMN trial_last_reset_date DATE;
ALTER TABLE users ADD COLUMN trial_session_start DATETIME;
```

## API 接口

### iOS端接口

#### 激活账号
```
POST /api/activation/activate
Headers: Authorization: Bearer <token>
Body: { "code": "XXXX-XXXX-XXXX-XXXX" }
```

#### 获取激活/试用状态
```
GET /api/activation/status
Headers: Authorization: Bearer <token>
```

#### 开始试用会话
```
POST /api/activation/trial/start
Headers: Authorization: Bearer <token>
Body: { "deviceId": "xxx" }
```

#### 结束试用会话
```
POST /api/activation/trial/end
Headers: Authorization: Bearer <token>
```

### 管理后台接口

#### 管理员登录
```
POST /api/admin/login
Body: { "username": "admin", "password": "admin123" }
```

#### 代理登录
```
POST /api/agent/login
Body: { "username": "xxx", "password": "xxx" }
```

#### 生成激活码（代理）
```
POST /api/agent/codes/generate
Headers: Authorization: Bearer <token>
Body: { "level": 1, "count": 10 }
```

## 登录接口返回格式

登录接口现在会返回 `trialInfo` 字段：

```json
{
  "token": "xxx",
  "username": "xxx",
  "trialInfo": {
    "activated": false,
    "trialRequired": true,
    "trialEnded": false,
    "currentStage": 1,
    "totalStages": 6,
    "remainingSeconds": 1800,
    "stageSeconds": 1800
  }
}
```

已激活用户的返回：
```json
{
  "trialInfo": {
    "activated": true,
    "activationLevel": 2,
    "activationLevelName": "黄金",
    "activationExpireAt": "2026-01-01T00:00:00",
    "qualityAccess": ["标清", "高清", "超清", "4K"]
  }
}
```

## WebSocket 推送

### 试用到期推送
```json
{
  "type": "TryDisconnect",
  "deviceId": "xxx",
  "username": "xxx",
  "timestamp": "2025-01-01T12:00:00",
  "reason": "试用时间到期",
  "currentStage": 1,
  "activated": false,
  "trialRequired": true,
  "trialEnded": false,
  "currentStage": 2,
  "totalStages": 6,
  "remainingSeconds": 300
}
```

## 配置说明

在 `application.yml` 中配置：

```yaml
activation:
  # 主密钥（生产环境请使用环境变量 ACTIVATION_MASTER_SECRET）
  master-secret: ${ACTIVATION_MASTER_SECRET:YourSecretKey}
  # 激活码有效期（天），生成后30天内必须使用
  code-expire-days: 30
  # 用户激活有效期（天），激活后365天有效
  user-expire-days: 365
```

## 安全说明

激活码安全设计：
1. 使用 HMAC-SHA256 签名
2. 主密钥存储在环境变量中
3. 激活码存储在数据库中，伪造的码查不到直接拒绝
4. 即使源码泄露，没有主密钥也无法生成有效激活码

## 默认账号

管理员：
- 账号: admin
- 密码: admin123

## 定时任务

- 每天0点重置所有用户的每日试用
- 每小时标记过期的激活码

