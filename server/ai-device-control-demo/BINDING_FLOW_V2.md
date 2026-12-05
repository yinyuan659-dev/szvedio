# 设备绑定流程 V2.0（双向验证）

## 🔄 新绑定流程

### 核心改变
```diff
- 旧流程：控制端生成绑定码 → 设备端扫码输入二级密码 → 直接绑定
+ 新流程：控制端显示用户名二维码 → 设备端扫码输入二级密码 → 控制端也输入二级密码 → 双向验证通过 → 绑定成功
```

---

## 📱 完整绑定流程

### 步骤1：控制端显示二维码

**控制端操作**：
1. 打开"绑定设备"页面
2. 调用API获取自己的用户名
3. 将用户名生成二维码显示
4. 等待设备端扫码

**API**：
```http
GET /api/binding/qrcode
Authorization: Bearer {control_jwt_token}
```

**响应**：
```json
{
    "controlUsername": "xyz789",
    "message": "请让设备端扫描此二维码"
}
```

**前端生成二维码**：
```javascript
// 将controlUsername生成二维码
QRCode.toDataURL("xyz789", (err, url) => {
    document.getElementById('qrcode').src = url;
});
```

---

### 步骤2：设备端扫码发起绑定请求

**设备端操作**：
1. 扫描控制端的二维码，获取 `controlUsername`
2. 弹出输入框，用户输入设备端的**二级密码**
3. 调用API发起绑定请求
4. 显示"等待控制端确认..."

**API**：
```http
POST /api/binding/request
Authorization: Bearer {device_jwt_token}
Content-Type: application/json

{
    "controlUsername": "xyz789",  // 扫码获取
    "secondaryPassword": "second456"  // 用户输入
}
```

**响应**：
```json
{
    "success": true,
    "status": "PENDING",
    "message": "绑定请求已发送，请等待控制端确认",
    "deviceUsername": "abc123",
    "controlUsername": "xyz789",
    "bindingId": 1
}
```

**状态**：绑定记录创建，状态为 `PENDING`（待确认）

---

### 步骤3：控制端轮询待确认请求

**控制端操作**：
1. 轮询或通过WebSocket接收通知
2. 发现有新的绑定请求
3. 显示提示："设备 abc123 请求绑定"
4. 弹出输入框，要求输入设备端的**二级密码**

**API（轮询）**：
```http
GET /api/binding/pending
Authorization: Bearer {control_jwt_token}
```

**响应**：
```json
{
    "bindings": [
        {
            "bindingId": 1,
            "deviceUsername": "abc123",
            "deviceId": "E621E1F8-C36C-495A-93FC-0C247A3E6E5F",
            "requestTime": "2024-11-25T10:30:00",
            "status": "PENDING"
        }
    ],
    "count": 1
}
```

---

### 步骤4：控制端确认绑定

**控制端操作**：
1. 用户输入设备端的**二级密码**
2. 调用确认API
3. 后端验证二级密码
4. 验证通过 → 绑定成功

**API**：
```http
POST /api/binding/confirm
Authorization: Bearer {control_jwt_token}
Content-Type: application/json

{
    "bindingId": 1,
    "secondaryPassword": "second456"  // 控制端输入的设备端二级密码
}
```

**响应成功**：
```json
{
    "success": true,
    "status": "ACTIVE",
    "message": "绑定确认成功",
    "deviceUsername": "abc123",
    "controlUsername": "xyz789",
    "bindingId": 1,
    "confirmTime": "2024-11-25T10:31:00"
}
```

**响应失败（密码错误）**：
```json
{
    "error": "设备端二级密码错误，绑定失败"
}
```

**状态**：绑定记录状态更新为 `ACTIVE`（已确认）

---

## 🔐 安全验证机制

### 双重验证
1. **设备端验证**：设备端发起请求时验证自己的二级密码
2. **控制端验证**：控制端确认时也需要输入相同的二级密码

### 为什么需要双重验证？
- ✅ 防止恶意扫码：即使有人扫了二维码，没有二级密码也无法绑定
- ✅ 控制端确认：控制端必须知道设备端的二级密码才能完成绑定
- ✅ 双向授权：两端都需要确认，增强安全性

---

## 📊 数据库状态

