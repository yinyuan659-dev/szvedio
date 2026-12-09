#include "rcfile.h"

#include "rclog.h"
#include "rcpeer.h"

#include <QDir>
#include <QFileInfo>
#include <QJsonDocument>
#include <QJsonObject>
#include <QStorageInfo>

namespace {

constexpr int kChunk = 16 * 1024;                      // 一块的大小（数据通道单条消息的安全上限内）
constexpr quint64 kMaxBuffered = 1024 * 1024;          // 通道里积压超过 1MB 就先不塞了
constexpr int kChunksPerTick = 64;

QString line(const QJsonObject &o)
{
    return QString::fromUtf8(QJsonDocument(o).toJson(QJsonDocument::Compact));
}

} // namespace

// ==================== 被控端：收 ====================

RcFileReceiver::RcFileReceiver(const QString &dir, QObject *parent)
    : QObject(parent), m_dir(dir)
{
}

RcFileReceiver::~RcFileReceiver()
{
    abort();
}

QString RcFileReceiver::safeName(const QString &name)
{
    // 只要最后一段（对方发来 ..\..\x 或 C:\x 也只剩 x），再去掉 Windows 文件名里不许出现的字符
    QString n = name;
    n.replace(QLatin1Char('\\'), QLatin1Char('/'));
    n = n.section(QLatin1Char('/'), -1);
    QString out;
    for (const QChar c : n) {
        if (c.unicode() < 0x20 || QStringLiteral("<>:\"/\\|?*").contains(c)) continue;
        out += c;
    }
    while (out.endsWith(QLatin1Char('.')) || out.endsWith(QLatin1Char(' '))) out.chop(1);
    out = out.trimmed();
    if (out.isEmpty() || out == QLatin1String(".") || out == QLatin1String("..")) return QString();
    if (out.length() > 200) {
        const QString ext = QFileInfo(out).suffix().left(20);
        out = out.left(200 - ext.length() - 1) + (ext.isEmpty() ? QString() : QLatin1Char('.') + ext);
    }
    // CON、NUL、COM1 这类设备名（带不带扩展名都不行）
    static const QStringList reserved = {"CON", "PRN", "AUX", "NUL", "COM1", "COM2", "COM3", "COM4", "COM5", "COM6", "COM7",
                                         "COM8", "COM9", "LPT1", "LPT2", "LPT3", "LPT4", "LPT5", "LPT6", "LPT7", "LPT8", "LPT9"};
    if (reserved.contains(out.section(QLatin1Char('.'), 0, 0).toUpper())) out.prepend(QLatin1Char('_'));
    return out;
}

QString RcFileReceiver::uniquePath(const QString &name) const
{
    const QFileInfo fi(name);
    const QString base = fi.completeBaseName(), ext = fi.suffix().isEmpty() ? QString() : QLatin1Char('.') + fi.suffix();
    QString path = m_dir + QLatin1Char('/') + name;
    for (int i = 1; QFile::exists(path) && i < 10000; ++i) {
        path = QStringLiteral("%1/%2 (%3)%4").arg(m_dir, base).arg(i).arg(ext);
    }
    return path;
}

