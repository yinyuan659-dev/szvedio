# 推流IP分配逻辑说明

## 📋 概述

系统根据**用户登录时的客户端IP运营商**自动匹配最合适的推流服务器IP，实现**同运营商优先**的推流策略，提升推流质量和稳定性。

---

## 🔄 分配流程

### 流程图

```
用户登录
    ↓
获取客户端IP (clientIp)
    ↓
查询IP运营商 (通过 ip2region)
    ↓
检查用户是否有指定推流IP?
    ├─ 是 → 使用指定的推流IP (ASSIGNED)
    └─ 否 → 根据运营商自动匹配
            ↓
        查询数据库 stream_ip_config 表
            ↓
        匹配规则:
        1. 优先匹配特定运营商 (TELECOM/MOBILE/UNICOM等)
        2. 如果没有，匹配通用配置 (ALL)
        3. 按优先级排序 (priority 越小越优先)
            ↓
        返回推流IP和端口
```

---

## 🎯 分配策略

### 策略1: 用户指定推流IP（最高优先级）

**触发条件**: 用户表 `users.assigned_stream_ip_id` 字段不为空

**逻辑**:
```java
if (user.getAssignedStreamIpId() != null) {
    // 查找指定的推流IP配置
    StreamIpConfig config = findById(assignedStreamIpId);
    if (config != null && config.getEnabled()) {
        return config;  // 直接返回指定的IP
    }
}
```

**匹配类型**: `ASSIGNED`

**使用场景**:
- 管理员为特定用户指定推流服务器
- VIP用户使用专用推流服务器
- 测试环境指定测试服务器

---

### 策略2: 运营商自动匹配（默认策略）

**触发条件**: 用户没有指定推流IP，或指定的IP无效

**匹配步骤**:

#### 步骤1: 识别客户端运营商

```java
// 通过 ip2region 查询IP运营商
String carrier = ipLocationService.getCarrier(clientIp);
// 返回: "电信" / "移动" / "联通" / "广电" / "内网" / "未知"
```

#### 步骤2: 转换为配置类型

```java
运营商名称 → 配置类型
"电信"  → CARRIER_TELECOM
"移动"  → CARRIER_MOBILE
"联通"  → CARRIER_UNICOM
"广电"  → CARRIER_BROADCAST
"内网"  → CARRIER_ALL (使用通用配置)
"未知"  → CARRIER_OTHER
```

#### 步骤3: 数据库查询匹配

**SQL 查询逻辑**:
```sql
SELECT * FROM stream_ip_config 
WHERE enabled = true 
  AND (carrier_type = 'TELECOM' OR carrier_type = 'ALL')
ORDER BY 
  CASE WHEN carrier_type = 'TELECOM' THEN 0 ELSE 1 END,  -- 特定运营商优先
  priority ASC  -- 优先级升序
LIMIT 1
```

**匹配规则**:
1. **优先匹配特定运营商**: 如果客户端是"电信"，优先查找 `carrier_type = 'TELECOM'` 的配置
2. **降级到通用配置**: 如果没有特定运营商的配置，查找 `carrier_type = 'ALL'` 的配置
3. **按优先级排序**: 同一运营商有多个IP时，选择 `priority` 最小的（数字越小优先级越高）
4. **只选择启用的**: 只查询 `enabled = true` 的配置

#### 步骤4: 返回结果

```java
{
    "streamIp": "171.80.4.72",      // 推流IP地址
    "streamPort": 1935,              // 推流端口
    "clientCarrier": "电信",         // 客户端运营商
    "matchType": "TELECOM",          // 匹配类型
    "configId": 1,                   // 配置ID
    "remark": "电信专用推流服务器"    // 备注
}
```

---

### 策略3: 默认推流IP（兜底策略）

**触发条件**: 数据库中没有匹配的推流IP配置

**默认值**:
```java
DEFAULT_STREAM_IP = "171.80.4.72"
DEFAULT_STREAM_PORT = 1935
```

**匹配类型**: `DEFAULT`

---

## 📊 数据库表结构

### stream_ip_config 表

| 字段 | 类型 | 说明 |
|------|------|------|
| id | BIGINT | 主键 |
| ip_address | VARCHAR(50) | 推流IP地址 |
| port | INT | 推流端口（默认1935） |
| carrier_type | VARCHAR(20) | 运营商类型 |
| priority | INT | 优先级（越小越优先） |
| remark | VARCHAR(200) | 备注/名称 |
| enabled | BOOLEAN | 是否启用 |
| created_at | DATETIME | 创建时间 |
| updated_at | DATETIME | 更新时间 |

