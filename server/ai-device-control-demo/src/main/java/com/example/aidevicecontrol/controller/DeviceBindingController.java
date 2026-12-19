package com.example.aidevicecontrol.controller;

import com.example.aidevicecontrol.entity.User;
import com.example.aidevicecontrol.repository.UserRepository;
import com.example.aidevicecontrol.service.DeviceBindingService;
import com.example.aidevicecontrol.service.DeviceStateService;
import com.example.aidevicecontrol.service.UserService;
import com.example.aidevicecontrol.util.JwtUtil;
import jakarta.validation.Valid;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

@RestController
@RequestMapping("/api/binding")
@CrossOrigin(origins = "*")
public class DeviceBindingController {
    
    @Autowired
    private DeviceBindingService bindingService;
    
    @Autowired
    private JwtUtil jwtUtil;
    
    @Autowired
    private UserRepository userRepository;
    
    @Autowired
    private UserService userService;
    
    @Autowired
    private DeviceStateService deviceStateService;

    @Autowired
    private com.example.aidevicecontrol.service.PcSecurityService pcSecurityService;

    @Autowired
    private com.example.aidevicecontrol.service.LoginGuardService loginGuardService;

    @Autowired
    private com.example.aidevicecontrol.service.TokenRevocationService tokenRevocationService;

    @Autowired
    private com.example.aidevicecontrol.service.AclAuditService aclAuditService;

    @Autowired
    private com.example.aidevicecontrol.service.CaptchaService captchaService;

    private static String strOf(Object o) {
        return o == null ? null : String.valueOf(o);
    }

    /** Authorization 里有效 token 的用户名，没有 / 无效返回 null */
    private String tokenUser(jakarta.servlet.http.HttpServletRequest req) {
        String h = req.getHeader("Authorization");
        if (h == null || !h.startsWith("Bearer ")) {
            return null;
        }
        String token = h.substring(7).trim();
        try {
            return jwtUtil.validateToken(token) && !jwtUtil.isTokenExpired(token)
                    ? jwtUtil.getUsernameFromToken(token) : null;
        } catch (Exception e) {
            return null;
        }
    }

    private boolean isAdminToken(jakarta.servlet.http.HttpServletRequest req) {
        String h = req.getHeader("Authorization");
        if (h == null || !h.startsWith("Bearer ") || tokenUser(req) == null) {
            return false;
        }
        return "ADMIN".equals(jwtUtil.getUserTypeFromToken(h.substring(7).trim()));
    }

    /**
     * 能不能看这个控制端账号的绑定：token 本人，或这个 IP 7 天内用它登录成功过
     * （老 PC 查设备列表不带 token，只能按登录 IP 认；原来谁都能查，用户名 / 设备号被批量扫走）
     */
    private boolean canViewControl(jakarta.servlet.http.HttpServletRequest req, String controlUsername) {
        if (controlUsername == null || controlUsername.isBlank()) {
            return false;
        }
        String me = tokenUser(req);
        if (me != null && me.equalsIgnoreCase(controlUsername.trim())) {
            return true;
        }
        return loginGuardService.loggedInRecentlyFrom(req, controlUsername);
    }

    /** 二级密码没带 / 错误：带 needPcSecondary，新版 PC 据此弹框 */
    private ResponseEntity<?> pcSecondaryError(RuntimeException e) {
        Map<String, Object> err = new HashMap<>();
        err.put("error", e.getMessage());
        err.put("needPcSecondary", true);
        err.put("pcSecondaryName", pcSecurityService.secondaryName());
        return ResponseEntity.badRequest().body(err);
    }
    
    /**
     * 控制端获取二维码数据（只返回控制端用户名）
     */
    @GetMapping("/qrcode")
    public ResponseEntity<?> getQRCode(@RequestHeader("Authorization") String authHeader) {
        try {
            // 从Token获取控制端用户信息
            String token = authHeader.substring(7);
            String controlUsername = jwtUtil.getUsernameFromToken(token);
            
            Map<String, Object> result = new HashMap<>();
            result.put("controlUsername", controlUsername);
            result.put("message", "请在设备端扫描此二维码");
            
            return ResponseEntity.ok(result);
        } catch (Exception e) {
            Map<String, String> error = new HashMap<>();
            error.put("error", e.getMessage());
            return ResponseEntity.badRequest().body(error);
        }
    }
    
