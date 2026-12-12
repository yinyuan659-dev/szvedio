#include "rcinputarea.h"

#include "rcbackend.h"
#include "rcinput.h"

#include <QQuickWindow>

#ifdef Q_OS_WIN
#include <windows.h>
#endif

namespace {

int buttonIndex(Qt::MouseButton b)
{
    switch (b) {
    case Qt::LeftButton: return 0;
    case Qt::RightButton: return 1;
    case Qt::MiddleButton: return 2;
    default: return -1;
    }
}

const int kScanF4 = 0x3E;

} // namespace

RcInputArea::RcInputArea(QQuickItem *parent)
    : QQuickItem(parent)
{
    setAcceptedMouseButtons(Qt::LeftButton | Qt::RightButton | Qt::MiddleButton);
    setAcceptHoverEvents(true);
    setFlag(ItemIsFocusScope, false);
    setActiveFocusOnTab(false);
}

void RcInputArea::setContentRect(const QRectF &rect)
{
    if (m_contentRect == rect) return;
    m_contentRect = rect;
    emit contentRectChanged();
}

void RcInputArea::setActive(bool active)
{
    if (m_active == active) return;
    if (!active) releaseEverything();   // 关掉前把按着的都松开（此刻通道还能发）
    m_active = active;
    emit activeChanged();
}

// 窗口上装一个过滤器，只为一件事：控制别人时按 Alt+F4，关的应该是对方的窗口，不是本机的金凤凰。
void RcInputArea::itemChange(ItemChange change, const ItemChangeData &value)
{
    if (change == ItemSceneChange) {
        if (window()) window()->removeEventFilter(this);
        if (value.window) value.window->installEventFilter(this);
    }
    QQuickItem::itemChange(change, value);
}

bool RcInputArea::eventFilter(QObject *watched, QEvent *event)
{
#ifdef Q_OS_WIN
    if (event->type() == QEvent::Close && m_active && hasActiveFocus()
        && (GetAsyncKeyState(VK_MENU) & 0x8000) && (GetAsyncKeyState(VK_F4) & 0x8000)) {
        if (!m_keysDown.contains(kScanF4)) {   // 按键事件没先到的话，这里补发（Alt 之前已经发过去了）
            sendKey(kScanF4, false, VK_F4, true);
            sendKey(kScanF4, false, VK_F4, false);
        }
        event->ignore();
        return true;
    }
#endif
    return QQuickItem::eventFilter(watched, event);
}

// 键鼠控制开着、焦点在这里时，按键一律不当本机快捷键（主界面的空格 / 数字键 / F1–F8 等），全部按普通按键
// 送进来发给对方。键鼠控制关着（只看）时不拦：这一层就算拿着焦点，主界面的快捷键也照常用。
bool RcInputArea::event(QEvent *event)
{
    if (m_active && event->type() == QEvent::ShortcutOverride) {
        event->accept();
        return true;
    }
    return QQuickItem::event(event);
}

// 键鼠控制开着时，鼠标一进画面键盘也跟着给对方（和手机画面「鼠标进画面就拿键盘」是同一个习惯）。
// 主界面有些地方会自己把焦点拿走，所以鼠标在画面上动的时候发现焦点不在这儿就再拿回来。
void RcInputArea::takeKeyboard()
{
    if (m_active && !hasActiveFocus()) forceActiveFocus(Qt::MouseFocusReason);
}

void RcInputArea::hoverEnterEvent(QHoverEvent *event)
{
    takeKeyboard();
    QQuickItem::hoverEnterEvent(event);
}

bool RcInputArea::normalized(const QPointF &pos, double *nx, double *ny, bool clampOutside) const
{
    if (m_contentRect.width() < 2 || m_contentRect.height() < 2) return false;
    double x = (pos.x() - m_contentRect.x()) / m_contentRect.width();
    double y = (pos.y() - m_contentRect.y()) / m_contentRect.height();
    if (!clampOutside && (x < 0 || x > 1 || y < 0 || y > 1)) return false;
    *nx = qBound(0.0, x, 1.0);
    *ny = qBound(0.0, y, 1.0);
    return true;
}

// ==================== 鼠标 ====================

void RcInputArea::mousePressEvent(QMouseEvent *event)
{
    forceActiveFocus(Qt::MouseFocusReason);   // 点一下画面，键盘也就给对方了
    event->accept();
    m_lastPos = event->position();
    const int b = buttonIndex(event->button());
    double nx, ny;
    if (!m_active || b < 0 || !normalized(event->position(), &nx, &ny, false)) return;   // 点在黑边上不算
    m_buttonsDown |= (1 << b);
    RcBackend::instance()->sendInput(RcInput::mouseButton(b, true, nx, ny));
}

