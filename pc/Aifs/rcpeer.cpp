#include "rcpeer.h"

#include <QDebug>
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

} // namespace

RcPeer::RcPeer(Role role, QObject *parent)
    : QObject(parent), m_role(role)
{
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
        for (const Candidate &c : candidates) {
            if (!factoryExists(c.name)) continue;
            if (probeEncoder(c.build(2000, 60))) {
                cachedName = QString::fromLatin1(c.name);
                break;
            }
            qWarning() << "[RC] 编码器不可用，试下一个:" << c.name;
        }
        qInfo() << "[RC] 选用编码器:" << (cachedName.isEmpty() ? QStringLiteral("（没有可用的）") : cachedName);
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
    m_remoteSet = false;
    m_pendingIce.clear();

    GError *err = nullptr;
    if (m_role == Host) {
        const QString encoder = pickEncoder(o.bitrateKbps, o.fps, &m_encoderName);
        if (encoder.isEmpty()) {
            fail(QStringLiteral("no_encoder"));
            return false;
        }
        const QString size = (o.width > 0 && o.height > 0)
            ? QStringLiteral(",width=%1,height=%2").arg(o.width).arg(o.height) : QString();
        const QString desc = QStringLiteral(
            "d3d11screencapturesrc show-cursor=true monitor-index=%1 ! d3d11convert ! "
            "video/x-raw(memory:D3D11Memory),format=NV12,framerate=%2/1%3 ! d3d11download ! "
            "queue leaky=downstream max-size-buffers=2 max-size-time=0 max-size-bytes=0 ! "
            "%4 ! h264parse config-interval=-1 ! "
            "rtph264pay pt=96 config-interval=-1 aggregate-mode=zero-latency ! "
            "application/x-rtp,media=video,encoding-name=H264,payload=96,clock-rate=90000 ! "
            "webrtcbin name=rcwb bundle-policy=max-bundle")
            .arg(o.monitorIndex).arg(qBound(5, o.fps, 60)).arg(size, encoder);
        m_pipeline = gst_parse_launch(desc.toUtf8().constData(), &err);
        if (err || !m_pipeline) {
            const QString m = err ? QString::fromUtf8(err->message) : QStringLiteral("parse failed");
            if (err) g_error_free(err);
            if (m_pipeline) { gst_object_unref(m_pipeline); m_pipeline = nullptr; }
            fail(QStringLiteral("host_pipeline: ") + m);
            return false;
        }
        m_webrtc = gst_bin_get_by_name(GST_BIN(m_pipeline), "rcwb");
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
    }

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
    } else {
        g_signal_connect(m_webrtc, "pad-added", G_CALLBACK(onPadAdded), this);
        g_signal_connect(m_webrtc, "on-data-channel", G_CALLBACK(onDataChannel), this);
        m_frameCount = 0;
        m_videoWidth = m_videoHeight = 0;
        m_fpsTimer.start();
    }

    if (m_role == Host) {
        // 数据通道要在 webrtcbin 到 READY 之后、协商之前建，offer 里才带得上
        gst_element_set_state(m_pipeline, GST_STATE_READY);
        GObject *channel = nullptr;
        g_signal_emit_by_name(m_webrtc, "create-data-channel", "rc-input", nullptr, &channel);
        if (channel) attachChannel(channel);
        else qWarning() << "[RC] 数据通道建不出来（缺 sctp 插件？），这次连接只能看不能控制";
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
    if (m_webrtc) g_signal_handlers_disconnect_by_data(m_webrtc, this);
    if (m_channel) g_signal_handlers_disconnect_by_data(m_channel, this);
    gst_element_set_state(m_pipeline, GST_STATE_NULL);   // 同步：返回时流线程都已退出
    if (m_channel) {
        g_object_unref(m_channel);
        m_channel = nullptr;
    }
    m_channelOpen = false;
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
        if (!ok) qWarning() << "[RC] add-turn-server 失败";
    }
}

