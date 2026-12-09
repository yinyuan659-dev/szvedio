import QtQuick

// 远程控制：本机正在被别人控制时，挂在顶部导航栏下方正中的红色提示条。
//   不管当前在主界面还是远程控制页都显示；「立即断开」随时可点。
// 只读写 RemoteControlStore，不碰 MainPage。
Rectangle {
    id: banner

    width: bannerRow.implicitWidth + 26
    height: 38
    radius: 19
    color: "#C62828"
    border.color: "#40FFFFFF"
    border.width: 1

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
            text: (RemoteControlStore.incomingPeerName !== "" ? RemoteControlStore.incomingPeerName + "（" : "")
                  + RemoteControlStore.grouped(RemoteControlStore.incomingPeerId)
                  + (RemoteControlStore.incomingPeerName !== "" ? "）" : " ")
                  + I18n.t("rc.banner_text")
                  + RemoteControlStore.durationText(RemoteControlStore.incomingSeconds)
            font.family: "PingFang HK"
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
                font.family: "PingFang HK"
                font.pixelSize: 12
                font.weight: Font.DemiBold
                color: "#C62828"
            }
            MouseArea {
                id: stopArea
                anchors.fill: parent
                hoverEnabled: true
                cursorShape: Qt.PointingHandCursor
                onClicked: RemoteControlStore.endIncoming()
            }
        }
    }
}
