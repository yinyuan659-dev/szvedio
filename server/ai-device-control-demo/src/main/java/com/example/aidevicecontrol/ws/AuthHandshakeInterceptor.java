package com.example.aidevicecontrol.ws;

import com.example.aidevicecontrol.util.JwtUtil;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.http.server.ServerHttpRequest;
import org.springframework.http.server.ServerHttpResponse;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.WebSocketHandler;
import org.springframework.web.socket.server.HandshakeInterceptor;
import org.springframework.web.util.UriComponentsBuilder;

import java.time.Duration;
import java.util.Map;

@Component
public class AuthHandshakeInterceptor implements HandshakeInterceptor {

    @Autowired
    private JwtUtil jwtUtil;

    @Autowired
    private RedisTemplate<String, String> redisTemplate;

    @Autowired
    private com.example.aidevicecontrol.service.SystemConfigService systemConfigService;

    @Autowired
    private com.example.aidevicecontrol.service.TokenRevocationService tokenRevocationService;

    @Autowired
    @org.springframework.context.annotation.Lazy
    private com.example.aidevicecontrol.service.RemoteControlService remoteControlService;

    @Override
    public boolean beforeHandshake(ServerHttpRequest request, ServerHttpResponse response,
                                   WebSocketHandler wsHandler, Map<String, Object> attributes) {
        var uri = request.getURI();
        var params = UriComponentsBuilder.fromUri(uri).build().getQueryParams();
        String deviceId = params.getFirst("deviceId");
        String token = params.getFirst("token");
        String clientType = params.getFirst("clientType"); // main / subprocess / device
        String pcDeviceId = params.getFirst("pcDeviceId"); // PC 设备号（主进程/子进程都必须传）
        String installId = params.getFirst("installId");   // ⭐ §71 安装实例ID（手机端单活互踢用）

        // PC remote control, standalone host: no account and no token. It identifies itself with pcDeviceId + its
        // device key (hostKey). This connection can only subscribe to its own /topic/pc/{pcDeviceId}/rc and send
        // /app/rc/signal as the host; none of the account-based marks below are written for it.
        if (com.example.aidevicecontrol.service.RemoteControlService.CLIENT_HOST.equals(clientType)) {
            try {
                String hostKey = params.getFirst("hostKey");
                if (pcDeviceId == null || pcDeviceId.isBlank() || !remoteControlService.verifyHost(pcDeviceId, hostKey)) {
                    System.out.println("❌ WebSocket握手拒绝: 远程控制被控端密钥对不上 pcDeviceId=" + pcDeviceId);
                    return false;
                }
                attributes.put("username", com.example.aidevicecontrol.service.RemoteControlService.HOST_USER_PREFIX + pcDeviceId.trim());
                attributes.put("clientType", clientType);
                attributes.put("pcDeviceId", pcDeviceId.trim());
                attributes.put("connToken", remoteControlService.hostConnected(pcDeviceId.trim()));
                return true;
            } catch (Exception e) {
                System.out.println("❌ WebSocket握手异常(远程控制被控端): " + e.getMessage());
                return false;
            }
        }

        // 优先从 Header 获取 Authorization
        var auth = request.getHeaders().getFirst("Authorization");
        if (token == null && auth != null && auth.startsWith("Bearer ")) {
            token = auth.substring(7);
        }

        // 验证token
        if (token != null && !token.isEmpty()) {
            try {
                if (jwtUtil.validateToken(token) && !jwtUtil.isTokenExpired(token)) {
                    String username = jwtUtil.getUsernameFromToken(token);
                    String reject = tokenRevocationService.rejectReason(username, jwtUtil.getUserTypeFromToken(token), token);
                    if (reject != null) {
                        System.out.println("❌ WebSocket握手拒绝: user=" + username + "，" + reject);
                        return false;
                    }

                    // ⭐ §71 设备单活第二道闸：手机端（clientType 缺省=device）带 installId 连接时，
                    //   与 Redis 里登录记录的活跃安装比对——不是当前活跃安装的一律拒绝握手。
                    //   克隆机即使拿到相同 deviceId+有效 token，也连不上 WS（连不上=推不了流）。
                    //   旧版客户端不带 installId：放行（灰度兼容）；Redis 无记录：由本次连接认领。
                    boolean isPhone = (clientType == null || clientType.isEmpty() || "device".equals(clientType));
                    if (isPhone && deviceId != null && !deviceId.isBlank()) {
                        if (installId == null || installId.isBlank()) {
                            // ⭐ §71b 强制开关：开启后不带 installId 的老版本拒绝连接（默认关=灰度放行）
                            if (systemConfigService.getBoolean(
                                    com.example.aidevicecontrol.service.SystemConfigService.INSTALL_ID_REQUIRED, false)) {
                                System.out.println("[单活§71b] WS拒绝: deviceId=" + deviceId + " 未带 installId（强制开关已开，需更新App）");
                                return false;
                            }
                        } else {
                            try {
                                String key = "device:active_install:" + deviceId.trim();
                                String active = redisTemplate.opsForValue().get(key);
                                if (active == null || active.isBlank()) {
                                    redisTemplate.opsForValue().set(key, installId.trim());
                                } else if (!active.equals(installId.trim())) {
                                    System.out.println("[单活§71] WS拒绝: deviceId=" + deviceId
                                            + " 连接安装=" + installId + " ≠ 活跃安装=" + active + "（疑似克隆机）");
                                    return false;
                                }
                            } catch (Exception e) {
                                System.err.println("[单活§71] WS握手校验异常(放行): " + e.getMessage());
                            }
                        }
                    }
                    if (installId != null && !installId.isBlank()) {
                        attributes.put("installId", installId.trim());
                    }

                    attributes.put("deviceId", deviceId);
                    attributes.put("token", token);
                    attributes.put("username", username);
                    // 记录客户端类型（main / subprocess / 默认 device）
                    attributes.put("clientType", clientType != null ? clientType : "device");
                    // 记录 pcDeviceId（供断开时清除在线状态）
                    if (pcDeviceId != null && !pcDeviceId.isEmpty()) {
                        attributes.put("pcDeviceId", pcDeviceId);
                    }

                    // ⭐ WebSocket 连接时写入 Redis 在线标记
                    if (pcDeviceId != null && !pcDeviceId.isEmpty()
                            && ("main".equals(clientType) || "subprocess".equals(clientType))) {
                        try {
                            // 停机断开时据此判断「这个连接是不是最新的」（WebSocketDisconnectListener）
                            String connToken = java.util.UUID.randomUUID().toString();
                            attributes.put("connToken", connToken);
                            redisTemplate.opsForValue().set(
                                    "pc:online:conn:" + pcDeviceId + ":" + clientType, connToken, Duration.ofHours(12));
                            String existingOnline = redisTemplate.opsForValue().get("pc:online:" + pcDeviceId);
                            Long ttl = redisTemplate.getExpire("pc:online:" + pcDeviceId);
                            System.out.println("[PC_ONLINE] ========== WS握手 ==========");
                            System.out.println("[PC_ONLINE] 连接方=" + clientType + ", user=" + username + ", pcDeviceId=" + pcDeviceId);
                            System.out.println("[PC_ONLINE] Redis当前 pc:online:" + pcDeviceId + "=" + existingOnline + ", TTL=" + ttl + "s");

                            if ("subprocess".equals(existingOnline) && "main".equals(clientType)) {
                                System.out.println("[PC_ONLINE] >>> subprocess已在线，main握手不覆盖pc:online（子进程优先级最高）");
                            } else {
                                redisTemplate.opsForValue().set(
                                        "pc:online:" + pcDeviceId, clientType,
                                        Duration.ofHours(12));
                                System.out.println("[PC_ONLINE] >>> 写入 pc:online:" + pcDeviceId + "=" + clientType + " (TTL=12h)");
                            }
                            // §56.7 主进程独立在线标记：主/子同时在线各自可见（断开时由 DisconnectListener 删除）
                            if ("main".equals(clientType)) {
                                redisTemplate.opsForValue().set(
                                        "pc:online:main:" + pcDeviceId, "1",
                                        Duration.ofHours(12));
                                System.out.println("[PC_ONLINE] >>> 写入 pc:online:main:" + pcDeviceId + " (TTL=12h)");
                            }
                            redisTemplate.opsForValue().set(
                                    "pc:login:" + username, pcDeviceId,
                                    Duration.ofHours(12));
                            // PC 设备列表：这个账号在这台电脑在线 + 正在看的手机 deviceId（PC 不带 deviceId 参数，取 token 里登录时选的设备；
                            //   断开时 DisconnectListener 按 pcWatchDeviceId 只删本连接的）
                            if ("main".equals(clientType)) {
                                String watchId = deviceId;
                                if (watchId == null || watchId.isBlank()) {
                                    try { watchId = jwtUtil.getDeviceIdFromToken(token); } catch (Exception ignored) { }
                                }
                                watchId = watchId == null ? "" : watchId;
                                attributes.put("pcWatchDeviceId", watchId);
                                redisTemplate.opsForValue().set(
                                        com.example.aidevicecontrol.service.PcSecurityService.WATCH_PREFIX + username + ":" + pcDeviceId,
                                        watchId, Duration.ofHours(12));
                            }
                        } catch (Exception e) {
                            System.err.println("[PC_ONLINE] WS握手写Redis异常: " + e.getMessage());
                        }
                    }

                    System.out.println("[PC_ONLINE] WS握手认证成功: user=" + username + ", deviceId=" + deviceId + ", pcDeviceId=" + pcDeviceId + ", clientType=" + (clientType != null ? clientType : "device"));
                    return true;
                } else {
                    System.out.println("❌ WebSocket握手认证失败: token无效或已过期");
                }
            } catch (Exception e) {
                System.out.println("❌ WebSocket握手认证异常: " + e.getMessage());
            }
        } else {
            System.out.println("❌ WebSocket握手认证失败: 缺少token");
        }

        return false; // 认证失败，拒绝连接
    }

    @Override
    public void afterHandshake(ServerHttpRequest req, ServerHttpResponse res,
                               WebSocketHandler h, Exception ex) {
        // 握手完成后的处理
    }
}