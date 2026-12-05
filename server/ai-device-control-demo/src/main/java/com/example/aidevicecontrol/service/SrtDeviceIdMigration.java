package com.example.aidevicecontrol.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * srtapp 设备号前缀迁移：新版 srtapp 设备号 = androidsrt + 哈希（总后台据此显示 Android-SRT），
 * 老版本是 android + 同一哈希。新版首次登录/注册时，把老设备号下的账号和关联数据整体改成新设备号，
 * 账号、积分、SRT全码、PC 绑定都不丢。只处理 androidsrt 前缀，其它设备号原样不动。
 */
@Service
public class SrtDeviceIdMigration {

    private static final Logger logger = LoggerFactory.getLogger(SrtDeviceIdMigration.class);

    public static final String SRT_PREFIX = "androidsrt";
    private static final String LEGACY_PREFIX = "android";

    // 设备号所在的表/列（users 必须在第一个：它决定要不要迁）
    private static final String[][] TABLES = {
            {"users", "device_id"},
            {"device_binding", "device_id"},
            {"referral_relation", "referee_device_id"},
            {"device_upload_config", "device_id"},
            {"device_clipboard_text", "device_id"},
            {"device_screenshot", "device_id"},
            {"membership_orders", "device_id"},
    };

    // 硬件公钥（DeviceKeyService）：一起搬过去，保持同一台手机的密钥认领不断
    private static final String[] REDIS_KEY_PREFIXES = {"device:pubkey:", "device:pubkey:level:"};

    @Autowired private JdbcTemplate jdbcTemplate;
    @Autowired private RedisTemplate<String, String> redisTemplate;

    public static boolean isSrtDeviceId(String deviceId) {
        return deviceId != null && deviceId.toLowerCase().startsWith(SRT_PREFIX);
    }

    /** 登录/注册入口调用；没有可迁的老数据时什么都不做。失败只记日志，不影响登录。 */
    @Transactional
    public void migrateIfNeeded(String deviceId) {
        if (!isSrtDeviceId(deviceId)) return;
        String dev = deviceId.trim();
        String legacy = LEGACY_PREFIX + dev.substring(SRT_PREFIX.length());
        try {
            Integer already = jdbcTemplate.queryForObject(
                    "SELECT COUNT(*) FROM users WHERE device_id = ?", Integer.class, dev);
            if (already != null && already > 0) return;   // 已迁过 / 新装直接用新前缀注册的

            int users = jdbcTemplate.update("UPDATE users SET device_id = ? WHERE device_id = ?", dev, legacy);
            if (users == 0) return;
            StringBuilder sb = new StringBuilder("users=" + users);
            for (int i = 1; i < TABLES.length; i++) {
                String t = TABLES[i][0], c = TABLES[i][1];
                try {
                    int n = jdbcTemplate.update("UPDATE " + t + " SET " + c + " = ? WHERE " + c + " = ?", dev, legacy);
                    if (n > 0) sb.append(' ').append(t).append('=').append(n);
                } catch (Exception e) {
                    // 个别表可能不存在/有唯一约束冲突：跳过，不影响账号本身迁移
                    logger.warn("[srtapp设备号迁移] {} 跳过: {}", t, e.getMessage());
                }
            }
            for (String p : REDIS_KEY_PREFIXES) {
                try {
                    String v = redisTemplate.opsForValue().get(p + legacy);
                    if (v != null && redisTemplate.opsForValue().get(p + dev) == null) {
                        redisTemplate.opsForValue().set(p + dev, v);
                    }
                } catch (Exception e) {
                    logger.warn("[srtapp设备号迁移] redis {} 跳过: {}", p, e.getMessage());
                }
            }
            logger.info("[srtapp设备号迁移] {} -> {} ({})", legacy, dev, sb);
        } catch (Exception e) {
            logger.error("[srtapp设备号迁移] 失败 {} -> {}: {}", legacy, dev, e.getMessage());
        }
    }
}
