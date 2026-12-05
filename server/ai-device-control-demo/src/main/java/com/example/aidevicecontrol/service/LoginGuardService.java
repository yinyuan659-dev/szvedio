package com.example.aidevicecontrol.service;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.net.Inet6Address;
import java.net.InetAddress;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.TimeUnit;

/**
 * 登录失败次数限制（2026-11-04：103.214.175.86 对几百个账号喷 888888 / 123456，原来不限次数）
 *
 * 计数窗口 login_guard_window_minutes（默认 10 分钟）内：
 *  - 同一客户端 IP 失败过的不同账号数 ≥ login_guard_ip_users（8）→ 封 IP login_guard_ip_block_minutes（30）
 *  - 同一客户端 IP 失败次数 ≥ login_guard_ip_fails（60）→ 封 IP
 *  - 同一 TCP 来源（直连 9999 时可伪造 X-Forwarded-For，按 remoteAddr 再兜一层）失败 ≥ login_guard_remote_fails（200）→ 封
 *  - 同一账号失败 ≥ login_guard_user_fails（10）→ 锁账号 login_guard_user_block_minutes（15）
 * IPv6 按 /64 计。内网 / 回环 remoteAddr 和 login_guard_whitelist 里的 IP 不封。login_guard_enabled=false 关掉。
 */
@Service
public class LoginGuardService {

    @Autowired
    private StringRedisTemplate redis;

    @Autowired
    private SystemConfigService systemConfigService;

    private static final String P = "login:guard:";

    private volatile long cfgLoadedAt;
    private volatile Cfg cfg;

    private static final class Cfg {
        boolean enabled;
        int windowMin, ipUsers, ipFails, remoteFails, userFails, ipBlockMin, userBlockMin;
        Set<String> whitelist;
    }

    private Cfg cfg() {
        long now = System.currentTimeMillis();
        Cfg c = cfg;
        if (c != null && now - cfgLoadedAt < 60_000) {
            return c;
        }
        c = new Cfg();
        c.enabled = systemConfigService.getBoolean("login_guard_enabled", true);
        c.windowMin = Math.max(1, systemConfigService.getInt("login_guard_window_minutes", 10));
        c.ipUsers = systemConfigService.getInt("login_guard_ip_users", 8);
        c.ipFails = systemConfigService.getInt("login_guard_ip_fails", 60);
        c.remoteFails = systemConfigService.getInt("login_guard_remote_fails", 200);
        c.userFails = systemConfigService.getInt("login_guard_user_fails", 10);
        c.ipBlockMin = systemConfigService.getInt("login_guard_ip_block_minutes", 30);
        c.userBlockMin = systemConfigService.getInt("login_guard_user_block_minutes", 15);
        c.whitelist = new HashSet<>();
        for (String s : systemConfigService.get("login_guard_whitelist", "").split(",")) {
            if (!s.isBlank()) {
                c.whitelist.add(s.trim());
            }
        }
        cfg = c;
        cfgLoadedAt = now;
        return c;
    }

    @Autowired
    private AclAuditService aclAuditService;

    private volatile String originToken = "";
    private volatile long originTokenLoadedAt;

    /** 阿里云 CDN 回源带的 X-Origin-Token 等于 system_config origin_guard_token */
    public boolean originTokenOk(HttpServletRequest req) {
        long now = System.currentTimeMillis();
        if (now - originTokenLoadedAt > 60_000) {
            originToken = systemConfigService.get("origin_guard_token", "").trim();
            originTokenLoadedAt = now;
        }
        String t = req.getHeader("X-Origin-Token");
        return !originToken.isEmpty() && t != null && java.security.MessageDigest.isEqual(
                originToken.getBytes(java.nio.charset.StandardCharsets.UTF_8), t.trim().getBytes(java.nio.charset.StandardCharsets.UTF_8));
    }

    /**
     * 客户端 IP：经 nginx（内网 remoteAddr）或阿里云 CDN（带对 X-Origin-Token）进来时取 X-Forwarded-For 最后一段（代理追加的那段），
     * 否则取 remoteAddr。acl_mode_origin_direct 不是 enforce 时，只带 via 头也照旧当 CDN（直连 9999 伪造 via + XFF 能骗过，
     * 确认 CDN 回源都带上密钥后改 enforce）。
     */
    public String clientIp(HttpServletRequest req) {
        String remote = req.getRemoteAddr();
        String xff = req.getHeader("X-Forwarded-For");
        if (xff != null && !xff.isBlank() && (isPrivate(remote) || originTokenOk(req)
                || (req.getHeader("via") != null && !aclAuditService.enforced("origin_direct")))) {
            String[] parts = xff.split(",");
            String last = parts[parts.length - 1].trim();
            if (!last.isEmpty()) {
                return last;
            }
        }
        return remote;
    }

