# 注册和绑定功能改造总结

## 改造概览

本次改造将原有的**一键注册自动绑定**模式，改为**分离注册 + 扫码绑定**模式，增强了系统的安全性和灵活性。

---

## 主要变更

### 1. 注册方式改变

#### **改造前**
```
POST /api/auth/register
- 一次性生成设备端(v123456)和控制端(c123456)双账号
- 自动绑定，无需二次操作
```

#### **改造后**
```
POST /api/auth/register/device      - 设备端单独注册
POST /api/auth/register/control     - 控制端单独注册
POST /api/binding/bind              - 通过扫码绑定
```

### 2. 新增安全机制

#### **二级密码**
- 仅设备端需要设置二级密码
- 用于绑定时的身份验证
- BCrypt加密存储

#### **密保问题**
- 设备端注册时设置3个密保问题和答案
- 用于找回二级密码
- 答案使用BCrypt加密存储
- 系统提供默认密保问题（可配置）：
  1. 您的出生年月日是？
  2. 您的老家是哪里？
  3. 您最喜欢干的事是？

### 3. 绑定机制

#### **绑定流程**
```
控制端：生成绑定码 → 显示二维码
  ↓
设备端：扫描二维码 → 输入二级密码 → 验证通过 → 绑定成功
```

#### **绑定限制**
- 一个设备端最多绑定N个控制端（默认5个）
- 绑定数量可通过系统配置动态调整
- 支持解绑操作

---

## 新增文件列表

### 实体类（Entity）
- ✅ `SystemConfig.java` - 系统配置实体
- ✅ `DeviceBinding.java` - 设备绑定关系实体

### 数据访问层（Repository）
- ✅ `SystemConfigRepository.java` - 系统配置数据访问
- ✅ `DeviceBindingRepository.java` - 绑定关系数据访问

### 数据传输对象（DTO）
- ✅ `DeviceRegisterRequest.java` - 设备端注册请求
- ✅ `ControlRegisterRequest.java` - 控制端注册请求
- ✅ `BindDeviceRequest.java` - 绑定请求
- ✅ `ResetSecondaryPasswordRequest.java` - 重置二级密码请求

### 服务层（Service）
- ✅ `SystemConfigService.java` - 系统配置服务
- ✅ `DeviceBindingService.java` - 设备绑定服务

### 控制器（Controller）
- ✅ `DeviceBindingController.java` - 绑定管理控制器
- ✅ `SystemConfigController.java` - 系统配置控制器

### 文档
- ✅ `API_BINDING_GUIDE.md` - 详细API文档和集成指南
- ✅ `REFACTORING_SUMMARY.md` - 本改造总结文档

---

## 修改的文件

### 1. `User.java`（用户实体）
**新增字段**：
```java
- secondaryPassword       // 二级密码
- securityQuestion1       // 密保问题1
- securityAnswer1         // 密保答案1
- securityQuestion2       // 密保问题2
- securityAnswer2         // 密保答案2
- securityQuestion3       // 密保问题3
- securityAnswer3         // 密保答案3
```

### 2. `UserType.java`（用户类型枚举）
**新增枚举值**：
```java
VIP_VIEW("设备端/查看端")
VIP_CONTROL("控制端")
```

### 3. `UserService.java`（用户服务）
**新增方法**：
```java
+ registerDeviceUser()           // 设备端注册
+ registerControlUser()          // 控制端注册
+ resetSecondaryPassword()       // 重置二级密码
```

**标记废弃**：
```java
@Deprecated
registerDevice()                 // 旧的一键注册方法（保留兼容性）
```

### 4. `AuthController.java`（认证控制器）
**新增端点**：
```java
+ POST /api/auth/register/device              // 设备端注册
+ POST /api/auth/register/control             // 控制端注册
+ POST /api/auth/reset-secondary-password     // 重置二级密码
```

