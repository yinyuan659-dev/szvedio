# iOS 前端激活接口对接文档

## 概述

激活功能允许用户通过输入激活码来获取会员权限，解除试用限制。

### 会员等级

| 等级 | 名称 | 可用画质 |
|------|------|----------|
| 1 | 白银 | 标清、高清 |
| 2 | 黄金 | 标清、高清、超清、4K |

### 激活有效期
- 激活后有效期：**1年**
- 到期后需要重新激活

---

## 🔑 激活接口

### 请求

```
POST /api/activation/activate
Content-Type: application/json
Authorization: Bearer {JWT_TOKEN}
```

### 请求参数

```json
{
    "code": "XXXX-XXXX-XXXX-XXXX"
}
```

| 参数 | 类型 | 必填 | 说明 |
|------|------|------|------|
| code | String | 是 | 激活码（支持带横杠或不带横杠） |

### 激活码格式
- 标准格式：`XXXX-XXXX-XXXX-XXXX`（16位，含3个横杠）
- 也支持：`XXXXXXXXXXXXXXXX`（16位，不含横杠）
- 后端会自动格式化

### 成功响应

```json
{
    "success": true,
    "level": 2,
    "levelName": "黄金",
    "expireAt": "2026-12-16T10:30:00",
    "message": "激活成功！等级: 黄金，有效期至: 2026-12-16"
}
```

| 字段 | 类型 | 说明 |
|------|------|------|
| success | Boolean | 是否成功 |
| level | Integer | 会员等级 (1=白银, 2=黄金) |
| levelName | String | 等级名称 |
| expireAt | String | 到期时间 |
| message | String | 提示信息 |

### 失败响应

```json
{
    "error": "错误信息"
}
```

### 错误码说明

| 错误信息 | 说明 | 处理方式 |
|----------|------|----------|
| 激活码不能为空 | 未传入激活码 | 提示用户输入激活码 |
| 激活码无效 | 激活码不存在或签名错误 | 提示用户检查激活码 |
| 激活码已被使用 | 该激活码已被其他用户使用 | 提示用户联系代理获取新码 |
| 激活码已过期 | 激活码超过有效期 | 提示用户联系代理获取新码 |
| 您的账号已激活，有效期至: xxx | 用户已有有效激活 | 显示当前激活信息 |
| 无效的token | JWT token无效或过期 | 重新登录 |

---

## 📋 获取激活状态接口（通过Token）

### 请求

```
GET /api/activation/status
Authorization: Bearer {JWT_TOKEN}
```

### 未激活用户响应

```json
{
    "trialRequired": true,
    "activated": false,
    "trialEnded": false,
    "currentStage": 2,
    "totalStages": 6,
    "stageSeconds": 300,
    "remainingSeconds": 180,
    "usedSeconds": 120
}
```

### 已激活用户响应

```json
{
    "trialRequired": false,
    "activated": true,
    "activationLevel": 2,
    "activationLevelName": "黄金",
    "activationExpireAt": "2026-12-16T10:30:00",
    "qualityAccess": ["标清", "高清", "超清", "4K"]
}
```

### 激活已过期用户响应

```json
{
    "trialRequired": true,
    "activated": false,
    "expired": true,
    "expiredAt": "2025-12-16T10:30:00",
    "trialEnded": false,
    "currentStage": 1,
    "remainingSeconds": 1800
}
```

---

## 📱 根据设备ID获取状态接口

### 请求

```
GET /api/activation/device/{deviceId}
```

**无需Token**，直接通过设备ID查询。

### 请求示例

```
GET /api/activation/device/abc123
```

### 成功响应（未激活用户）

```json
{
    "deviceId": "abc123",
    "username": "testuser",
    "online": true,
    "publishStatus": 1,
    "lastUpdateTime": 1702715400000,
    
    "trialRequired": true,
    "activated": false,
    "trialEnded": false,
    "currentStage": 2,
    "totalStages": 6,
    "stageSeconds": 300,
    "remainingSeconds": 180,
    "usedSeconds": 120
}
```

