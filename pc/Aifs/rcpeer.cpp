#include "rcpeer.h"

#include "rclog.h"

#include <QVideoFrameFormat>
#include <QVideoSink>

#include <gst/gst.h>
#include <gst/sdp/sdp.h>
#include <gst/video/video.h>
#ifndef GST_USE_UNSTABLE_API
#define GST_USE_UNSTABLE_API
#endif
#include <gst/webrtc/webrtc.h>

#include <cstring>

namespace {

enum { ChInput = 0, ChFile = 1 };
const char *const kChannelLabel[2] = { "rc-input", "rc-file" };
const char *const kChannelName[2] = { "键鼠通道", "文件通道" };

// GStreamer 线程 → 主线程。peer 在 stop() 里先把管线停到 NULL（流线程全部退出）才会析构，
// 所以回调里拿到的指针在回调期间一定有效；m_stopping 用来丢掉收尾阶段迟到的回调。
template <typename Fn>
void postToMain(RcPeer *peer, Fn &&fn)
{
    QMetaObject::invokeMethod(peer, std::forward<Fn>(fn), Qt::QueuedConnection);
}

bool factoryExists(const char *name)
{
    GstElementFactory *f = gst_element_factory_find(name);
    if (!f) return false;
    gst_object_unref(f);
    return true;
}

// 用真实的桌面采集跑 5 帧过一遍编码器：元素在不在、参数认不认、显卡 / 驱动行不行，一次验完。
bool probeEncoder(const QString &encoder)
{
    const QString desc = QStringLiteral(
        "d3d11screencapturesrc num-buffers=5 ! d3d11convert ! "
        "video/x-raw(memory:D3D11Memory),format=NV12,width=640,height=360 ! d3d11download ! %1 ! fakesink")
        .arg(encoder);
    GError *err = nullptr;
    GstElement *p = gst_parse_launch(desc.toUtf8().constData(), &err);
    if (err || !p) {
        if (err) g_error_free(err);
        if (p) gst_object_unref(p);
        return false;
    }
    gst_element_set_state(p, GST_STATE_PLAYING);
    GstBus *bus = gst_element_get_bus(p);
    GstMessage *msg = gst_bus_timed_pop_filtered(bus, 4 * GST_SECOND,
                                                 GstMessageType(GST_MESSAGE_EOS | GST_MESSAGE_ERROR));
    const bool ok = msg && GST_MESSAGE_TYPE(msg) == GST_MESSAGE_EOS;
    if (msg) gst_message_unref(msg);
    gst_object_unref(bus);
    gst_element_set_state(p, GST_STATE_NULL);
    gst_object_unref(p);
    return ok;
}

QString iceStateName(GstWebRTCICEConnectionState s)
{
    switch (s) {
    case GST_WEBRTC_ICE_CONNECTION_STATE_NEW: return QStringLiteral("new");
    case GST_WEBRTC_ICE_CONNECTION_STATE_CHECKING: return QStringLiteral("checking");
    case GST_WEBRTC_ICE_CONNECTION_STATE_CONNECTED: return QStringLiteral("connected");
    case GST_WEBRTC_ICE_CONNECTION_STATE_COMPLETED: return QStringLiteral("completed");
    case GST_WEBRTC_ICE_CONNECTION_STATE_FAILED: return QStringLiteral("failed");
    case GST_WEBRTC_ICE_CONNECTION_STATE_DISCONNECTED: return QStringLiteral("disconnected");
    case GST_WEBRTC_ICE_CONNECTION_STATE_CLOSED: return QStringLiteral("closed");
    }
    return QStringLiteral("unknown");
}

QString sdpText(GstWebRTCSessionDescription *desc)
{
    gchar *text = gst_sdp_message_as_text(desc->sdp);
    const QString s = QString::fromUtf8(text);
    g_free(text);
    return s;
}

QString hostCapsString(int width, int height, int fps)
{
    QString caps = QStringLiteral("video/x-raw(memory:D3D11Memory),format=NV12,framerate=%1/1").arg(qBound(5, fps, 60));
    if (width > 0 && height > 0) caps += QStringLiteral(",width=%1,height=%2").arg(width).arg(height);
    return caps;
}

} // namespace

// 管线总线上的消息：错误和警告写日志，错误再报给上层。在发消息的那个线程里直接被调用。
struct RcPeer::BusHook {
    static GstBusSyncReply sync(GstBus *, GstMessage *msg, gpointer user)
    {
        auto *self = static_cast<RcPeer *>(user);
        const GstMessageType type = GST_MESSAGE_TYPE(msg);
        if (!self->m_stopping && (type == GST_MESSAGE_ERROR || type == GST_MESSAGE_WARNING)) {
            GError *err = nullptr;
            gchar *debug = nullptr;
            if (type == GST_MESSAGE_ERROR) gst_message_parse_error(msg, &err, &debug);
            else gst_message_parse_warning(msg, &err, &debug);
            const QString text = QStringLiteral("%1: %2").arg(
                QString::fromUtf8(GST_MESSAGE_SRC(msg) ? GST_OBJECT_NAME(GST_MESSAGE_SRC(msg)) : "?"),
                QString::fromUtf8(err ? err->message : "?"));
            const QString detail = QString::fromUtf8(debug ? debug : "").left(300);
            if (err) g_error_free(err);
            g_free(debug);
            if (type == GST_MESSAGE_ERROR) {
                RCLOG << self->tag() << " 管线错误 " << text << " | " << detail;
                postToMain(self, [self, text]() { if (!self->m_stopping) self->fail(QStringLiteral("pipeline: ") + text); });
            } else if (self->m_warnings.fetch_add(1) < 20) {   // 警告可能刷屏，一条连接最多记 20 条
                RCLOG << self->tag() << " 管线警告 " << text << " | " << detail;
            }
        }
        gst_message_unref(msg);
        return GST_BUS_DROP;
    }
};

