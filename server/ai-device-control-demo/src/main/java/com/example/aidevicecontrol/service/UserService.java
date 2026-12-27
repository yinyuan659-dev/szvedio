package com.example.aidevicecontrol.service;

import com.example.aidevicecontrol.dto.*;
import com.example.aidevicecontrol.entity.DeviceBinding;
import com.example.aidevicecontrol.entity.User;
import com.example.aidevicecontrol.enums.MembershipType;
import com.example.aidevicecontrol.enums.UserStatus;
import com.example.aidevicecontrol.enums.UserType;
import com.example.aidevicecontrol.repository.*;
import com.example.aidevicecontrol.util.PermanentTokenUtil;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Random;

@Service
public class UserService {
    
    private static final Logger logger = LoggerFactory.getLogger(UserService.class);
    
    @Autowired
    private UserRepository userRepository;
    
    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private LoginGuardService loginGuardService;
    
    @Autowired
    private DeviceBindingRepository bindingRepository;
    
    @Autowired
    private DeviceConfigRepository deviceConfigRepository;
    
    @Autowired
    private ThinRemoteConfigRepository thinRemoteConfigRepository;
    
    @Autowired
    private MembershipOrderRepository membershipOrderRepository;
    
    @Autowired
    private ActivationLogRepository activationLogRepository;
    
    @Autowired
    private MemberChangeLogRepository memberChangeLogRepository;
    
    @Autowired
    private ActivationCodeRepository activationCodeRepository;

    @Autowired
    private PcActivationLogRepository pcActivationLogRepository;

    @Autowired
    private PcActivationCodeRepository pcActivationCodeRepository;

    @Autowired
    private SimpMessagingTemplate messagingTemplate;
    
    @Value("${account.delete.min-hours:2}")
    private int accountDeleteMinHours;  // 注销账号最小时间限制（小时）
    
    @Value("${app.trial.default-days:7}")
    private int defaultTrialDays;

    @Autowired
    private PermanentTokenUtil permanentTokenUtil;

    // ⭐ 第五十章：密码变更审计（只记日志，不参与任何判定）
    @Autowired
    private PasswordAuditService passwordAuditService;



    /**
     * 账号前8位唯一性长度常量
     */
    private static final int USERNAME_PREFIX_LENGTH = 8;
    
    /**
     * 检查账号是否存在（支持前8位匹配）
     * 1. 先精确匹配
     * 2. 如果输入长度 >= 8，尝试前8位前缀匹配
     */
    public boolean checkUsernameExists(String username) {
        if (username == null) {
            System.out.println("⚠️ checkUsernameExists: username is null");
            return false;
        }
        String trimmed = username.trim();
        
        // 精确匹配
        if (userRepository.existsByUsername(trimmed)) {
            return true;
        }
        
        // 前8位前缀匹配（输入可能是前8位缩写）
        if (trimmed.length() >= USERNAME_PREFIX_LENGTH) {
            String prefix = trimmed.substring(0, USERNAME_PREFIX_LENGTH);
            List<User> matched = userRepository.findByUsernameStartingWith(prefix);
            if (matched.size() == 1) {
                System.out.println("🔍 前8位匹配到账号: 输入=[" + trimmed + "], 匹配=[" + matched.get(0).getUsername() + "]");
                return true;
            }
        }
        
        System.out.println("⚠️ 账号不存在: [" + trimmed + "] (原始输入: [" + username + "], 长度: " + username.length() + ")");
        return false;
    }
    
    /**
     * 通过用户名查找用户（支持前8位匹配）
     * 1. 先精确匹配
     * 2. 如果找不到且输入长度 >= 8，尝试前8位前缀匹配（唯一匹配时返回）
     */
    public Optional<User> findByUsernameOrPrefix(String username) {
        if (username == null) return Optional.empty();
        String trimmed = username.trim();
        
        // 精确匹配
        Optional<User> exact = userRepository.findByUsername(trimmed);
        if (exact.isPresent()) {
            return exact;
        }
        
        // 前8位前缀匹配
        if (trimmed.length() >= USERNAME_PREFIX_LENGTH) {
            String prefix = trimmed.substring(0, USERNAME_PREFIX_LENGTH);
            List<User> matched = userRepository.findByUsernameStartingWith(prefix);
            if (matched.size() == 1) {
                System.out.println("🔍 前8位登录匹配: 输入=[" + trimmed + "], 匹配=[" + matched.get(0).getUsername() + "]");
                return Optional.of(matched.get(0));
            }
        }
        
        return Optional.empty();
    }
    
    /**
     * 检查注册时用户名前8位是否唯一（与所有已有账号的前8位不冲突）
     */
    public void validateUsernamePrefix(String username) {
        if (username == null || username.length() < USERNAME_PREFIX_LENGTH) {
            return; // 用户名不足8位则不做前缀校验
        }
        String prefix = username.substring(0, USERNAME_PREFIX_LENGTH);
        if (userRepository.existsByUsernameStartingWith(prefix)) {
            throw new RuntimeException("用户名前" + USERNAME_PREFIX_LENGTH + "位与已有账号冲突，请更换用户名");
        }
    }
    
    /**
     * 保存用户
     */
    public User saveUser(User user) {
        return userRepository.save(user);
    }
    
    /**
     * 获取用户资料
     */
    public UserProfileResponse getUserProfile(String username) {
        Optional<User> userOpt = userRepository.findByUsername(username);
        if (userOpt.isEmpty()) {
            throw new RuntimeException("用户不存在");
        }

        User user = userOpt.get();
        UserProfileResponse response = new UserProfileResponse();
        response.setUsername(user.getUsername());
        response.setNickname(user.getNickname());
        response.setAvatar(user.getAvatar());
        response.setUserType(user.getUserType().getDescription());
        response.setMembershipType(user.getMembershipType().getDescription());
        response.setStatus(user.getStatus().getDescription());
        response.setCreatedAt(user.getCreatedAt());

        return response;
    }

    /**
     * 更新用户资料（昵称和头像）
     */
    @Transactional
    public void updateUserProfile(String username, UserProfileRequest request) {
        Optional<User> userOpt = userRepository.findByUsername(username);
        if (userOpt.isEmpty()) {
            throw new RuntimeException("用户不存在");
        }

        User user = userOpt.get();

        // 更新昵称
        if (request.getNickname() != null) {
            user.setNickname(request.getNickname().trim());
        }

        // 更新头像
        if (request.getAvatar() != null) {
            user.setAvatar(request.getAvatar().trim());
        }

        userRepository.save(user);
    }