### DeviceBinding 表结构

| 字段 | 类型 | 说明 |
|------|------|------|
| id | BIGINT | 主键 |
| device_user_id | BIGINT | 设备端用户ID |
| control_user_id | BIGINT | 控制端用户ID |
| device_id | VARCHAR | 设备ID |
| control_username | VARCHAR | 控制端用户名（用于二维码） |
| status | VARCHAR | 状态：PENDING/ACTIVE/INACTIVE |
| request_time | DATETIME | 发起绑定请求时间 |
| confirm_time | DATETIME | 确认绑定时间 |
| created_at | DATETIME | 创建时间 |

### 状态流转

```
NULL → PENDING → ACTIVE → INACTIVE
       (待确认)  (已确认)  (已解绑)
```

---

## 🖥️ 前端实现示例

### 控制端：生成二维码

```javascript
// 1. 获取控制端用户名
async function generateQRCode() {
    const response = await fetch('/api/binding/qrcode', {
        headers: {
            'Authorization': `Bearer ${controlToken}`
        }
    });
    const data = await response.json();
    
    // 2. 生成二维码
    QRCode.toDataURL(data.controlUsername, (err, url) => {
        document.getElementById('qrcode').src = url;
    });
    
    // 3. 开始轮询待确认请求
    startPollingPendingRequests();
}

// 轮询待确认请求
function startPollingPendingRequests() {
    setInterval(async () => {
        const response = await fetch('/api/binding/pending', {
            headers: {
                'Authorization': `Bearer ${controlToken}`
            }
        });
        const data = await response.json();
        
        if (data.count > 0) {
            // 显示待确认请求
            showPendingRequest(data.bindings[0]);
        }
    }, 3000);  // 每3秒轮询一次
}

// 显示待确认请求并要求输入二级密码
function showPendingRequest(binding) {
    const secondaryPassword = prompt(
        `设备 ${binding.deviceUsername} 请求绑定\n请输入该设备的二级密码：`
    );
    
    if (secondaryPassword) {
        confirmBinding(binding.bindingId, secondaryPassword);
    }
}

// 确认绑定
async function confirmBinding(bindingId, secondaryPassword) {
    const response = await fetch('/api/binding/confirm', {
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
    if (data.success) {
        alert('绑定成功！');
    } else {
        alert('绑定失败：' + (data.error || '未知错误'));
    }
}
```

### 设备端：扫码发起绑定

```swift
import AVFoundation
import Alamofire

class BindingViewController: UIViewController {
    
    // 1. 扫描二维码
    func startQRCodeScanning() {
        // AVFoundation 扫描二维码代码省略
        // 扫描到controlUsername后调用
    }
    
    // 2. 扫码成功，弹出输入二级密码
    func didScanQRCode(controlUsername: String) {
        let alert = UIAlertController(
            title: "输入二级密码",
            message: "请输入您的设备二级密码以发起绑定",
            preferredStyle: .alert
        )
        
        alert.addTextField { textField in
            textField.isSecureTextEntry = true
            textField.placeholder = "二级密码"
        }
        
        alert.addAction(UIAlertAction(title: "取消", style: .cancel))
        alert.addAction(UIAlertAction(title: "确定", style: .default) { [weak self] _ in
            if let secondaryPassword = alert.textFields?[0].text {
                self?.requestBinding(controlUsername: controlUsername, 
                                    secondaryPassword: secondaryPassword)
            }
        })
        
        present(alert, animated: true)
    }
    
    // 3. 发起绑定请求
    func requestBinding(controlUsername: String, secondaryPassword: String) {
        let parameters: [String: Any] = [
            "controlUsername": controlUsername,
            "secondaryPassword": secondaryPassword
        ]
        
        AF.request("http://yourserver.com:9999/api/binding/request",
                   method: .post,
                   parameters: parameters,
                   encoding: JSONEncoding.default,
                   headers: ["Authorization": "Bearer \(deviceToken)"])
            .responseJSON { response in
                switch response.result {
                case .success(let value):
                    if let json = value as? [String: Any],
                       let message = json["message"] as? String {
                        self.showAlert(message: message)
                    }
                case .failure(let error):
                    self.showAlert(message: "绑定请求失败：\(error.localizedDescription)")
                }
            }
    }
}
```

