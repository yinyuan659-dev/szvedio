#include "rchostservice.h"

#include "httpclient.h"
#include "netproxy.h"
#include "rcfile.h"
#include "rcice.h"
#include "rclog.h"
#include "rcpeer.h"
#include "websocketclient.h"

#include <QCryptographicHash>
#include <QDateTime>
#include <QJsonDocument>
#include <QNetworkAccessManager>
#include <QNetworkReply>
#include <QNetworkRequest>
#include <QRandomGenerator>
#include <QSettings>
#include <QStandardPaths>
#include <QSysInfo>
#include <QThreadPool>

#ifdef Q_OS_WIN
#ifndef NOMINMAX
#define NOMINMAX
#endif
#include <windows.h>
#endif

namespace {

const int kConsentSeconds = 30;   // how long the person at this PC has to answer a password request

QString machineGuid()
{
#ifdef Q_OS_WIN
    HKEY key;
    if (RegOpenKeyExW(HKEY_LOCAL_MACHINE, L"SOFTWARE\\Microsoft\\Cryptography", 0, KEY_READ | KEY_WOW64_64KEY, &key) == ERROR_SUCCESS) {
        WCHAR value[256] = {0};
        DWORD size = sizeof(value) - sizeof(WCHAR);
        const bool ok = RegQueryValueExW(key, L"MachineGuid", nullptr, nullptr, reinterpret_cast<LPBYTE>(value), &size) == ERROR_SUCCESS;
        RegCloseKey(key);
        if (ok) return QString::fromWCharArray(value);
    }
#endif
    return QString();
}

// The device key that proves "this is the same PC" to the backend (which pins it on first use).
// Derived from the Windows MachineGuid so that it survives a lost registry entry / reinstall of the program;
// a machine where the GUID cannot be read gets a random key. Kept in the per-user registry, never logged.
QString loadOrCreateKey(const QString &pcDeviceId)
{
    QSettings settings(QStringLiteral("Phoenix"), QStringLiteral("Phoenix"));
    QString key = settings.value(QStringLiteral("rcHostKey")).toString();
    if (key.size() >= 32) return key;
    QByteArray seed;
    const QString guid = machineGuid();
    if (!guid.isEmpty()) {
        seed = (QStringLiteral("jfh-rc-host-v1|") + guid + QLatin1Char('|') + pcDeviceId).toUtf8();
    } else {
        seed.resize(32);
        for (char &c : seed) c = char(QRandomGenerator::system()->bounded(256));
    }
    key = QString::fromLatin1(QCryptographicHash::hash(seed, QCryptographicHash::Sha256).toHex());
    settings.setValue(QStringLiteral("rcHostKey"), key);
    return key;
}

// Backend RC_xxx → I18n key
QString errorKeyFor(int httpStatus, const QString &code)
{
    static const QHash<QString, QString> map = {
        {"RC_PERM_FORMAT", "rc.host_err_perm_format"}, {"RC_SEC_FORMAT", "rc.err_sec_format"},
        {"RC_SEC_BAD", "rc.host_err_sec_bad"}, {"RC_SEC_LOCKED", "rc.err_sec_locked"},
        {"RC_HOST_AUTH", "rc.host_err_key"}, {"RC_TOO_MANY", "rc.err_too_many"},
    };
    if (map.contains(code)) return map.value(code);
    if (httpStatus == 0 || httpStatus == 404 || httpStatus >= 500) return QStringLiteral("rc.err_server");
    return QStringLiteral("rc.err_failed");
}

// 连上后把实际走的线路写进日志
void logSelectedLink(RcPeer *peer)
{
    QString summary;
    if (peer) peer->selectedLink(&summary);
    RCLOG << "选中的线路：" << summary;
}

} // namespace

RcHostService *RcHostService::instance()
{
    static RcHostService inst;
    return &inst;
}

