package com.example.aidevicecontrol.ws;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.messaging.Message;
import org.springframework.messaging.handler.annotation.MessageMapping;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Controller;

import java.nio.charset.StandardCharsets;
import java.util.Map;

/**
 * WebRTC P2P 信令控制器
 *
 * 纯透传：收到客户端发来的 WebRTC 信令（SDP / ICE / Hangup），
 * 根据 toDevice 字段转发到目标设备的 /topic/device/{toDevice}/webrtc 频道。
 *
 * 使用 Message<byte[]> 接收原始字节，兼容 PC (Qt/C++) 和 iOS (SwiftStomp) 两端不同的 content-type。
 */
@Controller
public class WebRTCSignalingController {

    private final SimpMessagingTemplate template;
    private final ObjectMapper objectMapper = new ObjectMapper();
    private final com.example.aidevicecontrol.service.WsAccessService wsAccessService;
    private final com.example.aidevicecontrol.service.AclAuditService aclAuditService;

    public WebRTCSignalingController(SimpMessagingTemplate template,
                                     com.example.aidevicecontrol.service.WsAccessService wsAccessService,
                                     com.example.aidevicecontrol.service.AclAuditService aclAuditService) {
        this.template = template;
        this.wsAccessService = wsAccessService;
        this.aclAuditService = aclAuditService;
    }

    @MessageMapping("/webrtc/signal")
    public void onWebRTCSignal(Message<byte[]> rawMessage) {
        String messageStr = new String(rawMessage.getPayload(), StandardCharsets.UTF_8);

        try {
            Map<String, Object> message = objectMapper.readValue(
                    messageStr, new TypeReference<Map<String, Object>>() {});

            String type = (String) message.get("type");
            String fromDevice = (String) message.get("fromDevice");
            String toDevice = (String) message.get("toDevice");

            System.out.println("📡 [P2P信令] " + type + " | " + fromDevice + " → " + toDevice);

            if (toDevice == null || toDevice.isEmpty()) {
                System.out.println("⚠️ [P2P信令] toDevice 为空，丢弃消息");
                return;
            }

            // PC 发：fromDevice = PC 用户名，toDevice = 绑定的手机 deviceId；手机发：fromDevice = 自己 deviceId，toDevice = 绑定的 PC 用户名
            Map<String, Object> attrs = org.springframework.messaging.simp.SimpMessageHeaderAccessor.getSessionAttributes(rawMessage.getHeaders());
            String username = attrs == null ? null : (String) attrs.get("username");
            String clientType = attrs == null ? "device" : String.valueOf(attrs.getOrDefault("clientType", "device"));
            boolean phone = "device".equals(clientType);
            String self = phone ? (attrs == null ? null : (String) attrs.get("deviceId")) : username;
            if (self != null && !self.isBlank() && !self.equalsIgnoreCase(fromDevice)
                    && aclAuditService.violation("ws_signal_from", type + " 连接=" + username + "/" + clientType + "/" + self + " fromDevice=" + fromDevice)) {
                message.put("fromDevice", self);
                messageStr = objectMapper.writeValueAsString(message);
            }
            boolean toOk = phone ? wsAccessService.isBoundControl(username, toDevice)
                    : wsAccessService.canAccessDevice(username, toDevice);
            if (!toOk && aclAuditService.violation("ws_signal_to", type + " 连接=" + username + "/" + clientType + " toDevice=" + toDevice)) {
                return;
            }

            String destination = "/topic/device/" + toDevice + "/webrtc";
            template.convertAndSend(destination, messageStr);

        } catch (Exception e) {
            System.err.println("❌ [P2P信令] JSON 解析失败: " + e.getMessage());
        }
    }
}
