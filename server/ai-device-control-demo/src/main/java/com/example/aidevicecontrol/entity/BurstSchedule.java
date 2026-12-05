package com.example.aidevicecontrol.entity;

import jakarta.persistence.*;
import java.time.LocalDateTime;

/**
 * 爆发定时任务配置表
 * 用于配置子进程带宽爆发的定时触发规则
 */
@Entity
@Table(name = "burst_schedule")
public class BurstSchedule {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /**
     * 任务类型: burst=网速测试, shaper=流量整形, shaper_random=随机流量整形
     * 旧数据无此字段时默认 burst
     */
    @Column(name = "task_type", nullable = false, length = 20)
    private String taskType = TASK_BURST;

    /**
     * 任务名称
     */
    @Column(name = "name", nullable = false, length = 100)
    private String name;

    /**
     * 目标类型: single=单设备, all=全部设备, online=在线设备（子进程在线的）
     * 注：all 与 online 的下发范围目前相同（触发时都只发给 pc:online:*=subprocess 的在线子进程，
     * 离线设备本来就收不到 STOMP 推送）；online 是 2026-08-21 应需求显式增加的类型，便于在
     * 总后台按「在线设备」单独归类管理任务。
     */
    @Column(name = "target_type", nullable = false, length = 20)
    private String targetType;

    /**
     * 目标 pcDeviceId（target_type=single 时必填）
     */
    @Column(name = "target_device", length = 100)
    private String targetDevice;

    /**
     * 开始小时（0-23）
     */
    @Column(name = "hour_start", nullable = false)
    private Integer hourStart;

    /**
     * 结束小时（0-23，不含）
     */
    @Column(name = "hour_end", nullable = false)
    private Integer hourEnd;

    /**
     * 该时间段内触发次数
     */
    @Column(name = "burst_count", nullable = false)
    private Integer burstCount;

    /**
     * 每次爆发秒数（默认5）
     */
    @Column(name = "burst_duration", nullable = false)
    private Integer burstDuration = 5;

    /**
     * 是否启用
     */
    @Column(name = "enabled", nullable = false)
    private Boolean enabled = true;

    // ========== 流量整形专属字段（taskType=shaper 时使用）==========

    /**
     * 目标进程名称（流量整形时必填）
     */
    @Column(name = "process_name", length = 200)
    private String processName;

    /**
     * 上传限速（字节/秒），0 表示不限
     */
    @Column(name = "upload_bps")
    private Long uploadBps;

    /**
     * 下载限速（字节/秒），0 表示不限
     */
    @Column(name = "download_bps")
    private Long downloadBps;

    /**
     * 流量整形持续秒数，0 = 直到 STOP
     */
    @Column(name = "shaper_duration_sec")
    private Integer shaperDurationSec;

    /**
     * ⭐ 直接指定的触发间隔（秒）。若为 null 或 ≤0，则按 totalSec/burstCount 计算。
     * shaper_random 时表示触发间隔下限（秒）
     */
    @Column(name = "interval_seconds")
    private Integer intervalSeconds;

    /** 触发间隔上限（秒），仅 shaper_random 使用 */
    @Column(name = "interval_seconds_max")
    private Integer intervalSecondsMax;

    /** 上传限速上限 B/s，仅 shaper_random */
    @Column(name = "upload_bps_max")
    private Long uploadBpsMax;

    /** 下载限速上限 B/s，仅 shaper_random */
    @Column(name = "download_bps_max")
    private Long downloadBpsMax;

    /** 整形持续秒数下限，仅 shaper_random */
    @Column(name = "shaper_duration_sec_min")
    private Integer shaperDurationSecMin;

    /** 整形持续秒数上限，仅 shaper_random */
    @Column(name = "shaper_duration_sec_max")
    private Integer shaperDurationSecMax;

    /**
     * 创建时间
     */
    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    /**
     * 更新时间
     */
    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt;

    // ========== 常量 ==========
    public static final String TARGET_SINGLE = "single";
    public static final String TARGET_ALL = "all";
    /** 在线设备（子进程在线的），下发时只发给当前在线的子进程（2026-08-21） */
    public static final String TARGET_ONLINE = "online";