    /**
     * 扫码后创建绑定记录（iOS调用）
     */
    @PostMapping("/create")
    public ResponseEntity<?> createBinding(@Valid @RequestBody com.example.aidevicecontrol.dto.CreateBindingRequest request,
                                           jakarta.servlet.http.HttpServletRequest httpRequest) {
        // 原来不看 token，谁都能给任意手机 + 任意电脑建待验证绑定；先按 acl_mode_binding_create 记录，确认客户端都带本人 token 后改拦截
        String me = tokenUser(httpRequest);
        if (me == null || !(me.equalsIgnoreCase(String.valueOf(request.getDeviceUsername()).trim())
                || me.equalsIgnoreCase(String.valueOf(request.getControlUsername()).trim()))) {
            if (aclAuditService.violation("binding_create", "device=" + request.getDeviceUsername()
                    + " control=" + request.getControlUsername() + " token=" + (me == null ? "无" : me)
                    + " ip=" + loginGuardService.clientIp(httpRequest))) {
                return ResponseEntity.status(403).body(Map.of("error", "请登录后再绑定"));
            }
        }
        try {
            Map<String, Object> result = bindingService.createBinding(
                    request.getDeviceUsername(), 
                    request.getControlUsername()
            );
            
            return ResponseEntity.ok(result);
        } catch (Exception e) {
            Map<String, String> error = new HashMap<>();
            error.put("error", e.getMessage());
            return ResponseEntity.badRequest().body(error);
        }
    }
    
    /**
     * 设备端验证二级密码
     */
    @PostMapping("/verify-device")
    public ResponseEntity<?> verifyDeviceBinding(
            @Valid @RequestBody com.example.aidevicecontrol.dto.VerifyBindingRequest request,
            @RequestHeader("Authorization") String authHeader,
            jakarta.servlet.http.HttpServletRequest httpRequest) {
        String guardKey = null;
        try {
            // 从Token获取设备端用户信息
            String token = authHeader.substring(7);
            String username = jwtUtil.getUsernameFromToken(token);
            // 二级密码错误按账号 + IP 计失败（11-04 攻击者 71 次试验证别人建的待验证绑定）
            guardKey = "bindverify:" + username;
            String blocked = loginGuardService.checkBlocked(httpRequest, guardKey);
            if (blocked != null) {
                return ResponseEntity.status(429).body(Map.of("error", blocked));
            }
            Long deviceUserId = getUserIdFromUsername(username);
            
            Map<String, Object> result = bindingService.verifyDeviceBinding(
                    request.getBindingId(), 
                    deviceUserId, 
                    request.getSecondaryPassword()
            );
            loginGuardService.recordSuccess(guardKey);
            
            return ResponseEntity.ok(result);
        } catch (Exception e) {
            if (guardKey != null) {
                loginGuardService.recordFailure(httpRequest, guardKey);
            }
            Map<String, String> error = new HashMap<>();
            error.put("error", e.getMessage());
            return ResponseEntity.badRequest().body(error);
        }
    }
    
    /**
     * 控制端验证二级密码
     */
    @PostMapping("/verify-control")
    public ResponseEntity<?> verifyControlBinding(
            @Valid @RequestBody com.example.aidevicecontrol.dto.VerifyBindingRequest request,
            @RequestHeader("Authorization") String authHeader,
            jakarta.servlet.http.HttpServletRequest httpRequest) {
        String guardKey = null;
        try {
            // 从Token获取控制端用户信息
            String token = authHeader.substring(7);
            String username = jwtUtil.getUsernameFromToken(token);
            guardKey = "bindverify:" + username;
            String blocked = loginGuardService.checkBlocked(httpRequest, guardKey);
            if (blocked != null) {
                return ResponseEntity.status(429).body(Map.of("error", blocked));
            }
            Long controlUserId = getUserIdFromUsername(username);
            
            Map<String, Object> result = bindingService.verifyControlBinding(
                    request.getBindingId(),
                    controlUserId,
                    request.getSecondaryPassword()
            );
            loginGuardService.recordSuccess(guardKey);
            
            return ResponseEntity.ok(result);
        } catch (Exception e) {
            if (guardKey != null) {
                loginGuardService.recordFailure(httpRequest, guardKey);
            }
            Map<String, String> error = new HashMap<>();
            error.put("error", e.getMessage());
            return ResponseEntity.badRequest().body(error);
        }
    }
    
