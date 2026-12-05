# CDN配置记录

> 配置日期：2026-01-28  
> CDN服务商：阿里云CDN + 全站加速DCDN  
> 源站IP：8.162.10.80（保密！）

---

## 🌐 域名列表

| 域名 | 用途 | 端口 | HTTPS | 产品 | CNAME |
|------|------|------|-------|------|-------|
| `api.147258yql.cn` | API接口 | 9999 | ✅ 已开启 | CDN | `api.147258yql.cn.w.kunlunaq.com` |
| `ws.147258yql.cn` | WebSocket | 80→9999 | ✅ 已开启 | **DCDN** | `ws.147258yql.cn.w.kunlunpi.com` |
| `dl.147258yql.cn` | 软件更新/文件下载 | 10004 | ❌ 未开启 | CDN | `dl.147258yql.cn.w.kunlunaq.com` |
| `s1.147258yql.cn` | 总代理后端 | 10001 | ❌ 待配置 | CDN | `s1.147258yql.cn.w.kunlunaq.com` |
| `s2.147258yql.cn` | 代理后端 | 10002 | ❌ 待配置 | CDN | `s2.147258yql.cn.w.kunlunaq.com` |

---

## 📌 待完成事项（重要！）

### 1. 设置封顶保护（防止高额账单）
```
CDN/DCDN → 域名管理 → 各域名 → 用量封顶

建议配置：
- 流量封顶：50GB 或 100GB/天
- 带宽封顶：50Mbps 或 100Mbps
- HTTPS请求数封顶：100万次/天
```

### 2. 配置服务器防火墙（关键！隐藏真实IP）
```
阿里云ECS → 安全组 → 配置规则

只允许阿里云CDN/DCDN回源IP访问：
- 80端口（DCDN回源WebSocket）
- 9999端口（API服务）
- 10001端口（总代理后端）
- 10002端口（代理后端）
- 10004端口（文件下载）
```

### 3. ~~测试WebSocket~~ ✅ 已解决
```
问题：普通CDN不支持WebSocket
解决：使用全站加速DCDN + Nginx反向代理
```

### 4. 变更备案信息
```
当前备案IP: 8.130.81.179（旧）
需要更新为: 8.162.10.80
```

### 5. 给dl、s1、s2配置HTTPS证书（如果iOS使用）

---

## ✅ 已完成配置

### api.147258yql.cn（API接口）
```
产品：阿里云CDN
端口：9999
HTTPS：已开启
证书：cert-15524522，到期2027-01-28
回源超时：300秒
缓存：不缓存（0秒）
协议重定向：HTTP → HTTPS
```

### ws.147258yql.cn（WebSocket专用）⭐ 新增
```
产品：阿里云全站加速DCDN
源站端口：80（Nginx代理到9999）
HTTPS：已开启
证书：cert-15526720，到期2027-01-28
HTTP/2：关闭（WebSocket要求）
WebSocket：已开启
连接超时：300秒
回源协议：HTTP
协议重定向：HTTP → HTTPS
OCSP Stapling：开启
```

### dl.147258yql.cn（软件更新）
```
产品：阿里云CDN
端口：10004
HTTPS：未开启
Range回源：已开启（支持断点续传）
缓存：不缓存
```

### s1.147258yql.cn（总代理后端）
```
产品：阿里云CDN
端口：10001
HTTPS：未开启
缓存：不缓存
```

### s2.147258yql.cn（代理后端）
```
产品：阿里云CDN
端口：10002
HTTPS：未开启
缓存：不缓存
```

---

## 🔧 服务器配置变更

### Nginx配置（docker/nginx/conf.d/default.conf）
```nginx
# 新增80端口，用于DCDN WebSocket回源
server {
    listen 80;
    server_name ws.147258yql.cn;
    
    location /ws {
        proxy_pass http://app:9999;
        proxy_http_version 1.1;
        proxy_set_header Upgrade $http_upgrade;
        proxy_set_header Connection "upgrade";
        proxy_set_header Host $host;
        proxy_set_header X-Real-IP $remote_addr;
        proxy_set_header X-Forwarded-For $proxy_add_x_forwarded_for;
        proxy_read_timeout 300s;
        proxy_connect_timeout 75s;
    }
    
    location /api/ {
        proxy_pass http://app:9999;
        proxy_set_header Host $host;
        proxy_set_header X-Real-IP $remote_addr;
        proxy_set_header X-Forwarded-For $proxy_add_x_forwarded_for;
        proxy_http_version 1.1;
        proxy_set_header Connection "";
        proxy_read_timeout 300s;
    }
}
```

