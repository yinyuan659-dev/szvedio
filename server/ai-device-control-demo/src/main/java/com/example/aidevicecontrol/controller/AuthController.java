package com.example.aidevicecontrol.controller;

import com.example.aidevicecontrol.dto.AccountPairResponse;
import com.example.aidevicecontrol.dto.DeviceRegistrationRequest;
import com.example.aidevicecontrol.dto.LoginRequest;
import com.example.aidevicecontrol.entity.User;
import com.example.aidevicecontrol.service.DeviceBindingService;
import com.example.aidevicecontrol.service.StreamIpConfigService;
import com.example.aidevicecontrol.service.IpLocationService;
import com.example.aidevicecontrol.service.UserService;
import com.example.aidevicecontrol.service.TrialTimeService;
import com.example.aidevicecontrol.service.ThinConfigService;
import com.example.aidevicecontrol.entity.PcActivationCode;
import com.example.aidevicecontrol.util.JwtUtil;
import com.example.aidevicecontrol.util.NewAesUtils;
import com.example.aidevicecontrol.util.NodeLevel;
import jakarta.validation.Valid;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import com.example.aidevicecontrol.service.SrsStreamService;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;

@RestController
@RequestMapping("/api/auth")
@CrossOrigin(origins = "*")
public class AuthController {
    
    @Autowired
    private UserService userService;

    @Autowired
    private com.example.aidevicecontrol.service.LoginGuardService loginGuardService;

    @Autowired
    private com.example.aidevicecontrol.service.CaptchaService captchaService;

    /** 账号类型不对时不比对密码直接拒（原来先比对密码再判类型，PC 号能拿手机端登录接口试密码、绕过 PC 登录验证码） */
    private ResponseEntity<?> wrongTypeBeforePassword(String username, com.example.aidevicecontrol.enums.UserType expected, String msg) {
        Optional<User> u = userService.findByUsernameOrPrefix(username);
        if (u.isPresent() && u.get().getUserType() != expected) {
            loginGuardService.recordFailure(username);
            Map<String, String> error = new HashMap<>();
            error.put("error", msg);
            return ResponseEntity.badRequest().body(error);
        }
        return null;
    }

    /**
     * PC 登录图形验证码：返回 captchaId + type（WORD_IMAGE_CLICK / SLIDER / MATH）+ 背景图 / 提示图或滑块（data:image base64）+ 原图尺寸，
     * 2 分钟内有效、只能用一次。GET /api/auth/captcha?types=客户端会的几种（逗号分隔，不带 = 只会文字点选）；
     * enabled=false 表示当前不要求验证码，客户端可直接登录。
     */
    @GetMapping("/captcha")
    public ResponseEntity<?> pcLoginCaptcha(jakarta.servlet.http.HttpServletRequest request) {
        Map<String, Object> m = captchaService.generate(loginGuardService.clientIp(request), request.getParameter("types"));
        if (m == null) {
            return ResponseEntity.status(429).body(Map.of("error", "操作太频繁，请稍后再试"));
        }
        m.put("enabled", captchaService.requiredForPcLogin(request.getParameter("username")));
        return ResponseEntity.ok(m);
    }
    
    @Autowired
    private JwtUtil jwtUtil;

    @Autowired
    private com.example.aidevicecontrol.service.PcSecurityService pcSecurityService;

    @Autowired
    private com.example.aidevicecontrol.service.SrtDirectService srtDirectService;

    @Autowired
    private com.example.aidevicecontrol.service.MemberTierService memberTierService;

    /** 非会员节点没有 / 全满：不借会员节点，登录直接回「节点繁忙」（会员节点 IP 不给试用账号） */
    private ResponseEntity<?> nodeBusy(User user, String kind) {
        System.out.println("⛔ [节点分组] " + user.getUsername() + " " + kind + " 节点繁忙（组号 "
                + memberTierService.nodeLevel(user) + "），登录拒绝");
        Map<String, Object> error = new HashMap<>();
        error.put("error", "节点繁忙，请稍后再试");
        error.put("message", "节点繁忙，请稍后再试");
        error.put("code", 1503);
        return ResponseEntity.status(503).body(error);
    }   // §134

    @Autowired
    private com.example.aidevicecontrol.service.TokenRevocationService tokenRevocationService;

    /**
     * PC 主界面切换账户 / 设备带的 switchToken：有效、没被作废、是 PC 账号，且这个账号此刻就登在这台电脑上
     * （pc:login:账号 = 本机设备号，或本机主进程 WS 在线 pc:watch:账号:本机设备号，或账号最近一次登录的电脑就是本机）。
     * PC 切换时先断 WS 再发登录，断线处理会先删掉 pc:login / pc:watch，所以要认 users.last_pc_device_id。
     */
    private boolean switchFromSamePc(String switchToken, String pcDeviceId) {
        if (switchToken == null || switchToken.isBlank() || pcDeviceId == null || pcDeviceId.isBlank()) return false;
        try {
            String t = switchToken.trim();
            if (!jwtUtil.validateToken(t) || jwtUtil.isTokenExpired(t)) return false;
            String u = jwtUtil.getUsernameFromToken(t);
            String type = jwtUtil.getUserTypeFromToken(t);
            if (u == null || !com.example.aidevicecontrol.enums.UserType.VIP_CONTROL.name().equals(type)) return false;
            if (userService.isAutoSubprocessUsername(u)) return false;
            if (tokenRevocationService.rejectReason(u, type, t) != null) return false;
            String dev = pcDeviceId.trim();
            if (dev.equals(redisTemplate.opsForValue().get("pc:login:" + u))) return true;
            if (Boolean.TRUE.equals(redisTemplate.hasKey(
                    com.example.aidevicecontrol.service.PcSecurityService.WATCH_PREFIX + u + ":" + dev))) return true;
            return userRepository.findByUsername(u)
                    .map(x -> dev.equals(x.getLastPcDeviceId()))
                    .orElse(false);
        } catch (Exception e) {
            return false;
        }
    }
    
    @Autowired
    private DeviceBindingService bindingService;
    
    @Autowired
    private com.example.aidevicecontrol.repository.DeviceBindingRepository bindingRepository;
    
    @Autowired
    private TrialTimeService trialTimeService;
    
    @Autowired
    private com.example.aidevicecontrol.service.OtgTrialService otgTrialService;
    
    @Autowired
    private StreamIpConfigService streamIpConfigService;
    
    @Autowired
    private IpLocationService ipLocationService;
    
    @Autowired
    private ThinConfigService thinConfigService;
    
    @Autowired
    private SrsStreamService srsStreamService;
    
    @Autowired
    private com.example.aidevicecontrol.service.SystemConfigService systemConfigService;

    @Autowired
    private com.example.aidevicecontrol.repository.UserRepository userRepository;

    @Autowired
    private com.example.aidevicecontrol.service.ZjcWorkerService zjcWorkerService;

    @Autowired
    private com.example.aidevicecontrol.service.PcLoginLogService pcLoginLogService;
    
    @Autowired
    private org.springframework.data.redis.core.RedisTemplate<String, String> redisTemplate;
    
    @Autowired
    private com.example.aidevicecontrol.repository.ProcessNameRepository processNameRepository;

    @Autowired
    private com.example.aidevicecontrol.repository.ActivationCodeRepository activationCodeRepository;

    @Autowired
    private org.springframework.messaging.simp.SimpMessagingTemplate simpMessagingTemplate;

    @Autowired
    private com.example.aidevicecontrol.service.DeviceKeyService deviceKeyService;

    @Autowired
    private com.example.aidevicecontrol.service.SrtDeviceIdMigration srtDeviceIdMigration;

    @Autowired
    private com.example.aidevicecontrol.service.JfqDeviceIdMigration jfqDeviceIdMigration;

    /**
     * ⭐ §76 领取一次性安全挑战值（登录前调用，无需 JWT）。
     * 客户端把它拼进硬件密钥签名 payload，服务端验签通过后立即焚毁——抓包拿到的 hwSign 再送来也验不过，
     * 把 §72 原有的 ±10 分钟重放窗口压到 0。
     * GET /api/auth/hw-challenge?deviceId=xxx
     */
    @GetMapping("/hw-challenge")
    public ResponseEntity<?> hwChallenge(@RequestParam("deviceId") String deviceId) {
        if (deviceId == null || deviceId.isBlank()) {
            return ResponseEntity.badRequest().body(Map.of("error", "deviceId不能为空"));
        }
        String challenge = deviceKeyService.issueChallenge(deviceId);
        if (challenge == null) {
            return ResponseEntity.status(503).body(Map.of("error", "挑战值下发失败，请重试"));
        }
        Map<String, Object> body = new HashMap<>();
        body.put("challenge", challenge);
        body.put("expiresIn", deviceKeyService.challengeTtlSeconds());
        return ResponseEntity.ok(body);
    }

    /**
     * ⭐ §71 设备单活：记录 deviceId 当前活跃的安装实例（installId）。
     * 背景：克隆党用 root/框架把多台手机的 ANDROID_ID 改成一样 → deviceId 相同 → 一个账号 N 台并发推流。
     * installId 是 App 首启生成的随机 UUID（Android SharedPreferences / iOS Keychain），克隆不出相同值。
     * 规则：新登录抢占（last-login-wins）——记录新 installId；若旧值不同，向设备配置频道广播 KICKED
     * （带 keepInstallId，各端自比对：不匹配的那台停推、退回登录页）。WS 握手/传输层还有两道硬闸兜底。
     */
    private void recordActiveInstall(String deviceId, String installId) {
        if (deviceId == null || deviceId.isBlank() || installId == null || installId.isBlank()) return;
        try {
            String dev = deviceId.trim();
            String inst = installId.trim();
            String key = "device:active_install:" + dev;
            String old = redisTemplate.opsForValue().get(key);
            redisTemplate.opsForValue().set(key, inst);
            if (old != null && !old.isBlank() && !old.equals(inst)) {
                Map<String, Object> kick = new HashMap<>();
                kick.put("type", "KICKED");
                kick.put("deviceId", dev);
                kick.put("keepInstallId", inst);
                kick.put("message", "该账号已在另一台手机上登录，本机已被下线");
                simpMessagingTemplate.convertAndSend("/topic/device/" + dev + "/config", kick);
                System.out.println("[单活§71] deviceId=" + dev + " 新安装=" + inst + " 抢占(旧=" + old + ")，已广播 KICKED");
            }
        } catch (Exception e) {
            System.err.println("[单活§71] 记录活跃安装失败(不拦登录): " + e.getMessage());
        }
    }
    
    /**
     * 查询账号是否存在
     * 加密方式与登录相同，传入AES加密后的账号
     * 
     * 请求格式: { "data": "AES加密后的账号" }
     * 响应格式: { "username": "账号", "exists": 1或0 }
     */
    @PostMapping("/check-username")
    public ResponseEntity<?> checkUsername(@RequestBody Map<String, String> requestBody) {
        // 获取加密数据
        String encryptedData = requestBody.get("data");
        if (encryptedData == null || encryptedData.isEmpty()) {
            Map<String, String> error = new HashMap<>();
            error.put("error", "加密数据不能为空");
            return ResponseEntity.badRequest().body(error);
        }
        
        // AES解密
        String username;
        try {
            username = NewAesUtils.decrypt(encryptedData);
            if (username == null || username.isEmpty()) {
                throw new RuntimeException("解密结果为空");
            }
            username = username.trim();
        } catch (Exception e) {
            Map<String, String> error = new HashMap<>();
            error.put("error", "数据解密失败");
            return ResponseEntity.badRequest().body(error);
        }
        
        // 查询账号是否存在
        boolean exists = userService.checkUsernameExists(username);
        
        Map<String, Object> response = new HashMap<>();
        response.put("username", username);
        response.put("exists", exists ? 1 : 0);
        
        return ResponseEntity.ok(response);
    }

    /**
     * 公共接口：传入设备号，查询是否有对应账号
     * POST /api/auth/check-device
     * Body: { "deviceId": "xxx" }
     * 返回: { "exists": true/false, "userType": "ios"/"android"/null }
     */
    @PostMapping("/check-device")
    public ResponseEntity<?> checkDevice(@RequestBody Map<String, String> requestBody) {
        String deviceId = requestBody.get("deviceId");
        if (deviceId == null || deviceId.trim().isEmpty()) {
            Map<String, String> error = new HashMap<>();
            error.put("error", "deviceId不能为空");
            return ResponseEntity.badRequest().body(error);
        }
        deviceId = deviceId.trim();
        srtDeviceIdMigration.migrateIfNeeded(deviceId);

        List<User> users = com.example.aidevicecontrol.util.BadDeviceIds.isBad(deviceId)
                ? List.of() : userService.getUsersByDeviceId(deviceId);
        boolean exists = !users.isEmpty();

        String userType = null;
        if (exists) {
            com.example.aidevicecontrol.enums.UserType type = users.get(0).getUserType();
            if (type == com.example.aidevicecontrol.enums.UserType.VIP_VIEW) {
                userType = "ios";
            } else if (type == com.example.aidevicecontrol.enums.UserType.ANDROID_VIEW) {
                userType = "android";
            } else {
                userType = type.name().toLowerCase();
            }
        }

        Map<String, Object> response = new HashMap<>();
        response.put("exists", exists);
        response.put("userType", userType);
        System.out.println("🔍 check-device: deviceId=[" + deviceId + "], exists=" + exists + ", userType=" + userType);
        return ResponseEntity.ok(response);
    }

    /**
     * PC子进程查询账号是否存在（简单版，不需要AES加密）
     * 用于zjc_worker子进程启动时判断是否需要注册
     *
     * @param username 账号名（即设备号）
     * @return { "username": "xxx", "exists": 1或0 }
     */
    @GetMapping("/exists/{username}")
    public ResponseEntity<?> checkUsernameSimple(@PathVariable String username) {
        if (username == null || username.trim().isEmpty()) {
            Map<String, String> error = new HashMap<>();
            error.put("error", "用户名不能为空");
            return ResponseEntity.badRequest().body(error);
        }

        // 免登录：只回答 zjc_worker 自己的 PC_ / zjc_ 号，别的用户名一律 0（原来可以拿来批量探测用户名）
        boolean exists = userService.isAutoSubprocessUsername(username.trim())
                && userService.checkUsernameExists(username.trim());

        Map<String, Object> response = new HashMap<>();
        response.put("username", username.trim());
        response.put("exists", exists ? 1 : 0);

        return ResponseEntity.ok(response);
    }

    /**
     * 公共接口：获取最新版 PC 客户端下载地址（登录页"最新版下载"按钮用，无需登录）
     * GET /api/auth/latest-download[?variant=otg]  →  { "url": "http://.../xxx_Setup_x.y.z.exe" }
     * ⭐ §56.22c：variant=otg（看家Otg版本）→ 取 app.update.config.pcotg.downloadUrl（与 OTG 强更同源，
     *   与主版 PC-SRS 完全分开）；空则兜底 pc.login.update.url。主版（无 variant）行为不变。
     */
    @GetMapping("/latest-download")
    public ResponseEntity<?> latestDownload(@RequestParam(value = "variant", required = false) String variant) {
        String url = "";
        boolean isOtg = "otg".equalsIgnoreCase(variant == null ? "" : variant.trim());
        if (isOtg) {
            try {
                url = new com.fasterxml.jackson.databind.ObjectMapper()
                        .readTree(systemConfigService.getAppUpdateConfigJson())
                        .path("pcotg").path("downloadUrl").asText("").trim();
            } catch (Exception ignore) {
                url = "";
            }
        }
        if (url.isEmpty()) {
            url = systemConfigService.get(
                    com.example.aidevicecontrol.service.SystemConfigService.PC_LOGIN_UPDATE_URL,
                    com.example.aidevicecontrol.service.SystemConfigService.PC_LOGIN_UPDATE_URL_DEFAULT);
        }
        Map<String, Object> resp = new HashMap<>();
        resp.put("url", url);
        return ResponseEntity.ok(resp);
    }

