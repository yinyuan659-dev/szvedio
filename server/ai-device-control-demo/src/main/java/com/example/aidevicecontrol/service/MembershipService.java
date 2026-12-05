package com.example.aidevicecontrol.service;

import com.example.aidevicecontrol.entity.MembershipOrder;
import com.example.aidevicecontrol.entity.User;
import com.example.aidevicecontrol.enums.MembershipType;
import com.example.aidevicecontrol.enums.OrderStatus;
import com.example.aidevicecontrol.enums.UserStatus;
import com.example.aidevicecontrol.repository.MembershipOrderRepository;
import com.example.aidevicecontrol.repository.UserRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

@Service
public class MembershipService {
    
    @Autowired
    private UserRepository userRepository;
    
    @Autowired
    private MembershipOrderRepository orderRepository;
    
    /**
     * 开通永久会员
     */
    @Transactional
    public void upgradeToPermanent(String deviceId, BigDecimal amount) {
        List<User> users = userRepository.findByDeviceId(deviceId);
        if (users.isEmpty()) {
            throw new RuntimeException("设备未注册");
        }
        
        LocalDateTime now = LocalDateTime.now();
        
        // 创建订单
        MembershipOrder order = new MembershipOrder();
        order.setUserId(users.get(0).getId());
        order.setDeviceId(deviceId);
        order.setOrderType(MembershipType.PERMANENT);
        order.setAmount(amount);
        order.setOrderStatus(OrderStatus.PAID);
        order.setPaymentTime(now);
        orderRepository.save(order);
        
        // 更新所有关联用户的会员状态
        for (User user : users) {
            user.setMembershipType(MembershipType.PERMANENT);
            user.setMembershipStartTime(now);
            user.setMembershipEndTime(null); // 永久会员无结束时间
            user.setStatus(UserStatus.ACTIVE);
        }
        
        userRepository.saveAll(users);
    }
    
    /**
     * 开通按月会员
     */
    @Transactional
    public void upgradeToMonthly(String deviceId, int months, BigDecimal amount) {
        List<User> users = userRepository.findByDeviceId(deviceId);
        if (users.isEmpty()) {
            throw new RuntimeException("设备未注册");
        }
        
        LocalDateTime now = LocalDateTime.now();
        LocalDateTime endTime = now.plusMonths(months);
        
        // 创建订单
        MembershipOrder order = new MembershipOrder();
        order.setUserId(users.get(0).getId());
        order.setDeviceId(deviceId);
        order.setOrderType(MembershipType.MONTHLY);
        order.setMonths(months);
        order.setAmount(amount);
        order.setOrderStatus(OrderStatus.PAID);
        order.setPaymentTime(now);
        orderRepository.save(order);
        
        // 更新所有关联用户的会员状态
        for (User user : users) {
            user.setMembershipType(MembershipType.MONTHLY);
            user.setMembershipStartTime(now);
            user.setMembershipEndTime(endTime);
            user.setStatus(UserStatus.ACTIVE);
        }
        
        userRepository.saveAll(users);
    }
    
    /**
     * 调整试用时间
     */
    @Transactional
    public void adjustTrialPeriod(String deviceId, int newTrialDays) {
        List<User> users = userRepository.findByDeviceId(deviceId);
        if (users.isEmpty()) {
            throw new RuntimeException("设备未注册");
        }
        
        for (User user : users) {
            if (user.getMembershipType() == MembershipType.TRIAL) {
                LocalDateTime newTrialEnd = user.getTrialStartTime().plusDays(newTrialDays);
                user.setTrialEndTime(newTrialEnd);
                user.setTrialDurationDays(newTrialDays);
                user.setStatus(UserStatus.ACTIVE);
            }
        }
        
        userRepository.saveAll(users);
    }
    
    /**
     * 检查会员状态
     */
    public UserStatus checkMembershipStatus(String deviceId) {
        List<User> users = userRepository.findByDeviceId(deviceId);
        if (users.isEmpty()) {
            return UserStatus.EXPIRED;
        }
        
        User user = users.get(0); // 采集端和控制端状态一致
        LocalDateTime now = LocalDateTime.now();
        
        switch (user.getMembershipType()) {
            case TRIAL:
                return (user.getTrialEndTime() != null && user.getTrialEndTime().isAfter(now)) 
                    ? UserStatus.ACTIVE : UserStatus.EXPIRED;
                    
            case PERMANENT:
                return UserStatus.ACTIVE; // 永久会员永远有效
                
            case MONTHLY:
                return (user.getMembershipEndTime() != null && user.getMembershipEndTime().isAfter(now)) 
                    ? UserStatus.ACTIVE : UserStatus.EXPIRED;
                    
            default:
                return UserStatus.EXPIRED;
        }
    }
}