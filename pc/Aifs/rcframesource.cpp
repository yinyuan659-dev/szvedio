#include "rcframesource.h"

#include "qqjtlog.h"
#include "rclog.h"

#include <QCoreApplication>
#include <QDateTime>
#include <QDir>
#include <QElapsedTimer>
#include <QFile>
#include <QMetaObject>
#include <QThread>

#include <gst/gst.h>
#include <gst/app/gstappsink.h>
#include <gst/app/gstappsrc.h>
#include <gst/video/video.h>

namespace {

// 和手机那路同样的顺序（gstplayer.cpp 的 kH264EncoderCandidates）：先硬件，最后软件兜底
const char *const kEncoders[] = { "mfh264enc", "qsvh264enc", "amfh264enc", "nvh264enc", "x264enc", "openh264enc" };
constexpr int kEncoderCount = int(sizeof(kEncoders) / sizeof(kEncoders[0]));
constexpr int kFirstSoftware = 4;

constexpr int kMaxNonKeyFrames = 30;   // 一共出过这么多个非关键帧 = 这个编码器不按「每帧关键帧」来，换下一个

// 各家编码器的属性名不全一样，没有的就跳过。值按字符串给，类型由 GStreamer 自己转
void setArg(GstElement *element, const char *name, const QString &value)
{
    if (g_object_class_find_property(G_OBJECT_GET_CLASS(element), name)) {
        gst_util_set_object_arg(G_OBJECT(element), name, value.toUtf8().constData());
    }
}

int storeFps(int width, int height, bool software)
{
    const qint64 pixels = qint64(width) * height;
    if (software) return pixels > 1920 * 1200 ? 10 : 20;
    if (pixels > 2560 * 1600) return 30;
    return QThread::idealThreadCount() < 8 ? 30 : 60;
}

// 每帧都是关键帧，按每像素约 0.3 bit 给（桌面上字多，太低了字边会糊）
int storeKbps(int width, int height, int fps)
{
    return int(qBound(qint64(20000), qint64(width) * height * fps * 3 / 10000, qint64(90000)));
}

// 一帧里有没有 IDR（NAL 类型 5）
bool hasIdr(const QByteArray &data)
{
    const char *p = data.constData();
    const int size = int(data.size());
    for (int i = 0; i + 3 < size; ++i) {
        if (p[i] == 0 && p[i + 1] == 0 && p[i + 2] == 1) {
            if ((p[i + 3] & 0x1F) == 5) return true;
            i += 3;
        }
    }
    return false;
}

QString newPrefix(int generation)
{
    return QStringLiteral("rc_%1_%2").arg(QDateTime::currentMSecsSinceEpoch()).arg(generation);
}

} // namespace

struct RcFrameSource::Encoder {
    RcFrameSource *owner = nullptr;
    int id = 0;
    int width = 0;
    int height = 0;
    int fps = 30;
    QString name;
    GstElement *pipeline = nullptr;
    GstElement *src = nullptr;
    bool bgrx = false;
    int epoch = 0;
    qint64 startUs = 0;
    guint64 lastPts = 0;
    int nonKeyFrames = 0;            // 只有取样线程用
    std::atomic<bool> failed{false};

    static GstBusSyncReply onBus(GstBus *, GstMessage *msg, gpointer user)
    {
        auto *self = static_cast<Encoder *>(user);
        if (GST_MESSAGE_TYPE(msg) == GST_MESSAGE_ERROR && !self->failed.exchange(true)) {
            GError *err = nullptr;
            gst_message_parse_error(msg, &err, nullptr);
            const QString why = QString::fromUtf8(err ? err->message : "?");
            if (err) g_error_free(err);
            self->owner->encoderFailed(self->id, why);
        }
        gst_message_unref(msg);
        return GST_BUS_DROP;
    }

    static GstFlowReturn onSample(GstAppSink *sink, gpointer user)
    {
        auto *self = static_cast<Encoder *>(user);
        GstSample *sample = gst_app_sink_pull_sample(sink);
        if (!sample) return GST_FLOW_OK;
        QByteArray data;
        GstMapInfo map;
        GstBuffer *buffer = gst_sample_get_buffer(sample);
        if (buffer && gst_buffer_map(buffer, &map, GST_MAP_READ)) {
            data = QByteArray(reinterpret_cast<const char *>(map.data), qsizetype(map.size));
            gst_buffer_unmap(buffer, &map);
        }
        gst_sample_unref(sample);
        if (data.isEmpty() || self->failed) return GST_FLOW_OK;
        if (!hasIdr(data)) {   // 不是独立的一帧，存了也解不出来
            if (++self->nonKeyFrames >= kMaxNonKeyFrames && !self->failed.exchange(true)) {
                self->owner->encoderFailed(self->id, QStringLiteral("不是每帧都出关键帧"));
            }
            return GST_FLOW_OK;
        }
        self->owner->storeFrame(data, self->epoch);
        return GST_FLOW_OK;
    }
};

