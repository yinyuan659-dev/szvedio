import QtQuick
import QtQuick.Controls

// 远程控制：顶部导航栏入口。
//
// 放在导航栏最左边那 48px 留白里（图标 + 两个字），不进菜单项那一排：
//   菜单栏本身已经基本排满——照 MainPage 的字体字号量过，中文界面在 1920 屏默认窗口（宽 1728）
//   只剩几十像素，英文 / 俄文连最大化都刚好够。再加一个正常宽度的菜单项会把现有菜单挤得重叠。
//
// MainPage.qml 的 topMenuBar 里只放一行 `RemoteControlNavItem {}`；开 / 关页面只改
// RemoteControlStore.open，不经过 MainPage 的任何属性或函数。
Item {
    id: navItem

    // 页面开着，或者正在控制别人（画面在实时流窗口里）：入口都是亮着的
    readonly property bool active: RemoteControlStore.open || RemoteControlStore.liveActive
    readonly property color ink: active ? "#FFFFFF" : (navArea.containsMouse ? "#0D47A1" : "#1565C0")

    anchors.left: parent ? parent.left : undefined
    anchors.leftMargin: 6       // 让开窗口左边缘 6px 的拖动改大小区域
    anchors.verticalCenter: parent ? parent.verticalCenter : undefined
    width: 40
    height: 44
    z: 2

    Rectangle {
        anchors.fill: parent
        radius: 6
        color: navItem.active ? "#1565C0" : (navArea.containsMouse ? "#33FFFFFF" : "transparent")
    }

    // 显示器图标（用矩形画，不依赖字体里有没有图标字符）
    Item {
        id: icon
        width: 22
        height: 19
        anchors.horizontalCenter: parent.horizontalCenter
        anchors.top: parent.top
        anchors.topMargin: 5
        Rectangle {                     // 屏幕
            width: 22; height: 14; radius: 2
            color: "transparent"
            border.width: 2
            border.color: navItem.ink
        }
        Rectangle { x: 10; y: 14; width: 2; height: 3; color: navItem.ink }     // 支架
        Rectangle { x: 6; y: 17; width: 10; height: 2; radius: 1; color: navItem.ink }  // 底座
    }
    Text {
        anchors.horizontalCenter: parent.horizontalCenter
        anchors.top: icon.bottom
        anchors.topMargin: 2
        text: I18n.t("rc.nav")
        font.family: "PingFang HK"
        font.pixelSize: 10
        font.weight: Font.DemiBold
        color: navItem.ink
    }

    // 本机正在被控：右上角挂一个红点（页面没开也看得到）
    Rectangle {
        visible: RemoteControlStore.incomingActive
        width: 8; height: 8; radius: 4
        anchors.right: parent.right
        anchors.rightMargin: 2
        anchors.top: parent.top
        anchors.topMargin: 2
        color: "#D32F2F"
        border.color: "#FFFFFF"
        border.width: 1
    }

    MouseArea {
        id: navArea
        anchors.fill: parent
        hoverEnabled: true
        cursorShape: Qt.PointingHandCursor
        // 正在控制别人时这一页不出来（要回这一页先断开），点了不记账，免得一断开页面自己弹出来
        onClicked: if (!RemoteControlStore.liveActive) RemoteControlStore.open = !RemoteControlStore.open
        ToolTip.visible: containsMouse
        ToolTip.text: I18n.t("rc.title")
        ToolTip.delay: 300
    }
}
