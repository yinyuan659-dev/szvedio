package com.example.aidevicecontrol.controller;

import com.example.aidevicecontrol.service.LoginGuardService;
import com.example.aidevicecontrol.service.NetDiagService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

/**
 * PC 网络诊断报告上传（netdiag.exe，免登录：客户电脑往往正是登录不上才来跑诊断；
 * SecurityConfig 放行 /api/netdiag/**，UploadGuardFilter 按 IP 限频）
 * POST /api/netdiag/upload  Body: { "account", "pcName", "summary", "toolVersion", "content" }
 */
@RestController
@RequestMapping("/api/netdiag")
public class NetDiagController {

    @Autowired
    private NetDiagService netDiagService;

    @Autowired
    private LoginGuardService loginGuardService;

    @PostMapping("/upload")
    public ResponseEntity<?> upload(@RequestBody Map<String, Object> body, HttpServletRequest request) {
        try {
            Map<String, Object> saved = netDiagService.save(
                    str(body.get("content")), str(body.get("account")), str(body.get("pcName")),
                    str(body.get("summary")), str(body.get("toolVersion")), loginGuardService.clientIp(request));
            return ResponseEntity.ok(Map.of("success", true, "data", saved));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(Map.of("success", false, "error", e.getMessage()));
        } catch (Exception e) {
            return ResponseEntity.internalServerError().body(Map.of("success", false, "error", "服务器保存失败"));
        }
    }

    private static String str(Object o) {
        return o == null ? null : String.valueOf(o);
    }
}
