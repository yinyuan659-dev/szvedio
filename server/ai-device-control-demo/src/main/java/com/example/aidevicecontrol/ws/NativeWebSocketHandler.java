package com.example.aidevicecontrol.ws;

import com.example.aidevicecontrol.service.DeviceStateService;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger; import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.*;
import org.springframework.web.socket.handler.TextWebSocketHandler;
import org.springframework.web.util.UriComponentsBuilder;

import java.io.IOException;
import java.net.URI;
import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

@Component
public class NativeWebSocketHandler extends TextWebSocketHandler {
    private final SimpMessagingTemplate messagingTemplate;
    private final DeviceStateService deviceStateService;
    private static final Logger logger = LoggerFactory.getLogger(NativeWebSocketHandler.class);
    private final ObjectMapper objectMapper = new ObjectMapper();

    @Autowired
    public NativeWebSocketHandler(SimpMessagingTemplate messagingTemplate, DeviceStateService deviceStateService) {
        this.messagingTemplate = messagingTemplate;
        this.deviceStateService = deviceStateService;
    }

    // 设备会话表
    private final Map<String, WebSocketSession> deviceSessions = new ConcurrentHashMap<>();

    @Override
    public void afterConnectionEstablished(WebSocketSession session) throws Exception {
        String deviceId = extractDeviceId(session);
        if (deviceId != null && !deviceId.isBlank()) {
            deviceSessions.put(deviceId, session);
            logger.info("✅ 设备 {} 连接成功，会话ID: {}", deviceId, session.getId());
        } else {
            logger.warn("❌ 无法获取 deviceId，关闭连接: {}", session.getId());
            session.close(CloseStatus.BAD_DATA);
        }
    }

    // 只处理文本消息
    @Override
    protected void handleTextMessage(WebSocketSession session, TextMessage message) throws Exception {
        String deviceId = extractDeviceId(session);
        String payload = message.getPayload();
        System.out.println("📨📨📨 收到设备消息 📨📨📨");
        System.out.println("📨 设备ID: " + deviceId);
        System.out.println("📨 消息内容: " + payload);

        try {
            JsonNode json = objectMapper.readTree(payload);
            String typeRaw = json.hasNonNull("type") ? json.get("type").asText() : "";
            String type = typeRaw.toLowerCase(); // ✅ 统一为小写
            System.out.println("📨 消息类型(原始): " + typeRaw + ", 消息类型(小写): " + type);

            switch (type) {
                case "heartbeat":        // iOS 若发 "HEARTBEAT"，这里也能匹配
                    System.out.println("💓 处理心跳消息");
                    handleHeartbeat(session, deviceId, json);
                    break;
                case "config_state":     // 设备状态推送
                    System.out.println("📊 处理 CONFIG_STATE 消息");
                    handleConfigState(session, deviceId, json);
                    break;
                case "paramsync":
                    System.out.println("🔧 处理参数同步消息");
                    handleParamSync(session, deviceId, json);
                    break;
                case "roomstatus":
                    System.out.println("🏠 处理房间状态消息");
                    handleRoomStatus(session, deviceId, json);
                    break;
                default:
                    System.out.println("⚠️ 未知消息类型: " + type + "（原始: " + typeRaw + "）来自设备: " + deviceId);
            }
        } catch (Exception e) {
            System.out.println("❌ 解析/处理消息失败，设备: " + deviceId + ", 消息: " + payload);
            e.printStackTrace();
        }
    }

    // 如果客户端发 ping，这里会收到 PONG（由容器自动处理 ping）
    @Override
    protected void handlePongMessage(WebSocketSession session, PongMessage message) throws Exception {
        String deviceId = extractDeviceId(session);
        logger.debug("💓 收到 PONG，设备: {}", deviceId);
    }

    private void handleHeartbeat(WebSocketSession session, String deviceId, JsonNode message) throws IOException {
        Map<String, Object> resp = Map.of(
                "type", "HEARTBEAT_ACK",
                "ts", System.currentTimeMillis(),
                "deviceId", deviceId,
                "status", "ok"
        );
        session.sendMessage(new TextMessage(objectMapper.writeValueAsString(resp)));
        logger.debug("↩️ 发送 HEARTBEAT_ACK 给设备: {}", deviceId);
    }

