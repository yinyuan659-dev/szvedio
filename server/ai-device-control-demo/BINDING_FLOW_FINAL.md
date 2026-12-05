# 设备绑定流程 - 最终版（无轮询，双向同步验证）

## 🎯 核心逻辑

**扫码即生成绑定记录，设备端先验证，控制端后验证，双方验证完成后自动绑定成功**

⚠️ **重要顺序要求**：
1. 设备端必须先输入二级密码验证
2. 控制端只能在设备端验证成功后才能验证
3. 控制端验证成功后，绑定立即完成

---

## 📋 绑定流程

### 步骤1：控制端显示二维码

**控制端操作**：
- 调用API获取控制端用户名
- 生成二维码（内容：控制端用户名）
- 显示二维码等待扫描

**API**：
```http
GET /api/binding/qrcode
Authorization: Bearer {control_token}
```

**响应**：
```json
{
    "controlUsername": "xyz789",
    "message": "请在设备端扫描此二维码"
}
```

---

### 步骤2：设备端扫码创建绑定记录

**设备端操作**：
1. 扫描二维码获取 `controlUsername`
2. iOS自动获取当前登录的 `deviceUsername`
3. 立即调用创建绑定接口
4. 返回 `bindingId`

**API**：
```http
POST /api/binding/create
Content-Type: application/json

{
    "deviceUsername": "abc123",  // 当前登录的设备端用户名
    "controlUsername": "xyz789"   // 扫码获取的控制端用户名
}
```

**响应**：
```json
{
    "success": true,
    "bindingId": 1,
    "deviceUsername": "abc123",
    "controlUsername": "xyz789",
    "status": "PENDING",
    "deviceVerified": false,
    "controlVerified": false,
    "message": "绑定记录已创建，请双方输入二级密码"
}
```

**此时绑定记录状态**：
- `status`: PENDING
- `deviceVerified`: false
- `controlVerified`: false

---

### 步骤3：设备端输入二级密码验证（必须先执行）

**设备端操作**：
1. 弹出输入框，用户输入设备端的二级密码
2. 调用验证API
3. 后端验证密码，标记 `deviceVerified = true`
4. 此时状态保持 PENDING，等待控制端验证

**API**：
```http
POST /api/binding/verify-device
Authorization: Bearer {device_token}
Content-Type: application/json

{
    "bindingId": 1,
    "secondaryPassword": "second456"
}
```

**响应**：
```json
{
    "success": true,
    "bindingId": 1,
    "deviceVerified": true,
    "controlVerified": false,
    "status": "PENDING",
    "message": "设备端验证成功，等待控制端验证"
}
```

⚠️ **注意**：设备端验证后，绑定记录保持 PENDING 状态，必须等待控制端也验证后才会变为 ACTIVE

---

### 步骤4：控制端查询待验证的绑定

**控制端操作**：
1. 显示二维码后，定期或手动调用查询接口
2. 查询是否有设备端已扫码并验证的绑定
3. 获取 `bindingId` 和设备信息

**API**：
```http
GET /api/binding/pending
Authorization: Bearer {control_token}
```

**响应（有待验证的绑定）**：
```json
{
    "bindings": [
        {
            "bindingId": 1,
            "deviceUsername": "abc123",
            "deviceId": "9F0B44DC-76A5-433B-8DB8-D3187E05A459",
            "deviceVerified": true,
            "controlVerified": false,
            "createdAt": "2025-11-25T10:30:00",
            "deviceVerifyTime": "2025-11-25T10:30:15"
        }
    ],
    "count": 1
}
```

**响应（没有待验证的绑定）**：
```json
{
    "bindings": [],
    "count": 0
}
```

---

### 步骤5：控制端输入二级密码验证

**控制端操作**：
1. 从查询结果中获取 `bindingId`
2. 弹出输入框，用户输入设备端的二级密码（注意：是设备端的密码）
3. 调用验证API
4. **前置检查**：后端检查设备端是否已验证，如果没有则返回错误
5. 验证二级密码，标记 `controlVerified = true`
6. 双方都已验证，绑定立即成功，返回设备ID

**API**：
```http
POST /api/binding/verify-control
Authorization: Bearer {control_token}
Content-Type: application/json

{
    "bindingId": 1,
    "secondaryPassword": "second456"  // 设备端的二级密码
}
```

