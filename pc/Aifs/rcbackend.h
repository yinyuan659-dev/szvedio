#ifndef RCBACKEND_H
#define RCBACKEND_H

#include <QElapsedTimer>
#include <QJsonArray>
#include <QJsonObject>
#include <QObject>
#include <QPointer>
#include <QTimer>
#include <QVariantList>
#include <functional>

#include "rcshared.h"

class QNetworkAccessManager;
class QVideoSink;
class RcPeer;
class RcFileSender;

/**
 * 远程控制：控制端这一侧的总管（QML 里叫 RcBackend，只有 RemoteControlStore.qml 用它）。
 *
 * 管三件事，界面一概不碰：
 *   1. 后端接口 /api/binding/rc/*：绑定 / 解绑 / 已绑定列表、发起连接、结束；
 *   2. 信令：发 /app/rc/signal，收 /topic/pc/{本机设备号}/rc（走现成的 WebSocketClient）；
 *   3. 本机控制别人时的那条 WebRTC 连接（RcPeer Viewer）。
 *
 * Controlling needs the logged-in account (token + its WebSocket), so this follows login / logout.
 * Being controlled moved to RcHostService on 2026-12-12 and does not depend on login.
 *
 * Three ways to connect (the backend decides):
 *   - the target is bound to this account (its ID + its protection password): no password, nobody is asked;
 *   - ID + the target's temporary password: connects directly;
 *   - ID only: the person at the other PC has to accept (waitingConsent).
 *
 * 和 GstPlayer（手机那路实时流）在代码上完全独立，互不调用。界面上两者共用主界面的实时流窗口：
 * 远程连上后那个窗口显示对方的画面（RemoteLiveView.qml），手机那路流停着，断开后恢复——这是界面层
 * （RemoteLiveView + MainPage 的三个小函数）的事，这里不知道也不关心。
 */
class RcBackend : public QObject
{
    Q_OBJECT
    Q_PROPERTY(bool online READ online NOTIFY onlineChanged)                  // logged in and the backend answers
    // 主控（本机去控制别人）：0 空闲 / 1 连接中 / 2 已连上
    Q_PROPERTY(int sessionState READ sessionState NOTIFY sessionChanged)
    // Connecting without a password: waiting for the person at the other PC to accept
    Q_PROPERTY(bool waitingConsent READ waitingConsent NOTIFY sessionChanged)
    // 已连上之后画面断了、正在自动重连（会话还在，不用再输密码）
    Q_PROPERTY(bool reconnecting READ reconnecting NOTIFY sessionChanged)
    Q_PROPERTY(QString peerId READ peerId NOTIFY sessionChanged)
    Q_PROPERTY(QString peerName READ peerName NOTIFY sessionChanged)
    Q_PROPERTY(QString connectError READ connectError NOTIFY connectErrorChanged)   // I18n 词条 key
    Q_PROPERTY(int fps READ fps NOTIFY statsChanged)
    Q_PROPERTY(int videoWidth READ videoWidth NOTIFY statsChanged)
    Q_PROPERTY(int videoHeight READ videoHeight NOTIFY statsChanged)
    Q_PROPERTY(bool relayed READ relayed NOTIFY statsChanged)                       // true = 走中转
    // 网络来回一趟的时间（毫秒），在键鼠通道上自己量的。-1 = 还没量到（对方是不回应的老版本，或者刚连上 / 断着）。
    // 这是网络往返，不是「画面晚多少」：画面延迟 ≈ 它的一半 + 抖动缓冲 + 编解码。界面上标「网络」。
    Q_PROPERTY(int rttMs READ rttMs NOTIFY statsChanged)
    // 画质 / 屏幕（P4）：以被控端回报的为准
    Q_PROPERTY(int quality READ quality NOTIFY viewChanged)                         // 0 流畅 / 1 标准 / 2 高清 / 3 原画
    Q_PROPERTY(int screenIndex READ screenIndex NOTIFY viewChanged)
    Q_PROPERTY(int screenCount READ screenCount NOTIFY viewChanged)
    // 传文件（P4，控制端 → 被控端）
    Q_PROPERTY(bool fileActive READ fileActive NOTIFY fileChanged)
    Q_PROPERTY(QString fileName READ fileName NOTIFY fileChanged)
    Q_PROPERTY(int filePercent READ filePercent NOTIFY fileChanged)
    Q_PROPERTY(int filePending READ filePending NOTIFY fileChanged)                 // 后面还排着几个
    Q_PROPERTY(QString fileNoticeKey READ fileNoticeKey NOTIFY fileChanged)         // 刚结束的那个：I18n 词条 key
    Q_PROPERTY(QString fileNoticeArg READ fileNoticeArg NOTIFY fileChanged)         // 文件名
    // 键鼠控制（P3）：inputAvailable = 和对方的数据通道已打开；inputEnabled = 工具条上的开关
    Q_PROPERTY(bool inputAvailable READ inputAvailable NOTIFY inputChanged)
    Q_PROPERTY(bool inputEnabled READ inputEnabled WRITE setInputEnabled NOTIFY inputChanged)
    // Bound PCs of this account: [{code, name, online, valid}] (valid = false: its protection password or account changed since, bind again)
    Q_PROPERTY(QVariantList bindings READ bindings NOTIFY bindingsChanged)
    Q_PROPERTY(bool bindBusy READ bindBusy NOTIFY bindingsChanged)
    Q_PROPERTY(QString bindError READ bindError NOTIFY bindingsChanged)             // I18n key

public:
    static RcBackend *instance();

