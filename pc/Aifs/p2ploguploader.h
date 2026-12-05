#ifndef P2PLOGUPLOADER_H
#define P2PLOGUPLOADER_H

// ⭐ 诊断日志上报器（第二十二章；§143 起同一份实现两个实例）
//   instance()    ：总后台「P2P日志」开关 → /api/p2plog（前缀 pc-gstream-p2p / pc-web-p2p …）
//   srtInstance() ：总后台「SRT管理 → SRT日志」开关 → /api/srtlog（前缀 pc-srt，SRT直拉播放期间）
//
//   - 开关：GET {apiBase}/config（激活期间每 60s 复查；关=不缓冲不上报，本地日志不受影响）
//   - 上报：POST {apiBase}/upload（每 10s 批量一次，单批上限 256KB）
//   - append() 线程安全（GStreamer 回调线程直接调），网络收发在主线程定时器里做。

#include <QObject>
#include <QString>
#include <QHash>
#include <QMutex>
#include <QTimer>
#include <QNetworkAccessManager>

class P2PLogUploader : public QObject
{
    Q_OBJECT
public:
    static P2PLogUploader* instance();
    static P2PLogUploader* srtInstance();   // §143

    // 线程安全：缓冲一行日志（开关关闭/未激活时直接丢弃，零开销）
    void append(const QString &prefix, const QString &line);

    // QML 接口：推流开始时设置推流ID并激活；停止时 deactivate
    Q_INVOKABLE void setStreamId(const QString &streamId);
    Q_INVOKABLE void setUsername(const QString &username);   // §143 可空；非空时服务端目录为「账号_推流ID」
    Q_INVOKABLE void activate();
    Q_INVOKABLE void deactivate();

    // 服务器开关当前状态（QML 可读，仅调试显示用）
    Q_INVOKABLE bool uploadEnabled() const { return m_enabled; }

private:
    explicit P2PLogUploader(const QString &apiBase, const QString &tag, QObject *parent = nullptr);
    void checkConfig();
    void flush();

    const QString m_apiBase;   // "/api/p2plog" | "/api/srtlog"
    const QString m_tag;       // 调试输出用

    QNetworkAccessManager m_nam;
    QTimer m_flushTimer;    // 10s 批量上报
    QTimer m_configTimer;   // 60s 复查开关

    QMutex m_mutex;
    QHash<QString, QString> m_buffer;   // prefix -> 累积文本

    QString m_streamId;
    QString m_username;
    bool m_active = false;      // 推流/播放会话进行中
    bool m_enabled = false;     // 服务器开关
    bool m_configKnown = false; // 是否已拿到过一次服务器开关结果（防激活初期丢行）
};

#endif // P2PLOGUPLOADER_H
