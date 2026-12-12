package com.example.aidevicecontrol.ws;

import com.example.aidevicecontrol.service.DeviceStateService;
import com.example.aidevicecontrol.service.OtgTrialService;
import com.example.aidevicecontrol.service.StreamIpConfigService;
import com.example.aidevicecontrol.service.TrialTimeService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.event.EventListener;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.messaging.simp.SimpMessageHeaderAccessor;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.messaging.SessionDisconnectEvent;

import java.util.HashMap;
import java.util.Map;

@Component
public class WebSocketDisconnectListener {
    private final SimpMessagingTemplate messagingTemplate;
    private final TrialTimeService trialTimeService;
    private final OtgTrialService otgTrialService;
    private final StreamIpConfigService streamIpConfigService;
    private final DeviceStateService deviceStateService;
    private final RedisTemplate<String, String> redisTemplate;

    @Autowired
    public WebSocketDisconnectListener(SimpMessagingTemplate messagingTemplate, 
                                       TrialTimeService trialTimeService,
                                       OtgTrialService otgTrialService,
                                       StreamIpConfigService streamIpConfigService,
                                       DeviceStateService deviceStateService,
                                       RedisTemplate<String, String> redisTemplate) {
        this.messagingTemplate = messagingTemplate;
        this.trialTimeService = trialTimeService;
        this.otgTrialService = otgTrialService;
        this.streamIpConfigService = streamIpConfigService;
        this.deviceStateService = deviceStateService;
        this.redisTemplate = redisTemplate;
    }

    private volatile boolean shuttingDown;

    @Autowired
    @org.springframework.context.annotation.Lazy
    private com.example.aidevicecontrol.service.RemoteControlService remoteControlService;

    /**
     * 后端停机（部署）时所有连接一起断开，客户端几秒内就连到新容器。这时不能再删在线标记、标设备离线、
     * 释放 SRS 节点、给 PC 发 CONFIG_ERROR / 给设备发 STOP——会把刚在新容器上线的状态改掉。只同步试用时间。
     */
    @EventListener
    public void onContextClosed(org.springframework.context.event.ContextClosedEvent event) {
        shuttingDown = true;
    }

    /** 部署排空（/internal/ws/drain）：这个容器马上要停，之后的断开都按停机处理 */
    public void beginDrain() {
        shuttingDown = true;
    }

    /**
     * 停机时 PC 在线标记（12 小时）不删也不能一直挂着：这条连接还是最新的（PC 没连到新容器），就改成 2 分钟后过期，
     * PC 重连握手会重新写 12 小时；已经有更新的连接（新容器握手先到）就不动。
     */
    private void expirePcOnlineIfLatest(Map<String, Object> attrs, String username, String clientType, String pcId) {
        if (attrs == null || pcId == null || pcId.isEmpty() || !("main".equals(clientType) || "subprocess".equals(clientType))) {
            return;
        }
        try {
            Object mine = attrs.get("connToken");
            String latest = redisTemplate.opsForValue().get("pc:online:conn:" + pcId + ":" + clientType);
            if (mine == null || !mine.toString().equals(latest)) {
                return;
            }
            java.time.Duration grace = java.time.Duration.ofMinutes(2);
            if (clientType.equals(redisTemplate.opsForValue().get("pc:online:" + pcId))) {
                redisTemplate.expire("pc:online:" + pcId, grace);
            }
            if ("main".equals(clientType)) {
                redisTemplate.expire("pc:online:main:" + pcId, grace);
                redisTemplate.expire(com.example.aidevicecontrol.service.PcSecurityService.WATCH_PREFIX + username + ":" + pcId, grace);
            } else {
                redisTemplate.expire("subprocess:status:" + pcId, grace);
            }
            if (pcId.equals(redisTemplate.opsForValue().get("pc:login:" + username))) {
                redisTemplate.expire("pc:login:" + username, grace);
            }
            redisTemplate.expire("pc:online:conn:" + pcId + ":" + clientType, grace);
        } catch (Exception e) {
            System.err.println("[停机] PC 在线标记设过期失败: " + e.getMessage());
        }
    }

