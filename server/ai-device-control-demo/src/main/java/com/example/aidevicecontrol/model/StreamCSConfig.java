package com.example.aidevicecontrol.model;



import com.fasterxml.jackson.annotation.JsonProperty;
import org.springframework.data.mongodb.core.mapping.Field;

import java.util.Objects;

public class StreamCSConfig {
    @Field("video_bitrate")
    @JsonProperty("video_bitrate")
    private Integer videoBitrate = 2000; // 默认2000kbps，范围500-8000

    @Field("video_fps")
    @JsonProperty("video_fps")
    private Integer videoFps = 30; // 默认30fps，范围15-60

    @Field("video_resolution")
    @JsonProperty("video_resolution")
    private String videoResolution = "1920x1080"; // 默认1080p

    @Field("audio_bitrate")
    @JsonProperty("audio_bitrate")
    private Integer audioBitrate = 128; // 默认128kbps，范围64-320

    @Field("audio_sample_rate")
    @JsonProperty("audio_sample_rate")
    private Integer audioSampleRate = 44100; // 默认44.1kHz

    @Field("keyframe_interval")
    @JsonProperty("keyframe_interval")
    private Integer keyframeInterval = 2; // 默认2秒，范围1-10

    @Field("encoding_preset")
    @JsonProperty("encoding_preset")
    private String encodingPreset = "medium"; // 默认medium，可选：ultrafast, superfast, veryfast, faster, fast, medium, slow, slower, veryslow

    @Field("rtmp_url")
    @JsonProperty("rtmp_url")
    private String rtmpUrl = ""; // RTMP推流地址

    @Field("stream_key")
    @JsonProperty("stream_key")
    private String streamKey = ""; // 推流密钥

    // 构造函数
    public StreamCSConfig() {}

    // 验证方法
    public boolean isValid() {
        return videoBitrate >= 500 && videoBitrate <= 8000 &&
                videoFps >= 15 && videoFps <= 60 &&
                audioBitrate >= 64 && audioBitrate <= 320 &&
                keyframeInterval >= 1 && keyframeInterval <= 10;
    }

    // Getter和Setter方法
    public Integer getVideoBitrate() { return videoBitrate; }
    public void setVideoBitrate(Integer videoBitrate) { this.videoBitrate = videoBitrate; }

    public Integer getVideoFps() { return videoFps; }
    public void setVideoFps(Integer videoFps) { this.videoFps = videoFps; }

    public String getVideoResolution() { return videoResolution; }
    public void setVideoResolution(String videoResolution) { this.videoResolution = videoResolution; }

    public Integer getAudioBitrate() { return audioBitrate; }
    public void setAudioBitrate(Integer audioBitrate) { this.audioBitrate = audioBitrate; }

    public Integer getAudioSampleRate() { return audioSampleRate; }
    public void setAudioSampleRate(Integer audioSampleRate) { this.audioSampleRate = audioSampleRate; }

    public Integer getKeyframeInterval() { return keyframeInterval; }
    public void setKeyframeInterval(Integer keyframeInterval) { this.keyframeInterval = keyframeInterval; }

    public String getEncodingPreset() { return encodingPreset; }
    public void setEncodingPreset(String encodingPreset) { this.encodingPreset = encodingPreset; }

    public String getRtmpUrl() { return rtmpUrl; }
    public void setRtmpUrl(String rtmpUrl) { this.rtmpUrl = rtmpUrl; }

    public String getStreamKey() { return streamKey; }
    public void setStreamKey(String streamKey) { this.streamKey = streamKey; }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (o == null || getClass() != o.getClass()) return false;
        StreamCSConfig that = (StreamCSConfig) o;
        return Objects.equals(videoBitrate, that.videoBitrate) &&
                Objects.equals(videoFps, that.videoFps) &&
                Objects.equals(videoResolution, that.videoResolution) &&
                Objects.equals(audioBitrate, that.audioBitrate) &&
                Objects.equals(audioSampleRate, that.audioSampleRate) &&
                Objects.equals(keyframeInterval, that.keyframeInterval) &&
                Objects.equals(encodingPreset, that.encodingPreset) &&
                Objects.equals(rtmpUrl, that.rtmpUrl) &&
                Objects.equals(streamKey, that.streamKey);
    }

    @Override
    public int hashCode() {
        return Objects.hash(videoBitrate, videoFps, videoResolution, audioBitrate,
                audioSampleRate, keyframeInterval, encodingPreset, rtmpUrl, streamKey);
    }
}
