// 远程控制的本机回环自测（不是产品的一部分，不打进安装包）。
//
// 在同一个进程里起一个 Host（采集本机桌面 → 编码 → 发）和一个 Viewer（收 → 解码 → 取帧），
// 两边的 offer / answer / ICE 直接互相喂，不经过后端。跑 11 秒，验：
//   - 画面：采集、编码器选择、webrtcbin 协商、ICE（本机候选）、DTLS/SRTP、解码、取帧
//   - 键鼠通道：Viewer 发、Host 收，内容原样到；坐标换算；坏消息丢弃
//   - 画质切换：第 4 秒把被控端改成 1280×720 / 20 帧，控制端收到的画面尺寸要跟着变，连接不断
//   - 换屏幕：第 7 秒让被控端重启采集源（换到同一块屏——这台机器只有一块），之后画面要继续来
//   - 传文件：3MB 随机内容从 Viewer 发到 Host，落盘后比对 SHA-256；文件名清洗
//   - 断线重连：第 10 秒把两边的连接都拆掉重建，画面、键鼠通道要重新通；中转地址的格式 webrtcbin 要认
// 验不了的：后端信令、跨网打洞、两台真电脑、真的换到第二块屏。
// 默认**不会真的注入键鼠**（那样会动到跑测试的这台电脑）。加参数 --inject-probe 才做唯一一次真注入：
// 把鼠标「移到它现在所在的位置」，再读回来看落点对不对（鼠标最多动 1 个像素，不点击、不按键）。
// 加参数 --dump-stats 在结束前把 webrtcbin 的统计信息原文打出来（排查用）。
//
// 坏网络模式（查花屏 / 黑屏用，不跑上面那些功能检查）：
//   rc_loopback_test --impair <条件> [--tier 0|1|2|3] [--seconds N] [--jitter 毫秒]
// 两端不直接连，中间插一个本机 UDP 转发，被控端 → 控制端这个方向（画面）按 <条件> 弄坏：
//   rate=20000   限速 20000kbps，超过的排队等、不丢（像走 TCP 中转、慢链路）
//   queue=200    配合 rate：排队超过 200ms 的丢掉（不写 = 一直排）
//   police=12000 每秒超过 12000kbps 的部分直接丢（像节点对每条中转限速）
//   loss=1       随机丢 1% 的包
//   delay=20     单程固定延迟 20ms（两个方向都加）
//   none         什么都不加（对照：经过转发本身不该缺包）
// 多个条件用逗号连：--impair rate=20000,delay=20。--tier 是画质档（默认 2 高清；3 = 原画，屏幕多大发多大）；
// --jitter 是控制端的抖动缓冲毫秒数（默认 0 = 和产品一样自动按线路调；给个数就固定用它，比如 60 是 12-11 之前的老行为）。
// 和产品一样先按标准档启动、再换到要测的那一档；跑 --seconds 秒（默认 20），期间两端每 5 秒一行统计，最后打一份汇总：
// 坏帧多少、画面可能花了多久、关键帧到了几个。它是量具，不判 PASS / FAIL。
//
// 构建：ninja rc_loopback_test      运行：见 CMakeLists.txt 里这个目标旁边的说明
#include "rcfile.h"
#include "rcice.h"
#include "rcinput.h"
#include "rcpeer.h"
#include "rcscreens.h"

#include <QCryptographicHash>
#include <QDir>
#include <QElapsedTimer>
#include <QGuiApplication>
#include <QHostAddress>
#include <QJsonDocument>
#include <QMutex>
#include <QRandomGenerator>
#include <QSemaphore>
#include <QTextStream>
#include <QThread>
#include <QTimer>
#include <QUdpSocket>
#include <QVideoFrame>
#include <QVideoSink>

#include <atomic>
#include <deque>

#include <gst/gst.h>

#ifdef Q_OS_WIN
#include <windows.h>
#include <timeapi.h>
#pragma comment(lib, "winmm.lib")
#endif

static QByteArray sha256Of(const QString &path)
{
    QFile f(path);
    if (!f.open(QIODevice::ReadOnly)) return QByteArray();
    QCryptographicHash h(QCryptographicHash::Sha256);
    h.addData(&f);
    return h.result();
}

// ==================== 坏网络模式（--impair） ====================

struct ImpairSpec {
    int rateKbps = 0;     // 限速排队：不丢，排队等。0 = 不限
    int queueMs = 0;      // 配合 rateKbps：排队超过这么久的丢掉。0 = 一直排
    int policeKbps = 0;   // 每秒窗口里超量的直接丢。0 = 不限
    double lossPct = 0;   // 随机丢包（百分比）
    int delayMs = 0;      // 单程固定延迟

    static ImpairSpec parse(const QString &text, bool *ok)
    {
        ImpairSpec s;
        *ok = true;
        if (text == QLatin1String("none")) return s;
        for (const QString &part : text.split(QLatin1Char(','), Qt::SkipEmptyParts)) {
            const QString key = part.section(QLatin1Char('='), 0, 0).trimmed();
            const QString value = part.section(QLatin1Char('='), 1).trimmed();
            bool number = false;
            const double v = value.toDouble(&number);
            if (!number || v < 0) { *ok = false; continue; }
            if (key == QLatin1String("rate")) s.rateKbps = int(v);
            else if (key == QLatin1String("queue")) s.queueMs = int(v);
            else if (key == QLatin1String("police")) s.policeKbps = int(v);
            else if (key == QLatin1String("loss")) s.lossPct = v;
            else if (key == QLatin1String("delay")) s.delayMs = int(v);
            else *ok = false;
        }
        return s;
    }

