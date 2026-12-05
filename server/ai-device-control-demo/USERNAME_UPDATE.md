# 用户名注册方式修改说明

## 📢 重要变更

用户名改为**用户手动输入**，不再由系统自动生成。

---

## 变更内容

### 1. 设备端注册
**改造前**：
```
系统自动生成 → v123456（v + 6位随机数字）
用户无需输入用户名
```

**改造后**：
```
用户手动输入 → abc123（6位字母或数字）
必须唯一，系统验证
```

### 2. 控制端注册
**改造前**：
```
系统自动生成 → c654321（c + 6位随机数字）
用户无需输入用户名
```

**改造后**：
```
用户手动输入 → xyz789（6位字母或数字）
必须唯一，系统验证
```

### 3. deviceId要求
**改造后**：
```
✅ 必填字段（不能为空）
✅ 由iOS前端自动获取（IDFV）
✅ 用户无感知
✅ 每个设备只能注册一次
```

---

## API变更

### 设备端注册

**新增字段**：
```json
{
    "username": "abc123",  // ⭐ 新增：用户手动输入的6位用户名
    "deviceId": "xxx",     // ✅ 必填：iOS自动获取
    "password": "xxx",
    "secondaryPassword": "xxx",
    // ... 其他字段
}
```

**验证规则**：
- `username`：必填，必须是6位，只能包含字母和数字
- `deviceId`：必填，由前端提供，不能为空
- 用户名必须唯一（全局唯一）
- 每个设备只能注册一次

### 控制端注册

**新增字段**：
```json
{
    "username": "xyz789",  // ⭐ 新增：用户手动输入的6位用户名
    "password": "xxx"
}
```

**验证规则**：
- `username`：必填，必须是6位，只能包含字母和数字
- 用户名必须唯一（全局唯一）

---

## UI设计建议

### 设备端注册页面

```
┌─────────────────────────────┐
│    设备端注册                │
├─────────────────────────────┤
│                             │
│  用户名（6位）：            │
│  [___________________]      │
│  ✓ 只能输入字母和数字       │
│                             │
│  密码：                     │
│  [___________________]      │
│                             │
│  二级密码：                 │
│  [___________________]      │
│                             │
│  密保问题1：您的出生年月日是？│
│  [___________________]      │
│                             │
│  密保问题2：您的老家是哪里？  │
│  [___________________]      │
│                             │
│  密保问题3：您最喜欢干的事？  │
│  [___________________]      │
│                             │
│      [注册]                 │
│                             │
│  ℹ️ 设备ID已自动识别         │
└─────────────────────────────┘
```

### 控制端注册页面

```
┌─────────────────────────────┐
│    控制端注册                │
├─────────────────────────────┤
│                             │
│  用户名（6位）：            │
│  [___________________]      │
│  ✓ 只能输入字母和数字       │
│                             │
│  密码：                     │
│  [___________________]      │
│                             │
│      [注册]                 │
│                             │
└─────────────────────────────┘
```

**UI要点**：
- ✅ 用户名输入框：限制输入6位，只允许字母和数字
- ✅ 实时验证：输入时检查长度和格式
- ✅ 唯一性检查：失焦时或提交时检查用户名是否已存在
- ✅ 提示信息：显示"设备ID已自动识别"

---

## iOS前端实现示例

### 用户名输入验证

```swift
import UIKit

class RegisterViewController: UIViewController, UITextFieldDelegate {
    @IBOutlet weak var usernameTextField: UITextField!
    
    override func viewDidLoad() {
        super.viewDidLoad()
        usernameTextField.delegate = self
    }
    
    // 限制输入6位
    func textField(_ textField: UITextField, 
                  shouldChangeCharactersIn range: NSRange, 
                  replacementString string: String) -> Bool {
        // 只允许字母和数字
        let allowedCharacters = CharacterSet.alphanumerics
        let characterSet = CharacterSet(charactersIn: string)
        if !allowedCharacters.isSuperset(of: characterSet) {
            return false
        }
        
        // 限制6位
        let currentText = textField.text ?? ""
        guard let stringRange = Range(range, in: currentText) else { return false }
        let updatedText = currentText.replacingCharacters(in: stringRange, with: string)
        return updatedText.count <= 6
    }
    
    // 失焦时验证格式
    func textFieldDidEndEditing(_ textField: UITextField) {
        let username = textField.text ?? ""
        if username.count != 6 {
            showAlert(message: "用户名必须是6位")
        }
    }
}
```

### 完整注册流程