    /**
     * 设备端注册（需要二级密码和密保）
     * ⭐ 死循环修复: 当 "设备已注册" 错误时, 错误响应附带 existingUsername / existingNickname,
     *    iOS 客户端检测到这两个字段会显示"用此账号登录"恢复对话框, 避免用户卡死.
     */
    /**
     * 注册频率限制：账号已存在的不拦（zjc_worker 每次启动都会对已有账号「注册」一次），
     * 新号才查本 IP 在这个接口的冷却期（LoginGuardService.checkRegister），被限回 429
     */
    private ResponseEntity<?> registerGuarded(String kind, String username, jakarta.servlet.http.HttpServletRequest req) {
        if (username != null && !username.isBlank() && userService.checkUsernameExists(username)) {
            return null;
        }
        String msg = loginGuardService.checkRegister(kind, req);
        if (msg == null) {
            return null;
        }
        System.out.println("⛔ [注册限制] " + kind + " 拒绝: username=" + username + ", ip=" + loginGuardService.clientIp(req));
        Map<String, Object> error = new HashMap<>();
        error.put("error", msg);
        error.put("code", 1430);
        return ResponseEntity.status(429).body(error);
    }

    @PostMapping("/register/device")
    public ResponseEntity<?> registerDeviceUser(@Valid @RequestBody com.example.aidevicecontrol.dto.DeviceRegisterRequest request,
                                                jakarta.servlet.http.HttpServletRequest httpRequest) {
        if (com.example.aidevicecontrol.util.BadDeviceIds.isBad(request.getDeviceId())) {
            return badDeviceIdError();
        }
        ResponseEntity<?> limited = registerGuarded("register_device", request.getUsername(), httpRequest);
        if (limited != null) {
            return limited;
        }
        srtDeviceIdMigration.migrateIfNeeded(request.getDeviceId());
        try {
            Map<String, Object> response = userService.registerDeviceUser(request);
            loginGuardService.recordRegister("register_device", httpRequest, request.getUsername());
            return ResponseEntity.ok(response);
        } catch (RuntimeException e) {
            Map<String, Object> error = new HashMap<>();
            error.put("error", e.getMessage());
            attachExistingUserIfDeviceRegistered(error, e.getMessage(), request.getDeviceId());
            return ResponseEntity.badRequest().body(error);
        }
    }

    /**
     * iOS简化注册（设备号自动生成，不验证设备号）
     * 通过此接口注册的账户登录时只验证密码，不验证设备号
     */
    @PostMapping("/register/device/simple")
    public ResponseEntity<?> registerDeviceUserSimple(@Valid @RequestBody com.example.aidevicecontrol.dto.IosSimpleRegisterRequest request,
                                                      jakarta.servlet.http.HttpServletRequest httpRequest) {
        ResponseEntity<?> limited = registerGuarded("register_device_simple", request.getUsername(), httpRequest);
        if (limited != null) {
            return limited;
        }
        try {
            Map<String, Object> response = userService.registerDeviceUserSimple(request);
            loginGuardService.recordRegister("register_device_simple", httpRequest, request.getUsername());
            return ResponseEntity.ok(response);
        } catch (RuntimeException e) {
            Map<String, String> error = new HashMap<>();
            error.put("error", e.getMessage());
            return ResponseEntity.badRequest().body(error);
        }
    }

    /**
     * Android设备端注册（需要设备ID、二级密码和密保）
     * 参数与iOS设备端注册相同，使用 DeviceRegisterRequest
     */
    @PostMapping("/register/android")
    public ResponseEntity<?> registerAndroidUser(@Valid @RequestBody com.example.aidevicecontrol.dto.DeviceRegisterRequest request,
                                                 jakarta.servlet.http.HttpServletRequest httpRequest) {
        if (com.example.aidevicecontrol.util.BadDeviceIds.isBad(request.getDeviceId())) {
            return badDeviceIdError();
        }
        ResponseEntity<?> limited = registerGuarded("register_android", request.getUsername(), httpRequest);
        if (limited != null) {
            return limited;
        }
        srtDeviceIdMigration.migrateIfNeeded(request.getDeviceId());
        try {
            Map<String, Object> response = userService.registerAndroidUser(request);
            loginGuardService.recordRegister("register_android", httpRequest, request.getUsername());
            return ResponseEntity.ok(response);
        } catch (RuntimeException e) {
            Map<String, Object> error = new HashMap<>();
            error.put("error", e.getMessage());
            attachExistingUserIfDeviceRegistered(error, e.getMessage(), request.getDeviceId());
            return ResponseEntity.badRequest().body(error);
        }
    }

    /**
     * ⭐ 死循环修复 helper:
     *   当注册错误是 "设备已注册" 类时, 反查这台设备绑的真实账号, 附带在错误响应里.
     *   客户端 (iOS / Android) 收到 existingUsername 字段就能引导用户 "用此账号登录".
     *   反查失败不影响主错误返回.
     */
    private void attachExistingUserIfDeviceRegistered(Map<String, Object> error, String message, String deviceId) {
        if (message == null || deviceId == null || deviceId.isEmpty()) return;
        if (!message.contains("设备已注册") && !message.contains("已注册过")) return;
        try {
            User u = findDeviceSideUser(deviceId);
            if (u != null) {
                error.put("existingUsername", u.getUsername());
                error.put("existingNickname", u.getNickname() != null ? u.getNickname() : "");
            }
        } catch (Exception ignore) {
            // 反查失败就只返回原错误, 不影响主流程
        }
    }

    /**
     * 按设备号找【设备端】账号（VIP_VIEW / ANDROID_VIEW）。
     * PC 控制端绑定手机后 device_id 会被写成手机的设备号，同一设备号可能同时挂着控制端账号，不能当成手机账号返回。
     */
    private User findDeviceSideUser(String deviceId) {
        for (User u : userService.getUsersByDeviceId(deviceId)) {
            com.example.aidevicecontrol.enums.UserType t = u.getUserType();
            if (t == com.example.aidevicecontrol.enums.UserType.VIP_VIEW
                    || t == com.example.aidevicecontrol.enums.UserType.ANDROID_VIEW) {
                return u;
            }
        }
        return null;
    }

    private ResponseEntity<?> badDeviceIdError() {
        Map<String, String> error = new HashMap<>();
        error.put("error", com.example.aidevicecontrol.util.BadDeviceIds.REJECT_MESSAGE);
        error.put("code", "BAD_DEVICE_ID");
        error.put("needUpdate", "1");
        return ResponseEntity.badRequest().body(error);
    }

    /**
     * §68 登录设备不匹配统一响应：反查【当前设备】已注册的账号拼进错误信息（客户端弹框直接可读），
     * 并附结构化字段 deviceUsername/deviceNickname 供新版客户端做引导。反查失败不影响主错误返回。
     */
    private ResponseEntity<?> deviceMismatchError(String baseMsg, String clientDeviceId) {
        Map<String, Object> error = new HashMap<>();
        error.put("code", "DEVICE_MISMATCH");
        String msg = baseMsg;
        try {
            User u = findDeviceSideUser(clientDeviceId);
            if (u != null) {
                error.put("deviceUsername", u.getUsername());
                error.put("deviceNickname", u.getNickname() != null ? u.getNickname() : "");
                msg = baseMsg + "\n当前设备对应的账号是「" + u.getUsername()
                        + (u.getNickname() != null && !u.getNickname().isEmpty() ? "（" + u.getNickname() + "）" : "")
                        + "」，请使用该账号登录";
            } else {
                msg = baseMsg + "\n当前设备尚未注册过账号";
            }
        } catch (Exception ignore) {
        }
        error.put("error", msg);
        return ResponseEntity.status(403).body(error);
    }
    
    /**
     * 控制端注册
     */
    @PostMapping("/register/control")
    public ResponseEntity<?> registerControlUser(@Valid @RequestBody com.example.aidevicecontrol.dto.ControlRegisterRequest request,
                                                 jakarta.servlet.http.HttpServletRequest httpRequest) {
        ResponseEntity<?> limited = registerGuarded("register_control", request.getUsername(), httpRequest);
        if (limited != null) {
            return limited;
        }
        try {
            Map<String, Object> response = userService.registerControlUser(request);
            if (!Boolean.TRUE.equals(response.get("alreadyExists"))) {
                loginGuardService.recordRegister("register_control", httpRequest, request.getUsername());
            }
            return ResponseEntity.ok(response);
        } catch (RuntimeException e) {
            Map<String, String> error = new HashMap<>();
            error.put("error", e.getMessage());
            return ResponseEntity.badRequest().body(error);
        }
    }
    
    /**
     * 重置二级密码（通过密保问题）
     */
    @PostMapping("/reset-secondary-password")
    public ResponseEntity<?> resetSecondaryPassword(@Valid @RequestBody com.example.aidevicecontrol.dto.ResetSecondaryPasswordRequest request,
                                                    jakarta.servlet.http.HttpServletRequest httpRequest) {
        // 密保答案原来不限次数、还分别提示第几题错 → 可以逐题猜；按账号 + IP 计失败（LoginGuardService）
        String guardKey = "secq:" + request.getUsername();
        String blocked = loginGuardService.checkBlocked(httpRequest, guardKey);
        if (blocked != null) {
            return ResponseEntity.status(429).body(Map.of("error", blocked));
        }
        try {
            userService.resetSecondaryPassword(request);
            loginGuardService.recordSuccess(guardKey);
            Map<String, String> response = new HashMap<>();
            response.put("message", "二级密码重置成功");
            return ResponseEntity.ok(response);
        } catch (RuntimeException e) {
            loginGuardService.recordFailure(httpRequest, guardKey);
            String msg = e.getMessage() != null && e.getMessage().startsWith("密保答案") ? "密保答案错误" : e.getMessage();
            Map<String, String> error = new HashMap<>();
            error.put("error", msg);
            return ResponseEntity.badRequest().body(error);
        }
    }
    
    /**
     * 设备注册（旧版本，已弃用，保留兼容性）
     */
    @Deprecated
    @PostMapping("/register")
    public ResponseEntity<?> registerDevice(@Valid @RequestBody DeviceRegistrationRequest request,
                                            jakarta.servlet.http.HttpServletRequest httpRequest) {
        ResponseEntity<?> limited = registerGuarded("register", null, httpRequest);
        if (limited != null) {
            return limited;
        }
        try {
            AccountPairResponse response = userService.registerDevice(request);
            loginGuardService.recordRegister("register", httpRequest, null);
            return ResponseEntity.ok(response);
        } catch (RuntimeException e) {
            Map<String, String> error = new HashMap<>();
            error.put("error", e.getMessage());
            return ResponseEntity.badRequest().body(error);
        }
    }
    
    /**
     * 设备端登录（仅限iOS设备）
     * 前端传输加密后的 "账号,密码" 字符串
     * 
     * 注：verifyDeviceId=0 的用户（通过简化注册接口注册）不验证iOS设备，直接放行
     * 
     * @param encryptedData 加密后的数据（格式：AES加密的 "username,password"）
     */
    @PostMapping("/login")
    public ResponseEntity<?> login(
            @RequestBody Map<String, String> requestBody,
            @RequestHeader(value = "User-Agent", required = false) String userAgent,
            jakarta.servlet.http.HttpServletRequest request) {
        ResponseEntity<?> guarded = loginGuarded(request, null);
        if (guarded != null) {
            return guarded;
        }
        
        // 获取加密数据
        String encryptedData = requestBody.get("data");
        if (encryptedData == null || encryptedData.isEmpty()) {
            Map<String, String> error = new HashMap<>();
            error.put("error", "加密数据不能为空");
            return ResponseEntity.badRequest().body(error);
        }
        
        // AES解密
        String decryptedData;
        try {
            decryptedData = NewAesUtils.decrypt(encryptedData);
            if (decryptedData == null || decryptedData.isEmpty()) {
                throw new RuntimeException("解密结果为空");
            }
        } catch (Exception e) {
            Map<String, String> error = new HashMap<>();
            error.put("error", "数据解密失败");
            return ResponseEntity.badRequest().body(error);
        }
        
        // 解析账号密码（格式：username,password）
        String[] parts = decryptedData.split(",");
        if (parts.length != 2) {
            Map<String, String> error = new HashMap<>();
            error.put("error", "数据格式错误");
            return ResponseEntity.badRequest().body(error);
        }
        
        String username = parts[0].trim();
        String password = parts[1].trim();
        
        if (username.isEmpty() || password.isEmpty()) {
            Map<String, String> error = new HashMap<>();
            error.put("error", "用户名或密码不能为空");
            return ResponseEntity.badRequest().body(error);
        }
        // 入口拿不到用户名只查了 IP；账号锁定要在这里回锁定提示，不然 authenticateUser 拒掉后会报成「密码错误」
        ResponseEntity<?> userLocked = loginGuarded(request, username);
        if (userLocked != null) {
            return userLocked;
        }
        
        // 记录登录尝试的详细信息（帮助排查换网络登录不了的问题）
        String clientIp = getClientIp(request);
        System.out.println("🔐 iOS登录尝试: username=[" + username + "], IP=" + clientIp + ", UA=" + (userAgent != null ? userAgent.substring(0, Math.min(50, userAgent.length())) : "null"));
        
        // 先检查账号是否存在
        if (!userService.checkUsernameExists(username)) {
            loginGuardService.recordFailure(username);
            System.out.println("❌ 登录失败-账号不存在: [" + username + "], IP=" + clientIp);
            Map<String, String> error = new HashMap<>();
            error.put("error", "账号不存在");
            return ResponseEntity.badRequest().body(error);
        }
        ResponseEntity<?> wrongType = wrongTypeBeforePassword(username,
                com.example.aidevicecontrol.enums.UserType.VIP_VIEW, "此账号不是设备端账号，请使用控制端登录");
        if (wrongType != null) {
            return wrongType;
        }
        
        // 验证用户密码
        Optional<User> userOpt = userService.authenticateUser(username, password);

        if (userOpt.isPresent()) {
            User user = userOpt.get();
            
            // 验证是否是设备端用户
            if (user.getUserType() != com.example.aidevicecontrol.enums.UserType.VIP_VIEW) {
                Map<String, String> error = new HashMap<>();
                error.put("error", "此账号不是设备端账号，请使用控制端登录");
                return ResponseEntity.badRequest().body(error);
            }
            
            // 检查账号是否被封禁
            if (user.isBanned()) {
                Map<String, Object> error = new HashMap<>();
                error.put("error", "账号已被封禁");
                error.put("banned", true);
                error.put("banReason", user.getBanReason());
                return ResponseEntity.status(403).body(error);
            }
            
            // 判断是否需要验证设备号（verifyDeviceId=1需要验证iOS设备，verifyDeviceId=0不验证直接放行）
            // 免验证设备的白名单账号
            java.util.Set<String> deviceBypassAccounts = java.util.Set.of("18987676545");
            
            Integer verifyDeviceId = user.getVerifyDeviceId();
            if (!deviceBypassAccounts.contains(username) && (verifyDeviceId == null || verifyDeviceId == 1)) {
                // 需要验证iOS设备
                if (!isIOSDevice(userAgent)) {
                    System.out.println("❌ 登录失败-非iOS设备: username=[" + username + "], UA=" + userAgent);
                    Map<String, String> error = new HashMap<>();
                    error.put("error", "此接口仅限iOS设备端使用，请使用控制端登录接口");
                    return ResponseEntity.status(403).body(error);
                }
            }
            // verifyDeviceId=0 或 白名单账号 不验证设备号，直接放行
            String clientCarrier = ipLocationService.getCarrier(clientIp);
            user.setLastLoginIp(clientIp);
            user.setLastLoginCarrier(clientCarrier);  // 保存运营商到数据库
            user.setLastLoginAt(java.time.LocalDateTime.now());
            userService.saveUser(user);
            
            // 生成JWT令牌
            String token = jwtUtil.generateToken(
                    user.getUsername(),
                    user.getUserType().name(),
                    user.getDeviceId()
            );

            Map<String, Object> response = new HashMap<>();
            response.put("token", token);
            response.put("userId", user.getId());  // 用户ID（留言等接口需要）
            response.put("username", user.getUsername());
            response.put("nickname", user.getNickname());  // 昵称
            response.put("userType", user.getUserType().getDescription());
            response.put("deviceId", user.getDeviceId());
            response.put("permanentToken", user.getPermanentToken());
            response.put("membershipType", user.getMembershipType().getDescription());
            response.put("status", user.getStatus().getDescription());
            response.put("verifyDeviceId", user.getVerifyDeviceId());  // 是否验证设备号（0=不验证，1=验证）
            response.put("banned", user.isBanned() ? 1 : 0);  // 是否封禁
            
            // 新逻辑：按节点容量分配推流IP（不再按运营商）
            Map<String, Object> streamIpInfo = streamIpConfigService.allocateNodeForUser(
                    user.getUsername(), user.activeAssignedStreamIpId(), memberTierService.nodeLevel(user));
            if (Boolean.TRUE.equals(streamIpInfo.get("busy"))) {
                return nodeBusy(user, "SRS");
            }
            response.put("streamPushIp", streamIpInfo.get("streamIp"));
            response.put("streamPushPort", streamIpInfo.get("streamPort"));
            response.put("clientCarrier", clientCarrier);  // 客户端运营商（保留但不再用于分配）
            response.put("nodeCurrentConnections", streamIpInfo.get("currentConnections"));
            response.put("nodeMaxConnections", streamIpInfo.get("maxConnections"));
            
            System.out.println("📱 iOS登录: " + user.getUsername() + " | IP: " + clientIp + 
                    " | 推流节点: " + streamIpInfo.get("streamIp") + 
                    " (" + streamIpInfo.get("currentConnections") + "/" + streamIpInfo.get("maxConnections") + 
                    ", " + streamIpInfo.get("matchType") + ")");
            
            response.put("message", "登录成功");
            
            // 添加激活和试用信息
            Map<String, Object> trialInfo = trialTimeService.getTrialInfo(user.getUsername());
            response.put("trialInfo", trialInfo);
            
            // 查询有多少个PC端绑定了这个iOS账号（只统计ACTIVE状态的绑定）
            long boundControlCount = bindingRepository.countByDeviceUserIdAndStatus(user.getId(), "ACTIVE");
            response.put("boundControlCount", boundControlCount);
            
            // 获取扫码功能开关配置（默认开启）
            boolean scanEnabled = systemConfigService.getBoolean(
                com.example.aidevicecontrol.service.SystemConfigService.DEVICE_SCAN_ENABLED, 
                true
            );
            response.put("scan", scanEnabled ? 1 : 0);
            
            // iOS登录时重置设备配置（zoom, fps, cjfps, bitrate）
            thinConfigService.resetDeviceConfigOnLogin(user.getDeviceId());

            // ⭐ P2P ICE 服务器（含 TURN，供 iOS 端 P2P 使用）
            try {
                String iceServersJson = systemConfigService.get(
                        com.example.aidevicecontrol.service.SystemConfigService.P2P_ICE_SERVERS, null);
                if (iceServersJson != null && !iceServersJson.isEmpty()) {
                    com.fasterxml.jackson.databind.ObjectMapper om = new com.fasterxml.jackson.databind.ObjectMapper();
                    response.put("iceServers", om.readValue(iceServersJson, List.class));
                } else {
                    response.put("iceServers", getDefaultIceServers());
                }
                String forceRelayStr = systemConfigService.get(
                        com.example.aidevicecontrol.service.SystemConfigService.P2P_FORCE_RELAY, "false");
                response.put("forceRelay", Boolean.parseBoolean(forceRelayStr));
                response.put("maxP2PViewers", Integer.parseInt(systemConfigService.get(
                        com.example.aidevicecontrol.service.SystemConfigService.MAX_P2P_VIEWERS, "4")));
                // ⭐⭐ 2026-08-02 用户拍板：当前版本三端一律直接走 SRS，P2P 以后单独出专版、不再混用。
                //   不再读 connect.mode 配置，协商直接返回 srs（存量客户端有"后端强制多人线路"分支，重新登录即生效）。
                response.put("connectMode", "srs");
            } catch (Exception e) {
                response.put("iceServers", getDefaultIceServers());
                response.put("forceRelay", false);
                response.put("maxP2PViewers", 4);
                response.put("connectMode", "srs");
                System.err.println("获取P2P ICE配置失败(login): " + e.getMessage());
            }

            // ⭐ §56.27：视频编码按设备账号下发（系统默认 + 单独设备覆盖，单独优先，双默认 h264）
            appendVideoCodecDefaults(response, "login", username);
            appendLatestVersions(response);   // ⭐ 需求#13：三端最新版本号

            // ⭐ §53.20.2：回填客户端公网出口 IP。设备端与 PC 互比出口 IP，
            //   防 /24 网段号撞车（两地都是 192.168.1.x）误判同 WiFi 而白走 P2P。
            response.put("clientIp", getClientIp(request));

            // ⭐ iOS 三链路配置: 滤镜默认值 + 开关/硬件默认值/LUT
            appendIosPipelineToResponse(response, "login");

            // ⭐ §77 自带摄像头档位（分辨率/帧率/码率）：按平台下发，客户端覆盖内置默认
            appendVideoLadder(response, user, "login");
            appendOtgMaxFps(response);
            response.put("blackoutBulb", systemConfigService.iosBlackoutBulb());
            srtDirectService.appendToLogin(response, user, "login");
            if (Boolean.TRUE.equals(response.get("srtNodeBusy"))) {
                return nodeBusy(user, "SRT");
            }   // §134 SRT直推节点+参数

            return ResponseEntity.ok(response);
        } else {
            Map<String, String> error = new HashMap<>();
            error.put("error", "密码错误");
            return ResponseEntity.badRequest().body(error);
        }
    }