**响应（设备端未验证，验证失败）**：
```json
{
    "error": "请先让设备端确认绑定"
}
```

**响应（设备端已验证，绑定成功）**：
```json
{
    "success": true,
    "bindingId": 1,
    "deviceId": "9F0B44DC-76A5-433B-8DB8-D3187E05A459",
    "deviceVerified": true,
    "controlVerified": true,
    "status": "ACTIVE",
    "message": "绑定成功！",
    "bindCompleteTime": "2025-11-25T10:31:00"
}
```

---

### 步骤6：查询绑定状态（可选）

任意一方可以随时查询绑定状态：

**API**：
```http
GET /api/binding/status/1
```

**响应**：
```json
{
    "bindingId": 1,
    "deviceVerified": true,
    "controlVerified": true,
    "status": "ACTIVE",
    "deviceVerifyTime": "2024-11-25T10:30:00",
    "controlVerifyTime": "2024-11-25T10:31:00",
    "bindCompleteTime": "2024-11-25T10:31:00"
}
```

---

## 🔐 关键特性

### 1. 控制端获取 bindingId
- 控制端通过 `/api/binding/pending` 接口查询待验证的绑定
- 可以定期轮询或手动刷新
- 只返回设备端已验证，但控制端未验证的绑定
- 获取 `bindingId` 后，才能进行验证

### 2. 顺序验证
- **必须设备端先验证**，控制端才能验证
- 控制端验证时会检查设备端验证状态
- 控制端验证成功后，绑定立即完成

### 3. 实时反馈
- 每次验证都返回当前状态
- 前端根据响应判断是否绑定成功
- 控制端验证成功后返回设备ID

### 4. 简化流程
```
扫码 → 创建记录 → 设备端验证 → 控制端查询bindingId → 控制端验证 → 自动完成
```

---

## 📊 数据库状态

### DeviceBinding表字段

| 字段 | 类型 | 说明 |
|------|------|------|
| id | BIGINT | 主键 |
| device_user_id | BIGINT | 设备端用户ID |
| control_user_id | BIGINT | 控制端用户ID |
| device_id | VARCHAR | 设备ID |
| control_username | VARCHAR | 控制端用户名 |
| device_verified | BOOLEAN | 设备端是否已验证 |
| control_verified | BOOLEAN | 控制端是否已验证 |
| status | VARCHAR | PENDING/ACTIVE/INACTIVE |
| device_verify_time | DATETIME | 设备端验证时间 |
| control_verify_time | DATETIME | 控制端验证时间 |
| bind_complete_time | DATETIME | 绑定完成时间 |
| created_at | DATETIME | 创建时间 |

### 状态流转

**唯一流程**（必须按此顺序）：

```
扫码 → PENDING (deviceVerified=false, controlVerified=false)
       ↓
设备端验证 → PENDING (deviceVerified=true, controlVerified=false)
       ↓
控制端验证 → ACTIVE (deviceVerified=true, controlVerified=true) ✅
       ↓
    绑定成功，control用户的device_id被更新
```

⚠️ **重要**：如果控制端尝试在设备端未验证时验证，会返回错误："请先让设备端确认绑定"

---

## 💻 前端实现示例

### iOS设备端

