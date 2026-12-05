# 连接方式 / SRS / P2P 后端配置核对与优化文档

> 项目：`ai-device-control-demo`（Spring Boot，端口 `9999`）
> 场景：iOS 推流端 + PC 拉流端，WebRTC 直播，支持 **P2P 直连** 与 **SRS 中转** 两种连接方式
> 性质：只读核对 + 优化建议，未修改任何业务代码
> 核对日期：2026-06-22

---

## 一、结论速览

| 主题 | 现状结论 |
|------|----------|
| 连接方式开关 | `connect.mode` 存于 `system_config` 表，取值 `auto`（默认，P2P 优先）/ `srs`（强制 SRS）；**代码层无枚举校验** |
| 登录下发 | 登录响应用 `Map<String,Object>` 动态拼装（**无 LoginResponse DTO**），下发 `connectMode / iceServers / maxP2PViewers / forceRelay / streamPushIp / streamPushPort` 等 |
| SRS 地址端口 | 推流 IP/端口来自 `stream_ip_config` 表（默认兜底 `8.162.11.163:1935`）；SRS API/WebRTC 端口（1985/8080/8000）只在 `SRS配置说明.md`，**不在 Spring 应用配置** |
| TURN/STUN | 默认仅下发 STUN（qq + google）；TURN 需通过 `p2p.ice.servers` JSON 动态注入，**代码内无硬编码 TURN URL** |
| SRT | **全项目未发现任何 SRT 字段/端口/URL 配置** |
| 信令 | WebSocket/STOMP 与 HTTP 共用 `9999`；端点 `/ws`（原生，无 SockJS）、`/ws-sockjs`（浏览器）；信令 `@MessageMapping("/webrtc/signal")` 纯透传到 `/topic/device/{id}/webrtc` |
| 文档 | 存在 `SRS配置说明.md`、`SRS安装说明.md`、`STREAM_IP_ALLOCATION.md`、`IOS_LOGIN_API_DOC.md` 等 |

---

## 二、连接方式配置（connect.mode）

### 2.1 常量定义

`SystemConfigService` 中以注释声明取值范围，**没有专用 getter/setter，也没有枚举校验**：

```221:224:src/main/java/com/example/aidevicecontrol/service/SystemConfigService.java
    public static final String MAX_P2P_VIEWERS = "p2p.max.viewers";  // P2P 直连最大同时观看人数，默认4
    public static final String P2P_ICE_SERVERS = "p2p.ice.servers";  // P2P ICE 服务器列表 (JSON数组)，总代理可动态增删 TURN 节点
    public static final String P2P_FORCE_RELAY = "p2p.force.relay";  // 强制走 TURN 中继（测试用），默认 false
    public static final String CONNECT_MODE    = "connect.mode";     // 连接方式: "auto"(默认,P2P优先自动协商) | "srs"(强制SRS)
```

读写走通用 KV 方法：

```29:31:src/main/java/com/example/aidevicecontrol/service/SystemConfigService.java
    public String get(String key, String defaultValue) {
        Optional<SystemConfig> configOpt = systemConfigRepository.findByConfigKey(key);
        return configOpt.map(SystemConfig::getConfigValue).orElse(defaultValue);
```

- **存储**：`system_config.config_key = 'connect.mode'`
- **默认值**：无 DB 记录时，所有读取点 fallback `"auto"`
- **取值范围**：约定 `auto` / `srs`，仅靠注释，无代码强校验

### 2.2 读取与下发点（共 4 处，全在 AuthController）

| 接口 | 路径 | 下发字段 |
|------|------|----------|
| iOS 加密登录 | `POST /api/auth/login` | `connectMode` |
| iOS 一机一码 | `POST /api/auth/login/device` | `connectMode` |
| iOS 简化登录 | `POST /api/auth/login/simple` | `connectMode` |
| PC 控制端登录 | `POST /api/auth/login/control` | `connectMode` + `useP2P` |

iOS 登录读取点：

