package com.example.aidevicecontrol.controller;

import com.example.aidevicecontrol.service.OtgLogService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

/**
 * 外接 OTG 摄像头诊断日志 - 客户端上报接口（无需登录，SecurityConfig 放行 /api/otglog/**）
 *
 * Android 端流程（与 p2plog 一致，第四十八章b）：
 *   1. OTG 摄像头模式启动采集时 GET /api/otglog/config 查询开关（活跃期间每 60s 复查）
 *   2. 开关打开时本地缓冲 UVC 链路日志行，每 ~10s POST /api/otglog/upload 批量上报
 *   3. 前缀固定: Android-otg；streamId = 推流ID（无推流时为 otgpreview_时间戳）
 */
@RestController
@RequestMapping("/api/otglog")
@CrossOrigin(origins = "*")
public class OtgLogController {

    @Autowired
    private OtgLogService otgLogService;

    /**
     * 查询 OTG 日志上报开关
     * GET /api/otglog/config
     * 返回: { "enabled": true|false }
     */
    @GetMapping("/config")
    public ResponseEntity<?> getConfig() {
        return ResponseEntity.ok(Map.of("enabled", otgLogService.isEnabled()));
    }

    /**
     * 批量上报 OTG 日志
     * POST /api/otglog/upload
     * Body: { "prefix": "Android-otg", "streamId": "key_1234567890", "content": "多行日志文本" }
     *
     * 开关关闭时返回 { enabled:false }，客户端据此停止上报。
     */
    @PostMapping("/upload")
    public ResponseEntity<?> upload(@RequestBody Map<String, Object> body) {
        try {
            if (!otgLogService.isEnabled()) {
                return ResponseEntity.ok(Map.of("success", false, "enabled", false));
            }
            String prefix = body.get("prefix") == null ? null : String.valueOf(body.get("prefix"));
            String streamId = body.get("streamId") == null ? null : String.valueOf(body.get("streamId"));
            String content = body.get("content") == null ? null : String.valueOf(body.get("content"));
            // §56.15 登录账号（可空，老客户端不传）：目录名变「账号_推流ID」便于总后台区分用户
            String username = body.get("username") == null ? null : String.valueOf(body.get("username"));
            long written = otgLogService.append(prefix, streamId, content, username);
            return ResponseEntity.ok(Map.of("success", true, "enabled", true, "written", written));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(Map.of("success", false, "error", e.getMessage()));
        } catch (Exception e) {
            return ResponseEntity.internalServerError().body(Map.of("success", false, "error", "写入失败"));
        }
    }
}