RcHostService::RcHostService(QObject *parent)
    : QObject(parent), m_nam(new QNetworkAccessManager(this))
{
    m_incomingClock.setInterval(1000);
    connect(&m_incomingClock, &QTimer::timeout, this, [this]() {
        ++m_incomingSeconds;
        emit incomingSecondsChanged();
    });
    m_pendingClock.setInterval(1000);
    connect(&m_pendingClock, &QTimer::timeout, this, [this]() {
        if (--m_pendingSeconds > 0) {
            emit pendingSecondsChanged();
            return;
        }
        if (m_pendingSession.isEmpty()) return;
        RCLOG << "被控端：" << kConsentSeconds << " 秒没人点同意，按没人应答处理 session=" << m_pendingSession.left(8);
        sendSignal(m_pendingSession, QStringLiteral("reject"), QJsonObject{{"why", "timeout"}});
        clearPending();
    });
    // Session keep-alive: the backend drops a side that has not pinged for 60 s
    m_pingTimer.setInterval(20000);
    connect(&m_pingTimer, &QTimer::timeout, this, [this]() {
        if (!m_hostSession.isEmpty()) sendSignal(m_hostSession, QStringLiteral("ping"));
        else if (!m_pendingSession.isEmpty()) sendSignal(m_pendingSession, QStringLiteral("ping"));
        else m_pingTimer.stop();
    });
    // "hello" keeps this PC online on the backend (the mark there lasts 3 minutes)
    m_helloTimer.setInterval(60000);
    connect(&m_helloTimer, &QTimer::timeout, this, [this]() {
        if (m_ws && m_ws->isConnected()) m_ws->sendMessage(QStringLiteral("/app/rc/signal"), QJsonObject{{"type", "hello"}});
    });
    m_retryTimer.setSingleShot(true);
    m_retryTimer.setInterval(15000);
    connect(&m_retryTimer, &QTimer::timeout, this, [this]() { registerSelf(true); });
    m_noticeTimer.setSingleShot(true);
    m_noticeTimer.setInterval(6000);
    connect(&m_noticeTimer, &QTimer::timeout, this, &RcHostService::clearNotice);
    // 断线恢复（见 hostMediaDown）
    m_hostRecoverTimer.setInterval(10000);
    connect(&m_hostRecoverTimer, &QTimer::timeout, this, [this]() {
        if (m_hostSession.isEmpty() || !m_hostDownSinceMs) { m_hostRecoverTimer.stop(); return; }
        const qint64 now = QDateTime::currentMSecsSinceEpoch();
        if (now - m_hostDownSinceMs > 60000) {
            RCLOG << "被控端：60 秒没恢复，结束这次被控";
            stopHost(true);
        } else if (now - m_hostLastBuildMs > 9000) {
            buildHostPeer(QStringLiteral("还没恢复，再建一次"));
        }
    });
}

// ==================== Lifecycle / registration ====================

void RcHostService::start()
{
    if (m_started) return;
    m_started = true;
    m_pc = HttpClient::instance()->pcDeviceId();
    m_key = loadOrCreateKey(m_pc);
    // Off until the user turns it on in the settings panel: being controllable is something a PC opts into
    m_allow = QSettings(QStringLiteral("Phoenix"), QStringLiteral("Phoenix")).value(QStringLiteral("rcHostAllow"), false).toBool();
    RCLOG << "被控服务启动（不依赖登录）：允许被控=" << m_allow << "，本机设备号尾号 " << m_pc.right(6);
    emit localChanged();
    registerSelf(true);
}

void RcHostService::registerSelf(bool sendAllow)
{
    if (m_pc.isEmpty()) return;
    QJsonObject body;
    body["name"] = QSysInfo::machineHostName();
    if (sendAllow) body["allow"] = m_allow;
    post(QStringLiteral("/api/binding/rc/host/register"), body, [this](int status, const QJsonObject &obj) {
        if (status != 200 || !obj.contains("code")) {
            const QString code = obj.value("code").toString();
            RCLOG << "被控端登记失败 http=" << status << " " << code;
            setRegistered(false);
            if (code == QLatin1String("RC_HOST_AUTH")) setNotice(QStringLiteral("rc.host_err_key"), QString());
            // Try again, slower each time (15 s, 30 s, … at most 5 min): a server that is down or does not
            // have these endpoints yet must not be hammered, and rc.txt must not fill up
            m_retryTimer.start(qMin(300, 15 << qMin(m_retryCount++, 5)) * 1000);
            return;
        }
        m_retryCount = 0;
        applyLocal(obj);
        if (!m_registered) RCLOG << "被控端登记成功：识别码 " << m_localId << "，允许被控=" << m_allow;
        setRegistered(true);
        if (m_allow) connectSignalling();
        // The backend still remembers a session this process knows nothing about (e.g. the program was restarted): end it
        const QString stale = obj.value("incoming").toObject().value("sessionId").toString();
        if (!stale.isEmpty() && stale != m_hostSession && stale != m_pendingSession) {
            post(QStringLiteral("/api/binding/rc/host/end"), QJsonObject{{"sessionId", stale}}, [](int, const QJsonObject &) {});
        }
    });
}