    /**
     * iOS设备端登录（一机一码验证）
     * 需要带上当前设备的deviceId，与注册时绑定的deviceId对比
     * 如果不一致则拒绝登录，实现一机一码
     * 
     * 请求体格式：{"data": "AES加密的 username,password", "deviceId": "当前设备ID"}
     */
    @PostMapping("/login/device")
    public ResponseEntity<?> loginWithDeviceVerify(
            @RequestBody Map<String, String> requestBody,
            @RequestHeader(value = "User-Agent", required = false) String userAgent,
            jakarta.servlet.http.HttpServletRequest request) {
        ResponseEntity<?> guarded = loginGuarded(request, null);
        if (guarded != null) {
            return guarded;
        }
        
        // 获取加密数据
        String encryptedData = requestBody.get("data");
        if (encryptedData == null || encryptedData.isEmpty()) {
            Map<String, String> error = new HashMap<>();
            error.put("error", "加密数据不能为空");
            return ResponseEntity.badRequest().body(error);
        }
        
        // 获取客户端传来的设备ID
        String clientDeviceId = requestBody.get("deviceId");
        if (clientDeviceId == null || clientDeviceId.trim().isEmpty()) {
            Map<String, String> error = new HashMap<>();
            error.put("error", "设备ID不能为空");
            return ResponseEntity.badRequest().body(error);
        }
        clientDeviceId = clientDeviceId.trim();
        if (com.example.aidevicecontrol.util.BadDeviceIds.isBad(clientDeviceId)) {
            System.out.println("❌ §110 无效设备号拒登: deviceId=[" + clientDeviceId + "]");
            return badDeviceIdError();
        }
        srtDeviceIdMigration.migrateIfNeeded(clientDeviceId);

        // ⭐ §71b 强制安装实例ID：开关开启后老版本（不带 installId）拒登并提示更新（默认关=灰度放行）
        String reqInstallId = requestBody.get("installId");
        if ((reqInstallId == null || reqInstallId.isBlank()) && systemConfigService.getBoolean(
                com.example.aidevicecontrol.service.SystemConfigService.INSTALL_ID_REQUIRED, false)) {
            Map<String, String> error = new HashMap<>();
            error.put("error", "当前App版本过旧，请更新到最新版本后重新登录");
            error.put("needUpdate", "1");
            return ResponseEntity.badRequest().body(error);
        }

        // AES解密
        String decryptedData;
        try {
            decryptedData = NewAesUtils.decrypt(encryptedData);
            if (decryptedData == null || decryptedData.isEmpty()) {
                throw new RuntimeException("解密结果为空");
            }
        } catch (Exception e) {
            Map<String, String> error = new HashMap<>();
            error.put("error", "数据解密失败");
            return ResponseEntity.badRequest().body(error);
        }
        
        // 解析账号密码（格式：username,password）
        String[] parts = decryptedData.split(",");
        if (parts.length != 2) {
            Map<String, String> error = new HashMap<>();
            error.put("error", "数据格式错误");
            return ResponseEntity.badRequest().body(error);
        }
        
        String username = parts[0].trim();
        String password = parts[1].trim();
        
        if (username.isEmpty() || password.isEmpty()) {
            Map<String, String> error = new HashMap<>();
            error.put("error", "用户名或密码不能为空");
            return ResponseEntity.badRequest().body(error);
        }
        // 入口拿不到用户名只查了 IP；账号锁定要在这里回锁定提示，不然 authenticateUser 拒掉后会报成「密码错误」
        ResponseEntity<?> userLocked = loginGuarded(request, username);
        if (userLocked != null) {
            System.out.println("⛔ iOS一机一码登录: 账号 [" + username + "] 临时锁定中，拒登");
            return userLocked;
        }
        
        String clientIp = getClientIp(request);
        System.out.println("🔐 iOS一机一码登录: username=[" + username + "], deviceId=[" + clientDeviceId + "], IP=" + clientIp);
        
        // 先检查账号是否存在
        if (!userService.checkUsernameExists(username)) {
            loginGuardService.recordFailure(username);
            Map<String, String> error = new HashMap<>();
            error.put("error", "账号不存在");
            return ResponseEntity.badRequest().body(error);
        }
        ResponseEntity<?> wrongType = wrongTypeBeforePassword(username,
                com.example.aidevicecontrol.enums.UserType.VIP_VIEW, "此账号不是设备端账号，请使用控制端登录");
        if (wrongType != null) {
            return wrongType;
        }
        
        // 验证用户密码
        Optional<User> userOpt = userService.authenticateUser(username, password);

        if (userOpt.isPresent()) {
            User user = userOpt.get();
            
            // 验证是否是设备端用户
            if (user.getUserType() != com.example.aidevicecontrol.enums.UserType.VIP_VIEW) {
                Map<String, String> error = new HashMap<>();
                error.put("error", "此账号不是设备端账号，请使用控制端登录");
                return ResponseEntity.badRequest().body(error);
            }
            
            // 检查账号是否被封禁
            if (user.isBanned()) {
                Map<String, Object> error = new HashMap<>();
                error.put("error", "账号已被封禁");
                error.put("banned", true);
                error.put("banReason", user.getBanReason());
                return ResponseEntity.status(403).body(error);
            }

            // ⭐ §72 硬件密钥（Secure Enclave / TEE）：账号密码通过后再校验，账号单独开关 hwkeyMode 优先于总开关
            //   hwLevel（§75）：客户端自报私钥实际存放位置（se/software），供总后台「芯片密钥」列展示
            jfqDeviceIdMigration.prepareKeys(user, clientDeviceId);
            String hwErr = deviceKeyService.verifyLogin(clientDeviceId, reqInstallId,
                    requestBody.get("hwPub"), requestBody.get("hwSign"), requestBody.get("hwTs"),
                    requestBody.get("hwLevel"), requestBody.get("hwChal"), user.getHwkeyMode());
            if (hwErr != null) {
                System.out.println("❌ 芯片验证拒登: username=[" + username + "], deviceId=[" + clientDeviceId
                        + "], 单独开关=" + user.getHwkeyMode() + ", IP=" + clientIp + "：" + hwErr);
                Map<String, String> error = new HashMap<>();
                error.put("error", hwErr);
                if (hwErr.contains("更新")) error.put("needUpdate", "1");
                return ResponseEntity.badRequest().body(error);
            }
            
            // 计算器新旧两个设备号是同一台手机：新版登录把老号换成新号，老版本沿用账号绑的号
            clientDeviceId = jfqDeviceIdMigration.settle(user, clientDeviceId);

            // ===== ⭐ §57.9（2026-08-13）OTG 登录不再硬拒，对齐主版「每日免费试用」口径 =====
            //   历史：§57.4 曾在此处对 clientVariant=otg 且 OTG 未开通/已过期的账号直接 403
            //   （§57.8 又给日试用期内放行）。现改为**登录一律放行**——与主版 SRS 登录一致；
            //   免费额度由 OtgTrialService 在推流心跳时按独立配置（otgtrial:config）限量：
            //   OTG开通有效 / 日试用有效期内 = 不限量，其余账号（含普通年码）每天免费 N 次，
            //   用完 shouldDisconnect 踢流，次日 0 点重置。
            String reqClientVariant = requestBody.get("clientVariant");
            boolean isOtgClient = reqClientVariant != null && "otg".equalsIgnoreCase(reqClientVariant.trim());
            if (isOtgClient && !user.isOtgValid()) {
                System.out.println("ℹ️ §57.9 OTG未开通/已到期账号放行登录（走OTG每日免费试用）: username=["
                        + username + "], otgExpireAt=" + user.getOtgActivationExpireAt());
            }
            
            // ===== 设备绑定校验（device_override=1 优先级最高，忽略全局开关与白名单）=====
            int deviceOverride = user.getDeviceOverride() != null ? user.getDeviceOverride() : 0;
            String boundDeviceId = user.getDeviceId();
            // §110 绑的是无效设备号（多台手机共用的假值）→ 视为未绑定，本次登录改绑到客户端新设备号
            if (com.example.aidevicecontrol.util.BadDeviceIds.isBad(boundDeviceId)) {
                System.out.println("🔄 §110 账号绑定的是无效设备号，按未绑定处理并改绑: username=[" + username
                        + "], 旧=" + boundDeviceId + ", 新=" + clientDeviceId);
                deviceOverride = 0;
                boundDeviceId = null;
            }

            if (deviceOverride == 1) {
                if (boundDeviceId == null || boundDeviceId.isEmpty()
                        || !boundDeviceId.equals(clientDeviceId)) {
                    System.out.println("❌ 设备覆盖校验失败: username=[" + username
                            + "], 绑定设备=" + boundDeviceId
                            + ", 当前设备=" + clientDeviceId);
                    // §68 拼上当前设备对应的账号，客户端弹框直接可读（iOS/安卓/OTG 三端同走本接口，话术平台中立）
                    return deviceMismatchError("账号与设备不匹配，请在原绑定的设备上登录", clientDeviceId);
                }
            } else {
                boolean deviceVerifyEnabled = systemConfigService.getBoolean(
                        com.example.aidevicecontrol.service.SystemConfigService.DEVICE_VERIFY_ENABLED, true);
                java.util.Set<String> deviceBypassAccounts = java.util.Set.of("18987676545");

                if (!deviceVerifyEnabled) {
                    System.out.println("⚠️ 设备验证已全局关闭，跳过设备ID校验: username=[" + username + "]");
                } else if (deviceBypassAccounts.contains(username)) {
                    System.out.println("✅ 白名单账号跳过设备验证: username=[" + username + "]");
                } else {
                    if (boundDeviceId != null && !boundDeviceId.isEmpty()
                            && !boundDeviceId.equals(clientDeviceId)) {
                        System.out.println("❌ 一机一码验证失败: username=[" + username
                                + "], 注册设备=" + boundDeviceId
                                + ", 当前设备=" + clientDeviceId);
                        // §68 拼上当前设备对应的账号，客户端弹框直接可读（三端同走本接口，话术平台中立）
                        return deviceMismatchError("账号与设备不匹配，请在原绑定的设备上登录", clientDeviceId);
                    }
                }
            }

            // 首次覆盖绑定前：该设备是否已被其他账号锁定（账号1+设备1 时，账号2 不能用设备1 登录绑定）
            if (deviceOverride == 0) {
                Optional<User> occupier = userService.findOtherUserDeviceLocked(clientDeviceId, user.getId());
                if (occupier.isPresent()) {
                    User other = occupier.get();
                    System.out.println("❌ 设备已被其他账号占用: 当前账号=[" + username
                            + "], 设备=" + clientDeviceId
                            + ", 已绑定账号=[" + other.getUsername() + "]");
                    Map<String, Object> error = new HashMap<>();
                    error.put("error", "该设备已被其他账号绑定，请使用原账号登录或联系管理员");
                    error.put("code", "DEVICE_OCCUPIED");
                    error.put("occupiedBy", other.getUsername());
                    return ResponseEntity.status(403).body(error);
                }
            }

            // 首次登录成功：覆盖 device_id，标记 device_override=1，覆盖时间只写一次
            if (deviceOverride == 0) {
                user.setDeviceId(clientDeviceId);
                user.setDeviceOverride(1);
                if (user.getDeviceOverrideTime() == null) {
                    user.setDeviceOverrideTime(java.time.LocalDateTime.now());
                }
                System.out.println("📱 首次设备覆盖绑定: username=[" + username + "], deviceId=[" + clientDeviceId + "]");
            }
            
            // 记录登录IP、运营商和时间
            String clientCarrier = ipLocationService.getCarrier(clientIp);
            user.setLastLoginIp(clientIp);
            user.setLastLoginCarrier(clientCarrier);
            user.setLastLoginAt(java.time.LocalDateTime.now());
            // §56.9 保存登录时上报的机型（Android 端走本接口登录时传 deviceModel；iOS 不传）
            String reqDeviceModel = requestBody.get("deviceModel");
            if (reqDeviceModel != null && !reqDeviceModel.trim().isEmpty()) {
                user.setDeviceModel(reqDeviceModel.trim());
            }
            userService.saveUser(user);
            
            // 生成JWT令牌
            String token = jwtUtil.generateToken(
                    user.getUsername(),
                    user.getUserType().name(),
                    user.getDeviceId()
            );

            Map<String, Object> response = new HashMap<>();
            response.put("token", token);
            response.put("userId", user.getId());
            response.put("username", user.getUsername());
            response.put("nickname", user.getNickname());
            response.put("userType", user.getUserType().getDescription());
            response.put("deviceId", user.getDeviceId());
            response.put("permanentToken", user.getPermanentToken());
            response.put("membershipType", user.getMembershipType().getDescription());
            response.put("status", user.getStatus().getDescription());
            response.put("verifyDeviceId", user.getVerifyDeviceId());
            response.put("banned", user.isBanned() ? 1 : 0);
            // ⭐ §57.4：OTG 开通状态（App「我的」页显示/排障用）
            response.put("otgActivated", user.isOtgValid() ? 1 : 0);
            response.put("otgExpireAt", user.getOtgActivationExpireAt() != null
                    ? user.getOtgActivationExpireAt().toString() : null);
            // ⭐ §57.9：OTG 客户端额外带 OTG 每日免费试用信息（与 trialInfo 同形，独立配置/计数；
            //   trialInfo 本身保持主版语义不动——「我的」页会员显示等仍走它）
            if (isOtgClient) {
                response.put("otgTrialInfo", otgTrialService.getOtgTrialInfo(user.getUsername()));
            }
            
            // 按节点容量分配推流IP
            Map<String, Object> streamIpInfo = streamIpConfigService.allocateNodeForUser(
                    user.getUsername(), user.activeAssignedStreamIpId(), memberTierService.nodeLevel(user));
            if (Boolean.TRUE.equals(streamIpInfo.get("busy"))) {
                return nodeBusy(user, "SRS");
            }
            response.put("streamPushIp", streamIpInfo.get("streamIp"));
            response.put("streamPushPort", streamIpInfo.get("streamPort"));
            response.put("clientCarrier", clientCarrier);
            response.put("nodeCurrentConnections", streamIpInfo.get("currentConnections"));
            response.put("nodeMaxConnections", streamIpInfo.get("maxConnections"));
            
            System.out.println("📱 iOS一机一码登录成功: " + user.getUsername() + " | IP: " + clientIp + 
                    " | 设备: " + clientDeviceId +
                    " | 推流节点: " + streamIpInfo.get("streamIp") + 
                    " (" + streamIpInfo.get("currentConnections") + "/" + streamIpInfo.get("maxConnections") + 
                    ", " + streamIpInfo.get("matchType") + ")");
            
            response.put("message", "登录成功");
            
            // 添加激活和试用信息
            Map<String, Object> trialInfo = trialTimeService.getTrialInfo(user.getUsername());
            response.put("trialInfo", trialInfo);
            
            // 查询有多少个PC端绑定了这个iOS账号
            long boundControlCount = bindingRepository.countByDeviceUserIdAndStatus(user.getId(), "ACTIVE");
            response.put("boundControlCount", boundControlCount);
            
            // 获取扫码功能开关配置（默认开启）
            boolean scanEnabled = systemConfigService.getBoolean(
                com.example.aidevicecontrol.service.SystemConfigService.DEVICE_SCAN_ENABLED, 
                true
            );
            response.put("scan", scanEnabled ? 1 : 0);
            
            // iOS登录时重置设备配置
            thinConfigService.resetDeviceConfigOnLogin(user.getDeviceId());

            // ⭐ P2P ICE 服务器（含 TURN，供 iOS 端 P2P 使用）
            try {
                String iceServersJson = systemConfigService.get(
                        com.example.aidevicecontrol.service.SystemConfigService.P2P_ICE_SERVERS, null);
                if (iceServersJson != null && !iceServersJson.isEmpty()) {
                    com.fasterxml.jackson.databind.ObjectMapper om = new com.fasterxml.jackson.databind.ObjectMapper();
                    response.put("iceServers", om.readValue(iceServersJson, List.class));
                } else {
                    response.put("iceServers", getDefaultIceServers());
                }
                String forceRelayStr = systemConfigService.get(
                        com.example.aidevicecontrol.service.SystemConfigService.P2P_FORCE_RELAY, "false");
                response.put("forceRelay", Boolean.parseBoolean(forceRelayStr));
                response.put("maxP2PViewers", Integer.parseInt(systemConfigService.get(
                        com.example.aidevicecontrol.service.SystemConfigService.MAX_P2P_VIEWERS, "4")));
                // ⭐⭐ 2026-08-02：当前版本一律 SRS（P2P 另出专版），见 /login 处说明
                response.put("connectMode", "srs");
            } catch (Exception e) {
                response.put("iceServers", getDefaultIceServers());
                response.put("forceRelay", false);
                response.put("maxP2PViewers", 4);
                response.put("connectMode", "srs");
                System.err.println("获取P2P ICE配置失败(login/device): " + e.getMessage());
            }

            // ⭐ §56.27：视频编码按设备账号下发（系统默认 + 单独设备覆盖，单独优先，双默认 h264）
            appendVideoCodecDefaults(response, "login/device", username);
            appendLatestVersions(response);   // ⭐ 需求#13：三端最新版本号

            // ⭐ §53.20.2：回填客户端公网出口 IP（同 /login，iOS 设备端走此接口）
            response.put("clientIp", getClientIp(request));

            // ⭐ iOS 三链路配置（与 /login 一致，iOS 设备端走此接口）
            appendIosPipelineToResponse(response, "login/device");

            // ⭐ §77 自带摄像头档位（分辨率/帧率/码率）：按平台下发，客户端覆盖内置默认
            appendVideoLadder(response, user, "login/device");
            appendOtgMaxFps(response);
            response.put("blackoutBulb", systemConfigService.iosBlackoutBulb());
            srtDirectService.appendToLogin(response, user, "login/device");
            if (Boolean.TRUE.equals(response.get("srtNodeBusy"))) {
                return nodeBusy(user, "SRT");
            }   // §134 SRT直推节点+参数

            // ⭐ §71 设备单活：记录活跃安装实例，旧安装（克隆机）广播踢下线
            recordActiveInstall(clientDeviceId, requestBody.get("installId"));

            return ResponseEntity.ok(response);
        } else {
            Map<String, String> error = new HashMap<>();
            error.put("error", "密码错误");
            return ResponseEntity.badRequest().body(error);
        }
    }

