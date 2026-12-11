#ifndef RCBACKEND_H
#define RCBACKEND_H

#include <QJsonArray>
#include <QJsonObject>
#include <QObject>
#include <QPointer>
#include <QTimer>
#include <QVariantList>
#include <functional>

#include "rcinput.h"
#include "rcscreens.h"

class QNetworkAccessManager;
class QVideoSink;
class RcPeer;
class RcFileSender;
class RcFileReceiver;

/**
 * 远程控制：C++ 这一侧的总管（QML 里叫 RcBackend，只有 RemoteControlStore.qml 用它）。
 *
 * 管三件事，界面一概不碰：
 *   1. 后端接口 /api/binding/rc/*：本机识别码 + 临时密码 + 「允许」开关、发起连接、结束；
 *   2. 信令：发 /app/rc/signal，收 /topic/pc/{本机设备号}/rc（走现成的 WebSocketClient）；
 *   3. 两条 WebRTC 连接：本机被控时的 Host、本机控制别人时的 Viewer（都是 RcPeer）。
 *
 * 和 GstPlayer / 实时流完全独立：一边在看手机画面，一边被控 / 控制别人，互不影响。
 */
class RcBackend : public QObject
{
    Q_OBJECT
    // 本机（被控端）
    Q_PROPERTY(bool online READ online NOTIFY onlineChanged)                  // 已向后端登记成功
    Q_PROPERTY(QString localId READ localId NOTIFY localChanged)
    Q_PROPERTY(QString tempPassword READ tempPassword NOTIFY localChanged)
    Q_PROPERTY(bool allowIncoming READ allowIncoming NOTIFY localChanged)
    Q_PROPERTY(bool incomingActive READ incomingActive NOTIFY incomingChanged)
    Q_PROPERTY(QString incomingPeerId READ incomingPeerId NOTIFY incomingChanged)
    Q_PROPERTY(QString incomingPeerName READ incomingPeerName NOTIFY incomingChanged)
    Q_PROPERTY(int incomingSeconds READ incomingSeconds NOTIFY incomingSecondsChanged)
    // 主控（本机去控制别人）：0 空闲 / 1 连接中 / 2 已连上
    Q_PROPERTY(int sessionState READ sessionState NOTIFY sessionChanged)
    // 已连上之后画面断了、正在自动重连（会话还在，不用再输密码）
    Q_PROPERTY(bool reconnecting READ reconnecting NOTIFY sessionChanged)
    Q_PROPERTY(QString peerId READ peerId NOTIFY sessionChanged)
    Q_PROPERTY(QString peerName READ peerName NOTIFY sessionChanged)
    Q_PROPERTY(QString connectError READ connectError NOTIFY connectErrorChanged)   // I18n 词条 key
    Q_PROPERTY(int fps READ fps NOTIFY statsChanged)
    Q_PROPERTY(int videoWidth READ videoWidth NOTIFY statsChanged)
    Q_PROPERTY(int videoHeight READ videoHeight NOTIFY statsChanged)
    Q_PROPERTY(bool relayed READ relayed NOTIFY statsChanged)                       // true = 走中转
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

public:
    static RcBackend *instance();

    bool online() const { return m_online; }
    QString localId() const { return m_localId; }
    QString tempPassword() const { return m_tempPassword; }
    bool allowIncoming() const { return m_allow; }
    bool incomingActive() const { return !m_hostSession.isEmpty(); }
    QString incomingPeerId() const { return m_incomingPeerId; }
    QString incomingPeerName() const { return m_incomingPeerName; }
    int incomingSeconds() const { return m_incomingSeconds; }
    int sessionState() const { return m_sessionState; }
    bool reconnecting() const { return m_reconnecting; }
    QString peerId() const { return m_peerId; }
    QString peerName() const { return m_peerName; }
    QString connectError() const { return m_connectError; }
    int fps() const { return m_fps; }
    int videoWidth() const { return m_videoWidth; }
    int videoHeight() const { return m_videoHeight; }
    bool relayed() const { return m_relayed; }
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

    /** 控制端：发一条键鼠事件给对方（RcInputArea 调）。通道没开就丢掉，不排队 */
    void sendInput(const QString &event);
    /** 控制端：鼠标移动。最多约 60 次 / 秒，中间的位置直接丢，只发最新的 */
    void sendMouseMove(double nx, double ny);

    /** 进主界面后调一次：订阅信令、向后端登记。allow = 本地记住的「允许」开关 */
    Q_INVOKABLE void start(bool allow);
    /** 退出登录：收掉所有会话，清空状态 */
    Q_INVOKABLE void shutdown();

    Q_INVOKABLE void setAllowIncoming(bool allow);
    Q_INVOKABLE void refreshPassword();
    Q_INVOKABLE void endIncoming();

