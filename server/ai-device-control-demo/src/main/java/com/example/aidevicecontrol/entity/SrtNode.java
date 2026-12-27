package com.example.aidevicecontrol.entity;

import jakarta.persistence.*;
import java.time.LocalDateTime;

/**
 * §137 SRT直推 MediaMTX 节点（推 / 拉同一台）。总后台「SRT管理 → 节点管理」维护。
 *
 * 登录分配：账号指定节点 > 启用节点按 priority 升序、推流数未满 maxStreams 且带宽没到上限 > 兜底 118。
 */
@Entity
@Table(name = "srt_node")
public class SrtNode {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "name", nullable = false, length = 64)
    private String name;

    /** 公网 IP 或域名（手机推流 / PC 拉流都连它；同时用作回调来源 IP 白名单） */
    @Column(name = "host", nullable = false, length = 128)
    private String host;

    @Column(name = "port", nullable = false)
    private Integer port = 8890;

    @Column(name = "enabled", nullable = false)
    private Boolean enabled = true;

    /** 越小越优先 */
    @Column(name = "priority", nullable = false)
    private Integer priority = 100;

    /** 最大同时推流数（0=不限）；按节点最近一次上报的推流数判断是否已满 */
    @Column(name = "max_streams", nullable = false)
    private Integer maxStreams = 0;

    /** 最大带宽（Mbps，0=没填，不按带宽判断）；自动分配看的是 最大带宽 × bandwidth_pct，见 {@link com.example.aidevicecontrol.service.NodeBandwidthService} */
    @Column(name = "bandwidth_mbps", nullable = false)
    private Integer bandwidthMbps = 0;

    /** 带宽最高用到百分之几，到了自动分配就去下一台；老数据 NULL 按 90 */
    @Column(name = "bandwidth_pct")
    private Integer bandwidthPct;

    /** PC 从这台节点 WebRTC 拉流的抖动缓冲（ms，0=PC 默认）；跨洋节点要容得下一次重传往返 */
    @Column(name = "pc_jitter_ms")
    private Integer pcJitterMs = 0;

    /** 节点级别掩码（见 {@link com.example.aidevicecontrol.util.NodeLevel}）：1 = 只在级别 1，2 = 只在级别 2，3 = 两个都在；老数据 NULL 按 1 */
    @Column(name = "node_level")
    private Integer nodeLevel = 1;

    /**
     * ToDesk 分组（PC 远程控制，和 node_level 分开）：true = 这台节点给远程控制当打洞 / 中转节点
     * （见 {@link com.example.aidevicecontrol.service.TodeskNodeService}）；NULL / false = 不给远程控制用
     */
    @Column(name = "todesk")
    private Boolean todesk;

    @Column(name = "remark", length = 255)
    private String remark;

    @Column(name = "created_at")
    private LocalDateTime createdAt;

    @Column(name = "updated_at")
    private LocalDateTime updatedAt;

    @PrePersist
    protected void onCreate() {
        createdAt = LocalDateTime.now();
        updatedAt = createdAt;
    }

    @PreUpdate
    protected void onUpdate() {
        updatedAt = LocalDateTime.now();
    }

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public String getName() { return name; }
    public void setName(String name) { this.name = name; }
    public String getHost() { return host; }
    public void setHost(String host) { this.host = host; }
    public Integer getPort() { return port; }
    public void setPort(Integer port) { this.port = port; }
    public Boolean getEnabled() { return enabled; }
    public void setEnabled(Boolean enabled) { this.enabled = enabled; }
    public Integer getPriority() { return priority; }
    public void setPriority(Integer priority) { this.priority = priority; }
    public Integer getMaxStreams() { return maxStreams; }
    public void setMaxStreams(Integer maxStreams) { this.maxStreams = maxStreams; }
    public Integer getBandwidthMbps() { return bandwidthMbps; }
    public void setBandwidthMbps(Integer bandwidthMbps) { this.bandwidthMbps = bandwidthMbps; }
    public int getBandwidthPct() { return com.example.aidevicecontrol.service.NodeBandwidthService.normPct(bandwidthPct); }
    public void setBandwidthPct(Integer bandwidthPct) { this.bandwidthPct = bandwidthPct; }
    public int getPcJitterMs() { return pcJitterMs == null ? 0 : pcJitterMs; }
    public void setPcJitterMs(Integer pcJitterMs) { this.pcJitterMs = pcJitterMs; }
    public int getNodeLevel() { return com.example.aidevicecontrol.util.NodeLevel.norm(nodeLevel); }
    public void setNodeLevel(Integer nodeLevel) { this.nodeLevel = com.example.aidevicecontrol.util.NodeLevel.norm(nodeLevel); }
    public boolean isTodesk() { return Boolean.TRUE.equals(todesk); }
    public void setTodesk(Boolean todesk) { this.todesk = Boolean.TRUE.equals(todesk); }
    public String getRemark() { return remark; }
    public void setRemark(String remark) { this.remark = remark; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public LocalDateTime getUpdatedAt() { return updatedAt; }
}
