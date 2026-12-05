package com.example.aidevicecontrol.repository;

import com.example.aidevicecontrol.entity.StreamIpConfig;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface StreamIpConfigRepository extends JpaRepository<StreamIpConfig, Long> {

    /**
     * 查找指定运营商类型且启用的IP配置（按优先级排序）
     */
    List<StreamIpConfig> findByCarrierTypeAndEnabledTrueOrderByPriorityAsc(String carrierType);

    /**
     * 查找所有启用的IP配置（按优先级排序）
     */
    List<StreamIpConfig> findByEnabledTrueOrderByPriorityAsc();

    /**
     * 根据IP地址查找
     */
    Optional<StreamIpConfig> findByIpAddress(String ipAddress);

    /**
     * 查找指定运营商或通用类型的IP配置（用于匹配）
     * 先匹配特定运营商，再匹配通用类型
     */
    @Query("SELECT s FROM StreamIpConfig s WHERE s.enabled = true " +
           "AND (s.carrierType = :carrierType OR s.carrierType = 'ALL') " +
           "ORDER BY CASE WHEN s.carrierType = :carrierType THEN 0 ELSE 1 END, s.priority ASC")
    List<StreamIpConfig> findByCarrierTypeOrAllOrderByPriority(@Param("carrierType") String carrierType);

    /**
     * 查找所有配置（按运营商类型和优先级排序）
     */
    List<StreamIpConfig> findAllByOrderByCarrierTypeAscPriorityAsc();
}