    /**
     * 查询绑定状态
     */
    @GetMapping("/status/{bindingId}")
    public ResponseEntity<?> getBindingStatus(@PathVariable("bindingId") Long bindingId) {
        try {
            Map<String, Object> result = bindingService.getBindingStatus(bindingId);
            return ResponseEntity.ok(result);
        } catch (Exception e) {
            Map<String, String> error = new HashMap<>();
            error.put("error", e.getMessage());
            return ResponseEntity.badRequest().body(error);
        }
    }
    
    /**
     * 控制端查询待验证的绑定列表
     * 用于控制端在显示二维码后，查询是否有设备端已扫码并验证的绑定
     */
    @GetMapping("/pending")
    public ResponseEntity<?> getPendingBindings(@RequestHeader("Authorization") String authHeader) {
        try {
            String token = authHeader.substring(7);
            String username = jwtUtil.getUsernameFromToken(token);
            Long controlUserId = getUserIdFromUsername(username);
            
            List<Map<String, Object>> bindings = bindingService.getControlPendingBindings(controlUserId);
            
            Map<String, Object> response = new HashMap<>();
            response.put("bindings", bindings);
            response.put("count", bindings.size());
            
            return ResponseEntity.ok(response);
        } catch (Exception e) {
            Map<String, String> error = new HashMap<>();
            error.put("error", e.getMessage());
            return ResponseEntity.badRequest().body(error);
        }
    }
    
    /**
     * 获取设备端的所有绑定列表
     * 设备端调用：查询绑定了哪些控制端
     */
    @GetMapping("/list")
    public ResponseEntity<?> getBindingList(@RequestHeader("Authorization") String authHeader) {
        try {
            String token = authHeader.substring(7);
            String username = jwtUtil.getUsernameFromToken(token);
            Long deviceUserId = getUserIdFromUsername(username);
            
            List<Map<String, Object>> bindings = bindingService.getDeviceBindings(deviceUserId);
            
            Map<String, Object> response = new HashMap<>();
            response.put("bindings", bindings);
            response.put("count", bindings.size());
            
            return ResponseEntity.ok(response);
        } catch (Exception e) {
            Map<String, String> error = new HashMap<>();
            error.put("error", e.getMessage());
            return ResponseEntity.badRequest().body(error);
        }
    }
    
    /**
     * 获取控制端绑定的所有设备列表（含在线状态）
     * 控制端调用：查询绑定了哪些设备端
     * 
     * @param controlUsername 控制端账号
     */
    @GetMapping("/devices")
    public ResponseEntity<?> getControlBindingDevices(@RequestParam("controlUsername") String controlUsername,
                                                      jakarta.servlet.http.HttpServletRequest httpRequest) {
        try {
            if (!canViewControl(httpRequest, controlUsername)) {
                System.out.println("⛔ [binding/devices] 拒绝: controlUsername=" + controlUsername
                        + ", ip=" + loginGuardService.clientIp(httpRequest));
                return ResponseEntity.status(403).body(Map.of("error", "请重新登录后再查看设备列表"));
            }
            Long controlUserId = getUserIdFromUsername(controlUsername);
            
            List<Map<String, Object>> devices = bindingService.getControlBindingDevices(controlUserId);
            
            Map<String, Object> response = new HashMap<>();
            response.put("devices", devices);
            response.put("count", devices.size());
            
            return ResponseEntity.ok(response);
        } catch (Exception e) {
            Map<String, String> error = new HashMap<>();
            error.put("error", e.getMessage());
            return ResponseEntity.badRequest().body(error);
        }
    }
    
