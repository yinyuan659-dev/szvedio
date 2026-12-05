package com.example.aidevicecontrol.config;

import com.example.aidevicecontrol.service.DeviceStateService;
import com.example.aidevicecontrol.service.OtgTrialService;
import com.example.aidevicecontrol.service.TrialTimeService;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.context.annotation.Lazy;
import org.springframework.messaging.Message;
import org.springframework.messaging.MessageChannel;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.messaging.simp.stomp.StompCommand;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.messaging.support.ChannelInterceptor;
import org.springframework.messaging.support.MessageHeaderAccessor;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.security.Principal;
import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * STOMP 消息拦截器
 * 拦截发往 /topic/device/{deviceId}/config 的消息
 * 在广播前先处理保存到 Redis
 * 
 * 同时处理试用时间统计
 */
@Component
public class StompMessageInterceptor implements ChannelInterceptor {

    private final DeviceStateService deviceStateService;
    private final TrialTimeService trialTimeService;
    private final OtgTrialService otgTrialService;
    private final SimpMessagingTemplate messagingTemplate;
    private final com.example.aidevicecontrol.service.SrtPointsService srtPointsService;
    private final com.example.aidevicecontrol.service.SrtQpGuard srtQpGuard;
    private final com.example.aidevicecontrol.service.StreamViewerLimitService streamViewerLimitService;
    private final com.example.aidevicecontrol.service.SrtDirectService srtDirectService;

    @org.springframework.beans.factory.annotation.Autowired
    @Lazy
    private com.example.aidevicecontrol.service.PcKbpsDisplayService pcKbpsDisplayService;

    @org.springframework.beans.factory.annotation.Autowired
    @Lazy
    private com.example.aidevicecontrol.service.AclAuditService aclAuditService;

    @org.springframework.beans.factory.annotation.Autowired
    @Lazy
    private com.example.aidevicecontrol.service.WsAccessService wsAccessService;

    @org.springframework.beans.factory.annotation.Autowired
    @Lazy
    private com.example.aidevicecontrol.util.JwtUtil jwtUtil;

    @org.springframework.beans.factory.annotation.Autowired
    @Lazy
    private com.example.aidevicecontrol.service.SystemConfigService systemConfigService;

    /** 手机连续多久收不到 PC 在线消息才自己降到最低档（system_config srt_no_pc_low_after_sec，缺省 300 秒，原来写死 20 秒） */
    private volatile int noPcLowAfterSec = 300;
    private volatile long noPcLowLoadedAt;

    private int noPcLowAfterSec() {
        long now = System.currentTimeMillis();
        if (now - noPcLowLoadedAt > 30_000) {
            noPcLowAfterSec = Math.max(10, Math.min(3600, systemConfigService.getInt("srt_no_pc_low_after_sec", 300)));
            noPcLowLoadedAt = now;
        }
        return noPcLowAfterSec;
    }

    private static final Pattern DEVICE_DEST = Pattern.compile("^/topic/device/([^/]+)(?:/(.*))?$");
    private static final Pattern PC_DEST = Pattern.compile("^/topic/pc/([^/]+)(?:/.*)?$");
    private final com.example.aidevicecontrol.service.SrtNodeService srtNodeService;
    private final ObjectMapper objectMapper = new ObjectMapper();

    // ⭐ §53.23（2026-07-30 根因）：CONFIG_STATE 的处理（JSON 解析 + Redis 写 + 试用统计
    //   再查/写 Redis + 反向广播 TryDisconnect）原先**内联跑在 clientInboundChannel 线程池**上。
    //   全网设备每秒 1 条心跳 × 每条多次阻塞 IO → 入站线程池被心跳占满，而 **STOMP CONNECT
    //   帧走同一个通道**——新客户端连上 WS 后 CONNECTED 回复排队几十秒~几分钟，PC 端表现为
    //   「登录后设备一直离线、要等很久才恢复」。
    //   修法：重活全部卸载到独立线程池，入站线程只取出 payload 字符串即返回（微秒级）。
    //   队列有界 + 丢最旧：心跳是幂等状态覆盖，积压时丢旧保新完全无害；CONNECT/SUBSCRIBE
    //   等控制帧不进这个池，永远不排队。
    private final java.util.concurrent.ExecutorService stateExecutor =
            new java.util.concurrent.ThreadPoolExecutor(
                    4, 8, 60, java.util.concurrent.TimeUnit.SECONDS,
                    new java.util.concurrent.ArrayBlockingQueue<>(2000),
                    r -> {
                        Thread t = new Thread(r, "stomp-state-worker");
                        t.setDaemon(true);
                        return t;
                    },
                    new java.util.concurrent.ThreadPoolExecutor.DiscardOldestPolicy());

