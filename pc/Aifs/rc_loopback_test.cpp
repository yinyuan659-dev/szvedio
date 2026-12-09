// 远程控制媒体链路的本机回环自测（不是产品的一部分，不打进安装包）。
//
// 在同一个进程里起一个 Host（采集本机桌面 → 编码 → 发）和一个 Viewer（收 → 解码 → 取帧），
// 两边的 offer / answer / ICE 直接互相喂，不经过后端。跑 10 秒，看 Viewer 收到多少帧。
// 验的是 RcPeer 自己：采集、编码器选择、webrtcbin 协商、ICE（本机候选）、DTLS/SRTP、解码、取帧。
// 验不了的：后端信令、跨网打洞、两台真电脑。
//
// 构建：ninja rc_loopback_test      运行：见 CMakeLists.txt 里这个目标旁边的说明
#include "rcpeer.h"

#include <QGuiApplication>
#include <QScreen>
#include <QTextStream>
#include <QTimer>
#include <QVideoFrame>
#include <QVideoSink>

#include <gst/gst.h>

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
        for (const QString &e : errors) out << "ERROR " << e << Qt::endl;
        host.stop();
        viewer.stop();
        const bool ok = hostOk && viewerOk && errors.isEmpty() && frames >= 60;
        out << (ok ? "RESULT PASS" : "RESULT FAIL") << Qt::endl;
        app.exit(ok ? 0 : 1);
    });
    return app.exec();
}
