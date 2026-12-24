package com.example.aidevicecontrol.service;

import com.example.aidevicecontrol.repository.UserRepository;
import com.example.aidevicecontrol.util.JwtUtil;
import com.example.aidevicecontrol.ws.WsSessionRegistry;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.WebSocketSession;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;

/**
 * JWT 无状态、24 小时有效，改密码 / 封号后旧 token 原来一直能用（11-04 已封禁的 nxy888888 旧 token 又调了 890 次接口）。
 * Redis auth:revoked_before:<账号小写> = 秒级时间戳，签发时间早于它的 token 一律拒绝（保留 25 小时，长于 token 有效期）；
 * 封禁的账号（缓存 60 秒，SQL 直接封的也算）拒绝 token。HTTP（JwtAuthenticationFilter）和 WebSocket 握手都走这里。
 */
@Service
public class TokenRevocationService {

    private static final String KEY = "auth:revoked_before:";
    private static final long BAN_CACHE_MS = 60_000;

    @Autowired
    private StringRedisTemplate redis;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private JwtUtil jwtUtil;

    @Autowired
    private WsSessionRegistry wsSessionRegistry;

    /** username(小写) → {缓存到期毫秒, 1=封禁 / 0=正常} */
    private final Map<String, long[]> bannedCache = new ConcurrentHashMap<>();

    /** 作废该账号此刻之前签发的全部 token，并断开它现有的 WebSocket（封号、后台重置密码、PC 改手机密码） */
    public void revokeAll(String username) {
        if (username == null || username.isBlank()) {
            return;
        }
        long cutoff = System.currentTimeMillis() / 1000 + 1;
        setCutoff(username, cutoff);
        int n = closeSessions(username, cutoff, "token-revoked");
        System.out.println("🔒 [凭证作废] " + username + " 之前签发的 token 全部失效，断开 WebSocket " + n + " 个");
    }

    /** 本人改密码：比当前 token 早签发的作废（别的设备 / 别人手里的旧 token），当前这台继续用 */
    public void revokeOthers(String username, String currentToken) {
        if (username == null || username.isBlank()) {
            return;
        }
        Long iat = issuedAtSec(currentToken);
        long cutoff = iat != null ? iat : System.currentTimeMillis() / 1000 + 1;
        setCutoff(username, cutoff);
        int n = closeSessions(username, cutoff, "token-revoked");
        System.out.println("🔒 [凭证作废] " + username + " 改密码，更早签发的 token 失效，断开 WebSocket " + n + " 个");
    }

    /** 解封 / 改封禁状态后立刻重查 */
    public void forgetBanCache(String username) {
        if (username != null) {
            bannedCache.remove(username.trim().toLowerCase());
        }
    }

    /** 拒绝原因；null = 放行。总后台 / 代理的 token 不查（账号不在 users 表） */
    public String rejectReason(String username, String userType, String token) {
        if (username == null || "ADMIN".equals(userType) || "AGENT".equals(userType)) {
            return null;
        }
        // 子帐户的 token 只能走 HTTP 接口（JwtAuthenticationFilter 单独校验），WebSocket / 远程控制这些一律不认
        if (JwtUtil.SUB_ACCOUNT_TYPE.equals(userType)) {
            return "子帐户只能用于管理端";
        }
        // PC remote control host connection: not an account (no token, nothing to revoke or ban); see AuthHandshakeInterceptor
        if (username.startsWith(RemoteControlService.HOST_USER_PREFIX)) {
            return null;
        }
        Long iat = issuedAtSec(token);
        Long cutoff = cutoff(username);
        if (cutoff != null && iat != null && iat < cutoff) {
            return "登录已失效，请重新登录";
        }
        if (isBanned(username)) {
            return "账号已被封禁";
        }
        return null;
    }

    /** 每分钟把封禁 / 已作废账号的 WebSocket 断掉（SQL 直接封的号、部署前已连着的旧 token） */
    @Scheduled(fixedDelay = 60_000, initialDelay = 60_000)
    public void sweepSessions() {
        int closed = 0;
        for (WebSocketSession s : wsSessionRegistry.snapshot()) {
            try {
                Object u = s.getAttributes().get("username");
                Object t = s.getAttributes().get("token");
                if (!(u instanceof String) || !s.isOpen()) {
                    continue;
                }
                String reason = rejectReason((String) u, t instanceof String ? jwtUtil.getUserTypeFromToken((String) t) : null,
                        t instanceof String ? (String) t : null);
                if (reason != null) {
                    s.close(new CloseStatus(1008, "token-revoked"));
                    closed++;
                }
            } catch (Exception ignored) {
            }
        }
        if (closed > 0) {
            System.out.println("🔒 [凭证作废] 定时扫描断开 WebSocket " + closed + " 个（封禁 / 凭证已失效）");
        }
    }

    private boolean isBanned(String username) {
        String key = username.trim().toLowerCase();
        long now = System.currentTimeMillis();
        long[] c = bannedCache.get(key);
        if (c != null && c[0] > now) {
            return c[1] == 1;
        }
        boolean banned;
        try {
            banned = userRepository.findByUsername(username.trim()).map(u -> u.isBanned()).orElse(false);
        } catch (Exception e) {
            return c != null && c[1] == 1;
        }
        bannedCache.put(key, new long[]{now + BAN_CACHE_MS, banned ? 1 : 0});
        return banned;
    }

    private int closeSessions(String username, long cutoff, String reason) {
        int n = 0;
        for (WebSocketSession s : wsSessionRegistry.snapshot()) {
            try {
                Object u = s.getAttributes().get("username");
                if (!(u instanceof String) || !username.equalsIgnoreCase((String) u) || !s.isOpen()) {
                    continue;
                }
                Object t = s.getAttributes().get("token");
                Long iat = t instanceof String ? issuedAtSec((String) t) : null;
                if (iat == null || iat < cutoff) {
                    s.close(new CloseStatus(1008, reason));
                    n++;
                }
            } catch (Exception ignored) {
            }
        }
        return n;
    }

    private void setCutoff(String username, long cutoff) {
        try {
            redis.opsForValue().set(KEY + username.trim().toLowerCase(), String.valueOf(cutoff), 25, TimeUnit.HOURS);
        } catch (Exception e) {
            System.err.println("[凭证作废] 写 Redis 失败: " + e.getMessage());
        }
    }

    private Long cutoff(String username) {
        try {
            String v = redis.opsForValue().get(KEY + username.trim().toLowerCase());
            return v == null ? null : Long.parseLong(v.trim());
        } catch (Exception e) {
            return null;
        }
    }

    private Long issuedAtSec(String token) {
        if (token == null || token.isBlank()) {
            return null;
        }
        try {
            java.util.Date d = jwtUtil.getIssuedAtFromToken(token);
            return d == null ? null : d.getTime() / 1000;
        } catch (Exception e) {
            return null;
        }
    }
}
