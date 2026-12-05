package com.example.aidevicecontrol.service;

import com.example.aidevicecontrol.entity.Admin;
import com.example.aidevicecontrol.repository.AdminRepository;
import com.example.aidevicecontrol.repository.AgentRepository;
import com.example.aidevicecontrol.repository.ActivationCodeRepository;
import com.example.aidevicecontrol.repository.ActivationLogRepository;
import com.example.aidevicecontrol.repository.UserRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

/**
 * 管理员服务
 */
@Service
public class AdminService {
    
    private static final Logger logger = LoggerFactory.getLogger(AdminService.class);
    
    @Autowired
    private AdminRepository adminRepository;
    
    @Autowired
    private AgentRepository agentRepository;
    
    @Autowired
    private ActivationCodeRepository activationCodeRepository;
    
    @Autowired
    private ActivationLogRepository activationLogRepository;
    
    @Autowired
    private UserRepository userRepository;
    
    @Autowired
    private PasswordEncoder passwordEncoder;
    
    /**
     * 初始化默认管理员（如果不存在）
     * 注意：默认密码已改为强密码，请运行 GenerateAdminPassword.java 生成新密码
     */
    @Transactional
    public void initDefaultAdmin() {
        // 只在一个管理员都没有时才建；按用户名判断的话，admin 改名后每次重启都会冒出一个默认密码的 admin
        if (adminRepository.count() == 0) {
            Admin admin = new Admin();
            admin.setUsername("admin");
            // 默认密码：Kx9#mP2$vL8q (12位强密码，已加密)
            // 如需修改，请运行 GenerateAdminPassword.java 生成新密码
            admin.setPassword("$2a$10$N9qo8uLOickgx2ZMRZoMyeIjZAgcfl7p92ldGxad68LJZdL17lhWy");
            admin.setNickname("超级管理员");
            admin.setRole(1);
            admin.setStatus(1);
            adminRepository.save(admin);
            logger.info("创建默认管理员账号: admin");
            logger.warn("⚠️ 默认管理员密码: Kx9#mP2$vL8q - 请首次登录后立即修改密码！");
        }
    }
    
    /**
     * 管理员登录验证
     */
    public Optional<Admin> authenticate(String username, String password) {
        Optional<Admin> adminOpt = adminRepository.findByUsername(username);
        if (adminOpt.isPresent()) {
            Admin admin = adminOpt.get();
            if (admin.getStatus() != 1) {
                throw new RuntimeException("账号已被禁用");
            }
            if (passwordEncoder.matches(password, admin.getPassword())) {
                // 更新最后登录时间
                admin.setLastLoginAt(LocalDateTime.now());
                adminRepository.save(admin);
                return Optional.of(admin);
            }
        }
        return Optional.empty();
    }
    
    /**
     * 创建管理员
     */
    @Transactional
    public Admin createAdmin(String username, String password, String nickname, Integer role) {
        if (adminRepository.existsByUsername(username)) {
            throw new RuntimeException("用户名已存在");
        }
        
        Admin admin = new Admin();
        admin.setUsername(username);
        admin.setPassword(passwordEncoder.encode(password));
        admin.setNickname(nickname);
        admin.setRole(role != null ? role : 2);  // 默认普通管理员
        admin.setStatus(1);
        
        adminRepository.save(admin);
        logger.info("创建管理员: {}", username);
        
        return admin;
    }
    
    /**
     * 修改密码
     */
    @Transactional
    public void changePassword(Long adminId, String oldPassword, String newPassword) {
        Admin admin = adminRepository.findById(adminId)
                .orElseThrow(() -> new RuntimeException("管理员不存在"));
        
        if (!passwordEncoder.matches(oldPassword, admin.getPassword())) {
            throw new RuntimeException("原密码错误");
        }
        
        admin.setPassword(passwordEncoder.encode(newPassword));
        adminRepository.save(admin);
    }
    
    /**
     * 获取仪表盘统计数据
     */
    public Map<String, Object> getDashboardStats() {
        Map<String, Object> stats = new HashMap<>();
        
        // 代理统计
        stats.put("totalAgents", agentRepository.count());
        stats.put("activeAgents", agentRepository.countActive());
        
        // 用户统计
        stats.put("totalUsers", userRepository.count());
        
        // iOS用户统计
        stats.put("iosTotal", userRepository.countIosUsers());
        stats.put("iosActivated", userRepository.countIosActivatedUsers());
        stats.put("iosInactive", userRepository.countIosInactiveUsers());
        
        // iOS各等级激活数量
        stats.put("iosLevel1", userRepository.countIosActivatedUsersByLevel(1));  // 标清
        stats.put("iosLevel2", userRepository.countIosActivatedUsersByLevel(2));  // 高清
        stats.put("iosLevel3", userRepository.countIosActivatedUsersByLevel(3));  // 超清
        stats.put("iosLevel4", userRepository.countIosActivatedUsersByLevel(4));  // 4K
        stats.put("iosLevel5", userRepository.countIosActivatedUsersByLevel(5));  // 第 5 级（超超高帧）
        stats.put("level5Name", com.example.aidevicecontrol.util.LevelNames.level5());
        
        // 激活码统计
        stats.put("unusedCodes", activationCodeRepository.countByAgentIdAndStatus(null, 0));
        stats.put("usedCodes", activationCodeRepository.countByAgentIdAndStatus(null, 1));
        stats.put("totalCodes", activationCodeRepository.count());
        
        // 激活统计
        stats.put("totalActivations", activationLogRepository.countSuccess());
        
        // 今日统计
        LocalDateTime todayStart = LocalDateTime.now().toLocalDate().atStartOfDay();
        LocalDateTime todayEnd = todayStart.plusDays(1);
        stats.put("todayActivations", activationLogRepository.countSuccessBetween(todayStart, todayEnd));
        
        return stats;
    }
}

