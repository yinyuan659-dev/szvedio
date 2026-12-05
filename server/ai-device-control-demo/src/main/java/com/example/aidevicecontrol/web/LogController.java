package com.example.aidevicecontrol.web;

import com.example.aidevicecontrol.ws.DeviceMessagingService;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequestMapping("/api/logs")
public class LogController {
    private final DeviceMessagingService dms;
    public LogController(DeviceMessagingService dms){ this.dms = dms; }

    @PostMapping("/upload")
    public ResponseEntity<?> upload(@RequestParam String deviceId, @RequestBody Map<String,Object> log){
        dms.broadcastEvent(deviceId, "LOG", log);
        return ResponseEntity.ok().build();
    }
}