RcFrameSource *RcFrameSource::instance()
{
    static RcFrameSource *inst = new RcFrameSource(QStringLiteral("rcframes"), QStringLiteral("截图慢放存帧："), true);
    return inst;
}

RcFrameSource *RcFrameSource::screenInstance()
{
    static RcFrameSource *inst = new RcFrameSource(QStringLiteral("screenframes"), QStringLiteral("鼠标抓拍存帧："), false);
    return inst;
}

RcFrameSource::RcFrameSource(const QString &dirName, const QString &logName, bool followsView)
    : m_logName(logName)
    , m_followsView(followsView)
{
    m_dir = QCoreApplication::applicationDirPath() + QStringLiteral("/captures/") + dirName;
    m_prefix = newPrefix(0);
    m_ctlPool.setMaxThreadCount(1);
    m_ioPool.setMaxThreadCount(1);

    // 上次运行留下的帧文件（崩溃 / 强制结束时没来得及删）
    m_ioPool.start([dir = m_dir, keep = m_prefix]() {
        QDir frames(dir);
        const QStringList files = frames.entryList(QStringList() << QStringLiteral("rc_*"), QDir::Files);
        for (const QString &file : files) {
            if (!file.startsWith(keep)) frames.remove(file);
        }
    });
}

void RcFrameSource::trace(const QString &text) const
{
    if (!m_followsView) qqjtLog(QStringLiteral("[存帧] ") + text);
}

void RcFrameSource::shutdown()
{
    {
        QMutexLocker lock(&m_encMutex);
        if (m_closed) return;
        m_closed = true;
    }
    endSession();
    m_ctlPool.waitForDone(5000);
    m_ioPool.waitForDone(3000);
}

// ==================== 收帧、编码 ====================

void RcFrameSource::pushSample(GstSample *sample)
{
    GstCaps *caps = sample ? gst_sample_get_caps(sample) : nullptr;
    GstBuffer *buffer = sample ? gst_sample_get_buffer(sample) : nullptr;
    GstVideoInfo info;
    if (!caps || !buffer || !gst_video_info_from_caps(&info, caps)) return;
    const bool bgrx = GST_VIDEO_INFO_FORMAT(&info) == GST_VIDEO_FORMAT_BGRx;
    if (!bgrx && GST_VIDEO_INFO_FORMAT(&info) != GST_VIDEO_FORMAT_NV12) return;
    const int width = GST_VIDEO_INFO_WIDTH(&info);
    const int height = GST_VIDEO_INFO_HEIGHT(&info);
    const qint64 now = g_get_monotonic_time();

    QMutexLocker lock(&m_encMutex);
    if (m_closed || m_noEncoder || m_building) return;
    // 第一帧，或者换了画质 / 屏幕、尺寸变了：（重）建编码管线，建好之前的帧不存
    if (!m_encoder || m_encoder->width != width || m_encoder->height != height || m_encoder->bgrx != bgrx) {
        if (!m_followsView) {
            if (m_settleWidth != width || m_settleHeight != height) {
                m_settleWidth = width;
                m_settleHeight = height;
                m_settleSinceUs = now;
            }
            if (now - m_settleSinceUs < kSettleUs) return;
        }
        requestBuildLocked(width, height, bgrx);
        return;
    }
    if (m_encoder->failed) return;   // 正在换下一个编码器

    const qint64 interval = 1000000 / m_encoder->fps;
    if (now + interval / 4 < m_nextDueUs) return;                  // 来得比要存的密：跳过
    m_nextDueUs = qMax(m_nextDueUs + interval, now - interval);

    GstBuffer *copy = gst_buffer_copy(buffer);                      // 只复制信息，画面数据是共用的
    guint64 pts = guint64(now - m_encoder->startUs) * GST_USECOND;
    if (pts <= m_encoder->lastPts) pts = m_encoder->lastPts + GST_USECOND;
    m_encoder->lastPts = pts;
    GST_BUFFER_PTS(copy) = pts;
    GST_BUFFER_DTS(copy) = GST_CLOCK_TIME_NONE;
    GST_BUFFER_DURATION(copy) = GST_CLOCK_TIME_NONE;
    gst_app_src_push_buffer(GST_APP_SRC(m_encoder->src), copy);     // 不阻塞：后面是会丢旧帧的队列
}

