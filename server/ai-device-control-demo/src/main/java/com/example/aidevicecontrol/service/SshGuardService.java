package com.example.aidevicecontrol.service;

import com.example.aidevicecontrol.entity.SrtNode;
import com.example.aidevicecontrol.entity.StreamIpConfig;
import com.example.aidevicecontrol.repository.SrtNodeRepository;
import com.example.aidevicecontrol.repository.StreamIpConfigRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;

/**
 * 服务器 SSH 防爆破（fail2ban）配置，总后台「安全防护 → SSH 防爆破」可改。
 * 各服务器上的 yql-sshguard-sync（systemd timer，每 2 分钟）带 X-Node-Token 拉配置写进 fail2ban、上报封禁状态、执行解封。
 * 管的服务器 = 主服务器 + SRS 节点表 + SRT 节点表里的 IP；这些 IP 自动进白名单。
 */
@Service
public class SshGuardService {

    /** 主服务器公网 IP（逗号分隔；换 IP 过渡期新旧都填，节点白名单跟着同步） */
    private static final String K_MAIN = "main_server_ips";
    public static final String DEFAULT_MAIN_SERVER = "47.99.177.3";

    private static final String K_ENABLED = "ssh_guard_enabled";
    private static final String K_MAXRETRY = "ssh_guard_maxretry";
    private static final String K_FINDTIME = "ssh_guard_findtime_minutes";
    private static final String K_BANTIME = "ssh_guard_bantime_minutes";
    private static final String K_REC_ENABLED = "ssh_guard_recidive_enabled";
    private static final String K_REC_TIMES = "ssh_guard_recidive_times";
    private static final String K_REC_DAYS = "ssh_guard_recidive_bantime_days";
    private static final String K_IGNORE = "ssh_guard_ignore_ips";
    private static final String K_TOKEN = "ssh_guard_agent_token";

    private static final String R_STATUS = "sshguard:status:";
    private static final String R_UNBAN = "sshguard:unban:";

    private static final Pattern IP_OR_CIDR = Pattern.compile(
            "^(\\d{1,3}(\\.\\d{1,3}){3}(/\\d{1,2})?|[0-9a-fA-F:]+(/\\d{1,3})?)$");

    @Autowired
    private SystemConfigService systemConfigService;

    @Autowired
    private StringRedisTemplate redis;

    @Autowired
    private StreamIpConfigRepository streamIpConfigRepository;

    @Autowired
    private SrtNodeRepository srtNodeRepository;

    private final ObjectMapper json = new ObjectMapper();

    public Map<String, Object> config() {
        Map<String, Object> c = new LinkedHashMap<>();
        c.put("enabled", systemConfigService.getBoolean(K_ENABLED, true));
        c.put("maxretry", systemConfigService.getInt(K_MAXRETRY, 5));
        c.put("findtimeMinutes", systemConfigService.getInt(K_FINDTIME, 10));
        c.put("bantimeMinutes", systemConfigService.getInt(K_BANTIME, 60));
        c.put("recidiveEnabled", systemConfigService.getBoolean(K_REC_ENABLED, true));
        c.put("recidiveTimes", systemConfigService.getInt(K_REC_TIMES, 3));
        c.put("recidiveBantimeDays", systemConfigService.getInt(K_REC_DAYS, 7));
        c.put("extraIgnoreIps", splitIps(systemConfigService.get(K_IGNORE, "171.217.75.84,182.148.116.220")));
        return c;
    }

    /** 主服务器 + SRS / SRT 节点表里的服务器 IP */
    public List<String> servers() {
        Set<String> s = new LinkedHashSet<>();
        List<String> main = splitIps(systemConfigService.get(K_MAIN, DEFAULT_MAIN_SERVER)).stream()
                .filter(ip -> IP_OR_CIDR.matcher(ip).matches()).toList();
        s.addAll(main.isEmpty() ? List.of(DEFAULT_MAIN_SERVER) : main);
        for (StreamIpConfig n : streamIpConfigRepository.findAll()) {
            if (n.getIpAddress() != null && !n.getIpAddress().isBlank()) {
                s.add(n.getIpAddress().trim());
            }
        }
        for (SrtNode n : srtNodeRepository.findAll()) {
            if (n.getHost() != null && !n.getHost().isBlank()) {
                s.add(n.getHost().trim());
            }
        }
        return new ArrayList<>(s);
    }

    /** fail2ban ignoreip：本机 + 全部服务器 + 后台填的 IP */
    public List<String> ignoreIps() {
        Set<String> s = new LinkedHashSet<>(List.of("127.0.0.1/8", "::1"));
        s.addAll(servers());
        @SuppressWarnings("unchecked")
        List<String> extra = (List<String>) config().get("extraIgnoreIps");
        s.addAll(extra);
        return new ArrayList<>(s);
    }

    public Map<String, Object> agentConfig(String server) {
        Map<String, Object> c = new LinkedHashMap<>(config());
        c.remove("extraIgnoreIps");
        c.put("ignoreip", ignoreIps());
        Map<String, Object> res = new LinkedHashMap<>();
        res.put("success", true);
        res.put("config", c);
        res.put("version", sha1(c.toString()));
        Set<String> unban = redis.opsForSet().members(R_UNBAN + server);
        res.put("unban", unban == null ? List.of() : new ArrayList<>(unban));
        return res;
    }

