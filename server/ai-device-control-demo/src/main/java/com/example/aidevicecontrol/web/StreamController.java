package com.example.aidevicecontrol.web;

import com.example.aidevicecontrol.model.StreamCSConfig;
import com.example.aidevicecontrol.ws.DeviceMessagingService;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequestMapping("/api/stream")
public class StreamController {
    private final DeviceMessagingService dms;
    public StreamController(DeviceMessagingService dms){ this.dms = dms; }

    @PostMapping("/apply")
    public ResponseEntity<?> apply(@RequestParam String deviceId, @Valid @RequestBody StreamCSConfig cfg){
        String reqId = dms.sendCmd(deviceId, "STREAM_APPLY", Map.of("config", cfg));
        return ResponseEntity.ok(Map.of("requestId", reqId));
    }

    @PostMapping("/toggle")
    public ResponseEntity<?> toggle(@RequestParam String deviceId, @RequestParam boolean on){
        String reqId = dms.sendCmd(deviceId, "STREAM_TOGGLE", Map.of("on", on));
        return ResponseEntity.ok(Map.of("requestId", reqId));
    }
}
