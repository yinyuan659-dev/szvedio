package com.example.aidevicecontrol.service;

import com.example.aidevicecontrol.entity.ActivationCode;
import com.example.aidevicecontrol.entity.DeviceBinding;
import com.example.aidevicecontrol.entity.User;
import com.example.aidevicecontrol.enums.UserType;
import com.example.aidevicecontrol.repository.ActivationCodeRepository;
import com.example.aidevicecontrol.repository.DeviceBindingRepository;
import com.example.aidevicecontrol.repository.UserRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.*;

@Service
public class DeviceBindingService {
    
    private static final Logger logger = LoggerFactory.getLogger(DeviceBindingService.class);
    
    @Autowired
    private DeviceBindingRepository bindingRepository;
    
    @Autowired
    private UserRepository userRepository;
    
    @Autowired
    private SystemConfigService configService;
    
    @Autowired
    private PasswordEncoder passwordEncoder;
    
    @Autowired
    private SimpMessagingTemplate messagingTemplate;
    
    @Autowired
    private DeviceStateService deviceStateService;

    @Autowired
    private SrtPointsService srtPointsService;
    
    @Autowired
    private ActivationCodeRepository activationCodeRepository;
    
    /**
     * 扫码后创建绑定记录（iOS调用）
     * 如果存在已解绑的记录，则复用并重置状态
     */
    @Transactional
    public Map<String, Object> createBinding(String deviceUsername, String controlUsername) {
        // 查找设备端用户
        Optional<User> deviceUserOpt = userRepository.findByUsername(deviceUsername);
        if (!deviceUserOpt.isPresent()) {
            throw new RuntimeException("设备端用户不存在");
        }
        
        User deviceUser = deviceUserOpt.get();
        if (!deviceUser.getUserType().isDeviceType()) {
            throw new RuntimeException("该用户不是设备端");
        }
        
        // 查找控制端用户
        Optional<User> controlUserOpt = userRepository.findByUsername(controlUsername);
        if (!controlUserOpt.isPresent()) {
            throw new RuntimeException("控制端用户不存在");
        }
        
        User controlUser = controlUserOpt.get();
        if (controlUser.getUserType() != UserType.VIP_CONTROL) {
            throw new RuntimeException("该用户不是控制端");
        }
        
        // 检查是否已经存在绑定记录
        Optional<DeviceBinding> existingBindingOpt = bindingRepository.findByDeviceUserIdAndControlUserId(
                deviceUser.getId(), controlUser.getId());
        
        DeviceBinding binding;
        
        if (existingBindingOpt.isPresent()) {
            DeviceBinding existingBinding = existingBindingOpt.get();
            
            // 如果已经是ACTIVE状态，不能重复绑定
            if ("ACTIVE".equals(existingBinding.getStatus())) {
                throw new RuntimeException("已经绑定过该控制端");
            }
            
            // 如果是INACTIVE或PENDING状态，复用并重置记录
            binding = existingBinding;
            binding.setDeviceId(deviceUser.getDeviceId());  // 更新设备ID（可能已变更）
            binding.setDeviceVerified(false);
            binding.setControlVerified(false);
            binding.setStatus("PENDING");
            binding.setDeviceVerifyTime(null);
            binding.setControlVerifyTime(null);
            binding.setBindCompleteTime(null);
        } else {
            // 检查绑定数量限制（只算ACTIVE状态）
            int maxBindCount = configService.getIntConfigValue("max_bind_count", 5);
            long currentBindCount = bindingRepository.countByDeviceUserIdAndStatus(deviceUser.getId(), "ACTIVE");
            if (currentBindCount >= maxBindCount) {
                throw new RuntimeException("已达到最大绑定数量限制：" + maxBindCount);
            }
            
            // 创建新的绑定记录
            binding = new DeviceBinding(
                    deviceUser.getId(),
                    controlUser.getId(),
                    deviceUser.getDeviceId(),
                    controlUsername
            );
        }
        
        bindingRepository.save(binding);
        
        Map<String, Object> result = new HashMap<>();
        result.put("success", true);
        result.put("bindingId", binding.getId());
        result.put("deviceUsername", deviceUsername);
        result.put("controlUsername", controlUsername);
        result.put("status", "PENDING");
        result.put("deviceVerified", false);
        result.put("controlVerified", false);
        result.put("message", "绑定记录已创建，请双方输入二级密码");
        
        return result;
    }
    
