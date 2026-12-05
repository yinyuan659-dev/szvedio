# SRS服务器配置说明

## 概述

本文档说明如何配置SRS服务器与Java后端集成，实现：
1. **推流/播放Token鉴权** - 防止未授权访问
2. **观看人数限制** - 限制每个流最多N人观看（可后台配置）

---

## SRS配置

### 1. 修改SRS配置文件 (srs.conf)

```nginx
# SRS配置文件
listen              1935;
max_connections     1000;
daemon              off;
srs_log_tank        console;

# HTTP API（用于管理）
http_api {
    enabled         on;
    listen          1985;
}

# HTTP Server（用于WebRTC等）
http_server {
    enabled         on;
    listen          8080;
    dir             ./objs/nginx/html;
}

# WebRTC配置
rtc_server {
    enabled         on;
    listen          8000;
    candidate       你的服务器IP;
}

vhost __defaultVhost__ {
    # HTTP回调鉴权
    http_hooks {
        enabled         on;
        # 推流开始时调用（鉴权）
        on_publish      http://你的Java服务IP:9999/api/srs/on_publish;
        # 推流结束时调用
        on_unpublish    http://你的Java服务IP:9999/api/srs/on_unpublish;
        # 播放开始时调用（鉴权 + 人数限制）
        on_play         http://你的Java服务IP:9999/api/srs/on_play;
        # 播放结束时调用
        on_stop         http://你的Java服务IP:9999/api/srs/on_stop;
    }
    
    # WebRTC配置
    rtc {
        enabled         on;
        rtmp_to_rtc     on;
        rtc_to_rtmp     on;
    }
    
    # RTMP配置
    tcp_nodelay     on;
    min_latency     on;
}
```

---

## 推流/播放URL格式

### 推流URL
```
# RTMP推流
rtmp://srs服务器IP/live/房间号?token=推流Token&username=用户名

# WebRTC推流
webrtc://srs服务器IP/live/房间号?token=推流Token&username=用户名
```

### 播放URL
```
# RTMP播放
rtmp://srs服务器IP/live/房间号?token=播放Token&username=用户名

# WebRTC播放
webrtc://srs服务器IP/live/房间号?token=播放Token&username=用户名

# HTTP-FLV播放
http://srs服务器IP:8080/live/房间号.flv?token=播放Token&username=用户名
```

---

## 后端API说明

### 1. SRS回调接口（内部使用）

| 接口 | 说明 |
|------|------|
| `POST /api/srs/on_publish` | 推流开始回调，验证Token |
| `POST /api/srs/on_unpublish` | 推流结束回调 |
| `POST /api/srs/on_play` | 播放开始回调，验证Token + 检查人数 |
| `POST /api/srs/on_stop` | 播放结束回调，减少人数 |

### 2. 后台管理接口

```
# 获取SRS配置
GET /api/admin/srs/config

返回:
{
  "success": true,
  "data": {
    "maxViewersPerStream": 2,
    "requirePublishToken": false,
    "requirePlayToken": false
  }
}

# 设置SRS配置
POST /api/admin/srs/config
Body: {
  "maxViewersPerStream": 2,
  "requirePublishToken": false,
  "requirePlayToken": false
}
```

---

## 观看人数限制流程

```
1. 用户A开始播放流 "room123"
   ↓
2. SRS调用 /api/srs/on_play
   ↓
3. 后端检查 Redis: srs:stream:viewers:room123 的大小
   ↓
4. 如果 当前人数 < 最大人数(2)
   → 允许播放，将用户A加入Redis集合
   → 返回 { "code": 0 }
   ↓
5. 如果 当前人数 >= 最大人数(2)
   → 拒绝播放
   → 返回 { "code": 3, "msg": "观看人数已满" }
   
6. 用户A断开播放
   ↓
7. SRS调用 /api/srs/on_stop
   ↓
8. 后端从Redis集合中移除用户A
```

---

## Redis Key说明

| Key | 类型 | 说明 | 过期时间 |
|-----|------|------|----------|
| `srs:stream:viewers:{stream}` | Set | 流的观看者clientId集合 | 24小时 |
| `srs:stream:publisher:{stream}` | String | 流的推流者 | 24小时 |

---

## 部署步骤

### 1. 数据库升级
```bash
# 创建系统配置表
docker exec -it ai-device-mysql mysql -uroot -p ai_device_control
```
然后执行：
```sql
CREATE TABLE IF NOT EXISTS system_config (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    config_key VARCHAR(100) UNIQUE NOT NULL,
    config_value VARCHAR(500),
    description VARCHAR(200),
    created_at DATETIME DEFAULT CURRENT_TIMESTAMP,
    updated_at DATETIME DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP
);

INSERT INTO system_config (config_key, config_value, description) VALUES 
('max_viewers_per_stream', '2', '每个流最大观看人数');
```

### 2. 重新部署Java后端
```bash
mvn clean package -DskipTests
docker-compose up -d --build app
```

### 3. 配置SRS
修改SRS配置文件，添加http_hooks配置，指向你的Java后端。

### 4. 在后台设置观看人数限制
访问总代理后台 → 系统设置 → SRS配置 → 设置每个流最大观看人数

---

## 注意事项

1. **SRS回调接口不要对外暴露**
   - 回调接口 `/api/srs/*` 应该只允许SRS服务器访问
   - 可以在Nginx中配置IP白名单

2. **Token验证**
   - 默认不强制Token验证（方便测试）
   - 生产环境建议开启Token验证

3. **观看人数限制**
   - 默认限制每个流最多2人观看
   - 可以在后台动态修改

---

## 测试

### 测试推流
```bash
# 使用FFmpeg推流
ffmpeg -re -i test.mp4 -c copy -f flv "rtmp://srs服务器IP/live/test?token=abc123&username=testuser"
```

### 测试播放
```bash
# 使用FFplay播放
ffplay "rtmp://srs服务器IP/live/test?token=xyz789&username=viewer1"
```

### 查看当前观看人数
```bash
# 通过Redis查看
redis-cli -a 你的密码 -p 5733 SCARD "srs:stream:viewers:test"
```