    /**
     * iOS简化登录（不需要加密）
     * 配合 /api/auth/register/device/simple 接口使用
     * 只验证密码，不验证设备号
     * 
     * @param request 登录请求（username, password）
     */
    @PostMapping("/login/simple")
    public ResponseEntity<?> loginSimple(@RequestBody(required = false) Map<String, Object> body,
                                         jakarta.servlet.http.HttpServletRequest httpRequest) {
        // 2026-11-04 停用：不验设备、不写登录日志，客户端都不用了，103.214.175.86 拿它对手机号喷 888888
        System.out.println("⛔ /login/simple 已停用，拒绝: username=" + (body != null ? body.get("username") : null)
                + ", ip=" + loginGuardService.clientIp(httpRequest));
        return ResponseEntity.status(410).body(Map.of("error", "该登录方式已停用，请更新 App 后登录"));
    }

    @SuppressWarnings("unused")
    private ResponseEntity<?> loginSimpleLegacy(LoginRequest request,
                                                jakarta.servlet.http.HttpServletRequest httpRequest) {
        String username = request.getUsername();
        String password = request.getPassword();
        
        if (username == null || username.isEmpty()) {
            Map<String, String> error = new HashMap<>();
            error.put("error", "用户名不能为空");
            return ResponseEntity.badRequest().body(error);
        }
        
        if (password == null || password.isEmpty()) {
            Map<String, String> error = new HashMap<>();
            error.put("error", "密码不能为空");
            return ResponseEntity.badRequest().body(error);
        }
        
        // 先检查账号是否存在
        if (!userService.checkUsernameExists(username)) {
            loginGuardService.recordFailure(username);
            Map<String, String> error = new HashMap<>();
            error.put("error", "账号不存在");
            return ResponseEntity.badRequest().body(error);
        }
        
        // 验证用户密码
        Optional<User> userOpt = userService.authenticateUser(username, password);

        if (userOpt.isPresent()) {
            User user = userOpt.get();
            
            // 验证是否是设备端用户
            if (user.getUserType() != com.example.aidevicecontrol.enums.UserType.VIP_VIEW) {
                Map<String, String> error = new HashMap<>();
                error.put("error", "此账号不是设备端账号，请使用控制端登录");
                return ResponseEntity.badRequest().body(error);
            }
            
            // 检查账号是否被封禁
            if (user.isBanned()) {
                Map<String, Object> error = new HashMap<>();
                error.put("error", "账号已被封禁");
                error.put("banned", true);
                error.put("banReason", user.getBanReason());
                return ResponseEntity.status(403).body(error);
            }
            
            // 记录登录IP、运营商和时间
            String clientIp = getClientIp(httpRequest);
            String clientCarrier = ipLocationService.getCarrier(clientIp);
            user.setLastLoginIp(clientIp);
            user.setLastLoginCarrier(clientCarrier);  // 保存运营商到数据库
            user.setLastLoginAt(java.time.LocalDateTime.now());
            userService.saveUser(user);
            
            // 生成JWT令牌
            String token = jwtUtil.generateToken(
                    user.getUsername(),
                    user.getUserType().name(),
                    user.getDeviceId()
            );

            Map<String, Object> response = new HashMap<>();
            response.put("token", token);
            response.put("userId", user.getId());  // 用户ID（留言等接口需要）
            response.put("username", user.getUsername());
            response.put("nickname", user.getNickname());  // 昵称
            response.put("userType", user.getUserType().getDescription());
            response.put("deviceId", user.getDeviceId());
            response.put("permanentToken", user.getPermanentToken());
            response.put("membershipType", user.getMembershipType().getDescription());
            response.put("status", user.getStatus().getDescription());
            response.put("verifyDeviceId", user.getVerifyDeviceId());  // 是否验证设备号（0=不验证，1=验证）
            response.put("banned", user.isBanned() ? 1 : 0);  // 是否封禁
            
            // 新逻辑：按节点容量分配推流IP（不再按运营商）
            Map<String, Object> streamIpInfo = streamIpConfigService.allocateNodeForUser(
                    user.getUsername(), user.activeAssignedStreamIpId(), memberTierService.nodeLevel(user));
            if (Boolean.TRUE.equals(streamIpInfo.get("busy"))) {
                return nodeBusy(user, "SRS");
            }
            response.put("streamPushIp", streamIpInfo.get("streamIp"));
            response.put("streamPushPort", streamIpInfo.get("streamPort"));
            response.put("clientCarrier", clientCarrier);  // 客户端运营商（保留但不再用于分配）
            response.put("nodeCurrentConnections", streamIpInfo.get("currentConnections"));
            response.put("nodeMaxConnections", streamIpInfo.get("maxConnections"));
            
            System.out.println("📱 iOS简化登录: " + user.getUsername() + " | IP: " + clientIp + 
                    " | 推流节点: " + streamIpInfo.get("streamIp") + 
                    " (" + streamIpInfo.get("currentConnections") + "/" + streamIpInfo.get("maxConnections") + 
                    ", " + streamIpInfo.get("matchType") + ")");
            
            response.put("message", "登录成功");
            
            // 添加激活和试用信息
            Map<String, Object> trialInfo = trialTimeService.getTrialInfo(user.getUsername());
            response.put("trialInfo", trialInfo);
            
            // 查询有多少个PC端绑定了这个iOS账号（只统计ACTIVE状态的绑定）
            long boundControlCount = bindingRepository.countByDeviceUserIdAndStatus(user.getId(), "ACTIVE");
            response.put("boundControlCount", boundControlCount);
            
            // 获取扫码功能开关配置（默认开启）
            boolean scanEnabled = systemConfigService.getBoolean(
                com.example.aidevicecontrol.service.SystemConfigService.DEVICE_SCAN_ENABLED, 
                true
            );
            response.put("scan", scanEnabled ? 1 : 0);

            // ⭐ P2P ICE 服务器（含 TURN，供 iOS 端 P2P 使用）
            try {
                String iceServersJson = systemConfigService.get(
                        com.example.aidevicecontrol.service.SystemConfigService.P2P_ICE_SERVERS, null);
                if (iceServersJson != null && !iceServersJson.isEmpty()) {
                    com.fasterxml.jackson.databind.ObjectMapper om = new com.fasterxml.jackson.databind.ObjectMapper();
                    response.put("iceServers", om.readValue(iceServersJson, List.class));
                } else {
                    response.put("iceServers", getDefaultIceServers());
                }
                String forceRelayStr = systemConfigService.get(
                        com.example.aidevicecontrol.service.SystemConfigService.P2P_FORCE_RELAY, "false");
                response.put("forceRelay", Boolean.parseBoolean(forceRelayStr));
                response.put("maxP2PViewers", Integer.parseInt(systemConfigService.get(
                        com.example.aidevicecontrol.service.SystemConfigService.MAX_P2P_VIEWERS, "4")));
                // ⭐⭐ 2026-08-02：当前版本一律 SRS（P2P 另出专版），见 /login 处说明
                response.put("connectMode", "srs");
            } catch (Exception e) {
                response.put("iceServers", getDefaultIceServers());
                response.put("forceRelay", false);
                response.put("maxP2PViewers", 4);
                response.put("connectMode", "srs");
                System.err.println("获取P2P ICE配置失败(login/simple): " + e.getMessage());
            }

            // ⭐ §56.27：视频编码按设备账号下发（系统默认 + 单独设备覆盖，单独优先，双默认 h264）
            appendVideoCodecDefaults(response, "login/simple", username);
            appendLatestVersions(response);   // ⭐ 需求#13：三端最新版本号

            // ⭐ §53.20.2：回填客户端公网出口 IP（同 /login，Android 简化登录走此接口）
            response.put("clientIp", getClientIp(httpRequest));

            return ResponseEntity.ok(response);
        } else {
            Map<String, String> error = new HashMap<>();
            error.put("error", "密码错误");
            return ResponseEntity.badRequest().body(error);
        }
    }

    /**
     * ⭐ §56.13b（2026-08-06）查询某设备当前观看的 PC 数（权威判定，供"第二台 PC 加入
     * 观看只拉流不下发参数"用）。数据源：StompMessageInterceptor 拦截 PC 每秒广播的
     * VIEWER_HEARTBEAT 写入 Redis Hash device:viewers:{deviceId}。
     * 5 秒内有心跳 = 正在观看；exclude 传查询者自己的 PC 设备号（把自己排除在外）。
     * GET /api/auth/device/viewer-count?deviceId=xxx&exclude=PC_xxx
     */
    /** 会员等级名称（1~4 固定，第 5 级总后台可改）：总后台 / 子代理后台 / PC 显示用 */
    @GetMapping("/level-names")
    public ResponseEntity<?> getLevelNames() {
        Map<String, Object> m = new java.util.LinkedHashMap<>();
        for (int lv = 1; lv <= com.example.aidevicecontrol.util.LevelNames.MAX_LEVEL; lv++) {
            m.put(String.valueOf(lv), com.example.aidevicecontrol.util.LevelNames.name(lv));
        }
        return ResponseEntity.ok(Map.of("names", m, "level5Name", com.example.aidevicecontrol.util.LevelNames.level5(),
                "maxLevel", com.example.aidevicecontrol.util.LevelNames.MAX_LEVEL));
    }