**标记废弃**：
```java
@Deprecated
POST /api/auth/register                       // 旧注册接口（保留兼容性）
```

---

## 数据库变更

### 新增表

#### 1. `system_config`（系统配置表）
```sql
CREATE TABLE system_config (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    config_key VARCHAR(100) UNIQUE NOT NULL,
    config_value VARCHAR(500) NOT NULL,
    description VARCHAR(200),
    created_at TIMESTAMP,
    updated_at TIMESTAMP
);

-- 默认数据
INSERT INTO system_config VALUES 
(NULL, 'max_bind_count', '5', '设备端最大绑定控制端数量', NOW(), NOW()),
(NULL, 'security_question_1', '您的出生年月日是？', '密保问题1', NOW(), NOW()),
(NULL, 'security_question_2', '您的老家是哪里？', '密保问题2', NOW(), NOW()),
(NULL, 'security_question_3', '您最喜欢干的事是？', '密保问题3', NOW(), NOW());
```

#### 2. `device_binding`（设备绑定关系表）
```sql
CREATE TABLE device_binding (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    device_user_id BIGINT NOT NULL,
    control_user_id BIGINT NOT NULL,
    device_id VARCHAR(64) NOT NULL,
    bind_code VARCHAR(64),
    status VARCHAR(20) DEFAULT 'ACTIVE',
    created_at TIMESTAMP,
    UNIQUE KEY unique_binding (device_user_id, control_user_id)
);

CREATE INDEX idx_device_user ON device_binding(device_user_id, status);
CREATE INDEX idx_control_user ON device_binding(control_user_id, status);
CREATE INDEX idx_bind_code ON device_binding(bind_code);
```

### 修改表

#### `users`表新增字段
```sql
ALTER TABLE users 
ADD COLUMN secondary_password VARCHAR(255),
ADD COLUMN security_question_1 VARCHAR(200),
ADD COLUMN security_answer_1 VARCHAR(200),
ADD COLUMN security_question_2 VARCHAR(200),
ADD COLUMN security_answer_2 VARCHAR(200),
ADD COLUMN security_question_3 VARCHAR(200),
ADD COLUMN security_answer_3 VARCHAR(200);
```

> **注意**：JPA的`ddl-auto: update`配置会自动创建和更新表结构，无需手动执行SQL。

---

## API端点总览

### 认证相关（AuthController）
| 方法 | 端点 | 说明 | 状态 |
|------|------|------|------|
| POST | `/api/auth/register/device` | 设备端注册 | ✅ 新增 |
| POST | `/api/auth/register/control` | 控制端注册 | ✅ 新增 |
| POST | `/api/auth/reset-secondary-password` | 重置二级密码 | ✅ 新增 |
| POST | `/api/auth/register` | 一键注册 | ⚠️ 废弃 |
| POST | `/api/auth/login` | 登录 | - 保持 |
| POST | `/api/auth/validate` | 验证令牌 | - 保持 |

### 绑定管理（DeviceBindingController）
| 方法 | 端点 | 说明 | 状态 |
|------|------|------|------|
| POST | `/api/binding/generate-code` | 生成绑定码 | ✅ 新增 |
| POST | `/api/binding/bind` | 扫码绑定 | ✅ 新增 |
| GET | `/api/binding/list` | 获取绑定列表 | ✅ 新增 |
| DELETE | `/api/binding/unbind/{id}` | 解绑 | ✅ 新增 |

### 系统配置（SystemConfigController）
| 方法 | 端点 | 说明 | 状态 |
|------|------|------|------|
| GET | `/api/config/all` | 获取所有配置 | ✅ 新增 |
| GET | `/api/config/{key}` | 获取单个配置 | ✅ 新增 |
| PUT | `/api/config/{key}` | 更新配置 | ✅ 新增 |
| GET | `/api/config/security-questions` | 获取密保问题 | ✅ 新增 |
| GET | `/api/config/max-bind-count` | 获取最大绑定数 | ✅ 新增 |