void RcFrameSource::requestBuildLocked(int width, int height, bool bgrx)
{
    m_building = true;
    Encoder *old = m_encoder;
    m_encoder = nullptr;
    trace(QStringLiteral("第 %1 轮 %2x%3：排队建编码器").arg(m_epoch).arg(width).arg(height));
    m_ctlPool.start([this, old, width, height, bgrx, epoch = m_epoch, first = m_candidate]() {
        destroyEncoder(old);
        Encoder *made = nullptr;
        int candidate = first;
        for (; candidate < kEncoderCount && !made; ++candidate) {
            if (staleBuild(epoch)) {                // 排队 / 试上一个的时候选区又换了：别建了，建好也是马上拆
                trace(QStringLiteral("第 %1 轮：选区又换了，不建了").arg(epoch));
                return;
            }
            made = createEncoder(candidate, width, height, bgrx);
        }
        if (made) --candidate;

        bool stale = false;
        {
            QMutexLocker lock(&m_encMutex);
            stale = m_closed || epoch != m_epoch;   // 等的时候会话已经结束
            if (!stale) {
                m_building = false;
                m_candidate = qMin(candidate, kEncoderCount);
                m_nextDueUs = 0;
                if (made) {
                    made->epoch = epoch;
                    made->startUs = g_get_monotonic_time();
                    m_encoder = made;
                } else {
                    m_noEncoder = true;
                }
            }
        }
        trace(QStringLiteral("第 %1 轮：%2").arg(epoch).arg(stale ? QStringLiteral("建好时选区又换了，拆掉")
                                                          : made ? QStringLiteral("编码器 #%1 装上").arg(made->id) : QStringLiteral("没有能用的编码器")));
        if (stale) {
            destroyEncoder(made);
        } else if (made) {
            RCLOG << m_logName << "编码器 " << made->name << "，" << width << "x" << height << "，最多 " << made->fps << " 帧/秒";
        } else {
            RCLOG << m_logName << "没有能用的编码器，画面不受影响，但截不了图";
        }
    });
}

bool RcFrameSource::staleBuild(int epoch)
{
    QMutexLocker lock(&m_encMutex);
    return m_closed || epoch != m_epoch;
}