    Q_INVOKABLE void connectTo(const QString &code, const QString &password);
    Q_INVOKABLE void cancelConnect();
    Q_INVOKABLE void disconnectSession();
    Q_INVOKABLE void clearConnectError();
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
    void localChanged();
    void incomingChanged();
    void incomingSecondsChanged();
    void sessionChanged();
    void connectErrorChanged();
    void statsChanged();
    void inputChanged();
    void viewChanged();
    void fileChanged();
    /** 一次控制成功连上（给界面记「最近连接」用） */
    void connected(const QString &peerId, const QString &peerName);

private:
    explicit RcBackend(QObject *parent = nullptr);

    using Reply = std::function<void(int httpStatus, const QJsonObject &body)>;
    void post(const QString &path, QJsonObject body, Reply done);
    void sendSignal(const QString &sessionId, const QString &type, QJsonObject extra = QJsonObject());

    void subscribeAndRegister();
    void registerSelf(bool sendAllow);
    void applyLocal(const QJsonObject &body);
    void onMessage(const QString &destination, const QJsonObject &msg);
    void onRequest(const QJsonObject &msg);
    void routeToPeer(const QJsonObject &msg);

    void startHost(const QString &sessionId, const QJsonArray &iceServers);
    void stopHost(bool notifyPeer);
    void startViewer(const QJsonArray &iceServers);
    void stopViewer(bool notifyPeer, const QString &errorKey = QString());
    // 断线重连（P5）：会话不变，只重建两台电脑之间的连接
    void buildHostPeer(const QString &why);
    void destroyHostPeer();
    void hostMediaDown(const QString &why, bool rebuildNow);
    void buildViewerPeer(int gen);
    void destroyViewerPeer();
    void viewerMediaUp(int gen);
    void viewerMediaDown(const QString &why, bool askNow);
    void setSessionState(int state);
    void setConnectError(const QString &key);
    void setOnline(bool online);

    /** 挨个试 iceServers 里的 STUN，第一个有回应的给 done（都不通给空串） */
    void pickStun(const QJsonArray &iceServers, std::function<void(QString)> done);

    QNetworkAccessManager *m_nam = nullptr;
    bool m_started = false;          // 信号只接一次
    bool m_active = false;           // 登录在主界面期间为 true；退出登录后收到的消息一律不理
    bool m_online = false;
    bool m_allow = false;
    QString m_localId;
    QString m_tempPassword;
    QString m_subscribed;            // 当前订阅的信令频道

    // 被控
    RcPeer *m_host = nullptr;
    QString m_hostSession;
    QString m_incomingPeerId;
    QString m_incomingPeerName;
    int m_incomingSeconds = 0;
    QTimer m_incomingClock;
    QJsonArray m_hostIce;            // 这次会话的打洞 / 中转节点（重连时还用它）
    int m_hostGen = 0;               // 第几次建连接；带在 offer / ice 里
    bool m_hostLinkLogged = false;
    bool m_hostEverUp = false;       // 这次被控有没有连通过
    qint64 m_hostDownSinceMs = 0;    // 画面这条路从什么时候断的；0 = 没断
    qint64 m_hostLastBuildMs = 0;
    QTimer m_hostRecoverTimer;

    // 主控
    RcPeer *m_viewer = nullptr;
    QString m_viewerSession;
    int m_sessionState = 0;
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

    // 画质 / 屏幕
    void onHostControl(const QString &message);          // 被控端：控制端发来的键鼠事件 / 换画质 / 换屏幕
    void applyHostView(int quality, int screen);
    void sendHostView();
    int m_hostQuality = 1;           // 被控端：当前档位
    int m_hostScreen = 0;            // 被控端：当前采集第几块屏（rcScreens() 的下标）
    QList<RcScreen> m_hostScreens;
    int m_quality = 1;               // 控制端：对方回报的
    int m_screenIndex = 0;
    int m_screenCount = 1;
    bool m_relayed = false;

    // 传文件
    void setFileNotice(const QString &key, const QString &arg);
    RcFileSender *m_fileSender = nullptr;       // 控制端
    RcFileReceiver *m_fileReceiver = nullptr;   // 被控端
    QString m_fileNoticeKey;
    QString m_fileNoticeArg;
    QTimer m_fileNoticeTimer;

    // 键鼠
    RcInput m_injector;              // 被控端：注入本机
    bool m_inputAvailable = false;   // 控制端：数据通道已打开
    bool m_inputEnabled = true;      // 控制端：工具条开关
    bool m_movePending = false;
    double m_moveX = 0;
    double m_moveY = 0;
    QTimer m_moveTimer;
    void flushMouseMove();

    QTimer m_pingTimer;
    QString m_stunCache;
    qint64 m_stunCacheAtMs = 0;
};

#endif // RCBACKEND_H