    // 匹配 /topic/device/{deviceId}/config 的正则
    private static final Pattern DEVICE_CONFIG_PATTERN = 
            Pattern.compile("^/topic/device/([^/]+)/config$");

    private final org.springframework.data.redis.core.RedisTemplate<String, String> redisTemplate;

    // §56.13b 观看者登记 Hash 前缀：device:viewers:{deviceId}  field=PC设备号 value=毫秒时间戳
    public static final String DEVICE_VIEWERS_PREFIX = "device:viewers:";

    public StompMessageInterceptor(DeviceStateService deviceStateService,
                                   TrialTimeService trialTimeService,
                                   OtgTrialService otgTrialService,
                                   @Lazy SimpMessagingTemplate messagingTemplate,
                                   com.example.aidevicecontrol.service.SrtPointsService srtPointsService,
                                   org.springframework.data.redis.core.RedisTemplate<String, String> redisTemplate,
                                   @Lazy com.example.aidevicecontrol.service.SrtQpGuard srtQpGuard,
                                   @Lazy com.example.aidevicecontrol.service.StreamViewerLimitService streamViewerLimitService,
                                   @Lazy com.example.aidevicecontrol.service.SrtDirectService srtDirectService,
                                   @Lazy com.example.aidevicecontrol.service.SrtNodeService srtNodeService) {
        this.deviceStateService = deviceStateService;
        this.trialTimeService = trialTimeService;
        this.otgTrialService = otgTrialService;
        this.messagingTemplate = messagingTemplate;
        this.srtPointsService = srtPointsService;
        this.redisTemplate = redisTemplate;
        this.srtQpGuard = srtQpGuard;
        this.streamViewerLimitService = streamViewerLimitService;
        this.srtDirectService = srtDirectService;
        this.srtNodeService = srtNodeService;
    }