    public void saveStatus(String server, Map<String, Object> status) throws Exception {
        status.put("receivedAt", System.currentTimeMillis());
        redis.opsForValue().set(R_STATUS + server, json.writeValueAsString(status), 1, TimeUnit.DAYS);
        Object unbanned = status.get("unbanned");
        if (unbanned instanceof List<?> l && !l.isEmpty()) {
            redis.opsForSet().remove(R_UNBAN + server, l.stream().map(String::valueOf).toArray());
        }
    }

    public Map<String, Object> adminView() {
        List<Map<String, Object>> list = new ArrayList<>();
        String version = String.valueOf(agentConfig("-").get("version"));
        for (String server : servers()) {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("server", server);
            String raw = redis.opsForValue().get(R_STATUS + server);
            if (raw != null) {
                try {
                    @SuppressWarnings("unchecked")
                    Map<String, Object> st = json.readValue(raw, Map.class);
                    row.putAll(st);
                    Object at = st.get("receivedAt");
                    if (at instanceof Number n) {
                        row.put("ageSeconds", (System.currentTimeMillis() - n.longValue()) / 1000);
                    }
                    row.put("upToDate", version.equals(String.valueOf(st.get("appliedVersion"))));
                } catch (Exception ignored) {
                }
            }
            Set<String> pending = redis.opsForSet().members(R_UNBAN + server);
            row.put("pendingUnban", pending == null ? List.of() : new ArrayList<>(pending));
            list.add(row);
        }
        Map<String, Object> res = new LinkedHashMap<>();
        res.put("config", config());
        res.put("ignoreip", ignoreIps());
        res.put("version", version);
        res.put("servers", list);
        return res;
    }

    public void saveConfig(Map<String, Object> req) {
        if (req.containsKey("enabled")) {
            systemConfigService.setBoolean(K_ENABLED, Boolean.TRUE.equals(req.get("enabled")), "SSH 防爆破总开关");
        }
        putInt(req, "maxretry", K_MAXRETRY, 3, 20, "SSH 防爆破：窗口内密码错几次封");
        putInt(req, "findtimeMinutes", K_FINDTIME, 1, 1440, "SSH 防爆破：计数窗口（分钟）");
        putInt(req, "bantimeMinutes", K_BANTIME, 1, 43200, "SSH 防爆破：封多久（分钟）");
        if (req.containsKey("recidiveEnabled")) {
            systemConfigService.setBoolean(K_REC_ENABLED, Boolean.TRUE.equals(req.get("recidiveEnabled")), "SSH 防爆破：反复被封加重");
        }
        putInt(req, "recidiveTimes", K_REC_TIMES, 2, 20, "SSH 防爆破：一天内被封几次算反复");
        putInt(req, "recidiveBantimeDays", K_REC_DAYS, 1, 90, "SSH 防爆破：反复被封封几天");
        if (req.containsKey("extraIgnoreIps")) {
            Object v = req.get("extraIgnoreIps");
            List<String> ips = v instanceof List<?> l ? l.stream().map(String::valueOf).toList() : splitIps(String.valueOf(v));
            for (String ip : ips) {
                if (!IP_OR_CIDR.matcher(ip).matches()) {
                    throw new IllegalArgumentException("白名单格式不对: " + ip);
                }
            }
            systemConfigService.set(K_IGNORE, String.join(",", new LinkedHashSet<>(ips)), "SSH 防爆破白名单（服务器自己的 IP 自动加，不用填）");
        }
    }

    /** server 为空 / all = 所有服务器 */
    public int requestUnban(String server, String ip) {
        if (ip == null || !IP_OR_CIDR.matcher(ip.trim()).matches()) {
            throw new IllegalArgumentException("IP 格式不对");
        }
        List<String> targets = (server == null || server.isBlank() || "all".equals(server)) ? servers() : List.of(server.trim());
        for (String s : targets) {
            redis.opsForSet().add(R_UNBAN + s, ip.trim());
            redis.expire(R_UNBAN + s, 1, TimeUnit.DAYS);
        }
        return targets.size();
    }

    public boolean tokenOk(String token) {
        String expected = systemConfigService.get(K_TOKEN, "");
        if (expected == null || expected.isBlank() || token == null) {
            return false;
        }
        return MessageDigest.isEqual(expected.trim().getBytes(StandardCharsets.UTF_8), token.trim().getBytes(StandardCharsets.UTF_8));
    }

    public boolean isKnownServer(String server) {
        return server != null && servers().contains(server.trim());
    }

    private void putInt(Map<String, Object> req, String field, String key, int min, int max, String desc) {
        if (!req.containsKey(field)) {
            return;
        }
        int v = ((Number) req.get(field)).intValue();
        if (v < min || v > max) {
            throw new IllegalArgumentException(field + " 范围 " + min + "-" + max);
        }
        systemConfigService.setInt(key, v, desc);
    }

    private static List<String> splitIps(String raw) {
        List<String> out = new ArrayList<>();
        if (raw == null) {
            return out;
        }
        for (String s : raw.split("[,\\s]+")) {
            if (!s.isBlank()) {
                out.add(s.trim());
            }
        }
        return out;
    }

    private static String sha1(String s) {
        try {
            byte[] d = MessageDigest.getInstance("SHA-1").digest(s.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < 6; i++) {
                sb.append(String.format("%02x", d[i]));
            }
            return sb.toString();
        } catch (Exception e) {
            return "-";
        }
    }
}