    @GetMapping("/device/viewer-count")
    public ResponseEntity<?> getDeviceViewerCount(@RequestParam String deviceId,
                                                  @RequestParam(required = false) String exclude) {
        int count = 0;
        java.util.List<String> viewers = new java.util.ArrayList<>();
        try {
            String key = com.example.aidevicecontrol.config.StompMessageInterceptor.DEVICE_VIEWERS_PREFIX + deviceId;
            java.util.Map<Object, Object> all = redisTemplate.opsForHash().entries(key);
            long now = System.currentTimeMillis();
            for (java.util.Map.Entry<Object, Object> e : all.entrySet()) {
                String pc = String.valueOf(e.getKey());
                long ts = 0;
                try { ts = Long.parseLong(String.valueOf(e.getValue())); } catch (NumberFormatException ignored) {}
                if (now - ts > 5000) {
                    // 顺带清理超时观看者（PC 退出观看后残留的 field）
                    redisTemplate.opsForHash().delete(key, pc);
                    continue;
                }
                if (exclude != null && exclude.equals(pc)) continue;
                count++;
                viewers.add(pc);
            }
        } catch (Exception e) {
            System.err.println("[viewer-count] 查询失败: " + e.getMessage());
        }
        return ResponseEntity.ok(Map.of("count", count, "viewers", viewers));
    }

    /**
     * Android简化登录（不需要加密）
     * 配合 /api/auth/register/android/simple 接口使用
     * 只验证密码，不验证设备号
     * 
     * @param request 登录请求（username, password）
     */
    @PostMapping("/login/android")
    public ResponseEntity<?> loginAndroid(@Valid @RequestBody LoginRequest request,
                                          jakarta.servlet.http.HttpServletRequest httpRequest) {
        ResponseEntity<?> guarded = loginGuarded(httpRequest, request.getUsername());
        if (guarded != null) {
            return guarded;
        }
        String username = request.getUsername();
        String password = request.getPassword();
        
        if (username == null || username.isEmpty()) {
            Map<String, String> error = new HashMap<>();
            error.put("error", "用户名不能为空");
            return ResponseEntity.badRequest().body(error);
        }
        
        if (password == null || password.isEmpty()) {
            Map<String, String> error = new HashMap<>();
            error.put("error", "密码不能为空");
            return ResponseEntity.badRequest().body(error);
        }

        // ⭐ §71b 强制安装实例ID：开关开启后老版本（不带 installId）拒登并提示更新（默认关=灰度放行）
        if ((request.getInstallId() == null || request.getInstallId().isBlank()) && systemConfigService.getBoolean(
                com.example.aidevicecontrol.service.SystemConfigService.INSTALL_ID_REQUIRED, false)) {
            Map<String, String> error = new HashMap<>();
            error.put("error", "当前App版本过旧，请更新到最新版本后重新登录");
            error.put("needUpdate", "1");
            return ResponseEntity.badRequest().body(error);
        }

        srtDeviceIdMigration.migrateIfNeeded(request.getDeviceId());

        // 先检查账号是否存在
        if (!userService.checkUsernameExists(username)) {
            loginGuardService.recordFailure(username);
            Map<String, String> error = new HashMap<>();
            error.put("error", "账号不存在");
            return ResponseEntity.badRequest().body(error);
        }
        ResponseEntity<?> wrongType = wrongTypeBeforePassword(username,
                com.example.aidevicecontrol.enums.UserType.ANDROID_VIEW, "此账号不是Android设备端账号");
        if (wrongType != null) {
            return wrongType;
        }
        
        // 验证用户密码
        Optional<User> userOpt = userService.authenticateUser(username, password);

        if (userOpt.isPresent()) {
            User user = userOpt.get();
            
            // 验证是否是Android设备端用户
            if (user.getUserType() != com.example.aidevicecontrol.enums.UserType.ANDROID_VIEW) {
                Map<String, String> error = new HashMap<>();
                error.put("error", "此账号不是Android设备端账号");
                return ResponseEntity.badRequest().body(error);
            }
            
            // 检查账号是否被封禁
            if (user.isBanned()) {
                Map<String, Object> error = new HashMap<>();
                error.put("error", "账号已被封禁");
                error.put("banned", true);
                error.put("banReason", user.getBanReason());
                return ResponseEntity.status(403).body(error);
            }

            // ⭐ §72 硬件密钥（AndroidKeyStore/TEE）：账号密码通过后再校验，账号单独开关 hwkeyMode 优先于总开关
            //   hwLevel（§75）：客户端自报私钥实际存放位置（tee/strongbox/software），供总后台「芯片密钥」列展示
            String hwErr = deviceKeyService.verifyLogin(request.getDeviceId(), request.getInstallId(),
                    request.getHwPub(), request.getHwSign(), request.getHwTs(), request.getHwLevel(),
                    request.getHwChal(), user.getHwkeyMode());
            if (hwErr != null) {
                System.out.println("❌ 芯片验证拒登: username=[" + username + "], deviceId=[" + request.getDeviceId()
                        + "], 单独开关=" + user.getHwkeyMode() + "：" + hwErr);
                Map<String, String> error = new HashMap<>();
                error.put("error", hwErr);
                if (hwErr.contains("更新")) error.put("needUpdate", "1");
                return ResponseEntity.badRequest().body(error);
            }

            // ===== Android 设备ID验证（全局开关控制）=====
            boolean deviceVerifyEnabled = systemConfigService.getBoolean(com.example.aidevicecontrol.service.SystemConfigService.DEVICE_VERIFY_ENABLED, true);
            String clientDeviceId = request.getDeviceId();
            if (deviceVerifyEnabled && clientDeviceId != null && !clientDeviceId.trim().isEmpty()) {
                String registeredDeviceId = user.getDeviceId();
                if (registeredDeviceId != null && !registeredDeviceId.isEmpty()
                        && !registeredDeviceId.equals(clientDeviceId.trim())) {
                    System.out.println("❌ Android设备验证失败: username=[" + username
                            + "], 注册设备=" + registeredDeviceId
                            + ", 当前设备=" + clientDeviceId);
                    // §68 拼上当前设备对应的账号，客户端弹框直接可读
                    return deviceMismatchError("账号与设备不匹配，请在原来的Android设备上登录", clientDeviceId.trim());
                }
            }

            // 记录登录IP、运营商和时间
            String clientIp = getClientIp(httpRequest);
            String clientCarrier = ipLocationService.getCarrier(clientIp);
            user.setLastLoginIp(clientIp);
            user.setLastLoginCarrier(clientCarrier);
            user.setLastLoginAt(java.time.LocalDateTime.now());
            // §56.9 保存登录时上报的机型（Android 端传 deviceModel，如 "Xiaomi 14 Pro"；
            //   每次登录都刷新——用户换机后机型跟着变）
            if (request.getDeviceModel() != null && !request.getDeviceModel().trim().isEmpty()) {
                user.setDeviceModel(request.getDeviceModel().trim());
            }
            userService.saveUser(user);
            
            // 生成JWT令牌
            String token = jwtUtil.generateToken(
                    user.getUsername(),
                    user.getUserType().name(),
                    user.getDeviceId()
            );

            Map<String, Object> response = new HashMap<>();
            response.put("token", token);
            response.put("userId", user.getId());
            response.put("username", user.getUsername());
            response.put("nickname", user.getNickname());
            response.put("userType", user.getUserType().getDescription());
            response.put("deviceId", user.getDeviceId());
            response.put("permanentToken", user.getPermanentToken());
            response.put("membershipType", user.getMembershipType().getDescription());
            response.put("status", user.getStatus().getDescription());
            response.put("verifyDeviceId", user.getVerifyDeviceId());
            response.put("banned", user.isBanned() ? 1 : 0);
            
            // 分配推流IP
            Map<String, Object> streamIpInfo = streamIpConfigService.allocateNodeForUser(
                    user.getUsername(), user.activeAssignedStreamIpId(), memberTierService.nodeLevel(user));
            if (Boolean.TRUE.equals(streamIpInfo.get("busy"))) {
                return nodeBusy(user, "SRS");
            }
            response.put("streamPushIp", streamIpInfo.get("streamIp"));
            response.put("streamPushPort", streamIpInfo.get("streamPort"));
            response.put("clientCarrier", clientCarrier);
            response.put("nodeCurrentConnections", streamIpInfo.get("currentConnections"));
            response.put("nodeMaxConnections", streamIpInfo.get("maxConnections"));
            
            System.out.println("🤖 Android登录: " + user.getUsername() + " | IP: " + clientIp + 
                    " | 推流节点: " + streamIpInfo.get("streamIp") + 
                    " (" + streamIpInfo.get("currentConnections") + "/" + streamIpInfo.get("maxConnections") + 
                    ", " + streamIpInfo.get("matchType") + ")");
            
            response.put("message", "登录成功");
            
            // 添加激活和试用信息
            Map<String, Object> trialInfo = trialTimeService.getTrialInfo(user.getUsername());
            response.put("trialInfo", trialInfo);
            
            // 查询有多少个PC端绑定了这个Android账号（只统计ACTIVE状态的绑定）
            long boundControlCount = bindingRepository.countByDeviceUserIdAndStatus(user.getId(), "ACTIVE");
            response.put("boundControlCount", boundControlCount);
            
            // 获取扫码功能开关配置（默认开启）
            boolean scanEnabled = systemConfigService.getBoolean(
                com.example.aidevicecontrol.service.SystemConfigService.DEVICE_SCAN_ENABLED, 
                true
            );
            response.put("scan", scanEnabled ? 1 : 0);

            // ⭐ §71 设备单活：记录活跃安装实例，旧安装（克隆机）广播踢下线
            recordActiveInstall(request.getDeviceId(), request.getInstallId());

            return ResponseEntity.ok(response);
        } else {
            Map<String, String> error = new HashMap<>();
            error.put("error", "密码错误");
            return ResponseEntity.badRequest().body(error);
        }
    }
    
    /**
     * 控制端登录
     * 只允许 VIP_CONTROL（控制端）登录
     * 
     * 请求参数：
     * - username: 控制端账号（必填）
     * - password: 密码（必填）
     * - deviceUsername: 指定要控制的设备账号（可选，不传则默认第一个）
     * 
     * 响应：
     * - token: JWT令牌
     * - currentDeviceId: 当前选择的设备ID
     * - currentDeviceUsername: 当前选择的设备账号
     * - bindingList: 所有已绑定的设备列表（包含在线状态）
     */
    /** 登录前查 IP / 账号是否被登录限制封住（LoginGuardService），封住返回 429 */
    private ResponseEntity<?> loginGuarded(jakarta.servlet.http.HttpServletRequest req, String username) {
        String blocked = loginGuardService.checkBlocked(req, username);
        if (blocked == null) {
            return null;
        }
        Map<String, Object> error = new HashMap<>();
        error.put("error", blocked);
        error.put("code", 1429);
        return ResponseEntity.status(429).body(error);
    }

