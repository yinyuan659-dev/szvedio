package com.example.aidevicecontrol.repository;

import com.example.aidevicecontrol.entity.PcDeviceActivation;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface PcDeviceActivationRepository extends JpaRepository<PcDeviceActivation, Long> {
    
    /**
     * 根据PC设备号查找
     */
    Optional<PcDeviceActivation> findByPcDeviceId(String pcDeviceId);
    
    /**
     * 检查PC设备号是否存在
     */
    boolean existsByPcDeviceId(String pcDeviceId);
    
    /**
     * 查询所有至尊版设备（用于管理）
     */
    Page<PcDeviceActivation> findByActivationLevelOrderByCreatedAtDesc(Integer activationLevel, Pageable pageable);
    
    /**
     * 查询所有设备（分页）
     */
    Page<PcDeviceActivation> findAllByOrderByCreatedAtDesc(Pageable pageable);
    
    /**
     * 根据设备号模糊搜索
     */
    @Query("SELECT d FROM PcDeviceActivation d WHERE d.pcDeviceId LIKE %:keyword%")
    Page<PcDeviceActivation> searchByDeviceId(@Param("keyword") String keyword, Pageable pageable);
    
    /**
     * 根据设备号列表查找（分页，用于PC账号搜索后过滤设备）
     */
    @Query("SELECT d FROM PcDeviceActivation d WHERE d.pcDeviceId IN :deviceIds ORDER BY d.createdAt DESC")
    Page<PcDeviceActivation> findByPcDeviceIdInOrderByCreatedAtDesc(@Param("deviceIds") Collection<String> deviceIds, Pageable pageable);

    /**
     * 根据设备号列表和等级查找（分页）
     */
    @Query("SELECT d FROM PcDeviceActivation d WHERE d.pcDeviceId IN :deviceIds AND d.activationLevel = :level ORDER BY d.createdAt DESC")
    Page<PcDeviceActivation> findByPcDeviceIdInAndLevelOrderByCreatedAtDesc(@Param("deviceIds") Collection<String> deviceIds, @Param("level") Integer level, Pageable pageable);

    /**
     * 查询已到期的至尊版设备
     */
    @Query("SELECT d FROM PcDeviceActivation d WHERE d.activationLevel = 2 AND d.activationExpireAt < CURRENT_TIMESTAMP")
    List<PcDeviceActivation> findExpiredSupremeDevices();
    
    /**
     * 统计各等级设备数
     */
    long countByActivationLevel(Integer activationLevel);
}