    /**
     * 控制端手动绑定设备
     * 直接绑定成功，不需要双方验证流程
     * 
     * @param controlUsername 控制端账号
     * @param deviceUsername 设备端账号
     * @param password 设备端登录密码
     * @param secondaryPassword 设备端二级密码
     */
    @Transactional
    public Map<String, Object> manualBindDevice(String controlUsername, String deviceUsername, 
            String password, String secondaryPassword) {
        
        // 1. 查找控制端用户
        Optional<User> controlUserOpt = userRepository.findByUsername(controlUsername);
        if (!controlUserOpt.isPresent()) {
            throw new RuntimeException("控制端用户不存在");
        }
        User controlUser = controlUserOpt.get();
        if (controlUser.getUserType() != UserType.VIP_CONTROL) {
            throw new RuntimeException("该账号不是控制端");
        }
        
        // 2. 查找设备端用户
        Optional<User> deviceUserOpt = userRepository.findByUsername(deviceUsername);
        if (!deviceUserOpt.isPresent()) {
            throw new RuntimeException("设备端用户不存在");
        }
        User deviceUser = deviceUserOpt.get();
        if (!deviceUser.getUserType().isDeviceType()) {
            throw new RuntimeException("该账号不是设备端");
        }
        
        // 3. 验证设备端登录密码
        if (!passwordEncoder.matches(password, deviceUser.getPassword())) {
            throw new RuntimeException("设备端密码错误");
        }
        
        // 4. 验证设备端二级密码
        if (!passwordEncoder.matches(secondaryPassword, deviceUser.getSecondaryPassword())) {
            throw new RuntimeException("二级密码错误");
        }
        
        // 5. 检查是否已经存在绑定记录
        Optional<DeviceBinding> existingBindingOpt = bindingRepository.findByDeviceUserIdAndControlUserId(
                deviceUser.getId(), controlUser.getId());
        
        DeviceBinding binding;
        
        if (existingBindingOpt.isPresent()) {
            DeviceBinding existingBinding = existingBindingOpt.get();
            
            // 如果已经是ACTIVE状态，不能重复绑定
            if ("ACTIVE".equals(existingBinding.getStatus())) {
                throw new RuntimeException("已经绑定过该设备");
            }
            
            // 如果是INACTIVE或PENDING状态，复用并更新记录
            binding = existingBinding;
            binding.setDeviceId(deviceUser.getDeviceId());
        } else {
            // 检查绑定数量限制（只算ACTIVE状态）
            int maxBindCount = configService.getIntConfigValue("max_bind_count", 5);
            long currentBindCount = bindingRepository.countByDeviceUserIdAndStatus(deviceUser.getId(), "ACTIVE");
            if (currentBindCount >= maxBindCount) {
                throw new RuntimeException("该设备已达到最大绑定数量限制：" + maxBindCount);
            }
            
            // 创建新的绑定记录
            binding = new DeviceBinding(
                    deviceUser.getId(),
                    controlUser.getId(),
                    deviceUser.getDeviceId(),
                    controlUsername
            );
        }
        
        // 6. 直接设置为绑定成功状态
        binding.setDeviceVerified(true);
        binding.setControlVerified(true);
        binding.setStatus("ACTIVE");
        binding.setDeviceVerifyTime(LocalDateTime.now());
        binding.setControlVerifyTime(LocalDateTime.now());
        binding.setBindCompleteTime(LocalDateTime.now());
        bindingRepository.save(binding);
        
        // 7. 更新控制端用户的 deviceId
        controlUser.setDeviceId(deviceUser.getDeviceId());
        userRepository.save(controlUser);
        
        Map<String, Object> result = new HashMap<>();
        result.put("success", true);
        result.put("bindingId", binding.getId());
        result.put("controlUsername", controlUsername);
        result.put("deviceUsername", deviceUsername);
        result.put("deviceId", deviceUser.getDeviceId());
        result.put("status", "ACTIVE");
        result.put("message", "绑定成功");
        result.put("bindCompleteTime", binding.getBindCompleteTime());
        
        return result;
    }
    
    /**
     * 控制端手动绑定设备（通过iOS昵称）
     * 直接绑定成功，不需要双方验证流程
     * 
     * @param controlUsername 控制端账号
     * @param deviceNickname 设备端昵称（iOS昵称，唯一）
     * @param password 设备端登录密码
     * @param secondaryPassword 设备端二级密码
     */
    @Transactional
    public Map<String, Object> manualBindDeviceByNickname(String controlUsername, String deviceNickname, 
            String password, String secondaryPassword) {
        return manualBindDeviceByNickname(controlUsername, deviceNickname, password, secondaryPassword, null);
    }

    @Transactional
    public Map<String, Object> manualBindDeviceByNickname(String controlUsername, String deviceNickname, 
            String password, String secondaryPassword, String remark) {
        
        // 1. 查找控制端用户
        Optional<User> controlUserOpt = userRepository.findByUsername(controlUsername);
        if (!controlUserOpt.isPresent()) {
            throw new RuntimeException("控制端用户不存在");
        }
        User controlUser = controlUserOpt.get();
        if (controlUser.getUserType() != UserType.VIP_CONTROL) {
            throw new RuntimeException("该账号不是控制端");
        }
        
        // 2. 查找设备端用户：昵称/账号都支持（昵称本就是账号截取，允许输昵称、完整账号、或账号前缀）
        //    优先级：① 昵称精确 → ② 完整账号精确 → ③ 账号前缀唯一命中（仅设备端账号）
        String bindKey = deviceNickname == null ? "" : deviceNickname.trim();
        Optional<User> deviceUserOpt = userRepository.findByNickname(bindKey);
        if (!deviceUserOpt.isPresent()) {
            deviceUserOpt = userRepository.findByUsername(bindKey);   // 完整账号精确
        }
        if (!deviceUserOpt.isPresent() && bindKey.length() >= 6) {
            // 账号前缀（昵称与完整账号之间的任意截断）：只在唯一命中一个设备端账号时接受，避免误绑
            List<User> prefixMatched = userRepository.findByUsernameStartingWith(bindKey);
            User uniqueDevice = null;
            int deviceCount = 0;
            for (User u : prefixMatched) {
                if (u.getUserType() != null && u.getUserType().isDeviceType()) {
                    uniqueDevice = u;
                    deviceCount++;
                }
            }
            if (deviceCount == 1) {
                deviceUserOpt = Optional.of(uniqueDevice);
            } else if (deviceCount > 1) {
                throw new RuntimeException("输入过短，匹配到多个设备账号，请输入更完整的昵称或账号");
            }
        }
        if (!deviceUserOpt.isPresent()) {
            throw new RuntimeException("设备端用户不存在（昵称或账号: " + bindKey + "）");
        }
        User deviceUser = deviceUserOpt.get();
        if (!deviceUser.getUserType().isDeviceType()) {
            throw new RuntimeException("该账号不是设备端");
        }

        // 3. 验证设备端二级密码
        if (!passwordEncoder.matches(secondaryPassword, deviceUser.getSecondaryPassword())) {
            throw new RuntimeException("二级密码错误");
        }
        
        // 5. 检查是否已经存在绑定记录
        Optional<DeviceBinding> existingBindingOpt = bindingRepository.findByDeviceUserIdAndControlUserId(
                deviceUser.getId(), controlUser.getId());
        
        DeviceBinding binding;
        
        if (existingBindingOpt.isPresent()) {
            DeviceBinding existingBinding = existingBindingOpt.get();
            
            // 如果已经是ACTIVE状态，不能重复绑定
            if ("ACTIVE".equals(existingBinding.getStatus())) {
                throw new RuntimeException("已经绑定过该设备");
            }
            
            // 如果是INACTIVE或PENDING状态，复用并更新记录
            binding = existingBinding;
            binding.setDeviceId(deviceUser.getDeviceId());
        } else {
            // 检查绑定数量限制（只算ACTIVE状态）
            int maxBindCount = configService.getIntConfigValue("max_bind_count", 5);
            long currentBindCount = bindingRepository.countByDeviceUserIdAndStatus(deviceUser.getId(), "ACTIVE");
            if (currentBindCount >= maxBindCount) {
                throw new RuntimeException("该设备已达到最大绑定数量限制：" + maxBindCount);
            }
            
            // 创建新的绑定记录
            binding = new DeviceBinding(
                    deviceUser.getId(),
                    controlUser.getId(),
                    deviceUser.getDeviceId(),
                    controlUsername
            );
        }
        
        // 6. 直接设置为绑定成功状态
        binding.setDeviceVerified(true);
        binding.setControlVerified(true);
        binding.setStatus("ACTIVE");
        binding.setDeviceVerifyTime(LocalDateTime.now());
        binding.setControlVerifyTime(LocalDateTime.now());
        binding.setBindCompleteTime(LocalDateTime.now());
        if (remark != null) {
            String trimmed = remark.trim();
            if (trimmed.length() > 200) trimmed = trimmed.substring(0, 200);
            binding.setRemark(trimmed.isEmpty() ? null : trimmed);
        }
        bindingRepository.save(binding);
        
        // 7. 更新控制端用户的 deviceId
        controlUser.setDeviceId(deviceUser.getDeviceId());
        userRepository.save(controlUser);
        
        Map<String, Object> result = new HashMap<>();
        result.put("success", true);
        result.put("bindingId", binding.getId());
        result.put("controlUsername", controlUsername);
        result.put("deviceUsername", deviceUser.getUsername());
        result.put("deviceNickname", deviceNickname);
        result.put("deviceId", deviceUser.getDeviceId());
        result.put("status", "ACTIVE");
        result.put("message", "绑定成功");
        result.put("bindCompleteTime", binding.getBindCompleteTime());
        
        return result;
    }
    
