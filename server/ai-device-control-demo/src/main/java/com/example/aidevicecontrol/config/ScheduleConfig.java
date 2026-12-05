package com.example.aidevicecontrol.config;

import com.example.aidevicecontrol.service.ActivationService;
import com.example.aidevicecontrol.service.OtgTrialService;
import com.example.aidevicecontrol.service.TrialTimeService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;

/**
 * 定时任务配置
 */
@Configuration
@EnableScheduling
public class ScheduleConfig {
    
    private static final Logger logger = LoggerFactory.getLogger(ScheduleConfig.class);
    
    @Autowired
    private TrialTimeService trialTimeService;
    
    @Autowired
    private ActivationService activationService;
    
    @Autowired
    private OtgTrialService otgTrialService;
    
    /**
     * 每天0点重置所有用户的每日试用（主版 + OTG，各自独立计数）
     * cron: 秒 分 时 日 月 周
     */
    @Scheduled(cron = "0 0 0 * * ?")
    public void resetDailyTrials() {
        logger.info("开始执行每日试用重置任务...");
        try {
            int count = trialTimeService.resetAllDailyTrials();
            logger.info("每日试用重置任务完成，重置了 {} 个用户", count);
        } catch (Exception e) {
            logger.error("每日试用重置任务失败", e);
        }
        // ⭐ §57.9：OTG 每日免费试用同点重置（独立计数列 otg_trial_*）
        try {
            int count = otgTrialService.resetAllDailyTrials();
            logger.info("OTG每日试用重置任务完成，重置了 {} 个用户", count);
        } catch (Exception e) {
            logger.error("OTG每日试用重置任务失败", e);
        }
    }
    
    /**
     * 每小时标记过期的激活码
     */
    @Scheduled(cron = "0 0 * * * ?")
    public void markExpiredActivationCodes() {
        logger.info("开始标记过期激活码...");
        try {
            int count = activationService.markExpiredCodes();
            if (count > 0) {
                logger.info("标记了 {} 个过期的激活码", count);
            }
        } catch (Exception e) {
            logger.error("标记过期激活码任务失败", e);
        }
    }
}