RcPeer::RcPeer(Role role, QObject *parent)
    : QObject(parent), m_role(role)
{
    m_ctx[ChInput] = { this, ChInput };
    m_ctx[ChFile] = { this, ChFile };
    m_fpsTimer.setInterval(1000);
    connect(&m_fpsTimer, &QTimer::timeout, this, [this]() { emit fpsChanged(m_frameCount.exchange(0)); });
}

RcPeer::~RcPeer()
{
    stop();
}

// 编码器按「硬件优先」挨个试，第一个真能出码流的就用它。都按低延迟配：不要 B 帧、CBR、2 秒一个关键帧
// （丢包时对方会要关键帧，webrtcbin 把请求转成 force-key-unit 事件，编码器照做）。
QString RcPeer::pickEncoder(int bitrateKbps, int fps, QString *nameOut)
{
    static QString cachedName;          // 探测一次要几百毫秒，按进程缓存
    static bool probed = false;
    static QMutex mutex;                // 被控端在后台线程预热、主线程随后再取：串行化
    QMutexLocker lock(&mutex);

    const int gop = qMax(15, fps * 2);
    // %1 = 码率（bps = true 的单位是 bit/s，其余是 kbit/s），%2 = 关键帧间隔（帧）
    struct Candidate {
        const char *name;
        QString desc;
        bool bps;
        QString build(int kbps, int gopFrames) const { return desc.arg(bps ? kbps * 1000 : kbps).arg(gopFrames); }
    };
    const QList<Candidate> candidates = {
        { "nvautogpuh264enc", QStringLiteral("nvautogpuh264enc bitrate=%1 rc-mode=cbr tune=ultra-low-latency zerolatency=true bframes=0 gop-size=%2"), false },
        { "qsvh264enc",       QStringLiteral("qsvh264enc bitrate=%1 low-latency=true gop-size=%2"), false },
        { "amfh264enc",       QStringLiteral("amfh264enc bitrate=%1 gop-size=%2"), false },
        { "mfh264enc",        QStringLiteral("mfh264enc bitrate=%1 rc-mode=cbr low-latency=true gop-size=%2"), false },
        { "x264enc",          QStringLiteral("x264enc bitrate=%1 tune=zerolatency speed-preset=veryfast bframes=0 key-int-max=%2"), false },
        { "openh264enc",      QStringLiteral("openh264enc bitrate=%1 rate-control=bitrate complexity=low gop-size=%2"), true },
    };

    if (!probed) {
        probed = true;
        QStringList tried;
        for (const Candidate &c : candidates) {
            if (!factoryExists(c.name)) { tried << QString::fromLatin1(c.name) + QStringLiteral("=没有"); continue; }
            if (probeEncoder(c.build(2000, 60))) {
                cachedName = QString::fromLatin1(c.name);
                tried << cachedName + QStringLiteral("=可用");
                break;
            }
            tried << QString::fromLatin1(c.name) + QStringLiteral("=试了不行");
        }
        RCLOG << "编码器探测：" << tried.join(QStringLiteral("，"))
              << " → 选用 " << (cachedName.isEmpty() ? QStringLiteral("（没有可用的）") : cachedName);
    }
    if (nameOut) *nameOut = cachedName;
    for (const Candidate &c : candidates) {
        if (cachedName == QLatin1String(c.name)) return c.build(bitrateKbps, gop);
    }
    return QString();
}

