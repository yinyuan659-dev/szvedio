package com.example.aidevicecontrol.service;

import com.example.aidevicecontrol.repository.UserRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;

/**
 * 账号指定节点到期清理：登录分配本来就跳过已到期的指定，这里定时把到期的删掉，列表里不再显示，
 * 也免得到期后改到期时间又「复活」旧节点。
 */
@Component
public class NodeAssignExpiryJob {

    @Autowired private UserRepository userRepository;
    @Autowired private SrtNodeService srtNodeService;

    @Scheduled(fixedDelay = 5 * 60 * 1000L, initialDelay = 60 * 1000L)
    public void clearExpired() {
        try {
            int srs = userRepository.clearExpiredStreamIpAssignments(LocalDateTime.now());
            int srt = srtNodeService.clearExpiredAssignments();
            if (srs > 0 || srt > 0) {
                System.out.println("⏰ [指定节点到期] SRS " + srs + " 个、SRT " + srt + " 个账号回到自动分配");
            }
        } catch (Exception e) {
            System.err.println("⚠️ [指定节点到期] 清理失败: " + e.getMessage());
        }
    }
}
