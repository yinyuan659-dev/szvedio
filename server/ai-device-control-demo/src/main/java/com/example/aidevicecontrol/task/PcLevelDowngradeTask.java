package com.example.aidevicecontrol.task;

import com.example.aidevicecontrol.entity.PcActivationLog;
import com.example.aidevicecontrol.entity.User;
import com.example.aidevicecontrol.repository.PcActivationLogRepository;
import com.example.aidevicecontrol.repository.UserRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;

/**
 * PC端等级降级定时任务
 * 
 * 等级逻辑：
 * - PC端用户注册后默认是至尊版（等级2），有效期1个月
 * - 至尊版到期后自动降为豪华版（等级1）
 * - 豪华版到期后仍然是豪华版（不再降级）
 */
@Component
public class PcLevelDowngradeTask {
    
    private static final Logger logger = LoggerFactory.getLogger(PcLevelDowngradeTask.class);
    
    @Autowired
    private UserRepository userRepository;
    
    @Autowired
    private PcActivationLogRepository pcActivationLogRepository;
    
    /**
     * 每天凌晨0点检查PC端用户等级降级
     * 至尊版到期 -> 豪华版
     */
    @Scheduled(cron = "0 0 0 * * ?")  // 每天凌晨0点执行
    @Transactional
    public void checkAndDowngrade() {
        logger.info("开始检查PC端用户等级降级...");
        
        LocalDateTime now = LocalDateTime.now();
        int downgradeCount = 0;
        
        // 直接查找至尊版已过期的PC端用户
        List<User> expiredSupremeUsers = userRepository.findPcSupremeExpiredUsers(now);
        
        for (User user : expiredSupremeUsers) {
            // 记录旧状态
            Integer oldLevel = user.getPcActivationLevel();
            LocalDateTime oldExpireAt = user.getPcActivationExpireAt();
            
            // 降级为豪华版（等级1），到期时间不变（保持过期状态）
            user.setPcActivationLevel(1);  // 豪华版
            // 注意：pcActivationExpireAt 保持不变，让用户知道什么时候过期的
            
            userRepository.save(user);
            
            // 记录降级日志
            PcActivationLog log = new PcActivationLog();
            log.setUserId(user.getId());
            log.setUsername(user.getUsername());
            log.setOperationType(PcActivationLog.OP_TYPE_SYSTEM_DOWNGRADE);  // 系统降级
            log.setOldLevel(oldLevel);
            log.setNewLevel(1);  // 豪华版
            log.setOldExpireAt(oldExpireAt);
            log.setNewExpireAt(oldExpireAt);  // 到期时间不变
            log.setOperator("SYSTEM");
            log.setRemark("至尊版到期自动降为豪华版");
            pcActivationLogRepository.save(log);
            
            downgradeCount++;
            logger.info("PC端用户等级降级: username={}, 至尊版->豪华版", user.getUsername());
        }
        
        logger.info("PC端用户等级降级检查完成，共降级 {} 个用户", downgradeCount);
    }
}