bool RcPeer::start(const Options &o)
{
    if (m_pipeline) stop();
    m_stopping = false;
    m_warnings = 0;
    m_remoteSet = false;
    m_pendingIce.clear();

    GError *err = nullptr;
    if (m_role == Host) {
        const QString encoder = pickEncoder(o.bitrateKbps, o.fps, &m_encoderName);
        if (encoder.isEmpty()) {
            fail(QStringLiteral("no_encoder"));
            return false;
        }
        const QString monitor = o.monitorHandle ? QStringLiteral("monitor-handle=%1").arg(o.monitorHandle)
                                                : QStringLiteral("monitor-index=-1");
        const QString desc = QStringLiteral(
            "d3d11screencapturesrc name=rcsrc show-cursor=true %1 ! d3d11convert ! "
            "capsfilter name=rccaps caps=\"%2\" ! d3d11download ! "
            "queue leaky=downstream max-size-buffers=2 max-size-time=0 max-size-bytes=0 ! "
            "%3 name=rcenc ! h264parse config-interval=-1 ! "
            "rtph264pay pt=96 config-interval=-1 aggregate-mode=zero-latency ! "
            "application/x-rtp,media=video,encoding-name=H264,payload=96,clock-rate=90000 ! "
            "webrtcbin name=rcwb bundle-policy=max-bundle")
            .arg(monitor, hostCapsString(o.width, o.height, o.fps), encoder);
        m_pipeline = gst_parse_launch(desc.toUtf8().constData(), &err);
        if (err || !m_pipeline) {
            const QString m = err ? QString::fromUtf8(err->message) : QStringLiteral("parse failed");
            if (err) g_error_free(err);
            if (m_pipeline) { gst_object_unref(m_pipeline); m_pipeline = nullptr; }
            fail(QStringLiteral("host_pipeline: ") + m);
            return false;
        }
        m_webrtc = gst_bin_get_by_name(GST_BIN(m_pipeline), "rcwb");
        RCLOG << tag() << " 启动：编码器 " << m_encoderName << "，" << o.width << "x" << o.height << " " << o.fps << "fps "
              << o.bitrateKbps << "kbps，屏幕 " << (o.monitorHandle ? QStringLiteral("0x%1").arg(o.monitorHandle, 0, 16) : QStringLiteral("主屏"))
              << "，STUN " << (o.stunServer.isEmpty() ? QStringLiteral("无") : o.stunServer) << "，TURN " << o.turnUris.size() << " 个";
    } else {
        m_pipeline = gst_pipeline_new("rc-viewer");
        m_webrtc = gst_element_factory_make("webrtcbin", "rcwb");
        if (!m_pipeline || !m_webrtc) {
            if (m_webrtc) gst_object_unref(m_webrtc);
            if (m_pipeline) gst_object_unref(m_pipeline);
            m_pipeline = m_webrtc = nullptr;
            fail(QStringLiteral("viewer_pipeline: webrtcbin missing"));
            return false;
        }
        g_object_set(m_webrtc, "bundle-policy", 3 /* max-bundle */, "latency", guint(qBound(0, o.jitterMs, 2000)), nullptr);
        gst_bin_add(GST_BIN(m_pipeline), m_webrtc);
        gst_object_ref(m_webrtc);   // 和 Host 分支一样自己再持一个引用，stop() 里统一 unref
        RCLOG << tag() << " 启动：抖动缓冲 " << o.jitterMs << "ms，STUN " << (o.stunServer.isEmpty() ? QStringLiteral("无") : o.stunServer)
              << "，TURN " << o.turnUris.size() << " 个";
    }

    GstBus *bus = gst_element_get_bus(m_pipeline);
    gst_bus_set_sync_handler(bus, BusHook::sync, this, nullptr);
    gst_object_unref(bus);

    applyIceServers(o);

    g_signal_connect(m_webrtc, "on-ice-candidate", G_CALLBACK(onIceCandidate), this);
    g_signal_connect(m_webrtc, "notify::ice-connection-state", G_CALLBACK(onIceStateNotify), this);
    if (m_role == Host) {
        g_signal_connect(m_webrtc, "on-negotiation-needed", G_CALLBACK(onNegotiationNeeded), this);
        // 只发不收；开 NACK（丢包先重传，不行再要关键帧）
        GstWebRTCRTPTransceiver *trans = nullptr;
        g_signal_emit_by_name(m_webrtc, "get-transceiver", 0, &trans);
        if (trans) {
            g_object_set(trans, "direction", GST_WEBRTC_RTP_TRANSCEIVER_DIRECTION_SENDONLY, "do-nack", TRUE, nullptr);
            gst_object_unref(trans);
        }
        // 数据通道要在 webrtcbin 到 READY 之后、协商之前建，offer 里才带得上
        gst_element_set_state(m_pipeline, GST_STATE_READY);
        for (int kind = 0; kind < 2; ++kind) {
            GObject *channel = nullptr;
            g_signal_emit_by_name(m_webrtc, "create-data-channel", kChannelLabel[kind], nullptr, &channel);
            if (channel) attachChannel(kind, channel);
            else RCLOG << tag() << " " << kChannelName[kind] << "建不出来（缺 sctp 插件？）";
        }
    } else {
        g_signal_connect(m_webrtc, "pad-added", G_CALLBACK(onPadAdded), this);
        g_signal_connect(m_webrtc, "on-data-channel", G_CALLBACK(onDataChannel), this);
        m_frameCount = 0;
        m_videoWidth = m_videoHeight = 0;
        m_fpsTimer.start();
    }

    if (gst_element_set_state(m_pipeline, GST_STATE_PLAYING) == GST_STATE_CHANGE_FAILURE) {
        stop();
        fail(QStringLiteral("pipeline_start_failed"));
        return false;
    }
    return true;
}