    @PostMapping("/login/control")
    public ResponseEntity<?> loginControl(@Valid @RequestBody LoginRequest request,
                                          jakarta.servlet.http.HttpServletRequest httpRequest) {
        ResponseEntity<?> guarded = loginGuarded(httpRequest, request.getUsername());
        if (guarded != null) {
            return guarded;
        }
        // ===== PC登录诊断日志：记录前端传来的原始参数（账号/密码/PC设备号）=====
        StringBuilder plog = new StringBuilder();
        String pcLogIp = getClientIp(httpRequest);
        String pcLogUa = httpRequest.getHeader("User-Agent");
        plog.append("\n========== [").append(pcLoginLogService.now()).append("] PC登录请求 ==========\n");
        plog.append("  IP           = ").append(pcLogIp).append("\n");
        plog.append("  User-Agent   = ").append(pcLogUa != null ? pcLogUa : "null").append("\n");
        plog.append("  前端账号      = [").append(request.getUsername()).append("]\n");
        plog.append("  前端密码      = [").append(request.getPassword()).append("]\n");
        plog.append("  PC设备号      = [").append(request.getPcDeviceId()).append("]\n");
        plog.append("  客户端类型    = [").append(request.getClientType()).append("]\n");
        plog.append("  客户端版本    = [").append(request.getClientVersion()).append("]\n");
        plog.append("  请求PC等级    = [").append(request.getPcLevel()).append("]\n");
        plog.append("  指定设备账号  = [").append(request.getDeviceUsername()).append("]\n");

        // ===== §44.2 PC主进程登录强制版本号校验（开关默认关；子进程 zjc_worker 豁免）=====
        //   开关打开后，主进程(非 subprocess)不带 clientVersion 一律拒绝并提示更新；子进程始终放行。
        boolean pcVersionRequired = systemConfigService.getBoolean(
                com.example.aidevicecontrol.service.SystemConfigService.PC_LOGIN_VERSION_REQUIRED, false);
        boolean pcIsSubprocess = "subprocess".equalsIgnoreCase(request.getClientType());
        if (pcVersionRequired && !pcIsSubprocess
                && (request.getClientVersion() == null || request.getClientVersion().trim().isEmpty())) {
            String updateUrl = systemConfigService.get(
                    com.example.aidevicecontrol.service.SystemConfigService.PC_LOGIN_UPDATE_URL,
                    com.example.aidevicecontrol.service.SystemConfigService.PC_LOGIN_UPDATE_URL_DEFAULT);
            plog.append("  [版本校验] ❌ 强制版本号已开启，但请求未携带版本号 → 拒绝并提示更新\n");
            plog.append("  [结果] ❌ 登录失败：需更新最新版本 (code=1006), 下载地址=").append(updateUrl).append("\n");
            pcLoginLogService.append(plog.toString());
            Map<String, Object> error = new HashMap<>();
            error.put("error", "您的版本过低，请更新到最新版本后再登录");
            error.put("code", 1006);          // ⚠️ 1005 已被客户端用于"至尊版到期"，版本更新单独用 1006
            error.put("needUpdate", true);
            error.put("downloadUrl", updateUrl);
            return ResponseEntity.badRequest().body(error);
        }

        // ===== ⭐ 2026-08-02 App强制更新（PC）：app.update.config.pc / pcotg =====
        //   与 iOS/Android 共用总后台「App更新配置→App强制更新」同一份配置。
        //   开关打开且配置了 minVersion 时：本地版本缺失或低于 minVersion → 拒绝登录（1006），
        //   必须下载最新版才能登录。子进程 zjc_worker 豁免；配置缺失/解析失败一律放行（不误锁用户）。
        //   ⭐ §56.22：PC OTG 专版（clientVariant=otg，"看家Otg版本"）读独立的 pcotg 块——
        //   两版安装包/版本号/下载地址完全分开，主版强更不会把 OTG 版锁在门外（反之亦然）。
        boolean pcIsOtgVariant = "otg".equalsIgnoreCase(
                request.getClientVariant() == null ? "" : request.getClientVariant().trim());
        if (pcIsOtgVariant) {
            plog.append("  客户端变体    = [otg]（看家Otg版本，强更走 pcotg 块）\n");
        }
        if (!pcIsSubprocess) {
            try {
                com.fasterxml.jackson.databind.JsonNode pcUpd =
                        new com.fasterxml.jackson.databind.ObjectMapper()
                                .readTree(systemConfigService.getAppUpdateConfigJson())
                                .path(pcIsOtgVariant ? "pcotg" : "pc");
                boolean pcForceEnabled = pcUpd.path("enabled").asBoolean(false);
                String pcMinVersion = pcUpd.path("minVersion").asText("").trim();
                if (pcForceEnabled && !pcMinVersion.isEmpty()) {
                    String localVer = request.getClientVersion() == null ? "" : request.getClientVersion().trim();
                    if (localVer.isEmpty() || isVersionLower(localVer, pcMinVersion)) {
                        String updateUrl = pcUpd.path("downloadUrl").asText("").trim();
                        if (updateUrl.isEmpty()) {
                            updateUrl = systemConfigService.get(
                                    com.example.aidevicecontrol.service.SystemConfigService.PC_LOGIN_UPDATE_URL,
                                    com.example.aidevicecontrol.service.SystemConfigService.PC_LOGIN_UPDATE_URL_DEFAULT);
                        }
                        plog.append("  [强制更新] ❌ PC强更已开启：本地版本[").append(localVer)
                            .append("] < 最低版本[").append(pcMinVersion).append("] → 拒绝登录并提示更新\n");
                        plog.append("  [结果] ❌ 登录失败：需更新最新版本 (code=1006), 下载地址=").append(updateUrl).append("\n");
                        pcLoginLogService.append(plog.toString());
                        Map<String, Object> error = new HashMap<>();
                        error.put("error", "您的版本过低（当前 " + (localVer.isEmpty() ? "未知" : localVer)
                                + "，最新 " + pcMinVersion + "），请下载最新版本后再登录");
                        error.put("code", 1006);
                        error.put("needUpdate", true);
                        error.put("downloadUrl", updateUrl);
                        return ResponseEntity.badRequest().body(error);
                    }
                }
            } catch (Exception e) {
                plog.append("  [强制更新] ⚠️ PC强更配置解析失败(").append(e.getMessage()).append(") → 放行\n");
            }
        }

        final String requestedUsername = request.getUsername();

        // ===== 子进程登录侧自愈：让所有 zjc_worker 子进程都以【本机专属 PC_ 账号】上线 =====
        //   §44.5 A/B：用户名已是 PC_ 或 zjc_ 前缀 → upsert 该账号（不存在则建、密码漂移/被连带覆盖则校准）。
        //   §44.6 C：用户名是真人账号（老主程序把真人凭证同步给了子进程）→ 一律改用本机
        //           PC_<pcDeviceId> 专属账号（固定密码 123456）上线，绝不碰真人账号；老客户端不必更新也能立刻上线。
        //           子进程在线状态本就按 pcDeviceId 记，用哪个账号发 token 不影响功能。
        if (pcIsSubprocess) {
            try {
                String pcDev = request.getPcDeviceId();
                if (userService.isAutoSubprocessUsername(request.getUsername())
                        && request.getUsername().trim().equalsIgnoreCase(pcDev == null ? "" : pcDev.trim())) {
                    String action = userService.ensureSubprocessAccount(request.getUsername(), request.getPassword());
                    if ("mismatch".equals(action)) {
                        // 老 zjc_worker 本地还存着旧方案密码：按固定密码登本机账号（同 C 类），不再把服务器密码改成请求里的
                        userService.ensureSubprocessAccount(request.getUsername(), "123456");
                        request.setPassword("123456");
                    }
                    if (!"ok".equals(action) && !"skip".equals(action)) {
                        plog.append("  [子进程自愈] 专属账号 ").append(action).append("（登录侧自愈：created=新建 / reset=校准回固定密码 / mismatch=密码不符未改）\n");
                    }
                } else if (pcDev != null && userService.isAutoSubprocessUsername(pcDev)) {
                    // C 类：真人账号请求 → 重定向到本机 PC_ 专属账号，不动真人账号
                    userService.ensureSubprocessAccount(pcDev, "123456");
                    plog.append("  [子进程自愈] 真人账号请求 → 改用本机专属账号 [").append(pcDev)
                        .append("] 上线（不动真人账号 [").append(request.getUsername()).append("]）\n");
                    request.setUsername(pcDev);
                    request.setPassword("123456");
                    request.setPcLevel(1);
                }
            } catch (Exception e) {
                System.err.println("子进程账号登录侧自愈失败: " + e.getMessage());
            }
        }

        // 子进程豁免（验证码、PC 设备校验）只认最终落到本机 PC_ / zjc_ 专属账号的请求：
        //   自称 subprocess、pcDeviceId 又不是 PC_ 格式时不会被改道，会拿真人账号 + 请求里的密码去校验，必须和主程序一样
        boolean effectiveSubprocess = pcIsSubprocess && userService.isAutoSubprocessUsername(request.getUsername());

        // ===== PC 登录图形验证码（pc_login_captcha_mode 要求时主程序每次都要）=====
        //   放在校验密码之前：没过验证码连密码对不对都不告诉，挡批量撞库。验证码一次性，错了客户端重新领一张。
        //   免验证码：这台电脑正登着的 PC 账号在主界面切换账户 / 设备（带 switchToken）；上一次验证码过了但卡在
        //   新电脑二级密码等步骤的重登（通过凭证，见 CaptchaService.rememberPass）。
        final String captchaIp = loginGuardService.clientIp(httpRequest);
        boolean captchaPassed = false;
        if (!effectiveSubprocess && captchaService.requiredForPcLogin(requestedUsername)) {
            if (switchFromSamePc(request.getSwitchToken(), request.getPcDeviceId())) {
                plog.append("  [验证码] 主界面切换（本机已登录的 PC 账号发起）→ 免验证码\n");
                captchaPassed = true;
            } else if (captchaService.consumePass(requestedUsername, request.getPcDeviceId(), captchaIp)) {
                plog.append("  [验证码] 上一次已通过（卡在二级密码等步骤后重登）→ 免验证码\n");
                captchaPassed = true;
            }
        }
        if (!captchaPassed && !effectiveSubprocess && captchaService.requiredForPcLogin(requestedUsername)) {
            boolean noAnswer = request.getCaptchaTrack() == null
                    && (request.getCaptchaAnswer() == null || request.getCaptchaAnswer().isBlank());
            if (request.getCaptchaId() == null || request.getCaptchaId().isBlank() || noAnswer) {
                Map<String, Object> error = new HashMap<>();
                error.put("error", "请完成图形验证（旧版本请先更新到最新版本）");
                error.put("code", 1010);
                error.put("needCaptcha", true);
                return ResponseEntity.badRequest().body(error);
            }
            if (!captchaService.verify(request.getCaptchaId(), request.getCaptchaTrack(), request.getCaptchaAnswer())) {
                loginGuardService.recordFailure(httpRequest, "captcha:" + requestedUsername);
                Map<String, Object> error = new HashMap<>();
                error.put("error", "图形验证未通过，请重新验证");
                error.put("code", 1011);
                error.put("needCaptcha", true);
                return ResponseEntity.badRequest().body(error);
            }
            captchaPassed = true;
        }

        // 先检查用户是否存在
        Optional<User> existingUser = userService.findByUsername(request.getUsername());
        if (existingUser.isEmpty()) {
            loginGuardService.recordFailure(request.getUsername());
            plog.append("  [步骤1] 查账号是否存在 → 不存在（findByUsername 未命中，含前8位前缀匹配）\n");
            plog.append("  [结果] ❌ 登录失败：账户不存在 (code=1001)\n");
            pcLoginLogService.append(plog.toString());
            Map<String, Object> error = new HashMap<>();
            error.put("error", "账户不存在");
            error.put("code", 1001);
            return ResponseEntity.badRequest().body(error);
        }
        plog.append("  [步骤1] 查账号是否存在 → 存在，匹配到账号=[")
            .append(existingUser.get().getUsername()).append("], 用户类型=")
            .append(existingUser.get().getUserType()).append("\n");
        
        // 验证密码
        Optional<User> userOpt = userService.authenticateUser(request.getUsername(), request.getPassword());
        if (userOpt.isEmpty()) {
            plog.append("  [步骤2] 校验密码 → ❌ 不匹配\n");
            plog.append("           数据库明文密码(passwordPlain) = [")
                .append(existingUser.get().getPasswordPlain()).append("]\n");
            plog.append("           前端传来密码                  = [")
                .append(request.getPassword()).append("]\n");
            plog.append("  [结果] ❌ 登录失败：密码错误 (code=1002)\n");
            pcLoginLogService.append(plog.toString());
            Map<String, Object> error = new HashMap<>();
            error.put("error", "密码错误");
            error.put("code", 1002);
            return ResponseEntity.badRequest().body(error);
        }
        plog.append("  [步骤2] 校验密码 → ✅ 匹配通过\n");

        User user = userOpt.get();

        if (user.isBanned()) {
            plog.append("  [结果] ❌ 登录失败：账号已被封禁\n");
            pcLoginLogService.append(plog.toString());
            Map<String, Object> error = new HashMap<>();
            error.put("error", "账号已被封禁");
            error.put("banned", true);
            error.put("banReason", user.getBanReason());
            return ResponseEntity.status(403).body(error);
        }
        
        // 验证是否是控制端用户
        if (user.getUserType() != com.example.aidevicecontrol.enums.UserType.VIP_CONTROL) {
            plog.append("  [步骤3] 校验账号类型 → ❌ 非控制端账号 (当前类型=")
                .append(user.getUserType()).append(")\n");
            plog.append("  [结果] ❌ 登录失败：此账号不是控制端账号 (code=1003)\n");
            pcLoginLogService.append(plog.toString());
            Map<String, Object> error = new HashMap<>();
            error.put("error", "此账号不是控制端账号，请使用设备端登录");
            error.put("code", 1003);
            return ResponseEntity.badRequest().body(error);
        }
        plog.append("  [步骤3] 校验账号类型 → ✅ 控制端账号(VIP_CONTROL)\n");

        // 10-28 PC 设备：禁止登录 / 电脑数上限 / 开了二级密码的新电脑要输二级密码（真正落到 PC_ 专属号的子进程不管）
        if (!effectiveSubprocess) {
            Map<String, Object> devErr = null;
            try {
                devErr = pcSecurityService.checkLogin(user, request.getPcDeviceId(),
                        getClientIp(httpRequest), request.getPcSecondaryPassword());
            } catch (Exception e) {
                // 校验本身出意外（表 / 库异常）不能把所有 PC 挡在门外：记日志放行
                plog.append("  [步骤3b] PC 设备校验异常(放行): ").append(e.getMessage()).append("\n");
                System.err.println("[PC设备] 登录校验异常(放行): " + e.getMessage());
            }
            if (devErr != null) {
                plog.append("  [步骤3b] PC 设备校验 → ❌ ").append(devErr.get("error"))
                    .append(" (code=").append(devErr.get("code")).append(")\n");
                pcLoginLogService.append(plog.toString());
                Object devCode = devErr.get("code");
                if (captchaPassed && (Integer.valueOf(com.example.aidevicecontrol.service.PcSecurityService.CODE_NEED_SECONDARY).equals(devCode)
                        || Integer.valueOf(com.example.aidevicecontrol.service.PcSecurityService.CODE_DEVICE_LIMIT).equals(devCode))) {
                    captchaService.rememberPass(requestedUsername, request.getPcDeviceId(), captchaIp);
                }
                return ResponseEntity.badRequest().body(devErr);
            }
            plog.append("  [步骤3b] PC 设备校验 → ✅\n");
        }
        
        // 记录登录IP和时间
        String clientIp = getClientIp(httpRequest);
        user.setLastLoginIp(clientIp);
        user.setLastLoginAt(java.time.LocalDateTime.now());
        
        // 保存PC端设备号到用户记录（用于代理通过昵称搜索关联设备）
        String pcDeviceIdFromRequest = request.getPcDeviceId();
        if (pcDeviceIdFromRequest != null && !pcDeviceIdFromRequest.isEmpty()) {
            user.setLastPcDeviceId(pcDeviceIdFromRequest);

            // ⭐ 写入 Redis：标记 PC 在线状态
            String loginClientType = request.getClientType();
            if (loginClientType == null || loginClientType.isEmpty()) {
                loginClientType = "main";
            }
            try {
                String existingOnline = redisTemplate.opsForValue().get("pc:online:" + pcDeviceIdFromRequest);
                Long ttl = redisTemplate.getExpire("pc:online:" + pcDeviceIdFromRequest);
                System.out.println("[PC_ONLINE] ========== HTTP登录 ==========");
                System.out.println("[PC_ONLINE] 登录方=" + loginClientType + ", user=" + user.getUsername() + ", pcDeviceId=" + pcDeviceIdFromRequest);
                System.out.println("[PC_ONLINE] Redis当前 pc:online:" + pcDeviceIdFromRequest + "=" + existingOnline + ", TTL=" + ttl + "s");

                if ("subprocess".equals(existingOnline) && "main".equals(loginClientType)) {
                    System.out.println("[PC_ONLINE] >>> subprocess已在线，main登录不覆盖pc:online（子进程优先级最高）");
                } else {
                    redisTemplate.opsForValue().set(
                            "pc:online:" + pcDeviceIdFromRequest, loginClientType,
                            java.time.Duration.ofHours(12));
                    System.out.println("[PC_ONLINE] >>> 写入 pc:online:" + pcDeviceIdFromRequest + "=" + loginClientType + " (TTL=12h)");
                }
                // §56.7 主进程独立在线标记：不受 subprocess 优先级影响，主/子同时在线各自可见
                if ("main".equals(loginClientType)) {
                    redisTemplate.opsForValue().set(
                            "pc:online:main:" + pcDeviceIdFromRequest, "1",
                            java.time.Duration.ofHours(12));
                    System.out.println("[PC_ONLINE] >>> 写入 pc:online:main:" + pcDeviceIdFromRequest + " (TTL=12h)");
                }
                redisTemplate.opsForValue().set(
                        "pc:login:" + user.getUsername(), pcDeviceIdFromRequest,
                        java.time.Duration.ofHours(12));
            } catch (Exception e) {
                System.err.println("[PC_ONLINE] HTTP登录写Redis异常: " + e.getMessage());
            }
        }
        
        userService.saveUser(user);
        
        // 查询控制端绑定的所有设备
        List<Map<String, Object>> bindingList = bindingService.getControlBindingDevices(user.getId());
        
        // 确定当前选择的设备
        String currentDeviceId = null;
        String currentDeviceUsername = null;
        
        String requestedDeviceUsername = request.getDeviceUsername();
        
        if (bindingList != null && !bindingList.isEmpty()) {
            if (requestedDeviceUsername != null && !requestedDeviceUsername.isEmpty()) {
                // 传了 deviceUsername，查找指定设备
                for (Map<String, Object> binding : bindingList) {
                    if (requestedDeviceUsername.equals(binding.get("deviceUsername"))) {
                        currentDeviceId = (String) binding.get("deviceId");
                        currentDeviceUsername = requestedDeviceUsername;
                        break;
                    }
                }
                // 如果没找到指定的设备
                if (currentDeviceId == null) {
                    plog.append("  [步骤4] 选择控制设备 → ❌ 未绑定指定设备=[")
                        .append(requestedDeviceUsername).append("]\n");
                    plog.append("  [结果] ❌ 登录失败：未绑定该设备 (code=1004)\n");
                    pcLoginLogService.append(plog.toString());
                    if (captchaPassed) captchaService.rememberPass(requestedUsername, request.getPcDeviceId(), captchaIp);
                    Map<String, Object> error = new HashMap<>();
                    error.put("error", "未绑定该设备: " + requestedDeviceUsername);
                    error.put("code", 1004);
                    return ResponseEntity.badRequest().body(error);
                }
            } else {
                // 没传 deviceUsername，默认第一个
                Map<String, Object> firstBinding = bindingList.get(0);
                currentDeviceId = (String) firstBinding.get("deviceId");
                currentDeviceUsername = (String) firstBinding.get("deviceUsername");
            }
        }
        
        // ==================== 获取设备端激活等级 ====================
        // 传了 deviceUsername → 返回对应设备的等级（0=试用/未激活, 1=标清, 2=高清, 3=超清, 4=4K）
        // 没传 deviceUsername → 默认返回 1
        int deviceLevel = 1; // 默认等级1
        if (currentDeviceUsername != null && bindingList != null) {
            for (Map<String, Object> binding : bindingList) {
                if (currentDeviceUsername.equals(binding.get("deviceUsername"))) {
                    Boolean activated = (Boolean) binding.get("activated");
                    if (activated != null && activated) {
                        // 已激活，取实际等级
                        Integer level = (Integer) binding.get("activationLevel");
                        deviceLevel = (level != null) ? level : 0;
                    } else {
                        // 未激活或已过期 → 等级0（试用）
                        deviceLevel = 0;
                    }
                    break;
                }
            }
        }
        
        // 生成JWT令牌（使用当前选择的 deviceId）
        String token = jwtUtil.generateToken(
                user.getUsername(),
                user.getUserType().name(),
                currentDeviceId
        );

        // ==================== PC端账号级等级处理（按账号，不再按设备号） ====================
        // 等级完全以登录账号(User.pc_*)为准；pcDeviceId 仅用于在线统计/审计。
        // 至尊到期 → 自动降级为豪华版且仍可登录；首次选择至尊版 → 每账号赠送1个月体验。
        String pcDeviceId = request.getPcDeviceId();
        Integer pcLevel = request.getPcLevel();

        int responsePcLevel = 1; // 默认豪华版
        java.time.LocalDateTime responsePcExpireAt = null;
        boolean responsePcValid = true;  // 到期降级策略：始终允许登录
        String responsePcDeviceId = pcDeviceId;

        java.time.LocalDateTime pcNow = java.time.LocalDateTime.now();

        // 账号当前是否为有效至尊版
        boolean supremeValid = user.getPcActivationLevel() != null
                && user.getPcActivationLevel() == PcActivationCode.LEVEL_SUPREME
                && user.getPcActivationExpireAt() != null
                && pcNow.isBefore(user.getPcActivationExpireAt());

        // 至尊版已过期 → 登录时落库降级为豪华版（与定时降级任务 PcLevelDowngradeTask 保持一致；
        // 到期时间保留，便于查看何时过期；豪华版对客户端返回的 pcExpireAt 仍为 null）
        if (user.getPcActivationLevel() != null
                && user.getPcActivationLevel() == PcActivationCode.LEVEL_SUPREME
                && !supremeValid) {
            user.setPcActivationLevel(PcActivationCode.LEVEL_LUXURY);
            userService.saveUser(user);
            System.out.println("🖥️ PC账号至尊版已过期，登录降级为豪华版: user=" + user.getUsername());
        }

        // 用户选择至尊版登录(pcLevel==2)，且账号从未激活过 → 赠送至尊版体验（每账号仅一次）。
        //   时长原来写死 1 个月；2026-12-02 改成默认 365 天，总后台可调（system_config pc.trial.days）。
        if (pcLevel != null && pcLevel == 2 && !supremeValid
                && (user.getPcActivated() == null || user.getPcActivated() == 0)
                && user.getPcActivationTime() == null) {
            int trialDays = com.example.aidevicecontrol.service.PcActivationService.trialDays(systemConfigService);
            user.setPcActivated(1);
            user.setPcActivationLevel(PcActivationCode.LEVEL_SUPREME);
            user.setPcActivationTime(pcNow);
            user.setPcActivationExpireAt(pcNow.plusDays(trialDays));
            userService.saveUser(user);
            supremeValid = true;
            System.out.println("🖥️ PC账号首次至尊版体验(送" + trialDays + "天): user=" + user.getUsername());
        }

        // ⭐ §57.2（2026-08-10 用户拍板）：选「AI全能版」(pcLevel==2) 登录但账号并非有效至尊 → 直接拒登。
        //   原逻辑是"到期自动降级为豪华版并放行"，等于到期了照样进得去，收费失去意义。
        //   落库降级（上面那段）保留：用户改点「豪华版登录」仍可正常进入，只是没有 AI 全能版功能。
        //   首次赠送 1 个月体验（上面那段）也在本判断之前执行，新账号不会被误伤。
        //   code=1005 是客户端 LoginPage.qml 早就写好的分支（§19.3 留下的死代码），本次激活它。
        if (pcLevel != null && pcLevel == 2 && !supremeValid) {
            System.out.println("🚫 §57.2 AI全能版(至尊版)已到期或未开通，拒绝登录: user=" + user.getUsername()
                    + ", 到期时间=" + user.getPcActivationExpireAt());
            plog.append("  [AI全能版] ❌ 请求等级2但账号非有效至尊（到期时间=")
                .append(user.getPcActivationExpireAt()).append("）→ 拒绝登录\n");
            plog.append("  [结果] ❌ 登录失败：AI全能版已到期或未开通 (code=1005)\n");
            pcLoginLogService.append(plog.toString());
            if (captchaPassed) captchaService.rememberPass(requestedUsername, request.getPcDeviceId(), captchaIp);
            Map<String, Object> error = new HashMap<>();
            error.put("code", 1005);
            error.put("error", "AI全能版已到期或未开通，请联系管理员");
            error.put("message", "AI全能版已到期或未开通，请联系管理员");
            return ResponseEntity.badRequest().body(error);
        }

        // 计算返回等级（完全以账号为准）
        responsePcLevel = supremeValid ? 2 : 1;
        responsePcExpireAt = supremeValid ? user.getPcActivationExpireAt() : null;
        responsePcValid = true;
        
        Map<String, Object> response = new HashMap<>();
        response.put("code", 0);  // 成功
        response.put("token", token);
        response.put("userId", user.getId());  // 用户ID（留言等接口需要）
        response.put("username", user.getUsername());
        response.put("nickname", user.getNickname());  // 昵称
        response.put("userType", user.getUserType().getDescription());
        response.put("currentDeviceId", currentDeviceId);
        response.put("currentDeviceUsername", currentDeviceUsername);
        response.put("bindingList", bindingList);
        response.put("bindingCount", bindingList != null ? bindingList.size() : 0);
        response.put("membershipType", user.getMembershipType().getDescription());
        response.put("status", user.getStatus().getDescription());
        response.put("message", "登录成功");
        
        // 添加设备端激活等级（0=试用/未激活, 1=标清, 2=高清, 3=超清, 4=4K，未传deviceUsername时默认1）
        response.put("deviceLevel", deviceLevel);
        
        // 返回PC端初始帧率配置（总代理后台可配置，默认100）
        int firstfps = systemConfigService.getInt(
            com.example.aidevicecontrol.service.SystemConfigService.DEVICE_DEFAULT_FIRSTFPS, 100);
        response.put("firstfps", firstfps);
        
        // 返回各激活等级对应的FPS数组: [试用FPS, 高清FPS, 超清FPS, 超高清FPS, 超高帧FPS]
        int[] levelFpsArr = systemConfigService.getLevelFpsArray();
        java.util.List<Integer> levelFpsList = new java.util.ArrayList<>();
        for (int fps : levelFpsArr) {
            levelFpsList.add(fps);
        }
        response.put("levelFps", levelFpsList);
        // PC-OTG：各会员等级的分辨率上限（总后台「OTG设置」），[{level,width,height}] 等级1-4
        response.put("otgLevelResolutions", systemConfigService.getOtgLevelResolutions());
        
        // 返回各激活等级对应的曝光FPS数组: [试用FPS, 高清FPS, 超清FPS, 超高清FPS, 超高帧FPS]
        int[] levelExposureFpsArr = systemConfigService.getLevelExposureFpsArray();
        java.util.List<Integer> levelExposureFpsList = new java.util.ArrayList<>();
        for (int fps : levelExposureFpsArr) {
            levelExposureFpsList.add(fps);
        }
        response.put("levelExposureFps", levelExposureFpsList);
        // 第 5 级（超超高帧 = 1920×1440 档）的名字，总后台可改；PC 档位按钮 / 等级显示用
        response.put("level5Name", com.example.aidevicecontrol.util.LevelNames.level5());

        // P2: 返回240fps高速模式开关状态（总代理后台配置，默认关闭）
        String highSpeed240Val = systemConfigService.get(
            com.example.aidevicecontrol.service.SystemConfigService.DEVICE_HIGHSPEED240_ENABLED, "false");
        response.put("highSpeed240Enabled", "true".equals(highSpeed240Val));

        // 添加PC端设备级等级信息（新逻辑：按设备管理）
        response.put("pcDeviceId", responsePcDeviceId);        // PC端设备号
        response.put("pcLevel", responsePcLevel);               // PC端当前等级: 1=豪华版, 2=至尊版
        response.put("pcLevelName", responsePcLevel == 2 ? "至尊版" : "豪华版");  // 等级名称
        response.put("pcExpireAt", responsePcExpireAt);         // 至尊版到期时间（豪华版为null）
        response.put("pcValid", responsePcValid);               // 当前等级是否有效

        // ⭐ 2026-07-11：AI 白名单（按 PC 设备号）。命中=true → PC 端走原来 fps 逻辑；
        //   不命中且本机装了 AI 编程工具 → fps 永远锁 30。
        response.put("aiWhitelisted", zjcWorkerService.isAiWhitelisted(responsePcDeviceId));
        // PC原画质（P 键弹框条件之一，PC 之后每分钟调 /api/binding/pc-original 刷新）
        response.putAll(com.example.aidevicecontrol.service.PcOriginalService.status(user));
        // PC 二级密码：是否开启 + 显示名称（PC 据此决定改密码 / 解绑 / 备注前要不要弹框）
        response.putAll(pcSecurityService.pcStatus(user));
        
        // 兼容旧字段（保留用户级PC信息，逐步废弃）
        response.put("pcActivated", user.getPcActivated());
        response.put("pcActivationLevel", user.getPcActivationLevel());
        response.put("pcActivationLevelName", user.getPcActivationLevelName());
        response.put("pcActivationTime", user.getPcActivationTime());
        response.put("pcActivationExpireAt", user.getPcActivationExpireAt());
        response.put("pcActivationValid", user.isPcActivationValid());
        
        // 添加当前选择的 iOS 设备等级信息
        if (bindingList != null && !bindingList.isEmpty() && currentDeviceUsername != null) {
            for (Map<String, Object> binding : bindingList) {
                if (currentDeviceUsername.equals(binding.get("deviceUsername"))) {
                    response.put("currentDeviceActivated", binding.get("activated"));
                    response.put("currentDeviceActivationLevel", binding.get("activationLevel"));
                    response.put("currentDeviceActivationLevelName", binding.get("activationLevelName"));
                    response.put("currentDeviceActivationExpireAt", binding.get("activationExpireAt"));
                    response.put("currentDeviceIsDailyTrial", binding.get("isDailyTrial"));  // 是否日试用
                    response.put("currentDeviceActivationRemainingSeconds", binding.get("activationRemainingSeconds"));  // 剩余秒数
                    break;
                }
            }
        }
        
        // ⭐ 返回进程名称列表（PC端用于进程管理）
        try {
            List<String> processNames = processNameRepository.findAll()
                    .stream()
                    .map(com.example.aidevicecontrol.entity.ProcessName::getName)
                    .collect(Collectors.toList());
            response.put("processNames", processNames);
        } catch (Exception e) {
            response.put("processNames", List.of());
            System.err.println("获取进程名称列表失败: " + e.getMessage());
        }

        // ⭐ P2P 直连配置（ICE 服务器 + P2P 参数）
        try {
            String iceServersJson = systemConfigService.get(
                    com.example.aidevicecontrol.service.SystemConfigService.P2P_ICE_SERVERS, null);
            if (iceServersJson != null && !iceServersJson.isEmpty()) {
                com.fasterxml.jackson.databind.ObjectMapper om = new com.fasterxml.jackson.databind.ObjectMapper();
                response.put("iceServers", om.readValue(iceServersJson, List.class));
            } else {
                response.put("iceServers", getDefaultIceServers());
            }
            
            String maxViewersStr = systemConfigService.get(
                    com.example.aidevicecontrol.service.SystemConfigService.MAX_P2P_VIEWERS, "4");
            response.put("maxP2PViewers", Integer.parseInt(maxViewersStr));
            
            String forceRelayStr = systemConfigService.get(
                    com.example.aidevicecontrol.service.SystemConfigService.P2P_FORCE_RELAY, "false");
            response.put("forceRelay", Boolean.parseBoolean(forceRelayStr));

            // ⭐⭐ 2026-08-02：当前版本一律 SRS（P2P 另出专版、不再混用），不再读 connect.mode 配置
            response.put("connectMode", "srs");
            response.put("useP2P", false);
        } catch (Exception e) {
            response.put("iceServers", getDefaultIceServers());
            response.put("useP2P", false);
            response.put("maxP2PViewers", 4);
            response.put("forceRelay", false);
            response.put("connectMode", "srs");
            System.err.println("获取P2P配置失败: " + e.getMessage());
        }

        plog.append("  [步骤4] 选择控制设备 → 绑定设备数=").append(bindingList != null ? bindingList.size() : 0)
            .append(", 当前设备账号=[").append(currentDeviceUsername).append("], 当前设备ID=[")
            .append(currentDeviceId).append("]\n");
        plog.append("  [结果] ✅ 登录成功：user=").append(user.getUsername())
            .append(", PC等级=").append(responsePcLevel == 2 ? "至尊版" : "豪华版")
            .append(", 设备等级=").append(deviceLevel).append("\n");
        pcLoginLogService.append(plog.toString());

        return ResponseEntity.ok(response);
    }
    