    /**
     * 修改密码
     * iOS设备端（VIP_VIEW）修改密码需要验证二级密码
     */
    @Transactional
    public void changePassword(String username, ChangePasswordRequest request) {
        Optional<User> userOpt = userRepository.findByUsername(username);
        if (userOpt.isEmpty()) {
            throw new RuntimeException("用户不存在");
        }

        User user = userOpt.get();
        
        // iOS设备端（VIP_VIEW）修改密码需要验证二级密码
        if (user.getUserType() == UserType.VIP_VIEW) {
            if (request.getSecondaryPassword() == null || request.getSecondaryPassword().isEmpty()) {
                throw new RuntimeException("iOS设备端修改密码需要提供二级密码");
            }
            if (!passwordEncoder.matches(request.getSecondaryPassword(), user.getSecondaryPassword())) {
                throw new RuntimeException("二级密码错误");
            }
        }

        // 验证原密码
        if (!passwordEncoder.matches(request.getOldPassword(), user.getPassword())) {
            throw new RuntimeException("原密码错误");
        }
        String policyErr = com.example.aidevicecontrol.util.PasswordPolicy.check(request.getNewPassword(), username);
        if (policyErr != null) {
            throw new RuntimeException(policyErr);
        }
        if (passwordEncoder.matches(request.getNewPassword(), user.getPassword())) {
            throw new RuntimeException("新密码不能和原密码相同");
        }

        // 更新密码（同步写明文，供后台展示 / 客户查询）
        String oldPlain = user.getPasswordPlain();
        user.setPassword(passwordEncoder.encode(request.getNewPassword()));
        user.setPasswordPlain(request.getNewPassword());
        userRepository.save(user);

        passwordAuditService.append(username, "登录密码",
                "本人改密 UserService.changePassword", username,
                oldPlain, request.getNewPassword());

        // 同时更新同设备的另一个账号密码（采集端和控制端共享密码）
        // ⚠️ 2026-07-23 严重 bug 修复：deviceId 为空时【绝不】联动。
        //   findByDeviceId 是派生查询，findByDeviceId(null) 会翻成 WHERE device_id IS NULL，
        //   命中【所有 device_id 为 NULL 的账号】(几乎是全部 PC 控制端账号)，
        //   把它们的登录密码全部覆盖成本次调用者的新密码 → 大面积账号被"改密码"锁死。
        //   控制端账号 device_id 恒为 null，只要有一个控制端调用改密码就会触发全站误伤。
        // ⚠️ §108.3 PC 控制端改密只改自己：一台手机可绑多台 PC，PC 的 device_id 指向最后绑定的手机，
        //   联动会把手机和其它 PC 的密码改成本 PC 的新密码 → 改密者可直接登录别人的账号。
        if (user.getUserType() == UserType.VIP_CONTROL) {
            return;
        }
        String sharedDeviceId = user.getDeviceId();
        // §110 无效设备号（全零等）被多个不相干客户共用，绝不联动
        if (sharedDeviceId != null && !sharedDeviceId.isEmpty()
                && !com.example.aidevicecontrol.util.BadDeviceIds.isBad(sharedDeviceId)) {
            List<User> deviceUsers = userRepository.findByDeviceId(sharedDeviceId);
            for (User deviceUser : deviceUsers) {
                if (!deviceUser.getUsername().equals(username)) {
                    String otherOldPlain = deviceUser.getPasswordPlain();
                    deviceUser.setPassword(passwordEncoder.encode(request.getNewPassword()));
                    deviceUser.setPasswordPlain(request.getNewPassword());
                    userRepository.save(deviceUser);
                    // 同设备的另一个账号被【联动】改密——这条最容易让人一头雾水，务必记下来
                    passwordAuditService.append(deviceUser.getUsername(), "登录密码",
                            "同设备联动 UserService.changePassword(deviceId=" + sharedDeviceId + ")",
                            username, otherOldPlain, request.getNewPassword());
                }
            }
        }
    }
    
    /**
     * 修改登录密码和二级密码（仅iOS设备端调用）
     * 需要验证原登录密码和原二级密码
     */
    @Transactional
    public void changeAllPasswords(String username, ChangeAllPasswordRequest request) {
        Optional<User> userOpt = userRepository.findByUsername(username);
        if (userOpt.isEmpty()) {
            throw new RuntimeException("用户不存在");
        }

        User user = userOpt.get();
        
        // 只允许设备端（VIP_VIEW / ANDROID_VIEW）使用此接口
        if (!user.getUserType().isDeviceType()) {
            throw new RuntimeException("此接口仅限设备端使用");
        }
        
        // 验证原登录密码
        if (!passwordEncoder.matches(request.getOldPassword(), user.getPassword())) {
            throw new RuntimeException("原登录密码错误");
        }
        
        // ⭐ 需求#2（2026-07-31）：改密不再强制输入管理密码（绑定码）——JWT + 原登录密码已足够。
        //   兼容老客户端：传了非空的原二级密码就照旧校验（传错仍要拦），没传/空则跳过。
        String oldSecondary = request.getOldSecondaryPassword();
        if (oldSecondary != null && !oldSecondary.isBlank()) {
            if (user.getSecondaryPassword() == null) {
                throw new RuntimeException("账号未设置二级密码");
            }
            if (!passwordEncoder.matches(oldSecondary, user.getSecondaryPassword())) {
                throw new RuntimeException("原二级密码错误");
            }
        }

        String policyErr = com.example.aidevicecontrol.util.PasswordPolicy.check(request.getNewPassword(), username);
        if (policyErr != null) {
            throw new RuntimeException(policyErr);
        }
        if (passwordEncoder.matches(request.getNewPassword(), user.getPassword())) {
            throw new RuntimeException("新密码不能和原密码相同");
        }
        // 管理密码没改（客户端照原值传回）时不卡弱密码，老账号的管理密码大量是默认值
        boolean secondaryChanged = user.getSecondaryPassword() == null
                || !passwordEncoder.matches(request.getNewSecondaryPassword(), user.getSecondaryPassword());
        if (secondaryChanged) {
            String secErr = com.example.aidevicecontrol.util.PasswordPolicy.check(request.getNewSecondaryPassword(), username);
            if (secErr != null) {
                throw new RuntimeException("管理密码：" + secErr);
            }
        }
        
        // 更新登录密码（加密 + 明文）
        String oldLoginPlain = user.getPasswordPlain();
        String oldSecPlain = user.getSecondaryPasswordPlain();
        user.setPassword(passwordEncoder.encode(request.getNewPassword()));
        user.setPasswordPlain(request.getNewPassword());
        
        // 更新二级密码（加密 + 明文）
        user.setSecondaryPassword(passwordEncoder.encode(request.getNewSecondaryPassword()));
        user.setSecondaryPasswordPlain(request.getNewSecondaryPassword());
        
        userRepository.save(user);

        passwordAuditService.append(username, "登录密码",
                "设备端自助改密 UserService.changeAllPasswords", username,
                oldLoginPlain, request.getNewPassword());
        passwordAuditService.append(username, "绑定码(二级密码)",
                "设备端自助改密 UserService.changeAllPasswords", username,
                oldSecPlain, request.getNewSecondaryPassword());
        
        // 不再通知 / 解绑已绑定的 PC（ACCOUNT_UPDATEPASSWORD 会让 PC 停流退登录）：11-04 攻击者用弱密码登录手机号后
        // 把密码改成原值，专门触发这一步，16 个手机号的绑定被批量解掉。要踢掉别的电脑由 PC 端解绑或总后台处理。
        logger.info("用户 {} 修改登录密码和二级密码成功（不解绑已绑定的 PC）", username);
    }