void RcPeer::stop()
{
    m_stopping = true;
    m_fpsTimer.stop();
    if (!m_pipeline) return;
    RCLOG << tag() << " 停止";
    if (m_webrtc) g_signal_handlers_disconnect_by_data(m_webrtc, this);
    for (int kind = 0; kind < 2; ++kind) {
        if (m_channels[kind]) g_signal_handlers_disconnect_by_data(m_channels[kind], &m_ctx[kind]);
    }
    GstBus *bus = gst_element_get_bus(m_pipeline);
    gst_bus_set_sync_handler(bus, nullptr, nullptr, nullptr);
    gst_object_unref(bus);
    gst_element_set_state(m_pipeline, GST_STATE_NULL);   // 同步：返回时流线程都已退出
    for (int kind = 0; kind < 2; ++kind) {
        if (m_channels[kind]) g_object_unref(m_channels[kind]);
        m_channels[kind] = nullptr;
        m_channelOpen[kind] = false;
    }
    if (m_webrtc) gst_object_unref(m_webrtc);
    gst_object_unref(m_pipeline);
    m_webrtc = nullptr;
    m_pipeline = nullptr;
    m_pendingIce.clear();
    m_remoteSet = false;
    QMutexLocker lock(&m_frameMutex);
    m_latestFrame = QVideoFrame();
}

void RcPeer::applyIceServers(const Options &o)
{
    if (!o.stunServer.isEmpty()) {
        const QByteArray uri = "stun://" + o.stunServer.toUtf8();
        g_object_set(m_webrtc, "stun-server", uri.constData(), nullptr);
    }
    for (const QString &turn : o.turnUris) {
        gboolean ok = FALSE;
        g_signal_emit_by_name(m_webrtc, "add-turn-server", turn.toUtf8().constData(), &ok);
        if (!ok) RCLOG << tag() << " 加中转服务器失败";   // 地址里带账号密码，不写进日志
    }
}

void RcPeer::setRemoteDescription(const QString &type, const QString &sdp)
{
    if (!m_webrtc) return;
    const bool isOffer = (type == QLatin1String("offer"));
    if (isOffer != (m_role == Viewer)) {
        RCLOG << tag() << " 收到不该由这一端处理的 " << type << "，丢弃";
        return;
    }
    GstSDPMessage *msg = nullptr;
    gst_sdp_message_new(&msg);
    const QByteArray utf8 = sdp.toUtf8();
    if (gst_sdp_message_parse_buffer(reinterpret_cast<const guint8 *>(utf8.constData()), guint(utf8.size()), msg) != GST_SDP_OK) {
        gst_sdp_message_free(msg);
        fail(QStringLiteral("bad_sdp"));
        return;
    }
    RCLOG << tag() << " 收到对方的 " << type << "（" << utf8.size() << " 字节，" << gst_sdp_message_medias_len(msg) << " 路媒体）";
    GstWebRTCSessionDescription *desc = gst_webrtc_session_description_new(
        isOffer ? GST_WEBRTC_SDP_TYPE_OFFER : GST_WEBRTC_SDP_TYPE_ANSWER, msg);   // 接管 msg
    GstPromise *promise = isOffer ? gst_promise_new_with_change_func(onRemoteOfferSet, this, nullptr) : nullptr;
    g_signal_emit_by_name(m_webrtc, "set-remote-description", desc, promise);
    gst_webrtc_session_description_free(desc);

    // webrtcbin 内部按顺序处理：排在 set-remote-description 后面的候选一定在它之后生效
    m_remoteSet = true;
    for (const auto &c : std::as_const(m_pendingIce)) {
        g_signal_emit_by_name(m_webrtc, "add-ice-candidate", guint(c.first), c.second.toUtf8().constData());
    }
    m_pendingIce.clear();
}

void RcPeer::addRemoteIce(int mlineIndex, const QString &candidate)
{
    if (!m_webrtc || candidate.isEmpty() || mlineIndex < 0) return;
    RCLOG << tag() << " 对方候选 " << candidate;
    if (!m_remoteSet) {
        m_pendingIce.append({mlineIndex, candidate});
        return;
    }
    g_signal_emit_by_name(m_webrtc, "add-ice-candidate", guint(mlineIndex), candidate.toUtf8().constData());
}

void RcPeer::setVideoSink(QVideoSink *sink)
{
    m_sink = sink;
}

void RcPeer::fail(const QString &message)
{
    RCLOG << tag() << " 出错：" << message;
    emit error(message);
}

QString RcPeer::statsDump() const
{
    if (!m_webrtc) return QString();
    QString out;
    GstPromise *promise = gst_promise_new();
    g_signal_emit_by_name(m_webrtc, "get-stats", nullptr, promise);
    if (gst_promise_wait(promise) == GST_PROMISE_RESULT_REPLIED) {
        if (const GstStructure *s = gst_promise_get_reply(promise)) {
            gchar *text = gst_structure_to_string(s);
            out = QString::fromUtf8(text);
            g_free(text);
        }
    }
    gst_promise_unref(promise);
    return out;
}