```469:476:src/main/java/com/example/aidevicecontrol/controller/AuthController.java
                response.put("connectMode", systemConfigService.get(
                        com.example.aidevicecontrol.service.SystemConfigService.CONNECT_MODE, "auto"));
            } catch (Exception e) {
                response.put("iceServers", getDefaultIceServers());
                response.put("forceRelay", false);
                response.put("maxP2PViewers", 4);
                response.put("connectMode", "auto");
```

PC 端额外推导 `useP2P`：

```1328:1331:src/main/java/com/example/aidevicecontrol/controller/AuthController.java
            String connectMode = systemConfigService.get(
                    com.example.aidevicecontrol.service.SystemConfigService.CONNECT_MODE, "auto");
            response.put("connectMode", connectMode);
            response.put("useP2P", !"srs".equalsIgnoreCase(connectMode));
```

> 注意：`POST /api/auth/login/android` **不下发** `connectMode`，仅下发 `streamPushIp` 等。

### 2.3 修改接口

无专用接口，通过通用 KV CRUD 修改：

```51:63:src/main/java/com/example/aidevicecontrol/controller/SystemConfigController.java
    @PutMapping("/{key}")
    public ResponseEntity<?> updateConfig(
            @PathVariable("key") String key, 
            @RequestBody Map<String, String> body) {
        try {
            String value = body.get("value");
            if (value == null) {
                // ... 400 ...
            }
            configService.updateConfig(key, value);
```

- 读：`GET /api/config/connect.mode`
- 写：`PUT /api/config/connect.mode` Body `{"value":"srs"}` / `{"value":"auto"}`
- 管理端通用写：`POST /api/admin/system/config`（`AdminController` L2043-2064）

---

## 三、登录接口下发的 WebRTC 字段

主登录接口返回体核心段（**无 DTO，纯 Map 拼装**）：

```454:477:src/main/java/com/example/aidevicecontrol/controller/AuthController.java
            // ⭐ P2P ICE 服务器（含 TURN，供 iOS 端 P2P 使用）
            try {
                String iceServersJson = systemConfigService.get(
                        com.example.aidevicecontrol.service.SystemConfigService.P2P_ICE_SERVERS, null);
                if (iceServersJson != null && !iceServersJson.isEmpty()) {
                    com.fasterxml.jackson.databind.ObjectMapper om = new com.fasterxml.jackson.databind.ObjectMapper();
                    response.put("iceServers", om.readValue(iceServersJson, List.class));
                } else {
                    response.put("iceServers", getDefaultIceServers());
                }
                String forceRelayStr = systemConfigService.get(
                        com.example.aidevicecontrol.service.SystemConfigService.P2P_FORCE_RELAY, "false");
                response.put("forceRelay", Boolean.parseBoolean(forceRelayStr));
                response.put("maxP2PViewers", Integer.parseInt(systemConfigService.get(
                        com.example.aidevicecontrol.service.SystemConfigService.MAX_P2P_VIEWERS, "4")));
                response.put("connectMode", systemConfigService.get(
                        com.example.aidevicecontrol.service.SystemConfigService.CONNECT_MODE, "auto"));
            } catch (Exception e) {
                response.put("iceServers", getDefaultIceServers());
                response.put("forceRelay", false);
                response.put("maxP2PViewers", 4);
                response.put("connectMode", "auto");
                System.err.println("获取P2P ICE配置失败(login): " + e.getMessage());
            }
```

推流 IP/端口（来自节点分配）：

```421:424:src/main/java/com/example/aidevicecontrol/controller/AuthController.java
            Map<String, Object> streamIpInfo = streamIpConfigService.allocateNodeForUser(
                    user.getUsername(), user.getAssignedStreamIpId());
            response.put("streamPushIp", streamIpInfo.get("streamIp"));
            response.put("streamPushPort", streamIpInfo.get("streamPort"));
```

### 字段总表