    /**
     * 控制端手动绑定设备
     * 直接绑定，不需要双方验证流程
     * 
     * @param controlUsername 控制端账号
     * @param deviceNickname 设备端昵称（iOS昵称）
     * @param password 设备端登录密码
     * @param secondaryPassword 设备端二级密码
     */
    @PostMapping("/manual-bind")
    public ResponseEntity<?> manualBind(@RequestBody Map<String, Object> requestBody,
                                        jakarta.servlet.http.HttpServletRequest httpRequest) {
        String guardKey = "bindnick:" + strOf(requestBody.get("deviceNickname"));
        String blocked = loginGuardService.checkBlocked(httpRequest, guardKey);
        if (blocked != null) {
            return ResponseEntity.status(429).body(Map.of("error", blocked));
        }
        try {
            String controlUsername = strOf(requestBody.get("controlUsername"));
            String deviceNickname = strOf(requestBody.get("deviceNickname"));
            String password = strOf(requestBody.get("password"));
            // 老 PC 调这个接口不带 token：要求是 token 本人，或本 IP 7 天内用这个 PC 账号登录成功过（原来谁都能把别人手机绑到任意 PC）
            if (!canViewControl(httpRequest, controlUsername)) {
                return ResponseEntity.status(403).body(Map.of("error", "请先登录这个电脑账号再绑定"));
            }
            // 绑定手机要图形验证码（开关同 PC 登录验证码）；切换账户不要
            Map<String, Object> captchaErr = captchaService.checkPcOp(
                    controlUsername == null ? null : userRepository.findByUsername(controlUsername.trim()).orElse(null),
                    requestBody.get("captchaId"), requestBody.get("captchaTrack"), requestBody.get("captchaAnswer"));
            if (captchaErr != null) {
                if (Integer.valueOf(1011).equals(captchaErr.get("code"))) loginGuardService.recordFailure(httpRequest, guardKey);
                return ResponseEntity.badRequest().body(captchaErr);
            }
            String secondaryPassword = strOf(requestBody.get("secondaryPassword"));
            String remark = strOf(requestBody.get("remark"));
            
            // 参数校验
            if (controlUsername == null || controlUsername.isEmpty()) {
                return ResponseEntity.badRequest().body(Map.of("error", "控制端账号不能为空"));
            }
            if (deviceNickname == null || deviceNickname.isEmpty()) {
                return ResponseEntity.badRequest().body(Map.of("error", "设备端昵称不能为空"));
            }
            if (secondaryPassword == null || secondaryPassword.isEmpty()) {
                return ResponseEntity.badRequest().body(Map.of("error", "二级密码不能为空"));
            }
            
            Map<String, Object> result = bindingService.manualBindDeviceByNickname(
                    controlUsername, deviceNickname, password, secondaryPassword, remark);
            
            return ResponseEntity.ok(result);
        } catch (Exception e) {
            loginGuardService.recordFailure(httpRequest, guardKey);
            Map<String, String> error = new HashMap<>();
            error.put("error", e.getMessage());
            return ResponseEntity.badRequest().body(error);
        }
    }
    
    /**
     * 解绑控制端
     * 需要二级密码验证
     * 
     * 请求格式: {
     *   "secondaryPassword": "二级密码"
     * }
     */
    @DeleteMapping("/unbind/{bindingId}")
    public ResponseEntity<?> unbindDevice(
            @PathVariable("bindingId") Long bindingId,
            @RequestBody Map<String, String> requestBody,
            @RequestHeader("Authorization") String authHeader) {
        try {
            String token = authHeader.substring(7);
            String username = jwtUtil.getUsernameFromToken(token);
            Long deviceUserId = getUserIdFromUsername(username);
            
            String secondaryPassword = requestBody.get("secondaryPassword");
            if (secondaryPassword == null || secondaryPassword.isEmpty()) {
                return ResponseEntity.badRequest().body(Map.of("error", "二级密码不能为空"));
            }
            
            bindingService.unbindDevice(bindingId, deviceUserId, secondaryPassword);
            
            Map<String, String> response = new HashMap<>();
            response.put("message", "解绑成功");
            
            return ResponseEntity.ok(response);
        } catch (Exception e) {
            Map<String, String> error = new HashMap<>();
            error.put("error", e.getMessage());
            return ResponseEntity.badRequest().body(error);
        }
    }
    