void RcHostService::applyLocal(const QJsonObject &obj)
{
    m_localId = obj.value("code").toString();
    m_tempPassword = obj.value("password").toString();
    m_hasPerm = obj.value("hasPermPassword").toBool();
    m_securityDefault = obj.value("securityDefault").toBool(true);
    emit localChanged();
}

void RcHostService::setRegistered(bool registered)
{
    if (m_registered == registered) return;
    m_registered = registered;
    emit onlineChanged();
}

// The signalling connection exists only while "allow" is on: a PC that does not want to be controlled
// holds no extra connection to the server.
void RcHostService::connectSignalling()
{
    if (!m_ws) {
        m_ws = WebSocketClient::createExtra(this);
        m_ws->setClientType(QStringLiteral("rchost"));
        m_ws->setExtraQuery(QStringLiteral("hostKey"), m_key);
        m_ws->setConnectionParams(HttpClient::instance()->websocketUrl(), QString(), QString(), m_pc);
        connect(m_ws, &WebSocketClient::stompConnected, this, [this]() {
            const QString dest = QStringLiteral("/topic/pc/%1/rc").arg(m_pc);
            m_ws->subscribe(dest);
            m_subscribed = dest;
            m_wsUp = true;
            m_ws->sendMessage(QStringLiteral("/app/rc/signal"), QJsonObject{{"type", "hello"}});
            m_helloTimer.start();
            RCLOG << "被控端：信令连接已连上";
            emit onlineChanged();
            registerSelf(false);   // the temporary password may have changed while the connection was down
        });
        connect(m_ws, &WebSocketClient::stompDisconnected, this, [this]() {
            m_subscribed.clear();
            m_helloTimer.stop();
            if (!m_wsUp) return;
            m_wsUp = false;
            RCLOG << "被控端：信令连接断开" << (m_allow ? "（会自动重连）" : "");
            emit onlineChanged();
        });
        connect(m_ws, &WebSocketClient::messageReceived, this, &RcHostService::onMessage);
    }
    if (!m_ws->isConnected() && !m_ws->isConnecting()) m_ws->connectToServer();
}

void RcHostService::setNotice(const QString &errorKey, const QString &doneKey)
{
    m_errorKey = errorKey;
    m_doneKey = doneKey;
    if (errorKey.isEmpty() && doneKey.isEmpty()) m_noticeTimer.stop();
    else m_noticeTimer.start();
    emit noticeChanged();
}

void RcHostService::clearNotice()
{
    if (!m_errorKey.isEmpty() || !m_doneKey.isEmpty()) setNotice(QString(), QString());
}

// ==================== Settings ====================

void RcHostService::setAllowIncoming(bool allow)
{
    if (m_allow == allow) return;
    m_allow = allow;
    QSettings(QStringLiteral("Phoenix"), QStringLiteral("Phoenix")).setValue(QStringLiteral("rcHostAllow"), allow);
    emit localChanged();
    RCLOG << "「允许别人远程控制本机」改为 " << allow;
    if (!allow) {
        rejectPending();
        stopHost(true);
        if (m_ws) m_ws->disconnectFromServer();
        if (m_wsUp) {
            m_wsUp = false;
            m_helloTimer.stop();
            emit onlineChanged();
        }
    }
    registerSelf(true);   // turning it off also makes the backend end a session in progress; turning it on connects
}

void RcHostService::refreshPassword()
{
    post(QStringLiteral("/api/binding/rc/host/password"), QJsonObject(), [this](int status, const QJsonObject &obj) {
        if (status == 200 && obj.contains("code")) applyLocal(obj);
        else setNotice(errorKeyFor(status, obj.value("code").toString()), QString());
    });
}

