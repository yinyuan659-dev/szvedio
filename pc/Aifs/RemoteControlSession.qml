import QtQuick
import QtQuick.Layouts
import QtMultimedia
import Aifs.Components 1.0

// 远程控制：控制对方中的画面（工具条 + 对方桌面）。
//   画面 + 鼠标键盘控制（RcInputArea 盖在画面上收事件）+ 画质四档 / 换屏幕 / 全屏 / 传文件。
//   Ctrl+Alt+Del 发不到对方（Windows 的限制），点了给说明。
// 状态只读写 RemoteControlStore，不碰 MainPage。全屏时窗口怎么变由 RemoteControlHost 管。
Rectangle {
    id: session
    color: "#0C0D0F"

    readonly property bool fullscreen: RemoteControlStore.fullscreen
    // 全屏时工具条平时收起：刚进全屏露 2.5 秒，之后鼠标碰到屏幕最上沿才出来
    readonly property bool barShown: !fullscreen || topEdge.hovered || barHover.hovered || barPeek.running

    // 把键盘焦点交给画面（RemoteControlHost 在进入控制画面 / 焦点跑掉时调）
    function focusInput() { inputArea.forceActiveFocus() }

    function showHint(text) {
        hintText.text = text
        hint.opacity = 1
        hintTimer.restart()
    }

    onFullscreenChanged: {
        if (fullscreen) barPeek.restart()
        focusInput()
    }
    Timer { id: barPeek; interval: 2500 }

    // 内联组件不和本文件共用作用域：里面不引用 session 等外层 id。
    component ToolButton: Rectangle {
        id: tool
        property string label: ""
        property bool active: false         // 绿色描边 = 该项已开 / 已选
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

    // ---------- 对方桌面 ----------
    Item {
        id: stage
        anchors.fill: parent
        anchors.topMargin: session.fullscreen ? 0 : toolbar.height + 6
        anchors.leftMargin: session.fullscreen ? 0 : 6
        anchors.rightMargin: session.fullscreen ? 0 : 6
        anchors.bottomMargin: session.fullscreen ? 0 : 6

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

        // 把文件拖到画面上 = 发给对方（不挡鼠标，只管拖放）
        DropArea {
            id: fileDrop
            anchors.fill: parent
            onDropped: function(drop) {
                if (!drop.hasUrls) return
                RemoteControlStore.sendFiles(drop.urls)
                drop.accept()
                session.focusInput()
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
                    width: Math.min(implicitWidth, filePill.parent.width - 140)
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
            width: hintText.implicitWidth + 36
            height: 36
            radius: 18
            color: "#E0000000"
            Behavior on opacity { NumberAnimation { duration: 200 } }
            Text {
                id: hintText
                anchors.centerIn: parent
                font.family: "PingFang HK"
                font.pixelSize: 13
                color: "#FFFFFF"
            }
            Timer { id: hintTimer; interval: 3000; onTriggered: hint.opacity = 0 }
        }
    }

    // ---------- 工具条（全屏时盖在画面上，自动收起）----------
    Rectangle {
        id: toolbar
        z: 20
        width: parent.width
        height: 44
        y: session.barShown ? 0 : -height
        color: "#17181C"
        Behavior on y { NumberAnimation { duration: 150 } }

        HoverHandler { id: barHover }
        // 工具条空白处的点击不要漏到下面的画面上（全屏时工具条盖着画面）
        MouseArea { anchors.fill: parent; acceptedButtons: Qt.AllButtons; onWheel: function(wheel) { wheel.accepted = true } }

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

            // 画质四档：对方按档位改分辨率 / 帧率 / 码率，连接不断（原画 = 对方屏幕多大发多大，到 4K 为止）
            Text {
                text: I18n.t("rc.quality")
                font.family: "PingFang HK"
                font.pixelSize: 12
                color: "#9AA0A6"
            }
            Row {
                spacing: 4
                Repeater {
                    model: ["rc.q_smooth", "rc.q_standard", "rc.q_hd", "rc.q_original"]
                    delegate: ToolButton {
                        required property int index
                        required property string modelData
                        label: I18n.t(modelData)
                        active: RemoteControlStore.quality === index
                        onClicked: {
                            RemoteControlStore.setQuality(index)
                            session.focusInput()
                        }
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
            // 对方有多块屏幕时才出现：点一下换下一块
            ToolButton {
                visible: RemoteControlStore.screenCount > 1
                label: I18n.t("rc.screen") + (RemoteControlStore.screenIndex + 1) + " / " + RemoteControlStore.screenCount
                onClicked: {
                    RemoteControlStore.nextScreen()
                    session.focusInput()
                }
            }
            ToolButton {
                label: session.fullscreen ? I18n.t("rc.exit_fullscreen") : I18n.t("rc.fullscreen")
                active: session.fullscreen
                onClicked: RemoteControlStore.fullscreen = !RemoteControlStore.fullscreen
            }
            ToolButton {
                label: I18n.t("rc.send_file")
                active: RemoteControlStore.fileActive
                onClicked: {
                    RemoteControlStore.pickFiles()
                    session.focusInput()
                }
            }
            ToolButton {
                label: "Ctrl+Alt+Del"
                onClicked: {
                    session.showHint(I18n.t("rc.cad_unsupported"))
                    session.focusInput()
                }
            }

            Item { Layout.fillWidth: true; implicitHeight: 1 }

            Text {
                visible: RemoteControlStore.videoWidth > 0
                text: RemoteControlStore.fps + " fps · " + RemoteControlStore.videoWidth + "×" + RemoteControlStore.videoHeight
                      + " · " + (RemoteControlStore.relayed ? I18n.t("rc.link_relay") : I18n.t("rc.link_p2p"))
                      + " · " + I18n.t("rc.net") + RemoteControlStore.rttText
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

    // 全屏时屏幕最上沿 3 像素：鼠标碰到就把工具条放出来
    Item {
        z: 30
        width: parent.width
        height: 3
        visible: session.fullscreen
        HoverHandler { id: topEdge }
    }
}