### 运营商类型 (carrier_type)

| 值 | 说明 | 示例 |
|----|------|------|
| `ALL` | 全部/三网通用 | 适用于所有运营商 |
| `TELECOM` | 电信 | 仅适用于电信用户 |
| `MOBILE` | 移动 | 仅适用于移动用户 |
| `UNICOM` | 联通 | 仅适用于联通用户 |
| `BROADCAST` | 广电 | 仅适用于广电用户 |
| `OTHER` | 其他 | 其他运营商或未知 |

---

## 💡 使用示例

### 示例1: 用户指定推流IP

**场景**: 管理员为VIP用户指定专用推流服务器

```java
// 1. 管理员设置用户推流IP
POST /api/admin/members/{userId}/stream-ip
{
    "streamIpId": 5  // 指定推流IP配置ID
}

// 2. 用户登录时
// assignedStreamIpId = 5
// 直接返回配置ID=5的推流IP，忽略运营商匹配
```

### 示例2: 运营商自动匹配

**场景**: 普通用户，根据运营商自动分配

```java
// 用户登录
客户端IP: 171.217.75.48
运营商查询: "电信"

// 数据库查询
1. 查找 carrier_type = 'TELECOM' 的配置
2. 找到: IP=192.168.1.100, priority=10
3. 返回: streamIp=192.168.1.100
```

### 示例3: 多IP优先级匹配

**场景**: 同一运营商有多个推流服务器

```sql
-- 数据库配置
id | ip_address    | carrier_type | priority | enabled
1  | 192.168.1.100 | TELECOM      | 10       | true
2  | 192.168.1.101 | TELECOM      | 20       | true
3  | 192.168.1.102 | ALL          | 100      | true
```

**匹配结果**:
- 电信用户 → 选择 ID=1 (priority=10，优先级最高)
- 如果ID=1禁用 → 选择 ID=2 (priority=20)
- 如果都禁用 → 选择 ID=3 (通用配置)

---

## 🔧 代码实现位置

### 核心服务类

**文件**: `StreamIpConfigService.java`

**主要方法**:

1. **`getStreamIpForUser()`** - 获取用户推流IP（入口方法）
   ```java
   public Map<String, Object> getStreamIpForUser(
       Long assignedStreamIpId,  // 用户指定的推流IP ID
       String clientIp,          // 客户端IP
       String knownCarrier       // 已知运营商（可选，避免重复查询）
   )
   ```

2. **`getMatchedStreamIpWithCarrier()`** - 根据运营商匹配推流IP
   ```java
   public Map<String, Object> getMatchedStreamIpWithCarrier(
       String clientIp,
       String knownCarrier
   )
   ```

3. **`convertCarrierToType()`** - 运营商名称转配置类型
   ```java
   private String convertCarrierToType(String carrier)
   ```

### 调用位置

**文件**: `AuthController.java`

**登录接口**:
```java
// iOS登录时调用
Map<String, Object> streamIpInfo = streamIpConfigService.getStreamIpForUser(
    user.getAssignedStreamIpId(),  // 用户指定的推流IP
    clientIp,                      // 客户端IP
    clientCarrier                  // 已查询的运营商（避免重复查询）
);

response.put("streamPushIp", streamIpInfo.get("streamIp"));
response.put("streamPushPort", streamIpInfo.get("streamPort"));
```

---

## 📝 管理接口

### 查看所有推流IP配置

```http
GET /api/admin/stream-ip/list
Authorization: Bearer <token>
```

**响应**:
```json
{
  "code": 0,
  "data": [
    {
      "id": 1,
      "ipAddress": "192.168.1.100",
      "port": 1935,
      "carrierType": "TELECOM",
      "priority": 10,
      "remark": "电信专用推流服务器",
      "enabled": true
    }
  ]
}
```

### 添加推流IP配置

```http
POST /api/admin/stream-ip/add
Authorization: Bearer <token>
Content-Type: application/json

{
  "ipAddress": "192.168.1.100",
  "port": 1935,
  "carrierType": "TELECOM",
  "priority": 10,
  "remark": "电信专用推流服务器"
}
```

