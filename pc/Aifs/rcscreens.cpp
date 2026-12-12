#include "rcscreens.h"

#include <algorithm>

#ifdef Q_OS_WIN
#include <windows.h>

namespace {

BOOL CALLBACK onMonitor(HMONITOR monitor, HDC, LPRECT, LPARAM user)
{
    auto *list = reinterpret_cast<QList<RcScreen> *>(user);
    MONITORINFO info = {};
    info.cbSize = sizeof(info);
    if (!GetMonitorInfoW(monitor, &info)) return TRUE;
    RcScreen s;
    s.handle = quint64(reinterpret_cast<quintptr>(monitor));
    s.rect = QRect(info.rcMonitor.left, info.rcMonitor.top,
                   info.rcMonitor.right - info.rcMonitor.left, info.rcMonitor.bottom - info.rcMonitor.top);
    s.primary = (info.dwFlags & MONITORINFOF_PRIMARY) != 0;
    list->append(s);
    return TRUE;
}

} // namespace
#endif

QList<RcScreen> rcScreens()
{
    QList<RcScreen> list;
#ifdef Q_OS_WIN
    EnumDisplayMonitors(nullptr, nullptr, onMonitor, reinterpret_cast<LPARAM>(&list));
#endif
    std::sort(list.begin(), list.end(), [](const RcScreen &a, const RcScreen &b) {
        if (a.primary != b.primary) return a.primary;
        if (a.rect.x() != b.rect.x()) return a.rect.x() < b.rect.x();
        return a.rect.y() < b.rect.y();
    });
    return list;
}

QSize rcFitSize(const QSize &native, const QSize &maxBox)
{
    if (native.width() < 2 || native.height() < 2 || maxBox.width() < 2 || maxBox.height() < 2) return QSize();
    // Integer math: the side that limits the fit gets exactly the box size (no 3839 from floating point)
    const qint64 nw = native.width(), nh = native.height(), bw = maxBox.width(), bh = maxBox.height();
    qint64 w, h;
    if (bw * nh <= bh * nw) {   // width is the limiting side
        w = bw;
        h = bw * nh / nw;
    } else {
        h = bh;
        w = bh * nw / nh;
    }
    return QSize(int(qMax<qint64>(2, w / 2 * 2)), int(qMax<qint64>(2, h / 2 * 2)));
}

int rcFitBitrate(const QSize &sent, int fps, int tierKbps)
{
    if (sent.width() < 2 || sent.height() < 2 || fps <= 0) return tierKbps;
    const qint64 byPixels = qint64(sent.width()) * sent.height() * fps / 10000;   // 0.1 bit per pixel per frame, in kbps
    return int(qMin<qint64>(tierKbps, qMax<qint64>(600, byPixels)));
}
