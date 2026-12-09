#include "rcinput.h"

#include <QJsonDocument>
#include <QJsonObject>
#include <QtMath>

#ifdef Q_OS_WIN
#include <windows.h>
#endif

namespace {

QString toLine(const QJsonObject &o)
{
    return QString::fromUtf8(QJsonDocument(o).toJson(QJsonDocument::Compact));
}

double clamp01(double v)
{
    return qIsFinite(v) ? qBound(0.0, v, 1.0) : 0.0;
}

// 相对位置保留 4 位小数：4K 屏上误差不到半个像素，一条消息也短
double round4(double v)
{
    return qRound(clamp01(v) * 10000.0) / 10000.0;
}

#ifdef Q_OS_WIN
// 被采集的是主屏（RcPeer 的 monitor-index = -1）。主屏左上角永远是虚拟桌面的 (0, 0)。
QRect primaryMonitor()
{
    return QRect(0, 0, GetSystemMetrics(SM_CXSCREEN), GetSystemMetrics(SM_CYSCREEN));
}

QRect virtualDesktop()
{
    return QRect(GetSystemMetrics(SM_XVIRTUALSCREEN), GetSystemMetrics(SM_YVIRTUALSCREEN),
                 GetSystemMetrics(SM_CXVIRTUALSCREEN), GetSystemMetrics(SM_CYVIRTUALSCREEN));
}

void sendMouse(const QRect &monitor, DWORD flags, double nx, double ny, DWORD data = 0)
{
    const QPoint abs = RcInput::toAbsolute(nx, ny, monitor, virtualDesktop());
    INPUT in = {};
    in.type = INPUT_MOUSE;
    in.mi.dx = abs.x();
    in.mi.dy = abs.y();
    in.mi.mouseData = data;
    in.mi.dwFlags = flags | MOUSEEVENTF_MOVE | MOUSEEVENTF_ABSOLUTE | MOUSEEVENTF_VIRTUALDESK;
    SendInput(1, &in, sizeof(INPUT));
}

void sendKey(int scanCode, bool extended, int virtualKey, bool down)
{
    INPUT in = {};
    in.type = INPUT_KEYBOARD;
    if (scanCode > 0) {
        in.ki.wScan = WORD(scanCode);
        in.ki.dwFlags = KEYEVENTF_SCANCODE;
    } else {
        in.ki.wVk = WORD(virtualKey);
    }
    if (extended) in.ki.dwFlags |= KEYEVENTF_EXTENDEDKEY;
    if (!down) in.ki.dwFlags |= KEYEVENTF_KEYUP;
    SendInput(1, &in, sizeof(INPUT));
}

const DWORD kButtonDown[3] = { MOUSEEVENTF_LEFTDOWN, MOUSEEVENTF_RIGHTDOWN, MOUSEEVENTF_MIDDLEDOWN };
const DWORD kButtonUp[3] = { MOUSEEVENTF_LEFTUP, MOUSEEVENTF_RIGHTUP, MOUSEEVENTF_MIDDLEUP };
#endif

} // namespace

// ==================== 控制端：组装 ====================

QString RcInput::mouseMove(double nx, double ny)
{
    return toLine({ {"t", "m"}, {"x", round4(nx)}, {"y", round4(ny)} });
}

QString RcInput::mouseButton(int button, bool down, double nx, double ny)
{
    return toLine({ {"t", "b"}, {"b", button}, {"d", down ? 1 : 0}, {"x", round4(nx)}, {"y", round4(ny)} });
}

QString RcInput::wheel(int dx, int dy, double nx, double ny)
{
    return toLine({ {"t", "w"}, {"dx", dx}, {"dy", dy}, {"x", round4(nx)}, {"y", round4(ny)} });
}

QString RcInput::key(int scanCode, bool extended, int virtualKey, bool down)
{
    return toLine({ {"t", "k"}, {"sc", scanCode}, {"e", extended ? 1 : 0}, {"vk", virtualKey}, {"d", down ? 1 : 0} });
}

// ==================== 被控端：注入 ====================

