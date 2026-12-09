import QtQuick

// 远程控制：挂载点（MainPage.qml 里只放这一个组件，铺在顶部导航栏下方那一整块）。
//
// 这里管三件事，都不需要 MainPage 配合：
//   1. 按 RemoteControlStore.open 显示 / 隐藏远程控制页（主界面 ↔ 控制对方中 两个画面）；
//   2. 页面开着时挡住主界面的鼠标和单键快捷键（空格抓拍、数字键列预览、F1–F8 等都是
//      ApplicationShortcut，不挡的话在这页打字 / 以后操作对方电脑都会误触主界面）；
//   3. 本机被控时挂红色提示条（页面没开也显示）。
//
// 页面没开时这里不拦任何鼠标 / 键盘事件，主界面照常用。
FocusScope {
    id: host

    readonly property bool pageOpen: RemoteControlStore.open
    readonly property bool inSession: RemoteControlStore.sessionState === RemoteControlStore.stateConnected

    // ----- 快捷键：焦点在本页时，按键不走主界面的 Shortcut -----
    Keys.onShortcutOverride: function(event) { event.accepted = host.pageOpen }

    // ----- 焦点：页面开着就把键盘焦点留在本页 -----
    // 主界面有些地方会 mainPage.forceActiveFocus()（比如点顶部导航栏空白处拖窗口），
    // 焦点一回主界面，单键快捷键就又生效了，所以发现焦点跑到主界面就拿回来。
    // 弹框（菜单 / 对话框）里的焦点不抢。
    readonly property Item windowFocusItem: Window.activeFocusItem
    onWindowFocusItemChanged: if (pageOpen) Qt.callLater(reclaimFocus)
    onPageOpenChanged: {
        if (!pageOpen) RemoteControlStore.fullscreen = false
        Qt.callLater(syncFocus)                     // 等 visible 绑定生效后再给焦点
    }
    onInSessionChanged: {
        if (!inSession) RemoteControlStore.fullscreen = false
        Qt.callLater(syncFocus)
    }

    // ----- 全屏看对方桌面：窗口全屏 + 本页盖住顶部导航栏；退出时窗口恢复原来的样子 -----
    readonly property bool fullscreen: RemoteControlStore.fullscreen && pageOpen && inSession
    property int visibilityBeforeFullscreen: Window.Windowed
    onFullscreenChanged: {
        var w = Window.window
        if (!w) return
        if (fullscreen) {
            visibilityBeforeFullscreen = w.visibility
            w.showFullScreen()
        } else if (w.visibility === Window.FullScreen) {
            if (visibilityBeforeFullscreen === Window.Maximized) w.showMaximized()
            else w.showNormal()
        }
    }

    function syncFocus() {
        if (pageOpen) {
            if (inSession) session.focusInput()     // 控制画面：键盘直接给对方
            else home.focusFirstInput()
        } else if (parent && activeFocus) {
            parent.forceActiveFocus()               // 关页面：焦点还给主界面
        }
    }

    function focusStrayedToMainUi(item) {
        if (!item) return false
        for (var p = item; p; p = p.parent) {
            if (p === host) return false           // 还在本页
            if (p === host.parent) return true     // 主界面里的别的东西
        }
        for (var a = host.parent; a; a = a.parent)
            if (a === item) return true            // 主界面的外层容器
        return false                               // 弹框里
    }
    function reclaimFocus() {
        if (pageOpen && focusStrayedToMainUi(Window.activeFocusItem)) {
            if (inSession) session.focusInput()
            else page.forceActiveFocus()
        }
    }

    // 进主界面（= 已登录）：向后端登记本机、订阅信令。
    // 仓库是单例，比主界面活得久：退出登录（主界面销毁）时把远程控制收掉，
    // 否则换个账号登录进来页面还开着 / 还连着。
    Component.onCompleted: RemoteControlStore.start()
    Component.onDestruction: RemoteControlStore.reset()

    // ----- 页面 -----
    Rectangle {
        id: page
        anchors.fill: parent
        anchors.topMargin: host.fullscreen ? -host.y : 0   // 全屏：往上盖住顶部导航栏
        visible: host.pageOpen
        color: "#ECEFF1"

        Keys.onShortcutOverride: function(event) { event.accepted = true }

        // 挡住下面的主界面；点空白处让输入框失焦
        MouseArea {
            anchors.fill: parent
            hoverEnabled: true
            acceptedButtons: Qt.AllButtons
            onPressed: host.inSession ? session.focusInput() : page.forceActiveFocus()
            onWheel: function(wheel) { wheel.accepted = true }
        }

        RemoteControlHome {
            id: home
            anchors.fill: parent
            visible: !host.inSession
        }
        RemoteControlSession {
            id: session
            anchors.fill: parent
            visible: host.inSession
        }
    }

    // ----- 本机被控提示条 -----
    RemoteControlBanner {
        anchors.top: parent.top
        anchors.topMargin: 8
        anchors.horizontalCenter: parent.horizontalCenter
        visible: RemoteControlStore.incomingActive && !host.fullscreen   // 全屏控制别人时不挡画面（入口红点还在）
        z: 10
    }
}
