#include "rcshared.h"

#include "rcice.h"
#include "rclog.h"

#include <QDateTime>
#include <QHostAddress>
#include <QHostInfo>
#include <QRandomGenerator>
#include <QTimer>
#include <QUdpSocket>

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

void RcStunPicker::pick(const QJsonArray &iceServers, std::function<void(QString)> done)
{
    const QStringList servers = rcStunServers(iceServers);
    const qint64 now = QDateTime::currentMSecsSinceEpoch();
    if (!m_cache.isEmpty() && now - m_cacheAtMs < 10 * 60 * 1000 && servers.contains(m_cache)) {
        done(m_cache);
        return;
    }
    auto *probe = new RcStunProbe(servers, this);
    connect(probe, &RcStunProbe::finished, this, [this, probe, done](const QString &server) {
        probe->deleteLater();
        if (!server.isEmpty()) {
            m_cache = server;
            m_cacheAtMs = QDateTime::currentMSecsSinceEpoch();
        } else {
            RCLOG << "后端给的打洞节点一个都没回应，只能局域网直连";
        }
        done(server);
    });
    probe->next();
}

#include "rcshared.moc"
