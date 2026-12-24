import QtQuick
import QtQuick.Controls
import Aifs.Components 1.0

// Set / change this computer's protection password (remote control). ask() opens it: the first time it asks for the
// new password twice, later also for the current one. Stays open until the server has accepted it.
// Talks to RcHost (C++ RcHostService) only; nothing here has to do with the account logged in.
Popup {
    id: dialog
    anchors.centerIn: Overlay.overlay
    width: Overlay.overlay ? Math.min(380, Overlay.overlay.width - 24) : 380   // the login window is narrow
    modal: true
    focus: true
    closePolicy: Popup.CloseOnEscape
    padding: 20

    property bool changing: false      // a password is already set
    property string localError: ""
    readonly property string uiFont: "PingFang HK"

    function ask() {
        changing = RcHost.protect === "set"
        localError = ""
        RcHost.clearNotice()
        curInput.text = ""
        newInput.text = ""
        againInput.text = ""
        open()
        if (changing) curInput.forceActiveFocus()
        else newInput.forceActiveFocus()
    }

    function submit() {
        if (RcHost.busy) return
        if (changing && curInput.text.trim() === "") { curInput.forceActiveFocus(); return }
        if (!/^[A-Za-z0-9]{6,20}$/.test(newInput.text)) { localError = I18n.t("rc.err_sec_format"); newInput.forceActiveFocus(); return }
        if (newInput.text !== againInput.text) { localError = I18n.t("rc.protect_mismatch"); againInput.forceActiveFocus(); return }
        localError = ""
        RcHost.setProtectPassword(changing ? curInput.text : "", newInput.text)
    }

    // Do not leave the passwords in the (hidden) input fields
    onClosed: { curInput.text = ""; newInput.text = ""; againInput.text = "" }

    Connections {
        target: RcHost
        function onProtectSaved() { dialog.close() }
    }

    component PwInput: TextField {
        id: pwInput
        width: parent ? parent.width : 0
        height: 36
        rightPadding: 30
        font.pixelSize: 14
        maximumLength: 20
        selectByMouse: true
        validator: RegularExpressionValidator { regularExpression: /[A-Za-z0-9]*/ }
        PwEye {}
    }

    background: Rectangle {
        color: "#FFFFFF"
        radius: 8
        border.color: "#CFD8DC"
        border.width: 1
    }

    contentItem: Column {
        spacing: 10

        Text {
            text: I18n.t(dialog.changing ? "rc.protect_title_change" : "rc.protect_title_set")
            font.family: dialog.uiFont
            font.pixelSize: 16
            font.bold: true
            color: "#263238"
        }
        Text {
            width: parent.width
            wrapMode: Text.Wrap
            lineHeight: 1.3
            text: I18n.t("rc.protect_note") + (dialog.changing ? I18n.t("rc.protect_note_change") : "")
            font.family: dialog.uiFont
            font.pixelSize: 12
            color: "#78909C"
        }
        PwInput {
            id: curInput
            visible: dialog.changing
            placeholderText: I18n.t("rc.protect_cur_ph")
            onTextEdited: dialog.localError = ""
            onAccepted: newInput.forceActiveFocus()
        }
        PwInput {
            id: newInput
            placeholderText: I18n.t("rc.protect_new_ph")
            onTextEdited: dialog.localError = ""
            onAccepted: againInput.forceActiveFocus()
        }
        PwInput {
            id: againInput
            placeholderText: I18n.t("rc.protect_again_ph")
            onTextEdited: dialog.localError = ""
            onAccepted: dialog.submit()
        }
        Text {
            width: parent.width
            wrapMode: Text.Wrap
            text: dialog.localError !== "" ? dialog.localError : (RcHost.errorKey !== "" ? I18n.t(RcHost.errorKey) : " ")
            font.family: dialog.uiFont
            font.pixelSize: 12
            color: "#D32F2F"
        }
        Row {
            anchors.right: parent.right
            spacing: 10
            Button {
                text: I18n.t("rc.btn_cancel")
                width: 80
                onClicked: dialog.close()
            }
            Button {
                text: I18n.t("rc.btn_ok")
                width: 80
                highlighted: true
                enabled: !RcHost.busy
                onClicked: dialog.submit()
            }
        }
    }
}
