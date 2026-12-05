package com.example.aidevicecontrol.ws;

import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Service;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

@Service
public class DeviceMessagingService {
    private final SimpMessagingTemplate template;
    public DeviceMessagingService(SimpMessagingTemplate template){ this.template = template; }

    public String sendCmd(String deviceId, String type, Map<String,Object> payload){
        String id = UUID.randomUUID().toString();
        Map<String,Object> env = new HashMap<>();
        env.put("id", id);
        env.put("deviceId", deviceId);
        env.put("type", type);
        env.put("payload", payload);
        env.put("ts", System.currentTimeMillis());
        template.convertAndSend("/topic/device/"+deviceId+"/cmd", env);
        return id;
    }

    public void broadcastEvent(String deviceId, String type, Map<String,Object> payload){
        Map<String,Object> env = new HashMap<>();
        env.put("id", UUID.randomUUID().toString());
        env.put("deviceId", deviceId);
        env.put("type", type);
        env.put("payload", payload);
        env.put("ts", System.currentTimeMillis());
        template.convertAndSend("/topic/device/"+deviceId+"/events", env);
    }
}
