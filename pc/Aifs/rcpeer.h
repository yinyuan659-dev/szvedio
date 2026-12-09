#ifndef RCPEER_H
#define RCPEER_H

#include <QObject>
#include <QMutex>
#include <QPointer>
#include <QStringList>
#include <QTimer>
#include <QVideoFrame>
#include <atomic>

class QVideoSink;
typedef struct _GstElement GstElement;
typedef struct _GstPad GstPad;
typedef struct _GstPromise GstPromise;

/**
 * 远程控制：一条 WebRTC 连接（GStreamer webrtcbin），和信令 / 后端 / 界面都不耦合。
 *
 *   Host   = 被控端：采集本机桌面（d3d11screencapturesrc）→ 硬件编码 H.264 → 发送。负责发 offer。
 *   Viewer = 控制端：接收 → 解码 → 把画面交给 QVideoSink（QML 的 VideoOutput）。收到 offer 后回 answer。
 *
 * 用法：start() 之后把 localDescription / localIce 两个信号的内容经信令发给对方，
 * 把对方发来的用 setRemoteDescription / addRemoteIce 喂进来。所有信号都在主线程发出。
 * 不依赖 GstPlayer（实时流那条链路），两边互不影响。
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
        int monitorIndex = -1;       // -1 = 主屏
        int width = 0;               // 0 = 不缩放，按屏幕原始分辨率
        int height = 0;
        int fps = 30;
        int bitrateKbps = 4000;
        // 以下只有 Viewer 用
        int jitterMs = 60;           // 抖动缓冲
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
     * 数据通道（P3 键鼠回传用，可靠有序）：Host 建、Viewer 自动收到，两边都能发。
     * 通道没打开时 sendData 返回 false，不排队。
     */
    bool sendData(const QString &text);
    bool dataChannelOpen() const { return m_channelOpen; }

    /** Host：实际选中的编码器（start 成功后有值） */
    QString encoderName() const { return m_encoderName; }
    /** Viewer：实际选中的解码器（收到画面轨道后有值） */
    QString decoderName() const { return m_decoderName; }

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
    void dataChannelOpenChanged(bool open);
    void dataMessage(const QString &text);
    void error(const QString &message);

private:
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
    static void onChannelMessage(void *channel, char *text, void *user);

    void attachChannel(void *channel);   // 接管一个引用
    void setChannelOpen(bool open);
    void applyIceServers(const Options &options);
    void deliverFrame(const QVideoFrame &frame, int width, int height);
    void flushFrame();
    void fail(const QString &message);

    const Role m_role;
    GstElement *m_pipeline = nullptr;
    GstElement *m_webrtc = nullptr;
    std::atomic<bool> m_stopping{false};

    QString m_encoderName;
    QString m_decoderName;
    QList<QPair<int, QString>> m_pendingIce;   // 远端描述还没设时先攒着
    bool m_remoteSet = false;
    void *m_channel = nullptr;                 // GstWebRTCDataChannel*，只在主线程读写
    bool m_channelOpen = false;

    // Viewer 画面
    QPointer<QVideoSink> m_sink;
    QMutex m_frameMutex;
    QVideoFrame m_latestFrame;
    int m_latestWidth = 0;
    int m_latestHeight = 0;
    std::atomic<bool> m_flushPosted{false};
    std::atomic<int> m_frameCount{0};
    int m_videoWidth = 0;
    int m_videoHeight = 0;
    QTimer m_fpsTimer;
};

#endif // RCPEER_H
