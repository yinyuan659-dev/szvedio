import QtQuick
import Aifs.Components 1.0

// Remote control, controlled side: what the person at THIS PC must always be able to see and do,
// whatever page the window is on (login page or main page):
//   1. the question "X wants to control this PC" when someone connects with a password (accept / decline, 30 s);
//   2. the red bar "X is controlling this PC" with a button to end it at once.
// Main.qml places one of these over everything. Talks to RcHost only.
Item {
    id: overlay
    anchors.fill: parent
    z: 9000

    readonly property string uiFont: "PingFang HK"
    function grouped(s) { return String(s === undefined || s === null ? "" : s).replace(/\D/g, "").replace(/(\d{3})(?=\d)/g, "$1 ") }
    function durationText(sec) {
        var m = Math.floor(sec / 60), s = sec % 60
        return (m < 10 ? "0" : "") + m + ":" + (s < 10 ? "0" : "") + s
    }
    function who(name, id) { return (name !== "" ? name + "（" : "") + grouped(id) + (name !== "" ? "）" : "") }

    // A request needs an answer: bring the window to the front
    Connections {
        target: RcHost
        function onPendingChanged() {
            var w = overlay.Window.window
            if (!RcHost.pendingActive || !w) return
            if (w.visibility === Window.Minimized || w.visibility === Window.Hidden) w.showNormal()
            w.raise()
            w.requestActivate()
        }
    }

    // ---------- 1. consent ----------
    Rectangle {
        anchors.fill: parent
        visible: RcHost.pendingActive
        color: "#99000000"
        MouseArea { anchors.fill: parent; hoverEnabled: true; acceptedButtons: Qt.AllButtons; onWheel: function(wheel) { wheel.accepted = true } }

        Rectangle {
            anchors.centerIn: parent
            width: Math.min(parent.width - 40, 420)
            height: askCol.implicitHeight + 44
            radius: 10
            color: "#FFFFFF"

            Column {
                id: askCol
                anchors.left: parent.left
                anchors.right: parent.right
                anchors.top: parent.top
                anchors.margins: 22
                spacing: 12

                Text {
                    text: I18n.t("rc.ask_title")
                    font.family: overlay.uiFont
                    font.pixelSize: 16
                    font.weight: Font.DemiBold
                    color: "#263238"
                }
                Text {
                    width: parent.width
                    wrapMode: Text.Wrap
                    lineHeight: 1.4
                    text: overlay.who(RcHost.pendingPeerName, RcHost.pendingPeerId) + I18n.t("rc.ask_text")
                    font.family: overlay.uiFont
                    font.pixelSize: 14
                    color: "#37474F"
                }
                Text {
                    text: RcHost.pendingSeconds + I18n.t("rc.ask_auto")
                    font.family: overlay.uiFont
                    font.pixelSize: 12
                    color: "#90A4AE"
                }
                Row {
                    anchors.right: parent.right
                    spacing: 12
                    Rectangle {
                        width: rejectText.implicitWidth + 40
                        height: 36
                        radius: 6
                        color: rejectArea.containsMouse ? "#ECEFF1" : "#FAFBFC"
                        border.color: "#CFD8DC"
                        border.width: 1
                        Text {
                            id: rejectText
                            anchors.centerIn: parent
                            text: I18n.t("rc.ask_reject")
                            font.family: overlay.uiFont
                            font.pixelSize: 14
                            color: "#455A64"
                        }
                        MouseArea {
                            id: rejectArea
                            anchors.fill: parent
                            hoverEnabled: true
                            cursorShape: Qt.PointingHandCursor
                            onClicked: RcHost.rejectPending()
                        }
                    }
                    Rectangle {
                        width: acceptText.implicitWidth + 40
                        height: 36
                        radius: 6
                        color: acceptArea.containsMouse ? "#0D47A1" : "#1565C0"
                        Text {
                            id: acceptText
                            anchors.centerIn: parent
                            text: I18n.t("rc.ask_accept")
                            font.family: overlay.uiFont
                            font.pixelSize: 14
                            font.weight: Font.DemiBold
                            color: "#FFFFFF"
                        }
                        MouseArea {
                            id: acceptArea
                            anchors.fill: parent
                            hoverEnabled: true
                            cursorShape: Qt.PointingHandCursor
                            onClicked: RcHost.acceptPending()
                        }
                    }
                }
            }
        }
    }

    // ---------- 2. being controlled ----------
    Rectangle {
        id: banner
        anchors.top: parent.top
        anchors.topMargin: 46
        anchors.horizontalCenter: parent.horizontalCenter
        visible: RcHost.incomingActive
        width: Math.min(bannerRow.implicitWidth + 26, parent.width - 16)
        height: 38
        radius: 19
        color: "#C62828"
        border.color: "#40FFFFFF"
        border.width: 1
        clip: true

        Row {
            id: bannerRow
            anchors.left: parent.left
            anchors.leftMargin: 16
            anchors.verticalCenter: parent.verticalCenter
            spacing: 10

            Rectangle {
                width: 9; height: 9; radius: 4.5
                color: "#FFFFFF"
                anchors.verticalCenter: parent.verticalCenter
                SequentialAnimation on opacity {
                    running: banner.visible
                    loops: Animation.Infinite
                    NumberAnimation { to: 0.25; duration: 600 }
                    NumberAnimation { to: 1.0; duration: 600 }
                }
            }
            Text {
                anchors.verticalCenter: parent.verticalCenter
                text: overlay.who(RcHost.incomingPeerName, RcHost.incomingPeerId) + " "
                      + I18n.t("rc.banner_text") + overlay.durationText(RcHost.incomingSeconds)
                font.family: overlay.uiFont
                font.pixelSize: 13
                color: "#FFFFFF"
            }
            Rectangle {
                width: stopText.implicitWidth + 28
                height: 28
                radius: 14
                color: stopArea.containsMouse ? "#FFEBEE" : "#FFFFFF"
                anchors.verticalCenter: parent.verticalCenter
                Text {
                    id: stopText
                    anchors.centerIn: parent
                    text: I18n.t("rc.banner_stop")
                    font.family: overlay.uiFont
                    font.pixelSize: 12
                    font.weight: Font.DemiBold
                    color: "#C62828"
                }
                MouseArea {
                    id: stopArea
                    anchors.fill: parent
                    hoverEnabled: true
                    cursorShape: Qt.PointingHandCursor
                    onClicked: RcHost.endIncoming()
                }
            }
        }
    }
}