RcFrameSource::Encoder *RcFrameSource::createEncoder(int candidate, int width, int height, bool bgrx)
{
    const char *name = kEncoders[candidate];
    GstElementFactory *factory = gst_element_factory_find(name);
    if (!factory) return nullptr;
    gst_object_unref(factory);

    const int fps = storeFps(width, height, candidate >= kFirstSoftware);
    const int kbps = storeKbps(width, height, fps);
    // 队列满了丢最旧的帧：编码或磁盘跟不上时截图慢放缺几帧，不往回堵
    const QString desc = QStringLiteral(
        "appsrc name=src is-live=true format=time ! "
        "queue leaky=downstream max-size-buffers=6 max-size-bytes=0 max-size-time=0 ! %2 ! "
        "%1 name=enc ! h264parse config-interval=-1 ! "
        "video/x-h264,stream-format=byte-stream,alignment=au ! "
        "appsink name=sink sync=false async=false emit-signals=true max-buffers=6 drop=false")
        .arg(QLatin1String(name),
             // 屏幕抠出来是 BGRx：转成 4:2:0 再编。不写死的话有的编码器会选 4:4:4，体积大、解得慢
             bgrx ? QStringLiteral("videoconvert n-threads=2 ! video/x-raw,format=(string){NV12,I420}")
                  : QStringLiteral("videoconvert"));
    trace(QStringLiteral("建 %1 %2x%3 %4 帧/秒 %5 kbps：开始").arg(QLatin1String(name)).arg(width).arg(height).arg(fps).arg(kbps));
    QElapsedTimer timer;
    timer.start();
    GError *err = nullptr;
    GstElement *pipeline = gst_parse_launch(desc.toUtf8().constData(), &err);
    if (err || !pipeline) {
        RCLOG << m_logName << name << " 建不起来 " << QString::fromUtf8(err ? err->message : "?");
        if (err) g_error_free(err);
        if (pipeline) gst_object_unref(pipeline);
        return nullptr;
    }

    if (GstElement *enc = gst_bin_get_by_name(GST_BIN(pipeline), "enc")) {
        const QLatin1String encName(name);
        if (encName == QLatin1String("x264enc")) {
            setArg(enc, "key-int-max", QStringLiteral("1"));
            setArg(enc, "pass", QStringLiteral("quant"));
            setArg(enc, "quantizer", QStringLiteral("20"));
            setArg(enc, "tune", QStringLiteral("zerolatency"));
            setArg(enc, "speed-preset", QStringLiteral("ultrafast"));
        } else {
            const bool bps = encName == QLatin1String("openh264enc");   // 它的码率单位是 bit/s，别家是 kbit/s
            setArg(enc, "gop-size", QStringLiteral("1"));
            setArg(enc, "bitrate", QString::number(bps ? kbps * 1000 : kbps));
            setArg(enc, "max-bitrate", QString::number(bps ? kbps * 2000 : kbps * 2));
            setArg(enc, "qp-i", QStringLiteral("18"));
            setArg(enc, "low-latency", QStringLiteral("true"));
            setArg(enc, "zerolatency", QStringLiteral("true"));
            setArg(enc, "quality-vs-speed", QStringLiteral("0"));
            setArg(enc, "complexity", QStringLiteral("low"));
        }
        gst_object_unref(enc);
    }

    auto *e = new Encoder;
    e->owner = this;
    e->id = m_nextEncoderId++;
    e->width = width;
    e->height = height;
    e->fps = fps;
    e->bgrx = bgrx;
    e->name = QString::fromLatin1(name);
    e->pipeline = pipeline;
    e->src = gst_bin_get_by_name(GST_BIN(pipeline), "src");

    GstCaps *caps = gst_caps_new_simple("video/x-raw", "format", G_TYPE_STRING, bgrx ? "BGRx" : "NV12",
                                        "width", G_TYPE_INT, width, "height", G_TYPE_INT, height,
                                        "framerate", GST_TYPE_FRACTION, fps, 1, nullptr);
    gst_app_src_set_caps(GST_APP_SRC(e->src), caps);
    gst_caps_unref(caps);

    GstElement *sink = gst_bin_get_by_name(GST_BIN(pipeline), "sink");
    g_signal_connect(sink, "new-sample", G_CALLBACK(Encoder::onSample), e);
    gst_object_unref(sink);
    // 启动那一刻报的错也要接住（有的编码器第一帧到了才真正打开）：encoderFailed 在同一个单线程池里排队，
    // 轮到它时这条管线已经装上了，按编号认得出来
    GstBus *bus = gst_element_get_bus(pipeline);
    gst_bus_set_sync_handler(bus, Encoder::onBus, e, nullptr);
    gst_object_unref(bus);
    trace(QStringLiteral("#%1 %2：启动").arg(e->id).arg(e->name));
    const GstStateChangeReturn started = gst_element_set_state(pipeline, GST_STATE_PLAYING);
    trace(QStringLiteral("#%1 启动返回 %2，共 %3 毫秒").arg(e->id).arg(int(started)).arg(timer.elapsed()));
    if (started == GST_STATE_CHANGE_FAILURE) {
        RCLOG << m_logName << name << " 启动失败，换下一个";
        destroyEncoder(e);
        return nullptr;
    }
    return e;
}

void RcFrameSource::destroyEncoder(Encoder *e)
{
    if (!e) return;
    const RcFrameSource *const owner = e->owner;
    const int id = e->id;
    QElapsedTimer timer;
    timer.start();
    owner->trace(QStringLiteral("#%1 %2 拆：停").arg(id).arg(e->name));
    e->failed = true;                                       // 收尾时的报错和迟到的帧都不理
    GstBus *bus = gst_element_get_bus(e->pipeline);
    gst_bus_set_sync_handler(bus, nullptr, nullptr, nullptr);
    gst_object_unref(bus);
    gst_element_set_state(e->pipeline, GST_STATE_NULL);     // 返回时编码 / 取样线程都已退出
    owner->trace(QStringLiteral("#%1 拆：停好了，释放").arg(id));
    if (e->src) gst_object_unref(e->src);
    gst_object_unref(e->pipeline);
    delete e;
    owner->trace(QStringLiteral("#%1 拆：完成，%2 毫秒").arg(id).arg(timer.elapsed()));
}