    /**
     * 设备端验证二级密码
     * 修改逻辑：iOS输入二级密码后直接绑定成功，不需要Windows端输入二级密码
     * 绑定成功后推送消息给Windows
     */
    @Transactional
    public Map<String, Object> verifyDeviceBinding(Long bindingId, Long deviceUserId, String secondaryPassword) {
        // 查找绑定记录
        Optional<DeviceBinding> bindingOpt = bindingRepository.findById(bindingId);
        if (!bindingOpt.isPresent()) {
            throw new RuntimeException("绑定记录不存在");
        }
        
        DeviceBinding binding = bindingOpt.get();
        
        // 验证是否是该设备端的绑定
        if (!binding.getDeviceUserId().equals(deviceUserId)) {
            throw new RuntimeException("无权验证此绑定");
        }
        
        // 验证设备端用户
        Optional<User> deviceUserOpt = userRepository.findById(deviceUserId);
        if (!deviceUserOpt.isPresent()) {
            throw new RuntimeException("设备端用户不存在");
        }
        
        User deviceUser = deviceUserOpt.get();
        String deviceId = deviceUser.getDeviceId();
        String deviceUsername = deviceUser.getUsername();
        
        // 验证设备端的二级密码
        if (!passwordEncoder.matches(secondaryPassword, deviceUser.getSecondaryPassword())) {
            throw new RuntimeException("设备端二级密码错误");
        }
        
        // iOS输入二级密码后直接绑定成功
        binding.setDeviceVerified(true);
        binding.setControlVerified(true);  // 自动设置控制端已验证
        binding.setDeviceVerifyTime(LocalDateTime.now());
        binding.setControlVerifyTime(LocalDateTime.now());
        binding.setStatus("ACTIVE");
        binding.setBindCompleteTime(LocalDateTime.now());
        
        // 更新控制端用户的 device_id（复制设备端的 device_id）
        Optional<User> controlUserOpt = userRepository.findById(binding.getControlUserId());
        String controlUsername = binding.getControlUsername();
        String controlNickname = null;
        if (controlUserOpt.isPresent()) {
            User controlUser = controlUserOpt.get();
            controlUser.setDeviceId(deviceId);
            userRepository.save(controlUser);
            controlUsername = controlUser.getUsername();
            controlNickname = controlUser.getNickname();
        }
        
        bindingRepository.save(binding);
        
        // 推送绑定成功消息给Windows
        notifyBindingSuccess(deviceId, deviceUsername, controlUsername, controlNickname, binding.getStatus());
        
        Map<String, Object> result = new HashMap<>();
        result.put("success", true);
        result.put("bindingId", binding.getId());
        result.put("deviceId", deviceId);
        result.put("deviceVerified", true);
        result.put("controlVerified", true);
        result.put("status", "ACTIVE");
        result.put("message", "绑定成功！");
        result.put("bindCompleteTime", binding.getBindCompleteTime());
        
        return result;
    }
    