void RcHostService::setPermPassword(const QString &password)
{
    if (m_busy) return;
    const QString pw = password.trimmed();
    m_busy = true;
    setNotice(QString(), QString());
    post(QStringLiteral("/api/binding/rc/host/perm-password"), QJsonObject{{"password", pw}}, [this, pw](int status, const QJsonObject &obj) {
        m_busy = false;
        if (status == 200 && obj.contains("code")) {
            applyLocal(obj);
            RCLOG << "被控端：永久密码" << (pw.isEmpty() ? "已去掉" : "已设置");
            setNotice(QString(), pw.isEmpty() ? QStringLiteral("rc.host_perm_cleared") : QStringLiteral("rc.host_perm_saved"));
        } else {
            setNotice(errorKeyFor(status, obj.value("code").toString()), QString());
        }
    });
}

void RcHostService::changeSecurityCode(const QString &current, const QString &next)
{
    if (m_busy) return;
    m_busy = true;
    setNotice(QString(), QString());
    post(QStringLiteral("/api/binding/rc/host/security"), QJsonObject{{"current", current.trimmed()}, {"next", next.trimmed()}},
         [this](int status, const QJsonObject &obj) {
        m_busy = false;
        if (status == 200 && obj.contains("code")) {
            applyLocal(obj);
            RCLOG << "被控端：安全码已修改（之前绑定过本机的控制端都要重新绑定）";
            setNotice(QString(), QStringLiteral("rc.host_sec_changed"));
        } else {
            setNotice(errorKeyFor(status, obj.value("code").toString()), QString());
        }
    });
}

// ==================== Signalling ====================

void RcHostService::onMessage(const QString &destination, const QJsonObject &msg)
{
    if (destination != m_subscribed) return;
    const QString type = msg.value("type").toString();
    const QString sid = msg.value("sessionId").toString();
    const bool mine = !sid.isEmpty() && (sid == m_hostSession || sid == m_pendingSession);
    // The logged-in side of this same PC (RcBackend, controlling someone else) shares the channel: only log what is ours
    if (type != QLatin1String("ice") && (mine || type == QLatin1String("request") || type == QLatin1String("password_changed"))) {
        RCLOG << "被控端收信令 " << type << " session=" << sid.left(8)
              << (msg.contains("reason") ? QStringLiteral(" reason=") + msg.value("reason").toString() : QString());
    }
    if (type == QLatin1String("request")) {
        onRequest(msg);
    } else if (type == QLatin1String("answer") || type == QLatin1String("ice")) {
        routeToPeer(msg);
    } else if (type == QLatin1String("bye")) {
        if (!sid.isEmpty() && sid == m_hostSession) stopHost(false);
        else if (!sid.isEmpty() && sid == m_pendingSession) clearPending();   // the controller gave up waiting
    } else if (type == QLatin1String("restart")) {
        // 控制端发现画面断了，催本机（被控端）重建连接。刚建过的不理（对方每 8 秒催一次）
        if (!sid.isEmpty() && sid == m_hostSession) {
            const qint64 now = QDateTime::currentMSecsSinceEpoch();
            if (now - m_hostLastBuildMs > 5000) {
                if (!m_hostDownSinceMs) m_hostDownSinceMs = now;
                if (!m_hostRecoverTimer.isActive()) m_hostRecoverTimer.start();
                buildHostPeer(QStringLiteral("对方要求重连"));
            }
        }
    } else if (type == QLatin1String("password_changed")) {
        registerSelf(false);   // the new password is not in the push: fetch it
    }
}

void RcHostService::onRequest(const QJsonObject &msg)
{
    const QString sid = msg.value("sessionId").toString();
    if (sid.isEmpty()) return;
    if (!m_allow) {
        sendSignal(sid, QStringLiteral("bye"));
        return;
    }
    // 正常不会有（后端保证同时只被一个人控制）
    stopHost(false);
    clearPending();
    if (!msg.value("consent").toBool()) {   // a controller that bound this PC: no questions asked
        beginSession(msg);
        return;
    }
    // Connected with a password: nothing is captured or sent until the person at this PC accepts
    m_pending = msg;
    m_pendingSession = sid;
    m_pendingPeerId = msg.value("peerCode").toString();
    m_pendingPeerName = msg.value("peerName").toString();
    m_pendingSeconds = kConsentSeconds;
    m_pendingClock.start();
    m_pingTimer.start();
    RCLOG << "被控端：" << m_pendingPeerId << " " << m_pendingPeerName << " 用密码请求控制本机，等本机同意 session=" << sid.left(8);
    emit pendingChanged();
    emit pendingSecondsChanged();
}

