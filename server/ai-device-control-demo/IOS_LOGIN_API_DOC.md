# iOS 登录接口对接文档

## 接口信息

| 项目 | 值 |
|-----|-----|
| URL | `POST /api/auth/login` |
| Content-Type | `application/json` |
| 认证 | 无需认证 |

---

## 请求格式

请求体为 JSON，包含 AES 加密后的数据：

```json
{
  "data": "AES加密后的字符串"
}
```

### 加密说明

`data` 字段为 AES 加密后的 `账号,密码` 字符串。

```
原文: "18888888888,password123"
加密后: "xxxxxxxxxxxxxx..."
```

---

## 响应格式

### 1. 登录成功 (HTTP 200)

```json
{
  "token": "eyJhbGciOiJIUzI1NiJ9...",
  "username": "18888888888",
  "nickname": "用户昵称",
  "userType": "设备端",
  "deviceId": "F3B0E07C76837BA5788D2137A080E60E",
  "permanentToken": "xxxxxxxx",
  "membershipType": "免费",
  "status": "正常",
  "verifyDeviceId": 0,
  "banned": 0,
  "streamPushIp": "171.80.4.72",
  "message": "登录成功",
  "lastLoginIp": "171.221.167.184",
  "lastLoginAt": "2025-12-16T20:55:51",
  "trialInfo": {
    // 详见下方 trialInfo 结构
  }
}
```

### 2. 账号被封禁 (HTTP 403)

```json
{
  "error": "账号已被封禁",
  "banned": true,
  "banReason": "违规操作"
}
```

### 3. 登录失败 (HTTP 400)

```json
{
  "error": "密码错误"
}
```

或

```json
{
  "error": "账号不存在"
}
```

---

## 响应字段说明

### 主要字段

| 字段 | 类型 | 说明 |
|-----|------|------|
| token | String | JWT 令牌，后续请求放在 Header 中 |
| username | String | 用户账号 |
| nickname | String | 用户昵称 |
| userType | String | 用户类型：`设备端` |
| deviceId | String | 设备ID |
| permanentToken | String | 永久令牌 |
| membershipType | String | 会员类型：`免费`/`白银`/`黄金` |
| status | String | 账号状态：`正常` |
| verifyDeviceId | Integer | 是否验证设备号：0=不验证，1=验证 |
| **banned** | Integer | **是否封禁：0=正常，1=已封禁** |
| streamPushIp | String | 推流服务器IP |
| lastLoginIp | String | 上次登录IP |
| lastLoginAt | String | 上次登录时间 |
| trialInfo | Object | 试用/激活信息 |

---

## trialInfo 结构

### 情况1：已激活用户

```json
{
  "trialRequired": false,
  "activated": true,
  "activationLevel": 1,
  "activationLevelName": "白银",
  "activationExpireAt": "2026-12-16T17:19:21",
  "qualityAccess": ["SD", "HD"]
}
```

| 字段 | 说明 |
|-----|------|
| trialRequired | false = 不需要试用限制 |
| activated | true = 已激活 |
| activationLevel | 激活等级：1=白银，2=黄金 |
| activationLevelName | 等级名称 |
| activationExpireAt | 激活到期时间 |
| qualityAccess | 可用画质：白银=["SD","HD"]，黄金=["SD","HD","FHD","4K"] |

### 情况2：未激活 - 试用中

```json
{
  "trialRequired": true,
  "activated": false,
  "trialEnded": false,
  "currentStage": 1,
  "totalStages": 6,
  "stageSeconds": 1800,
  "remainingSeconds": 1200,
  "usedSeconds": 600
}
```

| 字段 | 说明 |
|-----|------|
| trialRequired | true = 需要试用限制 |
| activated | false = 未激活 |
| trialEnded | false = 今日试用未结束 |
| currentStage | 当前阶段（1-6） |
| totalStages | 总阶段数（6） |
| stageSeconds | 当前阶段总秒数（第1阶段1800秒，第2-6阶段各300秒） |
| remainingSeconds | 当前阶段剩余秒数 |
| usedSeconds | 当前阶段已用秒数 |

### 情况3：未激活 - 今日试用已用完

```json
{
  "trialRequired": true,
  "activated": false,
  "trialEnded": true,
  "currentStage": 6,
  "totalStages": 6,
  "remainingSeconds": 0,
  "message": "今日试用次数已用完"
}
```

---

## iOS 端处理逻辑

```swift
func handleLoginResponse(_ response: LoginResponse) {
    // 1. 检查是否被封禁
    if response.banned == 1 {
        showAlert("账号已被封禁，请联系客服")
        return
    }
    
    // 2. 保存 token
    saveToken(response.token)
    
    // 3. 检查试用/激活状态
    let trialInfo = response.trialInfo
    
    if trialInfo.trialRequired == false {
        // 已激活或非设备端，直接进入主页
        enterMainPage()
    } else if trialInfo.trialEnded == true {
        // 今日试用已用完
        showAlert("今日试用次数已用完，请明天再来或激活会员") {
            exitApp()
        }
    } else {
        // 试用中，进入主页
        enterMainPage()
        // 记录剩余时间，用于倒计时
        startTrialCountdown(trialInfo.remainingSeconds)
    }
}
```

---

## 封禁处理

```swift
// 登录时检查封禁
if httpStatusCode == 403 {
    let banned = response["banned"] as? Bool ?? false
    let banReason = response["banReason"] as? String ?? "未知原因"
    
    if banned {
        showAlert("账号已被封禁\n原因: \(banReason)")
        return
    }
}

// 登录成功后也检查（双重保险）
if response.banned == 1 {
    showAlert("账号已被封禁")
    logout()
    return
}
```

---

## 试用阶段说明

| 阶段 | 时长 | 说明 |
|-----|------|------|
| 第1阶段 | 30分钟 | 首次使用 |
| 第2阶段 | 5分钟 | - |
| 第3阶段 | 5分钟 | - |
| 第4阶段 | 5分钟 | - |
| 第5阶段 | 5分钟 | - |
| 第6阶段 | 5分钟 | 最后一次 |

每天 0:00 重置所有阶段。

---

## 完整请求示例

### cURL

```bash
curl -X POST http://171.80.4.72:9999/api/auth/login \
  -H "Content-Type: application/json" \
  -d '{"data": "AES加密后的账号密码字符串"}'
```

### Swift

```swift
let url = URL(string: "http://171.80.4.72:9999/api/auth/login")!
var request = URLRequest(url: url)
request.httpMethod = "POST"
request.setValue("application/json", forHTTPHeaderField: "Content-Type")

let credentials = "\(username),\(password)"
let encryptedData = AESEncrypt(credentials)
let body = ["data": encryptedData]
request.httpBody = try? JSONSerialization.data(withJSONObject: body)

URLSession.shared.dataTask(with: request) { data, response, error in
    // 处理响应
}.resume()
```