### 成功响应（已激活用户）

```json
{
    "deviceId": "abc123",
    "username": "testuser",
    "online": true,
    "publishStatus": 1,
    "lastUpdateTime": 1702715400000,
    
    "trialRequired": false,
    "activated": true,
    "activationLevel": 2,
    "activationLevelName": "黄金",
    "activationExpireAt": "2026-01-01T00:00:00",
    "qualityAccess": ["标清", "高清", "超清", "4K"]
}
```

### 设备不存在/离线响应

```json
{
    "deviceId": "abc123",
    "error": "设备不存在或已离线",
    "online": false
}
```

### 设备未关联用户响应

```json
{
    "deviceId": "abc123",
    "error": "设备未关联用户",
    "online": true
}
```

### 字段说明

| 字段 | 类型 | 说明 |
|------|------|------|
| deviceId | String | 设备ID |
| username | String | 关联的用户名 |
| online | Boolean | 设备是否在线 |
| publishStatus | Integer | 推流状态 (0=未推流, 1=推流中) |
| lastUpdateTime | Long | 最后更新时间戳(毫秒) |
| trialRequired | Boolean | 是否需要试用限制 |
| activated | Boolean | 是否已激活 |
| ... | ... | 其他字段同上述接口 |

---

## 📱 iOS 对接示例代码

### 激活码输入界面

```swift
import UIKit

class ActivationViewController: UIViewController {
    
    @IBOutlet weak var codeTextField: UITextField!
    @IBOutlet weak var activateButton: UIButton!
    @IBOutlet weak var statusLabel: UILabel!
    
    override func viewDidLoad() {
        super.viewDidLoad()
        checkCurrentStatus()
    }
    
    // 检查当前激活状态
    func checkCurrentStatus() {
        guard let token = UserDefaults.standard.string(forKey: "jwt_token") else {
            return
        }
        
        var request = URLRequest(url: URL(string: "https://your-api.com/api/activation/status")!)
        request.httpMethod = "GET"
        request.setValue("Bearer \(token)", forHTTPHeaderField: "Authorization")
        
        URLSession.shared.dataTask(with: request) { [weak self] data, response, error in
            guard let data = data,
                  let json = try? JSONSerialization.jsonObject(with: data) as? [String: Any] else {
                return
            }
            
            DispatchQueue.main.async {
                self?.updateStatusUI(json)
            }
        }.resume()
    }
    
    // 更新状态显示
    func updateStatusUI(_ status: [String: Any]) {
        let activated = status["activated"] as? Bool ?? false
        
        if activated {
            let levelName = status["activationLevelName"] as? String ?? ""
            let expireAt = status["activationExpireAt"] as? String ?? ""
            
            statusLabel.text = "已激活: \(levelName) 会员\n有效期至: \(expireAt.prefix(10))"
            statusLabel.textColor = .systemGreen
            
            codeTextField.isEnabled = false
            activateButton.isEnabled = false
            activateButton.setTitle("已激活", for: .normal)
        } else {
            // 检查是否过期
            if let expired = status["expired"] as? Bool, expired {
                statusLabel.text = "会员已过期，请重新激活"
                statusLabel.textColor = .systemOrange
            } else {
                statusLabel.text = "未激活，请输入激活码"
                statusLabel.textColor = .systemGray
            }
        }
    }
    
    // 激活按钮点击
    @IBAction func activateButtonTapped(_ sender: UIButton) {
        guard let code = codeTextField.text, !code.isEmpty else {
            showAlert(title: "提示", message: "请输入激活码")
            return
        }
        
        activateWithCode(code)
    }
    
    // 调用激活接口
    func activateWithCode(_ code: String) {
        guard let token = UserDefaults.standard.string(forKey: "jwt_token") else {
            showAlert(title: "错误", message: "请先登录")
            return
        }
        
        // 显示加载中
        activateButton.isEnabled = false
        activateButton.setTitle("激活中...", for: .normal)
        
        var request = URLRequest(url: URL(string: "https://your-api.com/api/activation/activate")!)
        request.httpMethod = "POST"
        request.setValue("application/json", forHTTPHeaderField: "Content-Type")
        request.setValue("Bearer \(token)", forHTTPHeaderField: "Authorization")
        
        let body: [String: Any] = ["code": code]
        request.httpBody = try? JSONSerialization.data(withJSONObject: body)
        
        URLSession.shared.dataTask(with: request) { [weak self] data, response, error in
            DispatchQueue.main.async {
                self?.activateButton.isEnabled = true
                self?.activateButton.setTitle("激活", for: .normal)
                
                guard let data = data,
                      let json = try? JSONSerialization.jsonObject(with: data) as? [String: Any] else {
                    self?.showAlert(title: "错误", message: "网络请求失败")
                    return
                }
                
                self?.handleActivationResponse(json)
            }
        }.resume()
    }
    
    // 处理激活响应
    func handleActivationResponse(_ response: [String: Any]) {
        if let success = response["success"] as? Bool, success {
            // 激活成功
            let message = response["message"] as? String ?? "激活成功"
            let levelName = response["levelName"] as? String ?? ""
            
            showAlert(title: "激活成功 🎉", message: message) { [weak self] in
                // 刷新状态
                self?.checkCurrentStatus()
                // 可选：返回上一页或刷新主页
                // self?.navigationController?.popViewController(animated: true)
            }
        } else {
            // 激活失败
            let error = response["error"] as? String ?? "激活失败"
            showAlert(title: "激活失败", message: error)
        }
    }
    
    // 显示弹框
    func showAlert(title: String, message: String, completion: (() -> Void)? = nil) {
        let alert = UIAlertController(title: title, message: message, preferredStyle: .alert)
        alert.addAction(UIAlertAction(title: "确定", style: .default) { _ in
            completion?()
        })
        present(alert, animated: true)
    }
}
```

