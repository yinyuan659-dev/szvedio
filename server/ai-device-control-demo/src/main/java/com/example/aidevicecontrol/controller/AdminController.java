package com.example.aidevicecontrol.controller;

import com.example.aidevicecontrol.entity.*;
import com.example.aidevicecontrol.service.AdminService;
import com.example.aidevicecontrol.service.AgentService;
import com.example.aidevicecontrol.service.ActivationService;
import com.example.aidevicecontrol.service.TransferService;
import com.example.aidevicecontrol.service.MemberService;
import com.example.aidevicecontrol.service.StreamIpConfigService;
import com.example.aidevicecontrol.service.UserService;
import com.example.aidevicecontrol.service.MessageService;
import com.example.aidevicecontrol.service.SystemConfigService;
import com.example.aidevicecontrol.service.TrialTimeService;
import com.example.aidevicecontrol.service.SrsStreamService;
import com.example.aidevicecontrol.service.DeviceStateService;
import com.example.aidevicecontrol.service.PcActivationService;
import com.example.aidevicecontrol.service.IpLocationService;
import com.example.aidevicecontrol.repository.UserRepository;
import com.example.aidevicecontrol.repository.UserSpecifications;
import com.example.aidevicecontrol.repository.AdminRepository;
import com.example.aidevicecontrol.repository.AgentRepository;
import com.example.aidevicecontrol.repository.AgentRelationRepository;
import com.example.aidevicecontrol.repository.ActivationCodeRepository;
import com.example.aidevicecontrol.repository.ActivationLogRepository;
import com.example.aidevicecontrol.repository.PcActivationLogRepository;
import com.example.aidevicecontrol.repository.PcActivationCodeRepository;
import com.example.aidevicecontrol.repository.PcDeviceActivationRepository;
import com.example.aidevicecontrol.repository.MemberChangeLogRepository;
import com.example.aidevicecontrol.repository.DeviceBindingRepository;
import com.example.aidevicecontrol.repository.TransferLogRepository;
import com.example.aidevicecontrol.repository.QuotaLogRepository;
import com.example.aidevicecontrol.task.AccountCleanupTask;
import com.example.aidevicecontrol.util.JwtUtil;
import com.example.aidevicecontrol.util.NodeAssignExpiry;
import jakarta.servlet.http.HttpServletRequest;

import java.time.LocalDateTime;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * 管理后台控制器
 */
@RestController
@RequestMapping("/api/admin")
@CrossOrigin(origins = "*")
public class AdminController {
    
    @Autowired
    private AdminService adminService;

    @Autowired
    private com.example.aidevicecontrol.service.LoginGuardService loginGuardService;
    
    @Autowired
    private AgentService agentService;
    
    @Autowired
    private ActivationService activationService;
    
    @Autowired
    private TransferService transferService;

    @Autowired
    private com.example.aidevicecontrol.service.AgentTransferService agentTransferService;
    
    @Autowired
    private MemberService memberService;
    
    @Autowired
    private UserRepository userRepository;
    
    @Autowired
    private AdminRepository adminRepository;
    
    @Autowired
    private JwtUtil jwtUtil;
    
    @Autowired
    private AccountCleanupTask accountCleanupTask;

    @Autowired
    private com.example.aidevicecontrol.task.LogRetentionTask logRetentionTask;
    
    @Autowired
    private StreamIpConfigService streamIpConfigService;
    
    @Autowired
    private UserService userService;
    
    @Autowired
    private TrialTimeService trialTimeService;

    @Autowired
    private com.example.aidevicecontrol.service.OtgTrialService otgTrialService;
    
    @Autowired
    private MessageService messageService;
    
    @Autowired
    private SystemConfigService systemConfigService;

    @Autowired
    private com.example.aidevicecontrol.service.DeviceKeyService deviceKeyService;

    /**
     * ⭐ §72 重置设备硬件公钥：用户换机/重装（Android 重装丢 Keystore）在「强制硬件密钥」开启时会被拒登，
     * 客服核实后在总后台重置该设备号，用户下次登录重新认领新公钥。
     */
    @org.springframework.web.bind.annotation.PostMapping("/device-key/clear")
    public org.springframework.http.ResponseEntity<?> clearDeviceKey(
            @org.springframework.web.bind.annotation.RequestBody java.util.Map<String, String> body) {
        String deviceId = body.get("deviceId");
        if (deviceId == null || deviceId.isBlank()) {
            return org.springframework.http.ResponseEntity.badRequest()
                    .body(java.util.Map.of("error", "deviceId 不能为空"));
        }
        boolean had = deviceKeyService.hasKey(deviceId);
        deviceKeyService.clearKey(deviceId);
        return org.springframework.http.ResponseEntity.ok(
                java.util.Map.of("success", true, "hadKey", had, "deviceId", deviceId.trim()));
    }

    /**
     * 账号单独的芯片验证开关，优先于总开关 device.hwkey.required：mode = follow（跟随总开关）/ on（强制开）/ off（强制关）。
     * 强制开：登录必须带芯片签名且对上该设备号已登记的公钥（没登记过的首次登录照常认领）。
     */
    @org.springframework.web.bind.annotation.PostMapping("/users/{id}/hwkey-mode")
    public org.springframework.http.ResponseEntity<?> setHwkeyMode(
            @org.springframework.web.bind.annotation.PathVariable("id") Long id,
            @org.springframework.web.bind.annotation.RequestBody java.util.Map<String, String> body) {
        String mode = body.get("mode") == null ? "" : body.get("mode").trim();
        Integer v;
        switch (mode) {
            case "follow": v = null; break;
            case "on": v = 1; break;
            case "off": v = 0; break;
            default:
                return org.springframework.http.ResponseEntity.badRequest()
                        .body(java.util.Map.of("error", "mode 只能是 follow / on / off"));
        }
        User user = userRepository.findById(id).orElse(null);
        if (user == null) {
            return org.springframework.http.ResponseEntity.badRequest().body(java.util.Map.of("error", "用户不存在"));
        }
        if (user.getUserType() == null || !user.getUserType().isDeviceType()) {
            return org.springframework.http.ResponseEntity.badRequest().body(java.util.Map.of("error", "只有手机端账号有芯片验证"));
        }
        user.setHwkeyMode(v);
        userRepository.save(user);
        boolean hasKey = user.getDeviceId() != null && deviceKeyService.hasKey(user.getDeviceId());
        System.out.println("🔐 [芯片验证] 账号 " + user.getUsername() + " 单独开关 → " + mode
                + "（设备号 " + user.getDeviceId() + "，已登记公钥=" + hasKey + "）");
        return org.springframework.http.ResponseEntity.ok(
                java.util.Map.of("success", true, "hwkeyMode", mode, "hasKey", hasKey));
    }

    /**
     * 解除账号登录锁定（密码连错 login_guard_user_fails 次后锁 login_guard_user_block_minutes 分钟）。
     * 只清这个账号的失败计数和锁定，IP 封禁不动；仅管理员（代理不在 AgentAdminAccess 放行规则里）。
     */
    @PostMapping("/users/{id}/unlock-login")
    public ResponseEntity<?> unlockLogin(@PathVariable("id") Long id,
                                         @RequestHeader(value = "Authorization", required = false) String authHeader,
                                         HttpServletRequest httpRequest) {
        User user = userRepository.findById(id).orElse(null);
        if (user == null) {
            return ResponseEntity.badRequest().body(Map.of("error", "用户不存在"));
        }
        Long left = loginGuardService.clearUserLock(user.getUsername());
        System.out.println("🔓 [登录限制] 管理员 " + getAdminUsernameFromToken(authHeader)
                + "（IP " + loginGuardService.clientIp(httpRequest) + "）解除账号 " + user.getUsername()
                + " 的登录锁定：" + (left == null ? "原本没锁" : "原剩 " + left + " 秒"));
        String msg = left == null ? "该账号当前没有被锁定（失败次数已清零）"
                : "已解除登录锁定（原本还要锁 " + Math.max(1, (left + 59) / 60) + " 分钟）";
        return ResponseEntity.ok(Map.of("success", true, "wasLocked", left != null, "message", msg));
    }

    @Autowired
    private org.springframework.messaging.simp.SimpMessagingTemplate messagingTemplate;

    /**
     * 让手机端 App 退出程序：往账号当前设备号的配置频道推 EXIT_APP，App 核对设备号后停推流、直接结束进程（不提示）。
     * 只有 App 连着 WebSocket 才收得到；仅管理员。
     */
    @PostMapping("/users/{id}/exit-app")
    public ResponseEntity<?> exitApp(@PathVariable("id") Long id,
                                     @RequestHeader(value = "Authorization", required = false) String authHeader,
                                     HttpServletRequest httpRequest) {
        User user = userRepository.findById(id).orElse(null);
        if (user == null) {
            return ResponseEntity.badRequest().body(Map.of("error", "用户不存在"));
        }
        if (user.getUserType() == null || !user.getUserType().isDeviceType()) {
            return ResponseEntity.badRequest().body(Map.of("error", "只有手机端账号能退出程序"));
        }
        String deviceId = user.getDeviceId() == null ? "" : user.getDeviceId().trim();
        if (deviceId.isEmpty()) {
            return ResponseEntity.badRequest().body(Map.of("error", "这个账号还没有设备号（没登录过手机）"));
        }
        boolean online = deviceStateService.isDeviceOnlineForUser(deviceId, user.getUsername());
        Map<String, Object> cmd = new HashMap<>();
        cmd.put("type", "EXIT_APP");
        cmd.put("deviceId", deviceId);
        cmd.put("timestamp", System.currentTimeMillis());
        messagingTemplate.convertAndSend("/topic/device/" + deviceId + "/config", cmd);
        System.out.println("🚪 [退出程序] 管理员 " + getAdminUsernameFromToken(authHeader)
                + "（IP " + loginGuardService.clientIp(httpRequest) + "）让账号 " + user.getUsername()
                + " 的手机退出程序：设备号 " + deviceId + "，推流中=" + online);
        String msg = online ? "已发送退出指令" : "已发送退出指令（手机当前没在推流，App 没开着就收不到）";
        return ResponseEntity.ok(Map.of("success", true, "online", online, "deviceId", deviceId, "message", msg));
    }

    @Autowired
    private com.example.aidevicecontrol.service.PcAccountRenameService pcAccountRenameService;

