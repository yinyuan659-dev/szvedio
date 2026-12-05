# 竞品画质调研：silu.apk

> 调研日期：2026-10-06
> 背景：客户对比反馈，同类软件 silu 的画面（尤其 PC 端观看）明显比我们清晰。
> 方法：用 jadx 1.5.1 反编译 `silu.apk`，并反编译我们所用 WebRTC 库（`io.github.webrtc-sdk:android:144.7559.09`）的编码器源码做对照。

## 1. 结论

1. **silu 不是“原相机实时截图”。** 反编译代码中没有拍照、JPEG、`ImageReader`、`MediaProjection`（录屏）等任何截帧路径。它走的是**和系统相机录像一样的链路**：Camera2 录像模板（`TEMPLATE_RECORD`）→ 直接写入硬件 H.264 编码器的输入 Surface → 高码率 + QP 上限 → SRT 推流。
2. **清晰度差距不在采集，在编码参数和传输策略。** 服务器（silu 用 MediaMTX，我们用 SRS）都只转发不转码，对画质没有影响。
3. **最关键的差异是 QP 上限。** silu 规定编码器 QP 不得超过 30（画质下限），画面复杂时宁可码率冲高也不变糊；我们用 CBR 恒定码率、无 QP 限制，再叠加自研“码率 governor”在编码器超标时把码率最多压到 25%，导致复杂场景（树叶、人在动、远处细节）QP 飙高、画面涂抹。
4. **这也解释了“我们只加码率效果不大”**：码率是预算，但画面简单时编码器用不完，画面复杂时又被 governor 压回去。
5. **“手机上清楚、PC 上糊”是两件事叠加**：手机预览显示的是压缩前的原图；PC 上是压缩后的画面，并且被大屏幕放大数倍。

## 2. silu 的技术架构

### 2.1 包结构

| 包 | 作用 |
| --- | --- |
| `com.phone.monitoring` | 业务代码（包名 `com.phone.monitoring`） |
| `com.jiangdg.ausbc` / `com.serenegiant` | AndroidUSBCamera（UVC 外接摄像头） |
| `io.github.thibaultbee.srtdroid` | SRT 协议库（`libsrtdroid.so`） |

native 库：`libsrtdroid.so`、`libUVCCamera.so`、`libuvc.so`、`libusb100.so`、`libjpeg-turbo1500.so`、`libnativelib.so`。**没有 WebRTC。**

核心文件：

- `Camera2MediaStreamer.java`：Camera2 采集 + MediaCodec 编码总控
- `SrtMpegTsPublisher.java`：H.264 打包为 MPEG-TS，经 SRT 发送
- `RtspH264Publisher.java`：RTSP/RTP 推流（SRT 失败时的备用）
- `FallbackMediaPublisher.java`：SRT 优先、RTSP 降级
- `AusbcUvcBridge.java`：UVC 外接摄像头 + 自研 H.264 编码

### 2.2 链路

```
Camera2 (TEMPLATE_RECORD, 关闭防抖)
   └─> MediaCodec 输入 Surface（COLOR_FormatSurface，零拷贝）
         └─> 硬件 H.264 编码（High@4.2, VBR, 8Mbps, QP≤30）
               └─> MPEG-TS 封装
                     └─> SRT 推流（latency 50ms）── 失败 ──> RTSP/RTP 推流
                           └─> MediaMTX 服务器（只转发不转码）
                                 └─> 观看端
```

推流地址（硬编码于 `AppRuntime.java`）：

```
SRT : srt://118.89.82.249:8890?streamid=publish:SF6532
RTSP: rtsp://118.89.82.249:8554/SF6532
```

8890 / 8554 是 MediaMTX 的默认端口，`streamid=publish:xxx` 也是 MediaMTX 的写法（SRS 写法为 `#!::r=live/xxx,m=publish`），因此判断其服务器为 MediaMTX。观看端拉流方式在 APK 中无体现（搜索 WHEP / HLS / RTMP 均无结果），应由 PC 或网页端向 MediaMTX 拉取。

### 2.3 编码参数（`Camera2MediaStreamer.createVideoFormat`）

