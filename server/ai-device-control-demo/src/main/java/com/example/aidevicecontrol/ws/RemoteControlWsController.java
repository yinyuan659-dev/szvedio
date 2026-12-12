package com.example.aidevicecontrol.ws;

import com.example.aidevicecontrol.service.RcNotifier;
import com.example.aidevicecontrol.service.RemoteControlService;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.context.annotation.Lazy;
import org.springframework.messaging.Message;
import org.springframework.messaging.handler.annotation.MessageMapping;
import org.springframework.messaging.simp.SimpMessageHeaderAccessor;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Controller;

import java.nio.charset.StandardCharsets;
import java.util.Map;

/**
 * PC 远程控制的 WebSocket 两头：
 * <ul>
 *   <li>收：PC 发到 /app/rc/signal 的信令（offer / answer / ice / ping / bye）。发的人是谁只认握手时的
 *       账号和 pcDeviceId，不信消息体。</li>
 *   <li>发：给某台电脑推消息 → /topic/pc/{pcDeviceId}/rc。这个频道客户端不能发、也只有 pcDeviceId 对得上的
 *       连接能订阅（StompMessageInterceptor 的 /topic/pc/** 规则）。</li>
 * </ul>
 */
@Controller
public class RemoteControlWsController implements RcNotifier {

    private final SimpMessagingTemplate template;
    private final RemoteControlService service;
    private final ObjectMapper om = new ObjectMapper();

    /** service 也依赖本类（RcNotifier），用 @Lazy 断开构造时的循环 */
    public RemoteControlWsController(SimpMessagingTemplate template, @Lazy RemoteControlService service) {
        this.template = template;
        this.service = service;
    }

    @MessageMapping("/rc/signal")
    public void onSignal(Message<byte[]> raw) {
        try {
            Map<String, Object> attrs = SimpMessageHeaderAccessor.getSessionAttributes(raw.getHeaders());
            // Only the Phoenix main connection (logged in) and the standalone host connection (verified by its device key)
            String clientType = attrs == null ? null : String.valueOf(attrs.get("clientType"));
            if (!"main".equals(clientType) && !RemoteControlService.CLIENT_HOST.equals(clientType)) return;
            String username = attrs.get("username") == null ? null : String.valueOf(attrs.get("username"));
            String pcDeviceId = attrs.get("pcDeviceId") == null ? null : String.valueOf(attrs.get("pcDeviceId"));
            byte[] body = raw.getPayload();
            if (body.length > RemoteControlService.MAX_SIGNAL_BYTES) return;
            Map<String, Object> msg = om.readValue(new String(body, StandardCharsets.UTF_8),
                    new TypeReference<Map<String, Object>>() { });
            if (RemoteControlService.CLIENT_HOST.equals(clientType) && "hello".equals(String.valueOf(msg.get("type")))) {
                service.hostAlive(pcDeviceId);   // the host says hello every minute: keeps it online
                return;
            }
            service.signal(username, pcDeviceId, clientType, msg);
        } catch (Exception e) {
            System.err.println("❌ [远程控制] 信令处理失败: " + e.getMessage());
        }
    }

    @Override
    public void send(String pcDeviceId, Map<String, Object> message) {
        if (pcDeviceId == null || pcDeviceId.isBlank()) return;
        try {
            template.convertAndSend("/topic/pc/" + pcDeviceId + "/rc", om.writeValueAsString(message));
        } catch (Exception e) {
            System.err.println("❌ [远程控制] 推送失败 pc=" + pcDeviceId + ": " + e.getMessage());
        }
    }
}
