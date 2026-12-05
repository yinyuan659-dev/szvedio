package com.example.aidevicecontrol.controller;

import com.example.aidevicecontrol.service.IpLocationService;
import com.example.aidevicecontrol.service.LocalFileStorageService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.util.HashMap;
import java.util.Map;

@RestController
@RequestMapping("/api/test")
public class TestController {

    @Autowired
    private LocalFileStorageService fileStorageService;
    
    @Autowired
    private IpLocationService ipLocationService;

    /**
     * 测试文件上传
     */
    @PostMapping("/upload")
    public ResponseEntity<?> testUpload(@RequestParam("file") MultipartFile file) {
        try {
            String fileUrl = fileStorageService.uploadFile(file, "test");
            Map<String, String> response = new HashMap<>();
            response.put("message", "文件上传成功");
            response.put("fileUrl", fileUrl);
            return ResponseEntity.ok(response);
        } catch (Exception e) {
            Map<String, String> error = new HashMap<>();
            error.put("error", "文件上传失败: " + e.getMessage());
            return ResponseEntity.badRequest().body(error);
        }
    }
    
    /**
     * 查询 IP 归属地和运营商
     * GET /api/test/ip?ip=223.5.5.5
     * 或不传 ip 参数，自动获取客户端 IP
     */
    @GetMapping("/ip")
    public ResponseEntity<?> queryIp(
            @RequestParam(value = "ip", required = false) String ip,
            HttpServletRequest request) {
        try {
            // 如果没有传 IP，则获取客户端 IP
            if (ip == null || ip.isEmpty()) {
                ip = getClientIp(request);
            }
            
            Map<String, String> result = ipLocationService.queryIpInfo(ip);
            return ResponseEntity.ok(result);
        } catch (Exception e) {
            Map<String, String> error = new HashMap<>();
            error.put("error", "IP查询失败: " + e.getMessage());
            return ResponseEntity.badRequest().body(error);
        }
    }
    
    /**
     * 获取客户端真实 IP
     */
    private String getClientIp(HttpServletRequest request) {
        String ip = request.getHeader("X-Forwarded-For");
        if (ip == null || ip.isEmpty() || "unknown".equalsIgnoreCase(ip)) {
            ip = request.getHeader("Proxy-Client-IP");
        }
        if (ip == null || ip.isEmpty() || "unknown".equalsIgnoreCase(ip)) {
            ip = request.getHeader("WL-Proxy-Client-IP");
        }
        if (ip == null || ip.isEmpty() || "unknown".equalsIgnoreCase(ip)) {
            ip = request.getHeader("X-Real-IP");
        }
        if (ip == null || ip.isEmpty() || "unknown".equalsIgnoreCase(ip)) {
            ip = request.getRemoteAddr();
        }
        // 多个代理时取第一个 IP
        if (ip != null && ip.contains(",")) {
            ip = ip.split(",")[0].trim();
        }
        return ip;
    }
}
