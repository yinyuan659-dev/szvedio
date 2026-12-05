package com.example.aidevicecontrol.entity;

import jakarta.persistence.*;
import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * §137 SRT直推节点·日流量（节点每 10s 上报网卡收发字节，按增量累加）。
 */
@Entity
@Table(name = "srt_traffic_daily",
        uniqueConstraints = @UniqueConstraint(name = "uk_srt_traffic_day_node", columnNames = {"stat_day", "node_host"}))
public class SrtTrafficDaily {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "stat_day", nullable = false)
    private LocalDate day;

    @Column(name = "node_host", nullable = false, length = 128)
    private String nodeHost;

    /** 网卡接收字节（≈ 推流入口） */
    @Column(name = "rx_bytes", nullable = false)
    private Long rxBytes = 0L;

    /** 网卡发送字节（≈ 观看出口） */
    @Column(name = "tx_bytes", nullable = false)
    private Long txBytes = 0L;

    @Column(name = "peak_rx_mbps", nullable = false)
    private Double peakRxMbps = 0.0;

    @Column(name = "peak_tx_mbps", nullable = false)
    private Double peakTxMbps = 0.0;

    @Column(name = "peak_publishers", nullable = false)
    private Integer peakPublishers = 0;

    @Column(name = "peak_readers", nullable = false)
    private Integer peakReaders = 0;

    @Column(name = "updated_at")
    private LocalDateTime updatedAt;

    @PrePersist
    @PreUpdate
    protected void touch() {
        updatedAt = LocalDateTime.now();
    }

    public Long getId() { return id; }
    public LocalDate getDay() { return day; }
    public void setDay(LocalDate day) { this.day = day; }
    public String getNodeHost() { return nodeHost; }
    public void setNodeHost(String nodeHost) { this.nodeHost = nodeHost; }
    public Long getRxBytes() { return rxBytes; }
    public void setRxBytes(Long rxBytes) { this.rxBytes = rxBytes; }
    public Long getTxBytes() { return txBytes; }
    public void setTxBytes(Long txBytes) { this.txBytes = txBytes; }
    public Double getPeakRxMbps() { return peakRxMbps; }
    public void setPeakRxMbps(Double peakRxMbps) { this.peakRxMbps = peakRxMbps; }
    public Double getPeakTxMbps() { return peakTxMbps; }
    public void setPeakTxMbps(Double peakTxMbps) { this.peakTxMbps = peakTxMbps; }
    public Integer getPeakPublishers() { return peakPublishers; }
    public void setPeakPublishers(Integer peakPublishers) { this.peakPublishers = peakPublishers; }
    public Integer getPeakReaders() { return peakReaders; }
    public void setPeakReaders(Integer peakReaders) { this.peakReaders = peakReaders; }
    public LocalDateTime getUpdatedAt() { return updatedAt; }
}