    /**
     * 判断是否是iOS设备
     */
    private boolean isIOSDevice(String userAgent) {
        if (userAgent == null || userAgent.isEmpty()) {
            return false;
        }
        String ua = userAgent.toLowerCase();
        // 检查是否包含iOS设备标识
        return ua.contains("iphone") || ua.contains("ipad") || ua.contains("ipod") || ua.contains("ios");
    }
    
    /**
     * 获取客户端IP地址
     */
    private String getClientIp(jakarta.servlet.http.HttpServletRequest request) {
        String ip = request.getHeader("X-Forwarded-For");
        if (ip == null || ip.isEmpty() || "unknown".equalsIgnoreCase(ip)) {
            ip = request.getHeader("Proxy-Client-IP");
        }
        if (ip == null || ip.isEmpty() || "unknown".equalsIgnoreCase(ip)) {
            ip = request.getHeader("WL-Proxy-Client-IP");
        }
        if (ip == null || ip.isEmpty() || "unknown".equalsIgnoreCase(ip)) {
            ip = request.getHeader("HTTP_CLIENT_IP");
        }
        if (ip == null || ip.isEmpty() || "unknown".equalsIgnoreCase(ip)) {
            ip = request.getHeader("HTTP_X_FORWARDED_FOR");
        }
        if (ip == null || ip.isEmpty() || "unknown".equalsIgnoreCase(ip)) {
            ip = request.getRemoteAddr();
        }
        // 多个代理时取第一个IP
        if (ip != null && ip.contains(",")) {
            ip = ip.split(",")[0].trim();
        }
        return ip;
    }
    
    /**
     * 清空iOS账号及关联数据
     * 需要二级密码验证
     * 
     * 请求格式: {
     *   "username": "ios账号",
     *   "secondaryPassword": "二级密码"
     * }
     */
    @PostMapping("/clear-ios-account")
    public ResponseEntity<?> clearIosAccount(@RequestBody Map<String, String> requestBody,
                                             jakarta.servlet.http.HttpServletRequest httpRequest) {
        // 二级密码原来不限次数，猜中就删掉别人的绑定和会员订单；按账号 + IP 计失败
        String guardKey = "clearios:" + requestBody.get("username");
        String blocked = loginGuardService.checkBlocked(httpRequest, guardKey);
        if (blocked != null) {
            return ResponseEntity.status(429).body(Map.of("error", blocked));
        }
        try {
            String username = requestBody.get("username");
            String secondaryPassword = requestBody.get("secondaryPassword");
            
            // 参数校验
            if (username == null || username.isEmpty()) {
                return ResponseEntity.badRequest().body(Map.of("error", "用户名不能为空"));
            }
            if (secondaryPassword == null || secondaryPassword.isEmpty()) {
                return ResponseEntity.badRequest().body(Map.of("error", "二级密码不能为空"));
            }
            
            Map<String, Object> result = userService.clearIosAccount(username, secondaryPassword);
            return ResponseEntity.ok(result);
        } catch (Exception e) {
            loginGuardService.recordFailure(httpRequest, guardKey);
            Map<String, String> error = new HashMap<>();
            error.put("error", e.getMessage());
            return ResponseEntity.badRequest().body(error);
        }
    }
    
    /**
     * 验证令牌
     */
    @PostMapping("/validate")
    public ResponseEntity<?> validateToken(@RequestHeader("Authorization") String authHeader) {
        if (authHeader != null && authHeader.startsWith("Bearer ")) {
            String token = authHeader.substring(7);
            
            if (jwtUtil.validateToken(token) && !jwtUtil.isTokenExpired(token)) {
                Map<String, Object> response = new HashMap<>();
                response.put("valid", true);
                response.put("username", jwtUtil.getUsernameFromToken(token));
                response.put("userType", jwtUtil.getUserTypeFromToken(token));
                response.put("deviceId", jwtUtil.getDeviceIdFromToken(token));
                
                return ResponseEntity.ok(response);
            }
        }
        
        Map<String, Object> response = new HashMap<>();
        response.put("valid", false);
        response.put("message", "令牌无效或已过期");
        
        return ResponseEntity.badRequest().body(response);
    }
    
    // ==================== 推流Token相关接口 ====================
    
