package com.example.aidevicecontrol.controller;

import com.example.aidevicecontrol.service.SrtLogService;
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
 * §143 SRT直推诊断日志 - 总后台管理接口（/api/admin/** 需管理员 token）
 */
@RestController
@RequestMapping("/api/admin/srtlog")
@CrossOrigin(origins = "*")
public class SrtLogAdminController {

    @Autowired
    private SrtLogService srtLogService;

    /** GET /api/admin/srtlog/config */
    @GetMapping("/config")
    public ResponseEntity<?> getConfig() {
        return ResponseEntity.ok(Map.of("success", true, "enabled", srtLogService.isEnabled()));
    }

    /** POST /api/admin/srtlog/config  Body: { "enabled": true|false } */
    @PostMapping("/config")
    public ResponseEntity<?> setConfig(@RequestBody Map<String, Object> body) {
        Object enabledObj = body.get("enabled");
        if (enabledObj == null) {
            return ResponseEntity.badRequest().body(Map.of("error", "缺少参数 enabled"));
        }
        boolean enabled = Boolean.parseBoolean(String.valueOf(enabledObj));
        srtLogService.setEnabled(enabled);
        return ResponseEntity.ok(Map.of("success", true, "enabled", enabled,
                "message", enabled ? "SRT日志上报已打开，手机和 PC 1 分钟内开始上报" : "SRT日志上报已关闭"));
    }

    /** GET /api/admin/srtlog/dates */
    @GetMapping("/dates")
    public ResponseEntity<?> listDates() {
        try {
            return ResponseEntity.ok(Map.of("success", true, "dates", srtLogService.listDates()));
        } catch (Exception e) {
            return ResponseEntity.internalServerError().body(Map.of("error", e.getMessage()));
        }
    }

    /** GET /api/admin/srtlog/streams?date=2026-10-17 */
    @GetMapping("/streams")
    public ResponseEntity<?> listStreams(@RequestParam String date) {
        try {
            return ResponseEntity.ok(Map.of("success", true, "date", date,
                    "streams", srtLogService.listStreams(date)));
        } catch (Exception e) {
            return ResponseEntity.internalServerError().body(Map.of("error", e.getMessage()));
        }
    }

    /** GET /api/admin/srtlog/download?date=&streamId=&file=Android-srt.log */
    @GetMapping("/download")
    public ResponseEntity<?> download(@RequestParam String date,
                                      @RequestParam String streamId,
                                      @RequestParam String file) {
        Path path = srtLogService.resolveFile(date, streamId, file);
        if (path == null) {
            return ResponseEntity.notFound().build();
        }
        String downloadName = date + "_" + streamId + "_" + file;
        String encoded = URLEncoder.encode(downloadName, StandardCharsets.UTF_8).replace("+", "%20");
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename*=UTF-8''" + encoded)
                .contentType(MediaType.TEXT_PLAIN)
                .body(new FileSystemResource(path));
    }

    /**
     * 在线查看文件末尾（总后台「查看」弹框用）
     * GET /api/admin/srtlog/tail?date=&streamId=&file=pc-srt.log&kb=256
     */
    @GetMapping("/tail")
    public ResponseEntity<?> tail(@RequestParam String date,
                                  @RequestParam String streamId,
                                  @RequestParam String file,
                                  @RequestParam(defaultValue = "256") int kb) {
        Path path = srtLogService.resolveFile(date, streamId, file);
        if (path == null) {
            return ResponseEntity.notFound().build();
        }
        try {
            return ResponseEntity.ok(Map.of("success", true, "content", srtLogService.tail(path, kb * 1024)));
        } catch (Exception e) {
            return ResponseEntity.internalServerError().body(Map.of("error", e.getMessage()));
        }
    }

    /** DELETE /api/admin/srtlog?date=[&streamId=] */
    @DeleteMapping
    public ResponseEntity<?> delete(@RequestParam String date,
                                    @RequestParam(required = false) String streamId) {
        try {
            srtLogService.delete(date, streamId);
            return ResponseEntity.ok(Map.of("success", true));
        } catch (Exception e) {
            return ResponseEntity.internalServerError().body(Map.of("error", e.getMessage()));
        }
    }
}
