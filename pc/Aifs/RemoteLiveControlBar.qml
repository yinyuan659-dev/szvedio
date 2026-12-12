import QtQuick
import QtQuick.Layouts

// 远程控制：实时流窗口里「对方电脑画面」下面那一排按钮（远程版的底部按钮栏）。
//
// 和手机那两排（MainPage 里的 liveControlBar、OtgLiveControlBar.qml）是并列的第三排：外观共用
// LiveBarButton / LiveBarMenu，内容全是远程控制自己的——
//   画质四档（流畅 / 标准 / 高清 / 原画。不是手机的「档位」：没有会员判断，读写只走 RemoteControlStore）、
//   键鼠控制开关、换屏幕、全屏、传文件、Ctrl+Alt+Del（做不了，点了给说明）、断开。
// 这里只读写 RemoteControlStore，不碰 MainPage，也不碰手机那两排。
//
// 窗口窄的时候（实时流窗口在右上角小格里）：先让左边的「正在控制：…」缩短，再藏右边的统计，再藏 Ctrl+Alt+Del。
RowLayout {
    id: bar

    spacing: 6

    signal acted()                      // 点完一个按钮：让画面把键盘焦点拿回去（键盘继续发给对方）
    signal hintRequested(string text)   // 要显示一句提示
    signal disconnectRequested()        // 点了「断开」（要不要先问一句由 RemoteLiveView 定）

    readonly property var qualityKeys: ["rc.q_smooth", "rc.q_standard", "rc.q_hd", "rc.q_original"]

    function qualityOptions() {
        var out = []
        for (var i = 0; i < qualityKeys.length; i++) out.push({ label: I18n.t(qualityKeys[i]), value: i })
        return out
    }

    // 正在控制谁
    Text {
        Layout.fillWidth: true
        Layout.minimumWidth: 0
        Layout.maximumWidth: Math.ceil(implicitWidth) + 2
        elide: Text.ElideRight
        text: I18n.t("rc.controlling")
              + (RemoteControlStore.peerName !== "" ? RemoteControlStore.peerName + "  " : "")
              + RemoteControlStore.grouped(RemoteControlStore.peerId)
        font.family: "PingFang HK"
        font.pixelSize: 12
        font.weight: Font.DemiBold
        color: "#FFFFFF"
    }

    Item { Layout.fillWidth: true; implicitHeight: 1 }

    // 画质：对方按档位改分辨率 / 帧率 / 码率，连接不断。显示的是对方回报的当前档
    LiveBarButton {
        id: qualityBtn
        hasArrow: true
        highlighted: qualityMenu.visible
        label: I18n.t("rc.quality") + " " + I18n.t(bar.qualityKeys[Math.max(0, Math.min(3, RemoteControlStore.quality))])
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

    // 键鼠控制：开 = 鼠标键盘都发给对方；关 = 只看
    LiveBarButton {
        highlighted: RemoteControlStore.inputEnabled
        label: RemoteControlStore.inputEnabled ? I18n.t("rc.input_on") : I18n.t("rc.input_off")
        onClicked: {
            RemoteControlStore.setInputEnabled(!RemoteControlStore.inputEnabled)
            bar.acted()
        }
    }

    // 对方有多块屏幕时才出现：点一下换下一块
    LiveBarButton {
        visible: RemoteControlStore.screenCount > 1
        label: I18n.t("rc.screen") + (RemoteControlStore.screenIndex + 1) + " / " + RemoteControlStore.screenCount
        onClicked: {
            RemoteControlStore.nextScreen()
            bar.acted()
        }
    }

    LiveBarButton {
        highlighted: RemoteControlStore.fullscreen
        label: RemoteControlStore.fullscreen ? I18n.t("rc.exit_fullscreen") : I18n.t("rc.fullscreen")
        onClicked: {
            RemoteControlStore.fullscreen = !RemoteControlStore.fullscreen
            bar.acted()
        }
    }

    LiveBarButton {
        highlighted: RemoteControlStore.fileActive
        label: I18n.t("rc.send_file")
        onClicked: {
            RemoteControlStore.pickFiles()
            bar.acted()
        }
    }

    LiveBarButton {
        visible: bar.width >= 640
        label: "Ctrl+Alt+Del"
        onClicked: {
            bar.hintRequested(I18n.t("rc.cad_unsupported"))
            bar.acted()
        }
    }

    // 帧率 · 尺寸 · 线路 · 网络来回时间（直连绿色，中转橙色）
    Text {
        visible: RemoteControlStore.videoWidth > 0 && bar.width >= 820
        text: RemoteControlStore.fps + " fps · " + RemoteControlStore.videoWidth + "×" + RemoteControlStore.videoHeight
              + " · " + (RemoteControlStore.relayed ? I18n.t("rc.link_relay") : I18n.t("rc.link_p2p"))
              + " · " + I18n.t("rc.net") + RemoteControlStore.rttText
        font.family: "Consolas"
        font.pixelSize: 12
        color: RemoteControlStore.relayed ? "#FFB74D" : "#81C784"
    }
    // 窄的时候至少留着网络来回时间
    Text {
        visible: RemoteControlStore.videoWidth > 0 && bar.width < 820 && bar.width >= 520
        text: I18n.t("rc.net") + RemoteControlStore.rttText
        font.family: "Consolas"
        font.pixelSize: 12
        color: RemoteControlStore.relayed ? "#FFB74D" : "#81C784"
    }

    LiveBarButton {
        danger: true
        label: I18n.t("rc.disconnect")
        onClicked: bar.disconnectRequested()
    }
}
