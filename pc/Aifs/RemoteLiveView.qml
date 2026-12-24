import QtQuick
import QtMultimedia
import Aifs.Components 1.0

// 远程控制：对方电脑的画面，显示在主界面的「实时流窗口」里（远程版的实时流）。
//
// 和手机实时流的关系（用户 12-12 定的：同一个窗口，代码分开，各自好维护）：
//   - 手机那套（MainPage.qml 里的 liveVideoPlayer、各种遮罩、liveControlBar / OtgLiveControlBar）一概不动。
//     远程连上后，本组件在实时流窗口里**盖在它们上面**（不透明、鼠标事件不往下漏）；断开后本组件隐藏，
//     下面那套原样露出来。所以手机那边不需要为远程写任何「现在是不是远程」的判断。
//   - 远程连着的时候手机那路流是停掉的，断开后自动恢复。停 / 恢复、清截图慢放是主界面的事：这里只发信号
//     （holdPhoneRequested / releasePhoneRequested / clearCapturesRequested），MainPage 接到它现成的实现上。
//   - MainPage.qml 里只有一处挂载（livePanel 里，铺满，z 高于那里的整窗悬停检测层）。界面和逻辑一律写在
//     RemoteLive*.qml 里，不要加到 MainPage.qml。
//
// 截图 / 慢放：和手机共用同一套（CaptureManager / SlowMotionPlayer，截图网格、慢放窗口都是原来的），只是连上后
// 把它们的数据源换成对方电脑的画面（C++ 的 RcFrameSource），断开时换回手机。切换前后各清一次，两边的帧不会混。
//
// 镜像 / 旋转 / 放大：主界面的截图、慢放本来就跟着 MainPage 那组「本地画面变换」走，所以远程期间直接用那一组
// （连上时 MainPage 把手机的存起来、归零，断开时还原），截图慢放的方向和放大自动和这里一致。
//
// 这里有什么：对方画面 + 收键鼠的那层（RcInputArea）+ 各种提示（等画面、重连、只看不操作、传文件进度、
// 拖文件进来发送）+ 下面一排自己的按钮（RemoteLiveControlBar）+ 全屏 + 断开前的确认。
// 状态只读写 RemoteControlStore。
//
// 键盘鼠标归谁（用户 12-12 定的）：跟着「键鼠控制」开关走。
//   开着：鼠标在画面上 = 操作对方；鼠标一进画面，键盘也给对方（主界面的空格 / 数字键等快捷键这时不响应）。
//         截图 / 慢放点下面的按钮。
//   关着：和看手机一样。左键 / 空格截图，滚轮放大，主界面的快捷键照常用。
Item {
    id: view

    // ===== 主界面绑进来的两个事实（这里只转给 RemoteControlStore，供连接 / 断开前的确认框用）=====
    property bool phoneLiveOn: false        // 手机画面正在播
    property int captureCount: 0            // 现有的截图张数（慢放有内容也算 1）

    property bool slowmoRecording: false    // 慢放正在录
    // 本地画面变换（主界面那组的当前值）。平移按「占画面区宽 / 高的比例」给，因为这里和手机画面区的大小不一样
    property real viewZoom: 1.0
    property real viewPanX: 0
    property real viewPanY: 0
    property int viewRotation: 0            // 0 / 90 / 180 / 270
    property string viewMirror: "none"      // none / horizontal / vertical

    // ===== 要主界面做的事 =====
    signal holdPhoneRequested()             // 远程画面要占用实时流窗口了：停掉手机那路流、清屏
    signal releasePhoneRequested()          // 远程结束：手机那路流可以恢复了
    signal clearCapturesRequested()         // 画面来源换了（手机 ↔ 远程）：清空截图和慢放
    signal captureSourceRequested(bool remote)              // 截图 / 慢放改从哪边取帧（一定在清空之后发）
    signal slowmoToggleRequested()                          // 慢放：开始录 / 停止录
    signal wheelZoomRequested(bool zoomIn, real rx, real ry)   // 滚轮放大：rx / ry = 鼠标在画面区里的位置（0–1）
    signal zoomResetRequested()
    signal mirrorRequested(string mode)
    signal rotateRequested()                                // 顺时针再转 90°

    readonly property bool active: RemoteControlStore.liveActive
    readonly property bool fullscreenOn: active && RemoteControlStore.fullscreen
    // 全屏时按钮栏平时收起：刚进全屏露 2.5 秒，之后鼠标碰到屏幕最下沿才出来
    readonly property bool barShown: !fullscreenOn || bottomEdge.hovered || barHover.hovered || barPeek.running

    Binding { target: RemoteControlStore; property: "phoneLiveOn"; value: view.phoneLiveOn }
    Binding { target: RemoteControlStore; property: "captureCount"; value: view.captureCount }

    // 把键盘焦点交给画面（之后按键发给对方；键鼠控制关着时这层不吞快捷键，给了也不影响主界面）
    function focusInput() { if (active) inputArea.forceActiveFocus() }

    function capture() {
        if (!RemoteControlStore.captureReady) { showHint(I18n.t("rc.snap_wait")); return }
        EventBus.triggerCapture()
        if (fullscreenOn) showHint(I18n.t("rc.snap_done"))   // 全屏时看不到截图网格，说一声
    }

    function showHint(text) {
        hintText.text = text
        hint.opacity = 1
        hintTimer.restart()
    }

    // 远程是被动结束的（对方断开 / 掉线 / 关了开关…）：远程控制页这时是关着的，原因在实时流窗口里提示几秒
    function showEndNotice() {
        var key = RemoteControlStore.connectError
        if (key === "" || RemoteControlStore.liveActive) return
        endText.text = I18n.t("rc.live_ended") + I18n.t(key)
        endTimer.restart()
    }

    onActiveChanged: {
        leaveBox.dismiss()
        if (active) {
            endTimer.stop()
            view.holdPhoneRequested()
            view.clearCapturesRequested()
            view.captureSourceRequested(true)
            Qt.callLater(view.focusInput)
        } else {
            RemoteControlStore.fullscreen = false
            view.clearCapturesRequested()
            view.captureSourceRequested(false)
            view.releasePhoneRequested()
            Qt.callLater(view.showEndNotice)      // 等结束原因也写进仓库之后再读
        }
    }

    // ----- 全屏：窗口全屏 + 画面那一块改挂到窗口上铺满；退出时窗口恢复原来的样子 -----
    property int visibilityBeforeFullscreen: Window.Windowed
    function leaveWindowFullscreen() {
        var w = view.Window.window
        if (!w || w.visibility !== Window.FullScreen) return
        if (visibilityBeforeFullscreen === Window.Maximized) w.showMaximized()
        else w.showNormal()
    }
    onFullscreenOnChanged: {
        var w = view.Window.window
        if (!w) return
        if (fullscreenOn) {
            visibilityBeforeFullscreen = w.visibility
            w.showFullScreen()
            barPeek.restart()
        } else {
            leaveWindowFullscreen()
        }
        Qt.callLater(view.focusInput)
    }
    // 全屏着的时候主界面被销毁（退出登录）：窗口不能留在全屏
    Component.onDestruction: if (fullscreenOn) leaveWindowFullscreen()
    Timer { id: barPeek; interval: 2500 }

    // ---------- 盖住实时流窗口里手机那一套（画面、遮罩、按钮）；鼠标事件不往下漏 ----------
    Rectangle {
        id: cover
        anchors.fill: parent
        visible: view.active
        radius: 4
        color: "#0C0D0F"

        MouseArea {
            anchors.fill: parent
            hoverEnabled: true
            acceptedButtons: Qt.AllButtons
            onPressed: view.focusInput()
            onWheel: function(wheel) { wheel.accepted = true }
        }
    }

    // ---------- 画面 + 按钮栏。平时在 cover 里；全屏时改挂到窗口上（z 低于 Main.qml 里本机被控的同意框 9000）----------
    Item {
        id: stage
        parent: (view.fullscreenOn && view.Window.contentItem) ? view.Window.contentItem : cover
        anchors.fill: parent
        z: 8000
        visible: view.active

        Rectangle { anchors.fill: parent; color: "#0C0D0F"; radius: view.fullscreenOn ? 0 : 4 }
        // 全屏时盖着整个窗口：别让鼠标漏到下面的主界面
        MouseArea {
            anchors.fill: parent
            hoverEnabled: true
            acceptedButtons: Qt.AllButtons
            onPressed: view.focusInput()
            onWheel: function(wheel) { wheel.accepted = true }
        }

        // ----- 对方桌面 -----
        Item {
            id: picture
            anchors.fill: parent
            anchors.bottomMargin: view.fullscreenOn ? 0 : barStrip.height
            clip: true      // 放大后不要画到按钮栏和窗口外面去

            // 会被镜像 / 旋转 / 放大的那一层：画面和收键鼠的层都放在里面，鼠标位置由 Qt 按同一个变换换算回去，
            // 所以镜像、旋转、放大以后点哪里还是对方屏幕上的哪里。
            // 变换的写法和手机画面（MainPage 的 liveVideoPlayer）、慢放窗口一致，三处看到的方向才一样。
            Item {
                id: surface
                readonly property bool sideways: view.viewRotation === 90 || view.viewRotation === 270
                width: sideways ? picture.height : picture.width
                height: sideways ? picture.width : picture.height
                x: (picture.width - width) / 2 + view.viewPanX * picture.width
                y: (picture.height - height) / 2 + view.viewPanY * picture.height
                transform: [
                    Rotation {
                        origin.x: surface.width / 2
                        origin.y: surface.height / 2
                        angle: view.viewRotation
                    },
                    Scale {
                        origin.x: surface.width / 2
                        origin.y: surface.height / 2
                        xScale: view.viewMirror === "horizontal" ? -view.viewZoom : view.viewZoom
                        yScale: view.viewMirror === "vertical" ? -view.viewZoom : view.viewZoom
                    }
                ]

                // 对方画面：RcBackend 解码后直接送到这个 VideoOutput（按比例缩放，不拉伸）
                VideoOutput {
                    id: remoteVideo
                    anchors.fill: parent
                    fillMode: VideoOutput.PreserveAspectFit
                    Component.onCompleted: RemoteControlStore.setVideoSink(remoteVideo.videoSink)
                }

                // 鼠标 / 键盘 → 对方。盖在画面上，按画面实际占的矩形（去掉黑边）换算位置
                RcInputArea {
                    id: inputArea
                    anchors.fill: remoteVideo
                    contentRect: remoteVideo.contentRect
                    active: RemoteControlStore.inputEnabled && RemoteControlStore.inputAvailable
                }
            }

            // 键鼠控制关着：和看手机一样，左键截图、滚轮放大
            MouseArea {
                anchors.fill: parent
                visible: !RemoteControlStore.inputEnabled
                hoverEnabled: true
                onClicked: view.capture()
                onWheel: function(wheel) {
                    wheel.accepted = true
                    if (wheel.angleDelta.y !== 0 && width > 0 && height > 0)
                        view.wheelZoomRequested(wheel.angleDelta.y > 0, wheel.x / width, wheel.y / height)
                }
            }

            // 连上了但第一帧还没到
            Text {
                visible: RemoteControlStore.videoWidth === 0
                anchors.centerIn: parent
                text: I18n.t("rc.desk_hint")
                font.family: "PingFang HK"
                font.pixelSize: 14
                color: "#607D8B"
            }

            // 键盘现在是发给对方的：画面四周一圈绿线
            Rectangle {
                anchors.fill: parent
                visible: inputArea.active && inputArea.activeFocus
                color: "transparent"
                border.width: 2
                border.color: "#4CAF50"
            }

            // 把文件拖到画面上 = 发给对方（不挡鼠标，只管拖放）
            DropArea {
                id: fileDrop
                anchors.fill: parent
                onDropped: function(drop) {
                    if (!drop.hasUrls) return
                    RemoteControlStore.sendFiles(drop.urls)
                    drop.accept()
                    view.focusInput()
                }
            }
            Rectangle {
                visible: fileDrop.containsDrag
                anchors.fill: parent
                color: "#331565C0"
                border.color: "#64B5F6"
                border.width: 2
                Text {
                    anchors.centerIn: parent
                    text: I18n.t("rc.drop_hint")
                    font.family: "PingFang HK"
                    font.pixelSize: 16
                    color: "#FFFFFF"
                }
            }

            // 画面断了、正在自动重连：画面停在最后一帧，盖一层说明
            Rectangle {
                visible: RemoteControlStore.reconnecting
                anchors.fill: parent
                color: "#99000000"
                Text {
                    anchors.centerIn: parent
                    width: parent.width - 24
                    horizontalAlignment: Text.AlignHCenter
                    wrapMode: Text.Wrap
                    text: I18n.t("rc.reconnecting")
                    font.family: "PingFang HK"
                    font.pixelSize: 16
                    color: "#FFFFFF"
                }
            }

            // 现在操作不了对方时，明说原因
            Rectangle {
                visible: RemoteControlStore.videoWidth > 0 && !inputArea.active && !RemoteControlStore.reconnecting
                anchors.top: parent.top
                anchors.topMargin: 10
                anchors.horizontalCenter: parent.horizontalCenter
                width: Math.min(parent.width - 16, viewOnlyText.implicitWidth + 28)
                height: 28
                radius: 14
                color: "#B3000000"
                Text {
                    id: viewOnlyText
                    anchors.centerIn: parent
                    width: parent.width - 20
                    horizontalAlignment: Text.AlignHCenter
                    elide: Text.ElideRight
                    text: RemoteControlStore.inputAvailable ? I18n.t("rc.view_only") : I18n.t("rc.input_wait")
                    font.family: "PingFang HK"
                    font.pixelSize: 12
                    color: "#FFFFFF"
                }
            }

            // 传文件：正在发的进度 / 刚结束那个的结果
            Rectangle {
                id: filePill
                readonly property bool sending: RemoteControlStore.fileActive
                visible: sending || RemoteControlStore.fileNoticeKey !== ""
                anchors.bottom: parent.bottom
                anchors.bottomMargin: 18
                anchors.horizontalCenter: parent.horizontalCenter
                width: Math.min(parent.width - 40, fileRow.implicitWidth + 32)
                height: 36
                radius: 18
                color: "#E6101216"
                border.color: sending ? "#1565C0" : (RemoteControlStore.fileNoticeKey === "rc.file_done" ? "#2E7D32" : "#C62828")
                border.width: 1

                // 进度底色
                Rectangle {
                    visible: filePill.sending
                    anchors.left: parent.left
                    anchors.top: parent.top
                    anchors.bottom: parent.bottom
                    anchors.margins: 1
                    width: Math.max(height, (parent.width - 2) * RemoteControlStore.filePercent / 100)
                    radius: 17
                    color: "#551565C0"
                }
                Row {
                    id: fileRow
                    anchors.centerIn: parent
                    spacing: 12
                    Text {
                        anchors.verticalCenter: parent.verticalCenter
                        width: Math.min(implicitWidth, Math.max(60, picture.width - 140))
                        elide: Text.ElideMiddle
                        text: filePill.sending
                              ? I18n.t("rc.file_sending") + RemoteControlStore.fileName + "  " + RemoteControlStore.filePercent + "%"
                                + (RemoteControlStore.filePending > 0
                                   ? I18n.t("rc.file_more_prefix") + RemoteControlStore.filePending + I18n.t("rc.file_more_suffix") : "")
                              : (RemoteControlStore.fileNoticeKey !== ""
                                 ? I18n.t(RemoteControlStore.fileNoticeKey) + RemoteControlStore.fileNoticeArg : "")
                        font.family: "PingFang HK"
                        font.pixelSize: 13
                        color: "#FFFFFF"
                    }
                    Text {
                        visible: filePill.sending
                        anchors.verticalCenter: parent.verticalCenter
                        text: I18n.t("rc.file_cancel")
                        font.family: "PingFang HK"
                        font.pixelSize: 13
                        font.underline: true
                        color: "#90CAF9"
                        MouseArea {
                            anchors.fill: parent
                            anchors.margins: -8
                            cursorShape: Qt.PointingHandCursor
                            onClicked: RemoteControlStore.cancelFiles()
                        }
                    }
                }
            }

            // 一句话提示（做不了的功能等）
            Rectangle {
                id: hint
                opacity: 0
                visible: opacity > 0
                anchors.bottom: parent.bottom
                anchors.bottomMargin: 64
                anchors.horizontalCenter: parent.horizontalCenter
                width: Math.min(parent.width - 16, hintText.implicitWidth + 36)
                height: Math.max(36, hintText.implicitHeight + 16)
                radius: 18
                color: "#E0000000"
                Behavior on opacity { NumberAnimation { duration: 200 } }
                Text {
                    id: hintText
                    anchors.centerIn: parent
                    width: Math.min(implicitWidth, picture.width - 52)
                    horizontalAlignment: Text.AlignHCenter
                    wrapMode: Text.Wrap
                    font.family: "PingFang HK"
                    font.pixelSize: 13
                    color: "#FFFFFF"
                }
                Timer { id: hintTimer; interval: 3000; onTriggered: hint.opacity = 0 }
            }
        }

        // ----- 底部按钮栏：平时固定在画面下面（不压着对方的任务栏）；全屏时盖在画面上、自动收起 -----
        Rectangle {
            id: barStrip
            z: 20
            width: parent.width
            height: 44
            y: view.barShown ? parent.height - height : parent.height
            color: "#17181C"
            Behavior on y { NumberAnimation { duration: 150 } }

            HoverHandler { id: barHover }
            // 按钮栏空白处的点击不要漏到下面的画面上（全屏时按钮栏盖着画面）
            MouseArea { anchors.fill: parent; acceptedButtons: Qt.AllButtons; onWheel: function(wheel) { wheel.accepted = true } }

            RemoteLiveControlBar {
                anchors.left: parent.left
                anchors.right: parent.right
                anchors.leftMargin: 10
                anchors.rightMargin: 10
                anchors.verticalCenter: parent.verticalCenter
                slowmoRecording: view.slowmoRecording
                viewZoom: view.viewZoom
                viewRotation: view.viewRotation
                viewMirror: view.viewMirror
                onActed: view.focusInput()
                onCaptureRequested: view.capture()
                onSlowmoRequested: {
                    if (!view.slowmoRecording && !RemoteControlStore.captureReady) view.showHint(I18n.t("rc.snap_wait"))
                    else view.slowmoToggleRequested()
                }
                onZoomResetRequested: view.zoomResetRequested()
                onMirrorRequested: function(mode) { view.mirrorRequested(mode) }
                onRotateRequested: view.rotateRequested()
                onHintRequested: function(text) { view.showHint(text) }
                onDisconnectRequested: {
                    // 断开会清掉这次的截图和慢放：有东西才问
                    if (view.captureCount > 0) leaveBox.ask()
                    else RemoteControlStore.disconnect()
                }
            }
        }

        // 全屏时屏幕最下沿 3 像素：鼠标碰到就把按钮栏放出来
        Item {
            z: 30
            anchors.left: parent.left
            anchors.right: parent.right
            anchors.bottom: parent.bottom
            height: 3
            visible: view.fullscreenOn
            HoverHandler { id: bottomEdge }
        }

        RemoteConfirmBox {
            id: leaveBox
            title: I18n.t("rc.live_leave_title")
            text: I18n.t("rc.live_leave_text")
            okText: I18n.t("rc.disconnect")
            cancelText: I18n.t("rc.btn_cancel")
            danger: true
            onAccepted: RemoteControlStore.disconnect()
            onRejected: view.focusInput()
        }
    }

    // ---------- 远程被动结束后的提示（这时本组件其余部分已经隐藏，下面是手机那套）----------
    Rectangle {
        visible: endTimer.running
        anchors.top: parent.top
        anchors.topMargin: 12
        anchors.horizontalCenter: parent.horizontalCenter
        width: Math.min(parent.width - 24, endText.implicitWidth + 32)
        height: 30
        radius: 15
        color: "#E0000000"
        Text {
            id: endText
            anchors.centerIn: parent
            width: parent.width - 24
            horizontalAlignment: Text.AlignHCenter
            elide: Text.ElideRight
            font.family: "PingFang HK"
            font.pixelSize: 12
            color: "#FFFFFF"
        }
        Timer { id: endTimer; interval: 6000 }
    }
}
