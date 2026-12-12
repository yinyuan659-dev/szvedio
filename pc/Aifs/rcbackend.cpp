#include "rcbackend.h"

#include "httpclient.h"
#include "netproxy.h"
#include "rcpeer.h"
#include "websocketclient.h"
#include "rcfile.h"
#include "rcice.h"
#include "rclog.h"
#include "rcscreens.h"

#include <QDateTime>
#include <QDebug>
#include <QGuiApplication>
#include <QHostInfo>
#include <QJsonDocument>
#include <QNetworkAccessManager>
#include <QNetworkReply>
#include <QNetworkRequest>
#include <QRandomGenerator>
#include <QScreen>
#include <QThreadPool>
#include <QUdpSocket>
#include <QVideoSink>
#include <QStandardPaths>
#include <QWindow>

#include <vector>

#ifdef Q_OS_WIN
#ifndef NOMINMAX
#define NOMINMAX
#endif
#include <windows.h>
#include <commdlg.h>
#endif

namespace {

enum { StateIdle = 0, StateConnecting = 1, StateConnected = 2 };

// Four quality tiers. A tier is the resolution that gets transmitted (confirmed with the user on 12-12):
// smooth 720p / standard 1080p / HD 2K / original 4K, each with a frame rate and a bitrate cap.
//   - Host screen larger than the tier: scaled down to the tier (an 8K screen sends 4K on "original").
//   - Host screen smaller than the tier: scaled UP to the tier, keeping the aspect ratio (an 800x600 screen sends
//     960x720 / 1440x1080 / 1920x1440 / 2880x2160). The user asked for this explicitly on 12-12; it costs the host
//     more GPU / CPU and more bandwidth than sending the screen as it is.
// The bitrate is a cap, not a constant: a still picture uses far less, motion pushes it towards the cap.
// The cap actually used follows the size that is sent (rcFitBitrate: at most 0.1 bit per pixel per frame).
// A host running an older build does not know tier 3 ("original", added 12-11) and reports its current tier back.
struct RcTier { int maxW, maxH, fps, kbps; };
const RcTier kTiers[] = {
    { 1280, 720, 20, 1500 },     // 0 流畅
    { 1920, 1080, 30, 4000 },    // 1 标准
    { 2560, 1440, 60, 10000 },   // 2 高清
    { 3840, 2160, 60, 20000 },   // 3 原画
};
const int kTierCount = int(sizeof(kTiers) / sizeof(kTiers[0]));

QString jsonLine(const QJsonObject &o)
{
    return QString::fromUtf8(QJsonDocument(o).toJson(QJsonDocument::Compact));
}

// 连上后把实际走的线路写进日志，返回是否经中转
bool logSelectedLink(RcPeer *peer)
{
    QString summary;
    const bool relayed = peer && peer->selectedLink(&summary);
    RCLOG << "选中的线路：" << summary;
    return relayed;
}

QString digitsOf(const QString &s)
{
    QString out;
    for (const QChar c : s) if (c.isDigit()) out += c;
    return out;
}

// 后端的 RC_xxx → 界面词条 key（I18n.qml 里的 rc.err_*）
QString errorKeyFor(int httpStatus, const QString &code)
{
    static const QHash<QString, QString> map = {
        {"RC_ID_FORMAT", "rc.err_id_format"}, {"RC_PW_FORMAT", "rc.err_pw_format"}, {"RC_SELF", "rc.err_self"},
        {"RC_NO_SUCH", "rc.err_no_such"}, {"RC_OFFLINE", "rc.err_offline"}, {"RC_DISABLED", "rc.err_disabled"},
        {"RC_BAD_PASSWORD", "rc.err_bad_password"}, {"RC_BUSY", "rc.err_busy"}, {"RC_TOO_MANY", "rc.err_too_many"},
        {"RC_NOT_OWNER", "rc.err_not_owner"}, {"RC_NOT_PC", "rc.err_not_owner"}, {"RC_LOGIN", "rc.err_login"},
    };
    if (map.contains(code)) return map.value(code);
    if (httpStatus == 0 || httpStatus == 404 || httpStatus >= 500) return QStringLiteral("rc.err_server");
    return QStringLiteral("rc.err_failed");
}

} // namespace

// webrtcbin 只能配一个 STUN。后端给的列表里排最前的是我们自己的节点，但节点可能没装 / 没开，
// 所以先发一个 STUN Binding 请求挨个试，谁先回就用谁（每个最多等 700ms）。
class RcStunProbe : public QObject
{
    Q_OBJECT
public:
    RcStunProbe(const QStringList &servers, QObject *parent) : QObject(parent), m_servers(servers)
    {
        m_timer.setSingleShot(true);
        m_timer.setInterval(700);
        connect(&m_timer, &QTimer::timeout, this, &RcStunProbe::next);
        connect(&m_socket, &QUdpSocket::readyRead, this, &RcStunProbe::onReadyRead);
        m_socket.bind(QHostAddress(QHostAddress::AnyIPv4), 0);
    }

