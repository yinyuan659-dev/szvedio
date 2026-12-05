# 控制端绑定验证更新说明

## 📋 更新概述

**问题**：控制端在验证绑定时无法获取 `bindingId`

**解决方案**：添加控制端查询待验证绑定的接口

---

## 🔧 技术实现

### 1. 新增服务方法

**文件**：`src/main/java/com/example/aidevicecontrol/service/DeviceBindingService.java`

**新增方法**：`getControlPendingBindings(Long controlUserId)`

```java
/**
 * 控制端查询待验证的绑定列表
 * 用于控制端在显示二维码后，查询是否有设备端已扫码创建的绑定
 */
public List<Map<String, Object>> getControlPendingBindings(Long controlUserId) {
    List<DeviceBinding> bindings = bindingRepository.findByControlUserIdAndStatus(controlUserId, "PENDING");
    List<Map<String, Object>> result = new ArrayList<>();
    
    for (DeviceBinding binding : bindings) {
        // 只返回设备端已验证，但控制端未验证的绑定
        if (binding.getDeviceVerified() && !binding.getControlVerified()) {
            Optional<User> deviceUserOpt = userRepository.findById(binding.getDeviceUserId());
            if (deviceUserOpt.isPresent()) {
                User deviceUser = deviceUserOpt.get();
                Map<String, Object> bindingInfo = new HashMap<>();
                bindingInfo.put("bindingId", binding.getId());
                bindingInfo.put("deviceUsername", deviceUser.getUsername());
                bindingInfo.put("deviceId", deviceUser.getDeviceId());
                bindingInfo.put("deviceVerified", binding.getDeviceVerified());
                bindingInfo.put("controlVerified", binding.getControlVerified());
                bindingInfo.put("createdAt", binding.getCreatedAt());
                bindingInfo.put("deviceVerifyTime", binding.getDeviceVerifyTime());
                result.add(bindingInfo);
            }
        }
    }
    
    return result;
}
```

### 2. 新增控制器端点

**文件**：`src/main/java/com/example/aidevicecontrol/controller/DeviceBindingController.java`

**新增端点**：`GET /api/binding/pending`

```java
/**
 * 控制端查询待验证的绑定列表
 * 用于控制端在显示二维码后，查询是否有设备端已扫码并验证的绑定
 */
@GetMapping("/pending")
public ResponseEntity<?> getPendingBindings(@RequestHeader("Authorization") String authHeader) {
    try {
        String token = authHeader.substring(7);
        String username = jwtUtil.getUsernameFromToken(token);
        Long controlUserId = getUserIdFromUsername(username);
        
        List<Map<String, Object>> bindings = bindingService.getControlPendingBindings(controlUserId);
        
        Map<String, Object> response = new HashMap<>();
        response.put("bindings", bindings);
        response.put("count", bindings.size());
        
        return ResponseEntity.ok(response);
    } catch (Exception e) {
        Map<String, String> error = new HashMap<>();
        error.put("error", e.getMessage());
        return ResponseEntity.badRequest().body(error);
    }
}
```

### 3. 更新验证逻辑

**控制端验证方法**增加设备端验证检查：

```java
// 【核心检查】必须设备端先验证
if (!binding.getDeviceVerified()) {
    throw new RuntimeException("请先让设备端确认绑定");
}
```

验证成功后返回设备ID：

```java
result.put("deviceId", deviceUser.getDeviceId());  // 返回设备ID
```

---

## 📡 API 接口说明

### 控制端查询待验证的绑定

**端点**：`GET /api/binding/pending`

**请求头**：
```
Authorization: Bearer {control_token}
```

**成功响应**（有待验证的绑定）：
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

**成功响应**（无待验证的绑定）：
```json
{
  "bindings": [],
  "count": 0
}
```

---

## 🔄 完整流程

### 1️⃣ 控制端显示二维码
```javascript
const response = await fetch('/api/binding/qrcode', {
    headers: { 'Authorization': `Bearer ${controlToken}` }
});
const data = await response.json();
// 生成二维码显示 data.controlUsername
```