    QString describe() const
    {
        QStringList parts;
        if (rateKbps) parts << QStringLiteral("rate limit %1kbps (queue, %2)").arg(rateKbps)
                                   .arg(queueMs ? QStringLiteral("drop after %1ms").arg(queueMs) : QStringLiteral("never drop"));
        if (policeKbps) parts << QStringLiteral("police %1kbps (drop the excess, 1s window)").arg(policeKbps);
        if (lossPct > 0) parts << QStringLiteral("random loss %1%").arg(lossPct);
        if (delayMs) parts << QStringLiteral("one-way delay %1ms").arg(delayMs);
        return parts.isEmpty() ? QStringLiteral("no impairment") : parts.join(QStringLiteral(" + "));
    }
};

// 两端之间的本机 UDP 转发。两个口：
//   口 A：告诉控制端「被控端在这」。控制端发到 A 的包，从口 B 转给被控端；
//   口 B：告诉被控端「控制端在这」。被控端发到 B 的包，从口 A 转给控制端。
// 这样两边看到的来源地址都和自己手里的对方候选对得上，ICE / DTLS / 画面 / 数据通道全都从这里过。
// 被控端 → 控制端（画面）按 ImpairSpec 弄坏；反方向只加同样的固定延迟。自己一个线程，不受主线程忙闲影响。
class ImpairProxy
{
public:
    struct Counters {
        quint64 packets = 0, bytes = 0, dropLoss = 0, dropPolice = 0, dropQueue = 0;
        qint64 maxWaitUs = 0;   // 一个包在限速队列里最久等了多久
    };

    ~ImpairProxy() { stop(); }

    bool start(const ImpairSpec &spec)
    {
        m_spec = spec;
#ifdef Q_OS_WIN
        timeBeginPeriod(1);   // 让下面的 1 毫秒级睡眠是真的 1 毫秒（默认是 15 毫秒一跳）
#endif
        m_thread = QThread::create([this]() { run(); });
        m_thread->start();
        m_ready.acquire();
        return m_ok;
    }

    void stop()
    {
        if (!m_thread) return;
        m_stop = true;
        m_thread->wait();
        delete m_thread;
        m_thread = nullptr;
#ifdef Q_OS_WIN
        timeEndPeriod(1);
#endif
    }

    quint16 portShownToViewer() const { return m_portA; }
    quint16 portShownToHost() const { return m_portB; }
    void setHost(const QHostAddress &addr, quint16 port) { QMutexLocker lock(&m_mutex); m_host = { addr, port }; }
    void setViewer(const QHostAddress &addr, quint16 port) { QMutexLocker lock(&m_mutex); m_viewer = { addr, port }; }
    void resetCounters() { m_reset = true; }
    /** stop() 之后再取 */
    Counters hostToViewer() const { return m_result; }

private:
    struct Endpoint {
        QHostAddress addr;
        quint16 port = 0;
        bool is(const QHostAddress &a, quint16 p) const { return port && p == port && a.isEqual(addr, QHostAddress::TolerantConversion); }
    };

    struct Direction {
        struct Packet { qint64 dueUs; QByteArray data; };
        ImpairSpec spec;
        std::deque<Packet> queue;
        Counters count;
        qint64 linkFreeUs = 0;      // 限速的那条线什么时候空出来
        qint64 windowStartUs = 0;   // 超量就丢：当前这一秒从什么时候开始、已经过了多少字节
        qint64 windowBytes = 0;

        void accept(qint64 nowUs, const QByteArray &data)
        {
            ++count.packets;
            count.bytes += quint64(data.size());
            if (spec.lossPct > 0 && QRandomGenerator::global()->bounded(100.0) < spec.lossPct) { ++count.dropLoss; return; }
            if (spec.policeKbps > 0) {
                if (nowUs - windowStartUs >= 1000000) { windowStartUs = nowUs; windowBytes = 0; }
                if ((windowBytes + data.size()) * 8 > qint64(spec.policeKbps) * 1000) { ++count.dropPolice; return; }
                windowBytes += data.size();
            }
            qint64 due = nowUs;
            if (spec.rateKbps > 0) {
                const qint64 begin = qMax(nowUs, linkFreeUs);
                if (spec.queueMs > 0 && begin - nowUs > qint64(spec.queueMs) * 1000) { ++count.dropQueue; return; }
                linkFreeUs = begin + qint64(data.size()) * 8 * 1000 / spec.rateKbps;   // 这个包发完的时刻
                due = linkFreeUs;
                count.maxWaitUs = qMax(count.maxWaitUs, due - nowUs);
            }
            queue.push_back({ due + qint64(spec.delayMs) * 1000, data });
        }
    };

