import QtQuick
import QtQuick.Controls
import QtQuick.Layouts
import QtMultimedia
import QtCore
import Aifs.Components 1.0

    Item {
        id: srtSettingsPopup
        // ⭐ 从 MainPage 抽出为独立组件；父级 id 通过属性句柄注入
        property var mainPage
        property var gstPlayer
        property var appSettings
        property var iosCameraSettingsPopup
        width: 1040
        // 实测内容：左栏 ≈680（§149 档位分两组后）、右栏 ≈560~640（随拉流方式/提示行变化）+ 标题和边距 ≈82。
        //   嵌在 P 弹框（FilterPopup）里时由布局给高度：弹框上下铺满屏幕，这里吃满剩余高度；屏幕矮时每栏各自滚
        height: Math.max(600, Math.min(960, Screen.desktopAvailableHeight - 40))
        // P 弹框谁都能开，SRT 设置区按原 P 键权限显示（MainPage.togglePPanel 打开时按 pPanelBlockReason 设）
        property bool allowed: true
        property bool dismissed: false     // 被自己的 ✕ 收起
        visible: allowed && !dismissed
        // SRS（省流模式）手机用的那一份（FilterPopup 里单独一个实例）：只留档位 / 清晰度 / 对焦 / 帧率 / 综合亮度，
        //   SRT 专用的（快门、曝光补偿、码率模式、降噪、延迟、拉流等）变灰点不动
        property bool srsMode: false
        readonly property real srsOffOpacity: 0.35

        // —— 手机回传 ——
        property bool stateReady: false
        property bool manualSupported: true
        property real expMinNs: 0
        property real expMaxNs: 0
        property int isoMin: 50
        property int isoMax: 3200
        property real evMin: -2
        property real evMax: 2
        property real zoomMin: 1
        property real zoomMax: 1
        property real curExpNs: 0
        property int curIso: 0
        property bool aeAuto: true
        property string exposureDesc: ""
        property int encW: 0
        property int encH: 0
        property int encFps: 0
        property int encKbps: 0
        property int phoneLatencyMs: 0
        property int rttMs: 0
        property int sndBufMs: 0
        // 手机上行（新版 Android 才回报）：已顶满时 uplinkKbps 是实测上限，否则是下限（≥）
        property bool uplinkReported: false
        property int sendKbps: 0
        property int encKbpsNow: 0
        property int uplinkKbps: 0
        property bool uplinkLimited: false
        property int lateDrops: 0
        // §148 档位 / QP（手机回传：当前档位、各档生效分辨率、编码器实际 QP）
        property string curProfile: ""
        property var phonePresets: ({})
        property int qpIMin: -1
        property int qpIMax: -1
        property int qpPMin: -1
        property int qpPMax: -1
        property bool qpOk: true
        property bool qpOff: false         // 手机码率失控保护去掉了 QP 上下限（不是手机不认）
        property int qpAvg: -1
        property double qpAvgAtMs: 0       // 最近一次收到 qpAvg 的时间（菜单栏判断是否过期）
        property int qpPMaxNow: -1
        property bool qpInited: false      // QP 输入框已按手机当前值摆好
        property string qpProfile: ""      // 输入框对应的档位（= 点「应用」时改的档位）
        property string qpTip: ""
        property bool qpTipWarn: false
        property string profileTip: ""
        readonly property bool qpDirty: qpInited
            && (srtQpIMinSpin.currentIndex !== qpIMin || srtQpIMaxSpin.currentIndex !== qpIMax
                || srtQpPMinSpin.currentIndex !== qpPMin || srtQpPMaxSpin.currentIndex !== qpPMax)
        // I/P 帧 QP 关系提醒（只提醒不拦截），按输入框当前值实时算
        readonly property string qpRelWarn: qpInited
            ? qpRelation(srtQpIMinSpin.currentIndex, srtQpIMaxSpin.currentIndex,
                         srtQpPMinSpin.currentIndex, srtQpPMaxSpin.currentIndex) : ""
        // —— 请求值（0 = 自动）——
        property real reqShutterNs: 0
        property int reqIso: 0
        property real ev: 0
        property real zoom: 1
        property bool dragging: false

        // 快门 = 超级帧率语义（快门 1/x 秒，x 越大越快、越暗、拖影越少），范围与「相机设定」的超级帧率一致：
        //   下限 = 后台快门配置 min，上限 = 会员/档位上限（mainPage.getMaxFlickerValue）；再按手机上报的曝光时间范围收窄。
        readonly property int shutterMinX: {
            var lo = mainPage.shutterCfg.min
            if (expMaxNs > 0) lo = Math.max(lo, Math.ceil(1e9 / expMaxNs))
            return lo
        }
        readonly property int shutterMaxX: {
            var hi = mainPage.getMaxFlickerValue()
            if (!(hi > 0)) hi = mainPage.shutterCfg.max
            if (expMinNs > 0) hi = Math.min(hi, Math.floor(1e9 / expMinNs))
            return Math.max(shutterMinX + 1, hi)
        }
        function shutterXFor(ns) {
            var x = ns > 0 ? Math.round(1e9 / ns)
                  : (curExpNs > 0 ? Math.round(1e9 / curExpNs) : mainPage.shutterCfg["default"])
            return Math.max(shutterMinX, Math.min(shutterMaxX, x))
        }
        function shutterText(ns) { return ns > 0 ? ("1/" + Math.round(1e9 / ns) + "s") : "-" }

        property double lastLocalChangeMs: 0   // §144 本地最近一次下发（快门/ISO/EV/变焦）
        // 码率模式：2 = 弱网平衡模式（CBR，默认），1 = SRS性能模式（VBR）；下发 srt_params.bitrateMode，手机换编码器（SRT 不断）。
        //   新版手机回报实际模式（编码器不支持 CBR 会退回 VBR），老手机不回报就显示本机点过的
        property int brMode: 2
        function applyBitrateMode(v) {
            lastLocalChangeMs = Date.now()
            brMode = v
            mainPage.sendConfigUpdate("srt_params", { "bitrateMode": v })
            var msg = "📡 [SRT设置] 码率模式 → " + bitrateModeName(v) + "（srt_params，PC 恢复默认 / 手机重新登录回到总后台值）"
            console.log(msg)
            if (gstPlayer) gstPlayer.srtUserLog(msg)
        }
        // 清晰度模式两个按钮（P 键 SRT设置、相机设定共用）
        readonly property var brModes: [
            { "label": "弱网平衡模式", "v": 2, "effect": "效果：画质优秀标准", "need": "要求 4G 网速一般即可" },
            { "label": "SRS性能模式", "v": 1, "effect": "效果：细节极好 画质极佳 网速极高 视觉更远", "need": "要求 4G 以上极好网络" }
        ]
        function bitrateModeName(v) { return v === 2 ? "弱网平衡模式(CBR)" : "SRS性能模式(VBR)" }
        property int phoneBrMode: 0        // 手机最近一次回报的实际码率模式（0 = 还没回报）
        property int phoneAntiFlicker: -1  // 手机最近一次回报的防频闪开关（-1 = 还没回报）
        // 降噪：只在界面上切换选中，不下发任何指令（手机降噪交给相机硬件自动处理）
        property real nrValue: -1
        readonly property var nrLevels: [
            { "label": "默认", "v": -1 }, { "label": "关", "v": 0 }, { "label": "轻", "v": 0.3 },
            { "label": "标准", "v": 0.6 }, { "label": "强", "v": 1 }
        ]
        property bool reqSynced: false
        property bool phoneLatencyInited: false
        property string phoneLatencyProfile: ""   // 手机延迟滑块对应的档位
        property double phoneLatencySyncUntil: 0
        property string phoneLatencyTip: ""

        function open() {
            stateReady = false
            uplinkReported = false
            uplinkKbps = 0
            uplinkLimited = false
            reqSynced = false
            phoneLatencyInited = false
            phoneLatencyProfile = ""
            phoneLatencySyncUntil = 0
            phoneLatencyTip = ""
            qpInited = false
            qpProfile = ""
            qpTip = ""
            profileTip = ""
            dismissed = false
        }
        function close() { dismissed = true }

        // §148 档位：顺序、名称、会员等级限制与「相机设定」一致；分辨率/帧率/码率优先用手机回报的生效值
        //   （总后台「SRT管理→参数设置」能改），老版本手机没回报时用手机内置默认（SrtDirectParams.DEFAULT_JSON）。
        //   p4k 10-22 起 1920×1080。SRT码档（要全码、按流量扣）：p1440 1920×1440 / srt2k / srt4k，
        //   p1440 老 App 心跳不带 supportsP1440 → 不显示。
        readonly property var profileDefs: [
            { "type": "low",      "name": "超低网", "w": 640,  "h": 480,  "fps": 25, "kbps": 1500 },
            { "type": "standard", "name": "高清",   "w": 1024, "h": 768,  "fps": 25, "kbps": 2500 },
            { "type": "high",     "name": "超清",   "w": 1440, "h": 1080, "fps": 25, "kbps": 4500 },
            { "type": "ultra",    "name": "超高帧", "w": 1280, "h": 720,  "fps": 50, "kbps": 4000 },
            { "type": "p4k",      "name": "超高清", "w": 1920, "h": 1080, "fps": 25, "kbps": 5000 },
            { "type": "p1440",    "name": "超超高帧", "w": 1920, "h": 1440, "fps": 25, "kbps": 6000 },
            { "type": "srt2k",    "name": "",       "w": 2560, "h": 1440, "fps": 25, "kbps": 10000 },
            { "type": "srt4k",    "name": "",       "w": 3840, "h": 2160, "fps": 25, "kbps": 16000 }
        ]
        function profileDef(type) {
            for (var i = 0; i < profileDefs.length; i++)
                if (profileDefs[i].type === type) return profileDefs[i]
            return profileDefs[1]   // standard
        }
        function profileSpec(type) {
            var d = profileDef(type)
            // SRS 设置：显示 SRS 推流的分辨率（profileDefs = SRS 各档目标尺寸），不用 SRT 手机回报的 srtParams 预设
            var p = (!srsMode && phonePresets) ? phonePresets[type] : undefined
            if (p && p.width > 0 && p.height > 0)
                return { "w": p.width, "h": p.height, "fps": p.fps || d.fps, "kbps": p.kbps || 0 }
            return { "w": d.w, "h": d.h, "fps": d.fps, "kbps": d.kbps }
        }
        function profileLabel(type) {
            var s = profileSpec(type)
            return I18n.q(profileDef(type).name) + " " + s.w + "×" + s.h
        }
        // §149 分两组：普通档 / SRT码档（1920×1440 + 1920 以上，总后台改了档位分辨率也跟着走）
        readonly property var lowProfiles: profileDefs.filter(function(d) { return !mainPage.srtFullCodeTier(d.type) })
        readonly property var highProfiles: profileDefs.filter(function(d) {
            return mainPage.srtFullCodeTier(d.type) && (d.type !== "p1440" || mainPage.phoneSupportsP1440)
        })
        property string phonePresetsJson: ""   // 手机每秒回报一次，内容没变就不重设（否则两组按钮每秒重建）
        function flashProfileTip(msg) {
            profileTip = msg
            srtProfileTipTimer.restart()
        }
        function pickProfile(d) {
            // 按 type 判断：srt2k/srt4k 没有名字，只按名字会绕过「全码 + 流量」
            if (!mainPage.isQualityAccessible(d.name, d.type)) {
                mainPage.showQualityAccessDeniedTip(d.name, d.type)
                flashProfileTip(mainPage.qualityDeniedText(d.name, d.type))
                return
            }
            if (iosCameraSettingsPopup.qualityType === d.type) return
            var vs = profileSpec(d.type)
            if (mainPage.viewerLimitBlocks(vs.w, vs.h)) {
                flashProfileTip(mainPage.viewerLimitDeniedText(vs.w, vs.h))
                return
            }
            if (mainPage.qualitySwitchLocked) {
                flashProfileTip("切得太快，1 秒后再点")
                return
            }
            if (mainPage.switchQuality(d.type, d.name)) {
                flashProfileTip("已切到「" + I18n.q(d.name) + "」，手机换编码器约 1 秒（推流不断）")
                console.log("📡 [SRT设置] 档位 → " + d.type + "（同「相机设定」switchQuality）")
            }
        }
        Timer {
            id: srtProfileTipTimer
            interval: 4000
            onTriggered: srtSettingsPopup.profileTip = ""
        }

        // §149 档位按钮（两组共用）：名称 / 分辨率 / 每小时消耗流量（后端配，「4.5GB/小时」/「不耗流量」）；
        //   不能选时那行换成原因：需开通全码 / 流量不足 / 未开通（会员等级）
        Component {
            id: srtProfBtnComp
            Rectangle {
                id: srtProfBtn
                required property var modelData
                readonly property var spec: srtSettingsPopup.profileSpec(modelData.type)
                readonly property bool high: mainPage.srtFullCodeTier(modelData.type)   // SRT码档
                readonly property bool trafficOk: mainPage.srtTrafficOk(modelData.type)
                // ≤1920：会员等级允许 或 开通SRT全码就全开；>1920：必须 SRT全码；收费档位都要有剩余流量
                // SRS 设置里：老版本手机（心跳没 srsHighRes）的 SRS 推不了 SRT码档，点不动
                readonly property bool accessible: high ? (mainPage.srtHighResAllowed(modelData.type)
                                                           && (!srtSettingsPopup.srsMode || mainPage.phoneSrsHighRes))
                                                        : (trafficOk && (mainPage.srtFullActive || mainPage.isQualityAccessible(modelData.name)))
                readonly property bool sel: iosCameraSettingsPopup.qualityType === modelData.type
                readonly property color fg: !accessible ? "#9E9E9E" : (sel ? "#FFFFFF" : "#006064")
                readonly property string rateLine: (high && !mainPage.srtFullActive) ? "需开通全码"
                    : (!trafficOk ? "流量不足"
                    : (high && srtSettingsPopup.srsMode && !mainPage.phoneSrsHighRes) ? "手机需升级"
                    : (!accessible ? "未开通" : mainPage.srtRateText(modelData.type)))
                Layout.fillWidth: true
                Layout.preferredHeight: (high || mainPage.srtRatesKnown()) ? 56 : 44
                radius: 8
                color: !accessible ? "#EEEEEE"
                       : (sel ? "#0097A7" : (srtProfArea.containsMouse ? "#E0F7FA" : "#FFFFFF"))
                border.color: !accessible ? "#CFD8DC" : "#0097A7"
                border.width: 1
                // 1920 以上：鼠标放上去立即提示电脑配置要求（不论能不能点）
                ToolTip.visible: high && srtProfArea.containsMouse
                ToolTip.delay: 0
                ToolTip.text: spec.w + "×" + spec.h + " 高分辨率对电脑配置要求较高：\n"
                              + "建议独立显卡（GTX 1650 / RTX 系列及以上）、i5 8代 / R5 以上处理器、16GB 内存。\n"
                              + "配置不够会卡顿、掉帧、发热，建议选 1920 及以下。"
                Column {
                    anchors.centerIn: parent
                    spacing: 1
                    Text {
                        visible: !srtProfBtn.high
                        anchors.horizontalCenter: parent.horizontalCenter
                        text: I18n.q(srtProfBtn.modelData.name)
                        font.family: "PingFang HK"; font.pixelSize: 12; font.bold: srtProfBtn.sel
                        color: srtProfBtn.fg
                    }
                    Text {
                        anchors.horizontalCenter: parent.horizontalCenter
                        text: srtProfBtn.spec.w + "×" + srtProfBtn.spec.h
                        font.pixelSize: srtProfBtn.high ? 15 : 13; font.bold: srtProfBtn.high
                        color: srtProfBtn.fg
                    }
                    Text {
                        visible: srtProfBtn.rateLine !== ""
                        anchors.horizontalCenter: parent.horizontalCenter
                        text: srtProfBtn.rateLine
                        font.family: "PingFang HK"; font.pixelSize: 11
                        color: !srtProfBtn.accessible ? "#E65100" : srtProfBtn.fg
                    }
                }
                MouseArea {
                    id: srtProfArea
                    anchors.fill: parent
                    hoverEnabled: true
                    cursorShape: srtProfBtn.accessible ? Qt.PointingHandCursor : Qt.ForbiddenCursor
                    onClicked: srtSettingsPopup.pickProfile(srtProfBtn.modelData)
                }
            }
        }

        // §148 QP：只改当前档位。档位里的 QP 覆盖全局（4K 档默认就带自己的 P 帧 QP，只改全局对它不生效），
        //   所以下发到 presets.<档位>；手机增量合并后按新 QP 换编码器（SRT 不断），存在手机上，
        //   手机重新登录后回到总后台「SRT管理→参数设置」的值。
        function loadQpFields() {
            srtQpIMinSpin.currentIndex = Math.max(0, qpIMin)
            srtQpIMaxSpin.currentIndex = Math.max(0, qpIMax)
            srtQpPMinSpin.currentIndex = Math.max(0, qpPMin)
            srtQpPMaxSpin.currentIndex = Math.max(0, qpPMax)
        }
        function qpRelation(iMin, iMax, pMin, pMax) {
            var w = []
            if (iMin < 18) w.push("I帧下限 " + iMin + " 太小：I帧特别大，每个 GOP 冲一次网络，容易卡（建议 ≥20）")
            if (pMin > iMax) w.push("P帧下限 " + pMin + " 高于 I帧上限 " + iMax + "：每个 GOP 画面一清一糊（呼吸效应）")
            else if (pMax - iMax > 6) w.push("P帧上限比 I帧上限大 " + (pMax - iMax) + "：运动时一清一糊明显，建议只大 2~4")
            if (pMax < iMax) w.push("P帧上限小于 I帧上限：P帧比 I帧还细，码率浪费，一般 P 比 I 大 2~4")
            if (pMax > 36) w.push("P帧上限 " + pMax + " 超过 36：运动画面会明显马赛克")
            return w.length ? "⚠ " + w.join("\n⚠ ") : ""
        }
        function applyQp() {
            if (!qpInited) return
            var iMin = srtQpIMinSpin.currentIndex, iMax = srtQpIMaxSpin.currentIndex
            var pMin = srtQpPMinSpin.currentIndex, pMax = srtQpPMaxSpin.currentIndex
            if (iMin > iMax || pMin > pMax) {
                qpTipWarn = true
                qpTip = "下限不能大于上限"
                return
            }
            var prof = qpProfile || iosCameraSettingsPopup.qualityType || "standard"
            var presets = {}
            presets[prof] = { "qpIMin": iMin, "qpIMax": iMax, "qpPMin": pMin, "qpPMax": pMax }
            mainPage.sendConfigUpdate("srt_params", { "presets": presets })
            qpTipWarn = false
            qpTip = "已下发「" + I18n.q(profileDef(prof).name) + "」档：I " + iMin + "~" + iMax + "  P " + pMin + "~" + pMax
                    + "，手机换编码器约 1 秒（推流不断）"
            console.log("📡 [SRT设置] QP → " + prof + " " + JSON.stringify(presets[prof]) + "（srt_params，只改当前档位）")
        }

        function applyState(c) {
            stateReady = true
            feedClock(c)
            if (c.manualSupported !== undefined) manualSupported = !!c.manualSupported
            if (c.expMinNs !== undefined) expMinNs = Number(c.expMinNs)
            if (c.expMaxNs !== undefined) expMaxNs = Number(c.expMaxNs)
            if (c.isoMin !== undefined) isoMin = c.isoMin
            if (c.isoMax !== undefined) isoMax = c.isoMax
            if (c.evMin !== undefined) evMin = c.evMin
            if (c.evMax !== undefined) evMax = c.evMax
            if (c.zoomMin !== undefined) zoomMin = c.zoomMin
            if (c.zoomMax !== undefined) zoomMax = c.zoomMax
            if (c.curExpNs !== undefined) curExpNs = Number(c.curExpNs)
            if (c.curIso !== undefined) curIso = c.curIso
            if (c.aeAuto !== undefined) aeAuto = !!c.aeAuto
            if (c.exposureDesc !== undefined) exposureDesc = c.exposureDesc
            if (c.width !== undefined) encW = c.width
            if (c.height !== undefined) encH = c.height
            if (c.fps !== undefined) encFps = c.fps
            if (c.kbps !== undefined) encKbps = c.kbps
            if (c.latencyMs !== undefined) phoneLatencyMs = c.latencyMs
            if (c.rttMs !== undefined) rttMs = c.rttMs
            if (c.sndBufMs !== undefined) sndBufMs = c.sndBufMs
            if (c.uplinkKbps !== undefined) {
                uplinkReported = true
                uplinkKbps = c.uplinkKbps
                uplinkLimited = !!c.uplinkLimited
                if (c.sendKbps !== undefined) sendKbps = c.sendKbps
                if (c.encKbpsNow !== undefined) encKbpsNow = c.encKbpsNow
                if (c.lateDrops !== undefined) lateDrops = c.lateDrops
            }
            // §144 修「点一下滑块 A→B→A→B 往返」：手机每秒回报的请求值可能还是上一条命令之前的，
            //   直接覆盖会把滑块拽回旧值、下一秒再跳到新值。PC 是这些值的来源，只在打开弹框后第一次回报、
            //   且最近 3 秒内本地没改过时才用手机的值同步。
            if (c.antiFlicker !== undefined) {
                var af = c.antiFlicker ? 1 : 0
                if (af !== phoneAntiFlicker) {
                    if (gstPlayer) gstPlayer.srtUserLog("🔦 [抗频闪] 手机回报 " + (af ? "开" : "关") + " 推送" + (c.fps || 0) + "fps"
                        + "（PC 界面 " + (iosCameraSettingsPopup.antiFlickerEnabled ? "开 " + iosCameraSettingsPopup.antiFlickerFps : "关") + "）")
                    phoneAntiFlicker = af
                }
            }
            if (c.bitrateMode !== undefined) {
                var pm = Number(c.bitrateMode) === 1 ? 1 : 2
                if (pm !== phoneBrMode) {
                    if (gstPlayer) gstPlayer.srtUserLog("📡 [SRT设置] 手机回报实际码率模式 " + bitrateModeName(pm)
                        + (phoneBrMode === 0 ? "" : "（原 " + bitrateModeName(phoneBrMode) + "）"))
                    phoneBrMode = pm
                }
            }
            var syncReq = !reqSynced || (Date.now() - lastLocalChangeMs > 3000)
            if (syncReq) {
                if (c.reqShutterNs !== undefined && !srtShutterSlider.pressed) reqShutterNs = Number(c.reqShutterNs)
                if (c.reqIso !== undefined && !srtIsoSlider.pressed) reqIso = c.reqIso
                if (c.ev !== undefined && !srtEvSlider.pressed) ev = Math.round(c.ev * 10) / 10
                if (c.zoom !== undefined && !srtZoomSlider.pressed) zoom = Math.round(c.zoom * 10) / 10
                if (c.bitrateMode !== undefined) brMode = Number(c.bitrateMode) === 1 ? 1 : 2
                reqSynced = true
            }
            if (c.sharpness !== undefined && c.sharpness !== null) mainPage.syncPhoneSharpness(Number(c.sharpness))
            // §148 档位 / QP（新版 Android 才回报；老版本没有这些字段，QP「应用」保持灰）
            if (c.profile !== undefined) curProfile = String(c.profile)
            // 手机延迟滑块：打开后第一次、或手机换了档位时按手机当前值摆到位（各档延迟不同），其余时候由用户拖、点「应用」才生效
            //   （手机切档后先回报旧连接的延迟、重连后才是新值，所以换档后 6 秒内一直跟）
            if (curProfile !== phoneLatencyProfile) {
                if (phoneLatencyProfile !== "") phoneLatencyTip = ""   // 换档了，上一条提示对应的是旧档位
                phoneLatencyProfile = curProfile
                phoneLatencySyncUntil = Date.now() + 6000
            }
            if ((!phoneLatencyInited || Date.now() < phoneLatencySyncUntil) && !srtPhoneLatencySlider.pressed
                    && c.latencyMs !== undefined && c.latencyMs > 0) {
                srtPhoneLatencySlider.value = c.latencyMs
                phoneLatencyInited = true
            }
            if (c.presets !== undefined && c.presets !== null) {
                var pj = JSON.stringify(c.presets)
                if (pj !== phonePresetsJson) {
                    phonePresetsJson = pj
                    phonePresets = c.presets
                }
            }
            if (c.qpOk !== undefined) { qpOk = !!c.qpOk; qpOff = !!c.qpOff }
            if (c.qpAvg !== undefined) { qpAvg = c.qpAvg; qpAvgAtMs = Date.now() }
            if (c.qpPMaxNow !== undefined) qpPMaxNow = c.qpPMaxNow
            if (c.qpIMin !== undefined && c.qpIMax !== undefined && c.qpPMin !== undefined && c.qpPMax !== undefined) {
                qpIMin = c.qpIMin
                qpIMax = c.qpIMax
                qpPMin = c.qpPMin
                qpPMax = c.qpPMax
                // 输入框只在打开后第一次、或手机换了档位时按手机当前值摆好；其余时候不跟着回报跳（用户可能正在改）
                if (!qpInited || curProfile !== qpProfile) {
                    if (qpInited) qpTip = ""   // 换档了，上一条提示对应的是旧档位
                    qpProfile = curProfile
                    loadQpFields()
                    qpInited = true
                }
            }
        }

        // patch: {shutterNs?, iso?, ev?, auto?}
        function sendExposure(patch) {
            lastLocalChangeMs = Date.now()
            if (patch.shutterNs !== undefined) reqShutterNs = patch.shutterNs
            if (patch.iso !== undefined) reqIso = patch.iso
            if (patch.ev !== undefined) ev = patch.ev
            if (patch.auto) { reqShutterNs = 0; reqIso = 0 }
            mainPage.sendConfigUpdate("srt_exposure", patch)
            console.log("📡 [SRT设置] 曝光 " + JSON.stringify(patch))
        }

        // SRT 延迟分两段各调各的，默认都按推流分辨率（总后台「SRT 延迟（按分辨率默认）」）：
        //   手机（推流 手机→服务器）：srt_params{presets:{当前档:{latencyMs}}} 只改当前档位，手机按新值重连
        //     （流名不变，PC 断流后自动重连）；换档用那个档自己的延迟，手机下次登录 / 后台下发恢复后台值
        //   PC（拉流 服务器→PC）：按当前推流分辨率记在本机 appSettings.srtLatencyByRes，立即按新值重拉
        //   SRT 两端取较大值，MediaMTX 最低 120ms，所以下限给 120。
        readonly property int latencyMax: 2000
        function phoneLatencyProfileKey() {
            return curProfile !== "" ? curProfile : iosCameraSettingsPopup.qualityType
        }
        function applyPhoneLatency(ms) {
            var v = Math.max(120, Math.min(latencyMax, Math.round(ms / 10) * 10))
            var prof = phoneLatencyProfileKey()
            var presets = {}
            presets[prof] = { "latencyMs": v }
            mainPage.sendConfigUpdate("srt_params", { "presets": presets })
            phoneLatencyProfile = prof
            phoneLatencySyncUntil = 0
            phoneLatencyTip = "已下发「" + I18n.q(profileDef(prof).name) + "」档推流延迟 " + v + "ms，手机重连一下"
            console.log("📡 [SRT设置] 手机推流 SRT 延迟 " + prof + " → " + v + "ms（srt_params presets，手机自动重连）")
        }
        function applyPcLatency(ms) {
            var v = Math.max(120, Math.min(latencyMax, Math.round(ms / 10) * 10))
            mainPage.setSrtPullLatencyForCurrentRes(v)
            console.log("📡 [SRT设置] PC 拉流 SRT 延迟 " + mainPage.srtLatencyBucket() + " → " + v + "ms（重拉）")
            if (mainPage.connectMode === 3) mainPage.playSrtDirect()
        }
        function resetPcLatency() {
            mainPage.setSrtPullLatencyForCurrentRes(0)
            srtPcLatencySlider.value = mainPage.srtPullLatencyWanted
            console.log("📡 [SRT设置] PC 拉流 SRT 延迟 " + mainPage.srtLatencyBucket() + " 回到后台默认 " + mainPage.srtPullLatencyWanted + "ms（重拉）")
            if (mainPage.connectMode === 3) mainPage.playSrtDirect()
        }
        function resBucketName(b) {
            return { "r720": "720P 及以下", "r1080": "1080P", "r2k": "2K", "r4k": "4K" }[b] || b
        }
        // §147 PC 拉流方式 WebRTC / SRT（A/B 用）：切换立即重拉；已回退 SRT 时再点「WebRTC」= 重新试一次 WebRTC
        function applyPullMode(k) {
            var retryWebrtc = (k === "webrtc" && gstPlayer.srtPullMode === "srt-fallback")
            if (appSettings.srtPullMode === k && !retryWebrtc) return
            appSettings.srtPullMode = k
            console.log("📡 [SRT设置] PC 拉流方式 → " + k + (retryWebrtc ? "（回退后重试 WebRTC）" : "") + "（重拉）")
            if (mainPage.connectMode === 3) mainPage.playSrtDirect()
        }
        function applyWhepJitter(ms) {
            var v = Math.max(20, Math.min(1000, Math.round(ms / 10) * 10))
            appSettings.srtWhepJitterMs = v
            appSettings.srtWhepJitterManual = true
            console.log("📡 [SRT设置] PC WebRTC 抖动缓冲 → " + v + "ms（本机手动，重拉）")
            if (mainPage.connectMode === 3) mainPage.playSrtDirect()
        }
        function resetWhepJitter() {
            appSettings.srtWhepJitterManual = false
            if (mainPage.srtNodeJitterMs <= 0) appSettings.srtWhepJitterMs = 80
            srtWhepJitterSlider.value = mainPage.srtWhepJitterEffective()
            console.log("📡 [SRT设置] PC WebRTC 抖动缓冲回默认 " + mainPage.srtWhepJitterEffective() + "ms（" + mainPage.srtWhepJitterSource() + "，重拉）")
            if (mainPage.connectMode === 3) mainPage.playSrtDirect()
        }
        // 正在用的抖动缓冲 / SRT 协商延迟（gstPlayer 的值没有变化通知，跟着每秒的定时器刷）
        property int whepJitterNow: 0
        property int srtLatencyNow: 0

        // §142 端到端延迟：PC 每秒问一次（带 t0），手机回 phoneMs → 往返中点算时钟差；
        //   取最近 10 次里往返最短的一次（最准），交给 gstPlayer 算各段。
        property var clockSamples: []
        property var e2e: ({})
        function feedClock(c) {
            if (c.t0 === undefined || c.phoneMs === undefined) return
            var t1 = Date.now()
            var rtt = t1 - Number(c.t0)
            if (rtt < 0 || rtt > 3000) return
            var arr = clockSamples.slice()
            arr.push({ "rtt": rtt, "off": Number(c.phoneMs) - (Number(c.t0) + t1) / 2 })
            while (arr.length > 10) arr.shift()
            clockSamples = arr
            var best = arr[0]
            for (var i = 1; i < arr.length; i++) if (arr[i].rtt < best.rtt) best = arr[i]
            gstPlayer.setSrtClockOffset(best.off, best.rtt)
        }

        Timer {
            interval: 1000
            repeat: true
            running: srtSettingsPopup.visible && !srtSettingsPopup.srsMode
            triggeredOnStart: true
            onTriggered: {
                mainPage.sendConfigUpdate("srt_cam_query", { "t0": Date.now() })
                srtSettingsPopup.e2e = gstPlayer.srtE2eStats()
                srtSettingsPopup.whepJitterNow = gstPlayer.statWhepJitterMs()
                srtSettingsPopup.srtLatencyNow = gstPlayer.statSrtLatencyMs()
            }
        }

        Rectangle {
            anchors.fill: parent
            color: "#FFFFFF"
            radius: 4
            border.color: "#00BCD4"
            border.width: 1

            ColumnLayout {
                anchors.fill: parent
                anchors.margins: 18
                spacing: 10

                // 标题栏（可拖动）
                Rectangle {
                    Layout.fillWidth: true
                    Layout.preferredHeight: 36
                    color: "transparent"
                    MouseArea {
                        anchors.fill: parent
                        cursorShape: Qt.ClosedHandCursor
                        property point startPos: Qt.point(0, 0)
                        property point dragStartGlobal: Qt.point(0, 0)
                        onPressed: function(mouse) {
                            startPos = Qt.point(srtSettingsPopup.x, srtSettingsPopup.y)
                            dragStartGlobal = mapToGlobal(mouse.x, mouse.y)
                            srtSettingsPopup.dragging = true
                        }
                        onPositionChanged: function(mouse) {
                            if (!srtSettingsPopup.dragging) return
                            var g = mapToGlobal(mouse.x, mouse.y)
                            srtSettingsPopup.x = startPos.x + g.x - dragStartGlobal.x
                            srtSettingsPopup.y = startPos.y + g.y - dragStartGlobal.y
                        }
                        onReleased: srtSettingsPopup.dragging = false
                    }
                    Text {
                        visible: srtSettingsPopup.srsMode
                        anchors.left: parent.left
                        anchors.verticalCenter: parent.verticalCenter
                        font.family: "PingFang HK"; font.pixelSize: 15; font.bold: true; color: "#E65100"
                        text: "SRS 设置（省流模式）　灰色的是 SRT 才有的参数，SRS 不支持"
                    }
                    Rectangle {
                        anchors.right: parent.right
                        anchors.verticalCenter: parent.verticalCenter
                        width: 24; height: 24; radius: 12
                        color: srtCloseArea.containsMouse ? "#E0F7FA" : "transparent"
                        Text { anchors.centerIn: parent; text: "✕"; color: "#546E7A"; font.pixelSize: 14 }
                        MouseArea {
                            id: srtCloseArea
                            anchors.fill: parent
                            hoverEnabled: true
                            cursorShape: Qt.PointingHandCursor
                            onClicked: srtSettingsPopup.close()
                        }
                    }
                }

                // ==== 顶部固定区（不随下面两栏滚动）：清晰度(码流) + 流量消耗实时计算 / 对焦 / 帧率 / 超级帧率(快门) / 综合亮度(ISO) ====
                //   与「相机设定」同一份值、同一条下发。清晰度 10%~100%（10% 一档），流量按「档位每小时(全开 100%) × 清晰度」扣，
                //   这里实时算出当前每小时消耗、剩余流量、剩余时长，客户往上拉码流能直接看到消耗变大。
                Rectangle {
                    id: srtTopFixed
                    Layout.fillWidth: true
                    Layout.preferredHeight: srtTopGrid.implicitHeight + 20
                    radius: 6
                    color: "#F7FDFE"
                    border.color: "#B2EBF2"

                    // 清晰度：拖动中按滑块值实时算，松手后按已下发的值
                    readonly property int clarityShown: srtClaritySlider.pressed ? Math.round(srtClaritySlider.value)
                                                                                  : iosCameraSettingsPopup.clarityValue
                    readonly property int clarityStep: mainPage.srtClarityStep(clarityShown)
                    readonly property string curType: srtSettingsPopup.curProfile !== "" ? srtSettingsPopup.curProfile
                                                                                        : iosCameraSettingsPopup.qualityType
                    readonly property real fullGbh: mainPage.srtRateGbh(curType)
                    // 收费比例：清晰度档，低于最低收费比例按最低比例（默认 30%，后端可调）
                    readonly property int billingPct: mainPage.srtBillingPct(clarityShown)
                    readonly property real nowGbh: Math.round(fullGbh * billingPct) / 100

                    GridLayout {
                        id: srtTopGrid
                        anchors.left: parent.left
                        anchors.right: parent.right
                        anchors.verticalCenter: parent.verticalCenter
                        anchors.margins: 12
                        columns: 2
                        columnSpacing: 24
                        rowSpacing: 4

                        // ---- 左：清晰度（码流）----
                        ColumnLayout {
                            id: srtTopLeft
                            Layout.fillWidth: true
                            Layout.preferredWidth: 1
                            Layout.alignment: Qt.AlignTop
                            spacing: 4
                            RowLayout {
                                Layout.fillWidth: true
                                spacing: 10
                                Text { text: "清晰度"; font.family: "PingFang HK"; font.pixelSize: 15; font.bold: true; color: "#263238"; Layout.preferredWidth: 64 }
                                Slider {
                                    id: srtClaritySlider
                                    Layout.fillWidth: true
                                    from: 10; to: 100; stepSize: 10
                                    snapMode: Slider.SnapAlways
                                    value: mainPage.srtClarityStep(iosCameraSettingsPopup.clarityValue)
                                    wheelEnabled: true
                                    onMoved: if (!pressed) mainPage.applyUiClarity(value)   // 滚轮一格下发
                                    onPressedChanged: if (!pressed) mainPage.applyUiClarity(value)
                                    Connections {
                                        target: iosCameraSettingsPopup
                                        function onClarityValueChanged() {
                                            if (!srtClaritySlider.pressed)
                                                srtClaritySlider.value = mainPage.srtClarityStep(iosCameraSettingsPopup.clarityValue)
                                        }
                                    }
                                }
                                Text {
                                    Layout.preferredWidth: 52
                                    font.pixelSize: 16; font.bold: true
                                    color: srtTopFixed.clarityStep >= 80 && srtTopFixed.fullGbh > 0 ? "#E65100" : "#00838F"
                                    text: srtTopFixed.clarityShown + "%"
                                }
                            }
                            // 10% ~ 100% 每档每小时消耗（当前档高亮）
                            Row {
                                visible: srtTopFixed.fullGbh > 0
                                Layout.fillWidth: true
                                Layout.leftMargin: 74
                                Repeater {
                                    model: 10
                                    Text {
                                        required property int index
                                        readonly property int p: (index + 1) * 10
                                        width: Math.floor((srtTopLeft.width - 74) / 10)
                                        horizontalAlignment: Text.AlignHCenter
                                        font.pixelSize: 10
                                        font.bold: p === srtTopFixed.clarityStep
                                        color: p === srtTopFixed.clarityStep ? "#E65100" : "#90A4AE"
                                        text: p + "%\n" + (Math.round(srtTopFixed.fullGbh * mainPage.srtBillingPct(p)) / 100) + "G"
                                    }
                                }
                            }
                            Text {
                                Layout.fillWidth: true
                                wrapMode: Text.WordWrap
                                font.family: "PingFang HK"; font.pixelSize: 13; font.bold: true
                                color: srtTopFixed.fullGbh > 0 ? "#00838F" : "#78909C"
                                text: srtTopFixed.fullGbh > 0
                                      ? ("「" + srtSettingsPopup.profileLabel(srtTopFixed.curType) + "」1 小时最大 " + srtTopFixed.fullGbh
                                         + "GB（100%）→ 清晰度 " + srtTopFixed.clarityStep + "%"
                                         + (srtTopFixed.billingPct > srtTopFixed.clarityStep ? "（最低按 " + srtTopFixed.billingPct + "% 收）" : "")
                                         + " 每小时消耗 " + srtTopFixed.nowGbh + "GB")
                                      : ("「" + srtSettingsPopup.profileLabel(srtTopFixed.curType) + "」不耗流量，清晰度随便调")
                            }
                            Text {
                                Layout.fillWidth: true
                                wrapMode: Text.WordWrap
                                font.family: "PingFang HK"; font.pixelSize: 13; font.bold: true
                                color: mainPage.srtHasTraffic() ? "#263238" : "#E65100"
                                text: mainPage.srtTrafficText()
                                      + (srtTopFixed.fullGbh > 0 ? " · 按当前清晰度约可用 " + mainPage.srtHoursLeftText(srtTopFixed.nowGbh) : "")
                            }
                            Text {
                                Layout.fillWidth: true
                                wrapMode: Text.WordWrap
                                font.family: "PingFang HK"; font.pixelSize: 12; font.bold: true; color: "#FF0000"
                                text: "码流越高 流量消耗越大"
                            }
                        }

                        // ---- 右：对焦 / 帧率 / 超级帧率(快门) / 综合亮度(ISO) ----
                        ColumnLayout {
                            Layout.fillWidth: true
                            Layout.preferredWidth: 1
                            Layout.alignment: Qt.AlignTop
                            spacing: 2

                            // 对焦：自动 / 手动拖（拖了就是手动）
                            RowLayout {
                                Layout.fillWidth: true
                                spacing: 10
                                Text { text: "对焦"; font.family: "PingFang HK"; font.pixelSize: 15; color: "#263238"; Layout.preferredWidth: 64 }
                                Rectangle {
                                    Layout.preferredWidth: 52; Layout.preferredHeight: 28; radius: 6
                                    color: iosCameraSettingsPopup.autoFocusEnabled ? "#0097A7" : "#E0F7FA"
                                    border.color: "#00ACC1"
                                    Text { anchors.centerIn: parent; text: "自动"; font.pixelSize: 12; color: iosCameraSettingsPopup.autoFocusEnabled ? "white" : "#006064" }
                                    MouseArea { anchors.fill: parent; cursorShape: Qt.PointingHandCursor; onClicked: iosCameraSettingsPopup.setAutoFocus(true) }
                                }
                                Slider {
                                    id: srtFocusSlider
                                    Layout.fillWidth: true
                                    // 安卓显示 0~2.0（mainPage.focusUiScale），applyUiFocus 收显示值
                                    from: 0; to: mainPage.focusUiScale; stepSize: 0.01
                                    value: iosCameraSettingsPopup.focusValue * mainPage.focusUiScale
                                    wheelEnabled: true
                                    onMoved: if (!pressed) mainPage.applyUiFocus(value)
                                    onPressedChanged: if (!pressed) mainPage.applyUiFocus(value)
                                    Connections {
                                        target: iosCameraSettingsPopup
                                        function onFocusValueChanged() {
                                            if (!srtFocusSlider.pressed) srtFocusSlider.value = iosCameraSettingsPopup.focusValue * mainPage.focusUiScale
                                        }
                                    }
                                }
                                Text {
                                    Layout.preferredWidth: 70
                                    font.pixelSize: 14; color: "#00838F"
                                    text: iosCameraSettingsPopup.autoFocusEnabled ? "自动" : (iosCameraSettingsPopup.focusValue * mainPage.focusUiScale).toFixed(2)
                                }
                            }

                            // 帧率：与「相机设定」帧率滑条同一份值，上限按当前档位 + 会员等级，抗频闪开启时禁用；松手 / 滚轮一格下发
                            RowLayout {
                                Layout.fillWidth: true
                                spacing: 10
                                Text { text: "帧率"; font.family: "PingFang HK"; font.pixelSize: 15; color: "#263238"; Layout.preferredWidth: 64 }
                                Slider {
                                    id: srtFpsSlider
                                    Layout.fillWidth: true
                                    from: 0
                                    to: 240
                                    stepSize: 2
                                    value: iosCameraSettingsPopup.fpsValue
                                    enabled: !iosCameraSettingsPopup.antiFlickerEnabled
                                    opacity: enabled ? 1.0 : 0.4
                                    wheelEnabled: true
                                    onMoved: {
                                        var maxFps = mainPage.getMaxFpsForQuality(iosCameraSettingsPopup.qualityType)
                                        if (value > maxFps) value = maxFps
                                        if (pressed) iosCameraSettingsPopup.fpsValue = value
                                        else mainPage.applyUiFps(value)   // 滚轮
                                    }
                                    onPressedChanged: if (!pressed) mainPage.applyUiFps(value)
                                    // 用户拖过后 value 的绑定会断：相机设定那边改了帧率，这里跟着变
                                    Connections {
                                        target: iosCameraSettingsPopup
                                        function onFpsValueChanged() {
                                            if (!srtFpsSlider.pressed) srtFpsSlider.value = iosCameraSettingsPopup.fpsValue
                                        }
                                    }
                                }
                                Text {
                                    Layout.preferredWidth: 70
                                    font.pixelSize: 14; color: "#00838F"
                                    text: iosCameraSettingsPopup.antiFlickerEnabled
                                          ? iosCameraSettingsPopup.fpsValue + "（抗频闪）" : iosCameraSettingsPopup.fpsValue
                                }
                            }

                            // 超级帧率 = SRT直推的快门（1/x 秒，x 越大越快、越暗、拖影越少），与「相机设定」超级帧率同一条指令。
                            //   没有「自动」按钮：手机还在自动曝光时滑条停在手机实际快门，拖了就是手动
                            RowLayout {
                                Layout.fillWidth: true
                                spacing: 10
                                enabled: !srtSettingsPopup.srsMode
                                opacity: enabled ? 1.0 : srtSettingsPopup.srsOffOpacity
                                Text { text: "超级帧率"; font.family: "PingFang HK"; font.pixelSize: 15; color: "#263238"; Layout.preferredWidth: 64 }
                                Slider {
                                    id: srtShutterSlider
                                    Layout.fillWidth: true
                                    enabled: srtSettingsPopup.manualSupported
                                    from: srtSettingsPopup.shutterMinX
                                    to: srtSettingsPopup.shutterMaxX
                                    stepSize: Math.max(1, mainPage.shutterCfg.step)
                                    value: srtSettingsPopup.shutterXFor(srtSettingsPopup.reqShutterNs)
                                    // 拖动/滚轮每变一格立即下发（WebSocket 直达，不做延迟合并）
                                    wheelEnabled: true
                                    onMoved: srtSettingsPopup.sendExposure({ "shutterNs": Math.round(1e9 / Math.round(value)) })
                                }
                                Text {
                                    Layout.preferredWidth: 70
                                    font.pixelSize: 14; color: "#00838F"
                                    text: srtSettingsPopup.shutterText(srtSettingsPopup.reqShutterNs > 0 ? srtSettingsPopup.reqShutterNs
                                                                                                         : srtSettingsPopup.curExpNs)
                                }
                            }

                            // 综合亮度 = ISO（SRT直推 srt_exposure.iso，见 mainPage.overallIsoSrt），与「相机设定」综合亮度同一个值、同一条下发；
                            //   没有「自动」按钮：手机还在自动时滑条停在手机实际 ISO，拖了就是手动
                            RowLayout {
                                Layout.fillWidth: true
                                spacing: 10
                                Text { text: "综合亮度"; font.family: "PingFang HK"; font.pixelSize: 15; color: "#263238"; Layout.preferredWidth: 64 }
                                Slider {
                                    id: srtIsoSlider
                                    Layout.fillWidth: true
                                    enabled: !mainPage.overallIsoSrt || srtSettingsPopup.manualSupported
                                    from: mainPage.overallIsoFrom; to: mainPage.overallIsoTo; stepSize: mainPage.overallIsoStep
                                    value: mainPage.overallIsoValue
                                    wheelEnabled: true
                                    onMoved: mainPage.applyOverallIso(value)   // 立即下发
                                }
                                Text {
                                    Layout.preferredWidth: 70
                                    font.pixelSize: 14; color: "#00838F"
                                    text: Math.round(mainPage.overallIsoValue).toString()
                                }
                            }
                        }
                    }
                }

                // §148 两栏：左 = 状态 / 档位 / 曝光 / 变焦；右 = QP / 延迟 / 拉流。小屏放不下时每栏各自滚动。
                Item {
                    id: srtColumns
                    Layout.fillWidth: true
                    Layout.fillHeight: true
                    readonly property real colW: Math.floor((width - 33) / 2)

                    ScrollView {
                        id: srtLeftScroll
                        anchors.left: parent.left
                        anchors.top: parent.top
                        anchors.bottom: parent.bottom
                        width: srtColumns.colW
                        contentWidth: availableWidth
                        clip: true
                        ScrollBar.horizontal.policy: ScrollBar.AlwaysOff

                        ColumnLayout {
                            width: srtLeftScroll.availableWidth
                            spacing: 12

                            // 实时状态（手机回传）
                            Rectangle {
                                enabled: !srtSettingsPopup.srsMode
                                opacity: enabled ? 1.0 : srtSettingsPopup.srsOffOpacity
                                Layout.fillWidth: true
                                Layout.preferredHeight: srtStateCol.implicitHeight + 16
                                radius: 6
                                color: "#F1FBFC"
                                border.color: "#B2EBF2"
                                Column {
                                    id: srtStateCol
                                    anchors.left: parent.left
                                    anchors.right: parent.right
                                    anchors.verticalCenter: parent.verticalCenter
                                    anchors.margins: 10
                                    spacing: 4
                                    Text {
                                        width: parent.width
                                        wrapMode: Text.WordWrap
                                        font.family: "PingFang HK"; font.pixelSize: 12; color: "#263238"
                                        property var e: srtSettingsPopup.e2e || ({})
                                        function ms(v) { return (v === undefined || v < 0) ? "-" : (v + "ms") }
                                        text: !srtSettingsPopup.stateReady
                                              ? "等待手机回传状态…（需要新版 Android）"
                                              : ("实际 " + srtSettingsPopup.shutterText(srtSettingsPopup.curExpNs) + " ISO" + srtSettingsPopup.curIso + " " + (srtSettingsPopup.aeAuto ? "自动" : "手动")
                                                 + " · 编码 " + srtSettingsPopup.encW + "×" + srtSettingsPopup.encH + " " + srtSettingsPopup.encKbps + "kbps"
                                                 + " · 端到端 " + ((e.seiFps > 0) ? ms(e.total) : "-") + "（手机 " + srtSettingsPopup.phoneLatencyMs + "ms / RTT " + srtSettingsPopup.rttMs + "ms）")
                                    }
                                    Text {
                                        width: parent.width
                                        visible: srtSettingsPopup.stateReady
                                        wrapMode: Text.WordWrap
                                        font.family: "PingFang HK"; font.pixelSize: 12
                                        color: srtSettingsPopup.uplinkLimited ? "#E65100" : "#00838F"
                                        text: !srtSettingsPopup.uplinkReported ? "上行：-（需要新版 Android）"
                                              : srtSettingsPopup.uplinkKbps <= 0 ? "上行：测算中…"
                                              : ("上行：" + (srtSettingsPopup.uplinkLimited
                                                     ? ("≈" + srtSettingsPopup.uplinkKbps + "kbps，已顶满")
                                                     : ("≥" + srtSettingsPopup.uplinkKbps + "kbps，有余量"))
                                                 + "（编码 " + srtSettingsPopup.encKbpsNow + " / 实发 " + srtSettingsPopup.sendKbps
                                                 + "kbps · 发送缓冲 " + srtSettingsPopup.sndBufMs + "ms"
                                                 + (srtSettingsPopup.lateDrops > 0 ? " · 迟到丢 " + srtSettingsPopup.lateDrops + "包/秒" : "") + "）"
                                                 + (srtSettingsPopup.uplinkLimited
                                                     ? "\n码率超过上行会卡：目标码率建议 ≤ " + Math.round(srtSettingsPopup.uplinkKbps * 0.65)
                                                       + "kbps（降清晰度 / 分辨率 / 帧率，调 QP 没用）"
                                                     : ""))
                                    }
                                    Text {
                                        width: parent.width
                                        visible: srtSettingsPopup.stateReady && !srtSettingsPopup.manualSupported
                                        wrapMode: Text.WordWrap
                                        font.family: "PingFang HK"; font.pixelSize: 12; color: "#E65100"
                                        text: "这台手机的摄像头不支持手动曝光，超级帧率 / 综合亮度只能自动（可用曝光补偿调亮暗）。"
                                    }
                                }
                            }

                            // ---- §148/§149 档位（分辨率）：和「相机设定」是同一个设置（switchQuality）----
                            //   1920 及以下：和以前一样按会员等级。1920 以上（档位宽 > 1920，默认 2560 / 3840）单独一组，要开通 SRT全码。
                            //   每个档位按钮下显示后端配的每小时消耗流量；收费档位剩余流量用完 → 点不动、PC 不下发
                            //   （isQualityAccessible 统一拦，「相机设定」和底栏档位菜单同样拦）。
                            ColumnLayout {
                                Layout.fillWidth: true
                                spacing: 6
                                RowLayout {
                                    Layout.fillWidth: true
                                    spacing: 8
                                    Text { text: "档位（分辨率）"; font.family: "PingFang HK"; font.pixelSize: 15; font.bold: true; color: "#263238" }
                                    Text {
                                        // 手机当前档位要求的尺寸 ≠ 实际编码尺寸 = 这台手机的摄像头给不了这个分辨率（用了最接近的）
                                        readonly property var want: srtSettingsPopup.curProfile !== ""
                                                                    ? srtSettingsPopup.profileSpec(srtSettingsPopup.curProfile) : null
                                        readonly property bool sizeOff: srtSettingsPopup.stateReady && want !== null && srtSettingsPopup.encW > 0
                                                                        && (want.w !== srtSettingsPopup.encW || want.h !== srtSettingsPopup.encH)
                                        Layout.fillWidth: true
                                        horizontalAlignment: Text.AlignRight
                                        elide: Text.ElideLeft
                                        font.family: "PingFang HK"; font.pixelSize: 12
                                        color: (srtSettingsPopup.profileTip !== "" || sizeOff) ? "#E65100" : "#78909C"
                                        text: srtSettingsPopup.profileTip !== "" ? srtSettingsPopup.profileTip
                                              : ((srtSettingsPopup.stateReady && srtSettingsPopup.encW > 0)
                                                 ? ("手机实际编码 " + srtSettingsPopup.encW + "×" + srtSettingsPopup.encH
                                                    + (sizeOff ? "（档位要 " + want.w + "×" + want.h + "，摄像头给不了）" : ""))
                                                 : "")
                                    }
                                }
                                // 1920 及以下（原来的档位，按会员等级）；右边是账号剩余流量
                                RowLayout {
                                    Layout.fillWidth: true
                                    spacing: 8
                                    Text {
                                        text: "1920 及以下 · 按会员等级"
                                        font.family: "PingFang HK"; font.pixelSize: 12; color: "#546E7A"
                                    }
                                    Item { Layout.fillWidth: true }
                                    Text {
                                        visible: mainPage.fullCodeDevice()
                                        text: mainPage.srtTrafficText()
                                        font.family: "PingFang HK"; font.pixelSize: 13; font.bold: true
                                        color: mainPage.srtHasTraffic() ? "#00838F" : "#E65100"
                                    }
                                }
                                RowLayout {
                                    Layout.fillWidth: true
                                    spacing: 6
                                    uniformCellSizes: true
                                    Repeater {
                                        model: srtSettingsPopup.lowProfiles
                                        delegate: srtProfBtnComp
                                    }
                                }
                                // SRT码档（单独一组：1920×1440 / 2560 / 3840，需 SRT全码、按流量扣）；
                                //   账号没开通 SRT全码 整组不显示（开通了但流量不够仍显示，灰掉标「流量不足」）
                                RowLayout {
                                    visible: srtSettingsPopup.highProfiles.length > 0 && mainPage.srtFullActive && !mainPage.srtHighDisabled
                                    Layout.fillWidth: true
                                    Layout.topMargin: 4
                                    spacing: 8
                                    Text {
                                        text: "SRT码档 · 需全码"
                                        font.family: "PingFang HK"; font.pixelSize: 12; color: "#546E7A"
                                    }
                                    Rectangle {
                                        Layout.preferredWidth: srtFullChipText.implicitWidth + 16
                                        Layout.preferredHeight: 20
                                        radius: 10
                                        color: mainPage.srtFullActive ? "#E0F2F1" : "#ECEFF1"
                                        border.color: mainPage.srtFullActive ? "#26A69A" : "#B0BEC5"
                                        Text {
                                            id: srtFullChipText
                                            anchors.centerIn: parent
                                            text: mainPage.srtFullActive ? "已开通" : "未开通"
                                            font.family: "PingFang HK"; font.pixelSize: 11
                                            color: mainPage.srtFullActive ? "#00796B" : "#78909C"
                                        }
                                    }
                                    Item { Layout.fillWidth: true }
                                }
                                RowLayout {
                                    visible: srtSettingsPopup.highProfiles.length > 0 && mainPage.srtFullActive && !mainPage.srtHighDisabled
                                    Layout.fillWidth: true
                                    spacing: 6
                                    uniformCellSizes: true
                                    Repeater {
                                        model: srtSettingsPopup.highProfiles
                                        delegate: srtProfBtnComp
                                    }
                                }
                                // 2K/4K 原画按分辨率限观看人数（后端配，默认只许 1 人；没收到配置按默认提示）
                                Text {
                                    // 按 1920 以上那几档提示（1920×1440 长边 1920，人数按 1080P 档走）
                                    readonly property var hp: {
                                        var hs = srtSettingsPopup.highProfiles
                                        for (var i = 0; i < hs.length; i++) {
                                            var s = srtSettingsPopup.profileSpec(hs[i].type)
                                            if (s.w > 1920) return s
                                        }
                                        return null
                                    }
                                    readonly property int lim: hp ? mainPage.viewerLimitForSize(hp.w, hp.h) : 0
                                    visible: srtSettingsPopup.highProfiles.length > 0 && mainPage.srtFullActive && !mainPage.srtHighDisabled
                                    Layout.fillWidth: true
                                    wrapMode: Text.WordWrap
                                    font.family: "PingFang HK"; font.pixelSize: 12; font.bold: true; color: "#E65100"
                                    text: (lim === 0 || lim <= 1) ? "（" + mainPage.multiViewBanText + "）"
                                                                 : "（1920 以上原画最多 " + lim + " 人同时观看，人多网络易崩溃）"
                                }
                                // 手机正停在不让用的档位（以前选的、存在后端：全码过期 / 流量用完）：只提示，PC 不自动切
                                Text {
                                    readonly property string cur: srtSettingsPopup.curProfile !== "" ? srtSettingsPopup.curProfile
                                                                                                    : iosCameraSettingsPopup.qualityType
                                    readonly property bool noFull: mainPage.srtFullCodeTier(cur) && !mainPage.srtFullActive
                                    visible: mainPage.fullCodeDevice() && (noFull || !mainPage.srtTrafficOk(cur))
                                    Layout.fillWidth: true
                                    wrapMode: Text.WordWrap
                                    font.family: "PingFang HK"; font.pixelSize: 12; color: "#E65100"
                                    text: "手机当前在「" + srtSettingsPopup.profileLabel(cur) + "」，但"
                                          + (noFull ? "账号没开通全码" : "剩余流量用完了") + "，请切到不耗流量的档位。"
                                }
                                Text {
                                    Layout.fillWidth: true
                                    wrapMode: Text.WordWrap
                                    font.family: "PingFang HK"; font.pixelSize: 12; color: "#78909C"
                                    text: "和「相机设定」同一档位；按钮下是该档位清晰度 100% 时 1 小时最大消耗，实际按上方清晰度等比扣（最低按 "
                                          + mainPage.srtTrafficMinPct + "%），推流时按分钟扣，1 积分 = 1GB。"
                                          + (mainPage.srtFullActive ? "SRT码档（1920×1440 / 2K / 4K）需全码。" : "")
                                }
                            }

                            // （帧率、超级帧率、综合亮度 已移到顶部固定区）

                            Text {
                                Layout.fillWidth: true
                                wrapMode: Text.WordWrap
                                opacity: srtSettingsPopup.srsMode ? srtSettingsPopup.srsOffOpacity : 1.0
                                font.family: "PingFang HK"; font.pixelSize: 12; color: "#78909C"
                                text: "只调超级帧率时综合亮度自动补；要回到相机测光，点下面「曝光全部恢复自动」。"
                            }

                            // ---- 曝光补偿（仅全自动时）----
                            RowLayout {
                                Layout.fillWidth: true
                                spacing: 10
                                enabled: !srtSettingsPopup.srsMode
                                opacity: enabled ? 1.0 : srtSettingsPopup.srsOffOpacity
                                Text { text: "曝光补偿"; font.family: "PingFang HK"; font.pixelSize: 15; color: "#263238"; Layout.preferredWidth: 64 }
                                Slider {
                                    id: srtEvSlider
                                    Layout.fillWidth: true
                                    enabled: srtSettingsPopup.reqShutterNs <= 0 && srtSettingsPopup.reqIso <= 0
                                    from: srtSettingsPopup.evMin; to: srtSettingsPopup.evMax; stepSize: 0.1
                                    value: srtSettingsPopup.ev
                                    wheelEnabled: true
                                    onMoved: srtSettingsPopup.sendExposure({ "ev": Math.round(value * 10) / 10 })   // 立即下发
                                }
                                Text {
                                    Layout.preferredWidth: 70
                                    font.pixelSize: 14; color: srtEvSlider.enabled ? "#00838F" : "#B0BEC5"
                                    text: (srtSettingsPopup.ev >= 0 ? "+" : "") + srtSettingsPopup.ev.toFixed(1) + " EV"
                                }
                            }

                            // ---- 变焦 ----
                            RowLayout {
                                Layout.fillWidth: true
                                spacing: 10
                                visible: srtSettingsPopup.zoomMax > srtSettingsPopup.zoomMin
                                Text { text: "变焦"; font.family: "PingFang HK"; font.pixelSize: 15; color: "#263238"; Layout.preferredWidth: 64 }
                                Slider {
                                    id: srtZoomSlider
                                    Layout.fillWidth: true
                                    // 按镜头分开、不跨镜头（与相机设定一致）：超广角 0.5~0.9，主摄 1~最大；换镜头去相机设定点 1x / 0.5x
                                    readonly property bool wide: srtSettingsPopup.zoom < 1
                                    from: wide ? Math.max(0.5, srtSettingsPopup.zoomMin) : Math.max(1, srtSettingsPopup.zoomMin)
                                    to: wide ? 0.9 : Math.min(srtSettingsPopup.zoomMax, 10)
                                    stepSize: 0.1
                                    value: srtSettingsPopup.zoom
                                    wheelEnabled: true
                                    onMoved: {   // 立即下发（setLensZoom 同步相机设定的镜头显示）
                                        var z = Math.round(value * 10) / 10
                                        srtSettingsPopup.lastLocalChangeMs = Date.now()
                                        srtSettingsPopup.zoom = z
                                        mainPage.setLensZoom(z)
                                    }
                                }
                                Text {
                                    Layout.preferredWidth: 70
                                    font.pixelSize: 14; color: "#00838F"
                                    text: (srtZoomSlider.pressed ? srtZoomSlider.value : srtSettingsPopup.zoom).toFixed(1) + "x"
                                }
                            }

                            // ---- 清晰度模式（码率模式）：弱网平衡模式（CBR）/ SRS性能模式（VBR），每个模式一行 + 红色说明 ----
                            ColumnLayout {
                                Layout.fillWidth: true
                                spacing: 6
                                enabled: !srtSettingsPopup.srsMode
                                opacity: enabled ? 1.0 : srtSettingsPopup.srsOffOpacity
                                Text { text: "清晰度模式"; font.family: "PingFang HK"; font.pixelSize: 15; color: "#E53935" }
                                Repeater {
                                    model: srtSettingsPopup.brModes
                                    RowLayout {
                                        required property var modelData
                                        Layout.fillWidth: true
                                        spacing: 12
                                        Rectangle {
                                            readonly property bool on: srtSettingsPopup.brMode === modelData.v
                                            Layout.preferredWidth: 120; Layout.preferredHeight: 32; radius: 6
                                            color: on ? "#0097A7" : "#E0F7FA"
                                            border.color: "#00ACC1"
                                            Text { anchors.centerIn: parent; text: modelData.label; font.family: "PingFang HK"; font.pixelSize: 14; color: parent.on ? "white" : "#006064" }
                                            MouseArea {
                                                anchors.fill: parent
                                                cursorShape: Qt.PointingHandCursor
                                                onClicked: if (!parent.on) srtSettingsPopup.applyBitrateMode(modelData.v)
                                            }
                                        }
                                        Text {
                                            Layout.fillWidth: true
                                            wrapMode: Text.WordWrap
                                            font.family: "PingFang HK"; font.pixelSize: 13; color: "#E53935"
                                            text: modelData.effect
                                        }
                                        Text {
                                            font.family: "PingFang HK"; font.pixelSize: 13; color: "#E53935"
                                            text: modelData.need
                                        }
                                    }
                                }
                            }

                            // ---- 降噪（只切换选中，不下发）----
                            RowLayout {
                                Layout.fillWidth: true
                                spacing: 6
                                enabled: !srtSettingsPopup.srsMode
                                opacity: enabled ? 1.0 : srtSettingsPopup.srsOffOpacity
                                Text { text: "降噪"; font.family: "PingFang HK"; font.pixelSize: 15; color: "#263238"; Layout.preferredWidth: 64 }
                                Repeater {
                                    model: srtSettingsPopup.nrLevels
                                    Rectangle {
                                        required property var modelData
                                        readonly property bool on: Math.abs(srtSettingsPopup.nrValue - modelData.v) < 0.01
                                        Layout.preferredWidth: 52; Layout.preferredHeight: 28; radius: 6
                                        color: on ? "#0097A7" : "#E0F7FA"
                                        border.color: "#00ACC1"
                                        Text { anchors.centerIn: parent; text: modelData.label; font.pixelSize: 12; color: parent.on ? "white" : "#006064" }
                                        MouseArea {
                                            anchors.fill: parent
                                            cursorShape: Qt.PointingHandCursor
                                            onClicked: srtSettingsPopup.nrValue = modelData.v
                                        }
                                    }
                                }
                                Item { Layout.fillWidth: true }
                            }
                            Text {
                                Layout.fillWidth: true
                                wrapMode: Text.WordWrap
                                font.family: "PingFang HK"; font.pixelSize: 12; color: "#78909C"
                                text: "只做单帧降噪，不融合前后帧，快速运动不拖影。配短快门（超级帧率调高）时噪点多，选「轻」或「标准」；开强了细节会糊。"
                                opacity: srtSettingsPopup.srsMode ? srtSettingsPopup.srsOffOpacity : 1.0
                            }

                            Rectangle {
                                enabled: !srtSettingsPopup.srsMode
                                opacity: enabled ? 1.0 : srtSettingsPopup.srsOffOpacity
                                Layout.preferredWidth: 160; Layout.preferredHeight: 30; radius: 6
                                color: srtResetArea.containsMouse ? "#C8E6C9" : "#E8F5E9"
                                border.color: "#A5D6A7"
                                Text { anchors.centerIn: parent; text: "曝光全部恢复自动（0EV）"; font.family: "PingFang HK"; font.pixelSize: 12; color: "#263238" }
                                MouseArea {
                                    id: srtResetArea
                                    anchors.fill: parent
                                    hoverEnabled: true
                                    cursorShape: Qt.PointingHandCursor
                                    onClicked: srtSettingsPopup.sendExposure({ "auto": true, "ev": 0 })
                                }
                            }
                        }
                    }

                    // 两栏中间的竖分隔线
                    Rectangle {
                        anchors.horizontalCenter: parent.horizontalCenter
                        anchors.top: parent.top
                        anchors.bottom: parent.bottom
                        width: 1
                        color: "#E0F2F1"
                    }

                    ScrollView {
                        id: srtRightScroll
                        anchors.right: parent.right
                        anchors.top: parent.top
                        anchors.bottom: parent.bottom
                        width: srtColumns.colW
                        contentWidth: availableWidth
                        clip: true
                        ScrollBar.horizontal.policy: ScrollBar.AlwaysOff

                        ColumnLayout {
                            width: srtRightScroll.availableWidth
                            spacing: 10
                            // 右栏全是 SRT 专用（延迟 / 拉流方式 / 抖动缓冲 / 播放缓冲）
                            enabled: !srtSettingsPopup.srsMode
                            opacity: enabled ? 1.0 : srtSettingsPopup.srsOffOpacity

                            // ---- §148 QP（只改当前档位，点「应用」才下发）—— 隐藏，平均 QP 显示在菜单栏 fps 右边 ----
                            ColumnLayout {
                                visible: false
                                Layout.fillWidth: true
                                spacing: 8
                                RowLayout {
                                    Layout.fillWidth: true
                                    spacing: 8
                                    Text { text: "QP"; font.family: "PingFang HK"; font.pixelSize: 15; font.bold: true; color: "#263238" }
                                    Text {
                                        Layout.fillWidth: true
                                        elide: Text.ElideRight
                                        font.family: "PingFang HK"; font.pixelSize: 12; color: "#546E7A"
                                        text: "当前档位：" + (srtSettingsPopup.qpInited
                                                            ? srtSettingsPopup.profileLabel(srtSettingsPopup.qpProfile) : "-")
                                              + (srtSettingsPopup.qpDirty ? "（改了还没应用）" : "")
                                    }
                                    Rectangle {
                                        Layout.preferredWidth: 64; Layout.preferredHeight: 28; radius: 6
                                        color: !srtSettingsPopup.qpInited ? "#B0BEC5"
                                               : (srtQpApplyArea.containsMouse ? "#00838F" : (srtSettingsPopup.qpDirty ? "#00ACC1" : "#0097A7"))
                                        Text { anchors.centerIn: parent; text: "应用"; font.pixelSize: 12; color: "white" }
                                        MouseArea {
                                            id: srtQpApplyArea
                                            anchors.fill: parent
                                            enabled: srtSettingsPopup.qpInited
                                            hoverEnabled: true
                                            cursorShape: Qt.PointingHandCursor
                                            onClicked: srtSettingsPopup.applyQp()
                                        }
                                    }
                                }
                                RowLayout {
                                    Layout.fillWidth: true
                                    spacing: 6
                                    Text { text: "I帧"; font.family: "PingFang HK"; font.pixelSize: 12; color: "#546E7A" }
                                    ComboBox { id: srtQpIMinSpin; Layout.preferredWidth: 60; model: 52; currentIndex: 22; enabled: srtSettingsPopup.qpInited; font.pixelSize: 12 }
                                    Text { text: "~"; font.pixelSize: 13; color: "#546E7A" }
                                    ComboBox { id: srtQpIMaxSpin; Layout.preferredWidth: 60; model: 52; currentIndex: 30; enabled: srtSettingsPopup.qpInited; font.pixelSize: 12 }
                                    Text { text: "P帧"; font.family: "PingFang HK"; font.pixelSize: 12; color: "#546E7A"; Layout.leftMargin: 10 }
                                    ComboBox { id: srtQpPMinSpin; Layout.preferredWidth: 60; model: 52; currentIndex: 24; enabled: srtSettingsPopup.qpInited; font.pixelSize: 12 }
                                    Text { text: "~"; font.pixelSize: 13; color: "#546E7A" }
                                    ComboBox { id: srtQpPMaxSpin; Layout.preferredWidth: 60; model: 52; currentIndex: 33; enabled: srtSettingsPopup.qpInited; font.pixelSize: 12 }
                                    Item { Layout.fillWidth: true }
                                }
                                // 手机回报的实际值
                                Text {
                                    Layout.fillWidth: true
                                    wrapMode: Text.WordWrap
                                    font.family: "PingFang HK"; font.pixelSize: 12
                                    color: (srtSettingsPopup.qpInited && !srtSettingsPopup.qpOk) ? "#E65100" : "#546E7A"
                                    text: !srtSettingsPopup.stateReady ? "等待手机回传…"
                                          : (!srtSettingsPopup.qpInited ? "手机没回报 QP（需要新版 Android），暂时不能在这里改"
                                          : ("手机当前：I " + srtSettingsPopup.qpIMin + "~" + srtSettingsPopup.qpIMax
                                             + "  P " + srtSettingsPopup.qpPMin + "~" + srtSettingsPopup.qpPMax
                                             + ((srtSettingsPopup.qpPMaxNow > 0 && srtSettingsPopup.qpPMaxNow !== srtSettingsPopup.qpPMax)
                                                ? "（峰值控制临时抬到 P≤" + srtSettingsPopup.qpPMaxNow + "）" : "")
                                             + "  ·  实际平均 QP " + (srtSettingsPopup.qpAvg >= 0 ? srtSettingsPopup.qpAvg : "-（Android 13 起才有）")
                                             + (srtSettingsPopup.qpOk ? ""
                                                : srtSettingsPopup.qpOff
                                                  ? "\n码率失控保护已触发：这一档按上面的 QP 上下限，实际码率超过目标 2 倍以上，已去掉 QP 上下限、只按码率控制（清晰度低时 QP 到 30 多是正常的）。换档恢复；在这里改 QP 会按新 QP 再试，码率又失控会再次去掉。"
                                                  : "\n这台手机的编码器不认 QP 上下限（已降级到不设 QP），改了不生效，画质只能靠码率/清晰度调。")))
                                }
                                Text {
                                    visible: srtSettingsPopup.qpTip !== ""
                                    Layout.fillWidth: true
                                    wrapMode: Text.WordWrap
                                    font.family: "PingFang HK"; font.pixelSize: 12
                                    color: srtSettingsPopup.qpTipWarn ? "#E65100" : "#00838F"
                                    text: srtSettingsPopup.qpTip
                                }
                                Text {
                                    visible: srtSettingsPopup.qpRelWarn !== ""
                                    Layout.fillWidth: true
                                    wrapMode: Text.WordWrap
                                    font.family: "PingFang HK"; font.pixelSize: 12; color: "#E65100"
                                    text: srtSettingsPopup.qpRelWarn
                                }
                                Text {
                                    Layout.fillWidth: true
                                    wrapMode: Text.WordWrap
                                    font.family: "PingFang HK"; font.pixelSize: 12; color: "#78909C"
                                    text: "QP 越小越清晰、码率越高（0~51）；改当前档位。\n"
                                          + "I帧是每个 GOP 的底稿，P帧在它基础上描改：P 一般比 I 大 2~4，两段挨着或稍微重叠，P 上限一般 ≤35。\n"
                                          + "推荐：上行充足 I 22~28 / P 24~31；一般 4G I 22~30 / P 24~33；上行很紧 I 24~32 / P 26~35。"
                                }
                            }

                            // ---- SRT 延迟：手机推流 ----
                            RowLayout {
                                Layout.fillWidth: true
                                spacing: 10
                                Text { text: "手机延迟\n(推流·本档)"; font.family: "PingFang HK"; font.pixelSize: 13; color: "#263238"; Layout.preferredWidth: 64 }
                                Slider {
                                    id: srtPhoneLatencySlider
                                    Layout.fillWidth: true
                                    from: 120; to: srtSettingsPopup.latencyMax; stepSize: 10
                                    value: 300   // 打开后第一次拿到手机当前值时摆到位（applyState），不绑定实时值
                                    wheelEnabled: true
                                }
                                Text {
                                    Layout.preferredWidth: 60
                                    font.pixelSize: 14; color: "#00838F"
                                    text: Math.round(srtPhoneLatencySlider.value) + "ms"
                                }
                                Rectangle {
                                    Layout.preferredWidth: 52; Layout.preferredHeight: 28; radius: 6
                                    color: srtPhoneLatApplyArea.containsMouse ? "#00838F" : "#0097A7"
                                    Text { anchors.centerIn: parent; text: "应用"; font.pixelSize: 12; color: "white" }
                                    MouseArea {
                                        id: srtPhoneLatApplyArea
                                        anchors.fill: parent
                                        hoverEnabled: true
                                        cursorShape: Qt.PointingHandCursor
                                        onClicked: srtSettingsPopup.applyPhoneLatency(srtPhoneLatencySlider.value)
                                    }
                                }
                            }
                            Text {
                                Layout.fillWidth: true
                                wrapMode: Text.WordWrap
                                font.family: "PingFang HK"; font.pixelSize: 12; color: "#78909C"
                                text: (srtSettingsPopup.phoneLatencyTip !== "" ? srtSettingsPopup.phoneLatencyTip + "\n" : "")
                                      + "手机→服务器一跳，只改当前档位「" + I18n.q(srtSettingsPopup.profileDef(srtSettingsPopup.phoneLatencyProfileKey()).name)
                                      + "」；换档用那个档自己的延迟（后台按分辨率默认 720P 及以下 " + mainPage.srtLatencyDefaults.r720
                                      + " / 1080P " + mainPage.srtLatencyDefaults.r1080 + " / 2K " + mainPage.srtLatencyDefaults.r2k
                                      + " / 4K " + mainPage.srtLatencyDefaults.r4k + "ms），手机下次登录恢复后台值。应用后手机重连，PC 自动跟随。\n"
                                      + "推荐：4G 800ms；Wi-Fi / 信号好的 5G 300~500ms；局域网 100~200ms。分辨率越高 I 帧越大，延迟要留够；越小延迟越低，但网络一抖就丢包卡顿。"
                            }

                            // ---- §147 PC 拉流方式：WebRTC（WHEP，默认）/ SRT ----
                            RowLayout {
                                Layout.fillWidth: true
                                spacing: 10
                                Text { text: "PC拉流\n方式"; font.family: "PingFang HK"; font.pixelSize: 13; color: "#263238"; Layout.preferredWidth: 64 }
                                Rectangle {
                                    readonly property bool sel: appSettings.srtPullMode !== "srt"
                                    Layout.preferredWidth: 128; Layout.preferredHeight: 28; radius: 6
                                    color: sel ? "#0097A7" : (srtPullWebrtcArea.containsMouse ? "#E0F7FA" : "#FFFFFF")
                                    border.color: "#0097A7"; border.width: 1
                                    Text { anchors.centerIn: parent; text: "WebRTC（低延迟）"; font.family: "PingFang HK"; font.pixelSize: 12; color: parent.sel ? "white" : "#00838F" }
                                    MouseArea {
                                        id: srtPullWebrtcArea
                                        anchors.fill: parent
                                        hoverEnabled: true
                                        cursorShape: Qt.PointingHandCursor
                                        onClicked: srtSettingsPopup.applyPullMode("webrtc")
                                    }
                                }
                                Rectangle {
                                    readonly property bool sel: appSettings.srtPullMode === "srt"
                                    Layout.preferredWidth: 64; Layout.preferredHeight: 28; radius: 6
                                    color: sel ? "#0097A7" : (srtPullSrtArea.containsMouse ? "#E0F7FA" : "#FFFFFF")
                                    border.color: "#0097A7"; border.width: 1
                                    Text { anchors.centerIn: parent; text: "直连"; font.family: "PingFang HK"; font.pixelSize: 12; color: parent.sel ? "white" : "#00838F" }
                                    MouseArea {
                                        id: srtPullSrtArea
                                        anchors.fill: parent
                                        hoverEnabled: true
                                        cursorShape: Qt.PointingHandCursor
                                        onClicked: srtSettingsPopup.applyPullMode("srt")
                                    }
                                }
                                Text {
                                    Layout.fillWidth: true
                                    horizontalAlignment: Text.AlignRight
                                    font.family: "PingFang HK"; font.pixelSize: 12
                                    color: gstPlayer.srtPullMode === "srt-fallback" ? "#E65100" : "#00838F"
                                    text: gstPlayer.srtPullMode === "webrtc" ? "当前：WebRTC 拉"
                                          : (gstPlayer.srtPullMode === "srt-fallback" ? "当前：直连（WebRTC 不通已回退）"
                                          : (gstPlayer.srtPullMode === "srt" ? "当前：直连拉" : "当前：未在拉流"))
                                }
                            }
                            Text {
                                Layout.fillWidth: true
                                wrapMode: Text.WordWrap
                                font.family: "PingFang HK"; font.pixelSize: 12
                                color: gstPlayer.srtPullMode === "srt-fallback" ? "#E65100" : "#78909C"
                                text: (gstPlayer.srtPullMode === "srt-fallback"
                                       ? ("回退原因：" + mainPage.maskStatsText(gstPlayer.srtPullFallbackReason()) + "。再点「WebRTC」重试一次。")
                                       : "")
                                      + "WebRTC 走服务器、少配置；直连收包少一跳、更低延迟。"
                            }

                            // ---- §147 WebRTC 抖动缓冲（PC 拉流 = WebRTC 时）----
                            RowLayout {
                                visible: appSettings.srtPullMode !== "srt"
                                Layout.fillWidth: true
                                spacing: 10
                                Text { text: "PC延迟\n(WebRTC)"; font.family: "PingFang HK"; font.pixelSize: 13; color: "#263238"; Layout.preferredWidth: 64 }
                                Slider {
                                    id: srtWhepJitterSlider
                                    Layout.fillWidth: true
                                    from: 20; to: 1000; stepSize: 10
                                    value: mainPage.srtWhepJitterEffective()
                                    wheelEnabled: true
                                    Connections {
                                        target: mainPage
                                        function onSrtNodeJitterMsChanged() {
                                            if (!srtWhepJitterSlider.pressed) srtWhepJitterSlider.value = mainPage.srtWhepJitterEffective()
                                        }
                                    }
                                }
                                Text {
                                    Layout.preferredWidth: 60
                                    font.pixelSize: 14; color: "#00838F"
                                    text: Math.round(srtWhepJitterSlider.value) + "ms"
                                }
                                Rectangle {
                                    Layout.preferredWidth: 52; Layout.preferredHeight: 28; radius: 6
                                    color: srtWhepJitterApplyArea.containsMouse ? "#00838F" : "#0097A7"
                                    Text { anchors.centerIn: parent; text: "应用"; font.pixelSize: 12; color: "white" }
                                    MouseArea {
                                        id: srtWhepJitterApplyArea
                                        anchors.fill: parent
                                        hoverEnabled: true
                                        cursorShape: Qt.PointingHandCursor
                                        onClicked: srtSettingsPopup.applyWhepJitter(srtWhepJitterSlider.value)
                                    }
                                }
                                Rectangle {
                                    Layout.preferredWidth: 52; Layout.preferredHeight: 28; radius: 6
                                    color: srtWhepJitterResetArea.containsMouse ? "#E0F7FA" : "#FFFFFF"
                                    border.color: "#0097A7"; border.width: 1
                                    Text { anchors.centerIn: parent; text: "默认"; font.pixelSize: 12; color: "#00838F" }
                                    MouseArea {
                                        id: srtWhepJitterResetArea
                                        anchors.fill: parent
                                        hoverEnabled: true
                                        cursorShape: Qt.PointingHandCursor
                                        onClicked: srtSettingsPopup.resetWhepJitter()
                                    }
                                }
                            }
                            Text {
                                visible: appSettings.srtPullMode !== "srt"
                                Layout.fillWidth: true
                                wrapMode: Text.WordWrap
                                font.family: "PingFang HK"; font.pixelSize: 12; color: "#78909C"
                                text: "抖动缓冲（服务器→PC），当前生效 " + srtSettingsPopup.whepJitterNow + "ms（"
                                      + (appSettings.srtWhepJitterManual
                                         ? "本机调过；点「默认」回到" + (mainPage.srtNodeJitterMs > 0 ? "节点默认 " + mainPage.srtNodeJitterMs : " 80") + "ms"
                                         : (mainPage.srtNodeJitterMs > 0 ? "节点默认 " + mainPage.srtNodeJitterMs + "ms" : "默认"))
                                      + "）；卡顿、跨洋节点可加大，点「应用」重拉。"
                            }

                            // ---- SRT 延迟：PC 拉流 ----
                            RowLayout {
                                visible: appSettings.srtPullMode === "srt"   // §147 只在 PC 拉流=SRT 时有意义
                                Layout.fillWidth: true
                                spacing: 10
                                Text { text: "PC延迟\n(拉流)"; font.family: "PingFang HK"; font.pixelSize: 13; color: "#263238"; Layout.preferredWidth: 64 }
                                Slider {
                                    id: srtPcLatencySlider
                                    Layout.fillWidth: true
                                    from: 120; to: srtSettingsPopup.latencyMax; stepSize: 10
                                    value: mainPage.srtPullLatencyWanted
                                    wheelEnabled: true
                                    // 拖过后绑定会断；换分辨率 / 后台默认变了时摆回当前生效值
                                    Connections {
                                        target: mainPage
                                        function onSrtPullLatencyWantedChanged() {
                                            if (!srtPcLatencySlider.pressed) srtPcLatencySlider.value = mainPage.srtPullLatencyWanted
                                        }
                                    }
                                }
                                Text {
                                    Layout.preferredWidth: 60
                                    font.pixelSize: 14; color: "#00838F"
                                    text: Math.round(srtPcLatencySlider.value) + "ms"
                                }
                                Rectangle {
                                    Layout.preferredWidth: 52; Layout.preferredHeight: 28; radius: 6
                                    color: srtPcLatApplyArea.containsMouse ? "#00838F" : "#0097A7"
                                    Text { anchors.centerIn: parent; text: "应用"; font.pixelSize: 12; color: "white" }
                                    MouseArea {
                                        id: srtPcLatApplyArea
                                        anchors.fill: parent
                                        hoverEnabled: true
                                        cursorShape: Qt.PointingHandCursor
                                        onClicked: srtSettingsPopup.applyPcLatency(srtPcLatencySlider.value)
                                    }
                                }
                                Rectangle {
                                    Layout.preferredWidth: 52; Layout.preferredHeight: 28; radius: 6
                                    color: srtPcLatResetArea.containsMouse ? "#E0F7FA" : "#FFFFFF"
                                    border.color: "#0097A7"; border.width: 1
                                    Text { anchors.centerIn: parent; text: "默认"; font.pixelSize: 12; color: "#00838F" }
                                    MouseArea {
                                        id: srtPcLatResetArea
                                        anchors.fill: parent
                                        hoverEnabled: true
                                        cursorShape: Qt.PointingHandCursor
                                        onClicked: srtSettingsPopup.resetPcLatency()
                                    }
                                }
                            }
                            Text {
                                visible: appSettings.srtPullMode === "srt"   // §147
                                Layout.fillWidth: true
                                wrapMode: Text.WordWrap
                                font.family: "PingFang HK"; font.pixelSize: 12; color: "#78909C"
                                text: "服务器→PC 这一跳，按推流分辨率各记一个（现在 " + srtSettingsPopup.resBucketName(mainPage.srtLatencyBucket())
                                      + (mainPage.srtPullLatencyIsManual() ? "，本机调过；点「默认」回到后台 " + mainPage.srtPullLatencyDefault() + "ms"
                                                                         : "，用后台默认 " + mainPage.srtPullLatencyDefault() + "ms")
                                      + "），存在本机。换档分辨率变了自动按新值重拉。当前生效 " + srtSettingsPopup.srtLatencyNow
                                      + "ms（和服务器协商后的值）。点「应用」PC 重拉一下。"
                                      + "两段都不丢包时各 120~300ms 就够，丢包多再加大；服务器最低 120ms。"
                            }

                            // ---- PC 播放缓冲（帧）----
                            RowLayout {
                                Layout.fillWidth: true
                                spacing: 10
                                Text { text: "PC播放\n缓冲"; font.family: "PingFang HK"; font.pixelSize: 13; color: "#263238"; Layout.preferredWidth: 64 }
                                Slider {
                                    id: srtPlayBufSlider
                                    Layout.fillWidth: true
                                    from: 1; to: 10; stepSize: 1; snapMode: Slider.SnapAlways
                                    value: appSettings.srtPlayBufferFrames
                                    wheelEnabled: true
                                    onMoved: {   // 立即生效，不用重连
                                        appSettings.srtPlayBufferFrames = Math.round(value)
                                        gstPlayer.setSrtPlayBufferFrames(appSettings.srtPlayBufferFrames)
                                    }
                                }
                                Text {
                                    Layout.preferredWidth: 112
                                    font.pixelSize: 14; color: "#00838F"
                                    text: appSettings.srtPlayBufferFrames + " 帧 ≈" + Math.round(appSettings.srtPlayBufferFrames * 1000 / Math.max(1, srtSettingsPopup.encFps || 30)) + "ms"
                                }
                            }
                            Text {
                                Layout.fillWidth: true
                                wrapMode: Text.WordWrap
                                font.family: "PingFang HK"; font.pixelSize: 12; color: "#78909C"
                                text: "PC 解码后、上屏前留几帧（原来和 SRS 一样约 7 帧）。越小延迟越低，太小遇到网络抖动会顿一下；不顿就往小调。拖动立即生效。"
                            }

                            Rectangle { Layout.fillWidth: true; Layout.preferredHeight: 1; color: "#E0F2F1" }

                            Text {
                                Layout.fillWidth: true
                                wrapMode: Text.WordWrap
                                font.family: "PingFang HK"; font.pixelSize: 12; color: "#546E7A"
                                text: "档位两边都能切（同一设置）；帧率/清晰度/对焦在「相机设定」调。"
                            }
                        }
                    }
                }
            }
        }
    }