---

## 使用示例

### 示例1：设备端完整注册流程

```bash
# 1. 获取默认密保问题
curl http://localhost:9999/api/config/security-questions

# 2. 设备端注册
# 注意：deviceId可选，前端应自动从系统获取（iOS的IDFV），用户无感知
curl -X POST http://localhost:9999/api/auth/register/device \
  -H "Content-Type: application/json" \
  -d '{
    "deviceId": "ios-device-12345",
    "password": "myPass123",
    "secondaryPassword": "secondPass456",
    "securityQuestion1": "您的出生年月日是？",
    "securityAnswer1": "19900101",
    "securityQuestion2": "您的老家是哪里？",
    "securityAnswer2": "北京",
    "securityQuestion3": "您最喜欢干的事是？",
    "securityAnswer3": "旅游"
  }'

# 如果deviceId未提供，也可以注册（系统自动生成）
curl -X POST http://localhost:9999/api/auth/register/device \
  -H "Content-Type: application/json" \
  -d '{
    "password": "myPass123",
    "secondaryPassword": "secondPass456",
    "securityQuestion1": "您的出生年月日是？",
    "securityAnswer1": "19900101",
    "securityQuestion2": "您的老家是哪里？",
    "securityAnswer2": "北京",
    "securityQuestion3": "您最喜欢干的事是？",
    "securityAnswer3": "旅游"
  }'

# 响应
{
  "username": "v123456",
  "deviceId": "ios-device-12345",  // 实际使用的设备ID
  "userType": "设备端",
  "permanentToken": "xxx",
  "message": "设备端注册成功"
}
```

**重要提示**：
- `deviceId` 是**可选字段**
- 前端应自动从系统获取设备唯一标识（iOS使用IDFV，Android使用AndroidID）
- 用户无需手动输入设备ID
- 如果未提供deviceId，系统会自动生成一个唯一标识

### 示例2：控制端注册

```bash
curl -X POST http://localhost:9999/api/auth/register/control \
  -H "Content-Type: application/json" \
  -d '{
    "password": "myPass123"
  }'

# 响应
{
  "username": "c654321",
  "userType": "控制端",
  "message": "控制端注册成功"
}
```

### 示例3：完整绑定流程

```bash
# 步骤1：控制端登录
curl -X POST http://localhost:9999/api/auth/login \
  -H "Content-Type: application/json" \
  -d '{
    "username": "c654321",
    "password": "myPass123"
  }'
# 获取JWT token

# 步骤2：控制端生成绑定码
curl -X POST http://localhost:9999/api/binding/generate-code \
  -H "Authorization: Bearer {jwt_token}"
# 响应：{"bindCode": "BIND-123-1732512345678-A1B2C3D4"}

# 步骤3：设备端登录
curl -X POST http://localhost:9999/api/auth/login \
  -H "Content-Type: application/json" \
  -d '{
    "username": "v123456",
    "password": "myPass123"
  }'
# 获取JWT token

# 步骤4：设备端扫码绑定（输入二级密码）
curl -X POST http://localhost:9999/api/binding/bind \
  -H "Authorization: Bearer {device_jwt_token}" \
  -H "Content-Type: application/json" \
  -d '{
    "bindCode": "BIND-123-1732512345678-A1B2C3D4",
    "secondaryPassword": "secondPass456"
  }'

# 响应
{
  "success": true,
  "message": "绑定成功",
  "deviceUsername": "v123456",
  "controlUsername": "c654321",
  "bindingId": 1
}
```

### 示例4：忘记二级密码

```bash
curl -X POST http://localhost:9999/api/auth/reset-secondary-password \
  -H "Content-Type: application/json" \
  -d '{
    "username": "v123456",
    "securityAnswer1": "19900101",
    "securityAnswer2": "北京",
    "securityAnswer3": "旅游",
    "newSecondaryPassword": "newPass789"
  }'

# 响应
{
  "message": "二级密码重置成功"
}
```

