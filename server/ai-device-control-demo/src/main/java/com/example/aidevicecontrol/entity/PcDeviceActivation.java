package com.example.aidevicecontrol.entity;

import jakarta.persistence.*;
import jakarta.validation.constraints.Size;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

import java.time.LocalDateTime;

/**
 * PC端设备激活实体类
 * 
 * PC端等级按设备管理，一个PC设备可对应多个PC账号。
 * 等级说明：
 * - 1=豪华版（永久，无到期时间）
 * - 2=至尊版（有到期时间，到期后降为豪华版）
 * 
 * 登录逻辑：
 * - 前端传 level=1：永远登录成功，返回等级1
 * - 前端传 level=2：
 *   - 设备首次：自动创建记录，到期=1个月后，登录成功
 *   - 设备未到期：登录成功，返回等级2
 *   - 设备已到期：登录失败，提示联系管理员
 */
@Entity
@Table(name = "pc_device_activations", indexes = {
    @Index(name = "idx_pc_device_id", columnList = "pc_device_id", unique = true)
})
public class PcDeviceActivation {
    
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    
    // PC端设备号（唯一）
    @Size(max = 128)
    @Column(name = "pc_device_id", unique = true, nullable = false, length = 128)
    private String pcDeviceId;
    
    // 激活等级: 1=豪华版, 2=至尊版
    @Column(name = "activation_level", nullable = false)
    private Integer activationLevel = 1;
    
    // 激活时间（首次至尊版激活时间）
    @Column(name = "activation_time")
    private LocalDateTime activationTime;
    
    // 至尊版到期时间（豪华版无到期时间）
    @Column(name = "activation_expire_at")
    private LocalDateTime activationExpireAt;
    
    @CreationTimestamp
    @Column(name = "created_at")
    private LocalDateTime createdAt;
    
    @UpdateTimestamp
    @Column(name = "updated_at")
    private LocalDateTime updatedAt;
    
    // 构造函数
    public PcDeviceActivation() {}
    
    public PcDeviceActivation(String pcDeviceId, Integer activationLevel) {
        this.pcDeviceId = pcDeviceId;
        this.activationLevel = activationLevel;
    }
    
    // Getters and Setters
    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    
    public String getPcDeviceId() { return pcDeviceId; }
    public void setPcDeviceId(String pcDeviceId) { this.pcDeviceId = pcDeviceId; }
    
    public Integer getActivationLevel() { return activationLevel; }
    public void setActivationLevel(Integer activationLevel) { this.activationLevel = activationLevel; }
    
    public LocalDateTime getActivationTime() { return activationTime; }
    public void setActivationTime(LocalDateTime activationTime) { this.activationTime = activationTime; }
    
    public LocalDateTime getActivationExpireAt() { return activationExpireAt; }
    public void setActivationExpireAt(LocalDateTime activationExpireAt) { this.activationExpireAt = activationExpireAt; }
    
    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
    
    public LocalDateTime getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(LocalDateTime updatedAt) { this.updatedAt = updatedAt; }
    
    // ==================== 辅助方法 ====================
    
    /**
     * 获取等级名称
     */
    public String getActivationLevelName() {
        if (activationLevel == null) return "豪华版";
        switch (activationLevel) {
            case 1: return "豪华版";
            case 2: return "至尊版";
            default: return "豪华版";
        }
    }
    
    /**
     * 判断至尊版是否有效（未到期）
     * 豪华版永远有效
     */
    public boolean isSupremeValid() {
        if (activationLevel == null || activationLevel != 2) return false;
        if (activationExpireAt == null) return false;
        return LocalDateTime.now().isBefore(activationExpireAt);
    }
    
    /**
     * 判断设备是否可以使用指定等级
     * @param requestedLevel 请求的等级 1=豪华版, 2=至尊版
     * @return true=可以使用
     */
    public boolean canUseLevel(int requestedLevel) {
        if (requestedLevel == 1) return true; // 豪华版永远可用
        if (requestedLevel == 2) return isSupremeValid(); // 至尊版需要检查到期
        return false;
    }
    
    // 等级常量
    public static final int LEVEL_LUXURY = 1;     // 豪华版
    public static final int LEVEL_SUPREME = 2;    // 至尊版
}
