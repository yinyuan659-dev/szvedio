#ifndef SCREENGRABGEOMETRY_H
#define SCREENGRABGEOMETRY_H

/**
 * 鼠标抓拍模式：选区怎么算。只有整数计算，不依赖 Qt / Windows，单独好测。坐标一律是物理像素。
 */
namespace ScreenGrabGeometry {

struct Rect {
    int x = 0, y = 0, w = 0, h = 0;
    int right() const { return x + w; }
    int bottom() const { return y + h; }
};
struct Size { int w = 0, h = 0; };

constexpr int kMinSide = 32;          // 比这小的选区当成手抖，不算
constexpr int kMinOutSide = 160;      // 硬件编码器收不了太小的画面，小选区整数倍放大到这么大以上
constexpr int kMaxOutSide = 3840;

inline int clampInt(int v, int lo, int hi) { return v < lo ? lo : (v > hi ? hi : v); }

/** 宽高取 4 的倍数（编码器要偶数，4 的倍数最稳），最大不超过屏幕 */
inline Size fitSize(Size s, const Rect &screen)
{
    s.w = clampInt(s.w, kMinSide, screen.w) / 4 * 4;
    s.h = clampInt(s.h, kMinSide, screen.h) / 4 * 4;
    return s;
}

/** 选区在鼠标右下角：左上角就是鼠标；到了屏幕右边 / 下边就停在边上，不出屏幕 */
inline Rect follow(int cursorX, int cursorY, Size size, const Rect &screen)
{
    Rect r;
    r.w = size.w < screen.w ? size.w : screen.w;
    r.h = size.h < screen.h ? size.h : screen.h;
    r.x = clampInt(cursorX, screen.x, screen.right() - r.w);
    r.y = clampInt(cursorY, screen.y, screen.bottom() - r.h);
    return r;
}

/** 从 a 拖到 b 拉出来的框（往哪个方向拖都行），不出开始拖的那块屏幕 */
inline Rect drag(int ax, int ay, int bx, int by, const Rect &screen)
{
    ax = clampInt(ax, screen.x, screen.right());
    bx = clampInt(bx, screen.x, screen.right());
    ay = clampInt(ay, screen.y, screen.bottom());
    by = clampInt(by, screen.y, screen.bottom());
    Rect r;
    r.x = ax < bx ? ax : bx;
    r.y = ay < by ? ay : by;
    r.w = (ax < bx ? bx : ax) - r.x;
    r.h = (ay < by ? by : ay) - r.y;
    return r;
}

/** 存下来的画面多大：和选区一样大；选区太小就整数倍放大 */
inline Size outputSize(Size region)
{
    const int shortSide = region.w < region.h ? region.w : region.h;
    const int longSide = region.w < region.h ? region.h : region.w;
    if (shortSide <= 0) return region;
    int k = (kMinOutSide + shortSide - 1) / shortSide;
    while (k > 1 && longSide * k > kMaxOutSide) --k;
    return Size{ region.w * k, region.h * k };
}

} // namespace ScreenGrabGeometry

#endif // SCREENGRABGEOMETRY_H
