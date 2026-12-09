package com.example.aidevicecontrol.controller;

import com.example.aidevicecontrol.entity.User;
import com.example.aidevicecontrol.enums.UserType;
import com.example.aidevicecontrol.repository.UserRepository;
import com.example.aidevicecontrol.service.PcSecurityService;
import com.example.aidevicecontrol.service.PcSecurityService.PcSecondaryException;
import com.example.aidevicecontrol.service.CaptchaService;
import com.example.aidevicecontrol.service.LoginGuardService;
import com.example.aidevicecontrol.util.JwtUtil;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * PC 二级密码 + PC 账号登录过的电脑（10-28）。
 *
 * PC 端（带登录 token）：
 *   GET  /api/binding/pc-security                     状态 + 电脑列表（不含屏蔽的）
 *   POST /api/binding/pc-security/enable   {password}  开启并设二级密码
 *   POST /api/binding/pc-security/disable  {password}  关闭（输当前二级密码）
 *   POST /api/binding/pc-security/change   {oldPassword, newPassword}
 *     以上三个在 PC 登录验证码开关要求时还要带 captchaId + captchaTrack / captchaAnswer
 *   POST /api/binding/pc-security/device-remark {pcDeviceId, remark}   开了二级密码要带 X-Pc-Secondary
 *   POST /api/binding/pc-security/device-remove {pcDeviceId}           同上（屏蔽 / 禁止登录的不能移除）
 *   POST /api/auth/pc-device-kick {ticket, pcDeviceId, targetPcDeviceId, pcSecondaryPassword}  登录超上限时移除一台（不用 token；
 *     账号开了二级密码才要带 pcSecondaryPassword，没开的凭 1009 发的凭证直接移除）
 * 总后台：
 *   GET    /api/admin/pc-account-devices/{userId}                       账号二级密码状态 + 全部电脑（在线 / 正在看）
 *   POST   /api/admin/pc-account-devices/{userId}        {pcDeviceId, remark}  添加（算已信任）
 *   PUT    /api/admin/pc-account-devices/{userId}        {pcDeviceId, remark?, hidden?, banned?}
 *   DELETE /api/admin/pc-account-devices/{userId}?pcDeviceId=
 *   POST   /api/admin/pc-account-devices/{userId}/secondary {action: reset|disable}
 *   GET / PUT /api/admin/pc-settings  {maxDevices, secondaryName, secondaryDefault, dailyCardNeedPcOriginal}
 *     dailyCardNeedPcOriginal（12-09）：P 键弹框「要原画质」时，手机在用日卡的账号要不要 PC 账号也开通 PC原画质；
 *     pPanelFree 只读，给页面显示「PC P键弹框」总开关现在的状态
 */
@RestController
public class PcSecurityController {

    @Autowired private PcSecurityService pcSecurityService;
    @Autowired private UserRepository userRepository;
    @Autowired private JwtUtil jwtUtil;
    @Autowired private LoginGuardService loginGuardService;
    @Autowired private CaptchaService captchaService;
    @Autowired private com.example.aidevicecontrol.service.SrtTrafficConfig srtTrafficConfig;

    // ==================== PC 端 ====================

    @GetMapping("/api/binding/pc-security")
    public ResponseEntity<?> pcStatus(@RequestHeader("Authorization") String auth) {
        return run(() -> {
            User pc = pcUser(auth);
            Map<String, Object> m = new LinkedHashMap<>(pcSecurityService.pcStatus(pc));
            m.put("devices", pcSecurityService.listDevices(pc, false));
            return m;
        });
    }

    @PostMapping("/api/binding/pc-security/enable")
    public ResponseEntity<?> enable(@RequestHeader("Authorization") String auth, @RequestBody Map<String, Object> body,
                                    HttpServletRequest req) {
        return guarded(auth, body, req, true, pc -> {
            pcSecurityService.enable(pc, str(body.get("password")));
            return ok(pcSecurityService.secondaryName() + "已开启");
        });
    }

    @PostMapping("/api/binding/pc-security/disable")
    public ResponseEntity<?> disable(@RequestHeader("Authorization") String auth, @RequestBody Map<String, Object> body,
                                     HttpServletRequest req) {
        return guarded(auth, body, req, true, pc -> {
            pcSecurityService.disable(pc, str(body.get("password")));
            return ok(pcSecurityService.secondaryName() + "已关闭");
        });
    }

    @PostMapping("/api/binding/pc-security/change")
    public ResponseEntity<?> change(@RequestHeader("Authorization") String auth, @RequestBody Map<String, Object> body,
                                    HttpServletRequest req) {
        return guarded(auth, body, req, true, pc -> {
            pcSecurityService.change(pc, str(body.get("oldPassword")), str(body.get("newPassword")));
            return ok(pcSecurityService.secondaryName() + "已修改");
        });
    }

