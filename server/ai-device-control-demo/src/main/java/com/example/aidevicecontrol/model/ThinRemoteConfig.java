package com.example.aidevicecontrol.model;

import com.fasterxml.jackson.annotation.JsonProperty;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.mapping.Document;
import org.springframework.data.mongodb.core.mapping.Field;

import java.time.LocalDateTime;
import java.util.Objects;

@Document(collection = "thin_remote_configs")
public class ThinRemoteConfig {
    @Id
    private String id;

    @Field("device_id")
    @JsonProperty("device_id")
    private String deviceId;

    @Field("type")
    @JsonProperty("type")
    private String type; // "standard" or "high"


    @Field("direction")
    @JsonProperty("direction")
    private String direction; // "-1"前置相机 or "1"后置相机


    @Field("zoom")
    @JsonProperty("zoom")
    private Double zoom;

    @Field("fps")
    @JsonProperty("fps")
    private int fps;

    @Field("cjfps")
    @JsonProperty("cjfps")
    private int cjfps;

    //bitrate  angle
    @Field("bitrate")
    @JsonProperty("bitrate")
    private int bitrate;


    @Field("angle")
    @JsonProperty("angle")
    private int angle;

    //var exposureBias: Float?   // ✅ 新增字段，曝光补偿 EV [-2 2]
    @Field("exposureBias")
    @JsonProperty("exposureBias")
    private Float exposureBias;


    @Field("focus")
    @JsonProperty("focus")
    private Float focus;

    @Field("brightness")
    @JsonProperty("brightness")
    private Float brightness;

    @Field("saturation")
    @JsonProperty("saturation")
    private Float saturation;


    @Field("contrast")
    @JsonProperty("contrast")
    private Float contrast;






    @Field("ptype")
    @JsonProperty("ptype")
    private String ptype;

    // ⭐ 2026-07-14：低功率采集模式开关（PC「相机设定」面板新增，iOS 自行判断落地=采集30fps钉死；
    //   PC 下发 fps 的既有逻辑不受影响，两者解耦）。Android 暂不处理该 ptype（本就固定低功率30fps采集）。
    @Field("lowPowerCapture")
    @JsonProperty("lowPowerCapture")
    private Boolean lowPowerCapture;

    @Field("last_updated")
    @JsonProperty("last_updated")
    private LocalDateTime lastUpdated;

    @Field("updated_by")
    @JsonProperty("updated_by")
    private String updatedBy;

    // 构造函数
    public ThinRemoteConfig() {
        this.lastUpdated = LocalDateTime.now();
    }

    public ThinRemoteConfig(String deviceId) {
        this();
        this.deviceId = deviceId;
    }

    // 创建默认配置（使用硬编码默认值，建议使用带参数的重载方法）
    public static ThinRemoteConfig createDefault(String deviceId) {
        return createDefault(deviceId, 100, 100, 35);
    }

    // 创建默认配置（可指定fps、cjfps、bitrate默认值，从系统配置读取）
    public static ThinRemoteConfig createDefault(String deviceId, int defaultFps, int defaultCjfps, int defaultBitrate) {
        ThinRemoteConfig config = new ThinRemoteConfig(deviceId);
        config.setType("standard");
        config.setPtype("1"); //
        config.setDirection("1");
        config.setZoom(1.0);
        config.setFps(defaultFps);
        config.setCjfps(defaultCjfps);
        config.setBitrate(defaultBitrate);
        config.setExposureBias(0.0f); // 曝光补偿 [-2-2]
        config.setAngle(0);
        config.setFocus(0.6f); //0.0 ~ 1.0 对焦距离
        config.setBrightness(0.0f); //-1.0 ~ 1.0 亮度
        config.setSaturation(1.0f); // 0.0 ~ 2.0 饱和度
        config.setContrast(1.0f); // 对比度/色彩 0.0 ~ 4.0

        return config;
    }

    // Getter和Setter方法
    public String getId() { return id; }
    public void setId(String id) { this.id = id; }

    public String getDeviceId() { return deviceId; }
    public void setDeviceId(String deviceId) { this.deviceId = deviceId; }

    public String getType() { return type; }
    public void setType(String type) { this.type = type; }

    public Double getZoom() { return zoom; }
    public void setZoom(Double zoom) { this.zoom = zoom; }

    public String getPtype() { return ptype; }
    public void setPtype(String ptype) { this.ptype = ptype; }

    public Boolean getLowPowerCapture() { return lowPowerCapture; }
    public void setLowPowerCapture(Boolean lowPowerCapture) { this.lowPowerCapture = lowPowerCapture; }

    public LocalDateTime getLastUpdated() { return lastUpdated; }
    public void setLastUpdated(LocalDateTime lastUpdated) { this.lastUpdated = lastUpdated; }

    public String getUpdatedBy() { return updatedBy; }
    public void setUpdatedBy(String updatedBy) { this.updatedBy = updatedBy; }


    public String getDirection() {
        return direction;
    }

    public void setDirection(String direction) {
        this.direction = direction;
    }

    public Float getExposureBias() {
        return exposureBias;
    }

    public void setExposureBias(Float exposureBias) {
        this.exposureBias = exposureBias;
    }

    public int getFps() {
        return fps;
    }

    public void setFps(int fps) {
        this.fps = fps;
    }

    public int getBitrate() {
        return bitrate;
    }

    public void setBitrate(int bitrate) {
        this.bitrate = bitrate;
    }

    public int getAngle() {
        return angle;
    }

    public void setAngle(int angle) {
        this.angle = angle;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (o == null || getClass() != o.getClass()) return false;
        ThinRemoteConfig that = (ThinRemoteConfig) o;
        return Objects.equals(deviceId, that.deviceId) &&
                Objects.equals(type, that.type) &&
                Objects.equals(direction, that.direction) &&
                Objects.equals(zoom, that.zoom) &&
                Objects.equals(exposureBias, that.exposureBias) &&
                Objects.equals(ptype, that.ptype) &&
                Objects.equals(fps, that.fps)&&
                Objects.equals(cjfps, that.cjfps)&&
                Objects.equals(bitrate, that.bitrate)&&
                Objects.equals(angle, that.angle)&&
                Objects.equals(focus, that.focus)&&
                Objects.equals(brightness, that.brightness)&&
                Objects.equals(saturation, that.saturation)&&
                Objects.equals(contrast, that.contrast)
                ;
    }

    @Override
    public int hashCode() {
        return Objects.hash(deviceId, type,direction,zoom, ptype,exposureBias,fps,cjfps,bitrate,angle,focus,brightness,saturation,contrast);
    }


    public Float getFocus() {
        return focus;
    }

    public void setFocus(Float focus) {
        this.focus = focus;
    }

    public Float getBrightness() {
        return brightness;
    }

    public void setBrightness(Float brightness) {
        this.brightness = brightness;
    }

    public Float getSaturation() {
        return saturation;
    }

    public void setSaturation(Float saturation) {
        this.saturation = saturation;
    }

    public Float getContrast() {
        return contrast;
    }

    public void setContrast(Float contrast) {
        this.contrast = contrast;
    }

    public int getCjfps() {
        return cjfps;
    }

    public void setCjfps(int cjfps) {
        this.cjfps = cjfps;
    }
}