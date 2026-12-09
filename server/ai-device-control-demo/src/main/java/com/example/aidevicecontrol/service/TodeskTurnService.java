package com.example.aidevicecontrol.service;

import org.springframework.stereotype.Service;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * PC 远程控制的中转（TURN）账号：按次发、有时效，不把固定账号密码下发给客户端。
 *
 * <p>ToDesk 节点上的 coturn 配 {@code use-auth-secret} + {@code static-auth-secret=<密钥>}（标准的 TURN REST 方式）：
 * 用户名 = {@code 到期时间戳:任意标识}，密码 = {@code base64(HMAC-SHA1(密钥, 用户名))}，coturn 自己能验，不用回调后端。
 * 密钥存在 system_config（{@link #KEY_SECRET}），第一次用到时随机生成；总后台能看到，装节点时填给安装脚本。
 * 密钥 / 账号密码都不写日志。</p>
 */
@Service
public class TodeskTurnService {

    public static final String KEY_SECRET = "todesk.turn.secret";
    public static final int PORT = 3478;
    /** 一次发的账号多久有效：够一场远程控制用（中途重连用的还是这一个） */
    static final long TTL_SECONDS = 12 * 3600;

    private final SystemConfigService systemConfigService;
    private final SecureRandom random = new SecureRandom();

    public TodeskTurnService(SystemConfigService systemConfigService) {
        this.systemConfigService = systemConfigService;
    }

    /** 中转密钥；还没有就生成一个（64 位十六进制） */
    public synchronized String secret() {
        String s = systemConfigService.get(KEY_SECRET, null);
        if (s != null && !s.isBlank()) return s.trim();
        byte[] b = new byte[32];
        random.nextBytes(b);
        StringBuilder hex = new StringBuilder(64);
        for (byte x : b) hex.append(String.format("%02x", x));
        systemConfigService.set(KEY_SECRET, hex.toString(), "PC 远程控制中转（coturn static-auth-secret），装 ToDesk 节点时用");
        System.out.println("🖥️ [远程控制] 已生成中转密钥（system_config " + KEY_SECRET + "）");
        return hex.toString();
    }

    /** 给一台节点发一份中转账号：{urls: [turn:host:3478?transport=udp, …tcp], username, credential} */
    public Map<String, Object> turnServer(String host, String tag) {
        String user = (System.currentTimeMillis() / 1000 + TTL_SECONDS) + ":" + (tag == null ? "rc" : tag);
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("urls", List.of("turn:" + host + ":" + PORT + "?transport=udp", "turn:" + host + ":" + PORT + "?transport=tcp"));
        m.put("username", user);
        m.put("credential", credential(secret(), user));
        return m;
    }

    /** base64(HMAC-SHA1(密钥, 用户名)) —— coturn use-auth-secret 的算法 */
    public static String credential(String secret, String username) {
        try {
            Mac mac = Mac.getInstance("HmacSHA1");
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA1"));
            return Base64.getEncoder().encodeToString(mac.doFinal(username.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) {
            throw new IllegalStateException("HMAC-SHA1 不可用", e);
        }
    }
}
