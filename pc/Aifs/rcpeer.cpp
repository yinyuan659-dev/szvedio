#include "rcpeer.h"

#include "rclog.h"

#include <QElapsedTimer>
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

// 控制端的抖动缓冲（毫秒），按实际线路给：缓冲要够「丢了 → 要重传 → 重传的包回来」一个来回，
// 也要够一个大关键帧（一两百 KB，一口气发出来）全部到齐；不够的话晚到的包会被扔，画面就坏。
enum { JitterLan = 60, JitterDirect = 120, JitterRelay = 250, JitterMax = 600 };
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

// ==================== 运行统计（只记数、写日志，不影响收发） ====================

namespace {

// webrtcbin 统计里的数，类型各不相同（uint / guint64 / gint64），统一按无符号取；没有这个字段给 0
quint64 statU64(const GstStructure *s, const char *field)
{
    const GValue *v = gst_structure_get_value(s, field);
    if (!v) return 0;
    if (G_VALUE_HOLDS_UINT64(v)) return g_value_get_uint64(v);
    if (G_VALUE_HOLDS_UINT(v)) return g_value_get_uint(v);
    if (G_VALUE_HOLDS_INT64(v)) return quint64(qMax<gint64>(0, g_value_get_int64(v)));
    if (G_VALUE_HOLDS_INT(v)) return quint64(qMax(0, g_value_get_int(v)));
    return 0;
}

double statDouble(const GstStructure *s, const char *field)
{
    const GValue *v = gst_structure_get_value(s, field);
    return v && G_VALUE_HOLDS_DOUBLE(v) ? g_value_get_double(v) : 0.0;
}

// 累计数这 5 秒涨了多少（计数器被重置过就当 0）
quint64 grown(quint64 now, quint64 before)
{
    return now >= before ? now - before : 0;
}

// RTP 包头（RFC 3550）：取序号、时间戳、「一帧的最后一个包」标记，和载荷的位置
bool parseRtp(const guint8 *d, gsize size, quint16 *seq, quint32 *ts, bool *marker, const guint8 **payload, gsize *payloadSize)
{
    if (size < 12 || (d[0] >> 6) != 2) return false;
    *marker = (d[1] & 0x80) != 0;
    *seq = quint16((d[2] << 8) | d[3]);
    *ts = (quint32(d[4]) << 24) | (quint32(d[5]) << 16) | (quint32(d[6]) << 8) | quint32(d[7]);
    gsize offset = 12 + 4 * gsize(d[0] & 0x0F);
    if (d[0] & 0x10) {   // 有扩展头
        if (offset + 4 > size) return false;
        offset += 4 + 4 * ((gsize(d[offset + 2]) << 8) | d[offset + 3]);
    }
    if (offset > size) return false;
    gsize length = size - offset;
    if ((d[0] & 0x20) && length > 0 && d[size - 1] <= length) length -= d[size - 1];   // 尾部填充
    *payload = d + offset;
    *payloadSize = length;
    return true;
}

// H.264 的 RTP 载荷（RFC 6184）：这个包里有没有关键帧（IDR）的数据；它是不是从一个 NAL 的开头开始的
void inspectH264(const guint8 *p, gsize size, bool *idr, bool *nalStart)
{
    *idr = false;
    *nalStart = true;
    if (size < 1) return;
    const int type = p[0] & 0x1F;
    if (type >= 1 && type <= 23) {            // 一个包一个 NAL
        *idr = (type == 5);
    } else if (type == 24) {                  // STAP-A：几个小 NAL 拼在一个包里
        gsize offset = 1;
        while (offset + 2 < size) {
            const gsize length = (gsize(p[offset]) << 8) | p[offset + 1];
            offset += 2;
            if (length == 0 || offset + length > size) break;
            if ((p[offset] & 0x1F) == 5) *idr = true;
            offset += length;
        }
    } else if (type == 28 && size >= 2) {     // FU-A：一个大 NAL 切成几个包
        *nalStart = (p[1] & 0x80) != 0;
        *idr = (p[1] & 0x1F) == 5;
    }
}

} // namespace