---

## 🔔 通知机制（可选优化）

### 使用WebSocket实时通知

代替轮询，可以使用WebSocket推送通知：

```javascript
// 控制端订阅WebSocket
const socket = new SockJS('/ws');
const stomp = Stomp.over(socket);

stomp.connect({}, function(frame) {
    // 订阅待确认绑定通知
    stomp.subscribe('/user/queue/binding-requests', function(message) {
        const binding = JSON.parse(message.body);
        showPendingRequest(binding);
    });
});
```

---

## 📝 API汇总

| 方法 | 端点 | 说明 | 用户端 |
|------|------|------|--------|
| GET | `/api/binding/qrcode` | 获取控制端用户名（生成二维码） | 控制端 |
| POST | `/api/binding/request` | 发起绑定请求 | 设备端 |
| GET | `/api/binding/pending` | 获取待确认的绑定请求 | 控制端 |
| POST | `/api/binding/confirm` | 确认绑定 | 控制端 |
| GET | `/api/binding/list` | 获取已绑定列表 | 设备端 |
| DELETE | `/api/binding/unbind/{id}` | 解绑 | 设备端 |

---

## 🧪 测试用例

### 测试1：正常绑定流程

```bash
# 步骤1：控制端获取二维码数据
curl -X GET http://localhost:9999/api/binding/qrcode \
  -H "Authorization: Bearer {control_token}"
# 响应：{"controlUsername": "xyz789"}

# 步骤2：设备端发起绑定请求
curl -X POST http://localhost:9999/api/binding/request \
  -H "Authorization: Bearer {device_token}" \
  -H "Content-Type: application/json" \
  -d '{
    "controlUsername": "xyz789",
    "secondaryPassword": "second456"
  }'
# 响应：{"status": "PENDING", "bindingId": 1}

# 步骤3：控制端查询待确认请求
curl -X GET http://localhost:9999/api/binding/pending \
  -H "Authorization: Bearer {control_token}"
# 响应：{"bindings": [{"bindingId": 1, "deviceUsername": "abc123"}]}

# 步骤4：控制端确认绑定
curl -X POST http://localhost:9999/api/binding/confirm \
  -H "Authorization: Bearer {control_token}" \
  -H "Content-Type: application/json" \
  -d '{
    "bindingId": 1,
    "secondaryPassword": "second456"
  }'
# 响应：{"status": "ACTIVE", "message": "绑定确认成功"}
```

### 测试2：二级密码错误

```bash
# 控制端输入错误的二级密码
curl -X POST http://localhost:9999/api/binding/confirm \
  -H "Authorization: Bearer {control_token}" \
  -H "Content-Type: application/json" \
  -d '{
    "bindingId": 1,
    "secondaryPassword": "wrong_password"
  }'
# 响应：{"error": "设备端二级密码错误，绑定失败"}
```

---

## 🎯 关键点

### ✅ 必须理解的
1. **二维码内容**：只包含控制端用户名，不是复杂的绑定码
2. **双重验证**：设备端和控制端都要输入设备端的二级密码
3. **两步流程**：
   - 第一步：设备端发起请求（PENDING）
   - 第二步：控制端确认（ACTIVE）
4. **轮询或推送**：控制端需要知道有新的绑定请求

### ❌ 常见误区
1. ❌ 控制端不需要输入自己的密码
2. ❌ 二维码不是绑定码，是控制端用户名
3. ❌ 不是一步完成，需要两步确认

---

## 📖 相关文档

- [完整API文档](API_BINDING_GUIDE.md)
- [最终注册流程](FINAL_UPDATE_SUMMARY.md)
- [用户名注册说明](USERNAME_UPDATE.md)

---

## 🔄 与旧版本的区别

| 特性 | V1.0 | V2.0（当前） |
|------|------|-------------|
| 二维码内容 | 绑定码（复杂） | 控制端用户名（简单） |
| 验证方式 | 单向（设备端） | 双向（两端都验证） |
| 绑定状态 | 直接ACTIVE | PENDING → ACTIVE |
| 控制端操作 | 只生成二维码 | 需要输入二级密码确认 |

---

## 修改日期

**2024-11-25** - 实现双向验证绑定流程