    /**
     * 注销账号（仅iOS端调用）
     * 只删除iOS账号及其相关数据，Windows端账号只解绑不删除
     * @param username 用户名
     * @param secondaryPassword 安全密码（二级密码）
     */
    @Transactional
    public void deleteAccount(String username, String secondaryPassword) {
        Optional<User> userOpt = userRepository.findByUsername(username);
        if (userOpt.isEmpty()) {
            throw new RuntimeException("用户不存在");
        }

        User user = userOpt.get();
        
        // 只允许设备端（VIP_VIEW / ANDROID_VIEW）账号注销
        if (!user.getUserType().isDeviceType()) {
            throw new RuntimeException("只有设备端账号才能执行注销操作");
        }
        
        // 验证安全密码（二级密码）
        if (user.getSecondaryPassword() == null) {
            throw new RuntimeException("账号未设置安全密码，无法注销");
        }
        if (!passwordEncoder.matches(secondaryPassword, user.getSecondaryPassword())) {
            throw new RuntimeException("安全密码错误");
        }
        
        // 检查注册时间限制
        LocalDateTime createdAt = user.getCreatedAt();
        if (createdAt != null) {
            LocalDateTime minDeleteTime = createdAt.plusHours(accountDeleteMinHours);
            if (LocalDateTime.now().isBefore(minDeleteTime)) {
                // 计算剩余时间
                long remainingMinutes = java.time.Duration.between(LocalDateTime.now(), minDeleteTime).toMinutes();
                long hours = remainingMinutes / 60;
                long minutes = remainingMinutes % 60;
                String timeMsg = hours > 0 ? hours + "小时" + (minutes > 0 ? minutes + "分钟" : "") : minutes + "分钟";
                throw new RuntimeException("注册后需等待" + accountDeleteMinHours + "小时才能注销账号，还需等待" + timeMsg);
            }
        }
        
        Long userId = user.getId();
        String deviceId = user.getDeviceId();
        
        logger.info("开始注销iOS账号: username={}, userId={}, deviceId={}", username, userId, deviceId);
        
        // 1. 处理绑定关系：解绑Windows端（不删除Windows账号）
        List<DeviceBinding> bindings = bindingRepository.findByDeviceUserId(userId);
        for (DeviceBinding binding : bindings) {
            // 获取控制端用户
            Optional<User> controlUserOpt = userRepository.findById(binding.getControlUserId());
            if (controlUserOpt.isPresent()) {
                User controlUser = controlUserOpt.get();
                // 清空控制端的deviceId
                controlUser.setDeviceId(null);
                userRepository.save(controlUser);
                logger.info("解绑Windows端: controlUsername={}", controlUser.getUsername());
                
                // 发送WebSocket通知给控制端
                notifyAccountCleared(deviceId, controlUser.getUsername(), binding.getId());
            }
            
            // 更新绑定状态为INACTIVE（解绑，不删除绑定记录）
            binding.setStatus("INACTIVE");
            binding.setDeviceVerified(false);
            binding.setControlVerified(false);
            binding.setBindCompleteTime(null);
            bindingRepository.save(binding);
        }
        logger.info("解绑完成，共解绑 {} 个Windows端", bindings.size());
        
        // 2. 删除激活日志
        activationLogRepository.deleteByUserId(userId);
        
        // 3. 删除会员变更日志
        memberChangeLogRepository.deleteByUserId(userId);
        
        // 4. 删除会员订单
        membershipOrderRepository.deleteByUserId(userId);
        if (deviceId != null) {
            membershipOrderRepository.deleteByDeviceId(deviceId);
        }
        
        // 5. 清除激活码中的用户关联（不删除激活码本身，只清除使用者信息）
        int clearedCodes = activationCodeRepository.clearUserReference(userId);
        if (clearedCodes > 0) {
            logger.info("清除了 {} 个激活码的用户关联", clearedCodes);
        }
        
        // 6. 删除设备配置
        if (deviceId != null) {
            try {
                deviceConfigRepository.deleteByDeviceId(deviceId);
                logger.info("删除设备配置: deviceId={}", deviceId);
            } catch (Exception e) {
                logger.warn("删除设备配置失败: deviceId={}, error={}", deviceId, e.getMessage());
            }
            
            try {
                thinRemoteConfigRepository.deleteByDeviceId(deviceId);
                logger.info("删除远程配置: deviceId={}", deviceId);
            } catch (Exception e) {
                logger.warn("删除远程配置失败: deviceId={}, error={}", deviceId, e.getMessage());
            }
        }
        
        // 7. 删除iOS用户记录
        userRepository.delete(user);
        
        logger.info("iOS账号注销完成: username={}", username);
    }

    /**
     * 系统内部注销账号（用于定时清理任务，不需要安全密码验证）
     * @param username 用户名
     */
    @Transactional
    public void deleteAccountBySystem(String username) {
        Optional<User> userOpt = userRepository.findByUsername(username);
        if (userOpt.isEmpty()) {
            throw new RuntimeException("用户不存在");
        }

        User user = userOpt.get();
        
        // 只允许设备端（VIP_VIEW / ANDROID_VIEW）账号注销
        if (!user.getUserType().isDeviceType()) {
            throw new RuntimeException("只有设备端账号才能执行注销操作");
        }
        
        // 系统调用不检查注册时间限制，不验证安全密码
        
        Long userId = user.getId();
        String deviceId = user.getDeviceId();
        
        logger.info("系统清理iOS账号: username={}, userId={}, deviceId={}", username, userId, deviceId);
        
        // 1. 处理绑定关系：解绑Windows端（不删除Windows账号）
        List<DeviceBinding> bindings = bindingRepository.findByDeviceUserId(userId);
        for (DeviceBinding binding : bindings) {
            Optional<User> controlUserOpt = userRepository.findById(binding.getControlUserId());
            if (controlUserOpt.isPresent()) {
                User controlUser = controlUserOpt.get();
                controlUser.setDeviceId(null);
                userRepository.save(controlUser);
                notifyAccountCleared(deviceId, controlUser.getUsername(), binding.getId());
            }
            binding.setStatus("INACTIVE");
            binding.setDeviceVerified(false);
            binding.setControlVerified(false);
            binding.setBindCompleteTime(null);
            bindingRepository.save(binding);
        }
        
        // 2. 删除激活日志
        activationLogRepository.deleteByUserId(userId);
        
        // 3. 删除会员变更日志
        memberChangeLogRepository.deleteByUserId(userId);
        
        // 4. 删除会员订单
        membershipOrderRepository.deleteByUserId(userId);
        if (deviceId != null) {
            membershipOrderRepository.deleteByDeviceId(deviceId);
        }
        
        // 5. 清除激活码中的用户关联
        activationCodeRepository.clearUserReference(userId);
        
        // 6. 删除设备配置
        if (deviceId != null) {
            try {
                deviceConfigRepository.deleteByDeviceId(deviceId);
            } catch (Exception e) {
                logger.warn("删除设备配置失败: {}", e.getMessage());
            }
            try {
                thinRemoteConfigRepository.deleteByDeviceId(deviceId);
            } catch (Exception e) {
                logger.warn("删除远程配置失败: {}", e.getMessage());
            }
        }
        
        // 7. 删除iOS用户记录
        userRepository.delete(user);

        logger.info("系统清理iOS账号完成: username={}", username);
    }

    /**
     * 系统删除PC端账号（管理员后台调用）
     * 清理逻辑：
     * 1. 删除所有绑定记录（device_binding 中 control_user_id = userId 的记录，iOS/Android账号本身不删除）
     * 2. 删除PC端激活日志
     * 3. 清除PC端激活码中的用户关联（激活码本身保留）
     * 4. 删除PC端用户记录
     */
    @Transactional
    public void deletePcAccountBySystem(String username) {
        Optional<User> userOpt = userRepository.findByUsername(username);
        if (userOpt.isEmpty()) {
            throw new RuntimeException("用户不存在");
        }

        User user = userOpt.get();

        if (user.getUserType() != UserType.VIP_CONTROL) {
            throw new RuntimeException("只能删除控制端（PC端）账号");
        }

        Long userId = user.getId();

        logger.info("系统删除PC端账号: username={}, userId={}", username, userId);

        // 0. 通知所有关联的 iOS/Android 设备端：绑定已解除（账号删除场景）
        try {
            List<DeviceBinding> bindings = bindingRepository.findByControlUserId(userId);
            for (DeviceBinding b : bindings) {
                String deviceId = b.getDeviceId();
                if (deviceId == null || deviceId.isEmpty()) {
                    continue;
                }
                try {
                    Map<String, Object> notification = new HashMap<>();
                    notification.put("type", "BINDING_DELETED");
                    notification.put("deviceId", deviceId);
                    notification.put("controlUsername", username);
                    notification.put("bindingId", b.getId());
                    notification.put("message", "控制端账号已删除，绑定已解除");
                    notification.put("timestamp", LocalDateTime.now().toString());
                    messagingTemplate.convertAndSend("/topic/device/" + deviceId + "/config", notification);
                    logger.info("删除PC账号-解绑通知已发送: deviceId={}, controlUsername={}", deviceId, username);
                } catch (Exception e) {
                    logger.warn("删除PC账号-通知设备端失败: deviceId={}, error={}", deviceId, e.getMessage());
                }
            }
        } catch (Exception e) {
            logger.warn("删除PC账号-遍历绑定通知失败: userId={}, error={}", userId, e.getMessage());
        }

        // 1. 删除所有绑定记录（iOS/Android设备账号本身不受影响，只是解除绑定关系）
        bindingRepository.deleteByControlUserId(userId);
        logger.info("已删除PC端所有绑定记录: controlUserId={}", userId);

        // 2. 删除PC端激活日志
        pcActivationLogRepository.deleteByUserId(userId);

        // 3. 清除PC端激活码中的用户关联（不删除激活码本身）
        pcActivationCodeRepository.clearUserReference(userId);

        // 4. 删除PC端用户记录
        userRepository.delete(user);

        logger.info("PC端账号删除完成: username={}", username);
    }

