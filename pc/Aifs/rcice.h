#ifndef RCICE_H
#define RCICE_H

#include <QJsonArray>
#include <QJsonObject>
#include <QStringList>
#include <QUrl>

// 远程控制：把后端下发的 iceServers（标准 WebRTC 格式：[{urls: [...], username?, credential?}]）
// 拆成 RcPeer 要的形式。只有头文件，方便回环自测直接用。

/** 打洞节点："host:port" */
inline QStringList rcStunServers(const QJsonArray &iceServers)
{
    QStringList out;
    for (const QJsonValue &v : iceServers) {
        const QJsonArray urls = v.toObject().value("urls").toArray();
        for (const QJsonValue &u : urls) {
            const QString s = u.toString();
            if (s.startsWith(QLatin1String("stun:"))) out << s.mid(5);
        }
    }
    return out;
}

/**
 * 中转节点 → webrtcbin 的 add-turn-server 要的地址：turn://用户名:密码@host:port?transport=udp。
 * 用户名、密码做百分号编码（临时账号的用户名里有冒号，密码是 base64，里面有 + / =）。
 * 返回值里带账号密码，**不要写日志**；日志用 rcTurnHosts()。
 */
inline QStringList rcTurnUris(const QJsonArray &iceServers)
{
    QStringList out;
    for (const QJsonValue &v : iceServers) {
        const QJsonObject o = v.toObject();
        const QString user = o.value("username").toString(), cred = o.value("credential").toString();
        if (user.isEmpty() || cred.isEmpty()) continue;
        const QJsonArray urls = o.value("urls").toArray();
        for (const QJsonValue &u : urls) {
            const QString s = u.toString();
            const QString scheme = s.startsWith(QLatin1String("turns:")) ? QStringLiteral("turns")
                                 : s.startsWith(QLatin1String("turn:")) ? QStringLiteral("turn") : QString();
            if (scheme.isEmpty()) continue;
            out << QStringLiteral("%1://%2:%3@%4").arg(scheme, QString::fromLatin1(QUrl::toPercentEncoding(user)),
                                                      QString::fromLatin1(QUrl::toPercentEncoding(cred)), s.mid(scheme.length() + 1));
        }
    }
    return out;
}

/**
 * 同 rcTurnUris，但 udpOkServer（"host:port"，刚用 UDP 探测通了的那个打洞地址）所在的节点只留 UDP 的中转地址。
 * 原因：同一个节点的 UDP、TCP 两种中转地址，两种都申请得到，但只会留下先回来的那个（12-11 实测 + 节点日志：
 * 每轮只剩一条，剩哪条不固定）。剩下 TCP 的话画面要过 TCP，大关键帧到得晚，控制端就是黑底残影。
 * 那个节点 UDP 既然通，就只要 UDP 的；UDP 探测不通的节点两种都留着（那种网络只有 TCP 能救）。
 * 返回值里带账号密码，**不要写日志**。
 */
inline QStringList rcTurnUrisPreferUdp(const QJsonArray &iceServers, const QString &udpOkServer)
{
    QStringList out;
    const QStringList all = rcTurnUris(iceServers);
    for (const QString &uri : all) {
        // turn://用户名:密码@host:port?transport=tcp（用户名、密码已做百分号编码，里面不会有 @ 和 ?）
        const QString hostPort = uri.section(QLatin1Char('@'), -1).section(QLatin1Char('?'), 0, 0);
        if (!udpOkServer.isEmpty() && hostPort == udpOkServer && uri.endsWith(QLatin1String("transport=tcp"))) continue;
        out << uri;
    }
    return out;
}

/** 中转节点的地址（不带账号），给日志看 */
inline QStringList rcTurnHosts(const QJsonArray &iceServers)
{
    QStringList out;
    for (const QJsonValue &v : iceServers) {
        const QJsonArray urls = v.toObject().value("urls").toArray();
        for (const QJsonValue &u : urls) {
            const QString s = u.toString();
            if (s.startsWith(QLatin1String("turn:"))) out << s.mid(5);
            else if (s.startsWith(QLatin1String("turns:"))) out << s.mid(6);
        }
    }
    return out;
}

#endif // RCICE_H
