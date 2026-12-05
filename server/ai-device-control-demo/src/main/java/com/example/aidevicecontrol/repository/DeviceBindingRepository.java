package com.example.aidevicecontrol.repository;

import com.example.aidevicecontrol.entity.DeviceBinding;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface DeviceBindingRepository extends JpaRepository<DeviceBinding, Long> {
    List<DeviceBinding> findByDeviceUserIdAndStatus(Long deviceUserId, String status);
    List<DeviceBinding> findByControlUserIdAndStatus(Long controlUserId, String status);
    Optional<DeviceBinding> findByDeviceUserIdAndControlUserId(Long deviceUserId, Long controlUserId);
    Optional<DeviceBinding> findByControlUserIdAndDeviceUserIdAndStatus(Long controlUserId, Long deviceUserId, String status);
    long countByDeviceUserIdAndStatus(Long deviceUserId, String status);
    long countByControlUserIdAndStatus(Long controlUserId, String status);
    
    // 按设备端用户ID查找所有绑定
    List<DeviceBinding> findByDeviceUserId(Long deviceUserId);
    
    // 按设备端用户ID删除所有绑定
    void deleteByDeviceUserId(Long deviceUserId);
    
    // 按控制端用户ID查找所有绑定
    List<DeviceBinding> findByControlUserId(Long controlUserId);
    
    // 按控制端用户ID删除所有绑定
    void deleteByControlUserId(Long controlUserId);
}