| 字段 | iOS `/login` | PC `/login/control` | 来源 | 默认/兜底 |
|------|:---:|:---:|------|------|
| `connectMode` | ✅ | ✅ | `system_config.connect.mode` | `auto` |
| `iceServers` | ✅ | ✅ | `system_config.p2p.ice.servers` 或代码兜底 | STUN(qq+google) |
| `maxP2PViewers` | ✅ | ✅ | `system_config.p2p.max.viewers` | `4` |
| `forceRelay` | ✅ | ✅ | `system_config.p2p.force.relay` | `false` |
| `useP2P` | ❌ | ✅ | 由 `connectMode` 推导 | `!srs` |
| `streamPushIp` | ✅ | ❌ | `stream_ip_config` + Redis 分配 | `8.162.11.163` |
| `streamPushPort` | ✅ | ❌ | `stream_ip_config.port` | `1935` |
| `nodeCurrentConnections` / `nodeMaxConnections` | ✅ | ❌ | Redis / `stream_ip_config` | — |
| `streamKey` / `stream_key` | ❌ | ❌ | 不在登录，走 `POST /api/auth/stream/token` | — |
| `stream_push_ip`（蛇形） | ❌ | ❌ | **代码无此命名** | — |

> 关键命名差异（对接易踩坑）：后端只有 **camelCase `streamPushIp`**，没有 `stream_push_ip`；**`streamKey` 不在登录响应**，需单独取 Token。

---

## 四、SRS / TURN / STUN / WebRTC 配置

### 4.1 SRS 推流地址端口

`application.yml` **未配置** SRS 地址；推流 IP/端口由 `stream_ip_config` 表驱动，代码兜底：

```35:37:src/main/java/com/example/aidevicecontrol/service/StreamIpConfigService.java
    // 默认推流IP（当数据库没有配置时使用）
    private static final String DEFAULT_STREAM_IP = "8.162.11.163";
    private static final int DEFAULT_STREAM_PORT = 1935;
```

```24:28:src/main/java/com/example/aidevicecontrol/entity/StreamIpConfig.java
    /**
     * 推流端口（默认1935）
     */
    @Column(name = "port")
    private Integer port = 1935;
```

SRS Token 密钥与回调白名单（`@Value` 默认值）：

```44:50:src/main/java/com/example/aidevicecontrol/service/SrsStreamService.java
    @Value("${srs.publish.secret:YuQiLin2026SrsSecret}")
    private String publishSecret;
    
    @Value("${srs.play.secret:YuQiLin2026PlaySecret}")
    private String playSecret;
```

```42:44:src/main/java/com/example/aidevicecontrol/controller/SrsCallbackController.java
    // SRS服务器IP白名单（从配置文件读取，多个IP用逗号分隔）
    @Value("${srs.callback.allowed-ips:127.0.0.1,39.97.46.221}")
    private String allowedIpsConfig;
```

> SRS API(1985) / HTTP(8080) / RTC(8000) 端口只在 `SRS配置说明.md`，**不在 Spring 应用配置**；端口 `1985 / 10080 / srtp` 在 `src/main` 下无任何引用。

### 4.2 TURN / STUN

默认 ICE 兜底**只有 STUN**，无内置 TURN：

```1601:1614:src/main/java/com/example/aidevicecontrol/controller/AuthController.java
    private java.util.List<Map<String, Object>> getDefaultIceServers() {
        java.util.List<Map<String, Object>> servers = new java.util.ArrayList<>();
        
        Map<String, Object> qqStun = new java.util.HashMap<>();
        qqStun.put("urls", java.util.List.of("stun:stun.qq.com:3478"));
        qqStun.put("region", "cn");
        servers.add(qqStun);
        
        Map<String, Object> googleStun = new java.util.HashMap<>();
        googleStun.put("urls", java.util.List.of("stun:stun.l.google.com:19302"));
        googleStun.put("region", "global");
        servers.add(googleStun);
        
        return servers;
```

TURN 需在 `system_config.p2p.ice.servers` 的 JSON 中按标准 WebRTC ICE 格式（`urls/username/credential`）动态添加。

---

## 五、SRT 核对结果

