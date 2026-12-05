package com.example.aidevicecontrol.controller;

import com.example.aidevicecontrol.service.P2PLogService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.io.FileSystemResource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.Map;

/**
 * P2P 诊断日志 - 总后台管理接口（/api/admin/** 需要 JWT，SecurityConfig 默认要求认证）
 */
@RestController
@RequestMapping("/api/admin/p2plog")
@CrossOrigin(origins = "*")
public class P2PLogAdminController {

    @Autowired
    private P2PLogService p2pLogService;

    /**
     * 获取开关
     * GET /api/admin/p2plog/config
     */
    @GetMapping("/config")
    public ResponseEntity<?> getConfig() {
        return ResponseEntity.ok(Map.of("success", true, "enabled", p2pLogService.isEnabled()));
    }

    /**
     * 设置开关
     * POST /api/admin/p2plog/config
     * Body: { "enabled": true|false }
     */
    @PostMapping("/config")
    public ResponseEntity<?> setConfig(@RequestBody Map<String, Object> body) {
        Object enabledObj = body.get("enabled");
        if (enabledObj == null) {
            return ResponseEntity.badRequest().body(Map.of("error", "缺少参数 enabled"));
        }
        boolean enabled = Boolean.parseBoolean(String.valueOf(enabledObj));
        p2pLogService.setEnabled(enabled);
        return ResponseEntity.ok(Map.of("success", true, "enabled", enabled,
                "message", enabled ? "P2P日志上报已打开，各端将开始上报" : "P2P日志上报已关闭"));
    }

    /**
     * 列出有日志的日期
     * GET /api/admin/p2plog/dates
     */
    @GetMapping("/dates")
    public ResponseEntity<?> listDates() {
        try {
            return ResponseEntity.ok(Map.of("success", true, "dates", p2pLogService.listDates()));
        } catch (Exception e) {
            return ResponseEntity.internalServerError().body(Map.of("error", e.getMessage()));
        }
    }

    /**
     * 列出某日期下所有推流ID及文件
     * GET /api/admin/p2plog/streams?date=2026-07-03
     */
    @GetMapping("/streams")
    public ResponseEntity<?> listStreams(@RequestParam String date) {
        try {
            return ResponseEntity.ok(Map.of("success", true, "date", date,
                    "streams", p2pLogService.listStreams(date)));
        } catch (Exception e) {
            return ResponseEntity.internalServerError().body(Map.of("error", e.getMessage()));
        }
    }

    /**
     * 下载单个日志文件
     * GET /api/admin/p2plog/download?date=2026-07-03&streamId=key_xxx&file=Android-p2p.log
     */
    @GetMapping("/download")
    public ResponseEntity<?> download(@RequestParam String date,
                                      @RequestParam String streamId,
                                      @RequestParam String file) {
        Path path = p2pLogService.resolveFile(date, streamId, file);
        if (path == null) {
            return ResponseEntity.notFound().build();
        }
        String downloadName = date + "_" + streamId + "_" + file;
        String encoded = URLEncoder.encode(downloadName, StandardCharsets.UTF_8).replace("+", "%20");
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        "attachment; filename*=UTF-8''" + encoded)
                .contentType(MediaType.TEXT_PLAIN)
                .body(new FileSystemResource(path));
    }

    /**
     * 删除日志（整天 或 某天某推流ID）
     * DELETE /api/admin/p2plog?date=2026-07-03[&streamId=key_xxx]
     */
    @DeleteMapping
    public ResponseEntity<?> delete(@RequestParam String date,
                                    @RequestParam(required = false) String streamId) {
        try {
            p2pLogService.delete(date, streamId);
            return ResponseEntity.ok(Map.of("success", true));
        } catch (Exception e) {
            return ResponseEntity.internalServerError().body(Map.of("error", e.getMessage()));
        }
    }
}
