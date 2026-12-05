# 注销账号接口文档

## 接口概述

| 项目 | 内容 |
|------|------|
| 接口路径 | `DELETE /api/user/account` |
| 请求方式 | DELETE |
| 认证方式 | JWT Token（必须） |
| Content-Type | 无需 Body |

---

## 请求说明

### 请求头

| Header | 必须 | 说明 |
|--------|------|------|
| Authorization | ✅ | Bearer Token，格式：`Bearer <JWT Token>` |

### 请求参数

无需请求体，通过 Token 识别用户身份。

---

## 请求示例

### cURL

```bash
curl -X DELETE "http://171.80.4.72:9999/api/user/account" \
  -H "Authorization: Bearer eyJhbGciOiJIUzI1NiJ9.eyJzdWIiOiIxODk4MjA5MTE3NSIsImlhdCI6MTcwMjcxNjgwMCwiZXhwIjoxNzAyODAzMjAwfQ.xxxxx"
```

### iOS Swift

```swift
func deleteAccount(token: String, completion: @escaping (Bool, String?) -> Void) {
    guard let url = URL(string: "http://171.80.4.72:9999/api/user/account") else {
        completion(false, "URL无效")
        return
    }
    
    var request = URLRequest(url: url)
    request.httpMethod = "DELETE"
    request.setValue("Bearer \(token)", forHTTPHeaderField: "Authorization")
    
    URLSession.shared.dataTask(with: request) { data, response, error in
        if let error = error {
            completion(false, error.localizedDescription)
            return
        }
        
        guard let httpResponse = response as? HTTPURLResponse else {
            completion(false, "响应错误")
            return
        }
        
        if httpResponse.statusCode == 200 {
            completion(true, "账号注销成功")
        } else if httpResponse.statusCode == 401 {
            completion(false, "Token无效或已过期")
        } else {
            if let data = data,
               let json = try? JSONSerialization.jsonObject(with: data) as? [String: Any],
               let errorMsg = json["error"] as? String {
                completion(false, errorMsg)
            } else {
                completion(false, "注销失败")
            }
        }
    }.resume()
}

// 调用示例
deleteAccount(token: userToken) { success, message in
    if success {
        print("注销成功")
        // 清除本地数据，跳转到登录页
    } else {
        print("注销失败: \(message ?? "")")
    }
}
```

### iOS Objective-C

```objc
- (void)deleteAccountWithToken:(NSString *)token 
                    completion:(void (^)(BOOL success, NSString *message))completion {
    
    NSURL *url = [NSURL URLWithString:@"http://171.80.4.72:9999/api/user/account"];
    NSMutableURLRequest *request = [NSMutableURLRequest requestWithURL:url];
    request.HTTPMethod = @"DELETE";
    
    NSString *authHeader = [NSString stringWithFormat:@"Bearer %@", token];
    [request setValue:authHeader forHTTPHeaderField:@"Authorization"];
    
    NSURLSessionDataTask *task = [[NSURLSession sharedSession] dataTaskWithRequest:request 
        completionHandler:^(NSData *data, NSURLResponse *response, NSError *error) {
        
        if (error) {
            completion(NO, error.localizedDescription);
            return;
        }
        
        NSHTTPURLResponse *httpResponse = (NSHTTPURLResponse *)response;
        
        if (httpResponse.statusCode == 200) {
            completion(YES, @"账号注销成功");
        } else if (httpResponse.statusCode == 401) {
            completion(NO, @"Token无效或已过期");
        } else {
            NSDictionary *json = [NSJSONSerialization JSONObjectWithData:data options:0 error:nil];
            NSString *errorMsg = json[@"error"] ?: @"注销失败";
            completion(NO, errorMsg);
        }
    }];
    [task resume];
}
```

### Android Kotlin

```kotlin
suspend fun deleteAccount(token: String): Result<String> {
    return withContext(Dispatchers.IO) {
        try {
            val url = URL("http://171.80.4.72:9999/api/user/account")
            val connection = url.openConnection() as HttpURLConnection
            
            connection.requestMethod = "DELETE"
            connection.setRequestProperty("Authorization", "Bearer $token")
            
            val responseCode = connection.responseCode
            
            when (responseCode) {
                200 -> Result.success("账号注销成功")
                401 -> Result.failure(Exception("Token无效或已过期"))
                else -> {
                    val errorStream = connection.errorStream
                    val errorBody = errorStream?.bufferedReader()?.readText()
                    Result.failure(Exception(errorBody ?: "注销失败"))
                }
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }
}

// 调用
lifecycleScope.launch {
    when (val result = deleteAccount(userToken)) {
        is Result.Success -> {
            // 清除本地数据，跳转登录页
            Toast.makeText(context, "注销成功", Toast.LENGTH_SHORT).show()
        }
        is Result.Failure -> {
            Toast.makeText(context, result.exception.message, Toast.LENGTH_SHORT).show()
        }
    }
}
```

---

## 响应说明

### 成功响应 (200 OK)

```json
{
    "message": "账号注销成功"
}
```

### 失败响应

#### 401 Unauthorized - Token无效

```json
{
    "error": "Token无效或已过期"
}
```

#### 404 Not Found - 用户不存在

```json
{
    "error": "用户不存在"
}
```

#### 500 Internal Server Error - 服务器错误

```json
{
    "error": "注销失败: 具体错误信息"
}
```

---

## 注销逻辑说明