    /**
     * PC端自助删除控制账号（客户端登录页「账号管理」入口调用）
     * 通过登录密码校验身份后，删除该控制账号并解除其所有 iOS/Android 设备绑定。
     */
    @Transactional
    public void deletePcAccountSelfService(String username, String rawPassword) {
        User user = userRepository.findByUsername(username)
                .orElseThrow(() -> new RuntimeException("用户不存在"));

        if (user.getUserType() != UserType.VIP_CONTROL) {
            throw new RuntimeException("只能删除控制端（PC端）账号");
        }

        if (rawPassword == null || rawPassword.isEmpty()
                || !passwordEncoder.matches(rawPassword, user.getPassword())) {
            throw new RuntimeException("登录密码错误");
        }

        // 复用系统删除逻辑（已包含解绑通知 + 清理）
        deletePcAccountBySystem(username);
    }


    /**
     * 设备端注册（需要用户输入用户名、二级密码和密保问题）
     */
    @Transactional
    public Map<String, Object> registerDeviceUser(DeviceRegisterRequest request) {
        String username = request.getUsername();
        String deviceId = request.getDeviceId();
        
        // 验证用户名唯一性
        if (userRepository.findByUsername(username).isPresent()) {
            throw new RuntimeException("用户名已存在，请更换其他用户名");
        }
        
        // 验证用户名前8位唯一性（支持前8位登录）
        validateUsernamePrefix(username);
        
        // 验证昵称唯一性
        String nickname = request.getNickname();
        if (userRepository.existsByNickname(nickname)) {
            throw new RuntimeException("昵称已存在，请更换其他昵称");
        }
        
        // 检查设备是否已注册
        if (isDeviceRegistered(deviceId)) {
            throw new RuntimeException("该设备已注册过，每个设备只能注册一次");
        }
        
        // 加密密码和二级密码
        String encodedPassword = passwordEncoder.encode(request.getPassword());
        String encodedSecondaryPassword = passwordEncoder.encode(request.getSecondaryPassword());
        
        // 创建设备端用户（accountSuffix使用用户名）
        User user = new User(username, encodedPassword, UserType.VIP_VIEW, deviceId, username);
        user.setMembershipType(MembershipType.TRIAL);
        user.setStatus(UserStatus.ACTIVE);
        // §56.9 保存注册时上报的机型（Android 端可能走此通用接口注册；iOS 不传为 null）
        if (request.getDeviceModel() != null && !request.getDeviceModel().isEmpty()) {
            user.setDeviceModel(request.getDeviceModel().trim());
        }
        
        // 保存明文密码（用于后台查看）
        user.setPasswordPlain(request.getPassword());
        user.setSecondaryPasswordPlain(request.getSecondaryPassword());
        
        // 设置昵称
        user.setNickname(request.getNickname());
        
        // 设置二级密码
        user.setSecondaryPassword(encodedSecondaryPassword);
        
        // 设置密保问题和答案（加密存储答案）
        user.setSecurityQuestion1(request.getSecurityQuestion1());
        user.setSecurityAnswer1(passwordEncoder.encode(request.getSecurityAnswer1()));
        
        user.setSecurityQuestion2(request.getSecurityQuestion2());
        user.setSecurityAnswer2(passwordEncoder.encode(request.getSecurityAnswer2()));
        
        user.setSecurityQuestion3(request.getSecurityQuestion3());
        user.setSecurityAnswer3(passwordEncoder.encode(request.getSecurityAnswer3()));
        
        // 生成永久token
        String permanentToken = permanentTokenUtil.generatePermanentToken(deviceId);
        user.setPermanentToken(permanentToken);
        
        // 初始化试用期
        initTrialPeriod(user, defaultTrialDays);
        
        // 保存用户
        userRepository.save(user);
        
        Map<String, Object> response = new java.util.HashMap<>();
        response.put("username", username);
        response.put("deviceId", deviceId);
        response.put("userType", "设备端");
        response.put("permanentToken", permanentToken);
        response.put("message", "设备端注册成功");
        
        return response;
    }
    
    /**
     * iOS简化注册（设备号自动生成，不验证设备号）
     * 通过此接口注册的账户登录时只验证密码，不验证设备号
     */
    @Transactional
    public Map<String, Object> registerDeviceUserSimple(IosSimpleRegisterRequest request) {
        String username = request.getUsername();
        
        // 验证用户名唯一性
        if (userRepository.findByUsername(username).isPresent()) {
            throw new RuntimeException("用户名已存在，请更换其他用户名");
        }
        
        // 验证用户名前8位唯一性（支持前8位登录）
        validateUsernamePrefix(username);
        
        // 验证昵称唯一性
        String nickname = request.getNickname();
        if (userRepository.existsByNickname(nickname)) {
            throw new RuntimeException("昵称已存在，请更换其他昵称");
        }
        
        // 自动生成随机设备号（UUID格式）
        String deviceId = generateRandomDeviceId();
        
        // 确保设备号唯一（虽然UUID几乎不会重复，但为了安全起见）
        while (userRepository.existsByDeviceId(deviceId)) {
            deviceId = generateRandomDeviceId();
        }
        
        // 加密密码和二级密码
        String encodedPassword = passwordEncoder.encode(request.getPassword());
        String encodedSecondaryPassword = passwordEncoder.encode(request.getSecondaryPassword());
        
        // 创建设备端用户
        User user = new User(username, encodedPassword, UserType.VIP_VIEW, deviceId, username);
        user.setMembershipType(MembershipType.TRIAL);
        user.setStatus(UserStatus.ACTIVE);
        
        // 保存明文密码（用于后台查看）
        user.setPasswordPlain(request.getPassword());
        user.setSecondaryPasswordPlain(request.getSecondaryPassword());
        
        // 设置昵称
        user.setNickname(request.getNickname());
        
        // 设置二级密码
        user.setSecondaryPassword(encodedSecondaryPassword);
        
        // 设置默认密保问题和答案（答案默认为1、2、3）
        user.setSecurityQuestion1("默认问题1");
        user.setSecurityAnswer1(passwordEncoder.encode("1"));
        
        user.setSecurityQuestion2("默认问题2");
        user.setSecurityAnswer2(passwordEncoder.encode("2"));
        
        user.setSecurityQuestion3("默认问题3");
        user.setSecurityAnswer3(passwordEncoder.encode("3"));
        
        // 关键：设置不验证设备号（0=不验证）
        user.setVerifyDeviceId(0);
        
        // 生成永久token
        String permanentToken = permanentTokenUtil.generatePermanentToken(deviceId);
        user.setPermanentToken(permanentToken);
        
        // 初始化试用期
        initTrialPeriod(user, defaultTrialDays);
        
        // 保存用户
        userRepository.save(user);
        
        Map<String, Object> response = new java.util.HashMap<>();
        response.put("username", username);
        response.put("deviceId", deviceId);
        response.put("userType", "设备端");
        response.put("permanentToken", permanentToken);
        response.put("verifyDeviceId", 0);  // 表示不验证设备号
        response.put("message", "iOS简化注册成功，登录时无需验证设备号");
        
        return response;
    }
    
    /**
     * 生成随机设备号（UUID格式）
     */
    private String generateRandomDeviceId() {
        return java.util.UUID.randomUUID().toString().toUpperCase();
    }
    
