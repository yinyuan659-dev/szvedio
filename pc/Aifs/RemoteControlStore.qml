pragma Singleton
import QtQuick
import QtCore
import Aifs.Components 1.0

// 远程控制：状态仓库（单例，界面的唯一数据源）
//
// 为什么单独一个文件：MainPage.qml 不再塞新东西。远程控制的界面（RemoteControl*.qml / RemoteLive*.qml）只读
// 这里的属性、调这里的函数；MainPage.qml 只挂 RemoteControlNavItem / RemoteControlHost / RemoteLiveView
// 三个组件，不持有远程控制的任何状态。
//
// 远程画面和手机画面共用主界面的实时流窗口，但两套代码分开（用户 12-12 定的「注意解耦」）：
//   手机实时流 = MainPage.qml 里原来那套（gstPlayer、liveControlBar…），一行逻辑不为远程改；
//   远程实时流 = RemoteLiveView.qml（画面 + 键鼠 + 提示）和 RemoteLiveControlBar.qml（底部按钮），
//               连上后盖在实时流窗口上面。两边只通过下面「实时流窗口」那几个属性打交道。
//
// 真正干活的是 C++ 的 RcBackend（后端接口 + 信令 + WebRTC 连接，见 rcbackend.h）；这里只做三件事：
// 把 RcBackend 的状态转给界面、记住本地设置（「允许」开关、最近连接）、提供几个界面用的小工具函数。
// 界面文件不直接碰 RcBackend。
QtObject {
    id: store

    // ===== 页面 =====
    property bool open: false               // 远程控制页是否盖在主界面上

    // ===== 控制端是否可用（已登录、后端有回应）=====
    readonly property bool online: RcBackend.online

    // ===== 本机被控 =====
    // Being controlled is RcHost (C++ RcHostService): it works without login and has its own settings panel
    // (RemoteHostPanel) and its own prompt / red bar (RemoteHostOverlay in Main.qml). Only the entry dot reads it here.
    readonly property bool incomingActive: RcHost.incomingActive

    // ===== 已绑定的电脑（绑定过的不用密码、不用对方同意）=====
    readonly property var bindings: RcBackend.bindings              // [{ code, name, online, valid }]
    readonly property bool bindBusy: RcBackend.bindBusy
    readonly property string bindError: RcBackend.bindError         // I18n 词条 key；空 = 没有错误
    signal bound(string code)

    // ===== 主控（本机去控制别人）=====
    readonly property int stateIdle: 0
    readonly property int stateConnecting: 1
    readonly property int stateConnected: 2
    readonly property int sessionState: RcBackend.sessionState
    readonly property bool waitingConsent: RcBackend.waitingConsent // 没填密码：正在等对方点「同意」
    readonly property bool reconnecting: RcBackend.reconnecting    // 已连上后画面断了，正在自动重连（不用再输密码）
    readonly property string peerId: RcBackend.peerId
    readonly property string peerName: RcBackend.peerName
    readonly property string connectError: RcBackend.connectError   // I18n 词条 key；空 = 没有错误
    readonly property int fps: RcBackend.fps
    readonly property int videoWidth: RcBackend.videoWidth
    readonly property int videoHeight: RcBackend.videoHeight

    // 键鼠控制：inputAvailable = 和对方的键鼠通道已打开；inputEnabled = 工具条上的开关（每次连接默认开）
    readonly property bool inputAvailable: RcBackend.inputAvailable
    readonly property bool inputEnabled: RcBackend.inputEnabled
    // 画质（0 流畅 / 1 标准 / 2 高清 / 3 原画）和屏幕：以对方回报的为准
    readonly property int quality: RcBackend.quality
    readonly property int screenIndex: RcBackend.screenIndex
    readonly property int screenCount: RcBackend.screenCount
    readonly property bool relayed: RcBackend.relayed             // true = 走中转，false = 点对点直连
    // 网络来回一趟的毫秒数；-1 = 还没量到（界面显示「--」）。是网络往返，不是画面延迟，界面上标「网络」
    readonly property int rttMs: RcBackend.rttMs
    readonly property string rttText: rttMs >= 0 ? rttMs + "ms" : "--"
    // 全屏看对方桌面（只是界面状态；窗口怎么变由 RemoteLiveView 管）
    property bool fullscreen: false

    // ===== 实时流窗口（远程画面显示在主界面的实时流窗口里，见 RemoteLiveView）=====
    // liveActive = 实时流窗口现在显示的是对方电脑的画面（= 已连上）。这期间手机那路流停着，断开后自动恢复。
    readonly property bool liveActive: sessionState === stateConnected
    // 主界面那边的两个事实（RemoteLiveView 转过来的）。连接 / 断开之前要不要先问用户一句，看它们：
    property bool phoneLiveOn: false        // 手机画面正在播
    property int captureCount: 0            // 现有的截图张数（慢放有内容也算 1）
    // 对方画面开始存帧了，可以截图 / 慢放（存帧在 C++ 的 RcFrameSource）
    readonly property bool captureReady: RcFrames.ready
    // 传文件（本机 → 对方）：正在发的那个 + 刚结束那个的结果
    readonly property bool fileActive: RcBackend.fileActive
    readonly property string fileName: RcBackend.fileName
    readonly property int filePercent: RcBackend.filePercent
    readonly property int filePending: RcBackend.filePending
    readonly property string fileNoticeKey: RcBackend.fileNoticeKey   // I18n 词条 key，后面接 fileNoticeArg（文件名）
    readonly property string fileNoticeArg: RcBackend.fileNoticeArg

    // 最近连接：[{ id, name, time }]，只记识别码和对方名字，不记密码（本地记住，最多 8 条）
    property var recents: []

    property Settings _cfg: Settings {
        id: cfg
        category: "remoteControl"
        property string recentsJson: "[]"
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

    // ===== 生命周期（RemoteControlHost 调）=====
    // 进主界面：订阅信令、取已绑定列表
    function start() { RcBackend.start() }
    // 退出登录 / 主界面销毁：控制别人跟着账号走，收掉（本机被控不受影响，那是 RcHost）
    function reset() {
        open = false
        fullscreen = false
        RcBackend.shutdown()
    }

    // ===== 绑定 =====
    function bind(id, protectPassword) { RcBackend.bind(id, protectPassword) }
    // 解绑也要输对方的安全密码；已经失效的绑定不用，留空
    function unbind(id, protectPassword) { RcBackend.unbind(id, protectPassword) }
    function refreshBindings() { RcBackend.refreshBindings() }
    function clearBindError() { RcBackend.clearBindError() }
    function isBound(id) {
        var d = digitsOf(id)
        for (var i = 0; i < bindings.length; i++)
            if (bindings[i].code === d && bindings[i].valid) return true
        return false
    }

    // ===== 主控操作 =====
    // password = 对方的临时密码（直接连）；留空 = 已绑定的直接连，没绑定的请对方点同意
    function connectTo(id, password) { RcBackend.connectTo(id, password) }
    function cancelConnect() { RcBackend.cancelConnect() }
    function disconnect() { RcBackend.disconnectSession() }
    function clearError() { RcBackend.clearConnectError() }
    function setInputEnabled(on) { RcBackend.inputEnabled = on }
    function setQuality(q) { RcBackend.setQuality(q) }
    function nextScreen() { RcBackend.nextScreen() }
    // 传文件：弹系统的选文件框 / 直接给一批文件地址（拖进来的）/ 取消正在发的和排队的
    function pickFiles() { RcBackend.pickFiles() }
    function sendFiles(urls) { RcBackend.sendFiles(urls) }
    function cancelFiles() { RcBackend.cancelFiles() }
    // 对方画面显示到哪个 VideoOutput（RemoteLiveView 调）
    function setVideoSink(sink) { RcBackend.setVideoSink(sink) }

    function _touchRecent(pid, name) {
        var list = [{ "id": pid, "name": name, "time": Qt.formatDateTime(new Date(), "MM-dd hh:mm") }]
        for (var i = 0; i < recents.length && list.length < 8; i++)
            if (recents[i].id !== pid) list.push(recents[i])
        recents = list
        cfg.recentsJson = JSON.stringify(list)
    }

    property Connections _backendEvents: Connections {
        target: RcBackend
        function onConnected(peerId, peerName) { store._touchRecent(peerId, peerName) }
        function onBound(code) { store.bound(code) }
    }

    Component.onCompleted: {
        try {
            var saved = JSON.parse(cfg.recentsJson)
            if (Array.isArray(saved)) recents = saved
        } catch (e) { }
    }
}