void RcInputArea::mouseReleaseEvent(QMouseEvent *event)
{
    event->accept();
    const int b = buttonIndex(event->button());
    if (b < 0 || !(m_buttonsDown & (1 << b))) return;
    m_buttonsDown &= ~(1 << b);
    double nx, ny;
    if (!m_active || !normalized(event->position(), &nx, &ny, true)) return;   // 拖到画面外松开：按边缘算
    RcBackend::instance()->sendInput(RcInput::mouseButton(b, false, nx, ny));
}

void RcInputArea::mouseMoveEvent(QMouseEvent *event)
{
    event->accept();
    m_lastPos = event->position();
    double nx, ny;
    if (m_active && normalized(event->position(), &nx, &ny, true)) RcBackend::instance()->sendMouseMove(nx, ny);
}

void RcInputArea::hoverMoveEvent(QHoverEvent *event)
{
    takeKeyboard();
    m_lastPos = event->position();
    double nx, ny;
    if (m_active && normalized(event->position(), &nx, &ny, false)) RcBackend::instance()->sendMouseMove(nx, ny);
}

void RcInputArea::wheelEvent(QWheelEvent *event)
{
    event->accept();
    double nx, ny;
    if (!m_active || !normalized(event->position(), &nx, &ny, false)) return;
    const QPoint d = event->angleDelta();   // Qt 和 Windows 一样：一格 120，向上为正
    if (!d.isNull()) RcBackend::instance()->sendInput(RcInput::wheel(d.x(), d.y(), nx, ny));
}

// ==================== 键盘 ====================

void RcInputArea::sendKey(int scanCode, bool extended, int virtualKey, bool down)
{
    const int id = scanCode | (extended ? 0x100 : 0);
    if (down) {
        m_keysDown.insert(id);
        m_keyVk.insert(id, virtualKey);
    } else {
        if (!m_keysDown.remove(id)) return;   // 没发过按下的，不发松开
        m_keyVk.remove(id);
    }
    RcBackend::instance()->sendInput(RcInput::key(scanCode, extended, virtualKey, down));
}

void RcInputArea::keyPressEvent(QKeyEvent *event)
{
    event->accept();
    if (!m_active) return;
    // Win 键到得了这里，但本机的开始菜单也会弹：两边都响应反而乱，这一版不转发
    if (event->key() == Qt::Key_Meta || event->key() == Qt::Key_Super_L || event->key() == Qt::Key_Super_R) return;
    // Windows 上 nativeScanCode 的第 8 位是「扩展键」标记（方向键、右 Ctrl / Alt、小键盘回车等）
    const quint32 native = event->nativeScanCode();
    const int sc = int(native & 0xFF);
    if (sc == 0 && event->nativeVirtualKey() == 0) return;
    sendKey(sc, (native & 0x100) != 0, int(event->nativeVirtualKey() & 0xFF), true);   // 长按的重复也照发，对方那边才会连续输入
}

void RcInputArea::keyReleaseEvent(QKeyEvent *event)
{
    event->accept();
    if (event->isAutoRepeat()) return;
    const quint32 native = event->nativeScanCode();
    sendKey(int(native & 0xFF), (native & 0x100) != 0, int(event->nativeVirtualKey() & 0xFF), false);
}

void RcInputArea::focusOutEvent(QFocusEvent *event)
{
    releaseEverything();   // 切到别的窗口（比如 Alt+Tab）时，Alt 之类不能在对方那边一直按着
    QQuickItem::focusOutEvent(event);
}

void RcInputArea::releaseEverything()
{
    const QSet<int> keys = m_keysDown;
    for (const int id : keys) sendKey(id & 0xFF, (id & 0x100) != 0, m_keyVk.value(id), false);
    m_keysDown.clear();
    m_keyVk.clear();
    if (m_buttonsDown && m_active) {
        double nx = 0, ny = 0;
        normalized(m_lastPos, &nx, &ny, true);
        for (int b = 0; b < 3; ++b) {
            if (m_buttonsDown & (1 << b)) RcBackend::instance()->sendInput(RcInput::mouseButton(b, false, nx, ny));
        }
    }
    m_buttonsDown = 0;
}
