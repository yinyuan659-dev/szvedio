pragma Singleton
import QtQuick
import QtCore
import Aifs.Components 1.0

// 远程控制：状态仓库（单例，远程控制功能的唯一数据源）
//
// 为什么单独一个文件：MainPage.qml 不再塞新东西。远程控制的界面（RemoteControl*.qml）只读这里的
// 属性、调这里的函数；MainPage.qml 只挂 RemoteControlNavItem / RemoteControlHost 两个组件，
// 不持有远程控制的任何状态。
//
// 分期：P1（现在）这里全是假数据，不连网；P2 起把「假数据」一节换成真的信令 / WebRTC 后端，
// 对外属性和函数名不变，界面文件不用跟着改。
QtObject {
    id: store

    // ===== 页面 =====
    property bool open: false               // 远程控制页是否盖在主界面上

    // ===== 本机（被控端）=====
    property string localId: "872455190"    // 本机识别码（P1 假数据；P2 由后端分配）
    property string tempPassword: ""        // 临时密码：6 位数字，被控结束 / 连续输错后换新
    property alias allowIncoming: cfg.allowIncoming   // 「允许别人远程控制本机」总开关（持久化）
    property bool online: true              // 信令是否在线

    // ===== 本机正在被控 =====
    property bool incomingActive: false
    property string incomingPeerId: ""
    property string incomingPeerName: ""
    property int incomingSeconds: 0

    // ===== 主控（本机去控制别人）=====
    readonly property int stateIdle: 0
    readonly property int stateConnecting: 1
    readonly property int stateConnected: 2
    property int sessionState: stateIdle
    property string peerId: ""
    property string peerName: ""
    property string connectError: ""        // I18n 词条 key；空 = 没有错误

    property int quality: 1                 // 0 流畅 / 1 标准 / 2 高清
    property bool inputEnabled: true        // 键鼠控制开关
    property int screenIndex: 0             // 当前看对方第几块屏
    property int screenCount: 2
    property int latencyMs: 0
    property int fps: 0
    property bool relayed: false            // true = 走中转；false = 点对点直连

    // 最近连接：[{ id, name, time }]，只记识别码和备注，不记密码
    property var recents: []

    property Settings _cfg: Settings {
        id: cfg
        category: "remoteControl"
        property bool allowIncoming: true
    }

    // ===== 工具 =====
    function digitsOf(s) { return String(s === undefined || s === null ? "" : s).replace(/\D/g, "") }
    // 872455190 → "872 455 190"；683951 → "683 951"
    function grouped(s) { return digitsOf(s).replace(/(\d{3})(?=\d)/g, "$1 ") }
    function durationText(sec) {
        var m = Math.floor(sec / 60), s = sec % 60
        return (m < 10 ? "0" : "") + m + ":" + (s < 10 ? "0" : "") + s
    }
    function copyText(t) { HttpClient.copyToClipboard(String(t)) }

    // ===== 本机（被控端）操作 =====
    function refreshPassword() {
        var s = String(Math.floor(Math.random() * 1000000))
        while (s.length < 6) s = "0" + s
        tempPassword = s
    }
    function setAllowIncoming(on) {
        allowIncoming = on
        if (!on && incomingActive) endIncoming()
    }
    function endIncoming() {
        if (!incomingActive) return
        incomingActive = false
        incomingPeerId = ""
        incomingPeerName = ""
        incomingSeconds = 0
        refreshPassword()   // 被控结束后临时密码自动换新
    }

    // ===== 主控操作 =====
    // 返回 true = 已开始连接；false = 输入不合格（原因在 connectError）
    function connectTo(id, password) {
        if (sessionState !== stateIdle) return false
        var pid = digitsOf(id), pw = digitsOf(password)
        if (pid.length !== 9) { connectError = "rc.err_id_format"; return false }
        if (pw.length !== 6) { connectError = "rc.err_pw_format"; return false }
        if (pid === localId) { connectError = "rc.err_self"; return false }
        connectError = ""
        peerId = pid
        peerName = _recentName(pid)
        sessionState = stateConnecting
        _fakeConnectTimer.restart()
        return true
    }
    function cancelConnect() {
        if (sessionState !== stateConnecting) return
        _fakeConnectTimer.stop()
        sessionState = stateIdle
    }
    function disconnect() {
        _fakeConnectTimer.stop()
        sessionState = stateIdle
        latencyMs = 0
        fps = 0
    }

    // 退出登录 / 主界面销毁：远程控制跟着账号走，全部收掉
    function reset() {
        open = false
        connectError = ""
        disconnect()
        endIncoming()
    }

    function _recentName(pid) {
        for (var i = 0; i < recents.length; i++)
            if (recents[i].id === pid) return recents[i].name
        return ""
    }
    function _touchRecent(pid, name) {
        var list = [{ "id": pid, "name": name, "time": Qt.formatDateTime(new Date(), "MM-dd hh:mm") }]
        for (var i = 0; i < recents.length && list.length < 8; i++)
            if (recents[i].id !== pid) list.push(recents[i])
        recents = list
    }

    // ===== 假数据（P1）：P2 接真信令后整节换掉 =====
    function simulateIncoming() {
        if (!allowIncoming || incomingActive) return
        incomingPeerId = "558120043"
        incomingPeerName = "客服-01"
        incomingSeconds = 0
        incomingActive = true
    }

    property Timer _fakeConnectTimer: Timer {
        interval: 900
        onTriggered: {
            store.quality = 1
            store.inputEnabled = true
            store.screenIndex = 0
            store.relayed = false
            store.latencyMs = 38
            store.fps = 30
            store.sessionState = store.stateConnected
            store._touchRecent(store.peerId, store.peerName)
        }
    }
    property Timer _fakeStatsTimer: Timer {
        interval: 1000
        repeat: true
        running: store.sessionState === store.stateConnected
        onTriggered: {
            store.latencyMs = 34 + Math.floor(Math.random() * 9)
            store.fps = store.quality === 0 ? 20 : (store.quality === 2 ? 60 : 30)
        }
    }
    property Timer _incomingClock: Timer {
        interval: 1000
        repeat: true
        running: store.incomingActive
        onTriggered: store.incomingSeconds += 1
    }

    Component.onCompleted: {
        refreshPassword()
        recents = [
            { "id": "331902756", "name": "老王的电脑", "time": "12-08 16:20" },
            { "id": "558120043", "name": "客服-01", "time": "12-05 10:02" }
        ]
    }
}
