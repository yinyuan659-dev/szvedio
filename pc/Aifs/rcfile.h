#ifndef RCFILE_H
#define RCFILE_H

#include <QFile>
#include <QObject>
#include <QStringList>
#include <QTimer>

class RcPeer;

/**
 * 远程控制：传文件（控制端 → 被控端），走 WebRTC 的第二条数据通道（和键鼠分开，传大文件不卡鼠标）。
 *
 * 协议（通道是可靠有序的）：
 *   发 → 收   文本 {"t":"fs","id":1,"name":"a.zip","size":12345}      开始
 *   发 → 收   二进制块（每块 ≤ 16KB），按顺序就是这个文件的内容
 *   发 → 收   文本 {"t":"fe","id":1}                                  发完
 *   发 → 收   文本 {"t":"fc","id":1}                                  取消
 *   收 → 发   文本 {"t":"fa","id":1,"ok":1,"name":"a (1).zip"}        收好了（name = 实际存成的文件名）
 *   收 → 发   文本 {"t":"fa","id":1,"ok":0,"err":"space"}             失败：name / size / space / io / mismatch
 *
 * 一次只传一个文件，多个文件排队。
 */

/** 被控端：把收到的文件存到 dir（不存在就建）。先写 .part，收完整了再改成正式名字 */
class RcFileReceiver : public QObject
{
    Q_OBJECT
public:
    explicit RcFileReceiver(const QString &dir, QObject *parent = nullptr);
    ~RcFileReceiver() override;

    void handleText(const QString &json);
    void handleData(const QByteArray &chunk);
    /** 会话结束 / 通道断开：没收完的删掉 */
    void abort();

    /** 对方给的文件名 → 能安全存到本机的文件名（去掉路径、非法字符、Windows 保留名）；不行返回空 */
    static QString safeName(const QString &name);
    static constexpr qint64 kMaxSize = 4LL * 1024 * 1024 * 1024;

signals:
    void reply(const QString &json);

private:
    void fail(const QString &err);
    QString uniquePath(const QString &name) const;

    QString m_dir;
    QFile m_file;
    int m_id = -1;
    QString m_name;
    qint64 m_size = 0;
    qint64 m_received = 0;
};

/** 控制端：排队发文件，按通道积压量控制速度 */
class RcFileSender : public QObject
{
    Q_OBJECT
public:
    explicit RcFileSender(RcPeer *peer, QObject *parent = nullptr);

    void enqueue(const QStringList &paths);
    /** 取消正在发的和排队的 */
    void cancel();
    void handleText(const QString &json);

    bool active() const { return m_id >= 0; }
    QString currentName() const { return m_name; }
    int percent() const { return m_size > 0 ? int(m_sent * 100 / m_size) : (active() ? 100 : 0); }
    int pending() const { return int(m_queue.size()); }

signals:
    void changed();
    /** errorKey 为空 = 成功（savedName = 对方实际存成的名字），否则是 I18n 词条 key */
    void finished(const QString &name, const QString &savedName, const QString &errorKey);

private:
    void startNext();
    void pump();
    void finishCurrent(const QString &savedName, const QString &errorKey);

    RcPeer *m_peer;
    QStringList m_queue;
    QFile m_file;
    int m_id = -1;
    int m_nextId = 1;
    QString m_name;
    qint64 m_size = 0;
    qint64 m_sent = 0;
    int m_lastPercent = -1;
    bool m_waitingAck = false;
    QTimer m_pumpTimer;
    QTimer m_ackTimer;
};

#endif // RCFILE_H
