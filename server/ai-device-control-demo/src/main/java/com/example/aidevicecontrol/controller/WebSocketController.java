package com.example.aidevicecontrol.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.messaging.handler.annotation.Header;
import org.springframework.messaging.handler.annotation.MessageMapping;
import org.springframework.messaging.handler.annotation.Payload;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.messaging.simp.annotation.SendToUser;
import org.springframework.messaging.simp.SimpMessageHeaderAccessor;
import org.springframework.stereotype.Controller;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.security.Principal;
import java.util.HashMap;
import java.util.Map;

@Controller
public class WebSocketController {

    private static final Logger logger = LoggerFactory.getLogger(WebSocketController.class);
    private final ObjectMapper objectMapper = new ObjectMapper();
    @Autowired
    private SimpMessagingTemplate messagingTemplate;
    @MessageMapping("/heartbeat")
    @SendToUser("/queue/heartbeat")
    public Map<String, Object> handleHeartbeat(
            @Header("simpSessionId") String sessionId,
            @Payload String heartbeatData,  // 改为String类型
            SimpMessageHeaderAccessor headerAccessor) {

        // 从会话属性中获取用户名
        String username = (String) headerAccessor.getSessionAttributes().get("username");

        //System.out.println("💓💓💓 收到心跳请求 💓💓💓");
        //System.out.println("💓 会话ID: " + sessionId + ", 用户: " + username);
        //System.out.println("💓 心跳数据: " + heartbeatData);

        Map<String, Object> response = new HashMap<>();
        response.put("type", "heartbeat_ack");
        response.put("timestamp", System.currentTimeMillis());
        response.put("sessionId", sessionId);
        response.put("user", username);
        //System.out.println("📤 发送心跳响应给用户: " + username);

        // 直接发送到用户特定队列
        //String destination = "/user/" + username + "/queue/heartbeat";
        //messagingTemplate.convertAndSend(destination, response);

        return response;
    }
}