QPoint RcInput::toAbsolute(double nx, double ny, const QRect &monitor, const QRect &virtualDesk)
{
    const double px = monitor.x() + clamp01(nx) * qMax(0, monitor.width() - 1);
    const double py = monitor.y() + clamp01(ny) * qMax(0, monitor.height() - 1);
    const int w = qMax(2, virtualDesk.width());
    const int h = qMax(2, virtualDesk.height());
    return QPoint(qBound(0, qRound((px - virtualDesk.x()) * 65535.0 / (w - 1)), 65535),
                  qBound(0, qRound((py - virtualDesk.y()) * 65535.0 / (h - 1)), 65535));
}

bool RcInput::inject(const QString &message)
{
    if (message.size() > 256) return false;   // 正常事件几十个字节；超长的不是我们发的
    const QJsonDocument doc = QJsonDocument::fromJson(message.toUtf8());
    if (!doc.isObject()) return false;
    return inject(doc.object());
}

bool RcInput::inject(const QJsonObject &o)
{
    const QString t = o.value("t").toString();
    const double nx = o.value("x").toDouble(-1), ny = o.value("y").toDouble(-1);
    const bool hasPos = nx >= 0 && nx <= 1 && ny >= 0 && ny <= 1;

#ifdef Q_OS_WIN
    const QRect mon = m_screen.isValid() ? m_screen : primaryMonitor();
    if (t == QLatin1String("m")) {
        if (!hasPos) return false;
        sendMouse(mon, 0, nx, ny);
        return true;
    }
    if (t == QLatin1String("b")) {
        const int b = o.value("b").toInt(-1);
        if (!hasPos || b < 0 || b > 2) return false;
        const bool down = o.value("d").toInt() != 0;
        if (!down && !(m_buttonsDown & (1 << b))) return true;   // 没按下过的松开：忽略
        sendMouse(mon, down ? kButtonDown[b] : kButtonUp[b], nx, ny);
        if (down) m_buttonsDown |= (1 << b); else m_buttonsDown &= ~(1 << b);
        return true;
    }
    if (t == QLatin1String("w")) {
        if (!hasPos) return false;
        const int dy = qBound(-1200, o.value("dy").toInt(), 1200);
        const int dx = qBound(-1200, o.value("dx").toInt(), 1200);
        if (dy) sendMouse(mon, MOUSEEVENTF_WHEEL, nx, ny, DWORD(dy));
        if (dx) sendMouse(mon, MOUSEEVENTF_HWHEEL, nx, ny, DWORD(dx));
        return true;
    }
    if (t == QLatin1String("k")) {
        const int sc = o.value("sc").toInt();
        const int vk = o.value("vk").toInt();
        const bool ext = o.value("e").toInt() != 0;
        const bool down = o.value("d").toInt() != 0;
        if (sc < 0 || sc > 0xFF || vk < 0 || vk > 0xFE || (sc == 0 && vk == 0)) return false;
        const int id = sc > 0 ? (sc | (ext ? 0x100 : 0)) : (0x10000 | vk);
        if (!down && !m_keysDown.contains(id)) return true;      // 没按下过的松开：忽略
        sendKey(sc, ext, vk, down);
        if (down) m_keysDown.insert(id); else m_keysDown.remove(id);
        return true;
    }
#else
    Q_UNUSED(hasPos)
#endif
    return false;
}

void RcInput::releaseAll()
{
#ifdef Q_OS_WIN
    for (const int id : std::as_const(m_keysDown)) {
        if (id & 0x10000) sendKey(0, false, id & 0xFF, false);
        else sendKey(id & 0xFF, (id & 0x100) != 0, 0, false);
    }
    for (int b = 0; b < 3; ++b) {
        if (!(m_buttonsDown & (1 << b))) continue;
        INPUT in = {};
        in.type = INPUT_MOUSE;
        in.mi.dwFlags = kButtonUp[b];   // 只松开，不移动：就在鼠标当前位置松
        SendInput(1, &in, sizeof(INPUT));
    }
#endif
    m_keysDown.clear();
    m_buttonsDown = 0;
}
