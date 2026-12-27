#ifndef SCREENGRABNATIVE_H
#define SCREENGRABNATIVE_H

#include <string>

#include "screengrabgeometry.h"

/**
 * 鼠标抓拍模式里直接和 Windows 打交道的部分：抠屏幕、画选区的框和说明、鼠标位置。不依赖 Qt。
 * 坐标一律是物理像素（程序是按显示器各自的缩放来的，GetCursorPos / 屏幕 DC 都是物理像素），
 * 多块屏幕缩放不一样也不用换算。非 Windows 上全是空实现，只为了能编译。
 */
namespace ScreenGrabNative {

using Rect = ScreenGrabGeometry::Rect;
using Size = ScreenGrabGeometry::Size;

bool cursorPos(int *x, int *y);
void setCursorPos(int x, int y);
Rect screenAt(int x, int y);        // 这个点所在的那块屏幕
Rect virtualScreen();               // 所有屏幕合起来
/** 把窗口（HWND）弄成看不见但收得到鼠标（透明度 1/255），铺满 r 并置顶。跨不同缩放的屏幕时 Windows 会顺手改窗口大小，所以摆完再核对，不对就重摆 */
bool coverWith(void *hwnd, const Rect &r);

/** 一帧一帧抠屏幕。只在一个线程里用。鼠标不会被抠进去 */
class Grabber {
public:
    Grabber();
    ~Grabber();
    Grabber(const Grabber &) = delete;
    Grabber &operator=(const Grabber &) = delete;
    /** 抠 src 这块，缩放成 out 那么大。成功后 bits() 是 out.w * out.h 个 BGRX 像素，一行 out.w * 4 字节 */
    bool grab(const Rect &src, Size out);
    const unsigned char *bits() const { return m_bits; }
private:
    void release();
    void *m_screen = nullptr;   // HDC
    void *m_mem = nullptr;      // HDC
    void *m_bitmap = nullptr;   // HBITMAP
    void *m_oldBitmap = nullptr;
    unsigned char *m_bits = nullptr;
    Size m_size;
};

/** 每隔固定时间醒一次（默认的系统睡眠一跳 15 毫秒，60 帧会忽快忽慢，所以用高精度定时器） */
class Pacer {
public:
    Pacer();
    ~Pacer();
    Pacer(const Pacer &) = delete;
    Pacer &operator=(const Pacer &) = delete;
    void waitNext(int fps);
private:
    void *m_timer = nullptr;    // HANDLE
    long long m_next = 0;       // QueryPerformanceCounter 的刻度
    long long m_freq = 1;
};

/** 选区的框 + 一行说明。两个小窗口：置顶、鼠标点得穿、不抢焦点、不进任务栏。框画在选区外面，不会被截进去 */
class Frame {
public:
    Frame() = default;
    ~Frame() { destroy(); }
    Frame(const Frame &) = delete;
    Frame &operator=(const Frame &) = delete;
    bool create();
    void destroy();
    /** 框和说明让不让截屏截到。平时截不到；别人在远程控制本机时要开，不然对方看不见框在哪 */
    void setCapturable(bool on);
    /** rgb = 0xRRGGBB；screen = 选区所在的屏幕（说明文字不出这块屏幕） */
    void update(const Rect &region, const Rect &screen, unsigned rgb, const std::wstring &label);
private:
    void *m_border = nullptr;   // HWND
    void *m_label = nullptr;    // HWND
    void *m_font = nullptr;     // HFONT
    Size m_borderSize;
    unsigned m_rgb = 0;
    std::wstring m_text;
    Size m_labelSize;
    bool m_labelShown = false;
    bool m_canHide = false;     // 系统支持「不被截屏截到」
    bool m_hidden = false;      // 现在截不到
    bool m_capturable = false;
    int m_scale = 100;          // 系统缩放百分比
};

} // namespace ScreenGrabNative

#endif // SCREENGRABNATIVE_H