    @Override
    public Message<?> preSend(Message<?> message, MessageChannel channel) {
        StompHeaderAccessor accessor = MessageHeaderAccessor.getAccessor(message, StompHeaderAccessor.class);
        Message<?> out = message;
        
        if (accessor != null) {
            // 处理 CONNECT 命令，设置用户 Principal（用于 convertAndSendToUser）
            if (StompCommand.CONNECT.equals(accessor.getCommand())) {
                Map<String, Object> sessionAttributes = accessor.getSessionAttributes();
                if (sessionAttributes != null) {
                    String username = (String) sessionAttributes.get("username");
                    if (username != null && !username.isEmpty()) {
                        // 设置 Principal，使 convertAndSendToUser 能正确路由
                        accessor.setUser(new StompPrincipal(username));
                        System.out.println("✅ STOMP CONNECT 设置 Principal: " + username);
                    }
                }
            }
            if (StompCommand.SUBSCRIBE.equals(accessor.getCommand()) && !allowSubscribe(accessor)) {
                return null;
            }
            if (StompCommand.SEND.equals(accessor.getCommand()) && !allowSend(accessor)) {
                return null;
            }
        }
        
        if (accessor != null && StompCommand.SEND.equals(accessor.getCommand())) {
            String destination = accessor.getDestination();
            
            if (destination != null) {
                Matcher matcher = DEVICE_CONFIG_PATTERN.matcher(destination);
                
                if (matcher.matches()) {
                    String deviceId = matcher.group(1);
                    
                    try {
                        // 获取消息内容（入站线程只做到这一步——取字符串，微秒级）
                        Object payload = message.getPayload();
                        String jsonStr;
                        
                        if (payload instanceof byte[]) {
                            jsonStr = new String((byte[]) payload, StandardCharsets.UTF_8);
                        } else if (payload instanceof String) {
                            jsonStr = (String) payload;
                        } else {
                            jsonStr = objectMapper.writeValueAsString(payload);
                        }
                        
                        // ⭐ §53.23：会话属性要在入站线程先取值（accessor 不能带进异步线程）
                        String sessionUsername = null;
                        String sessionPcDeviceId = null;
                        if (accessor.getSessionAttributes() != null) {
                            sessionUsername = (String) accessor.getSessionAttributes().get("username");
                            Object pcId = accessor.getSessionAttributes().get("pcDeviceId");
                            if (pcId != null) sessionPcDeviceId = pcId.toString();
                        }

                        // PC 上线 / 关闭 / 切换发的 srt_reset：还有别的电脑在看这台手机时不转发，
                        //   否则一台电脑进出就把其它电脑正在用的快门 / 变焦 / QP / 延迟打回默认
                        if (jsonStr.contains("srt_reset") && sessionPcDeviceId != null && !sessionPcDeviceId.isEmpty()
                                && isSrtReset(jsonStr)) {
                            java.util.List<String> others = otherActiveViewers(deviceId, sessionPcDeviceId);
                            if (!others.isEmpty()) {
                                System.out.println("🚫 [srt_reset] 拦截 deviceId=" + deviceId + " from=" + sessionUsername
                                        + "/" + sessionPcDeviceId + "，还有 " + others.size() + " 台电脑在看 " + others);
                                return null;
                            }
                        }

                        // SRT直推 QP 限幅：PC 发的 srt_params 先夹进总后台设的范围再转给手机（防误设拉爆节点带宽）
                        if (jsonStr.contains("srt_params")) {
                            java.util.List<String> changes = new java.util.ArrayList<>();
                            String fixed = srtQpGuard.clampPcConfigUpdate(jsonStr, changes);
                            if (fixed != null) {
                                System.out.println("🛡️ [QP限幅] deviceId=" + deviceId + " user=" + sessionUsername + " → " + changes);
                                out = org.springframework.messaging.support.MessageBuilder.createMessage(
                                        fixed.getBytes(StandardCharsets.UTF_8), message.getHeaders());
                                jsonStr = fixed;
                            }
                        }
                        
                        // ⭐ §53.23：解析 + Redis + 试用统计 + 反向广播全部异步，
                        //   不再占用 clientInboundChannel（CONNECT 帧与心跳彻底解耦）
                        final String fJsonStr = jsonStr;
                        final String fSessionUsername = sessionUsername;
                        final String fSessionPcDeviceId = sessionPcDeviceId;
                        stateExecutor.execute(() -> processConfigMessage(deviceId, fJsonStr, fSessionUsername, fSessionPcDeviceId));
                    } catch (Exception e) {
                        System.err.println("[ERROR] 拦截器提取消息异常: " + e.getMessage());
                    }
                }
            }
        }
        
        // 继续传递消息（srt_params 被 QP 限幅时是改过的那条）
        return out;
    }

    // ==================== 频道越权检查（2026-11-04 接口漏洞第二批） ====================
    // 握手只验 token，原来任何账号都能订阅 / 发送任意 /topic。
    // 固定拦截：通配符订阅、订阅别的电脑的 /topic/pc/{x}、客户端发只该服务端发的 /topic/pc|burst|shaper|room、/user、/queue。
    // 先记录（acl_mode_*，iOS 源码不在手上）：手机频道 /topic/device/{id}/** 的订阅和发送要是本机或绑定的手机。