void RcFileReceiver::handleText(const QString &json)
{
    if (json.size() > 2048) return;
    const QJsonObject o = QJsonDocument::fromJson(json.toUtf8()).object();
    const QString t = o.value("t").toString();
    const int id = o.value("id").toInt(-1);

    if (t == QLatin1String("fs")) {
        if (m_id >= 0) abort();   // 上一个没收完对方就开了新的：丢掉上一个
        m_id = id;
        m_name = safeName(o.value("name").toString());
        m_size = qint64(o.value("size").toDouble(-1));
        m_received = 0;
        if (id < 0 || m_name.isEmpty()) { fail(QStringLiteral("name")); return; }
        if (m_size < 0 || m_size > kMaxSize) { fail(QStringLiteral("size")); return; }
        if (!QDir().mkpath(m_dir)) { fail(QStringLiteral("io")); return; }
        if (QStorageInfo(m_dir).bytesAvailable() < m_size + 200LL * 1024 * 1024) { fail(QStringLiteral("space")); return; }
        m_file.setFileName(uniquePath(m_name + QStringLiteral(".part")));
        if (!m_file.open(QIODevice::WriteOnly | QIODevice::Truncate)) { fail(QStringLiteral("io")); return; }
        RCLOG << "收文件开始 " << m_name << " " << m_size << " 字节";
    } else if (t == QLatin1String("fe")) {
        if (id != m_id || m_id < 0 || !m_file.isOpen()) return;
        if (m_received != m_size) { fail(QStringLiteral("mismatch")); return; }
        m_file.close();
        const QString finalPath = uniquePath(m_name);
        if (!QFile::rename(m_file.fileName(), finalPath)) { fail(QStringLiteral("io")); return; }
        const QString saved = QFileInfo(finalPath).fileName();
        RCLOG << "收文件完成 " << saved << " " << m_size << " 字节 → " << QDir::toNativeSeparators(m_dir);
        emit reply(line({ {"t", "fa"}, {"id", m_id}, {"ok", 1}, {"name", saved} }));
        m_id = -1;
    } else if (t == QLatin1String("fc")) {
        if (id == m_id && m_id >= 0) {
            RCLOG << "收文件：对方取消 " << m_name;
            abort();
        }
    }
}

void RcFileReceiver::handleData(const QByteArray &chunk)
{
    if (m_id < 0 || !m_file.isOpen()) return;   // 没有在收的文件（比如刚失败过）：丢
    if (m_received + chunk.size() > m_size) { fail(QStringLiteral("mismatch")); return; }
    if (m_file.write(chunk) != chunk.size()) { fail(QStringLiteral("io")); return; }
    m_received += chunk.size();
}

void RcFileReceiver::fail(const QString &err)
{
    RCLOG << "收文件失败 " << m_name << " 原因=" << err << " 已收 " << m_received << "/" << m_size;
    const int id = m_id;
    abort();
    emit reply(line({ {"t", "fa"}, {"id", id}, {"ok", 0}, {"err", err} }));
}

void RcFileReceiver::abort()
{
    if (m_file.isOpen()) {
        m_file.close();
        m_file.remove();
    }
    m_id = -1;
}

// ==================== 控制端：发 ====================

RcFileSender::RcFileSender(RcPeer *peer, QObject *parent)
    : QObject(parent), m_peer(peer)
{
    m_pumpTimer.setInterval(5);
    connect(&m_pumpTimer, &QTimer::timeout, this, &RcFileSender::pump);
    m_ackTimer.setSingleShot(true);
    m_ackTimer.setInterval(60000);
    connect(&m_ackTimer, &QTimer::timeout, this, [this]() {
        if (m_waitingAck) finishCurrent(QString(), QStringLiteral("rc.file_err_timeout"));
    });
}

void RcFileSender::enqueue(const QStringList &paths)
{
    for (const QString &p : paths) {
        const QFileInfo fi(p);
        if (fi.isFile()) m_queue.append(fi.absoluteFilePath());
        else RCLOG << "发文件：跳过（不是文件）" << fi.fileName();
    }
    if (!active()) startNext();
    else emit changed();
}