    /**
     * 发送绑定成功通知给Windows（单独推送给控制端用户）
     */
    private void notifyBindingSuccess(String deviceId, String iosUsername, String controlUsername, String controlNickname, String state) {
        try {
            Map<String, Object> notification = new HashMap<>();
            notification.put("type", "IOSBD");
            notification.put("deviceId", deviceId);
            notification.put("iosusername", iosUsername);
            notification.put("controlUsername", controlUsername);
            notification.put("controlNickname", controlNickname);
            notification.put("state", state);
            notification.put("timestamp", LocalDateTime.now().toString());
            
            System.out.println("========== 发送绑定消息到 /user/queue/binding ==========");
            System.out.println("目标用户(controlUsername): " + controlUsername);
            System.out.println("消息内容: " + notification);
            System.out.println("完整订阅地址: /user/" + controlUsername + "/queue/binding");
            System.out.println("=====================================================");
            
            // 单独推送给控制端用户（类似心跳消息方式）
            // Windows端需要订阅 /user/queue/binding 来接收此消息
            messagingTemplate.convertAndSendToUser(controlUsername, "/queue/binding", notification);
            
            System.out.println("========== 消息已发送! ==========");
            
            logger.info("绑定成功通知已单独推送给Windows: controlUsername={}, deviceId={}, iosUsername={}", 
                    controlUsername, deviceId, iosUsername);
        } catch (Exception e) {
            System.out.println("========== 发送绑定消息失败! ==========");
            System.out.println("错误信息: " + e.getMessage());
            e.printStackTrace();
            logger.error("发送绑定成功通知失败: controlUsername={}, error={}", controlUsername, e.getMessage());
        }
    }
    
    /**
     * 控制端验证二级密码
     * 要求：必须设备端先验证，控制端才能验证
     */
    @Transactional
    public Map<String, Object> verifyControlBinding(Long bindingId, Long controlUserId, String secondaryPassword) {
        // 查找绑定记录
        Optional<DeviceBinding> bindingOpt = bindingRepository.findById(bindingId);
        if (!bindingOpt.isPresent()) {
            throw new RuntimeException("绑定记录不存在");
        }
        
        DeviceBinding binding = bindingOpt.get();
        
        // 验证是否是该控制端的绑定
        if (!binding.getControlUserId().equals(controlUserId)) {
            throw new RuntimeException("无权验证此绑定");
        }
        
        // 【核心检查】必须设备端先验证
        if (!binding.getDeviceVerified()) {
            throw new RuntimeException("请先让设备端确认绑定");
        }
        
        // 获取设备端用户，验证二级密码
        Optional<User> deviceUserOpt = userRepository.findById(binding.getDeviceUserId());
        if (!deviceUserOpt.isPresent()) {
            throw new RuntimeException("设备端用户不存在");
        }
        
        User deviceUser = deviceUserOpt.get();
        
        // 控制端输入的是设备端的二级密码
        if (!passwordEncoder.matches(secondaryPassword, deviceUser.getSecondaryPassword())) {
            throw new RuntimeException("设备端二级密码错误");
        }
        
        // 标记控制端已验证
        binding.setControlVerified(true);
        binding.setControlVerifyTime(LocalDateTime.now());
        
        // 设备端已验证（前面已检查），现在控制端也验证了，绑定成功
        binding.setStatus("ACTIVE");
        binding.setBindCompleteTime(LocalDateTime.now());
        
        // 更新控制端用户的 device_id（复制设备端的 device_id）
        Optional<User> controlUserOpt = userRepository.findById(binding.getControlUserId());
        if (controlUserOpt.isPresent()) {
            User controlUser = controlUserOpt.get();
            controlUser.setDeviceId(deviceUser.getDeviceId());
            userRepository.save(controlUser);
        }
        
        bindingRepository.save(binding);
        
        Map<String, Object> result = new HashMap<>();
        result.put("success", true);
        result.put("bindingId", binding.getId());
        result.put("deviceId", deviceUser.getDeviceId());  // 返回设备ID
        result.put("deviceVerified", true);
        result.put("controlVerified", true);
        result.put("status", "ACTIVE");
        result.put("message", "绑定成功！");
        result.put("bindCompleteTime", binding.getBindCompleteTime());
        
        return result;
    }
    
    /**
     * 查询绑定状态
     */
    public Map<String, Object> getBindingStatus(Long bindingId) {
        Optional<DeviceBinding> bindingOpt = bindingRepository.findById(bindingId);
        if (!bindingOpt.isPresent()) {
            throw new RuntimeException("绑定记录不存在");
        }
        
        DeviceBinding binding = bindingOpt.get();
        
        Map<String, Object> result = new HashMap<>();
        result.put("bindingId", binding.getId());
        result.put("deviceVerified", binding.getDeviceVerified());
        result.put("controlVerified", binding.getControlVerified());
        result.put("status", binding.getStatus());
        result.put("deviceVerifyTime", binding.getDeviceVerifyTime());
        result.put("controlVerifyTime", binding.getControlVerifyTime());
        result.put("bindCompleteTime", binding.getBindCompleteTime());
        
        return result;
    }
    
    
    
    /**
     * 控制端查询待验证的绑定列表
     * 用于控制端在显示二维码后，查询是否有设备端已扫码创建的绑定
     */
    public List<Map<String, Object>> getControlPendingBindings(Long controlUserId) {
        List<DeviceBinding> bindings = bindingRepository.findByControlUserIdAndStatus(controlUserId, "PENDING");
        List<Map<String, Object>> result = new ArrayList<>();
        
        for (DeviceBinding binding : bindings) {
            // 只返回设备端已验证，但控制端未验证的绑定
            if (binding.getDeviceVerified() && !binding.getControlVerified()) {
                Optional<User> deviceUserOpt = userRepository.findById(binding.getDeviceUserId());
                if (deviceUserOpt.isPresent()) {
                    User deviceUser = deviceUserOpt.get();
                    Map<String, Object> bindingInfo = new HashMap<>();
                    bindingInfo.put("bindingId", binding.getId());
                    bindingInfo.put("deviceUsername", deviceUser.getUsername());
                    bindingInfo.put("deviceId", deviceUser.getDeviceId());
                    bindingInfo.put("deviceVerified", binding.getDeviceVerified());
                    bindingInfo.put("controlVerified", binding.getControlVerified());
                    bindingInfo.put("createdAt", binding.getCreatedAt());
                    bindingInfo.put("deviceVerifyTime", binding.getDeviceVerifyTime());
                    result.add(bindingInfo);
                }
            }
        }
        
        return result;
    }
    