### 为用户指定推流IP

```http
POST /api/admin/members/{userId}/stream-ip
Authorization: Bearer <token>
Content-Type: application/json

{
  "streamIpId": 1  // 推流IP配置ID，null表示使用自动匹配
}
```

### 批量设置用户推流IP

```http
POST /api/admin/members/batch-stream-ip
Authorization: Bearer <token>
Content-Type: application/json

{
  "userIds": [1, 2, 3],
  "streamIpId": 1
}
```

---

## 🎨 匹配类型说明

| matchType | 说明 | 优先级 |
|-----------|------|--------|
| `ASSIGNED` | 用户指定推流IP | 最高 |
| `TELECOM` | 匹配到电信配置 | 高 |
| `MOBILE` | 匹配到移动配置 | 高 |
| `UNICOM` | 匹配到联通配置 | 高 |
| `BROADCAST` | 匹配到广电配置 | 高 |
| `ALL` | 匹配到通用配置 | 中 |
| `OTHER` | 匹配到其他配置 | 中 |
| `DEFAULT` | 使用默认IP | 最低 |

---

## ⚙️ 配置建议

### 推荐配置方案

#### 方案1: 单运营商单IP

```sql
-- 每个运营商一个推流服务器
INSERT INTO stream_ip_config (ip_address, port, carrier_type, priority, remark) VALUES
('192.168.1.100', 1935, 'TELECOM', 10, '电信推流服务器'),
('192.168.1.101', 1935, 'MOBILE', 10, '移动推流服务器'),
('192.168.1.102', 1935, 'UNICOM', 10, '联通推流服务器'),
('192.168.1.103', 1935, 'ALL', 100, '通用推流服务器（备用）');
```

#### 方案2: 多IP负载均衡

```sql
-- 同一运营商多个IP，通过priority控制优先级
INSERT INTO stream_ip_config (ip_address, port, carrier_type, priority, remark) VALUES
('192.168.1.100', 1935, 'TELECOM', 10, '电信主推流服务器'),
('192.168.1.101', 1935, 'TELECOM', 20, '电信备用推流服务器1'),
('192.168.1.102', 1935, 'TELECOM', 30, '电信备用推流服务器2');
```

#### 方案3: 混合配置

```sql
-- 特定运营商 + 通用备用
INSERT INTO stream_ip_config (ip_address, port, carrier_type, priority, remark) VALUES
('192.168.1.100', 1935, 'TELECOM', 10, '电信专用'),
('192.168.1.101', 1935, 'MOBILE', 10, '移动专用'),
('192.168.1.102', 1935, 'ALL', 100, '通用服务器（其他运营商使用）');
```

---

## 🔍 调试和日志

### 登录日志输出

登录成功时会输出推流IP分配信息：

```
📱 iOS登录: dev001 | IP: 171.217.75.48(电信) | 推流: 192.168.1.100(TELECOM)
```

**格式说明**:
- `dev001`: 用户名
- `171.217.75.48`: 客户端IP
- `电信`: 运营商
- `192.168.1.100`: 分配的推流IP
- `TELECOM`: 匹配类型

### 查看用户推流IP

```http
GET /api/admin/members/{userId}/stream-ip
Authorization: Bearer <token>
```

**响应**:
```json
{
  "code": 0,
  "data": {
    "assignedStreamIpId": 1,
    "streamIp": "192.168.1.100",
    "streamPort": 1935,
    "matchType": "ASSIGNED"
  }
}
```

---

## 📌 注意事项

1. **优先级数字越小越优先**: `priority=10` 比 `priority=20` 优先级高
2. **禁用配置不参与匹配**: 只有 `enabled=true` 的配置才会被匹配
3. **IP地址唯一性**: 同一个IP地址不能重复配置
4. **运营商匹配顺序**: 特定运营商 > 通用配置(ALL) > 默认IP
5. **用户指定优先**: 如果用户有指定推流IP，直接使用，不进行运营商匹配

---

## 🚀 优化建议

1. **缓存运营商查询结果**: 已实现，使用 `knownCarrier` 参数避免重复查询
2. **定期更新IP库**: 保持 `ip2region.xdb` 文件最新
3. **监控推流质量**: 根据推流质量调整优先级
4. **负载均衡**: 同一运营商配置多个IP，通过priority实现负载均衡

---

**最后更新**: 2025-01-XX