    void next()
    {
        m_timer.stop();
        if (m_servers.isEmpty()) {
            emit finished(QString());
            return;
        }
        m_current = m_servers.takeFirst();
        const int colon = m_current.lastIndexOf(QLatin1Char(':'));
        const QString host = colon > 0 ? m_current.left(colon) : m_current;
        const quint16 port = colon > 0 ? m_current.mid(colon + 1).toUShort() : 3478;
        const int round = ++m_round;
        m_timer.start();   // 域名解析卡住也算在这 700ms 里
        // 已经是 IP 的直接发。不能交给 lookupHost：它对 IP 做的是「反查域名」，常常超过 700ms，
        // 结果排第一的自己节点（后端下发的就是 IP）每次都被判成「没回应」。
        QHostAddress literal;
        if (literal.setAddress(host)) {
            if (literal.protocol() == QAbstractSocket::IPv4Protocol) sendRequest(literal, port);
            else next();
            return;
        }
        QHostInfo::lookupHost(host, this, [this, round, port](const QHostInfo &info) {
            if (round != m_round) return;
            for (const QHostAddress &a : info.addresses()) {
                if (a.protocol() != QAbstractSocket::IPv4Protocol) continue;
                sendRequest(a, port);
                return;
            }
            next();
        });
    }

signals:
    void finished(const QString &server);

private:
    void sendRequest(const QHostAddress &address, quint16 port)
    {
        // STUN Binding Request：类型 0x0001，长度 0，魔数 0x2112A442，12 字节事务号
        QByteArray req(20, '\0');
        req[1] = 0x01;
        req[4] = 0x21; req[5] = 0x12; req[6] = char(0xA4); req[7] = 0x42;
        for (int i = 8; i < 20; ++i) req[i] = char(QRandomGenerator::global()->bounded(256));
        m_txid = req.mid(8, 12);
        m_socket.writeDatagram(req, address, port);
    }

    void onReadyRead()
    {
        while (m_socket.hasPendingDatagrams()) {
            QByteArray d(int(m_socket.pendingDatagramSize()), '\0');
            m_socket.readDatagram(d.data(), d.size());
            // Binding Success Response = 0x0101，事务号要对得上
            if (d.size() >= 20 && uchar(d[0]) == 0x01 && uchar(d[1]) == 0x01 && d.mid(8, 12) == m_txid && !m_done) {
                m_done = true;
                m_timer.stop();
                ++m_round;
                emit finished(m_current);
            }
        }
    }

    QStringList m_servers;
    QString m_current;
    QByteArray m_txid;
    QUdpSocket m_socket;
    QTimer m_timer;
    int m_round = 0;
    bool m_done = false;
};

RcBackend *RcBackend::instance()
{
    static RcBackend inst;
    return &inst;
}

RcBackend::RcBackend(QObject *parent)
    : QObject(parent), m_nam(new QNetworkAccessManager(this))
{
    m_incomingClock.setInterval(1000);
    connect(&m_incomingClock, &QTimer::timeout, this, [this]() {
        ++m_incomingSeconds;
        emit incomingSecondsChanged();
    });
    // 会话保活：后端 60 秒没收到一边的 ping 就判这边掉线
    m_pingTimer.setInterval(20000);
    connect(&m_pingTimer, &QTimer::timeout, this, [this]() {
        if (!m_hostSession.isEmpty()) sendSignal(m_hostSession, QStringLiteral("ping"));
        if (!m_viewerSession.isEmpty()) sendSignal(m_viewerSession, QStringLiteral("ping"));
        if (m_hostSession.isEmpty() && m_viewerSession.isEmpty()) m_pingTimer.stop();
    });
    // 鼠标移动限速：16ms 内的多次移动只发最后一个位置
    m_moveTimer.setInterval(16);
    connect(&m_moveTimer, &QTimer::timeout, this, [this]() {
        if (m_movePending) flushMouseMove();
        else m_moveTimer.stop();
    });
    // 断线恢复（见 hostMediaDown / viewerMediaDown）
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
    m_viewerRecoverTimer.setInterval(8000);
    connect(&m_viewerRecoverTimer, &QTimer::timeout, this, [this]() {
        if (!m_reconnecting || m_viewerSession.isEmpty()) { m_viewerRecoverTimer.stop(); return; }
        if (QDateTime::currentMSecsSinceEpoch() - m_viewerDownSinceMs > 40000) {
            RCLOG << "控制端：40 秒没恢复，放弃";
            stopViewer(true, QStringLiteral("rc.err_lost"));
        } else {
            sendSignal(m_viewerSession, QStringLiteral("restart"));
        }
    });
    m_fileNoticeTimer.setSingleShot(true);
    m_fileNoticeTimer.setInterval(6000);
    connect(&m_fileNoticeTimer, &QTimer::timeout, this, &RcBackend::clearFileNotice);
    m_connectTimeout.setSingleShot(true);
    m_connectTimeout.setInterval(25000);
    connect(&m_connectTimeout, &QTimer::timeout, this, [this]() {
        if (m_sessionState == StateConnecting) stopViewer(true, QStringLiteral("rc.err_timeout"));
    });
}

// ==================== 生命周期 ====================

void RcBackend::start(bool allow)
{
    m_allow = allow;
    m_active = true;
    RCLOG << "远程控制启动：允许被控=" << allow << "，本机设备号尾号 " << HttpClient::instance()->pcDeviceId().right(6);
    WebSocketClient *ws = WebSocketClient::instance();
    if (!m_started) {
        m_started = true;
        connect(ws, &WebSocketClient::stompConnected, this, &RcBackend::subscribeAndRegister);
        connect(ws, &WebSocketClient::stompDisconnected, this, [this]() {
            m_subscribed.clear();   // WebSocketClient 断开时也清了它自己的订阅表
            if (m_active) RCLOG << "WebSocket 断开（重连后会重新登记）";
            setOnline(false);
        });
        connect(ws, &WebSocketClient::messageReceived, this, &RcBackend::onMessage);
    }
    emit localChanged();
    if (ws->isConnected()) subscribeAndRegister();
}

