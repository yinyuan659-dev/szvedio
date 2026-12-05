package com.example.aidevicecontrol.controller;

import com.example.aidevicecontrol.service.LogFileService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.util.Map;

/**
 * §93 手动日志文件上传（公开接口，免登录）
 *
 * 客户打开 https://api.jinfenghuang.vip/logupload.html 直接选文件上传，
 * 替代微信传文件。总后台在「日志文件」页面浏览/下载（LogFileAdminController）。
 */
@RestController
@RequestMapping("/api/logfile")
@CrossOrigin(origins = "*")
public class LogFileController {

    @Autowired
    private LogFileService logFileService;

    /**
     * 上传日志文件
     * POST /api/logfile/upload  (multipart: file + note)
     */
    @PostMapping("/upload")
    public ResponseEntity<?> upload(@RequestParam("file") MultipartFile file,
                                    @RequestParam(value = "note", required = false, defaultValue = "") String note,
                                    HttpServletRequest request) {
        try {
            Map<String, Object> saved = logFileService.save(file, note, clientIp(request));
            return ResponseEntity.ok(Map.of("success", true, "data", saved,
                    "message", "上传成功"));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(Map.of("success", false, "error", e.getMessage()));
        } catch (Exception e) {
            return ResponseEntity.internalServerError().body(Map.of("success", false, "error", "服务器保存失败: " + e.getMessage()));
        }
    }

    /** 取真实客户端 IP（经代理时用 X-Forwarded-For 第一跳） */
    private String clientIp(HttpServletRequest request) {
        String xff = request.getHeader("X-Forwarded-For");
        if (xff != null && !xff.isEmpty()) {
            return xff.split(",")[0].trim();
        }
        String realIp = request.getHeader("X-Real-IP");
        if (realIp != null && !realIp.isEmpty()) {
            return realIp;
        }
        return request.getRemoteAddr();
    }
}