// 编码器自己的线程里调：不能在这里拆它的管线，交给 m_ctlPool
void RcFrameSource::encoderFailed(int encoderId, const QString &why)
{
    m_ctlPool.start([this, encoderId, why]() {
        Encoder *bad = nullptr;
        {
            QMutexLocker lock(&m_encMutex);
            if (!m_encoder || m_encoder->id != encoderId) return;   // 已经换掉了
            bad = m_encoder;
            m_encoder = nullptr;                    // 下一帧来时从下一个编码器开始重建
            if (++m_candidate >= kEncoderCount) m_noEncoder = true;
        }
        trace(QStringLiteral("#%1 出错：%2").arg(encoderId).arg(why));
        RCLOG << m_logName << bad->name << " 出错（" << why << "），换下一个编码器";
        destroyEncoder(bad);
    });
}

// 摘下现在的编码器（调用方负责拆），作废正在建的
RcFrameSource::Encoder *RcFrameSource::takeEncoder(int *epoch)
{
    QMutexLocker lock(&m_encMutex);
    *epoch = ++m_epoch;
    Encoder *old = m_encoder;
    m_encoder = nullptr;
    m_building = false;
    m_noEncoder = false;                            // 下次再给一次机会
    if (m_candidate >= kEncoderCount) m_candidate = 0;
    m_nextDueUs = 0;
    m_settleWidth = m_settleHeight = 0;
    return old;
}

void RcFrameSource::cut(bool sessionOver)
{
    int epoch = 0;
    Encoder *old = takeEncoder(&epoch);
    trace(QStringLiteral("第 %1 轮开始（%2），上一个编码器 %3").arg(epoch).arg(sessionOver ? QStringLiteral("退出抓拍") : QStringLiteral("换选区"))
              .arg(old ? QStringLiteral("#%1").arg(old->id) : QStringLiteral("没有 / 还没建好")));
    int generation = 0;
    QStringList doomed;
    {
        QMutexLocker lock(&m_mutex);
        m_storeEpoch = epoch;
        generation = m_generation;
        if (sessionOver) {
            doomed = dropFramesLocked(m_nextIndex);  // 没被截图 / 慢放占着的都不要了
            m_nextIndex += kSessionGap;
        }
        m_cutIndex = m_nextIndex;
        m_oldest = -1;
        m_newest = -1;
    }
    setReady(false, generation);
    removeFilesAsync(doomed);
    if (old) m_ctlPool.start([old]() { destroyEncoder(old); });
}

void RcFrameSource::endSession()
{
    int epoch = 0;
    Encoder *old = takeEncoder(&epoch);
    QString oldPrefix;
    int generation = 0;
    {
        QMutexLocker lock(&m_mutex);
        oldPrefix = m_prefix;
        generation = ++m_generation;
        m_prefix = newPrefix(generation);
        m_storeEpoch = epoch;
        m_available.clear();
        m_ranges.clear();
        m_oldest = -1;
        m_newest = -1;
    }
    setReady(false, generation);
    // 先等编码线程全停（不会再写），再删这次会话的文件
    m_ctlPool.start([this, old, oldPrefix, dir = m_dir]() {
        destroyEncoder(old);
        m_ioPool.start([oldPrefix, dir]() {
            QDir frames(dir);
            const QStringList files = frames.entryList(QStringList() << oldPrefix + QStringLiteral("_*"), QDir::Files);
            for (const QString &file : files) frames.remove(file);
        });
    });
}

// ==================== 帧库 ====================

QString RcFrameSource::framePathLocked(qint64 frameIndex) const
{
    return m_dir + QStringLiteral("/%1_%2.h264").arg(m_prefix).arg(frameIndex, 9, 10, QLatin1Char('0'));
}