    private boolean allowSubscribe(StompHeaderAccessor a) {
        String dest = a.getDestination();
        if (dest == null) {
            return true;
        }
        Map<String, Object> s = a.getSessionAttributes();
        if (dest.contains("*") || dest.contains("?") || dest.contains("{") || dest.matches("^/queue/.*-user.*")) {
            aclAuditService.blocked("ws_sub_pc", "通配 / 别人的队列 订阅 " + dest + " " + who(s));
            return false;
        }
        Matcher pc = PC_DEST.matcher(dest);
        if (pc.matches()) {
            String id = pc.group(1);
            if (id.equalsIgnoreCase(attr(s, "username")) || id.equalsIgnoreCase(attr(s, "pcDeviceId"))) {
                return true;
            }
            aclAuditService.blocked("ws_sub_pc", "订阅 " + dest + " " + who(s));
            return false;
        }
        Matcher dm = DEVICE_DEST.matcher(dest);
        if (dm.matches() && !canTouchDevice(s, dm.group(1), dm.group(2))) {
            return !aclAuditService.violation("ws_sub_device", "订阅 " + dest + " " + who(s));
        }
        return true;
    }

    private boolean allowSend(StompHeaderAccessor a) {
        String dest = a.getDestination();
        if (dest == null || dest.startsWith("/app/")) {
            return true;
        }
        Map<String, Object> s = a.getSessionAttributes();
        if (dest.startsWith("/topic/pc/") || dest.startsWith("/topic/burst/") || dest.startsWith("/topic/shaper/")
                || dest.startsWith("/topic/room/") || dest.startsWith("/user/") || dest.startsWith("/queue/")) {
            aclAuditService.blocked("ws_send_server_topic", "发 " + dest + " " + who(s));
            return false;
        }
        Matcher dm = DEVICE_DEST.matcher(dest);
        if (dm.matches() && "config".equals(dm.group(2))) {
            return canTouchDevice(s, dm.group(1), "config")
                    || !aclAuditService.violation("ws_send_device", "发 " + dest + " " + who(s));
        }
        return !aclAuditService.violation("ws_send_server_only", "发 " + dest + " " + who(s));
    }

    /** 本机（JWT 里的设备 / 本账号 device_id）、本账号绑定的手机，或 PC 订阅自己用户名的 webrtc 频道 */
    private boolean canTouchDevice(Map<String, Object> s, String id, String suffix) {
        String user = attr(s, "username");
        if (user == null || id == null) {
            return false;
        }
        if ("webrtc".equals(suffix) && id.equalsIgnoreCase(user)) {
            return true;
        }
        if (id.equalsIgnoreCase(attr(s, "pcWatchDeviceId")) || wsAccessService.canAccessDevice(user, id)) {
            return true;
        }
        try {
            String token = attr(s, "token");
            return token != null && id.equalsIgnoreCase(jwtUtil.getDeviceIdFromToken(token));
        } catch (Exception e) {
            return false;
        }
    }

    private static String attr(Map<String, Object> s, String k) {
        Object v = s == null ? null : s.get(k);
        return v == null ? null : v.toString();
    }

    private static String who(Map<String, Object> s) {
        return "账号=" + attr(s, "username") + " 类型=" + attr(s, "clientType")
                + " deviceId=" + attr(s, "deviceId") + " pc=" + attr(s, "pcDeviceId");
    }

    private boolean isSrtReset(String jsonStr) {
        try {
            Map<String, Object> m = objectMapper.readValue(jsonStr, new TypeReference<Map<String, Object>>() {});
            Object cfg = m.get("config");
            return "CONFIG_UPDATE".equalsIgnoreCase(String.valueOf(m.get("type")))
                    && cfg instanceof Map && "srt_reset".equals(String.valueOf(((Map<?, ?>) cfg).get("ptype")));
        } catch (Exception e) {
            return false;
        }
    }

    /** 5 秒内发过 VIEWER_HEARTBEAT 的其它电脑（口径同 /api/auth/device/viewer-count） */
    private java.util.List<String> otherActiveViewers(String deviceId, String excludePc) {
        java.util.List<String> viewers = new java.util.ArrayList<>();
        try {
            Map<Object, Object> all = redisTemplate.opsForHash().entries(DEVICE_VIEWERS_PREFIX + deviceId);
            long now = System.currentTimeMillis();
            for (Map.Entry<Object, Object> e : all.entrySet()) {
                String pc = String.valueOf(e.getKey());
                if (pc.equals(excludePc)) continue;
                long ts = 0;
                try { ts = Long.parseLong(String.valueOf(e.getValue())); } catch (NumberFormatException ignored) {}
                if (now - ts <= 5000) viewers.add(pc);
            }
        } catch (Exception e) {
            System.err.println("[srt_reset] 查观看者失败: " + e.getMessage());
        }
        return viewers;
    }
    