    @PostMapping("/api/binding/pc-security/device-remark")
    public ResponseEntity<?> pcDeviceRemark(@RequestHeader("Authorization") String auth,
                                            @RequestHeader(value = PcSecurityService.HEADER, required = false) String sec,
                                            @RequestBody Map<String, Object> body, HttpServletRequest req) {
        return guarded(auth, body, req, false, pc -> {
            pcSecurityService.verifyOp(pc, sec);
            Object remark = body.get("remark");
            pcSecurityService.update(pc, str(body.get("pcDeviceId")), remark == null ? "" : str(remark), null, null);
            return ok("备注已保存");
        });
    }

    @PostMapping("/api/binding/pc-security/device-remove")
    public ResponseEntity<?> pcDeviceRemove(@RequestHeader("Authorization") String auth,
                                            @RequestHeader(value = PcSecurityService.HEADER, required = false) String sec,
                                            @RequestBody Map<String, Object> body, HttpServletRequest req) {
        return guarded(auth, body, req, false, pc -> {
            pcSecurityService.verifyOp(pc, sec);
            pcSecurityService.removeByPc(pc, str(body.get("pcDeviceId")));
            return ok("已移除，这台电脑下次登录按新电脑处理");
        });
    }

    private interface PcOp { Object apply(User pc); }