void RcPeer::setRemoteDescription(const QString &type, const QString &sdp)
{
    if (!m_webrtc) return;
    const bool isOffer = (type == QLatin1String("offer"));
    if (isOffer != (m_role == Viewer)) {
        qWarning() << "[RC] 收到不该由这一端处理的" << type;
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
    if (!m_remoteSet) {
        m_pendingIce.append({mlineIndex, candidate});
        return;
    }
    g_signal_emit_by_name(m_webrtc, "add-ice-candidate", guint(mlineIndex), candidate.toUtf8().constData());
}

// ==================== 数据通道 ====================

bool RcPeer::sendData(const QString &text)
{
    if (!m_channel || !m_channelOpen || m_stopping) return false;
    g_signal_emit_by_name(m_channel, "send-string", text.toUtf8().constData());
    return true;
}

void RcPeer::attachChannel(void *channel)
{
    if (m_channel) {
        g_signal_handlers_disconnect_by_data(m_channel, this);
        g_object_unref(m_channel);
    }
    m_channel = channel;
    g_signal_connect(m_channel, "on-open", G_CALLBACK(onChannelOpen), this);
    g_signal_connect(m_channel, "on-close", G_CALLBACK(onChannelClose), this);
    g_signal_connect(m_channel, "on-message-string", G_CALLBACK(onChannelMessage), this);
    // 接上回调之前它可能已经开了
    GstWebRTCDataChannelState state = GST_WEBRTC_DATA_CHANNEL_STATE_CONNECTING;
    g_object_get(m_channel, "ready-state", &state, nullptr);
    setChannelOpen(state == GST_WEBRTC_DATA_CHANNEL_STATE_OPEN);
}

void RcPeer::setChannelOpen(bool open)
{
    if (m_channelOpen == open) return;
    m_channelOpen = open;
    emit dataChannelOpenChanged(open);
}

// Viewer：对方建的通道到了
void RcPeer::onDataChannel(GstElement *, void *channel, void *user)
{
    auto *self = static_cast<RcPeer *>(user);
    if (self->m_stopping || !channel) return;
    g_object_ref(channel);
    postToMain(self, [self, channel]() {
        if (self->m_stopping || !self->m_pipeline) { g_object_unref(channel); return; }
        self->attachChannel(channel);
    });
}

void RcPeer::onChannelOpen(void *, void *user)
{
    auto *self = static_cast<RcPeer *>(user);
    if (self->m_stopping) return;
    postToMain(self, [self]() { if (!self->m_stopping) self->setChannelOpen(true); });
}

void RcPeer::onChannelClose(void *, void *user)
{
    auto *self = static_cast<RcPeer *>(user);
    if (self->m_stopping) return;
    postToMain(self, [self]() { if (!self->m_stopping) self->setChannelOpen(false); });
}

void RcPeer::onChannelMessage(void *, char *text, void *user)
{
    auto *self = static_cast<RcPeer *>(user);
    if (self->m_stopping || !text) return;
    const QString s = QString::fromUtf8(text);
    postToMain(self, [self, s]() { if (!self->m_stopping) emit self->dataMessage(s); });
}

void RcPeer::setVideoSink(QVideoSink *sink)
{
    m_sink = sink;
}

void RcPeer::fail(const QString &message)
{
    qWarning() << "[RC]" << (m_role == Host ? "host" : "viewer") << "error:" << message;
    emit error(message);
}

// ==================== GStreamer 回调 ====================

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
    postToMain(self, [self, sdp]() { if (!self->m_stopping) emit self->localDescription(QStringLiteral("answer"), sdp); });
}

void RcPeer::onIceCandidate(GstElement *, unsigned int mline, char *candidate, void *user)
{
    auto *self = static_cast<RcPeer *>(user);
    if (self->m_stopping || !candidate) return;
    const QString c = QString::fromUtf8(candidate);
    const int idx = int(mline);
    postToMain(self, [self, idx, c]() { if (!self->m_stopping) emit self->localIce(idx, c); });
}

void RcPeer::onIceStateNotify(GstElement *webrtc, void *, void *user)
{
    auto *self = static_cast<RcPeer *>(user);
    if (self->m_stopping) return;
    GstWebRTCICEConnectionState state = GST_WEBRTC_ICE_CONNECTION_STATE_NEW;
    g_object_get(webrtc, "ice-connection-state", &state, nullptr);
    const QString name = iceStateName(state);
    postToMain(self, [self, name]() { if (!self->m_stopping) emit self->iceStateChanged(name); });
}

// Viewer：对方的画面轨道到了 → 接上 解包 / 解码 / 取帧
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

// Viewer：解码出一帧（NV12，系统内存）→ 拷进 QVideoFrame。只留最新一帧，主线程来不及取就直接换掉。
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
        m_videoWidth = w;
        m_videoHeight = h;
        emit videoSizeChanged(w, h);
    }
    if (m_sink) m_sink->setVideoFrame(frame);
}
