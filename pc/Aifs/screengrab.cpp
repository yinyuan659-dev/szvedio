#include "screengrab.h"

#include "rcframesource.h"
#include "rclog.h"

#include <QCloseEvent>
#include <QCoreApplication>
#include <QGuiApplication>
#include <QKeyEvent>
#include <QMetaObject>
#include <QMouseEvent>
#include <QSettings>
#include <QThread>
#include <QVideoFrameFormat>
#include <QWindow>

#include <cstring>

#include <gst/gst.h>

namespace Geo = ScreenGrabGeometry;
namespace Native = ScreenGrabNative;

namespace {
constexpr int kFps = 60;
constexpr int kDragStart = 8;           // 按住移动超过这么多像素才算拉选区，否则是点一下
constexpr int kFlashMs = 160;
constexpr unsigned kRed = 0xE53935;     // 录制中
constexpr unsigned kAmber = 0xFFB300;   // 还没有画面（刚进来 / 刚换选区的零点几秒）
constexpr unsigned kBlue = 0x1E88E5;    // 正在拉选区
constexpr unsigned kGreen = 0x43A047;   // 截到一张
} // namespace

// ==================== 收鼠标键盘的透明窗口 ====================

class ScreenGrabWindow : public QWindow
{
public:
    explicit ScreenGrabWindow(ScreenGrab *owner) : m_owner(owner)
    {
        setFlags(Qt::Tool | Qt::FramelessWindowHint | Qt::WindowStaysOnTopHint | Qt::NoDropShadowWindowHint);
        setOpacity(1.0 / 255);          // 看不见，但还收得到鼠标（完全透明的话鼠标会漏到下面的程序）
        setCursor(Qt::CrossCursor);
    }

protected:
    bool event(QEvent *event) override
    {
        switch (event->type()) {
        case QEvent::ShortcutOverride:
            // Esc 归这里（退出），别让主界面的 Esc 去关别的东西。其余快捷键不拦，主界面照常响应
            if (static_cast<QKeyEvent *>(event)->key() == Qt::Key_Escape) {
                event->accept();
                return true;
            }
            break;
        case QEvent::Close:             // Alt+F4：当成退出这个模式，不能只关掉这个窗口
            event->ignore();
            emit m_owner->exitRequested();
            return true;
        default:
            break;
        }
        return QWindow::event(event);
    }
    void keyPressEvent(QKeyEvent *event) override
    {
        if (event->key() == Qt::Key_Escape && !event->isAutoRepeat()) emit m_owner->exitRequested();
    }
    void mousePressEvent(QMouseEvent *event) override { pressed(event); }
    void mouseDoubleClickEvent(QMouseEvent *event) override { pressed(event); }     // 点得快时第二下按下是这个事件
    void mouseMoveEvent(QMouseEvent *) override { m_owner->cursorMoved(); }
    void mouseReleaseEvent(QMouseEvent *event) override
    {
        if (event->button() == Qt::LeftButton) m_owner->leftReleased();
    }

private:
    void pressed(QMouseEvent *event)
    {
        if (event->button() == Qt::LeftButton) m_owner->leftPressed();
        else if (event->button() == Qt::RightButton) emit m_owner->minimizeRequested();
    }
    ScreenGrab *m_owner;
};

// ==================== 抠屏幕的线程 ====================

class ScreenGrabWorker : public QThread
{
public:
    explicit ScreenGrabWorker(ScreenGrab *owner) : m_owner(owner) {}

    /** 选区多大；空 = 先别抠（正在拉选区） */
    void setRegion(Geo::Size size)
    {
        QMutexLocker lock(&m_mutex);
        m_region = size;
    }
    void stop()
    {
        m_stop = true;
        wait();
    }

protected:
    void run() override
    {
        Native::Grabber grabber;
        Native::Pacer pacer;
        while (!m_stop) {
            pacer.waitNext(kFps);
            Geo::Size region;
            {
                QMutexLocker lock(&m_mutex);
                region = m_region;
            }
            int x = 0, y = 0;
            if (region.w <= 0 || !Native::cursorPos(&x, &y)) continue;
            const Geo::Rect rect = Geo::follow(x, y, region, Native::screenAt(x, y));
            const Geo::Size out = Geo::outputSize(region);
            if (!grabber.grab(rect, out)) continue;
            {
                // 抠的这一会儿选区换了 / 开始拉新的了：这帧不要，免得混进新选区里
                QMutexLocker lock(&m_mutex);
                if (m_region.w != region.w || m_region.h != region.h) continue;
                store(grabber.bits(), out);
            }
            if (m_owner->m_previewOn) preview(grabber.bits(), out);
        }
    }

private:
    void store(const unsigned char *bits, Geo::Size size)
    {
        const gsize bytes = gsize(size.w) * gsize(size.h) * 4;
        GstBuffer *buffer = gst_buffer_new_allocate(nullptr, bytes, nullptr);
        if (!buffer) return;
        gst_buffer_fill(buffer, 0, bits, bytes);
        GstCaps *caps = gst_caps_new_simple("video/x-raw", "format", G_TYPE_STRING, "BGRx",
                                            "width", G_TYPE_INT, size.w, "height", G_TYPE_INT, size.h,
                                            "framerate", GST_TYPE_FRACTION, kFps, 1, nullptr);
        GstSample *sample = gst_sample_new(buffer, caps, nullptr, nullptr);
        gst_caps_unref(caps);
        gst_buffer_unref(buffer);
        RcFrameSource::screenInstance()->pushSample(sample);
        gst_sample_unref(sample);
    }