```swift
import Alamofire

func registerDevice() {
    // 1. 验证用户名格式
    guard let username = usernameTextField.text,
          username.count == 6,
          username.rangeOfCharacter(from: CharacterSet.alphanumerics.inverted) == nil else {
        showAlert(message: "用户名必须是6位字母或数字")
        return
    }
    
    // 2. 自动获取设备ID
    guard let deviceId = UIDevice.current.identifierForVendor?.uuidString else {
        showAlert(message: "无法获取设备ID")
        return
    }
    
    // 3. 构建注册数据
    let registerData: [String: Any] = [
        "username": username,              // 用户输入
        "deviceId": deviceId,              // 自动获取
        "password": passwordTextField.text ?? "",
        "secondaryPassword": secondaryPasswordTextField.text ?? "",
        "securityQuestion1": "您的出生年月日是？",
        "securityAnswer1": answer1TextField.text ?? "",
        "securityQuestion2": "您的老家是哪里？",
        "securityAnswer2": answer2TextField.text ?? "",
        "securityQuestion3": "您最喜欢干的事是？",
        "securityAnswer3": answer3TextField.text ?? ""
    ]
    
    // 4. 发送注册请求
    AF.request("http://yourserver.com/api/auth/register/device",
               method: .post,
               parameters: registerData,
               encoding: JSONEncoding.default)
        .responseJSON { response in
            switch response.result {
            case .success(let value):
                if let json = value as? [String: Any],
                   let username = json["username"] as? String {
                    self.showAlert(message: "注册成功！您的用户名是：\(username)")
                }
            case .failure(let error):
                if let data = response.data,
                   let json = try? JSONSerialization.jsonObject(with: data) as? [String: Any],
                   let errorMsg = json["error"] as? String {
                    self.showAlert(message: errorMsg)
                } else {
                    self.showAlert(message: "注册失败：\(error.localizedDescription)")
                }
            }
        }
}
```

---

## 测试用例

### 正常注册
```bash
curl -X POST http://localhost:9999/api/auth/register/device \
  -H "Content-Type: application/json" \
  -d '{
    "username": "abc123",
    "deviceId": "E621E1F8-C36C-495A-93FC-0C247A3E6E5F",
    "password": "testPass123",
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
  "username": "abc123",
  "deviceId": "E621E1F8-C36C-495A-93FC-0C247A3E6E5F",
  "userType": "设备端",
  "permanentToken": "xxx",
  "message": "设备端注册成功"
}
```

### 用户名已存在
```bash
# 再次使用abc123注册
{
  "error": "用户名已存在，请更换其他用户名"
}
```

### 用户名格式错误
```bash
# 用户名不足6位
{
  "username": "abc12"  // 只有5位
}
# 响应
{
  "error": "用户名必须是6位"
}

# 用户名包含特殊字符
{
  "username": "abc@12"
}
# 响应
{
  "error": "用户名只能包含字母和数字"
}
```

### deviceId为空
```bash
{
  "username": "abc123",
  "deviceId": "",  // 空
  "password": "xxx",
  ...
}
# 响应
{
  "error": "设备ID不能为空"
}
```

### 设备重复注册
```bash
# 同一个deviceId再次注册
{
  "error": "该设备已注册过，每个设备只能注册一次"
}
```

---

## 常见问题

### Q1：为什么改为用户手动输入用户名？
**A**：增加用户的自主性和可识别性，用户可以选择自己喜欢的用户名。

### Q2：用户名可以包含中文吗？
**A**：不可以。只能包含字母和数字，共6位。

### Q3：用户名必须是6位吗？可以更短或更长吗？
**A**：必须是6位，这是硬性要求。

### Q4：如果用户输入的用户名已存在怎么办？
**A**：后端会返回错误"用户名已存在，请更换其他用户名"，前端提示用户重新输入。

### Q5：deviceId还需要用户输入吗？
**A**：**不需要**。deviceId由iOS前端自动获取（IDFV），用户完全无感知。

### Q6：可以不提供deviceId吗？
**A**：**不可以**。deviceId是必填字段，必须由iOS前端提供，否则无法注册。

---

## 迁移建议

### 对于新用户
- ✅ 直接使用新的注册流程
- ✅ 用户名由用户自己输入

### 对于旧用户
- ✅ 旧账号（如v123456、c654321）仍然有效
- ✅ 可以继续使用
- ✅ 不影响现有功能

---

## 相关文档

- 📖 [完整API文档](API_BINDING_GUIDE.md)
- 📖 [设备ID自动获取指南](DEVICE_ID_GUIDE.md)
- 📖 [改造总结](REFACTORING_SUMMARY.md)

---

## 修改日期

**2024-11-25** - 用户名改为用户手动输入，deviceId改为必填