**全项目（`src/main` Java/yml、`.md`、`.sql`）未发现任何 SRT 相关内容**：

- 搜索 `srt`、`SRT`、`srt://`、`srtUrl`、`srt_url`、端口 `10080` —— 全部无匹配
- 直播链路只有两条：**WebRTC P2P（STOMP 信令）** 或 **SRS（RTMP/WebRTC + HTTP Hooks 鉴权）**

---

## 六、WebSocket / STOMP 信令

与 HTTP 共用 `9999` 端口。配置类：

```10:40:src/main/java/com/example/aidevicecontrol/config/WebSocketConfig.java
@Configuration
@EnableWebSocketMessageBroker
public class WebSocketConfig implements WebSocketMessageBrokerConfigurer {

    @Autowired
    private AuthHandshakeInterceptor authHandshakeInterceptor;
    
    @Autowired
    private StompMessageInterceptor stompMessageInterceptor;

    @Override
    public void registerStompEndpoints(StompEndpointRegistry registry) {
        // 原生 App 用：纯 WebSocket（无 SockJS）
        registry.addEndpoint("/ws")
                .setAllowedOriginPatterns("*") // 原生端不需要 SockJS
                .addInterceptors(authHandshakeInterceptor); // 使用注入的实例

        // Web 浏览器用：SockJS 端点（可保留给前端网页）
        registry.addEndpoint("/ws-sockjs")
                .setAllowedOriginPatterns("*")
                .addInterceptors(authHandshakeInterceptor) // 使用注入的实例
                .withSockJS();
    }

    @Override
    public void configureMessageBroker(MessageBrokerRegistry config) {
        config.enableSimpleBroker("/topic", "/queue");
        config.setUserDestinationPrefix("/user");
        config.setApplicationDestinationPrefixes("/app");
```

| 项 | 值 |
|----|-----|
| 端点（原生） | `/ws`（无 SockJS） |
| 端点（浏览器） | `/ws-sockjs`（SockJS） |
| 应用前缀 | `/app` |
| Broker 前缀 | `/topic`、`/queue` |
| 用户前缀 | `/user` |

WebRTC 信令纯透传：

```31:51:src/main/java/com/example/aidevicecontrol/ws/WebRTCSignalingController.java
    @MessageMapping("/webrtc/signal")
    public void onWebRTCSignal(Message<byte[]> rawMessage) {
        String messageStr = new String(rawMessage.getPayload(), StandardCharsets.UTF_8);
        try {
            Map<String, Object> message = objectMapper.readValue(
                    messageStr, new TypeReference<Map<String, Object>>() {});
            String type = (String) message.get("type");
            String fromDevice = (String) message.get("fromDevice");
            String toDevice = (String) message.get("toDevice");
            // ...
            String destination = "/topic/device/" + toDevice + "/webrtc";
            template.convertAndSend(destination, messageStr);
```

主要 topic：`/topic/device/{id}/webrtc`（信令）、`/topic/device/{id}/config`、`/topic/device/{id}/events`、`/topic/device/{id}/cmd`、`/topic/pc/{pcDeviceId}/burst`、`/user/queue/heartbeat` 等。

---

## 七、相关文档与 SRS配置说明.md 要点

相关文档：`SRS配置说明.md`、`SRS安装说明.md`、`STREAM_IP_ALLOCATION.md`、`IOS_LOGIN_API_DOC.md`、`zjc_backend_spec.md`、`TRIAL_FRONTEND_DOC.md`。

`SRS配置说明.md` 要点：
1. SRS 端口：RTMP `1935`、HTTP API `1985`、HTTP Server `8080`、RTC Server `8000`
2. HTTP Hooks 回调到 Java `:9999`：`/api/srs/on_publish`、`on_unpublish`、`on_play`、`on_stop`
3. URL：RTMP `rtmp://...`、WebRTC `webrtc://srs-ip/live/房间号?token=...&username=...`、HTTP-FLV `http://...:8080/live/xxx.flv`
4. 后台 API：`GET/POST /api/admin/srs/config`（人数限制、是否强制推/播 Token）
5. 人数限制：SRS 回调 → Redis `srs:stream:viewers:{stream}` Set → 超限返回 `{"code":3}`
6. 默认每流最多 2 人观看；Token 默认不强制；回调需 IP 白名单