### 2️⃣ 设备端扫码创建绑定
```javascript
// iOS 扫码后调用
const response = await fetch('/api/binding/create', {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({
        deviceUsername: 'abc123',
        controlUsername: 'xyz789'  // 扫码获取
    })
});
// 返回 bindingId: 1
```

### 3️⃣ 设备端验证二级密码
```javascript
const response = await fetch('/api/binding/verify-device', {
    method: 'POST',
    headers: { 
        'Authorization': `Bearer ${deviceToken}`,
        'Content-Type': 'application/json'
    },
    body: JSON.stringify({
        bindingId: 1,
        secondaryPassword: 'second456'
    })
});
// deviceVerified: true, status: PENDING
```

### 4️⃣ 控制端查询待验证的绑定（获取bindingId）⭐ **新增**
```javascript
// 可以定期轮询（如每3秒一次）或手动刷新
const response = await fetch('/api/binding/pending', {
    headers: { 'Authorization': `Bearer ${controlToken}` }
});
const data = await response.json();

if (data.count > 0) {
    const binding = data.bindings[0];
    const bindingId = binding.bindingId;
    // 提示用户验证
    showVerifyPrompt(bindingId, binding.deviceUsername);
}
```

### 5️⃣ 控制端验证二级密码
```javascript
const response = await fetch('/api/binding/verify-control', {
    method: 'POST',
    headers: { 
        'Authorization': `Bearer ${controlToken}`,
        'Content-Type': 'application/json'
    },
    body: JSON.stringify({
        bindingId: bindingId,  // 从步骤4获取
        secondaryPassword: 'second456'
    })
});
// 成功响应包含 deviceId
```

---

## 🎯 核心改进点

### 1. 解决了 bindingId 获取问题
- 控制端通过 `/api/binding/pending` 接口查询待验证的绑定
- 获取 `bindingId` 和设备信息

### 2. 增强了验证流程的安全性
- 必须设备端先验证，控制端才能验证
- 控制端验证时检查设备端验证状态
- 防止绕过设备端直接验证

### 3. 提供了更好的用户体验
- 控制端可以看到设备信息（用户名、设备ID）
- 可以定期轮询或手动刷新
- 验证成功后返回设备ID，便于后续操作

---

## 🧪 测试

### 使用测试脚本
```bash
bash test_binding_with_pending.sh
```

### 手动测试步骤

1. **控制端显示二维码**
```bash
curl -X GET http://localhost:9999/api/binding/qrcode \
  -H "Authorization: Bearer {control_token}"
```

2. **设备端扫码创建绑定**
```bash
curl -X POST http://localhost:9999/api/binding/create \
  -H "Content-Type: application/json" \
  -d '{"deviceUsername": "abc123", "controlUsername": "xyz789"}'
```

3. **设备端验证**
```bash
curl -X POST http://localhost:9999/api/binding/verify-device \
  -H "Authorization: Bearer {device_token}" \
  -H "Content-Type: application/json" \
  -d '{"bindingId": 1, "secondaryPassword": "second123"}'
```

4. **控制端查询待验证的绑定** ⭐
```bash
curl -X GET http://localhost:9999/api/binding/pending \
  -H "Authorization: Bearer {control_token}"
```

5. **控制端验证**
```bash
curl -X POST http://localhost:9999/api/binding/verify-control \
  -H "Authorization: Bearer {control_token}" \
  -H "Content-Type: application/json" \
  -d '{"bindingId": 1, "secondaryPassword": "second123"}'
```

---

## 📚 相关文档

- **完整绑定流程**：`BINDING_FLOW_FINAL.md`
- **注册API文档**：`REGISTRATION_API.md`
- **测试脚本**：`test_binding_with_pending.sh`

---

## ✅ 更新清单

- [x] 新增 `DeviceBindingService.getControlPendingBindings()` 方法
- [x] 新增 `GET /api/binding/pending` 接口
- [x] 控制端验证增加设备端验证检查
- [x] 控制端验证成功返回设备ID
- [x] 更新 `BINDING_FLOW_FINAL.md` 文档
- [x] 更新 `REGISTRATION_API.md` 文档
- [x] 创建测试脚本 `test_binding_with_pending.sh`
- [x] 创建更新说明文档

---

**更新日期**：2025-11-25  
**版本**：v1.1

