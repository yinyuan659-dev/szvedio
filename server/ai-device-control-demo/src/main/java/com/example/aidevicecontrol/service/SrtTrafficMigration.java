package com.example.aidevicecontrol.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 积分 → 流量（MB）一次性折算：老积分 1 分 = 1 分钟 2K，按 2K 档每小时消耗换算（默认 4.5GB/小时 → 1 分 = 76.8MB）。
 * users.points、agents.points 和 points_logs 的 amount / balance_after 一起换，流水和余额口径一致。
 * 做完写 system_config {@code srt.traffic.migrated}，之后启动不再执行。
 */
@Service
public class SrtTrafficMigration {

    private static final Logger logger = LoggerFactory.getLogger(SrtTrafficMigration.class);
    private static final String DONE_KEY = "srt.traffic.migrated";

    @Autowired private JdbcTemplate jdbcTemplate;
    @Autowired private PlatformTransactionManager transactionManager;
    @Autowired private SystemConfigService systemConfigService;

    @EventListener(ApplicationReadyEvent.class)
    public void migrateOnce() {
        try {
            if (systemConfigService.get(DONE_KEY, null) != null) return;
            // 老积分 = 1 分钟 2K（当时 4.5GB/小时）= 76.8MB；10-23 起费率改了，这里固定用当时的口径
            final double f = 4.5 * SrtTrafficConfig.MB_PER_GB / 60.0;
            String summary = new TransactionTemplate(transactionManager).execute(status -> {
                int users = jdbcTemplate.update("UPDATE users SET points = ROUND(points * ?) WHERE points IS NOT NULL AND points <> 0", f);
                int agents = jdbcTemplate.update("UPDATE agents SET points = ROUND(points * ?) WHERE points IS NOT NULL AND points <> 0", f);
                int logs = jdbcTemplate.update("UPDATE points_logs SET amount = ROUND(amount * ?), balance_after = ROUND(balance_after * ?)", f, f);
                String s = "1积分=" + f + "MB users=" + users + " agents=" + agents + " logs=" + logs;
                systemConfigService.set(DONE_KEY, s, "积分已折算成流量(MB)，不要删（删了重启会再折算一次）");
                return s;
            });
            logger.info("[积分→流量] 折算完成: {}", summary);
        } catch (Exception e) {
            logger.error("[积分→流量] 折算失败（下次启动重试）: {}", e.getMessage());
        }
    }
}
