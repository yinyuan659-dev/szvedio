package com.example.aidevicecontrol.service;

import com.example.aidevicecontrol.entity.PcAccountDevice;
import com.example.aidevicecontrol.entity.User;
import com.example.aidevicecontrol.enums.UserType;
import com.example.aidevicecontrol.repository.PcAccountDeviceRepository;
import com.example.aidevicecontrol.repository.UserRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.*;

/**
 * PC 账号的二级密码 + 登录过的电脑（PC 设备号）管理（10-28）。
 *
 * 二级密码：默认关闭，用户在 PC「切换账户 → 二级密码」自己开启并设置；开启后改 PC 密码 / 解绑 / 备注 /
 *   PC 设备列表里改备注、移除，以及【新电脑第一次登录】都要输。已登录过（在 pc_account_device 里）的电脑不再问。
 * 电脑：每个账号最多 pc.device.max 台（默认 10）；总后台可增删、备注、屏蔽（PC 端列表不显示）、禁止登录。
 * 子进程（zjc_worker）和它的 PC_/zjc_ 专属账号不参与。
 */
@Service
public class PcSecurityService {

    private static final Logger logger = LoggerFactory.getLogger(PcSecurityService.class);

    public static final String CFG_MAX_DEVICES = "pc.device.max";
    public static final String CFG_SECONDARY_NAME = "pc.secondary.name";
    public static final String CFG_SECONDARY_DEFAULT = "pc.secondary.default";
    private static final String CFG_MIGRATED = "pc.device.migrated";
    public static final String HEADER = "X-Pc-Secondary";
    /** PC 主进程 WS 在线时：pc:watch:{PC账号}:{PC设备号} = 正在看的手机 deviceId（握手写、断开删） */
    public static final String WATCH_PREFIX = "pc:watch:";
    /** 超上限登录（1009）发的自助移除凭证：pc:kick:ticket:{随机} = userId|新电脑设备号，10 分钟、用一次 */
    private static final String KICK_TICKET_PREFIX = "pc:kick:ticket:";
    private static final Duration KICK_TICKET_TTL = Duration.ofMinutes(10);
    /** 新电脑登录 / 自助移除时二级密码输错计数：pc:sec:fail:{userId}，15 分钟内错 5 次锁 15 分钟 */
    private static final String SEC_FAIL_PREFIX = "pc:sec:fail:";
    private static final int SEC_FAIL_MAX = 5;
    private static final Duration SEC_FAIL_WINDOW = Duration.ofMinutes(15);
    private static final java.security.SecureRandom RANDOM = new java.security.SecureRandom();

    public static final int CODE_NEED_SECONDARY = 1007;
    public static final int CODE_DEVICE_BANNED = 1008;
    public static final int CODE_DEVICE_LIMIT = 1009;

    @Autowired private PcAccountDeviceRepository deviceRepository;
    @Autowired private UserRepository userRepository;
    @Autowired private SystemConfigService systemConfigService;
    @Autowired private PasswordEncoder passwordEncoder;
    @Autowired private PasswordAuditService passwordAuditService;
    @Autowired private RedisTemplate<String, String> redisTemplate;
    @Autowired private JdbcTemplate jdbcTemplate;

    // ==================== 设置（总后台「PC设置」） ====================

    public int maxDevices() { return Math.max(1, systemConfigService.getInt(CFG_MAX_DEVICES, 10)); }

    public String secondaryName() {
        String n = systemConfigService.get(CFG_SECONDARY_NAME, "二级密码");
        return n == null || n.isBlank() ? "二级密码" : n.trim();
    }

    public String secondaryDefault() {
        String d = systemConfigService.get(CFG_SECONDARY_DEFAULT, "888888");
        return d == null || d.isBlank() ? "888888" : d.trim();
    }

