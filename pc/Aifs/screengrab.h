#ifndef SCREENGRAB_H
#define SCREENGRAB_H

#include <QElapsedTimer>
#include <QMutex>
#include <QObject>
#include <QPointer>
#include <QSize>
#include <QString>
#include <QTimer>
#include <QVideoFrame>
#include <QVideoSink>
#include <atomic>

#include "screengrabgeometry.h"
#include "screengrabnative.h"

class ScreenGrabWindow;
class ScreenGrabWorker;

/**
 * 鼠标抓拍模式（Q 键进出）：第三种实时流画面 —— 本机屏幕上跟着鼠标走的一块选区。QML 里叫 ScreenGrab。
 * 前两种是手机、远程控制。截图 / 慢放完全共用，只是帧来自 RcFrameSource::screenInstance()（QML 里叫 ScreenFrames）。
 *
 *   选区在鼠标右下角，一直跟着鼠标，画面一直在存帧（所以「前抓拍」也有）
 *   左键点一下 = 抓拍            按住左键拖 = 重新选区
 *   右键 = 金凤凰退到任务栏 / 再叫回来      Q / Esc = 退出
 *   空格、W、E、C 等主界面的快捷键照常用
 *
 * 怎么做的：
 *   1. 一个看不见的窗口（透明度 1/255）铺满所有屏幕、置顶，鼠标都落在它上面，点不到下面的程序；键盘焦点也在它这里，
 *      所以金凤凰缩到任务栏以后快捷键照样响应（主界面的快捷键都是 ApplicationShortcut）。不用全局鼠标钩子：
 *      钩子会被杀毒软件当成木马行为。
 *   2. 一个线程每秒 60 次把选区那块屏幕抠下来：送去显示（实时流窗口）+ 送去存帧。
 *   3. 框和说明是另外两个小窗口，画在选区外面，不会被截进去。
 *
 * 这里只管画面和鼠标；截图、最小化、把截图慢放的来源换过来这些都是主界面的事，发信号给 ScreenGrabView.qml 做。
 */
class ScreenGrab : public QObject
{
    Q_OBJECT
    Q_PROPERTY(bool active READ active NOTIFY activeChanged)
    Q_PROPERTY(bool selecting READ selecting NOTIFY selectingChanged)       // 正按着左键拉选区
    Q_PROPERTY(int regionWidth READ regionWidth NOTIFY regionChanged)       // 物理像素；拉选区时跟着变
    Q_PROPERTY(int regionHeight READ regionHeight NOTIFY regionChanged)
    Q_PROPERTY(QString label READ label WRITE setLabel NOTIFY labelChanged)  // 框旁边那行说明
    Q_PROPERTY(bool previewOn READ previewOn WRITE setPreviewOn NOTIFY previewOnChanged)   // 主窗口缩下去了就不用送显示

public:
    static ScreenGrab *instance();

    bool active() const { return m_active; }
    bool selecting() const { return m_selecting; }
    int regionWidth() const { return m_shown.w; }
    int regionHeight() const { return m_shown.h; }
    QString label() const { return m_label; }
    void setLabel(const QString &label);
    bool previewOn() const { return m_previewOn; }
    void setPreviewOn(bool on);

    Q_INVOKABLE bool start();
    Q_INVOKABLE void stop();
    Q_INVOKABLE void setVideoSink(QObject *sink);
    /** 截到一张了：框闪一下（主窗口可能缩着，看不到截图网格） */
    Q_INVOKABLE void flash();
    /** 主窗口缩下去 / 叫回来之后，把键盘焦点拿回来 */
    Q_INVOKABLE void takeFocus();

signals:
    void activeChanged();
    void selectingChanged();
    void regionChanged();
    void labelChanged();
    void previewOnChanged();
    void snapRequested();        // 左键点了一下
    void minimizeRequested();    // 右键
    void exitRequested();        // Esc

private:
    friend class ScreenGrabWindow;
    friend class ScreenGrabWorker;
    ScreenGrab();

    // 鼠标（ScreenGrabWindow 转过来的）
    void leftPressed();
    void leftReleased();
    void cursorMoved();

    void tick();
    void setShown(ScreenGrabGeometry::Size size);
    void setSelecting(bool on);
    void applyRegion(ScreenGrabGeometry::Size size, bool save);
    // 抠图线程里调
    void deliver(const QVideoFrame &frame);
    void flushFrame();

    bool m_active = false;
    bool m_selecting = false;
    ScreenGrabGeometry::Size m_region;      // 现在用的选区大小
    ScreenGrabGeometry::Size m_shown;       // 给界面看的大小（拉选区时是正在拉的那个框）
    ScreenGrabGeometry::Rect m_dragScreen;  // 从哪块屏幕开始拖的
    ScreenGrabGeometry::Rect m_dragRect;
    QString m_label;

    bool m_pressed = false;
    int m_pressX = 0;
    int m_pressY = 0;
    qint64 m_pressFrame = -1;               // 按下那一刻最新的帧号

    QElapsedTimer m_flash;
    QTimer m_ticker;
    ScreenGrabWindow *m_window = nullptr;
    ScreenGrabNative::Frame m_frame;
    ScreenGrabWorker *m_worker = nullptr;
    QPointer<QVideoSink> m_sink;

    std::atomic<bool> m_previewOn{true};
    QMutex m_frameMutex;
    QVideoFrame m_latest;                   // m_frameMutex 保护
    std::atomic<bool> m_flushPosted{false};
};

#endif // SCREENGRAB_H
