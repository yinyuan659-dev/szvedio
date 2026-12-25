import QtQuick
import QtMultimedia
import Aifs.Components 1.0

// 鼠标抓拍模式（Q 键）：第三种实时流画面 —— 本机屏幕上跟着鼠标走的一块选区。另外两种是手机、远程控制。
//
// 和手机实时流的关系与 RemoteLiveView 一样：模式开着时本组件盖在实时流窗口里（不透明），退出后隐藏，下面那套原样露出来，
// 手机那边一概不动。和远程不同的是：手机流不用停、已有的截图也不清（每张截图记着自己是从哪路画面来的），所以 Q 可以随便进出。
//
// 抠屏幕、选区、鼠标都在 C++ 的 ScreenGrab（screengrab.h）里；这里只管：画面显示、框旁边那行说明、主窗口缩下去 / 叫回来、
// 什么时候必须退出。截图慢放的来源由 MainPage 换（sourceRequested）。
//
// 远程控制连着的时候不能进：两边都要占用实时流窗口。
Item {
    id: view

    // ===== 主界面绑进来的 =====
    property int captureCount: 0            // 截图网格里现有几张
    property bool slowmoRecording: false

    // ===== 要主界面做的事 =====
    signal sourceRequested(bool screen)     // 截图 / 慢放改从屏幕选区取帧（true）/ 换回手机（false）
    signal hintRequested(string text)

    readonly property bool active: ScreenGrab.active
    readonly property var win: Window.window
    readonly property bool minimized: win ? win.visibility === Window.Minimized : false

    function toggle() {
        if (ScreenGrab.active) {
            ScreenGrab.stop()
            return
        }
        if (RemoteControlStore.liveActive) {
            hintRequested(I18n.t("sg.remote_busy"))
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

    // 鼠标都被这个模式接管了，这几种情况必须让出来，不然点不了：
    readonly property bool remoteLive: RemoteControlStore.liveActive        // 远程控制连上了，实时流窗口归它
    readonly property bool askedByPeer: RcHost.pendingActive                // 有人要控制本机，等着点同意 / 拒绝
    readonly property bool beingControlled: RcHost.incomingActive           // 开始被控制了，要能点到「立即断开」
    onRemoteLiveChanged: if (remoteLive) ScreenGrab.stop()
    onAskedByPeerChanged: if (askedByPeer) ScreenGrab.stop()
    onBeingControlledChanged: if (beingControlled) ScreenGrab.stop()
    Component.onDestruction: ScreenGrab.stop()                              // 退出登录：主界面没了

    // ----- 框旁边那行字：刚进来 / 刚换选区时写清楚怎么用，过几秒只留大小和张数 -----
    Timer { id: helpTimer; interval: 8000 }
    readonly property string sizeText: ScreenGrab.regionWidth + "×" + ScreenGrab.regionHeight
    readonly property string labelText: {
        if (ScreenGrab.selecting) return sizeText
        if (!ScreenFrames.ready) return sizeText + "  " + I18n.t("sg.wait")
        var text = "● " + sizeText
        if (slowmoRecording) text += "  " + I18n.t("m.recording")
        if (helpTimer.running) return text + "  " + I18n.t("sg.help")
        return captureCount > 0 ? text + "  " + I18n.t("sg.count") + captureCount : text
    }
    Binding { target: ScreenGrab; property: "label"; value: view.labelText; when: view.active }
    Binding { target: ScreenGrab; property: "previewOn"; value: !view.minimized }

    property int lastCount: 0
    onCaptureCountChanged: {
        if (active && captureCount > lastCount) ScreenGrab.flash()
        lastCount = captureCount
    }

    // ----- 实时流窗口里显示选区的画面（拉伸铺满，和手机、远程一样）-----
    Rectangle {
        anchors.fill: parent
        visible: view.active
        radius: 4
        color: "#0C0D0F"

        VideoOutput {
            id: output
            anchors.fill: parent
            fillMode: VideoOutput.Stretch
            Component.onCompleted: ScreenGrab.setVideoSink(output.videoSink)
        }

        Rectangle {
            anchors.top: parent.top
            anchors.left: parent.left
            anchors.margins: 10
            width: badgeText.implicitWidth + 24
            height: 28
            radius: 14
            color: "#B3000000"
            Text {
                id: badgeText
                anchors.centerIn: parent
                text: I18n.t("sg.title") + "  " + view.sizeText + "  ·  " + I18n.t("sg.exit")
                font.family: "PingFang HK"
                font.pixelSize: 12
                color: "#FFFFFF"
            }
        }
    }
}
