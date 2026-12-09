import QtQuick
import QtQuick.Layouts

// 远程控制：控制对方中的画面（工具条 + 对方桌面）。
//   P1：桌面区是示意图，工具条的画质 / 键鼠开关 / 屏幕切换只改 RemoteControlStore 里的状态；
//   P2 把示意图换成真实画面，P3 接键鼠回传，P4 接全屏 / 传文件 / 多屏。
// 只读写 RemoteControlStore，不碰 MainPage。
Rectangle {
    id: session
    color: "#0C0D0F"

    function showLaterHint() {
        laterHint.opacity = 1
        laterHintTimer.restart()
    }

    // 内联组件不和本文件共用作用域：里面不引用 session 等外层 id。
    component ToolButton: Rectangle {
        id: tool
        property string label: ""
        property bool active: false         // 绿色描边 = 该项已开
        property bool danger: false         // 红底（断开）
        signal clicked()

        implicitWidth: toolText.implicitWidth + 22
        implicitHeight: 28
        radius: 6
        color: danger ? (toolArea.containsMouse ? "#B71C1C" : "#C62828")
                      : (toolArea.containsMouse ? "#383B41" : "#2A2C31")
        border.width: danger ? 0 : 1
        border.color: active ? "#4CAF50" : "#3A3D42"

        Text {
            id: toolText
            anchors.centerIn: parent
            text: tool.label
            font.family: "PingFang HK"
            font.pixelSize: 12
            color: tool.danger ? "#FFFFFF" : (tool.active ? "#A5D6A7" : "#CFD3D8")
        }
        MouseArea {
            id: toolArea
            anchors.fill: parent
            hoverEnabled: true
            cursorShape: Qt.PointingHandCursor
            onClicked: tool.clicked()
        }
    }

    // ---------- 工具条 ----------
    Rectangle {
        id: toolbar
        anchors.top: parent.top
        anchors.left: parent.left
        anchors.right: parent.right
        height: 44
        color: "#17181C"

        RowLayout {
            anchors.fill: parent
            anchors.leftMargin: 14
            anchors.rightMargin: 14
            spacing: 10

            Text {
                Layout.fillWidth: true
                Layout.minimumWidth: 80
                Layout.maximumWidth: Math.ceil(implicitWidth) + 2   // 不 +2 的话小数取整会让它无故出省略号
                elide: Text.ElideRight
                text: I18n.t("rc.controlling")
                      + (RemoteControlStore.peerName !== "" ? RemoteControlStore.peerName + "  " : "")
                      + RemoteControlStore.grouped(RemoteControlStore.peerId)
                font.family: "PingFang HK"
                font.pixelSize: 13
                font.weight: Font.DemiBold
                color: "#FFFFFF"
            }

            Item { implicitWidth: 4; implicitHeight: 1 }

            // 画质三档
            Text {
                text: I18n.t("rc.quality")
                font.family: "PingFang HK"
                font.pixelSize: 12
                color: "#9AA0A6"
            }
            Row {
                spacing: 4
                Repeater {
                    model: ["rc.q_smooth", "rc.q_standard", "rc.q_hd"]
                    delegate: ToolButton {
                        required property int index
                        required property string modelData
                        label: I18n.t(modelData)
                        active: RemoteControlStore.quality === index
                        onClicked: RemoteControlStore.quality = index
                    }
                }
            }

            ToolButton {
                label: RemoteControlStore.inputEnabled ? I18n.t("rc.input_on") : I18n.t("rc.input_off")
                active: RemoteControlStore.inputEnabled
                onClicked: RemoteControlStore.inputEnabled = !RemoteControlStore.inputEnabled
            }
            ToolButton {
                visible: RemoteControlStore.screenCount > 1
                label: I18n.t("rc.screen") + (RemoteControlStore.screenIndex + 1) + " ▾"
                onClicked: RemoteControlStore.screenIndex =
                               (RemoteControlStore.screenIndex + 1) % RemoteControlStore.screenCount
            }
            ToolButton { label: I18n.t("rc.fullscreen"); onClicked: session.showLaterHint() }
            ToolButton { label: I18n.t("rc.send_file"); onClicked: session.showLaterHint() }
            ToolButton { label: "Ctrl+Alt+Del"; onClicked: session.showLaterHint() }

            Item { Layout.fillWidth: true; implicitHeight: 1 }

            Text {
                text: RemoteControlStore.latencyMs + " ms · " + RemoteControlStore.fps + " fps · "
                      + (RemoteControlStore.relayed ? I18n.t("rc.link_relay") : I18n.t("rc.link_p2p"))
                font.family: "Consolas"
                font.pixelSize: 12
                color: RemoteControlStore.relayed ? "#FFB74D" : "#81C784"
            }
            ToolButton {
                danger: true
                label: I18n.t("rc.disconnect")
                onClicked: RemoteControlStore.disconnect()
            }
        }
    }

    // ---------- 对方桌面（P1 示意）----------
    Item {
        id: stage
        anchors.top: toolbar.bottom
        anchors.left: parent.left
        anchors.right: parent.right
        anchors.bottom: parent.bottom
        anchors.margins: 10

        Rectangle {
            id: desk
            readonly property real ratio: 16 / 9
            width: Math.min(stage.width, stage.height * ratio)
            height: width / ratio
            anchors.centerIn: parent
            clip: true
            gradient: Gradient {
                orientation: Gradient.Horizontal
                GradientStop { position: 0.0; color: "#1E3A5F" }
                GradientStop { position: 0.55; color: "#2B5876" }
                GradientStop { position: 1.0; color: "#4E4376" }
            }

            // 桌面图标
            Column {
                x: desk.width * 0.02
                y: desk.height * 0.035
                spacing: desk.height * 0.035
                Repeater {
                    model: 3
                    delegate: Rectangle {
                        width: desk.width * 0.04; height: width; radius: 6
                        color: "#38FFFFFF"
                    }
                }
            }
            // 一个窗口
            Rectangle {
                x: desk.width * 0.22
                y: desk.height * 0.16
                width: desk.width * 0.5
                height: desk.height * 0.56
                radius: 6
                color: "#FAFAFA"
                Rectangle { width: parent.width; height: 26; radius: 6; color: "#DFE3E8" }
                Text {
                    anchors.centerIn: parent
                    width: parent.width - 40
                    horizontalAlignment: Text.AlignHCenter
                    wrapMode: Text.Wrap
                    text: I18n.t("rc.desk_hint") + "\n"
                          + I18n.t("rc.screen") + (RemoteControlStore.screenIndex + 1)
                    font.family: "PingFang HK"
                    font.pixelSize: 14
                    lineHeight: 1.5
                    color: "#607D8B"
                }
            }
            // 任务栏
            Rectangle {
                anchors.left: parent.left
                anchors.right: parent.right
                anchors.bottom: parent.bottom
                height: Math.max(20, desk.height * 0.05)
                color: "#D1101218"
            }

            // 键鼠控制关掉时盖一层提示：只看不操作
            Rectangle {
                visible: !RemoteControlStore.inputEnabled
                anchors.top: parent.top
                anchors.topMargin: 12
                anchors.horizontalCenter: parent.horizontalCenter
                width: viewOnlyText.implicitWidth + 28
                height: 28
                radius: 14
                color: "#B3000000"
                Text {
                    id: viewOnlyText
                    anchors.centerIn: parent
                    text: I18n.t("rc.view_only")
                    font.family: "PingFang HK"
                    font.pixelSize: 12
                    color: "#FFFFFF"
                }
            }
        }

        // 还没接的功能：点了给个说明，不装作已经能用
        Rectangle {
            id: laterHint
            opacity: 0
            visible: opacity > 0
            anchors.bottom: parent.bottom
            anchors.bottomMargin: 24
            anchors.horizontalCenter: parent.horizontalCenter
            width: laterText.implicitWidth + 36
            height: 36
            radius: 18
            color: "#E0000000"
            Behavior on opacity { NumberAnimation { duration: 200 } }
            Text {
                id: laterText
                anchors.centerIn: parent
                text: I18n.t("rc.later")
                font.family: "PingFang HK"
                font.pixelSize: 13
                color: "#FFFFFF"
            }
            Timer { id: laterHintTimer; interval: 2000; onTriggered: laterHint.opacity = 0 }
        }
    }
}
