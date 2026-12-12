import QtQuick
import QtQuick.Controls
import Aifs.Components 1.0

// Remote control: "this PC can be controlled" settings.
//   ID + temporary password, permanent password, security code, the allow switch.
// Shown in two places with the same content: the login page (no login needed) and the remote-control page.
// Talks to RcHost (C++ RcHostService) only. Put it on a light background; the parent sets the width.
Item {
    id: panel

    implicitHeight: col.implicitHeight

    readonly property string uiFont: "PingFang HK"
    readonly property bool allowed: RcHost.allowIncoming
    // Switch off / not connected yet: ID and password are greyed out (nobody can connect right now)
    readonly property color codeColor: allowed && RcHost.online ? "#1F2D3D" : "#B0BEC5"
    property bool editPerm: false
    property bool editSec: false

    function digitsOf(s) { return String(s === undefined || s === null ? "" : s).replace(/\D/g, "") }
    function grouped(s) { return digitsOf(s).replace(/(\d{3})(?=\d)/g, "$1 ") }
    function copyText(t) { HttpClient.copyToClipboard(String(t)) }

    // A saved change closes its form
    Connections {
        target: RcHost
        function onNoticeChanged() {
            if (RcHost.doneKey !== "") {
                panel.editPerm = false
                panel.editSec = false
                permInput.text = ""
                secCurInput.text = ""
                secNewInput.text = ""
            }
        }
    }

    component MiniButton: Rectangle {
        id: mini
        property string label: ""
        property string doneLabel: ""       // shown briefly after a click (e.g. "Copied"); empty = unchanged
        property bool flashing: false
        property bool primary: false
        signal clicked()

        width: miniText.implicitWidth + 20
        height: 28
        radius: 6
        color: primary ? (miniArea.containsMouse ? "#0D47A1" : "#1565C0") : (miniArea.containsMouse ? "#ECEFF1" : "#FAFBFC")
        border.color: primary ? "transparent" : "#CFD8DC"
        border.width: 1
        opacity: enabled ? 1 : 0.5

        Text {
            id: miniText
            anchors.centerIn: parent
            text: mini.flashing && mini.doneLabel !== "" ? mini.doneLabel : mini.label
            font.family: "PingFang HK"
            font.pixelSize: 12
            color: mini.primary ? "#FFFFFF" : (mini.flashing && mini.doneLabel !== "" ? "#2E7D32" : "#546E7A")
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

    component SmallInput: TextField {
        id: smallInput
        height: 30
        leftPadding: 10
        font.family: "Consolas"
        font.pixelSize: 14
        color: "#1F2D3D"
        placeholderTextColor: "#B0BEC5"
        selectByMouse: true
        background: Rectangle {
            radius: 6
            color: "#FFFFFF"
            border.width: 1
            border.color: smallInput.activeFocus ? "#1565C0" : "#CFD8DC"
        }
        onTextEdited: RcHost.clearNotice()
    }

    Column {
        id: col
        width: parent.width
        spacing: 0

        // ---------- title + status ----------
        Item {
            width: parent.width
            height: 22
            Row {
                anchors.left: parent.left
                anchors.verticalCenter: parent.verticalCenter
                spacing: 8
                Rectangle {
                    width: 8; height: 8; radius: 4
                    color: panel.allowed && RcHost.online ? "#4CAF50" : "#90A4AE"
                    anchors.verticalCenter: parent.verticalCenter
                }
                Text {
                    text: I18n.t("rc.host_title")
                    font.family: panel.uiFont
                    font.pixelSize: 14
                    font.weight: Font.DemiBold
                    color: "#455A64"
                    anchors.verticalCenter: parent.verticalCenter
                }
            }
            Text {
                anchors.right: parent.right
                anchors.verticalCenter: parent.verticalCenter
                text: !panel.allowed ? I18n.t("rc.host_st_off") : (RcHost.online ? I18n.t("rc.host_st_on") : I18n.t("rc.host_st_wait"))
                font.family: panel.uiFont
                font.pixelSize: 12
                color: panel.allowed && RcHost.online ? "#2E7D32" : "#90A4AE"
            }
        }
        Item { width: 1; height: 14 }

        // ---------- ID ----------
        FieldLabel { text: I18n.t("rc.local_id") }
        Item { width: 1; height: 2 }
        Item {
            width: parent.width
            height: 38
            Text {
                anchors.left: parent.left
                anchors.verticalCenter: parent.verticalCenter
                text: RcHost.localId !== "" ? panel.grouped(RcHost.localId) : "--- --- ---"
                font.family: "Consolas"
                font.pixelSize: 28
                font.bold: true
                font.letterSpacing: 3
                color: panel.codeColor
            }
            MiniButton {
                anchors.right: parent.right
                anchors.verticalCenter: parent.verticalCenter
                label: I18n.t("btn.copy")
                doneLabel: I18n.t("rc.copied")
                onClicked: panel.copyText(RcHost.localId)
            }
        }
        Item { width: 1; height: 10 }

        // ---------- temporary password ----------
        FieldLabel { text: I18n.t("rc.temp_pw") }
        Item { width: 1; height: 2 }
        Item {
            width: parent.width
            height: 32
            Text {
                anchors.left: parent.left
                anchors.verticalCenter: parent.verticalCenter
                text: RcHost.tempPassword !== "" ? panel.grouped(RcHost.tempPassword) : "--- ---"
                font.family: "Consolas"
                font.pixelSize: 22
                font.weight: Font.DemiBold
                font.letterSpacing: 4
                color: panel.codeColor
            }
            Row {
                anchors.right: parent.right
                anchors.verticalCenter: parent.verticalCenter
                spacing: 8
                MiniButton {
                    label: I18n.t("rc.pw_new")
                    onClicked: RcHost.refreshPassword()
                }
                MiniButton {
                    label: I18n.t("btn.copy")
                    doneLabel: I18n.t("rc.copied")
                    onClicked: panel.copyText(RcHost.tempPassword)
                }
            }
        }
        Item { width: 1; height: 10 }
        Rectangle { width: parent.width; height: 1; color: "#ECEFF1" }
        Item { width: 1; height: 8 }

        // ---------- permanent password ----------
        Item {
            width: parent.width
            height: 30
            Row {
                anchors.left: parent.left
                anchors.verticalCenter: parent.verticalCenter
                spacing: 10
                Text {
                    text: I18n.t("rc.perm_pw")
                    font.family: panel.uiFont
                    font.pixelSize: 13
                    color: "#37474F"
                }
                Text {
                    text: RcHost.hasPermPassword ? I18n.t("rc.perm_set") : I18n.t("rc.perm_unset")
                    font.family: panel.uiFont
                    font.pixelSize: 12
                    color: RcHost.hasPermPassword ? "#2E7D32" : "#90A4AE"
                }
            }
            Row {
                anchors.right: parent.right
                anchors.verticalCenter: parent.verticalCenter
                spacing: 8
                visible: !panel.editPerm
                MiniButton {
                    visible: RcHost.hasPermPassword
                    enabled: !RcHost.busy
                    label: I18n.t("rc.btn_remove")
                    onClicked: RcHost.setPermPassword("")
                }
                MiniButton {
                    label: RcHost.hasPermPassword ? I18n.t("rc.btn_change") : I18n.t("rc.btn_set")
                    onClicked: {
                        RcHost.clearNotice()
                        panel.editSec = false
                        panel.editPerm = true
                        permInput.forceActiveFocus()
                    }
                }
            }
        }
        Item {
            width: parent.width
            height: panel.editPerm ? 38 : 0
            visible: panel.editPerm
            SmallInput {
                id: permInput
                anchors.left: parent.left
                anchors.right: permButtons.left
                anchors.rightMargin: 8
                anchors.verticalCenter: parent.verticalCenter
                maximumLength: 20
                placeholderText: I18n.t("rc.perm_ph")
                validator: RegularExpressionValidator { regularExpression: /[A-Za-z0-9]*/ }
                onAccepted: RcHost.setPermPassword(text)
            }
            Row {
                id: permButtons
                anchors.right: parent.right
                anchors.verticalCenter: parent.verticalCenter
                spacing: 8
                MiniButton {
                    primary: true
                    enabled: !RcHost.busy && permInput.text.length >= 6
                    label: I18n.t("rc.btn_save")
                    onClicked: RcHost.setPermPassword(permInput.text)
                }
                MiniButton {
                    label: I18n.t("rc.btn_cancel")
                    onClicked: { panel.editPerm = false; permInput.text = ""; RcHost.clearNotice() }
                }
            }
        }

        // ---------- security code ----------
        Item {
            width: parent.width
            height: 30
            Row {
                anchors.left: parent.left
                anchors.verticalCenter: parent.verticalCenter
                spacing: 10
                Text {
                    text: I18n.t("rc.sec_code")
                    font.family: panel.uiFont
                    font.pixelSize: 13
                    color: "#37474F"
                }
                Text {
                    text: RcHost.securityDefault ? I18n.t("rc.sec_default") : I18n.t("rc.sec_changed")
                    font.family: panel.uiFont
                    font.pixelSize: 12
                    color: RcHost.securityDefault ? "#D32F2F" : "#2E7D32"
                }
            }
            MiniButton {
                anchors.right: parent.right
                anchors.verticalCenter: parent.verticalCenter
                visible: !panel.editSec
                label: I18n.t("rc.btn_change")
                onClicked: {
                    RcHost.clearNotice()
                    panel.editPerm = false
                    panel.editSec = true
                    secCurInput.forceActiveFocus()
                }
            }
        }
        Item {
            width: parent.width
            height: panel.editSec ? 38 : 0
            visible: panel.editSec
            Row {
                anchors.left: parent.left
                anchors.right: secButtons.left
                anchors.rightMargin: 8
                anchors.verticalCenter: parent.verticalCenter
                spacing: 8
                SmallInput {
                    id: secCurInput
                    width: (parent.width - parent.spacing) / 2
                    maximumLength: 6
                    placeholderText: I18n.t("rc.sec_cur_ph")
                    validator: RegularExpressionValidator { regularExpression: /[0-9]*/ }
                    KeyNavigation.tab: secNewInput
                    onAccepted: secNewInput.forceActiveFocus()
                }
                SmallInput {
                    id: secNewInput
                    width: (parent.width - parent.spacing) / 2
                    maximumLength: 6
                    placeholderText: I18n.t("rc.sec_new_ph")
                    validator: RegularExpressionValidator { regularExpression: /[0-9]*/ }
                    KeyNavigation.tab: secCurInput
                    onAccepted: RcHost.changeSecurityCode(secCurInput.text, text)
                }
            }
            Row {
                id: secButtons
                anchors.right: parent.right
                anchors.verticalCenter: parent.verticalCenter
                spacing: 8
                MiniButton {
                    primary: true
                    enabled: !RcHost.busy && secCurInput.text.length === 6 && secNewInput.text.length === 6
                    label: I18n.t("rc.btn_save")
                    onClicked: RcHost.changeSecurityCode(secCurInput.text, secNewInput.text)
                }
                MiniButton {
                    label: I18n.t("rc.btn_cancel")
                    onClicked: { panel.editSec = false; secCurInput.text = ""; secNewInput.text = ""; RcHost.clearNotice() }
                }
            }
        }

        // ---------- result of the last change ----------
        Item {
            width: parent.width
            height: 20
            Text {
                anchors.left: parent.left
                anchors.right: parent.right
                anchors.verticalCenter: parent.verticalCenter
                elide: Text.ElideRight
                visible: RcHost.errorKey !== "" || RcHost.doneKey !== ""
                text: RcHost.errorKey !== "" ? I18n.t(RcHost.errorKey) : (RcHost.doneKey !== "" ? I18n.t(RcHost.doneKey) : "")
                font.family: panel.uiFont
                font.pixelSize: 12
                color: RcHost.errorKey !== "" ? "#D32F2F" : "#2E7D32"
            }
        }

        // ---------- the switch ----------
        Rectangle {
            width: parent.width
            height: 42
            radius: 8
            color: panel.allowed ? "#EEF6EE" : "#F1F3F5"
            Text {
                anchors.left: parent.left
                anchors.leftMargin: 14
                anchors.verticalCenter: parent.verticalCenter
                text: I18n.t("rc.allow")
                font.family: panel.uiFont
                font.pixelSize: 13
                color: "#37474F"
            }
            Rectangle {
                anchors.right: parent.right
                anchors.rightMargin: 14
                anchors.verticalCenter: parent.verticalCenter
                width: 40; height: 22; radius: 11
                color: panel.allowed ? "#4CAF50" : "#90A4AE"
                Rectangle {
                    width: 18; height: 18; radius: 9
                    color: "#FFFFFF"
                    x: panel.allowed ? parent.width - width - 2 : 2
                    anchors.verticalCenter: parent.verticalCenter
                    Behavior on x { NumberAnimation { duration: 150 } }
                }
                MouseArea {
                    anchors.fill: parent
                    anchors.margins: -6
                    cursorShape: Qt.PointingHandCursor
                    onClicked: RcHost.setAllowIncoming(!panel.allowed)
                }
            }
        }
        Item { width: 1; height: 8 }

        // ---------- what this means ----------
        Rectangle {
            visible: panel.allowed && RcHost.securityDefault
            width: parent.width
            height: visible ? warnText.implicitHeight + 16 : 0
            radius: 8
            color: "#FFEBEE"
            Text {
                id: warnText
                anchors.left: parent.left
                anchors.right: parent.right
                anchors.margins: 10
                anchors.verticalCenter: parent.verticalCenter
                wrapMode: Text.Wrap
                text: I18n.t("rc.sec_warn")
                font.family: panel.uiFont
                font.pixelSize: 12
                color: "#C62828"
            }
        }
        Item { width: 1; height: panel.allowed && RcHost.securityDefault ? 6 : 0 }
        Text {
            width: parent.width
            wrapMode: Text.Wrap
            lineHeight: 1.4
            text: panel.allowed ? I18n.t("rc.host_tip") : I18n.t("rc.host_off_tip")
            font.family: panel.uiFont
            font.pixelSize: 12
            color: panel.allowed ? "#90A4AE" : "#E65100"
        }
    }
}