    /**
     * Android设备端注册（需要用户输入用户名、设备ID、二级密码和密保问题）
     * 参数与iOS设备端注册相同，使用 DeviceRegisterRequest
     */
    @Transactional
    public Map<String, Object> registerAndroidUser(DeviceRegisterRequest request) {
        String username = request.getUsername();
        String deviceId = request.getDeviceId();
        
        // 验证用户名唯一性
        if (userRepository.findByUsername(username).isPresent()) {
            throw new RuntimeException("用户名已存在，请更换其他用户名");
        }
        
        // 验证用户名前8位唯一性（支持前8位登录）
        validateUsernamePrefix(username);
        
        // 验证昵称唯一性
        String nickname = request.getNickname();
        if (userRepository.existsByNickname(nickname)) {
            throw new RuntimeException("昵称已存在，请更换其他昵称");
        }
        
        // 检查设备是否已注册
        if (isDeviceRegistered(deviceId)) {
            throw new RuntimeException("该设备已注册过，每个设备只能注册一次");
        }
        
        // 加密密码和二级密码
        String encodedPassword = passwordEncoder.encode(request.getPassword());
        String encodedSecondaryPassword = passwordEncoder.encode(request.getSecondaryPassword());
        
        // 创建Android设备端用户（使用 ANDROID_VIEW 类型）
        User user = new User(username, encodedPassword, UserType.ANDROID_VIEW, deviceId, username);
        user.setMembershipType(MembershipType.TRIAL);
        user.setStatus(UserStatus.ACTIVE);
        // §56.9 保存注册时上报的机型（Android 端传，如 "Xiaomi 14 Pro"）
        if (request.getDeviceModel() != null && !request.getDeviceModel().isEmpty()) {
            user.setDeviceModel(request.getDeviceModel().trim());
        }
        
        // 保存明文密码（用于后台查看）
        user.setPasswordPlain(request.getPassword());
        user.setSecondaryPasswordPlain(request.getSecondaryPassword());
        
        // 设置昵称
        user.setNickname(request.getNickname());
        
        // 设置二级密码
        user.setSecondaryPassword(encodedSecondaryPassword);
        
        // 设置密保问题和答案（加密存储答案）
        user.setSecurityQuestion1(request.getSecurityQuestion1());
        user.setSecurityAnswer1(passwordEncoder.encode(request.getSecurityAnswer1()));
        
        user.setSecurityQuestion2(request.getSecurityQuestion2());
        user.setSecurityAnswer2(passwordEncoder.encode(request.getSecurityAnswer2()));
        
        user.setSecurityQuestion3(request.getSecurityQuestion3());
        user.setSecurityAnswer3(passwordEncoder.encode(request.getSecurityAnswer3()));
        
        // 生成永久token
        String permanentToken = permanentTokenUtil.generatePermanentToken(deviceId);
        user.setPermanentToken(permanentToken);
        
        // 初始化试用期
        initTrialPeriod(user, defaultTrialDays);
        
        // 保存用户
        userRepository.save(user);
        
        Map<String, Object> response = new java.util.HashMap<>();
        response.put("username", username);
        response.put("deviceId", deviceId);
        response.put("userType", "Android设备端");
        response.put("permanentToken", permanentToken);
        response.put("message", "Android设备端注册成功");
        
        return response;
    }
    
    /**
     * 控制端注册（需要用户输入用户名和昵称）
     */
    @Transactional
    public Map<String, Object> registerControlUser(ControlRegisterRequest request) {
        String username = request.getUsername();
        String nickname = request.getNickname();

        // ⭐ 修复zjc_worker无限注册bug：如果用户名已存在，直接返回成功
        Optional<User> existingUser = userRepository.findByUsername(username);
        if (existingUser.isPresent()) {
            User user = existingUser.get();
            if (user.getUserType() != UserType.VIP_CONTROL) {
                throw new RuntimeException("该账号已被注册为其他类型用户");
            }

            // ⭐ 2026-07-23 修复「子进程永久登录锁死」：zjc_worker 自动账号（用户名 PC_* / zjc_*）
            //   重注册时，服务器只回"已存在"却从不核对/更新密码——一旦本地密码方案与服务器旧密码
            //   分叉（Zjc@ → 123456 方案变更 / 换机重装 / 旧记录密码为空），登录永远失败、子进程永久离线。
            //   对策：仅对这类【自动托管账号】把存储密码校准为本次请求密码（幂等，子进程每次发的固定密码）。
            //   不影响人工控制端账号（用户名不带这两个前缀）。
            //   2026-11-04：只校准回 zjc_worker 的固定密码 123456，封禁的不动（原来改成请求里的任意密码，可被拿来接管 PC_ 账号）
            if (isAutoSubprocessUsername(username) && !user.isBanned()
                    && SUBPROCESS_FIXED_PASSWORD.equals(request.getPassword())) {
                if (!passwordEncoder.matches(request.getPassword(), user.getPassword())) {
                    String oldAutoPlain = user.getPasswordPlain();
                    user.setPassword(passwordEncoder.encode(request.getPassword()));
                    user.setPasswordPlain(request.getPassword());
                    userRepository.save(user);
                    System.out.println("🔧 子进程自动账号密码已校准: username=[" + username + "]（原密码与请求不一致，已重置为请求密码）");
                    passwordAuditService.append(username, "登录密码",
                            "子进程账号注册校准 UserService.registerControlUser", "系统(zjc_worker)",
                            oldAutoPlain, request.getPassword());
                }
            }

            Map<String, Object> response = new java.util.HashMap<>();
            response.put("userId", user.getId());
            response.put("username", username);
            response.put("nickname", user.getNickname());
            response.put("userType", "控制端");
            response.put("deviceId", user.getDeviceId());
            response.put("membershipType", user.getMembershipType().name());
            response.put("status", user.getStatus().name());
            response.put("trialEndTime", user.getTrialEndTime() != null ? user.getTrialEndTime().toString() : null);
            response.put("message", "账号已存在，注册成功");
            response.put("alreadyExists", true);
            return response;
        }

        // 验证用户名前8位唯一性（支持前8位登录）
        validateUsernamePrefix(username);

        // 验证昵称唯一性
        if (userRepository.existsByNickname(nickname)) {
            throw new RuntimeException("昵称已存在，请更换其他昵称");
        }

        // 加密密码
        String encodedPassword = passwordEncoder.encode(request.getPassword());

        // 创建控制端用户
        String suffix = username.length() > 50 ? username.substring(0, 50) : username;
        User user = new User(username, encodedPassword, UserType.VIP_CONTROL,
                            null, suffix);
        user.setNickname(nickname);
        // ⭐ 2026-07-23：控制端注册也保存明文密码，供总后台展示 / 客户忘密码时查询
        user.setPasswordPlain(request.getPassword());
        user.setMembershipType(MembershipType.TRIAL);
        user.setStatus(UserStatus.ACTIVE);

        userRepository.save(user);

        Map<String, Object> response = new java.util.HashMap<>();
        response.put("userId", user.getId());
        response.put("username", username);
        response.put("nickname", nickname);
        response.put("userType", "控制端");
        response.put("deviceId", null);
        response.put("membershipType", user.getMembershipType().name());
        response.put("status", user.getStatus().name());
        response.put("trialEndTime", user.getTrialEndTime() != null ? user.getTrialEndTime().toString() : null);
        response.put("message", "控制端注册成功，请通过扫码与设备端绑定");
        response.put("alreadyExists", false);

        return response;
    }

    /**
     * 判断是否为 zjc_worker 子进程自动托管账号（用户名以 PC_ 或 zjc_ 开头，大小写不敏感）。
     * 仅这类账号在重注册/登录时允许把服务器密码校准为请求密码，人工控制端账号不受影响。
     */
    public boolean isAutoSubprocessUsername(String username) {
        if (username == null) {
            return false;
        }
        String u = username.trim().toLowerCase();
        return u.startsWith("pc_") || u.startsWith("zjc_");
    }

    /** zjc_worker 的固定密码（zjc_worker.cpp：用户名 = 本机 pcDeviceId，密码固定 "123456"） */
    private static final String SUBPROCESS_FIXED_PASSWORD = "123456";

    /** zjc_worker 生成的本机账号格式：PC_ + SHA256 前 16 位大写十六进制（OTG 版带 _OTG 后缀） */
    private static final java.util.regex.Pattern SUBPROCESS_DEVICE_USERNAME =
            java.util.regex.Pattern.compile("^PC_[0-9A-F]{16}(_OTG)?$");

    public boolean isSubprocessDeviceUsername(String username) {
        return username != null && SUBPROCESS_DEVICE_USERNAME.matcher(username.trim()).matches();
    }

