package com.example.aidevicecontrol.service;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;

/**
 * 越权 / 来源检查的「先记录、再拦截」开关（2026-11-04 接口漏洞第二批）。
 *
 * 每条规则 system_config acl_mode_<规则> = off / log / enforce（缺省 log）：
 *  - log：放行，只计数 + 留样本（Redis acl:audit:<yyyyMMdd> 计数、acl:audit:sample:<规则> 最近 100 条，保留 8 天）
 *  - enforce：拦截，同样计数
 * 固定拦截的规则（不看开关）走 blocked()，同样计数。总后台 GET /api/admin/security/acl-audit 查看。
 */
@Service
public class AclAuditService {

    public static final List<String> RULES = List.of(
            "origin_direct",       // 公网直连 9999、不是节点、没带 CDN 回源密钥
            "ws_sub_device",       // 订阅 /topic/device/{id}/**：不是本机、也不是绑定的手机
            "ws_send_device",      // 往 /topic/device/{id}/config 发：不是本机、也不是绑定的手机
            "ws_send_server_only", // 往 /topic/device/{id}/{cmd,events,webrtc} 或 /topic/device/{id} 发（只该服务端发）
            "ws_signal_from",      // P2P 信令 fromDevice 和连接身份不符
            "ws_signal_to",        // P2P 信令 toDevice 不是绑定的对端
            "ws_state_user",       // CONFIG_STATE 里的 username 和连接账号不符
            "thin_get",            // GET /api/thin-config/{id}：没 token / 不是本机或绑定的手机
            "thin_put",            // PUT /api/thin-config/{id}：不是本机或绑定的手机
            "activation_device",   // GET /api/activation/device/{id}：没 token / 不是本机或绑定的手机
            "binding_create"       // POST /api/binding/create：没 token / token 不是这条绑定的手机或电脑
    );

    private static final String P = "acl:audit:";
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("yyyyMMdd");

    @Autowired
    private StringRedisTemplate redis;

    @Autowired
    private SystemConfigService systemConfigService;

    private final Map<String, String> modes = new ConcurrentHashMap<>();
    private volatile long modesLoadedAt;
    private final Map<String, long[]> printBudget = new ConcurrentHashMap<>();

    public String mode(String rule) {
        long now = System.currentTimeMillis();
        if (now - modesLoadedAt > 30_000) {
            for (String r : RULES) {
                modes.put(r, systemConfigService.get("acl_mode_" + r, "log").trim().toLowerCase());
            }
            modesLoadedAt = now;
        }
        return modes.getOrDefault(rule, "log");
    }

    public boolean enforced(String rule) {
        return "enforce".equals(mode(rule));
    }

    /** 记一次违规，返回 true = 该拦截 */
    public boolean violation(String rule, String detail) {
        String m = mode(rule);
        if ("off".equals(m)) {
            return false;
        }
        boolean enforce = "enforce".equals(m);
        record(rule, enforce ? "拦截" : "记录", detail);
        return enforce;
    }

    /** 固定拦截的规则 */
    public void blocked(String rule, String detail) {
        record(rule, "拦截", detail);
    }

    private void record(String rule, String action, String detail) {
        String d = detail == null ? "" : (detail.length() > 300 ? detail.substring(0, 300) + "…" : detail);
        try {
            String day = P + LocalDate.now().format(DAY);
            redis.opsForHash().increment(day, rule, 1);
            redis.expire(day, 8, TimeUnit.DAYS);
            String sk = P + "sample:" + rule;
            redis.opsForList().leftPush(sk, LocalDateTime.now().withNano(0) + " " + action + " " + d);
            redis.opsForList().trim(sk, 0, 99);
            redis.expire(sk, 8, TimeUnit.DAYS);
        } catch (Exception ignored) {
        }
        long minute = System.currentTimeMillis() / 60_000;
        long[] b = printBudget.computeIfAbsent(rule, k -> new long[]{minute, 0});
        synchronized (b) {
            if (b[0] != minute) {
                b[0] = minute;
                b[1] = 0;
            }
            if (++b[1] <= 20) {
                System.out.println("🛡️ [越权检查] " + rule + " " + action + "：" + d);
            }
        }
    }

    public Map<String, Object> view(int days) {
        Map<String, Object> out = new LinkedHashMap<>();
        Map<String, String> m = new LinkedHashMap<>();
        for (String r : RULES) {
            m.put(r, mode(r));
        }
        out.put("modes", m);
        Map<String, Object> counts = new LinkedHashMap<>();
        for (int i = 0; i < Math.max(1, Math.min(days, 8)); i++) {
            String day = LocalDate.now().minusDays(i).format(DAY);
            counts.put(day, redis.opsForHash().entries(P + day));
        }
        out.put("counts", counts);
        Map<String, Object> samples = new LinkedHashMap<>();
        for (String r : RULES) {
            samples.put(r, redis.opsForList().range(P + "sample:" + r, 0, 19));
        }
        for (String r : List.of("ws_send_server_topic", "ws_sub_pc", "thin_delete")) {
            samples.put(r, redis.opsForList().range(P + "sample:" + r, 0, 19));
        }
        out.put("samples", samples);
        return out;
    }

    public void setMode(String rule, String mode) {
        if (!RULES.contains(rule) || !List.of("off", "log", "enforce").contains(mode)) {
            throw new IllegalArgumentException("规则或模式不对：" + rule + " / " + mode);
        }
        systemConfigService.set("acl_mode_" + rule, mode);
        modesLoadedAt = 0;
    }
}