void RcHostService::clearPending()
{
    if (m_pendingSession.isEmpty()) return;
    m_pendingClock.stop();
    m_pending = QJsonObject();
    m_pendingSession.clear();
    m_pendingPeerId.clear();
    m_pendingPeerName.clear();
    m_pendingSeconds = 0;
    emit pendingChanged();
    emit pendingSecondsChanged();
}

void RcHostService::acceptPending()
{
    if (m_pendingSession.isEmpty()) return;
    const QJsonObject request = m_pending;
    RCLOG << "被控端：本机同意了 session=" << m_pendingSession.left(8);
    clearPending();
    beginSession(request);
}

void RcHostService::rejectPending()
{
    if (m_pendingSession.isEmpty()) return;
    RCLOG << "被控端：拒绝了 session=" << m_pendingSession.left(8);
    sendSignal(m_pendingSession, QStringLiteral("reject"));
    clearPending();
}

void RcHostService::endIncoming()
{
    stopHost(true);
}

void RcHostService::beginSession(const QJsonObject &request)
{
    m_hostSession = request.value("sessionId").toString();
    m_incomingPeerId = request.value("peerCode").toString();
    m_incomingPeerName = request.value("peerName").toString();
    m_incomingSeconds = 0;
    m_incomingClock.start();
    m_pingTimer.start();
    emit incomingChanged();
    emit incomingSecondsChanged();
    RCLOG << "被控开始 session=" << m_hostSession.left(8) << " 对方 " << m_incomingPeerId << " " << m_incomingPeerName
          << (request.value("consent").toBool() ? "（密码连接，本机已同意）" : "（对方已绑定本机）");
    startHost(request.value("iceServers").toArray());
}

// The controller's answer / ice for the current build of the connection only
void RcHostService::routeToPeer(const QJsonObject &msg)
{
    const QString sid = msg.value("sessionId").toString();
    if (sid.isEmpty() || sid != m_hostSession) return;
    if (msg.contains("from") && msg.value("from").toString() != QLatin1String("ctrl")) return;
    const QString type = msg.value("type").toString();
    const int gen = msg.value("gen").toInt(1);
    if (!m_host || gen != m_hostGen) {
        if (type != QLatin1String("ice")) RCLOG << "丢弃过期的 " << type << "（#" << gen << "，当前 #" << m_hostGen << "）";
        return;
    }
    if (type == QLatin1String("ice")) m_host->addRemoteIce(msg.value("mline").toInt(-1), msg.value("candidate").toString());
    else if (type == QLatin1String("answer")) m_host->setRemoteDescription(type, msg.value("sdp").toString());
}

void RcHostService::sendSignal(const QString &sessionId, const QString &type, QJsonObject extra)
{
    extra["sessionId"] = sessionId;
    extra["type"] = type;
    const bool up = m_ws && m_ws->isConnected();
    if (type != QLatin1String("ping") && type != QLatin1String("ice")) {   // 候选在 RcPeer 那边已经记了
        RCLOG << "被控端发信令 " << type << " session=" << sessionId.left(8) << (up ? "" : "（信令连接没连上，发不出去）");
    }
    if (up) {
        m_ws->sendMessage(QStringLiteral("/app/rc/signal"), extra);
    } else if (type == QLatin1String("bye") || type == QLatin1String("reject")) {
        // The connection happens to be down: end it over HTTP so the other side is not left waiting
        post(QStringLiteral("/api/binding/rc/host/end"), QJsonObject{{"sessionId", sessionId}}, [](int, const QJsonObject &) {});
    }
}

// ==================== The media connection (moved here from RcBackend, 2026-12-12) ====================