// 一次 get-stats 里用得上的数（都是 webrtcbin 的累计值）。在 webrtcbin 的线程里填好，拷到主线程用。
struct RcPeer::NetSample {
    bool hasRtp = false;                    // 画面这一路建起来了
    quint64 bytes = 0, packets = 0;         // 控制端：收到的；被控端：发出的
    quint64 nack = 0, pli = 0, fir = 0;     // 控制端：自己发出去的请求；被控端：收到对方的请求
    // 控制端
    double jitterMs = 0;
    quint64 late = 0;                       // 来晚了、被抖动缓冲扔掉的包
    quint64 rtxAsked = 0, rtxOk = 0;        // 要了几次重传、补回来几个
    double rtxRttMs = 0;                    // 重传一个来回平均多久
    // 被控端：对方（控制端）回报的接收情况
    bool hasRemote = false;
    double remoteLossPct = 0, remoteRttMs = 0, remoteJitterMs = 0;
    // 选中的那一对地址（GStreamer 1.26 的统计里只有选中的这一对）
    QString localType, localAddr, remoteType, remoteAddr;

    static NetSample parse(const GstStructure *stats, bool host)
    {
        NetSample out;
        const int n = stats ? gst_structure_n_fields(stats) : 0;
        for (int i = 0; i < n; ++i) {
            const GValue *v = gst_structure_get_value(stats, gst_structure_nth_field_name(stats, guint(i)));
            if (!v || !GST_VALUE_HOLDS_STRUCTURE(v)) continue;
            const GstStructure *s = gst_value_get_structure(v);
            if (gst_structure_has_name(s, host ? "outbound-rtp" : "inbound-rtp")) {
                // 重传用的是另一个 SSRC，可能也占一条：取流量大的那条
                const quint64 bytes = statU64(s, host ? "bytes-sent" : "bytes-received");
                if (out.hasRtp && bytes < out.bytes) continue;
                out.hasRtp = true;
                out.bytes = bytes;
                out.packets = statU64(s, host ? "packets-sent" : "packets-received");
                out.nack = statU64(s, "nack-count");
                out.pli = statU64(s, "pli-count");
                out.fir = statU64(s, "fir-count");
                if (!host) {
                    out.jitterMs = statDouble(s, "jitter") * 1000.0;
                    const GValue *jv = gst_structure_get_value(s, "gst-rtpjitterbuffer-stats");
                    if (jv && GST_VALUE_HOLDS_STRUCTURE(jv)) {
                        const GstStructure *jb = gst_value_get_structure(jv);
                        out.late = statU64(jb, "num-late");
                        out.rtxAsked = statU64(jb, "rtx-count");
                        out.rtxOk = statU64(jb, "rtx-success-count");
                        out.rtxRttMs = double(statU64(jb, "rtx-rtt")) / 1e6;   // 纳秒
                    }
                }
            } else if (host && gst_structure_has_name(s, "remote-inbound-rtp")) {
                out.hasRemote = true;
                out.remoteLossPct = statDouble(s, "fraction-lost") * 100.0;
                out.remoteRttMs = statDouble(s, "round-trip-time") * 1000.0;
                out.remoteJitterMs = statDouble(s, "jitter") * 1000.0;
            } else {
                const bool local = gst_structure_has_name(s, "local-candidate");
                if (!local && !gst_structure_has_name(s, "remote-candidate")) continue;
                const QString type = QString::fromUtf8(gst_structure_get_string(s, "candidate-type"));
                const QString ip = QString::fromUtf8(gst_structure_get_string(s, "address"));
                const QString addr = (ip.contains(QLatin1Char(':')) ? QStringLiteral("[%1]:%2") : QStringLiteral("%1:%2"))   // IPv6 加方括号
                                         .arg(ip).arg(statU64(s, "port"));
                if (local) { out.localType = type; out.localAddr = addr; } else { out.remoteType = type; out.remoteAddr = addr; }
            }
        }
        return out;
    }
};

// 计数器。三拨人用：GStreamer 的流线程（探针里记）、主线程（显示时记、每 5 秒读出来写日志）。
struct RcPeer::Meter {
    enum Chain { NoKeyYet, Good, Broken };   // 参考链：还没收到过关键帧 / 好的 / 断了（缺过包，要等下一个完整的关键帧）

