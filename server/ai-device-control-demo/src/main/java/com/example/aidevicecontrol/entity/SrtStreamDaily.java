package com.example.aidevicecontrol.entity;

import jakarta.persistence.*;
import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * §137 SRT直推按流·日流量：MediaMTX /v3/paths/list 的 bytesReceived（推流入）/ bytesSent（发给所有观看者）增量累加。
 * 账号取推流鉴权时记下的 publisher（Redis srs:stream:publisher:<流名>）。
 */
@Entity
@Table(name = "srt_stream_daily",
        uniqueConstraints = @UniqueConstraint(name = "uk_srt_stream_day_node_path", columnNames = {"stat_day", "node_host", "path"}),
        indexes = {@Index(name = "idx_srt_stream_day_user", columnList = "stat_day,username")})
public class SrtStreamDaily {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "stat_day", nullable = false)
    private LocalDate day;

    @Column(name = "node_host", nullable = false, length = 128)
    private String nodeHost;

    @Column(name = "path", nullable = false, length = 160)
    private String path;

    @Column(name = "username", length = 64)
    private String username;

    @Column(name = "bytes_in", nullable = false)
    private Long bytesIn = 0L;

    @Column(name = "bytes_out", nullable = false)
    private Long bytesOut = 0L;

    @Column(name = "max_readers", nullable = false)
    private Integer maxReaders = 0;

    @Column(name = "first_seen")
    private LocalDateTime firstSeen;

    @Column(name = "last_seen")
    private LocalDateTime lastSeen;

    public Long getId() { return id; }
    public LocalDate getDay() { return day; }
    public void setDay(LocalDate day) { this.day = day; }
    public String getNodeHost() { return nodeHost; }
    public void setNodeHost(String nodeHost) { this.nodeHost = nodeHost; }
    public String getPath() { return path; }
    public void setPath(String path) { this.path = path; }
    public String getUsername() { return username; }
    public void setUsername(String username) { this.username = username; }
    public Long getBytesIn() { return bytesIn; }
    public void setBytesIn(Long bytesIn) { this.bytesIn = bytesIn; }
    public Long getBytesOut() { return bytesOut; }
    public void setBytesOut(Long bytesOut) { this.bytesOut = bytesOut; }
    public Integer getMaxReaders() { return maxReaders; }
    public void setMaxReaders(Integer maxReaders) { this.maxReaders = maxReaders; }
    public LocalDateTime getFirstSeen() { return firstSeen; }
    public void setFirstSeen(LocalDateTime firstSeen) { this.firstSeen = firstSeen; }
    public LocalDateTime getLastSeen() { return lastSeen; }
    public void setLastSeen(LocalDateTime lastSeen) { this.lastSeen = lastSeen; }
}
