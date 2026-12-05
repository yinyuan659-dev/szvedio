# Chain 图片上传接口文档

## 接口概览

| 接口 | 方法 | 说明 |
|------|------|------|
| /api/chain/upload | POST | 单张图片上传 |
| /api/chain/upload/batch | POST | 批量图片上传（最多10张） |

---

## 1. 单张图片上传

### 请求

```
POST /api/chain/upload
Content-Type: multipart/form-data
```

### 请求参数

| 参数 | 类型 | 必填 | 说明 |
|------|------|------|------|
| file | File | 是 | 图片文件 |
| deviceId | String | 是 | 设备ID |

### 文件限制

- **格式**: jpg、jpeg、png、gif、webp
- **大小**: 最大 10MB

### 响应

#### 成功响应
```json
{
    "success": true,
    "message": "上传成功",
    "data": {
        "url": "http://8.162.10.80:10003/uploads/chain/2026-01-27/device123/a1b2c3d4e5f6_1706366400000.jpg",
        "deviceId": "device123"
    }
}
```

#### 失败响应
```json
{
    "success": false,
    "message": "错误信息"
}
```

### 错误码说明

| message | 说明 |
|---------|------|
| 文件不能为空 | 未上传文件 |
| 设备ID不能为空 | deviceId 参数缺失 |
| 文件大小不能超过10MB | 文件过大 |
| 只支持 jpg/jpeg/png/gif/webp 图片格式 | 格式不支持 |
| 文件内容不是有效的图片 | 文件损坏或伪造 |

---

## 2. 批量图片上传

### 请求

```
POST /api/chain/upload/batch
Content-Type: multipart/form-data
```

### 请求参数

| 参数 | 类型 | 必填 | 说明 |
|------|------|------|------|
| files | File[] | 是 | 图片文件数组 |
| deviceId | String | 是 | 设备ID |

### 限制

- 单次最多上传 **10张** 图片
- 每张图片最大 **10MB**

### 响应

```json
{
    "success": true,
    "message": "上传完成",
    "data": {
        "urls": [
            "http://8.162.10.80:10003/uploads/chain/2026-01-27/device123/a1b2c3d4e5f6_1706366400000.jpg",
            "http://8.162.10.80:10003/uploads/chain/2026-01-27/device123/b2c3d4e5f6a1_1706366401000.jpg"
        ],
        "successCount": 2,
        "failCount": 0,
        "errors": [],
        "deviceId": "device123"
    }
}
```

### 部分失败响应

```json
{
    "success": true,
    "message": "上传完成",
    "data": {
        "urls": [
            "http://8.162.10.80:10003/uploads/chain/2026-01-27/device123/a1b2c3d4e5f6_1706366400000.jpg"
        ],
        "successCount": 1,
        "failCount": 1,
        "errors": [
            "文件2: 文件大小不能超过5MB"
        ],
        "deviceId": "device123"
    }
}
```

---

## 文件存储结构

```
/opt/yql/uploads/chain/
├── 2026-01-27/                          # 日期文件夹
│   ├── device001/                       # 设备ID文件夹
│   │   ├── a1b2c3d4e5f6_1706366400000.jpg
│   │   └── b2c3d4e5f6a1_1706366401000.jpg
│   └── device002/
│       └── c3d4e5f6a1b2_1706366402000.jpg
└── 2026-01-28/
    └── device001/
        └── d4e5f6a1b2c3_1706452800000.jpg
```

---

## 调用示例

### iOS (Swift)

```swift
func uploadChainImage(image: UIImage, deviceId: String) {
    let url = URL(string: "http://8.162.10.80:9999/api/chain/upload")!
    var request = URLRequest(url: url)
    request.httpMethod = "POST"
    
    let boundary = UUID().uuidString
    request.setValue("multipart/form-data; boundary=\(boundary)", forHTTPHeaderField: "Content-Type")
    
    var body = Data()
    
    // 添加 deviceId
    body.append("--\(boundary)\r\n".data(using: .utf8)!)
    body.append("Content-Disposition: form-data; name=\"deviceId\"\r\n\r\n".data(using: .utf8)!)
    body.append("\(deviceId)\r\n".data(using: .utf8)!)
    
    // 添加图片
    if let imageData = image.jpegData(compressionQuality: 0.8) {
        body.append("--\(boundary)\r\n".data(using: .utf8)!)
        body.append("Content-Disposition: form-data; name=\"file\"; filename=\"image.jpg\"\r\n".data(using: .utf8)!)
        body.append("Content-Type: image/jpeg\r\n\r\n".data(using: .utf8)!)
        body.append(imageData)
        body.append("\r\n".data(using: .utf8)!)
    }
    
    body.append("--\(boundary)--\r\n".data(using: .utf8)!)
    request.httpBody = body
    
    URLSession.shared.dataTask(with: request) { data, response, error in
        if let data = data {
            let json = try? JSONSerialization.jsonObject(with: data)
            print("Response: \(json ?? "nil")")
        }
    }.resume()
}
```

### Android (Kotlin)

```kotlin
fun uploadChainImage(file: File, deviceId: String) {
    val client = OkHttpClient()
    
    val requestBody = MultipartBody.Builder()
        .setType(MultipartBody.FORM)
        .addFormDataPart("deviceId", deviceId)
        .addFormDataPart("file", file.name,
            file.asRequestBody("image/jpeg".toMediaType()))
        .build()
    
    val request = Request.Builder()
        .url("http://8.162.10.80:9999/api/chain/upload")
        .post(requestBody)
        .build()
    
    client.newCall(request).enqueue(object : Callback {
        override fun onResponse(call: Call, response: Response) {
            println("Response: ${response.body?.string()}")
        }
        override fun onFailure(call: Call, e: IOException) {
            e.printStackTrace()
        }
    })
}
```

### cURL 测试

```bash
# 单张上传
curl -X POST "http://8.162.10.80:9999/api/chain/upload" \
  -F "file=@/path/to/image.jpg" \
  -F "deviceId=device123"

# 批量上传
curl -X POST "http://8.162.10.80:9999/api/chain/upload/batch" \
  -F "files=@/path/to/image1.jpg" \
  -F "files=@/path/to/image2.jpg" \
  -F "deviceId=device123"
```

---

## 注意事项

1. **无需认证**: 此接口不需要 Token 认证
2. **设备ID安全**: 设备ID会自动过滤特殊字符，只保留字母、数字、下划线、连字符
3. **文件名生成**: 文件名由系统自动生成（UUID + 时间戳），原始文件名不保留
4. **按日期归档**: 图片按上传日期自动归档到对应日期文件夹
