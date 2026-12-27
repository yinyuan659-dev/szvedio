package com.example.aidevicecontrol.service;

import com.example.aidevicecontrol.entity.User;
import com.example.aidevicecontrol.repository.DeviceConfigRepository;
import com.example.aidevicecontrol.repository.ThinRemoteConfigRepository;
import com.example.aidevicecontrol.util.DevicePlatform;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.List;

/**
 * 计算器（jfh2）换设备号前缀：老版本 androidcs + 哈希（和 jfhcs 分不开），新版 androidjfq + 同一哈希。
 * 老账号第一次用新版登录时，把库里的老号整体换成新号，会员、PC 绑定、镜头参数、芯片密钥都不丢。
 *
 * 和 SrtDeviceIdMigration 不一样的地方：密码和芯片都验过才换，不能只凭一个设备号就触发；
 * 新旧两个号登录时都当同一台手机，所以换号失败、或者换完又装回老版本，都照样能登录。
 */
@Service
public class JfqDeviceIdMigration {

    private static final Logger logger = LoggerFactory.getLogger(JfqDeviceIdMigration.class);

    // 这几张表的 device_id 没有索引：先查出 id 再按主键改，免得整表加锁。
    // users 里绑定了这台手机的 PC 账号也存着它的设备号，一起换
    private static final String[][] BY_ID = {{"users", "device_id"}, {"device_binding", "device_id"}};
    private static final String[][] EXTRA_BY_ID = {{"referral_relation", "referee_device_id"}, {"membership_orders", "device_id"}};
    private static final String[] EXTRA_INDEXED = {"device_upload_config", "device_clipboard_text", "device_screenshot"};

    private static final String[] KEY_PREFIXES = {"device:pubkey:", "device:pubkey:level:"};

    @Autowired private JdbcTemplate jdbcTemplate;
    @Autowired private RedisTemplate<String, String> redisTemplate;
    @Autowired private PlatformTransactionManager transactionManager;
    @Autowired private ThinRemoteConfigRepository thinConfigRepository;
    @Autowired private DeviceConfigRepository deviceConfigRepository;

    private static boolean twins(User user, String clientDeviceId) {
        String bound = user.getDeviceId();
        return bound != null && !bound.isBlank() && clientDeviceId != null
                && !bound.trim().equals(clientDeviceId.trim()) && DevicePlatform.sameDevice(bound, clientDeviceId);
    }

    /**
     * 芯片验证之前调用：账号绑的是这台手机的另一个号时，先把登记过的公钥抄过来，
     * 否则换个前缀就成了「没登记过」，谁的密钥都会被认领，芯片验证等于没有。
     */
    public void prepareKeys(User user, String clientDeviceId) {
        if (!twins(user, clientDeviceId)) return;
        String from = user.getDeviceId().trim(), to = clientDeviceId.trim();
        for (String p : KEY_PREFIXES) {
            try {
                String v = redisTemplate.opsForValue().get(p + from);
                if (v != null) redisTemplate.opsForValue().setIfAbsent(p + to, v);
            } catch (Exception e) {
                logger.warn("[计算器换设备号] redis {} 跳过: {}", p, e.getMessage());
            }
        }
    }

    /**
     * 密码、芯片都验过之后调用，返回这次登录该用的设备号：
     * 新版 + 老号 → 换成新号；换号失败、或老版本 + 已经换过的号 → 沿用账号现在绑的号；其它情况原样返回。
     */
    public String settle(User user, String clientDeviceId) {
        if (!twins(user, clientDeviceId)) return clientDeviceId;
        String from = user.getDeviceId().trim(), to = clientDeviceId.trim();
        if (!DevicePlatform.isJfq(to)) return user.getDeviceId();
        try {
            String moved = new TransactionTemplate(transactionManager).execute(status -> moveById(BY_ID, from, to));
            user.setDeviceId(to);
            logger.info("[计算器换设备号] {} -> {} ({})", from, to, moved);
        } catch (Exception e) {
            logger.error("[计算器换设备号] 失败，这次沿用老号 {} -> {}: {}", from, to, e.getMessage());
            return user.getDeviceId();
        }
        moveExtras(from, to);
        return to;
    }

    private String moveById(String[][] tables, String from, String to) {
        StringBuilder sb = new StringBuilder();
        for (String[] t : tables) {
            List<Long> ids = jdbcTemplate.queryForList(
                    "SELECT id FROM " + t[0] + " WHERE " + t[1] + " = ?", Long.class, from);
            for (Long id : ids) jdbcTemplate.update("UPDATE " + t[0] + " SET " + t[1] + " = ? WHERE id = ?", to, id);
            sb.append(t[0]).append('=').append(ids.size()).append(' ');
        }
        return sb.toString().trim();
    }

    /** 记录类数据和镜头参数：哪一样没搬成都不影响登录 */
    private void moveExtras(String from, String to) {
        for (String[] t : EXTRA_BY_ID) attempt(t[0], () -> moveById(new String[][]{t}, from, to));
        for (String t : EXTRA_INDEXED) {
            attempt(t, () -> jdbcTemplate.update("UPDATE " + t + " SET device_id = ? WHERE device_id = ?", to, from));
        }
        attempt("thin_remote_configs", () -> {
            if (thinConfigRepository.findByDeviceId(to).isPresent()) return;
            thinConfigRepository.findByDeviceId(from).ifPresent(c -> {
                c.setDeviceId(to);
                thinConfigRepository.save(c);
            });
            redisTemplate.delete("thin_config:" + from);
            redisTemplate.delete("thin_config:" + to);
        });
        attempt("device_configs", () -> {
            if (deviceConfigRepository.existsByDeviceId(to)) return;
            deviceConfigRepository.findByDeviceId(from).ifPresent(c -> {
                c.setDeviceId(to);
                deviceConfigRepository.save(c);
            });
            redisTemplate.delete("device_config:" + from);
            redisTemplate.delete("device_config:" + to);
        });
    }

    private void attempt(String what, Runnable r) {
        try {
            r.run();
        } catch (Exception e) {
            logger.warn("[计算器换设备号] {} 没搬成: {}", what, e.getMessage());
        }
    }
}
