package com.example.aidevicecontrol.controller;

import com.example.aidevicecontrol.service.LoginLogService;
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
 * Android 登录记录日志 - 总后台管理接口（§114，/api/admin/** 已由 SecurityConfig 限定 ADMIN 权限）。
 */
@RestController
@RequestMapping("/api/admin/loginrecord")
@CrossOrigin(origins = "*")
public class LoginLogAdminController {

    @Autowired
    private LoginLogService loginLogService;

    /**
     * 列出有日志的日期
     * GET /api/admin/loginrecord/dates
     */
    @GetMapping("/dates")
    public ResponseEntity<?> listDates() {
        try {
            return ResponseEntity.ok(Map.of("success", true, "dates", loginLogService.listDates()));
        } catch (Exception e) {
            return ResponseEntity.internalServerError().body(Map.of("error", e.getMessage()));
        }
    }

    /**
     * 列出某日期下所有 账号_设备id 及文件
     * GET /api/admin/loginrecord/streams?date=2026-10-04
     */
    @GetMapping("/streams")
    public ResponseEntity<?> listStreams(@RequestParam String date) {
        try {
            return ResponseEntity.ok(Map.of("success", true, "date", date,
                    "streams", loginLogService.listStreams(date)));
        } catch (Exception e) {
            return ResponseEntity.internalServerError().body(Map.of("error", e.getMessage()));
        }
    }

    /**
     * 下载单个日志文件
     * GET /api/admin/loginrecord/download?date=2026-10-04&streamId=账号_设备id&file=Android-login_xxx.log
     */
    @GetMapping("/download")
    public ResponseEntity<?> download(@RequestParam String date,
                                      @RequestParam String streamId,
                                      @RequestParam String file) {
        Path path = loginLogService.resolveFile(date, streamId, file);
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
     * 删除日志（整天 或 某天某 账号_设备id）
     * DELETE /api/admin/loginrecord?date=2026-10-04[&streamId=账号_设备id]
     */
    @DeleteMapping
    public ResponseEntity<?> delete(@RequestParam String date,
                                    @RequestParam(required = false) String streamId) {
        try {
            loginLogService.delete(date, streamId);
            return ResponseEntity.ok(Map.of("success", true));
        } catch (Exception e) {
            return ResponseEntity.internalServerError().body(Map.of("error", e.getMessage()));
        }
    }
}