// 连上以后实际走的是哪一对地址。candidate-type：host = 本机网卡，srflx / prflx = 打洞出来的公网地址，relay = 中转
bool RcPeer::selectedLink(QString *summary) const
{
    QString localType, localAddr, remoteType, remoteAddr;
    if (m_webrtc) {
        GstPromise *promise = gst_promise_new();
        g_signal_emit_by_name(m_webrtc, "get-stats", nullptr, promise);
        if (gst_promise_wait(promise) == GST_PROMISE_RESULT_REPLIED) {
            const GstStructure *stats = gst_promise_get_reply(promise);
            const int n = stats ? gst_structure_n_fields(stats) : 0;
            for (int i = 0; i < n; ++i) {
                const GValue *v = gst_structure_get_value(stats, gst_structure_nth_field_name(stats, guint(i)));
                if (!v || !GST_VALUE_HOLDS_STRUCTURE(v)) continue;
                const GstStructure *s = gst_value_get_structure(v);
                const bool local = gst_structure_has_name(s, "local-candidate");
                if (!local && !gst_structure_has_name(s, "remote-candidate")) continue;
                const QString type = QString::fromUtf8(gst_structure_get_string(s, "candidate-type"));
                const QString addr = QString::fromUtf8(gst_structure_get_string(s, "address"));
                if (local) { localType = type; localAddr = addr; } else { remoteType = type; remoteAddr = addr; }
            }
        }
        gst_promise_unref(promise);
    }
    const bool relayed = localType == QLatin1String("relay") || remoteType == QLatin1String("relay");
    if (summary) {
        *summary = localType.isEmpty() ? QStringLiteral("（没取到）")
            : QStringLiteral("本机 %1 %2 ↔ 对方 %3 %4 → %5").arg(localType, localAddr, remoteType, remoteAddr,
                                                              relayed ? QStringLiteral("中转") : QStringLiteral("直连"));
    }
    return relayed;
}

// ==================== Host：换画质 / 换屏幕 ====================

bool RcPeer::setHostCaps(int width, int height, int fps)
{
    GstElement *filter = gst_bin_get_by_name(GST_BIN(m_pipeline), "rccaps");
    if (!filter) return false;
    GstCaps *caps = gst_caps_from_string(hostCapsString(width, height, fps).toUtf8().constData());
    g_object_set(filter, "caps", caps, nullptr);
    gst_caps_unref(caps);
    gst_object_unref(filter);
    return true;
}

bool RcPeer::reconfigure(int width, int height, int fps, int bitrateKbps)
{
    if (m_role != Host || !m_pipeline) return false;
    bool ok = setHostCaps(width, height, fps);
    if (GstElement *enc = gst_bin_get_by_name(GST_BIN(m_pipeline), "rcenc")) {
        const int value = m_encoderName == QLatin1String("openh264enc") ? bitrateKbps * 1000 : bitrateKbps;
        gst_util_set_object_arg(G_OBJECT(enc), "bitrate", QByteArray::number(value).constData());
        gst_object_unref(enc);
    } else {
        ok = false;
    }
    RCLOG << tag() << " 改画质：" << width << "x" << height << " " << fps << "fps " << bitrateKbps << "kbps " << (ok ? "已下发" : "失败");
    return ok;
}

bool RcPeer::switchMonitor(quint64 monitorHandle, int width, int height, int fps)
{
    if (m_role != Host || !m_pipeline) return false;
    GstElement *src = gst_bin_get_by_name(GST_BIN(m_pipeline), "rcsrc");
    if (!src) return false;
    // 采集源单独退到 READY（放掉原来那块屏）→ 换屏 → 再跟上管线。只到 READY 不到 NULL：时钟要留着
    gst_element_set_locked_state(src, TRUE);
    gst_element_set_state(src, GST_STATE_READY);
    gst_element_get_state(src, nullptr, nullptr, 2 * GST_SECOND);
    if (monitorHandle) g_object_set(src, "monitor-handle", guint64(monitorHandle), nullptr);
    else g_object_set(src, "monitor-handle", guint64(0), "monitor-index", -1, nullptr);
    setHostCaps(width, height, fps);
    gst_element_set_locked_state(src, FALSE);
    const bool ok = gst_element_sync_state_with_parent(src);
    gst_object_unref(src);
    RCLOG << tag() << " 换屏幕：" << (monitorHandle ? QStringLiteral("0x%1").arg(monitorHandle, 0, 16) : QStringLiteral("主屏"))
          << " " << width << "x" << height << " " << (ok ? "已切" : "失败");
    return ok;
}

// ==================== 数据通道 ====================

bool RcPeer::sendData(const QString &text)
{
    if (!m_channels[ChInput] || !m_channelOpen[ChInput] || m_stopping) return false;
    g_signal_emit_by_name(m_channels[ChInput], "send-string", text.toUtf8().constData());
    return true;
}

bool RcPeer::sendFileText(const QString &text)
{
    if (!m_channels[ChFile] || !m_channelOpen[ChFile] || m_stopping) return false;
    g_signal_emit_by_name(m_channels[ChFile], "send-string", text.toUtf8().constData());
    return true;
}

bool RcPeer::sendFileData(const QByteArray &bytes)
{
    if (!m_channels[ChFile] || !m_channelOpen[ChFile] || m_stopping) return false;
    GBytes *b = g_bytes_new(bytes.constData(), gsize(bytes.size()));
    g_signal_emit_by_name(m_channels[ChFile], "send-data", b);
    g_bytes_unref(b);
    return true;
}

