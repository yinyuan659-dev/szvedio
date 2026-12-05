package com.example.aidevicecontrol.controller;

import com.example.aidevicecontrol.model.ThinRemoteConfig;
import com.example.aidevicecontrol.service.ThinConfigService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.HashMap;
import java.util.Map;

@RestController
@RequestMapping("/api/thin-config")
@CrossOrigin(origins = "*")
public class ThinConfigController {
    private static final Logger logger = LoggerFactory.getLogger(ThinConfigController.class);

    @Autowired
    private ThinConfigService thinConfigService;

    @Autowired
    private com.example.aidevicecontrol.service.WsAccessService wsAccessService;

    @Autowired
    private com.example.aidevicecontrol.service.AclAuditService aclAuditService;

    @Autowired
    private com.example.aidevicecontrol.service.LoginGuardService loginGuardService;

    private static org.springframework.security.core.Authentication auth() {
        org.springframework.security.core.Authentication a =
                org.springframework.security.core.context.SecurityContextHolder.getContext().getAuthentication();
        return a == null || a instanceof org.springframework.security.authentication.AnonymousAuthenticationToken ? null : a;
    }

    private static boolean isAdmin(org.springframework.security.core.Authentication a) {
        return a != null && a.getAuthorities().stream().anyMatch(g -> "ADMIN".equals(g.getAuthority()));
    }

    /** 不是本机、也不是本账号绑定的手机：按 acl_mode_<rule> 记录或拦截，返回 null = 放行 */
    private ResponseEntity<?> checkOwner(String rule, String deviceId, jakarta.servlet.http.HttpServletRequest req) {
        org.springframework.security.core.Authentication a = auth();
        String why = null;
        if (a == null) {
            why = "没 token";
        } else if (!isAdmin(a) && !wsAccessService.canAccessDevice(a.getName(), deviceId)) {
            why = "账号 " + a.getName() + " 不是本机也没绑定";
        }
        if (why != null && aclAuditService.violation(rule,
                req.getMethod() + " deviceId=" + deviceId + " " + why + " ip=" + loginGuardService.clientIp(req))) {
            Map<String, Object> response = new HashMap<>();
            response.put("success", false);
            response.put("message", a == null ? "请先登录" : "只能查看 / 修改自己或已绑定设备的配置");
            return ResponseEntity.status(a == null ? 401 : 403).body(response);
        }
        return null;
    }

    /**
     * 获取设备简化配置
     */
    @GetMapping("/{deviceId}")
    public ResponseEntity<?> getConfig(@PathVariable("deviceId") String deviceId, jakarta.servlet.http.HttpServletRequest req) {
        ResponseEntity<?> denied = checkOwner("thin_get", deviceId, req);
        if (denied != null) {
            return denied;
        }
        try {
            ThinRemoteConfig config = thinConfigService.getDeviceConfig(deviceId);

            Map<String, Object> response = new HashMap<>();
            response.put("success", true);
            response.put("data", config);
            response.put("message", "获取配置成功");

            return ResponseEntity.ok(response);

        } catch (Exception e) {
            logger.error("获取配置失败: {}", deviceId, e);

            Map<String, Object> response = new HashMap<>();
            response.put("success", false);
            response.put("message", "获取配置失败: " + e.getMessage());

            return ResponseEntity.badRequest().body(response);
        }
    }

    /**
     * 更新设备简化配置
     */
    @PutMapping("/{deviceId}")
    public ResponseEntity<?> updateConfig(
            @PathVariable("deviceId") String deviceId,
            @RequestBody ThinRemoteConfig configUpdate,
            @RequestParam(value = "updatedBy", defaultValue = "unknown") String updatedBy,
            jakarta.servlet.http.HttpServletRequest req) {
        ResponseEntity<?> denied = checkOwner("thin_put", deviceId, req);
        if (denied != null) {
            return denied;
        }
        if (auth() != null) {
            updatedBy = auth().getName();
        }
        try {
            // 设置设备ID和更新者
            configUpdate.setDeviceId(deviceId);
            configUpdate.setUpdatedBy(updatedBy);

            ThinRemoteConfig updatedConfig = thinConfigService.updateDeviceConfig(deviceId, configUpdate, updatedBy);

            Map<String, Object> response = new HashMap<>();
            response.put("success", true);
            response.put("data", updatedConfig);
            response.put("message", "配置更新成功");
            return ResponseEntity.ok(response);

        } catch (Exception e) {
            String msg = e.getMessage();
            Map<String, Object> response = new HashMap<>();
            response.put("success", false);
            response.put("message", msg);
            // 档位权限不足：返回 403 + 专用错误码，方便 PC 端判断
            if (msg != null && msg.contains("无权切换到档位")) {
                response.put("errorCode", "QUALITY_TYPE_ACCESS_DENIED");
                logger.warn("档位权限拒绝: deviceId={}, msg={}", deviceId, msg);
                return ResponseEntity.status(403).body(response);
            }
            logger.error("更新配置失败: {}", deviceId, e);
            return ResponseEntity.badRequest().body(response);
        }
    }


    /**
     * 清除设备简化配置
     */
    @DeleteMapping("/{deviceId}")
    public ResponseEntity<?> clearConfig(@PathVariable("deviceId") String deviceId) {
        try {
            thinConfigService.clearDeviceConfig(deviceId);
            Map<String, Object> response = new HashMap<>();
            response.put("success", true);
            response.put("message", "设备配置已清除");
            return ResponseEntity.ok(response);

        } catch (Exception e) {
            logger.error("清除配置失败: {}", deviceId, e);
            Map<String, Object> response = new HashMap<>();
            response.put("success", false);
            response.put("message", "清除配置失败: " + e.getMessage());
            return ResponseEntity.badRequest().body(response);
        }
    }


}