    /**
     * 这台电脑的这类客户端（main / subprocess）是不是已经有一条比本连接更新的连接。
     * 握手时每条连接各记一个 connToken，最新那条的记在 pc:online:conn:{设备号}:{类型}（AuthHandshakeInterceptor）。
     * 本连接没有 connToken（握手时没带设备号）或 Redis 里没有记录时算「没有更新的」，按原来的办法清标记。
     */
    private boolean hasNewerPcConnection(Map<String, Object> attrs, String clientType, String pcId) {
        try {
            Object mine = attrs != null ? attrs.get("connToken") : null;
            if (mine == null) {
                return false;
            }
            String latest = redisTemplate.opsForValue().get("pc:online:conn:" + pcId + ":" + clientType);
            return latest != null && !latest.equals(mine.toString());
        } catch (Exception e) {
            return false;
        }
    }

    @EventListener
    public void handleSessionDisconnect(SessionDisconnectEvent event) {
        String sessionId = event.getSessionId();
        SimpMessageHeaderAccessor headers = SimpMessageHeaderAccessor.wrap(event.getMessage());
        Map<String, Object> attrs = headers.getSessionAttributes();
        String deviceId = attrs != null ? (String) attrs.get("deviceId") : null;
        String username = attrs != null ? (String) attrs.getOrDefault("username", "unknown") : "unknown";
        String clientType = attrs != null ? (String) attrs.getOrDefault("clientType", "device") : "device";
        String pcDeviceId = attrs != null ? (String) attrs.get("pcDeviceId") : null;

        // PC remote control, standalone host connection: it has no account, so nothing below applies to it.
        // Only its own online mark is cleared, and only if this was its latest connection.
        if (com.example.aidevicecontrol.service.RemoteControlService.CLIENT_HOST.equals(clientType)) {
            if (remoteControlService != null && !shuttingDown) {
                Object token = attrs != null ? attrs.get("connToken") : null;
                remoteControlService.hostDisconnected(pcDeviceId, token != null ? token.toString() : null);
            }
            return;
        }

        if (shuttingDown) {
            expirePcOnlineIfLatest(attrs, username, clientType, pcDeviceId);
            if (!"unknown".equals(username)) {
                try {
                    trialTimeService.syncOnDisconnect(username);
                    if (OtgTrialService.isOtgDeviceId(deviceId)) {
                        otgTrialService.syncOnDisconnect(username);
                    }
                } catch (Exception e) {
                    System.err.println("[停机] 同步试用时间失败: " + e.getMessage());
                }
            }
            return;
        }

        System.out.println("[PC_ONLINE] ========== WS断开 ==========");
        System.out.println("[PC_ONLINE] sessionId=" + sessionId + ", user=" + username
                + ", clientType=" + clientType + ", pcDeviceId=" + pcDeviceId + ", deviceId=" + deviceId);

        if ("main".equals(clientType) || "subprocess".equals(clientType)) {
            try {
                String pcId = pcDeviceId;
                if (pcId == null || pcId.isEmpty()) {
                    pcId = redisTemplate.opsForValue().get("pc:login:" + username);
                    System.out.println("[PC_ONLINE] pcDeviceId为空，通过pc:login:" + username + " 反查得到 pcId=" + pcId);
                }
                if (pcId != null && !pcId.isEmpty() && hasNewerPcConnection(attrs, clientType, pcId)) {
                    // 这台电脑重连时常常是「新连接先握手，旧连接过几秒到一分钟才断」。旧连接断开时不能动在线标记：
                    // 那是新连接刚写的，删了这台电脑明明连着却被当成不在线（远程控制报「对方不在线」，12-11 实测）。
                    System.out.println("[PC_ONLINE] >>> " + pcId + " 已有更新的 " + clientType + " 连接，这条旧连接断开不清在线标记");
                } else if (pcId != null && !pcId.isEmpty()) {
                    String currentOnline = redisTemplate.opsForValue().get("pc:online:" + pcId);
                    Long ttl = redisTemplate.getExpire("pc:online:" + pcId);
                    System.out.println("[PC_ONLINE] 断线方=" + clientType + ", Redis当前pc:online:" + pcId + "=" + currentOnline + ", TTL=" + ttl + "s");

                    if (clientType.equals(currentOnline)) {
                        redisTemplate.delete("pc:online:" + pcId);
                        System.out.println("[PC_ONLINE] >>> 已删除 pc:online:" + pcId + " (断线方=" + clientType + " 与Redis值一致)");
                    } else {
                        System.out.println("[PC_ONLINE] >>> 保留 pc:online:" + pcId + " (断线方=" + clientType + " != Redis值" + currentOnline + ")");
                    }
                    // §56.7 主进程断线 → 清除主进程独立在线标记
                    if ("main".equals(clientType)) {
                        redisTemplate.delete("pc:online:main:" + pcId);
                        // 切换手机设备会重连：旧连接的断开可能晚于新连接握手，只删本连接看的那台
                        String watchKey = com.example.aidevicecontrol.service.PcSecurityService.WATCH_PREFIX + username + ":" + pcId;
                        String watching = redisTemplate.opsForValue().get(watchKey);
                        Object mine = attrs != null ? attrs.get("pcWatchDeviceId") : null;
                        if (watching == null || watching.equals(mine != null ? mine.toString() : "")) {
                            redisTemplate.delete(watchKey);
                        }
                        System.out.println("[PC_ONLINE] >>> 已删除 pc:online:main:" + pcId);
                    }
                    redisTemplate.delete("pc:login:" + username);
                    if ("subprocess".equals(clientType)) {
                        redisTemplate.delete("subprocess:status:" + pcId);
                        System.out.println("[PC_ONLINE] 已清除 subprocess:status:" + pcId);
                    }
                } else {
                    System.out.println("[PC_ONLINE] 找不到 pcId，无法清除在线状态, user=" + username);
                }
            } catch (Exception e) {
                System.err.println("[PC_ONLINE] 清除PC在线状态异常: " + e.getMessage());
                e.printStackTrace();
            }
        } else {
            System.out.println("[PC_ONLINE] 非PC客户端断线(clientType=" + clientType + ")，跳过pc:online处理");
        }
        
        // ⚠️ 断开时同步试用时间到 MySQL
        if (!"unknown".equals(username)) {
            try {
                trialTimeService.syncOnDisconnect(username);
                System.out.println("📊 用户 " + username + " 断开，已同步试用时间到MySQL");
            } catch (Exception e) {
                System.err.println("同步试用时间失败: " + e.getMessage());
            }
            
            // ⭐ §57.9：OTG 专版设备同步 OTG 试用计数（独立于主版 trial:*）
            if (OtgTrialService.isOtgDeviceId(deviceId)) {
                try {
                    otgTrialService.syncOnDisconnect(username);
                    System.out.println("📊 [OTG] 用户 " + username + " 断开，已同步OTG试用时间到MySQL");
                } catch (Exception e) {
                    System.err.println("[OTG] 同步OTG试用时间失败: " + e.getMessage());
                }
            }
            
            // 🔓 释放用户分配的SRS节点
            try {
                streamIpConfigService.releaseNodeForUser(username);
                System.out.println("🔓 用户 " + username + " 断开，已释放SRS节点");
            } catch (Exception e) {
                System.err.println("释放SRS节点失败: " + e.getMessage());
            }
        }
        
        if (deviceId != null && !deviceId.isBlank()) {
            // 🔥 立即设置 Redis 在线状态为离线（不再等 TTL 过期）
            try {
                deviceStateService.setDeviceOffline(deviceId);
                System.out.println("📴 设备 " + deviceId + " WebSocket断开，已立即设置Redis离线状态");
            } catch (Exception e) {
                System.err.println("设置设备离线状态失败: " + e.getMessage());
            }
            
            // 发送停止命令到设备端，触发 Windows 端的 stop()
            Map<String, Object> stopCmd = new HashMap<>();
            stopCmd.put("type", "STOP");
            stopCmd.put("reason", "frontend_disconnect");
            stopCmd.put("username", username);
            stopCmd.put("timestamp", System.currentTimeMillis());
            
            // 发送到 cmd 频道，设备端订阅此频道来接收命令
            messagingTemplate.convertAndSend("/topic/device/" + deviceId + "/cmd", stopCmd);
            System.out.println("📤 前端断线，向设备 " + deviceId + " 发送停止命令");
            
            // 同时保留原有的配置错误通知（用于其他监听者）
            Map<String, Object> notification = new HashMap<>();
            notification.put("type", "CONFIG_ERROR");
            notification.put("deviceId", deviceId);
            notification.put("error", username);
            notification.put("timestamp", System.currentTimeMillis());
            messagingTemplate.convertAndSend("/topic/device/" + deviceId + "/config", notification);
        }
    }
}
