import QtQuick
import Aifs.Components 1.0

// Remote control: "this PC can be controlled" settings.
//   ID, temporary password (6 digits, replaced after every use), the allow switch.
//   The protection password (what a controller enters to bind this PC, and what changing the temporary password here
//   needs) belongs to this computer, not to the account logged in; no default, set and changed here.
//   Who has bound this PC is deliberately not shown (decided 2026-12-24).
// Shown in two places with the same content: the login page (no login needed) and the remote-control page.
// Talks to RcHost (C++ RcHostService) only. Put it on a light background; the parent sets the width.
Item {
    id: panel

    implicitHeight: col.implicitHeight

    readonly property string uiFont: "PingFang HK"
    readonly property bool allowed: RcHost.allowIncoming
    // Switch off / not connected yet: the ID is greyed out (only bound PCs can connect right now)
    readonly property color codeColor: allowed && RcHost.online ? "#1F2D3D" : "#B0BEC5"

    onVisibleChanged: if (visible) RcHost.refresh()

    function digitsOf(s) { return String(s === undefined || s === null ? "" : s).replace(/\D/g, "") }
    function grouped(s) { return digitsOf(s).replace(/(\d{3})(?=\d)/g, "$1 ") }
    function copyText(t) { HttpClient.copyToClipboard(String(t)) }
    // Changing the temporary password needs the protection password; without one, set that first
    function newTempPassword() {
        if (RcHost.protect !== "set") {
            protectDialog.ask()
            return
        }
        tempPrompt.ask(I18n.t("rc.temp_ask_title"), I18n.t("rc.temp_ask_text"), function(pw) { RcHost.refreshPassword(pw) })
    }

    PcSecondaryPrompt { id: tempPrompt; placeholder: I18n.t("rc.protect_own_ph") }
    RemoteProtectDialog { id: protectDialog }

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
        Rectangle { width: parent.width; height: 1; color: "#ECEFF1" }
        Item { width: 1; height: 8 }

        // ---------- temporary password (ID + this = controls at once, nobody is asked) ----------
        FieldLabel { text: I18n.t("rc.temp_pw") }
        Item { width: 1; height: 2 }
        Item {
            width: parent.width
            height: 34
            Text {
                anchors.left: parent.left
                anchors.verticalCenter: parent.verticalCenter
                text: panel.allowed && RcHost.tempPassword !== "" ? panel.grouped(RcHost.tempPassword) : "--- ---"
                font.family: "Consolas"
                font.pixelSize: 22
                font.bold: true
                font.letterSpacing: 3
                color: panel.codeColor
            }
            Row {
                anchors.right: parent.right
                anchors.verticalCenter: parent.verticalCenter
                spacing: 8
                MiniButton {
                    enabled: panel.allowed && !RcHost.busy && RcHost.protect !== ""
                    label: I18n.t("rc.temp_new")
                    onClicked: panel.newTempPassword()
                }
                MiniButton {
                    enabled: panel.allowed && RcHost.tempPassword !== ""
                    label: I18n.t("btn.copy")
                    doneLabel: I18n.t("rc.copied")
                    onClicked: panel.copyText(RcHost.tempPassword)
                }
            }
        }
        Item { width: 1; height: 8 }

        // ---------- protection password of this computer ----------
        Item {
            width: parent.width
            height: Math.max(28, protectText.implicitHeight + 8)
            Text {
                id: protectLabel
                anchors.left: parent.left
                anchors.verticalCenter: parent.verticalCenter
                text: I18n.t("rc.protect")
                font.family: panel.uiFont
                font.pixelSize: 13
                color: "#37474F"
            }
            Text {
                id: protectText
                anchors.left: protectLabel.right
                anchors.leftMargin: 10
                anchors.right: protectBtn.left
                anchors.rightMargin: 10
                anchors.verticalCenter: parent.verticalCenter
                wrapMode: Text.Wrap
                // Registered but the reply had no such field: the server has not been updated yet
                text: RcHost.protect !== "" ? I18n.t("rc.protect_" + RcHost.protect)
                      : (RcHost.localId !== "" ? I18n.t("rc.host_old_server") : "")
                font.family: panel.uiFont
                font.pixelSize: 12
                color: RcHost.protect === "set" ? "#2E7D32" : "#E65100"
            }
            MiniButton {
                id: protectBtn
                anchors.right: parent.right
                anchors.verticalCenter: parent.verticalCenter
                visible: RcHost.protect !== ""
                enabled: !RcHost.busy
                primary: RcHost.protect === "unset"
                label: I18n.t(RcHost.protect === "set" ? "rc.protect_btn_change" : "rc.protect_btn_set")
                onClicked: protectDialog.ask()
            }
        }

        // ---------- error of the last operation ----------
        Item {
            width: parent.width
            height: 20
            Text {
                anchors.left: parent.left
                anchors.right: parent.right
                anchors.verticalCenter: parent.verticalCenter
                elide: Text.ElideRight
                visible: RcHost.errorKey !== ""
                text: RcHost.errorKey !== "" ? I18n.t(RcHost.errorKey) : ""
                font.family: panel.uiFont
                font.pixelSize: 12
                color: "#D32F2F"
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
        Text {
            width: parent.width
            wrapMode: Text.Wrap
            lineHeight: 1.4
            text: (panel.allowed ? I18n.t("rc.host_tip") : I18n.t("rc.host_off_tip"))
                  + I18n.t("rc.host_bind_tip")
            font.family: panel.uiFont
            font.pixelSize: 12
            color: panel.allowed ? "#90A4AE" : "#E65100"
        }
    }
}
