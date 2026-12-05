package com.example.aidevicecontrol.scheduler;

import com.example.aidevicecontrol.entity.User;
import com.example.aidevicecontrol.enums.MembershipType;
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
 * 会员过期自动清理定时任务
 * 到期会员自动变成普通用户
 */
@Component
public class MemberExpireScheduler {

    private static final Logger logger = LoggerFactory.getLogger(MemberExpireScheduler.class);

    @Autowired
    private UserRepository userRepository;

    /**
     * 每小时检查一次过期会员
     * 也可以改成每天凌晨执行：@Scheduled(cron = "0 0 0 * * ?")
     */
    @Scheduled(fixedRate = 3600000)  // 每小时执行一次
    @Transactional
    public void cleanExpiredMembers() {
        logger.info("🔄 开始检查过期会员...");
        
        LocalDateTime now = LocalDateTime.now();
        
        // 查找已激活但已过期的用户
        List<User> expiredUsers = userRepository.findExpiredMembers(now);
        
        if (expiredUsers.isEmpty()) {
            logger.info("✅ 没有过期会员需要处理");
            return;
        }
        
        int count = 0;
        for (User user : expiredUsers) {
            try {
                // 记录日志
                logger.info("🔴 会员过期：用户={}, 昵称={}, 原等级={}, 到期时间={}", 
                        user.getUsername(), 
                        user.getNickname(),
                        user.getActivationLevelName(),
                        user.getActivationExpireAt());
                
                // 清除会员信息，变成普通用户
                user.setMembershipType(MembershipType.TRIAL);
                user.setActivationLevel(null);
                user.setActivated(0);
                user.setActivationTime(null);
                user.setActivationExpireAt(null);
                user.setActivationCodeId(null);
                user.setMembershipStartTime(null);
                user.setMembershipEndTime(null);
                
                userRepository.save(user);
                count++;
                
            } catch (Exception e) {
                logger.error("❌ 处理过期会员失败：用户={}, 错误={}", user.getUsername(), e.getMessage());
            }
        }
        
        logger.info("✅ 过期会员处理完成，共清理 {} 个用户", count);
    }
}
