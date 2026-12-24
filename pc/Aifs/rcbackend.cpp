#include "rcbackend.h"

#include "httpclient.h"
#include "netproxy.h"
#include "rcpeer.h"
#include "websocketclient.h"
#include "rcfile.h"
#include "rcframesource.h"
#include "rcice.h"
#include "rcinput.h"
#include "rclog.h"
#include "rcshared.h"

#include <QDateTime>
#include <QDebug>
#include <QGuiApplication>
#include <QJsonDocument>
#include <QNetworkAccessManager>
#include <QNetworkReply>
#include <QNetworkRequest>
#include <QVideoFrame>
#include <QVideoSink>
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

// Waiting for the other side to appear: it answers by itself, unless a person there has to accept first
const int kConnectTimeoutMs = 25000;
const int kConsentTimeoutMs = 45000;

QString jsonLine(const QJsonObject &o) { return rcJsonLine(o); }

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
        {"RC_NO_HOST", "rc.err_no_host"}, {"RC_SEC_NONE", "rc.err_sec_none"}, {"RC_SEC_OFF", "rc.err_sec_off"},
        {"RC_SEC_FORMAT", "rc.err_sec_format"}, {"RC_SEC_BAD", "rc.err_sec_bad"}, {"RC_SEC_LOCKED", "rc.err_sec_locked"},
    };
    if (map.contains(code)) return map.value(code);
    if (httpStatus == 0 || httpStatus == 404 || httpStatus >= 500) return QStringLiteral("rc.err_server");
    return QStringLiteral("rc.err_failed");
}

} // namespace

RcBackend *RcBackend::instance()
{
    static RcBackend inst;
    return &inst;
}

RcBackend::RcBackend(QObject *parent)
    : QObject(parent), m_nam(new QNetworkAccessManager(this))
{
    // 会话保活：后端 60 秒没收到一边的 ping 就判这边掉线
    m_pingTimer.setInterval(20000);
    connect(&m_pingTimer, &QTimer::timeout, this, [this]() {
        if (!m_viewerSession.isEmpty()) sendSignal(m_viewerSession, QStringLiteral("ping"));
        else m_pingTimer.stop();
    });
    // 鼠标移动限速：16ms 内的多次移动只发最后一个位置
    m_moveTimer.setInterval(16);
    connect(&m_moveTimer, &QTimer::timeout, this, [this]() {
        if (m_movePending) flushMouseMove();
        else m_moveTimer.stop();
    });
    // 网络来回时间：键鼠通道开着时每 2 秒量一次
    m_rttClock.start();
    m_rttTimer.setInterval(2000);
    connect(&m_rttTimer, &QTimer::timeout, this, &RcBackend::sendRttPing);
    // 断线恢复（见 viewerMediaDown）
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
    m_connectTimeout.setInterval(kConnectTimeoutMs);
    connect(&m_connectTimeout, &QTimer::timeout, this, [this]() {
        if (m_sessionState != StateConnecting) return;
        // Asked, and nobody at the other PC answered in time
        stopViewer(true, m_waitingConsent ? QStringLiteral("rc.err_no_answer") : QStringLiteral("rc.err_timeout"));
    });
}

// ==================== 生命周期 ====================

// The controlling side follows the login (it uses the account's token and connection).
// Being controlled is RcHostService and does not depend on login.
void RcBackend::start()
{
    m_active = true;
    RCLOG << "远程控制（控制端）启动，本机设备号尾号 " << HttpClient::instance()->pcDeviceId().right(6);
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
    if (ws->isConnected()) subscribeAndRegister();
}

void RcBackend::shutdown()
{
    if (!m_active) return;
    RCLOG << "远程控制（控制端）关闭（退出登录）";
    stopViewer(true);
    m_active = false;
    if (!m_subscribed.isEmpty()) {
        WebSocketClient::instance()->unsubscribe(m_subscribed);
        m_subscribed.clear();
    }
    m_connectError.clear();
    emit connectErrorChanged();
    m_bindings.clear();
    m_bindError.clear();
    m_bindBusy = false;
    emit bindingsChanged();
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
    refreshBindings();
    if (m_reconnecting && !m_viewerSession.isEmpty()) sendSignal(m_viewerSession, QStringLiteral("restart"));
}