    void preview(const unsigned char *bits, Geo::Size size)
    {
        QVideoFrame frame(QVideoFrameFormat(QSize(size.w, size.h), QVideoFrameFormat::Format_BGRX8888));
        if (!frame.map(QVideoFrame::WriteOnly)) return;
        uchar *dst = frame.bits(0);
        const int stride = frame.bytesPerLine(0);
        const int line = size.w * 4;
        for (int y = 0; y < size.h; ++y) memcpy(dst + qsizetype(y) * stride, bits + qsizetype(y) * line, size_t(line));
        frame.unmap();
        m_owner->deliver(frame);
    }

    ScreenGrab *m_owner;
    std::atomic<bool> m_stop{false};
    QMutex m_mutex;
    Geo::Size m_region;
};

// ==================== 主控（都在主线程，除了 deliver）====================

ScreenGrab *ScreenGrab::instance()
{
    static ScreenGrab *inst = new ScreenGrab;
    return inst;
}

ScreenGrab::ScreenGrab()
{
    m_ticker.setTimerType(Qt::PreciseTimer);
    m_ticker.setInterval(10);
    connect(&m_ticker, &QTimer::timeout, this, &ScreenGrab::tick);
}

bool ScreenGrab::start()
{
    if (m_active) return true;
    const Geo::Rect desktop = Native::virtualScreen();
    int x = 0, y = 0;
    if (desktop.w <= 0 || !Native::cursorPos(&x, &y) || !m_frame.create()) {
        RCLOG << "鼠标抓拍：进不去（拿不到桌面）";
        return false;
    }

    m_window = new ScreenGrabWindow(this);
    m_window->setGeometry(0, 0, 200, 200);      // 真正的位置和大小下面按物理像素摆
    // 先弄成透明、摆好位置再显示
    void *const handle = reinterpret_cast<void *>(m_window->winId());
    Native::coverWith(handle, desktop);
    m_window->show();
    if (!Native::coverWith(handle, desktop)) {
        RCLOG << "鼠标抓拍：透明窗口没能铺满所有屏幕";     // 还能用，只是没盖到的地方鼠标会点到下面的程序
    }

    QSettings settings(QStringLiteral("Acard"), QStringLiteral("Aifs"));
    const QSize saved = settings.value(QStringLiteral("screengrab/size"), QSize(640, 360)).toSize();
    m_pressed = false;
    m_worker = new ScreenGrabWorker(this);
    applyRegion(Geo::Size{ saved.width(), saved.height() }, false);
    m_worker->start(QThread::HighPriority);
    m_ticker.start();
    m_active = true;
    RCLOG << "鼠标抓拍：进入，桌面 " << desktop.w << "x" << desktop.h << "，选区 " << m_region.w << "x" << m_region.h;
    emit activeChanged();
    tick();
    takeFocus();
    return true;
}

void ScreenGrab::stop()
{
    if (!m_active) return;
    m_active = false;                           // 先置位：下面的清理里再进来也不会重复做
    m_ticker.stop();
    m_pressed = false;
    m_worker->stop();
    delete m_worker;
    m_worker = nullptr;
    RcFrameSource::screenInstance()->cut(true);
    m_frame.destroy();
    m_window->hide();
    m_window->deleteLater();                    // 可能正在它自己的按键事件里
    m_window = nullptr;
    {
        QMutexLocker lock(&m_frameMutex);
        m_latest = QVideoFrame();
    }
    if (m_sink) m_sink->setVideoFrame(QVideoFrame());
    setSelecting(false);
    RCLOG << "鼠标抓拍：退出";
    emit activeChanged();
}

void ScreenGrab::takeFocus()
{
    if (m_window) m_window->requestActivate();
}

void ScreenGrab::flash()
{
    m_flash.start();
}

void ScreenGrab::setLabel(const QString &label)
{
    if (m_label == label) return;
    m_label = label;
    emit labelChanged();
}

void ScreenGrab::setPreviewOn(bool on)
{
    if (m_previewOn == on) return;
    m_previewOn = on;
    emit previewOnChanged();
}

void ScreenGrab::setVideoSink(QObject *sink)
{
    m_sink = qobject_cast<QVideoSink *>(sink);
}

