package com.example.aidevicecontrol.controller;

import com.example.aidevicecontrol.service.LoginLogService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

/**
 * Android 登录记录日志 - 客户端上报接口（§114，无需登录，SecurityConfig 放行 /api/loginrecord/**）。
 *
 * Android 每次登录在本地累积记录（时间/机型/账号/设备id/rawAndroidId/installId），登录页点
 * 「设备id 下方空白处」把整份本地日志 POST 上来。无开关，始终接收。总后台「Android登录记录」页浏览下载。
 */
@RestController
@RequestMapping("/api/loginrecord")
@CrossOrigin(origins = "*")
public class LoginLogController {

    @Autowired
    private LoginLogService loginLogService;

    /**
     * 上报登录记录（全量快照）
     * POST /api/loginrecord/upload
     * Body: { "prefix": "Android-login", "streamId": "<设备id>", "username": "<账号>", "content": "多行文本" }
     */
    @PostMapping("/upload")
    public ResponseEntity<?> upload(@RequestBody Map<String, Object> body) {
        try {
            String prefix = body.get("prefix") == null ? null : String.valueOf(body.get("prefix"));
            String streamId = body.get("streamId") == null ? null : String.valueOf(body.get("streamId"));
            String content = body.get("content") == null ? null : String.valueOf(body.get("content"));
            String username = body.get("username") == null ? null : String.valueOf(body.get("username"));
            long written = loginLogService.save(prefix, streamId, content, username);
            return ResponseEntity.ok(Map.of("success", true, "written", written));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(Map.of("success", false, "error", e.getMessage()));
        } catch (Exception e) {
            return ResponseEntity.internalServerError().body(Map.of("success", false, "error", "写入失败"));
        }
    }
}