void RcHostService::startHost(const QJsonArray &iceServers)
{
    m_hostIce = iceServers;
    m_hostGen = 0;
    m_hostDownSinceMs = 0;
    m_hostEverUp = false;
    // 每次被控都从「主屏 + 标准画质」开始（中途重连不重置）
    m_hostScreens = rcScreens();
    m_hostScreen = 0;
    m_hostQuality = 1;
    RCLOG << "打洞节点 " << rcStunServers(iceServers).join(QStringLiteral(" "))
          << "，中转节点 " << rcTurnHosts(iceServers).join(QStringLiteral(" "));
    buildHostPeer(QStringLiteral("新会话"));
}

// 建（或重建）被控端的连接。会话不变；每建一次 gen + 1，带在 offer / ice 里，
// 两边都按它丢掉上一轮迟到的信令。
void RcHostService::buildHostPeer(const QString &why)
{
    if (m_hostSession.isEmpty()) return;
    const QString sid = m_hostSession;
    const int gen = ++m_hostGen;
    m_hostLastBuildMs = QDateTime::currentMSecsSinceEpoch();
    RCLOG << "被控端建连接 #" << gen << "（" << why << "）";
    destroyHostPeer();
    m_stun.pick(m_hostIce, [this, sid, gen](const QString &stun) {
        if (m_hostSession != sid || m_hostGen != gen) return;
        // 第一次要探测编码器（每个候选最多几秒），放到后台线程，界面不卡
        QThreadPool::globalInstance()->start([this, sid, gen, stun]() {
            RcPeer::pickEncoder(4000, 30);
            QMetaObject::invokeMethod(this, [this, sid, gen, stun]() {
                if (m_hostSession != sid || m_hostGen != gen || m_host) return;
                RcPeer::Options o;
                o.stunServer = stun;
                o.turnUris = rcTurnUrisPreferUdp(m_hostIce, stun);
                if (o.turnUris.size() != rcTurnUris(m_hostIce).size()) RCLOG << "中转：节点 " << stun << " 的 UDP 是通的，只用它的 UDP 中转地址";
                m_hostScreens = rcScreens();
                m_hostScreen = qBound(0, m_hostScreen, qMax(0, int(m_hostScreens.size()) - 1));
                const RcTier &tier = kRcTiers[m_hostQuality];
                o.fps = tier.fps;
                o.bitrateKbps = tier.kbps;
                if (!m_hostScreens.isEmpty()) {
                    const RcScreen &screen = m_hostScreens.at(m_hostScreen);
                    const QSize size = rcFitSize(screen.rect.size(), QSize(tier.maxW, tier.maxH));
                    o.monitorHandle = screen.handle;
                    o.width = size.width();
                    o.height = size.height();
                    o.bitrateKbps = rcFitBitrate(size, tier.fps, tier.kbps);
                    m_injector.setTargetScreen(screen.rect);
                }
                m_host = new RcPeer(RcPeer::Host, this);
                m_hostLinkLogged = false;
                connect(m_host, &RcPeer::localDescription, this, [this, sid, gen](const QString &type, const QString &sdp) {
                    QJsonObject e;
                    e["sdp"] = sdp;
                    e["gen"] = gen;
                    sendSignal(sid, type, e);
                });
                connect(m_host, &RcPeer::localIce, this, [this, sid, gen](int mline, const QString &cand) {
                    QJsonObject e;
                    e["mline"] = mline;
                    e["candidate"] = cand;
                    e["gen"] = gen;
                    sendSignal(sid, QStringLiteral("ice"), e);
                });
                connect(m_host, &RcPeer::iceStateChanged, this, [this, gen](const QString &state) {
                    if (gen != m_hostGen) return;
                    if (state == QLatin1String("connected") || state == QLatin1String("completed")) {
                        if (!m_hostLinkLogged) {
                            m_hostLinkLogged = true;
                            logSelectedLink(m_host);
                        }
                        if (m_hostDownSinceMs) RCLOG << "被控端：连接恢复了";
                        m_hostEverUp = true;
                        m_hostDownSinceMs = 0;
                        m_hostRecoverTimer.stop();
                    } else if (state == QLatin1String("failed")) {
                        hostMediaDown(QStringLiteral("打洞 / 连接失败"), true);
                    } else if (state == QLatin1String("disconnected")) {
                        hostMediaDown(QStringLiteral("对方没动静了"), false);   // 可能自己恢复，先不重建
                    }
                });
                connect(m_host, &RcPeer::error, this, [this, gen](const QString &message) {
                    if (gen != m_hostGen) return;
                    if (!m_hostEverUp) {   // 一次都没连通就出错（比如没有可用的编码器）：重试也没用，直接结束，别让对方干等
                        RCLOG << "被控端：还没连通就出错（" << message << "），结束这次被控";
                        stopHost(true);
                    } else {
                        hostMediaDown(QStringLiteral("采集 / 编码出错 ") + message, true);
                    }
                });
                // 控制端发来的键鼠事件 → 注入本机；换画质 / 换屏幕也走这条通道
                connect(m_host, &RcPeer::dataMessage, this, &RcHostService::onHostControl);
                connect(m_host, &RcPeer::dataChannelOpenChanged, this, [this](bool open) {
                    if (open) sendHostView();   // 告诉对方：现在是哪一档画质、第几块屏、一共几块
                    else m_injector.releaseAll();
                });
                // 收文件：存到本机「下载\金凤凰远程控制」
                if (!m_fileReceiver) {
                    m_fileReceiver = new RcFileReceiver(
                        QStandardPaths::writableLocation(QStandardPaths::DownloadLocation) + QStringLiteral("/金凤凰远程控制"), this);
                    connect(m_fileReceiver, &RcFileReceiver::reply, this, [this](const QString &json) {
                        if (m_host) m_host->sendFileText(json);
                    });
                }
                connect(m_host, &RcPeer::fileText, this, [this](const QString &json) {
                    if (m_allow && m_fileReceiver && !m_hostSession.isEmpty()) m_fileReceiver->handleText(json);
                });
                connect(m_host, &RcPeer::fileData, this, [this](const QByteArray &chunk) {
                    if (m_allow && m_fileReceiver && !m_hostSession.isEmpty()) m_fileReceiver->handleData(chunk);
                });
                connect(m_host, &RcPeer::fileChannelOpenChanged, this, [this](bool open) {
                    if (!open && m_fileReceiver) m_fileReceiver->abort();
                });
                m_host->start(o);   // 失败会发 error → hostMediaDown
            }, Qt::QueuedConnection);
        });
    });
}

