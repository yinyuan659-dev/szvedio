#ifndef RCSCREENS_H
#define RCSCREENS_H

#include <QList>
#include <QRect>
#include <QSize>

/** 远程控制：本机的一块屏幕。rect 是它在虚拟桌面里的位置，物理像素 */
struct RcScreen {
    quint64 handle = 0;     // HMONITOR（给 d3d11screencapturesrc 的 monitor-handle）
    QRect rect;
    bool primary = false;
};

/** 本机所有屏幕：主屏排第一，其余按从左到右、从上到下 */
QList<RcScreen> rcScreens();

/** 把 native 等比缩到不超过 maxBox（不放大），宽高取偶数（编码器要求） */
QSize rcFitSize(const QSize &native, const QSize &maxBox);

#endif // RCSCREENS_H