```swift
import UIKit
import Alamofire
import AVFoundation

class BindingViewController: UIViewController {
    var currentBindingId: Int?
    
    // 1. 扫描二维码
    func didScanQRCode(controlUsername: String) {
        // 获取当前登录的设备端用户名
        let deviceUsername = UserDefaults.standard.string(forKey: "username") ?? ""
        
        // 2. 创建绑定记录
        createBinding(deviceUsername: deviceUsername, controlUsername: controlUsername)
    }
    
    // 创建绑定记录
    func createBinding(deviceUsername: String, controlUsername: String) {
        let parameters: [String: Any] = [
            "deviceUsername": deviceUsername,
            "controlUsername": controlUsername
        ]
        
        AF.request("http://yourserver.com:9999/api/binding/create",
                   method: .post,
                   parameters: parameters,
                   encoding: JSONEncoding.default)
            .responseJSON { [weak self] response in
                switch response.result {
                case .success(let value):
                    if let json = value as? [String: Any],
                       let bindingId = json["bindingId"] as? Int {
                        self?.currentBindingId = bindingId
                        // 3. 弹出输入二级密码
                        self?.showSecondaryPasswordInput()
                    }
                case .failure(let error):
                    self?.showAlert(message: "创建绑定失败：\(error.localizedDescription)")
                }
            }
    }
    
    // 弹出输入二级密码对话框
    func showSecondaryPasswordInput() {
        let alert = UIAlertController(
            title: "验证二级密码",
            message: "请输入设备端的二级密码",
            preferredStyle: .alert
        )
        
        alert.addTextField { textField in
            textField.isSecureTextEntry = true
            textField.placeholder = "二级密码"
        }
        
        alert.addAction(UIAlertAction(title: "取消", style: .cancel))
        alert.addAction(UIAlertAction(title: "确定", style: .default) { [weak self] _ in
            if let password = alert.textFields?[0].text,
               let bindingId = self?.currentBindingId {
                self?.verifyDevice(bindingId: bindingId, secondaryPassword: password)
            }
        })
        
        present(alert, animated: true)
    }
    
    // 4. 设备端验证
    func verifyDevice(bindingId: Int, secondaryPassword: String) {
        let parameters: [String: Any] = [
            "bindingId": bindingId,
            "secondaryPassword": secondaryPassword
        ]
        
        let token = UserDefaults.standard.string(forKey: "token") ?? ""
        
        AF.request("http://yourserver.com:9999/api/binding/verify-device",
                   method: .post,
                   parameters: parameters,
                   encoding: JSONEncoding.default,
                   headers: ["Authorization": "Bearer \(token)"])
            .responseJSON { [weak self] response in
                switch response.result {
                case .success(let value):
                    if let json = value as? [String: Any] {
                        let status = json["status"] as? String ?? ""
                        let message = json["message"] as? String ?? ""
                        
                        if status == "ACTIVE" {
                            self?.showAlert(message: "🎉 \(message)")
                        } else {
                            self?.showAlert(message: message)
                        }
                    }
                case .failure(let error):
                    self?.showAlert(message: "验证失败：\(error.localizedDescription)")
                }
            }
    }
    
    func showAlert(message: String) {
        let alert = UIAlertController(title: nil, message: message, preferredStyle: .alert)
        alert.addAction(UIAlertAction(title: "确定", style: .default))
        present(alert, animated: true)
    }
}
```

### JavaScript控制端

```javascript
// 1. 显示二维码
async function showQRCode() {
    const response = await fetch('/api/binding/qrcode', {
        headers: {
            'Authorization': `Bearer ${controlToken}`
        }
    });
    const data = await response.json();
    
    // 生成二维码
    QRCode.toDataURL(data.controlUsername, (err, url) => {
        document.getElementById('qrcode').src = url;
    });
    
    // 显示二维码后，开始轮询待验证的绑定
    startPollingPendingBindings();
}

// 2. 轮询查询待验证的绑定
let pollingInterval;
async function startPollingPendingBindings() {
    // 每3秒查询一次
    pollingInterval = setInterval(async () => {
        const response = await fetch('/api/binding/pending', {
            headers: {
                'Authorization': `Bearer ${controlToken}`
            }
        });
        const data = await response.json();
        
        if (data.count > 0) {
            // 有待验证的绑定，停止轮询
            clearInterval(pollingInterval);
            
            // 获取第一个待验证的绑定
            const binding = data.bindings[0];
            
            // 提示用户验证
            showVerifyPrompt(binding);
        }
    }, 3000);
}

// 3. 显示验证提示
function showVerifyPrompt(binding) {
    const deviceInfo = `设备用户: ${binding.deviceUsername}\n设备ID: ${binding.deviceId}`;
    alert(`有新的设备请求绑定！\n${deviceInfo}`);
    
    // 弹出输入框
    verifyControl(binding.bindingId);
}

// 4. 控制端验证
async function verifyControl(bindingId) {
    const secondaryPassword = prompt('请输入设备端的二级密码：');
    
    if (!secondaryPassword) return;
    
    const response = await fetch('/api/binding/verify-control', {
        method: 'POST',
        headers: {
            'Authorization': `Bearer ${controlToken}`,
            'Content-Type': 'application/json'
        },
        body: JSON.stringify({
            bindingId: bindingId,
            secondaryPassword: secondaryPassword
        })
    });
    
    const data = await response.json();
    
    if (data.status === 'ACTIVE') {
        alert('🎉 ' + data.message);
    } else {
        alert(data.message || data.error);
    }
}
```