    void run()
    {
        QUdpSocket a, b;
        m_ok = a.bind(QHostAddress(QHostAddress::AnyIPv4), 0) && b.bind(QHostAddress(QHostAddress::AnyIPv4), 0);
        for (QUdpSocket *s : { &a, &b }) {   // 一个关键帧一两百个包一口气到：系统默认的 64KB 收包缓冲会被冲掉
            s->setSocketOption(QAbstractSocket::ReceiveBufferSizeSocketOption, 8 * 1024 * 1024);
            s->setSocketOption(QAbstractSocket::SendBufferSizeSocketOption, 8 * 1024 * 1024);
        }
        m_portA = a.localPort();
        m_portB = b.localPort();
        m_ready.release();
        if (!m_ok) return;

        Direction toViewer, toHost;
        toViewer.spec = m_spec;
        toHost.spec.delayMs = m_spec.delayMs;
        QElapsedTimer clock;
        clock.start();
        QByteArray buffer(65536, Qt::Uninitialized);
        QHostAddress from;
        quint16 fromPort = 0;
        while (!m_stop) {
            if (m_reset.exchange(false)) toViewer.count = Counters();
            Endpoint host, viewer;
            { QMutexLocker lock(&m_mutex); host = m_host; viewer = m_viewer; }
            bool busy = false;
            while (b.hasPendingDatagrams()) {   // 被控端发来的
                const qint64 n = b.readDatagram(buffer.data(), buffer.size(), &from, &fromPort);
                busy = true;
                if (n > 0 && host.is(from, fromPort)) toViewer.accept(clock.nsecsElapsed() / 1000, QByteArray(buffer.constData(), n));
            }
            while (a.hasPendingDatagrams()) {   // 控制端发来的
                const qint64 n = a.readDatagram(buffer.data(), buffer.size(), &from, &fromPort);
                busy = true;
                if (n > 0 && viewer.is(from, fromPort)) toHost.accept(clock.nsecsElapsed() / 1000, QByteArray(buffer.constData(), n));
            }
            const qint64 nowUs = clock.nsecsElapsed() / 1000;
            while (!toViewer.queue.empty() && toViewer.queue.front().dueUs <= nowUs) {
                if (viewer.port) a.writeDatagram(toViewer.queue.front().data, viewer.addr, viewer.port);
                toViewer.queue.pop_front();
                busy = true;
            }
            while (!toHost.queue.empty() && toHost.queue.front().dueUs <= nowUs) {
                if (host.port) b.writeDatagram(toHost.queue.front().data, host.addr, host.port);
                toHost.queue.pop_front();
                busy = true;
            }
            if (!busy) QThread::usleep(300);
        }
        m_result = toViewer.count;
    }

    ImpairSpec m_spec;
    QThread *m_thread = nullptr;
    QSemaphore m_ready;
    QMutex m_mutex;
    Endpoint m_host, m_viewer;
    std::atomic<bool> m_stop{false}, m_reset{false};
    std::atomic<quint16> m_portA{0}, m_portB{0};
    bool m_ok = false;
    Counters m_result;
};

static QString argValue(const QStringList &args, const QString &name, const QString &fallback)
{
    const int i = args.indexOf(name);
    return i >= 0 && i + 1 < args.size() ? args.at(i + 1) : fallback;
}