// 只拆连接，会话还在（重连时用）
void RcHostService::destroyHostPeer()
{
    m_injector.releaseAll();   // 对方按着没松的键 / 鼠标键，在本机松开
    if (m_fileReceiver) m_fileReceiver->abort();   // 没收完的文件删掉
    if (m_host) {
        m_host->disconnect(this);
        m_host->stop();
        m_host->deleteLater();   // 可能正处在它自己发出的信号里，不能直接 delete
        m_host = nullptr;
    }
}

// 被控端发现画面这条路断了。会话先留着：马上（或等定时器）重建连接，对方也可能发 restart 来催；
// 60 秒还没恢复才结束这次被控。
void RcHostService::hostMediaDown(const QString &why, bool rebuildNow)
{
    if (m_hostSession.isEmpty()) return;
    const qint64 now = QDateTime::currentMSecsSinceEpoch();
    if (!m_hostDownSinceMs) {
        m_hostDownSinceMs = now;
        RCLOG << "被控端：连接中断（" << why << "），会话保留，尝试恢复";
    }
    m_injector.releaseAll();
    if (!m_hostRecoverTimer.isActive()) m_hostRecoverTimer.start();
    if (rebuildNow && now - m_hostLastBuildMs > 3000) buildHostPeer(why);
}

void RcHostService::stopHost(bool notifyPeer)
{
    if (m_hostSession.isEmpty() && !m_host) return;
    if (notifyPeer && !m_hostSession.isEmpty()) sendSignal(m_hostSession, QStringLiteral("bye"));
    destroyHostPeer();
    if (m_fileReceiver) {
        m_fileReceiver->deleteLater();
        m_fileReceiver = nullptr;
    }
    m_hostRecoverTimer.stop();
    m_hostDownSinceMs = 0;
    RCLOG << "被控结束 session=" << m_hostSession.left(8) << " 时长 " << m_incomingSeconds << " 秒";
    m_hostSession.clear();
    m_incomingPeerId.clear();
    m_incomingPeerName.clear();
    m_incomingSeconds = 0;
    m_incomingClock.stop();
    emit incomingChanged();
    emit incomingSecondsChanged();
}

