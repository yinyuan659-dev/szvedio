package com.example.aidevicecontrol.repository;

import com.example.aidevicecontrol.entity.MembershipOrder;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface MembershipOrderRepository extends JpaRepository<MembershipOrder, Long> {
    
    List<MembershipOrder> findByDeviceId(String deviceId);
    
    List<MembershipOrder> findByUserId(Long userId);
    
    // 按用户ID删除所有订单
    void deleteByUserId(Long userId);
    
    // 按设备ID删除所有订单
    void deleteByDeviceId(String deviceId);
}