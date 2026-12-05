# 最终注册流程说明

## 📢 最新要求（2024-11-25）

### 核心变更

1. **用户名由用户手动输入**（不再自动生成）
2. **deviceId必须由iOS提供**（不能为空）
3. **每个设备只能注册一次**

---

## 注册流程

### 1️⃣ 设备端注册

#### 用户操作
```
1. 打开APP（iOS）
2. 输入6位用户名（如：abc123）← 用户手动输入
3. 输入密码
4. 输入二级密码
5. 回答3个密保问题
6. 点击注册
```

#### 后台处理
```
1. APP自动获取deviceId（IDFV）← 用户无感知
2. 验证用户名唯一性
3. 验证设备是否已注册
4. 创建账号
5. 返回结果
```

#### API请求
```json
POST /api/auth/register/device

{
    "username": "abc123",        // ⭐ 用户输入
    "deviceId": "E621E1F8...",   // ⭐ iOS自动获取
    "password": "myPass123",
    "secondaryPassword": "secondPass456",
    "securityQuestion1": "您的出生年月日是？",
    "securityAnswer1": "19900101",
    "securityQuestion2": "您的老家是哪里？",
    "securityAnswer2": "北京",
    "securityQuestion3": "您最喜欢干的事是？",
    "securityAnswer3": "旅游"
}
```

#### 验证规则
- ✅ `username`：必填，6位，字母或数字，全局唯一
- ✅ `deviceId`：必填，iOS自动获取，每个设备只能注册一次
- ✅ `password`：6-20位
- ✅ `secondaryPassword`：6-20位

---

### 2️⃣ 控制端注册

#### 用户操作
```
1. 打开APP
2. 输入6位用户名（如：xyz789）← 用户手动输入
3. 输入密码
4. 点击注册
```

#### API请求
```json
POST /api/auth/register/control

{
    "username": "xyz789",        // ⭐ 用户输入
    "password": "myPass123"
}
```

#### 验证规则
- ✅ `username`：必填，6位，字母或数字，全局唯一
- ✅ `password`：6-20位

---

## UI设计

### 设备端注册界面

```
┌───────────────────────────────────┐
│      📱 设备端注册                │
├───────────────────────────────────┤
│                                   │
│  用户名（6位字母或数字）          │
│  ┌─────────────────────────────┐ │
│  │ abc123                      │ │
│  └─────────────────────────────┘ │
│  ✓ 用户名可用                    │
│                                   │
│  密码                            │
│  ┌─────────────────────────────┐ │
│  │ ••••••••                    │ │
│  └─────────────────────────────┘ │
│                                   │
│  二级密码                         │
│  ┌─────────────────────────────┐ │
│  │ ••••••••                    │ │
│  └─────────────────────────────┘ │
│                                   │
│  密保问题1：您的出生年月日是？     │
│  ┌─────────────────────────────┐ │
│  │                             │ │
│  └─────────────────────────────┘ │
│                                   │
│  密保问题2：您的老家是哪里？       │
│  ┌─────────────────────────────┐ │
│  │                             │ │
│  └─────────────────────────────┘ │
│                                   │
│  密保问题3：您最喜欢干的事？       │
│  ┌─────────────────────────────┐ │
│  │                             │ │
│  └─────────────────────────────┘ │
│                                   │
│         ┌─────────┐              │
│         │  注册   │              │
│         └─────────┘              │
│                                   │
│  ℹ️ 设备已自动识别                │
└───────────────────────────────────┘
```

### 控制端注册界面

```
┌───────────────────────────────────┐
│      🎮 控制端注册                │
├───────────────────────────────────┤
│                                   │
│  用户名（6位字母或数字）          │
│  ┌─────────────────────────────┐ │
│  │ xyz789                      │ │
│  └─────────────────────────────┘ │
│  ✓ 用户名可用                    │
│                                   │
│  密码                            │
│  ┌─────────────────────────────┐ │
│  │ ••••••••                    │ │
│  └─────────────────────────────┘ │
│                                   │
│         ┌─────────┐              │
│         │  注册   │              │
│         └─────────┘              │
│                                   │
└───────────────────────────────────┘
```

---

## iOS代码示例

### 完整注册实现