    // ---- 控制端：流线程写，主线程读 ----
    std::atomic<quint64> framesIn{0}, keyframesOk{0}, badFrames{0}, waitFrames{0}, missingPackets{0}, decoded{0};
    std::atomic<quint64> brokenUs{0};        // 已经结束的那些「断着」的时段，加起来多久
    std::atomic<qint64> brokenSinceUs{0};    // 现在正断着：从什么时候开始的；0 = 没断
    std::atomic<qint64> waitKeySinceUs{0};   // 画面的包已经在来、但还没收到过完整的关键帧：从什么时候开始的；0 = 不在等
    // ---- 控制端：只有流线程用 ----
    bool haveSeq = false;
    quint16 lastSeq = 0;
    bool haveFrame = false;                  // 正在收一帧（见到了开头，还没见到结尾）
    quint32 frameTs = 0;
    bool frameBad = false, frameKey = false;
    Chain chain = NoKeyYet;
    // ---- 被控端：流线程写，主线程读 ----
    std::atomic<quint64> encFrames{0}, encKeyframes{0}, encBytes{0};
    std::atomic<quint32> encMaxBytes{0};     // 上次写日志之后最大的一帧
    // ---- 只有主线程用 ----
    struct Local { quint64 framesIn, keyframesOk, badFrames, waitFrames, missingPackets, decoded, brokenUs, shown,
                   encFrames, encKeyframes, encBytes, warnings; };
    quint64 shown = 0;
    qint64 lastShownMs = -1;                 // 上一帧什么时候显示的；-1 = 还没显示过
    qint64 maxGapMs = 0;                     // 上次写日志之后，两帧之间最长隔了多久
    qint64 lastLogMs = 0;
    QElapsedTimer run;
    QString lastLink;
    Local prevLocal = {};
    NetSample prevNet;

    void reset()
    {
        for (auto *c : { &framesIn, &keyframesOk, &badFrames, &waitFrames, &missingPackets, &decoded, &brokenUs,
                         &encFrames, &encKeyframes, &encBytes }) *c = 0;
        brokenSinceUs = 0;
        waitKeySinceUs = 0;
        encMaxBytes = 0;
        haveSeq = haveFrame = frameBad = frameKey = false;
        chain = NoKeyYet;
        shown = 0;
        lastShownMs = -1;
        maxGapMs = lastLogMs = 0;
        run.start();
        lastLink.clear();
        prevLocal = {};
        prevNet = NetSample();
    }

    quint64 brokenUsNow() const
    {
        const qint64 since = brokenSinceUs;
        return brokenUs + (since ? quint64(qMax<qint64>(0, g_get_monotonic_time() - since)) : 0);
    }

    /** 现在缺一个关键帧才能出（对的）画面：从什么时候开始缺的；0 = 不缺 */
    qint64 needKeySinceUs() const
    {
        const qint64 waiting = waitKeySinceUs;
        return waiting ? waiting : brokenSinceUs.load();
    }

    Local local(int warnings) const
    {
        return { framesIn, keyframesOk, badFrames, waitFrames, missingPackets, decoded, brokenUsNow(), shown,
                 encFrames, encKeyframes, encBytes, quint64(warnings) };
    }

    void noteShown()   // 主线程：一帧交给界面了
    {
        const qint64 now = run.elapsed();
        if (lastShownMs >= 0) maxGapMs = qMax(maxGapMs, now - lastShownMs);
        lastShownMs = now;
        ++shown;
    }

    // ---- 控制端：画面轨道上的每个 RTP 包（抖动缓冲之后、解包之前；到这里已经按序号排好，缺的就是真缺了）----
    void breakChain()
    {
        if (chain == Good) {
            chain = Broken;
            brokenSinceUs = g_get_monotonic_time();
        }
    }

    void finishFrame()
    {
        haveFrame = false;
        ++framesIn;
        if (frameBad) {                      // 这一帧自己就缺包
            breakChain();
            if (chain == NoKeyYet) ++waitFrames;
            else ++badFrames;
        } else if (frameKey) {               // 完整的关键帧：从这里开始又是好的
            if (chain == Broken) {
                const qint64 since = brokenSinceUs.exchange(0);
                brokenUs += quint64(qMax<qint64>(0, g_get_monotonic_time() - since));
            }
            chain = Good;
            waitKeySinceUs = 0;
            ++keyframesOk;
        } else if (chain == Broken) {        // 这一帧是完整的，但它参考的前一帧是坏的
            ++badFrames;
        } else if (chain == NoKeyYet) {
            ++waitFrames;
        }
    }

