package com.example.aidevicecontrol.controller;

import com.example.aidevicecontrol.service.SrtLogService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

/**
 * §143 SRT直推诊断日志 - 客户端上报接口（无需登录，SecurityConfig 放行 /api/srtlog/**；开关关闭时直接丢弃）
 *
 *   1. SRT直推推流 / SRT直拉播放期间 GET /api/srtlog/config 查开关（活跃期间每 60s 复查）
 *   2. 开关打开时本地缓冲日志行，每 ~10s POST /api/srtlog/upload 批量上报
 *   3. 前缀：Android-srt（手机推流端）/ pc-srt（PC 拉流端）；streamId = 推流ID，两端同目录
 */
@RestController
@RequestMapping("/api/srtlog")
@CrossOrigin(origins = "*")
public class SrtLogController {

    @Autowired
    private SrtLogService srtLogService;

    /** GET /api/srtlog/config → { "enabled": true|false } */
    @GetMapping("/config")
    public ResponseEntity<?> getConfig() {
        return ResponseEntity.ok(Map.of("enabled", srtLogService.isEnabled()));
    }

    /**
     * POST /api/srtlog/upload
     * Body: { "prefix": "Android-srt"|"pc-srt", "streamId": "VID_xxx", "username": "推流账号", "content": "多行日志" }
     * 开关关闭时返回 { enabled:false }，客户端据此停止上报。
     */
    @PostMapping("/upload")
    public ResponseEntity<?> upload(@RequestBody Map<String, Object> body) {
        try {
            if (!srtLogService.isEnabled()) {
                return ResponseEntity.ok(Map.of("success", false, "enabled", false));
            }
            String prefix = body.get("prefix") == null ? null : String.valueOf(body.get("prefix"));
            String streamId = body.get("streamId") == null ? null : String.valueOf(body.get("streamId"));
            String content = body.get("content") == null ? null : String.valueOf(body.get("content"));
            String username = body.get("username") == null ? null : String.valueOf(body.get("username"));
            long written = srtLogService.append(prefix, streamId, content, username);
            return ResponseEntity.ok(Map.of("success", true, "enabled", true, "written", written));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(Map.of("success", false, "error", e.getMessage()));
        } catch (Exception e) {
            return ResponseEntity.internalServerError().body(Map.of("success", false, "error", "写入失败"));
        }
    }
}