// 被控端：键鼠通道上来的消息。键鼠事件注入本机；q / screen 是换画质 / 换屏幕。
// 只在「允许」开着、这次被控还在进行时才理。
void RcHostService::onHostControl(const QString &message)
{
    if (!m_allow || m_hostSession.isEmpty() || message.size() > 256) return;
    const QJsonObject o = QJsonDocument::fromJson(message.toUtf8()).object();
    const QString t = o.value("t").toString();
    if (t == QLatin1String("q")) applyHostView(o.value("q").toInt(-1), m_hostScreen);
    else if (t == QLatin1String("screen")) applyHostView(m_hostQuality, o.value("i").toInt(-1));
    else m_injector.inject(o);
}

void RcHostService::applyHostView(int quality, int screen)
{
    if (!m_host) return;
    const QList<RcScreen> screens = rcScreens();   // 每次重新取：屏幕可能刚插拔过
    if (quality < 0 || quality >= kRcTierCount || screen < 0 || screen >= screens.size()) {
        RCLOG << "对方要的画质 / 屏幕不存在，忽略：画质档 " << quality << " 屏幕 " << screen << "（本机 " << screens.size() << " 块）";
        m_hostScreens = screens;
        m_hostScreen = qBound(0, m_hostScreen, qMax(0, int(screens.size()) - 1));
        sendHostView();
        return;
    }
    const RcTier &tier = kRcTiers[quality];
    const RcScreen &target = screens.at(screen);
    const QSize size = rcFitSize(target.rect.size(), QSize(tier.maxW, tier.maxH));
    const bool screenChanged = screen != m_hostScreen || m_hostScreens.value(m_hostScreen).handle != target.handle;
    RCLOG << "对方要求：画质档 " << quality << "，屏幕 " << (screen + 1) << "/" << screens.size()
          << "（" << target.rect.width() << "x" << target.rect.height() << " → 发 " << size.width() << "x" << size.height() << "）";
    if (screenChanged) {
        m_injector.releaseAll();   // 换屏前把按着的松开，免得拖着东西跨屏
        m_host->switchMonitor(target.handle, size.width(), size.height(), tier.fps);
        m_injector.setTargetScreen(target.rect);
    }
    m_host->reconfigure(size.width(), size.height(), tier.fps, rcFitBitrate(size, tier.fps, tier.kbps));
    m_hostScreens = screens;
    m_hostScreen = screen;
    m_hostQuality = quality;
    sendHostView();
}

void RcHostService::sendHostView()
{
    if (!m_host) return;
    m_host->sendData(rcJsonLine({ {"t", "view"}, {"q", m_hostQuality}, {"screen", m_hostScreen},
                                  {"screens", qMax(1, int(rcScreens().size()))} }));
}

// ==================== HTTP ====================

void RcHostService::post(const QString &path, QJsonObject body, Reply done)
{
    HttpClient *http = HttpClient::instance();
    body["pcDeviceId"] = m_pc;
    body["hostKey"] = m_key;
    QNetworkRequest req(QUrl(http->baseUrl() + path));
    req.setHeader(QNetworkRequest::ContentTypeHeader, "application/json; charset=utf-8");
    req.setRawHeader("Accept", "application/json");
    req.setRawHeader("User-Agent", "Aifs/1.0 (Windows; Qt)");
    req.setTransferTimeout(15000);
    NetProxy::apply(m_nam, req.url());
    // Never log the request or the reply: they carry the device key and the passwords
    QNetworkReply *reply = m_nam->post(req, QJsonDocument(body).toJson(QJsonDocument::Compact));
    connect(reply, &QNetworkReply::finished, this, [reply, done, path]() {
        reply->deleteLater();
        const int status = reply->attribute(QNetworkRequest::HttpStatusCodeAttribute).toInt();
        const QJsonObject obj = QJsonDocument::fromJson(reply->readAll()).object();
        if (status != 200) {
            RCLOG << "接口 " << path << " 失败 http=" << status << " " << obj.value("code").toString()
                  << (status == 0 ? QStringLiteral(" ") + reply->errorString() : QString());
        }
        done(status, obj);
    });
}