    /** 被封返回提示文字，否则 null */
    public String checkBlocked(HttpServletRequest req, String username) {
        Cfg c = cfg();
        if (!c.enabled) {
            return null;
        }
        String ip = ipKey(clientIp(req));
        if (!c.whitelist.contains(clientIp(req))) {
            Long ttl = ttl(P + "block:ip:" + ip);
            if (ttl == null) {
                String remote = req.getRemoteAddr();
                ttl = isPrivate(remote) ? null : ttl(P + "block:remote:" + ipKey(remote));
            }
            if (ttl != null) {
                return "登录失败次数过多，请 " + minutes(ttl) + " 分钟后再试";
            }
        }
        if (username != null && !username.isBlank()) {
            Long ttl = ttl(P + "block:user:" + username.trim().toLowerCase());
            if (ttl != null) {
                return "该账号密码错误次数过多，已临时锁定，请 " + minutes(ttl) + " 分钟后再试";
            }
        }
        return null;
    }

    public String checkBlocked(String username) {
        HttpServletRequest req = currentRequest();
        return req == null ? null : checkBlocked(req, username);
    }

    /** 账号不存在 / 密码错误时调用 */
    public void recordFailure(HttpServletRequest req, String username) {
        Cfg c = cfg();
        if (!c.enabled || req == null) {
            return;
        }
        try {
            String rawIp = clientIp(req);
            String ip = ipKey(rawIp);
            String user = username == null ? "" : username.trim().toLowerCase();
            boolean whitelisted = c.whitelist.contains(rawIp);
            long win = c.windowMin * 60L;

            if (!whitelisted) {
                long fails = incr(P + "fail:ip:" + ip, win);
                long users = 0;
                if (!user.isEmpty()) {
                    String setKey = P + "users:ip:" + ip;
                    redis.opsForSet().add(setKey, user);
                    redis.expire(setKey, win, TimeUnit.SECONDS);
                    Long n = redis.opsForSet().size(setKey);
                    users = n == null ? 0 : n;
                }
                if ((c.ipUsers > 0 && users >= c.ipUsers) || (c.ipFails > 0 && fails >= c.ipFails)) {
                    block(P + "block:ip:" + ip, c.ipBlockMin, "IP " + rawIp + " 失败 " + fails + " 次 / " + users + " 个账号");
                }
                String remote = req.getRemoteAddr();
                if (!isPrivate(remote)) {
                    String rk = ipKey(remote);
                    long rf = incr(P + "fail:remote:" + rk, win);
                    if (c.remoteFails > 0 && rf >= c.remoteFails) {
                        block(P + "block:remote:" + rk, c.ipBlockMin, "来源 " + remote + " 失败 " + rf + " 次");
                    }
                }
            }
            if (!user.isEmpty()) {
                long uf = incr(P + "fail:user:" + user, win);
                if (c.userFails > 0 && uf >= c.userFails) {
                    block(P + "block:user:" + user, c.userBlockMin, "账号 " + user + " 失败 " + uf + " 次（最后来自 " + rawIp + "）");
                }
            }
        } catch (Exception e) {
            System.err.println("[登录限制] 记录失败出错(忽略): " + e.getMessage());
        }
    }

    public void recordFailure(String username) {
        recordFailure(currentRequest(), username);
    }

    /** 登录成功：清账号失败计数，并记下这次登录的 IP（7 天），给不带 token 的老接口（/api/binding/devices、online-status）判断是不是本人 */
    public void recordSuccess(String username) {
        if (username == null || username.isBlank()) {
            return;
        }
        try {
            String user = username.trim().toLowerCase();
            redis.delete(P + "fail:user:" + user);
            HttpServletRequest req = currentRequest();
            if (req != null) {
                String key = P + "okip:" + user;
                redis.opsForSet().add(key, ipKey(clientIp(req)));
                redis.expire(key, 7, TimeUnit.DAYS);
            }
        } catch (Exception ignored) {
        }
    }

    /** 账号临时锁定的剩余秒数，没锁返回 null */
    public Long userLockSeconds(String username) {
        if (username == null || username.isBlank()) {
            return null;
        }
        return ttl(P + "block:user:" + username.trim().toLowerCase());
    }