    /**
     * 获取设备端的所有绑定
     */
    public List<Map<String, Object>> getDeviceBindings(Long deviceUserId) {
        List<DeviceBinding> bindings = bindingRepository.findByDeviceUserIdAndStatus(deviceUserId, "ACTIVE");
        List<Map<String, Object>> result = new ArrayList<>();
        
        for (DeviceBinding binding : bindings) {
            Optional<User> controlUserOpt = userRepository.findById(binding.getControlUserId());
            if (controlUserOpt.isPresent()) {
                User controlUser = controlUserOpt.get();
                Map<String, Object> bindingInfo = new HashMap<>();
                bindingInfo.put("bindingId", binding.getId());
                bindingInfo.put("controlUsername", controlUser.getUsername());
                bindingInfo.put("controlNickname", controlUser.getNickname());
                bindingInfo.put("remark", binding.getRemark());  // 添加备注字段
                // ⭐ 2026-07-11：createdAt 显式序列化成字符串（ISO）。iOS BindingItem.createdAt 是 String?，
                //   若 Jackson 把 LocalDateTime 序列化成数组/对象，strict Codable 会整体解码失败 → iOS「查看绑定」空白/报错。
                bindingInfo.put("createdAt",
                        binding.getCreatedAt() != null
                                ? binding.getCreatedAt().format(java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"))
                                : null);
                result.add(bindingInfo);
            }
        }
        
        return result;
    }
    
    /**
     * 获取控制端绑定的所有设备（含在线状态）
     * 控制端登录时调用
     * 按绑定时间降序排列（最后绑定的在前）
     */
    public List<Map<String, Object>> getControlBindingDevices(Long controlUserId) {
        List<DeviceBinding> bindings = bindingRepository.findByControlUserIdAndStatus(controlUserId, "ACTIVE");
        
        // 按绑定完成时间降序排序（最后绑定的在前）
        bindings.sort((a, b) -> {
            if (a.getBindCompleteTime() == null && b.getBindCompleteTime() == null) return 0;
            if (a.getBindCompleteTime() == null) return 1;
            if (b.getBindCompleteTime() == null) return -1;
            return b.getBindCompleteTime().compareTo(a.getBindCompleteTime());
        });
        
        List<Map<String, Object>> result = new ArrayList<>();
        
        for (DeviceBinding binding : bindings) {
            Optional<User> deviceUserOpt = userRepository.findById(binding.getDeviceUserId());
            if (deviceUserOpt.isPresent()) {
                User deviceUser = deviceUserOpt.get();
                String deviceId = deviceUser.getDeviceId();
                
                // 查询 Redis 在线状态（⭐ 2026-07-19：核对当前上报账号名，避免"设备覆盖"换绑后旧账号被误判成"在线"）
                boolean isOnline = deviceStateService.isDeviceOnlineForUser(deviceId, deviceUser.getUsername());
                
                Map<String, Object> bindingInfo = new HashMap<>();
                bindingInfo.put("bindingId", binding.getId());
                bindingInfo.put("deviceUsername", deviceUser.getUsername());
                bindingInfo.put("deviceNickname", deviceUser.getNickname());
                bindingInfo.put("deviceId", deviceId);
                bindingInfo.put("online", isOnline);
                bindingInfo.put("remark", binding.getRemark());  // 添加备注字段
                bindingInfo.put("bindTime", binding.getBindCompleteTime());
                
                // 添加 iOS 设备的激活等级信息
                // OTG 设备：老 OTG码 开通有效按最高级 4 算（OtgTrialService.otgLevel）
                int otgLevel = OtgTrialService.isOtgDeviceId(deviceId) ? OtgTrialService.otgLevel(deviceUser) : 0;
                bindingInfo.put("activated", deviceUser.isActivationValid() || otgLevel > 0);
                bindingInfo.put("activationLevel", otgLevel > 0 ? Integer.valueOf(otgLevel) : deviceUser.getActivationLevel());
                bindingInfo.put("activationLevelName", deviceUser.getActivationLevelName());
                bindingInfo.put("activationExpireAt", deviceUser.getActivationExpireAt());
                bindingInfo.put("srtFull", srtPointsService.isSrtFullUsable(deviceUser));   // PC 设备列表：Android-srt 开通全码显示「原画质」
                putExpireFields(bindingInfo, deviceUser);
                
                // 判断是否是日试用码激活
                boolean isDailyTrial = false;
                if (deviceUser.getActivationCodeId() != null) {
                    ActivationCode code = activationCodeRepository.findById(deviceUser.getActivationCodeId()).orElse(null);
                    if (code != null && code.getCodeType() != null && code.getCodeType() == 3) {
                        isDailyTrial = true;
                    }
                }
                bindingInfo.put("isDailyTrial", isDailyTrial);
                
                // 计算剩余有效时间（秒）
                long remainingSeconds = 0;
                if (deviceUser.isActivationValid() && deviceUser.getActivationExpireAt() != null) {
                    remainingSeconds = java.time.Duration.between(
                            LocalDateTime.now(), 
                            deviceUser.getActivationExpireAt()
                    ).getSeconds();
                    remainingSeconds = Math.max(0, remainingSeconds);
                }
                bindingInfo.put("activationRemainingSeconds", remainingSeconds);
                if (deviceUser.isTrialCardOnly()) {   // 原会员到期了、叠加的日试用还没到期 → 按日试用显示
                    bindingInfo.put("activated", true);
                    if (otgLevel == 0) bindingInfo.put("activationLevel", deviceUser.getTrialCardLevel());
                    bindingInfo.put("activationLevelName", com.example.aidevicecontrol.util.LevelNames.name(deviceUser.getTrialCardLevel()));
                    bindingInfo.put("isDailyTrial", true);
                    bindingInfo.put("activationRemainingSeconds", Math.max(0, java.time.Duration.between(
                            LocalDateTime.now(), deviceUser.getTrialCardExpireAt()).getSeconds()));
                }
                
                result.add(bindingInfo);
            }
        }
        
        return result;
    }
    
    /**
     * 解绑
     * 需要验证二级密码
     */
    @Transactional
    public void unbindDevice(Long bindingId, Long deviceUserId, String secondaryPassword) {
        Optional<DeviceBinding> bindingOpt = bindingRepository.findById(bindingId);
        if (!bindingOpt.isPresent()) {
            throw new RuntimeException("绑定关系不存在");
        }
        
        DeviceBinding binding = bindingOpt.get();
        if (!binding.getDeviceUserId().equals(deviceUserId)) {
            throw new RuntimeException("无权解绑该控制端");
        }
        
        // 验证二级密码
        Optional<User> deviceUserOpt = userRepository.findById(deviceUserId);
        if (!deviceUserOpt.isPresent()) {
            throw new RuntimeException("设备端用户不存在");
        }
        User deviceUser = deviceUserOpt.get();
        if (!passwordEncoder.matches(secondaryPassword, deviceUser.getSecondaryPassword())) {
            throw new RuntimeException("二级密码错误");
        }
        
        // 获取设备ID和控制端用户名（用于发送通知）
        String deviceId = binding.getDeviceId();
        String controlUsername = binding.getControlUsername();
        
        // 1. 清空控制端用户的 deviceId
        Optional<User> controlUserOpt = userRepository.findById(binding.getControlUserId());
        if (controlUserOpt.isPresent()) {
            User controlUser = controlUserOpt.get();
            controlUser.setDeviceId(null);
            userRepository.save(controlUser);
        }
        
        // 2. 更新绑定记录状态
        binding.setStatus("INACTIVE");
        binding.setDeviceVerified(false);
        binding.setControlVerified(false);
        binding.setBindCompleteTime(null);
        bindingRepository.save(binding);
        
        // 3. 发送WebSocket通知，告知控制端已被解绑
        notifyUnbind(deviceId, controlUsername, bindingId);
    }
    
    /**
     * Windows端单方面解绑（不需要iOS端二级密码）
     * 只验证Windows账号密码，由Controller层完成
     * 
     * @param bindingId 绑定ID
     * @param controlUserId Windows控制端用户ID
     */
    public void windowsUnbind(Long bindingId, Long controlUserId) {
        Optional<DeviceBinding> bindingOpt = bindingRepository.findById(bindingId);
        if (!bindingOpt.isPresent()) {
            throw new RuntimeException("绑定关系不存在");
        }
        
        DeviceBinding binding = bindingOpt.get();
        
        // 验证是否是该控制端的绑定关系
        if (!binding.getControlUserId().equals(controlUserId)) {
            throw new RuntimeException("无权解绑该设备");
        }
        
        // 获取设备ID和iOS用户名（用于发送通知）
        String deviceId = binding.getDeviceId();
        String controlUsername = binding.getControlUsername();
        
        // 获取iOS用户名
        String iosUsername = "";
        Optional<User> iosUserOpt = userRepository.findById(binding.getDeviceUserId());
        if (iosUserOpt.isPresent()) {
            iosUsername = iosUserOpt.get().getUsername();
        }
        
        // 1. 清空控制端用户的 deviceId
        Optional<User> controlUserOpt = userRepository.findById(controlUserId);
        if (controlUserOpt.isPresent()) {
            User controlUser = controlUserOpt.get();
            controlUser.setDeviceId(null);
            userRepository.save(controlUser);
        }
        
        // 2. 更新绑定记录状态
        binding.setStatus("INACTIVE");
        binding.setDeviceVerified(false);
        binding.setControlVerified(false);
        binding.setBindCompleteTime(null);
        bindingRepository.save(binding);
        
        // 3. 发送WebSocket通知给iOS端，告知已被控制端解绑
        notifyWindowsUnbindToIos(deviceId, iosUsername, controlUsername, bindingId);
        
        logger.info("Windows单方面解绑成功: bindingId={}, controlUsername={}, iosUsername={}", 
                bindingId, controlUsername, iosUsername);
    }
    
    /**
     * 发送Windows解绑通知给iOS端
     */
    private void notifyWindowsUnbindToIos(String deviceId, String iosUsername, String controlUsername, Long bindingId) {
        try {
            Map<String, Object> notification = new HashMap<>();
            notification.put("type", "WINDOWS_UNBIND");
            notification.put("deviceId", deviceId);
            notification.put("controlUsername", controlUsername);
            notification.put("bindingId", bindingId);
            notification.put("message", "控制端 " + controlUsername + " 已解除绑定");
            notification.put("timestamp", java.time.LocalDateTime.now().toString());
            
            // 发送到iOS设备专用频道
            messagingTemplate.convertAndSend("/topic/device/" + deviceId, notification);
            
            logger.info("已发送Windows解绑通知到iOS: deviceId={}, iosUsername={}", deviceId, iosUsername);
        } catch (Exception e) {
            logger.error("发送Windows解绑通知失败: {}", e.getMessage());
        }
    }
    
    /**
     * 发送解绑通知到设备专用频道
     * 告知控制端已被解绑
     */
    private void notifyUnbind(String deviceId, String controlUsername, Long bindingId) {
        try {
            Map<String, Object> notification = new HashMap<>();
            notification.put("type", "UNBIND");
            notification.put("deviceId", deviceId);
            notification.put("controlUsername", controlUsername);
            notification.put("bindingId", bindingId);
            notification.put("message", "您已被设备端解除绑定");
            notification.put("timestamp", LocalDateTime.now().toString());
            
            // 发送到设备专用频道，控制端订阅此频道可收到通知
            messagingTemplate.convertAndSend("/topic/device/" + deviceId + "/config", notification);
            
            logger.info("解绑通知已发送: deviceId={}, controlUsername={}, bindingId={}", 
                    deviceId, controlUsername, bindingId);
        } catch (Exception e) {
            logger.error("发送解绑通知失败: deviceId={}, error={}", deviceId, e.getMessage());
        }
    }
    
    /**
     * Windows端给iOS账号设置备注
     * @param controlUsername 控制端账号（Windows）
     * @param deviceUsername 设备端账号（iOS）
     * @param remark 备注内容
     */
    @Transactional
    public Map<String, Object> setBindingRemark(String controlUsername, String deviceUsername, String remark) {
        // 查找控制端用户
        Optional<User> controlUserOpt = userRepository.findByUsername(controlUsername);
        if (!controlUserOpt.isPresent()) {
            throw new RuntimeException("控制端用户不存在");
        }
        User controlUser = controlUserOpt.get();
        
        // 查找设备端用户
        Optional<User> deviceUserOpt = userRepository.findByUsername(deviceUsername);
        if (!deviceUserOpt.isPresent()) {
            throw new RuntimeException("设备端用户不存在");
        }
        User deviceUser = deviceUserOpt.get();
        
        // 查找绑定记录
        Optional<DeviceBinding> bindingOpt = bindingRepository.findByDeviceUserIdAndControlUserId(
                deviceUser.getId(), controlUser.getId());
        if (!bindingOpt.isPresent()) {
            throw new RuntimeException("未找到绑定关系");
        }
        
        DeviceBinding binding = bindingOpt.get();
        if (!"ACTIVE".equals(binding.getStatus())) {
            throw new RuntimeException("绑定关系未生效");
        }
        
        // 设置备注
        binding.setRemark(remark);
        bindingRepository.save(binding);
        
        Map<String, Object> result = new HashMap<>();
        result.put("success", true);
        result.put("bindingId", binding.getId());
        result.put("controlUsername", controlUsername);
        result.put("deviceUsername", deviceUsername);
        result.put("remark", remark);
        result.put("message", "备注设置成功");
        
        return result;
    }
    
    /**
     * Windows端删除绑定
     * 
     * @param controlUsername 控制端账号（Windows）
     * @param deviceUsername 设备端账号（iOS）
     */
    @Transactional
    public Map<String, Object> deleteBindingByControl(String controlUsername, String deviceUsername) {
        // 查找控制端用户
        Optional<User> controlUserOpt = userRepository.findByUsername(controlUsername);
        if (!controlUserOpt.isPresent()) {
            throw new RuntimeException("控制端用户不存在");
        }
        User controlUser = controlUserOpt.get();
        
        if (controlUser.getUserType() != UserType.VIP_CONTROL) {
            throw new RuntimeException("该账号不是控制端");
        }
        
        // 查找设备端用户
        Optional<User> deviceUserOpt = userRepository.findByUsername(deviceUsername);
        if (!deviceUserOpt.isPresent()) {
            throw new RuntimeException("设备端用户不存在");
        }
        User deviceUser = deviceUserOpt.get();
        
        // 查找绑定记录
        Optional<DeviceBinding> bindingOpt = bindingRepository.findByDeviceUserIdAndControlUserId(
                deviceUser.getId(), controlUser.getId());
        if (!bindingOpt.isPresent()) {
            throw new RuntimeException("未找到绑定关系");
        }
        
        DeviceBinding binding = bindingOpt.get();
        Long bindingId = binding.getId();
        String deviceId = binding.getDeviceId();
        
        // 清空控制端用户的 deviceId
        controlUser.setDeviceId(null);
        userRepository.save(controlUser);
        
        // 更新绑定记录状态为INACTIVE（解绑）
        binding.setStatus("INACTIVE");
        binding.setDeviceVerified(false);
        binding.setControlVerified(false);
        binding.setBindCompleteTime(null);
        bindingRepository.save(binding);
        
        logger.info("Windows端删除绑定: controlUsername={}, deviceUsername={}, bindingId={}", 
                controlUsername, deviceUsername, bindingId);
        
        // 发送WebSocket通知给设备端
        try {
            Map<String, Object> notification = new HashMap<>();
            notification.put("type", "BINDING_DELETED");
            notification.put("deviceId", deviceId);
            notification.put("controlUsername", controlUsername);
            notification.put("bindingId", bindingId);
            notification.put("message", "控制端已解除绑定");
            notification.put("timestamp", LocalDateTime.now().toString());
            
            messagingTemplate.convertAndSend("/topic/device/" + deviceId + "/config", notification);
            
            logger.info("绑定删除通知已发送: deviceId={}, controlUsername={}, bindingId={}", 
                    deviceId, controlUsername, bindingId);
        } catch (Exception e) {
            logger.error("发送绑定删除通知失败: deviceId={}, error={}", deviceId, e.getMessage());
        }
        
        Map<String, Object> result = new HashMap<>();
        result.put("success", true);
        result.put("bindingId", bindingId);
        result.put("controlUsername", controlUsername);
        result.put("deviceUsername", deviceUsername);
        result.put("message", "绑定删除成功");
        
        return result;
    }
    
    /**
     * 查询控制端账号对应的设备端在线状态
     * @param controlUsernames 控制端账号列表
     * @return 在线状态列表（每个控制端账号会返回其所有绑定设备的状态）
     */
    public List<Map<String, Object>> getControlBindingsOnlineStatus(List<String> controlUsernames) {
        List<Map<String, Object>> result = new ArrayList<>();
        
        for (String controlUsername : controlUsernames) {
            // 查找控制端用户
            Optional<User> controlUserOpt = userRepository.findByUsername(controlUsername);
            if (!controlUserOpt.isPresent()) {
                Map<String, Object> statusInfo = new HashMap<>();
                statusInfo.put("controlUsername", controlUsername);
                statusInfo.put("deviceUsername", null);
                statusInfo.put("deviceId", null);
                statusInfo.put("online", false);
                statusInfo.put("bound", false);
                statusInfo.put("message", "控制端账号不存在");
                result.add(statusInfo);
                continue;
            }
            
            User controlUser = controlUserOpt.get();
            
            // 查找该控制端绑定的所有设备端（ACTIVE 状态）
            List<DeviceBinding> bindings = bindingRepository.findByControlUserIdAndStatus(
                    controlUser.getId(), "ACTIVE");
            
            if (bindings.isEmpty()) {
                Map<String, Object> statusInfo = new HashMap<>();
                statusInfo.put("controlUsername", controlUsername);
                statusInfo.put("deviceUsername", null);
                statusInfo.put("deviceId", null);
                statusInfo.put("online", false);
                statusInfo.put("bound", false);
                statusInfo.put("message", "未绑定设备");
                result.add(statusInfo);
                continue;
            }
            
            // 遍历所有绑定的设备，为每个设备创建一条状态记录
            for (DeviceBinding binding : bindings) {
                Map<String, Object> statusInfo = new HashMap<>();
                statusInfo.put("controlUsername", controlUsername);
                
                Optional<User> deviceUserOpt = userRepository.findById(binding.getDeviceUserId());
                
                if (!deviceUserOpt.isPresent()) {
                    statusInfo.put("deviceUsername", null);
                    statusInfo.put("deviceNickname", null);  // 返回iOS昵称
                    statusInfo.put("deviceId", binding.getDeviceId());
                    statusInfo.put("online", false);
                    statusInfo.put("bound", true);
                    statusInfo.put("bindingId", binding.getId());
                    statusInfo.put("remark", binding.getRemark());  // 返回备注
                    // ⭐ 设备等级 — 设备用户不存在时统一回退试用
                    statusInfo.put("activationLevel", 0);
                    statusInfo.put("message", "设备端用户不存在");
                    result.add(statusInfo);
                    continue;
                }

                User deviceUser = deviceUserOpt.get();
                String deviceId = deviceUser.getDeviceId();

                // 查询 Redis 在线状态（⭐ 2026-07-19：核对当前上报账号名，避免"设备覆盖"换绑后旧账号被误判成"在线"）
                boolean isOnline = deviceStateService.isDeviceOnlineForUser(deviceId, deviceUser.getUsername());

                statusInfo.put("deviceUsername", deviceUser.getUsername());
                statusInfo.put("deviceNickname", deviceUser.getNickname());  // 返回iOS昵称
                statusInfo.put("deviceId", deviceId);
                statusInfo.put("online", isOnline);
                statusInfo.put("bound", true);
                statusInfo.put("bindingId", binding.getId());
                statusInfo.put("remark", binding.getRemark());  // 返回备注
                statusInfo.put("message", isOnline ? "设备在线" : "设备离线");

                // ⭐ 设备激活等级 (整数) — 切换账号弹框 list item 显示用
                //   规则: 未激活 / 已过期 / level == null || 0  → 0 (PC 客户端会显示"试用")
                //   ⚠️ 不返回 activationLevelName 字段:
                //      User.getActivationLevelName 给的是"标清/高清/超清/4K", 但 PC 客户端的 quality_type
                //      口径是 "高清/超清/超高清/超高帧" (level 1-4). 两套命名冲突 — 前端按整数自己映射避免误差.
                Integer level = deviceUser.getActivationLevel();
                boolean activeAndValid = deviceUser.isActivationValid();
                if (!activeAndValid || level == null) {
                    level = 0;
                }
                if (deviceUser.isTrialCardOnly()) {   // 原会员到期了、叠加的日试用还没到期
                    level = deviceUser.getTrialCardLevel();
                    activeAndValid = true;
                }
                if (OtgTrialService.isOtgDeviceId(deviceId)) level = Math.max(level, OtgTrialService.otgLevel(deviceUser));
                statusInfo.put("activationLevel", level);
                statusInfo.put("activated", activeAndValid);
                // 切换账号弹框：Android-srt 开通 SRT全码 显示「原画质」（最高等级）
                statusInfo.put("srtFull", srtPointsService.isSrtFullUsable(deviceUser));
                boolean dailyTrial = false;
                if (deviceUser.getActivationCodeId() != null) {
                    ActivationCode code = activationCodeRepository.findById(deviceUser.getActivationCodeId()).orElse(null);
                    dailyTrial = code != null && code.getCodeType() != null && code.getCodeType() == 3;
                }
                statusInfo.put("isDailyTrial", dailyTrial || deviceUser.isTrialCardOnly());
                putExpireFields(statusInfo, deviceUser);

                result.add(statusInfo);
            }
        }
        
        return result;
    }

    /** 切换账号列表：到期时间、是否已到期。永久会员 expire 为空。 */
    private static void putExpireFields(Map<String, Object> m, User deviceUser) {
        if (deviceUser == null) {
            m.put("activationExpireAt", null);
            m.put("activationExpired", false);
            return;
        }
        if (deviceUser.isTrialCardOnly()) {
            m.put("activationExpireAt", deviceUser.getTrialCardExpireAt());
            m.put("activationExpired", false);
            return;
        }
        m.put("activationExpireAt", deviceUser.getActivationExpireAt());
        boolean expired = deviceUser.getActivated() != null && deviceUser.getActivated() == 1
                && deviceUser.getActivationExpireAt() != null
                && !deviceUser.isActivationValid();
        m.put("activationExpired", expired);
    }
}