    /**
     * 处理设备状态推送（每1秒）
     * 消息类型: CONFIG_STATE
     * 将状态保存到 Redis，并转发到前端
     */
    private void handleConfigState(WebSocketSession session, String deviceId, JsonNode message) {
        try {
            System.out.println("📊 开始处理 CONFIG_STATE，设备: " + deviceId);
            
            // 获取用户名
            String username = (String) session.getAttributes().getOrDefault("username", "unknown");
            System.out.println("📊 用户名: " + username);
            
            // 获取 state 节点
            JsonNode stateNode = message.get("state");
            if (stateNode == null) {
                System.out.println("⚠️ CONFIG_STATE 消息缺少 state 字段，设备: " + deviceId + "，消息内容: " + message.toString());
                return;
            }
            
            // 转换为 Map
            Map<String, Object> state = objectMapper.convertValue(stateNode, Map.class);
            System.out.println("📊 状态数据: publishStatus=" + state.get("publishStatus"));
            
            // 保存到 Redis
            deviceStateService.updateDeviceState(deviceId, username, state);
            System.out.println("📊 已保存到 Redis，设备: " + deviceId);
            
            // 构建转发消息
            Map<String, Object> notification = new HashMap<>();
            notification.put("type", "CONFIG_STATE");
            notification.put("deviceId", deviceId);
            notification.put("username", username);
            notification.put("state", state);
            notification.put("timestamp", LocalDateTime.now().toString());
            
            // 转发到前端订阅的频道
            messagingTemplate.convertAndSend("/topic/device/" + deviceId + "/config", notification);
            
            System.out.println("📊 设备状态已更新并转发: deviceId=" + deviceId + ", publishStatus=" + state.get("publishStatus"));
                    
        } catch (Exception e) {
            System.out.println("❌ 处理 CONFIG_STATE 消息失败，设备: " + deviceId);
            e.printStackTrace();
        }
    }

    private void handleParamSync(WebSocketSession session, String deviceId, JsonNode message) {
        logger.info("🔧 处理参数同步，设备: {}", deviceId);
        // TODO: 参数落库/回推

    }

    private void handleRoomStatus(WebSocketSession session, String deviceId, JsonNode message) {
        logger.info("🏠 处理房间状态，设备: {}", deviceId);
        // TODO
    }

    @Override
    public void handleTransportError(WebSocketSession session, Throwable exception) throws Exception {
        String deviceId = extractDeviceId(session);
        logger.error("🚨 传输错误，设备: {}, 会话: {}", deviceId, session.getId(), exception);
    }

    @Override
    public void afterConnectionClosed(WebSocketSession session, CloseStatus status) throws Exception {
        String deviceId = extractDeviceId(session);
        if (deviceId != null) {
            deviceSessions.remove(deviceId);
            logger.info("🔌 设备 {} 断开，状态: {}", deviceId, status);

            // 设置设备为离线状态
            deviceStateService.setDeviceOffline(deviceId);

            // 推送 CONFIG_ERROR 到设备专用频道，error=断开客户端的 username
            String username = (String) session.getAttributes().getOrDefault("username", "unknown");
            Map<String, Object> notification = new HashMap<>();
            notification.put("type", "CONFIG_ERROR");
            notification.put("deviceId", deviceId);
            notification.put("error", username);
            notification.put("online", false);
            notification.put("timestamp", LocalDateTime.now().toString());
            messagingTemplate.convertAndSend("/topic/device/" + deviceId + "/config", notification);
        }
    }

    // —— 工具方法 ——
    private String extractDeviceId(WebSocketSession session) {
        // 优先从握手拦截器放入的 attributes 取
        Object v = session.getAttributes().get("deviceId");
        if (v instanceof String s && !s.isBlank()) return s;

        // 兼容：从 URL query 解析（会做 URL 解码）
        URI uri = session.getUri();
        if (uri == null) return null;
        var params = UriComponentsBuilder.fromUri(uri).build().getQueryParams();
        return params.getFirst("deviceId");
    }

    public void sendMessageToDevice(String deviceId, Object message) {
        WebSocketSession session = deviceSessions.get(deviceId);
        if (session != null && session.isOpen()) {
            try {
                String json = objectMapper.writeValueAsString(message);
                session.sendMessage(new TextMessage(json));
                logger.info("📤 发送消息给设备 {}: {}", deviceId, json);
            } catch (Exception e) {
                logger.error("发送消息失败，设备: {}", deviceId, e);
            }
        } else {
            logger.warn("设备 {} 未连接或会话已关闭", deviceId);
        }
    }

    // 添加广播方法
    public void broadcastToDevice(String deviceId, Object message) {
        WebSocketSession session = deviceSessions.get(deviceId);
        if (session != null && session.isOpen()) {
            try {
                String jsonMessage = objectMapper.writeValueAsString(message);
                session.sendMessage(new TextMessage(jsonMessage));
                logger.info("📤 向设备 {} 发送配置更新通知", deviceId);
            } catch (Exception e) {
                logger.error("❌ 向设备 {} 发送消息失败", deviceId, e);
            }
        }
    }
}