    void onRtp(quint16 seq, quint32 ts, bool marker, bool idr, bool nalStart)
    {
        bool gap = false;
        if (haveSeq) {
            const quint16 step = quint16(seq - lastSeq);
            if (step == 0 || step >= 0x8000) return;   // 重复 / 倒退：抖动缓冲之后不该有，不理
            if (step > 1) {
                gap = true;
                missingPackets += step - 1;
            }
        } else {
            waitKeySinceUs = g_get_monotonic_time();   // 第一个包：从现在起等第一个完整的关键帧
        }
        haveSeq = true;
        lastSeq = seq;

        if (haveFrame && ts != frameTs) {    // 上一帧还没见到结尾就换帧了
            if (gap) frameBad = true;        // 它的尾巴丢了
            finishFrame();
        }
        if (!haveFrame) {                    // 一帧的第一个包
            haveFrame = true;
            frameTs = ts;
            frameKey = false;
            frameBad = gap && !nalStart;     // 开头丢了
            if (gap) breakChain();           // 两帧之间缺包 = 有整帧没到。这一帧要是完整的关键帧，finishFrame 里会恢复
        } else if (gap) {
            frameBad = true;                 // 中间缺包
        }
        if (idr) frameKey = true;
        if (marker) finishFrame();
    }

    void onRtpBuffer(GstBuffer *buffer)
    {
        GstMapInfo map;
        if (!buffer || !gst_buffer_map(buffer, &map, GST_MAP_READ)) return;
        quint16 seq = 0;
        quint32 ts = 0;
        bool marker = false, idr = false, nalStart = true;
        const guint8 *payload = nullptr;
        gsize payloadSize = 0;
        if (parseRtp(map.data, map.size, &seq, &ts, &marker, &payload, &payloadSize)) {
            inspectH264(payload, payloadSize, &idr, &nalStart);
            onRtp(seq, ts, marker, idr, nalStart);
        }
        gst_buffer_unmap(buffer, &map);
    }

    static GstPadProbeReturn rtpProbe(GstPad *, GstPadProbeInfo *info, gpointer user)
    {
        auto *m = static_cast<Meter *>(user);
        if (GST_PAD_PROBE_INFO_TYPE(info) & GST_PAD_PROBE_TYPE_BUFFER_LIST) {
            GstBufferList *list = GST_PAD_PROBE_INFO_BUFFER_LIST(info);
            const guint n = list ? gst_buffer_list_length(list) : 0;
            for (guint i = 0; i < n; ++i) m->onRtpBuffer(gst_buffer_list_get(list, i));
        } else {
            m->onRtpBuffer(GST_PAD_PROBE_INFO_BUFFER(info));
        }
        return GST_PAD_PROBE_OK;
    }

    // ---- 被控端：编码器出来的每一帧 ----
    static GstPadProbeReturn encodedProbe(GstPad *, GstPadProbeInfo *info, gpointer user)
    {
        auto *m = static_cast<Meter *>(user);
        if (GstBuffer *buffer = GST_PAD_PROBE_INFO_BUFFER(info)) {
            const quint32 size = quint32(gst_buffer_get_size(buffer));
            ++m->encFrames;
            m->encBytes += size;
            if (!GST_BUFFER_FLAG_IS_SET(buffer, GST_BUFFER_FLAG_DELTA_UNIT)) ++m->encKeyframes;
            quint32 seen = m->encMaxBytes;
            while (size > seen && !m->encMaxBytes.compare_exchange_weak(seen, size)) {}
        }
        return GST_PAD_PROBE_OK;
    }
};

RcPeer::RcPeer(Role role, QObject *parent)
    : QObject(parent), m_role(role), m_meter(new Meter)
{
    m_ctx[ChInput] = { this, ChInput };
    m_ctx[ChFile] = { this, ChFile };
    m_fpsTimer.setInterval(1000);
    connect(&m_fpsTimer, &QTimer::timeout, this, [this]() { emit fpsChanged(m_frameCount.exchange(0)); });
    m_statsTimer.setInterval(5000);
    connect(&m_statsTimer, &QTimer::timeout, this, &RcPeer::requestStats);
    m_keyTimer.setInterval(300);
    connect(&m_keyTimer, &QTimer::timeout, this, &RcPeer::checkKeyframe);
}

RcPeer::~RcPeer()
{
    stop();
    delete m_meter;
}

