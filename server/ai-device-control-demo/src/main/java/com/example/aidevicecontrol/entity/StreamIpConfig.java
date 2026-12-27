package com.example.aidevicecontrol.entity;

import jakarta.persistence.*;
import java.time.LocalDateTime;

/**
 * 推流IP配置表
 * 用于管理不同运营商对应的推流服务器IP
 */
@Entity
@Table(name = "stream_ip_config")
public class StreamIpConfig {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /**
     * 推流IP地址
     */
    @Column(name = "ip_address", nullable = false, length = 50)
    private String ipAddress;

    /**
     * 推流端口（默认1935）
     */
    @Column(name = "port")
    private Integer port = 1935;

    /**
     * 支持的运营商类型
     * ALL - 全部运营商（三网通用）
     * TELECOM - 电信
     * MOBILE - 移动
     * UNICOM - 联通
     * BROADCAST - 广电
     * OTHER - 其他
     */
    @Column(name = "carrier_type", nullable = false, length = 20)
    private String carrierType;

    /**
     * 优先级（数字越小优先级越高）
     * 同一运营商有多个IP时，按优先级选择
     */
    @Column(name = "priority")
    private Integer priority = 100;

    /**
     * 备注/名称
     */
    @Column(name = "remark", length = 200)
    private String remark;

    /**
     * 是否启用
     */
    @Column(name = "enabled")
    private Boolean enabled = true;

    /**
     * 最大推流连接数（默认50）
     * 当节点当前连接数达到此值时，不再分配新用户
     */
    @Column(name = "max_connections")
    private Integer maxConnections = 50;

    /**
     * 最大带宽（Mbps）；NULL / 0 = 没填（SRT 节点表里同一台机器填了就用那边的，都没填就不按带宽判断），
     * 见 {@link com.example.aidevicecontrol.service.NodeBandwidthService}
     */
    @Column(name = "bandwidth_mbps")
    private Integer bandwidthMbps;

    /** 带宽最高用到百分之几，到了自动分配就去下一台；NULL 按 90 */
    @Column(name = "bandwidth_pct")
    private Integer bandwidthPct;

    /**
     * 节点级别掩码（见 {@link com.example.aidevicecontrol.util.NodeLevel}）：1 = 会员级别 1（1920 以下），
     * 2 = 会员级别 2（1920 及以上），4 = 非会员，可相加；老数据 NULL 按 1
     */
    @Column(name = "node_level")
    private Integer nodeLevel = 1;

    /**
     * OTG 专版分组（和 node_level 分开，见 {@link com.example.aidevicecontrol.util.NodeLevel}）：1 = OTG 会员，2 = OTG 非会员，
     * 3 = 两组都在；NULL / 0 = 不给 OTG
     */
    @Column(name = "otg_group")
    private Integer otgGroup;

    /**
     * ToDesk 分组（PC 远程控制，和 node_level / otg_group 分开）：true = 这台节点给远程控制当打洞 / 中转节点
     * （见 {@link com.example.aidevicecontrol.service.TodeskNodeService}）；NULL / false = 不给远程控制用
     */
    @Column(name = "todesk")
    private Boolean todesk;

    /**
     * 创建时间
     */
    @Column(name = "created_at")
    private LocalDateTime createdAt;

    /**
     * 更新时间
     */
    @Column(name = "updated_at")
    private LocalDateTime updatedAt;

    @PrePersist
    protected void onCreate() {
        createdAt = LocalDateTime.now();
        updatedAt = LocalDateTime.now();
    }

    @PreUpdate
    protected void onUpdate() {
        updatedAt = LocalDateTime.now();
    }

    // ========== 运营商类型常量 ==========
    public static final String CARRIER_ALL = "ALL";           // 全部/三网通用
    public static final String CARRIER_TELECOM = "TELECOM";   // 电信
    public static final String CARRIER_MOBILE = "MOBILE";     // 移动
    public static final String CARRIER_UNICOM = "UNICOM";     // 联通
    public static final String CARRIER_BROADCAST = "BROADCAST"; // 广电
    public static final String CARRIER_OTHER = "OTHER";       // 其他

    // ========== Getters & Setters ==========
    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }

    public String getIpAddress() { return ipAddress; }
    public void setIpAddress(String ipAddress) { this.ipAddress = ipAddress; }

    public Integer getPort() { return port; }
    public void setPort(Integer port) { this.port = port; }

    public String getCarrierType() { return carrierType; }
    public void setCarrierType(String carrierType) { this.carrierType = carrierType; }

    public Integer getPriority() { return priority; }
    public void setPriority(Integer priority) { this.priority = priority; }

    public String getRemark() { return remark; }
    public void setRemark(String remark) { this.remark = remark; }

    public Boolean getEnabled() { return enabled; }
    public void setEnabled(Boolean enabled) { this.enabled = enabled; }

    public Integer getMaxConnections() { return maxConnections; }
    public void setMaxConnections(Integer maxConnections) { this.maxConnections = maxConnections; }
    public int getBandwidthMbps() { return bandwidthMbps == null || bandwidthMbps < 0 ? 0 : bandwidthMbps; }
    public void setBandwidthMbps(Integer bandwidthMbps) { this.bandwidthMbps = bandwidthMbps; }
    public int getBandwidthPct() { return com.example.aidevicecontrol.service.NodeBandwidthService.normPct(bandwidthPct); }
    public void setBandwidthPct(Integer bandwidthPct) { this.bandwidthPct = bandwidthPct; }
    public int getNodeLevel() { return com.example.aidevicecontrol.util.NodeLevel.norm(nodeLevel); }
    public void setNodeLevel(Integer nodeLevel) { this.nodeLevel = com.example.aidevicecontrol.util.NodeLevel.norm(nodeLevel); }
    public int getOtgGroup() { return com.example.aidevicecontrol.util.NodeLevel.normOtg(otgGroup); }
    public void setOtgGroup(Integer otgGroup) { this.otgGroup = com.example.aidevicecontrol.util.NodeLevel.normOtg(otgGroup); }
    public boolean isTodesk() { return Boolean.TRUE.equals(todesk); }
    public void setTodesk(Boolean todesk) { this.todesk = Boolean.TRUE.equals(todesk); }

    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }

    public LocalDateTime getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(LocalDateTime updatedAt) { this.updatedAt = updatedAt; }
}

