package com.example.aidevicecontrol.web;

import com.example.aidevicecontrol.ws.DeviceMessagingService;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/api/ai")
public class AiController {
    private final DeviceMessagingService dms;
    public AiController(DeviceMessagingService dms){ this.dms = dms; }

    @PostMapping("/recognize")
    public ResponseEntity<?> recognize(@RequestParam String deviceId, @RequestPart("file") MultipartFile file) throws IOException {
        Path saved = Path.of(System.getProperty("java.io.tmpdir"), UUID.randomUUID()+".jpg");
        Files.copy(file.getInputStream(), saved);
        // 这里本 demo 不做真正 AI 推理，直接回传一个假结果，演示通路
        dms.broadcastEvent(deviceId, "AI_RESULT", Map.of(
                "ok", true,
                "dummy", true,
                "tip", "接入真实 AI 后在此回传模型结果",
                "file", saved.toString()
        ));
        return ResponseEntity.accepted().body(Map.of("status","QUEUED","tmp", saved.toString()));
    }
}
