// 远程控制媒体链路的本机回环自测（不是产品的一部分，不打进安装包）。
//
// 在同一个进程里起一个 Host（采集本机桌面 → 编码 → 发）和一个 Viewer（收 → 解码 → 取帧），
// 两边的 offer / answer / ICE 直接互相喂，不经过后端。跑 10 秒，看 Viewer 收到多少帧。
// 验的是 RcPeer 自己：采集、编码器选择、webrtcbin 协商、ICE（本机候选）、DTLS/SRTP、解码、取帧，
// 以及 P3 的键鼠通道（Viewer 发、Host 收，内容原样到）和坐标换算。
// 验不了的：后端信令、跨网打洞、两台真电脑。默认**不会真的注入键鼠**（那样会动到跑测试的这台电脑）。
// 加参数 --inject-probe 才做唯一一次真注入：把鼠标「移到它现在所在的位置」，再读回来看落点对不对
// （验 SendInput 这条路和坐标换算；鼠标最多动 1 个像素，不点击、不按键）。
//
// 构建：ninja rc_loopback_test      运行：见 CMakeLists.txt 里这个目标旁边的说明
#include "rcinput.h"
#include "rcpeer.h"

#include <QGuiApplication>
#include <QScreen>
#include <QTextStream>
#include <QTimer>
#include <QVideoFrame>
#include <QVideoSink>

#include <gst/gst.h>

#ifdef Q_OS_WIN
#include <windows.h>
#endif

int main(int argc, char **argv)
{
    QGuiApplication app(argc, argv);
    gst_init(&argc, &argv);
    QTextStream out(stdout);

    const QString stun = argc > 1 ? QString::fromLocal8Bit(argv[1]) : QString();

    RcPeer host(RcPeer::Host);
    RcPeer viewer(RcPeer::Viewer);
    QVideoSink sink;
    viewer.setVideoSink(&sink);

    // ---- 键鼠：坐标换算 + 坏消息丢弃（纯计算，不碰系统）----
    int mathFails = 0;
    auto expect = [&](bool ok, const char *what) { if (!ok) { ++mathFails; out << "MATH FAIL " << what << Qt::endl; } };
    const QRect one(0, 0, 1920, 1080);
    expect(RcInput::toAbsolute(0, 0, one, one) == QPoint(0, 0), "single top-left");
    expect(RcInput::toAbsolute(1, 1, one, one) == QPoint(65535, 65535), "single bottom-right");
    expect(qAbs(RcInput::toAbsolute(0.5, 0.5, one, one).x() - 32768) <= 18, "single center");
    const QRect twoDesk(-1920, 0, 3840, 1080);   // 副屏在主屏左边
    expect(qAbs(RcInput::toAbsolute(0, 0, one, twoDesk).x() - 32776) <= 1, "dual: primary left edge is mid virtual desk");
    expect(RcInput::toAbsolute(1, 1, one, twoDesk) == QPoint(65535, 65535), "dual bottom-right");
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
    out << "input math/validation: " << (mathFails ? "FAIL" : "ok") << Qt::endl;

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

    // ---- 键鼠通道：Viewer 发、Host 收 ----
    const QStringList inputSent = {
        RcInput::mouseMove(0.25, 0.75), RcInput::mouseButton(0, true, 0.25, 0.75), RcInput::mouseButton(0, false, 0.25, 0.75),
        RcInput::wheel(0, -120, 0.5, 0.5), RcInput::key(30, false, 65, true), RcInput::key(0x4B, true, 0x25, false),
    };
    QStringList inputReceived;
    bool hostChannelOpen = false, viewerChannelOpen = false;

    int frames = 0, lastFps = 0, offers = 0, answers = 0, hostIce = 0, viewerIce = 0;
    QSize frameSize;
    QString hostState, viewerState;
    QStringList errors;

    QObject::connect(&sink, &QVideoSink::videoFrameChanged, &app, [&](const QVideoFrame &f) {
        ++frames;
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
    QObject::connect(&host, &RcPeer::dataChannelOpenChanged, &app, [&](bool open) { hostChannelOpen = open; });
    QObject::connect(&host, &RcPeer::dataMessage, &app, [&](const QString &m) { inputReceived << m; });   // 只记录，不注入
    QObject::connect(&viewer, &RcPeer::dataChannelOpenChanged, &app, [&](bool open) {
        viewerChannelOpen = open;
        if (open) for (const QString &e : inputSent) viewer.sendData(e);
    });
    QObject::connect(&host, &RcPeer::error, &app, [&](const QString &m) { errors << "host: " + m; });
    QObject::connect(&viewer, &RcPeer::error, &app, [&](const QString &m) { errors << "viewer: " + m; });

    RcPeer::Options vo;
    vo.stunServer = stun;
    RcPeer::Options ho;
    ho.stunServer = stun;
    if (const QScreen *s = QGuiApplication::primaryScreen()) {
        const QSize native = s->size() * s->devicePixelRatio();
        const double k = qMin(1.0, qMin(1920.0 / native.width(), 1080.0 / native.height()));
        ho.width = int(native.width() * k) / 2 * 2;
        ho.height = int(native.height() * k) / 2 * 2;
        out << "screen " << native.width() << "x" << native.height() << " -> send " << ho.width << "x" << ho.height << Qt::endl;
    }

    const bool viewerOk = viewer.start(vo);
    const bool hostOk = host.start(ho);
    out << "start: viewer=" << viewerOk << " host=" << hostOk << " encoder=" << host.encoderName() << Qt::endl;

    QTimer::singleShot(10000, &app, [&]() {
        out << "offers=" << offers << " answers=" << answers << " ice(host/viewer)=" << hostIce << "/" << viewerIce << Qt::endl;
        out << "ice state: host=" << hostState << " viewer=" << viewerState << Qt::endl;
        out << "decoder=" << viewer.decoderName() << " frames=" << frames << " lastFps=" << lastFps
            << " size=" << frameSize.width() << "x" << frameSize.height() << Qt::endl;
        out << "input channel: host open=" << hostChannelOpen << " viewer open=" << viewerChannelOpen
            << " sent=" << inputSent.size() << " received=" << inputReceived.size()
            << " identical=" << (inputReceived == inputSent) << Qt::endl;
        if (!inputReceived.isEmpty()) out << "  first: " << inputReceived.first() << "  last: " << inputReceived.last() << Qt::endl;
        for (const QString &e : errors) out << "ERROR " << e << Qt::endl;
        host.stop();
        viewer.stop();
        const bool ok = hostOk && viewerOk && errors.isEmpty() && frames >= 60 && mathFails == 0 && inputReceived == inputSent;
        out << (ok ? "RESULT PASS" : "RESULT FAIL") << Qt::endl;
        app.exit(ok ? 0 : 1);
    });
    return app.exec();
}