    bool online() const { return m_online; }
    int sessionState() const { return m_sessionState; }
    bool waitingConsent() const { return m_waitingConsent; }
    bool reconnecting() const { return m_reconnecting; }
    QString peerId() const { return m_peerId; }
    QString peerName() const { return m_peerName; }
    QString connectError() const { return m_connectError; }
    int fps() const { return m_fps; }
    int videoWidth() const { return m_videoWidth; }
    int videoHeight() const { return m_videoHeight; }
    bool relayed() const { return m_relayed; }
    int rttMs() const { return m_rttMs; }
    int quality() const { return m_quality; }
    int screenIndex() const { return m_screenIndex; }
    int screenCount() const { return m_screenCount; }
    bool fileActive() const;
    QString fileName() const;
    int filePercent() const;
    int filePending() const;
    QString fileNoticeKey() const { return m_fileNoticeKey; }
    QString fileNoticeArg() const { return m_fileNoticeArg; }
    bool inputAvailable() const { return m_inputAvailable; }
    bool inputEnabled() const { return m_inputEnabled; }
    void setInputEnabled(bool enabled);
    QVariantList bindings() const { return m_bindings; }
    bool bindBusy() const { return m_bindBusy; }
    QString bindError() const { return m_bindError; }

    /** 控制端：发一条键鼠事件给对方（RcInputArea 调）。通道没开就丢掉，不排队 */
    void sendInput(const QString &event);
    /** 控制端：鼠标移动。最多约 60 次 / 秒，中间的位置直接丢，只发最新的 */
    void sendMouseMove(double nx, double ny);

    /** 进主界面后调一次：订阅信令、取已绑定列表 */
    Q_INVOKABLE void start();
    /** 退出登录：收掉会话，清空状态 */
    Q_INVOKABLE void shutdown();

    /** password = the other PC's temporary password; empty = it is bound, or ask the person there */
    Q_INVOKABLE void connectTo(const QString &code, const QString &password);
    Q_INVOKABLE void cancelConnect();
    Q_INVOKABLE void disconnectSession();
    Q_INVOKABLE void clearConnectError();
    /** Bind a PC to this account with its ID + its protection password; unbinding needs that password too (not for one that is no longer valid) */
    Q_INVOKABLE void bind(const QString &code, const QString &protectPassword);
    Q_INVOKABLE void unbind(const QString &code, const QString &protectPassword);
    Q_INVOKABLE void refreshBindings();
    Q_INVOKABLE void clearBindError();
    /** 控制端：让对方换画质（0 流畅 / 1 标准 / 2 高清 / 3 原画）、换下一块屏幕 */
    Q_INVOKABLE void setQuality(int quality);
    Q_INVOKABLE void nextScreen();
    /** 控制端：弹系统的选文件框，选中的发给对方；或者直接给一批文件地址（拖进来的） */
    Q_INVOKABLE void pickFiles();
    Q_INVOKABLE void sendFiles(const QVariantList &urls);
    Q_INVOKABLE void cancelFiles();
    Q_INVOKABLE void clearFileNotice();
    /** 对方画面显示到哪（QML VideoOutput 的 videoSink） */
    Q_INVOKABLE void setVideoSink(QObject *sink);

signals:
    void onlineChanged();
    void sessionChanged();
    void connectErrorChanged();
    void statsChanged();
    void inputChanged();
    void viewChanged();
    void fileChanged();
    void bindingsChanged();
    /** 一次控制成功连上（给界面记「最近连接」用） */
    void connected(const QString &peerId, const QString &peerName);
    /** A PC was just bound (the UI clears its form) */
    void bound(const QString &code);

private:
    explicit RcBackend(QObject *parent = nullptr);