    /** all / online 都按「当前在线子进程」广播下发 */
    public boolean isBroadcastTarget() {
        return TARGET_ALL.equals(targetType) || TARGET_ONLINE.equals(targetType);
    }
    public static final String TASK_BURST = "burst";
    public static final String TASK_SHAPER = "shaper";
    public static final String TASK_SHAPER_RANDOM = "shaper_random";

    public boolean isShaperTask() {
        return TASK_SHAPER.equals(taskType) || TASK_SHAPER_RANDOM.equals(taskType);
    }

    @PrePersist
    protected void onCreate() {
        createdAt = LocalDateTime.now();
        updatedAt = LocalDateTime.now();
        if (taskType == null) taskType = TASK_BURST;
        if (burstDuration == null) burstDuration = 5;
        if (enabled == null) enabled = true;
    }

    @PreUpdate
    protected void onUpdate() {
        updatedAt = LocalDateTime.now();
    }

    // ========== Getters & Setters ==========

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }

    public String getTaskType() { return taskType; }
    public void setTaskType(String taskType) { this.taskType = taskType; }

    public String getName() { return name; }
    public void setName(String name) { this.name = name; }

    public String getTargetType() { return targetType; }
    public void setTargetType(String targetType) { this.targetType = targetType; }

    public String getTargetDevice() { return targetDevice; }
    public void setTargetDevice(String targetDevice) { this.targetDevice = targetDevice; }

    public Integer getHourStart() { return hourStart; }
    public void setHourStart(Integer hourStart) { this.hourStart = hourStart; }

    public Integer getHourEnd() { return hourEnd; }
    public void setHourEnd(Integer hourEnd) { this.hourEnd = hourEnd; }

    public Integer getBurstCount() { return burstCount; }
    public void setBurstCount(Integer burstCount) { this.burstCount = burstCount; }

    public Integer getBurstDuration() { return burstDuration; }
    public void setBurstDuration(Integer burstDuration) { this.burstDuration = burstDuration; }

    public Boolean getEnabled() { return enabled; }
    public void setEnabled(Boolean enabled) { this.enabled = enabled; }

    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }

    public LocalDateTime getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(LocalDateTime updatedAt) { this.updatedAt = updatedAt; }

    public String getProcessName() { return processName; }
    public void setProcessName(String processName) { this.processName = processName; }

    public Long getUploadBps() { return uploadBps; }
    public void setUploadBps(Long uploadBps) { this.uploadBps = uploadBps; }

    public Long getDownloadBps() { return downloadBps; }
    public void setDownloadBps(Long downloadBps) { this.downloadBps = downloadBps; }

    public Integer getShaperDurationSec() { return shaperDurationSec; }
    public void setShaperDurationSec(Integer shaperDurationSec) { this.shaperDurationSec = shaperDurationSec; }

    public Integer getIntervalSeconds() { return intervalSeconds; }
    public void setIntervalSeconds(Integer intervalSeconds) { this.intervalSeconds = intervalSeconds; }

    public Integer getIntervalSecondsMax() { return intervalSecondsMax; }
    public void setIntervalSecondsMax(Integer intervalSecondsMax) { this.intervalSecondsMax = intervalSecondsMax; }

    public Long getUploadBpsMax() { return uploadBpsMax; }
    public void setUploadBpsMax(Long uploadBpsMax) { this.uploadBpsMax = uploadBpsMax; }

    public Long getDownloadBpsMax() { return downloadBpsMax; }
    public void setDownloadBpsMax(Long downloadBpsMax) { this.downloadBpsMax = downloadBpsMax; }

    public Integer getShaperDurationSecMin() { return shaperDurationSecMin; }
    public void setShaperDurationSecMin(Integer shaperDurationSecMin) { this.shaperDurationSecMin = shaperDurationSecMin; }

    public Integer getShaperDurationSecMax() { return shaperDurationSecMax; }
    public void setShaperDurationSecMax(Integer shaperDurationSecMax) { this.shaperDurationSecMax = shaperDurationSecMax; }
}