### 激活码格式化输入

```swift
extension ActivationViewController: UITextFieldDelegate {
    
    func textField(_ textField: UITextField, shouldChangeCharactersIn range: NSRange, replacementString string: String) -> Bool {
        // 只允许字母和数字
        let allowedCharacters = CharacterSet.alphanumerics
        let characterSet = CharacterSet(charactersIn: string.uppercased())
        if !allowedCharacters.isSuperset(of: characterSet) && !string.isEmpty {
            return false
        }
        
        // 获取当前文本
        var currentText = textField.text ?? ""
        currentText = currentText.replacingOccurrences(of: "-", with: "")
        
        // 计算新文本
        if string.isEmpty {
            // 删除
            if !currentText.isEmpty {
                currentText.removeLast()
            }
        } else {
            currentText += string.uppercased()
        }
        
        // 限制16个字符
        if currentText.count > 16 {
            return false
        }
        
        // 格式化显示（每4个字符加横杠）
        var formatted = ""
        for (index, char) in currentText.enumerated() {
            if index > 0 && index % 4 == 0 {
                formatted += "-"
            }
            formatted += String(char)
        }
        
        textField.text = formatted
        return false
    }
}
```

---

## 📊 激活流程图

```
┌─────────────────────────────────────────────────────────────────┐
│                      用户进入激活页面                            │
└─────────────────────────────────────────────────────────────────┘
                              │
                              ▼
                    ┌─────────────────┐
                    │  检查激活状态    │
                    │ GET /status     │
                    └─────────────────┘
                              │
                              ▼
              ┌───────────────────────────────┐
              │     activated == true ?       │
              └───────────────────────────────┘
                     │                │
                   Yes               No
                     │                │
                     ▼                ▼
              ┌──────────┐    ┌─────────────────┐
              │ 显示已激活 │    │ 显示激活码输入框 │
              │ 信息和到期 │    │                 │
              │ 时间      │    └─────────────────┘
              └──────────┘            │
                                      ▼
                             ┌─────────────────┐
                             │ 用户输入激活码   │
                             │ 点击激活按钮     │
                             └─────────────────┘
                                      │
                                      ▼
                             ┌─────────────────┐
                             │ POST /activate  │
                             └─────────────────┘
                                      │
                              ┌───────┴───────┐
                            成功             失败
                              │               │
                              ▼               ▼
                    ┌──────────────┐  ┌──────────────┐
                    │ 显示成功提示  │  │ 显示错误信息  │
                    │ 等级和有效期  │  │ 重新输入     │
                    └──────────────┘  └──────────────┘
```