    public Map<String, Object> settings() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("maxDevices", maxDevices());
        m.put("secondaryName", secondaryName());
        m.put("secondaryDefault", secondaryDefault());
        return m;
    }

    public void saveSettings(Integer max, String name, String def) {
        if (max != null) {
            if (max < 1 || max > 100) throw new IllegalArgumentException("每个账号最多电脑数 1~100");
            systemConfigService.set(CFG_MAX_DEVICES, String.valueOf(max), "每个 PC 账号最多可登录的电脑数");
        }
        if (name != null) {
            String n = name.trim();
            if (n.isEmpty() || n.length() > 10) throw new IllegalArgumentException("名称 1~10 个字");
            systemConfigService.set(CFG_SECONDARY_NAME, n, "PC 二级密码的显示名称");
        }
        if (def != null) {
            checkFormat(def.trim());
            systemConfigService.set(CFG_SECONDARY_DEFAULT, def.trim(), "PC 二级密码默认值（总后台重置时用）");
        }
    }

    /** 给 PC 登录响应 / 设备列表的状态 */
    public Map<String, Object> pcStatus(User pc) {
        Map<String, Object> m = new HashMap<>();
        m.put("pcSecondaryEnabled", pc.isPcSecondaryEnabled());
        m.put("pcSecondaryName", secondaryName());
        m.put("pcMaxDevices", maxDevices());
        return m;
    }

    // ==================== 登录校验 ====================

    /**
     * PC 主进程登录（账号密码已校验通过）：禁止登录 → 1008；新电脑超上限 → 1009；开了二级密码的新电脑没带 / 带错 → 1007。
     * 通过则登记这台电脑（新的自动信任）并返回 null；不通过返回错误响应体。
     */
    @Transactional
    public Map<String, Object> checkLogin(User pc, String pcDeviceId, String ip, String providedSecondary) {
        if (pc == null || pcDeviceId == null || pcDeviceId.isBlank() || isAutoAccount(pc.getUsername())) return null;
        String dev = pcDeviceId.trim();
        PcAccountDevice row = deviceRepository.findByUserIdAndPcDeviceId(pc.getId(), dev).orElse(null);
        if (row != null && row.isBanned()) {
            return error(CODE_DEVICE_BANNED, "这台电脑已被禁止登录该账号，请联系管理员", false);
        }
        if (row == null) {
            long count = deviceRepository.countByUserId(pc.getId());
            int max = maxDevices();
            if (count >= max) {
                return limitError(pc, dev, max);
            }
            if (pc.isPcSecondaryEnabled()) {
                if (providedSecondary == null || providedSecondary.isBlank()) {
                    return error(CODE_NEED_SECONDARY, "新电脑第一次登录，请输入" + secondaryName(), true);
                }
                String bad = checkSecondaryLimited(pc, providedSecondary);
                if (bad != null) return error(CODE_NEED_SECONDARY, bad, true);
            }
            row = new PcAccountDevice(pc, dev, "login");
            row.setFirstLoginAt(LocalDateTime.now());
            logger.info("[PC设备] 账号 {} 新电脑 {} 登记（第 {} 台）", pc.getUsername(), dev, count + 1);
        }
        row.setLastLoginAt(LocalDateTime.now());
        row.setLastIp(ip);
        deviceRepository.save(row);
        return null;
    }

    /**
     * 新电脑超上限（1009）：账号密码已对，附上可移除的电脑列表（pcKick）和移除凭证（绑定这台新电脑）。
     * 开了二级密码的移除时要输二级密码；没开的凭证直接能移除（11-20 用户定：没开二级密码不用密码就能删，开了才要）。
     *
     * 新老 PC 兼容：老版本（主版 ≤8.8.7 / OTG ≤1.0.18）只认 allowed + 外层 error，这两样保持原样——没开二级密码的
     *   allowed=false，老版本照旧只显示列表、提示去已登录的电脑上移除；新版本看 ticket（有就能移除）、
     *   needSecondary（要不要输二级密码）、message（给新版本的提示）。
     */
    private Map<String, Object> limitError(User pc, String dev, int max) {
        boolean needSecondary = pc.isPcSecondaryEnabled();
        boolean hasTicket = false;
        Map<String, Object> kick = new LinkedHashMap<>();
        kick.put("maxDevices", max);
        kick.put("secondaryName", secondaryName());
        kick.put("devices", kickCandidates(pc));
        try {
            String ticket = newTicket();
            redisTemplate.opsForValue().set(KICK_TICKET_PREFIX + ticket, pc.getId() + "|" + dev, KICK_TICKET_TTL);
            kick.put("ticket", ticket);
            hasTicket = true;
        } catch (Exception e) {
            logger.warn("[PC设备] 写移除凭证失败: {}", e.getMessage());
        }
        boolean allowed = needSecondary && hasTicket;
        kick.put("allowed", allowed);
        kick.put("needSecondary", needSecondary);
        String head = "该账号最多只能在 " + max + " 台电脑上登录，";
        String elsewhere = "请在已登录的电脑上「切换账户 → 设备列表」移除不用的电脑，或联系管理员";
        String withSecondary = "请移除一台不用的电脑后再登录（需要" + secondaryName() + "），也可以联系管理员";
        kick.put("message", head + (!hasTicket ? elsewhere
                : needSecondary ? withSecondary : "请移除一台不用的电脑后再登录，也可以联系管理员"));
        Map<String, Object> m = error(CODE_DEVICE_LIMIT, head + (allowed ? withSecondary : elsewhere), false);
        m.put("pcKick", kick);
        return m;
    }

    /** 1009 弹框里的列表：不含屏蔽的、不带 IP；禁止登录的显示但不能移除（移除等于解禁） */
    private List<Map<String, Object>> kickCandidates(User pc) {
        List<Map<String, Object>> out = new ArrayList<>();
        for (Map<String, Object> d : listDevices(pc, true)) {
            if (Boolean.TRUE.equals(d.remove("hidden"))) continue;
            d.remove("lastIp");
            d.put("kickable", !Boolean.TRUE.equals(d.get("banned")));
            out.add(d);
        }
        return out;
    }

    /**
     * 新电脑超上限时凭 1009 发的凭证移除一台电脑。凭证 10 分钟、只能用一次、只能由领凭证的那台电脑用；
     * 账号开了二级密码还要输对二级密码（输错和登录共用错误次数限制），没开的不用；屏蔽 / 禁止登录的电脑不能移除。
     * 按移除这一刻账号的开关算：领凭证后才开启二级密码的，也要输。
     */
    @Transactional
    public String kickByTicket(String ticket, String selfPcDeviceId, String targetPcDeviceId, String secondary, String ip) {
        if (ticket == null || ticket.isBlank()) throw new IllegalArgumentException("请重新登录一次");
        String key = KICK_TICKET_PREFIX + ticket.trim();
        String v = redisTemplate.opsForValue().get(key);
        if (v == null) throw new IllegalArgumentException("已超时，请重新登录一次");
        String[] p = v.split("\\|", 2);
        String dev = p.length > 1 ? p[1] : "";
        if (selfPcDeviceId == null || !dev.equals(selfPcDeviceId.trim())) {
            throw new IllegalArgumentException("请重新登录一次");
        }
        User pc = userRepository.findById(Long.parseLong(p[0])).orElseThrow(() -> new IllegalArgumentException("账号不存在"));
        boolean needSecondary = pc.isPcSecondaryEnabled();
        if (needSecondary) {
            if (secondary == null || secondary.isBlank()) throw new PcSecondaryException("请输入" + secondaryName());
            String bad = checkSecondaryLimited(pc, secondary);
            if (bad != null) throw new PcSecondaryException(bad);
        }

        String target = targetPcDeviceId == null ? "" : targetPcDeviceId.trim();
        PcAccountDevice row = deviceRepository.findByUserIdAndPcDeviceId(pc.getId(), target)
                .orElseThrow(() -> new IllegalArgumentException("列表里没有这台电脑"));
        if (row.isHidden() || row.isBanned()) throw new IllegalArgumentException("这台电脑不能移除，请联系管理员");
        if (!Boolean.TRUE.equals(redisTemplate.delete(key))) throw new IllegalArgumentException("请重新登录一次");
        deviceRepository.delete(row);
        logger.info("[PC设备] 账号 {} 新电脑 {}（IP {}）超上限，{}移除了电脑 {}", pc.getUsername(), dev, ip,
                needSecondary ? "凭" + secondaryName() : "没开" + secondaryName() + "、免密码", target);
        return "已移除 " + target + "，它下次登录按新电脑处理";
    }

    /** 返回 null = 对；否则是给用户看的错误。15 分钟内错满 5 次就不再校验，直接拒 */
    private String checkSecondaryLimited(User pc, String provided) {
        String key = SEC_FAIL_PREFIX + pc.getId();
        long fails = 0;
        try {
            String v = redisTemplate.opsForValue().get(key);
            fails = v == null ? 0 : Long.parseLong(v);
        } catch (Exception ignored) {}
        String locked = secondaryName() + "错误次数太多，请 15 分钟后再试";
        if (fails >= SEC_FAIL_MAX) return locked;
        if (matches(pc, provided)) {
            try { redisTemplate.delete(key); } catch (Exception ignored) {}
            return null;
        }
        try {
            Long n = redisTemplate.opsForValue().increment(key);
            redisTemplate.expire(key, SEC_FAIL_WINDOW);
            fails = n == null ? fails + 1 : n;
        } catch (Exception e) {
            fails++;
        }
        logger.info("[PC设备] 账号 {} 新电脑{}输错（{}/{}）", pc.getUsername(), secondaryName(), fails, SEC_FAIL_MAX);
        long left = SEC_FAIL_MAX - fails;
        return left > 0 ? secondaryName() + "错误（还能试 " + left + " 次）" : locked;
    }

    private static String newTicket() {
        byte[] b = new byte[24];
        RANDOM.nextBytes(b);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(b);
    }

    // ==================== 二级密码 ====================

    /** 开了二级密码的账号做敏感操作（改密码 / 解绑 / 备注 / 设备列表改动）前校验；没开直接放行 */
    public void verifyOp(User pc, String provided) {
        if (pc == null || pc.getUserType() != UserType.VIP_CONTROL || !pc.isPcSecondaryEnabled()) return;
        if (provided == null || provided.isBlank()) {
            throw new PcSecondaryException("请输入" + secondaryName() + "（请更新到最新版 PC 客户端）");
        }
        if (!matches(pc, provided)) throw new PcSecondaryException(secondaryName() + "错误");
    }

    @Transactional
    public void enable(User pc, String pw) {
        if (pc.isPcSecondaryEnabled()) throw new IllegalArgumentException(secondaryName() + "已开启");
        checkFormat(pw);
        setSecondary(pc, pw, "PC 开启" + secondaryName(), pc.getUsername());
        pc.setPcSecondaryEnabled(true);
        userRepository.save(pc);
    }

    @Transactional
    public void disable(User pc, String current) {
        if (!pc.isPcSecondaryEnabled()) return;
        if (current == null || !matches(pc, current)) throw new PcSecondaryException(secondaryName() + "错误");
        pc.setPcSecondaryEnabled(false);
        userRepository.save(pc);
    }

    @Transactional
    public void change(User pc, String old, String pw) {
        if (!pc.isPcSecondaryEnabled()) throw new IllegalArgumentException(secondaryName() + "未开启");
        if (old == null || !matches(pc, old)) throw new PcSecondaryException("原" + secondaryName() + "错误");
        checkFormat(pw);
        setSecondary(pc, pw, "PC 修改" + secondaryName(), pc.getUsername());
        userRepository.save(pc);
    }

    /** 总后台：reset=重置为默认值（保持开启）；disable=直接关闭 */
    @Transactional
    public void adminSecondary(User pc, String action, String operator) {
        if ("disable".equals(action)) {
            pc.setPcSecondaryEnabled(false);
        } else if ("reset".equals(action)) {
            setSecondary(pc, secondaryDefault(), "总后台重置 PC " + secondaryName(), operator);
        } else {
            throw new IllegalArgumentException("无效操作");
        }
        userRepository.save(pc);
    }

    private void setSecondary(User pc, String pw, String via, String operator) {
        String oldPlain = pc.getSecondaryPasswordPlain();
        pc.setSecondaryPassword(passwordEncoder.encode(pw));
        pc.setSecondaryPasswordPlain(pw);
        passwordAuditService.append(pc.getUsername(), "PC" + secondaryName(), via, operator, oldPlain, pw);
    }

    private boolean matches(User pc, String provided) {
        return pc.getSecondaryPassword() != null && passwordEncoder.matches(provided.trim(), pc.getSecondaryPassword());
    }

    // ----- 远程控制的「保护密码」就是二级密码（RemoteControlService 用；输错次数由那边自己计）-----

    /** 二级密码能不能拿来做远程控制的保护密码：开启了，而且不是人人都知道的默认值 */
    public ProtectState protectState(User pc) {
        if (pc == null || pc.getUserType() != UserType.VIP_CONTROL) return ProtectState.NONE;
        if (!pc.isPcSecondaryEnabled() || pc.getSecondaryPassword() == null) return ProtectState.OFF;
        return matches(pc, secondaryDefault()) ? ProtectState.DEFAULT : ProtectState.OK;
    }

    public boolean secondaryMatches(User pc, String provided) {
        return pc != null && pc.isPcSecondaryEnabled() && provided != null && !provided.isBlank() && matches(pc, provided);
    }

    /** NONE = 那台电脑还没登录过账号；OFF = 没开二级密码；DEFAULT = 还是总后台重置的默认值 */
    public enum ProtectState { NONE, OFF, DEFAULT, OK }

    private static void checkFormat(String pw) {
        if (pw == null || !pw.matches("[A-Za-z0-9]{4,20}")) {
            throw new IllegalArgumentException("密码只能是 4~20 位字母或数字");
        }
    }

    // ==================== 电脑列表 ====================

    /** 总后台看全部；PC 端看不到屏蔽的 */
    public List<Map<String, Object>> listDevices(User pc, boolean includeHidden) {
        List<Map<String, Object>> out = new ArrayList<>();
        for (PcAccountDevice d : deviceRepository.findByUserIdOrderByLastLoginAtDesc(pc.getId())) {
            if (!includeHidden && d.isHidden()) continue;
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("pcDeviceId", d.getPcDeviceId());
            m.put("remark", d.getRemark() == null ? "" : d.getRemark());
            m.put("source", d.getSource());
            m.put("firstLoginAt", d.getFirstLoginAt());
            m.put("lastLoginAt", d.getLastLoginAt());
            m.put("lastIp", d.getLastIp());
            if (includeHidden) {
                m.put("hidden", d.isHidden());
                m.put("banned", d.isBanned());
            }
            String watchDeviceId = null;
            try {
                watchDeviceId = redisTemplate.opsForValue().get(WATCH_PREFIX + pc.getUsername() + ":" + d.getPcDeviceId());
            } catch (Exception ignored) {}
            boolean online = watchDeviceId != null;
            m.put("online", online);
            if (online && !watchDeviceId.isEmpty()) {
                for (User u : userRepository.findByDeviceId(watchDeviceId)) {
                    if (u.getUserType() != null && u.getUserType().isDeviceType()) {
                        m.put("watchingUsername", u.getUsername());
                        m.put("watchingNickname", u.getNickname());
                        break;
                    }
                }
            }
            out.add(m);
        }
        return out;
    }

    @Transactional
    public void adminAdd(User pc, String pcDeviceId, String remark) {
        String dev = pcDeviceId == null ? "" : pcDeviceId.trim();
        if (dev.isEmpty() || dev.length() > 128) throw new IllegalArgumentException("PC 设备号不能为空");
        if (deviceRepository.findByUserIdAndPcDeviceId(pc.getId(), dev).isPresent()) {
            throw new IllegalArgumentException("这台电脑已在列表里");
        }
        PcAccountDevice row = new PcAccountDevice(pc, dev, "admin");
        row.setRemark(trimRemark(remark));
        deviceRepository.save(row);
    }

    @Transactional
    public void remove(User pc, String pcDeviceId) {
        deviceRepository.findByUserIdAndPcDeviceId(pc.getId(), pcDeviceId == null ? "" : pcDeviceId.trim())
                .ifPresent(deviceRepository::delete);
    }

    /** PC 端设备列表里移除：屏蔽 / 禁止登录的是管理员设的，用户自己不能移除（移除等于解禁） */
    @Transactional
    public void removeByPc(User pc, String pcDeviceId) {
        PcAccountDevice row = deviceRepository.findByUserIdAndPcDeviceId(pc.getId(), pcDeviceId == null ? "" : pcDeviceId.trim())
                .orElse(null);
        if (row == null) return;
        if (row.isHidden() || row.isBanned()) throw new IllegalArgumentException("这台电脑被管理员限制，不能移除，请联系管理员");
        deviceRepository.delete(row);
    }

    /** remark / hidden / banned 传哪个改哪个 */
    @Transactional
    public void update(User pc, String pcDeviceId, String remark, Boolean hidden, Boolean banned) {
        PcAccountDevice row = deviceRepository.findByUserIdAndPcDeviceId(pc.getId(), pcDeviceId == null ? "" : pcDeviceId.trim())
                .orElseThrow(() -> new IllegalArgumentException("列表里没有这台电脑"));
        if (remark != null) row.setRemark(trimRemark(remark));
        if (hidden != null) row.setHidden(hidden ? 1 : 0);
        if (banned != null) row.setBanned(banned ? 1 : 0);
        deviceRepository.save(row);
    }

    private static String trimRemark(String r) {
        if (r == null) return null;
        String t = r.trim();
        return t.length() > 100 ? t.substring(0, 100) : t;
    }

    // ==================== 在线 / 正在看（WS 握手、断开时调用） ====================

    public void markWatching(String pcUsername, String pcDeviceId, String deviceId) {
        if (pcUsername == null || pcDeviceId == null || pcDeviceId.isBlank()) return;
        try {
            redisTemplate.opsForValue().set(WATCH_PREFIX + pcUsername + ":" + pcDeviceId,
                    deviceId == null ? "" : deviceId, Duration.ofHours(12));
        } catch (Exception e) {
            logger.warn("[PC设备] 写在线状态失败: {}", e.getMessage());
        }
    }

    public void clearWatching(String pcUsername, String pcDeviceId) {
        if (pcUsername == null || pcDeviceId == null || pcDeviceId.isBlank()) return;
        try {
            redisTemplate.delete(WATCH_PREFIX + pcUsername + ":" + pcDeviceId);
        } catch (Exception ignored) {}
    }

    // ==================== 上线迁移 ====================

    /** 只跑一次：每个真人 PC 账号最后登录的那台电脑直接算已登录过（开了二级密码也不用再输） */
    @EventListener(ApplicationReadyEvent.class)
    public void migrateLastDevices() {
        try {
            if (systemConfigService.getBoolean(CFG_MIGRATED, false)) return;
            int n = jdbcTemplate.update(
                    "INSERT IGNORE INTO pc_account_device (user_id, username, pc_device_id, hidden, banned, source, "
                            + "first_login_at, last_login_at, last_ip, created_at) "
                            + "SELECT id, username, last_pc_device_id, 0, 0, 'migrate', last_login_at, last_login_at, last_login_ip, NOW() "
                            + "FROM users WHERE user_type = 'VIP_CONTROL' AND last_pc_device_id IS NOT NULL AND last_pc_device_id <> '' "
                            + "AND LOWER(username) NOT LIKE 'pc!_%' ESCAPE '!' AND LOWER(username) NOT LIKE 'zjc!_%' ESCAPE '!'");
            systemConfigService.set(CFG_MIGRATED, "true", "PC 账号最后登录电脑已迁移到 pc_account_device");
            logger.info("[PC设备] 迁移完成：{} 个 PC 账号的最后登录电脑记为已登录过", n);
        } catch (Exception e) {
            logger.error("[PC设备] 迁移失败（下次启动重试）: {}", e.getMessage());
        }
    }

    // ==================== 工具 ====================

    private static boolean isAutoAccount(String username) {
        if (username == null) return true;
        String u = username.trim().toLowerCase();
        return u.startsWith("pc_") || u.startsWith("zjc_");
    }

    private Map<String, Object> error(int code, String msg, boolean needSecondary) {
        Map<String, Object> m = new HashMap<>();
        m.put("error", msg);
        m.put("code", code);
        if (needSecondary) {
            m.put("needPcSecondary", true);
            m.put("pcSecondaryName", secondaryName());
        }
        return m;
    }

    /** 二级密码没带 / 错误（控制器据此返回 needPcSecondary） */
    public static class PcSecondaryException extends RuntimeException {
        public PcSecondaryException(String msg) { super(msg); }
    }
}