### docker-compose.yml
```yaml
nginx:
  ports:
    - "80:80"      # 新增，DCDN WebSocket回源用
    - "10001:10001"
    - "10002:10002"
    - "10003:10003"
    - "10004:10004"
```

---

## 🔧 访问方式对照

| 服务 | 之前 | 之后 |
|------|------|------|
| API | http://8.162.10.80:9999 | https://api.147258yql.cn |
| WebSocket | ws://8.162.10.80:9999/ws | **wss://ws.147258yql.cn/ws** |
| 软件更新 | http://8.162.10.80:10004 | http://dl.147258yql.cn |
| 总代理后端 | http://8.162.10.80:10001 | http://s1.147258yql.cn |
| 代理后端 | http://8.162.10.80:10002 | http://s2.147258yql.cn |

---

## 📱 代码修改

```javascript
// API和WebSocket分离！
const API_URL = "https://api.147258yql.cn";
const WS_URL = "wss://ws.147258yql.cn/ws";  // 注意：用ws域名！
const DOWNLOAD_URL = "http://dl.147258yql.cn";
const ADMIN_URL = "http://s1.147258yql.cn";
const AGENT_URL = "http://s2.147258yql.cn";
```

### iOS Swift
```swift
let API_URL = "https://api.147258yql.cn"
let WS_URL = "wss://ws.147258yql.cn/ws"
```

---

## 🔍 测试命令

```bash
# DNS解析测试
nslookup api.147258yql.cn
nslookup ws.147258yql.cn
nslookup dl.147258yql.cn
nslookup s1.147258yql.cn
nslookup s2.147258yql.cn

# HTTP测试
curl -I https://api.147258yql.cn/
curl -I https://ws.147258yql.cn/ws
curl -I http://dl.147258yql.cn/
curl -I http://s1.147258yql.cn/
curl -I http://s2.147258yql.cn/

# WebSocket测试（需要wscat工具）
wscat -c "wss://ws.147258yql.cn/ws?token=xxx"
```

---

## 📝 备案信息

```
域名：147258yql.cn
网站名称：火麒麟
备案号：黔ICP备2026001476号-1
```

---

## 🔗 控制台链接