void RcFileSender::startNext()
{
    while (!m_queue.isEmpty()) {
        const QString path = m_queue.takeFirst();
        const QFileInfo fi(path);
        m_name = fi.fileName();
        m_size = fi.size();
        m_sent = 0;
        m_lastPercent = -1;
        m_waitingAck = false;
        if (!m_peer || !m_peer->fileChannelOpen()) {
            emit finished(m_name, QString(), QStringLiteral("rc.file_err_channel"));
            continue;
        }
        if (m_size > RcFileReceiver::kMaxSize) {
            emit finished(m_name, QString(), QStringLiteral("rc.file_err_size"));
            continue;
        }
        m_file.setFileName(path);
        if (!m_file.open(QIODevice::ReadOnly)) {
            RCLOG << "发文件：打不开 " << m_name << " " << m_file.errorString();
            emit finished(m_name, QString(), QStringLiteral("rc.file_err_open"));
            continue;
        }
        m_id = m_nextId++;
        RCLOG << "发文件开始 " << m_name << " " << m_size << " 字节（后面还排着 " << m_queue.size() << " 个）";
        m_peer->sendFileText(line({ {"t", "fs"}, {"id", m_id}, {"name", m_name}, {"size", double(m_size)} }));
        m_pumpTimer.start();
        emit changed();
        return;
    }
    m_id = -1;
    m_name.clear();
    m_size = m_sent = 0;
    emit changed();
}

void RcFileSender::pump()
{
    if (m_id < 0 || m_waitingAck) { m_pumpTimer.stop(); return; }
    if (!m_peer || !m_peer->fileChannelOpen()) {
        finishCurrent(QString(), QStringLiteral("rc.file_err_channel"));
        return;
    }
    for (int i = 0; i < kChunksPerTick; ++i) {
        if (m_peer->fileBufferedAmount() > kMaxBuffered) break;
        const QByteArray chunk = m_file.read(kChunk);
        if (chunk.isEmpty()) {
            if (m_sent != m_size) {   // 发的过程中文件被改短了 / 读出错
                m_peer->sendFileText(line({ {"t", "fc"}, {"id", m_id} }));
                finishCurrent(QString(), QStringLiteral("rc.file_err_open"));
                return;
            }
            m_peer->sendFileText(line({ {"t", "fe"}, {"id", m_id} }));
            m_waitingAck = true;
            m_pumpTimer.stop();
            m_ackTimer.start();
            break;
        }
        m_peer->sendFileData(chunk);
        m_sent += chunk.size();
        if (m_sent > m_size) m_size = m_sent;   // 发的过程中文件变长了：对方会按大小不符拒收
    }
    if (percent() != m_lastPercent) {
        m_lastPercent = percent();
        emit changed();
    }
}

void RcFileSender::handleText(const QString &json)
{
    if (json.size() > 2048) return;
    const QJsonObject o = QJsonDocument::fromJson(json.toUtf8()).object();
    if (o.value("t").toString() != QLatin1String("fa") || o.value("id").toInt(-1) != m_id || m_id < 0) return;
    if (o.value("ok").toInt() == 1) {
        finishCurrent(o.value("name").toString(m_name), QString());
    } else {
        const QString err = o.value("err").toString();
        finishCurrent(QString(), err == QLatin1String("space") ? QStringLiteral("rc.file_err_space")
                               : err == QLatin1String("size") ? QStringLiteral("rc.file_err_size")
                               : QStringLiteral("rc.file_err_remote"));
    }
}

void RcFileSender::finishCurrent(const QString &savedName, const QString &errorKey)
{
    const QString name = m_name;
    RCLOG << "发文件" << (errorKey.isEmpty() ? "完成 " : "失败 ") << name
          << (errorKey.isEmpty() ? QString() : QStringLiteral(" 原因=") + errorKey) << " 已发 " << m_sent << "/" << m_size;
    m_pumpTimer.stop();
    m_ackTimer.stop();
    m_file.close();
    m_waitingAck = false;
    m_id = -1;
    emit finished(name, savedName, errorKey);
    startNext();
}

void RcFileSender::cancel()
{
    m_queue.clear();
    if (m_id < 0) { emit changed(); return; }
    if (m_peer && m_peer->fileChannelOpen()) m_peer->sendFileText(line({ {"t", "fc"}, {"id", m_id} }));
    finishCurrent(QString(), QStringLiteral("rc.file_cancelled"));
}
