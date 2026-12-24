#ifndef RCHOSTSERVICE_H
#define RCHOSTSERVICE_H

#include <QJsonArray>
#include <QJsonObject>
#include <QObject>
#include <QTimer>
#include <functional>

#include "rcinput.h"
#include "rcscreens.h"
#include "rcshared.h"

class QNetworkAccessManager;
class RcPeer;
class RcFileReceiver;
class WebSocketClient;

/**
 * Remote control, controlled side ("this PC can be controlled"). QML name: RcHost.
 *
 * Independent of login: it starts with the program (the login page is enough) and keeps running through
 * login / logout. Phoenix already starts with Windows, so the PC stays reachable after a reboot.
 *
 * Identity: pcDeviceId + a device key (hostKey) instead of an account. REST: /api/binding/rc/host/*.
 * Signalling: its own WebSocket connection (clientType=rchost) on /topic/pc/{pcDeviceId}/rc.
 *
 * Who may connect (the backend decides, see RemoteControlService; rules of 2026-12-24):
 *   - a controller that bound this PC with its ID + protection password: connects directly, nobody is asked, and
 *     the "allow" switch does not apply. The protection password belongs to this computer (not to the PC account
 *     logged in on it), has no default and is set here; changing it cuts off everyone who bound this PC;
 *   - ID + this PC's temporary password (6 random digits, shown here, replaced after every use; replacing it by hand
 *     needs the protection password): connects directly;
 *   - ID only: the request arrives with consent=true and the person at this PC has to accept (pending* below)
 *     before anything is captured or sent.
 *   The last two only while "allow" is on (it is on by default).
 *
 * The media connection itself is RcPeer(Host); RcBackend is the controlling side and no longer hosts.
 */
class RcHostService : public QObject
{
    Q_OBJECT
    Q_PROPERTY(bool online READ online NOTIFY onlineChanged)                      // registered and the signalling connection is up
    Q_PROPERTY(QString localId READ localId NOTIFY localChanged)
    Q_PROPERTY(bool allowIncoming READ allowIncoming NOTIFY localChanged)
    Q_PROPERTY(QString tempPassword READ tempPassword NOTIFY localChanged)
    // This PC's protection password: "set" / "unset"; empty = not known yet, or the server is too old to have it
    Q_PROPERTY(QString protect READ protect NOTIFY localChanged)
    Q_PROPERTY(QString errorKey READ errorKey NOTIFY noticeChanged)               // I18n key, cleared after a few seconds
    Q_PROPERTY(bool busy READ busy NOTIFY noticeChanged)
    // Being controlled right now
    Q_PROPERTY(bool incomingActive READ incomingActive NOTIFY incomingChanged)
    Q_PROPERTY(QString incomingPeerId READ incomingPeerId NOTIFY incomingChanged)
    Q_PROPERTY(QString incomingPeerName READ incomingPeerName NOTIFY incomingChanged)
    Q_PROPERTY(int incomingSeconds READ incomingSeconds NOTIFY incomingSecondsChanged)
    // Someone asked to connect without a password: waiting for the person at this PC
    Q_PROPERTY(bool pendingActive READ pendingActive NOTIFY pendingChanged)
    Q_PROPERTY(QString pendingPeerId READ pendingPeerId NOTIFY pendingChanged)
    Q_PROPERTY(QString pendingPeerName READ pendingPeerName NOTIFY pendingChanged)
    Q_PROPERTY(int pendingSeconds READ pendingSeconds NOTIFY pendingSecondsChanged)   // counts down; 0 = declined automatically

public:
    static RcHostService *instance();

    bool online() const { return m_registered && m_wsUp; }
    QString localId() const { return m_localId; }
    bool allowIncoming() const { return m_allow; }
    QString tempPassword() const { return m_tempPassword; }
    QString protect() const { return m_protect; }
    QString errorKey() const { return m_errorKey; }
    bool busy() const { return m_busy; }
    bool incomingActive() const { return !m_hostSession.isEmpty(); }
    QString incomingPeerId() const { return m_incomingPeerId; }
    QString incomingPeerName() const { return m_incomingPeerName; }
    int incomingSeconds() const { return m_incomingSeconds; }
    bool pendingActive() const { return !m_pendingSession.isEmpty(); }
    QString pendingPeerId() const { return m_pendingPeerId; }
    QString pendingPeerName() const { return m_pendingPeerName; }
    int pendingSeconds() const { return m_pendingSeconds; }

