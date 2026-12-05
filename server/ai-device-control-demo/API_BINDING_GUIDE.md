# 设备绑定功能 API 文档

## 概述

本次改造将原来的一键注册（自动绑定设备端和控制端）改为：
- **设备端和控制端分开注册**
- **设备端需要二级密码**（通过密保问题找回）
- **通过二维码扫码绑定**
- **一个设备端可以绑定多个控制端**（默认最多5个，可配置）

---

## 数据库变更

### 1. 新增表：`system_config`（系统配置表）
```sql
CREATE TABLE system_config (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    config_key VARCHAR(100) UNIQUE NOT NULL,
    config_value VARCHAR(500) NOT NULL,
    description VARCHAR(200),
    created_at TIMESTAMP,
    updated_at TIMESTAMP
);
```

**默认配置**：
- `max_bind_count`: 5（最大绑定数量）
- `security_question_1`: 您的出生年月日是？
- `security_question_2`: 您的老家是哪里？
- `security_question_3`: 您最喜欢干的事是？

### 2. 新增表：`device_binding`（设备绑定关系表）
```sql
CREATE TABLE device_binding (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    device_user_id BIGINT NOT NULL,      -- 设备端用户ID
    control_user_id BIGINT NOT NULL,      -- 控制端用户ID
    device_id VARCHAR(64) NOT NULL,       -- 设备ID
    bind_code VARCHAR(64),                -- 绑定码
    status VARCHAR(20) DEFAULT 'ACTIVE',  -- 状态：ACTIVE, INACTIVE
    created_at TIMESTAMP,
    UNIQUE KEY (device_user_id, control_user_id)
);
```

### 3. 修改表：`users`（用户表）
新增字段：
- `secondary_password`: 二级密码（仅设备端）
- `security_question_1`: 密保问题1
- `security_answer_1`: 密保答案1（加密存储）
- `security_question_2`: 密保问题2
- `security_answer_2`: 密保答案2（加密存储）
- `security_question_3`: 密保问题3
- `security_answer_3`: 密保答案3（加密存储）

---

## API 接口

### 一、注册相关

#### 1.1 设备端注册
```http
POST /api/auth/register/device
Content-Type: application/json

{
    "username": "abc123",  // 必填，6位用户名，用户手动输入
    "deviceId": "E621E1F8-C36C-495A-93FC-0C247A3E6E5F",  // 必填，iOS自动获取
    "password": "myPassword123",
    "secondaryPassword": "secondPass456",
    "securityQuestion1": "您的出生年月日是？",
    "securityAnswer1": "19900101",
    "securityQuestion2": "您的老家是哪里？",
    "securityAnswer2": "北京",
    "securityQuestion3": "您最喜欢干的事是？",
    "securityAnswer3": "旅游"
}
```

**字段说明**：
- `username`：**必填**，6位用户名（字母或数字），用户手动输入，系统会验证唯一性
- `deviceId`：**必填**，前端自动从iOS系统获取（使用IDFV），用户无感知
- `password`：账号密码（登录使用）
- `secondaryPassword`：二级密码（绑定时使用）
- `securityQuestion1-3`：密保问题（可从 `/api/config/security-questions` 获取默认问题）
- `securityAnswer1-3`：密保答案

**前端获取deviceId示例（iOS Swift）**：
```swift
// iOS自动获取IDFV作为设备ID
let deviceId = UIDevice.current.identifierForVendor?.uuidString ?? ""
```

**验证规则**：
- `username`：必须是6位，只能包含字母和数字，必须唯一
- `deviceId`：必填，每个设备只能注册一次
- `password`：6-20位
- `secondaryPassword`：6-20位

**响应**：
```json
{
    "username": "abc123",
    "deviceId": "E621E1F8-C36C-495A-93FC-0C247A3E6E5F",
    "userType": "设备端",
    "permanentToken": "token_xxx",
    "message": "设备端注册成功"
}
```

**错误示例**：
```json
// 用户名已存在
{
    "error": "用户名已存在，请更换其他用户名"
}

// 设备已注册
{
    "error": "该设备已注册过，每个设备只能注册一次"
}

// 用户名格式错误
{
    "error": "用户名必须是6位"
}
```

#### 1.2 控制端注册
```http
POST /api/auth/register/control
Content-Type: application/json

{
    "username": "xyz789",  // 必填，6位用户名，用户手动输入
    "password": "myPassword123"
}
```

**字段说明**：
- `username`：**必填**，6位用户名（字母或数字），用户手动输入，系统会验证唯一性
- `password`：账号密码（登录使用）

**验证规则**：
- `username`：必须是6位，只能包含字母和数字，必须唯一
- `password`：6-20位

**响应**：
```json
{
    "username": "xyz789",
    "userType": "控制端",
    "message": "控制端注册成功"
}
```