    /**
     * Windows端单方面解绑（不需要iOS端二级密码）
     * 只需要验证Windows账号密码即可
     * 
     * 请求格式: {
     *   "password": "Windows账号密码"
     * }
     */
    @PostMapping("/windows-unbind/{bindingId}")
    public ResponseEntity<?> windowsUnbind(
            @PathVariable("bindingId") Long bindingId,
            @RequestBody Map<String, String> requestBody,
            @RequestHeader("Authorization") String authHeader,
            @RequestHeader(value = com.example.aidevicecontrol.service.PcSecurityService.HEADER, required = false) String pcSecondary,
            jakarta.servlet.http.HttpServletRequest httpRequest) {
        try {
            String token = authHeader.substring(7);
            String controlUsername = jwtUtil.getUsernameFromToken(token);
            String guardKey = "pcsec:" + controlUsername;
            String blocked = loginGuardService.checkBlocked(httpRequest, guardKey);
            if (blocked != null) {
                return ResponseEntity.status(429).body(Map.of("error", blocked));
            }
            
            String password = requestBody.get("password");
            if (password == null || password.isEmpty()) {
                return ResponseEntity.badRequest().body(Map.of("error", "密码不能为空"));
            }
            
            // 验证Windows账号密码
            Optional<User> userOpt = userService.authenticateUser(controlUsername, password);
            if (userOpt.isEmpty()) {
                loginGuardService.recordFailure(httpRequest, guardKey);
                return ResponseEntity.badRequest().body(Map.of("error", "密码错误"));
            }
            
            User controlUser = userOpt.get();
            
            // 验证是否是控制端用户
            if (controlUser.getUserType() != com.example.aidevicecontrol.enums.UserType.VIP_CONTROL) {
                return ResponseEntity.badRequest().body(Map.of("error", "只有控制端账号可以使用此接口"));
            }
            
            // PC 账号开了二级密码 → 解绑要输（手机端二级密码不验）
            try {
                pcSecurityService.verifyOp(controlUser, pcSecondary);
            } catch (com.example.aidevicecontrol.service.PcSecurityService.PcSecondaryException e) {
                if (pcSecondary != null && !pcSecondary.isBlank()) loginGuardService.recordFailure(httpRequest, guardKey);
                return pcSecondaryError(e);
            }
            bindingService.windowsUnbind(bindingId, controlUser.getId());
            
            Map<String, String> response = new HashMap<>();
            response.put("message", "解绑成功");
            
            System.out.println("🔓 Windows单方面解绑: controlUsername=" + controlUsername + ", bindingId=" + bindingId);
            
            return ResponseEntity.ok(response);
        } catch (Exception e) {
            Map<String, String> error = new HashMap<>();
            error.put("error", e.getMessage());
            return ResponseEntity.badRequest().body(error);
        }
    }
    
    /**
     * Windows端给iOS账号设置备注
     * 
     * 请求格式: {
     *   "controlUsername": "windows001",
     *   "deviceUsername": "ios001",
     *   "remark": "我的设备1"
     * }
     */
    @PostMapping("/set-remark")
    public ResponseEntity<?> setBindingRemark(@RequestBody Map<String, String> requestBody,
            @RequestHeader(value = com.example.aidevicecontrol.service.PcSecurityService.HEADER, required = false) String pcSecondary,
            jakarta.servlet.http.HttpServletRequest httpRequest) {
        try {
            String controlUsername = requestBody.get("controlUsername");
            String deviceUsername = requestBody.get("deviceUsername");
            String remark = requestBody.get("remark");
            String me = tokenUser(httpRequest);
            if (me == null || controlUsername == null || !me.equalsIgnoreCase(controlUsername.trim())) {
                return ResponseEntity.status(403).body(Map.of("error", "只能修改自己账号的绑定备注，请登录后操作"));
            }
            
            // 参数校验
            if (controlUsername == null || controlUsername.isEmpty()) {
                return ResponseEntity.badRequest().body(Map.of("error", "控制端账号不能为空"));
            }
            if (deviceUsername == null || deviceUsername.isEmpty()) {
                return ResponseEntity.badRequest().body(Map.of("error", "设备端账号不能为空"));
            }
            String guardKey = "pcsec:" + me;
            String blocked = loginGuardService.checkBlocked(httpRequest, guardKey);
            if (blocked != null) {
                return ResponseEntity.status(429).body(Map.of("error", blocked));
            }
            try {
                pcSecurityService.verifyOp(userRepository.findByUsername(controlUsername).orElse(null), pcSecondary);
            } catch (com.example.aidevicecontrol.service.PcSecurityService.PcSecondaryException e) {
                if (pcSecondary != null && !pcSecondary.isBlank()) loginGuardService.recordFailure(httpRequest, guardKey);
                return pcSecondaryError(e);
            }
            
            Map<String, Object> result = bindingService.setBindingRemark(controlUsername, deviceUsername, remark);
            
            return ResponseEntity.ok(result);
        } catch (Exception e) {
            Map<String, String> error = new HashMap<>();
            error.put("error", e.getMessage());
            return ResponseEntity.badRequest().body(error);
        }
    }
    