// 编码线程里调（同一时刻只有一个编码管线，所以只有一个写的人）。存成功了才占一个帧号，帧号中间没有洞
bool RcFrameSource::storeFrame(const QByteArray &data, int epoch)
{
    QString path;
    qint64 index = -1;
    int generation = 0;
    {
        QMutexLocker lock(&m_mutex);
        if (epoch != m_storeEpoch) return false;   // 上一轮的编码器迟到的帧
        index = m_nextIndex;
        generation = m_generation;
        path = framePathLocked(index);
    }

    const QString tmp = path + QStringLiteral(".tmp");
    QFile file(tmp);
    if (!file.open(QIODevice::WriteOnly)) {
        QDir().mkpath(m_dir);
        if (!file.open(QIODevice::WriteOnly)) return false;
    }
    const bool written = file.write(data) == data.size();
    file.close();
    if (!written || !QFile::rename(tmp, path)) {   // 磁盘满等
        QFile::remove(tmp);
        return false;
    }

    QStringList doomed;
    bool first = false;
    {
        QMutexLocker lock(&m_mutex);
        if (generation != m_generation || epoch != m_storeEpoch) {   // 写的时候会话已经结束 / 画面已经断开
            lock.unlock();
            QFile::remove(path);
            return false;
        }
        ++m_nextIndex;
        m_available.insert(index);
        first = m_newest < 0;
        if (m_oldest < 0) m_oldest = index;
        m_newest = index;
        if (index % kCleanupEvery == 0) doomed = cleanupLocked();
    }
    removeFilesAsync(doomed);
    if (first) {
        trace(QStringLiteral("第 %1 轮：第一帧存好了，帧号 %2，%3 字节").arg(epoch).arg(index).arg(data.size()));
        QMetaObject::invokeMethod(this, [this, generation]() { setReady(true, generation); }, Qt::QueuedConnection);
    }
    emit h264FrameStored(index);                   // 接收方都是排队连接，跨线程没问题
    return true;
}

void RcFrameSource::setReady(bool ready, int generation)
{
    {
        QMutexLocker lock(&m_mutex);
        if (generation != m_generation) return;    // 上一次会话迟到的通知
    }
    if (m_ready == ready) return;
    m_ready = ready;
    emit readyChanged();
}

QByteArray RcFrameSource::readH264Frame(qint64 frameIndex) const
{
    QString path;
    {
        QMutexLocker lock(&m_mutex);
        if (!m_available.contains(frameIndex)) return QByteArray();
        path = framePathLocked(frameIndex);
    }
    QFile file(path);
    if (!file.open(QIODevice::ReadOnly)) return QByteArray();
    return file.readAll();
}

int RcFrameSource::registerH264ValidRange(qint64 start, qint64 end)
{
    QMutexLocker lock(&m_mutex);
    const int id = m_nextRangeId++;
    m_ranges.insert(id, qMakePair(start, end));
    return id;
}

void RcFrameSource::updateH264ValidRange(int id, qint64 start, qint64 end)
{
    QStringList doomed;
    {
        QMutexLocker lock(&m_mutex);
        if (!m_ranges.contains(id)) return;
        m_ranges[id] = qMakePair(start, end);
        doomed = cleanupLocked();
    }
    removeFilesAsync(doomed);
}

void RcFrameSource::unregisterH264ValidRange(int id)
{
    QStringList doomed;
    {
        QMutexLocker lock(&m_mutex);
        if (!m_ranges.remove(id)) return;
        doomed = cleanupLocked();
    }
    removeFilesAsync(doomed);
}

// 锁里只摘帧号，返回要删的文件，删除交给后台
QStringList RcFrameSource::cleanupLocked()
{
    const qint64 cutoff = m_newest - kKeepFrames;
    if (m_newest < 0 || cutoff < 0) return QStringList();
    return dropFramesLocked(cutoff);
}

// 扔掉 cutoff（含）以前、没被截图 / 慢放占着的帧
QStringList RcFrameSource::dropFramesLocked(qint64 cutoff)
{
    QStringList doomed;
    qint64 oldest = m_newest;
    for (auto it = m_available.begin(); it != m_available.end();) {
        const qint64 index = *it;
        bool keep = index > cutoff;
        for (auto range = m_ranges.constBegin(); !keep && range != m_ranges.constEnd(); ++range) {
            keep = index >= range.value().first && index <= range.value().second;
        }
        if (keep) {
            oldest = qMin(oldest, index);
            ++it;
        } else {
            doomed << framePathLocked(index);
            it = m_available.erase(it);
        }
    }
    m_oldest = qMax(oldest, m_cutIndex);           // 画面断开之前的帧不能算进新截图里
    return doomed;
}

void RcFrameSource::removeFilesAsync(const QStringList &paths)
{
    if (paths.isEmpty()) return;
    m_ioPool.start([paths]() {
        for (const QString &path : paths) QFile::remove(path);
    });
}
