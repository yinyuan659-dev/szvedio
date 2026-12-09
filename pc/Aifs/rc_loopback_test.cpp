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
// 构建：ninja rc_loopback_test      运行：见 CMakeLists.txt 里这个目标旁边的说明
#include "rcfile.h"
#include "rcice.h"
#include "rcinput.h"
#include "rcpeer.h"
#include "rcscreens.h"

#include <QCryptographicHash>
#include <QDir>
#include <QGuiApplication>
#include <QJsonDocument>
#include <QRandomGenerator>
#include <QTextStream>
#include <QTimer>
#include <QVideoFrame>
#include <QVideoSink>

#include <gst/gst.h>

#ifdef Q_OS_WIN
#include <windows.h>
#endif

static QByteArray sha256Of(const QString &path)
{
    QFile f(path);
    if (!f.open(QIODevice::ReadOnly)) return QByteArray();
    QCryptographicHash h(QCryptographicHash::Sha256);
    h.addData(&f);
    return h.result();
}

int main(int argc, char **argv)
{
    QGuiApplication app(argc, argv);
    gst_init(&argc, &argv);
    QTextStream out(stdout);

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
    expect(rcFitSize(QSize(1366, 768), QSize(1920, 1080)) == QSize(1366, 768), "fit: never upscale");
    expect(rcFitSize(QSize(2560, 1080), QSize(1920, 1080)) == QSize(1920, 810), "fit ultrawide keeps aspect");
    expect(rcFitSize(QSize(1080, 1920), QSize(1920, 1080)) == QSize(606, 1080), "fit portrait, even numbers");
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
    {   // webrtcbin 认不认这种写法的中转地址
        GstElement *wb = gst_element_factory_make("webrtcbin", nullptr);
        gboolean accepted = FALSE;
        if (wb && !turnUris.isEmpty()) g_signal_emit_by_name(wb, "add-turn-server", turnUris.first().toUtf8().constData(), &accepted);
        if (wb) gst_object_unref(wb);
        expect(accepted, "ice: webrtcbin accepts the turn uri");
    }
    out << "pure checks: " << (mathFails ? "FAIL" : "ok") << Qt::endl;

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