void RcBackend::shutdown()
{
    if (!m_active) return;
    RCLOG << "远程控制关闭（退出登录）";
    stopViewer(true);
    stopHost(true);
    m_active = false;
    if (!m_subscribed.isEmpty()) {
        WebSocketClient::instance()->unsubscribe(m_subscribed);
        m_subscribed.clear();
    }
    m_localId.clear();
    m_tempPassword.clear();
    m_connectError.clear();
    emit localChanged();
    emit connectErrorChanged();
    setOnline(false);
}

void RcBackend::subscribeAndRegister()
{
    if (!m_active) return;
    const QString pc = HttpClient::instance()->pcDeviceId();
    if (pc.isEmpty()) return;
    const QString dest = QStringLiteral("/topic/pc/%1/rc").arg(pc);
    if (m_subscribed != dest) {
        WebSocketClient::instance()->subscribe(dest);
        m_subscribed = dest;
    }
    registerSelf(true);
    if (m_reconnecting && !m_viewerSession.isEmpty()) sendSignal(m_viewerSession, QStringLiteral("restart"));
}

void RcBackend::registerSelf(bool sendAllow)
{
    QJsonObject body;
    if (sendAllow) body["allow"] = m_allow;
    post(QStringLiteral("/api/binding/rc/register"), body, [this](int status, const QJsonObject &obj) {
        if (!m_active) return;
        if (status != 200 || !obj.contains("code")) {
            RCLOG << "登记失败 http=" << status << " " << obj.value("code").toString();
            setOnline(false);
            return;
        }
        applyLocal(obj);
        if (!m_online) RCLOG << "登记成功：识别码 " << m_localId << "，允许被控=" << m_allow;
        setOnline(true);
        // 后端还记着一个被控会话，但本机没有对应的连接（比如程序重启过）→ 收掉，免得一直占着
        const QString stale = obj.value("incoming").toObject().value("sessionId").toString();
        if (!stale.isEmpty() && stale != m_hostSession) {
            QJsonObject end;
            end["sessionId"] = stale;
            post(QStringLiteral("/api/binding/rc/end"), end, [](int, const QJsonObject &) {});
        }
    });
}

void RcBackend::applyLocal(const QJsonObject &obj)
{
    m_localId = obj.value("code").toString();
    m_tempPassword = obj.value("password").toString();
    m_allow = obj.value("allow").toBool();
    emit localChanged();
}

void RcBackend::setOnline(bool online)
{
    if (m_online == online) return;
    m_online = online;
    emit onlineChanged();
}

// ==================== 本机（被控端） ====================

void RcBackend::setAllowIncoming(bool allow)
{
    if (m_allow == allow) return;
    m_allow = allow;
    emit localChanged();
    if (!m_active) return;
    RCLOG << "「允许别人远程控制本机」改为 " << allow;
    if (!allow) stopHost(true);
    registerSelf(true);   // 关掉时后端也会把正在被控的会话收掉
}

void RcBackend::refreshPassword()
{
    if (!m_active) return;
    post(QStringLiteral("/api/binding/rc/password"), QJsonObject(), [this](int status, const QJsonObject &obj) {
        if (m_active && status == 200 && obj.contains("code")) applyLocal(obj);
    });
}

void RcBackend::endIncoming()
{
    stopHost(true);
}

void RcBackend::onRequest(const QJsonObject &msg)
{
    const QString sid = msg.value("sessionId").toString();
    if (sid.isEmpty()) return;
    if (!m_allow) {
        sendSignal(sid, QStringLiteral("bye"));
        return;
    }
    stopHost(false);   // 正常不会有（后端保证同时只被一个人控制）
    m_hostSession = sid;
    m_incomingPeerId = msg.value("peerCode").toString();
    m_incomingPeerName = msg.value("peerName").toString();
    m_incomingSeconds = 0;
    m_incomingClock.start();
    m_pingTimer.start();
    emit incomingChanged();
    emit incomingSecondsChanged();
    RCLOG << "被控开始 session=" << sid.left(8) << " 对方 " << m_incomingPeerId << " " << m_incomingPeerName;
    startHost(sid, msg.value("iceServers").toArray());
}