    /**
     * ⭐ §53.23：CONFIG_STATE 的完整处理（异步线程执行，与入站通道解耦）。
     * 逻辑与原内联版本完全一致，只是搬了执行位置。
     */
    private void processConfigMessage(String deviceId, String jsonStr, String sessionUsername, String sessionPcDeviceId) {
                    try {
                        // 解析 JSON
                        Map<String, Object> messageData = objectMapper.readValue(
                                jsonStr, new TypeReference<Map<String, Object>>() {});
                        
                        String type = (String) messageData.get("type");
                        
                        // ⭐ §56.13b（2026-08-06）VIEWER_HEARTBEAT：登记"谁在观看这台设备"。
                        //   PC 观看时每秒发一条（带 fromDevice=PC设备号），写入 Redis Hash
                        //   device:viewers:{deviceId}（field=PC设备号, value=毫秒时间戳, key TTL 30s）。
                        //   供「第二台 PC 加入观看前先问后端观看数，为 0 才下发参数」权威判定
                        //  （替代 PC 端被动监听 PC_PRESENCE 的时序竞态方案）。
                        if ("VIEWER_HEARTBEAT".equalsIgnoreCase(type)) {
                            String fromDevice = (String) messageData.get("fromDevice");
                            // 以连接的 pcDeviceId 为准（原来随便填 fromDevice 就能占观看名额 / 挡住别的电脑的 srt_reset）
                            if (sessionPcDeviceId != null && !sessionPcDeviceId.isEmpty()) {
                                fromDevice = sessionPcDeviceId;
                            } else if (aclAuditService.violation("ws_send_device",
                                    "VIEWER_HEARTBEAT 连接没带 pcDeviceId deviceId=" + deviceId + " 账号=" + sessionUsername + " fromDevice=" + fromDevice)) {
                                return;
                            }
                            if (fromDevice != null && !fromDevice.isEmpty()) {
                                String key = DEVICE_VIEWERS_PREFIX + deviceId;
                                redisTemplate.opsForHash().put(key, fromDevice,
                                        String.valueOf(System.currentTimeMillis()));
                                redisTemplate.expire(key, java.time.Duration.ofSeconds(30));
                            }
                            return;
                        }

                        // PC 下发清晰度（码流 %）：记下来，SRT直推按「档位每小时 × 清晰度」扣流量
                        if ("CONFIG_UPDATE".equalsIgnoreCase(type)) {
                            Object cfg = messageData.get("config");
                            if (cfg instanceof Map && "bitrate".equals(String.valueOf(((Map<?, ?>) cfg).get("ptype")))) {
                                Object b = ((Map<?, ?>) cfg).get("bitrate");
                                if (b instanceof Number) srtPointsService.rememberClarity(deviceId, ((Number) b).intValue());
                            }
                            return;
                        }

                        // OTG 能力快照里带当前采集尺寸：记下来，拉流鉴权按分辨率限观看人数要用
                        if ("OTG_CAPS".equalsIgnoreCase(type)) {
                            Object caps = messageData.get("caps");
                            if (caps instanceof Map) {
                                Object w = ((Map<?, ?>) caps).get("width"), h = ((Map<?, ?>) caps).get("height");
                                if (w instanceof Number && h instanceof Number) {
                                    streamViewerLimitService.rememberOtgSize(deviceId, ((Number) w).intValue(), ((Number) h).intValue());
                                }
                            }
                            return;
                        }
                        
                        // 处理 CONFIG_STATE 消息
                        if ("CONFIG_STATE".equalsIgnoreCase(type)) {
                            @SuppressWarnings("unchecked")
                            Map<String, Object> state = (Map<String, Object>) messageData.get("state");
                            String username = (String) messageData.get("username");
                            
                            // 如果消息中没有 username，尝试从 session 获取
                            if (username == null) {
                                username = sessionUsername;
                            } else if (sessionUsername != null && !username.equalsIgnoreCase(sessionUsername)
                                    && aclAuditService.violation("ws_state_user",
                                            "CONFIG_STATE deviceId=" + deviceId + " 连接账号=" + sessionUsername + " 消息 username=" + username)) {
                                username = sessionUsername;
                            }
                            
                            if (username == null) {
                                username = "unknown";
                            }
                            
                            if (state != null) {
                                // 保存到 Redis
                                deviceStateService.updateDeviceState(deviceId, username, state);
                                
                                // ==================== 试用时间统计 ====================
                                // 解析 publishStatus
                                Object publishStatusObj = state.get("publishStatus");
                                int publishStatus = 0;
                                if (publishStatusObj instanceof Number) {
                                    publishStatus = ((Number) publishStatusObj).intValue();
                                } else if (publishStatusObj instanceof String) {
                                    try {
                                        publishStatus = Integer.parseInt((String) publishStatusObj);
                                    } catch (NumberFormatException e) {
                                        publishStatus = 0;
                                    }
                                }
                                
                                // 只有 publishStatus == 1（推流中）才统计试用时间
                                // ⭐ §57.9：OTG 专版设备（设备号 android 前缀 + otg 后缀，§57.6）
                                //   走 OtgTrialService 的独立配置/独立计数（豁免=OTG开通有效或日试用有效期内，
                                //   普通年码不豁免）；主版设备照旧走 TrialTimeService，互不影响。
                                //   两个服务的返回结构完全同形，下面 TryDisconnect 组装零改动。
                                Map<String, Object> trialInfo = null;
                                boolean isPublishing = (publishStatus == 1);
                                boolean isOtgDevice = OtgTrialService.isOtgDeviceId(deviceId);
                                
                                if (!"unknown".equals(username)) {
                                    if (isOtgDevice) {
                                        if (isPublishing) {
                                            trialInfo = otgTrialService.tickOtgTrialTime(username);
                                        } else {
                                            trialInfo = otgTrialService.getOtgTrialInfo(username);
                                        }
                                    } else if (isPublishing) {
                                        trialInfo = trialTimeService.tickTrialTime(username);
                                    } else {
                                        trialInfo = trialTimeService.getTrialInfo(username);
                                    }
                                }
                                
                                // 构建 TryDisconnect 通知消息
                                Map<String, Object> notification = new HashMap<>();
                                notification.put("type", "TryDisconnect");
                                notification.put("deviceId", deviceId);
                                notification.put("username", username);
                                notification.put("state", state);
                                notification.put("timestamp", LocalDateTime.now().toString());

                                // 按分辨率限观看人数：推流中记「流名 → 设备号」（拉流鉴权反查分辨率），
                                //   并把各分辨率档的生效人数带给 PC（档位下的提示 / 切高档前检查）
                                try {
                                    Object sk = state.get("streamKey");
                                    if (isPublishing && sk != null) streamViewerLimitService.rememberStream(sk.toString(), deviceId);
                                    notification.put("streamViewerLimits", streamViewerLimitService.effectiveForClient());
                                    // 第 5 级（超超高帧 = 1920×1440 档）名字，总后台可改；手机档位显示 / 「我的」等级用
                                    notification.put("level5Name", com.example.aidevicecontrol.util.LevelNames.level5());
                                    // SRT 按分辨率默认延迟 {r720..r4k}（0 已换成全局），PC 直连拉流按当前分辨率取
                                    notification.put("srtLatencyDefaults", srtDirectService.latencyDefaultsForClient());
                                    // PC 码流显示倍数 {srs:{r720..r4k}, srt:{...}}（总后台 SRT管理 → 参数设置）
                                    notification.put("kbpsDisplayMultiplier", pcKbpsDisplayService.current());
                                    notification.put("noPcLowAfterSec", noPcLowAfterSec());
                                    // 手机推流所在节点设的 PC WebRTC 拉流缓冲（0=没设，PC 用自己的）
                                    Object playHost = state.get("srtPlayHost");
                                    if (playHost != null && !playHost.toString().isBlank()) {
                                        notification.put("srtPullJitterMs", srtNodeService.pcJitterMsForHost(playHost.toString()));
                                    }
                                } catch (Exception ve) {
                                    System.err.println("[观看人数] 记录失败: " + ve.getMessage());
                                }
                                
                                // 添加试用/激活状态信息
                                if (trialInfo != null) {
                                    boolean shouldDisconnect = Boolean.TRUE.equals(trialInfo.get("shouldDisconnect"));
                                    notification.put("shouldDisconnect", shouldDisconnect);
                                    notification.put("trialRequired", trialInfo.get("trialRequired"));
                                    notification.put("activated", trialInfo.getOrDefault("activated", false));
                                    notification.put("activationLevel", trialInfo.get("activationLevel"));
                                    notification.put("activationLevelName", trialInfo.get("activationLevelName"));
                                    notification.put("qualityAccess", trialInfo.get("qualityAccess"));
                                    
                                    // 日试用相关（已激活用户）
                                    notification.put("isDailyTrial", trialInfo.getOrDefault("isDailyTrial", false));
                                    notification.put("activationExpireAt", trialInfo.get("activationExpireAt"));
                                    notification.put("activationRemainingSeconds", trialInfo.get("activationRemainingSeconds"));
                                    
                                    notification.put("trialEnded", trialInfo.getOrDefault("trialEnded", false));
                                    notification.put("currentStage", trialInfo.get("currentStage"));
                                    notification.put("totalStages", trialInfo.get("totalStages"));
                                    notification.put("stageSeconds", trialInfo.get("stageSeconds"));
                                    notification.put("remainingSeconds", trialInfo.get("remainingSeconds"));
                                    notification.put("usedSeconds", trialInfo.get("usedSeconds"));
                                    notification.put("stageJustEnded", trialInfo.get("stageJustEnded"));
                                    notification.put("message", trialInfo.get("message"));
                                    
                                    if (shouldDisconnect) {
                                        System.out.println("[TRIAL] 拦截器: 用户 " + username + " 试用到期需断开: " + trialInfo.get("message"));
                                    }
                                } else {
                                    notification.put("trialRequired", false);
                                    notification.put("shouldDisconnect", false);
                                }

                                // ⭐ SRT直推流量（原积分）：按档位分钟扣流量 + 把 srtFull / 剩余流量 / 各档位消耗注入下发。
                                //   与试用统计并列、互不影响；只对 SRT直推（心跳带 profile）的收费档位扣。
                                //   PC 也订阅这个频道，直接读 TryDisconnect 里的流量字段（老版本手机再透传 srtFull/srtPoints）。
                                try {
                                    Map<String, Object> srtInfo = srtPointsService.tickSrtBilling(
                                            username, deviceId, state, isPublishing);
                                    notification.putAll(srtInfo);
                                    // 流量用完：强制断流（与试用断开复用同一 shouldDisconnect 通道）
                                    if (Boolean.TRUE.equals(srtInfo.get("srtDisconnect"))) {
                                        Object why = srtInfo.getOrDefault("srtDowngradeReason", "剩余流量已用完");
                                        notification.put("shouldDisconnect", true);
                                        notification.put("message", why + "，当前档位推流已停止（请切到 1920×1080 及以下的档位"
                                                + ("剩余流量已用完".equals(why) ? "或联系代理充值" : "") + "）");
                                        System.out.println("[SRT流量] 用户 " + username + " " + why + "，强制断流 device=" + deviceId);
                                    }
                                } catch (Exception se) {
                                    System.err.println("[SRT流量] tick 异常: " + se.getMessage());
                                }

                                // 发送 TryDisconnect 通知到 config 频道（用 type 区分消息类型）
                                messagingTemplate.convertAndSend("/topic/device/" + deviceId + "/config", notification);
                            }
                        }
                    } catch (Exception e) {
                        System.err.println("[ERROR] 拦截器处理消息异常: " + e.getMessage());
                    }
    }
    
    /**
     * 简单的 Principal 实现，用于标识 WebSocket 用户
     */
    private static class StompPrincipal implements Principal {
        private final String name;
        
        public StompPrincipal(String name) {
            this.name = name;
        }
        
        @Override
        public String getName() {
            return name;
        }
    }
}
