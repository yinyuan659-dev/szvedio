package com.example.aidevicecontrol.controller;

import com.example.aidevicecontrol.dto.ChangePasswordRequest;
import com.example.aidevicecontrol.dto.ChangeAllPasswordRequest;
import com.example.aidevicecontrol.dto.UserProfileRequest;
import com.example.aidevicecontrol.dto.UserProfileResponse;
import com.example.aidevicecontrol.service.LocalFileStorageService;
import com.example.aidevicecontrol.service.SystemConfigService;
import com.example.aidevicecontrol.service.UserService;
import com.example.aidevicecontrol.util.JwtUtil;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.util.HashMap;
import java.util.Map;

@RestController
@RequestMapping("/api/user")
@CrossOrigin(origins = "*")
public class UserController {
    
    @Autowired
    private UserService userService;

    @Autowired
    private LocalFileStorageService fileStorageService;
    
    @Autowired
    private SystemConfigService systemConfigService;
    
    @Autowired
    private JwtUtil jwtUtil;

    @Autowired
    private com.example.aidevicecontrol.service.PcSecurityService pcSecurityService;

    @Autowired
    private com.example.aidevicecontrol.service.LoginGuardService loginGuardService;

    @Autowired
    private com.example.aidevicecontrol.service.TokenRevocationService tokenRevocationService;

    @Autowired
    private com.example.aidevicecontrol.service.CaptchaService captchaService;

    private static String bearer(HttpServletRequest request) {
        String h = request.getHeader("Authorization");
        return h != null && h.startsWith("Bearer ") ? h.substring(7) : null;
    }
    
    /**
     * 获取用户资料
     */
    @GetMapping("/profile")
    public ResponseEntity<?> getUserProfile(HttpServletRequest request) {
        try {
            String username = getUsernameFromRequest(request);
            UserProfileResponse profile = userService.getUserProfile(username);
            return ResponseEntity.ok(profile);
        } catch (Exception e) {
            Map<String, String> error = new HashMap<>();
            error.put("error", e.getMessage());
            return ResponseEntity.badRequest().body(error);
        }
    }
    
    /**
     * 更新用户资料（昵称和头像）
     */
    /**
     * 更新用户资料（昵称和头像）
     */
    @PutMapping("/profile")
    public ResponseEntity<?> updateUserProfile(
            @RequestParam(value = "nickname", required = false) String nickname,
            @RequestParam(value = "avatar", required = false) MultipartFile avatar,
            HttpServletRequest request) {
        try {
            String username = getUsernameFromRequest(request);

            // 处理头像上传
            String avatarUrl = null;
            if (avatar != null && !avatar.isEmpty()) {
                avatarUrl = fileStorageService.uploadFile(avatar, username);
            }

            // 创建更新请求
            UserProfileRequest updateRequest = new UserProfileRequest();
            updateRequest.setNickname(nickname);
            updateRequest.setAvatar(avatarUrl);

            // 更新用户资料
            userService.updateUserProfile(username, updateRequest);

            Map<String, String> response = new HashMap<>();
            response.put("message", "用户资料更新成功");
            if (avatarUrl != null) {
                response.put("avatarUrl", avatarUrl);
            }
            return ResponseEntity.ok(response);

        } catch (Exception e) {
            Map<String, String> error = new HashMap<>();
            error.put("error", e.getMessage());
            return ResponseEntity.badRequest().body(error);
        }
    }
    
    /**
     * 修改密码
     */
    @PutMapping("/password")
    public ResponseEntity<?> changePassword(
            @Valid @RequestBody ChangePasswordRequest request,
            HttpServletRequest httpRequest) {
        String guardKey = null;
        try {
            String username = getUsernameFromRequest(httpRequest);
            guardKey = "pwd:" + username;
            String blocked = loginGuardService.checkBlocked(httpRequest, guardKey);
            if (blocked != null) {
                return ResponseEntity.status(429).body(Map.of("error", blocked));
            }
            com.example.aidevicecontrol.entity.User me = userService.findByUsername(username).orElse(null);
            Map<String, Object> captchaErr = captchaService.checkPcOp(me,
                    request.getCaptchaId(), request.getCaptchaTrack(), request.getCaptchaAnswer());
            if (captchaErr != null) {
                if (Integer.valueOf(1011).equals(captchaErr.get("code"))) loginGuardService.recordFailure(httpRequest, guardKey);
                return ResponseEntity.badRequest().body(captchaErr);
            }
            // PC 账号开了二级密码 → 改密码要输（PC 放在 X-Pc-Secondary 头里）；输错和原密码错同样计失败
            String pcSec = httpRequest.getHeader(com.example.aidevicecontrol.service.PcSecurityService.HEADER);
            try {
                pcSecurityService.verifyOp(me, pcSec);
            } catch (com.example.aidevicecontrol.service.PcSecurityService.PcSecondaryException e) {
                if (pcSec != null && !pcSec.isBlank()) loginGuardService.recordFailure(httpRequest, guardKey);
                Map<String, Object> err = new HashMap<>();
                err.put("error", e.getMessage());
                err.put("needPcSecondary", true);
                return ResponseEntity.badRequest().body(err);
            }
            userService.changePassword(username, request);
            loginGuardService.recordSuccess(guardKey);
            tokenRevocationService.revokeOthers(username, bearer(httpRequest));
            
            Map<String, String> response = new HashMap<>();
            response.put("message", "密码修改成功");
            return ResponseEntity.ok(response);
        } catch (Exception e) {
            String msg = e.getMessage();
            if (guardKey != null && msg != null && (msg.startsWith("原密码错误") || msg.startsWith("二级密码错误"))) {
                loginGuardService.recordFailure(httpRequest, guardKey);
            }
            Map<String, String> error = new HashMap<>();
            error.put("error", msg);
            return ResponseEntity.badRequest().body(error);
        }
    }
    