```java
createVideoFormat.setInteger("color-format", 2130708361);          // COLOR_FormatSurface
createVideoFormat.setInteger("bitrate", bitrateKbps * 1000);         // 默认 8000kbps
createVideoFormat.setInteger("frame-rate", fps);                     // 默认 30
createVideoFormat.setFloat("i-frame-interval", 1.0f);                // 1 秒一个关键帧
createVideoFormat.setInteger("bitrate-mode", 1);                     // VBR
createVideoFormat.setInteger("profile", 8);                          // AVCProfileHigh
createVideoFormat.setInteger("level", 8192);                         // AVCLevel42
createVideoFormat.setInteger("priority", 0);                         // 实时优先级
createVideoFormat.setInteger("color-range", 1);                      // full range
createVideoFormat.setInteger("prepend-sps-pps-to-idr-frames", 1);
createVideoFormat.setInteger("video-qp-i-max", 30);                  // ★ QP 上限
createVideoFormat.setInteger("video-qp-p-max", 30);
createVideoFormat.setInteger("video-qp-b-max", 30);
createVideoFormat.setInteger("operating-rate", fps);
```

UVC 外接摄像头路径（`AusbcUvcBridge`）额外写了高通厂商扩展 `vendor.qti-ext-enc-qp-range.qp-max`，默认 1920×1080、8Mbps。

配置失败时有 9 级降级（去掉 profile/level → 去掉 QP → 去掉 operating-rate → 最简配置），保证兼容性。

### 2.4 采集参数

- `createCaptureRequest(3)` = `TEMPLATE_RECORD`（录像模板，ISP 走视频调校）
- 主动关闭光学防抖和电子防抖（`disableStabilization()`）：电子防抖会裁切并重采样画面，让画面变软
- 支持高帧率会话（`createConstrainedHighSpeedCaptureSession`）与联发科厂商 HFPS 参数

### 2.5 SRT 参数（`SrtMpegTsPublisher.applySrtOptions`）

```
TRANSTYPE = live, SENDER = true, TSBPDMODE = true
LATENCY = PEERLATENCY = RCVLATENCY = 50ms（可配 20~5000）
PAYLOADSIZE = 1316（7 个 TS 包）
```

码率固定，不随网络下调（`server_enable_bitrate_regulation_key` 只保存配置，未实现调节）。丢包靠 SRT 在延迟窗口内重传。

## 3. 我们的现状

| 项目 | 实现位置 |
| --- | --- |
| 采集 | WebRTC 原生 `Camera2Capturer`（`WebRTCManager.createCameraCapturer`），`Camera2ParamApplier` 反射重下 `TEMPLATE_RECORD` 请求 |
| 编码 | WebRTC `DefaultVideoEncoderFactory`（硬编 + 允许 High Profile），外包 `ColorTaggingVideoEncoderFactory`（VUI 改写 + 码率 governor） |
| 传输 | WebRTC → SRS（或 P2P 直连） |
| 档位 | `LadderConfigStore`：P4K 1920×1440@5500 / HIGH 1440×1080@5000 / ULTRA 1280×720@5000 / **STANDARD 1024×768@4500（默认）** / LOW 640×480@3000 |
| 分辨率策略 | SRS 与 P2P 都设了 `MAINTAIN_RESOLUTION`，不会被 WebRTC 偷偷降分辨率 |

WebRTC 库内部编码器配置（反编译 `org.webrtc.HardwareVideoEncoder.initEncodeInternal`）：

```java
format.setInteger("bitrate", adjustedBitrate);
format.setInteger("bitrate-mode", 2);                 // CBR，写死
format.setInteger("color-format", colorFormat);
format.setFloat("frame-rate", ...);
format.setInteger("i-frame-interval", 3600);          // HardwareVideoEncoderFactory.PERIODIC_KEY_FRAME_INTERVAL_S
// profile：只有 SDP 协商到 profile-level-id=640c1f 才设 High，否则走 Baseline（42e01f）
// 没有任何 QP 设置
```

码率 governor（`ColorTaggingVideoEncoderFactory`）：编码器实际输出超过目标就按 `4^(exp/20)` 缩小请求码率，`exp ∈ [-20, 0]`，即**最多压到 25%，只压不升**，每 3 秒调整一次。

