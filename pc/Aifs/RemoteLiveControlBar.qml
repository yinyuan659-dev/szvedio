import QtQuick
import QtQuick.Layouts

// 远程控制：实时流窗口里浮在「对方电脑画面」下方的那一排按钮（远程版的底部按钮栏）。
//
// 和手机那两排（MainPage 里的 liveControlBar、OtgLiveControlBar.qml）是并列的第三排：外观共用
// LiveBarButton / LiveBarMenu，内容全是远程控制自己的——
//   画质四档（流畅 / 标准 / 高清 / 原画。不是手机的「档位」：没有会员判断，读写只走 RemoteControlStore）、
//   键鼠控制开关、换屏幕、截图、慢放、镜像、旋转、放大倍数、全屏、传文件、Ctrl+Alt+Del（做不了，点了给说明）、断开。
// 会话的事只读写 RemoteControlStore；截图、慢放、镜像这些和手机共用的，只发信号，由 RemoteLiveView 往外转。
// 不碰 MainPage，也不碰手机那两排。
//
// 从左到右（12-24 用户定的）：正在控制 → 画质 → 键鼠控制 →（屏幕）→ 截图 → 慢放 → 鼠标抓拍 → 镜像 → 旋转 →（倍数）→
// 全屏 → 传文件 → Ctrl+Alt+Del → 断开。半透明，没有底条。
// 放不下时先藏「正在控制」，再把 鼠标抓拍 / 镜像 / 旋转 / 恢复大小 / 传文件 / Ctrl+Alt+Del 收进「更多」，再窄连「全屏」也收进去。
// 帧率、分辨率、线路、网络、对方识别码不在这一排：点画面右上角的 ⓘ 看（RemoteLiveView）。
RowLayout {
    id: bar

    spacing: 6

    // 由 RemoteLiveView 绑进来
    property bool slowmoRecording: false
    property real viewZoom: 1.0
    property int viewRotation: 0
    property string viewMirror: "none"

    signal acted()                      // 点完一个按钮：让画面把键盘焦点拿回去（键盘继续发给对方）
    signal hintRequested(string text)   // 要显示一句提示
    signal disconnectRequested()        // 点了「断开」（要不要先问一句由 RemoteLiveView 定）
    signal captureRequested()
    signal slowmoRequested()            // 开始录 / 停止录
    signal screenGrabRequested()        // 进鼠标抓拍模式（键鼠控制开着时 Q 是发给对方的，所以要有按钮）
    signal zoomResetRequested()
    signal mirrorRequested(string mode)
    signal rotateRequested()

    readonly property bool menuOpen: qualityMenu.visible || mirrorMenu.visible || moreMenu.visible
    // 全部按钮排开要多宽（按钮藏着时 implicitWidth 也有值）
    readonly property real fullWidth: {
        var list = [qualityBtn, inputBtn, snapBtn, slowmoBtn, grabBtn, mirrorBtn, rotateBtn, fullscreenBtn, fileBtn, cadBtn, leaveBtn]
        if (RemoteControlStore.screenCount > 1) list.push(screenBtn)
        if (viewZoom > 1.0) list.push(zoomBtn)
        var w = spacing * (list.length - 1)
        for (var i = 0; i < list.length; i++) w += list[i].implicitWidth
        return w
    }
    readonly property bool roomy: width >= fullWidth      // 放得下全部按钮
    readonly property bool tiny: width < (RemoteControlStore.screenCount > 1 ? 600 : 520)   // 连「全屏」都放不下

    readonly property var qualityKeys: ["rc.q_smooth", "rc.q_standard", "rc.q_hd", "rc.q_original"]

    function qualityOptions() {
        var out = []
        for (var i = 0; i < qualityKeys.length; i++) out.push({ label: I18n.t(qualityKeys[i]), value: i })
        return out
    }

    function mirrorOptions() {
        return [
            { label: I18n.t("rc.mirror_none"), value: "none" },
            { label: I18n.t("rc.mirror_h"), value: "horizontal" },
            { label: I18n.t("rc.mirror_v"), value: "vertical" }
        ]
    }

    // 「更多」里的项：宽的时候都有自己的按钮，这个菜单不出现
    function moreOptions() {
        var out = [{ label: I18n.t("sg.title"), value: "grab" }].concat(mirrorOptions())
        out.push({ label: I18n.t("rc.rotate"), value: "rotate" })
        if (viewZoom > 1.0) out.push({ label: I18n.t("rc.zoom_reset"), value: "zoom" })
        if (tiny) out.push({ label: RemoteControlStore.fullscreen ? I18n.t("rc.exit_fullscreen") : I18n.t("rc.fullscreen"), value: "fullscreen" })
        out.push({ label: I18n.t("rc.send_file"), value: "file" })
        out.push({ label: "Ctrl+Alt+Del", value: "cad" })
        return out
    }

    function runMore(v) {
        if (v === "grab") screenGrabRequested()
        else if (v === "rotate") rotateRequested()
        else if (v === "zoom") zoomResetRequested()
        else if (v === "fullscreen") RemoteControlStore.fullscreen = !RemoteControlStore.fullscreen
        else if (v === "file") RemoteControlStore.pickFiles()
        else if (v === "cad") hintRequested(I18n.t("rc.cad_unsupported"))
        else mirrorRequested(v)
    }

    // 正在控制谁
    Rectangle {
        visible: bar.width >= bar.fullWidth + 130
        implicitHeight: 32
        implicitWidth: Math.min(peerText.implicitWidth + 20, Math.max(0, bar.width - bar.fullWidth - bar.spacing * 2))
        radius: 4
        color: "#80000000"
        Text {
            id: peerText
            anchors.centerIn: parent
            width: Math.min(implicitWidth, parent.width - 20)
            elide: Text.ElideRight
            text: I18n.t("rc.controlling")
                  + (RemoteControlStore.peerName !== "" ? RemoteControlStore.peerName + "  " : "")
                  + RemoteControlStore.grouped(RemoteControlStore.peerId)
            font.family: "PingFang HK"
            font.pixelSize: 12
            font.weight: Font.DemiBold
            color: "#FFFFFF"
        }
    }

    // 画质：对方按档位改分辨率 / 帧率 / 码率，连接不断。显示的是对方回报的当前档
    LiveBarButton {
        id: qualityBtn
        hasArrow: true
        highlighted: qualityMenu.visible
        label: (bar.tiny ? "" : I18n.t("rc.quality") + " ") + I18n.t(bar.qualityKeys[Math.max(0, Math.min(3, RemoteControlStore.quality))])
        onClicked: qualityMenu.toggle()

        LiveBarMenu {
            id: qualityMenu
            itemWidth: 76
            anchors.bottom: parent.top
            anchors.bottomMargin: 4
            anchors.horizontalCenter: parent.horizontalCenter
            options: bar.qualityOptions()
            currentValue: RemoteControlStore.quality
            onPicked: function(v) {
                RemoteControlStore.setQuality(v)
                bar.acted()
            }
        }
    }

    // 键鼠控制：开 = 鼠标键盘都发给对方；关 = 和看手机一样（左键 / 空格截图、滚轮放大）
    LiveBarButton {
        id: inputBtn
        highlighted: RemoteControlStore.inputEnabled
        label: RemoteControlStore.inputEnabled ? I18n.t("rc.input_on") : I18n.t("rc.input_off")
        onClicked: {
            RemoteControlStore.setInputEnabled(!RemoteControlStore.inputEnabled)
            bar.acted()
        }
    }

    // 对方有多块屏幕时才出现：点一下换下一块
    LiveBarButton {
        id: screenBtn
        visible: RemoteControlStore.screenCount > 1
        label: I18n.t("rc.screen") + (RemoteControlStore.screenIndex + 1) + " / " + RemoteControlStore.screenCount
        onClicked: {
            RemoteControlStore.nextScreen()
            bar.acted()
        }
    }

    LiveBarButton {
        id: snapBtn
        label: I18n.t("rc.snap")
        onClicked: {
            bar.captureRequested()
            bar.acted()
        }
    }

    LiveBarButton {
        id: slowmoBtn
        highlighted: bar.slowmoRecording
        label: bar.slowmoRecording ? I18n.t("rc.slowmo_stop") : I18n.t("rc.slowmo")
        onClicked: {
            bar.slowmoRequested()
            bar.acted()
        }
    }

    // 点完不调 acted()：键盘焦点要留给抓拍模式
    LiveBarButton {
        id: grabBtn
        visible: bar.roomy
        label: I18n.t("sg.title")
        onClicked: bar.screenGrabRequested()
    }

    LiveBarButton {
        id: mirrorBtn
        visible: bar.roomy
        hasArrow: true
        highlighted: mirrorMenu.visible || bar.viewMirror !== "none"
        label: bar.viewMirror === "horizontal" ? I18n.t("m.mirror_h")
             : bar.viewMirror === "vertical" ? I18n.t("m.mirror_v") : I18n.t("m.mirror")
        onClicked: mirrorMenu.toggle()

        LiveBarMenu {
            id: mirrorMenu
            itemWidth: 110
            anchors.bottom: parent.top
            anchors.bottomMargin: 4
            anchors.horizontalCenter: parent.horizontalCenter
            options: bar.mirrorOptions()
            currentValue: bar.viewMirror
            onPicked: function(v) {
                bar.mirrorRequested(v)
                bar.acted()
            }
        }
    }

    LiveBarButton {
        id: rotateBtn
        visible: bar.roomy
        highlighted: bar.viewRotation !== 0
        label: bar.viewRotation + "°"
        onClicked: {
            bar.rotateRequested()
            bar.acted()
        }
    }

    // 放大了才出现：显示倍数，点一下恢复
    LiveBarButton {
        id: zoomBtn
        visible: bar.roomy && bar.viewZoom > 1.0
        label: bar.viewZoom.toFixed(1) + "x"
        onClicked: {
            bar.zoomResetRequested()
            bar.acted()
        }
    }

    LiveBarButton {
        id: fullscreenBtn
        visible: bar.roomy || !bar.tiny
        highlighted: RemoteControlStore.fullscreen
        label: RemoteControlStore.fullscreen ? I18n.t("rc.exit_fullscreen") : I18n.t("rc.fullscreen")
        onClicked: {
            RemoteControlStore.fullscreen = !RemoteControlStore.fullscreen
            bar.acted()
        }
    }

    LiveBarButton {
        id: fileBtn
        visible: bar.roomy
        highlighted: RemoteControlStore.fileActive
        label: I18n.t("rc.send_file")
        onClicked: {
            RemoteControlStore.pickFiles()
            bar.acted()
        }
    }

    LiveBarButton {
        id: cadBtn
        visible: bar.roomy
        label: "Ctrl+Alt+Del"
        onClicked: {
            bar.hintRequested(I18n.t("rc.cad_unsupported"))
            bar.acted()
        }
    }

    // 窄的时候：上面藏起来的都在这里
    LiveBarButton {
        visible: !bar.roomy
        hasArrow: true
        // 里面有东西开着时亮起来，免得忘了画面是镜像 / 转过 / 放大过的
        highlighted: moreMenu.visible || bar.viewMirror !== "none" || bar.viewRotation !== 0 || bar.viewZoom > 1.0
        label: I18n.t("rc.more")
        onClicked: moreMenu.toggle()
        onVisibleChanged: if (!visible) moreMenu.visible = false

        LiveBarMenu {
            id: moreMenu
            itemWidth: 116
            anchors.bottom: parent.top
            anchors.bottomMargin: 4
            anchors.right: parent.right
            options: bar.moreOptions()
            currentValue: bar.viewMirror
            onPicked: function(v) {
                bar.runMore(v)
                if (v !== "grab") bar.acted()
            }
        }
    }

    LiveBarButton {
        id: leaveBtn
        danger: true
        label: I18n.t("rc.disconnect")
        onClicked: bar.disconnectRequested()
    }

    Item { Layout.fillWidth: true; implicitHeight: 1 }      // 靠左排，和手机那排一样
}