**错误示例**：
```json
// 用户名已存在
{
    "error": "用户名已存在，请更换其他用户名"
}

// 用户名格式错误
{
    "error": "用户名必须是6位"
}
```

#### 1.3 重置二级密码
```http
POST /api/auth/reset-secondary-password
Content-Type: application/json

{
    "username": "v123456",
    "securityAnswer1": "19900101",
    "securityAnswer2": "北京",
    "securityAnswer3": "旅游",
    "newSecondaryPassword": "newSecondPass789"
}
```

**响应**：
```json
{
    "message": "二级密码重置成功"
}
```

---

### 二、绑定相关

#### 2.1 控制端生成绑定码（生成二维码）
```http
POST /api/binding/generate-code
Authorization: Bearer {jwt_token}
```

**响应**：
```json
{
    "bindCode": "BIND-123-1732512345678-A1B2C3D4",
    "message": "绑定码生成成功，请在设备端扫描二维码"
}
```

**流程说明**：
1. 控制端调用此接口获取绑定码
2. 前端将绑定码生成二维码显示
3. 设备端扫码获取绑定码

#### 2.2 设备端扫码绑定
```http
POST /api/binding/bind
Authorization: Bearer {jwt_token}
Content-Type: application/json

{
    "bindCode": "BIND-123-1732512345678-A1B2C3D4",
    "secondaryPassword": "secondPass456"
}
```

**响应**：
```json
{
    "success": true,
    "message": "绑定成功",
    "deviceUsername": "v123456",
    "controlUsername": "c654321",
    "bindingId": 1
}
```

**错误情况**：
- 二级密码错误
- 绑定码无效
- 已达到最大绑定数量
- 已经绑定过该控制端

#### 2.3 获取绑定列表
```http
GET /api/binding/list
Authorization: Bearer {jwt_token}
```

**响应**：
```json
{
    "bindings": [
        {
            "bindingId": 1,
            "controlUsername": "c654321",
            "controlNickname": "小明",
            "createdAt": "2024-11-25T10:30:00"
        },
        {
            "bindingId": 2,
            "controlUsername": "c789012",
            "controlNickname": "小红",
            "createdAt": "2024-11-24T15:20:00"
        }
    ],
    "count": 2
}
```

#### 2.4 解绑控制端
```http
DELETE /api/binding/unbind/{bindingId}
Authorization: Bearer {jwt_token}
```

**响应**：
```json
{
    "message": "解绑成功"
}
```

---

### 三、系统配置相关

#### 3.1 获取默认密保问题
```http
GET /api/config/security-questions
```

**响应**：
```json
{
    "questions": [
        "您的出生年月日是？",
        "您的老家是哪里？",
        "您最喜欢干的事是？"
    ]
}
```

#### 3.2 获取最大绑定数量
```http
GET /api/config/max-bind-count
```

**响应**：
```json
{
    "maxBindCount": 5
}
```

#### 3.3 获取所有配置
```http
GET /api/config/all
```

**响应**：
```json
[
    {
        "id": 1,
        "configKey": "max_bind_count",
        "configValue": "5",
        "description": "设备端最大绑定控制端数量",
        "createdAt": "2024-11-25T10:00:00",
        "updatedAt": "2024-11-25T10:00:00"
    },
    ...
]
```

#### 3.4 更新配置（管理员）
```http
PUT /api/config/max_bind_count
Content-Type: application/json

{
    "value": "10"
}
```

**响应**：
```json
{
    "message": "配置更新成功",
    "key": "max_bind_count",
    "value": "10"
}
```

---

## 业务流程

### 流程1：设备端注册
```
1. 用户在iOS设备上打开APP
2. APP自动获取设备ID（用户无感知，使用IDFV）
3. 用户输入6位用户名（如：abc123）
4. 用户输入密码、二级密码
5. 用户设置3个密保问题和答案
6. 提交注册请求 POST /api/auth/register/device
   - username: 用户输入
   - deviceId: iOS自动获取
7. 系统验证用户名唯一性和设备是否已注册
8. 注册成功，返回账号信息和永久token
```

**重要说明**：
- ✅ 用户名：用户手动输入6位（字母或数字），需要唯一
- ✅ 设备ID：iOS自动获取（IDFV），用户无感知
- ✅ 每个设备只能注册一次

### 流程2：控制端注册
```
1. 用户在控制端APP打开
2. 用户输入6位用户名（如：xyz789）
3. 用户输入密码
4. 提交注册请求 POST /api/auth/register/control
5. 系统验证用户名唯一性
6. 注册成功，返回账号信息
```

**重要说明**：
- ✅ 用户名：用户手动输入6位（字母或数字），需要唯一