// 编码器按「硬件优先」挨个试，第一个真能出码流的就用它。都按低延迟配：不要 B 帧、CBR。
// 关键帧平时不定时发：一个关键帧一两百 KB、是普通帧的十几倍，一口气发出去，链路慢一点尾巴就晚到，
// 定时发等于定时制造一次险情。改成「对方缺了才要」（控制端发现缺关键帧会发请求，webrtcbin 把请求转成
// force-key-unit 事件，编码器照做）；这里的间隔只是兜底（按启动时的帧率算 10 秒）。
QString RcPeer::pickEncoder(int bitrateKbps, int fps, QString *nameOut)
{
    static QString cachedName;          // 探测一次要几百毫秒，按进程缓存
    static bool probed = false;
    static QMutex mutex;                // 被控端在后台线程预热、主线程随后再取：串行化
    QMutexLocker lock(&mutex);

    const int gop = qMax(60, fps * 10);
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
    m_meter->reset();   // 这时没有流线程在跑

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
        // 运行统计：数编码器出来的帧（多少帧、几个关键帧、多大）。只看不改
        if (GstElement *enc = gst_bin_get_by_name(GST_BIN(m_pipeline), "rcenc")) {
            if (GstPad *src = gst_element_get_static_pad(enc, "src")) {
                gst_pad_add_probe(src, GST_PAD_PROBE_TYPE_BUFFER, Meter::encodedProbe, m_meter, nullptr);
                gst_object_unref(src);
            }
            // 对方要关键帧，最多半秒给一个：链路很差时请求会一个接一个，每个都给的话关键帧自己就把链路堵死了
            if (g_object_class_find_property(G_OBJECT_GET_CLASS(enc), "min-force-key-unit-interval")) {
                g_object_set(enc, "min-force-key-unit-interval", guint64(500 * GST_MSECOND), nullptr);
            }
            gst_object_unref(enc);
        }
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
        m_jitterAuto = o.jitterMs <= 0;
        m_jitterMs = m_jitterAuto ? int(JitterRelay) : qMin(o.jitterMs, 2000);
        g_object_set(m_webrtc, "bundle-policy", 3 /* max-bundle */, "latency", guint(m_jitterMs), nullptr);
        gst_bin_add(GST_BIN(m_pipeline), m_webrtc);
        gst_object_ref(m_webrtc);   // 和 Host 分支一样自己再持一个引用，stop() 里统一 unref
        RCLOG << tag() << " 启动：抖动缓冲 " << m_jitterMs << (m_jitterAuto ? "ms（自动，知道线路后再调）" : "ms（固定）") << "，STUN " << (o.stunServer.isEmpty() ? QStringLiteral("无") : o.stunServer)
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
        m_lastKeyRequestUs = 0;
        m_keyRequests = 0;
        m_fpsTimer.start();
        m_keyTimer.start();
    }

    if (gst_element_set_state(m_pipeline, GST_STATE_PLAYING) == GST_STATE_CHANGE_FAILURE) {
        stop();
        fail(QStringLiteral("pipeline_start_failed"));
        return false;
    }
    m_statsTimer.start();
    return true;
}