    /**
     * 修改登录密码和二级密码（仅iOS设备端）
     * 需要验证原登录密码和原二级密码
     */
    @PutMapping("/password/all")
    public ResponseEntity<?> changeAllPasswords(
            @Valid @RequestBody ChangeAllPasswordRequest request,
            HttpServletRequest httpRequest) {
        String guardKey = null;
        try {
            String username = getUsernameFromRequest(httpRequest);
            // 原密码错误按账号 + IP 计失败（11-04 攻击者拿手机号 token 每 10~20 秒试一次改密码）
            guardKey = "pwdall:" + username;
            String blocked = loginGuardService.checkBlocked(httpRequest, guardKey);
            if (blocked != null) {
                return ResponseEntity.status(429).body(Map.of("error", blocked));
            }
            userService.changeAllPasswords(username, request);
            loginGuardService.recordSuccess(guardKey);
            tokenRevocationService.revokeOthers(username, bearer(httpRequest));
            
            Map<String, String> response = new HashMap<>();
            response.put("message", "登录密码和二级密码修改成功");
            return ResponseEntity.ok(response);
        } catch (Exception e) {
            String msg = e.getMessage();
            if (guardKey != null && msg != null && (msg.startsWith("原登录密码错误") || msg.startsWith("原二级密码错误"))) {
                loginGuardService.recordFailure(httpRequest, guardKey);
            }
            Map<String, String> error = new HashMap<>();
            error.put("error", msg);
            return ResponseEntity.badRequest().body(error);
        }
    }
    
    /**
     * 注销账号（需要验证安全密码）
     * 注：使用POST而非DELETE，因为iOS + nginx反代组合下DELETE请求体可能被丢弃导致超时
     */
    @PostMapping("/account/delete")
    public ResponseEntity<?> deleteAccount(@RequestBody Map<String, String> requestBody,
                                           HttpServletRequest request) {
        try {
            // 检查账号注销功能是否开启（默认关闭）
            boolean deleteEnabled = systemConfigService.getBoolean(SystemConfigService.ACCOUNT_DELETE_ENABLED, false);
            if (!deleteEnabled) {
                Map<String, String> error = new HashMap<>();
                error.put("error", "注销功能暂未开放");
                return ResponseEntity.badRequest().body(error);
            }

            String username = getUsernameFromRequest(request);
            String secondaryPassword = requestBody.get("secondaryPassword");
            
            if (secondaryPassword == null || secondaryPassword.isEmpty()) {
                Map<String, String> error = new HashMap<>();
                error.put("error", "安全密码不能为空");
                return ResponseEntity.badRequest().body(error);
            }
            
            userService.deleteAccount(username, secondaryPassword);
            
            Map<String, String> response = new HashMap<>();
            response.put("message", "账号注销成功");
            return ResponseEntity.ok(response);
        } catch (Exception e) {
            Map<String, String> error = new HashMap<>();
            error.put("error", e.getMessage());
            return ResponseEntity.badRequest().body(error);
        }
    }
    
    /**
     * 注销账号（旧版DELETE接口，保留兼容性）
     * @deprecated 请使用 POST /account/delete
     */
    @Deprecated
    @DeleteMapping("/account")
    public ResponseEntity<?> deleteAccountLegacy(@RequestBody Map<String, String> requestBody,
                                                  HttpServletRequest request) {
        return deleteAccount(requestBody, request);
    }
    
    /**
     * 从请求中获取用户名
     */
    private String getUsernameFromRequest(HttpServletRequest request) {
        String authHeader = request.getHeader("Authorization");
        if (authHeader != null && authHeader.startsWith("Bearer ")) {
            String token = authHeader.substring(7);
            return jwtUtil.getUsernameFromToken(token);
        }
        throw new RuntimeException("未找到有效的认证信息");
    }
}