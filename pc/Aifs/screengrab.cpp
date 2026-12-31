#include "screengrab.h"

#include "qqjtlog.h"
#include "rcframesource.h"
#include "rclog.h"

#include <QCloseEvent>
#include <QCoreApplication>
#include <QGuiApplication>
#include <QKeyEvent>
#include <QMouseEvent>
#include <QMutex>
#include <QSettings>
#include <QThread>
#include <QWindow>

#include <atomic>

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
        Geo::Size logged;               // 日志：换了大小后的第一帧、连着失败的第一次才写
        bool failing = false;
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
            const bool fresh = region.w != logged.w || region.h != logged.h;
            if (fresh) QQJT << "[抠屏] 选区 " << region.w << "x" << region.h << "，画面 " << out.w << "x" << out.h << "，位置 " << rect.x << "," << rect.y << "：抠第一帧";
            const bool ok = grabber.grab(rect, out);
            if (fresh || ok == failing) QQJT << "[抠屏] " << (ok ? "成功" : "失败");
            logged = region;
            failing = !ok;
            if (!ok) continue;
            // 抠的这一会儿选区换了 / 开始拉新的了：这帧不要，免得混进新选区里
            QMutexLocker lock(&m_mutex);
            if (m_region.w == region.w && m_region.h == region.h) store(grabber.bits(), out);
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

    std::atomic<bool> m_stop{false};
    QMutex m_mutex;
    Geo::Size m_region;
};

// ==================== 主控（都在主线程）====================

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
    QQJT << "========== 进入鼠标抓拍 ==========";
    QQJT << qqjtMachine();
    const Geo::Rect desktop = Native::virtualScreen();
    int x = 0, y = 0;
    m_frame.setCapturable(m_frameShared);
    if (desktop.w <= 0 || !Native::cursorPos(&x, &y) || !m_frame.create()) {
        RCLOG << "鼠标抓拍：进不去（拿不到桌面）";
        return false;
    }

    m_window = new ScreenGrabWindow(this);
    m_window->setGeometry(0, 0, 200, 200);      // 真正的位置和大小下面按物理像素摆
    if (!m_mouseFree) showWindow();

    QSettings settings(QStringLiteral("Acard"), QStringLiteral("Aifs"));
    const QSize saved = settings.value(QStringLiteral("screengrab/size"), QSize(640, 360)).toSize();
    m_pressed = false;
    m_selects = 0;
    m_worker = new ScreenGrabWorker;
    applyRegion(Geo::Size{ saved.width(), saved.height() }, false);
    m_worker->start(QThread::HighPriority);
    m_ticker.start();
    m_active = true;
    QQJT << "桌面 " << desktop.w << "x" << desktop.h << "，屏幕 " << QGuiApplication::screens().size() << " 块，选区 "
         << m_region.w << "x" << m_region.h << "，" << qqjtResources();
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
    QQJT << "退出：开始收尾";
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
    setSelecting(false);
    QQJT << "退出：完成，一共拉了 " << m_selects << " 次选区，" << qqjtResources();
    RCLOG << "鼠标抓拍：退出";
    emit activeChanged();
}

void ScreenGrab::showWindow()
{
    // 先弄成透明、摆好位置再显示
    const Geo::Rect desktop = Native::virtualScreen();
    void *const handle = reinterpret_cast<void *>(m_window->winId());
    Native::coverWith(handle, desktop);
    m_window->show();
    if (!Native::coverWith(handle, desktop)) {
        RCLOG << "鼠标抓拍：透明窗口没能铺满所有屏幕";     // 还能用，只是没盖到的地方鼠标会点到下面的程序
    }
}

// 只收起接鼠标的那层，抠屏幕的线程照跑，所以录制、慢放都不断
void ScreenGrab::setMouseFree(bool on)
{
    if (m_mouseFree == on) return;
    m_mouseFree = on;
    emit mouseFreeChanged();
    if (!m_active) return;
    if (on) {
        m_pressed = false;
        if (m_selecting) {                      // 正拉到一半：不要了，还用原来的选区
            applyRegion(m_region, false);
            setSelecting(false);
        }
        m_window->hide();
    } else {
        showWindow();
        takeFocus();
    }
    RCLOG << "鼠标抓拍：" << (on ? "鼠标先让出来（有人请求控制本机），录制继续" : "鼠标收回来");
}

void ScreenGrab::setFrameShared(bool on)
{
    if (m_frameShared == on) return;
    m_frameShared = on;
    m_frame.setCapturable(on);
    emit frameSharedChanged();
}

void ScreenGrab::takeFocus()
{
    if (m_window && !m_mouseFree) m_window->requestActivate();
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
        ++m_selects;
        QQJT << "第 " << m_selects << " 次拉选区：从 " << m_pressX << "," << m_pressY << " 开始，" << qqjtResources();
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
        QQJT << "点一下抓拍：最新帧 " << newest << "，按下时 " << m_pressFrame;
        emit snapRequested();
        frames->setCaptureLag(0);
        QQJT << "点一下抓拍：完成";
        return;
    }

    const Geo::Rect r = m_dragRect;
    QQJT << "第 " << m_selects << " 次拉选区：松开，框 " << r.x << "," << r.y << " " << r.w << "x" << r.h;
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
    QQJT << "第 " << m_selects << " 次拉选区：完成，用 " << m_region.w << "x" << m_region.h;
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