## 4. 参数对比（手机自带摄像头默认值）

| 项目 | silu | 我们 |
| --- | --- | --- |
| 编码 | H.264 | H.264（可选 H.265） |
| 默认分辨率 | 1280×720 @30 | 1024×768 @30 |
| 默认码率 | **8000 kbps** | **4500 kbps** |
| 每像素每帧码率 | ≈0.29 bit | ≈0.19 bit |
| 码率模式 | VBR | CBR（WebRTC 写死） |
| QP 上限 | **30** | **无** |
| 复杂画面时 | 码率允许冲高，守住清晰度 | governor 把码率压低，最低 25% |
| Profile | 强制 High@4.2 | 取决于 SDP 协商，很可能是 Baseline |
| 关键帧间隔 | 1 秒 | 按需（观看端请求时） |
| 采集到编码 | Camera2 直接写编码器 Surface | Camera2 → 纹理 → GPU 重绘 → 编码器 |
| 防抖 | 主动关闭 | 未处理（取决于设备默认值） |
| 传输协议 | SRT（备用 RTSP） | WebRTC |
| 网络差时 | 码率不变，重传丢包；代价是卡顿、延迟上升 | 带宽估计 + 自适应阶梯降帧降码，最低 40% 码率 |
| 服务器 | MediaMTX | SRS |

## 5. 原理说明

### 5.1 QP 是什么

编码器压缩画面时会把细节“四舍五入”，QP（Quantization Parameter，量化参数，取值 0–51）就是四舍五入的粗细程度：

- QP 20–28：细节保留多，清晰，数据量大
- QP 35–45：细节被抹平，发糊、出马赛克，数据量小

### 5.2 码率与 QP 的关系

- **码率是预算**：每秒最多给多少数据。
- **QP 是精度**：编码器在预算内自行决定每帧压多狠。画面简单时很小的 QP 就够；画面复杂时预算不够，只能拉大 QP，画面就糊。

两种策略在预算不够时的表现：

- **只加码率**：画面简单时编码器用不完；画面复杂时被 CBR 和 governor 压回去，QP 照样飙到 40 左右。
- **加 QP 上限**：画面再复杂也不能比 QP 30 更糊，编码器宁可超预算也守住清晰度。代价是复杂画面时码率冲高，需要足够的上行带宽（silu 因此配了 8Mbps，并接受弱网卡顿）。

因此要两者一起改：**QP 上限守住画质下限，码率给够空间**。

### 5.3 为什么我们加码率效果不明显

1. **governor 在最需要码率的时候砍码率**：编码器只有在画面复杂时才会超标，governor 正好此时下压，与 silu 的思路相反。它当初是为“码率稳定不卡”而加，代价是复杂画面变糊。
2. **CBR**：复杂帧拿不到额外码率。
3. **分辨率封顶**：默认 1024×768，码率再高也无法增加这个分辨率以外的细节。
4. **实际发出的码率可能低于设定值**：WebRTC 带宽估计和我们的弱网阶梯都会下压。

### 5.4 为什么“手机上清楚、PC 上糊”

1. **手机预览是压缩前的原图**：预览接在摄像头视频轨道上（`WebRTCManager`：`localVideoTrack?.addSink(renderer)`），不经过编码器。silu 也一样。
2. **屏幕尺寸差异**：同一张 1024×768 的图，在 6 寸手机上是缩小显示，看着锐利；在 24 寸显示器全屏是放大数倍，模糊和马赛克被放大。
3. **正确的对比方式**：在同一台 PC、同样窗口大小下，把我们和 silu 的画面并排比。

## 6. MediaMTX 与 SRS

服务器都只转发不转码，**对画质没有影响**，不需要为画质换服务器。