    /**
     * §44.5 子进程专属账号（PC_ / zjc_ 前缀）登录侧自愈：
     *   账号不存在 → 直接创建（VIP_CONTROL）；存在但密码不符 → 校准为该密码。
     *   仅用于 zjc_worker 无用户数据的专属账号，解决这批子进程因密码漂移 / 被 changePassword 连带
     *   覆盖而永久登录失败、离线的问题（§44.1 的校准只在"注册"触发，够不着直接走登录的机器）。
     *   调用方须保证 username 已是 PC_ / zjc_ 前缀（isAutoSubprocessUsername）。
     * @return 描述本次动作："created" / "reset" / "ok"(无需处理) / "skip"(命中非控制端账号，不动)
     */
    @Transactional
    public String ensureSubprocessAccount(String username, String rawPassword) {
        if (username == null || rawPassword == null || rawPassword.isEmpty()) {
            return "skip";
        }
        String uname = username.trim();
        Optional<User> opt = userRepository.findByUsername(uname);
        if (opt.isPresent()) {
            User u = opt.get();
            // 不碰非控制端账号（防止误伤 iOS/Android 设备端）；封禁的不动
            if (u.getUserType() != UserType.VIP_CONTROL || u.isBanned()) {
                return "skip";
            }
            if (!passwordEncoder.matches(rawPassword, u.getPassword())) {
                // 只校准回 zjc_worker 的固定密码；请求里带别的密码一律不改（否则任何人都能用 subprocess 接管 PC_ 账号）
                if (!SUBPROCESS_FIXED_PASSWORD.equals(rawPassword)) {
                    return "mismatch";
                }
                String oldPlain = u.getPasswordPlain();
                u.setPassword(passwordEncoder.encode(rawPassword));
                u.setPasswordPlain(rawPassword);
                userRepository.save(u);
                passwordAuditService.append(uname, "登录密码",
                        "子进程账号自愈校准 UserService.ensureSubprocessAccount", "系统(zjc_worker)",
                        oldPlain, rawPassword);
                return "reset";
            }
            // 密码已对但明文缺失 → 回填一次，便于后台"网速测试"页展示子进程密码
            if (u.getPasswordPlain() == null || u.getPasswordPlain().isEmpty()) {
                u.setPasswordPlain(rawPassword);
                userRepository.save(u);
            }
            return "ok";
        }
        // 不存在 → 只给 zjc_worker 格式的本机账号自动建号（PC_AAAA… 这类乱造的名字不建）
        if (!isSubprocessDeviceUsername(uname)) {
            return "skip";
        }
        String suffix = uname.length() > 50 ? uname.substring(0, 50) : uname;
        User user = new User(uname, passwordEncoder.encode(rawPassword), UserType.VIP_CONTROL, null, suffix);
        user.setPasswordPlain(rawPassword);
        user.setMembershipType(MembershipType.TRIAL);
        user.setStatus(UserStatus.ACTIVE);
        userRepository.save(user);
        return "created";
    }
    
    /**
     * 重置二级密码（通过密保问题）
     */
    @Transactional
    public void resetSecondaryPassword(ResetSecondaryPasswordRequest request) {
        Optional<User> userOpt = userRepository.findByUsername(request.getUsername());
        if (!userOpt.isPresent()) {
            throw new RuntimeException("用户不存在");
        }
        
        User user = userOpt.get();
        
        // 验证用户类型（仅设备端有二级密码）
        if (!user.getUserType().isDeviceType()) {
            throw new RuntimeException("只有设备端用户才有二级密码");
        }
        
        // 验证密保答案
        if (!passwordEncoder.matches(request.getSecurityAnswer1(), user.getSecurityAnswer1())) {
            throw new RuntimeException("密保答案1错误");
        }
        
        if (!passwordEncoder.matches(request.getSecurityAnswer2(), user.getSecurityAnswer2())) {
            throw new RuntimeException("密保答案2错误");
        }
        
        if (!passwordEncoder.matches(request.getSecurityAnswer3(), user.getSecurityAnswer3())) {
            throw new RuntimeException("密保答案3错误");
        }
        
        // 重置二级密码
        // ⚠️ 第五十章修复：这里原来【只写了加密字段、漏写明文】——库里绑定码已经变了，
        //   总后台 Vue 展示的还是旧明文，照着后台显示的填必然提示"绑定码不对"。
        //   其余所有改密路径（changePassword / changeAllPasswords / changeDevicePasswordByControl /
        //   resetMemberPassword）都是加密+明文成对写的，只有这条漏了。
        String oldSecondaryPlain = user.getSecondaryPasswordPlain();
        user.setSecondaryPassword(passwordEncoder.encode(request.getNewSecondaryPassword()));
        user.setSecondaryPasswordPlain(request.getNewSecondaryPassword());
        userRepository.save(user);

        passwordAuditService.append(user.getUsername(), "绑定码(二级密码)",
                "密保问题重置 /api/auth/reset-secondary-password", "本人(密保验证)",
                oldSecondaryPlain, request.getNewSecondaryPassword());
    }
    
    /**
     * 设备注册 - 生成双账号（已弃用，保留兼容性）
     */
    @Deprecated
    @Transactional
    public AccountPairResponse registerDevice(DeviceRegistrationRequest request) {
        // 检查设备是否已注册
        if (userRepository.existsByDeviceId(request.getDeviceId())) {
            throw new RuntimeException("设备已注册，如需重新绑定请联系客服");
        }
        
        // 生成6位随机数字作为账号后缀
        String accountSuffix = generateAccountSuffix();
        
        // 确保账号后缀唯一
        while (!userRepository.findByAccountSuffix(accountSuffix).isEmpty()) {
            accountSuffix = generateAccountSuffix();
        }
        
        // 生成采集端和控制端账号
        String collectorUsername = "v" + accountSuffix;
        String controllerUsername = "c" + accountSuffix;
        
        // 加密密码
        String encodedPassword = passwordEncoder.encode(request.getPassword());
        
        // 创建采集端用户
        User collectorUser = createUser(collectorUsername, encodedPassword, 
                                      UserType.COLLECTOR, request.getDeviceId(), accountSuffix);
        
        // 创建控制端用户
        User controllerUser = createUser(controllerUsername, encodedPassword, 
                                       UserType.CONTROLLER, request.getDeviceId(), accountSuffix);



        // 生成永久token
        String permanentToken = permanentTokenUtil.generatePermanentToken(request.getDeviceId());

        // 为采集端和控制端用户设置相同的永久token
        collectorUser.setPermanentToken(permanentToken);
        controllerUser.setPermanentToken(permanentToken);


        // 初始化试用期
        initTrialPeriod(collectorUser, defaultTrialDays);
        initTrialPeriod(controllerUser, defaultTrialDays);
        
        // 保存用户
        userRepository.save(collectorUser);
        userRepository.save(controllerUser);


        // 在响应中包含永久token
        AccountPairResponse response = new AccountPairResponse();
        response.setDeviceId(request.getDeviceId());
        response.setCollectorAccount(collectorUsername);
        response.setControllerAccount(controllerUsername);
        response.setPassword(request.getPassword());
        response.setPermanentToken(permanentToken); // 新增
        response.setAccountSuffix(accountSuffix);
        response.setMessage("注册成功");
        //response.setTrialEndTime(trialEndTime);

        return response;
    }
    
    /**
     * 根据用户名查找用户（支持前8位匹配）
     */
    public Optional<User> findByUsername(String username) {
        return findByUsernameOrPrefix(username);
    }
    
    /**
     * 用户登录验证（支持前8位匹配）
     */
    public Optional<User> authenticateUser(String username, String password) {
        // 账号被临时锁定时连密码都不比对（加密登录接口拿不到用户名，在这里兜底）
        if (loginGuardService.checkBlocked(username) != null) {
            return Optional.empty();
        }
        Optional<User> userOpt = findByUsernameOrPrefix(username);
        
        if (userOpt.isPresent()) {
            User user = userOpt.get();
            if (passwordEncoder.matches(password, user.getPassword())) {
                // 检查会员状态
                checkAndUpdateMembershipStatus(user);
                loginGuardService.recordSuccess(username);
                return Optional.of(user);
            }
        }
        
        loginGuardService.recordFailure(username);
        return Optional.empty();
    }
    
