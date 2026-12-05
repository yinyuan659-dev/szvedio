package com.example.aidevicecontrol.controller;

import com.example.aidevicecontrol.service.OtgLogService;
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
 * 外接 OTG 摄像头诊断日志 - 总后台管理接口（与 p2plog 一致免token直通，SecurityConfig 放行）
 */
@RestController
@RequestMapping("/api/admin/otglog")
@CrossOrigin(origins = "*")
public class OtgLogAdminController {

    @Autowired
    private OtgLogService otgLogService;

    /**
     * 获取开关
     * GET /api/admin/otglog/config
     */
    @GetMapping("/config")
    public ResponseEntity<?> getConfig() {
        return ResponseEntity.ok(Map.of("success", true, "enabled", otgLogService.isEnabled()));
    }

    /**
     * 设置开关
     * POST /api/admin/otglog/config
     * Body: { "enabled": true|false }
     */
    @PostMapping("/config")
    public ResponseEntity<?> setConfig(@RequestBody Map<String, Object> body) {
        Object enabledObj = body.get("enabled");
        if (enabledObj == null) {
            return ResponseEntity.badRequest().body(Map.of("error", "缺少参数 enabled"));
        }
        boolean enabled = Boolean.parseBoolean(String.valueOf(enabledObj));
        otgLogService.setEnabled(enabled);
        return ResponseEntity.ok(Map.of("success", true, "enabled", enabled,
                "message", enabled ? "OTG日志上报已打开，Android端将开始上报" : "OTG日志上报已关闭"));
    }

    /**
     * 列出有日志的日期
     * GET /api/admin/otglog/dates
     */
    @GetMapping("/dates")
    public ResponseEntity<?> listDates() {
        try {
            return ResponseEntity.ok(Map.of("success", true, "dates", otgLogService.listDates()));
        } catch (Exception e) {
            return ResponseEntity.internalServerError().body(Map.of("error", e.getMessage()));
        }
    }

    /**
     * 列出某日期下所有推流ID及文件
     * GET /api/admin/otglog/streams?date=2026-07-24
     */
    @GetMapping("/streams")
    public ResponseEntity<?> listStreams(@RequestParam String date) {
        try {
            return ResponseEntity.ok(Map.of("success", true, "date", date,
                    "streams", otgLogService.listStreams(date)));
        } catch (Exception e) {
            return ResponseEntity.internalServerError().body(Map.of("error", e.getMessage()));
        }
    }

    /**
     * 下载单个日志文件
     * GET /api/admin/otglog/download?date=2026-07-24&streamId=key_xxx&file=Android-otg.log
     */
    @GetMapping("/download")
    public ResponseEntity<?> download(@RequestParam String date,
                                      @RequestParam String streamId,
                                      @RequestParam String file) {
        Path path = otgLogService.resolveFile(date, streamId, file);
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
     * DELETE /api/admin/otglog?date=2026-07-24[&streamId=key_xxx]
     */
    @DeleteMapping
    public ResponseEntity<?> delete(@RequestParam String date,
                                    @RequestParam(required = false) String streamId) {
        try {
            otgLogService.delete(date, streamId);
            return ResponseEntity.ok(Map.of("success", true));
        } catch (Exception e) {
            return ResponseEntity.internalServerError().body(Map.of("error", e.getMessage()));
        }
    }
}