### 流程3：扫码绑定
```
【控制端】
1. 登录后进入"绑定设备"页面
2. 点击"生成绑定码"按钮
3. 调用 POST /api/binding/generate-code
4. 将返回的bindCode生成二维码显示
5. 等待设备端扫码

【设备端】
6. 登录后进入"绑定控制端"页面
7. 点击"扫描二维码"
8. 扫描控制端显示的二维码，获取bindCode
9. 弹出输入二级密码对话框
10. 输入二级密码
11. 调用 POST /api/binding/bind，传入bindCode和二级密码
12. 验证成功后，绑定关系建立
13. 双方都收到绑定成功提示
```

### 流程4：忘记二级密码
```
1. 设备端点击"忘记二级密码"
2. 输入设备端账号（v123456）
3. 依次回答3个密保问题
4. 设置新的二级密码
5. 调用 POST /api/auth/reset-secondary-password
6. 验证密保答案通过后，更新二级密码
```

---

## 安全说明

1. **二级密码**：使用BCrypt加密存储，增加设备端安全性
2. **密保答案**：使用BCrypt加密存储，防止泄露
3. **绑定码**：包含用户ID、时间戳和随机数，确保唯一性
4. **数量限制**：默认最多绑定5个控制端，可通过配置调整
5. **JWT认证**：所有绑定操作需要JWT令牌验证身份

---

## 前端集成建议

### 设备端注册（iOS Swift）
```swift
import UIKit
import Alamofire

func registerDevice(username: String,  // 用户输入的6位用户名
                   password: String,
                   secondaryPassword: String,
                   securityAnswers: [String]) {
    // 1. 自动获取设备ID（用户无感知）
    let deviceId = UIDevice.current.identifierForVendor?.uuidString ?? ""
    
    // 2. 构建注册请求
    let registerData: [String: Any] = [
        "username": username,              // 用户输入的用户名
        "deviceId": deviceId,              // 自动填充，用户无需输入
        "password": password,
        "secondaryPassword": secondaryPassword,
        "securityQuestion1": "您的出生年月日是？",
        "securityAnswer1": securityAnswers[0],
        "securityQuestion2": "您的老家是哪里？",
        "securityAnswer2": securityAnswers[1],
        "securityQuestion3": "您最喜欢干的事是？",
        "securityAnswer3": securityAnswers[2]
    ]
    
    // 3. 调用注册API
    AF.request("http://yourserver.com/api/auth/register/device",
               method: .post,
               parameters: registerData,
               encoding: JSONEncoding.default)
        .responseJSON { response in
            switch response.result {
            case .success(let value):
                print("注册成功: \(value)")
            case .failure(let error):
                print("注册失败: \(error)")
            }
        }
}
```

### 控制端二维码生成（JavaScript）
```javascript
// 1. 调用API获取绑定码
const response = await fetch('/api/binding/generate-code', {
    method: 'POST',
    headers: {
        'Authorization': `Bearer ${jwtToken}`
    }
});
const data = await response.json();

// 2. 使用qrcode库生成二维码
import QRCode from 'qrcode';
QRCode.toDataURL(data.bindCode, (err, url) => {
    document.getElementById('qrcode').src = url;
});
```

### 设备端扫码绑定（iOS Swift）
```swift
// 1. 使用AVFoundation扫描二维码
import AVFoundation

// 2. 获取bindCode后提示输入二级密码
let alert = UIAlertController(
    title: "验证二级密码", 
    message: "请输入二级密码以完成绑定",
    preferredStyle: .alert
)
alert.addTextField { textField in
    textField.isSecureTextEntry = true
    textField.placeholder = "二级密码"
}

// 3. 调用绑定API
let bindData = [
    "bindCode": scannedCode,
    "secondaryPassword": secondaryPassword
]
// POST /api/binding/bind
```

---

## 兼容性说明

- 旧的 `/api/auth/register` 接口已标记为 `@Deprecated`，但仍然保留，确保旧版本客户端可以继续使用
- 建议新版本APP使用新的注册和绑定流程
- 数据库会自动创建新表，不影响现有数据

---

## 测试建议

### 测试用例
1. ✅ 设备端注册成功
2. ✅ 控制端注册成功
3. ✅ 生成绑定码
4. ✅ 扫码绑定成功
5. ✅ 二级密码错误时绑定失败
6. ✅ 达到最大绑定数量时无法继续绑定
7. ✅ 重复绑定同一控制端时提示错误
8. ✅ 通过密保问题重置二级密码
9. ✅ 密保答案错误时无法重置
10. ✅ 解绑功能正常
11. ✅ 查看绑定列表正常
12. ✅ 修改系统配置生效

---

## 后续优化建议

1. **绑定码过期机制**：绑定码设置5分钟有效期
2. **推送通知**：绑定成功后向双方推送通知
3. **绑定审批**：控制端可以设置是否需要手动批准绑定请求
4. **绑定备注**：设备端可以为每个控制端设置备注名称
5. **日志记录**：记录所有绑定/解绑操作日志
6. **批量解绑**：支持设备端一键解绑所有控制端

