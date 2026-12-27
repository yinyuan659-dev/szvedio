#include "screengrabnative.h"

#ifdef _WIN32

#ifndef NOMINMAX
#define NOMINMAX
#endif
#include <windows.h>

#ifndef CREATE_WAITABLE_TIMER_HIGH_RESOLUTION
#define CREATE_WAITABLE_TIMER_HIGH_RESOLUTION 0x00000002
#endif
#ifndef WDA_EXCLUDEFROMCAPTURE
#define WDA_EXCLUDEFROMCAPTURE 0x00000011
#endif

namespace ScreenGrabNative {

namespace {

const wchar_t *const kClassName = L"PhoenixScreenGrabFrame";

Rect toRect(const RECT &r)
{
    Rect out;
    out.x = r.left;
    out.y = r.top;
    out.w = r.right - r.left;
    out.h = r.bottom - r.top;
    return out;
}

// Windows 10 2004（19041）起才有「窗口不被截屏截到」。更早的系统上同一个值会让截出来的那块变黑，所以必须先看版本
bool canHideFromCapture()
{
    typedef LONG(WINAPI * RtlGetVersionFn)(OSVERSIONINFOW *);
    HMODULE ntdll = GetModuleHandleW(L"ntdll.dll");
    if (!ntdll) return false;
    const auto fn = reinterpret_cast<RtlGetVersionFn>(reinterpret_cast<void *>(GetProcAddress(ntdll, "RtlGetVersion")));
    OSVERSIONINFOW v = {};
    v.dwOSVersionInfoSize = sizeof(v);
    if (!fn || fn(&v) != 0) return false;
    return v.dwMajorVersion > 10 || (v.dwMajorVersion == 10 && v.dwBuildNumber >= 19041);
}

// 两个窗口画什么：框 = 整块涂成一个颜色（中间已经用窗口区域挖空）；说明 = 深色底白字
struct Paint {
    bool border = false;
    COLORREF color = 0;
    HFONT font = nullptr;
    std::wstring text;
};

LRESULT CALLBACK wndProc(HWND hwnd, UINT msg, WPARAM wp, LPARAM lp)
{
    auto *p = reinterpret_cast<Paint *>(GetWindowLongPtrW(hwnd, GWLP_USERDATA));
    switch (msg) {
    case WM_NCHITTEST:
        return HTTRANSPARENT;
    case WM_MOUSEACTIVATE:
        return MA_NOACTIVATE;
    case WM_ERASEBKGND:
        return 1;
    case WM_PAINT: {
        PAINTSTRUCT ps;
        HDC dc = BeginPaint(hwnd, &ps);
        if (dc && p) {
            RECT rc;
            GetClientRect(hwnd, &rc);
            HBRUSH brush = CreateSolidBrush(p->border ? p->color : RGB(24, 26, 30));
            FillRect(dc, &rc, brush);
            DeleteObject(brush);
            if (!p->border) {
                HGDIOBJ old = SelectObject(dc, p->font);
                SetBkMode(dc, TRANSPARENT);
                SetTextColor(dc, RGB(255, 255, 255));
                DrawTextW(dc, p->text.c_str(), -1, &rc, DT_CENTER | DT_VCENTER | DT_SINGLELINE | DT_NOPREFIX);
                SelectObject(dc, old);
            }
        }
        EndPaint(hwnd, &ps);
        return 0;
    }
    case WM_NCDESTROY:
        SetWindowLongPtrW(hwnd, GWLP_USERDATA, 0);
        delete p;
        break;
    default:
        break;
    }
    return DefWindowProcW(hwnd, msg, wp, lp);
}

HWND makeWindow(bool border, bool hideFromCapture)
{
    static bool registered = false;
    if (!registered) {
        WNDCLASSEXW wc = {};
        wc.cbSize = sizeof(wc);
        wc.lpfnWndProc = wndProc;
        wc.hInstance = GetModuleHandleW(nullptr);
        wc.lpszClassName = kClassName;
        registered = RegisterClassExW(&wc) != 0;
    }
    HWND hwnd = CreateWindowExW(WS_EX_TOPMOST | WS_EX_TOOLWINDOW | WS_EX_LAYERED | WS_EX_TRANSPARENT | WS_EX_NOACTIVATE,
                                kClassName, L"", WS_POPUP, 0, 0, 1, 1, nullptr, nullptr, GetModuleHandleW(nullptr), nullptr);
    if (!hwnd) return nullptr;
    auto *p = new Paint;
    p->border = border;
    SetWindowLongPtrW(hwnd, GWLP_USERDATA, reinterpret_cast<LONG_PTR>(p));
    SetLayeredWindowAttributes(hwnd, 0, border ? 255 : 225, LWA_ALPHA);
    if (hideFromCapture) SetWindowDisplayAffinity(hwnd, WDA_EXCLUDEFROMCAPTURE);
    return hwnd;
}

Paint *paintOf(void *hwnd)
{
    return reinterpret_cast<Paint *>(GetWindowLongPtrW(static_cast<HWND>(hwnd), GWLP_USERDATA));
}

} // namespace

bool cursorPos(int *x, int *y)
{
    POINT p;
    if (!GetCursorPos(&p)) return false;    // 锁屏 / UAC 弹框时拿不到
    *x = p.x;
    *y = p.y;
    return true;
}

void setCursorPos(int x, int y)
{
    SetCursorPos(x, y);
}

Rect screenAt(int x, int y)
{
    POINT p = { x, y };
    MONITORINFO info = {};
    info.cbSize = sizeof(info);
    if (GetMonitorInfoW(MonitorFromPoint(p, MONITOR_DEFAULTTONEAREST), &info)) return toRect(info.rcMonitor);
    return virtualScreen();
}

Rect virtualScreen()
{
    Rect r;
    r.x = GetSystemMetrics(SM_XVIRTUALSCREEN);
    r.y = GetSystemMetrics(SM_YVIRTUALSCREEN);
    r.w = GetSystemMetrics(SM_CXVIRTUALSCREEN);
    r.h = GetSystemMetrics(SM_CYVIRTUALSCREEN);
    return r;
}

bool coverWith(void *handle, const Rect &r)
{
    HWND hwnd = static_cast<HWND>(handle);
    // 透明度 Qt 已经设过；这里再设一遍，免得哪个版本没设上，整个屏幕盖成黑的
    SetWindowLongPtrW(hwnd, GWL_EXSTYLE, GetWindowLongPtrW(hwnd, GWL_EXSTYLE) | WS_EX_LAYERED);
    if (!SetLayeredWindowAttributes(hwnd, 0, 1, LWA_ALPHA)) return false;
    for (int i = 0; i < 4; ++i) {
        SetWindowPos(hwnd, HWND_TOPMOST, r.x, r.y, r.w, r.h, SWP_NOACTIVATE | SWP_NOOWNERZORDER);
        RECT now;
        if (GetWindowRect(hwnd, &now) && now.left == r.x && now.top == r.y
            && now.right - now.left == r.w && now.bottom - now.top == r.h) return true;
    }
    return false;
}

// ==================== 抠屏幕 ====================

Grabber::Grabber()
{
    HDC screen = GetDC(nullptr);
    m_screen = screen;
    m_mem = screen ? CreateCompatibleDC(screen) : nullptr;
    if (m_mem) {
        SetStretchBltMode(static_cast<HDC>(m_mem), HALFTONE);
        SetBrushOrgEx(static_cast<HDC>(m_mem), 0, 0, nullptr);
    }
}

Grabber::~Grabber()
{
    release();
    if (m_mem) DeleteDC(static_cast<HDC>(m_mem));
    if (m_screen) ReleaseDC(nullptr, static_cast<HDC>(m_screen));
}

void Grabber::release()
{
    if (m_bitmap) {
        SelectObject(static_cast<HDC>(m_mem), static_cast<HGDIOBJ>(m_oldBitmap));
        DeleteObject(static_cast<HGDIOBJ>(m_bitmap));
    }
    m_bitmap = nullptr;
    m_bits = nullptr;
    m_size = Size();
}

bool Grabber::grab(const Rect &src, Size out)
{
    if (!m_mem || src.w <= 0 || src.h <= 0 || out.w <= 0 || out.h <= 0) return false;
    HDC mem = static_cast<HDC>(m_mem);
    HDC screen = static_cast<HDC>(m_screen);
    if (!m_bitmap || out.w != m_size.w || out.h != m_size.h) {
        release();
        BITMAPINFO bi = {};
        bi.bmiHeader.biSize = sizeof(bi.bmiHeader);
        bi.bmiHeader.biWidth = out.w;
        bi.bmiHeader.biHeight = -out.h;         // 负数 = 从上往下存
        bi.bmiHeader.biPlanes = 1;
        bi.bmiHeader.biBitCount = 32;
        bi.bmiHeader.biCompression = BI_RGB;
        void *bits = nullptr;
        HBITMAP bitmap = CreateDIBSection(screen, &bi, DIB_RGB_COLORS, &bits, nullptr, 0);
        if (!bitmap || !bits) {
            if (bitmap) DeleteObject(bitmap);
            return false;
        }
        m_oldBitmap = SelectObject(mem, bitmap);
        m_bitmap = bitmap;
        m_bits = static_cast<unsigned char *>(bits);
        m_size = out;
    }
    // 不加 CAPTUREBLT：桌面合成一直开着，半透明窗口本来就在里面；加了鼠标会闪
    const BOOL ok = (src.w == out.w && src.h == out.h)
        ? BitBlt(mem, 0, 0, out.w, out.h, screen, src.x, src.y, SRCCOPY)
        : StretchBlt(mem, 0, 0, out.w, out.h, screen, src.x, src.y, src.w, src.h, SRCCOPY);
    if (!ok) return false;                      // 锁屏 / UAC 弹框
    GdiFlush();
    return true;
}

// ==================== 按帧率醒 ====================

Pacer::Pacer()
{
    LARGE_INTEGER f;
    QueryPerformanceFrequency(&f);
    m_freq = f.QuadPart;
    m_timer = CreateWaitableTimerExW(nullptr, nullptr, CREATE_WAITABLE_TIMER_HIGH_RESOLUTION, TIMER_ALL_ACCESS);
    if (!m_timer) m_timer = CreateWaitableTimerExW(nullptr, nullptr, 0, TIMER_ALL_ACCESS);   // Win10 1803 之前没有高精度的
}

Pacer::~Pacer()
{
    if (m_timer) CloseHandle(m_timer);
}

void Pacer::waitNext(int fps)
{
    LARGE_INTEGER now;
    QueryPerformanceCounter(&now);
    const long long step = m_freq / (fps > 0 ? fps : 1);
    m_next += step;
    if (m_next < now.QuadPart) {                // 刚开始，或者这一帧抠得太慢：从现在重新算，不追着补
        m_next = now.QuadPart;
        SwitchToThread();
        return;
    }
    if (m_next > now.QuadPart + step) m_next = now.QuadPart + step;
    const long long left = m_next - now.QuadPart;
    LARGE_INTEGER due;
    due.QuadPart = -(left * 10000000 / m_freq);  // 负数 = 从现在算起，单位 100 纳秒
    if (due.QuadPart == 0) return;
    if (m_timer && SetWaitableTimer(m_timer, &due, 0, nullptr, nullptr, FALSE)) {
        WaitForSingleObject(m_timer, 1000);
    } else {
        Sleep(DWORD(left * 1000 / m_freq));
    }
}

// ==================== 框和说明 ====================

bool Frame::create()
{
    if (m_border) return true;
    m_canHide = canHideFromCapture();
    m_hidden = m_canHide && !m_capturable;
    HDC screen = GetDC(nullptr);
    m_scale = screen ? GetDeviceCaps(screen, LOGPIXELSY) * 100 / 96 : 100;
    if (screen) ReleaseDC(nullptr, screen);
    m_font = CreateFontW(-(14 * m_scale / 100), 0, 0, 0, FW_NORMAL, FALSE, FALSE, FALSE, DEFAULT_CHARSET,
                         OUT_DEFAULT_PRECIS, CLIP_DEFAULT_PRECIS, CLEARTYPE_QUALITY, DEFAULT_PITCH | FF_DONTCARE,
                         L"Microsoft YaHei UI");
    m_border = makeWindow(true, m_hidden);
    m_label = makeWindow(false, m_hidden);
    if (m_label) paintOf(m_label)->font = static_cast<HFONT>(m_font);
    if (!m_border || !m_label) {
        destroy();
        return false;
    }
    return true;
}

void Frame::setCapturable(bool on)
{
    if (m_capturable == on) return;
    m_capturable = on;
    m_hidden = m_canHide && !on;
    if (!m_border || !m_canHide) return;
    const DWORD affinity = on ? WDA_NONE : WDA_EXCLUDEFROMCAPTURE;
    SetWindowDisplayAffinity(static_cast<HWND>(m_border), affinity);
    SetWindowDisplayAffinity(static_cast<HWND>(m_label), affinity);
}

void Frame::destroy()
{
    if (m_border) DestroyWindow(static_cast<HWND>(m_border));
    if (m_label) DestroyWindow(static_cast<HWND>(m_label));
    if (m_font) DeleteObject(static_cast<HGDIOBJ>(m_font));
    m_border = m_label = m_font = nullptr;
    m_borderSize = m_labelSize = Size();
    m_text.clear();
    m_labelShown = false;
}

void Frame::update(const Rect &region, const Rect &screen, unsigned rgb, const std::wstring &label)
{
    if (!m_border || region.w <= 0 || region.h <= 0) return;
    HWND border = static_cast<HWND>(m_border);
    HWND tip = static_cast<HWND>(m_label);
    const int t = 2 * m_scale / 100 + 1;        // 框的粗细

    // ----- 框：整个窗口比选区大一圈，中间按选区挖空 -----
    const Size outer{ region.w + 2 * t, region.h + 2 * t };
    if (rgb != m_rgb) {
        m_rgb = rgb;
        paintOf(m_border)->color = RGB((rgb >> 16) & 0xFF, (rgb >> 8) & 0xFF, rgb & 0xFF);
        InvalidateRect(border, nullptr, FALSE);
    }
    const bool resized = outer.w != m_borderSize.w || outer.h != m_borderSize.h;
    if (resized) {
        m_borderSize = outer;
        HRGN ring = CreateRectRgn(0, 0, outer.w, outer.h);
        HRGN hole = CreateRectRgn(t, t, t + region.w, t + region.h);
        CombineRgn(ring, ring, hole, RGN_DIFF);
        DeleteObject(hole);
        SetWindowRgn(border, ring, FALSE);      // ring 从此归系统管
        InvalidateRect(border, nullptr, FALSE);
    }
    SetWindowPos(border, HWND_TOPMOST, region.x - t, region.y - t, outer.w, outer.h,
                 SWP_NOACTIVATE | SWP_SHOWWINDOW | (resized ? 0 : SWP_NOSIZE));

    // ----- 说明：优先放选区下面，放不下放上面；上下都没地方时，截不到它的系统上才放进选区里 -----
    if (label != m_text) {
        m_text = label;
        paintOf(m_label)->text = label;
        HDC dc = GetDC(tip);
        HGDIOBJ old = SelectObject(dc, static_cast<HGDIOBJ>(m_font));
        SIZE s = {};
        GetTextExtentPoint32W(dc, label.c_str(), int(label.size()), &s);
        SelectObject(dc, old);
        ReleaseDC(tip, dc);
        m_labelSize = Size{ int(s.cx) + 20 * m_scale / 100, int(s.cy) + 10 * m_scale / 100 };
        InvalidateRect(tip, nullptr, FALSE);
    }
    const int gap = t + 4;
    int y = region.bottom() + gap;
    bool show = !label.empty();
    if (y + m_labelSize.h > screen.bottom()) {
        y = region.y - gap - m_labelSize.h;
        if (y < screen.y) {
            y = region.bottom() - m_labelSize.h - gap;
            show = show && m_hidden;
        }
    }
    int x = region.x;
    if (x + m_labelSize.w > screen.right()) x = screen.right() - m_labelSize.w;
    if (x < screen.x) x = screen.x;
    if (show) {
        SetWindowPos(tip, HWND_TOPMOST, x, y, m_labelSize.w, m_labelSize.h, SWP_NOACTIVATE | SWP_SHOWWINDOW);
    } else if (m_labelShown) {
        ShowWindow(tip, SW_HIDE);
    }
    m_labelShown = show;
}

} // namespace ScreenGrabNative

#else   // ---------- 不是 Windows：空实现 ----------

namespace ScreenGrabNative {
bool cursorPos(int *, int *) { return false; }
void setCursorPos(int, int) {}
Rect screenAt(int, int) { return Rect(); }
Rect virtualScreen() { return Rect(); }
bool coverWith(void *, const Rect &) { return false; }
Grabber::Grabber() {}
Grabber::~Grabber() {}
void Grabber::release() {}
bool Grabber::grab(const Rect &, Size) { return false; }
Pacer::Pacer() {}
Pacer::~Pacer() {}
void Pacer::waitNext(int) {}
bool Frame::create() { return false; }
void Frame::setCapturable(bool) {}
void Frame::destroy() {}
void Frame::update(const Rect &, const Rect &, unsigned, const std::wstring &) {}
} // namespace ScreenGrabNative

#endif