    /**
     * PC 端二级密码相关操作：按「账号 + IP」计二级密码错误次数（pcsec:账号，错满锁定回 429），
     * needCaptcha = 开启 / 修改 / 关闭二级密码，开关同 PC 登录验证码（CaptchaService.checkPcOp）。
     */
    private ResponseEntity<?> guarded(String auth, Map<String, Object> body, HttpServletRequest req, boolean needCaptcha, PcOp op) {
        User pc;
        try {
            pc = pcUser(auth);
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage() == null ? "操作失败" : e.getMessage()));
        }
        String guardKey = "pcsec:" + pc.getUsername();
        String blocked = loginGuardService.checkBlocked(req, guardKey);
        if (blocked != null) {
            return ResponseEntity.status(429).body(Map.of("error", blocked));
        }
        if (needCaptcha) {
            Map<String, Object> captchaErr = captchaService.checkPcOp(pc,
                    body.get("captchaId"), body.get("captchaTrack"), body.get("captchaAnswer"));
            if (captchaErr != null) {
                if (Integer.valueOf(1011).equals(captchaErr.get("code"))) loginGuardService.recordFailure(req, guardKey);
                return ResponseEntity.badRequest().body(captchaErr);
            }
        }
        ResponseEntity<?> r = run(() -> op.apply(pc));
        Object rb = r.getBody();
        if (rb instanceof Map<?, ?> m && Boolean.TRUE.equals(m.get("needPcSecondary"))) {
            loginGuardService.recordFailure(req, guardKey);
        } else if (r.getStatusCode().is2xxSuccessful()) {
            loginGuardService.recordSuccess(guardKey);
        }
        return r;
    }

    /** 登录前（1009 超上限）：{ticket, pcDeviceId=本机, targetPcDeviceId, pcSecondaryPassword（开了二级密码才要）} */
    @PostMapping("/api/auth/pc-device-kick")
    public ResponseEntity<?> kick(@RequestBody Map<String, String> body, jakarta.servlet.http.HttpServletRequest req) {
        return run(() -> ok(pcSecurityService.kickByTicket(body.get("ticket"), body.get("pcDeviceId"),
                body.get("targetPcDeviceId"), body.get("pcSecondaryPassword"), clientIp(req))));
    }

    // ==================== 总后台 ====================

    @GetMapping("/api/admin/pc-account-devices/{userId}")
    public ResponseEntity<?> adminList(@PathVariable Long userId) {
        return run(() -> {
            User pc = adminPcUser(userId);
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("userId", pc.getId());
            m.put("username", pc.getUsername());
            m.put("nickname", pc.getNickname());
            m.put("secondaryEnabled", pc.isPcSecondaryEnabled());
            m.put("secondaryPlain", pc.isPcSecondaryEnabled() ? pc.getSecondaryPasswordPlain() : null);
            m.putAll(pcSecurityService.settings());
            m.put("devices", pcSecurityService.listDevices(pc, true));
            return m;
        });
    }

    @PostMapping("/api/admin/pc-account-devices/{userId}")
    public ResponseEntity<?> adminAdd(@PathVariable Long userId, @RequestBody Map<String, String> body) {
        return run(() -> {
            pcSecurityService.adminAdd(adminPcUser(userId), body.get("pcDeviceId"), body.get("remark"));
            return ok("已添加");
        });
    }

    @PutMapping("/api/admin/pc-account-devices/{userId}")
    public ResponseEntity<?> adminUpdate(@PathVariable Long userId, @RequestBody Map<String, Object> body) {
        return run(() -> {
            pcSecurityService.update(adminPcUser(userId), str(body.get("pcDeviceId")),
                    body.containsKey("remark") ? str(body.get("remark")) : null,
                    bool(body.get("hidden")), bool(body.get("banned")));
            return ok("已保存");
        });
    }

    @DeleteMapping("/api/admin/pc-account-devices/{userId}")
    public ResponseEntity<?> adminRemove(@PathVariable Long userId, @RequestParam String pcDeviceId) {
        return run(() -> {
            pcSecurityService.remove(adminPcUser(userId), pcDeviceId);
            return ok("已移除");
        });
    }

    @PostMapping("/api/admin/pc-account-devices/{userId}/secondary")
    public ResponseEntity<?> adminSecondary(@PathVariable Long userId, @RequestBody Map<String, String> body,
                                            @RequestHeader("Authorization") String auth) {
        return run(() -> {
            pcSecurityService.adminSecondary(adminPcUser(userId), body.get("action"), "总后台" + tokenUser(auth));
            return ok("reset".equals(body.get("action"))
                    ? "已重置为 " + pcSecurityService.secondaryDefault() : "已关闭");
        });
    }

    @GetMapping("/api/admin/pc-settings")
    public ResponseEntity<?> getSettings() {
        return ResponseEntity.ok(settingsWithPPanel());
    }

    @PutMapping("/api/admin/pc-settings")
    public ResponseEntity<?> saveSettings(@RequestBody Map<String, Object> body) {
        return run(() -> {
            Object need = body.get("dailyCardNeedPcOriginal");
            if (need != null && !(need instanceof Boolean)) {
                throw new IllegalArgumentException("dailyCardNeedPcOriginal 必须是 true / false");
            }
            Integer max = body.get("maxDevices") == null ? null : Integer.parseInt(String.valueOf(body.get("maxDevices")));
            pcSecurityService.saveSettings(max, str(body.get("secondaryName")), str(body.get("secondaryDefault")));
            // 老页面不带这个键 = 不动
            if (need != null) srtTrafficConfig.saveDailyCardNeedPcOriginal((Boolean) need);
            Map<String, Object> m = settingsWithPPanel();
            m.put("message", "保存成功");
            return m;
        });
    }

    private Map<String, Object> settingsWithPPanel() {
        Map<String, Object> m = new LinkedHashMap<>(pcSecurityService.settings());
        m.put("dailyCardNeedPcOriginal", srtTrafficConfig.dailyCardNeedPcOriginal());
        m.put("pPanelFree", srtTrafficConfig.pPanelFree());
        return m;
    }

    // ==================== 工具 ====================

    private interface Body { Object get(); }

    private ResponseEntity<?> run(Body b) {
        try {
            return ResponseEntity.ok(b.get());
        } catch (PcSecondaryException e) {
            Map<String, Object> err = new HashMap<>();
            err.put("error", e.getMessage());
            err.put("needPcSecondary", true);
            err.put("pcSecondaryName", pcSecurityService.secondaryName());
            return ResponseEntity.badRequest().body(err);
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage() == null ? "操作失败" : e.getMessage()));
        }
    }

    private static Map<String, Object> ok(String msg) {
        Map<String, Object> m = new HashMap<>();
        m.put("message", msg);
        return m;
    }

    private User pcUser(String auth) {
        User u = userRepository.findByUsername(tokenUser(auth)).orElseThrow(() -> new RuntimeException("账号不存在"));
        if (u.getUserType() != UserType.VIP_CONTROL) throw new RuntimeException("只有 PC 账号可以使用");
        return u;
    }

    private User adminPcUser(Long userId) {
        User u = userRepository.findById(userId).orElseThrow(() -> new RuntimeException("账号不存在"));
        if (u.getUserType() != UserType.VIP_CONTROL) throw new RuntimeException("不是 PC 账号");
        return u;
    }

    private String tokenUser(String auth) {
        if (auth != null && auth.startsWith("Bearer ")) return jwtUtil.getUsernameFromToken(auth.substring(7));
        throw new RuntimeException("请先登录");
    }

    private static String clientIp(jakarta.servlet.http.HttpServletRequest req) {
        String xf = req.getHeader("X-Forwarded-For");
        if (xf != null && !xf.isBlank()) return xf.split(",")[0].trim();
        String xr = req.getHeader("X-Real-IP");
        return xr != null && !xr.isBlank() ? xr.trim() : req.getRemoteAddr();
    }

    private static String str(Object o) { return o == null ? null : String.valueOf(o); }

    private static Boolean bool(Object o) { return o == null ? null : Boolean.valueOf(String.valueOf(o)); }
}