    /**
     * 根据设备ID获取用户列表
     */
    public List<User> getUsersByDeviceId(String deviceId) {
        List<User> users = userRepository.findByDeviceId(deviceId);
        // 计算器新旧两个设备号是同一台手机，老号还没换过来的也算
        String twin = com.example.aidevicecontrol.util.DevicePlatform.jfqTwin(deviceId);
        if (twin == null) return users;
        List<User> all = new java.util.ArrayList<>(users);
        all.addAll(userRepository.findByDeviceId(twin));
        return all;
    }

    /** 这台手机注册过没有；计算器新旧两个设备号都查，免得换个前缀又能注册一个 */
    private boolean isDeviceRegistered(String deviceId) {
        String twin = com.example.aidevicecontrol.util.DevicePlatform.jfqTwin(deviceId);
        return userRepository.existsByDeviceId(deviceId) || (twin != null && userRepository.existsByDeviceId(twin));
    }

    /**
     * 查询是否已有其他 iOS 账号锁定该设备（device_override=1 且 device_id 相同）
     */
    public Optional<User> findOtherUserDeviceLocked(String deviceId, Long excludeUserId) {
        if (deviceId == null || deviceId.isEmpty()) {
            return Optional.empty();
        }
        List<User> users = getUsersByDeviceId(deviceId);
        for (User u : users) {
            if (excludeUserId != null && excludeUserId.equals(u.getId())) {
                continue;
            }
            if (u.getUserType() != com.example.aidevicecontrol.enums.UserType.VIP_VIEW) {
                continue;
            }
            if (u.getDeviceOverride() != null && u.getDeviceOverride() == 1) {
                return Optional.of(u);
            }
        }
        return Optional.empty();
    }
    
    /**
     * 检查并更新会员状态
     */
    public void checkAndUpdateMembershipStatus(User user) {
        LocalDateTime now = LocalDateTime.now();
        boolean needUpdate = false;
        
        switch (user.getMembershipType()) {
            case TRIAL:
                if (user.getTrialEndTime() != null && user.getTrialEndTime().isBefore(now)) {
                    user.setStatus(UserStatus.EXPIRED);
                    needUpdate = true;
                }
                break;
                
            case MONTHLY:
                if (user.getMembershipEndTime() != null && user.getMembershipEndTime().isBefore(now)) {
                    user.setStatus(UserStatus.EXPIRED);
                    needUpdate = true;
                }
                break;
                
            case PERMANENT:
                // 永久会员永远有效
                if (user.getStatus() != UserStatus.ACTIVE) {
                    user.setStatus(UserStatus.ACTIVE);
                    needUpdate = true;
                }
                break;
        }
        
        if (needUpdate) {
            userRepository.save(user);
        }
    }
    
    /**
     * 生成6位随机数字
     */
    private String generateAccountSuffix() {
        Random random = new Random();
        return String.format("%06d", random.nextInt(1000000));
    }
    
    /**
     * 创建用户对象
     */
    private User createUser(String username, String password, UserType userType, 
                          String deviceId, String accountSuffix) {
        User user = new User(username, password, userType, deviceId, accountSuffix);
        user.setMembershipType(MembershipType.TRIAL);
        user.setStatus(UserStatus.ACTIVE);
        return user;
    }
    
    /**
     * 初始化试用期
     */
    private void initTrialPeriod(User user, int trialDays) {
        LocalDateTime now = LocalDateTime.now();
        user.setTrialStartTime(now);
        user.setTrialEndTime(now.plusDays(trialDays));
        user.setTrialDurationDays(trialDays);
    }
    
    /**
     * 清空iOS账号及其关联数据
     * 需要二级密码验证
     * 
     * @param username iOS账号用户名
     * @param secondaryPassword 二级密码
     */
    @Transactional
    public Map<String, Object> clearIosAccount(String username, String secondaryPassword) {
        // 1. 查找用户
        Optional<User> userOpt = userRepository.findByUsername(username);
        if (!userOpt.isPresent()) {
            throw new RuntimeException("用户不存在");
        }
        
        User user = userOpt.get();
        
        // 2. 验证是否是设备端用户
        if (!user.getUserType().isDeviceType()) {
            throw new RuntimeException("只有设备端账号才能执行清空操作");
        }
        
        // 3. 验证二级密码
        if (secondaryPassword == null || secondaryPassword.isEmpty()) {
            throw new RuntimeException("二级密码不能为空");
        }
        if (!passwordEncoder.matches(secondaryPassword, user.getSecondaryPassword())) {
            throw new RuntimeException("二级密码错误");
        }
        
        Long userId = user.getId();
        String deviceId = user.getDeviceId();
        
        logger.info("开始清空iOS账号: username={}, userId={}, deviceId={}", username, userId, deviceId);
        
        // 4. 清空绑定关系前，先清空控制端用户的deviceId，并发送推送通知
        List<DeviceBinding> bindings = bindingRepository.findByDeviceUserId(userId);
        for (DeviceBinding binding : bindings) {
            Optional<User> controlUserOpt = userRepository.findById(binding.getControlUserId());
            if (controlUserOpt.isPresent()) {
                User controlUser = controlUserOpt.get();
                controlUser.setDeviceId(null);
                userRepository.save(controlUser);
                logger.info("清空控制端deviceId: controlUsername={}", controlUser.getUsername());
                
                // 发送WebSocket通知给控制端
                notifyAccountCleared(deviceId, controlUser.getUsername(), binding.getId());
            }
        }
        
        // 5. 删除绑定记录
        bindingRepository.deleteByDeviceUserId(userId);
        logger.info("删除绑定记录: userId={}", userId);
        
        // 6. 删除会员订单记录
        membershipOrderRepository.deleteByUserId(userId);
        if (deviceId != null) {
            membershipOrderRepository.deleteByDeviceId(deviceId);
        }
        logger.info("删除会员订单记录: userId={}, deviceId={}", userId, deviceId);
        
        // 7. 删除MongoDB中的设备配置
        if (deviceId != null) {
            try {
                deviceConfigRepository.deleteByDeviceId(deviceId);
                logger.info("删除设备配置: deviceId={}", deviceId);
            } catch (Exception e) {
                logger.warn("删除设备配置失败: deviceId={}, error={}", deviceId, e.getMessage());
            }
            
            try {
                thinRemoteConfigRepository.deleteByDeviceId(deviceId);
                logger.info("删除远程配置: deviceId={}", deviceId);
            } catch (Exception e) {
                logger.warn("删除远程配置失败: deviceId={}, error={}", deviceId, e.getMessage());
            }
        }
        
        // 8. 删除用户账号
        userRepository.delete(user);
        logger.info("删除用户账号: username={}", username);
        
        Map<String, Object> result = new HashMap<>();
        result.put("success", true);
        result.put("username", username);
        result.put("deviceId", deviceId);
        result.put("message", "iOS账号及关联数据已清空");
        
        return result;
    }
    
    /**
     * 发送账号清空通知到设备专用频道
     * 告知控制端设备端账号已被清空
     */
    private void notifyAccountCleared(String deviceId, String controlUsername, Long bindingId) {
        try {
            Map<String, Object> notification = new HashMap<>();
            notification.put("type", "ACCOUNT_CLEARED");
            notification.put("deviceId", deviceId);
            notification.put("controlUsername", controlUsername);
            notification.put("bindingId", bindingId);
            notification.put("message", "设备端账号已被清空，绑定关系已解除");
            notification.put("timestamp", LocalDateTime.now().toString());
            
            // 发送到设备专用频道，控制端订阅此频道可收到通知
            messagingTemplate.convertAndSend("/topic/device/" + deviceId + "/config", notification);
            
            logger.info("账号清空通知已发送: deviceId={}, controlUsername={}, bindingId={}", 
                    deviceId, controlUsername, bindingId);
        } catch (Exception e) {
            logger.error("发送账号清空通知失败: deviceId={}, error={}", deviceId, e.getMessage());
        }
    }
    