quint64 RcPeer::fileBufferedAmount() const
{
    if (!m_channels[ChFile]) return 0;
    guint64 amount = 0;
    g_object_get(m_channels[ChFile], "buffered-amount", &amount, nullptr);
    return amount;
}

void RcPeer::attachChannel(int kind, void *channel)
{
    if (m_channels[kind]) {
        g_signal_handlers_disconnect_by_data(m_channels[kind], &m_ctx[kind]);
        g_object_unref(m_channels[kind]);
    }
    m_channels[kind] = channel;
    g_signal_connect(channel, "on-open", G_CALLBACK(onChannelOpen), &m_ctx[kind]);
    g_signal_connect(channel, "on-close", G_CALLBACK(onChannelClose), &m_ctx[kind]);
    g_signal_connect(channel, "on-message-string", G_CALLBACK(onChannelString), &m_ctx[kind]);
    g_signal_connect(channel, "on-message-data", G_CALLBACK(onChannelBytes), &m_ctx[kind]);
    // 接上回调之前它可能已经开了
    GstWebRTCDataChannelState state = GST_WEBRTC_DATA_CHANNEL_STATE_CONNECTING;
    g_object_get(channel, "ready-state", &state, nullptr);
    setChannelOpen(kind, state == GST_WEBRTC_DATA_CHANNEL_STATE_OPEN);
}

void RcPeer::setChannelOpen(int kind, bool open)
{
    if (m_channelOpen[kind] == open) return;
    m_channelOpen[kind] = open;
    RCLOG << tag() << " " << kChannelName[kind] << (open ? " 已打开" : " 已关闭");
    if (kind == ChInput) emit dataChannelOpenChanged(open);
    else emit fileChannelOpenChanged(open);
}

// Viewer：对方建的通道到了
void RcPeer::onDataChannel(GstElement *, void *channel, void *user)
{
    auto *self = static_cast<RcPeer *>(user);
    if (self->m_stopping || !channel) return;
    gchar *label = nullptr;
    g_object_get(channel, "label", &label, nullptr);
    int kind = -1;
    for (int k = 0; k < 2; ++k) if (label && !strcmp(label, kChannelLabel[k])) kind = k;
    g_free(label);
    if (kind < 0) return;   // 不认识的通道不接
    g_object_ref(channel);
    postToMain(self, [self, kind, channel]() {
        if (self->m_stopping || !self->m_pipeline) { g_object_unref(channel); return; }
        self->attachChannel(kind, channel);
    });
}

void RcPeer::onChannelOpen(void *, void *user)
{
    auto *ctx = static_cast<ChannelCtx *>(user);
    RcPeer *self = ctx->self;
    const int kind = ctx->kind;
    if (self->m_stopping) return;
    postToMain(self, [self, kind]() { if (!self->m_stopping) self->setChannelOpen(kind, true); });
}

void RcPeer::onChannelClose(void *, void *user)
{
    auto *ctx = static_cast<ChannelCtx *>(user);
    RcPeer *self = ctx->self;
    const int kind = ctx->kind;
    if (self->m_stopping) return;
    postToMain(self, [self, kind]() { if (!self->m_stopping) self->setChannelOpen(kind, false); });
}

void RcPeer::onChannelString(void *, char *text, void *user)
{
    auto *ctx = static_cast<ChannelCtx *>(user);
    RcPeer *self = ctx->self;
    const int kind = ctx->kind;
    if (self->m_stopping || !text) return;
    const QString s = QString::fromUtf8(text);
    postToMain(self, [self, kind, s]() {
        if (self->m_stopping) return;
        if (kind == ChInput) emit self->dataMessage(s);
        else emit self->fileText(s);
    });
}

void RcPeer::onChannelBytes(void *, void *bytes, void *user)
{
    auto *ctx = static_cast<ChannelCtx *>(user);
    RcPeer *self = ctx->self;
    if (self->m_stopping || !bytes || ctx->kind != ChFile) return;   // 键鼠通道不收二进制
    gsize size = 0;
    const void *data = g_bytes_get_data(static_cast<GBytes *>(bytes), &size);
    const QByteArray copy(static_cast<const char *>(data), qsizetype(size));
    postToMain(self, [self, copy]() { if (!self->m_stopping) emit self->fileData(copy); });
}

// ==================== 协商 / ICE ====================

void RcPeer::onNegotiationNeeded(GstElement *webrtc, void *user)
{
    auto *self = static_cast<RcPeer *>(user);
    if (self->m_stopping) return;
    GstPromise *promise = gst_promise_new_with_change_func(onOfferCreated, self, nullptr);
    g_signal_emit_by_name(webrtc, "create-offer", nullptr, promise);
}

