package com.example.aidevicecontrol.service;

import com.example.aidevicecontrol.entity.User;
import com.example.aidevicecontrol.repository.UserRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.Map;

/**
 * 会员 / 全码状态变了以后，立刻推给手机和正在看这台手机的 PC。
 * 会员叠加的日试用开通 / 到期也走这里。
 * 移机以前只改库，PC 一直拿着移机前的 srtFull / 等级，所以还能切原画质。
 */
@Service
public class MembershipPushService {

    private static final Logger logger = LoggerFactory.getLogger(MembershipPushService.class);

    @Autowired private UserRepository userRepository;
    @Autowired private TrialTimeService trialTimeService;
    @Autowired private SrtPointsService srtPointsService;
    @Autowired private ThinConfigService thinConfigService;
    @Autowired private SimpMessagingTemplate messagingTemplate;

    /** 事务提交后再推，避免客户端按旧库状态刷新。 */
    public void pushAfterCommit(String usernameA, String usernameB) {
        Runnable task = () -> {
            pushNow(usernameA);
            pushNow(usernameB);
        };
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    task.run();
                }
            });
        } else {
            task.run();
        }
    }

    /** 会员叠加的日试用到期：清掉记录，推给手机和 PC 恢复原等级（还停在高档位的降到原等级能用的档） */
    @org.springframework.scheduling.annotation.Scheduled(fixedDelay = 30 * 1000L, initialDelay = 60 * 1000L)
    public void sweepExpiredTrialCards() {
        try {
            LocalDateTime now = LocalDateTime.now();
            for (User u : userRepository.findTrialFreeEnded(now)) {
                userRepository.dropTrialFreeLevel(u.getId(), now);
                if (userRepository.clearTrialFree(u.getId(), now) == 0) continue;
                logger.info("[日卡] {} 原画质日试用的时间用完，后面按普通日试用算，到 {}", u.getUsername(), u.getTrialCardExpireAt());
                pushNow(u.getUsername());
            }
            for (User u : userRepository.findExpiredTrialCards(now)) {
                if (userRepository.clearExpiredTrialCard(u.getId(), now) == 0) continue;
                logger.info("[日卡] {} 叠加的日试用到期，恢复原等级 {}（到期 {}）", u.getUsername(), u.getActivationLevel(), u.getActivationExpireAt());
                pushNow(u.getUsername());
            }
        } catch (Exception e) {
            logger.warn("[日卡] 叠加的日试用到期处理失败: {}", e.getMessage());
        }
    }

    public void pushNow(String username) {
        if (username == null || username.isBlank()) return;
        try {
            User user = userRepository.findByUsername(username).orElse(null);
            if (user == null || user.getDeviceId() == null || user.getDeviceId().isBlank()) return;
            String deviceId = user.getDeviceId();
            trialTimeService.invalidateActivationCache(username);

            Map<String, Object> trialInfo = null;
            try {
                trialInfo = trialTimeService.getTrialInfo(username);
            } catch (Exception te) {
                logger.warn("[会员推送] {} 读会员状态失败: {}", username, te.getMessage());
            }
            Map<String, Object> notification = new HashMap<>();
            notification.put("type", "TryDisconnect");
            notification.put("deviceId", deviceId);
            notification.put("username", username);
            notification.put("timestamp", LocalDateTime.now().toString());
            notification.put("shouldDisconnect", false);
            if (trialInfo != null) {
                notification.put("trialRequired", trialInfo.get("trialRequired"));
                notification.put("activated", trialInfo.getOrDefault("activated", false));
                notification.put("activationLevel", trialInfo.get("activationLevel"));
                notification.put("activationLevelName", trialInfo.get("activationLevelName"));
                notification.put("qualityAccess", trialInfo.get("qualityAccess"));
                notification.put("isDailyTrial", trialInfo.getOrDefault("isDailyTrial", false));
                notification.put("activationExpireAt", trialInfo.get("activationExpireAt"));
                notification.put("activationRemainingSeconds", trialInfo.get("activationRemainingSeconds"));
                notification.put("trialEnded", trialInfo.getOrDefault("trialEnded", false));
            }
            boolean srtFull = srtPointsService.isSrtFullUsable(user);
            notification.put("srtFull", srtFull);
            notification.put("srtLv5", user.getActivated() != null && user.getActivated() == 1
                    && user.getActivationLevel() != null && user.getActivationLevel() >= 5
                    && user.isActivationValid());
            notification.put("srtTrafficMb", srtPointsService.remainingMb(user));
            notification.put("srtPoints", srtPointsService.remainingMb(user));

            messagingTemplate.convertAndSend("/topic/device/" + deviceId + "/config", notification);
            thinConfigService.downgradeIfNeeded(deviceId, "会员/原画质已变更");
            logger.info("[会员推送] {} deviceId={} activated={} srtFull={}",
                    username, deviceId, notification.get("activated"), srtFull);
        } catch (Exception e) {
            logger.warn("[会员推送] {} 失败: {}", username, e.getMessage());
        }
    }
}