void ScreenGrab::setShown(Geo::Size size)
{
    if (m_shown.w == size.w && m_shown.h == size.h) return;
    m_shown = size;
    emit regionChanged();
}

void ScreenGrab::setSelecting(bool on)
{
    if (m_selecting == on) return;
    m_selecting = on;
    emit selectingChanged();
}

void ScreenGrab::applyRegion(Geo::Size size, bool save)
{
    int x = 0, y = 0;
    Native::cursorPos(&x, &y);
    m_region = Geo::fitSize(size, Native::screenAt(x, y));
    setShown(m_region);
    m_worker->setRegion(m_region);
    if (save) {
        QSettings settings(QStringLiteral("Acard"), QStringLiteral("Aifs"));
        settings.setValue(QStringLiteral("screengrab/size"), QSize(m_region.w, m_region.h));
    }
}

// ----- 左键：点一下 = 抓拍，按住拖 = 重新选区 -----

void ScreenGrab::leftPressed()
{
    if (!Native::cursorPos(&m_pressX, &m_pressY)) return;
    m_pressed = true;
    m_pressFrame = RcFrameSource::screenInstance()->newestH264Frame();
}

void ScreenGrab::cursorMoved()
{
    int x = 0, y = 0;
    if (!m_active || !m_pressed || !Native::cursorPos(&x, &y)) return;
    if (!m_selecting) {
        if (qAbs(x - m_pressX) < kDragStart && qAbs(y - m_pressY) < kDragStart) return;
        m_dragScreen = Native::screenAt(m_pressX, m_pressY);
        m_worker->setRegion(Geo::Size());       // 拉的时候先不录
        setSelecting(true);
    }
    m_dragRect = Geo::drag(m_pressX, m_pressY, x, y, m_dragScreen);
    setShown(Geo::Size{ m_dragRect.w, m_dragRect.h });
}

void ScreenGrab::leftReleased()
{
    if (!m_active || !m_pressed) return;
    cursorMoved();                              // 拖得很快时最后一段可能没有移动事件
    m_pressed = false;
    RcFrameSource *frames = RcFrameSource::screenInstance();

    if (!m_selecting) {
        // 松开才知道是点还是拖，但要的是按下那一刻的画面：往回退这几帧
        const qint64 newest = frames->newestH264Frame();
        const bool usable = m_pressFrame > 0 && newest >= m_pressFrame && m_pressFrame >= frames->oldestH264Frame();
        frames->setCaptureLag(usable ? int(newest - m_pressFrame) : 0);
        emit snapRequested();
        frames->setCaptureLag(0);
        return;
    }

    const Geo::Rect r = m_dragRect;
    if (r.w >= Geo::kMinSide && r.h >= Geo::kMinSide) {
        frames->cut(false);                     // 新选区的截图不能往前取到旧选区的画面
        // 选区在鼠标右下角：把鼠标挪到框的左上角，框就正好停在刚才拉的位置，不会跳开
        Native::setCursorPos(r.x, r.y);
        applyRegion(Geo::Size{ r.w, r.h }, true);
        RCLOG << "鼠标抓拍：选区 " << m_region.w << "x" << m_region.h;
    } else {
        applyRegion(m_region, false);           // 太小，当没拉过
    }
    setSelecting(false);
    tick();
}

// ----- 框跟着鼠标 -----

void ScreenGrab::tick()
{
    if (!m_active) return;
    if (m_pressed) cursorMoved();
    int x = 0, y = 0;
    if (!Native::cursorPos(&x, &y)) return;
    const Geo::Rect screen = m_selecting ? m_dragScreen : Native::screenAt(x, y);
    const Geo::Rect rect = m_selecting ? m_dragRect : Geo::follow(x, y, m_region, screen);
    unsigned color = kRed;
    if (m_selecting) color = kBlue;
    else if (m_flash.isValid() && m_flash.elapsed() < kFlashMs) color = kGreen;
    else if (RcFrameSource::screenInstance()->newestH264Frame() < 0) color = kAmber;
    m_frame.update(rect, screen, color, m_label.toStdWString());
}

// ----- 显示：只留最新一帧，主线程来不及取就直接换掉 -----

void ScreenGrab::deliver(const QVideoFrame &frame)
{
    {
        QMutexLocker lock(&m_frameMutex);
        m_latest = frame;
    }
    if (!m_flushPosted.exchange(true)) {
        QMetaObject::invokeMethod(this, [this]() { flushFrame(); }, Qt::QueuedConnection);
    }
}

void ScreenGrab::flushFrame()
{
    m_flushPosted = false;
    QVideoFrame frame;
    {
        QMutexLocker lock(&m_frameMutex);
        frame = m_latest;
        m_latest = QVideoFrame();
    }
    if (m_active && m_sink && frame.isValid()) m_sink->setVideoFrame(frame);
}