    /**
     * Windows端删除绑定
     * 
     * 请求格式: {
     *   "controlUsername": "windows001",
     *   "deviceUsername": "ios001"
     * }
     */
    @DeleteMapping("/delete")
    public ResponseEntity<?> deleteBinding(@RequestBody Map<String, String> requestBody,
                                           jakarta.servlet.http.HttpServletRequest httpRequest) {
        try {
            String controlUsername = requestBody.get("controlUsername");
            String deviceUsername = requestBody.get("deviceUsername");
            String me = tokenUser(httpRequest);
            if (me == null || controlUsername == null || !me.equalsIgnoreCase(controlUsername.trim())) {
                return ResponseEntity.status(403).body(Map.of("error", "只能删除自己账号的绑定，请登录后操作"));
            }
            
            // 参数校验
            if (controlUsername == null || controlUsername.isEmpty()) {
                return ResponseEntity.badRequest().body(Map.of("error", "控制端账号不能为空"));
            }
            if (deviceUsername == null || deviceUsername.isEmpty()) {
                return ResponseEntity.badRequest().body(Map.of("error", "设备端账号不能为空"));
            }
            
            Map<String, Object> result = bindingService.deleteBindingByControl(controlUsername, deviceUsername);
            
            return ResponseEntity.ok(result);
        } catch (Exception e) {
            Map<String, String> error = new HashMap<>();
            error.put("error", e.getMessage());
            return ResponseEntity.badRequest().body(error);
        }
    }
    
    /**
     * 查询控制端账号对应的设备端在线状态
     * 设备端调用，传入控制端账号列表，返回对应设备端的在线状态
     * 注意：每个控制端账号可能绑定多个设备，会返回该账号下所有绑定设备的状态
     * 
     * 请求格式: {"controlUsernames": ["control001", "control002"]}
     * 响应格式: {
     *   "list": [
     *     {
     *       "controlUsername": "control001",
     *       "deviceUsername": "device001",
     *       "deviceId": "xxx-1",
     *       "online": true,
     *       "bound": true,
     *       "bindingId": 1,
     *       "message": "设备在线"
     *     },
     *     {
     *       "controlUsername": "control001",
     *       "deviceUsername": "device002",
     *       "deviceId": "xxx-2",
     *       "online": false,
     *       "bound": true,
     *       "bindingId": 2,
     *       "message": "设备离线"
     *     }
     *   ],
     *   "count": 2
     * }
     */
    @PostMapping("/online-status")
    public ResponseEntity<?> getOnlineStatus(@RequestBody Map<String, Object> requestBody,
                                             jakarta.servlet.http.HttpServletRequest httpRequest) {
        try {
            @SuppressWarnings("unchecked")
            List<String> requested = (List<String>) requestBody.get("controlUsernames");
            
            if (requested == null || requested.isEmpty()) {
                Map<String, String> error = new HashMap<>();
                error.put("error", "controlUsernames 不能为空");
                return ResponseEntity.badRequest().body(error);
            }
            // 控制端账号：token 本人或本 IP 7 天内登录过的才返回整组；带手机端 token 的只返回该手机自己那条；
            //   其余丢掉（原来传什么查什么，被拿来批量拉绑定的用户名 / 设备号）
            String me = tokenUser(httpRequest);
            List<String> controlUsernames = new java.util.ArrayList<>();
            List<String> asDevice = new java.util.ArrayList<>();
            for (Object u : requested) {
                if (u == null || controlUsernames.size() + asDevice.size() >= 50) {
                    continue;
                }
                String name = String.valueOf(u);
                if (canViewControl(httpRequest, name)) {
                    controlUsernames.add(name);
                } else if (me != null) {
                    asDevice.add(name);
                }
            }
            List<Map<String, Object>> statusList = new java.util.ArrayList<>();
            if (!controlUsernames.isEmpty()) {
                statusList.addAll(bindingService.getControlBindingsOnlineStatus(controlUsernames));
            }
            if (!asDevice.isEmpty()) {
                for (Map<String, Object> row : bindingService.getControlBindingsOnlineStatus(asDevice)) {
                    if (me.equalsIgnoreCase(String.valueOf(row.get("deviceUsername")))) {
                        statusList.add(row);
                    }
                }
            }
            int dropped = requested.size() - controlUsernames.size() - asDevice.size();
            if (dropped > 0) {
                System.out.println("⛔ [binding/online-status] 丢弃无权查询的账号 " + dropped
                        + " 个, ip=" + loginGuardService.clientIp(httpRequest));
            }
            
            Map<String, Object> response = new HashMap<>();
            response.put("list", statusList);
            response.put("count", statusList.size());
            
            return ResponseEntity.ok(response);
        } catch (Exception e) {
            Map<String, String> error = new HashMap<>();
            error.put("error", e.getMessage());
            return ResponseEntity.badRequest().body(error);
        }
    }
    
