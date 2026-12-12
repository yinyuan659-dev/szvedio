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

/**
 * Scale native to fit maxBox, keeping the aspect ratio, in both directions: a larger screen is scaled down,
 * a smaller one is scaled UP (user's decision on 12-12: every tier transmits at the tier's size, whatever
 * the host screen is). Width and height are even (encoders require it).
 * 3840x2160 -> 1920x1080 box = 1920x1080;  800x600 -> 1920x1080 box = 1440x1080;  800x600 -> 3840x2160 box = 2880x2160.
 */
QSize rcFitSize(const QSize &native, const QSize &maxBox);

/**
 * Bitrate cap (kbps) for the picture actually sent: the tier's cap, but at most 0.1 bit per pixel per frame
 * and at least 600. A tier's bitrate is chosen for its full 16:9 size; a picture with fewer pixels
 * (e.g. a 4:3 screen fitted into the tier) gets a cap that matches its pixels.
 * Every tier is below 0.1 bit at its own full size, so the tier value is never lowered there.
 * An invalid size (no scaling) returns the tier value.
 */
int rcFitBitrate(const QSize &sent, int fps, int tierKbps);

#endif // RCSCREENS_H
