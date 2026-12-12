#ifndef RCINPUTAREA_H
#define RCINPUTAREA_H

#include <QHash>
#include <QQuickItem>
#include <QSet>

/**
 * 远程控制：控制端盖在对方画面上的一层（QML 里的 RcInputArea），把鼠标 / 键盘事件变成
 * RcInput 的事件交给 RcBackend 发走。本身不画任何东西。
 *
 *   contentRect = 画面实际占的矩形（VideoOutput.contentRect，画面按比例缩放后四周可能有黑边），
 *                 鼠标位置按它换算成对方屏幕里的相对位置；点在黑边上不算。
 *   active      = 是否把事件发给对方（按钮栏的「键鼠控制」开关 + 数据通道已打开）。
 *                 开着：鼠标进画面就拿键盘焦点，拿着焦点时主界面的单键快捷键不响应（按键都发给对方）；
 *                 关着：只看，不拿焦点、不拦快捷键。
 *
 * 为什么用 C++ 而不是 QML 的 MouseArea + Keys：QML 的按键事件拿不到扫描码以外的原生信息，
 * 也拦不住 Alt+F4 把本机窗口关掉。
 *
 * 这一版管不了的键（被本机系统先拿走，到不了这里）：Win 键、Alt+Tab、Ctrl+Alt+Del、Ctrl+Shift+Esc。
 */
class RcInputArea : public QQuickItem
{
    Q_OBJECT
    Q_PROPERTY(QRectF contentRect READ contentRect WRITE setContentRect NOTIFY contentRectChanged)
    Q_PROPERTY(bool active READ active WRITE setActive NOTIFY activeChanged)

public:
    explicit RcInputArea(QQuickItem *parent = nullptr);

    QRectF contentRect() const { return m_contentRect; }
    void setContentRect(const QRectF &rect);
    bool active() const { return m_active; }
    void setActive(bool active);

signals:
    void contentRectChanged();
    void activeChanged();

protected:
    bool event(QEvent *event) override;
    bool eventFilter(QObject *watched, QEvent *event) override;
    void itemChange(ItemChange change, const ItemChangeData &value) override;
    void mousePressEvent(QMouseEvent *event) override;
    void mouseReleaseEvent(QMouseEvent *event) override;
    void mouseMoveEvent(QMouseEvent *event) override;
    void hoverEnterEvent(QHoverEvent *event) override;
    void hoverMoveEvent(QHoverEvent *event) override;
    void wheelEvent(QWheelEvent *event) override;
    void keyPressEvent(QKeyEvent *event) override;
    void keyReleaseEvent(QKeyEvent *event) override;
    void focusOutEvent(QFocusEvent *event) override;

private:
    bool normalized(const QPointF &pos, double *nx, double *ny, bool clampOutside) const;
    void sendKey(int scanCode, bool extended, int virtualKey, bool down);
    void releaseEverything();
    void takeKeyboard();

    QRectF m_contentRect;
    bool m_active = false;
    QSet<int> m_keysDown;       // sc | (ext ? 0x100 : 0)，值里顺带存 vk：见 .cpp
    QHash<int, int> m_keyVk;
    int m_buttonsDown = 0;
    QPointF m_lastPos;
};

#endif // RCINPUTAREA_H