    /** Call once when the program starts (no login needed). */
    Q_INVOKABLE void start();
    Q_INVOKABLE void setAllowIncoming(bool allow);
    /** A new temporary password; needs this PC's protection password. */
    Q_INVOKABLE void refreshPassword(const QString &protectPassword);
    /** Set this PC's protection password, or change it (then current is needed). protectSaved() when done, else errorKey. */
    Q_INVOKABLE void setProtectPassword(const QString &current, const QString &next);
    /** The settings panel was opened: fetch the current state. */
    Q_INVOKABLE void refresh();
    Q_INVOKABLE void clearNotice();
    Q_INVOKABLE void acceptPending();
    Q_INVOKABLE void rejectPending();
    Q_INVOKABLE void endIncoming();

signals:
    void onlineChanged();
    void localChanged();
    void noticeChanged();
    void protectSaved();
    void incomingChanged();
    void incomingSecondsChanged();
    void pendingChanged();
    void pendingSecondsChanged();

private:
    explicit RcHostService(QObject *parent = nullptr);

    using Reply = std::function<void(int httpStatus, const QJsonObject &body)>;
    void post(const QString &path, QJsonObject body, Reply done);
    void changeSetting(const QString &path, const QJsonObject &body, std::function<void()> saved = nullptr);
    void sendSignal(const QString &sessionId, const QString &type, QJsonObject extra = QJsonObject());

    void registerSelf(bool sendAllow);
    void applyLocal(const QJsonObject &body);
    void setRegistered(bool registered);
    void connectSignalling();
    void setNotice(const QString &errorKey);
    void onMessage(const QString &destination, const QJsonObject &msg);
    void onRequest(const QJsonObject &msg);
    void clearPending();
    void beginSession(const QJsonObject &request);
    void routeToPeer(const QJsonObject &msg);

    void startHost(const QJsonArray &iceServers);
    void stopHost(bool notifyPeer);
    void buildHostPeer(const QString &why);
    void destroyHostPeer();
    void hostMediaDown(const QString &why, bool rebuildNow);
    void onHostControl(const QString &message);
    void applyHostView(int quality, int screen);
    void sendHostView();

    QNetworkAccessManager *m_nam = nullptr;
    WebSocketClient *m_ws = nullptr;
    bool m_started = false;
    bool m_registered = false;
    bool m_checkStale = true;        // see registerSelf
    bool m_wsUp = false;
    QString m_pc;            // pcDeviceId
    QString m_key;           // device key; never logged
    QString m_subscribed;
    QString m_localId;
    bool m_allow = true;
    QString m_tempPassword;  // never logged
    QString m_protect;
    QString m_errorKey;
    bool m_busy = false;
    QTimer m_noticeTimer;
    QTimer m_retryTimer;     // registration failed: try again
    int m_retryCount = 0;
    QTimer m_helloTimer;     // keeps this PC "online" on the backend
    QTimer m_pingTimer;      // keeps the current session alive

    // Request waiting for consent
    QJsonObject m_pending;
    QString m_pendingSession;
    QString m_pendingPeerId;
    QString m_pendingPeerName;
    int m_pendingSeconds = 0;
    QTimer m_pendingClock;

    // Current session
    RcPeer *m_host = nullptr;
    QString m_hostSession;
    bool m_incomingBound = false;    // the controller is a bound one: turning "allow" off does not end it
    QString m_incomingPeerId;
    QString m_incomingPeerName;
    int m_incomingSeconds = 0;
    QTimer m_incomingClock;
    QJsonArray m_hostIce;            // STUN / TURN of this session (reused when the connection is rebuilt)
    int m_hostGen = 0;               // which build of the connection; carried in offer / ice
    bool m_hostLinkLogged = false;
    bool m_hostEverUp = false;
    qint64 m_hostDownSinceMs = 0;    // media path down since; 0 = up
    qint64 m_hostLastBuildMs = 0;
    QTimer m_hostRecoverTimer;
    int m_hostQuality = 1;
    int m_hostScreen = 0;
    QList<RcScreen> m_hostScreens;
    RcFileReceiver *m_fileReceiver = nullptr;
    RcInput m_injector;
    RcStunPicker m_stun;
};

#endif // RCHOSTSERVICE_H
