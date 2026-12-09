#ifndef RCINPUT_H
#define RCINPUT_H

#include <QJsonObject>
#include <QPoint>
#include <QRect>
#include <QSet>
#include <QString>

/**
 * 远程控制：键鼠事件的格式 + 被控端注入（Windows SendInput）。
 *
 * 事件是一行 JSON，经 WebRTC 数据通道从控制端发到被控端：
 *   鼠标移动  {"t":"m","x":0.5123,"y":0.3312}            x / y = 在对方正在看的那块屏幕里的相对位置（0~1）
 *   鼠标按键  {"t":"b","b":0,"d":1,"x":..,"y":..}        b = 0 左 / 1 右 / 2 中；d = 1 按下 / 0 松开
 *   滚轮      {"t":"w","dx":0,"dy":120,"x":..,"y":..}    一格 = 120，向上 / 向右为正
 *   键盘      {"t":"k","sc":30,"e":0,"vk":65,"d":1}      sc = 扫描码，e = 扩展键（方向键、右 Ctrl 等），vk 备用
 *
 * 用相对位置而不是像素：被控端发出来的画面可能缩小过（4K → 1080p），控制端窗口大小也随便，
 * 两边都不用知道对方的分辨率。用扫描码而不是字符：输入法、键盘布局都由被控端自己处理。
 *
 * 限制：SendInput 注入不进「以管理员身份运行」的窗口、UAC 弹框、锁屏界面（Windows 的权限隔离）。
 */
class RcInput
{
public:
    // ----- 控制端：组装事件 -----
    static QString mouseMove(double nx, double ny);
    static QString mouseButton(int button, bool down, double nx, double ny);
    static QString wheel(int dx, int dy, double nx, double ny);
    static QString key(int scanCode, bool extended, int virtualKey, bool down);

    // ----- 被控端：注入 -----
    /** 处理一条事件。返回 false = 格式不对，已丢弃 */
    bool inject(const QString &message);
    bool inject(const QJsonObject &event);
    /** 对方看的是哪块屏幕（物理像素，虚拟桌面坐标）；没设过 = 主屏 */
    void setTargetScreen(const QRect &screen) { m_screen = screen; }
    /** 会话结束 / 通道断开：把还按着的键和鼠标键都松开，免得被控端卡着一个 Ctrl 或拖着东西 */
    void releaseAll();

    /**
     * 相对位置 → SendInput 用的绝对坐标（0~65535，相对整个虚拟桌面）。
     * monitor = 被采集的那块屏幕，virtualDesk = 所有屏幕拼起来的范围，单位都是物理像素。
     */
    static QPoint toAbsolute(double nx, double ny, const QRect &monitor, const QRect &virtualDesk);

private:
    QSet<int> m_keysDown;      // sc | (e ? 0x100 : 0)；sc 为 0 时记 0x10000 | vk
    int m_buttonsDown = 0;     // 位 0 左 / 1 右 / 2 中
    QRect m_screen;
};

#endif // RCINPUT_H
