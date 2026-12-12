import QtQuick

// 远程控制：一个「先问一句」的确认框（盖住父项、居中一张卡片）。
//
// 用在两处：连接前（RemoteControlHome：手机画面会停、截图慢放会清空）和断开前（RemoteLiveView）。
// 不用 QtQuick.Controls 的 Popup：那个挂在整个窗口上，这里只想盖住自己所在的那一块。
//
//   box.ask()  弹出；点「确定」发 accepted()，点「取消」/ 点卡片外面发 rejected()，两种都会自己关掉。
Rectangle {
    id: box

    property string title: ""
    property string text: ""
    property string okText: ""
    property string cancelText: ""
    property bool danger: false          // 「确定」按钮用红色（断开这类）

    signal accepted()
    signal rejected()

    function ask() { visible = true }
    function dismiss() { visible = false }

    visible: false
    anchors.fill: parent
    z: 500
    color: "#99000000"

    // 挡住下面的东西；点卡片外面 = 取消
    MouseArea {
        anchors.fill: parent
        hoverEnabled: true
        acceptedButtons: Qt.AllButtons
        onClicked: { box.dismiss(); box.rejected() }
        onWheel: function(wheel) { wheel.accepted = true }
    }

    Rectangle {
        id: card
        anchors.centerIn: parent
        width: Math.min(380, box.width - 24)
        height: cardCol.implicitHeight + 36
        radius: 10
        color: "#FFFFFF"

        MouseArea { anchors.fill: parent; acceptedButtons: Qt.AllButtons }   // 点卡片本身不算「点外面」

        Column {
            id: cardCol
            anchors.left: parent.left
            anchors.right: parent.right
            anchors.top: parent.top
            anchors.margins: 18
            spacing: 10

            Text {
                width: parent.width
                text: box.title
                font.family: "PingFang HK"
                font.pixelSize: 15
                font.weight: Font.DemiBold
                color: "#1F2D3D"
                wrapMode: Text.Wrap
            }
            Text {
                width: parent.width
                text: box.text
                font.family: "PingFang HK"
                font.pixelSize: 13
                lineHeight: 1.4
                color: "#546E7A"
                wrapMode: Text.Wrap
            }
            Item { width: 1; height: 2 }
            Row {
                anchors.right: parent.right
                spacing: 10

                Rectangle {
                    width: cancelLabel.implicitWidth + 28
                    height: 32
                    radius: 6
                    color: cancelArea.containsMouse ? "#ECEFF1" : "#FAFBFC"
                    border.color: "#CFD8DC"
                    border.width: 1
                    Text {
                        id: cancelLabel
                        anchors.centerIn: parent
                        text: box.cancelText
                        font.family: "PingFang HK"
                        font.pixelSize: 13
                        color: "#546E7A"
                    }
                    MouseArea {
                        id: cancelArea
                        anchors.fill: parent
                        hoverEnabled: true
                        cursorShape: Qt.PointingHandCursor
                        onClicked: { box.dismiss(); box.rejected() }
                    }
                }
                Rectangle {
                    width: okLabel.implicitWidth + 28
                    height: 32
                    radius: 6
                    color: box.danger ? (okArea.containsMouse ? "#B71C1C" : "#C62828")
                                      : (okArea.containsMouse ? "#0D47A1" : "#1565C0")
                    Text {
                        id: okLabel
                        anchors.centerIn: parent
                        text: box.okText
                        font.family: "PingFang HK"
                        font.pixelSize: 13
                        font.weight: Font.DemiBold
                        color: "#FFFFFF"
                    }
                    MouseArea {
                        id: okArea
                        anchors.fill: parent
                        hoverEnabled: true
                        cursorShape: Qt.PointingHandCursor
                        onClicked: { box.dismiss(); box.accepted() }
                    }
                }
            }
        }
    }
}