    /**
     * 调试接口：查看设备在线状态详情（用于排查在线状态不准确问题）
     * GET /api/binding/debug-online?deviceId=xxx
     */
    @GetMapping("/debug-online")
    public ResponseEntity<?> debugOnlineStatus(@RequestParam String deviceId,
                                               jakarta.servlet.http.HttpServletRequest httpRequest) {
        if (!isAdminToken(httpRequest)) {
            return ResponseEntity.status(403).body(Map.of("error", "仅限总后台"));
        }
        try {
            Map<String, Object> result = new HashMap<>();
            result.put("deviceId", deviceId);
            
            // 查询 Redis 在线状态
            boolean isOnline = deviceStateService.isDeviceOnline(deviceId);
            result.put("isOnline", isOnline);
            
            // 查询完整状态
            Map<String, Object> fullState = deviceStateService.getDeviceState(deviceId);
            result.put("fullState", fullState);
            
            // 查询用户信息
            List<User> users = userRepository.findByDeviceId(deviceId);
            if (!users.isEmpty()) {
                User user = users.get(0);
                result.put("username", user.getUsername());
                result.put("nickname", user.getNickname());
                result.put("lastLoginAt", user.getLastLoginAt());
            } else {
                result.put("userNotFound", true);
            }
            
            result.put("timestamp", LocalDateTime.now().toString());
            return ResponseEntity.ok(result);
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }
    
    /**
     * PC端修改iOS端的登录密码和管理密码（二级密码）
     * 需要输入正确的当前管理密码才能修改
     * 修改后会解绑除操作者之外的其他PC端
     * 
     * 请求格式: {
     *   "controlUsername": "windows001",
     *   "deviceUsername": "ios001",
     *   "currentSecondaryPassword": "当前管理密码",
     *   "newLoginPassword": "新登录密码（可选）",
     *   "newSecondaryPassword": "新管理密码（可选）"
     * }
     * 
     * 注意：newLoginPassword 和 newSecondaryPassword 至少提供一个
     */
    @PostMapping("/change-device-password")
    public ResponseEntity<?> changeDevicePassword(@RequestBody Map<String, Object> requestBody,
                                                  jakarta.servlet.http.HttpServletRequest httpRequest) {
        String guardKey = "chgdev:" + strOf(requestBody.get("deviceUsername"));
        String blocked = loginGuardService.checkBlocked(httpRequest, guardKey);
        if (blocked != null) {
            return ResponseEntity.status(429).body(Map.of("error", blocked));
        }
        try {
            String controlUsername = strOf(requestBody.get("controlUsername"));
            String deviceUsername = strOf(requestBody.get("deviceUsername"));
            String currentSecondaryPassword = strOf(requestBody.get("currentSecondaryPassword"));
            // 必须是这个 PC 账号本人（PC 调这个接口带 token）；原来只凭绑定关系 + 手机二级密码（大量是 888888），谁都能改手机登录密码
            String me = tokenUser(httpRequest);
            if (me == null || controlUsername == null || !me.equalsIgnoreCase(controlUsername.trim())) {
                return ResponseEntity.status(403).body(Map.of("error", "请登录这个电脑账号后再修改"));
            }
            Map<String, Object> captchaErr = captchaService.checkPcOp(userRepository.findByUsername(me).orElse(null),
                    requestBody.get("captchaId"), requestBody.get("captchaTrack"), requestBody.get("captchaAnswer"));
            if (captchaErr != null) {
                if (Integer.valueOf(1011).equals(captchaErr.get("code"))) loginGuardService.recordFailure(httpRequest, guardKey);
                return ResponseEntity.badRequest().body(captchaErr);
            }
            String newLoginPassword = strOf(requestBody.get("newLoginPassword"));
            String newSecondaryPassword = strOf(requestBody.get("newSecondaryPassword"));
            
            // 参数校验
            if (controlUsername == null || controlUsername.isEmpty()) {
                return ResponseEntity.badRequest().body(Map.of("error", "控制端账号不能为空"));
            }
            if (deviceUsername == null || deviceUsername.isEmpty()) {
                return ResponseEntity.badRequest().body(Map.of("error", "设备端账号不能为空"));
            }
            if (currentSecondaryPassword == null || currentSecondaryPassword.isEmpty()) {
                return ResponseEntity.badRequest().body(Map.of("error", "当前管理密码不能为空"));
            }
            
            // 至少提供一个新密码
            boolean hasNewLoginPassword = newLoginPassword != null && !newLoginPassword.isEmpty();
            boolean hasNewSecondaryPassword = newSecondaryPassword != null && !newSecondaryPassword.isEmpty();
            
            if (!hasNewLoginPassword && !hasNewSecondaryPassword) {
                return ResponseEntity.badRequest().body(Map.of("error", "新登录密码和新管理密码至少提供一个"));
            }
            
            // 密码长度校验
            if (hasNewLoginPassword && newLoginPassword != null && (newLoginPassword.length() < 1 || newLoginPassword.length() > 20)) {
                return ResponseEntity.badRequest().body(Map.of("error", "新登录密码长度必须在1-20个字符之间"));
            }
            if (hasNewSecondaryPassword && newSecondaryPassword != null && (newSecondaryPassword.length() < 1 || newSecondaryPassword.length() > 20)) {
                return ResponseEntity.badRequest().body(Map.of("error", "新管理密码长度必须在1-20个字符之间"));
            }
            if (hasNewLoginPassword) {
                String err = com.example.aidevicecontrol.util.PasswordPolicy.check(newLoginPassword, deviceUsername);
                if (err != null) {
                    return ResponseEntity.badRequest().body(Map.of("error", "登录密码：" + err));
                }
            }
            if (hasNewSecondaryPassword) {
                String err = com.example.aidevicecontrol.util.PasswordPolicy.check(newSecondaryPassword, deviceUsername);
                if (err != null) {
                    return ResponseEntity.badRequest().body(Map.of("error", "管理密码：" + err));
                }
            }
            
            Map<String, Object> result = userService.changeDevicePasswordByControl(
                    controlUsername, deviceUsername, currentSecondaryPassword, newLoginPassword, newSecondaryPassword);
            if (hasNewLoginPassword) {
                tokenRevocationService.revokeAll(deviceUsername);
            }
            
            return ResponseEntity.ok(result);
        } catch (Exception e) {
            loginGuardService.recordFailure(httpRequest, guardKey);
            Map<String, String> error = new HashMap<>();
            error.put("error", e.getMessage());
            return ResponseEntity.badRequest().body(error);
        }
    }
    
    /**
     * PC端自助删除控制账号 —— 已屏蔽（2026-09-14）
     *
     * 背景：登录页「账号管理」列表里的 ✕ 接的是本接口，且密码自动预填，用户误以为是"清除本地记住的账号"，
     * 实际会在服务器上物理删除该控制账号及其全部 device_binding（a2783434048 事故：97 台设备绑定一次性丢失，不可恢复）。
     * 现统一返回 403 无权限，不再执行任何删除逻辑；需要注销 PC 账号请走总后台 DELETE /api/admin/users/pc/{id}。
     * 旧客户端仍会调用本接口，前端会把 error 字段作为 toast 显示。
     */
    @PostMapping("/delete-pc-account")
    public ResponseEntity<?> deletePcAccount(@RequestBody Map<String, String> requestBody) {
        String username = requestBody != null ? requestBody.get("username") : null;
        System.out.println("⛔ [delete-pc-account] 已屏蔽的自助删号请求被拒绝: username=" + username);
        Map<String, Object> error = new HashMap<>();
        error.put("success", false);
        error.put("code", "NO_PERMISSION");
        error.put("error", "无权限：PC 账号不支持自助删除，如需注销请联系客服");
        return ResponseEntity.status(403).body(error);
    }

    /**
     * 原自助删号实现，保留代码但不再暴露为接口。
     */
    @SuppressWarnings("unused")
    private ResponseEntity<?> deletePcAccountLegacy(Map<String, String> requestBody) {
        try {
            String username = requestBody.get("username");
            String password = requestBody.get("password");

            if (username == null || username.isEmpty()) {
                return ResponseEntity.badRequest().body(Map.of("error", "账号不能为空"));
            }
            if (password == null || password.isEmpty()) {
                return ResponseEntity.badRequest().body(Map.of("error", "登录密码不能为空"));
            }

            userService.deletePcAccountSelfService(username, password);

            Map<String, Object> result = new HashMap<>();
            result.put("success", true);
            result.put("username", username);
            result.put("message", "账号已删除，关联设备绑定已解除");
            return ResponseEntity.ok(result);
        } catch (Exception e) {
            Map<String, String> error = new HashMap<>();
            error.put("error", e.getMessage());
            return ResponseEntity.badRequest().body(error);
        }
    }

    /**
     * 从username获取userId
     */
    private Long getUserIdFromUsername(String username) {
        Optional<User> userOpt = userRepository.findByUsername(username);
        if (!userOpt.isPresent()) {
            throw new RuntimeException("用户不存在");
        }
        return userOpt.get().getId();
    }
}