    /**
     * 修改 PC 账号登录名 / 昵称（可顺带改登录密码），应对泄露的 PC 账号。只有管理员（代理走 /api/agent/pc-accounts/{id}/rename）。
     * Body: { newUsername?, newNickname?, newPassword? }，留空 = 不改
     */
    @PostMapping("/users/{id}/pc-rename")
    public ResponseEntity<?> renamePcAccount(@PathVariable("id") Long id, @RequestBody Map<String, String> body,
                                             @RequestHeader(value = "Authorization", required = false) String authHeader,
                                             HttpServletRequest httpRequest) {
        try {
            Map<String, Object> r = new HashMap<>(pcAccountRenameService.rename(id, body.get("newUsername"), body.get("newNickname"),
                    body.get("newPassword"), getAdminIdFromToken(authHeader), null,
                    getAdminUsernameFromToken(authHeader), loginGuardService.clientIp(httpRequest)));
            r.put("success", true);
            r.put("message", "已修改");
            return ResponseEntity.ok(r);
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage() == null ? "修改失败" : e.getMessage()));
        }
    }

    /** PC 登录验证码设置：mode = off / always / users:账号1,账号2；type = word_click / slider / math / random */
    @GetMapping("/security/pc-captcha")
    public ResponseEntity<?> getPcCaptcha() {
        return ResponseEntity.ok(Map.of(
                "mode", systemConfigService.get(com.example.aidevicecontrol.service.CaptchaService.MODE_KEY, "off"),
                "type", systemConfigService.get(com.example.aidevicecontrol.service.CaptchaService.TYPE_KEY, "word_click")));
    }

    @PostMapping("/security/pc-captcha")
    public ResponseEntity<?> setPcCaptcha(@RequestBody Map<String, String> body,
                                          @RequestHeader(value = "Authorization", required = false) String authHeader,
                                          HttpServletRequest httpRequest) {
        String mode = body.get("mode") == null ? null : body.get("mode").trim();
        String type = body.get("type") == null ? null : body.get("type").trim().toLowerCase();
        if (mode != null) {
            boolean ok = mode.equals("off") || mode.equals("always");
            if (mode.toLowerCase().startsWith("users:")) {
                String[] us = mode.substring(6).split(",");
                ok = us.length <= 50;
                StringBuilder norm = new StringBuilder("users:");
                for (String u : us) {
                    String s = u.trim();
                    if (s.isEmpty()) continue;
                    if (!s.matches("[A-Za-z0-9_.@-]{1,50}")) { ok = false; break; }
                    if (norm.length() > 6) norm.append(',');
                    norm.append(s);
                }
                if (norm.length() == 6) ok = false;
                mode = norm.toString();
            }
            if (!ok) {
                return ResponseEntity.badRequest().body(Map.of("error", "要求方式只能是 off / always / users:账号1,账号2（最多 50 个）"));
            }
        }
        if (type != null && !com.example.aidevicecontrol.service.CaptchaService.TYPE_OPTIONS.contains(type)) {
            return ResponseEntity.badRequest().body(Map.of("error", "验证方式只能是 word_click / slider / math / random"));
        }
        if (mode != null) {
            systemConfigService.set(com.example.aidevicecontrol.service.CaptchaService.MODE_KEY, mode, "PC 登录验证码：off / always / users:账号,…");
        }
        if (type != null) {
            systemConfigService.set(com.example.aidevicecontrol.service.CaptchaService.TYPE_KEY, type, "PC 登录验证码方式：word_click / slider / math / random");
        }
        System.out.println("🧩 [PC验证码] 管理员 " + getAdminUsernameFromToken(authHeader) + "（IP " + loginGuardService.clientIp(httpRequest)
                + "）设置 mode=" + mode + " type=" + type);
        return getPcCaptcha();
    }

    @Autowired
    private IpLocationService ipLocationService;

    /**
     * §104 IP 归属地查询（总后台用户管理列表「查询」按钮，手动触发）。
     * 走已有的 ip2region 离线库，微秒级，不出外网。
     * 返回 { ip, country, region, city, isp, carrier, location }，location 是拼好的一行文案。
     */
    @GetMapping("/ip-location")
    public ResponseEntity<?> queryIpLocation(@RequestParam String ip) {
        if (ip == null || ip.isBlank()) {
            return ResponseEntity.badRequest().body(Map.of("error", "ip 不能为空"));
        }
        Map<String, String> info = ipLocationService.queryIpInfo(ip.trim());
        StringBuilder loc = new StringBuilder();
        for (String k : new String[]{"country", "region", "city"}) {
            String v = info.get(k);
            if (v != null && !v.isEmpty() && !"0".equals(v)) {
                if (loc.length() > 0) loc.append(' ');
                loc.append(v);
            }
        }
        String isp = info.get("isp");
        if (isp != null && !isp.isEmpty() && !"未知".equals(isp) && !"缓存".equals(isp) && !"未初始化".equals(isp)) {
            if (loc.length() > 0) loc.append(' ');
            loc.append(isp);
        }
        Map<String, Object> resp = new HashMap<>(info);
        resp.put("location", loc.length() > 0 ? loc.toString() : "未知");
        resp.put("initialized", ipLocationService.isInitialized());
        return ResponseEntity.ok(resp);
    }
    
    @Autowired
    private SrsStreamService srsStreamService;
    
    @Autowired
    private DeviceStateService deviceStateService;
    
    @Autowired
    private PcActivationService pcActivationService;
    
    @Autowired
    private AgentRepository agentRepository;
    
    @Autowired
    private AgentRelationRepository agentRelationRepository;
    
    @Autowired
    private ActivationCodeRepository activationCodeRepository;

    @Autowired
    private com.example.aidevicecontrol.service.CodeLevelService codeLevelService;
    
    @Autowired
    private ActivationLogRepository activationLogRepository;
    
    @Autowired
    private PcActivationLogRepository pcActivationLogRepository;
    
    @Autowired
    private PcActivationCodeRepository pcActivationCodeRepository;
    
    @Autowired
    private PcDeviceActivationRepository pcDeviceActivationRepository;
    
    @Autowired
    private MemberChangeLogRepository memberChangeLogRepository;
    
    @Autowired
    private DeviceBindingRepository deviceBindingRepository;
    
    @Autowired
    private TransferLogRepository transferLogRepository;
    
    @Autowired
    private QuotaLogRepository quotaLogRepository;
    
    /**
     * 管理员登录
     */
    @PostMapping("/login")
    public ResponseEntity<?> login(@RequestBody Map<String, String> request) {
        try {
            String username = request.get("username");
            String password = request.get("password");
            
            if (username == null || password == null) {
                return ResponseEntity.badRequest().body(Map.of("error", "用户名和密码不能为空"));
            }
            
            String blocked = loginGuardService.checkBlocked("admin:" + username);
            if (blocked != null) {
                return ResponseEntity.status(429).body(Map.of("error", blocked));
            }
            Optional<Admin> adminOpt = adminService.authenticate(username, password);
            if (adminOpt.isEmpty()) {
                loginGuardService.recordFailure("admin:" + username);
                return ResponseEntity.badRequest().body(Map.of("error", "用户名或密码错误"));
            }
            loginGuardService.recordSuccess("admin:" + username);
            
            Admin admin = adminOpt.get();
            
            // 生成JWT
            String token = jwtUtil.generateToken(admin.getUsername(), "ADMIN", null);
            
            Map<String, Object> response = new HashMap<>();
            response.put("token", token);
            response.put("id", admin.getId());
            response.put("username", admin.getUsername());
            response.put("nickname", admin.getNickname());
            response.put("role", admin.getRole());
            response.put("roleName", admin.getRoleName());
            
            return ResponseEntity.ok(response);
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }
    
    /**
     * 获取仪表盘统计
     */
    @GetMapping("/dashboard")
    public ResponseEntity<?> getDashboard() {
        try {
            Map<String, Object> stats = adminService.getDashboardStats();
            return ResponseEntity.ok(stats);
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }
    
    /**
     * 按月查询各等级会员数量
     * GET /api/admin/dashboard/monthly-stats?year=2026&month=4
     * 
     * 返回:
     * {
     *   "year": 2026, "month": 4,
     *   "newUsers": 50,           // 当月新注册iOS用户
     *   "activatedTotal": 30,     // 当月激活总数（不含日试用）
     *   "dailyTrial": 6,          // 当月日试用激活数（从激活码表统计）
     *   "level1": 10,             // 标清
     *   "level2": 8,              // 高清
     *   "level3": 7,              // 超清
     *   "level4": 5               // 4K
     * }
     */
    @GetMapping("/dashboard/monthly-stats")
    public ResponseEntity<?> getMonthlyStats(
            @RequestParam(required = false) Integer year,
            @RequestParam(required = false) Integer month) {
        try {
            java.time.LocalDate now = java.time.LocalDate.now();
            int y = year != null ? year : now.getYear();
            int m = month != null ? month : now.getMonthValue();

            Map<String, Object> stats = new HashMap<>();
            stats.put("year", y);
            stats.put("month", m);

            // 当月新注册iOS用户数
            stats.put("newUsers", userRepository.countIosUsersByMonth(y, m));

            // 当月各等级激活数（按激活时间，已排除日试用）
            stats.put("activatedTotal", userRepository.countIosActivatedByMonth(y, m));
            stats.put("level1", userRepository.countIosActivatedByLevelAndActivationMonth(1, y, m)); // 标清
            stats.put("level2", userRepository.countIosActivatedByLevelAndActivationMonth(2, y, m)); // 高清
            stats.put("level3", userRepository.countIosActivatedByLevelAndActivationMonth(3, y, m)); // 超清
            stats.put("level4", userRepository.countIosActivatedByLevelAndActivationMonth(4, y, m)); // 4K
            stats.put("level5", userRepository.countIosActivatedByLevelAndActivationMonth(5, y, m)); // 第 5 级（超超高帧）
            stats.put("level5Name", com.example.aidevicecontrol.util.LevelNames.level5());

            // 当月日试用激活数（从激活码表统计，到期被清理的用户也不丢数）
            stats.put("dailyTrial", activationCodeRepository.countDailyTrialUsedByMonth(y, m));

            // 当月 OTG 等级码开通数（OTG-1~OTG-4，从激活码表统计）
            for (int lv = 1; lv <= 4; lv++) stats.put("otgLevel" + lv, activationCodeRepository.countOtgUsedByLevelAndMonth(lv, y, m));

            return ResponseEntity.ok(stats);
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }

    /**
     * §104.9 仪表盘「当月开通详情」弹框
     * GET /api/admin/dashboard/monthly-activations?year=2026&month=9
     * 返回该月全部成功激活逐条明细（正式 / 升级 / 日试用 一起给，前端按 codeType 分 tab），
     * 字段与 文档\会员开通明细核查.sh 第 H 表同口径：时间 / 代理 / 账号 / 昵称 / 平台 / 码类型 / 开通等级 / 方式 / 当前等级 / 当前到期 / 现状。
     */
    @GetMapping("/dashboard/monthly-activations")
    public ResponseEntity<?> getMonthlyActivations(
            @RequestParam(required = false) Integer year,
            @RequestParam(required = false) Integer month) {
        try {
            java.time.LocalDate now = java.time.LocalDate.now();
            int y = year != null ? year : now.getYear();
            int m = month != null ? month : now.getMonthValue();
            LocalDateTime start = java.time.LocalDate.of(y, m, 1).atStartOfDay();
            LocalDateTime end = start.plusMonths(1);
            LocalDateTime nowTs = LocalDateTime.now();

            // §104.12 移机链前溯：一次把 transfer_logs 全表拉进内存（量小，几百条），按转出方 A 建索引，
            // 每条激活记录从「激活时的账号」沿 A→B 边一路走到链尾（最新持有者），避免逐行查库 / 逐行点击。
            Map<Long, List<TransferLog>> outboundByUser = new HashMap<>();
            for (TransferLog tl : transferLogRepository.findAll()) {
                if (tl.getUserAId() == null) continue;
                outboundByUser.computeIfAbsent(tl.getUserAId(), k -> new java.util.ArrayList<>()).add(tl);
            }
            for (List<TransferLog> l : outboundByUser.values()) {
                l.sort(java.util.Comparator.comparing(TransferLog::getCreatedAt,
                        java.util.Comparator.nullsLast(java.util.Comparator.naturalOrder())));
            }

            List<Map<String, Object>> items = new java.util.ArrayList<>();
            java.util.Set<Long> finalHolderIds = new java.util.HashSet<>();
            int formal = 0, upgrade = 0, trial = 0, srt = 0, otg = 0;
            for (Object[] r : activationLogRepository.findMonthlyActivationDetails(start, end)) {
                Map<String, Object> it = new HashMap<>();
                it.put("createdAt", r[0] != null ? r[0].toString() : null);
                Integer codeType = r[1] != null ? ((Number) r[1]).intValue() : null;
                it.put("codeType", codeType);
                // SRT码(5) 与会员等级无关：移机只搬等级，不追移机链；现状看 SRT全码 的开通状态与到期时间。
                //   OTG码(4) = OTG-1~OTG-4 等级码，和正式开通同口径（只是单独计数 / 单独 tab）
                boolean srtRow = codeType != null && codeType == ActivationCode.CODE_TYPE_SRT_FULL;
                boolean otgRow = codeType != null && codeType == ActivationCode.CODE_TYPE_OTG;
                it.put("level", r[2] != null ? ((Number) r[2]).intValue() : null);
                it.put("deviceInfo", r[3]);
                it.put("username", r[4]);
                it.put("nickname", r[5]);
                String deviceId = r[6] != null ? r[6].toString().toLowerCase() : "";
                // 类型：iOS / Android / Android-otg（与 TransferService.platformClass 同口径）
                it.put("platform", deviceId.isEmpty() ? "-" : com.example.aidevicecontrol.util.DevicePlatform.displayName(deviceId));
                it.put("agentUsername", r[7]);
                it.put("agentNickname", r[8]);
                Integer uActivated = r[9] != null ? ((Number) r[9]).intValue() : null;
                it.put("currentLevel", r[10] != null ? ((Number) r[10]).intValue() : null);
                Object exp = r[11];
                it.put("currentExpireAt", exp != null ? exp.toString() : null);
                it.put("activationCode", r.length > 13 ? r[13] : null);

                // §104.12 从激活时的账号出发，沿激活之后的移机记录一路走到链尾
                Long actUserId = r.length > 14 && r[14] != null ? ((Number) r[14]).longValue() : null;
                LocalDateTime actAt = toLdt(r[0]);
                List<String> chainNames = new java.util.ArrayList<>();
                Long finalHolderId = actUserId;
                LocalDateTime lastTransferAt = null;
                if (actUserId != null && !srtRow) {
                    Long cur = actUserId;
                    LocalDateTime afterTime = actAt;
                    java.util.Set<Long> seenLogs = new java.util.HashSet<>();
                    for (int hop = 0; hop < 64; hop++) {
                        TransferLog next = null;
                        for (TransferLog tl : outboundByUser.getOrDefault(cur, java.util.Collections.emptyList())) {
                            if (afterTime == null || (tl.getCreatedAt() != null && tl.getCreatedAt().isAfter(afterTime))) {
                                next = tl;
                                break;
                            }
                        }
                        if (next == null || (next.getId() != null && !seenLogs.add(next.getId()))) break;
                        if (next.getUserBId() != null && next.getUserBId().equals(cur)) {
                            // 自己移给自己（§104.1 修复前的历史脏数据），不算换手，只推进时间
                            afterTime = next.getCreatedAt();
                            continue;
                        }
                        chainNames.add(next.getUserBUsername() != null ? next.getUserBUsername() : ("#" + next.getUserBId()));
                        cur = next.getUserBId();
                        afterTime = next.getCreatedAt();
                        lastTransferAt = next.getCreatedAt();
                        finalHolderId = cur;
                    }
                }
                boolean transferred = !chainNames.isEmpty();
                it.put("transferred", transferred);
                it.put("transferHops", chainNames.size());
                it.put("transferTo", transferred ? chainNames.get(chainNames.size() - 1) : null);
                it.put("transferChain", transferred
                        ? (r[4] != null ? r[4].toString() : "#" + actUserId) + " → " + String.join(" → ", chainNames)
                        : null);
                it.put("transferAt", lastTransferAt != null ? lastTransferAt.toString() : null);
                it.put("finalHolderId", transferred ? finalHolderId : null);
                if (transferred && finalHolderId != null) finalHolderIds.add(finalHolderId);

                if (srtRow) {
                    Object flag = r.length > 18 ? r[15] : null;
                    uActivated = flag != null ? ((Number) flag).intValue() : null;
                    exp = r.length > 18 ? r[16] : null;
                    it.put("currentLevel", null);
                    it.put("currentExpireAt", exp != null ? exp.toString() : null);
                }
                String status;
                if (transferred) status = "已移走";
                else if (r[12] == null) status = "账号已删";
                else if (uActivated == null || uActivated != 1) status = srtRow ? "未开通" : "退回试用";
                else if (exp != null && toLdt(exp) != null && toLdt(exp).isBefore(nowTs)) status = "已过期";
                else status = "有效";
                it.put("status", status);
                items.add(it);
                // 升级 tab：主版升级码(2) + OTG 升级码(6)
                if (codeType != null && (codeType == 2 || codeType == ActivationCode.CODE_TYPE_OTG_UPGRADE)) upgrade++;
                else if (codeType != null && codeType == 3) trial++;
                else if (srtRow) srt++;
                else if (otgRow) otg++;
                else formal++;
            }

            // §104.12 链尾持有者的现状（一次 IN 查询），补到已移走的行上：移过去的那份会员现在还在不在
            if (!finalHolderIds.isEmpty()) {
                Map<Long, User> holders = new HashMap<>();
                for (User hu : userRepository.findAllById(finalHolderIds)) holders.put(hu.getId(), hu);
                for (Map<String, Object> it : items) {
                    Object fid = it.get("finalHolderId");
                    if (fid == null) continue;
                    User hu = holders.get((Long) fid);
                    String fs;
                    if (hu == null) fs = "账号已删";
                    else if (hu.getActivated() == null || hu.getActivated() != 1) fs = "退回试用";
                    else if (hu.getActivationExpireAt() != null && hu.getActivationExpireAt().isBefore(nowTs)) fs = "已过期";
                    else fs = "有效";
                    it.put("transferToNickname", hu != null ? hu.getNickname() : null);
                    it.put("transferToLevel", hu != null ? hu.getActivationLevel() : null);
                    it.put("transferToExpireAt", hu != null && hu.getActivationExpireAt() != null ? hu.getActivationExpireAt().toString() : null);
                    it.put("transferToStatus", fs);
                }
            }

            Map<String, Object> resp = new HashMap<>();
            resp.put("year", y);
            resp.put("month", m);
            resp.put("items", items);
            resp.put("formalCount", formal);
            resp.put("upgradeCount", upgrade);
            resp.put("trialCount", trial);
            resp.put("srtCount", srt);
            resp.put("otgCount", otg);
            return ResponseEntity.ok(resp);
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }

    private static LocalDateTime toLdt(Object o) {
        if (o instanceof LocalDateTime) return (LocalDateTime) o;
        if (o instanceof java.sql.Timestamp) return ((java.sql.Timestamp) o).toLocalDateTime();
        try { return LocalDateTime.parse(o.toString().replace(' ', 'T')); } catch (Exception e) { return null; }
    }

    /**
     * 按月查询各等级会员数量（批量查询多个月份，用于趋势图）
     * GET /api/admin/dashboard/monthly-stats-range?months=6
     * 返回最近N个月的统计数据
     */
    @GetMapping("/dashboard/monthly-stats-range")
    public ResponseEntity<?> getMonthlyStatsRange(
            @RequestParam(defaultValue = "6") int months) {
        try {
            List<Map<String, Object>> result = new java.util.ArrayList<>();
            java.time.LocalDate now = java.time.LocalDate.now();

            for (int i = months - 1; i >= 0; i--) {
                java.time.LocalDate target = now.minusMonths(i);
                int y = target.getYear();
                int m = target.getMonthValue();

                Map<String, Object> stats = new HashMap<>();
                stats.put("year", y);
                stats.put("month", m);
                stats.put("label", y + "-" + String.format("%02d", m));
                stats.put("newUsers", userRepository.countIosUsersByMonth(y, m));
                stats.put("activatedTotal", userRepository.countIosActivatedByMonth(y, m));
                stats.put("level1", userRepository.countIosActivatedByLevelAndActivationMonth(1, y, m));
                stats.put("level2", userRepository.countIosActivatedByLevelAndActivationMonth(2, y, m));
                stats.put("level3", userRepository.countIosActivatedByLevelAndActivationMonth(3, y, m));
                stats.put("level4", userRepository.countIosActivatedByLevelAndActivationMonth(4, y, m));
                stats.put("level5", userRepository.countIosActivatedByLevelAndActivationMonth(5, y, m));
                stats.put("level5Name", com.example.aidevicecontrol.util.LevelNames.level5());
                stats.put("dailyTrial", activationCodeRepository.countDailyTrialUsedByMonth(y, m));

                result.add(stats);
            }

            return ResponseEntity.ok(result);
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }

    // ==================== 代理管理 ====================
    
    /**
     * 获取代理列表
     */
    @GetMapping("/agents")
    public ResponseEntity<?> getAgents() {
        try {
            List<Agent> agents = agentService.getAllAgents();
            return ResponseEntity.ok(agents);
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }
    
    /**
     * 获取代理详情
     */
    @GetMapping("/agents/{id}")
    public ResponseEntity<?> getAgentDetail(@PathVariable Long id) {
        try {
            Map<String, Object> detail = agentService.getAgentDetail(id);
            return ResponseEntity.ok(detail);
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }
    
    /**
     * 创建代理
     */
    @PostMapping("/agents")
    public ResponseEntity<?> createAgent(@RequestBody Map<String, String> request,
                                         @RequestHeader("Authorization") String authHeader) {
        try {
            String username = request.get("username");
            String password = request.get("password");
            String nickname = request.get("nickname");
            String phone = request.get("phone");
            String type = request.get("type");  // 代理类型，默认为A
            
            if (username == null || password == null) {
                return ResponseEntity.badRequest().body(Map.of("error", "用户名和密码不能为空"));
            }
            
            // 获取当前管理员ID
            Long adminId = getAdminIdFromToken(authHeader);
            
            Agent agent = agentService.createAgent(username, password, nickname, phone, type, adminId);
            return ResponseEntity.ok(agent);
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }
    
    /**
     * 更新代理
     */
    @PutMapping("/agents/{id}")
    public ResponseEntity<?> updateAgent(@PathVariable Long id,
                                         @RequestBody Map<String, Object> request) {
        try {
            String nickname = (String) request.get("nickname");
            String phone = (String) request.get("phone");
            String type = (String) request.get("type");
            Integer status = request.get("status") != null ? 
                    Integer.parseInt(request.get("status").toString()) : null;
            
            Agent agent = agentService.updateAgent(id, nickname, phone, type, status);
            return ResponseEntity.ok(agent);
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }
    
    /**
     * 修改客户备注（空字符串 = 清空）
     * POST /api/admin/agents/{id}/remark  Body: { "remark": "..." }
     */
    @PostMapping("/agents/{id}/remark")
    public ResponseEntity<?> setAgentRemark(@PathVariable Long id, @RequestBody Map<String, Object> request) {
        try {
            Agent agent = agentRepository.findById(id).orElseThrow(() -> new RuntimeException("客户不存在"));
            String remark = request.get("remark") == null ? "" : String.valueOf(request.get("remark")).trim();
            if (remark.length() > 500) return ResponseEntity.badRequest().body(Map.of("error", "备注最多 500 字"));
            agent.setRemark(remark.isEmpty() ? null : remark);
            agentRepository.save(agent);
            return ResponseEntity.ok(Map.of("success", true, "remark", remark));
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }

    /**
     * 重置代理密码
     */
    @PostMapping("/agents/{id}/reset-password")
    public ResponseEntity<?> resetAgentPassword(@PathVariable Long id,
                                                @RequestBody Map<String, String> request) {
        try {
            String newPassword = request.get("newPassword");
            if (newPassword == null || newPassword.isEmpty()) {
                return ResponseEntity.badRequest().body(Map.of("error", "新密码不能为空"));
            }
            
            agentService.resetPassword(id, newPassword);
            return ResponseEntity.ok(Map.of("message", "密码重置成功"));
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }
    
    /**
     * 分配配额给代理
     * quotaType: 1=高清, 2=超清, 3=超高清, 4=超高帧, 5=超清升级码, 6=超高清升级码, 7=超高帧升级码, 8=日试用码, 9=移机码
     */
    @PostMapping("/agents/{id}/quota")
    public ResponseEntity<?> allocateQuota(@PathVariable Long id,
                                           @RequestBody Map<String, Object> request,
                                           @RequestHeader("Authorization") String authHeader) {
        try {
            // 支持新的quotaType参数，同时兼容旧的level参数
            Integer quotaType;
            if (request.containsKey("quotaType")) {
                quotaType = Integer.parseInt(request.get("quotaType").toString());
            } else {
                quotaType = Integer.parseInt(request.get("level").toString());
            }
            
            Integer amount = Integer.parseInt(request.get("amount").toString());
            String reason = (String) request.get("reason");
            
            if (quotaType < 1 || quotaType > 22) {
                return ResponseEntity.badRequest().body(Map.of("error", 
                    "无效的配额类型，有效值: 1=高清, 2=超清, 3=超高清, 4=超高帧, 5=超清升级码, 6=超高清升级码, 7=超高帧升级码, 8=日试用码, 9=移机码, 10=PC至尊版, 11=OTG码(旧), 12=SRT全码, 13~16=OTG-1~OTG-4, 17="
                    + com.example.aidevicecontrol.util.LevelNames.level5() + ", 18=" + Agent.getUpgradeLevelName(5) + ", 19=PC原画质, 20~22=OTG-2~OTG-4升级码"));
            }
            
            if (amount == 0) {
                return ResponseEntity.badRequest().body(Map.of("error", "数量不能为0"));
            }
            
            // 获取当前管理员信息
            String adminUsername = getAdminUsernameFromToken(authHeader);
            Long adminId = getAdminIdFromToken(authHeader);
            
            agentService.allocateQuota(id, quotaType, amount, adminId, adminUsername, reason);
            
            String actionMsg = amount > 0 ? "配额分配成功" : "配额扣减成功";
            return ResponseEntity.ok(Map.of("message", actionMsg));
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }
    
    // ==================== 代理权限管理 ====================
    
    /**
     * 设置代理的"管理代理"权限
     * POST /api/admin/agents/{id}/set-manage-permission
     * Body: { "canManageAgents": true }
     */
    @PostMapping("/agents/{id}/set-manage-permission")
    public ResponseEntity<?> setAgentManagePermission(@PathVariable Long id,
                                                       @RequestBody Map<String, Object> request) {
        try {
            Boolean canManageAgents = Boolean.parseBoolean(request.get("canManageAgents").toString());
            
            Agent agent = agentRepository.findById(id)
                    .orElseThrow(() -> new RuntimeException("客户不存在"));
            
            agent.setCanManageAgents(canManageAgents);
            agentRepository.save(agent);
            
            return ResponseEntity.ok(Map.of(
                "message", canManageAgents ? "已开启代理管理权限" : "已关闭代理管理权限",
                "canManageAgents", canManageAgents
            ));
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }
    
    /**
     * §56.10 设置代理的"移机"权限（开=可用直接移机/移机码，关=移机入口隐藏且后端拒绝）
     * POST /api/admin/agents/{id}/set-transfer-permission
     * Body: { "canTransfer": true }
     */
    @PostMapping("/agents/{id}/set-transfer-permission")
    public ResponseEntity<?> setAgentTransferPermission(@PathVariable Long id,
                                                        @RequestBody Map<String, Object> request) {
        try {
            Boolean canTransfer = Boolean.parseBoolean(request.get("canTransfer").toString());
            
            Agent agent = agentRepository.findById(id)
                    .orElseThrow(() -> new RuntimeException("客户不存在"));
            
            agent.setCanTransfer(canTransfer);
            agentRepository.save(agent);
            
            return ResponseEntity.ok(Map.of(
                "message", canTransfer ? "已开启移机权限" : "已关闭移机权限",
                "canTransfer", canTransfer
            ));
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }

    /**
     * §56.29 设置代理的「会员管理」菜单权限（关=代理后台隐藏会员管理菜单/路由拦截）
     * POST /api/admin/agents/{id}/set-manage-members-permission
     * Body: { "canManageMembers": true }
     */
    @PostMapping("/agents/{id}/set-manage-members-permission")
    public ResponseEntity<?> setAgentManageMembersPermission(@PathVariable Long id,
                                                             @RequestBody Map<String, Object> request) {
        try {
            Boolean canManageMembers = Boolean.parseBoolean(request.get("canManageMembers").toString());
            Agent agent = agentRepository.findById(id)
                    .orElseThrow(() -> new RuntimeException("客户不存在"));
            agent.setCanManageMembers(canManageMembers);
            agentRepository.save(agent);
            return ResponseEntity.ok(Map.of(
                "message", canManageMembers ? "已开启会员管理权限" : "已关闭会员管理权限",
                "canManageMembers", canManageMembers
            ));
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }

    /**
     * §56.29 设置代理的「操作日志」菜单权限（关=代理后台隐藏操作日志菜单/路由拦截）
     * POST /api/admin/agents/{id}/set-view-logs-permission
     * Body: { "canViewOperationLogs": true }
     */
    @PostMapping("/agents/{id}/set-view-logs-permission")
    public ResponseEntity<?> setAgentViewLogsPermission(@PathVariable Long id,
                                                        @RequestBody Map<String, Object> request) {
        try {
            Boolean canViewOperationLogs = Boolean.parseBoolean(request.get("canViewOperationLogs").toString());
            Agent agent = agentRepository.findById(id)
                    .orElseThrow(() -> new RuntimeException("客户不存在"));
            agent.setCanViewOperationLogs(canViewOperationLogs);
            agentRepository.save(agent);
            return ResponseEntity.ok(Map.of(
                "message", canViewOperationLogs ? "已开启操作日志权限" : "已关闭操作日志权限",
                "canViewOperationLogs", canViewOperationLogs
            ));
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }

    /**
     * §56.32 设置代理的「查看会员密码」权限（关=会员列表不返回明文密码、前端隐藏查看入口）
     * POST /api/admin/agents/{id}/set-view-member-password-permission
     * Body: { "canViewMemberPassword": true }
     */
    @PostMapping("/agents/{id}/set-view-member-password-permission")
    public ResponseEntity<?> setAgentViewMemberPasswordPermission(@PathVariable Long id,
                                                                  @RequestBody Map<String, Object> request) {
        try {
            Boolean canViewMemberPassword = Boolean.parseBoolean(request.get("canViewMemberPassword").toString());
            Agent agent = agentRepository.findById(id)
                    .orElseThrow(() -> new RuntimeException("客户不存在"));
            agent.setCanViewMemberPassword(canViewMemberPassword);
            agentRepository.save(agent);
            return ResponseEntity.ok(Map.of(
                "message", canViewMemberPassword ? "已开启查看会员密码权限" : "已关闭查看会员密码权限",
                "canViewMemberPassword", canViewMemberPassword
            ));
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }

    /**
     * §127 设置代理的「查看全部会员密码」权限（默认关=只能看自己激活码开通的会员的密码；开=搜索到的所有会员都能看）
     * POST /api/admin/agents/{id}/set-view-all-member-password-permission
     * Body: { "canViewAllMemberPassword": true }
     */
    @PostMapping("/agents/{id}/set-view-all-member-password-permission")
    public ResponseEntity<?> setAgentViewAllMemberPasswordPermission(@PathVariable Long id,
                                                                     @RequestBody Map<String, Object> request) {
        try {
            Boolean canViewAll = Boolean.parseBoolean(request.get("canViewAllMemberPassword").toString());
            Agent agent = agentRepository.findById(id)
                    .orElseThrow(() -> new RuntimeException("客户不存在"));
            agent.setCanViewAllMemberPassword(canViewAll);
            agentRepository.save(agent);
            return ResponseEntity.ok(Map.of(
                "message", canViewAll ? "已开启查看全部会员密码权限" : "已关闭查看全部会员密码权限（只能看自己开通的会员）",
                "canViewAllMemberPassword", canViewAll
            ));
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }

    /**
     * §56.32 设置代理的「搜索会员」权限（关=会员管理搜索框隐藏、接口带 keyword 拒绝）
     * POST /api/admin/agents/{id}/set-search-members-permission
     * Body: { "canSearchMembers": true }
     */
    @PostMapping("/agents/{id}/set-search-members-permission")
    public ResponseEntity<?> setAgentSearchMembersPermission(@PathVariable Long id,
                                                             @RequestBody Map<String, Object> request) {
        try {
            Boolean canSearchMembers = Boolean.parseBoolean(request.get("canSearchMembers").toString());
            Agent agent = agentRepository.findById(id)
                    .orElseThrow(() -> new RuntimeException("客户不存在"));
            agent.setCanSearchMembers(canSearchMembers);
            agentRepository.save(agent);
            return ResponseEntity.ok(Map.of(
                "message", canSearchMembers ? "已开启搜索会员权限" : "已关闭搜索会员权限",
                "canSearchMembers", canSearchMembers
            ));
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }

    /**
     * §56.32 设置代理的「重置会员」权限（关=会员管理重置密码按钮隐藏、接口拒绝）
     * POST /api/admin/agents/{id}/set-reset-members-permission
     * Body: { "canResetMembers": true }
     */
    @PostMapping("/agents/{id}/set-reset-members-permission")
    public ResponseEntity<?> setAgentResetMembersPermission(@PathVariable Long id,
                                                            @RequestBody Map<String, Object> request) {
        try {
            Boolean canResetMembers = Boolean.parseBoolean(request.get("canResetMembers").toString());
            Agent agent = agentRepository.findById(id)
                    .orElseThrow(() -> new RuntimeException("客户不存在"));
            agent.setCanResetMembers(canResetMembers);
            agentRepository.save(agent);
            return ResponseEntity.ok(Map.of(
                "message", canResetMembers ? "已开启重置会员权限" : "已关闭重置会员权限",
                "canResetMembers", canResetMembers
            ));
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }

    /**
     * §58 设置代理的「会员列表」权限（关=会员管理不展示列表，只能搜索出结果操作）
     * POST /api/admin/agents/{id}/set-view-member-list-permission
     */
    @PostMapping("/agents/{id}/set-view-member-list-permission")
    public ResponseEntity<?> setAgentViewMemberListPermission(@PathVariable Long id,
                                                              @RequestBody Map<String, Object> request) {
        try {
            Boolean canViewMemberList = Boolean.parseBoolean(request.get("canViewMemberList").toString());
            Agent agent = agentRepository.findById(id)
                    .orElseThrow(() -> new RuntimeException("客户不存在"));
            agent.setCanViewMemberList(canViewMemberList);
            agentRepository.save(agent);
            return ResponseEntity.ok(Map.of(
                "message", canViewMemberList ? "已开启会员列表权限" : "已关闭会员列表权限",
                "canViewMemberList", canViewMemberList
            ));
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }

    /**
     * §58 设置代理的「升级会员」权限（关=操作列升级按钮隐藏、升级码接口拒绝；顶部后台升级不受限）
     * POST /api/admin/agents/{id}/set-upgrade-members-permission
     */
    @PostMapping("/agents/{id}/set-upgrade-members-permission")
    public ResponseEntity<?> setAgentUpgradeMembersPermission(@PathVariable Long id,
                                                              @RequestBody Map<String, Object> request) {
        try {
            Boolean canUpgradeMembers = Boolean.parseBoolean(request.get("canUpgradeMembers").toString());
            Agent agent = agentRepository.findById(id)
                    .orElseThrow(() -> new RuntimeException("客户不存在"));
            agent.setCanUpgradeMembers(canUpgradeMembers);
            agentRepository.save(agent);
            return ResponseEntity.ok(Map.of(
                "message", canUpgradeMembers ? "已开启升级会员权限" : "已关闭升级会员权限",
                "canUpgradeMembers", canUpgradeMembers
            ));
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }

    /**
     * §58 设置代理的「改等级」权限（关=改等级按钮隐藏、接口拒绝）
     * POST /api/admin/agents/{id}/set-change-member-level-permission
     */
    @PostMapping("/agents/{id}/set-change-member-level-permission")
    public ResponseEntity<?> setAgentChangeMemberLevelPermission(@PathVariable Long id,
                                                                 @RequestBody Map<String, Object> request) {
        try {
            Boolean canChangeMemberLevel = Boolean.parseBoolean(request.get("canChangeMemberLevel").toString());
            Agent agent = agentRepository.findById(id)
                    .orElseThrow(() -> new RuntimeException("客户不存在"));
            agent.setCanChangeMemberLevel(canChangeMemberLevel);
            agentRepository.save(agent);
            return ResponseEntity.ok(Map.of(
                "message", canChangeMemberLevel ? "已开启改等级权限" : "已关闭改等级权限",
                "canChangeMemberLevel", canChangeMemberLevel
            ));
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }

    /**
     * §58 设置代理的「备注会员」权限（关=备注按钮隐藏、接口拒绝）
     * POST /api/admin/agents/{id}/set-remark-members-permission
     */
    @PostMapping("/agents/{id}/set-remark-members-permission")
    public ResponseEntity<?> setAgentRemarkMembersPermission(@PathVariable Long id,
                                                             @RequestBody Map<String, Object> request) {
        try {
            Boolean canRemarkMembers = Boolean.parseBoolean(request.get("canRemarkMembers").toString());
            Agent agent = agentRepository.findById(id)
                    .orElseThrow(() -> new RuntimeException("客户不存在"));
            agent.setCanRemarkMembers(canRemarkMembers);
            agentRepository.save(agent);
            return ResponseEntity.ok(Map.of(
                "message", canRemarkMembers ? "已开启备注会员权限" : "已关闭备注会员权限",
                "canRemarkMembers", canRemarkMembers
            ));
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }

    /**
     * §58 设置代理的「封禁会员」权限（关=封禁/解封按钮隐藏、接口拒绝）
     * POST /api/admin/agents/{id}/set-ban-members-permission
     */
    @PostMapping("/agents/{id}/set-ban-members-permission")
    public ResponseEntity<?> setAgentBanMembersPermission(@PathVariable Long id,
                                                          @RequestBody Map<String, Object> request) {
        try {
            Boolean canBanMembers = Boolean.parseBoolean(request.get("canBanMembers").toString());
            Agent agent = agentRepository.findById(id)
                    .orElseThrow(() -> new RuntimeException("客户不存在"));
            agent.setCanBanMembers(canBanMembers);
            agentRepository.save(agent);
            return ResponseEntity.ok(Map.of(
                "message", canBanMembers ? "已开启封禁会员权限" : "已关闭封禁会员权限",
                "canBanMembers", canBanMembers
            ));
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }

    /**
     * §59 设置代理的「移机记录」查看权限（关=会员管理操作列隐藏「移机记录」按钮、查链接口拒绝）
     * POST /api/admin/agents/{id}/set-view-transfer-log-permission
     */
    @PostMapping("/agents/{id}/set-view-transfer-log-permission")
    public ResponseEntity<?> setAgentViewTransferLogPermission(@PathVariable Long id,
                                                               @RequestBody Map<String, Object> request) {
        try {
            Boolean canViewTransferLog = Boolean.parseBoolean(request.get("canViewTransferLog").toString());
            Agent agent = agentRepository.findById(id)
                    .orElseThrow(() -> new RuntimeException("客户不存在"));
            agent.setCanViewTransferLog(canViewTransferLog);
            agentRepository.save(agent);
            return ResponseEntity.ok(Map.of(
                "message", canViewTransferLog ? "已开启移机记录查看权限" : "已关闭移机记录查看权限",
                "canViewTransferLog", canViewTransferLog
            ));
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }

    /**
     * §59d 设置代理的「PC端等级修改」权限（默认关闭；开=子代理可直接改PC账号等级，不消耗配额）
     * POST /api/admin/agents/{id}/set-change-pc-level-permission
     * Body: { "canChangePcLevel": true }
     */
    @PostMapping("/agents/{id}/set-change-pc-level-permission")
    public ResponseEntity<?> setAgentChangePcLevelPermission(@PathVariable Long id,
                                                             @RequestBody Map<String, Object> request) {
        try {
            Boolean canChangePcLevel = Boolean.parseBoolean(request.get("canChangePcLevel").toString());
            Agent agent = agentRepository.findById(id)
                    .orElseThrow(() -> new RuntimeException("客户不存在"));
            agent.setCanChangePcLevel(canChangePcLevel);
            agentRepository.save(agent);
            return ResponseEntity.ok(Map.of(
                "message", canChangePcLevel ? "已开启PC端等级修改权限" : "已关闭PC端等级修改权限",
                "canChangePcLevel", canChangePcLevel
            ));
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }

    /**
     * §59d 设置代理的「延长等级时间」权限（默认关闭；开=子代理可直接改PC账号到期时间）
     * POST /api/admin/agents/{id}/set-change-pc-expire-permission
     * Body: { "canChangePcExpire": true }
     */
    @PostMapping("/agents/{id}/set-change-pc-expire-permission")
    public ResponseEntity<?> setAgentChangePcExpirePermission(@PathVariable Long id,
                                                              @RequestBody Map<String, Object> request) {
        try {
            Boolean canChangePcExpire = Boolean.parseBoolean(request.get("canChangePcExpire").toString());
            Agent agent = agentRepository.findById(id)
                    .orElseThrow(() -> new RuntimeException("客户不存在"));
            agent.setCanChangePcExpire(canChangePcExpire);
            agentRepository.save(agent);
            return ResponseEntity.ok(Map.of(
                "message", canChangePcExpire ? "已开启延长等级时间权限" : "已关闭延长等级时间权限",
                "canChangePcExpire", canChangePcExpire
            ));
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }

    /**
     * §94 设置代理的「全网移机」权限（默认关闭；开=可移任意设备端用户，关=只能移自己代理范围内的用户）
     * POST /api/admin/agents/{id}/set-transfer-global-permission
     * Body: { "canTransferGlobal": true }
     */
    @PostMapping("/agents/{id}/set-transfer-global-permission")
    public ResponseEntity<?> setAgentTransferGlobalPermission(@PathVariable Long id,
                                                              @RequestBody Map<String, Object> request) {
        try {
            Boolean canTransferGlobal = Boolean.parseBoolean(request.get("canTransferGlobal").toString());
            Agent agent = agentRepository.findById(id)
                    .orElseThrow(() -> new RuntimeException("客户不存在"));
            agent.setCanTransferGlobal(canTransferGlobal);
            agentRepository.save(agent);
            return ResponseEntity.ok(Map.of(
                "message", canTransferGlobal ? "已开启全网移机" : "已关闭全网移机",
                "canTransferGlobal", canTransferGlobal
            ));
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }

    /**
     * §94 设置代理的「三端移机」权限（默认关闭；开=可跨 iOS/Android/OTG，关=三端硬隔离）
     * POST /api/admin/agents/{id}/set-transfer-cross-platform-permission
     * Body: { "canTransferCrossPlatform": true }
     */
    @PostMapping("/agents/{id}/set-transfer-cross-platform-permission")
    public ResponseEntity<?> setAgentTransferCrossPlatformPermission(@PathVariable Long id,
                                                                     @RequestBody Map<String, Object> request) {
        try {
            Boolean canTransferCrossPlatform = Boolean.parseBoolean(request.get("canTransferCrossPlatform").toString());
            Agent agent = agentRepository.findById(id)
                    .orElseThrow(() -> new RuntimeException("客户不存在"));
            agent.setCanTransferCrossPlatform(canTransferCrossPlatform);
            agentRepository.save(agent);
            return ResponseEntity.ok(Map.of(
                "message", canTransferCrossPlatform ? "已开启三端移机" : "已关闭三端移机",
                "canTransferCrossPlatform", canTransferCrossPlatform
            ));
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }

    /**
     * 总后台功能下放给子代理：只改 body 里带的键。
     * POST /api/admin/agents/{id}/extra-permissions
     * Body: { permResetOverride: 0|1|2, permStreamNode: 0|1|2, permPcPassword: 0|1|2, permSrtFullScope: 1|2, permLv5Scope: 1|2,
     *         permMessages, permAppOps, permSrtNodes, permSrtParams, permSrsNodes }
     */
    @PostMapping("/agents/{id}/extra-permissions")
    public ResponseEntity<?> setAgentExtraPermissions(@PathVariable Long id, @RequestBody Map<String, Object> request) {
        try {
            Agent agent = agentRepository.findById(id)
                    .orElseThrow(() -> new RuntimeException("客户不存在"));
            for (String k : new String[]{"permResetOverride", "permStreamNode", "permPcPassword"}) {
                if (!request.containsKey(k)) continue;
                int v = request.get(k) instanceof Number n ? n.intValue() : Integer.parseInt(String.valueOf(request.get(k)));
                if (v < 0 || v > 2) return ResponseEntity.badRequest().body(Map.of("error", k + " 只能是 0/1/2"));
                switch (k) {
                    case "permResetOverride" -> agent.setPermResetOverride(v);
                    case "permStreamNode" -> agent.setPermStreamNode(v);
                    default -> agent.setPermPcPassword(v);
                }
            }
            for (String k : new String[]{"permSrtFullScope", "permLv5Scope"}) {
                if (!request.containsKey(k)) continue;
                int v = request.get(k) instanceof Number n ? n.intValue() : Integer.parseInt(String.valueOf(request.get(k)));
                if (v != 1 && v != 2) return ResponseEntity.badRequest().body(Map.of("error", k + " 只能是 1（名下）/ 2（全网）"));
                if ("permSrtFullScope".equals(k)) agent.setPermSrtFullScope(v); else agent.setPermLv5Scope(v);
            }
            if (request.containsKey("permMessages")) agent.setPermMessages(Boolean.parseBoolean(String.valueOf(request.get("permMessages"))));
            if (request.containsKey("permAppOps")) agent.setPermAppOps(Boolean.parseBoolean(String.valueOf(request.get("permAppOps"))));
            if (request.containsKey("permSrtNodes")) agent.setPermSrtNodes(Boolean.parseBoolean(String.valueOf(request.get("permSrtNodes"))));
            if (request.containsKey("permSrtParams")) agent.setPermSrtParams(Boolean.parseBoolean(String.valueOf(request.get("permSrtParams"))));
            if (request.containsKey("permSrsNodes")) agent.setPermSrsNodes(Boolean.parseBoolean(String.valueOf(request.get("permSrsNodes"))));
            if (request.containsKey("permLoginMode")) agent.setPermLoginMode(Boolean.parseBoolean(String.valueOf(request.get("permLoginMode"))));
            if (request.containsKey("canManageSubAccounts")) agent.setCanManageSubAccounts(Boolean.parseBoolean(String.valueOf(request.get("canManageSubAccounts"))));
            if (request.containsKey("permPcRename")) agent.setPermPcRename(Boolean.parseBoolean(String.valueOf(request.get("permPcRename"))));
            if (request.containsKey("permOwnerTransfer")) agent.setPermOwnerTransfer(Boolean.parseBoolean(String.valueOf(request.get("permOwnerTransfer"))));
            if (request.containsKey("permOwnerTransferAll")) agent.setPermOwnerTransferAll(Boolean.parseBoolean(String.valueOf(request.get("permOwnerTransferAll"))));
            // 重置密码 / 备注 / 封禁 / 移机记录 的全网范围（默认关 = 只能操作自己名下的会员），每项单独开
            if (request.containsKey("canResetAllMembers")) agent.setCanResetAllMembers(Boolean.parseBoolean(String.valueOf(request.get("canResetAllMembers"))));
            if (request.containsKey("canRemarkAllMembers")) agent.setCanRemarkAllMembers(Boolean.parseBoolean(String.valueOf(request.get("canRemarkAllMembers"))));
            if (request.containsKey("canBanAllMembers")) agent.setCanBanAllMembers(Boolean.parseBoolean(String.valueOf(request.get("canBanAllMembers"))));
            if (request.containsKey("canViewAllTransferLog")) agent.setCanViewAllTransferLog(Boolean.parseBoolean(String.valueOf(request.get("canViewAllTransferLog"))));
            if (request.containsKey("canUpgradeAllMembers")) agent.setCanUpgradeAllMembers(Boolean.parseBoolean(String.valueOf(request.get("canUpgradeAllMembers"))));
            // 充值流量的全网范围（12-07，默认关 = 只能给自己名下的会员充）
            if (request.containsKey("canRechargeAllMembers")) agent.setCanRechargeAllMembers(Boolean.parseBoolean(String.valueOf(request.get("canRechargeAllMembers"))));
            agentRepository.save(agent);
            com.example.aidevicecontrol.security.AgentAdminAccess.evict(agent.getId());
            Map<String, Object> r = new HashMap<>(agent.extraPermissions());
            r.put("message", "权限已更新");
            return ResponseEntity.ok(r);
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }

    /**
     * §59 移机记录（账本）：查询某用户所在的完整移机链条 a→b→c…，含链条起点账号的开通信息。
     * GET /api/admin/users/{userId}/transfer-chain
     */
    @GetMapping("/users/{userId}/transfer-chain")
    public ResponseEntity<?> getUserTransferChain(@PathVariable Long userId) {
        try {
            return ResponseEntity.ok(transferService.getTransferChain(userId));
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }
    
    /**
     * 获取某个代理管理的代理列表
     * GET /api/admin/agents/{id}/managed-agents
     */
    @GetMapping("/agents/{id}/managed-agents")
    public ResponseEntity<?> getAgentManagedAgents(@PathVariable Long id) {
        try {
            Agent agent = agentRepository.findById(id)
                    .orElseThrow(() -> new RuntimeException("客户不存在"));
            
            List<AgentRelation> relations = agentRelationRepository.findByManagerAgentId(id);
            List<Long> managedIds = relations.stream()
                    .map(AgentRelation::getManagedAgentId)
                    .collect(java.util.stream.Collectors.toList());
            
            List<Map<String, Object>> result = new java.util.ArrayList<>();
            if (!managedIds.isEmpty()) {
                List<Agent> managedAgents = agentRepository.findAllById(managedIds);
                for (Agent a : managedAgents) {
                    Map<String, Object> m = new HashMap<>();
                    m.put("id", a.getId());
                    m.put("username", a.getUsername());
                    m.put("nickname", a.getNickname());
                    m.put("phone", a.getPhone());
                    m.put("status", a.getStatus());
                    result.add(m);
                }
            }
            return ResponseEntity.ok(result);
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }
    
    /**
     * 管理员给某个代理添加管理的代理
     * POST /api/admin/agents/{id}/managed-agents/add
     * Body: { "agentId": 123 }
     */
    @PostMapping("/agents/{id}/managed-agents/add")
    public ResponseEntity<?> addManagedAgentByAdmin(@PathVariable Long id,
                                                     @RequestBody Map<String, Object> request) {
        try {
            Agent manager = agentRepository.findById(id)
                    .orElseThrow(() -> new RuntimeException("客户不存在"));
            
            if (!manager.getCanManageAgents()) {
                return ResponseEntity.badRequest().body(Map.of("error", "该客户没有代理管理权限，请先开启"));
            }
            
            Long targetId = Long.parseLong(request.get("agentId").toString());
            
            if (targetId.equals(id)) {
                return ResponseEntity.badRequest().body(Map.of("error", "不能将自己添加到管理列表"));
            }
            
            Agent target = agentRepository.findById(targetId)
                    .orElseThrow(() -> new RuntimeException("目标代理不存在"));
            
            if (agentRelationRepository.existsByManagerAgentIdAndManagedAgentId(id, targetId)) {
                return ResponseEntity.badRequest().body(Map.of("error", "该代理已在管理列表中"));
            }
            
            agentRelationRepository.save(new AgentRelation(id, targetId));
            
            return ResponseEntity.ok(Map.of("message", "已添加 " + (target.getNickname() != null ? target.getNickname() : target.getUsername()) + " 到管理列表"));
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }
    
    /**
     * 管理员从某个代理的管理列表移除代理
     * POST /api/admin/agents/{id}/managed-agents/remove
     * Body: { "agentId": 123 }
     */
    @PostMapping("/agents/{id}/managed-agents/remove")
    public ResponseEntity<?> removeManagedAgentByAdmin(@PathVariable Long id,
                                                        @RequestBody Map<String, Object> request) {
        try {
            Long targetId = Long.parseLong(request.get("agentId").toString());
            
            AgentRelation relation = agentRelationRepository
                    .findByManagerAgentIdAndManagedAgentId(id, targetId)
                    .orElseThrow(() -> new RuntimeException("该代理不在管理列表中"));
            
            agentRelationRepository.delete(relation);
            
            return ResponseEntity.ok(Map.of("message", "已从管理列表中移除"));
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }
    
    /**
     * 获取所有可选代理列表（排除自己和已管理的，用于下拉选择）
     * GET /api/admin/agents/{id}/available-agents
     */
    @GetMapping("/agents/{id}/available-agents")
    public ResponseEntity<?> getAvailableAgentsForManager(@PathVariable Long id) {
        try {
            List<AgentRelation> relations = agentRelationRepository.findByManagerAgentId(id);
            List<Long> managedIds = relations.stream()
                    .map(AgentRelation::getManagedAgentId)
                    .collect(java.util.stream.Collectors.toList());
            
            List<Agent> allAgents = agentRepository.findAllActive();
            List<Map<String, Object>> result = allAgents.stream()
                    .filter(a -> !a.getId().equals(id) && !managedIds.contains(a.getId()))
                    .map(a -> {
                        Map<String, Object> m = new HashMap<>();
                        m.put("id", a.getId());
                        m.put("username", a.getUsername());
                        m.put("nickname", a.getNickname());
                        m.put("phone", a.getPhone());
                        return m;
                    })
                    .collect(java.util.stream.Collectors.toList());
            
            return ResponseEntity.ok(result);
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }
    
    // ==================== 激活码管理 ====================
    
    /**
     * 获取所有激活码列表
     */
    @GetMapping("/activation-codes")
    public ResponseEntity<?> getActivationCodes(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @RequestParam(required = false) Integer level,
            @RequestParam(required = false) Integer status) {
        try {
            Pageable pageable = PageRequest.of(page, size);
            Page<ActivationCode> codes = activationService.getAllCodes(level, status, pageable);
            return ResponseEntity.ok(codes);
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }
    
    /**
     * 获取激活日志
     */
    @GetMapping("/activation-logs")
    public ResponseEntity<?> getActivationLogs(
            @RequestParam(required = false) Long agentId,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        try {
            Pageable pageable = PageRequest.of(page, size);
            Page<ActivationLog> logs = activationService.getActivationLogs(agentId, pageable);
            return ResponseEntity.ok(logs);
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }
    
    /**
     * 获取配额日志
     */
    @GetMapping("/quota-logs")
    public ResponseEntity<?> getQuotaLogs(
            @RequestParam(required = false) Long agentId,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        try {
            Pageable pageable = PageRequest.of(page, size);
            Page<QuotaLog> logs = agentService.getQuotaLogs(agentId, pageable);
            return ResponseEntity.ok(logs);
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }
    
    // ==================== 会员管理 ====================
    
    /**
     * 获取会员列表（支持关键词搜索）
     * keyword: 搜索关键词（账号/昵称）
     */
    @GetMapping("/members")
    public ResponseEntity<?> getMembers(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @RequestParam(required = false) String keyword) {
        try {
            Pageable pageable = PageRequest.of(page, size);
            Page<User> members;
            
            if (keyword != null && !keyword.trim().isEmpty()) {
                // 关键词搜索
                members = userRepository.searchByKeyword(keyword.trim(), pageable);
            } else {
                members = memberService.getAllMembers(pageable);
            }
            return ResponseEntity.ok(members);
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }
    
    /**
     * 获取会员详情
     */
    @GetMapping("/members/{id}")
    public ResponseEntity<?> getMemberDetail(@PathVariable Long id) {
        try {
            Map<String, Object> detail = memberService.getMemberDetail(id);
            return ResponseEntity.ok(detail);
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }
    
    /**
     * 编辑会员基本信息
     */
    @PutMapping("/members/{id}")
    public ResponseEntity<?> updateMember(@PathVariable Long id,
                                          @RequestBody Map<String, String> request,
                                          @RequestHeader("Authorization") String authHeader,
                                          HttpServletRequest httpRequest) {
        try {
            String nickname = request.get("nickname");
            
            Long adminId = getAdminIdFromToken(authHeader);
            String adminName = getAdminUsernameFromToken(authHeader);
            String ipAddress = getClientIp(httpRequest);
            
            User user = memberService.updateMemberInfo(adminId, adminName, id, nickname, ipAddress);
            return ResponseEntity.ok(user);
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }
    
    /**
     * 修改会员等级（管理员不需要激活码）
     */
    @PostMapping("/members/{id}/change-level")
    public ResponseEntity<?> changeMemberLevel(@PathVariable Long id,
                                               @RequestBody Map<String, Object> request,
                                               @RequestHeader("Authorization") String authHeader,
                                               HttpServletRequest httpRequest) {
        try {
            Integer newLevel = Integer.parseInt(request.get("level").toString());
            String remark = (String) request.get("remark");
            
            if (newLevel < 0 || newLevel > com.example.aidevicecontrol.util.LevelNames.MAX_LEVEL) {
                return ResponseEntity.badRequest().body(Map.of("error", "无效的等级，有效值: 0=试用, 1=高清, 2=超清, 3=超高清, 4=超高帧, 5="
                        + com.example.aidevicecontrol.util.LevelNames.level5()));
            }
            
            Long adminId = getAdminIdFromToken(authHeader);
            String adminName = getAdminUsernameFromToken(authHeader);
            String ipAddress = getClientIp(httpRequest);
            
            Map<String, Object> result = memberService.changeLevelByAdmin(
                    adminId, adminName, id, newLevel, ipAddress, remark);
            return ResponseEntity.ok(result);
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }
    
    /**
     * 修改会员到期时间
     */
    @PostMapping("/members/{id}/change-expire")
    public ResponseEntity<?> changeMemberExpireTime(@PathVariable Long id,
                                                    @RequestBody Map<String, String> request,
                                                    @RequestHeader("Authorization") String authHeader,
                                                    HttpServletRequest httpRequest) {
        try {
            String expireAtStr = request.get("expireAt");
            String remark = request.get("remark");
            
            if (expireAtStr == null || expireAtStr.isEmpty()) {
                return ResponseEntity.badRequest().body(Map.of("error", "到期时间不能为空"));
            }
            
            LocalDateTime newExpireAt;
            try {
                // 支持多种日期格式
                if (expireAtStr.contains("T")) {
                    newExpireAt = LocalDateTime.parse(expireAtStr);
                } else {
                    newExpireAt = LocalDateTime.parse(expireAtStr + "T23:59:59");
                }
            } catch (Exception e) {
                return ResponseEntity.badRequest().body(Map.of("error", "日期格式错误，请使用 yyyy-MM-dd 或 yyyy-MM-ddTHH:mm:ss 格式"));
            }
            
            Long adminId = getAdminIdFromToken(authHeader);
            String adminName = getAdminUsernameFromToken(authHeader);
            String ipAddress = getClientIp(httpRequest);
            
            Map<String, Object> result = memberService.changeExpireTimeByAdmin(
                    adminId, adminName, id, newExpireAt, ipAddress, remark);
            return ResponseEntity.ok(result);
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }
    
    /**
     * 12-06 用户归属转让：查当前归属代理（转让弹框打开时显示「从谁」）。
     * 只有总后台能用（/api/admin/** 里不在 AgentAdminAccess 白名单 = 子代理被拒）。
     */
    @GetMapping("/members/{id}/owner-agent")
    public ResponseEntity<?> getMemberOwnerAgent(@PathVariable Long id) {
        try {
            User user = userRepository.findById(id).orElseThrow(() -> new RuntimeException("用户不存在"));
            Agent owner = agentTransferService.currentOwnerAgent(user);
            Map<String, Object> result = new HashMap<>();
            result.put("userId", user.getId());
            result.put("username", user.getUsername());
            result.put("agentId", owner != null ? owner.getId() : null);
            result.put("agentName", owner != null
                    ? (owner.getNickname() != null ? owner.getNickname() : owner.getUsername())
                    : "无归属（不在任何代理名下）");
            result.put("overridden", user.getOwnerAgentId() != null);
            return ResponseEntity.ok(result);
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }

    /**
     * 12-06 用户归属转让：把用户从当前代理转让给目标代理。只有总后台能用。
     * body: { targetAgentId, remark }
     */
    @PostMapping("/members/{id}/transfer-agent")
    public ResponseEntity<?> transferMemberAgent(@PathVariable Long id,
                                                 @RequestBody Map<String, Object> request,
                                                 @RequestHeader("Authorization") String authHeader,
                                                 HttpServletRequest httpRequest) {
        try {
            if (request.get("targetAgentId") == null) {
                return ResponseEntity.badRequest().body(Map.of("error", "请选择目标代理"));
            }
            Long targetAgentId = Long.parseLong(request.get("targetAgentId").toString());
            String remark = request.get("remark") != null ? request.get("remark").toString() : null;

            Long adminId = getAdminIdFromToken(authHeader);
            String adminName = getAdminUsernameFromToken(authHeader);
            String ipAddress = getClientIp(httpRequest);

            com.example.aidevicecontrol.entity.AgentTransferLog log =
                    agentTransferService.transfer(id, targetAgentId, adminId, adminName, ipAddress, remark);
            Map<String, Object> result = new HashMap<>();
            result.put("success", true);
            result.put("message", "已转让给「" + log.getToAgentName() + "」");
            result.put("fromAgentName", log.getFromAgentName());
            result.put("toAgentName", log.getToAgentName());
            return ResponseEntity.ok(result);
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }

    /**
     * 12-06 用户归属转让：查某用户的转让历史。只有总后台能用。
     */
    @GetMapping("/members/{id}/agent-transfer-history")
    public ResponseEntity<?> getMemberAgentTransferHistory(@PathVariable Long id) {
        try {
            List<Map<String, Object>> list = new ArrayList<>();
            for (com.example.aidevicecontrol.entity.AgentTransferLog log : agentTransferService.history(id)) {
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("id", log.getId());
                m.put("fromAgentName", log.getFromAgentName() != null ? log.getFromAgentName() : "无归属");
                m.put("toAgentName", log.getToAgentName());
                m.put("adminName", com.example.aidevicecontrol.service.AgentTransferService.operatorText(log));
                m.put("remark", log.getRemark());
                m.put("ipAddress", log.getIpAddress());
                m.put("createdAt", log.getCreatedAt() != null ? log.getCreatedAt().toString() : null);
                list.add(m);
            }
            return ResponseEntity.ok(list);
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }

    /**
     * 获取会员变更日志
     * 
     * @param agentId 代理ID筛选（可选）
     * @param keyword 关键词搜索（可选，搜索用户名/昵称/操作人）
     */
    @GetMapping("/member-change-logs")
    public ResponseEntity<?> getMemberChangeLogs(
            @RequestParam(required = false) Long agentId,
            @RequestParam(required = false) String keyword,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        try {
            Pageable pageable = PageRequest.of(page, size);
            Page<MemberChangeLog> logs = memberService.getMemberChangeLogs(agentId, keyword, pageable);
            return ResponseEntity.ok(logs);
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }
    
    /**
     * 封禁/解封用户
     */
    @PostMapping("/members/{id}/toggle-ban")
    public ResponseEntity<?> toggleBan(@PathVariable Long id,
                                       @RequestBody Map<String, Object> request,
                                       @RequestHeader("Authorization") String authHeader,
                                       HttpServletRequest httpRequest) {
        try {
            Boolean ban = (Boolean) request.get("ban");
            String reason = (String) request.get("reason");
            
            if (ban == null) {
                return ResponseEntity.badRequest().body(Map.of("error", "请指定操作类型(ban)"));
            }
            
            Long adminId = getAdminIdFromToken(authHeader);
            String adminName = getAdminUsernameFromToken(authHeader);
            String ipAddress = getClientIp(httpRequest);
            
            Map<String, Object> result = memberService.toggleBan(
                    adminId, adminName, id, ban, reason, ipAddress);
            return ResponseEntity.ok(result);
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }
    
    /**
     * 重置用户密码：必须传 newPassword（一级/二级密码都重置为该值，过 PasswordPolicy）
     */
    @PostMapping("/members/{id}/reset-password")
    public ResponseEntity<?> resetMemberPassword(@PathVariable Long id,
                                                 @RequestBody(required = false) Map<String, String> request) {
        try {
            String newPassword = request != null ? request.get("newPassword") : null;
            memberService.resetMemberPassword(id, newPassword);
            return ResponseEntity.ok(Map.of("message", "密码重置成功，新密码为 " + newPassword.trim()));
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }
    
    // ==================== 移机管理 ====================
    
    /**
     * 管理员直接移机（不需要移机码）
     */
    @PostMapping("/transfer")
    public ResponseEntity<?> doTransfer(@RequestBody Map<String, Object> request,
                                        @RequestHeader("Authorization") String authHeader,
                                        HttpServletRequest httpRequest) {
        try {
            String usernameA = str(request.get("usernameA"));
            String usernameB = str(request.get("usernameB"));
            // 流量跟随：不传按跟随（原画质 / 全码一律跟会员走，没有开关）
            boolean carryTraffic = !Boolean.FALSE.equals(request.get("carryTraffic"))
                    && !"false".equalsIgnoreCase(str(request.get("carryTraffic")));
            
            if (usernameA == null || usernameB == null) {
                return ResponseEntity.badRequest().body(Map.of("error", "参数不完整"));
            }
            
            Long adminId = getAdminIdFromToken(authHeader);
            String adminName = getAdminUsernameFromToken(authHeader);
            String ipAddress = getClientIp(httpRequest);
            
            Map<String, Object> result = transferService.transferByAdmin(
                    adminId, adminName, usernameA, usernameB, ipAddress, carryTraffic,
                    str(request.get("remarkA")), str(request.get("remarkB")), str(request.get("ownerRemark")));
            return ResponseEntity.ok(result);
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }
    
    /** 移机前预览两个账号（平台 / 机型 / 会员等级 / 到期时间 / 备注），a、b = 昵称或账号 */
    @GetMapping("/transfer/preview")
    public ResponseEntity<?> previewTransfer(@RequestParam(required = false) String a,
                                             @RequestParam(required = false) String b) {
        try {
            return ResponseEntity.ok(transferService.previewTransfer(null, a, b));
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }

    /**
     * 获取移机日志
     */
    @GetMapping("/transfer-logs")
    public ResponseEntity<?> getTransferLogs(
            @RequestParam(required = false) Long agentId,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        try {
            Pageable pageable = PageRequest.of(page, size);
            Page<TransferLog> logs = transferService.getTransferLogs(agentId, pageable);
            return ResponseEntity.ok(logs);
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }
    
    /**
     * 获取所有移机码
     */
    @GetMapping("/transfer-codes")
    public ResponseEntity<?> getTransferCodes(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @RequestParam(required = false) Integer status,
            @RequestParam(required = false) String keyword) {
        try {
            Pageable pageable = PageRequest.of(page, size);
            Page<TransferCode> codes = transferService.getAllTransferCodes(status, keyword, pageable);
            return ResponseEntity.ok(codes);
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }
    
    // ==================== 用户管理（保留原有接口） ====================
    
    /**
     * 获取用户列表
     * 返回数据中包含用户最后登录IP的运营商信息
     * 
     * filter参数支持：
     * - ios_activated: iOS已激活用户（所有等级）
     * - ios_inactive: iOS未激活用户
     * - ios_level_1: iOS标清等级
     * - ios_level_2: iOS高清等级
     * - ios_level_3: iOS超清等级
     * - ios_level_4: iOS 4K等级
     * 
     * agentType参数支持：
     * - "A": 筛选不属于任何代理的用户（无代理用户）
     * - 其他值: 筛选属于指定类型代理的用户
     */
    @GetMapping("/users")
    public ResponseEntity<?> getUsers(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @RequestParam(required = false) String userType,
            @RequestParam(required = false) Integer banned,
            @RequestParam(required = false) String keyword,
            @RequestParam(required = false) String filter,
            @RequestParam(required = false) String onlineStatus,
            @RequestParam(required = false) Long agentId,
            @RequestParam(required = false) String agentType,
            @RequestParam(required = false) Long streamIpId) {
        try {
            // 统一分页 + 按创建时间倒序
            Pageable pageable = PageRequest.of(page, size, Sort.by(Sort.Direction.DESC, "createdAt"));
            
            // 处理在线状态：需要先从Redis获取在线设备ID列表
            Boolean wantOnline = null;
            List<String> onlineDeviceIds = null;
            if (onlineStatus != null && !onlineStatus.isEmpty()) {
                wantOnline = "online".equals(onlineStatus);
                onlineDeviceIds = deviceStateService.getAllOnlineDeviceIds();
            }
            
            // 动态构建查询条件（所有条件 AND 交集）
            Specification<User> spec = UserSpecifications.buildFilter(
                    agentId, agentType, userType, filter, banned, keyword, wantOnline, onlineDeviceIds, streamIpId);
            
            // 单次查询，所有条件同时生效
            Page<User> users = userRepository.findAll(spec, pageable);
            
            // 转换响应
            List<Map<String, Object>> content = users.getContent().stream()
                    .map(this::convertUserToMap)
                    .toList();

            // ⭐ §75「芯片密钥」列：批量查 Redis（一次 mget），给手机端账号补 hwKeyLevel。
            //   PC 端不做硬件密钥，保持 null（前端显示 —）。
            java.util.Map<String, String> hwStatus = deviceKeyService.keyStatusByDevice(
                    users.getContent().stream().map(User::getDeviceId).toList());
            for (Map<String, Object> m : content) {
                if ("pc".equals(m.get("platform"))) continue;
                Object dev = m.get("deviceId");
                if (dev instanceof String s && !s.isBlank()) {
                    m.put("hwKeyLevel", hwStatus.getOrDefault(s.trim(), "none"));
                } else {
                    m.put("hwKeyLevel", "none");
                }
            }

            Map<String, Object> response = new HashMap<>();
            response.put("content", content);
            response.put("totalElements", users.getTotalElements());
            response.put("totalPages", users.getTotalPages());
            response.put("size", users.getSize());
            response.put("number", users.getNumber());
            response.put("first", users.isFirst());
            response.put("last", users.isLast());
            
            return ResponseEntity.ok(response);
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }
    
    // ==================== 辅助方法 ====================
    
    /**
     * 将User对象转换为Map（用户管理列表通用转换）
     */
    private Map<String, Object> convertUserToMap(User user) {
        Map<String, Object> userMap = new HashMap<>();
        userMap.put("id", user.getId());
        userMap.put("username", user.getUsername());
        userMap.put("nickname", user.getNickname());
        userMap.put("userType", user.getUserType() != null ? user.getUserType().name() : null);
        userMap.put("deviceId", user.getDeviceId());
        // §56.9 平台判定与「未激活清理」同口径：设备端按 deviceId 前缀分 Android/iOS（PC 为 pc）
        // §57.6：android 前缀 + otg 后缀 = OTG 专版（android-otg App 设备号末尾带 otg）→ android_otg
        if (user.getUserType() == com.example.aidevicecontrol.enums.UserType.VIP_VIEW
                || user.getUserType() == com.example.aidevicecontrol.enums.UserType.ANDROID_VIEW) {
            userMap.put("platform", com.example.aidevicecontrol.util.DevicePlatform.userListPlatform(user.getDeviceId()));
        } else {
            userMap.put("platform", "pc");
            userMap.putAll(com.example.aidevicecontrol.service.PcOriginalService.status(user));
        }
        // §56.9 机型（Android 端注册/登录时上报）
        userMap.put("deviceModel", user.getDeviceModel());
        userMap.put("deviceOverride", user.getDeviceOverride() != null ? user.getDeviceOverride() : 0);
        userMap.put("deviceOverrideTime", user.getDeviceOverrideTime());
        userMap.put("hwkeyMode", user.getHwkeyMode() == null ? "follow" : (user.getHwkeyMode() == 1 ? "on" : "off"));
        userMap.put("banned", user.getBanned());
        userMap.put("banReason", user.getBanReason());
        userMap.put("lastLoginIp", user.getLastLoginIp());
        userMap.put("lastLoginAt", user.getLastLoginAt());
        userMap.put("createdAt", user.getCreatedAt());
        userMap.put("activated", user.getActivated());
        userMap.put("activationLevel", user.getActivationLevel());
        userMap.put("activationTime", user.getActivationTime());
        userMap.put("activationExpireAt", user.getActivationExpireAt());
        userMap.put("trialCardExpireAt", user.trialCardShownUntil());   // 会员叠加的日试用
        userMap.put("trialFreeUntil", user.trialFreeShownUntil());
        userMap.put("membershipType", user.getMembershipType() != null ? user.getMembershipType().name() : null);
        userMap.put("status", user.getStatus() != null ? user.getStatus().name() : null);
        userMap.put("remark", user.getRemark());
        userMap.put("ownerRemark", user.getMemberOwnerRemark());
        // §100 链路节点：指定推流节点 id（null = 自动匹配），前端用 streamIpList 映射成 IP 显示
        userMap.put("assignedStreamIpId", user.getAssignedStreamIpId());
        userMap.put("assignedStreamIpExpireAt", user.getAssignedStreamIpExpireAt());
        
        // 直接从数据库读取运营商（登录时已保存）
        userMap.put("ipCarrier", user.getLastLoginCarrier());
        
        // iOS/Android 设备端账号返回密码和在线状态
        if (user.getUserType() == com.example.aidevicecontrol.enums.UserType.VIP_VIEW 
            || user.getUserType() == com.example.aidevicecontrol.enums.UserType.ANDROID_VIEW) {
            userMap.put("passwordPlain", user.getPasswordPlain());
            userMap.put("secondaryPasswordPlain", user.getSecondaryPasswordPlain());
            // 查询在线状态（通过deviceId判断是否在推流）
            boolean online = false;
            if (user.getDeviceId() != null && !user.getDeviceId().isEmpty()) {
                // ⭐ 2026-07-19：不只看 deviceId 有没有在线标记，还要核对当前上报账号名是不是这个账号，
                //   避免同一台设备被"设备覆盖"换绑给别的账号后，旧账号被误判成"在线"
                online = deviceStateService.isDeviceOnlineForUser(user.getDeviceId(), user.getUsername());
            }
            userMap.put("online", online);
        }
        
        // 代理所属信息：12-06 总后台转让过的（ownerAgentId 非空）以它为准，否则通过激活码关联到代理
        Long codeAgentId = null;
        String codeAgentName = null;
        String agentType = null;
        if (user.getOwnerAgentId() != null) {
            var ownerOpt = agentRepository.findById(user.getOwnerAgentId());
            if (ownerOpt.isPresent()) {
                Agent oa = ownerOpt.get();
                codeAgentId = oa.getId();
                codeAgentName = oa.getNickname() != null ? oa.getNickname() : oa.getUsername();
                agentType = oa.getType();
            }
        } else if (user.getActivationCodeId() != null) {
            var codeOpt = activationCodeRepository.findById(user.getActivationCodeId());
            if (codeOpt.isPresent()) {
                codeAgentId = codeOpt.get().getAgentId();
                codeAgentName = codeOpt.get().getAgentUsername();
                // 获取代理类型
                if (codeAgentId != null) {
                    var agentOpt = agentRepository.findById(codeAgentId);
                    if (agentOpt.isPresent()) {
                        agentType = agentOpt.get().getType();
                    }
                }
            }
        } else if (user.getPcActivationCodeId() != null) {
            var pcCodeOpt = pcActivationCodeRepository.findById(user.getPcActivationCodeId());
            if (pcCodeOpt.isPresent()) {
                codeAgentId = pcCodeOpt.get().getAgentId();
                codeAgentName = pcCodeOpt.get().getAgentUsername();
                // 获取代理类型
                if (codeAgentId != null) {
                    var agentOpt = agentRepository.findById(codeAgentId);
                    if (agentOpt.isPresent()) {
                        agentType = agentOpt.get().getType();
                    }
                }
            }
        }
        
        // 如果用户不属于任何代理，显示为"A"代理
        if (codeAgentId == null) {
            codeAgentId = null;  // 保持为null，但显示类型为A
            codeAgentName = "A";
            agentType = "A";
        }
        
        userMap.put("agentId", codeAgentId);
        userMap.put("agentName", codeAgentName);
        userMap.put("agentType", agentType);
        
        // PC控制端用户返回密码和PC等级相关字段
        if (user.getUserType() == com.example.aidevicecontrol.enums.UserType.VIP_CONTROL) {
            userMap.put("passwordPlain", user.getPasswordPlain());
            userMap.put("secondaryPasswordPlain", user.getSecondaryPasswordPlain());
            // PC 二级密码开没开：关掉以后库里还留着旧密码，用户列表只在开着时显示（没开显示「未开启」）
            userMap.put("pcSecondaryEnabled", user.isPcSecondaryEnabled());
            userMap.put("pcActivated", user.getPcActivated());
            userMap.put("pcActivationLevel", user.getPcActivationLevel());
            String pcLevelName = "未激活";
            if (user.getPcActivationLevel() != null) {
                switch (user.getPcActivationLevel()) {
                    case 1: pcLevelName = "豪华版"; break;
                    case 2: pcLevelName = "至尊版"; break;
                }
            }
            userMap.put("pcActivationLevelName", pcLevelName);
            userMap.put("pcActivationTime", user.getPcActivationTime());
            userMap.put("pcActivationExpireAt", user.getPcActivationExpireAt());
            // 判断PC等级是否有效（未过期）
            boolean pcValid = user.getPcActivationExpireAt() != null
                && user.getPcActivationExpireAt().isAfter(java.time.LocalDateTime.now());
            userMap.put("pcActivationValid", pcValid);
            // 最后一次登录使用的PC设备号（用于前台自动填充）
            userMap.put("lastPcDeviceId", user.getLastPcDeviceId());
        }
        
        // ⭐ §57.4：OTG 开通状态（设备端账号用 OTG 码开通，与画质等级正交；总后台用户管理展示）
        userMap.put("otgActivated", user.getOtgActivated());
        userMap.put("otgValid", user.isOtgValid());
        userMap.put("otgActivationTime", user.getOtgActivationTime());
        userMap.put("otgActivationExpireAt", user.getOtgActivationExpireAt());
        
        return userMap;
    }
    
    /**
     * §57.6 总后台直接开通/续期/取消 OTG（不走 OTG 码、不扣代理配额——同「管理员改等级不需要激活码」口径）
     * POST /api/admin/users/{userId}/otg
     * Body: { "action": "activate" | "cancel", "days": 365(可选) }
     *   activate：到期 = max(now, 原到期) + days（与 OTG 码同样允许叠加续期，默认一年）
     *   cancel：清除开通标记与到期时间（该账号 OTG 专版立即拒登）
     */
    @PostMapping("/users/{userId}/otg")
    public ResponseEntity<?> setUserOtg(@PathVariable Long userId,
                                        @RequestBody Map<String, Object> request,
                                        @RequestHeader("Authorization") String authHeader) {
        try {
            String adminUsername = getAdminUsernameFromToken(authHeader);
            if (adminUsername == null) {
                return ResponseEntity.status(401).body(Map.of("error", "未授权"));
            }
            User user = userRepository.findById(userId)
                    .orElseThrow(() -> new RuntimeException("用户不存在"));
            if (user.getUserType() != com.example.aidevicecontrol.enums.UserType.VIP_VIEW
                    && user.getUserType() != com.example.aidevicecontrol.enums.UserType.ANDROID_VIEW) {
                return ResponseEntity.badRequest().body(Map.of("error", "OTG 开通仅适用于设备端账号"));
            }
            String action = request.get("action") != null ? request.get("action").toString() : "activate";
            java.time.LocalDateTime now = java.time.LocalDateTime.now();

            if ("cancel".equalsIgnoreCase(action)) {
                user.setOtgActivated(0);
                user.setOtgActivationExpireAt(null);
                userRepository.save(user);
                System.out.println("🛠️ §57.6 管理员[" + adminUsername + "]取消用户[" + user.getUsername() + "]的OTG开通");
                return ResponseEntity.ok(Map.of("message", "已取消 OTG 开通", "otgActivated", 0));
            }

            int days = 365;
            Object d = request.get("days");
            if (d instanceof Number) days = ((Number) d).intValue();
            else if (d != null) { try { days = Integer.parseInt(d.toString().trim()); } catch (Exception ignore) {} }
            if (days < 1 || days > 3650) {
                return ResponseEntity.badRequest().body(Map.of("error", "天数必须在1-3650之间"));
            }

            // 与 OTG 码激活同一套叠加规则（ActivationService case 4）：未开通/已过期从 now 起算，未过期接续
            java.time.LocalDateTime base = (user.getOtgActivationExpireAt() != null
                    && user.getOtgActivationExpireAt().isAfter(now))
                    ? user.getOtgActivationExpireAt() : now;
            java.time.LocalDateTime expireAt = base.plusDays(days);
            if (user.getOtgActivationTime() == null) {
                user.setOtgActivationTime(now);
            }
            user.setOtgActivated(1);
            user.setOtgActivationExpireAt(expireAt);
            userRepository.save(user);
            System.out.println("🛠️ §57.6 管理员[" + adminUsername + "]直开用户[" + user.getUsername()
                    + "]OTG +" + days + "天，到期: " + expireAt);
            Map<String, Object> resp = new HashMap<>();
            resp.put("message", "OTG开通成功，有效期至: " + expireAt.toLocalDate());
            resp.put("otgActivated", 1);
            resp.put("otgActivationExpireAt", expireAt.toString());
            return ResponseEntity.ok(resp);
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }

    /**
     * 设置用户备注（总代理后台）
     * POST /api/admin/users/{userId}/set-remark
     * Body: { "remark": "备注内容" }
     */
    @PostMapping("/users/{userId}/set-remark")
    public ResponseEntity<?> setUserRemark(@PathVariable Long userId,
                                           @RequestBody Map<String, String> request) {
        try {
            String remark = request.get("remark");
            
            User user = userRepository.findById(userId)
                    .orElseThrow(() -> new RuntimeException("用户不存在"));
            
            user.setRemark(remark);
            userRepository.save(user);
            
            Map<String, Object> result = new HashMap<>();
            result.put("success", true);
            result.put("userId", userId);
            result.put("remark", remark);
            result.put("message", "备注设置成功");
            return ResponseEntity.ok(result);
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }

    /**
     * 设置账号所属人备注（跟着会员走，移机搬给接收方）
     * POST /api/admin/users/{userId}/set-owner-remark
     * Body: { "ownerRemark": "..." }
     */
    @PostMapping("/users/{userId}/set-owner-remark")
    public ResponseEntity<?> setUserOwnerRemark(@PathVariable Long userId,
                                                @RequestBody Map<String, String> request) {
        try {
            User user = userRepository.findById(userId)
                    .orElseThrow(() -> new RuntimeException("用户不存在"));
            return ResponseEntity.ok(memberService.setOwnerRemark(user, request.get("ownerRemark")));
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }

    /**
     * 重置 iOS 设备覆盖绑定（允许换机后重新首次覆盖）
     * POST /api/admin/users/{userId}/reset-device-override
     */
    @PostMapping("/users/{userId}/reset-device-override")
    public ResponseEntity<?> resetDeviceOverride(@PathVariable Long userId) {
        try {
            User user = userRepository.findById(userId)
                    .orElseThrow(() -> new RuntimeException("用户不存在"));
            if (user.getUserType() != com.example.aidevicecontrol.enums.UserType.VIP_VIEW) {
                return ResponseEntity.badRequest().body(Map.of("error", "仅支持 iOS 设备端账号"));
            }
            user.setDeviceOverride(0);
            user.setDeviceId(null);
            userRepository.save(user);
            return ResponseEntity.ok(Map.of(
                    "success", true,
                    "userId", userId,
                    "deviceOverride", 0,
                    "message", "已重置设备覆盖并释放设备号，下次登录将重新绑定设备"));
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }

    /**
     * 查询用户的绑定关系
     * PC用户 → 返回绑定的iOS/Android设备列表
     * iOS/Android用户 → 返回绑定的PC控制端列表
     * GET /api/admin/users/{userId}/bindings
     */
    @GetMapping("/users/{userId}/bindings")
    public ResponseEntity<?> getUserBindings(@PathVariable Long userId) {
        try {
            User user = userRepository.findById(userId)
                    .orElseThrow(() -> new RuntimeException("用户不存在"));

            List<Map<String, Object>> bindings = new ArrayList<>();
            String direction;

            // ⭐ 2026-07-19 修复：getUserType() 返回的是 UserType 枚举，之前用字符串 "VIP_CONTROL".equals(枚举)
            //   永远为 false，导致后端永远走 else(ios_to_pc) 分支——PC 账号查看绑定时用 findByDeviceUserIdAndStatus
            //   查不到任何记录(PC 永远不是 device 端)，弹框恒显示"暂无绑定关系"。改成枚举比较。
            if (user.getUserType() == com.example.aidevicecontrol.enums.UserType.VIP_CONTROL) {
                direction = "pc_to_ios";
                List<DeviceBinding> activeBindings = deviceBindingRepository.findByControlUserIdAndStatus(userId, "ACTIVE");
                for (DeviceBinding b : activeBindings) {
                    userRepository.findById(b.getDeviceUserId()).ifPresent(iosUser -> {
                        Map<String, Object> info = new HashMap<>();
                        info.put("bindingId", b.getId());
                        info.put("username", iosUser.getUsername());
                        info.put("nickname", iosUser.getNickname());
                        info.put("deviceId", iosUser.getDeviceId());
                        info.put("userType", iosUser.getUserType());
                        info.put("activated", iosUser.isActivationValid());
                        info.put("activationLevel", iosUser.getActivationLevel());
                        info.put("activationLevelName", iosUser.getActivationLevelName());
                        info.put("activationExpireAt", iosUser.getActivationExpireAt());
                        info.put("remark", b.getRemark());
                        info.put("bindTime", b.getBindCompleteTime());
                        boolean online = false;
                        try {
                            // ⭐ 2026-07-19：核对当前上报账号名，避免"设备覆盖"换绑后旧账号被误判成"在线"
                            online = deviceStateService.isDeviceOnlineForUser(iosUser.getDeviceId(), iosUser.getUsername());
                        } catch (Exception ignored) {}
                        info.put("online", online);
                        bindings.add(info);
                    });
                }
            } else {
                direction = "ios_to_pc";
                List<DeviceBinding> activeBindings = deviceBindingRepository.findByDeviceUserIdAndStatus(userId, "ACTIVE");
                for (DeviceBinding b : activeBindings) {
                    userRepository.findById(b.getControlUserId()).ifPresent(pcUser -> {
                        Map<String, Object> info = new HashMap<>();
                        info.put("bindingId", b.getId());
                        info.put("username", pcUser.getUsername());
                        info.put("deviceId", pcUser.getLastPcDeviceId());
                        info.put("remark", b.getRemark());
                        info.put("bindTime", b.getBindCompleteTime());
                        String pcLevelName = "未激活";
                        if (pcUser.getLastPcDeviceId() != null) {
                            try {
                                pcDeviceActivationRepository.findByPcDeviceId(pcUser.getLastPcDeviceId())
                                    .ifPresent(dev -> {
                                        info.put("pcActivationLevel", dev.getActivationLevel());
                                        info.put("pcActivationLevelName", dev.getActivationLevelName());
                                    });
                            } catch (Exception ignored) {}
                        }
                        if (!info.containsKey("pcActivationLevelName")) {
                            info.put("pcActivationLevelName", pcLevelName);
                        }
                        bindings.add(info);
                    });
                }
            }

            Map<String, Object> result = new HashMap<>();
            result.put("userId", userId);
            result.put("direction", direction);
            result.put("total", bindings.size());
            result.put("bindings", bindings);
            return ResponseEntity.ok(result);
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }
    
    private Long getAdminIdFromToken(String authHeader) {
        if (authHeader != null && authHeader.startsWith("Bearer ")) {
            String token = authHeader.substring(7);
            String username = jwtUtil.getUsernameFromToken(token);
            return adminRepository.findByUsername(username)
                    .map(Admin::getId)
                    .orElse(1L);
        }
        return 1L;
    }
    
    private String getAdminUsernameFromToken(String authHeader) {
        if (authHeader != null && authHeader.startsWith("Bearer ")) {
            String token = authHeader.substring(7);
            return jwtUtil.getUsernameFromToken(token);
        }
        return "admin";
    }
    
    /** 请求体里取字符串（移机接口 body 改成 Map<String,Object> 后用） */
    private String str(Object v) {
        return v == null ? null : String.valueOf(v);
    }

    private String getClientIp(HttpServletRequest request) {
        String ip = request.getHeader("X-Forwarded-For");
        if (ip == null || ip.isEmpty() || "unknown".equalsIgnoreCase(ip)) {
            ip = request.getHeader("X-Real-IP");
        }
        if (ip == null || ip.isEmpty() || "unknown".equalsIgnoreCase(ip)) {
            ip = request.getRemoteAddr();
        }
        // 多个代理时，取第一个
        if (ip != null && ip.contains(",")) {
            ip = ip.split(",")[0].trim();
        }
        return ip;
    }
    
    // ==================== 登录推流方式（主登录按钮走 SRS / SRT） ====================

    @GetMapping("/login-publish-mode")
    public ResponseEntity<?> getLoginPublishMode() {
        return ResponseEntity.ok(Map.of(
                "ios", systemConfigService.get(AuthController.CFG_LOGIN_PUBLISH_IOS, "srs"),
                "android", systemConfigService.get(AuthController.CFG_LOGIN_PUBLISH_ANDROID, "srt")));
    }

    @PostMapping("/login-publish-mode")
    public ResponseEntity<?> setLoginPublishMode(@RequestBody Map<String, Object> request) {
        try {
            for (String plat : new String[]{"ios", "android"}) {
                if (!request.containsKey(plat)) continue;
                String v = String.valueOf(request.get(plat)).toLowerCase();
                if (!"srs".equals(v) && !"srt".equals(v)) return ResponseEntity.badRequest().body(Map.of("error", plat + " 只能是 srs / srt"));
                systemConfigService.set("ios".equals(plat) ? AuthController.CFG_LOGIN_PUBLISH_IOS : AuthController.CFG_LOGIN_PUBLISH_ANDROID,
                        v, ("ios".equals(plat) ? "iOS" : "Android") + " 登录页主按钮推流方式 srs/srt");
            }
            return getLoginPublishMode();
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }

    // ==================== 日志保留天数（上传日志自动清理） ====================

    @GetMapping("/log-retention/config")
    public ResponseEntity<?> getLogRetentionConfig() {
        try {
            Map<String, Object> r = new HashMap<>();
            r.put("days", logRetentionTask.getRetentionDays());
            r.put("usage", logRetentionTask.usage());
            return ResponseEntity.ok(r);
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }

    @PostMapping("/log-retention/config")
    public ResponseEntity<?> setLogRetentionConfig(@RequestBody Map<String, Object> request) {
        try {
            Object v = request.get("days");
            if (!(v instanceof Number)) {
                return ResponseEntity.badRequest().body(Map.of("error", "days 必填"));
            }
            int days = ((Number) v).intValue();
            if (days < com.example.aidevicecontrol.task.LogRetentionTask.MIN_DAYS
                    || days > com.example.aidevicecontrol.task.LogRetentionTask.MAX_DAYS) {
                return ResponseEntity.badRequest().body(Map.of("error", "天数范围: 1-365"));
            }
            systemConfigService.set(com.example.aidevicecontrol.task.LogRetentionTask.CFG_RETENTION_DAYS,
                    String.valueOf(days), "上传日志（P2P/SRT/OTG/登录/PC登录等）保留天数，含今天，超过的每小时自动删除");
            return ResponseEntity.ok(Map.of("success", true, "days", days));
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }

    @PostMapping("/log-retention/execute")
    public ResponseEntity<?> executeLogRetention() {
        try {
            return ResponseEntity.ok(logRetentionTask.cleanup());
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }

    // ==================== 账号清理接口 ====================
    
    /**
     * 获取账号清理配置
     */
    @GetMapping("/cleanup/config")
    public ResponseEntity<?> getCleanupConfig() {
        try {
            boolean enabled = systemConfigService.getBoolean(
                    AccountCleanupTask.CFG_CLEANUP_ENABLED, true);
            int days = systemConfigService.getInt(
                    AccountCleanupTask.CFG_CLEANUP_DAYS, 30);
            return ResponseEntity.ok(Map.of(
                "enabled", enabled,
                "inactiveDays", days
            ));
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }
    
    /**
     * 更新账号清理配置
     */
    @PostMapping("/cleanup/config")
    public ResponseEntity<?> setCleanupConfig(@RequestBody Map<String, Object> request) {
        try {
            if (request.containsKey("enabled")) {
                boolean enabled = Boolean.TRUE.equals(request.get("enabled"));
                systemConfigService.setBoolean(AccountCleanupTask.CFG_CLEANUP_ENABLED,
                        enabled, "自动清理未激活设备端账号开关");
            }
            if (request.containsKey("inactiveDays")) {
                int days = ((Number) request.get("inactiveDays")).intValue();
                if (days < 1 || days > 365) {
                    return ResponseEntity.badRequest().body(Map.of("error", "天数范围: 1-365"));
                }
                systemConfigService.set(AccountCleanupTask.CFG_CLEANUP_DAYS,
                        String.valueOf(days), "未激活账号保留天数");
            }
            return ResponseEntity.ok(Map.of("success", true, "message", "清理配置已更新"));
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }
    
    /**
     * 预览待清理的未激活账号
     * 不执行删除，只返回待清理账号列表
     */
    @GetMapping("/cleanup/preview")
    public ResponseEntity<?> previewInactiveAccounts() {
        try {
            List<User> inactiveUsers = accountCleanupTask.previewInactiveAccounts();
            
            // 转换为简要信息
            List<Map<String, Object>> result = inactiveUsers.stream().map(u -> {
                Map<String, Object> map = new HashMap<>();
                map.put("id", u.getId());
                map.put("username", u.getUsername());
                map.put("nickname", u.getNickname());
                map.put("deviceId", u.getDeviceId());
                map.put("createdAt", u.getCreatedAt());
                map.put("activated", u.getActivated());
                return map;
            }).toList();
            
            Map<String, Object> response = new HashMap<>();
            response.put("count", result.size());
            response.put("users", result);
            response.put("message", "以下账号将在下次清理任务中被删除（每晚0点执行）");
            
            return ResponseEntity.ok(response);
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }
    
    /**
     * 手动执行账号清理
     * 立即清理所有超过30天未激活的账号
     */
    @PostMapping("/cleanup/execute")
    public ResponseEntity<?> executeCleanup() {
        try {
            int deletedCount = accountCleanupTask.manualCleanup();
            
            Map<String, Object> response = new HashMap<>();
            response.put("success", true);
            response.put("deletedCount", deletedCount);
            response.put("message", "清理完成，共删除 " + deletedCount + " 个账号");
            
            return ResponseEntity.ok(response);
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }
    
    /**
     * 获取待清理账号数量
     */
    @GetMapping("/cleanup/count")
    public ResponseEntity<?> getInactiveCount() {
        try {
            int days = systemConfigService.getInt(
                    AccountCleanupTask.CFG_CLEANUP_DAYS, 30);
            LocalDateTime cutoffDate = LocalDateTime.now().minusDays(days);
            long count = userRepository.countInactiveUsersBeforeDate(cutoffDate);
            
            return ResponseEntity.ok(Map.of(
                "count", count,
                "days", days,
                "cutoffDate", cutoffDate,
                "message", "注册超过" + days + "天且未激活的设备端账号数量"
            ));
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }
    
    // ==================== 未激活账号（区分 Android / iOS，按未激活天数一键清空）====================

    /**
     * 设备号 android 前缀 = Android 平台（Android 端 DeviceIDManager 生成规则：
     * deviceId = "android" + SHA256(...).take(32)；iOS 无此前缀）。据此区分平台。
     */
    private boolean isAndroidDeviceId(String deviceId) {
        return deviceId != null && deviceId.toLowerCase().startsWith("android");
    }

    /**
     * §57.6：OTG 专版设备号 = android 前缀 + otg 后缀（android-otg App DeviceIDManager 生成：
     * "android" + 32位hex + "otg"；主版无后缀，iOS 无前缀）。
     */
    private boolean isOtgDeviceId(String deviceId) {
        return isAndroidDeviceId(deviceId) && deviceId.toLowerCase().endsWith("otg");
    }

    /**
     * 未激活设备端账号列表（按平台区分 + 可按未激活天数过滤 + 分页）
     * GET /api/admin/inactive-accounts?platform=android|ios&minDays=0&page=0&size=20
     *   minDays=0 → 全部未激活；minDays=N → 仅注册满 N 天仍未激活的
     */
    @GetMapping("/inactive-accounts")
    public ResponseEntity<?> getInactiveAccounts(
            @RequestParam(defaultValue = "android") String platform,
            @RequestParam(defaultValue = "0") int minDays,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @RequestHeader("Authorization") String authHeader) {
        try {
            if (getAdminUsernameFromToken(authHeader) == null) {
                return ResponseEntity.status(401).body(Map.of("error", "未授权"));
            }
            if (minDays < 0) minDays = 0;
            LocalDateTime now = LocalDateTime.now();
            LocalDateTime cutoff = now.minusDays(minDays);
            List<User> inactive = userRepository.findInactiveUsersBeforeDate(cutoff);

            long androidTotal = inactive.stream().filter(u -> isAndroidDeviceId(u.getDeviceId())).count();
            long iosTotal = inactive.size() - androidTotal;

            boolean wantAndroid = "android".equalsIgnoreCase(platform);
            List<User> filtered = inactive.stream()
                    .filter(u -> isAndroidDeviceId(u.getDeviceId()) == wantAndroid)
                    .collect(java.util.stream.Collectors.toList());

            int filteredTotal = filtered.size();
            int from = Math.min(page * size, filteredTotal);
            int to = Math.min(from + size, filteredTotal);
            List<Map<String, Object>> users = filtered.subList(from, to).stream().map(u -> {
                Map<String, Object> m = new HashMap<>();
                m.put("id", u.getId());
                m.put("username", u.getUsername());
                m.put("nickname", u.getNickname());
                m.put("deviceId", u.getDeviceId());
                m.put("createdAt", u.getCreatedAt());
                long days = u.getCreatedAt() != null
                        ? java.time.Duration.between(u.getCreatedAt(), now).toDays() : 0;
                m.put("inactiveDays", days);
                return m;
            }).collect(java.util.stream.Collectors.toList());

            Map<String, Object> resp = new HashMap<>();
            resp.put("platform", wantAndroid ? "android" : "ios");
            resp.put("minDays", minDays);
            resp.put("androidTotal", androidTotal);
            resp.put("iosTotal", iosTotal);
            resp.put("filteredTotal", filteredTotal);
            resp.put("page", page);
            resp.put("size", size);
            resp.put("users", users);
            return ResponseEntity.ok(resp);
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }

    /**
     * 按平台 + 未激活天数 一键清空未激活账号
     * POST /api/admin/inactive-accounts/clear  body: { platform:"android"|"ios", minDays:N }
     *   复用 deleteAccountBySystem —— 与每晚 0 点定时清理同一套清空逻辑（解绑 PC / 删激活日志 / 删设备配置等）
     */
    @PostMapping("/inactive-accounts/clear")
    public ResponseEntity<?> clearInactiveAccounts(@RequestBody Map<String, Object> request,
            @RequestHeader("Authorization") String authHeader) {
        try {
            if (getAdminUsernameFromToken(authHeader) == null) {
                return ResponseEntity.status(401).body(Map.of("error", "未授权"));
            }
            String platform = request.get("platform") != null ? request.get("platform").toString() : "";
            boolean wantAndroid = "android".equalsIgnoreCase(platform);
            if (!wantAndroid && !"ios".equalsIgnoreCase(platform)) {
                return ResponseEntity.badRequest().body(Map.of("error", "platform 必须是 android 或 ios"));
            }
            int minDays = 0;
            Object md = request.get("minDays");
            if (md instanceof Number) minDays = ((Number) md).intValue();
            else if (md != null) { try { minDays = Integer.parseInt(md.toString().trim()); } catch (Exception ignore) {} }
            if (minDays < 0) minDays = 0;

            LocalDateTime cutoff = LocalDateTime.now().minusDays(minDays);
            List<User> targets = userRepository.findInactiveUsersBeforeDate(cutoff).stream()
                    .filter(u -> isAndroidDeviceId(u.getDeviceId()) == wantAndroid)
                    .collect(java.util.stream.Collectors.toList());

            java.util.Set<String> processedDeviceIds = new java.util.HashSet<>();
            int deleted = 0, failed = 0;
            for (User u : targets) {
                String deviceId = u.getDeviceId();
                if (deviceId != null && processedDeviceIds.contains(deviceId)) continue;
                try {
                    userService.deleteAccountBySystem(u.getUsername());
                    if (deviceId != null) processedDeviceIds.add(deviceId);
                    deleted++;
                } catch (Exception e) {
                    failed++;
                }
            }

            Map<String, Object> resp = new HashMap<>();
            resp.put("success", true);
            resp.put("platform", wantAndroid ? "android" : "ios");
            resp.put("minDays", minDays);
            resp.put("deletedCount", deleted);
            resp.put("failCount", failed);
            resp.put("message", "已清空 " + deleted + " 个未激活"
                    + (wantAndroid ? "Android" : "iOS") + "账号（未激活≥" + minDays + "天）");
            return ResponseEntity.ok(resp);
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }

    // ==================== 推流IP管理 ====================
    
    /**
     * 获取所有推流IP配置（包含当前连接数）
     */
    @GetMapping("/stream-ip/list")
    public ResponseEntity<?> listStreamIpConfigs() {
        try {
            // 使用新接口，返回包含当前连接数的节点状态
            List<Map<String, Object>> nodesStatus = streamIpConfigService.getAllNodesStatus();
            return ResponseEntity.ok(Map.of(
                "success", true,
                "data", nodesStatus,
                "total", nodesStatus.size()
            ));
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }
    
    /**
     * 获取运营商类型列表（下拉选择用）
     */
    @GetMapping("/stream-ip/carrier-types")
    public ResponseEntity<?> getStreamIpCarrierTypes() {
        return ResponseEntity.ok(Map.of(
            "success", true,
            "data", streamIpConfigService.getCarrierTypes()
        ));
    }
    
    /**
     * 添加推流IP配置（SRS节点）
     * POST /api/admin/stream-ip/add
     * Body: { ipAddress, port, carrierType, priority, remark, maxConnections }
     * 
     * 新字段说明：
     * - maxConnections: 最大推流连接数（默认50），超过此数量不再分配新用户到该节点
     */
    @PostMapping("/stream-ip/add")
    public ResponseEntity<?> addStreamIpConfig(@RequestBody Map<String, Object> request) {
        try {
            String ipAddress = (String) request.get("ipAddress");
            Integer port = request.get("port") != null ? ((Number) request.get("port")).intValue() : null;
            String carrierType = (String) request.get("carrierType");
            Integer priority = request.get("priority") != null ? ((Number) request.get("priority")).intValue() : null;
            String remark = (String) request.get("remark");
            Integer maxConnections = request.get("maxConnections") != null ? ((Number) request.get("maxConnections")).intValue() : 50;

            if (ipAddress == null || ipAddress.isEmpty()) {
                return ResponseEntity.badRequest().body(Map.of("error", "IP地址不能为空"));
            }

            StreamIpConfig config = streamIpConfigService.addConfig(ipAddress, port, carrierType, priority, remark, maxConnections);
            if (request.get("nodeLevel") != null) {
                config = streamIpConfigService.setNodeLevel(config.getId(), ((Number) request.get("nodeLevel")).intValue());
            }
            if (request.get("otgGroup") != null) {
                config = streamIpConfigService.setOtgGroup(config.getId(), ((Number) request.get("otgGroup")).intValue());
            }
            if (request.get("todesk") != null) {
                config = streamIpConfigService.setTodesk(config.getId(), Boolean.parseBoolean(String.valueOf(request.get("todesk"))));
            }
            if (request.get("bandwidthMbps") != null || request.get("bandwidthPct") != null) {
                config = streamIpConfigService.setBandwidth(config.getId(),
                        request.get("bandwidthMbps") != null ? ((Number) request.get("bandwidthMbps")).intValue() : null,
                        request.get("bandwidthPct") != null ? ((Number) request.get("bandwidthPct")).intValue() : null);
            }
            
            return ResponseEntity.ok(Map.of(
                "success", true,
                "message", "添加成功，最大连接数: " + config.getMaxConnections(),
                "data", config
            ));
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }
    
    /**
     * 更新推流IP配置（SRS节点）
     * PUT /api/admin/stream-ip/update/{id}
     * Body: { ipAddress, port, carrierType, priority, remark, enabled, maxConnections }
     */
    @PutMapping("/stream-ip/update/{id}")
    public ResponseEntity<?> updateStreamIpConfig(@PathVariable Long id, 
                                                   @RequestBody Map<String, Object> request) {
        try {
            String ipAddress = (String) request.get("ipAddress");
            Integer port = request.get("port") != null ? ((Number) request.get("port")).intValue() : null;
            String carrierType = (String) request.get("carrierType");
            Integer priority = request.get("priority") != null ? ((Number) request.get("priority")).intValue() : null;
            String remark = (String) request.get("remark");
            Boolean enabled = (Boolean) request.get("enabled");
            Integer maxConnections = request.get("maxConnections") != null ? ((Number) request.get("maxConnections")).intValue() : null;

            StreamIpConfig config = streamIpConfigService.updateConfig(id, ipAddress, port, carrierType, priority, remark, enabled, maxConnections);
            if (request.get("nodeLevel") != null) {
                config = streamIpConfigService.setNodeLevel(id, ((Number) request.get("nodeLevel")).intValue());
            }
            if (request.get("otgGroup") != null) {
                config = streamIpConfigService.setOtgGroup(id, ((Number) request.get("otgGroup")).intValue());
            }
            if (request.get("todesk") != null) {
                config = streamIpConfigService.setTodesk(id, Boolean.parseBoolean(String.valueOf(request.get("todesk"))));
            }
            if (request.get("bandwidthMbps") != null || request.get("bandwidthPct") != null) {
                config = streamIpConfigService.setBandwidth(id,
                        request.get("bandwidthMbps") != null ? ((Number) request.get("bandwidthMbps")).intValue() : null,
                        request.get("bandwidthPct") != null ? ((Number) request.get("bandwidthPct")).intValue() : null);
            }
            
            return ResponseEntity.ok(Map.of(
                "success", true,
                "message", "更新成功",
                "data", config
            ));
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }
    
    /**
     * 删除推流IP配置
     */
    @DeleteMapping("/stream-ip/delete/{id}")
    public ResponseEntity<?> deleteStreamIpConfig(@PathVariable Long id) {
        try {
            streamIpConfigService.deleteConfig(id);
            return ResponseEntity.ok(Map.of(
                "success", true,
                "message", "删除成功"
            ));
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }
    
    /**
     * 启用/禁用推流IP配置
     */
    @PostMapping("/stream-ip/toggle/{id}")
    public ResponseEntity<?> toggleStreamIpConfig(@PathVariable Long id, 
                                                   @RequestParam boolean enabled) {
        try {
            StreamIpConfig config = streamIpConfigService.toggleEnabled(id, enabled);
            return ResponseEntity.ok(Map.of(
                "success", true,
                "message", enabled ? "已启用" : "已禁用",
                "data", config
            ));
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }
    
    /**
     * 账号指定 SRS 节点列表（和用户管理「指定节点」的 SRS 节点是同一个字段；SRT 指定在 /api/admin/srt/assignments，两套分开）
     * GET /api/admin/stream-ip/assignments
     */
    @GetMapping("/stream-ip/assignments")
    public ResponseEntity<?> listStreamIpAssignments() {
        Map<Long, StreamIpConfig> byId = new HashMap<>();
        for (StreamIpConfig c : streamIpConfigService.getAllConfigs()) byId.put(c.getId(), c);
        List<Map<String, Object>> out = new ArrayList<>();
        for (User u : userRepository.findByAssignedStreamIpIdIsNotNullOrderByUsernameAsc()) {
            StreamIpConfig c = byId.get(u.getAssignedStreamIpId());
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("username", u.getUsername());
            row.put("nickname", u.getNickname());
            row.put("streamIpId", u.getAssignedStreamIpId());
            row.put("nodeIp", c == null ? null : c.getIpAddress());
            row.put("nodeRemark", c == null ? null : c.getRemark());
            row.put("nodeEnabled", c != null && !Boolean.FALSE.equals(c.getEnabled()));
            NodeAssignExpiry.put(row, u.getAssignedStreamIpExpireAt());
            out.add(row);
        }
        return ResponseEntity.ok(Map.of("success", true, "assignments", out));
    }

    /**
     * 按账号指定 / 取消 SRS 节点（效果同用户管理「指定节点」里的 SRS 节点，下次登录生效）
     * POST /api/admin/stream-ip/assignments  Body: { username, streamIpId, expireHours }
     *   streamIpId 空 = 取消指定，恢复自动；expireHours 0 = 不到期，不传 = 节点没变就保持原到期
     */
    @PostMapping("/stream-ip/assignments")
    public ResponseEntity<?> setStreamIpAssignment(@RequestBody Map<String, Object> body) {
        try {
            String username = body.get("username") == null ? "" : String.valueOf(body.get("username")).trim();
            if (username.isEmpty()) return ResponseEntity.badRequest().body(Map.of("error", "请填写账号"));
            Optional<User> userOpt = userRepository.findByUsername(username);
            if (userOpt.isEmpty()) return ResponseEntity.badRequest().body(Map.of("error", "账号不存在: " + username));
            User user = userOpt.get();
            if (!user.getUserType().isDeviceType()) {
                return ResponseEntity.badRequest().body(Map.of("error", "只能给设备端账号（iOS/Android）指定 SRS 节点"));
            }
            Long streamIpId = null;
            Object v = body.get("streamIpId");
            if (v != null && !String.valueOf(v).isBlank()) streamIpId = (long) Double.parseDouble(String.valueOf(v));
            if (streamIpId != null && streamIpId <= 0) streamIpId = null;
            String ip = null;
            if (streamIpId != null) {
                Optional<StreamIpConfig> c = streamIpConfigService.getConfigById(streamIpId);
                if (c.isEmpty()) return ResponseEntity.badRequest().body(Map.of("error", "SRS 节点不存在: " + streamIpId));
                ip = c.get().getIpAddress();
            }
            applySrsAssignment(user, streamIpId, NodeAssignExpiry.parseHours(body.get("expireHours")));
            userRepository.save(user);
            return ResponseEntity.ok(Map.of("success", true,
                    "message", streamIpId == null ? "已取消指定（恢复自动分配）"
                            : "已指定 SRS 节点 " + ip + "（该账号下次登录生效）" + srsExpireText(user)));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }

    /** 「按会员到期」快捷选项：账号当前等级到期时间换算成小时 */
    @GetMapping("/stream-ip/member-hours")
    public ResponseEntity<?> streamIpMemberHours(@RequestParam String username) {
        return SrtAdminController.memberHoursResponse(userRepository, username);
    }

    /**
     * 写 SRS 指定 + 到期。expireHours：null = 节点没变就保持原到期（换节点 / 取消 = 不到期），0 = 不到期，&gt;0 = 从现在起多少小时
     */
    static void applySrsAssignment(User user, Long streamIpId, Integer expireHours) {
        LocalDateTime exp;
        if (streamIpId == null) {
            exp = null;
        } else if (expireHours == null) {
            exp = streamIpId.equals(user.getAssignedStreamIpId()) ? user.getAssignedStreamIpExpireAt() : null;
        } else {
            exp = NodeAssignExpiry.fromHours(expireHours);
        }
        user.setAssignedStreamIpId(streamIpId);
        user.setAssignedStreamIpExpireAt(exp == null ? null : exp.withNano(0));
    }

    private static String srsExpireText(User user) {
        LocalDateTime exp = user.getAssignedStreamIpExpireAt();
        return exp == null ? "，不到期" : "，" + exp.toString().replace('T', ' ') + " 到期后回到自动分配";
    }

    // ==================== iOS用户推流IP切换 ====================
    
    /**
     * 切换iOS用户的推流IP
     * 设置用户指定的推流IP配置，设为null则恢复自动匹配
     * 
     * POST /api/admin/members/{id}/stream-ip
     * Body: { streamIpId: 1 } 或 { streamIpId: null }
     */
    @PostMapping("/members/{id}/stream-ip")
    public ResponseEntity<?> setUserStreamIp(@PathVariable Long id,
                                              @RequestBody Map<String, Object> request) {
        try {
            // 查找用户
            Optional<User> userOpt = userRepository.findById(id);
            if (userOpt.isEmpty()) {
                return ResponseEntity.badRequest().body(Map.of("error", "用户不存在"));
            }
            
            User user = userOpt.get();
            
            // 设备端（iOS VIP_VIEW / Android ANDROID_VIEW）都走 allocateNodeForUser(assignedStreamIpId)，PC 控制端不推流
            if (!user.getUserType().isDeviceType()) {
                return ResponseEntity.badRequest().body(Map.of("error", "只能为设备端用户（iOS/Android）设置推流IP"));
            }
            
            // 获取推流IP配置ID
            Long streamIpId = null;
            Object streamIpIdObj = request.get("streamIpId");
            if (streamIpIdObj != null) {
                streamIpId = ((Number) streamIpIdObj).longValue();
                
                // 验证配置是否存在
                Optional<StreamIpConfig> configOpt = streamIpConfigService.getConfigById(streamIpId);
                if (configOpt.isEmpty()) {
                    return ResponseEntity.badRequest().body(Map.of("error", "推流IP配置不存在"));
                }
            }
            
            // 更新用户的推流IP配置（expireHours：0 = 不到期，不传 = 节点没变就保持原到期）
            applySrsAssignment(user, streamIpId, NodeAssignExpiry.parseHours(request.get("expireHours")));
            userRepository.save(user);
            
            // 构建响应
            Map<String, Object> response = new HashMap<>();
            response.put("success", true);
            response.put("userId", user.getId());
            response.put("username", user.getUsername());
            response.put("assignedStreamIpId", streamIpId);
            response.put("assignedStreamIpExpireAt", user.getAssignedStreamIpExpireAt());
            
            if (streamIpId != null) {
                StreamIpConfig config = streamIpConfigService.getConfigById(streamIpId).get();
                response.put("streamIp", config.getIpAddress());
                response.put("streamPort", config.getPort());
                response.put("remark", config.getRemark());
                response.put("message", "推流IP已切换为: " + config.getIpAddress() + " (" + config.getRemark() + ")" + srsExpireText(user));
            } else {
                response.put("message", "已恢复自动匹配推流IP");
            }
            
            return ResponseEntity.ok(response);
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }
    
    /**
     * 获取iOS用户当前的推流IP配置
     */
    @GetMapping("/members/{id}/stream-ip")
    public ResponseEntity<?> getUserStreamIp(@PathVariable Long id) {
        try {
            Optional<User> userOpt = userRepository.findById(id);
            if (userOpt.isEmpty()) {
                return ResponseEntity.badRequest().body(Map.of("error", "用户不存在"));
            }
            
            User user = userOpt.get();
            
            Map<String, Object> response = new HashMap<>();
            response.put("success", true);
            response.put("userId", user.getId());
            response.put("username", user.getUsername());
            response.put("assignedStreamIpId", user.getAssignedStreamIpId());
            NodeAssignExpiry.put(response, user.getAssignedStreamIpExpireAt());
            LocalDateTime memberExp = NodeAssignExpiry.memberExpireAt(user);
            response.put("memberExpireAt", memberExp == null ? null : memberExp.toString());
            response.put("memberHours", NodeAssignExpiry.memberHours(user));
            
            if (user.getAssignedStreamIpId() != null) {
                Optional<StreamIpConfig> configOpt = streamIpConfigService.getConfigById(user.getAssignedStreamIpId());
                if (configOpt.isPresent()) {
                    StreamIpConfig config = configOpt.get();
                    response.put("streamIp", config.getIpAddress());
                    response.put("streamPort", config.getPort());
                    response.put("carrierType", config.getCarrierType());
                    response.put("remark", config.getRemark());
                    boolean expired = NodeAssignExpiry.expired(user.getAssignedStreamIpExpireAt());
                    response.put("matchType", expired ? "EXPIRED" : "ASSIGNED");
                    if (expired) response.put("message", "指定已到期，按自动分配");
                } else {
                    response.put("matchType", "AUTO");
                    response.put("message", "指定配置已失效，将自动匹配");
                }
            } else {
                response.put("matchType", "AUTO");
                response.put("message", "自动匹配（根据运营商）");
            }
            
            return ResponseEntity.ok(response);
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }
    
    /**
     * 批量切换iOS用户的推流IP
     * POST /api/admin/members/batch-stream-ip
     * Body: { userIds: [1,2,3], streamIpId: 1 }
     */
    @PostMapping("/members/batch-stream-ip")
    public ResponseEntity<?> batchSetUserStreamIp(@RequestBody Map<String, Object> request) {
        try {
            @SuppressWarnings("unchecked")
            List<Number> userIds = (List<Number>) request.get("userIds");
            Long streamIpId = request.get("streamIpId") != null ? 
                    ((Number) request.get("streamIpId")).longValue() : null;
            Integer bh = NodeAssignExpiry.parseHours(request.get("expireHours"));
            Integer batchHours = bh == null ? 0 : bh;
            
            if (userIds == null || userIds.isEmpty()) {
                return ResponseEntity.badRequest().body(Map.of("error", "用户ID列表不能为空"));
            }
            
            // 验证推流IP配置
            if (streamIpId != null) {
                Optional<StreamIpConfig> configOpt = streamIpConfigService.getConfigById(streamIpId);
                if (configOpt.isEmpty()) {
                    return ResponseEntity.badRequest().body(Map.of("error", "推流IP配置不存在"));
                }
            }
            
            int successCount = 0;
            int failCount = 0;
            
            for (Number userId : userIds) {
                try {
                    Optional<User> userOpt = userRepository.findById(userId.longValue());
                    if (userOpt.isPresent()) {
                        User user = userOpt.get();
                        if (user.getUserType().isDeviceType()) {
                            applySrsAssignment(user, streamIpId, batchHours);
                            userRepository.save(user);
                            successCount++;
                        } else {
                            failCount++;
                        }
                    } else {
                        failCount++;
                    }
                } catch (Exception e) {
                    failCount++;
                }
            }
            
            return ResponseEntity.ok(Map.of(
                "success", true,
                "message", "批量设置完成",
                "successCount", successCount,
                "failCount", failCount,
                "streamIpId", streamIpId
            ));
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }
    
    /**
     * 删除iOS用户
     * 会自动解绑关联的PC端并发送WebSocket通知
     */
    @DeleteMapping("/users/ios/{userId}")
    public ResponseEntity<?> deleteIosUser(@PathVariable Long userId,
                                           @RequestHeader("Authorization") String authHeader) {
        try {
            // 验证管理员身份
            String adminUsername = getAdminUsernameFromToken(authHeader);
            if (adminUsername == null) {
                return ResponseEntity.status(401).body(Map.of("error", "未授权"));
            }
            
            // 查找用户
            Optional<User> userOpt = userRepository.findById(userId);
            if (userOpt.isEmpty()) {
                return ResponseEntity.badRequest().body(Map.of("error", "用户不存在"));
            }
            
            User user = userOpt.get();
            
            // 验证是否是iOS用户
            if (user.getUserType() != com.example.aidevicecontrol.enums.UserType.VIP_VIEW) {
                return ResponseEntity.badRequest().body(Map.of("error", "只能删除iOS设备端用户"));
            }
            
            String username = user.getUsername();
            String nickname = user.getNickname();
            
            // 调用系统删除方法（会自动解绑PC端并发送WebSocket通知）
            userService.deleteAccountBySystem(username);
            
            return ResponseEntity.ok(Map.of(
                "success", true,
                "message", "iOS用户删除成功",
                "deletedUserId", userId,
                "deletedUsername", username,
                "deletedNickname", nickname != null ? nickname : ""
            ));
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }
    
    /**
     * 批量删除iOS用户
     * 会自动解绑关联的PC端并发送WebSocket通知
     */
    @DeleteMapping("/users/ios/batch")
    public ResponseEntity<?> batchDeleteIosUsers(@RequestBody Map<String, Object> request,
                                                  @RequestHeader("Authorization") String authHeader) {
        try {
            // 验证管理员身份
            String adminUsername = getAdminUsernameFromToken(authHeader);
            if (adminUsername == null) {
                return ResponseEntity.status(401).body(Map.of("error", "未授权"));
            }
            
            @SuppressWarnings("unchecked")
            List<Number> userIds = (List<Number>) request.get("userIds");
            
            if (userIds == null || userIds.isEmpty()) {
                return ResponseEntity.badRequest().body(Map.of("error", "用户ID列表不能为空"));
            }
            
            int successCount = 0;
            int failCount = 0;
            StringBuilder failReasons = new StringBuilder();
            
            for (Number userId : userIds) {
                try {
                    Optional<User> userOpt = userRepository.findById(userId.longValue());
                    if (userOpt.isEmpty()) {
                        failCount++;
                        failReasons.append("用户ID ").append(userId).append(" 不存在; ");
                        continue;
                    }
                    
                    User user = userOpt.get();
                    
                    // 验证是否是iOS用户
                    if (user.getUserType() != com.example.aidevicecontrol.enums.UserType.VIP_VIEW) {
                        failCount++;
                        failReasons.append("用户ID ").append(userId).append(" 不是iOS用户; ");
                        continue;
                    }
                    
                    // 调用系统删除方法
                    userService.deleteAccountBySystem(user.getUsername());
                    successCount++;
                    
                } catch (Exception e) {
                    failCount++;
                    failReasons.append("用户ID ").append(userId).append(" 删除失败: ").append(e.getMessage()).append("; ");
                }
            }
            
            Map<String, Object> response = new HashMap<>();
            response.put("success", true);
            response.put("message", "批量删除完成");
            response.put("successCount", successCount);
            response.put("failCount", failCount);
            if (failCount > 0) {
                response.put("failReasons", failReasons.toString());
            }
            
            return ResponseEntity.ok(response);
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }

    /**
     * 删除PC端账号
     * 清理绑定关系、激活日志、激活码关联后删除账号
     * iOS/Android 设备账号本身不受影响
     */
    @DeleteMapping("/users/pc/{userId}")
    public ResponseEntity<?> deletePcUser(@PathVariable Long userId,
                                          @RequestHeader("Authorization") String authHeader) {
        try {
            String adminUsername = getAdminUsernameFromToken(authHeader);
            if (adminUsername == null) {
                return ResponseEntity.status(401).body(Map.of("error", "未授权"));
            }

            Optional<User> userOpt = userRepository.findById(userId);
            if (userOpt.isEmpty()) {
                return ResponseEntity.badRequest().body(Map.of("error", "用户不存在"));
            }

            User user = userOpt.get();

            if (user.getUserType() != com.example.aidevicecontrol.enums.UserType.VIP_CONTROL) {
                return ResponseEntity.badRequest().body(Map.of("error", "只能删除PC端控制账号"));
            }

            String username = user.getUsername();

            userService.deletePcAccountBySystem(username);

            return ResponseEntity.ok(Map.of(
                "success", true,
                "message", "PC端账号删除成功",
                "deletedUserId", userId,
                "deletedUsername", username
            ));
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }

    // ==================== 留言管理 ====================
    
    /**
     * 获取留言列表
     * GET /api/admin/messages?status=0&keyword=xxx&page=0&size=20
     */
    @GetMapping("/messages")
    public ResponseEntity<?> getMessages(
            @RequestParam(required = false) Integer status,
            @RequestParam(required = false) String keyword,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        try {
            Page<Message> messages = messageService.getAllMessages(status, keyword, page, size);
            
            // §56.11 批量拉本页留言的全部回复（无限回复，对话流展示）
            List<Long> msgIds = messages.getContent().stream().map(Message::getId).toList();
            Map<Long, List<com.example.aidevicecontrol.entity.MessageReply>> repliesGrouped =
                    messageService.getRepliesGrouped(msgIds);
            
            // 转换为响应格式
            List<Map<String, Object>> content = messages.getContent().stream().map(m -> {
                Map<String, Object> map = new HashMap<>();
                map.put("id", m.getId());
                map.put("userId", m.getUserId());
                map.put("username", m.getUsername());
                map.put("nickname", m.getNickname());
                map.put("content", m.getContent());
                map.put("status", m.getStatus());
                map.put("statusName", m.getStatusName());
                map.put("replyContent", m.getReplyContent());
                map.put("replyAdminName", m.getReplyAdminName());
                map.put("replyAt", m.getReplyAt());
                map.put("ipAddress", m.getIpAddress());
                map.put("createdAt", m.getCreatedAt());
                // §56.11 全部回复（时间正序）+ 用户是否已读
                map.put("replies", repliesGrouped.getOrDefault(m.getId(), List.of()).stream().map(r -> {
                    Map<String, Object> rm = new HashMap<>();
                    rm.put("id", r.getId());
                    rm.put("content", r.getContent());
                    rm.put("adminName", r.getAdminName());
                    rm.put("readByUser", r.getReadByUser());
                    rm.put("createdAt", r.getCreatedAt());
                    return rm;
                }).toList());
                return map;
            }).toList();
            
            Map<String, Object> response = new HashMap<>();
            response.put("content", content);
            response.put("totalElements", messages.getTotalElements());
            response.put("totalPages", messages.getTotalPages());
            response.put("size", messages.getSize());
            response.put("number", messages.getNumber());
            
            return ResponseEntity.ok(response);
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }
    
    /**
     * 获取留言统计
     * GET /api/admin/messages/stats
     */
    @GetMapping("/messages/stats")
    public ResponseEntity<?> getMessageStats() {
        try {
            Map<String, Object> stats = messageService.getMessageStats();
            return ResponseEntity.ok(stats);
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }
    
    /**
     * 回复留言
     * POST /api/admin/messages/{id}/reply
     * Body: { "content": "回复内容" }
     */
    @PostMapping("/messages/{id}/reply")
    public ResponseEntity<?> replyMessage(@PathVariable Long id,
                                          @RequestBody Map<String, String> request,
                                          @RequestHeader("Authorization") String authHeader) {
        try {
            String content = request.get("content");
            Message message;
            if (com.example.aidevicecontrol.security.AgentAdminAccess.isAgentCaller()) {
                Agent agent = agentRepository.findByUsername(getAdminUsernameFromToken(authHeader))
                        .orElseThrow(() -> new RuntimeException("代理不存在"));
                String name = agent.getNickname() != null && !agent.getNickname().isBlank() ? agent.getNickname() : agent.getUsername();
                message = messageService.replyMessage(id, null, content, name);
            } else {
                message = messageService.replyMessage(id, getAdminIdFromToken(authHeader), content);
            }
            
            return ResponseEntity.ok(Map.of(
                "success", true,
                "message", "回复成功",
                "data", Map.of(
                    "id", message.getId(),
                    "replyContent", message.getReplyContent(),
                    "replyAdminName", message.getReplyAdminName(),
                    "replyAt", message.getReplyAt()
                )
            ));
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }
    
    /**
     * 关闭留言
     * POST /api/admin/messages/{id}/close
     */
    @PostMapping("/messages/{id}/close")
    public ResponseEntity<?> closeMessage(@PathVariable Long id) {
        try {
            messageService.closeMessage(id);
            return ResponseEntity.ok(Map.of("success", true, "message", "留言已关闭"));
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }
    
    /**
     * 删除留言
     * DELETE /api/admin/messages/{id}
     */
    @DeleteMapping("/messages/{id}")
    public ResponseEntity<?> deleteMessage(@PathVariable Long id) {
        try {
            messageService.deleteMessage(id);
            return ResponseEntity.ok(Map.of("success", true, "message", "留言已删除"));
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }
    
    /**
     * 获取留言配置
     * GET /api/admin/messages/config
     */
    @GetMapping("/messages/config")
    public ResponseEntity<?> getMessageConfig() {
        try {
            return ResponseEntity.ok(Map.of(
                "maxLength", messageService.getMessageMaxLength()
            ));
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }
    
    /**
     * 设置留言配置
     * POST /api/admin/messages/config
     * Body: { "maxLength": 200 }
     */
    @PostMapping("/messages/config")
    public ResponseEntity<?> setMessageConfig(@RequestBody Map<String, Object> request) {
        try {
            Integer maxLength = ((Number) request.get("maxLength")).intValue();
            messageService.setMessageMaxLength(maxLength);
            return ResponseEntity.ok(Map.of(
                "success", true,
                "message", "配置已更新",
                "maxLength", maxLength
            ));
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }
    
    // ==================== SRS流媒体配置 ====================
    
    /**
     * 获取SRS配置
     * GET /api/admin/srs/config
     */
    @GetMapping("/srs/config")
    public ResponseEntity<?> getSrsConfig() {
        try {
            Map<String, Object> config = new HashMap<>();
            config.put("maxViewersPerStream", systemConfigService.getInt("max_viewers_per_stream", 2));
            config.put("requirePublishToken", systemConfigService.getBoolean("srs_require_publish_token", false));
            config.put("requirePlayToken", systemConfigService.getBoolean("srs_require_play_token", false));
            
            return ResponseEntity.ok(Map.of(
                "success", true,
                "data", config
            ));
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }
    
    /**
     * 设置SRS配置
     * POST /api/admin/srs/config
     * Body: { 
     *   "maxViewersPerStream": 2,
     *   "requirePublishToken": false,
     *   "requirePlayToken": false
     * }
     */
    @PostMapping("/srs/config")
    public ResponseEntity<?> setSrsConfig(@RequestBody Map<String, Object> request) {
        try {
            // 设置最大观看人数
            if (request.containsKey("maxViewersPerStream")) {
                int maxViewers = ((Number) request.get("maxViewersPerStream")).intValue();
                if (maxViewers < 1 || maxViewers > 100) {
                    return ResponseEntity.badRequest().body(Map.of("error", "观看人数限制范围：1-100"));
                }
                systemConfigService.setInt("max_viewers_per_stream", maxViewers, "每个流最大观看人数");
            }
            
            // 设置是否强制推流Token
            if (request.containsKey("requirePublishToken")) {
                boolean require = (Boolean) request.get("requirePublishToken");
                systemConfigService.setBoolean("srs_require_publish_token", require, "是否强制验证推流Token");
            }
            
            // 设置是否强制播放Token
            if (request.containsKey("requirePlayToken")) {
                boolean require = (Boolean) request.get("requirePlayToken");
                systemConfigService.setBoolean("srs_require_play_token", require, "是否强制验证播放Token");
            }
            
            return ResponseEntity.ok(Map.of(
                "success", true,
                "message", "SRS配置已更新"
            ));
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }
    
    /**
     * 获取当前活跃的流列表
     * GET /api/admin/srs/streams
     */
    @GetMapping("/srs/streams")
    public ResponseEntity<?> getActiveStreams() {
        try {
            // TODO: 实现获取当前活跃流列表
            // 可以通过SRS的HTTP API获取，或者从Redis中获取已记录的流
            return ResponseEntity.ok(Map.of(
                "success", true,
                "message", "功能开发中",
                "data", List.of()
            ));
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }
    
    // ==================== 系统配置管理 ====================
    
    /**
     * 获取所有系统配置
     * GET /api/admin/system/config
     */
    @GetMapping("/system/config")
    public ResponseEntity<?> getAllSystemConfig() {
        try {
            List<SystemConfig> configs = systemConfigService.getAll();
            if (com.example.aidevicecontrol.security.AgentAdminAccess.isAgentCaller()) {
                configs = configs.stream()
                        .filter(c -> com.example.aidevicecontrol.security.AgentAdminAccess.APP_OPS_CONFIG_KEYS.contains(c.getConfigKey()))
                        .toList();
            }
            return ResponseEntity.ok(Map.of(
                "success", true,
                "data", configs
            ));
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }
    
    /**
     * 设置系统配置
     * POST /api/admin/system/config
     * Body: { "key": "xxx", "value": "xxx", "description": "xxx" }
     */
    @PostMapping("/system/config")
    public ResponseEntity<?> setSystemConfig(@RequestBody Map<String, String> request) {
        try {
            String key = request.get("key");
            String value = request.get("value");
            String description = request.get("description");
            
            if (key == null || key.isEmpty()) {
                return ResponseEntity.badRequest().body(Map.of("error", "配置Key不能为空"));
            }
            if (com.example.aidevicecontrol.security.AgentAdminAccess.isAgentCaller()
                    && !com.example.aidevicecontrol.security.AgentAdminAccess.APP_OPS_CONFIG_KEYS.contains(key)) {
                return ResponseEntity.status(403).body(Map.of("error", "没有权限修改该配置"));
            }
            
            SystemConfig config = systemConfigService.set(key, value, description);
            return ResponseEntity.ok(Map.of(
                "success", true,
                "message", "配置已保存",
                "data", config
            ));
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }
    
    /**
     * 删除系统配置
     * DELETE /api/admin/system/config/{key}
     */
    @DeleteMapping("/system/config/{key}")
    public ResponseEntity<?> deleteSystemConfig(@PathVariable String key) {
        try {
            systemConfigService.delete(key);
            return ResponseEntity.ok(Map.of(
                "success", true,
                "message", "配置已删除"
            ));
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }
    
    // ==================== 激活等级FPS配置 ====================
    
    /**
     * 获取各激活等级对应的FPS配置
     * GET /api/admin/level-fps/config
     * 
     * 返回: { success: true, data: [30, 60, 120, 180, 240] }
     * 数组下标对应: 0=试用, 1=高清, 2=超清, 3=超高清, 4=超高帧
     */
    @GetMapping("/level-fps/config")
    public ResponseEntity<?> getLevelFpsConfig() {
        try {
            int[] fpsArray = systemConfigService.getLevelFpsArray();
            // 转为List返回JSON数组
            List<Integer> fpsList = new java.util.ArrayList<>();
            for (int fps : fpsArray) {
                fpsList.add(fps);
            }
            return ResponseEntity.ok(Map.of(
                "success", true,
                "data", fpsList
            ));
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }
    
    /**
     * 设置各激活等级对应的FPS配置
     * POST /api/admin/level-fps/config
     * Body: { "fpsArray": [30, 60, 120, 180, 240] }
     * 
     * 数组下标对应: 0=试用, 1=高清, 2=超清, 3=超高清, 4=超高帧
     * 每个值范围: 1-240
     */
    @PostMapping("/level-fps/config")
    @SuppressWarnings("unchecked")
    public ResponseEntity<?> setLevelFpsConfig(@RequestBody Map<String, Object> request) {
        try {
            Object fpsObj = request.get("fpsArray");
            if (fpsObj == null) {
                return ResponseEntity.badRequest().body(Map.of("error", "fpsArray不能为空"));
            }
            
            List<Number> fpsList;
            if (fpsObj instanceof List) {
                fpsList = (List<Number>) fpsObj;
            } else {
                return ResponseEntity.badRequest().body(Map.of("error", "fpsArray必须为数组"));
            }
            
            if (fpsList.size() != 5 && fpsList.size() != 6) {
                return ResponseEntity.badRequest().body(Map.of("error", "fpsArray必须为6个元素，对应 level 0(试用)~5(" + com.example.aidevicecontrol.util.LevelNames.level5() + ")"));
            }
            
            int[] fpsArray = new int[fpsList.size()];
            for (int i = 0; i < fpsArray.length; i++) {
                int val = fpsList.get(i).intValue();
                if (val < 1 || val > 240) {
                    return ResponseEntity.badRequest().body(Map.of("error", "FPS值必须在1-240范围内，第" + i + "个值(" + val + ")无效"));
                }
                fpsArray[i] = val;
            }
            
            systemConfigService.setLevelFpsArray(fpsArray);
            
            // 返回保存后的值
            List<Integer> resultList = new java.util.ArrayList<>();
            for (int fps : systemConfigService.getLevelFpsArray()) {
                resultList.add(fps);
            }
            return ResponseEntity.ok(Map.of(
                "success", true,
                "message", "FPS配置已保存",
                "data", resultList
            ));
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }
    
    // ==================== 试用配置管理 ====================

    /**
     * 获取试用配置（试用次数 + 各阶段时长）
     * GET /api/admin/trial/config
     *
     * 返回示例：
     * {
     *   "success": true,
     *   "config": "30,5,6",
     *   "stage1Minutes": 30,
     *   "otherStageMinutes": 5,
     *   "stageCount": 6,
     *   "totalStages": 6,
     *   "totalDailyMinutes": 55
     * }
     */
    @GetMapping("/trial/config")
    public ResponseEntity<?> getTrialConfig() {
        try {
            Map<String, Object> info = trialTimeService.getTrialConfigInfo();
            info.put("success", true);
            return ResponseEntity.ok(info);
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }

    /**
     * 设置试用配置（试用次数 + 各阶段时长）
     * POST /api/admin/trial/config
     * Body: { "stage1Minutes": 30, "otherStageMinutes": 5, "stageCount": 6 }
     *   或: { "config": "30,5,6" }
     *
     * ⚠️ 修改后会重置所有未激活账号到初始状态（第1阶段，0秒）
     */
    @PostMapping("/trial/config")
    public ResponseEntity<?> setTrialConfig(@RequestBody Map<String, Object> request) {
        try {
            String config;
            Object configObj = request.get("config");
            if (configObj != null && !configObj.toString().trim().isEmpty()) {
                config = configObj.toString().trim();
            } else {
                Object s1 = request.get("stage1Minutes");
                Object other = request.get("otherStageMinutes");
                if (other == null) other = request.get("stage2to6Minutes");
                Object count = request.get("stageCount");
                if (s1 == null || other == null) {
                    return ResponseEntity.badRequest().body(Map.of("error", "缺少参数 stage1Minutes / otherStageMinutes"));
                }
                int countVal = count != null ? ((Number) count).intValue() : 6;
                config = ((Number) s1).intValue() + "," + ((Number) other).intValue() + "," + countVal;
            }

            Map<String, Object> result = trialTimeService.updateTrialConfig(config);
            if (Boolean.TRUE.equals(result.get("success"))) {
                return ResponseEntity.ok(result);
            } else {
                return ResponseEntity.badRequest().body(result);
            }
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }

    /**
     * 总后台「OTG设置」：4 个会员等级的分辨率上限（PC-OTG 登录时下发，开通 N 级 → 不超过第 N 级上限的档位可用）
     * GET /api/admin/otg/level-resolutions → { list: [{level,width,height}], defaults: [...] }
     */
    @GetMapping("/otg/level-resolutions")
    public ResponseEntity<?> getOtgLevelResolutions() {
        java.util.List<Map<String, Object>> defaults = new java.util.ArrayList<>();
        for (int i = 0; i < 4; i++) {
            int[] d = SystemConfigService.DEFAULT_OTG_LEVEL_RESOLUTIONS[i];
            defaults.add(Map.of("level", i + 1, "width", d[0], "height", d[1], "fps", d[2]));
        }
        return ResponseEntity.ok(Map.of("list", systemConfigService.getOtgLevelResolutions(), "defaults", defaults));
    }

    /** POST /api/admin/otg/level-resolutions  Body: { list: [{level,width,height}] × 4 } */
    @PostMapping("/otg/level-resolutions")
    public ResponseEntity<?> setOtgLevelResolutions(@RequestBody Map<String, Object> body) {
        try {
            Object raw = body.get("list");
            if (!(raw instanceof java.util.List<?> list) || list.size() != 4) {
                return ResponseEntity.badRequest().body(Map.of("error", "需要 4 个等级的分辨率"));
            }
            StringBuilder json = new StringBuilder("[");
            long prevPixels = 0;
            for (int i = 0; i < 4; i++) {
                Map<?, ?> item = (Map<?, ?>) list.get(i);
                int w = Integer.parseInt(String.valueOf(item.get("width")).replace(".0", ""));
                int h = Integer.parseInt(String.valueOf(item.get("height")).replace(".0", ""));
                int fps = item.get("fps") == null ? SystemConfigService.DEFAULT_OTG_LEVEL_RESOLUTIONS[i][2]
                        : Integer.parseInt(String.valueOf(item.get("fps")).replace(".0", ""));
                if (w < 160 || h < 120 || w > 7680 || h > 4320) {
                    return ResponseEntity.badRequest().body(Map.of("error", "等级" + (i + 1) + " 分辨率超出范围（160x120 ~ 7680x4320）"));
                }
                if (fps < 1 || fps > 480) {
                    return ResponseEntity.badRequest().body(Map.of("error", "等级" + (i + 1) + " 最高帧率超出范围（1 ~ 480）"));
                }
                long pixels = (long) w * h;
                if (pixels < prevPixels) {
                    return ResponseEntity.badRequest().body(Map.of("error", "等级" + (i + 1) + " 的分辨率不能低于等级" + i));
                }
                prevPixels = pixels;
                if (i > 0) json.append(',');
                json.append("{\"w\":").append(w).append(",\"h\":").append(h).append(",\"fps\":").append(fps).append('}');
            }
            systemConfigService.set(SystemConfigService.OTG_LEVEL_RESOLUTIONS, json.append(']').toString(),
                    "OTG 各会员等级分辨率上限 + 最高帧率（等级1-4，PC-OTG 按此限制可选档位与帧率）");
            return ResponseEntity.ok(Map.of("message", "已保存（PC-OTG 重新登录后生效）",
                    "list", systemConfigService.getOtgLevelResolutions()));
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("error", "保存失败: " + e.getMessage()));
        }
    }

    /**
     * ⭐ §57.9 获取 OTG 试用配置（OTG 专版每日免费次数 + 各阶段时长，独立于主版试用配置）
     * GET /api/admin/otg-trial/config
     * 返回结构与 /trial/config 相同
     */
    @GetMapping("/otg-trial/config")
    public ResponseEntity<?> getOtgTrialConfig() {
        try {
            Map<String, Object> info = otgTrialService.getTrialConfigInfo();
            info.put("success", true);
            return ResponseEntity.ok(info);
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }

    /**
     * ⭐ §57.9 设置 OTG 试用配置
     * POST /api/admin/otg-trial/config
     * Body: { "stage1Minutes": 30, "otherStageMinutes": 5, "stageCount": 6 }
     *   或: { "config": "30,5,6" }
     *
     * ⚠️ 修改后会重置所有未豁免账号（OTG未开通且不在日试用期内）的当天 OTG 试用进度
     */
    @PostMapping("/otg-trial/config")
    public ResponseEntity<?> setOtgTrialConfig(@RequestBody Map<String, Object> request) {
        try {
            String config;
            Object configObj = request.get("config");
            if (configObj != null && !configObj.toString().trim().isEmpty()) {
                config = configObj.toString().trim();
            } else {
                Object s1 = request.get("stage1Minutes");
                Object other = request.get("otherStageMinutes");
                if (other == null) other = request.get("stage2to6Minutes");
                Object count = request.get("stageCount");
                if (s1 == null || other == null) {
                    return ResponseEntity.badRequest().body(Map.of("error", "缺少参数 stage1Minutes / otherStageMinutes"));
                }
                int countVal = count != null ? ((Number) count).intValue() : 6;
                config = ((Number) s1).intValue() + "," + ((Number) other).intValue() + "," + countVal;
            }

            Map<String, Object> result = otgTrialService.updateTrialConfig(config);
            if (Boolean.TRUE.equals(result.get("success"))) {
                return ResponseEntity.ok(result);
            } else {
                return ResponseEntity.badRequest().body(result);
            }
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }

    /**
     * 获取日试用配置（日试用码激活后的有效时长，单位：小时）
     * GET /api/admin/daily-trial/config
     * 返回: { "success": true, "hours": 24 }
     */
    @GetMapping("/daily-trial/config")
    public ResponseEntity<?> getDailyTrialConfig() {
        try {
            int hours = systemConfigService.getInt(SystemConfigService.DAILY_TRIAL_HOURS, 24);
            Map<String, Object> info = new HashMap<>();
            info.put("success", true);
            info.put("hours", hours);
            return ResponseEntity.ok(info);
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }

    /**
     * 设置日试用配置（日试用码激活后的有效时长，单位：小时）
     * POST /api/admin/daily-trial/config
     * Body: { "hours": 24 }
     *
     * 注：仅对修改之后「新激活」的日试用码生效；已激活用户的到期时间不变。
     */
    @PostMapping("/daily-trial/config")
    public ResponseEntity<?> setDailyTrialConfig(@RequestBody Map<String, Object> request) {
        try {
            Object hoursObj = request.get("hours");
            if (hoursObj == null) {
                return ResponseEntity.badRequest().body(Map.of("error", "缺少参数 hours"));
            }
            int hours = ((Number) hoursObj).intValue();
            if (hours < 1 || hours > 8760) {
                return ResponseEntity.badRequest().body(Map.of("error", "日试用时长必须在 1-8760 小时之间"));
            }
            systemConfigService.setInt(SystemConfigService.DAILY_TRIAL_HOURS, hours,
                    "日试用码激活后的有效时长（小时），默认24（=1天）");
            Map<String, Object> info = new HashMap<>();
            info.put("success", true);
            info.put("hours", hours);
            info.put("message", "日试用时长已设置为 " + hours + " 小时（仅对之后新激活的日试用码生效）");
            return ResponseEntity.ok(info);
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }

    // ==================== 曝光FPS配置 ====================
    
    /**
     * 获取各激活等级对应的曝光FPS配置
     * GET /api/admin/level-exposure-fps/config
     * 
     * 返回: { success: true, data: [30, 60, 120, 180, 240] }
     * 数组下标对应: 0=试用, 1=高清, 2=超清, 3=超高清, 4=超高帧
     */
    @GetMapping("/level-exposure-fps/config")
    public ResponseEntity<?> getLevelExposureFpsConfig() {
        try {
            int[] fpsArray = systemConfigService.getLevelExposureFpsArray();
            List<Integer> fpsList = new java.util.ArrayList<>();
            for (int fps : fpsArray) {
                fpsList.add(fps);
            }
            return ResponseEntity.ok(Map.of(
                "success", true,
                "data", fpsList
            ));
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }
    
    /**
     * 设置各激活等级对应的曝光FPS配置
     * POST /api/admin/level-exposure-fps/config
     * Body: { "fpsArray": [30, 60, 120, 180, 240] }
     * 
     * 数组下标对应: 0=试用, 1=高清, 2=超清, 3=超高清, 4=超高帧
     * 每个值范围: 1-600
     */
    @PostMapping("/level-exposure-fps/config")
    @SuppressWarnings("unchecked")
    public ResponseEntity<?> setLevelExposureFpsConfig(@RequestBody Map<String, Object> request) {
        try {
            Object fpsObj = request.get("fpsArray");
            if (fpsObj == null) {
                return ResponseEntity.badRequest().body(Map.of("error", "fpsArray不能为空"));
            }
            
            List<Number> fpsList;
            if (fpsObj instanceof List) {
                fpsList = (List<Number>) fpsObj;
            } else {
                return ResponseEntity.badRequest().body(Map.of("error", "fpsArray必须为数组"));
            }
            
            if (fpsList.size() != 5 && fpsList.size() != 6) {
                return ResponseEntity.badRequest().body(Map.of("error", "fpsArray必须为6个元素，对应 level 0(试用)~5(" + com.example.aidevicecontrol.util.LevelNames.level5() + ")"));
            }
            
            int[] fpsArray = new int[fpsList.size()];
            for (int i = 0; i < fpsArray.length; i++) {
                int val = fpsList.get(i).intValue();
                // ⭐ 需求#10（2026-07-31）：上限 600→1000
                if (val < 1 || val > 1000) {
                    return ResponseEntity.badRequest().body(Map.of("error", "曝光FPS值必须在1-1000范围内，第" + i + "个值(" + val + ")无效"));
                }
                fpsArray[i] = val;
            }
            
            systemConfigService.setLevelExposureFpsArray(fpsArray);
            
            List<Integer> resultList = new java.util.ArrayList<>();
            for (int fps : systemConfigService.getLevelExposureFpsArray()) {
                resultList.add(fps);
            }
            return ResponseEntity.ok(Map.of(
                "success", true,
                "message", "曝光FPS配置已保存",
                "data", resultList
            ));
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }
    
    // ==================== PC端激活码管理（总代理后台） ====================
    
    /**
     * 获取PC端激活码配置
     */
    @GetMapping("/pc-codes/config")
    public ResponseEntity<?> getPcCodeConfig() {
        return ResponseEntity.ok(pcActivationService.getConfig());
    }
    
    /**
     * 获取PC端激活码统计
     */
    @GetMapping("/pc-codes/stats")
    public ResponseEntity<?> getPcCodeStats() {
        return ResponseEntity.ok(pcActivationService.getGlobalCodeStats());
    }
    
    /**
     * 生成PC端激活码（管理员用）
     * 
     * @param level 等级: 1=豪华版, 2=至尊版
     * @param count 数量
     * @param durationMonths 自定义时长（月），不传则使用默认值
     */
    @PostMapping("/pc-codes/generate")
    public ResponseEntity<?> generatePcCodes(
            @RequestBody Map<String, Object> request,
            @RequestHeader("Authorization") String authHeader) {
        try {
            Integer level = (Integer) request.get("level");
            Integer count = (Integer) request.get("count");
            Integer durationMonths = (Integer) request.get("durationMonths");
            
            if (level == null || level < 1 || level > 2) {
                return ResponseEntity.badRequest().body(Map.of("error", "等级必须是1(豪华版)或2(至尊版)"));
            }
            if (count == null || count < 1 || count > 100) {
                return ResponseEntity.badRequest().body(Map.of("error", "数量必须在1-100之间"));
            }
            
            String adminUsername = getAdminUsernameFromToken(authHeader);
            Long adminId = getAdminIdFromToken(authHeader);
            
            var codes = pcActivationService.generateCodesAdmin(level, count, durationMonths, adminId, adminUsername);
            
            return ResponseEntity.ok(Map.of(
                "success", true,
                "count", codes.size(),
                "codes", codes.stream().map(c -> Map.of(
                    "id", c.getId(),
                    "code", c.getCode(),
                    "level", c.getLevel(),
                    "levelName", c.getLevelName(),
                    "durationMonths", c.getDurationMonths(),
                    "expireAt", c.getExpireAt()
                )).toList(),
                "message", "生成成功"
            ));
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }
    
    /**
     * 查询PC端激活码列表
     */
    @GetMapping("/pc-codes")
    public ResponseEntity<?> getPcCodes(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @RequestParam(required = false) Integer level,
            @RequestParam(required = false) Integer status,
            @RequestParam(required = false) String keyword) {
        try {
            Pageable pageable = PageRequest.of(page, size);
            Page<?> codes;
            
            if (keyword != null && !keyword.isEmpty()) {
                codes = pcActivationService.searchCodes(keyword, pageable);
            } else {
                codes = pcActivationService.getAllCodes(level, status, pageable);
            }
            
            return ResponseEntity.ok(Map.of(
                "content", codes.getContent(),
                "totalElements", codes.getTotalElements(),
                "totalPages", codes.getTotalPages(),
                "size", codes.getSize(),
                "number", codes.getNumber()
            ));
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }
    
    /**
     * 查询PC端激活日志
     */
    @GetMapping("/pc-codes/logs")
    public ResponseEntity<?> getPcCodeLogs(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        try {
            Pageable pageable = PageRequest.of(page, size);
            var logs = pcActivationService.getAllLogs(pageable);
            
            return ResponseEntity.ok(Map.of(
                "content", logs.getContent(),
                "totalElements", logs.getTotalElements(),
                "totalPages", logs.getTotalPages(),
                "size", logs.getSize(),
                "number", logs.getNumber()
            ));
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }
    
    /**
     * 管理员修改PC端设备等级（新逻辑：按设备管理）
     * 
     * @param pcDeviceId PC设备号
     * @param level 新等级: 1=豪华版, 2=至尊版
     * @param durationMonths 时长（月）
     * @param remark 备注
     */
    @PostMapping("/pc-codes/change-device-level")
    public ResponseEntity<?> changePcDeviceLevel(
            @RequestBody Map<String, Object> request,
            @RequestHeader("Authorization") String authHeader) {
        try {
            String pcDeviceId = (String) request.get("pcDeviceId");
            Integer level = (Integer) request.get("level");
            Integer durationMonths = (Integer) request.get("durationMonths");
            String remark = (String) request.get("remark");
            
            if (pcDeviceId == null || pcDeviceId.isEmpty()) {
                return ResponseEntity.badRequest().body(Map.of("error", "PC设备号不能为空"));
            }
            if (level == null || level < 1 || level > 2) {
                return ResponseEntity.badRequest().body(Map.of("error", "等级必须是1(豪华版)或2(至尊版)"));
            }
            
            String operator = getAdminUsernameFromToken(authHeader);
            
            var result = pcActivationService.adminChangeDeviceLevel(pcDeviceId, level, durationMonths, operator, remark);
            return ResponseEntity.ok(result);
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }
    
    /**
     * 管理员修改PC端设备到期时间（新逻辑：按设备管理）
     */
    @PostMapping("/pc-codes/change-device-expire")
    public ResponseEntity<?> changePcDeviceExpire(
            @RequestBody Map<String, Object> request,
            @RequestHeader("Authorization") String authHeader) {
        try {
            String pcDeviceId = (String) request.get("pcDeviceId");
            String expireAtStr = (String) request.get("expireAt");
            String remark = (String) request.get("remark");
            
            if (pcDeviceId == null || pcDeviceId.isEmpty()) {
                return ResponseEntity.badRequest().body(Map.of("error", "PC设备号不能为空"));
            }
            if (expireAtStr == null || expireAtStr.isEmpty()) {
                return ResponseEntity.badRequest().body(Map.of("error", "到期时间不能为空"));
            }
            
            LocalDateTime expireAt = LocalDateTime.parse(expireAtStr);
            String operator = getAdminUsernameFromToken(authHeader);
            
            var result = pcActivationService.adminChangeDeviceExpire(pcDeviceId, expireAt, operator, remark);
            return ResponseEntity.ok(result);
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }
    
    /**
     * 查询PC端设备激活列表
     * 支持按设备号(keyword)、PC账号(username)、等级(level)搜索
     */
    @GetMapping("/pc-devices")
    public ResponseEntity<?> getPcDevices(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @RequestParam(required = false) String keyword,
            @RequestParam(required = false) String username,
            @RequestParam(required = false) Integer level) {
        try {
            org.springframework.data.domain.Pageable pageable = org.springframework.data.domain.PageRequest.of(page, size);
            org.springframework.data.domain.Page<com.example.aidevicecontrol.entity.PcDeviceActivation> devicePage;

            boolean hasUsername = username != null && !username.trim().isEmpty();
            boolean hasKeyword = keyword != null && !keyword.trim().isEmpty();

            if (hasUsername) {
                // 按PC账号用户名模糊搜索：先找匹配的用户，取其 lastPcDeviceId，再查设备
                List<User> matchedUsers = userRepository.findPcUsersByUsernameContaining(username.trim());
                List<String> deviceIds = matchedUsers.stream()
                        .map(User::getLastPcDeviceId)
                        .filter(id -> id != null && !id.isEmpty())
                        .distinct()
                        .toList();
                if (deviceIds.isEmpty()) {
                    // 没有匹配的设备，直接返回空结果
                    Map<String, Object> emptyResult = new HashMap<>();
                    emptyResult.put("content", List.of());
                    emptyResult.put("totalElements", 0L);
                    emptyResult.put("totalPages", 0);
                    emptyResult.put("number", 0);
                    return ResponseEntity.ok(emptyResult);
                }
                if (level != null) {
                    devicePage = pcDeviceActivationRepository.findByPcDeviceIdInAndLevelOrderByCreatedAtDesc(deviceIds, level, pageable);
                } else {
                    devicePage = pcDeviceActivationRepository.findByPcDeviceIdInOrderByCreatedAtDesc(deviceIds, pageable);
                }
            } else if (hasKeyword) {
                devicePage = pcDeviceActivationRepository.searchByDeviceId(keyword.trim(), pageable);
            } else if (level != null) {
                devicePage = pcDeviceActivationRepository.findByActivationLevelOrderByCreatedAtDesc(level, pageable);
            } else {
                devicePage = pcDeviceActivationRepository.findAllByOrderByCreatedAtDesc(pageable);
            }

            // 批量查询每个设备关联的PC账号用户名，避免N+1
            List<String> pageDeviceIds = devicePage.getContent().stream()
                    .map(com.example.aidevicecontrol.entity.PcDeviceActivation::getPcDeviceId)
                    .toList();
            Map<String, List<String>> deviceUsernameMap = new HashMap<>();
            if (!pageDeviceIds.isEmpty()) {
                List<User> assocUsers = userRepository.findByLastPcDeviceIdIn(pageDeviceIds);
                for (User u : assocUsers) {
                    deviceUsernameMap.computeIfAbsent(u.getLastPcDeviceId(), k -> new java.util.ArrayList<>())
                            .add(u.getUsername());
                }
            }

            Map<String, Object> result = new HashMap<>();
            result.put("content", devicePage.getContent().stream().map(d -> {
                Map<String, Object> m = new HashMap<>();
                m.put("id", d.getId());
                m.put("pcDeviceId", d.getPcDeviceId());
                m.put("activationLevel", d.getActivationLevel());
                m.put("activationLevelName", d.getActivationLevelName());
                m.put("activationTime", d.getActivationTime());
                m.put("activationExpireAt", d.getActivationExpireAt());
                m.put("supremeValid", d.isSupremeValid());
                m.put("createdAt", d.getCreatedAt());
                m.put("pcUsernames", deviceUsernameMap.getOrDefault(d.getPcDeviceId(), List.of()));
                return m;
            }).toList());
            result.put("totalElements", devicePage.getTotalElements());
            result.put("totalPages", devicePage.getTotalPages());
            result.put("number", devicePage.getNumber());

            return ResponseEntity.ok(result);
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }
    
    /**
     * 查询PC端账号激活列表（账号级管理）
     * 支持按账号/昵称(keyword)、等级(level: 1豪华/2至尊)搜索
     */
    @GetMapping("/pc-users")
    public ResponseEntity<?> getPcUsers(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @RequestParam(required = false) String keyword,
            @RequestParam(required = false) Integer level) {
        try {
            org.springframework.data.domain.Pageable pageable = org.springframework.data.domain.PageRequest.of(page, size);
            String kw = (keyword == null || keyword.trim().isEmpty()) ? null : keyword.trim();
            org.springframework.data.domain.Page<User> userPage = userRepository.searchPcUsers(kw, level, pageable);

            Map<String, Object> result = new HashMap<>();
            result.put("content", userPage.getContent().stream().map(u -> {
                Map<String, Object> m = new HashMap<>();
                Integer lvl = u.getPcActivationLevel() == null ? 1 : u.getPcActivationLevel();
                boolean supremeValid = lvl == 2 && u.isPcActivationValid();
                m.put("id", u.getId());
                m.put("username", u.getUsername());
                m.put("nickname", u.getNickname());
                m.put("pcActivated", u.getPcActivated());
                m.put("pcActivationLevel", lvl);
                m.put("pcActivationLevelName", lvl == 2 ? "至尊版" : "豪华版");
                m.put("pcActivationTime", u.getPcActivationTime());
                m.put("pcActivationExpireAt", u.getPcActivationExpireAt());
                m.put("supremeValid", supremeValid);
                m.put("lastPcDeviceId", u.getLastPcDeviceId());
                m.put("createdAt", u.getCreatedAt());
                return m;
            }).toList());
            result.put("totalElements", userPage.getTotalElements());
            result.put("totalPages", userPage.getTotalPages());
            result.put("number", userPage.getNumber());

            return ResponseEntity.ok(result);
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }

    /**
     * 根据PC设备号查找关联的用户账号列表
     */
    @GetMapping("/pc-devices/users")
    public ResponseEntity<?> getUsersByPcDeviceId(@RequestParam String pcDeviceId) {
        try {
            if (pcDeviceId == null || pcDeviceId.trim().isEmpty()) {
                return ResponseEntity.badRequest().body(Map.of("error", "设备号不能为空"));
            }
            List<User> users = userRepository.findByLastPcDeviceId(pcDeviceId.trim());
            List<Map<String, Object>> result = users.stream().map(u -> {
                Map<String, Object> m = new HashMap<>();
                m.put("id", u.getId());
                m.put("username", u.getUsername());
                m.put("nickname", u.getNickname());
                m.put("userType", u.getUserType());
                m.put("lastPcDeviceId", u.getLastPcDeviceId());
                m.put("createdAt", u.getCreatedAt());
                return m;
            }).toList();
            return ResponseEntity.ok(result);
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }
    
    /**
     * 管理员直接修改PC端账号等级（按账号管理）
     */
    @PostMapping("/pc-codes/change-level")
    public ResponseEntity<?> changePcUserLevel(
            @RequestBody Map<String, Object> request,
            @RequestHeader("Authorization") String authHeader) {
        try {
            Long userId = ((Number) request.get("userId")).longValue();
            Integer level = (Integer) request.get("level");
            Integer durationMonths = (Integer) request.get("durationMonths");
            String remark = (String) request.get("remark");
            
            if (userId == null) {
                return ResponseEntity.badRequest().body(Map.of("error", "用户ID不能为空"));
            }
            if (level == null || level < 1 || level > 2) {
                return ResponseEntity.badRequest().body(Map.of("error", "等级必须是1(豪华版)或2(至尊版)"));
            }
            
            String operator = getAdminUsernameFromToken(authHeader);
            
            var result = pcActivationService.adminChangeLevel(userId, level, durationMonths, operator, remark);
            return ResponseEntity.ok(result);
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }
    
    /**
     * 管理员直接修改PC端账号到期时间（按账号管理）
     */
    @PostMapping("/pc-codes/change-expire")
    public ResponseEntity<?> changePcUserExpire(
            @RequestBody Map<String, Object> request,
            @RequestHeader("Authorization") String authHeader) {
        try {
            Long userId = ((Number) request.get("userId")).longValue();
            String expireAtStr = (String) request.get("expireAt");
            String remark = (String) request.get("remark");
            
            if (userId == null) {
                return ResponseEntity.badRequest().body(Map.of("error", "用户ID不能为空"));
            }
            if (expireAtStr == null || expireAtStr.isEmpty()) {
                return ResponseEntity.badRequest().body(Map.of("error", "到期时间不能为空"));
            }
            
            LocalDateTime expireAt = LocalDateTime.parse(expireAtStr);
            String operator = getAdminUsernameFromToken(authHeader);
            
            var result = pcActivationService.adminChangeExpire(userId, expireAt, operator, remark);
            return ResponseEntity.ok(result);
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }
    
    // ==================== 代理下级用户与操作日志 ====================
    
    /**
     * 获取所有代理列表（简要信息，供下拉选择用）
     */
    @GetMapping("/agents/simple-list")
    public ResponseEntity<?> getAgentSimpleList() {
        try {
            List<Agent> agents = agentRepository.findAllByOrderByCreatedAtDesc();
            List<Map<String, Object>> list = agents.stream().map(a -> {
                Map<String, Object> m = new HashMap<>();
                m.put("id", a.getId());
                m.put("username", a.getUsername());
                m.put("nickname", a.getNickname());
                return m;
            }).toList();
            return ResponseEntity.ok(list);
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }
    
    /**
     * 获取代理的下级用户（通过激活码激活的iOS/Android用户）
     */
    @GetMapping("/agents/sub-users")
    public ResponseEntity<?> getAgentSubUsers(
            @RequestParam(required = false) Long agentId,
            @RequestParam(required = false) String keyword,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        try {
            Pageable pageable = PageRequest.of(page, size);
            Page<User> users;
            
            if (agentId != null && keyword != null && !keyword.trim().isEmpty()) {
                users = userRepository.findByActivationCodeAgentIdAndKeywordOrderByCreatedAtDesc(agentId, keyword.trim(), pageable);
            } else if (agentId != null) {
                users = userRepository.findByActivationCodeAgentIdOrderByCreatedAtDesc(agentId, pageable);
            } else if (keyword != null && !keyword.trim().isEmpty()) {
                // 全部代理，按关键词搜索
                users = userRepository.findAllSubUsersWithKeyword(keyword.trim(), pageable);
            } else {
                // 全部代理的下级用户
                users = userRepository.findAllSubUsers(pageable);
            }
            
            // 查找代理名称映射
            Map<Long, String> agentNameMap = new HashMap<>();
            for (Agent a : agentRepository.findAll()) {
                agentNameMap.put(a.getId(), a.getNickname() != null ? a.getNickname() : a.getUsername());
            }
            
            // 转换为带代理信息的结果
            var content = users.getContent().stream().map(user -> {
                Map<String, Object> m = convertUserToMap(user);
                // 添加代理信息
                if (user.getActivationCodeId() != null) {
                    activationCodeRepository.findById(user.getActivationCodeId()).ifPresent(code -> {
                        m.put("agentId", code.getAgentId());
                        m.put("agentName", agentNameMap.getOrDefault(code.getAgentId(), "未知"));
                        m.put("activationCode", code.getCode());
                        m.put("codeLevel", code.getLevel());
                        m.put("codeType", code.getCodeType());
                    });
                }
                return m;
            }).toList();
            
            return ResponseEntity.ok(Map.of(
                "content", content,
                "totalElements", users.getTotalElements(),
                "totalPages", users.getTotalPages(),
                "size", users.getSize(),
                "number", users.getNumber()
            ));
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }
    
    /**
     * 获取代理iOS激活日志（带代理筛选）
     */
    @GetMapping("/agents/activation-logs")
    public ResponseEntity<?> getAgentActivationLogs(
            @RequestParam(required = false) Long agentId,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        try {
            Pageable pageable = PageRequest.of(page, size);
            Page<ActivationLog> logs;
            if (agentId != null) {
                logs = activationLogRepository.findByAgentIdOrderByCreatedAtDesc(agentId, pageable);
            } else {
                logs = activationLogRepository.findAllByOrderByCreatedAtDesc(pageable);
            }
            
            // 代理名称映射
            Map<Long, String> agentNameMap = new HashMap<>();
            for (Agent a : agentRepository.findAll()) {
                agentNameMap.put(a.getId(), a.getNickname() != null ? a.getNickname() : a.getUsername());
            }
            
            var content = logs.getContent().stream().map(log -> {
                Map<String, Object> m = new HashMap<>();
                m.put("id", log.getId());
                m.put("userId", log.getUserId());
                m.put("username", log.getUsername());
                m.put("activationCode", log.getActivationCode());
                m.put("level", log.getLevel());
                m.put("levelName", log.getLevelName());
                m.put("agentId", log.getAgentId());
                m.put("agentName", log.getAgentId() != null ? agentNameMap.getOrDefault(log.getAgentId(), "未知") : "-");
                m.put("ipAddress", log.getIpAddress());
                m.put("deviceInfo", log.getDeviceInfo());
                m.put("success", log.getSuccess());
                m.put("failReason", log.getFailReason());
                m.put("subOperator", log.getSubOperator());
                m.put("createdAt", log.getCreatedAt());
                return m;
            }).toList();
            
            return ResponseEntity.ok(Map.of(
                "content", content,
                "totalElements", logs.getTotalElements(),
                "totalPages", logs.getTotalPages(),
                "size", logs.getSize(),
                "number", logs.getNumber()
            ));
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }
    
    /**
     * 获取代理等级变更日志（带代理筛选）
     */
    @GetMapping("/agents/member-change-logs")
    public ResponseEntity<?> getAgentMemberChangeLogs(
            @RequestParam(required = false) Long agentId,
            @RequestParam(required = false) String keyword,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        try {
            Pageable pageable = PageRequest.of(page, size);
            Page<MemberChangeLog> logs = memberService.getMemberChangeLogs(agentId, keyword, pageable);
            
            // 代理名称映射
            Map<Long, String> agentNameMap = new HashMap<>();
            for (Agent a : agentRepository.findAll()) {
                agentNameMap.put(a.getId(), a.getNickname() != null ? a.getNickname() : a.getUsername());
            }
            
            var content = logs.getContent().stream().map(log -> {
                Map<String, Object> m = new HashMap<>();
                m.put("id", log.getId());
                m.put("userId", log.getUserId());
                m.put("username", log.getUsername());
                m.put("changeType", log.getChangeType());
                m.put("changeTypeName", log.getChangeTypeName());
                m.put("oldLevel", log.getOldLevel());
                m.put("newLevel", log.getNewLevel());
                m.put("oldLevelName", log.getOldLevelName());
                m.put("newLevelName", log.getNewLevelName());
                m.put("oldExpireAt", log.getOldExpireAt());
                m.put("newExpireAt", log.getNewExpireAt());
                m.put("activationCode", log.getActivationCode());
                m.put("agentId", log.getAgentId());
                m.put("agentName", log.getAgentId() != null ? agentNameMap.getOrDefault(log.getAgentId(), "未知") : "-");
                m.put("adminId", log.getAdminId());
                m.put("operatorName", log.getOperatorName());
                m.put("operatorType", log.getOperatorType());
                m.put("remark", log.getRemark());
                m.put("ipAddress", log.getIpAddress());
                m.put("subOperator", log.getSubOperator());
                m.put("createdAt", log.getCreatedAt());
                return m;
            }).toList();
            
            return ResponseEntity.ok(Map.of(
                "content", content,
                "totalElements", logs.getTotalElements(),
                "totalPages", logs.getTotalPages(),
                "size", logs.getSize(),
                "number", logs.getNumber()
            ));
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }
    
    /**
     * 获取代理PC操作日志（带代理筛选）
     */
    @GetMapping("/agents/pc-logs")
    public ResponseEntity<?> getAgentPcLogs(
            @RequestParam(required = false) Long agentId,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        try {
            Pageable pageable = PageRequest.of(page, size);
            Page<PcActivationLog> logs;
            if (agentId != null) {
                logs = pcActivationLogRepository.findByAgentIdOrderByCreatedAtDesc(agentId, pageable);
            } else {
                logs = pcActivationLogRepository.findAllByOrderByCreatedAtDesc(pageable);
            }
            
            // 代理名称映射
            Map<Long, String> agentNameMap = new HashMap<>();
            for (Agent a : agentRepository.findAll()) {
                agentNameMap.put(a.getId(), a.getNickname() != null ? a.getNickname() : a.getUsername());
            }
            
            var content = logs.getContent().stream().map(log -> {
                Map<String, Object> m = new HashMap<>();
                m.put("id", log.getId());
                m.put("userId", log.getUserId());
                m.put("username", log.getUsername());
                m.put("code", log.getCode());
                m.put("agentId", log.getAgentId());
                m.put("agentName", log.getAgentId() != null ? agentNameMap.getOrDefault(log.getAgentId(), "未知") : "-");
                m.put("agentUsername", log.getAgentUsername());
                m.put("operationType", log.getOperationType());
                m.put("operationTypeName", log.getOperationTypeName());
                m.put("oldLevel", log.getOldLevel());
                m.put("newLevel", log.getNewLevel());
                m.put("oldLevelName", log.getLevelName(log.getOldLevel()));
                m.put("newLevelName", log.getLevelName(log.getNewLevel()));
                m.put("oldExpireAt", log.getOldExpireAt());
                m.put("newExpireAt", log.getNewExpireAt());
                m.put("durationMonths", log.getDurationMonths());
                m.put("operator", log.getOperator());
                m.put("remark", log.getRemark());
                m.put("subOperator", log.getSubOperator());
                m.put("createdAt", log.getCreatedAt());
                return m;
            }).toList();
            
            return ResponseEntity.ok(Map.of(
                "content", content,
                "totalElements", logs.getTotalElements(),
                "totalPages", logs.getTotalPages(),
                "size", logs.getSize(),
                "number", logs.getNumber()
            ));
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }
    
    /**
     * 获取代理移机日志（带代理筛选）
     */
    @GetMapping("/agents/transfer-logs")
    public ResponseEntity<?> getAgentTransferLogs(
            @RequestParam(required = false) Long agentId,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        try {
            Pageable pageable = PageRequest.of(page, size);
            Page<TransferLog> logs = transferService.getTransferLogs(agentId, pageable);
            return ResponseEntity.ok(logs);
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }
    
    /**
     * 获取代理配额分配日志（带代理筛选）
     */
    @GetMapping("/agents/quota-logs")
    public ResponseEntity<?> getAgentQuotaLogs(
            @RequestParam(required = false) Long agentId,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        try {
            Pageable pageable = PageRequest.of(page, size);
            Page<QuotaLog> logs = agentService.getQuotaLogs(agentId, pageable);
            return ResponseEntity.ok(logs);
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }
    
    /**
     * 获取代理生成的激活码（带代理筛选）
     */
    /**
     * 「操作运营-激活码记录」查询（2026-07-14 改为动态条件组合）。
     * - level：单选（兼容旧参数）；levels：多选，逗号分隔如 "1,2,3"（新，优先于 level）
     * - codeType：码类型筛选（1=普通激活码, 2=升级码, 3=日试用码）
     * - usedAtStart/usedAtEnd：使用时间（=激活时间，升级码除外）范围，精确到分，格式 "yyyy-MM-dd HH:mm"
     * - 响应里每条码额外带 usedByRegisteredAt（使用者账号注册时间，按 usedByUserId 批量回填，非持久化字段）
     */
    @GetMapping("/agents/activation-codes")
    public ResponseEntity<?> getAgentActivationCodes(
            @RequestParam(required = false) Long agentId,
            @RequestParam(required = false) Integer status,
            @RequestParam(required = false) Integer level,
            @RequestParam(required = false) String levels,
            @RequestParam(required = false) Integer codeType,
            @RequestParam(required = false) String usedAtStart,
            @RequestParam(required = false) String usedAtEnd,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        try {
            Pageable pageable = PageRequest.of(page, size, Sort.by("createdAt").descending());

            List<Integer> levelList = new ArrayList<>();
            if (levels != null && !levels.isEmpty()) {
                for (String s : levels.split(",")) {
                    String t = s.trim();
                    if (!t.isEmpty()) {
                        try { levelList.add(Integer.parseInt(t)); } catch (NumberFormatException ignored) {}
                    }
                }
            } else if (level != null) {
                levelList.add(level);
            }

            java.time.format.DateTimeFormatter minuteFmt = java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");
            LocalDateTime start = null, end = null;
            if (usedAtStart != null && !usedAtStart.isEmpty()) {
                start = LocalDateTime.parse(usedAtStart.replace('T', ' '), minuteFmt);
            }
            if (usedAtEnd != null && !usedAtEnd.isEmpty()) {
                // 精确到分：把终点补到该分钟的第 59 秒，让「精确到分」的搜索能覆盖整分钟
                end = LocalDateTime.parse(usedAtEnd.replace('T', ' '), minuteFmt).withSecond(59);
            }

            // 等级按归属算：高清码的主人升到超清，这张码算超清（升级码按自己的等级）
            Map<Long, Integer> belong = com.example.aidevicecontrol.service.CodeLevelService.belong(codeLevelService.moved(agentId));
            Specification<ActivationCode> spec = com.example.aidevicecontrol.repository.ActivationCodeSpecifications
                    .buildFilter(agentId, status, levelList, codeType, start, end, belong);
            Page<ActivationCode> codes = activationCodeRepository.findAll(spec, pageable);
            for (ActivationCode c : codes.getContent()) c.setBelongLevel(belong.get(c.getId()));

            // ⭐ 批量回填「使用者账号注册时间」：收集本页 usedByUserId，一次性查 User.createdAt
            List<Long> usedByUserIds = new ArrayList<>();
            for (ActivationCode c : codes.getContent()) {
                if (c.getUsedByUserId() != null) usedByUserIds.add(c.getUsedByUserId());
            }
            if (!usedByUserIds.isEmpty()) {
                Map<Long, LocalDateTime> registeredAtMap = new HashMap<>();
                for (User u : userRepository.findAllById(usedByUserIds)) {
                    registeredAtMap.put(u.getId(), u.getCreatedAt());
                }
                for (ActivationCode c : codes.getContent()) {
                    if (c.getUsedByUserId() != null) {
                        c.setUsedByRegisteredAt(registeredAtMap.get(c.getUsedByUserId()));
                    }
                }
            }

            return ResponseEntity.ok(codes);
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }
    
    /**
     * 获取代理操作汇总统计
     */
    @GetMapping("/agents/{id}/operation-stats")
    public ResponseEntity<?> getAgentOperationStats(@PathVariable Long id) {
        try {
            Agent agent = agentRepository.findById(id)
                    .orElseThrow(() -> new RuntimeException("代理不存在"));
            
            Map<String, Object> stats = new HashMap<>();
            stats.put("agentId", agent.getId());
            stats.put("agentName", agent.getNickname() != null ? agent.getNickname() : agent.getUsername());
            
            // iOS激活码统计
            long iosUnused = activationCodeRepository.countByAgentIdAndStatus(id, 0);
            long iosUsed = activationCodeRepository.countByAgentIdAndStatus(id, 1);
            long iosExpired = activationCodeRepository.countByAgentIdAndStatus(id, 2);
            stats.put("iosCodesUnused", iosUnused);
            stats.put("iosCodesUsed", iosUsed);
            stats.put("iosCodesExpired", iosExpired);
            stats.put("iosCodesTotal", iosUnused + iosUsed + iosExpired);
            
            // PC激活码统计
            long pcUnused = pcActivationCodeRepository.countByAgentIdAndStatus(id, 0);
            long pcUsed = pcActivationCodeRepository.countByAgentIdAndStatus(id, 1);
            long pcTotal = pcActivationCodeRepository.countByAgentId(id);
            stats.put("pcCodesUnused", pcUnused);
            stats.put("pcCodesUsed", pcUsed);
            stats.put("pcCodesTotal", pcTotal);
            
            // 激活日志统计
            long activationCount = activationLogRepository.countSuccessByAgentId(id);
            stats.put("successActivations", activationCount);
            
            // PC操作统计
            long pcLogCount = pcActivationLogRepository.countByAgentId(id);
            stats.put("pcOperations", pcLogCount);
            
            // 移机统计
            long transferCount = transferLogRepository.countByAgentId(id);
            stats.put("transfers", transferCount);
            
            // 配额信息
            stats.put("quotaSd", agent.getQuotaSd());
            stats.put("quotaHd", agent.getQuotaHd());
            stats.put("quotaFhd", agent.getQuotaFhd());
            stats.put("quota4k", agent.getQuota4k());
            stats.put("quotaUpgradeHd", agent.getQuotaUpgradeHd());
            stats.put("quotaUpgradeFhd", agent.getQuotaUpgradeFhd());
            stats.put("quotaUpgrade4k", agent.getQuotaUpgrade4k());
            stats.put("quotaDailyTrial", agent.getQuotaDailyTrial());
            stats.put("quotaTransfer", agent.getQuotaTransfer());
            stats.put("quotaPcSupreme", agent.getQuotaPcSupreme());
            com.example.aidevicecontrol.service.AgentService.putLevel5Quota(stats, agent);
            
            return ResponseEntity.ok(stats);
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }
    
    /**
     * 获取代理操作统计（按时间段）—— 2026-07-14 重构：补齐「按挡位(等级)明细」，时间精确到分。
     * @param id 代理ID
     * @param startDate 开始时间：优先按 "yyyy-MM-dd HH:mm" 解析（新，精确到分），兼容旧的 "yyyy-MM-dd"；不传默认最近30天
     * @param endDate   结束时间：同上；不传默认现在
     */
    @GetMapping("/agents/{id}/operation-stats-by-date")
    public ResponseEntity<?> getAgentOperationStatsByDate(
            @PathVariable Long id,
            @RequestParam(required = false) String startDate,
            @RequestParam(required = false) String endDate) {
        try {
            Agent agent = agentRepository.findById(id)
                    .orElseThrow(() -> new RuntimeException("代理不存在"));

            LocalDateTime startTime = parseFlexibleDateTime(startDate, LocalDateTime.now().minusDays(30).withHour(0).withMinute(0).withSecond(0));
            LocalDateTime endTime = parseFlexibleDateTime(endDate, LocalDateTime.now());

            Map<String, Object> stats = new HashMap<>();
            stats.put("agentId", agent.getId());
            stats.put("agentName", agent.getNickname() != null ? agent.getNickname() : agent.getUsername());
            stats.put("startDate", startTime.toString());
            stats.put("endDate", endTime.toString());

            // 时间段内的成功激活数（全部挡位合计）
            long activationsInPeriod = activationLogRepository.countSuccessByAgentIdBetween(id, startTime, endTime);
            stats.put("activationsInPeriod", activationsInPeriod);

            // 累计统计（不受时间段筛选，反映代理历史总量）
            stats.put("totalActivations", activationLogRepository.countSuccessByAgentId(id));
            stats.put("pcOperations", pcActivationLogRepository.countByAgentId(id));
            stats.put("transfers", transferLogRepository.countByAgentId(id));

            // ⭐ iOS 按挡位明细（用户反馈"数据不够明确"的核心补充）：
            //   每个等级一行 = 剩余配额 + 已生成总数 + 已用/未用/已过期 + 选定时间段内新增激活数
            //   开通码按归属等级算（会员从高清升到超清，那张码就算在超清里），升级码单独一列，不混在开通数里
            List<Map<String, Object>> levelBreakdown = new ArrayList<>();
            long iosUnusedTotal = 0, iosUsedTotal = 0, iosExpiredTotal = 0;
            Map<Long, com.example.aidevicecontrol.service.CodeLevelService.Moved> moved = codeLevelService.moved(id);
            int maxLevel = com.example.aidevicecontrol.util.LevelNames.MAX_LEVEL;
            long[][] openCodes = new long[maxLevel + 1][3], upgradeCodes = new long[maxLevel + 1][3];   // [等级][状态 0 未用 / 1 已用 / 2 过期]
            for (Object[] r : activationCodeRepository.countByLevelStatusType(id)) {
                Integer lv = (Integer) r[0], st = (Integer) r[1];
                if (lv == null || lv < 1 || lv > maxLevel || st == null || st < 0 || st > 2) continue;
                (isUpgradeCode((Integer) r[2]) ? upgradeCodes : openCodes)[lv][st] += (Long) r[3];
            }
            for (var m : moved.values()) {
                if (m.level() < 1 || m.level() > maxLevel || m.belong() < 1 || m.belong() > maxLevel) continue;
                openCodes[m.level()][1]--;
                openCodes[m.belong()][1]++;
            }
            long[] openedInPeriod = new long[maxLevel + 1], upgradedInPeriod = new long[maxLevel + 1];
            for (Object[] r : activationLogRepository.findSuccessLevels(id, startTime, endTime)) {
                Integer lv = (Integer) r[0];
                boolean up = isUpgradeCode((Integer) r[2]);
                if (!up && r[1] != null && moved.containsKey((Long) r[1])) lv = moved.get((Long) r[1]).belong();
                if (lv == null || lv < 1 || lv > maxLevel) continue;
                (up ? upgradedInPeriod : openedInPeriod)[lv]++;
            }
            for (int level = 1; level <= maxLevel; level++) {
                long unused = openCodes[level][0], used = openCodes[level][1], expired = openCodes[level][2];
                long inPeriod = openedInPeriod[level];
                long[] up = upgradeCodes[level];
                iosUnusedTotal += unused + up[0]; iosUsedTotal += used + up[1]; iosExpiredTotal += expired + up[2];

                Map<String, Object> row = new LinkedHashMap<>();
                row.put("level", level);
                row.put("levelName", com.example.aidevicecontrol.util.LevelNames.name(level));
                row.put("quota", agent.getQuotaByLevel(level));
                row.put("codesTotal", unused + used + expired);
                row.put("codesUsed", used);
                row.put("codesUnused", unused);
                row.put("codesExpired", expired);
                row.put("activationsInPeriod", inPeriod);
                row.put("upgradeCodesTotal", up[0] + up[1] + up[2]);
                row.put("upgradeCodesUsed", up[1]);
                row.put("upgradesInPeriod", upgradedInPeriod[level]);
                levelBreakdown.add(row);
            }
            stats.put("levelBreakdown", levelBreakdown);

            // 保留旧的「全挡位合计」字段（向后兼容，也当总览用）
            stats.put("iosCodesUnused", iosUnusedTotal);
            stats.put("iosCodesUsed", iosUsedTotal);
            stats.put("iosCodesExpired", iosExpiredTotal);
            stats.put("iosCodesTotal", iosUnusedTotal + iosUsedTotal + iosExpiredTotal);

            // PC激活码使用统计（PC 只有豪华/至尊二级，暂不细分挡位表）
            long pcUnused = pcActivationCodeRepository.countByAgentIdAndStatus(id, 0);
            long pcUsed = pcActivationCodeRepository.countByAgentIdAndStatus(id, 1);
            long pcTotal = pcActivationCodeRepository.countByAgentId(id);
            stats.put("pcCodesUnused", pcUnused);
            stats.put("pcCodesUsed", pcUsed);
            stats.put("pcCodesTotal", pcTotal);
            stats.put("quotaPcSupreme", agent.getQuotaPcSupreme());

            return ResponseEntity.ok(stats);
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }

    private static boolean isUpgradeCode(Integer codeType) {
        return codeType != null && (codeType == ActivationCode.CODE_TYPE_UPGRADE || codeType == ActivationCode.CODE_TYPE_OTG_UPGRADE);
    }

    /**
     * 灵活解析时间参数：优先 "yyyy-MM-dd HH:mm"（精确到分），兼容旧的纯日期 "yyyy-MM-dd"，
     * 都解析不了或为空则用 fallback。纯日期时，作为「结束」使用则应覆盖到当天 23:59，
     * 但由于本接口 start/end 都调用本方法、且历史上调用方仅传纯日期做"起止各一天"的粗粒度用途，
     * 这里保持简单：纯日期就是当天 00:00（与旧行为一致的起点语义）。
     */
    private LocalDateTime parseFlexibleDateTime(String raw, LocalDateTime fallback) {
        if (raw == null || raw.isEmpty()) return fallback;
        String s = raw.replace('T', ' ').trim();
        try {
            return LocalDateTime.parse(s, java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm"));
        } catch (Exception ignored) { /* 兼容旧纯日期格式 */ }
        try {
            return java.time.LocalDate.parse(s).atStartOfDay();
        } catch (Exception ignored) { }
        return fallback;
    }
}