void RcPeer::stop()
{
    m_stopping = true;
    m_fpsTimer.stop();
    m_statsTimer.stop();
    m_keyTimer.stop();
    if (!m_pipeline) return;
    RCLOG << tag() << " 停止";
    const Totals t = totals();
    if (m_role == Viewer && t.framesIn) {
        RCLOG << tag() << " 合计：收 " << t.framesIn << " 帧，显示 " << t.framesShown << "，完整关键帧 " << t.keyframesOk
              << "，坏帧 " << t.badFrames << "，画面因缺包停了 " << QString::number(t.brokenMs / 1000.0, 'f', 1) << " 秒，缺包 " << t.missingPackets
              << "，主动要关键帧 " << m_keyRequests << " 次，抖动缓冲最后 " << m_jitterMs << "ms";
    } else if (m_role == Host && t.encFrames) {
        RCLOG << tag() << " 合计：编码 " << t.encFrames << " 帧，关键帧 " << t.encKeyframes << "，共 "
              << QString::number(t.encBytes / 1048576.0, 'f', 1) << " MB";
    }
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
    if (m_videoPad) gst_object_unref(m_videoPad);
    m_videoPad = nullptr;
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

RcPeer::Totals RcPeer::totals() const
{
    const Meter &m = *m_meter;
    Totals t;
    t.framesIn = m.framesIn;
    t.framesShown = m.shown;
    t.keyframesOk = m.keyframesOk;
    t.badFrames = m.badFrames;
    t.brokenMs = m.brokenUsNow() / 1000;
    t.missingPackets = m.missingPackets;
    t.encFrames = m.encFrames;
    t.encKeyframes = m.encKeyframes;
    t.encBytes = m.encBytes;
    return t;
}

// 每 5 秒问 webrtcbin 要一次统计。不等它（不卡界面）：结果出来后 onStatsReady 在 webrtcbin 的线程里被调。
void RcPeer::requestStats()
{
    if (!m_webrtc || m_stopping) return;
    GstPromise *promise = gst_promise_new_with_change_func(onStatsReady, this, nullptr);
    g_signal_emit_by_name(m_webrtc, "get-stats", nullptr, promise);
}

void RcPeer::onStatsReady(GstPromise *promise, void *user)
{
    auto *self = static_cast<RcPeer *>(user);
    const bool replied = !self->m_stopping && gst_promise_wait(promise) == GST_PROMISE_RESULT_REPLIED;
    const NetSample sample = replied ? NetSample::parse(gst_promise_get_reply(promise), self->m_role == Host) : NetSample();
    gst_promise_unref(promise);
    if (!replied) return;
    postToMain(self, [self, sample]() { if (!self->m_stopping) self->logStats(sample); });
}

// 一行运行统计。除了注明「累计」的，都是「上一行到这一行之间」的数。
void RcPeer::logStats(const NetSample &s)
{
    Meter &m = *m_meter;
    // 选中的线路：变了才单独写一行（带地址），统计行里只带类型
    QString link;
    if (!s.localType.isEmpty()) {
        const bool relayed = s.localType == QLatin1String("relay") || s.remoteType == QLatin1String("relay");
        const QString way = relayed ? QStringLiteral("中转") : QStringLiteral("直连");
        link = QStringLiteral("%1↔%2 %3").arg(s.localType, s.remoteType, way);
        const QString full = QStringLiteral("本机 %1 %2 ↔ 对方 %3 %4 → %5").arg(s.localType, s.localAddr, s.remoteType, s.remoteAddr, way);
        if (full != m.lastLink) {
            m.lastLink = full;
            RCLOG << tag() << " 线路（统计里选中的那一对）：" << full;
            emit linkKnown(relayed);
            if (m_role == Viewer && m_jitterAuto) {
                const bool lan = s.localType == QLatin1String("host") && s.remoteType == QLatin1String("host");
                applyJitter(relayed ? JitterRelay : lan ? JitterLan : JitterDirect,
                            relayed ? QStringLiteral("走中转") : lan ? QStringLiteral("局域网直连") : QStringLiteral("公网直连"));
            }
        }
    }
    if (!s.hasRtp) return;   // 画面这一路还没建起来：不写

    const qint64 nowMs = m.run.elapsed();
    if (nowMs - m.lastLogMs < 4000) return;   // 刚连上时为了取线路多问的那两次：不写统计行
    const double secs = qMax(0.001, (nowMs - m.lastLogMs) / 1000.0);
    m.lastLogMs = nowMs;
    const Meter::Local now = m.local(m_warnings);
    const Meter::Local &was = m.prevLocal;
    const auto kbps = [secs](quint64 bytes) { return qRound(bytes * 8 / 1000.0 / secs); };
    const auto ms = [](double v) { return QString::number(v, 'f', 1); };

    QString line = QStringLiteral("%1 统计 %2秒").arg(QString::fromUtf8(tag()), QString::number(secs, 'f', 1));
    if (m_role == Viewer) {
        qint64 gap = m.maxGapMs;
        if (m.lastShownMs >= 0) gap = qMax(gap, nowMs - m.lastShownMs);   // 到现在还没来下一帧，也算
        m.maxGapMs = 0;
        line += QStringLiteral(" | 显示 %1 帧").arg(grown(now.shown, was.shown));
        line += m.lastShownMs < 0 ? QStringLiteral("（还没有画面）") : QStringLiteral("，两帧最长隔 %1ms").arg(gap);
        line += QStringLiteral("，解码 %1，收 %2 帧").arg(grown(now.decoded, was.decoded)).arg(grown(now.framesIn, was.framesIn));
        line += QStringLiteral(" | 收 %1kbps %2 包，缺 %3（来晚被扔 %4），要重传 %5 补回 %6")
                    .arg(kbps(grown(s.bytes, m.prevNet.bytes))).arg(grown(s.packets, m.prevNet.packets))
                    .arg(grown(now.missingPackets, was.missingPackets)).arg(grown(s.late, m.prevNet.late))
                    .arg(grown(s.rtxAsked, m.prevNet.rtxAsked)).arg(grown(s.rtxOk, m.prevNet.rtxOk));
        line += QStringLiteral(" | 坏帧 %1（缺包解不对的，不显示），画面因此停了 %2ms，完整关键帧 %3")
                    .arg(grown(now.badFrames, was.badFrames)).arg(grown(now.brokenUs, was.brokenUs) / 1000)
                    .arg(grown(now.keyframesOk, was.keyframesOk));
        if (const quint64 waiting = grown(now.waitFrames, was.waitFrames)) line += QStringLiteral("，等第一个关键帧 %1 帧").arg(waiting);
        line += QStringLiteral(" | 发出 NACK %1，要关键帧 %2 | 抖动 %3ms")
                    .arg(grown(s.nack, m.prevNet.nack)).arg(grown(s.pli, m.prevNet.pli) + grown(s.fir, m.prevNet.fir)).arg(ms(s.jitterMs));
        if (s.rtxRttMs > 0) line += QStringLiteral("，重传一个来回 %1ms").arg(ms(s.rtxRttMs));
        line += QStringLiteral(" | 缓冲 %1ms | %2x%3").arg(m_jitterMs).arg(m_videoWidth).arg(m_videoHeight);
        // 还有包来晚被扔 = 缓冲不够：加大一档（只加不减，到上限为止）
        const quint64 late = grown(s.late, m.prevNet.late);
        if (m_jitterAuto && late > 0 && m_jitterMs < JitterMax) {
            applyJitter(qMin(int(JitterMax), m_jitterMs * 3 / 2), QStringLiteral("这 %1 秒有 %2 个包来晚被扔").arg(qRound(secs)).arg(late));
        }
    } else {
        const quint32 biggest = m.encMaxBytes.exchange(0);
        line += QStringLiteral(" | 编码 %1 帧 %2kbps，关键帧 %3，最大一帧 %4KB")
                    .arg(grown(now.encFrames, was.encFrames)).arg(kbps(grown(now.encBytes, was.encBytes)))
                    .arg(grown(now.encKeyframes, was.encKeyframes)).arg(qRound(biggest / 1024.0));
        line += QStringLiteral(" | 发 %1kbps %2 包").arg(kbps(grown(s.bytes, m.prevNet.bytes))).arg(grown(s.packets, m.prevNet.packets));
        // 往返时延这里经常取不到（webrtcbin 给的是 0）：取不到就不写，免得被当成「0 毫秒」。控制端那行的「重传一个来回」可以参考
        if (!s.hasRemote) {
            line += QStringLiteral(" | 对方报：（还没收到）");
        } else {
            line += QStringLiteral(" | 对方报：丢包 %1%，抖动 %2ms").arg(ms(s.remoteLossPct), ms(s.remoteJitterMs));
            if (s.remoteRttMs > 0) line += QStringLiteral("，往返 %1ms").arg(ms(s.remoteRttMs));
        }
        line += QStringLiteral(" | 收到 NACK %1，对方要关键帧 %2").arg(grown(s.nack, m.prevNet.nack)).arg(grown(s.pli, m.prevNet.pli) + grown(s.fir, m.prevNet.fir));
    }
    if (const quint64 warnings = grown(now.warnings, was.warnings)) line += QStringLiteral(" | 管线警告 %1").arg(warnings);
    if (!link.isEmpty()) line += QStringLiteral(" | ") + link;
    m.prevLocal = now;
    m.prevNet = s;
    RCLOG << line;
    emit statsLine(line);
}

// Viewer：改抖动缓冲（运行中改，webrtcbin 会传给里面的 rtpjitterbuffer）
void RcPeer::applyJitter(int ms, const QString &why)
{
    if (!m_webrtc || ms == m_jitterMs) return;
    RCLOG << tag() << " 抖动缓冲 " << m_jitterMs << "ms → " << ms << "ms（" << why << "）";
    m_jitterMs = ms;
    g_object_set(m_webrtc, "latency", guint(ms), nullptr);
}

// Viewer：每 0.3 秒看一眼——画面的包在来、但缺一个关键帧才能出对的画面（刚开始还没收到过完整的；或中途缺了包），
// 而且已经缺了 0.3 秒以上，就向对方要一个；1 秒内不重复要。解包 / 解码那两个元素自己也会要，这里是保底
// （比如第一个关键帧就没到齐、换画质后的那个关键帧丢了）。请求经 webrtcbin 变成 RTCP 的 PLI 发给被控端。
void RcPeer::checkKeyframe()
{
    if (m_stopping || !m_pipeline) return;
    const qint64 since = m_meter->needKeySinceUs();
    const qint64 now = g_get_monotonic_time();
    if (!since || now - since < 300 * 1000 || now - m_lastKeyRequestUs < 1000 * 1000) return;
    GstPad *pad = nullptr;
    {
        QMutexLocker lock(&m_frameMutex);
        if (m_videoPad) pad = GST_PAD(gst_object_ref(m_videoPad));
    }
    if (!pad) return;
    m_lastKeyRequestUs = now;
    gst_pad_send_event(pad, gst_video_event_new_upstream_force_key_unit(GST_CLOCK_TIME_NONE, TRUE, guint(++m_keyRequests)));
    gst_object_unref(pad);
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
    postToMain(self, [self, name]() {
        if (self->m_stopping) return;
        emit self->iceStateChanged(name);
        // 刚连上：过一会儿取一次统计，尽早知道走的是哪条线路（抖动缓冲按它调），不等 5 秒一次的那个
        if (name == QLatin1String("connected")) {
            QTimer::singleShot(800, self, [self]() { self->requestStats(); });
            QTimer::singleShot(2500, self, [self]() { self->requestStats(); });
        }
    });
}

// ==================== Viewer：解码 / 取帧 ====================

// 对方的画面轨道到了 → 接上 解包 / 解码 / 取帧
void RcPeer::onPadAdded(GstElement *, GstPad *pad, void *user)
{
    auto *self = static_cast<RcPeer *>(user);
    if (self->m_stopping || GST_PAD_DIRECTION(pad) != GST_PAD_SRC) return;

    // 缺了包的画面不拿出来显示（宁可停在上一帧，不要花屏 / 黑底残影），同时向对方要一个新的关键帧：
    //   解包：缺包后丢掉后面的帧，直到下一个关键帧（wait-for-keyframe，要按整帧输出才生效，所以后面限定 alignment=au），并发请求；
    //   解码：自己发现数据不对也发请求，标成坏的帧不输出。
    const QString guard = QStringLiteral(" automatic-request-sync-points=true discard-corrupted-frames=true");
    QString name, decoder;
    if (factoryExists("d3d11h264dec")) { name = QStringLiteral("d3d11h264dec"); decoder = name + guard + QStringLiteral(" ! d3d11download"); }
    else if (factoryExists("avdec_h264")) { name = QStringLiteral("avdec_h264"); decoder = name + guard; }
    else if (factoryExists("openh264dec")) { name = QStringLiteral("openh264dec"); decoder = name + guard; }
    if (decoder.isEmpty()) {
        postToMain(self, [self]() { self->fail(QStringLiteral("no_decoder")); });
        return;
    }
    RCLOG << self->tag() << " 画面轨道到了，解码器 " << name;
    const QString desc = QStringLiteral(
        "queue ! rtph264depay request-keyframe=true wait-for-keyframe=true ! "
        "video/x-h264,stream-format=byte-stream,alignment=au ! h264parse ! %1 ! videoconvert ! video/x-raw,format=NV12 ! "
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
    // 运行统计：数进来的 RTP 包（缺没缺包、关键帧到没到、参考链断没断）。只看不改
    gst_pad_add_probe(sinkPad, GstPadProbeType(GST_PAD_PROBE_TYPE_BUFFER | GST_PAD_PROBE_TYPE_BUFFER_LIST),
                      Meter::rtpProbe, self->m_meter, nullptr);
    const GstPadLinkReturn linked = gst_pad_link(pad, sinkPad);
    gst_object_unref(sinkPad);
    {   // 记下这个口：checkKeyframe 要从这里往回发「要关键帧」
        QMutexLocker lock(&self->m_frameMutex);
        if (self->m_videoPad) gst_object_unref(self->m_videoPad);
        self->m_videoPad = GST_PAD(gst_object_ref(pad));
    }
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
                ++self->m_meter->decoded;
                self->deliverFrame(frame, w, h);
            }
            gst_video_frame_unmap(&vf);
        }
        if (self->m_frameTap) self->m_frameTap(sample);   // 先显示，再给截图慢放存帧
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
    m_meter->noteShown();
    if (w != m_videoWidth || h != m_videoHeight) {
        RCLOG << tag() << " 画面尺寸 " << w << "x" << h << (m_videoWidth ? "（变了）" : "（第一帧）");
        m_videoWidth = w;
        m_videoHeight = h;
        emit videoSizeChanged(w, h);
    }
    if (m_sink) m_sink->setVideoFrame(frame);
}
