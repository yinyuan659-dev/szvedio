import QtQuick
import QtQuick.Controls

// 远程控制：主界面（没在控制别人时显示；连上以后对方的画面在主界面的实时流窗口里，见 RemoteLiveView）。
//   左卡 = 本机被控的设置（RemoteHostPanel，和登录页那块是同一个；不依赖登录）
//   右卡 = 控制别人：输对方识别码 → 已绑定的直接连 / 带临时密码直接连 / 不带密码请对方同意；
//          输对方的保护密码绑定（解绑也要）；已绑定 / 最近连接列表
// 右卡只读写 RemoteControlStore，不碰 MainPage。
Item {
    id: home

    readonly property string uiFont: "PingFang HK"
    readonly property bool connecting: RemoteControlStore.sessionState === RemoteControlStore.stateConnecting
    // Bound PCs first, then recent ones that are not bound
    readonly property var rows: listRows()

    function listRows() {
        var out = [], seen = {}
        var b = RemoteControlStore.bindings
        for (var i = 0; i < b.length; i++) {
            out.push({ "kind": "bound", "id": b[i].code, "name": b[i].name, "online": b[i].online, "valid": b[i].valid, "time": "" })
            seen[b[i].code] = true
        }
        var r = RemoteControlStore.recents
        for (var j = 0; j < r.length; j++)
            if (!seen[r[j].id])
                out.push({ "kind": "recent", "id": r[j].id, "name": r[j].name, "online": false, "valid": false, "time": r[j].time })
        return out
    }

    function submit() { askThenConnect(peerIdInput.text, peerPwInput.text) }

    // 连上以后，实时流窗口会改成显示对方电脑的画面：手机画面要停、现有的截图慢放要清空。
    // 有这两样里的任何一样，先问一句（用户 12-12 定的）；都没有就直接连。
    property string pendingId: ""
    property string pendingPw: ""
    function askThenConnect(id, password) {
        RemoteControlStore.clearBindError()
        if (!RemoteControlStore.phoneLiveOn && RemoteControlStore.captureCount <= 0) {
            RemoteControlStore.connectTo(id, password)
            return
        }
        pendingId = id
        pendingPw = password
        switchBox.ask()
    }
    function submitBind() {
        RemoteControlStore.clearError()
        RemoteControlStore.bind(peerIdInput.text, secInput.text)
    }
    // 解绑也要对方的保护密码；对方已经改过密码的（失效的）只是从列表里去掉，不用输
    function askUnbind(row) {
        RemoteControlStore.clearError()
        RemoteControlStore.clearBindError()
        if (!row.valid) {
            RemoteControlStore.unbind(row.id, "")
            return
        }
        unbindPrompt.ask(I18n.t("rc.unbind_title") + "  " + RemoteControlStore.grouped(row.id), I18n.t("rc.unbind_text"),
                         function(pw) { RemoteControlStore.unbind(row.id, pw) })
    }
    function focusFirstInput() { peerIdInput.forceActiveFocus() }

    Connections {
        target: RemoteControlStore
        // 连上以后清掉密码框（不留在界面上）
        function onSessionStateChanged() {
            if (RemoteControlStore.sessionState === RemoteControlStore.stateConnected)
                peerPwInput.text = ""
        }
        function onBound(code) { secInput.text = "" }
    }
    // The list shows who is online: refresh it when the page is shown
    onVisibleChanged: if (visible) RemoteControlStore.refreshBindings()

    // ---------- 小控件 ----------
    // 内联组件不和本文件共用作用域：里面不引用 home 等外层 id，只用自己的属性和单例。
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
        height: 40
        leftPadding: 14
        font.family: "Consolas"
        font.pixelSize: 17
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
        onTextEdited: { RemoteControlStore.clearError(); RemoteControlStore.clearBindError() }
    }

    component LinkText: Text {
        id: link
        property bool danger: false
        signal clicked()
        font.family: "PingFang HK"
        font.pixelSize: 12
        color: danger ? "#C62828" : "#1565C0"
        MouseArea {
            anchors.fill: parent
            anchors.margins: -5
            cursorShape: Qt.PointingHandCursor
            onClicked: link.clicked()
        }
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
        height: Math.max(420, Math.min(foot.y - head.height - 40, 560))
        spacing: 18

        // 左：本机（被控）—— 和登录页「远程被控设置」是同一块
        Rectangle {
            id: selfCard
            width: (cards.width - cards.spacing) / 2
            height: cards.height
            radius: 10
            color: "#FFFFFF"
            border.color: "#E3E7EB"
            border.width: 1
            clip: true

            RemoteHostPanel {
                anchors.top: parent.top
                anchors.left: parent.left
                anchors.right: parent.right
                anchors.margins: 24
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
                Item { width: 1; height: 16 }

                FieldLabel { text: I18n.t("rc.peer_id") }
                Item { width: 1; height: 5 }
                CodeInput {
                    id: peerIdInput
                    width: parent.width
                    maximumLength: 11
                    placeholderText: I18n.t("rc.peer_id_ph")
                    KeyNavigation.tab: peerPwInput
                    onAccepted: peerPwInput.forceActiveFocus()
                }
                Item { width: 1; height: 12 }

                FieldLabel { text: I18n.t("rc.peer_pw") }
                Item { width: 1; height: 5 }
                CodeInput {
                    id: peerPwInput
                    width: parent.width
                    rightPadding: 34
                    maximumLength: 7
                    placeholderText: I18n.t("rc.peer_pw_ph")
                    KeyNavigation.tab: secInput
                    onAccepted: home.submit()
                    PwEye {}
                }
                Item { width: 1; height: 14 }

                Rectangle {
                    id: connectBtn
                    width: parent.width
                    height: 44
                    radius: 8
                    color: home.connecting ? "#90A4AE" : (connectArea.containsMouse ? "#0D47A1" : "#1565C0")
                    Text {
                        anchors.centerIn: parent
                        text: !home.connecting ? I18n.t("rc.connect")
                              : (RemoteControlStore.waitingConsent ? I18n.t("rc.waiting_consent") : I18n.t("rc.connecting"))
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

                // 出错提示 / 连接中可取消（占同一行，避免下面的内容上下跳）
                Item {
                    width: parent.width
                    height: 24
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

                // 用对方的保护密码绑定上面填的那台电脑
                FieldLabel { text: I18n.t("rc.bind_hint") }
                Item { width: 1; height: 5 }
                Item {
                    width: parent.width
                    height: 36
                    CodeInput {
                        id: secInput
                        anchors.left: parent.left
                        anchors.verticalCenter: parent.verticalCenter
                        width: 230
                        height: 34
                        rightPadding: 34
                        font.pixelSize: 15
                        maximumLength: 20
                        placeholderText: I18n.t("rc.bind_sec_ph")
                        validator: RegularExpressionValidator { regularExpression: /[A-Za-z0-9]*/ }
                        KeyNavigation.tab: peerIdInput
                        onAccepted: home.submitBind()
                        PwEye {}
                    }
                    Rectangle {
                        id: bindBtn
                        anchors.left: secInput.right
                        anchors.leftMargin: 10
                        anchors.verticalCenter: parent.verticalCenter
                        width: bindText.implicitWidth + 30
                        height: 34
                        radius: 8
                        color: RemoteControlStore.bindBusy ? "#ECEFF1" : (bindArea.containsMouse ? "#E3F2FD" : "#FFFFFF")
                        border.color: "#1565C0"
                        border.width: 1
                        Text {
                            id: bindText
                            anchors.centerIn: parent
                            text: I18n.t("rc.bind_btn")
                            font.family: home.uiFont
                            font.pixelSize: 13
                            color: "#1565C0"
                        }
                        MouseArea {
                            id: bindArea
                            anchors.fill: parent
                            hoverEnabled: true
                            enabled: !RemoteControlStore.bindBusy && !home.connecting
                            cursorShape: Qt.PointingHandCursor
                            onClicked: home.submitBind()
                        }
                    }
                }
                Text {   // 绑定 / 解绑没成功的原因：要能看全（比如「对方还没设置好保护密码」）
                    width: parent.width
                    topPadding: 6
                    wrapMode: Text.Wrap
                    visible: RemoteControlStore.bindError !== ""
                    text: RemoteControlStore.bindError !== "" ? I18n.t(RemoteControlStore.bindError) : ""
                    font.family: home.uiFont
                    font.pixelSize: 12
                    color: "#D32F2F"
                }
                Item { width: 1; height: 10 }
                Rectangle { width: parent.width; height: 1; color: "#ECEFF1" }
                Item { width: 1; height: 8 }
                FieldLabel { text: I18n.t("rc.bound_title") }
            }

            // 已绑定的电脑（可以直接连）+ 最近连接（点一下只填入识别码，不自动连）
            ListView {
                id: peerList
                anchors.top: ctrlCol.bottom
                anchors.topMargin: 4
                anchors.left: parent.left
                anchors.right: parent.right
                anchors.bottom: parent.bottom
                anchors.leftMargin: 14
                anchors.rightMargin: 14
                anchors.bottomMargin: 10
                clip: true
                boundsBehavior: Flickable.StopAtBounds
                model: home.rows

                delegate: Rectangle {
                    id: peerRow
                    required property var modelData
                    readonly property bool isBound: modelData.kind === "bound"
                    width: peerList.width
                    height: 34
                    radius: 7
                    color: rowArea.containsMouse ? "#F2F5F8" : "transparent"

                    // Clicking the row fills in the ID (declared first so the links on top get their clicks)
                    MouseArea {
                        id: rowArea
                        anchors.fill: parent
                        hoverEnabled: true
                        enabled: !home.connecting
                        cursorShape: Qt.PointingHandCursor
                        onClicked: {
                            peerIdInput.text = RemoteControlStore.grouped(peerRow.modelData.id)
                            RemoteControlStore.clearError()
                            if (peerRow.isBound && peerRow.modelData.valid) peerIdInput.forceActiveFocus()
                            else peerPwInput.forceActiveFocus()
                        }
                    }
                    Rectangle {
                        id: rowDot
                        anchors.left: parent.left
                        anchors.leftMargin: 10
                        anchors.verticalCenter: parent.verticalCenter
                        width: 8; height: 8; radius: 4
                        color: !peerRow.isBound ? "transparent" : (peerRow.modelData.online ? "#4CAF50" : "#CFD8DC")
                    }
                    Text {
                        id: rowId
                        anchors.left: rowDot.right
                        anchors.leftMargin: 8
                        anchors.verticalCenter: parent.verticalCenter
                        text: RemoteControlStore.grouped(peerRow.modelData.id)
                        font.family: "Consolas"
                        font.pixelSize: 13
                        font.bold: true
                        color: "#1F2D3D"
                    }
                    Row {
                        id: rowActions
                        anchors.right: parent.right
                        anchors.rightMargin: 10
                        anchors.verticalCenter: parent.verticalCenter
                        spacing: 14
                        Text {
                            visible: !peerRow.isBound
                            text: peerRow.modelData.time
                            font.family: home.uiFont
                            font.pixelSize: 12
                            color: "#B0BEC5"
                        }
                        Text {
                            visible: !peerRow.isBound
                            text: I18n.t("rc.fill")
                            font.family: home.uiFont
                            font.pixelSize: 12
                            color: "#1565C0"
                        }
                        Text {
                            visible: peerRow.isBound && !peerRow.modelData.valid
                            text: I18n.t("rc.bound_invalid")
                            font.family: home.uiFont
                            font.pixelSize: 12
                            color: "#D32F2F"
                        }
                        Text {
                            visible: peerRow.isBound && peerRow.modelData.valid && !peerRow.modelData.online
                            text: I18n.t("rc.bound_offline")
                            font.family: home.uiFont
                            font.pixelSize: 12
                            color: "#B0BEC5"
                        }
                        LinkText {
                            visible: peerRow.isBound && peerRow.modelData.valid && peerRow.modelData.online && !home.connecting
                            text: I18n.t("rc.bound_connect")
                            font.weight: Font.DemiBold
                            onClicked: {
                                peerIdInput.text = RemoteControlStore.grouped(peerRow.modelData.id)
                                home.askThenConnect(peerRow.modelData.id, "")
                            }
                        }
                        LinkText {
                            visible: peerRow.isBound && !home.connecting
                            danger: true
                            text: I18n.t("rc.bound_unbind")
                            onClicked: home.askUnbind(peerRow.modelData)
                        }
                    }
                    Text {
                        anchors.left: rowId.right
                        anchors.leftMargin: 10
                        anchors.right: rowActions.left
                        anchors.rightMargin: 10
                        anchors.verticalCenter: parent.verticalCenter
                        elide: Text.ElideRight
                        text: peerRow.modelData.name
                        font.family: home.uiFont
                        font.pixelSize: 12
                        color: "#78909C"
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
    }

    PcSecondaryPrompt { id: unbindPrompt; placeholder: I18n.t("rc.bind_sec_ph") }

    // ---------- 连接前的确认（盖住这一页）----------
    RemoteConfirmBox {
        id: switchBox
        title: I18n.t("rc.live_ask_title")
        text: (RemoteControlStore.phoneLiveOn ? I18n.t("rc.live_ask_phone") : I18n.t("rc.live_ask_plain"))
              + (RemoteControlStore.captureCount > 0 ? I18n.t("rc.live_ask_caps") : "")
        okText: I18n.t("rc.live_ask_ok")
        cancelText: I18n.t("rc.btn_cancel")
        onAccepted: {
            RemoteControlStore.connectTo(home.pendingId, home.pendingPw)
            home.pendingPw = ""
        }
        onRejected: home.pendingPw = ""
    }
}
