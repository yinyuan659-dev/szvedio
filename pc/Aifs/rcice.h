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
