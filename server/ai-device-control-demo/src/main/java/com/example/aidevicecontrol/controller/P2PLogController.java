package com.example.aidevicecontrol.controller;

import com.example.aidevicecontrol.service.P2PLogService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

/**
 * P2P 诊断日志 - 客户端上报接口（无需登录，SecurityConfig 放行 /api/p2plog/**）
 *
 * 各端流程：
 *   1. 推流/拉流开始时 GET /api/p2plog/config 查询开关（活跃期间每 60s 复查一次）
 *   2. 开关打开时本地缓冲 P2P 日志行，每 ~10s POST /api/p2plog/upload 批量上报
 *   3. 前缀固定: Android-p2p | ios-p2p | pc-gstream-p2p | pc-web-p2p | zj-p2p
 *   4. streamId = 推流ID（streamKey），同一场推流各端日志落到同一目录
 */
@RestController
@RequestMapping("/api/p2plog")
@CrossOrigin(origins = "*")
public class P2PLogController {

    @Autowired
    private P2PLogService p2pLogService;

    /**
     * 查询 P2P 日志上报开关
     * GET /api/p2plog/config
     * 返回: { "enabled": true|false }
     */
    @GetMapping("/config")
    public ResponseEntity<?> getConfig() {
        return ResponseEntity.ok(Map.of("enabled", p2pLogService.isEnabled()));
    }

    /**
     * 批量上报 P2P 日志
     * POST /api/p2plog/upload
     * Body: { "prefix": "Android-p2p", "streamId": "key_1234567890", "content": "多行日志文本" }
     *
     * 开关关闭时返回 { enabled:false }，客户端据此停止上报。
     */
    @PostMapping("/upload")
    public ResponseEntity<?> upload(@RequestBody Map<String, Object> body) {
        try {
            if (!p2pLogService.isEnabled()) {
                return ResponseEntity.ok(Map.of("success", false, "enabled", false));
            }
            String prefix = body.get("prefix") == null ? null : String.valueOf(body.get("prefix"));
            String streamId = body.get("streamId") == null ? null : String.valueOf(body.get("streamId"));
            String content = body.get("content") == null ? null : String.valueOf(body.get("content"));
            long written = p2pLogService.append(prefix, streamId, content);
            return ResponseEntity.ok(Map.of("success", true, "enabled", true, "written", written));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(Map.of("success", false, "error", e.getMessage()));
        } catch (Exception e) {
            return ResponseEntity.internalServerError().body(Map.of("success", false, "error", "写入失败"));
        }
    }
}