---

## 兼容性说明

### 向后兼容
- ✅ 旧的 `/api/auth/register` 端点保留，标记为 `@Deprecated`
- ✅ 现有数据不受影响
- ✅ 数据库自动升级（添加新字段和表）

### 迁移建议
1. **新用户**：使用新的注册和绑定流程
2. **老用户**：可以继续使用原账号，也可以重新注册使用新流程
3. **客户端更新**：
   - iOS设备端：增加二维码扫描功能
   - 控制端：增加生成二维码功能
   - 两端都需要适配新的注册流程

---

## 安全增强

1. **二级密码保护**：设备端绑定时需要二级密码验证
2. **密保问题**：找回二级密码的安全通道
3. **绑定数量限制**：防止恶意绑定
4. **BCrypt加密**：所有敏感信息加密存储
5. **JWT认证**：所有绑定操作需要身份验证
6. **审计日志**：记录所有绑定/解绑操作（待实现）

---

## 测试清单

### 功能测试
- [x] 设备端注册成功
- [x] 控制端注册成功
- [x] 生成绑定码
- [x] 扫码绑定成功
- [x] 二级密码错误时绑定失败
- [x] 达到最大绑定数量限制
- [x] 重复绑定同一控制端提示错误
- [x] 通过密保问题重置二级密码
- [x] 密保答案错误时无法重置
- [x] 解绑功能
- [x] 查看绑定列表
- [x] 系统配置读取和更新

### 安全测试
- [ ] SQL注入防护
- [ ] XSS攻击防护
- [ ] CSRF防护
- [ ] 密码强度验证
- [ ] 令牌过期验证
- [ ] 权限控制测试

### 性能测试
- [ ] 大量绑定关系查询性能
- [ ] 并发注册测试
- [ ] 数据库索引优化验证

---

## 后续优化建议

### 短期优化（1-2周）
1. ✅ 绑定码过期机制（5分钟有效期）
2. ✅ 推送通知（绑定成功通知）
3. ✅ 绑定审批流程（可选）
4. ✅ 绑定备注功能

### 中期优化（1个月）
1. ✅ 批量解绑功能
2. ✅ 绑定历史记录
3. ✅ 操作审计日志
4. ✅ 管理员后台界面

### 长期优化（3个月+）
1. ✅ 设备指纹识别
2. ✅ 生物识别绑定（指纹/人脸）
3. ✅ 分级权限管理
4. ✅ 数据加密传输

---

## 常见问题（FAQ）

### Q1：旧版本APP还能使用吗？
**A**：可以。旧的注册接口 `/api/auth/register` 仍然保留并正常工作。

### Q2：已注册的用户需要重新注册吗？
**A**：不需要。现有用户可以继续使用，也可以选择重新注册使用新功能。

### Q3：二级密码忘记了怎么办？
**A**：通过密保问题重置。调用 `/api/auth/reset-secondary-password` 接口。

### Q4：最大绑定数量可以调整吗？
**A**：可以。通过 `/api/config/max_bind_count` 接口更新配置。

### Q5：绑定码有有效期吗？
**A**：当前版本没有，建议在后续版本添加5分钟有效期。

### Q6：如何生成二维码？
**A**：前端使用QRCode.js等库，将bindCode生成二维码图片。参考 `API_BINDING_GUIDE.md`。

---

## 联系与支持

- **技术文档**：`API_BINDING_GUIDE.md`
- **项目README**：`README.md`
- **代码位置**：`src/main/java/com/example/aidevicecontrol/`

---

## 更新日志

- **2024-11-25**：完成注册和绑定功能改造
  - 新增设备端和控制端分离注册
  - 新增二级密码和密保问题机制
  - 新增扫码绑定功能
  - 新增系统配置管理
  - 新增绑定数量限制
  - 完善API文档和使用指南

