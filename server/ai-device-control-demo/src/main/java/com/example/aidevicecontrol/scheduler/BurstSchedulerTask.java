package com.example.aidevicecontrol.scheduler;

import com.example.aidevicecontrol.service.BurstService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * 爆发定时调度器
 * 每秒检查一次是否有需要触发的定时爆发任务（slot 余数匹配）
 */
@Component
public class BurstSchedulerTask {

    private static final Logger logger = LoggerFactory.getLogger(BurstSchedulerTask.class);

    @Autowired
    private BurstService burstService;

    /**
     * 每秒执行一次。每个任务按 slot=elapsedSec/intervalSec 余数匹配，
     * slot 跨越才触发，幂等，无追赶/无冷却/无自动重置。
     * 最小间隔由系统配置 shaper.min.interval 控制（默认10秒，最低1秒）。
     */
    @Scheduled(cron = "*/1 * * * * ?")
    public void checkAndTriggerBursts() {
        try {
            burstService.executeScheduledBursts();
        } catch (Exception e) {
            logger.error("定时爆发调度执行异常", e);
        }
    }
}