void RcPeer::onOfferCreated(GstPromise *promise, void *user)
{
    auto *self = static_cast<RcPeer *>(user);
    GstWebRTCSessionDescription *offer = nullptr;
    if (gst_promise_wait(promise) == GST_PROMISE_RESULT_REPLIED) {
        const GstStructure *reply = gst_promise_get_reply(promise);
        if (reply) gst_structure_get(reply, "offer", GST_TYPE_WEBRTC_SESSION_DESCRIPTION, &offer, nullptr);
    }
    gst_promise_unref(promise);
    if (self->m_stopping) {
        if (offer) gst_webrtc_session_description_free(offer);
        return;
    }
    if (!offer) {
        postToMain(self, [self]() { self->fail(QStringLiteral("create_offer_failed")); });
        return;
    }
    g_signal_emit_by_name(self->m_webrtc, "set-local-description", offer, nullptr);
    const QString sdp = sdpText(offer);
    gst_webrtc_session_description_free(offer);
    RCLOG << self->tag() << " 生成 offer（" << sdp.size() << " 字节）";
    postToMain(self, [self, sdp]() { if (!self->m_stopping) emit self->localDescription(QStringLiteral("offer"), sdp); });
}

void RcPeer::onRemoteOfferSet(GstPromise *promise, void *user)
{
    auto *self = static_cast<RcPeer *>(user);
    gst_promise_unref(promise);
    if (self->m_stopping || !self->m_webrtc) return;
    // 远端 offer 生效后收发器才存在：先开 NACK 再生成 answer（顺序反了 answer 里就没有重传）
    GArray *transceivers = nullptr;
    g_signal_emit_by_name(self->m_webrtc, "get-transceivers", &transceivers);
    if (transceivers) {
        for (guint i = 0; i < transceivers->len; ++i) {
            GstWebRTCRTPTransceiver *t = g_array_index(transceivers, GstWebRTCRTPTransceiver *, i);
            g_object_set(t, "do-nack", TRUE, nullptr);
        }
        g_array_unref(transceivers);
    }
    GstPromise *answer = gst_promise_new_with_change_func(onAnswerCreated, self, nullptr);
    g_signal_emit_by_name(self->m_webrtc, "create-answer", nullptr, answer);
}

void RcPeer::onAnswerCreated(GstPromise *promise, void *user)
{
    auto *self = static_cast<RcPeer *>(user);
    GstWebRTCSessionDescription *answer = nullptr;
    if (gst_promise_wait(promise) == GST_PROMISE_RESULT_REPLIED) {
        const GstStructure *reply = gst_promise_get_reply(promise);
        if (reply) gst_structure_get(reply, "answer", GST_TYPE_WEBRTC_SESSION_DESCRIPTION, &answer, nullptr);
    }
    gst_promise_unref(promise);
    if (self->m_stopping) {
        if (answer) gst_webrtc_session_description_free(answer);
        return;
    }
    if (!answer) {
        postToMain(self, [self]() { self->fail(QStringLiteral("create_answer_failed")); });
        return;
    }
    g_signal_emit_by_name(self->m_webrtc, "set-local-description", answer, nullptr);
    const QString sdp = sdpText(answer);
    gst_webrtc_session_description_free(answer);
    RCLOG << self->tag() << " 生成 answer（" << sdp.size() << " 字节）";
    postToMain(self, [self, sdp]() { if (!self->m_stopping) emit self->localDescription(QStringLiteral("answer"), sdp); });
}

void RcPeer::onIceCandidate(GstElement *, unsigned int mline, char *candidate, void *user)
{
    auto *self = static_cast<RcPeer *>(user);
    if (self->m_stopping || !candidate) return;
    const QString c = QString::fromUtf8(candidate);
    const int idx = int(mline);
    if (c.isEmpty()) {   // 空候选 = 这一路收集完了，不用发给对方
        RCLOG << self->tag() << " 本机候选收集完";
        return;
    }
    RCLOG << self->tag() << " 本机候选 " << c;
    postToMain(self, [self, idx, c]() { if (!self->m_stopping) emit self->localIce(idx, c); });
}

void RcPeer::onIceStateNotify(GstElement *webrtc, void *, void *user)
{
    auto *self = static_cast<RcPeer *>(user);
    if (self->m_stopping) return;
    GstWebRTCICEConnectionState state = GST_WEBRTC_ICE_CONNECTION_STATE_NEW;
    g_object_get(webrtc, "ice-connection-state", &state, nullptr);
    const QString name = iceStateName(state);
    RCLOG << self->tag() << " ICE 状态 " << name;
    postToMain(self, [self, name]() { if (!self->m_stopping) emit self->iceStateChanged(name); });
}

// ==================== Viewer：解码 / 取帧 ====================