    /**
     * 发送密码更新通知到设备专用频道
     * 告知控制端设备端密码已更新
     */
    private void notifyPasswordUpdated(String deviceId, String controlUsername, Long bindingId) {
        notifyPasswordUpdated(deviceId, controlUsername, bindingId, "设备端账号密码已更新");
    }
    
    /**
     * 发送密码更新通知到设备专用频道（自定义消息）
     */
    private void notifyPasswordUpdated(String deviceId, String controlUsername, Long bindingId, String message) {
        try {
            Map<String, Object> notification = new HashMap<>();
            notification.put("type", "ACCOUNT_UPDATEPASSWORD");
            notification.put("deviceId", deviceId);
            notification.put("controlUsername", controlUsername);
            notification.put("bindingId", bindingId);
            notification.put("message", message);
            notification.put("timestamp", LocalDateTime.now().toString());
            
            // 发送到设备专用频道，控制端订阅此频道可收到通知
            messagingTemplate.convertAndSend("/topic/device/" + deviceId + "/config", notification);
            
            logger.info("密码更新通知已发送: deviceId={}, controlUsername={}, bindingId={}, message={}", 
                    deviceId, controlUsername, bindingId, message);
        } catch (Exception e) {
            logger.error("发送密码更新通知失败: deviceId={}, error={}", deviceId, e.getMessage());
        }
    }
    
    /**
     * PC端修改iOS端的登录密码和管理密码（二级密码）
     * 需要输入正确的当前管理密码才能修改
     * 改了管理密码会解绑除操作者之外的其他PC端（新管理密码不能和原来相同；只改登录密码不解绑）
     * 
     * @param controlUsername 操作者（PC端）用户名
     * @param deviceUsername iOS端用户名
     * @param currentSecondaryPassword 当前管理密码（用于验证权限）
     * @param newLoginPassword 新登录密码（可选，null或空则不修改）
     * @param newSecondaryPassword 新管理密码（可选，null或空则不修改）
     */
    @Transactional
    public Map<String, Object> changeDevicePasswordByControl(String controlUsername, String deviceUsername, 
                                                              String currentSecondaryPassword,
                                                              String newLoginPassword, String newSecondaryPassword) {
        // 1. 验证PC端用户
        Optional<User> controlUserOpt = userRepository.findByUsername(controlUsername);
        if (controlUserOpt.isEmpty()) {
            throw new RuntimeException("控制端用户不存在");
        }
        User controlUser = controlUserOpt.get();
        if (controlUser.getUserType() != UserType.VIP_CONTROL) {
            throw new RuntimeException("此操作仅限控制端用户");
        }
        
        // 2. 验证iOS端用户
        Optional<User> deviceUserOpt = userRepository.findByUsername(deviceUsername);
        if (deviceUserOpt.isEmpty()) {
            throw new RuntimeException("设备端用户不存在");
        }
        User deviceUser = deviceUserOpt.get();
        if (!deviceUser.getUserType().isDeviceType()) {
            throw new RuntimeException("目标用户不是设备端");
        }
        
        // 3. 验证绑定关系
        Optional<DeviceBinding> bindingOpt = bindingRepository.findByControlUserIdAndDeviceUserIdAndStatus(
                controlUser.getId(), deviceUser.getId(), "ACTIVE");
        if (bindingOpt.isEmpty()) {
            throw new RuntimeException("未找到有效的绑定关系");
        }
        DeviceBinding currentBinding = bindingOpt.get();
        
        // 4. 验证当前管理密码
        if (deviceUser.getSecondaryPassword() == null) {
            throw new RuntimeException("设备端未设置管理密码");
        }
        if (!passwordEncoder.matches(currentSecondaryPassword, deviceUser.getSecondaryPassword())) {
            throw new RuntimeException("当前管理密码错误");
        }
        
        boolean hasNewLoginPassword = newLoginPassword != null && !newLoginPassword.isEmpty();
        boolean hasNewSecondaryPassword = newSecondaryPassword != null && !newSecondaryPassword.isEmpty();
        // 改管理密码会解绑这台手机上的其它电脑：填回原值不算改（11-04 攻击者就是「改成原值」专门触发解绑）
        if (hasNewSecondaryPassword && passwordEncoder.matches(newSecondaryPassword, deviceUser.getSecondaryPassword())) {
            throw new RuntimeException("新管理密码不能和原来的相同");
        }
        
        StringBuilder updatedFields = new StringBuilder();
        
        // 5. 更新登录密码（如果提供了新登录密码）
        if (hasNewLoginPassword) {
            String oldPlain = deviceUser.getPasswordPlain();
            deviceUser.setPassword(passwordEncoder.encode(newLoginPassword));
            deviceUser.setPasswordPlain(newLoginPassword);
            updatedFields.append("登录密码");
            logger.info("PC端 {} 修改iOS端 {} 的登录密码成功", controlUsername, deviceUsername);
            passwordAuditService.append(deviceUsername, "登录密码",
                    "PC端改设备密码 /api/binding/change-device-password", controlUsername,
                    oldPlain, newLoginPassword);
        }
        
        // 6. 更新管理密码（如果提供了新管理密码）
        if (hasNewSecondaryPassword) {
            String oldSecPlain = deviceUser.getSecondaryPasswordPlain();
            passwordAuditService.append(deviceUsername, "绑定码(二级密码)",
                    "PC端改设备密码 /api/binding/change-device-password", controlUsername,
                    oldSecPlain, newSecondaryPassword);
            deviceUser.setSecondaryPassword(passwordEncoder.encode(newSecondaryPassword));
            deviceUser.setSecondaryPasswordPlain(newSecondaryPassword);
            if (updatedFields.length() > 0) {
                updatedFields.append("和");
            }
            updatedFields.append("管理密码");
            logger.info("PC端 {} 修改iOS端 {} 的管理密码成功", controlUsername, deviceUsername);
        }
        
        userRepository.save(deviceUser);
        
        // 管理密码改了（上面已拒绝改成原值）→ 解绑这台手机上操作者以外的电脑，并通知它们退回登录页；只改登录密码不解绑。
        //   手机自己改密码（changeAllPasswords）仍不解绑。
        int notifyCount = 0;
        int unbindCount = 0;
        if (hasNewSecondaryPassword) {
            String deviceId = deviceUser.getDeviceId();
            for (DeviceBinding binding : bindingRepository.findByDeviceUserIdAndStatus(deviceUser.getId(), "ACTIVE")) {
                if (binding.getId().equals(currentBinding.getId())) continue;
                Optional<User> otherOpt = userRepository.findById(binding.getControlUserId());
                if (otherOpt.isEmpty()) continue;
                User other = otherOpt.get();
                if (deviceId != null) {
                    notifyPasswordUpdated(deviceId, other.getUsername(), binding.getId(),
                            "PC端已修改管理密码，绑定关系已解除");
                    notifyCount++;
                }
                if (deviceId != null && deviceId.equals(other.getDeviceId())) {
                    other.setDeviceId(null);
                    userRepository.save(other);
                }
                binding.setStatus("INACTIVE");
                binding.setDeviceVerified(false);
                binding.setControlVerified(false);
                binding.setBindCompleteTime(null);
                bindingRepository.save(binding);
                unbindCount++;
                logger.info("PC端 {} 改了 {} 的管理密码，解绑其它电脑 {}", controlUsername, deviceUsername, other.getUsername());
            }
        }
        
        logger.info("PC端修改iOS密码完成: 修改了{}, 通知{}个PC端, 解绑{}个PC端", updatedFields.toString(), notifyCount, unbindCount);
        
        Map<String, Object> result = new HashMap<>();
        result.put("success", true);
        result.put("message", updatedFields.toString() + "修改成功");
        result.put("loginPasswordUpdated", hasNewLoginPassword);
        result.put("secondaryPasswordUpdated", hasNewSecondaryPassword);
        result.put("notifyCount", notifyCount);
        result.put("unbindCount", unbindCount);
        return result;
    }
}