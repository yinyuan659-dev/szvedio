#ifndef RCLOG_H
#define RCLOG_H

#include <QDebug>
#include <QString>

/**
 * 远程控制的本机日志：程序目录下的 rc.txt（和 phoenix_log.txt / gz.txt 放一起）。
 *
 *   - 追加写，不随程序启动清空（排查「昨天连不上」要能翻到）；超过 5MB 把旧的挪到 rc.old.txt。
 *   - 每行同时进 phoenix_log.txt（带 [RC] 前缀）。
 *   - 可以在任何线程调用。
 *   - 不许往里写：临时密码、保护密码、设备密钥、登录 token。识别码、IP、ICE 候选可以写（排查打洞要看）。
 *
 * 用法：RCLOG << "被控开始" << sessionId;      或      rcLog(QStringLiteral("..."));
 */
void rcLog(const QString &message);

class RcLogLine
{
public:
    RcLogLine() : m_stream(&m_text) { m_stream.noquote().nospace(); }
    ~RcLogLine() { rcLog(m_text); }
    QDebug &stream() { return m_stream; }

private:
    QString m_text;      // 必须排在 m_stream 前面（先构造）
    QDebug m_stream;
};

#define RCLOG RcLogLine().stream()

#endif // RCLOG_H