---

## ⚠️ 注意事项

1. **Token 必须有效**：所有接口都需要在 Header 中携带有效的 JWT Token
2. **激活码格式**：支持 `XXXX-XXXX-XXXX-XXXX` 或 `XXXXXXXXXXXXXXXX` 格式
3. **激活码一次性**：每个激活码只能使用一次，使用后无法再用
4. **已激活不可重复激活**：已有有效激活的用户无法使用新激活码
5. **过期后可重新激活**：会员到期后可以使用新激活码重新激活

---

## 📝 字段说明汇总

| 字段 | 类型 | 说明 |
|------|------|------|
| activated | Boolean | 是否已激活且有效 |
| activationLevel | Integer | 会员等级 (1=白银, 2=黄金) |
| activationLevelName | String | 等级名称 |
| activationExpireAt | String | 到期时间 (ISO 8601格式) |
| qualityAccess | Array | 可用画质列表 |
| expired | Boolean | 之前激活过但已过期 |
| expiredAt | String | 过期时间 |
| trialRequired | Boolean | 是否需要试用限制 |
| trialEnded | Boolean | 当天试用是否已用完 |

---

---

## ⚙️ 试用时间配置接口（管理后台使用）

> ⚠️⚠️⚠️ **【测试阶段专用】** ⚠️⚠️⚠️
> 
> 以下 `POST /trial/config` 和 `POST /trial/reset` 接口仅供测试阶段使用！
> 
> **正式上线前必须删除这两个接口！**
> 
> 上线后试用时间配置应固定，不允许动态修改。

### 获取当前配置

```
GET /api/activation/trial/config
```

**响应示例**：
```json
{
    "config": "30,5",
    "stage1Minutes": 30,
    "stage2to6Minutes": 5,
    "totalStages": 6,
    "totalDailyMinutes": 55
}
```

### 修改试用时间配置 🚨【测试接口，上线删除】

```
POST /api/activation/trial/config
Content-Type: application/json

{
    "config": "30,5"
}
```

**参数说明**：
- `config`：格式 `A,B`
  - `A` = 第1阶段分钟数
  - `B` = 第2-6阶段分钟数（每个阶段相同）

**示例**：
- `"30,5"` → 第1阶段30分钟，第2-6阶段各5分钟，每日共55分钟
- `"60,10"` → 第1阶段60分钟，第2-6阶段各10分钟，每日共110分钟

**响应示例**：
```json
{
    "success": true,
    "config": "30,5",
    "stage1Minutes": 30,
    "stage2to6Minutes": 5,
    "totalDailyMinutes": 55,
    "resetUserCount": 10,
    "message": "配置已更新，已重置 10 个未激活账号"
}
```

**⚠️ 注意**：修改配置后，所有未激活账号会被重置到初始状态（第1阶段，0秒）！

### 手动重置所有未激活账号 🚨【测试接口，上线删除】

```
POST /api/activation/trial/reset
```

不修改配置，只重置所有未激活账号到初始状态。

> ⚠️ 此接口仅测试使用，正式上线前删除！

**响应示例**：
```json
{
    "success": true,
    "resetUserCount": 10,
    "message": "已重置 10 个未激活账号"
}
```

---

## 版本记录

| 版本 | 日期 | 说明 |
|------|------|------|
| 1.1 | 2025-12-16 | 添加试用时间配置接口 |
| 1.0 | 2025-12-16 | 初始版本 |

