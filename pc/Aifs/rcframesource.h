#ifndef RCFRAMESOURCE_H
#define RCFRAMESOURCE_H

#include <QHash>
#include <QMutex>
#include <QObject>
#include <QPair>
#include <QSet>
#include <QStringList>
#include <QThreadPool>
#include <atomic>

#include "iframesource.h"

typedef struct _GstSample GstSample;

/**
 * 远程控制的帧源：把对方电脑的画面一帧一帧存下来，给截图 / 慢放用（IFrameSource 的第三个实现）。
 *
 * 和手机那路（GstPlayer::createH264FrameBranch）同一个做法：解码后的每一帧再单独编成 H.264 关键帧，
 * 一帧一个文件，任何一帧都能独立解出来。CaptureManager / SlowMotionPlayer 一行逻辑不用改，
 * 只在远程连上 / 断开时把数据源换过来 / 换回去（MainPage 的 bindCaptureSource）。
 *
 * 编码用的是自己的一条管线，不接在远程画面那条管线上：编码器不行、磁盘慢，最多是截图慢放缺帧，
 * 远程画面不会卡、更不会断线重连。
 *
 *   RcPeer（取帧线程）→ pushSample() → appsrc → 编码 → 写文件 → h264FrameStored(帧号)
 *
 * 存多少帧：1440p 及以下最多 60 帧 / 秒，再大（4K）30 帧 / 秒；CPU 少于 8 个线程或只能软件编码时再减。
 * 帧号连续（只给真存下来的帧发号），全程只增不减，换一次会话也不从头数。
 */
class RcFrameSource : public QObject, public IFrameSource
{
    Q_OBJECT
    // 有帧可以截了（连上后零点几秒；没有能用的编码器时一直是 false）
    Q_PROPERTY(bool ready READ ready NOTIFY readyChanged)

public:
    /** 第一次要在主线程调（main.cpp 注册时）。这个对象故意不释放：取帧线程随时可能调 pushSample，退出靠 shutdown() */
    static RcFrameSource *instance();

    bool ready() const { return m_ready; }

    /** 任意线程：远程画面解码出来的一帧（NV12，系统内存）。不阻塞，来不及就丢 */
    void pushSample(GstSample *sample);
    /** 主线程：这次远程结束了。停编码、作废帧号、删文件（界面应已先清掉截图慢放） */
    void endSession();
    /** 程序退出前 */
    void shutdown();

    // ----- IFrameSource -----
    QObject *asQObject() override { return this; }
    FrameFormat frameFormat() const override { return FrameFormat::H264; }
    qint64 newestH264Frame() const override { return m_newest.load(std::memory_order_acquire); }
    qint64 oldestH264Frame() const override { return m_oldest.load(std::memory_order_acquire); }
    int bufferSize() const override { return 0; }   // 远程画面不排队，最新一帧就是屏幕上那帧
    QByteArray readH264Frame(qint64 frameIndex) const override;
    int registerH264ValidRange(qint64 start, qint64 end) override;
    void updateH264ValidRange(int id, qint64 start, qint64 end) override;
    void unregisterH264ValidRange(int id) override;
    QImage grabCurrentFrame() override { return QImage(); }   // 没有地方用
    void requestKeyFrame() override {}                        // 每帧都是关键帧
    QString h264FrameDirectory() const override { return m_dir; }

signals:
    /** 和另外两个帧源同名（CaptureManager / SlowMotionPlayer 按名字连） */
    void h264FrameStored(qint64 frameIndex);
    void readyChanged();

private:
    RcFrameSource();

    struct Encoder;     // 一条编码管线（.cpp 里定义）

    void requestBuildLocked(int width, int height);
    Encoder *createEncoder(int candidate, int width, int height);
    static void destroyEncoder(Encoder *encoder);
    void encoderFailed(int encoderId, const QString &why);
    bool storeFrame(const QByteArray &data);

    QString framePathLocked(qint64 frameIndex) const;
    QStringList cleanupLocked();
    void removeFilesAsync(const QStringList &paths);
    void setReady(bool ready, int generation);

    QString m_dir;

    // ---- 编码管线（m_encMutex 保护；建 / 拆只在 m_ctlPool 那个线程里做）----
    QMutex m_encMutex;
    Encoder *m_encoder = nullptr;
    bool m_building = false;
    int m_epoch = 0;             // 每次 endSession 加一：作废还在路上的建管线任务
    int m_candidate = 0;         // 从第几个编码器开始试（试过不行的不再试）
    bool m_noEncoder = false;    // 一个能用的都没有
    int m_nextEncoderId = 1;     // 只有 m_ctlPool 那个线程用
    qint64 m_nextDueUs = 0;      // 限帧率：下一帧最早什么时候收
    bool m_closed = false;       // 程序正在退出

    // ---- 帧库（m_mutex 保护）----
    mutable QMutex m_mutex;
    QString m_prefix;            // 文件名前缀，每次会话换一个，删旧文件不会误删新的
    int m_generation = 0;
    QSet<qint64> m_available;
    QHash<int, QPair<qint64, qint64>> m_ranges;
    int m_nextRangeId = 1;       // 只增不减：旧截图手里的编号不会和新的撞
    qint64 m_nextIndex = 1;
    std::atomic<qint64> m_oldest{-1};
    std::atomic<qint64> m_newest{-1};

    bool m_ready = false;        // 只在主线程读写
    QThreadPool m_ctlPool;       // 建 / 拆编码管线（单线程，按顺序）
    QThreadPool m_ioPool;        // 删文件

    static constexpr qint64 kKeepFrames = 1200;    // 没被截图 / 慢放占着的帧最多留这么多（截图最多往前取 120 帧）
    static constexpr int kCleanupEvery = 60;
};

#endif // RCFRAMESOURCE_H