- [阿里云CDN](https://cdn.console.aliyun.com/)
- [全站加速DCDN](https://dcdn.console.aliyun.com/)
- [云解析DNS](https://dns.console.aliyun.com/)
- [SSL证书](https://yundun.console.aliyun.com/?p=cas)
- [ICP备案](https://beian.aliyun.com/)

---

## 📅 配置时间线

| 时间 | 操作 |
|------|------|
| 2026-01-28 14:27 | api.147258yql.cn 添加成功 |
| 2026-01-28 15:38 | api域名 HTTPS+CNAME 完成 |
| 2026-01-28 16:01 | dl.147258yql.cn 添加成功 |
| 2026-01-28 16:xx | s1.147258yql.cn 添加成功 |
| 2026-01-28 16:xx | s2.147258yql.cn 添加成功 |
| 2026-01-28 19:17 | ws.147258yql.cn DCDN添加成功 |
| 2026-01-28 19:20 | 服务器Nginx配置80端口代理 |
| 2026-01-28 19:35 | ws.147258yql.cn HTTPS+WebSocket配置完成 |

---

## 🛡️ CDN防护配置

### 1. IP访问限制（访问控制）

**位置：** CDN/DCDN → 域名管理 → 目标域名 → 访问控制 → IP黑白名单

```
配置方式：
- 黑名单模式：禁止指定IP访问（适合封禁攻击IP）
- 白名单模式：只允许指定IP访问（不适合公开服务）

建议配置（黑名单模式）：
- 发现恶意IP后添加到黑名单
- 支持IP段，如：192.168.1.0/24
- 最多支持100条规则
```

### 2. Referer防盗链

**位置：** CDN/DCDN → 域名管理 → 目标域名 → 访问控制 → Referer防盗链

```
适用场景：防止资源被其他网站盗用

建议配置（dl.147258yql.cn 下载域名）：
- 类型：白名单
- 规则：
  *.147258yql.cn
  147258yql.cn
- 允许空Referer：是（客户端直接下载需要）
```

### 3. UA黑白名单

**位置：** CDN/DCDN → 域名管理 → 目标域名 → 访问控制 → UA黑白名单

```
适用场景：屏蔽恶意爬虫/扫描器

建议黑名单：
- curl（可选，测试时需要）
- python-requests
- Scrapy
- sqlmap
- nmap
```

### 4. 频次控制（限流）✅ 已配置

**⚠️ 阿里云CDN标准版没有"每秒请求数限制"功能，已通过源站Nginx实现！**

#### ✅ 已生效的Nginx限流配置（2026-01-29）

| 服务 | 端口 | 限流 | 突发 | 并发连接 |
|------|------|------|------|---------|
| **WebSocket** | 80 | 50次/秒/IP | 100 | 20个 |
| **API** | 80/10001/10002 | 20次/秒/IP | 50 | 50个 |
| **管理后台** | 10001/10002 | 30次/秒/IP | 100 | - |
| **文件下载** | 10003/10004 | 5次/秒/IP | 10 | 5个 |

**超限返回：** 429 Too Many Requests

#### 配置文件位置
```
docker/nginx/nginx.conf        - 限流区域定义
docker/nginx/conf.d/default.conf - 应用限流规则
```

#### 关键配置（nginx.conf）
```nginx
# 获取CDN传递的真实IP
set_real_ip_from 0.0.0.0/0;
real_ip_header X-Forwarded-For;
real_ip_recursive on;

# 限流区域定义
limit_req_zone $binary_remote_addr zone=ws_limit:10m rate=50r/s;
limit_req_zone $binary_remote_addr zone=api_limit:10m rate=20r/s;
limit_req_zone $binary_remote_addr zone=admin_limit:10m rate=30r/s;
limit_req_zone $binary_remote_addr zone=dl_limit:10m rate=5r/s;
```

#### 重载配置命令
```bash
docker exec ai-device-nginx nginx -t      # 测试配置
docker exec ai-device-nginx nginx -s reload  # 重载
```

### 5. 远程鉴权（高级）

```
如果需要更复杂的访问控制：
CDN → 访问控制 → 远程鉴权
可以让每个请求先经过你的鉴权服务器验证
```

---

## 🔐 安全防护后端API（新增）

### 接口列表

| 接口 | 方法 | 说明 |
|------|------|------|
| `/api/admin/security/overview` | GET | 安全概览 |
| `/api/admin/security/ip-stats` | GET | IP访问统计 |
| `/api/admin/security/suspicious-ips` | GET | 异常IP列表 |
| `/api/admin/security/blacklist` | GET | 黑名单列表 |
| `/api/admin/security/blacklist` | POST | 添加IP到黑名单 |
| `/api/admin/security/blacklist/batch` | POST | 批量封禁IP |
| `/api/admin/security/blacklist/{ip}` | DELETE | 移除IP |
| `/api/admin/security/access-logs` | GET | 访问日志 |
| `/api/admin/security/ip-detail/{ip}` | GET | IP详情 |

### 示例请求

```bash
# 获取安全概览
curl -H "Authorization: Bearer xxx" https://api.147258yql.cn/api/admin/security/overview

# 获取可疑IP（5分钟内超过100次请求）
curl -H "Authorization: Bearer xxx" "https://api.147258yql.cn/api/admin/security/suspicious-ips?threshold=100&minutes=5"

# 封禁IP
curl -X POST -H "Authorization: Bearer xxx" -H "Content-Type: application/json" \
  -d '{"ip":"1.2.3.4","reason":"恶意请求"}' \
  https://api.147258yql.cn/api/admin/security/blacklist

# 批量封禁
curl -X POST -H "Authorization: Bearer xxx" -H "Content-Type: application/json" \
  -d '{"ips":["1.2.3.4","5.6.7.8"],"reason":"CC攻击"}' \
  https://api.147258yql.cn/api/admin/security/blacklist/batch
```

---

## 🔒 服务器安全组配置（关键！隐藏源站IP）

### 阿里云ECS安全组配置

**位置：** [ECS控制台](https://ecs.console.aliyun.com/) → 安全组 → 配置规则

### 步骤1：获取阿里云CDN/DCDN回源IP段

```
CDN回源IP段（需定期更新）：
https://help.aliyun.com/document_detail/27157.html

或通过API获取：
aliyun cdn DescribeCdnRegionAndIsp
```

**常用CDN回源IP段（2026年）：**
```
# 这些IP段需要从阿里云官方文档获取最新的
# CDN回源IP段示例：
101.37.0.0/16
106.11.0.0/16
112.124.0.0/16
114.215.0.0/16
115.124.0.0/15
... 等等（完整列表见官方文档）
```

### 步骤2：配置安全组入站规则

```
原则：只允许CDN回源IP + 自己管理IP访问业务端口

端口开放规则：
┌─────────┬──────────────────────────────────────┐
│ 端口    │ 允许的源IP                            │
├─────────┼──────────────────────────────────────┤
│ 22      │ 仅你的管理IP（如家里/公司固定IP）      │
│ 80      │ 阿里云CDN/DCDN回源IP段                │
│ 9999    │ 阿里云CDN回源IP段                     │
│ 10001   │ 阿里云CDN回源IP段                     │
│ 10002   │ 阿里云CDN回源IP段                     │
│ 10004   │ 阿里云CDN回源IP段                     │
└─────────┴──────────────────────────────────────┘

禁止规则：
- 删除/禁用 0.0.0.0/0 对业务端口的访问！
```

### 步骤3：安全组配置示例

```
# 入方向规则（从上到下匹配）

# 1. SSH管理（只允许你的IP）
优先级: 1
协议: TCP
端口: 22
源: 你的固定IP/32（如：123.123.123.123/32）
动作: 允许

# 2. CDN回源端口（允许CDN IP段）
优先级: 10
协议: TCP
端口: 80,9999,10001,10002,10004
源: 阿里云CDN回源IP段（需要逐条添加）
动作: 允许

# 3. 拒绝其他所有访问业务端口
优先级: 100
协议: TCP
端口: 80,9999,10001,10002,10004
源: 0.0.0.0/0
动作: 拒绝
```

### 验证配置是否生效

```bash
# 从外网直接访问源站（应该被拒绝）
curl -v http://8.162.10.80:9999
# 预期结果：连接超时或拒绝

# 通过CDN访问（应该正常）
curl -v https://api.147258yql.cn
# 预期结果：正常返回
```

---

## ⚠️ 重要提醒

1. **WebSocket必须用ws域名**：`wss://ws.147258yql.cn/ws`
2. **API用api域名**：`https://api.147258yql.cn`
3. **不要混用！** 普通CDN不支持WebSocket
4. **定期更新CDN回源IP段** —— 阿里云可能会更新
5. **源站IP保密** —— 不要在任何公开场合暴露

---

## 🛡️ 安全防护体系总结（2026-01-29）

### 一、整体架构

```
                         ┌─────────────────────────────────────┐
                         │           阿里云CDN/DCDN            │
                         │  ┌───────────┐  ┌───────────────┐  │
    用户/攻击者 ────────→ │  │ IP黑白名单 │  │ Referer防盗链 │  │
                         │  └───────────┘  └───────────────┘  │
                         │         │ 回源（仅CDN IP可访问）     │
                         └─────────┼───────────────────────────┘
                                   ↓
                         ┌─────────────────────────────────────┐
                         │         阿里云ECS服务器              │
                         │  ┌───────────────────────────────┐  │
                         │  │       安全组（只允许CDN IP）    │  │
                         │  └───────────────────────────────┘  │
                         │                 ↓                   │
                         │  ┌───────────────────────────────┐  │
                         │  │    Nginx 限流 + 真实IP识别     │  │
                         │  │  (50次/秒 WebSocket, 20次/秒 API) │  │
                         │  └───────────────────────────────┘  │
                         │                 ↓                   │
                         │  ┌───────────────────────────────┐  │
                         │  │   Spring Boot 应用层防护       │  │
                         │  │  - 访问日志记录(Redis)         │  │
                         │  │  - IP黑名单检查                │  │
                         │  │  - 自动封禁(每5分钟检测)       │  │
                         │  └───────────────────────────────┘  │
                         └─────────────────────────────────────┘
```

### 二、各层防护措施

#### 1️⃣ CDN层（阿里云CDN/DCDN）

| 功能 | 状态 | 说明 |
|------|------|------|
| 隐藏源站IP | ✅ | 所有流量通过CDN，源站IP不暴露 |
| HTTPS加密 | ✅ | api/ws域名已开启HTTPS |
| IP黑名单 | ✅ 可用 | 手动添加恶意IP |
| Referer防盗链 | ✅ 可用 | 防止资源被盗用 |
| UA黑名单 | ✅ 可用 | 屏蔽恶意爬虫 |
| DDoS防护 | ✅ 自带 | CDN节点有基础DDoS防护 |

#### 2️⃣ 安全组层（阿里云ECS）

| 端口 | 允许来源 | 说明 |
|------|---------|------|
| 22 | 管理员IP | SSH管理 |
| 80 | CDN回源IP段 | WebSocket |
| 9999 | CDN回源IP段 | API服务 |
| 10001-10004 | CDN回源IP段 | 后台/下载服务 |
| 其他 | 拒绝 | 禁止直接访问 |

#### 3️⃣ Nginx层（限流）

| 服务 | 限流配置 | 超限返回 |
|------|---------|---------|
| WebSocket | 50次/秒/IP，突发100 | 429 |
| API | 20次/秒/IP，突发50 | 429 |
| 管理后台 | 30次/秒/IP，突发100 | 429 |
| 文件下载 | 5次/秒/IP，突发10 | 429 |

**关键配置：**
- 获取CDN真实IP：`X-Forwarded-For`
- 配置文件：`docker/nginx/nginx.conf`

#### 4️⃣ 应用层（Spring Boot）

| 功能 | 说明 |
|------|------|
| **访问日志记录** | 每个请求记录IP、路径、时间到Redis |
| **IP黑名单检查** | 被封禁的IP直接返回403 |
| **自动封禁** | 每5分钟检测，超阈值自动封禁 |
| **管理后台** | 可视化查看统计、手动封禁 |

**自动封禁配置（可在后台调整）：**
```
默认阈值：5分钟内500次请求
检测周期：每5分钟
支持白名单：不封禁指定IP
```

### 三、SRS流媒体防护

| 层级 | 措施 |
|------|------|
| **CDN** | WebSocket通过DCDN加速 |
| **推流Token** | 推流需要携带Token验证 |
| **播放Token** | 播放需要携带Token验证 |
| **观看人数限制** | 每个流最多2人观看（可配置） |
| **IP分配** | 按运营商智能分配SRS节点 |

### 四、应对不同级别攻击

#### 🟢 小规模攻击（几百次/秒）

```
应对措施（自动）：
1. Nginx限流自动拦截超限请求
2. 应用层自动封禁异常IP
3. Redis记录攻击IP供分析

操作步骤：
无需操作，系统自动处理
```

#### 🟡 中等规模攻击（几千次/秒）

```
应对措施：
1. 自动封禁生效
2. 手动在CDN控制台添加IP黑名单
3. 降低自动封禁阈值（如100次/5分钟）

操作步骤：
1. 登录总代理后台 → 安全防护
2. 查看可疑IP列表
3. 批量封禁
4. 在阿里云CDN添加IP黑名单
```

#### 🔴 大规模DDoS攻击（几万次/秒以上）

```
应对措施：
1. 阿里云CDN自带基础DDoS防护
2. 购买阿里云DDoS高防（付费）
3. 临时关闭服务/切换IP

紧急操作步骤：
1. 登录阿里云CDN控制台
2. 开启"用量封顶"防止高额账单
   - 流量封顶：50GB/天
   - 带宽封顶：100Mbps
3. 联系阿里云客服开通临时防护
4. 如果持续攻击，考虑购买DDoS高防

付费防护产品：
- DDoS高防IP：按天/月付费
- WAF防火墙：精细化防护
- ESA安全加速：企业级防护
```

### 五、监控告警

#### 当前已有

| 功能 | 位置 |
|------|------|
| IP访问统计 | 总代理后台 → 安全防护 |
| 可疑IP检测 | 总代理后台 → 安全防护 |
| 黑名单管理 | 总代理后台 → 安全防护 |
| 自动封禁 | 后台定时任务（每5分钟） |

#### 待开发

| 功能 | 说明 |
|------|------|
| 邮件告警 | 被攻击时发送邮件通知 |
| 短信告警 | 严重攻击时短信通知 |
| CDN黑名单同步 | 自动同步黑名单到阿里云CDN |

### 六、日常运维检查

```bash
# 1. 查看Nginx限流日志
docker logs ai-device-nginx --tail 100 | grep -i limit

# 2. 查看当前黑名单数量
redis-cli SCARD security:blacklist

# 3. 查看最近访问IP统计
redis-cli KEYS "security:ip_access:*" | wc -l

# 4. 手动触发自动封禁检测
curl -X POST -H "Authorization: Bearer xxx" \
  -H "Content-Type: application/json" \
  -d '{"threshold":100,"minutes":5}' \
  https://api.147258yql.cn/api/admin/security/auto-block/trigger
```

### 七、防护配置文件清单

| 文件 | 位置 | 说明 |
|------|------|------|
| nginx.conf | docker/nginx/ | Nginx限流配置 |
| default.conf | docker/nginx/conf.d/ | 限流规则应用 |
| AccessLogFilter.java | filter/ | 访问日志记录 |
| SecurityService.java | service/ | 安全防护服务 |
| SecurityController.java | controller/ | 安全防护API |
| AutoBlockTask.java | task/ | 自动封禁任务 |

---

## 📊 防护效果预期

| 攻击类型 | 防护效果 |
|---------|---------|
| 扫描探测 | ✅ 完全拦截（限流+黑名单） |
| CC攻击 | ✅ 有效缓解（限流+自动封禁） |
| 小规模DDoS | ✅ CDN吸收 |
| 大规模DDoS | ⚠️ 需购买高防 |
| 源站IP泄露 | ✅ 已隐藏（CDN+安全组） |