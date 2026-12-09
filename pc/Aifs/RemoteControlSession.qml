import QtQuick
import QtQuick.Layouts
import QtMultimedia
import Aifs.Components 1.0

// 远程控制：控制对方中的画面（工具条 + 对方桌面）。
//   P3（现在）：对方的真实画面 + 鼠标键盘控制（RcInputArea 盖在画面上收事件）。
//   画质 / 全屏 / 传文件 / Ctrl+Alt+Del 还没接（P4），点了给说明。
// 状态只读写 RemoteControlStore，不碰 MainPage。
Rectangle {
    id: session
    color: "#0C0D0F"

    // 把键盘焦点交给画面（RemoteControlHost 在进入控制画面 / 焦点跑掉时调）
    function focusInput() { inputArea.forceActiveFocus() }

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

            // 画质三档 / 全屏 / 传文件 / Ctrl+Alt+Del：还没接（P4），点了给说明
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
                        onClicked: session.showLaterHint()
                    }
                }
            }

            ToolButton {
                label: RemoteControlStore.inputEnabled ? I18n.t("rc.input_on") : I18n.t("rc.input_off")
                active: RemoteControlStore.inputEnabled
                onClicked: {
                    RemoteControlStore.setInputEnabled(!RemoteControlStore.inputEnabled)
                    session.focusInput()
                }
            }
            ToolButton { label: I18n.t("rc.fullscreen"); onClicked: session.showLaterHint() }
            ToolButton { label: I18n.t("rc.send_file"); onClicked: session.showLaterHint() }
            ToolButton { label: "Ctrl+Alt+Del"; onClicked: session.showLaterHint() }

            Item { Layout.fillWidth: true; implicitHeight: 1 }

            Text {
                visible: RemoteControlStore.videoWidth > 0
                text: RemoteControlStore.fps + " fps · " + RemoteControlStore.videoWidth + "×" + RemoteControlStore.videoHeight
                      + " · " + I18n.t("rc.link_p2p")
                font.family: "Consolas"
                font.pixelSize: 12
                color: "#81C784"
            }
            ToolButton {
                danger: true
                label: I18n.t("rc.disconnect")
                onClicked: RemoteControlStore.disconnect()
            }
        }
    }
    // ---------- 对方桌面 ----------
    Item {
        id: stage
        anchors.top: toolbar.bottom
        anchors.left: parent.left
        anchors.right: parent.right
        anchors.bottom: parent.bottom
        anchors.margins: 6

        // 对方画面：RcBackend 解码后直接送到这个 VideoOutput（按比例缩放，不拉伸）
        VideoOutput {
            id: remoteVideo
            anchors.fill: parent
            fillMode: VideoOutput.PreserveAspectFit
            Component.onCompleted: RemoteControlStore.setVideoSink(remoteVideo.videoSink)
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

        // 鼠标 / 键盘 → 对方。盖在画面上，按画面实际占的矩形（去掉黑边）换算位置
        RcInputArea {
            id: inputArea
            anchors.fill: remoteVideo
            contentRect: remoteVideo.contentRect
            active: RemoteControlStore.inputEnabled && RemoteControlStore.inputAvailable
        }

        // 现在操作不了对方时，明说原因
        Rectangle {
            visible: RemoteControlStore.videoWidth > 0 && !inputArea.active
            anchors.top: parent.top
            anchors.topMargin: 10
            anchors.horizontalCenter: parent.horizontalCenter
            width: viewOnlyText.implicitWidth + 28
            height: 28
            radius: 14
            color: "#B3000000"
            Text {
                id: viewOnlyText
                anchors.centerIn: parent
                text: RemoteControlStore.inputAvailable ? I18n.t("rc.view_only") : I18n.t("rc.input_wait")
                font.family: "PingFang HK"
                font.pixelSize: 12
                color: "#FFFFFF"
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