---

## 🧪 API测试示例

### 完整流程测试

```bash
# 1. 控制端获取二维码数据
curl -X GET http://localhost:9999/api/binding/qrcode \
  -H "Authorization: Bearer {control_token}"
# 响应：{"controlUsername": "xyz789"}

# 2. 创建绑定记录（设备端扫码后调用）
curl -X POST http://localhost:9999/api/binding/create \
  -H "Content-Type: application/json" \
  -d '{
    "deviceUsername": "abc123",
    "controlUsername": "xyz789"
  }'
# 响应：{"bindingId": 1, "status": "PENDING", "deviceVerified": false, "controlVerified": false}

# 3. 设备端验证
curl -X POST http://localhost:9999/api/binding/verify-device \
  -H "Authorization: Bearer {device_token}" \
  -H "Content-Type: application/json" \
  -d '{
    "bindingId": 1,
    "secondaryPassword": "second456"
  }'
# 响应：{"deviceVerified": true, "controlVerified": false, "status": "PENDING"}

# 4. 控制端查询待验证的绑定（获取bindingId）
curl -X GET http://localhost:9999/api/binding/pending \
  -H "Authorization: Bearer {control_token}"
# 响应：{"bindings": [{"bindingId": 1, "deviceUsername": "abc123", "deviceId": "...", "deviceVerified": true, "controlVerified": false}], "count": 1}

# 5. 控制端验证
curl -X POST http://localhost:9999/api/binding/verify-control \
  -H "Authorization: Bearer {control_token}" \
  -H "Content-Type: application/json" \
  -d '{
    "bindingId": 1,
    "secondaryPassword": "second456"
  }'
# 响应：{"deviceVerified": true, "controlVerified": true, "status": "ACTIVE", "deviceId": "9F0B44DC-76A5-433B-8DB8-D3187E05A459"} ✅

# 6. 查询绑定状态（可选）
curl -X GET http://localhost:9999/api/binding/status/1
# 响应：完整的绑定信息
```

---

## 📖 API汇总

| 方法 | 端点 | 说明 | 调用端 |
|------|------|------|--------|
| GET | `/api/binding/qrcode` | 获取控制端用户名（生成二维码） | 控制端 |
| POST | `/api/binding/create` | 创建绑定记录 | 设备端（扫码后） |
| POST | `/api/binding/verify-device` | 设备端验证二级密码 | 设备端 |
| GET | `/api/binding/pending` | 查询待验证的绑定（获取bindingId） | 控制端 |
| POST | `/api/binding/verify-control` | 控制端验证二级密码 | 控制端 |
| GET | `/api/binding/status/{id}` | 查询绑定状态 | 任意端 |
| GET | `/api/binding/list` | 获取已绑定列表 | 设备端 |
| DELETE | `/api/binding/unbind/{id}` | 解绑 | 设备端 |

---

## ✨ 优势

### 与V2.0（轮询版）对比

| 特性 | V2.0（轮询） | 最终版（无轮询） |
|------|-------------|-----------------|
| 轮询 | ✅ 需要 | ❌ 不需要 |
| 实时性 | 3秒延迟 | 立即响应 |
| 服务器压力 | 高（频繁请求） | 低（按需请求） |
| 前端复杂度 | 高（定时器） | 低（简单调用） |
| 用户体验 | 较好 | 优秀 |

---

## 🔔 通知机制（可选）

虽然不需要轮询，但可以使用WebSocket推送通知：

```javascript
// 控制端订阅WebSocket
stomp.subscribe('/user/queue/binding-notify', function(message) {
    const data = JSON.parse(message.body);
    if (data.action === 'VERIFY_NEEDED') {
        verifyControl(data.bindingId);
    }
});
```

---

## 🎯 核心要点

1. **扫码即创建**：扫码后立即创建绑定记录
2. **双方独立**：两端各自验证，互不依赖
3. **自动检测**：任意一方验证后自动检查是否完成
4. **无需轮询**：前端不需要定时查询
5. **简单高效**：流程简单，性能优秀

---

## 修改日期

**2024-11-25** - 最终版：取消轮询，双方独立验证，自动检测完成

