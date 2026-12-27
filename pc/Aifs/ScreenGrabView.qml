import QtQuick
import Aifs.Components 1.0

// 鼠标抓拍模式（Q 键）：录本机屏幕上跟着鼠标走的一块选区，截图 / 慢放从选区取。
//
// 和手机实时流、远程控制同时存在（12-27 用户定的）：实时流窗口照常显示手机 / 对方的画面，抓拍的画面不往里放，
// 只看屏幕上跟着鼠标的那个框；截到的图进截图列表。手机流不停、已有的截图不清（每张记着自己从哪路画面来的）。
//   本机在控制别人：对方的画面照常显示，选区也可以框在上面；
//   本机被别人控制：不退出、录制不断，框让对方也看得到；弹「同意 / 拒绝」时先把鼠标让出来。
//
// 抠屏幕、选区、鼠标都在 C++ 的 ScreenGrab（screengrab.h）里；这里只管：框旁边那行说明、主窗口缩下去 / 叫回来、
// 什么时候让出鼠标。截图慢放的来源由 MainPage 换（sourceRequested）。
Item {
    id: view

    // ===== 主界面绑进来的 =====
    property int captureCount: 0            // 截图网格里现有几张
    property bool slowmoRecording: false

    // ===== 要主界面做的事 =====
    signal sourceRequested(bool screen)     // 截图 / 慢放改从屏幕选区取帧（true）/ 换回手机（false）
    signal hintRequested(string text)

    readonly property bool active: ScreenGrab.active
    visible: false                          // 不显示任何东西，只是逻辑
    readonly property var win: Window.window
    readonly property bool minimized: win ? win.visibility === Window.Minimized : false

    function toggle() {
        if (ScreenGrab.active) {
            ScreenGrab.stop()
            return
        }
        if (!ScreenGrab.start()) hintRequested(I18n.t("sg.failed"))
    }

    // ----- 主窗口：右键缩到任务栏，再按一次右键叫回来；退出模式时也叫回来（截图都在里面）-----
    property int visibilityBefore: Window.Windowed
    function minimizeWindow() {
        visibilityBefore = win.visibility
        win.showMinimized()
    }
    function restoreWindow() {
        if (visibilityBefore === Window.Maximized) win.showMaximized()
        else if (visibilityBefore === Window.FullScreen) win.showFullScreen()
        else win.showNormal()
    }

    Connections {
        target: ScreenGrab
        function onActiveChanged() {
            view.sourceRequested(ScreenGrab.active)
            if (ScreenGrab.active) {
                helpTimer.restart()
            } else if (view.win) {
                if (view.minimized) view.restoreWindow()
                view.win.raise()
                view.win.requestActivate()
            }
        }
        function onSnapRequested() { EventBus.triggerCapture() }
        function onExitRequested() { ScreenGrab.stop() }
        function onMinimizeRequested() {
            if (!view.win) return
            if (view.minimized) view.restoreWindow()
            else view.minimizeWindow()
            focusTimer.restart()
        }
        function onSelectingChanged() { if (ScreenGrab.selecting) helpTimer.restart() }
    }
    // 缩 / 恢复主窗口时系统会把键盘焦点给别人，等它弄完再拿回来，空格和 Q 才一直有用
    Timer { id: focusTimer; interval: 80; onTriggered: ScreenGrab.takeFocus() }

    // ----- 和远程控制的关系 -----
    Binding { target: ScreenGrab; property: "mouseFree"; value: RcHost.pendingActive }      // 有人要控制本机：鼠标还给用户去点同意 / 拒绝
    Binding { target: ScreenGrab; property: "frameShared"; value: RcHost.incomingActive }   // 正被控制：框让对方也看得到
    Component.onDestruction: ScreenGrab.stop()                              // 退出登录：主界面没了

    // ----- 框旁边那行字：刚进来 / 刚换选区时写清楚怎么用，过几秒只留大小和张数 -----
    Timer { id: helpTimer; interval: 8000 }
    readonly property string sizeText: ScreenGrab.regionWidth + "×" + ScreenGrab.regionHeight
    readonly property string labelText: {
        if (ScreenGrab.selecting) return sizeText
        if (!ScreenFrames.ready) return sizeText + "  " + I18n.t("sg.wait")
        var text = "● " + sizeText
        if (slowmoRecording) text += "  " + I18n.t("m.recording")
        if (RcHost.incomingActive) text += "  " + I18n.t("sg.controlled")
        if (helpTimer.running) return text + "  " + I18n.t("sg.help")
        return captureCount > 0 ? text + "  " + I18n.t("sg.count") + captureCount : text
    }
    Binding { target: ScreenGrab; property: "label"; value: view.labelText; when: view.active }

    property int lastCount: 0
    onCaptureCountChanged: {
        if (active && captureCount > lastCount) ScreenGrab.flash()
        lastCount = captureCount
    }
}
