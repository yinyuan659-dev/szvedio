package com.example.aidevicecontrol.web;

import com.example.aidevicecontrol.model.PhotoCSConfig;
import com.example.aidevicecontrol.ws.DeviceMessagingService;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequestMapping("/api/photo")
public class PhotoController {
    private final DeviceMessagingService dms;
    public PhotoController(DeviceMessagingService dms){ this.dms = dms; }

    @PostMapping("/apply")
    public ResponseEntity<?> apply(@RequestParam String deviceId, @Valid @RequestBody PhotoCSConfig cfg){
        String reqId = dms.sendCmd(deviceId, "PHOTO_APPLY", Map.of("config", cfg));
        return ResponseEntity.ok(Map.of("requestId", reqId, "status", "SENT"));
    }

    @PostMapping("/reset")
    public ResponseEntity<?> reset(@RequestParam String deviceId){
        String reqId = dms.sendCmd(deviceId, "PHOTO_RESET_DEFAULT", Map.of());
        return ResponseEntity.ok(Map.of("requestId", reqId));
    }

    @GetMapping("/current")
    public ResponseEntity<?> current(@RequestParam String deviceId){
        String reqId = dms.sendCmd(deviceId, "QUERY_SETTINGS", Map.of("target","photo"));
        return ResponseEntity.ok(Map.of("requestId", reqId, "subscribe","/topic/device/"+deviceId+"/events"));
    }
}