```swift
import UIKit
import Alamofire

class DeviceRegisterViewController: UIViewController {
    @IBOutlet weak var usernameTextField: UITextField!
    @IBOutlet weak var passwordTextField: UITextField!
    @IBOutlet weak var secondaryPasswordTextField: UITextField!
    @IBOutlet weak var answer1TextField: UITextField!
    @IBOutlet weak var answer2TextField: UITextField!
    @IBOutlet weak var answer3TextField: UITextField!
    @IBOutlet weak var registerButton: UIButton!
    @IBOutlet weak var usernameStatusLabel: UILabel!
    
    override func viewDidLoad() {
        super.viewDidLoad()
        usernameTextField.addTarget(self, 
                                   action: #selector(usernameChanged), 
                                   for: .editingChanged)
    }
    
    // 用户名输入限制
    @objc func usernameChanged() {
        guard let text = usernameTextField.text else { return }
        
        // 限制6位
        if text.count > 6 {
            usernameTextField.text = String(text.prefix(6))
        }
        
        // 只允许字母和数字
        let filtered = text.filter { $0.isLetter || $0.isNumber }
        if filtered != text {
            usernameTextField.text = filtered
        }
        
        // 显示状态
        if text.count == 6 {
            usernameStatusLabel.text = "✓ 用户名格式正确"
            usernameStatusLabel.textColor = .systemGreen
        } else {
            usernameStatusLabel.text = "需要6位字母或数字"
            usernameStatusLabel.textColor = .systemGray
        }
    }
    
    @IBAction func registerTapped(_ sender: UIButton) {
        // 1. 验证输入
        guard let username = usernameTextField.text,
              username.count == 6 else {
            showAlert(message: "用户名必须是6位")
            return
        }
        
        guard let password = passwordTextField.text,
              password.count >= 6 else {
            showAlert(message: "密码至少6位")
            return
        }
        
        guard let secondaryPassword = secondaryPasswordTextField.text,
              secondaryPassword.count >= 6 else {
            showAlert(message: "二级密码至少6位")
            return
        }
        
        // 2. 自动获取设备ID
        guard let deviceId = UIDevice.current.identifierForVendor?.uuidString else {
            showAlert(message: "无法获取设备ID")
            return
        }
        
        // 3. 构建请求
        let parameters: [String: Any] = [
            "username": username,
            "deviceId": deviceId,
            "password": password,
            "secondaryPassword": secondaryPassword,
            "securityQuestion1": "您的出生年月日是？",
            "securityAnswer1": answer1TextField.text ?? "",
            "securityQuestion2": "您的老家是哪里？",
            "securityAnswer2": answer2TextField.text ?? "",
            "securityQuestion3": "您最喜欢干的事是？",
            "securityAnswer3": answer3TextField.text ?? ""
        ]
        
        // 4. 发送请求
        registerButton.isEnabled = false
        
        AF.request("http://yourserver.com:9999/api/auth/register/device",
                   method: .post,
                   parameters: parameters,
                   encoding: JSONEncoding.default)
            .responseJSON { [weak self] response in
                self?.registerButton.isEnabled = true
                
                switch response.result {
                case .success(let value):
                    if let json = value as? [String: Any] {
                        let username = json["username"] as? String ?? ""
                        let message = json["message"] as? String ?? "注册成功"
                        self?.showAlert(message: "\(message)\n您的用户名：\(username)") {
                            // 跳转到登录页面
                            self?.navigationController?.popViewController(animated: true)
                        }
                    }
                    
                case .failure(_):
                    if let data = response.data,
                       let json = try? JSONSerialization.jsonObject(with: data) as? [String: Any],
                       let error = json["error"] as? String {
                        self?.showAlert(message: error)
                    } else {
                        self?.showAlert(message: "注册失败，请重试")
                    }
                }
            }
    }
    
    func showAlert(message: String, completion: (() -> Void)? = nil) {
        let alert = UIAlertController(title: nil, 
                                     message: message, 
                                     preferredStyle: .alert)
        alert.addAction(UIAlertAction(title: "确定", style: .default) { _ in
            completion?()
        })
        present(alert, animated: true)
    }
}
```

---

## 测试示例

### 成功注册

```bash
curl -X POST http://localhost:9999/api/auth/register/device \
  -H "Content-Type: application/json" \
  -d '{
    "username": "test01",
    "deviceId": "E621E1F8-C36C-495A-93FC-0C247A3E6E5F",
    "password": "pass123",
    "secondaryPassword": "second456",
    "securityQuestion1": "您的出生年月日是？",
    "securityAnswer1": "19900101",
    "securityQuestion2": "您的老家是哪里？",
    "securityAnswer2": "北京",
    "securityQuestion3": "您最喜欢干的事是？",
    "securityAnswer3": "旅游"
  }'

# 响应
{
  "username": "test01",
  "deviceId": "E621E1F8-C36C-495A-93FC-0C247A3E6E5F",
  "userType": "设备端",
  "permanentToken": "...",
  "message": "设备端注册成功"
}
```

### 用户名已存在

```bash
# 再次使用test01注册
{
  "error": "用户名已存在，请更换其他用户名"
}
```

### 设备已注册

```bash
# 同一个deviceId再次注册
{
  "error": "该设备已注册过，每个设备只能注册一次"
}
```

### 用户名格式错误

```bash
# 只有5位
{ "username": "test1" }
→ { "error": "用户名必须是6位" }

# 包含特殊字符
{ "username": "test@1" }
→ { "error": "用户名只能包含字母和数字" }
```

### deviceId为空

```bash
{ "deviceId": "" }
→ { "error": "设备ID不能为空" }
```

---

## 重要提示

### ✅ 必须做的
1. **用户名**：用户手动输入6位（字母或数字）
2. **deviceId**：iOS自动获取（IDFV），不能为空
3. **唯一性验证**：用户名全局唯一，设备只能注册一次
4. **格式验证**：前端做输入限制，后端做格式和唯一性验证

### ❌ 不要做的
1. ❌ 让用户输入deviceId
2. ❌ 自动生成用户名
3. ❌ 允许同一设备多次注册
4. ❌ 用户名允许特殊字符

---

## 数据流转

```
用户输入 username (abc123)
    ↓
iOS获取 deviceId (自动)
    ↓
提交注册请求
    ↓
后端验证：
  - username是否唯一？
  - deviceId是否已注册？
  - 格式是否正确？
    ↓
验证通过 → 创建账号
验证失败 → 返回错误信息
```

---

## 相关文档

- 📖 [API完整文档](API_BINDING_GUIDE.md)
- 📖 [用户名注册说明](USERNAME_UPDATE.md) ⭐ **重点**
- 📖 [设备ID获取指南](DEVICE_ID_GUIDE.md)
- 📖 [改造总结](REFACTORING_SUMMARY.md)

---

## 测试脚本

运行测试：
```bash
bash test_binding_api.sh
```

---

## 修改历史

- **2024-11-25**：用户名改为手动输入，deviceId改为必填