static int runImpaired(QGuiApplication &app, QTextStream &out)
{
    const QStringList args = app.arguments();
    bool specOk = false;
    const ImpairSpec spec = ImpairSpec::parse(argValue(args, QStringLiteral("--impair"), QStringLiteral("none")), &specOk);
    if (!specOk) { out << "bad --impair value (see the comment at the top of rc_loopback_test.cpp)" << Qt::endl; return 2; }
    const int tier = qBound(0, argValue(args, QStringLiteral("--tier"), QStringLiteral("2")).toInt(), 3);
    const int seconds = qBound(5, argValue(args, QStringLiteral("--seconds"), QStringLiteral("20")).toInt(), 300);
    const int jitterMs = qBound(0, argValue(args, QStringLiteral("--jitter"), QStringLiteral("0")).toInt(), 2000);
    // 和 rcbackend.cpp 的 kTiers 保持一致
    struct Tier { int maxW, maxH, fps, kbps; };
    const Tier tiers[4] = { { 1280, 720, 20, 1500 }, { 1920, 1080, 30, 4000 }, { 2560, 1440, 60, 10000 }, { 3840, 2160, 60, 20000 } };

    const QList<RcScreen> screens = rcScreens();
    if (screens.isEmpty()) { out << "no screen" << Qt::endl; return 2; }
    const auto optionsFor = [&](int t) {
        RcPeer::Options o;
        const QSize size = rcFitSize(screens.first().rect.size(), QSize(tiers[t].maxW, tiers[t].maxH));
        o.monitorHandle = screens.first().handle;
        o.width = size.width();
        o.height = size.height();
        o.fps = tiers[t].fps;
        o.bitrateKbps = rcFitBitrate(size, tiers[t].fps, tiers[t].kbps);
        return o;
    };

    ImpairProxy proxy;
    if (!proxy.start(spec)) { out << "cannot open the proxy sockets" << Qt::endl; return 2; }

    RcPeer host(RcPeer::Host);
    RcPeer viewer(RcPeer::Viewer);
    QVideoSink sink;
    viewer.setVideoSink(&sink);
    QStringList errors;
    QString viewerState;

    // 候选只放行每端第一个「IPv4 + UDP + 本机网卡」的，并把端口换成转发的口：两端只能经转发互通
    bool hostTaken = false, viewerTaken = false;
    const auto viaProxy = [&](const QString &candidate, bool fromHost) {
        QStringList t = candidate.split(QLatin1Char(' '));
        bool &taken = fromHost ? hostTaken : viewerTaken;
        const QHostAddress ip(t.value(4));
        if (taken || t.size() < 8 || t.at(2).compare(QLatin1String("UDP"), Qt::CaseInsensitive) != 0
            || t.at(7) != QLatin1String("host") || ip.protocol() != QAbstractSocket::IPv4Protocol) return QString();
        taken = true;
        if (fromHost) proxy.setHost(ip, t.at(5).toUShort());
        else proxy.setViewer(ip, t.at(5).toUShort());
        t[5] = QString::number(fromHost ? proxy.portShownToViewer() : proxy.portShownToHost());
        return t.join(QLatin1Char(' '));
    };
    // 描述里万一带了候选，去掉（否则两端会绕过转发直连）
    const auto withoutCandidates = [](const QString &sdp) {
        QStringList kept;
        for (const QString &line : sdp.split(QLatin1Char('\n'))) if (!line.startsWith(QLatin1String("a=candidate:"))) kept << line;
        return kept.join(QLatin1Char('\n'));
    };
    QObject::connect(&host, &RcPeer::localDescription, &viewer, [&](const QString &type, const QString &sdp) {
        viewer.setRemoteDescription(type, withoutCandidates(sdp));
    });
    QObject::connect(&viewer, &RcPeer::localDescription, &host, [&](const QString &type, const QString &sdp) {
        host.setRemoteDescription(type, withoutCandidates(sdp));
    });
    QObject::connect(&host, &RcPeer::localIce, &viewer, [&](int m, const QString &c) {
        const QString rewritten = viaProxy(c, true);
        if (!rewritten.isEmpty()) viewer.addRemoteIce(m, rewritten);
    });
    QObject::connect(&viewer, &RcPeer::localIce, &host, [&](int m, const QString &c) {
        const QString rewritten = viaProxy(c, false);
        if (!rewritten.isEmpty()) host.addRemoteIce(m, rewritten);
    });
    QObject::connect(&viewer, &RcPeer::iceStateChanged, &app, [&](const QString &s) { viewerState = s; });
    QObject::connect(&host, &RcPeer::error, &app, [&](const QString &m) { errors << "host: " + m; });
    QObject::connect(&viewer, &RcPeer::error, &app, [&](const QString &m) { errors << "viewer: " + m; });
    QObject::connect(&host, &RcPeer::statsLine, &app, [&](const QString &line) { out << line << Qt::endl; });
    QObject::connect(&viewer, &RcPeer::statsLine, &app, [&](const QString &line) { out << line << Qt::endl; });

    RcPeer::Options vo;
    vo.jitterMs = jitterMs;
    const RcPeer::Options start = optionsFor(1);   // 和产品一样：先按标准档启动
    const RcPeer::Options target = optionsFor(tier);
    out << "impair run: tier " << tier << " (" << target.width << "x" << target.height << " " << target.fps << "fps " << target.bitrateKbps
        << "kbps) | host->viewer link: " << spec.describe() << " | jitter buffer "
        << (jitterMs ? QString::number(jitterMs) + QStringLiteral("ms fixed") : QStringLiteral("auto")) << " | " << seconds << "s" << Qt::endl;
    const bool viewerOk = viewer.start(vo);
    const bool hostOk = host.start(start);
    out << "start: viewer=" << viewerOk << " host=" << hostOk << " encoder=" << host.encoderName() << Qt::endl;

    const int warmupMs = 4000;   // 连上、换到要测的档，都算在这 4 秒里，不计入结果
    RcPeer::Totals v0, h0;
    QTimer::singleShot(2500, &app, [&]() {
        if (tier != 1) host.reconfigure(target.width, target.height, target.fps, target.bitrateKbps);
    });
    QTimer::singleShot(warmupMs, &app, [&]() {
        v0 = viewer.totals();
        h0 = host.totals();
        proxy.resetCounters();
        out << "---- measuring from here (ice=" << viewerState << ", frames shown so far " << v0.framesShown << ") ----" << Qt::endl;
    });
    QTimer::singleShot(warmupMs + seconds * 1000, &app, [&]() {
        const RcPeer::Totals v = viewer.totals(), h = host.totals();
        QString link;
        viewer.selectedLink(&link);
        host.stop();
        viewer.stop();
        proxy.stop();
        const ImpairProxy::Counters c = proxy.hostToViewer();
        const quint64 framesIn = v.framesIn - v0.framesIn, shown = v.framesShown - v0.framesShown, bad = v.badFrames - v0.badFrames;
        const quint64 brokenMs = v.brokenMs - v0.brokenMs, sentKeys = h.encKeyframes - h0.encKeyframes;
        const auto pct = [](quint64 part, quint64 whole) { return whole ? QString::number(100.0 * part / whole, 'f', 1) : QStringLiteral("-"); };
        out << "==== impair summary (the " << seconds << "s after warm-up) ====" << Qt::endl;
        out << "viewer's selected link: " << link << "  (proxy ports " << proxy.portShownToViewer() << " / " << proxy.portShownToHost() << ")" << Qt::endl;
        out << "proxy host->viewer: " << c.packets << " packets, " << QString::number(c.bytes / 1048576.0, 'f', 1) << " MB ("
            << qRound(c.bytes * 8 / 1000.0 / seconds) << " kbps of UDP payload) | dropped: random " << c.dropLoss << ", police " << c.dropPolice
            << ", queue " << c.dropQueue << " | longest wait in the rate-limit queue " << c.maxWaitUs / 1000 << "ms" << Qt::endl;
        out << "host: encoded " << (h.encFrames - h0.encFrames) << " frames, " << sentKeys << " keyframes, "
            << qRound((h.encBytes - h0.encBytes) * 8 / 1000.0 / seconds) << " kbps" << Qt::endl;
        out << "viewer: frames in " << framesIn << ", shown " << shown << " | complete keyframes " << (v.keyframesOk - v0.keyframesOk) << " of " << sentKeys
            << " sent | missing packets " << (v.missingPackets - v0.missingPackets) << Qt::endl;
        out << "viewer: BAD FRAMES " << bad << " (" << pct(bad, framesIn) << "% of frames in) | picture possibly broken for "
            << QString::number(brokenMs / 1000.0, 'f', 1) << "s of " << seconds << "s (" << pct(brokenMs, quint64(seconds) * 1000) << "%)" << Qt::endl;
        for (const QString &e : errors) out << "ERROR " << e << Qt::endl;
        const bool ran = hostOk && viewerOk && errors.isEmpty() && c.packets > 0 && framesIn > 0;
        out << (ran ? "IMPAIR RUN DONE" : "IMPAIR RUN DID NOT WORK (no traffic through the proxy, or an error above)") << Qt::endl;
        app.exit(ran ? 0 : 1);
    });
    return app.exec();
}

