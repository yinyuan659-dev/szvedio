package com.example.aidevicecontrol.config;

import com.example.aidevicecontrol.ws.AuthHandshakeInterceptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Configuration;
import org.springframework.messaging.simp.config.ChannelRegistration;
import org.springframework.messaging.simp.config.MessageBrokerRegistry;
import org.springframework.web.socket.config.annotation.*;

@Configuration
@EnableWebSocketMessageBroker
public class WebSocketConfig implements WebSocketMessageBrokerConfigurer {

    @Autowired
    private AuthHandshakeInterceptor authHandshakeInterceptor;
    
    @Autowired
    private StompMessageInterceptor stompMessageInterceptor;

    @Autowired
    private com.example.aidevicecontrol.ws.WsSessionRegistry wsSessionRegistry;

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

    // ... existing code ...
    @Override
    public void configureMessageBroker(MessageBrokerRegistry config) {
        config.enableSimpleBroker("/topic", "/queue");
        config.setUserDestinationPrefix("/user");
        config.setApplicationDestinationPrefixes("/app");

    }

    // ⭐ §71 设备单活第三道闸：同 deviceId 的手机端传输层会话表。
    //   新连接建立时若已有旧会话：不同 installId → 用 4001 关闭旧会话（硬踢，改装客户端忽略
    //   KICKED 消息也没用）；相同 installId（同一台手机重连）→ 静默关旧（原本就是残留连接）。
    private final java.util.Map<String, org.springframework.web.socket.WebSocketSession> phoneWsSessions =
            new java.util.concurrent.ConcurrentHashMap<>();

    @Override
    public void configureWebSocketTransport(WebSocketTransportRegistration registry) {
        registry.setMessageSizeLimit(512 * 1024);
        registry.setSendBufferSizeLimit(1024 * 1024);
        registry.setSendTimeLimit(20_000);

        registry.addDecoratorFactory(handler ->
            new org.springframework.web.socket.handler.WebSocketHandlerDecorator(handler) {
                @Override
                public void afterConnectionEstablished(org.springframework.web.socket.WebSocketSession session) throws Exception {
                    wsSessionRegistry.add(session);
                    try {
                        Object ct = session.getAttributes().get("clientType");
                        String deviceId = (String) session.getAttributes().get("deviceId");
                        if ("device".equals(ct) && deviceId != null && !deviceId.isBlank()) {
                            String installId = String.valueOf(session.getAttributes().getOrDefault("installId", ""));
                            org.springframework.web.socket.WebSocketSession old = phoneWsSessions.put(deviceId, session);
                            if (old != null && old != session && old.isOpen()) {
                                String oldInstall = String.valueOf(old.getAttributes().getOrDefault("installId", ""));
                                // ⭐ §83：任一边不带 installId（灰度期老客户端）→ 分不清「同机重连」还是「克隆机」，
                                //   一律不动旧连接（恢复 §71 之前的共存行为）。老 iOS SwiftStomp 重连时同机双连接
                                //   很常见，此前空对空被当克隆机 4001 硬踢，导致线上老 iOS 周期性「卡一下断网重连」。
                                boolean bothKnown = !installId.isEmpty() && !oldInstall.isEmpty();
                                try {
                                    if (bothKnown && installId.equals(oldInstall)) {
                                        // 同机重连的残留连接 → 静默关旧
                                        old.close(org.springframework.web.socket.CloseStatus.NORMAL);
                                    } else if (bothKnown) {
                                        System.out.println("[单活§71] 传输层硬踢: deviceId=" + deviceId
                                                + " 旧安装=" + oldInstall + " ← 新安装=" + installId);
                                        old.close(new org.springframework.web.socket.CloseStatus(4001, "kicked-by-new-install"));
                                    }
                                } catch (Exception ignored) {}
                            }
                        }
                    } catch (Exception e) {
                        System.err.println("[单活§71] 传输层会话登记异常: " + e.getMessage());
                    }
                    super.afterConnectionEstablished(session);
                }

                @Override
                public void afterConnectionClosed(org.springframework.web.socket.WebSocketSession session,
                                                  org.springframework.web.socket.CloseStatus closeStatus) throws Exception {
                    wsSessionRegistry.remove(session);
                    try {
                        String deviceId = (String) session.getAttributes().get("deviceId");
                        if (deviceId != null) {
                            // 只移除仍指向本会话的条目（避免旧会话迟到的 close 把新会话挤掉）
                            phoneWsSessions.remove(deviceId, session);
                        }
                    } catch (Exception ignored) {}
                    super.afterConnectionClosed(session, closeStatus);
                }
            });
    }
    
    /**
     * 配置客户端入站消息通道拦截器
     * 用于拦截发往 /topic/device/{deviceId}/config 的消息
     */
    @Override
    public void configureClientInboundChannel(ChannelRegistration registration) {
        registration.interceptors(stompMessageInterceptor);
        // ⭐ §53.23：入站通道线程池加余量（默认=CPU核数，小机器上只有 2~4 线程）。
        //   根治靠 StompMessageInterceptor 把重活卸载到独立线程池（CONNECT 不再排在心跳后面），
        //   这里放宽只是双保险：突发消息洪峰时控制帧也不至于饿死。
        registration.taskExecutor()
                .corePoolSize(8)
                .maxPoolSize(16)
                .queueCapacity(2000);
    }
}