// 对方的画面轨道到了 → 接上 解包 / 解码 / 取帧
void RcPeer::onPadAdded(GstElement *, GstPad *pad, void *user)
{
    auto *self = static_cast<RcPeer *>(user);
    if (self->m_stopping || GST_PAD_DIRECTION(pad) != GST_PAD_SRC) return;

    QString decoder;
    if (factoryExists("d3d11h264dec")) decoder = QStringLiteral("d3d11h264dec ! d3d11download");
    else if (factoryExists("avdec_h264")) decoder = QStringLiteral("avdec_h264");
    else if (factoryExists("openh264dec")) decoder = QStringLiteral("openh264dec");
    if (decoder.isEmpty()) {
        postToMain(self, [self]() { self->fail(QStringLiteral("no_decoder")); });
        return;
    }
    const QString name = decoder.section(QLatin1Char(' '), 0, 0);
    RCLOG << self->tag() << " 画面轨道到了，解码器 " << name;
    const QString desc = QStringLiteral(
        "queue ! rtph264depay ! h264parse ! %1 ! videoconvert ! video/x-raw,format=NV12 ! "
        "appsink name=rcsink sync=false max-buffers=2 drop=true emit-signals=true").arg(decoder);
    GError *err = nullptr;
    GstElement *bin = gst_parse_bin_from_description(desc.toUtf8().constData(), TRUE, &err);
    if (err || !bin) {
        const QString m = err ? QString::fromUtf8(err->message) : QStringLiteral("parse failed");
        if (err) g_error_free(err);
        postToMain(self, [self, m]() { self->fail(QStringLiteral("decode_chain: ") + m); });
        return;
    }
    GstElement *sink = gst_bin_get_by_name(GST_BIN(bin), "rcsink");
    g_signal_connect(sink, "new-sample", G_CALLBACK(onNewSample), self);
    gst_object_unref(sink);

    gst_bin_add(GST_BIN(self->m_pipeline), bin);
    gst_element_sync_state_with_parent(bin);
    GstPad *sinkPad = gst_element_get_static_pad(bin, "sink");
    const GstPadLinkReturn linked = gst_pad_link(pad, sinkPad);
    gst_object_unref(sinkPad);
    postToMain(self, [self, name, linked]() {
        self->m_decoderName = name;
        if (linked != GST_PAD_LINK_OK) self->fail(QStringLiteral("decode_chain: link failed"));
    });
}

// 解码出一帧（NV12，系统内存）→ 拷进 QVideoFrame。只留最新一帧，主线程来不及取就直接换掉。
int RcPeer::onNewSample(GstElement *sink, void *user)
{
    auto *self = static_cast<RcPeer *>(user);
    GstSample *sample = nullptr;
    g_signal_emit_by_name(sink, "pull-sample", &sample);
    if (!sample) return GST_FLOW_OK;
    if (!self->m_stopping) {
        GstCaps *caps = gst_sample_get_caps(sample);
        GstBuffer *buffer = gst_sample_get_buffer(sample);
        GstVideoInfo info;
        GstVideoFrame vf;
        if (caps && buffer && gst_video_info_from_caps(&info, caps)
            && GST_VIDEO_INFO_FORMAT(&info) == GST_VIDEO_FORMAT_NV12
            && gst_video_frame_map(&vf, &info, buffer, GST_MAP_READ)) {
            const int w = GST_VIDEO_FRAME_WIDTH(&vf);
            const int h = GST_VIDEO_FRAME_HEIGHT(&vf);
            QVideoFrame frame(QVideoFrameFormat(QSize(w, h), QVideoFrameFormat::Format_NV12));
            if (frame.map(QVideoFrame::WriteOnly)) {
                for (int plane = 0; plane < 2; ++plane) {
                    const uchar *src = static_cast<const uchar *>(GST_VIDEO_FRAME_PLANE_DATA(&vf, plane));
                    const int srcStride = GST_VIDEO_FRAME_PLANE_STRIDE(&vf, plane);
                    uchar *dst = frame.bits(plane);
                    const int dstStride = frame.bytesPerLine(plane);
                    const int rows = plane == 0 ? h : (h + 1) / 2;
                    const int bytes = qMin(qMin(srcStride, dstStride), plane == 0 ? w : ((w + 1) / 2) * 2);
                    for (int y = 0; y < rows; ++y) {
                        memcpy(dst + y * dstStride, src + y * srcStride, size_t(bytes));
                    }
                }
                frame.unmap();
                self->deliverFrame(frame, w, h);
            }
            gst_video_frame_unmap(&vf);
        }
    }
    gst_sample_unref(sample);
    return GST_FLOW_OK;
}

void RcPeer::deliverFrame(const QVideoFrame &frame, int width, int height)
{
    {
        QMutexLocker lock(&m_frameMutex);
        m_latestFrame = frame;
        m_latestWidth = width;
        m_latestHeight = height;
    }
    if (!m_flushPosted.exchange(true)) {
        postToMain(this, [this]() { flushFrame(); });
    }
}

void RcPeer::flushFrame()
{
    m_flushPosted = false;
    QVideoFrame frame;
    int w = 0, h = 0;
    {
        QMutexLocker lock(&m_frameMutex);
        frame = m_latestFrame;
        m_latestFrame = QVideoFrame();
        w = m_latestWidth;
        h = m_latestHeight;
    }
    if (m_stopping || !frame.isValid()) return;
    ++m_frameCount;
    if (w != m_videoWidth || h != m_videoHeight) {
        RCLOG << tag() << " 画面尺寸 " << w << "x" << h << (m_videoWidth ? "（变了）" : "（第一帧）");
        m_videoWidth = w;
        m_videoHeight = h;
        emit videoSizeChanged(w, h);
    }
    if (m_sink) m_sink->setVideoFrame(frame);
}
