#ifndef RCPEER_H
#define RCPEER_H

#include <QObject>
#include <QMutex>
#include <QPointer>
#include <QStringList>
#include <QTimer>
#include <QVideoFrame>
#include <atomic>
#include <functional>
#include <utility>

class QVideoSink;
typedef struct _GstElement GstElement;
typedef struct _GstPad GstPad;
typedef struct _GstPromise GstPromise;
typedef struct _GstSample GstSample;

/**
 * 远程控制：一条 WebRTC 连接（GStreamer webrtcbin），和信令 / 后端 / 界面都不耦合。
 *
 *   Host   = 被控端：采集本机桌面（d3d11screencapturesrc）→ 硬件编码 H.264 → 发送。负责发 offer。
 *   Viewer = 控制端：接收 → 解码 → 把画面交给 QVideoSink（QML 的 VideoOutput）。收到 offer 后回 answer。
 *
 * 另有两条数据通道（Host 建，Viewer 自动收到，可靠有序，两边都能发）：
 *   键鼠通道 rc-input：键鼠事件和「换画质 / 换屏幕」这类小消息（文本）
 *   文件通道 rc-file ：传文件（文本 + 二进制块）。分开是为了传大文件时不堵住鼠标
 *
 * 用法：start() 之后把 localDescription / localIce 两个信号的内容经信令发给对方，
 * 把对方发来的用 setRemoteDescription / addRemoteIce 喂进来。所有信号都在主线程发出。
 * 不依赖 GstPlayer（实时流那条链路），两边互不影响。关键过程写 rc.txt（见 rclog.h）。
 */
class RcPeer : public QObject
{
    Q_OBJECT

public:
    enum Role { Host, Viewer };

    struct Options {
        QString stunServer;          // "host:port"，空 = 不用 STUN（只有局域网候选）
        QStringList turnUris;        // "turn://user:pass@host:port?transport=udp"（P5 中转）
        // 以下只有 Host 用
        quint64 monitorHandle = 0;   // HMONITOR；0 = 主屏
        int width = 0;               // 0 = 不缩放，按屏幕原始分辨率
        int height = 0;
        int fps = 30;
        int bitrateKbps = 4000;
        // 以下只有 Viewer 用
        // 抖动缓冲（毫秒）。0 = 自动：先按最保守的（中转）给，连上知道线路后再调——局域网 60 / 直连 120 / 中转 250，
        // 之后还有包来晚被扔就再加大（最多 600）。缓冲小了，重传的包和大关键帧的尾巴赶不上，画面就坏。
        int jitterMs = 0;
    };

    explicit RcPeer(Role role, QObject *parent = nullptr);
    ~RcPeer() override;

    bool start(const Options &options);
    void stop();
    bool isRunning() const { return m_pipeline != nullptr; }

    /** type = "offer" / "answer" */
    void setRemoteDescription(const QString &type, const QString &sdp);
    void addRemoteIce(int mlineIndex, const QString &candidate);

    /** Viewer：画面交给谁显示（可随时换，传 nullptr = 不显示） */
    void setVideoSink(QVideoSink *sink);

    /**
     * Viewer：每解码出一帧就在取帧线程里调一次（NV12，系统内存），给截图 / 慢放存帧用（RcFrameSource）。
     * 调用方不能阻塞，要留着用就自己加引用。start() 之前设；stop() 返回后不会再调。
     */
    using FrameTap = std::function<void(GstSample *)>;
    void setFrameTap(FrameTap tap) { m_frameTap = std::move(tap); }

    /** Host：连接不断，换分辨率 / 帧率 / 码率（画质三档） */
    bool reconfigure(int width, int height, int fps, int bitrateKbps);
    /** Host：连接不断，换一块屏幕采集（handle = 0 是主屏） */
    bool switchMonitor(quint64 monitorHandle, int width, int height, int fps);

    // ----- 键鼠通道 -----
    /** 通道没打开时返回 false，不排队 */
    bool sendData(const QString &text);
    bool dataChannelOpen() const { return m_channelOpen[0]; }
    // ----- 文件通道 -----
    bool sendFileText(const QString &text);
    bool sendFileData(const QByteArray &bytes);
    bool fileChannelOpen() const { return m_channelOpen[1]; }
    /** 文件通道里已交给发送队列、还没发出去的字节数（发文件按它限速） */
    quint64 fileBufferedAmount() const;

    /** Host：实际选中的编码器（start 成功后有值） */
    QString encoderName() const { return m_encoderName; }
    /** Viewer：实际选中的解码器（收到画面轨道后有值） */
    QString decoderName() const { return m_decoderName; }

    /** 连上后实际走的线路：返回 true = 经中转；summary 是给日志看的一句话（两端地址和类型） */
    bool selectedLink(QString *summary = nullptr) const;
    /** webrtcbin 的统计信息原文（排查用，同步调用，几毫秒） */
    QString statsDump() const;