```
┌─────────────────────────────────────────────────────────────┐
│  注销流程                                                    │
├─────────────────────────────────────────────────────────────┤
│                                                             │
│  1. 用户调用 DELETE /api/user/account                       │
│                     ↓                                       │
│  2. 服务端从 Token 中解析出 username                         │
│                     ↓                                       │
│  3. 查询用户信息，获取 deviceId                              │
│                     ↓                                       │
│  4. 查找该 deviceId 下的所有用户                             │
│     (包括 iOS 设备端账号 + 控制端账号)                       │
│                     ↓                                       │
│  5. 删除所有相关用户记录                                     │
│                     ↓                                       │
│  6. 返回成功                                                │
│                                                             │
└─────────────────────────────────────────────────────────────┘
```

### 删除范围

| 数据 | 是否删除 |
|------|---------|
| 当前用户记录 | ✅ 删除 |
| 同设备的其他用户 | ✅ 删除 |
| 设备绑定关系 | ❌ 保留（可选清理） |
| 设备配置 | ❌ 保留（可选清理） |
| 激活码使用记录 | ❌ 保留 |

---

## 注意事项

### 1. 不可逆操作

```
⚠️ 注销后数据无法恢复！
- 用户信息永久删除
- 激活状态丢失（需重新激活）
- 绑定关系可能失效
```

### 2. 建议流程

```
iOS App 注销流程:

1. 弹窗确认
   ┌─────────────────────────────┐
   │      确认注销账号？          │
   │                             │
   │  注销后账号将被永久删除，    │
   │  激活状态需重新购买。        │
   │                             │
   │  [取消]        [确认注销]   │
   └─────────────────────────────┘

2. 二次确认（可选）
   - 输入密码确认
   - 或输入 "DELETE" 确认

3. 调用注销接口

4. 成功后:
   - 清除本地 Token
   - 清除本地用户数据
   - 跳转到登录/注册页
```

### 3. Token 有效性

```
- Token 过期: 返回 401，提示重新登录
- Token 无效: 返回 401，提示重新登录
- 用户已注销: 返回 404，用户不存在
```

---

## 完整示例 - iOS 注销流程

```swift
class AccountManager {
    
    static let shared = AccountManager()
    
    /// 注销账号（带确认弹窗）
    func showDeleteAccountAlert(from viewController: UIViewController) {
        let alert = UIAlertController(
            title: "确认注销账号？",
            message: "注销后账号将被永久删除，激活状态需重新购买，此操作不可恢复！",
            preferredStyle: .alert
        )
        
        alert.addAction(UIAlertAction(title: "取消", style: .cancel))
        
        alert.addAction(UIAlertAction(title: "确认注销", style: .destructive) { _ in
            self.performDeleteAccount(from: viewController)
        })
        
        viewController.present(alert, animated: true)
    }
    
    /// 执行注销
    private func performDeleteAccount(from viewController: UIViewController) {
        guard let token = UserDefaults.standard.string(forKey: "userToken") else {
            showError("请先登录", from: viewController)
            return
        }
        
        // 显示加载中
        let hud = showLoading(from: viewController)
        
        deleteAccount(token: token) { [weak self] success, message in
            DispatchQueue.main.async {
                hud.dismiss()
                
                if success {
                    // 清除本地数据
                    self?.clearLocalData()
                    
                    // 跳转到登录页
                    self?.navigateToLogin(from: viewController)
                    
                    self?.showSuccess("账号已注销", from: viewController)
                } else {
                    self?.showError(message ?? "注销失败", from: viewController)
                }
            }
        }
    }
    
    /// 清除本地数据
    private func clearLocalData() {
        UserDefaults.standard.removeObject(forKey: "userToken")
        UserDefaults.standard.removeObject(forKey: "username")
        UserDefaults.standard.removeObject(forKey: "deviceId")
        UserDefaults.standard.synchronize()
    }
    
    /// 调用注销接口
    private func deleteAccount(token: String, completion: @escaping (Bool, String?) -> Void) {
        guard let url = URL(string: "http://171.80.4.72:9999/api/user/account") else {
            completion(false, "URL无效")
            return
        }
        
        var request = URLRequest(url: url)
        request.httpMethod = "DELETE"
        request.setValue("Bearer \(token)", forHTTPHeaderField: "Authorization")
        request.timeoutInterval = 30
        
        URLSession.shared.dataTask(with: request) { data, response, error in
            if let error = error {
                completion(false, "网络错误: \(error.localizedDescription)")
                return
            }
            
            guard let httpResponse = response as? HTTPURLResponse else {
                completion(false, "响应错误")
                return
            }
            
            switch httpResponse.statusCode {
            case 200:
                completion(true, "账号注销成功")
            case 401:
                completion(false, "登录已过期，请重新登录")
            case 404:
                completion(false, "用户不存在")
            default:
                var errorMsg = "注销失败"
                if let data = data,
                   let json = try? JSONSerialization.jsonObject(with: data) as? [String: Any],
                   let msg = json["error"] as? String {
                    errorMsg = msg
                }
                completion(false, errorMsg)
            }
        }.resume()
    }
}
```

---

## 测试命令

```bash
# 1. 先登录获取 Token
TOKEN=$(curl -s -X POST http://171.80.4.72:9999/api/login \
  -H "Content-Type: application/json" \
  -d '{"username":"测试账号","password":"测试密码"}' | jq -r '.token')

echo "Token: $TOKEN"

# 2. 调用注销接口
curl -X DELETE http://171.80.4.72:9999/api/user/account \
  -H "Authorization: Bearer $TOKEN" \
  -v

# 预期返回:
# {"message":"账号注销成功"}
```

