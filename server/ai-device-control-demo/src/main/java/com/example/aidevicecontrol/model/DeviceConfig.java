package com.example.aidevicecontrol.model;



import com.fasterxml.jackson.annotation.JsonProperty;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.mapping.Document;
import org.springframework.data.mongodb.core.mapping.Field;

import java.time.LocalDateTime;
import java.util.Objects;

@Document(collection = "device_configs")
public class DeviceConfig {
    @Id
    private String id;

    @Field("device_id")
    @JsonProperty("device_id")
    private String deviceId;

    @Field("stream_config")
    @JsonProperty("stream_config")
    private StreamCSConfig streamConfig;

    @Field("photo_config")
    @JsonProperty("photo_config")
    private PhotoCSConfig photoConfig;

    @Field("last_updated")
    @JsonProperty("last_updated")
    private LocalDateTime lastUpdated;

    @Field("updated_by")
    @JsonProperty("updated_by")
    private String updatedBy; // "collector" 或 "controller"

    @Field("version")
    @JsonProperty("version")
    private Long version = 1L;

    // 构造函数
    public DeviceConfig() {
        this.streamConfig = new StreamCSConfig();
        this.photoConfig = new PhotoCSConfig();
        this.lastUpdated = LocalDateTime.now();
    }

    public DeviceConfig(String deviceId) {
        this();
        this.deviceId = deviceId;
    }

    // 创建默认配置
    public static DeviceConfig createDefault(String deviceId) {
        DeviceConfig config = new DeviceConfig(deviceId);
        config.setStreamConfig(new StreamCSConfig());
        config.setPhotoConfig(new PhotoCSConfig());
        return config;
    }

    // 更新版本号
    public void incrementVersion() {
        this.version++;
        this.lastUpdated = LocalDateTime.now();
    }

    // Getter和Setter方法
    public String getId() { return id; }
    public void setId(String id) { this.id = id; }

    public String getDeviceId() { return deviceId; }
    public void setDeviceId(String deviceId) { this.deviceId = deviceId; }

    public StreamCSConfig getStreamConfig() { return streamConfig; }
    public void setStreamConfig(StreamCSConfig streamConfig) { this.streamConfig = streamConfig; }

    public PhotoCSConfig getPhotoConfig() { return photoConfig; }
    public void setPhotoConfig(PhotoCSConfig photoConfig) { this.photoConfig = photoConfig; }

    public LocalDateTime getLastUpdated() { return lastUpdated; }
    public void setLastUpdated(LocalDateTime lastUpdated) { this.lastUpdated = lastUpdated; }

    public String getUpdatedBy() { return updatedBy; }
    public void setUpdatedBy(String updatedBy) { this.updatedBy = updatedBy; }

    public Long getVersion() { return version; }
    public void setVersion(Long version) { this.version = version; }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (o == null || getClass() != o.getClass()) return false;
        DeviceConfig that = (DeviceConfig) o;
        return Objects.equals(deviceId, that.deviceId) &&
                Objects.equals(streamConfig, that.streamConfig) &&
                Objects.equals(photoConfig, that.photoConfig);
    }

    @Override
    public int hashCode() {
        return Objects.hash(deviceId, streamConfig, photoConfig);
    }
}
