package com.example.aidevicecontrol.model;
import com.fasterxml.jackson.annotation.JsonProperty;
import org.springframework.data.mongodb.core.mapping.Field;

import java.util.Objects;

public class PhotoCSConfig {
    @Field("photo_quality")
    @JsonProperty("photo_quality")
    private Double photoQuality = 0.9; // 默认0.9，范围0.1-1.0

    @Field("photo_resolution")
    @JsonProperty("photo_resolution")
    private String photoResolution = "1920x1080"; // 默认1080p

    @Field("flash_mode")
    @JsonProperty("flash_mode")
    private String flashMode = "auto"; // 默认auto，可选：auto, on, off

    @Field("focus_mode")
    @JsonProperty("focus_mode")
    private String focusMode = "auto"; // 默认auto，可选：auto, manual, continuous

    @Field("white_balance")
    @JsonProperty("white_balance")
    private String whiteBalance = "auto"; // 默认auto，可选：auto, daylight, cloudy, tungsten, fluorescent

    @Field("iso_value")
    @JsonProperty("iso_value")
    private Integer isoValue = 100; // 默认100，范围50-3200

    @Field("exposure_compensation")
    @JsonProperty("exposure_compensation")
    private Double exposureCompensation = 0.0; // 默认0.0，范围-2.0到+2.0

    @Field("timer_delay")
    @JsonProperty("timer_delay")
    private Integer timerDelay = 0; // 默认0秒，范围0-10

    @Field("burst_mode")
    @JsonProperty("burst_mode")
    private Boolean burstMode = false; // 默认关闭连拍

    @Field("burst_count")
    @JsonProperty("burst_count")
    private Integer burstCount = 3; // 默认3张，范围2-10

    @Field("save_to_album")
    @JsonProperty("save_to_album")
    private Boolean saveToAlbum = true; // 默认保存到相册

    @Field("watermark_enabled")
    @JsonProperty("watermark_enabled")
    private Boolean watermarkEnabled = false; // 默认关闭水印

    @Field("watermark_text")
    @JsonProperty("watermark_text")
    private String watermarkText = ""; // 水印文字

    // 构造函数
    public PhotoCSConfig() {}

    // 验证方法
    public boolean isValid() {
        return photoQuality >= 0.1 && photoQuality <= 1.0 &&
                isoValue >= 50 && isoValue <= 3200 &&
                exposureCompensation >= -2.0 && exposureCompensation <= 2.0 &&
                timerDelay >= 0 && timerDelay <= 10 &&
                burstCount >= 2 && burstCount <= 10;
    }

    // Getter和Setter方法
    public Double getPhotoQuality() { return photoQuality; }
    public void setPhotoQuality(Double photoQuality) { this.photoQuality = photoQuality; }

    public String getPhotoResolution() { return photoResolution; }
    public void setPhotoResolution(String photoResolution) { this.photoResolution = photoResolution; }

    public String getFlashMode() { return flashMode; }
    public void setFlashMode(String flashMode) { this.flashMode = flashMode; }

    public String getFocusMode() { return focusMode; }
    public void setFocusMode(String focusMode) { this.focusMode = focusMode; }

    public String getWhiteBalance() { return whiteBalance; }
    public void setWhiteBalance(String whiteBalance) { this.whiteBalance = whiteBalance; }

    public Integer getIsoValue() { return isoValue; }
    public void setIsoValue(Integer isoValue) { this.isoValue = isoValue; }

    public Double getExposureCompensation() { return exposureCompensation; }
    public void setExposureCompensation(Double exposureCompensation) { this.exposureCompensation = exposureCompensation; }

    public Integer getTimerDelay() { return timerDelay; }
    public void setTimerDelay(Integer timerDelay) { this.timerDelay = timerDelay; }

    public Boolean getBurstMode() { return burstMode; }
    public void setBurstMode(Boolean burstMode) { this.burstMode = burstMode; }

    public Integer getBurstCount() { return burstCount; }
    public void setBurstCount(Integer burstCount) { this.burstCount = burstCount; }

    public Boolean getSaveToAlbum() { return saveToAlbum; }
    public void setSaveToAlbum(Boolean saveToAlbum) { this.saveToAlbum = saveToAlbum; }

    public Boolean getWatermarkEnabled() { return watermarkEnabled; }
    public void setWatermarkEnabled(Boolean watermarkEnabled) { this.watermarkEnabled = watermarkEnabled; }

    public String getWatermarkText() { return watermarkText; }
    public void setWatermarkText(String watermarkText) { this.watermarkText = watermarkText; }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (o == null || getClass() != o.getClass()) return false;
        PhotoCSConfig that = (PhotoCSConfig) o;
        return Objects.equals(photoQuality, that.photoQuality) &&
                Objects.equals(photoResolution, that.photoResolution) &&
                Objects.equals(flashMode, that.flashMode) &&
                Objects.equals(focusMode, that.focusMode) &&
                Objects.equals(whiteBalance, that.whiteBalance) &&
                Objects.equals(isoValue, that.isoValue) &&
                Objects.equals(exposureCompensation, that.exposureCompensation) &&
                Objects.equals(timerDelay, that.timerDelay) &&
                Objects.equals(burstMode, that.burstMode) &&
                Objects.equals(burstCount, that.burstCount) &&
                Objects.equals(saveToAlbum, that.saveToAlbum) &&
                Objects.equals(watermarkEnabled, that.watermarkEnabled) &&
                Objects.equals(watermarkText, that.watermarkText);
    }

    @Override
    public int hashCode() {
        return Objects.hash(photoQuality, photoResolution, flashMode, focusMode, whiteBalance,
                isoValue, exposureCompensation, timerDelay, burstMode, burstCount,
                saveToAlbum, watermarkEnabled, watermarkText);
    }
}