    /**
     * 解除账号登录锁定（总后台按钮 / 重置密码后）：只清这个账号的失败计数和锁定，IP 封禁不动，
     * 攻击者继续撞这个号照样再锁。返回解除前锁定剩余秒数，没锁返回 null。
     */
    public Long clearUserLock(String username) {
        if (username == null || username.isBlank()) {
            return null;
        }
        String user = username.trim().toLowerCase();
        Long left = ttl(P + "block:user:" + user);
        redis.delete(java.util.List.of(P + "fail:user:" + user, P + "block:user:" + user));
        return left;
    }

    /** 这个 IP（IPv6 按 /64）7 天内用这个账号成功登录过 */
    public boolean loggedInRecentlyFrom(HttpServletRequest req, String username) {
        if (req == null || username == null || username.isBlank()) {
            return false;
        }
        try {
            return Boolean.TRUE.equals(redis.opsForSet().isMember(
                    P + "okip:" + username.trim().toLowerCase(), ipKey(clientIp(req))));
        } catch (Exception e) {
            return false;
        }
    }

    // ==================== 注册频率限制 ====================
    // 同一客户端 IP（IPv6 按 /64）在某个注册接口成功建号后，register_limit_<接口>_minutes 分钟内不能再用这个接口建新号
    // （缺省 30，0 = 不限；各接口分开配；login_guard_whitelist 里的 IP 不限）。只算真的建了新号，已存在账号的请求不拦不记。

    public static final java.util.List<String> REGISTER_KINDS =
            java.util.List.of("register", "register_device", "register_device_simple", "register_android", "register_control");

    public int registerLimitMinutes(String kind) {
        return Math.max(0, systemConfigService.getInt("register_limit_" + kind + "_minutes", 30));
    }

    /** 被限返回提示文字，否则 null */
    public String checkRegister(String kind, HttpServletRequest req) {
        if (req == null || registerLimitMinutes(kind) == 0 || cfg().whitelist.contains(clientIp(req))) {
            return null;
        }
        Long ttl = ttl(P + "reg:" + kind + ":" + ipKey(clientIp(req)));
        return ttl == null ? null : "注册太频繁，请 " + minutes(ttl) + " 分钟后再试";
    }

    public void recordRegister(String kind, HttpServletRequest req, String username) {
        int min = registerLimitMinutes(kind);
        if (req == null || min == 0) {
            return;
        }
        try {
            redis.opsForValue().set(P + "reg:" + kind + ":" + ipKey(clientIp(req)), username == null ? "-" : username, min, TimeUnit.MINUTES);
        } catch (Exception ignored) {
        }
    }

    private void block(String key, int minutes, String why) {
        if (minutes <= 0) {
            return;
        }
        Boolean first = redis.opsForValue().setIfAbsent(key, "1", minutes, TimeUnit.MINUTES);
        if (Boolean.TRUE.equals(first)) {
            System.out.println("⛔ [登录限制] " + why + " → 封 " + minutes + " 分钟（" + key + "）");
        }
    }

    private long incr(String key, long ttlSeconds) {
        Long n = redis.opsForValue().increment(key);
        if (n != null && n == 1L) {
            redis.expire(key, ttlSeconds, TimeUnit.SECONDS);
        }
        return n == null ? 0 : n;
    }

    private Long ttl(String key) {
        Long t = redis.getExpire(key, TimeUnit.SECONDS);
        return t != null && t > 0 ? t : null;
    }

    private static long minutes(long seconds) {
        return Math.max(1, (seconds + 59) / 60);
    }

    private static HttpServletRequest currentRequest() {
        if (RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes a) {
            return a.getRequest();
        }
        return null;
    }

    /** IPv6 取 /64 前缀，其余原样 */
    static String ipKey(String ip) {
        if (ip == null) {
            return "-";
        }
        String s = ip.trim();
        if (s.indexOf(':') >= 0 && s.matches("[0-9A-Fa-f:.%a-zA-Z]+")) {
            try {
                int pct = s.indexOf('%');
                InetAddress a = InetAddress.getByName(pct > 0 ? s.substring(0, pct) : s);
                if (a instanceof Inet6Address) {
                    byte[] b = Arrays.copyOf(a.getAddress(), 8);
                    StringBuilder sb = new StringBuilder();
                    for (int i = 0; i < 8; i += 2) {
                        sb.append(String.format("%02x%02x", b[i], b[i + 1])).append(':');
                    }
                    return sb.append(":/64").toString();
                }
            } catch (Exception ignored) {
            }
        }
        return s;
    }

    public static boolean isPrivate(String ip) {
        if (ip == null) {
            return false;
        }
        return ip.startsWith("127.") || ip.equals("0:0:0:0:0:0:0:1") || ip.equals("::1")
                || ip.startsWith("10.") || ip.startsWith("192.168.")
                || ip.matches("^172\\.(1[6-9]|2[0-9]|3[01])\\..*");
    }
}