    /**
     * 这条连接从 start() 到现在的累计数（只看不改，主线程调用）。
     * 「坏帧」= 自己缺包，或者它参考的前一帧缺包的帧：解出来不可能是对的（花屏 / 黑底残影），
     * 要到下一个完整的关键帧才恢复。这些帧在解包那一步就丢掉、不显示，画面停在上一帧。
     * 按收到的 RTP 包算出来的，不依赖解码器报不报错。
     */
    struct Totals {
        // 控制端
        quint64 framesIn = 0;         // 收到的帧
        quint64 framesShown = 0;      // 交给界面显示的帧
        quint64 keyframesOk = 0;      // 完整收到的关键帧
        quint64 badFrames = 0;        // 坏帧
        quint64 brokenMs = 0;         // 参考链断着的总时长（= 画面因缺包停住的时长）
        quint64 missingPackets = 0;   // 抖动缓冲之后还缺的包（重传没补回来，或来晚了被扔掉）
        // 被控端
        quint64 encFrames = 0;        // 编码器出的帧
        quint64 encKeyframes = 0;     // 其中的关键帧
        quint64 encBytes = 0;
    };
    Totals totals() const;

    /** 第一个可用的 H.264 编码器描述（带参数的管线片段）；都不可用返回空。结果按进程缓存 */
    static QString pickEncoder(int bitrateKbps, int fps, QString *nameOut = nullptr);

signals:
    void localDescription(const QString &type, const QString &sdp);
    void localIce(int mlineIndex, const QString &candidate);
    /** new / checking / connected / completed / failed / disconnected / closed */
    void iceStateChanged(const QString &state);
    /** Viewer：画面尺寸第一次确定或变化 */
    void videoSizeChanged(int width, int height);
    /** Viewer：最近一秒实际显示的帧数 */
    void fpsChanged(int fps);
    /** 运行统计：传画面期间每 5 秒一行（同一行也写进 rc.txt） */
    void statsLine(const QString &line);
    /** 实际选中的线路确定了 / 变了：relayed = 经中转 */
    void linkKnown(bool relayed);
    void dataChannelOpenChanged(bool open);
    void dataMessage(const QString &text);
    void fileChannelOpenChanged(bool open);
    void fileText(const QString &text);
    void fileData(const QByteArray &bytes);
    void error(const QString &message);

private:
    struct BusHook;                          // GStreamer 总线回调（.cpp 里定义）
    struct Meter;                            // 运行统计用的计数器和探针（.cpp 里定义）
    struct NetSample;                        // 一次 get-stats 里用得上的数（.cpp 里定义）
    struct ChannelCtx { RcPeer *self; int kind; };

    // GStreamer 回调（在 GStreamer 的线程里，只做最少的事，再转到主线程）
    static void onNegotiationNeeded(GstElement *webrtc, void *user);
    static void onIceCandidate(GstElement *webrtc, unsigned int mline, char *candidate, void *user);
    static void onIceStateNotify(GstElement *webrtc, void *pspec, void *user);
    static void onPadAdded(GstElement *webrtc, GstPad *pad, void *user);
    static void onOfferCreated(GstPromise *promise, void *user);
    static void onRemoteOfferSet(GstPromise *promise, void *user);
    static void onAnswerCreated(GstPromise *promise, void *user);
    static int onNewSample(GstElement *sink, void *user);
    static void onDataChannel(GstElement *webrtc, void *channel, void *user);
    static void onChannelOpen(void *channel, void *user);
    static void onChannelClose(void *channel, void *user);
    static void onChannelString(void *channel, char *text, void *user);
    static void onChannelBytes(void *channel, void *bytes, void *user);
    static void onStatsReady(GstPromise *promise, void *user);

    void requestStats();
    void logStats(const NetSample &sample);
    void checkKeyframe();
    void applyJitter(int ms, const QString &why);
    void attachChannel(int kind, void *channel);   // 接管一个引用
    void setChannelOpen(int kind, bool open);
    bool setHostCaps(int width, int height, int fps);
    void applyIceServers(const Options &options);
    void deliverFrame(const QVideoFrame &frame, int width, int height);
    void flushFrame();
    void fail(const QString &message);
    const char *tag() const { return m_role == Host ? "被控端" : "控制端"; }

    const Role m_role;
    GstElement *m_pipeline = nullptr;
    GstElement *m_webrtc = nullptr;
    std::atomic<bool> m_stopping{false};
    std::atomic<int> m_warnings{0};

    QString m_encoderName;
    QString m_decoderName;
    QList<QPair<int, QString>> m_pendingIce;   // 远端描述还没设时先攒着
    bool m_remoteSet = false;

    // 数据通道：[0] 键鼠，[1] 文件。指针只在主线程读写
    ChannelCtx m_ctx[2];
    void *m_channels[2] = { nullptr, nullptr };
    bool m_channelOpen[2] = { false, false };

    // Viewer 画面
    QPointer<QVideoSink> m_sink;
    FrameTap m_frameTap;
    QMutex m_frameMutex;
    QVideoFrame m_latestFrame;
    int m_latestWidth = 0;
    int m_latestHeight = 0;
    std::atomic<bool> m_flushPosted{false};
    std::atomic<int> m_frameCount{0};
    int m_videoWidth = 0;
    int m_videoHeight = 0;
    QTimer m_fpsTimer;

    // 运行统计
    Meter *m_meter;
    QTimer m_statsTimer;

    // Viewer：缺关键帧时主动向对方要；抖动缓冲按线路调
    GstPad *m_videoPad = nullptr;    // webrtcbin 出画面的那个口（持一个引用；m_frameMutex 保护）
    QTimer m_keyTimer;
    qint64 m_lastKeyRequestUs = 0;
    int m_keyRequests = 0;
    bool m_jitterAuto = false;
    int m_jitterMs = 0;
};

#endif // RCPEER_H