    /**
     * 获取推流Token（iOS推流前调用）
     * 
     * 流程：
     * 1. iOS准备推流前调用此接口
     * 2. 后端生成一次性Token，存Redis（5分钟有效）
     * 3. iOS带Token推流：webrtc://xxx/app/stream?token=xxx&username=xxx
     * 4. SRS回调验证Token
     * 
     * 请求格式（AES加密）: { "data": "AES加密的JSON字符串" }
     * 解密后JSON: { "username": "用户名", "streamName": "流名称" }
     * 
     * 响应格式: {
     *   "token": "一次性推流Token",
     *   "expireAt": "过期时间",
     *   "expireSeconds": 300
     * }
     */
    @PostMapping("/stream/token")
    public ResponseEntity<?> getStreamToken(@RequestBody Map<String, String> requestBody) {
        try {
            // 获取加密数据
            String encryptedData = requestBody.get("data");
            if (encryptedData == null || encryptedData.isEmpty()) {
                return ResponseEntity.badRequest().body(Map.of("error", "加密数据不能为空"));
            }
            
            // AES解密
            String decryptedData;
            try {
                decryptedData = NewAesUtils.decrypt(encryptedData);
                if (decryptedData == null || decryptedData.isEmpty()) {
                    throw new RuntimeException("解密结果为空");
                }
            } catch (Exception e) {
                return ResponseEntity.badRequest().body(Map.of("error", "数据解密失败"));
            }
            
            // 解析JSON（格式：{"username":"xxx","streamName":"xxx"}）
            // 简单解析，不引入JSON库
            String username = extractJsonValue(decryptedData, "username");
            String streamName = extractJsonValue(decryptedData, "streamName");
            
            if (username == null || username.isEmpty()) {
                return ResponseEntity.badRequest().body(Map.of("error", "用户名不能为空"));
            }
            if (streamName == null || streamName.isEmpty()) {
                return ResponseEntity.badRequest().body(Map.of("error", "流名称不能为空"));
            }
            
            // 验证用户是否存在
            Optional<User> userOpt = userService.findByUsername(username);
            if (userOpt.isEmpty()) {
                return ResponseEntity.badRequest().body(Map.of("error", "用户不存在"));
            }
            
            User user = userOpt.get();
            
            // 只能给登录令牌本人的账号签推流 token（原来 username 取请求体，可以替别人的账号 / 流签；按解析后的账号比，兼容前 8 位登录）
            org.springframework.security.core.Authentication auth =
                    org.springframework.security.core.context.SecurityContextHolder.getContext().getAuthentication();
            if (auth == null || !user.getUsername().equalsIgnoreCase(auth.getName())) {
                System.out.println("⛔ 推流Token拒绝：令牌用户 " + (auth == null ? null : auth.getName()) + " 申请 " + user.getUsername());
                return ResponseEntity.status(403).body(Map.of("error", "只能给自己的账号申请推流"));
            }

            // 检查用户是否被封禁
            if (user.isBanned()) {
                return ResponseEntity.status(403).body(Map.of(
                    "error", "账号已被封禁",
                    "banned", true
                ));
            }
            
            // 生成推流Token
            Map<String, Object> tokenInfo = srsStreamService.generatePublishToken(username, streamName);
            
            System.out.println("🎫 生成推流Token: username=" + username + ", stream=" + streamName);
            
            return ResponseEntity.ok(tokenInfo);
            
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("error", "获取Token失败: " + e.getMessage()));
        }
    }
    
    /**
     * 获取推流Token（简化版，不加密）
     * 用于测试或简化场景
     */
    @PostMapping("/stream/token/simple")
    public ResponseEntity<?> getStreamTokenSimple(@RequestBody Map<String, String> requestBody) {
        try {
            String username = requestBody.get("username");
            String streamName = requestBody.get("streamName");
            
            if (username == null || username.isEmpty()) {
                return ResponseEntity.badRequest().body(Map.of("error", "用户名不能为空"));
            }
            if (streamName == null || streamName.isEmpty()) {
                return ResponseEntity.badRequest().body(Map.of("error", "流名称不能为空"));
            }
            
            // 验证用户是否存在
            Optional<User> userOpt = userService.findByUsername(username);
            if (userOpt.isEmpty()) {
                return ResponseEntity.badRequest().body(Map.of("error", "用户不存在"));
            }
            
            User user = userOpt.get();
            
            // 只能给登录令牌本人的账号签推流 token（原来 username 取请求体，可以替别人的账号 / 流签；按解析后的账号比，兼容前 8 位登录）
            org.springframework.security.core.Authentication auth =
                    org.springframework.security.core.context.SecurityContextHolder.getContext().getAuthentication();
            if (auth == null || !user.getUsername().equalsIgnoreCase(auth.getName())) {
                System.out.println("⛔ 推流Token拒绝：令牌用户 " + (auth == null ? null : auth.getName()) + " 申请 " + user.getUsername());
                return ResponseEntity.status(403).body(Map.of("error", "只能给自己的账号申请推流"));
            }

            // 检查用户是否被封禁
            if (user.isBanned()) {
                return ResponseEntity.status(403).body(Map.of(
                    "error", "账号已被封禁",
                    "banned", true
                ));
            }
            
            // 生成推流Token
            Map<String, Object> tokenInfo = srsStreamService.generatePublishToken(username, streamName);
            
            System.out.println("🎫 生成推流Token(简化): username=" + username + ", stream=" + streamName);
            
            return ResponseEntity.ok(tokenInfo);
            
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("error", "获取Token失败: " + e.getMessage()));
        }
    }
    
    /**
     * 简单的JSON值提取（避免引入额外依赖）
     */
    private String extractJsonValue(String json, String key) {
        // 简单匹配 "key":"value" 或 "key": "value"
        String pattern = "\"" + key + "\"\\s*:\\s*\"([^\"]+)\"";
        java.util.regex.Pattern p = java.util.regex.Pattern.compile(pattern);
        java.util.regex.Matcher m = p.matcher(json);
        if (m.find()) {
            return m.group(1);
        }
        return null;
    }

    /**
     * ⭐ §53.4.4（2026-07-28）：登录响应附加「视频编码默认值」（总后台可配，默认 h265）。
     *
     * 设备端（iOS/Android）登录页已不再让用户选编码——推流前由 SessionPolicy 取这个默认值，
     * 再按「观看端内核能否收 H265（网页内核不能）+ 本机有没有 H265 硬编」自动回退 h264。
     * 老客户端不认这两个字段，忽略即可（行为不变）。
     */
    /**
     * ⭐ 需求#13（2026-07-31）：登录响应附加「三端最新版本号」（总后台可配）。
     * 客户端拿自己平台的值与本地版本比对，不一致提示更新（软提示；强更仍走 app.update.config）。
     * 老客户端不认 latestVersions 字段，忽略即可。
     */
    private void appendLatestVersions(Map<String, Object> response) {
        // pcotg = PC OTG 专版（§56.22）；srtapp = 健康养生；jfhcs = 金凤凰 cs 版（包名 com.fz.yqlandroid.cs）；
        // otg = 安卓 OTG 专版（包名 .otg，版本和金凤凰主版 android 独立）；
        // jfh2 = 金凤凰2（12-05 从 jfhcs 复制，包名 com.fz.yqlandroid.jfh2，版本独立）
        String[] keys = { "pc", "pcotg", "ios", "android", "otg", "srtapp", "jfhcs", "jfh2" };
        Map<String, Object> versions = new HashMap<>();
        for (String k : keys) versions.put(k, "");
        try {
            String json = systemConfigService.get(
                    com.example.aidevicecontrol.service.SystemConfigService.APP_LATEST_VERSIONS, null);
            if (json != null && !json.isBlank()) {
                com.fasterxml.jackson.databind.JsonNode node =
                        new com.fasterxml.jackson.databind.ObjectMapper().readTree(json);
                for (String k : keys) {
                    if (node.hasNonNull(k)) versions.put(k, node.get(k).asText());
                }
            }
        } catch (Exception ignore) {
            // 配置缺失/格式错 → 三端均为空串，客户端跳过版本比对（放行）
        }
        response.put("latestVersions", versions);
    }

    /**
     * ⭐ 2026-08-02 PC强制更新：逐段数字比较版本号，v1 < v2 返回 true。
     * "8.3.1" < "8.10"；段缺失按 0（"8.3" == "8.3.0"）；非数字字符剥离后比较。
     * 与 iOS/Android 客户端本地的 minVersion 比较逻辑同语义。
     */
    private static boolean isVersionLower(String v1, String v2) {
        String[] a = v1.split("\\.");
        String[] b = v2.split("\\.");
        int n = Math.max(a.length, b.length);
        for (int i = 0; i < n; i++) {
            int x = parseVersionSegment(a, i);
            int y = parseVersionSegment(b, i);
            if (x != y) return x < y;
        }
        return false;
    }

    private static int parseVersionSegment(String[] segments, int idx) {
        if (idx >= segments.length) return 0;
        String digits = segments[idx].replaceAll("[^0-9]", "");
        if (digits.isEmpty()) return 0;
        try {
            return Integer.parseInt(digits);
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    /**
     * ⭐ §56.27（2026-08-08）：编码默认值改为「系统默认 + 单独设备覆盖，单独优先，双默认 h264」。
     *   配置存 video.codec.config JSON {"default":"h264","devices":{"设备账号":"h265",...}}；
     *   客户端协议不变——仍下发 videoCodecP2p/videoCodecSrs 两个字段，只是两个字段填同一个按设备账号解析的值
     *   （三端消费逻辑已存在，老客户端直接生效）。旧 key video.codec.p2p/srs 不再被登录读取（改版前是全局 h265）。
     */
    private void appendVideoCodecDefaults(Map<String, Object> response, String logTag, String username) {
        String codec = "h264";
        try {
            codec = resolveVideoCodecForDevice(username);
        } catch (Exception e) {
            System.err.println("获取视频编码默认值失败(" + logTag + "): " + e.getMessage());
        }
        response.put("videoCodecP2p", codec);
        response.put("videoCodecSrs", codec);
        System.out.println("🎬 [编码下发] " + logTag + " 设备=" + username + " → " + codec);
        appendLoginPublishMode(response, username);
    }

    public static final String CFG_LOGIN_PUBLISH_IOS = "login.publish_mode.ios";
    public static final String CFG_LOGIN_PUBLISH_ANDROID = "login.publish_mode.android";

    /**
     * 登录页主按钮走哪种推流（总后台「App配置 → 登录推流方式」，iOS 默认 srs、Android 默认 srt）。
     * 只决定主按钮；左上角「老版本登录」恒 SRS，推流方式下发后的自动重登按下发的方式。
     */
    private void appendLoginPublishMode(Map<String, Object> response, String username) {
        try {
            User u = userRepository.findByUsername(username).orElse(null);
            if (u == null || u.getUserType() == null || !u.getUserType().isDeviceType()) return;
            // 平台按设备号前缀判：线上安卓账号绝大多数 user_type 也是 VIP_VIEW，不能按 user_type 分
            String mode = com.example.aidevicecontrol.util.DevicePlatform.isAndroid(u.getDeviceId())
                    ? systemConfigService.get(CFG_LOGIN_PUBLISH_ANDROID, "srt")
                    : systemConfigService.get(CFG_LOGIN_PUBLISH_IOS, "srs");
            response.put("loginPublishMode", "srs".equalsIgnoreCase(mode) ? "srs" : "srt");
        } catch (Exception e) {
            System.err.println("登录推流方式下发失败: " + e.getMessage());
        }
    }

    /** §56.27 按设备账号解析编码：devices 覆盖(h264/h265)优先 → 系统默认 → 兜底 h264 */
    private String resolveVideoCodecForDevice(String username) {
        String def = "h264";
        try {
            String json = systemConfigService.get(
                    com.example.aidevicecontrol.service.SystemConfigService.VIDEO_CODEC_CONFIG, null);
            if (json != null && !json.trim().isEmpty()) {
                com.fasterxml.jackson.databind.ObjectMapper om = new com.fasterxml.jackson.databind.ObjectMapper();
                @SuppressWarnings("unchecked")
                Map<String, Object> cfg = om.readValue(json, Map.class);
                String d = strictCodecOrNull(cfg.get("default"));
                if (d != null) def = d;
                Object devices = cfg.get("devices");
                if (username != null && devices instanceof Map) {
                    String dev = strictCodecOrNull(((Map<?, ?>) devices).get(username.trim()));
                    if (dev != null) return dev;
                }
            }
        } catch (Exception e) {
            System.err.println("解析 video.codec.config 失败: " + e.getMessage());
        }
        return def;
    }

    /** 严格解析：只认 h264/h265，其它（空值、写错的值）返回 null */
    private String strictCodecOrNull(Object v) {
        if (v == null) return null;
        String s = v.toString().trim().toLowerCase();
        if ("h264".equals(s) || "h265".equals(s)) return s;
        return null;
    }

    /**
     * 登录响应附加 iOS 三链路配置（滤镜默认值 + switches/硬件/LUT）
     */
    private void appendIosPipelineToResponse(Map<String, Object> response, String logTag) {
        try {
            com.fasterxml.jackson.databind.ObjectMapper om = new com.fasterxml.jackson.databind.ObjectMapper();
            Map<String, Object> iosPipeline = new HashMap<>();
            Map<String, Object> extra = om.readValue(systemConfigService.getIosPipelineJson(), Map.class);
            iosPipeline.put("switches", extra.get("switches"));
            iosPipeline.put("hardware", extra.get("hardware"));
            iosPipeline.put("lut", extra.get("lut"));
            iosPipeline.put("filter", om.readValue(systemConfigService.getIosFilterDefaultsJson(), Map.class));
            response.put("iosPipeline", iosPipeline);
        } catch (Exception e) {
            System.err.println("获取iOS三链路配置失败(" + logTag + "): " + e.getMessage());
        }
    }

    /**
     * ⭐ §77 下发自带摄像头 5 档「分辨率 / 帧率 / 码率」配置（总后台 运营配置→App配置 可改）。
     *
     * 原来这些数值硬编码在两端的 calculateLadder 里，运营调个码率就得改代码发版，iOS 还要等审核。
     * 现在登录时按平台下发，客户端落盘覆盖内置默认值。
     *
     * **按平台分开下发**：iOS 与 Android 同档数值本来就不同（iOS P4K 上限 7000、Android 5500），
     * 一份配置强行统一两端只会把其中一端调坏，所以配置里分 android / ios 两棵子树，这里只取本平台那份。
     *
     * **没配置就不下发这个字段**（而不是下发空对象）——客户端收不到即用内置默认值，
     * 老后端/新客户端组合也安全。
     */
    private void appendVideoLadder(Map<String, Object> response,
                                   com.example.aidevicecontrol.entity.User user, String logTag) {
        try {
            String json = systemConfigService.get(
                    com.example.aidevicecontrol.service.SystemConfigService.VIDEO_LADDER_CONFIG, null);
            if (json == null || json.trim().isEmpty()) return;
            com.fasterxml.jackson.databind.ObjectMapper om = new com.fasterxml.jackson.databind.ObjectMapper();
            @SuppressWarnings("unchecked")
            Map<String, Object> cfg = om.readValue(json, Map.class);
            boolean isAndroid = user != null
                    && user.getUserType() == com.example.aidevicecontrol.enums.UserType.ANDROID_VIEW;
            String platform = isAndroid ? "android" : "ios";
            Object node = cfg.get(platform);
            if (node instanceof Map && !((Map<?, ?>) node).isEmpty()) {
                response.put("videoLadder", node);
                System.out.println("📐 [档位下发§77] " + logTag + " 平台=" + platform
                        + " 账号=" + (user == null ? "?" : user.getUsername()));
            }
        } catch (Exception e) {
            System.err.println("获取视频档位配置失败(" + logTag + "): " + e.getMessage());
        }
    }

    /**
     * §127 OTG 外接摄像头最高帧率（总后台 运营配置→App配置，system_config otg.max.fps，0=不限）。
     * 始终下发（含 0），后台改回「不限」时客户端能清掉旧值；只有 OTG 专版读这个字段。
     */
    private void appendOtgMaxFps(Map<String, Object> response) {
        int fps = 0;
        try {
            String v = systemConfigService.get(
                    com.example.aidevicecontrol.service.SystemConfigService.OTG_MAX_FPS, null);
            if (v != null && !v.trim().isEmpty()) fps = Math.max(0, Integer.parseInt(v.trim()));
        } catch (Exception e) {
            System.err.println("获取OTG最高帧率失败: " + e.getMessage());
        }
        response.put("otgMaxFps", fps);
    }

    /**
     * 默认 ICE 服务器列表（数据库未配置时的兜底）
     */
    private java.util.List<Map<String, Object>> getDefaultIceServers() {
        java.util.List<Map<String, Object>> servers = new java.util.ArrayList<>();
        
        Map<String, Object> qqStun = new java.util.HashMap<>();
        qqStun.put("urls", java.util.List.of("stun:stun.qq.com:3478"));
        qqStun.put("region", "cn");
        servers.add(qqStun);
        
        Map<String, Object> googleStun = new java.util.HashMap<>();
        googleStun.put("urls", java.util.List.of("stun:stun.l.google.com:19302"));
        googleStun.put("region", "global");
        servers.add(googleStun);
        
        return servers;
    }
}