    using Reply = std::function<void(int httpStatus, const QJsonObject &body)>;
    void post(const QString &path, QJsonObject body, Reply done);
    void sendSignal(const QString &sessionId, const QString &type, QJsonObject extra = QJsonObject());

    void subscribeAndRegister();
    void postBinding(const QString &action, const QString &code, const QString &protectPassword);
    void applyBindings(const QJsonObject &body);
    void onMessage(const QString &destination, const QJsonObject &msg);
    void routeToPeer(const QJsonObject &msg);

    void startViewer(const QJsonArray &iceServers);
    void stopViewer(bool notifyPeer, const QString &errorKey = QString());
    // 断线重连（P5）：会话不变，只重建两台电脑之间的连接
    void buildViewerPeer(int gen);
    void destroyViewerPeer();
    void viewerMediaUp(int gen);
    void viewerMediaDown(const QString &why, bool askNow);
    void setSessionState(int state);
    void setConnectError(const QString &key);
    void setOnline(bool online);

    QNetworkAccessManager *m_nam = nullptr;
    bool m_started = false;          // 信号只接一次
    bool m_active = false;           // 登录在主界面期间为 true；退出登录后收到的消息一律不理
    bool m_online = false;
    QString m_subscribed;            // 当前订阅的信令频道

    RcPeer *m_viewer = nullptr;
    QString m_viewerSession;
    int m_sessionState = 0;
    bool m_waitingConsent = false;
    int m_connectEpoch = 0;          // 取消 / 重来后，作废上一轮还没回来的请求
    QString m_peerId;
    QString m_peerName;
    QString m_connectError;
    QList<QJsonObject> m_earlySignals;   // connect 的回包还没到，对方的 offer / ice 先到了
    QJsonArray m_viewerIce;
    QString m_viewerStun;
    bool m_viewerReady = false;      // 打洞节点探测完了，可以按对方的 offer 建连接
    int m_viewerGen = 0;             // 当前这条连接对应对方第几次的 offer
    int m_viewerUpGen = -1;          // 已经报过「通了」的那一轮
    bool m_reconnecting = false;
    qint64 m_viewerDownSinceMs = 0;
    QTimer m_viewerRecoverTimer;
    QTimer m_connectTimeout;
    QPointer<QVideoSink> m_sink;
    int m_fps = 0;
    int m_videoWidth = 0;
    int m_videoHeight = 0;

    // 画质 / 屏幕：对方回报的
    int m_quality = 1;
    int m_screenIndex = 0;
    int m_screenCount = 1;
    bool m_relayed = false;

    // 传文件
    void setFileNotice(const QString &key, const QString &arg);
    RcFileSender *m_fileSender = nullptr;
    QString m_fileNoticeKey;
    QString m_fileNoticeArg;
    QTimer m_fileNoticeTimer;

    // 键鼠
    bool m_inputAvailable = false;   // 数据通道已打开
    bool m_inputEnabled = true;      // 工具条开关
    bool m_movePending = false;
    double m_moveX = 0;
    double m_moveY = 0;
    QTimer m_moveTimer;
    void flushMouseMove();

    // 网络来回时间：每 2 秒在键鼠通道上发 {"t":"ping","id":n}，被控端原样回 {"t":"pong","id":n}。
    // webrtcbin 的统计里拿不到稳定的往返时延（被控端那项一直是 0，控制端只有重传时才有），所以自己量。
    // 键鼠通道是可靠有序的：丢包时这个数会偏大。
    static constexpr int kRttSlots = 8;      // 记最近几个 ping 的发出时刻（回得再慢也能对上号）
    void sendRttPing();
    void onRttPong(int id);
    void resetRtt();
    QTimer m_rttTimer;
    QElapsedTimer m_rttClock;
    qint64 m_rttSentAt[kRttSlots] = {};
    int m_rttSeq = 0;                        // 最近发出去的 ping 的编号
    int m_rttAnswered = 0;                   // 最近收到回应的那个的编号
    int m_rttMs = -1;
    int m_rttLogMin = 0;                     // 写日志用：最近一段的最小 / 最大 / 次数
    int m_rttLogMax = 0;
    int m_rttLogCount = 0;

    // Binding
    QVariantList m_bindings;
    bool m_bindBusy = false;
    QString m_bindError;

    QTimer m_pingTimer;
    RcStunPicker m_stun;
};

#endif // RCBACKEND_H
