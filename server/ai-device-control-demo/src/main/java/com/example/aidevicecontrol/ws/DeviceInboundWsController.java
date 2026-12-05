package com.example.aidevicecontrol.ws;

import com.example.aidevicecontrol.service.DeviceStateService;
import com.example.aidevicecontrol.service.TrialTimeService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.messaging.handler.annotation.DestinationVariable;
import org.springframework.messaging.handler.annotation.MessageMapping;
import org.springframework.messaging.handler.annotation.Payload;
import org.springframework.messaging.simp.SimpMessageHeaderAccessor;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Controller;

import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.Map;

@Controller
public class DeviceInboundWsController {
    
    private final SimpMessagingTemplate template;
    
    @Autowired
    private DeviceStateService deviceStateService;
    
    @Autowired
    private TrialTimeService trialTimeService;
    
    public DeviceInboundWsController(SimpMessagingTemplate t){ 
        this.template = t; 
    }

    /**
     * 设备端上报：/app/device/{id}/events
     * 处理 CONFIG_STATE 等消息，保存到 Redis 并转发
     * 
     * 同时处理试用时间统计：
     * - 每次收到 CONFIG_STATE 消息，累加1秒试用时间
     * - 如果试用时间到期，推送 TryDisconnect 强制断开
     */
    @MessageMapping("/device/{id}/events")
    public void onDeviceEvent(
            @DestinationVariable String id, 
            @Payload Map<String, Object> env,
            SimpMessageHeaderAccessor headerAccessor) {
        
        String type = (String) env.get("type");

        String username = "unknown";
        if (headerAccessor.getSessionAttributes() != null) {
            username = (String) headerAccessor.getSessionAttributes().getOrDefault("username", "unknown");
        }

        if ("CONFIG_STATE".equalsIgnoreCase(type)) {
            @SuppressWarnings("unchecked")
            Map<String, Object> state = (Map<String, Object>) env.get("state");
            
            if (state != null) {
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
                
                deviceStateService.updateDeviceState(id, username, state);
                
                Map<String, Object> trialInfo = null;
                boolean isPublishing = (publishStatus == 1);
                
                if (!"unknown".equals(username)) {
                    if (isPublishing) {
                        trialInfo = trialTimeService.tickTrialTime(username);
                    } else {
                        trialInfo = trialTimeService.getTrialInfo(username);
                    }
                }
                
                // 构建通知消息 - 每次都返回 TryDisconnect 类型，包含完整状态
                Map<String, Object> notification = new HashMap<>();
                notification.put("type", "TryDisconnect");
                notification.put("deviceId", id);
                notification.put("username", username);
                notification.put("state", state);
                notification.put("timestamp", LocalDateTime.now().toString());
                
                // 添加试用/激活状态信息
                if (trialInfo != null) {
                    boolean shouldDisconnect = Boolean.TRUE.equals(trialInfo.get("shouldDisconnect"));
                    notification.put("shouldDisconnect", shouldDisconnect);
                    notification.put("trialRequired", trialInfo.get("trialRequired"));
                    notification.put("activated", trialInfo.getOrDefault("activated", false));
                    notification.put("activationLevel", trialInfo.get("activationLevel"));
                    notification.put("activationLevelName", trialInfo.get("activationLevelName"));
                    notification.put("qualityAccess", trialInfo.get("qualityAccess"));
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
                        System.out.println("[TRIAL] 用户 " + username + " 试用到期需断开: " + trialInfo.get("message"));
                    }
                } else {
                    notification.put("trialRequired", false);
                    notification.put("shouldDisconnect", false);
                }
                
                template.convertAndSend("/topic/device/" + id + "/config", notification);
            }
        }
        
        // 同时转发到 /topic/device/{id}/events（保持原有逻辑）
        template.convertAndSend("/topic/device/" + id + "/events", env);
    }
}