void RcBackend::startHost(const QString &sid, const QJsonArray &iceServers)
{
    Q_UNUSED(sid)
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
void RcBackend::buildHostPeer(const QString &why)
{
    if (m_hostSession.isEmpty()) return;
    const QString sid = m_hostSession;
    const int gen = ++m_hostGen;
    m_hostLastBuildMs = QDateTime::currentMSecsSinceEpoch();
    RCLOG << "被控端建连接 #" << gen << "（" << why << "）";
    destroyHostPeer();
    pickStun(m_hostIce, [this, sid, gen](const QString &stun) {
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
                const RcTier &tier = kTiers[m_hostQuality];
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
                connect(m_host, &RcPeer::dataMessage, this, &RcBackend::onHostControl);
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
void RcBackend::destroyHostPeer()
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
void RcBackend::hostMediaDown(const QString &why, bool rebuildNow)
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
void RcBackend::stopHost(bool notifyPeer)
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

// ==================== 主控（控制别人） ====================

void RcBackend::connectTo(const QString &codeInput, const QString &passwordInput)
{
    if (m_sessionState != StateIdle) return;
    const QString code = digitsOf(codeInput);
    const QString password = digitsOf(passwordInput);
    if (code.length() != 9) { setConnectError(QStringLiteral("rc.err_id_format")); return; }
    if (password.length() != 6) { setConnectError(QStringLiteral("rc.err_pw_format")); return; }
    if (!m_localId.isEmpty() && code == m_localId) { setConnectError(QStringLiteral("rc.err_self")); return; }
    if (!m_active || !m_online) { setConnectError(QStringLiteral("rc.err_server")); return; }

    setConnectError(QString());
    RCLOG << "发起连接 → " << code;
    m_peerId = code;
    m_peerName.clear();
    m_earlySignals.clear();
    m_viewerSession.clear();
    const int epoch = ++m_connectEpoch;
    setSessionState(StateConnecting);
    m_connectTimeout.start();

    QJsonObject body;
    body["code"] = code;
    body["password"] = password;
    post(QStringLiteral("/api/binding/rc/connect"), body, [this, epoch](int status, const QJsonObject &obj) {
        const QString sid = obj.value("sessionId").toString();
        if (epoch != m_connectEpoch || m_sessionState != StateConnecting) {
            // 这一轮已经被取消：后端要是建了会话，收掉
            if (status == 200 && !sid.isEmpty()) {
                QJsonObject end;
                end["sessionId"] = sid;
                post(QStringLiteral("/api/binding/rc/end"), end, [](int, const QJsonObject &) {});
            }
            return;
        }
        if (status != 200 || sid.isEmpty()) {
            m_connectTimeout.stop();
            setSessionState(StateIdle);
            RCLOG << "连接被拒 http=" << status << " " << obj.value("code").toString();
            setConnectError(errorKeyFor(status, obj.value("code").toString()));
            return;
        }
        m_viewerSession = sid;
        m_peerId = obj.value("peerCode").toString(m_peerId);
        m_peerName = obj.value("peerName").toString();
        m_viewerIce = obj.value("iceServers").toArray();
        RCLOG << "后端已放行 session=" << sid.left(8) << " 对方 " << m_peerId << " " << m_peerName
              << "，打洞节点 " << rcStunServers(m_viewerIce).join(QStringLiteral(" "))
              << "，中转节点 " << rcTurnHosts(m_viewerIce).join(QStringLiteral(" "));
        m_pingTimer.start();
        emit sessionChanged();
        startViewer(m_viewerIce);
    });
}

void RcBackend::startViewer(const QJsonArray &iceServers)
{
    const QString sid = m_viewerSession;
    m_viewerReady = false;
    m_viewerGen = 0;
    m_viewerUpGen = -1;
    pickStun(iceServers, [this, sid](const QString &stun) {
        if (m_viewerSession != sid) return;
        m_viewerStun = stun;
        m_viewerReady = true;
        RCLOG << "控制端已就绪 session=" << sid.left(8) << "，等对方的 offer";
        // connect 的回包还在路上时，对方的 offer / ice 可能已经先到了
        const QList<QJsonObject> early = m_earlySignals;
        m_earlySignals.clear();
        for (const QJsonObject &msg : early) {
            if (msg.value("sessionId").toString() == sid) routeToPeer(msg);
        }
    });
}

// 控制端的连接跟着被控端的 offer 走：每来一个 offer（第一次，或重连后新的一轮）就按它的 gen 新建一条。
void RcBackend::buildViewerPeer(int gen)
{
    destroyViewerPeer();
    m_viewerGen = gen;
    m_viewerUpGen = -1;
    const QString sid = m_viewerSession;
    RCLOG << "控制端建连接 #" << gen;
    RcPeer::Options o;
    o.stunServer = m_viewerStun;
    o.turnUris = rcTurnUrisPreferUdp(m_viewerIce, m_viewerStun);
    if (o.turnUris.size() != rcTurnUris(m_viewerIce).size()) RCLOG << "中转：节点 " << m_viewerStun << " 的 UDP 是通的，只用它的 UDP 中转地址";
    m_viewer = new RcPeer(RcPeer::Viewer, this);
    m_viewer->setVideoSink(m_sink);
    // 连上那一刻常常还取不到线路（见 viewerMediaUp 里那行「没取到」）：RcPeer 稍后从统计里取到了再报一次
    connect(m_viewer, &RcPeer::linkKnown, this, [this, gen](bool relayed) {
        if (gen != m_viewerGen || m_relayed == relayed) return;
        m_relayed = relayed;
        emit statsChanged();
    });
    connect(m_viewer, &RcPeer::localDescription, this, [this, sid, gen](const QString &type, const QString &sdp) {
        QJsonObject e;
        e["sdp"] = sdp;
        e["gen"] = gen;
        sendSignal(sid, type, e);
    });
    connect(m_viewer, &RcPeer::localIce, this, [this, sid, gen](int mline, const QString &cand) {
        QJsonObject e;
        e["mline"] = mline;
        e["candidate"] = cand;
        e["gen"] = gen;
        sendSignal(sid, QStringLiteral("ice"), e);
    });
    connect(m_viewer, &RcPeer::iceStateChanged, this, [this, gen](const QString &state) {
        if (gen != m_viewerGen) return;
        if (state == QLatin1String("connected") || state == QLatin1String("completed")) {
            viewerMediaUp(gen);
        } else if (state == QLatin1String("failed")) {
            if (m_sessionState == StateConnecting) stopViewer(true, QStringLiteral("rc.err_p2p_failed"));   // 第一次就没打通
            else viewerMediaDown(QStringLiteral("连接失败"), true);
        } else if (state == QLatin1String("disconnected")) {
            viewerMediaDown(QStringLiteral("对方没动静了"), false);   // 可能自己恢复，先不催对方重建
        }
    });
    connect(m_viewer, &RcPeer::fpsChanged, this, [this](int fps) {
        if (m_fps != fps) { m_fps = fps; emit statsChanged(); }
    });
    connect(m_viewer, &RcPeer::videoSizeChanged, this, [this](int w, int h) {
        m_videoWidth = w;
        m_videoHeight = h;
        emit statsChanged();
    });
    connect(m_viewer, &RcPeer::error, this, [this, gen](const QString &) {
        if (gen != m_viewerGen) return;
        if (m_sessionState == StateConnecting) stopViewer(true, QStringLiteral("rc.err_failed"));
        else viewerMediaDown(QStringLiteral("接收 / 解码出错"), true);
    });
    connect(m_viewer, &RcPeer::dataChannelOpenChanged, this, [this](bool open) {
        if (m_inputAvailable != open) { m_inputAvailable = open; emit inputChanged(); }
    });
    // 被控端回报：现在是哪一档画质、第几块屏、一共几块
    connect(m_viewer, &RcPeer::dataMessage, this, [this](const QString &message) {
        if (message.size() > 256) return;
        const QJsonObject o = QJsonDocument::fromJson(message.toUtf8()).object();
        if (o.value("t").toString() != QLatin1String("view")) return;
        m_quality = qBound(0, o.value("q").toInt(1), kTierCount - 1);
        m_screenCount = qBound(1, o.value("screens").toInt(1), 16);
        m_screenIndex = qBound(0, o.value("screen").toInt(0), m_screenCount - 1);
        RCLOG << "对方回报：画质档 " << m_quality << "，屏幕 " << (m_screenIndex + 1) << "/" << m_screenCount;
        emit viewChanged();
    });
    // 发文件（跟着这条连接走；重连后是新的一个）
    m_fileSender = new RcFileSender(m_viewer, this);
    connect(m_viewer, &RcPeer::fileText, m_fileSender, &RcFileSender::handleText);
    connect(m_fileSender, &RcFileSender::changed, this, &RcBackend::fileChanged);
    connect(m_fileSender, &RcFileSender::finished, this,
            [this](const QString &name, const QString &savedName, const QString &errorKey) {
        setFileNotice(errorKey.isEmpty() ? QStringLiteral("rc.file_done") : errorKey, errorKey.isEmpty() ? savedName : name);
    });
    m_viewer->start(o);   // 失败会发 error → 上面已处理
}

// 只拆连接，会话还在（重连时用）。画面停在最后一帧，不清掉。
void RcBackend::destroyViewerPeer()
{
    if (m_fileSender) {
        if (m_fileSender->active()) setFileNotice(QStringLiteral("rc.file_err_channel"), m_fileSender->currentName());   // 正在发的那个断了
        m_fileSender->disconnect(this);
        m_fileSender->deleteLater();
        m_fileSender = nullptr;
        emit fileChanged();
    }
    if (m_viewer) {
        m_viewer->disconnect(this);
        m_viewer->stop();
        m_viewer->deleteLater();   // 可能正处在它自己发出的信号里，不能直接 delete
        m_viewer = nullptr;
    }
    if (m_inputAvailable) {
        m_inputAvailable = false;
        emit inputChanged();
    }
}

// 画面这条路通了：第一次 = 连上了；之后 = 重连成功
void RcBackend::viewerMediaUp(int gen)
{
    if (gen == m_viewerUpGen) return;   // connected、completed 会各报一次
    m_viewerUpGen = gen;
    m_relayed = logSelectedLink(m_viewer);
    m_viewerDownSinceMs = 0;
    m_viewerRecoverTimer.stop();
    if (m_sessionState == StateConnecting) {
        m_connectTimeout.stop();
        RCLOG << "已连上 " << m_peerId;
        setSessionState(StateConnected);
        emit connected(m_peerId, m_peerName);
    }
    if (m_reconnecting) {
        m_reconnecting = false;
        RCLOG << "控制端：重连成功";
        emit sessionChanged();
    }
    emit statsChanged();
}

// 已经连上之后画面这条路断了。会话先留着（不用再输密码）：催被控端重建连接，每 8 秒催一次，
// 40 秒还没恢复才结束。askNow = false 用在「对方没动静」这种可能自己恢复的情况，先等一轮。
void RcBackend::viewerMediaDown(const QString &why, bool askNow)
{
    if (m_sessionState != StateConnected || m_viewerSession.isEmpty()) return;
    m_viewerUpGen = -1;
    if (!m_reconnecting) {
        m_reconnecting = true;
        m_viewerDownSinceMs = QDateTime::currentMSecsSinceEpoch();
        RCLOG << "控制端：连接中断（" << why << "），会话保留，尝试重连";
        emit sessionChanged();
    }
    if (!m_viewerRecoverTimer.isActive()) m_viewerRecoverTimer.start();
    if (askNow) sendSignal(m_viewerSession, QStringLiteral("restart"));
}
void RcBackend::stopViewer(bool notifyPeer, const QString &errorKey)
{
    const bool had = m_sessionState != StateIdle || m_viewer || !m_viewerSession.isEmpty();
    if (notifyPeer && !m_viewerSession.isEmpty()) sendSignal(m_viewerSession, QStringLiteral("bye"));
    destroyViewerPeer();
    m_viewerRecoverTimer.stop();
    m_viewerReady = false;
    m_viewerGen = 0;
    m_viewerUpGen = -1;
    m_viewerDownSinceMs = 0;
    if (m_reconnecting) {
        m_reconnecting = false;
        emit sessionChanged();
    }
    if (had) RCLOG << "控制结束 session=" << m_viewerSession.left(8) << (errorKey.isEmpty() ? QString() : QStringLiteral(" 原因=") + errorKey);
    m_fileNoticeTimer.stop();
    m_fileNoticeKey.clear();
    m_fileNoticeArg.clear();
    emit fileChanged();
    if (m_quality != 1 || m_screenIndex != 0 || m_screenCount != 1) {
        m_quality = 1;
        m_screenIndex = 0;
        m_screenCount = 1;
        emit viewChanged();
    }
    m_relayed = false;
    ++m_connectEpoch;
    m_connectTimeout.stop();
    m_moveTimer.stop();
    m_movePending = false;
    if (!m_inputEnabled) {
        m_inputEnabled = true;   // 下次连接默认开着
        emit inputChanged();
    }
    m_viewerSession.clear();
    m_earlySignals.clear();
    if (m_fps || m_videoWidth || m_videoHeight) {
        m_fps = m_videoWidth = m_videoHeight = 0;
        emit statsChanged();
    }
    if (m_sink) m_sink->setVideoFrame(QVideoFrame());   // 清掉最后一帧，别让对方桌面留在屏幕上
    setSessionState(StateIdle);
    if (had && !errorKey.isEmpty()) setConnectError(errorKey);
}

void RcBackend::cancelConnect()
{
    if (m_sessionState == StateConnecting) stopViewer(true);
}

void RcBackend::disconnectSession()
{
    stopViewer(true);
}

void RcBackend::clearConnectError()
{
    setConnectError(QString());
}

void RcBackend::setVideoSink(QObject *sink)
{
    m_sink = qobject_cast<QVideoSink *>(sink);
    if (m_viewer) m_viewer->setVideoSink(m_sink);
}

// ==================== 键鼠（控制端） ====================

void RcBackend::setInputEnabled(bool enabled)
{
    if (m_inputEnabled == enabled) return;
    m_inputEnabled = enabled;
    emit inputChanged();
}

void RcBackend::sendInput(const QString &event)
{
    if (!m_viewer) return;
    if (m_movePending) flushMouseMove();   // 先把攒着的位置发掉：点击要落在最新的位置上
    m_viewer->sendData(event);
}

void RcBackend::sendMouseMove(double nx, double ny)
{
    if (!m_viewer) return;
    m_moveX = nx;
    m_moveY = ny;
    m_movePending = true;
    if (!m_moveTimer.isActive()) {
        flushMouseMove();
        m_moveTimer.start();
    }
}

void RcBackend::flushMouseMove()
{
    m_movePending = false;
    if (m_viewer) m_viewer->sendData(RcInput::mouseMove(m_moveX, m_moveY));
}

void RcBackend::setSessionState(int state)
{
    if (m_sessionState == state) return;
    m_sessionState = state;
    emit sessionChanged();
}

void RcBackend::setConnectError(const QString &key)
{
    if (m_connectError == key) return;
    m_connectError = key;
    emit connectErrorChanged();
}

// ==================== 画质 / 屏幕 ====================

// 被控端：键鼠通道上来的消息。键鼠事件注入本机；q / screen 是换画质 / 换屏幕。
// 只在「允许」开着、这次被控还在进行时才理。
void RcBackend::onHostControl(const QString &message)
{
    if (!m_allow || m_hostSession.isEmpty() || message.size() > 256) return;
    const QJsonObject o = QJsonDocument::fromJson(message.toUtf8()).object();
    const QString t = o.value("t").toString();
    if (t == QLatin1String("q")) applyHostView(o.value("q").toInt(-1), m_hostScreen);
    else if (t == QLatin1String("screen")) applyHostView(m_hostQuality, o.value("i").toInt(-1));
    else m_injector.inject(o);
}

void RcBackend::applyHostView(int quality, int screen)
{
    if (!m_host) return;
    const QList<RcScreen> screens = rcScreens();   // 每次重新取：屏幕可能刚插拔过
    if (quality < 0 || quality >= kTierCount || screen < 0 || screen >= screens.size()) {
        RCLOG << "对方要的画质 / 屏幕不存在，忽略：画质档 " << quality << " 屏幕 " << screen << "（本机 " << screens.size() << " 块）";
        m_hostScreens = screens;
        m_hostScreen = qBound(0, m_hostScreen, qMax(0, int(screens.size()) - 1));
        sendHostView();
        return;
    }
    const RcTier &tier = kTiers[quality];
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

void RcBackend::sendHostView()
{
    if (!m_host) return;
    m_host->sendData(jsonLine({ {"t", "view"}, {"q", m_hostQuality}, {"screen", m_hostScreen},
                                {"screens", qMax(1, int(rcScreens().size()))} }));
}

// 控制端：界面先跟着变，被控端回报后再以回报为准
void RcBackend::setQuality(int quality)
{
    if (!m_viewer || quality < 0 || quality >= kTierCount || quality == m_quality) return;
    if (!m_viewer->sendData(jsonLine({ {"t", "q"}, {"q", quality} }))) return;
    RCLOG << "要求对方换画质档 " << quality;
    m_quality = quality;
    emit viewChanged();
}

void RcBackend::nextScreen()
{
    if (!m_viewer || m_screenCount < 2) return;
    const int next = (m_screenIndex + 1) % m_screenCount;
    if (m_viewer->sendData(jsonLine({ {"t", "screen"}, {"i", next} }))) RCLOG << "要求对方换到屏幕 " << (next + 1);
}

// ==================== 传文件（控制端） ====================

bool RcBackend::fileActive() const { return m_fileSender && m_fileSender->active(); }
QString RcBackend::fileName() const { return m_fileSender ? m_fileSender->currentName() : QString(); }
int RcBackend::filePercent() const { return m_fileSender ? m_fileSender->percent() : 0; }
int RcBackend::filePending() const { return m_fileSender ? m_fileSender->pending() : 0; }

void RcBackend::setFileNotice(const QString &key, const QString &arg)
{
    m_fileNoticeKey = key;
    m_fileNoticeArg = arg;
    if (key.isEmpty()) m_fileNoticeTimer.stop();
    else m_fileNoticeTimer.start();
    emit fileChanged();
}

void RcBackend::clearFileNotice()
{
    if (!m_fileNoticeKey.isEmpty()) setFileNotice(QString(), QString());
}

void RcBackend::pickFiles()
{
    if (!m_fileSender || !m_viewer || !m_viewer->fileChannelOpen()) {
        setFileNotice(QStringLiteral("rc.file_err_channel"), QString());
        return;
    }
#ifdef Q_OS_WIN
    // 系统自带的选文件框（可多选）。不用 Qt 的对话框模块：程序是 QGuiApplication，也省得多打包一个模块
    std::vector<wchar_t> buffer(32768, L'\0');
    OPENFILENAMEW ofn = {};
    ofn.lStructSize = sizeof(ofn);
    QWindow *window = QGuiApplication::focusWindow();
    if (!window && !QGuiApplication::topLevelWindows().isEmpty()) window = QGuiApplication::topLevelWindows().first();
    ofn.hwndOwner = window ? reinterpret_cast<HWND>(window->winId()) : nullptr;
    ofn.lpstrFile = buffer.data();
    ofn.nMaxFile = DWORD(buffer.size());
    ofn.Flags = OFN_EXPLORER | OFN_ALLOWMULTISELECT | OFN_FILEMUSTEXIST | OFN_PATHMUSTEXIST | OFN_NOCHANGEDIR | OFN_HIDEREADONLY;
    if (!GetOpenFileNameW(&ofn)) return;   // 取消
    // 选一个：整条路径；选多个：目录\0文件1\0文件2\0\0
    QStringList paths;
    const QString first = QString::fromWCharArray(buffer.data());
    const wchar_t *p = buffer.data() + first.length() + 1;
    if (*p == L'\0') {
        paths << first;
    } else {
        while (*p) {
            const QString name = QString::fromWCharArray(p);
            paths << first + QLatin1Char('/') + name;
            p += name.length() + 1;
        }
    }
    if (!m_fileSender) return;   // 选文件的时候连接断了
    RCLOG << "选了 " << paths.size() << " 个文件要发";
    m_fileSender->enqueue(paths);
#endif
}

void RcBackend::sendFiles(const QVariantList &urls)
{
    if (!m_fileSender || !m_viewer || !m_viewer->fileChannelOpen()) {
        setFileNotice(QStringLiteral("rc.file_err_channel"), QString());
        return;
    }
    QStringList paths;
    for (const QVariant &v : urls) {
        const QString local = v.toUrl().toLocalFile();
        if (!local.isEmpty()) paths << local;
    }
    RCLOG << "拖进来 " << paths.size() << " 个要发（文件夹会跳过）";
    if (!paths.isEmpty()) m_fileSender->enqueue(paths);
}

void RcBackend::cancelFiles()
{
    if (m_fileSender) m_fileSender->cancel();
}

// ==================== 信令 ====================

void RcBackend::onMessage(const QString &destination, const QJsonObject &msg)
{
    if (!m_active || destination != m_subscribed) return;
    const QString type = msg.value("type").toString();
    const QString sid = msg.value("sessionId").toString();
    if (type != QLatin1String("ice")) {
        RCLOG << "收信令 " << type << " session=" << sid.left(8)
              << (msg.contains("reason") ? QStringLiteral(" reason=") + msg.value("reason").toString() : QString());
    }
    if (type == QLatin1String("request")) {
        onRequest(msg);
    } else if (type == QLatin1String("offer") || type == QLatin1String("answer") || type == QLatin1String("ice")) {
        routeToPeer(msg);
    } else if (type == QLatin1String("bye")) {
        const QString reason = msg.value("reason").toString();
        if (!sid.isEmpty() && sid == m_hostSession) {
            // 原因已在上面「收信令」那行里
            stopHost(false);
        } else if (!sid.isEmpty() && sid == m_viewerSession) {
            // 原因已在上面「收信令」那行里
            QString key = QStringLiteral("rc.err_peer_ended");
            if (reason == QLatin1String("host_disabled")) key = QStringLiteral("rc.err_disabled");
            else if (reason == QLatin1String("peer_lost") || reason == QLatin1String("expired")) key = QStringLiteral("rc.err_lost");
            else if (reason == QLatin1String("replaced")) key.clear();
            stopViewer(false, key);
        }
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
        registerSelf(false);   // 新密码不在推送里，自己带 token 去取
    }
}

void RcBackend::routeToPeer(const QJsonObject &msg)
{
    const QString sid = msg.value("sessionId").toString();
    const QString type = msg.value("type").toString();
    const int gen = msg.value("gen").toInt(1);

    // 本机是被控端：对方的 answer / ice，只认当前这一轮的
    if (!sid.isEmpty() && sid == m_hostSession) {
        if (!m_host || gen != m_hostGen) {
            if (type != QLatin1String("ice")) RCLOG << "丢弃过期的 " << type << "（#" << gen << "，当前 #" << m_hostGen << "）";
            return;
        }
        if (type == QLatin1String("ice")) m_host->addRemoteIce(msg.value("mline").toInt(-1), msg.value("candidate").toString());
        else if (type == QLatin1String("answer")) m_host->setRemoteDescription(type, msg.value("sdp").toString());
        return;
    }

    // 本机是控制端
    if (!sid.isEmpty() && sid == m_viewerSession) {
        if (!m_viewerReady) {   // 打洞节点还在探测，先攒着
            if (m_earlySignals.size() < 200) m_earlySignals.append(msg);
            return;
        }
        if (type == QLatin1String("offer")) {
            buildViewerPeer(gen);   // 第一次，或对方重建后的新一轮
            if (m_viewer) m_viewer->setRemoteDescription(type, msg.value("sdp").toString());
        } else if (type == QLatin1String("ice")) {
            if (m_viewer && gen == m_viewerGen) m_viewer->addRemoteIce(msg.value("mline").toInt(-1), msg.value("candidate").toString());
        }
        return;
    }

    // 控制端：connect 的回包还没到（会话号还不知道），对方的 offer / ice 先到了 → 攒着
    if (m_sessionState == StateConnecting && m_viewerSession.isEmpty() && m_earlySignals.size() < 200) m_earlySignals.append(msg);
}
void RcBackend::sendSignal(const QString &sessionId, const QString &type, QJsonObject extra)
{
    extra["sessionId"] = sessionId;
    extra["type"] = type;
    WebSocketClient *ws = WebSocketClient::instance();
    if (type != QLatin1String("ping") && type != QLatin1String("ice")) {   // 候选在 RcPeer 那边已经记了
        RCLOG << "发信令 " << type << " session=" << sessionId.left(8) << (ws->isConnected() ? "" : "（WebSocket 没连上，发不出去）");
    }
    if (ws->isConnected()) {
        ws->sendMessage(QStringLiteral("/app/rc/signal"), extra);
    } else if (type == QLatin1String("bye")) {
        // WebSocket 正好断着：结束走 HTTP，别让对方干等到超时
        QJsonObject end;
        end["sessionId"] = sessionId;
        post(QStringLiteral("/api/binding/rc/end"), end, [](int, const QJsonObject &) {});
    }
}

// ==================== HTTP / STUN ====================

void RcBackend::post(const QString &path, QJsonObject body, Reply done)
{
    HttpClient *http = HttpClient::instance();
    body["pcDeviceId"] = http->pcDeviceId();
    QNetworkRequest req(QUrl(http->baseUrl() + path));
    req.setHeader(QNetworkRequest::ContentTypeHeader, "application/json; charset=utf-8");
    req.setRawHeader("Accept", "application/json");
    req.setRawHeader("User-Agent", "Aifs/1.0 (Windows; Qt)");
    req.setRawHeader("Authorization", "Bearer " + http->authToken().toUtf8());
    req.setTransferTimeout(15000);
    NetProxy::apply(m_nam, req.url());
    // 不打印请求体 / 回包：里面有临时密码
    QNetworkReply *reply = m_nam->post(req, QJsonDocument(body).toJson(QJsonDocument::Compact));
    connect(reply, &QNetworkReply::finished, this, [reply, done, path]() {
        reply->deleteLater();
        const int status = reply->attribute(QNetworkRequest::HttpStatusCodeAttribute).toInt();
        const QJsonObject obj = QJsonDocument::fromJson(reply->readAll()).object();
        if (status != 200) {   // 只记状态和错误码，不记回包（里面可能有临时密码）
            RCLOG << "接口 " << path << " 失败 http=" << status << " " << obj.value("code").toString()
                  << (status == 0 ? QStringLiteral(" ") + reply->errorString() : QString());
        }
        done(status, obj);
    });
}

void RcBackend::pickStun(const QJsonArray &iceServers, std::function<void(QString)> done)
{
    const QStringList servers = rcStunServers(iceServers);
    const qint64 now = QDateTime::currentMSecsSinceEpoch();
    if (!m_stunCache.isEmpty() && now - m_stunCacheAtMs < 10 * 60 * 1000 && servers.contains(m_stunCache)) {
        done(m_stunCache);
        return;
    }
    auto *probe = new RcStunProbe(servers, this);
    connect(probe, &RcStunProbe::finished, this, [this, probe, done](const QString &server) {
        probe->deleteLater();
        if (!server.isEmpty()) {
            m_stunCache = server;
            m_stunCacheAtMs = QDateTime::currentMSecsSinceEpoch();
        } else {
            RCLOG << "后端给的打洞节点一个都没回应，只能局域网直连";
        }
        done(server);
    });
    probe->next();
}

#include "rcbackend.moc"