| | MediaMTX | SRS |
| --- | --- | --- |
| 语言 | Go，单文件部署 | C++ |
| 擅长场景 | 监控、摄像头、多协议互转 | 大规模直播、WebRTC |
| 协议互转 | SRT / RTSP / RTMP / WebRTC / HLS 任意互转，几乎零配置 | 支持，但配置较多 |
| RTSP | 强（前身 rtsp-simple-server） | 弱 |
| SRT | 原生直通 | 支持，内部先转换一次 |
| 集群 | 基本没有 | 源站 / 边缘集群 |
| WebRTC | 支持 WHIP / WHEP | 更成熟，支持 RTMP↔WebRTC、AAC→Opus、H.265 |

我们已有的推流、鉴权、H.265 协商全部基于 SRS，**建议继续用 SRS**。若要走 SRT 路线，在 SRS 开启 `srt_server` 并打开 SRT 转 WebRTC 播放即可，观看端不用改。注意 SRT 方案延迟比 WebRTC 高，编码器不能开 B 帧（WebRTC 观看端不支持）。

## 7. 改进建议（按优先级）

| 优先级 | 改动 | 预期效果 | 成本 |
| --- | --- | --- | --- |
| 1 | 关闭或放宽码率 governor（至少不要压到 25%） | 复杂画面不再被砍码率 | 小，改 `ColorTaggingVideoEncoderFactory` |
| 2 | 自定义 H.264 编码器：VBR + `video-qp-i/p/b-max = 30~32`，高通机型加 `vendor.qti-ext-enc-qp-range.qp-max`；配置失败逐级降级 | **效果最大**，复杂场景守住清晰度 | 中，复制 WebRTC `HardwareVideoEncoder` 源码到项目中修改，接入现有工厂包装层 |
| 3 | 默认档码率提到 6000–8000 kbps | 给 QP 上限留足空间 | 小，后端下发档位配置即可，无需发版 |
| 4 | 确认并强制 High Profile：Offer SDP 中把 `640c1f` 排前，或调整 SRS 配置 | 同码率省 10–20% | 小 |
| 5 | 弱网阶梯：多降帧、少降码率，提高码率最低档（当前 40%） | 弱网时画质更稳 | 小 |
| 6 | 关闭电子防抖（`CONTROL_VIDEO_STABILIZATION_MODE = OFF`） | 画面略锐利 | 小，`Camera2ParamApplier` |
| 7 | （长期）SRS 增加 SRT 推流通道 | 与 silu 同路线，画质稳定 | 大，延迟上升 |

**注意**：QP 上限会让复杂画面瞬时码率冲高，上行带宽不足的用户会更容易卡顿。建议先做成后端可配置开关，灰度验证。

## 8. 验证方法

### 8.1 PC 端（Chrome）

打开 `chrome://webrtc-internals`，找到接收视频的 `inbound-rtp`：

| 指标 | 含义 | 判断 |
| --- | --- | --- |
| `frameWidth` / `frameHeight` | 实际收到的分辨率 | 是否等于设定档位 |
| `qpSum ÷ framesDecoded` | 平均 QP | **超过 35 基本就是“糊”的根源** |
| `bytesReceived` 增量 | 实际收到的码率 | 是否接近设定码率 |

改动前后各测一次，用平均 QP 和实际码率量化效果。

### 8.2 手机端

- logcat 搜 `码率governor`：频繁出现“请求码率×0.5”之类日志，说明码率被它压掉。
- logcat 搜 `HardwareVideoEncoder` 的 `Format:` 日志：确认 `profile=8`（High）还是 Baseline，以及实际 `bitrate`。
- 或查看 SRS 返回的 Answer SDP 中的 `profile-level-id`。

### 8.3 对比测试规范

- 同一场景（建议含树叶、文字、运动人物）、同一部手机、同一网络
- PC 端同一显示器、同样窗口大小，并排对比
- 静态和运动画面分别测试

## 附录：调研产物位置

| 路径 | 内容 |
| --- | --- |
| `D:\sb\ios-android\silu_jadx\sources\com\phone\monitoring\` | silu 业务代码反编译结果 |
| `D:\sb\ios-android\silu_unzip\` | silu.apk 解包（含 native 库） |
| `D:\sb\ios-android\tools\jadx\` | jadx 1.5.1 |
| `D:\sb\ios-android\tools\webrtc_src\sources\org\webrtc\` | 我们所用 WebRTC 库编码器反编译结果 |