void RcBackend::setOnline(bool online)
{
    if (m_online == online) return;
    m_online = online;
    emit onlineChanged();
}

// ==================== 主控（控制别人） ====================

void RcBackend::connectTo(const QString &codeInput, const QString &passwordInput)
{
    if (m_sessionState != StateIdle) return;
    const QString code = digitsOf(codeInput);
    // The other PC's temporary password, 6 digits (shown there in groups: spaces are dropped). Empty = the backend
    // lets a bound controller straight in and asks the person there for anyone else.
    const QString password = digitsOf(passwordInput);
    if (code.length() != 9) { setConnectError(QStringLiteral("rc.err_id_format")); return; }
    if (!password.isEmpty() && password.length() != 6) { setConnectError(QStringLiteral("rc.err_pw_format")); return; }
    if (!m_active || !m_online) { setConnectError(QStringLiteral("rc.err_server")); return; }

    setConnectError(QString());
    RCLOG << "发起连接 → " << code << (password.isEmpty() ? "（没填密码：绑定过就直接连，否则请对方同意）" : "（临时密码）");
    m_waitingConsent = false;
    m_connectTimeout.setInterval(kConnectTimeoutMs);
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
        if (obj.value("consent").toBool()) {
            // The person at the other PC has 30 s to accept; wait a little longer than that
            m_waitingConsent = true;
            m_connectTimeout.start(kConsentTimeoutMs);
            RCLOG << "等对方点同意…";
        }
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
    m_stun.pick(iceServers, [this, sid](const QString &stun) {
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
    m_viewer->setFrameTap([](GstSample *sample) { RcFrameSource::instance()->pushSample(sample); });   // 截图 / 慢放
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
        resetRtt();
        if (open) {
            sendRttPing();
            m_rttTimer.start();
        } else {
            m_rttTimer.stop();
        }
    });
    // 被控端发来的：pong = 回应量网络来回时间的 ping；view = 现在是哪一档画质、第几块屏、一共几块
    connect(m_viewer, &RcPeer::dataMessage, this, [this](const QString &message) {
        if (message.size() > 256) return;
        const QJsonObject o = QJsonDocument::fromJson(message.toUtf8()).object();
        const QString t = o.value("t").toString();
        if (t == QLatin1String("pong")) { onRttPong(o.value("id").toInt()); return; }
        if (t != QLatin1String("view")) return;
        m_quality = qBound(0, o.value("q").toInt(1), kRcTierCount - 1);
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
    m_rttTimer.stop();
    resetRtt();
}

// ==================== 网络来回时间 ====================

void RcBackend::sendRttPing()
{
    if (!m_viewer || !m_inputAvailable) { m_rttTimer.stop(); return; }
    // 连着 3 个（6 秒）没回应：不再挂着旧数。对方是不认 ping 的老版本时一直走这里，界面显示「--」
    if (m_rttSeq - m_rttAnswered >= 3 && m_rttMs >= 0) {
        m_rttMs = -1;
        emit statsChanged();
    }
    ++m_rttSeq;
    m_rttSentAt[m_rttSeq % kRttSlots] = m_rttClock.elapsed();
    m_viewer->sendData(QStringLiteral("{\"t\":\"ping\",\"id\":%1}").arg(m_rttSeq));
}

void RcBackend::onRttPong(int id)
{
    // 只认还记着发出时刻的、比上一个回应新的（重连前那条连接上的、重复的都不算）
    if (id <= m_rttAnswered || id > m_rttSeq || id <= m_rttSeq - kRttSlots) return;
    m_rttAnswered = id;
    const int ms = int(qBound(qint64(0), m_rttClock.elapsed() - m_rttSentAt[id % kRttSlots], qint64(60000)));
    if (m_rttLogCount == 0) { m_rttLogMin = ms; m_rttLogMax = ms; }
    m_rttLogMin = qMin(m_rttLogMin, ms);
    m_rttLogMax = qMax(m_rttLogMax, ms);
    if (++m_rttLogCount >= 30) {   // 约一分钟一行，排查「卡」的时候能对上当时的网络
        RCLOG << "网络来回时间：最近 " << m_rttLogCount << " 次 最小 " << m_rttLogMin << " / 最大 " << m_rttLogMax << " ms"
              << (m_relayed ? "（中转）" : "（直连）");
        m_rttLogCount = 0;
    }
    if (m_rttMs != ms) {
        m_rttMs = ms;
        emit statsChanged();
    }
}

// 换了一条连接 / 键鼠通道关了：之前发的都不作数
void RcBackend::resetRtt()
{
    m_rttAnswered = m_rttSeq;
    m_rttLogCount = 0;
    if (m_rttMs != -1) {
        m_rttMs = -1;
        emit statsChanged();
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
    // 会话结束：把最后一帧清掉，下次连别人时不该先看到上一台的桌面。
    // （断线重连不走这里，画面停在最后一帧。）
    if (m_sink) m_sink->setVideoFrame(QVideoFrame());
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
    m_waitingConsent = false;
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
    setSessionState(StateIdle);            // 界面在这一步清掉截图慢放、把帧源换回手机
    if (had) RcFrameSource::instance()->endSession();   // 所以帧库放在它后面收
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

// 控制端：界面先跟着变，被控端回报后再以回报为准
void RcBackend::setQuality(int quality)
{
    if (!m_viewer || quality < 0 || quality >= kRcTierCount || quality == m_quality) return;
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
    // This PC's controlled side (RcHostService) listens on the same channel with its own connection:
    // requests to control this PC and anything about a session where this PC is the host are not for us.
    if (type == QLatin1String("request") || type == QLatin1String("answer")) return;
    const bool ours = !sid.isEmpty() && sid == m_viewerSession;
    if (type != QLatin1String("ice") && (ours || m_sessionState == StateConnecting)) {
        RCLOG << "收信令 " << type << " session=" << sid.left(8)
              << (msg.contains("reason") ? QStringLiteral(" reason=") + msg.value("reason").toString() : QString());
    }
    if (type == QLatin1String("offer") || type == QLatin1String("ice")) {
        if (msg.contains("from") && msg.value("from").toString() != QLatin1String("host")) return;
        routeToPeer(msg);
    } else if (type == QLatin1String("bye")) {
        const QString reason = msg.value("reason").toString();
        if (ours) {
            // 原因已在上面「收信令」那行里
            QString key = QStringLiteral("rc.err_peer_ended");
            if (reason == QLatin1String("host_disabled")) key = QStringLiteral("rc.err_disabled");
            else if (reason == QLatin1String("rejected")) key = QStringLiteral("rc.err_rejected");
            else if (reason == QLatin1String("host_busy")) key = QStringLiteral("rc.err_busy");
            else if (reason == QLatin1String("no_answer")) key = QStringLiteral("rc.err_no_answer");
            else if (reason == QLatin1String("peer_lost") || reason == QLatin1String("expired")) key = QStringLiteral("rc.err_lost");
            else if (reason == QLatin1String("replaced")) key.clear();
            stopViewer(false, key);
        }
    }
}

void RcBackend::routeToPeer(const QJsonObject &msg)
{
    const QString sid = msg.value("sessionId").toString();
    const QString type = msg.value("type").toString();
    const int gen = msg.value("gen").toInt(1);

    if (!sid.isEmpty() && sid == m_viewerSession) {
        if (!m_viewerReady) {   // 打洞节点还在探测，先攒着
            if (m_earlySignals.size() < 200) m_earlySignals.append(msg);
            return;
        }
        if (type == QLatin1String("offer")) {
            if (m_waitingConsent) {   // the other side accepted (or did not need asking): back to the normal timeout
                m_waitingConsent = false;
                if (m_sessionState == StateConnecting) m_connectTimeout.start(kConnectTimeoutMs);
                emit sessionChanged();
            }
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
    // 不打印请求体 / 回包：里面有临时密码、保护密码
    QNetworkReply *reply = m_nam->post(req, QJsonDocument(body).toJson(QJsonDocument::Compact));
    connect(reply, &QNetworkReply::finished, this, [reply, done, path]() {
        reply->deleteLater();
        const int status = reply->attribute(QNetworkRequest::HttpStatusCodeAttribute).toInt();
        const QJsonObject obj = QJsonDocument::fromJson(reply->readAll()).object();
        if (status != 200) {   // 只记状态和错误码，不记回包
            RCLOG << "接口 " << path << " 失败 http=" << status << " " << obj.value("code").toString()
                  << (status == 0 ? QStringLiteral(" ") + reply->errorString() : QString());
        }
        done(status, obj);
    });
}

// ==================== Binding ====================
// A bound PC (its ID + its protection password, checked by the backend) connects with no password and is not asked.
// The binding belongs to the logged-in account; it stops working when that PC's protection password or account changes.

void RcBackend::applyBindings(const QJsonObject &obj)
{
    QVariantList list;
    const QJsonArray rows = obj.value("list").toArray();
    for (const QJsonValue &v : rows) {
        const QJsonObject o = v.toObject();
        list.append(QVariantMap{ {"code", o.value("code").toString()}, {"name", o.value("name").toString()},
                                 {"online", o.value("online").toBool()}, {"valid", o.value("valid").toBool()} });
    }
    m_bindings = list;
    emit bindingsChanged();
}

void RcBackend::refreshBindings()
{
    if (!m_active) return;
    post(QStringLiteral("/api/binding/rc/bindings"), QJsonObject(), [this](int status, const QJsonObject &obj) {
        if (!m_active) return;
        if (status != 200 || !obj.contains("list")) {
            RCLOG << "取绑定列表失败 http=" << status << " " << obj.value("code").toString();
            setOnline(false);
            return;
        }
        if (!m_online) RCLOG << "控制端已就绪，已绑定 " << obj.value("list").toArray().size() << " 台";
        setOnline(true);
        applyBindings(obj);
    });
}

void RcBackend::bind(const QString &codeInput, const QString &protectPassword)
{
    const int n = protectPassword.trimmed().length();
    if (digitsOf(codeInput).length() == 9 && (n < 4 || n > 20)) {
        m_bindError = QStringLiteral("rc.err_sec_format");
        emit bindingsChanged();
        return;
    }
    postBinding(QStringLiteral("bind"), codeInput, protectPassword);
}

void RcBackend::unbind(const QString &codeInput, const QString &protectPassword)
{
    postBinding(QStringLiteral("unbind"), codeInput, protectPassword);
}

void RcBackend::postBinding(const QString &action, const QString &codeInput, const QString &protectPassword)
{
    if (m_bindBusy) return;
    const QString code = digitsOf(codeInput);
    if (code.length() != 9 || !m_active) {
        m_bindError = m_active ? QStringLiteral("rc.err_id_format") : QStringLiteral("rc.err_server");
        emit bindingsChanged();
        return;
    }
    m_bindBusy = true;
    m_bindError.clear();
    emit bindingsChanged();
    RCLOG << action << " → " << code;
    post(QStringLiteral("/api/binding/rc/") + action, QJsonObject{{"code", code}, {"security", protectPassword.trimmed()}},
         [this, action, code](int status, const QJsonObject &obj) {
        if (!m_active) return;   // logged out meanwhile: shutdown() already reset this
        m_bindBusy = false;
        if (status != 200) {
            RCLOG << action << " 失败 http=" << status << " " << obj.value("code").toString();
            m_bindError = errorKeyFor(status, obj.value("code").toString());
            emit bindingsChanged();
            return;
        }
        RCLOG << action << " 成功 " << code;
        if (action == QLatin1String("unbind")) {
            applyBindings(obj);   // the reply is the new list
            return;
        }
        emit bindingsChanged();
        emit bound(code);
        refreshBindings();
    });
}

void RcBackend::clearBindError()
{
    if (m_bindError.isEmpty()) return;
    m_bindError.clear();
    emit bindingsChanged();
}