int main(int argc, char **argv)
{
    QGuiApplication app(argc, argv);
    gst_init(&argc, &argv);
    QTextStream out(stdout);
    if (app.arguments().contains(QStringLiteral("--impair"))) return runImpaired(app, out);

    // ---- 纯计算：坐标换算 / 坏消息丢弃 / 文件名清洗 / 尺寸换算（不碰系统）----
    int mathFails = 0;
    auto expect = [&](bool ok, const char *what) { if (!ok) { ++mathFails; out << "CHECK FAIL " << what << Qt::endl; } };
    const QRect one(0, 0, 1920, 1080);
    expect(RcInput::toAbsolute(0, 0, one, one) == QPoint(0, 0), "single top-left");
    expect(RcInput::toAbsolute(1, 1, one, one) == QPoint(65535, 65535), "single bottom-right");
    expect(qAbs(RcInput::toAbsolute(0.5, 0.5, one, one).x() - 32768) <= 18, "single center");
    const QRect twoDesk(-1920, 0, 3840, 1080);   // 副屏在主屏左边
    expect(qAbs(RcInput::toAbsolute(0, 0, one, twoDesk).x() - 32776) <= 1, "dual: primary left edge is mid virtual desk");
    expect(RcInput::toAbsolute(1, 1, one, twoDesk) == QPoint(65535, 65535), "dual bottom-right");
    expect(RcInput::toAbsolute(0, 0, QRect(-1920, 0, 1920, 1080), twoDesk) == QPoint(0, 0), "dual: secondary screen top-left");
    expect(RcInput::toAbsolute(-3, 9, one, one) == QPoint(0, 65535), "out of range clamps");
    RcInput injector;
    expect(!injector.inject(QStringLiteral("garbage")), "garbage rejected");
    expect(!injector.inject(QStringLiteral("{\"t\":\"m\",\"x\":1.5,\"y\":0.2}")), "out-of-range position rejected");
    expect(!injector.inject(QStringLiteral("{\"t\":\"b\",\"b\":7,\"d\":1,\"x\":0.1,\"y\":0.1}")), "bad button rejected");
    expect(!injector.inject(QStringLiteral("{\"t\":\"k\",\"sc\":0,\"vk\":0,\"d\":1}")), "empty key rejected");
    expect(!injector.inject(QStringLiteral("{\"t\":\"k\",\"sc\":999,\"vk\":0,\"d\":1}")), "bad scancode rejected");
    expect(!injector.inject(QString(300, QLatin1Char('x'))), "oversized rejected");
    expect(injector.inject(QStringLiteral("{\"t\":\"k\",\"sc\":30,\"e\":0,\"vk\":65,\"d\":0}")), "key-up without key-down is ignored, not injected");
    expect(injector.inject(QStringLiteral("{\"t\":\"b\",\"b\":0,\"d\":0,\"x\":0.5,\"y\":0.5}")), "button-up without button-down is ignored, not injected");
    expect(RcFileReceiver::safeName(QStringLiteral("..\\..\\Windows\\System32\\evil.dll")) == QLatin1String("evil.dll"), "name: path stripped");
    expect(RcFileReceiver::safeName(QStringLiteral("C:/a/b/报告 2026.xlsx")) == QStringLiteral("报告 2026.xlsx"), "name: unicode kept");
    expect(RcFileReceiver::safeName(QStringLiteral("a<b>:c|d?.txt")) == QLatin1String("abcd.txt"), "name: illegal chars removed");
    expect(RcFileReceiver::safeName(QStringLiteral("..")).isEmpty() && RcFileReceiver::safeName(QStringLiteral(" . ")).isEmpty(), "name: dots rejected");
    expect(RcFileReceiver::safeName(QStringLiteral("con.txt")) == QLatin1String("_con.txt"), "name: reserved device name");
    expect(RcFileReceiver::safeName(QStringLiteral("x. . ")) == QLatin1String("x"), "name: trailing dots/spaces");
    expect(rcFitSize(QSize(3840, 2160), QSize(1920, 1080)) == QSize(1920, 1080), "fit 4K -> 1080p");
    expect(rcFitSize(QSize(1366, 768), QSize(1920, 1080)) == QSize(1920, 1078), "fit: smaller screen is scaled up to the tier");
    expect(rcFitSize(QSize(2560, 1080), QSize(1920, 1080)) == QSize(1920, 810), "fit ultrawide keeps aspect");
    expect(rcFitSize(QSize(1080, 1920), QSize(1920, 1080)) == QSize(606, 1080), "fit portrait, even numbers");
    expect(rcFitSize(QSize(800, 600), QSize(1280, 720)) == QSize(960, 720) && rcFitSize(QSize(800, 600), QSize(1920, 1080)) == QSize(1440, 1080)
           && rcFitSize(QSize(800, 600), QSize(2560, 1440)) == QSize(1920, 1440) && rcFitSize(QSize(800, 600), QSize(3840, 2160)) == QSize(2880, 2160),
           "fit: 800x600 screen on the four tiers, aspect ratio kept");
    expect(rcFitSize(QSize(1920, 1080), QSize(3840, 2160)) == QSize(3840, 2160) && rcFitSize(QSize(1920, 1080), QSize(1280, 720)) == QSize(1280, 720),
           "fit: 1080p screen up to 4K and down to 720p");
    expect(rcFitSize(QSize(2560, 1600), QSize(2560, 1440)) == QSize(2304, 1440) && rcFitSize(QSize(2560, 1600), QSize(3840, 2160)) == QSize(3456, 2160),
           "fit: 16:10 screen");
    expect(rcFitSize(QSize(7680, 4320), QSize(3840, 2160)) == QSize(3840, 2160), "fit 8K -> top tier sends 4K");
    expect(rcFitSize(QSize(1, 1), QSize(1920, 1080)).isEmpty() && rcFitSize(QSize(800, 600), QSize()).isEmpty(), "fit: invalid input");
    // Bitrate cap follows the size actually sent; a tier at its own full size keeps its own value
    expect(rcFitBitrate(QSize(1280, 720), 20, 1500) == 1500 && rcFitBitrate(QSize(1920, 1080), 30, 4000) == 4000
           && rcFitBitrate(QSize(2560, 1440), 60, 10000) == 10000 && rcFitBitrate(QSize(3840, 2160), 60, 20000) == 20000,
           "bitrate: every tier keeps its value at its full size");
    expect(rcFitBitrate(QSize(800, 600), 60, 20000) == 2880 && rcFitBitrate(QSize(800, 600), 20, 1500) == 960,
           "bitrate: small screen gets a cap that matches its pixels");
    expect(rcFitBitrate(QSize(1920, 1080), 60, 10000) == 10000 && rcFitBitrate(QSize(1920, 1080), 60, 20000) == 12441,
           "bitrate: 1080p screen on the 2K / 4K tiers");
    expect(rcFitBitrate(QSize(320, 240), 20, 1500) == 600 && rcFitBitrate(QSize(), 30, 4000) == 4000, "bitrate: floor, and no size = tier value");
    // 后端下发的 iceServers → 打洞地址 / 中转地址（临时账号的用户名里有冒号，密码是 base64）
    const QJsonArray ice = QJsonDocument::fromJson(QByteArrayLiteral(
        "[{\"urls\":[\"stun:1.2.3.4:3478\"]},"
        "{\"urls\":[\"turn:1.2.3.4:3478?transport=udp\",\"turn:1.2.3.4:3478?transport=tcp\"],\"username\":\"1765300000:abc\",\"credential\":\"a+b/c=\"},"
        "{\"urls\":[\"stun:stun.qq.com:3478\"]}]")).array();
    expect(rcStunServers(ice) == QStringList({"1.2.3.4:3478", "stun.qq.com:3478"}), "ice: stun list");
    const QStringList turnUris = rcTurnUris(ice);
    expect(turnUris == QStringList({"turn://1765300000%3Aabc:a%2Bb%2Fc%3D@1.2.3.4:3478?transport=udp",
                                    "turn://1765300000%3Aabc:a%2Bb%2Fc%3D@1.2.3.4:3478?transport=tcp"}), "ice: turn uris percent-encoded");
    expect(rcTurnHosts(ice) == QStringList({"1.2.3.4:3478?transport=udp", "1.2.3.4:3478?transport=tcp"}), "ice: turn hosts for log carry no credentials");
    expect(rcTurnUris(QJsonDocument::fromJson("[{\"urls\":[\"turn:1.2.3.4:3478\"]}]").array()).isEmpty(), "ice: turn without credentials skipped");
    expect(rcTurnUrisPreferUdp(ice, QStringLiteral("1.2.3.4:3478")) == QStringList({turnUris.first()}), "ice: node's UDP works -> only its UDP relay address");
    expect(rcTurnUrisPreferUdp(ice, QString()) == turnUris && rcTurnUrisPreferUdp(ice, QStringLiteral("stun.qq.com:3478")) == turnUris,
           "ice: node's UDP not confirmed -> keep both UDP and TCP");
    {   // webrtcbin 认不认这种写法的中转地址
        GstElement *wb = gst_element_factory_make("webrtcbin", nullptr);
        gboolean accepted = FALSE;
        if (wb && !turnUris.isEmpty()) g_signal_emit_by_name(wb, "add-turn-server", turnUris.first().toUtf8().constData(), &accepted);
        if (wb) gst_object_unref(wb);
        expect(accepted, "ice: webrtcbin accepts the turn uri");
    }
    out << "pure checks: " << (mathFails ? "FAIL" : "ok") << Qt::endl;
    // --pure-only: stop here (no capture, no encoder), e.g. while a real session is running on this machine
    if (app.arguments().contains(QStringLiteral("--pure-only"))) return mathFails ? 1 : 0;

    const QList<RcScreen> screens = rcScreens();
    for (const RcScreen &s : screens) {
        out << "screen " << (s.primary ? "primary " : "") << s.rect.x() << "," << s.rect.y() << " " << s.rect.width() << "x" << s.rect.height() << Qt::endl;
    }
    expect(!screens.isEmpty() && screens.first().primary, "screens: primary first");

#ifdef Q_OS_WIN
    if (app.arguments().contains(QStringLiteral("--inject-probe"))) {
        POINT before = {}, after = {};
        GetCursorPos(&before);
        const int sw = GetSystemMetrics(SM_CXSCREEN), sh = GetSystemMetrics(SM_CYSCREEN);
        if (before.x < 0 || before.y < 0 || before.x >= sw || before.y >= sh) {
            out << "inject probe: skipped (cursor is not on the primary monitor)" << Qt::endl;
        } else {
            const bool sent = injector.inject(RcInput::mouseMove(double(before.x) / (sw - 1), double(before.y) / (sh - 1)));
            Sleep(60);
            GetCursorPos(&after);
            const bool landed = qAbs(after.x - before.x) <= 2 && qAbs(after.y - before.y) <= 2;
            out << "inject probe: sent=" << sent << " cursor " << before.x << "," << before.y << " -> " << after.x << "," << after.y
                << (landed ? " ok" : " MISMATCH (or the mouse was being moved)") << Qt::endl;
            if (!sent || !landed) ++mathFails;
        }
    }
#endif

    RcPeer host(RcPeer::Host);
    RcPeer viewer(RcPeer::Viewer);
    QVideoSink sink;
    viewer.setVideoSink(&sink);

    // ---- 键鼠通道：Viewer 发、Host 收 ----
    const QStringList inputSent = {
        RcInput::mouseMove(0.25, 0.75), RcInput::mouseButton(0, true, 0.25, 0.75), RcInput::mouseButton(0, false, 0.25, 0.75),
        RcInput::wheel(0, -120, 0.5, 0.5), RcInput::key(30, false, 65, true), RcInput::key(0x4B, true, 0x25, false),
    };
    QStringList inputReceived;

    // ---- 传文件：Viewer 发、Host 收 ----
    const QString srcPath = QDir::temp().filePath(QStringLiteral("rc_loop_src.bin"));
    const QString recvDir = QDir::temp().filePath(QStringLiteral("rc_loop_recv"));
    QDir(recvDir).removeRecursively();
    {
        QFile f(srcPath);
        if (!f.open(QIODevice::WriteOnly | QIODevice::Truncate)) { out << "cannot create temp file" << Qt::endl; return 2; }
        QByteArray block(3 * 1024 * 1024 + 123, '\0');   // 特意不是 16KB 的整数倍
        QRandomGenerator::global()->fillRange(reinterpret_cast<quint32 *>(block.data()), block.size() / 4);
        f.write(block);
    }
    RcFileSender sender(&viewer);
    RcFileReceiver receiver(recvDir);
    QString fileSaved, fileError = QStringLiteral("(not finished)");
    int fileMaxPercent = 0;
    QObject::connect(&viewer, &RcPeer::fileText, &sender, &RcFileSender::handleText);
    QObject::connect(&host, &RcPeer::fileText, &receiver, &RcFileReceiver::handleText);
    QObject::connect(&host, &RcPeer::fileData, &receiver, &RcFileReceiver::handleData);
    QObject::connect(&receiver, &RcFileReceiver::reply, &host, [&](const QString &json) { host.sendFileText(json); });
    QObject::connect(&sender, &RcFileSender::changed, &app, [&]() { fileMaxPercent = qMax(fileMaxPercent, sender.percent()); });
    QObject::connect(&sender, &RcFileSender::finished, &app, [&](const QString &, const QString &saved, const QString &err) {
        fileSaved = saved;
        fileError = err;
    });
    bool fileQueued = false;   // 只发一次（重连后通道会再打开一次）
    QObject::connect(&viewer, &RcPeer::fileChannelOpenChanged, &app, [&](bool open) {
        if (open && !fileQueued) { fileQueued = true; sender.enqueue({srcPath}); }
    });

    int frames = 0, framesAfterRestart = 0, framesAfterReconnect = 0, lastFps = 0, offers = 0, answers = 0, hostIce = 0, viewerIce = 0;
    bool restarted = false, reconnected = false;
    QSize frameSize, sizeBeforeSwitch, sizeAfterSwitch, sizeAfterMonitor;
    QString hostState, viewerState;
    QStringList errors;

    QObject::connect(&sink, &QVideoSink::videoFrameChanged, &app, [&](const QVideoFrame &f) {
        ++frames;
        if (reconnected) ++framesAfterReconnect;
        else if (restarted) ++framesAfterRestart;
        frameSize = f.size();
    });
    QObject::connect(&host, &RcPeer::localDescription, &viewer, [&](const QString &type, const QString &sdp) {
        ++offers;
        viewer.setRemoteDescription(type, sdp);
    });
    QObject::connect(&viewer, &RcPeer::localDescription, &host, [&](const QString &type, const QString &sdp) {
        ++answers;
        host.setRemoteDescription(type, sdp);
    });
    QObject::connect(&host, &RcPeer::localIce, &viewer, [&](int m, const QString &c) { ++hostIce; viewer.addRemoteIce(m, c); });
    QObject::connect(&viewer, &RcPeer::localIce, &host, [&](int m, const QString &c) { ++viewerIce; host.addRemoteIce(m, c); });
    QObject::connect(&host, &RcPeer::iceStateChanged, &app, [&](const QString &s) { hostState = s; });
    QObject::connect(&viewer, &RcPeer::iceStateChanged, &app, [&](const QString &s) { viewerState = s; });
    QObject::connect(&viewer, &RcPeer::fpsChanged, &app, [&](int fps) { lastFps = fps; });
    QObject::connect(&host, &RcPeer::dataMessage, &app, [&](const QString &m) { inputReceived << m; });   // 只记录，不注入
    QObject::connect(&viewer, &RcPeer::dataChannelOpenChanged, &app, [&](bool open) {
        if (open) for (const QString &e : inputSent) viewer.sendData(e);
    });
    QObject::connect(&host, &RcPeer::error, &app, [&](const QString &m) { errors << "host: " + m; });
    QObject::connect(&viewer, &RcPeer::error, &app, [&](const QString &m) { errors << "viewer: " + m; });

    RcPeer::Options vo;
    RcPeer::Options ho;
    if (!screens.isEmpty()) {
        const QSize sz = rcFitSize(screens.first().rect.size(), QSize(1920, 1080));
        ho.monitorHandle = screens.first().handle;
        ho.width = sz.width();
        ho.height = sz.height();
    }
    const QSize firstSize(ho.width, ho.height);

    const bool viewerOk = viewer.start(vo);
    const bool hostOk = host.start(ho);
    out << "start: viewer=" << viewerOk << " host=" << hostOk << " encoder=" << host.encoderName()
        << " send " << ho.width << "x" << ho.height << Qt::endl;

    bool reconfigureOk = false, switchOk = false;
    QTimer::singleShot(4000, &app, [&]() {
        sizeBeforeSwitch = frameSize;
        reconfigureOk = host.reconfigure(1280, 720, 20, 1500);
    });
    QTimer::singleShot(7000, &app, [&]() {
        sizeAfterSwitch = frameSize;
        switchOk = host.switchMonitor(screens.isEmpty() ? 0 : screens.first().handle, 1280, 720, 20);
        restarted = true;
    });

    // 第 10 秒模拟断线重连：两边的连接都拆掉重建（重新 offer / answer / 打洞），画面要重新出来
    QTimer::singleShot(10000, &app, [&]() {
        sizeAfterMonitor = frameSize;
        viewer.stop();
        host.stop();
        hostState.clear();
        viewerState.clear();
        reconnected = true;
        viewer.start(vo);
        host.start(ho);
    });

    QTimer::singleShot(14500, &app, [&]() {
        out << "offers=" << offers << " answers=" << answers << " ice(host/viewer)=" << hostIce << "/" << viewerIce << Qt::endl;
        out << "ice state: host=" << hostState << " viewer=" << viewerState << Qt::endl;
        out << "decoder=" << viewer.decoderName() << " frames=" << frames << " lastFps=" << lastFps << Qt::endl;
        const bool qualityOk = reconfigureOk && sizeBeforeSwitch == firstSize && sizeAfterSwitch == QSize(1280, 720);
        out << "quality switch: before=" << sizeBeforeSwitch.width() << "x" << sizeBeforeSwitch.height()
            << " after=" << sizeAfterSwitch.width() << "x" << sizeAfterSwitch.height() << (qualityOk ? " ok" : " FAIL") << Qt::endl;
        const bool monitorOk = switchOk && framesAfterRestart >= 30 && sizeAfterMonitor == QSize(1280, 720);
        out << "capture restart: frames after=" << framesAfterRestart << " size=" << sizeAfterMonitor.width() << "x" << sizeAfterMonitor.height()
            << (monitorOk ? " ok" : " FAIL") << Qt::endl;
        const bool reconnectOk = offers == 2 && answers == 2 && framesAfterReconnect >= 30 && frameSize == firstSize
                                 && (viewerState == QLatin1String("completed") || viewerState == QLatin1String("connected"));
        out << "reconnect: offers=" << offers << " answers=" << answers << " frames after=" << framesAfterReconnect
            << " size=" << frameSize.width() << "x" << frameSize.height() << " ice=" << viewerState << (reconnectOk ? " ok" : " FAIL") << Qt::endl;
        // 重连后键鼠通道重新打开，那 6 条事件会再发一遍：收到的应该正好是两遍
        const bool inputOk = host.dataChannelOpen() && viewer.dataChannelOpen() && inputReceived == inputSent + inputSent;
        out << "input channel: sent=" << inputSent.size() << " received=" << inputReceived.size() << (inputOk ? " ok" : " FAIL") << Qt::endl;
        const QString savedPath = QDir(recvDir).filePath(fileSaved);
        const QByteArray h1 = sha256Of(srcPath), h2 = fileSaved.isEmpty() ? QByteArray() : sha256Of(savedPath);
        const bool fileOk = fileError.isEmpty() && !h1.isEmpty() && h1 == h2 && QDir(recvDir).entryList(QDir::Files).size() == 1;
        out << "file transfer: saved=" << fileSaved << " err=" << fileError << " maxPercent=" << fileMaxPercent
            << " size=" << QFileInfo(savedPath).size() << " sha256 " << (h1 == h2 && !h1.isEmpty() ? "identical" : "DIFFERENT")
            << (fileOk ? " ok" : " FAIL") << Qt::endl;
        QString link;
        const bool relayed = viewer.selectedLink(&link);
        const bool linkOk = !relayed && link.contains(QStringLiteral("host"));   // 本机回环：两端都是本机网卡地址、不经中转
        out << "selected link: " << link << (linkOk ? " ok" : " FAIL") << Qt::endl;
        if (app.arguments().contains(QStringLiteral("--dump-stats"))) {
            out << "---- viewer stats ----" << Qt::endl << viewer.statsDump() << Qt::endl;
            out << "---- host stats ----" << Qt::endl << host.statsDump() << Qt::endl;
        }
        for (const QString &e : errors) out << "ERROR " << e << Qt::endl;
        host.stop();
        viewer.stop();
        QFile::remove(srcPath);
        QDir(recvDir).removeRecursively();
        const bool ok = hostOk && viewerOk && errors.isEmpty() && frames >= 60 && mathFails == 0
                        && qualityOk && monitorOk && inputOk && fileOk && linkOk && reconnectOk;
        out << (ok ? "RESULT PASS" : "RESULT FAIL") << Qt::endl;
        app.exit(ok ? 0 : 1);
    });
    return app.exec();
}