---

## 八、优化建议

> 以下为只读分析后的改进建议，**未实施**，供后续评估。

### P0 — 一致性 / 健壮性

1. **`connect.mode` 增加取值白名单校验**
   现状写值无任何校验，写入 `srss`/`Auto ` 等脏值会让客户端 `!"srs".equalsIgnoreCase(...)` 静默回退到 P2P。
   建议在 `SystemConfigController.updateConfig` / `AdminController.setSystemConfig` 对该 key 做枚举校验（仅允许 `auto`/`srs`），非法值返回 400。

2. **登录响应字段统一封装**
   `connectMode + iceServers + maxP2PViewers + forceRelay` 这套逻辑在 iOS 三个登录接口 + PC 接口里**重复了 4 份**，且 catch 兜底值各处手抄（易漂移）。
   建议抽 `private Map<String,Object> buildP2PConfigBlock()` 单方法，所有登录接口调用，避免后续改一处漏三处。

3. **`getDefaultIceServers()` 与 SQL 种子保持单一真源**
   代码兜底（qq+google STUN）与 `docker/mysql/upgrade_system_config.sql` 种子值重复维护，存在不一致风险。建议以 DB 种子为准，代码兜底注释指明"与 SQL 种子同步"。

### P1 — 可维护性 / 文档

4. **新增 `LoginResponse` DTO（或至少常量化字段名）**
   目前全靠 `response.put("xxx", ...)` 字符串字面量，`streamPushIp` 等命名靠人记忆，客户端易写成 `stream_push_ip`。建议定义字段名常量或轻量 DTO，降低前后端命名漂移。

5. **SRS 端口/地址纳入配置中心说明**
   `1985/8080/8000` 仅存在于 `SRS配置说明.md`，与运行时 `stream_ip_config` 脱节。建议在 `STREAM_IP_ALLOCATION.md` 或本文档中明确"应用只管 1935 推流端口，其余端口由 SRS 自身 conf 控制"，避免运维误以为后端可配。

6. **`forceRelay` / TURN 缺省缺凭据说明**
   `forceRelay=true` 但 `p2p.ice.servers` 里没有可用 TURN（默认只有 STUN）时，P2P 将必然失败。建议在配置文档里强约束："开启 forceRelay 前必须先在 p2p.ice.servers 配置带 credential 的 TURN 节点"，并可在写 `force.relay=true` 时校验是否存在 TURN。

### P2 — 增强（按需）

7. **连接方式可灰度/按用户维度**：当前 `connect.mode` 是全局开关，如需对部分账号灰度 SRS，可扩展为按用户/等级覆盖（参考 `assignedStreamIpId` 的按用户分配模式）。
8. **信令鉴权增强**：`WebRTCSignalingController` 纯透传 `toDevice`，未校验 `fromDevice` 与当前连接身份是否一致，理论上可被伪造来源。可在 `StompMessageInterceptor` 校验发送者身份与 `fromDevice` 一致。

---

## 九、配置存储关系图

```
                 ┌──────────────────────────────┐
 system_config   │ connect.mode      → auto/srs │
   (KV 表)       │ p2p.ice.servers   → JSON     │──┐
                 │ p2p.max.viewers   → 4        │  │
                 │ p2p.force.relay   → false    │  │
                 └──────────────────────────────┘  │ get()
                                                    ▼
 stream_ip_config ──allocateNodeForUser()──► AuthController 登录接口
   (SRS 节点 IP:Port)                              │
                                                   ├─ iOS  → connectMode/iceServers/
                                                   │        maxP2PViewers/forceRelay/
                                                   │        streamPushIp/streamPushPort
                                                   └─ PC   → connectMode/useP2P/
                                                            iceServers/maxP2PViewers
```
