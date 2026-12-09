import QtQuick
import QtQuick.Controls

// 远程控制：主界面（没在控制别人时显示）。
//   左卡 = 本机识别码 + 临时密码 + 「允许别人远程控制本机」开关
//   右卡 = 输对方识别码 + 临时密码 → 连接，下面是最近连接
// 只读写 RemoteControlStore，不碰 MainPage。
Item {
    id: home

    readonly property string uiFont: "PingFang HK"
    readonly property bool connecting: RemoteControlStore.sessionState === RemoteControlStore.stateConnecting

    function submit() {
        RemoteControlStore.connectTo(peerIdInput.text, peerPwInput.text)
    }
    function focusFirstInput() { peerIdInput.forceActiveFocus() }

    // 连上以后清掉密码框（密码每次都变，不留在界面上）
    Connections {
        target: RemoteControlStore
        function onSessionStateChanged() {
            if (RemoteControlStore.sessionState === RemoteControlStore.stateConnected)
                peerPwInput.text = ""
        }
    }

    // ---------- 小控件 ----------
    // 内联组件不和本文件共用作用域：里面不引用 home 等外层 id，只用自己的属性和单例。
    component MiniButton: Rectangle {
        id: mini
        property string label: ""
        property string doneLabel: ""       // 点完短暂显示的字（如「已复制」）；空 = 不变
        property bool flashing: false
        signal clicked()

        width: miniText.implicitWidth + 22
        height: 30
        radius: 6
        color: miniArea.containsMouse ? "#ECEFF1" : "#FAFBFC"
        border.color: "#CFD8DC"
        border.width: 1

        Text {
            id: miniText
            anchors.centerIn: parent
            text: mini.flashing && mini.doneLabel !== "" ? mini.doneLabel : mini.label
            font.family: "PingFang HK"
            font.pixelSize: 12
            color: mini.flashing && mini.doneLabel !== "" ? "#2E7D32" : "#546E7A"
        }
        Timer { id: flashTimer; interval: 1200; onTriggered: mini.flashing = false }
        MouseArea {
            id: miniArea
            anchors.fill: parent
            hoverEnabled: true
            cursorShape: Qt.PointingHandCursor
            onClicked: {
                mini.clicked()
                mini.flashing = true
                flashTimer.restart()
            }
        }
    }

    component FieldLabel: Text {
        font.family: "PingFang HK"
        font.pixelSize: 12
        color: "#78909C"
    }

    component CardTitle: Row {
        property color dotColor: "#4CAF50"
        property string title: ""
        property string sub: ""
        spacing: 8
        Rectangle {
            width: 8; height: 8; radius: 4
            color: parent.dotColor
            anchors.verticalCenter: parent.verticalCenter
        }
        Text {
            text: parent.title
            font.family: "PingFang HK"
            font.pixelSize: 14
            font.weight: Font.DemiBold
            color: "#455A64"
            anchors.verticalCenter: parent.verticalCenter
        }
        Text {
            text: parent.sub
            font.family: "PingFang HK"
            font.pixelSize: 12
            color: "#90A4AE"
            anchors.verticalCenter: parent.verticalCenter
        }
    }

    component CodeInput: TextField {
        id: codeInput
        height: 44
        leftPadding: 14
        font.family: "Consolas"
        font.pixelSize: 18
        font.letterSpacing: 2
        color: "#1F2D3D"
        placeholderTextColor: "#B0BEC5"
        selectByMouse: true
        enabled: RemoteControlStore.sessionState !== RemoteControlStore.stateConnecting
        validator: RegularExpressionValidator { regularExpression: /[0-9 ]*/ }
        background: Rectangle {
            radius: 8
            color: codeInput.enabled ? "#FFFFFF" : "#F4F6F8"
            border.width: 1
            border.color: codeInput.activeFocus ? "#1565C0" : "#CFD8DC"
        }
        onTextEdited: RemoteControlStore.connectError = ""
    }

    // ---------- 页头 ----------
    Rectangle {
        id: head
        anchors.top: parent.top
        anchors.left: parent.left
        anchors.right: parent.right
        height: 46
        color: "#F4F6F8"

        Rectangle {
            id: backBtn
            anchors.left: parent.left
            anchors.leftMargin: 20
            anchors.verticalCenter: parent.verticalCenter
            width: backText.implicitWidth + 24
            height: 28
            radius: 6
            color: backArea.containsMouse ? "#E3F2FD" : "#FFFFFF"
            border.color: "#B6C7E3"
            border.width: 1
            Text {
                id: backText
                anchors.centerIn: parent
                text: I18n.t("rc.back")
                font.family: home.uiFont
                font.pixelSize: 13
                color: "#1565C0"
            }
            MouseArea {
                id: backArea
                anchors.fill: parent
                hoverEnabled: true
                cursorShape: Qt.PointingHandCursor
                onClicked: RemoteControlStore.open = false
            }
        }
        Text {
            anchors.left: backBtn.right
            anchors.leftMargin: 14
            anchors.verticalCenter: parent.verticalCenter
            text: I18n.t("rc.title")
            font.family: home.uiFont
            font.pixelSize: 15
            font.weight: Font.DemiBold
            color: "#263238"
        }
        Row {
            anchors.right: parent.right
            anchors.rightMargin: 20
            anchors.verticalCenter: parent.verticalCenter
            spacing: 6
            Rectangle {
                width: 8; height: 8; radius: 4
                color: RemoteControlStore.online ? "#4CAF50" : "#D32F2F"
                anchors.verticalCenter: parent.verticalCenter
            }
            Text {
                text: RemoteControlStore.online ? I18n.t("rc.st_ready") : I18n.t("rc.st_offline")
                font.family: home.uiFont
                font.pixelSize: 12
                color: "#607D8B"
                anchors.verticalCenter: parent.verticalCenter
            }
        }
        Rectangle { anchors.bottom: parent.bottom; width: parent.width; height: 1; color: "#D9DEE3" }
    }

    // ---------- 两张卡 ----------
    Row {
        id: cards
        anchors.top: head.bottom
        anchors.topMargin: 20
        anchors.horizontalCenter: parent.horizontalCenter
        width: Math.min(parent.width - 40, 1100)
        height: Math.max(360, Math.min(foot.y - head.height - 40, 500))
        spacing: 18

        // 左：本机（被控）
        Rectangle {
            id: selfCard
            width: (cards.width - cards.spacing) / 2
            height: cards.height
            radius: 10
            color: "#FFFFFF"
            border.color: "#E3E7EB"
            border.width: 1

            readonly property bool allowed: RemoteControlStore.allowIncoming
            readonly property color codeColor: allowed ? "#1F2D3D" : "#B0BEC5"

            Column {
                anchors.fill: parent
                anchors.margins: 24
                spacing: 0

                CardTitle {
                    dotColor: selfCard.allowed ? "#4CAF50" : "#90A4AE"
                    title: I18n.t("rc.self_title")
                    sub: I18n.t("rc.self_sub")
                }
                Item { width: 1; height: 20 }

                FieldLabel { text: I18n.t("rc.local_id") }
                Item { width: 1; height: 4 }
                Item {
                    width: parent.width
                    height: 42
                    Text {
                        anchors.left: parent.left
                        anchors.verticalCenter: parent.verticalCenter
                        text: RemoteControlStore.grouped(RemoteControlStore.localId)
                        font.family: "Consolas"
                        font.pixelSize: 32
                        font.bold: true
                        font.letterSpacing: 3
                        color: selfCard.codeColor
                    }
                    MiniButton {
                        anchors.right: parent.right
                        anchors.verticalCenter: parent.verticalCenter
                        label: I18n.t("btn.copy")
                        doneLabel: I18n.t("rc.copied")
                        onClicked: RemoteControlStore.copyText(RemoteControlStore.localId)
                    }
                }
                Item { width: 1; height: 18 }

                FieldLabel { text: I18n.t("rc.temp_pw") }
                Item { width: 1; height: 4 }
                Item {
                    width: parent.width
                    height: 36
                    Text {
                        anchors.left: parent.left
                        anchors.verticalCenter: parent.verticalCenter
                        text: RemoteControlStore.grouped(RemoteControlStore.tempPassword)
                        font.family: "Consolas"
                        font.pixelSize: 24
                        font.weight: Font.DemiBold
                        font.letterSpacing: 5
                        color: selfCard.codeColor
                    }
                    Row {
                        anchors.right: parent.right
                        anchors.verticalCenter: parent.verticalCenter
                        spacing: 8
                        MiniButton {
                            label: I18n.t("rc.pw_new")
                            onClicked: RemoteControlStore.refreshPassword()
                        }
                        MiniButton {
                            label: I18n.t("btn.copy")
                            doneLabel: I18n.t("rc.copied")
                            onClicked: RemoteControlStore.copyText(RemoteControlStore.tempPassword)
                        }
                    }
                }
                Item { width: 1; height: 20 }

                // 总开关
                Rectangle {
                    width: parent.width
                    height: 46
                    radius: 8
                    color: selfCard.allowed ? "#EEF6EE" : "#F1F3F5"
                    Text {
                        anchors.left: parent.left
                        anchors.leftMargin: 14
                        anchors.verticalCenter: parent.verticalCenter
                        text: I18n.t("rc.allow")
                        font.family: home.uiFont
                        font.pixelSize: 13
                        color: "#37474F"
                    }
                    // 开关样式照 MainPage 顶栏「抓拍全屏」那个
                    Rectangle {
                        anchors.right: parent.right
                        anchors.rightMargin: 14
                        anchors.verticalCenter: parent.verticalCenter
                        width: 40; height: 22; radius: 11
                        color: selfCard.allowed ? "#4CAF50" : "#90A4AE"
                        Rectangle {
                            width: 18; height: 18; radius: 9
                            color: "#FFFFFF"
                            x: selfCard.allowed ? parent.width - width - 2 : 2
                            anchors.verticalCenter: parent.verticalCenter
                            Behavior on x { NumberAnimation { duration: 150 } }
                        }
                        MouseArea {
                            anchors.fill: parent
                            anchors.margins: -6
                            cursorShape: Qt.PointingHandCursor
                            onClicked: RemoteControlStore.setAllowIncoming(!selfCard.allowed)
                        }
                    }
                }
                Item { width: 1; height: 12 }

                Text {
                    visible: selfCard.allowed
                    width: parent.width
                    wrapMode: Text.Wrap
                    lineHeight: 1.5
                    text: I18n.t("rc.self_tip")
                    font.family: home.uiFont
                    font.pixelSize: 12
                    color: "#90A4AE"
                }
                Rectangle {
                    visible: !selfCard.allowed
                    width: parent.width
                    height: offText.implicitHeight + 20
                    radius: 8
                    color: "#FFF3E0"
                    Text {
                        id: offText
                        anchors.left: parent.left
                        anchors.right: parent.right
                        anchors.margins: 12
                        anchors.verticalCenter: parent.verticalCenter
                        wrapMode: Text.Wrap
                        text: I18n.t("rc.self_off")
                        font.family: home.uiFont
                        font.pixelSize: 12
                        color: "#E65100"
                    }
                }
            }
        }

        // 右：控制远程（主控）
        Rectangle {
            id: ctrlCard
            width: (cards.width - cards.spacing) / 2
            height: cards.height
            radius: 10
            color: "#FFFFFF"
            border.color: "#E3E7EB"
            border.width: 1

            Column {
                id: ctrlCol
                anchors.top: parent.top
                anchors.left: parent.left
                anchors.right: parent.right
                anchors.margins: 24
                spacing: 0

                CardTitle {
                    dotColor: "#1565C0"
                    title: I18n.t("rc.ctrl_title")
                    sub: I18n.t("rc.ctrl_sub")
                }
                Item { width: 1; height: 20 }

                FieldLabel { text: I18n.t("rc.peer_id") }
                Item { width: 1; height: 6 }
                CodeInput {
                    id: peerIdInput
                    width: parent.width
                    maximumLength: 11
                    placeholderText: I18n.t("rc.peer_id_ph")
                    KeyNavigation.tab: peerPwInput
                    onAccepted: peerPwInput.forceActiveFocus()
                }
                Item { width: 1; height: 16 }

                FieldLabel { text: I18n.t("rc.peer_pw") }
                Item { width: 1; height: 6 }
                CodeInput {
                    id: peerPwInput
                    width: parent.width
                    rightPadding: 34
                    maximumLength: 7
                    placeholderText: I18n.t("rc.peer_pw_ph")
                    KeyNavigation.tab: peerIdInput
                    onAccepted: home.submit()
                    PwEye {}
                }
                Item { width: 1; height: 18 }

                Rectangle {
                    id: connectBtn
                    width: parent.width
                    height: 46
                    radius: 8
                    color: home.connecting ? "#90A4AE" : (connectArea.containsMouse ? "#0D47A1" : "#1565C0")
                    Text {
                        anchors.centerIn: parent
                        text: home.connecting ? I18n.t("rc.connecting") : I18n.t("rc.connect")
                        font.family: home.uiFont
                        font.pixelSize: 15
                        font.weight: Font.DemiBold
                        color: "#FFFFFF"
                    }
                    MouseArea {
                        id: connectArea
                        anchors.fill: parent
                        hoverEnabled: true
                        enabled: !home.connecting
                        cursorShape: Qt.PointingHandCursor
                        onClicked: home.submit()
                    }
                }

                // 出错提示 / 连接中可取消（占同一行，避免下面的最近连接上下跳）
                Item {
                    width: parent.width
                    height: 26
                    Text {
                        visible: !home.connecting && RemoteControlStore.connectError !== ""
                        anchors.left: parent.left
                        anchors.right: parent.right
                        anchors.bottom: parent.bottom
                        elide: Text.ElideRight
                        text: RemoteControlStore.connectError !== "" ? I18n.t(RemoteControlStore.connectError) : ""
                        font.family: home.uiFont
                        font.pixelSize: 12
                        color: "#D32F2F"
                    }
                    Text {
                        visible: home.connecting
                        anchors.right: parent.right
                        anchors.bottom: parent.bottom
                        text: I18n.t("rc.cancel")
                        font.family: home.uiFont
                        font.pixelSize: 12
                        font.underline: true
                        color: "#1565C0"
                        MouseArea {
                            anchors.fill: parent
                            anchors.margins: -6
                            cursorShape: Qt.PointingHandCursor
                            onClicked: RemoteControlStore.cancelConnect()
                        }
                    }
                }
                Item { width: 1; height: 10 }
                Rectangle { width: parent.width; height: 1; color: "#ECEFF1" }
                Item { width: 1; height: 10 }
                FieldLabel { text: I18n.t("rc.recent") }
            }

            // 最近连接：点一下只填入识别码，不自动连
            ListView {
                id: recentList
                anchors.top: ctrlCol.bottom
                anchors.topMargin: 4
                anchors.left: parent.left
                anchors.right: parent.right
                anchors.bottom: parent.bottom
                anchors.leftMargin: 14
                anchors.rightMargin: 14
                anchors.bottomMargin: 12
                clip: true
                boundsBehavior: Flickable.StopAtBounds
                model: RemoteControlStore.recents

                delegate: Rectangle {
                    id: recentRow
                    required property var modelData
                    width: recentList.width
                    height: 34
                    radius: 7
                    color: recentArea.containsMouse ? "#F2F5F8" : "transparent"

                    Text {
                        id: recentId
                        anchors.left: parent.left
                        anchors.leftMargin: 10
                        anchors.verticalCenter: parent.verticalCenter
                        text: RemoteControlStore.grouped(recentRow.modelData.id)
                        font.family: "Consolas"
                        font.pixelSize: 13
                        font.bold: true
                        color: "#1F2D3D"
                    }
                    Text {
                        id: recentFill
                        anchors.right: parent.right
                        anchors.rightMargin: 10
                        anchors.verticalCenter: parent.verticalCenter
                        text: I18n.t("rc.fill")
                        font.family: home.uiFont
                        font.pixelSize: 12
                        color: "#1565C0"
                    }
                    Text {
                        id: recentTime
                        anchors.right: recentFill.left
                        anchors.rightMargin: 14
                        anchors.verticalCenter: parent.verticalCenter
                        text: recentRow.modelData.time
                        font.family: home.uiFont
                        font.pixelSize: 12
                        color: "#B0BEC5"
                    }
                    Text {
                        anchors.left: recentId.right
                        anchors.leftMargin: 10
                        anchors.right: recentTime.left
                        anchors.rightMargin: 10
                        anchors.verticalCenter: parent.verticalCenter
                        elide: Text.ElideRight
                        text: recentRow.modelData.name
                        font.family: home.uiFont
                        font.pixelSize: 12
                        color: "#78909C"
                    }
                    MouseArea {
                        id: recentArea
                        anchors.fill: parent
                        hoverEnabled: true
                        enabled: !home.connecting
                        cursorShape: Qt.PointingHandCursor
                        onClicked: {
                            peerIdInput.text = RemoteControlStore.grouped(recentRow.modelData.id)
                            RemoteControlStore.connectError = ""
                            peerPwInput.forceActiveFocus()
                        }
                    }
                }
            }
        }
    }

    // ---------- 页脚 ----------
    Rectangle {
        id: foot
        anchors.left: parent.left
        anchors.right: parent.right
        anchors.bottom: parent.bottom
        height: 36
        color: "#F4F6F8"

        Rectangle { anchors.top: parent.top; width: parent.width; height: 1; color: "#D9DEE3" }
        Row {
            anchors.left: parent.left
            anchors.leftMargin: 22
            anchors.verticalCenter: parent.verticalCenter
            spacing: 22
            Text {
                text: I18n.t("rc.foot_mode")
                font.family: home.uiFont
                font.pixelSize: 12
                color: "#78909C"
            }
            Text {
                text: I18n.t("rc.foot_indep")
                font.family: home.uiFont
                font.pixelSize: 12
                color: "#78909C"
            }
        }
        // P1 假数据阶段的演示入口：看一眼「本机被控中」的红色提示条。P2 接真信令后删掉。
        Text {
            visible: RemoteControlStore.allowIncoming && !RemoteControlStore.incomingActive
            anchors.right: parent.right
            anchors.rightMargin: 22
            anchors.verticalCenter: parent.verticalCenter
            text: I18n.t("rc.demo_incoming")
            font.family: home.uiFont
            font.pixelSize: 12
            font.underline: true
            color: "#90A4AE"
            MouseArea {
                anchors.fill: parent
                anchors.margins: -6
                cursorShape: Qt.PointingHandCursor
                onClicked: RemoteControlStore.simulateIncoming()
            }
        }
    }
}
