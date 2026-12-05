import QtQuick
import QtQuick.Controls
import QtQuick.Layouts
import QtMultimedia
import QtCore
import Aifs.Components 1.0

    Window {
        id: iosFilterPopup
        // ⭐ 从 MainPage 抽出为独立组件；父级 id 通过属性句柄注入
        property var mainPage
        property var gstPlayer
        property var appSettings
        property var iosCameraSettingsPopup
        property alias srt: srtContent
        // 宽度按 SRT 设置两栏算：一排 5 个档位按钮要放得下「1920×1080」，屏幕窄时不超过屏幕
        width: Math.min(Screen.desktopAvailableWidth, iosFilterPopup.pcFreeConfig ? 1180 : 1060)
        // 用户第 25 条：上下铺满所在屏幕的可用高度（不盖任务栏），内容全部展开
        height: Math.max(600, Math.min(Screen.desktopAvailableHeight, Screen.height))
        flags: Qt.Tool | Qt.FramelessWindowHint | Qt.WindowStaysOnTopHint
        color: "transparent"
        visible: false

        // 兼容 Popup 的 open/close
        //   open 时把 PC 当前默认值同步到 iOS (确保 redBoost=0.02 等锁死值生效)
        function open()  {
            y = Screen.virtualY   // 贴屏幕顶，配合上面的铺满高度
            x = Math.max(Screen.virtualX, Math.min(x, Screen.virtualX + Screen.desktopAvailableWidth - width))
            visible = true
            if (typeof ifGainSlider !== 'undefined')
                ifGainSlider.value = iosFilterPopup.fGain
            if (typeof ifFilterWhiteBalanceSlider !== 'undefined')
                ifFilterWhiteBalanceSlider.value = iosCameraSettingsPopup.hardwareWhiteBalance
            // ⭐ 打开弹框只在「该账号第一次」自动下发；之后重开不再覆盖设备当前状态
            tryAutoPush()
        }
        function close() { visible = false }

        // ⭐ 联动编号输入弹框
        Dialog {
            id: groupIdDialog
            title: I18n.t("flt.set_link_no")
            modal: true
            anchors.centerIn: parent
            width: 260; height: 160
            standardButtons: Dialog.Ok | Dialog.Cancel
            onAccepted: {
                var v = parseInt(groupIdSpinBox.value)
                if (isNaN(v) || v < 0) v = 0
                if (v > 100) v = 100
                var lc = JSON.parse(JSON.stringify(iosFilterPopup.linkageConfig))
                lc[iosFilterPopup.editingGroupParam].groupId = v
                iosFilterPopup.linkageConfig = lc
            }
            Column {
                anchors.fill: parent; spacing: 12
                Text { text: I18n.t("flt.link_no_ph"); font.family: "PingFang HK"; font.pixelSize: 14; color: "#546E7A" }
                SpinBox {
                    id: groupIdSpinBox
                    from: 0; to: 100; value: iosFilterPopup.groupIdInput
                    editable: true
                    width: 200
                }
            }
        }

        // 拖动状态
        property point dragStart: Qt.point(0, 0)
        property bool dragging: false

        // ⭐ 滤镜参数（默认值规格 — 启动时从总后台动态拉取覆盖）
        //   滑块值直接 = 发给 iOS 的值 (无派生公式)
        //   曝光: PC 端展示线性倍数, 发给 iOS 时 Math.log2() 转 EV stops
        //   红色增强: 锁死, 无滑块
        property double fBrightness: 1.10
        property double fGamma:      1.10
        property double fContrast:   1.10
        property double fSaturation: 1.10
        property double fExposure:   1.10
        property double fRedBoost:   0.02
        property double fBlackPoint: 0.10   // ⭐ 默认 0.10 压死 limited-range 伪黑 (黑色不再灰)
        property bool   fEnabled:    false

        // ⭐ 玉麒麟 LUT（5 张 png，STOMP ptype=lutName + test_mode 开关）
        property bool   lutEnabled: true
        property string selectedLutName: "lookup"
        property bool   videoHDREnabled: false
        property bool   autoHDREnabled: false
        // ⭐ 硬件链路开关（增益 + 白平衡；白平衡始终自动，只手动纠正才下发）
        property bool   hardwareEnabled: true
        // ⭐ 三链路开关由后端 GET /api/config/ios-pipeline 的 switches 初始化（两者都要：后端初始化 + 操作员可改，下发以弹框开关为准）
        // ⭐ 账号级「第一次下发」：滤镜默认值 + 三链路开关都加载完、且该账号尚未推过时，才自动推一次
        property string lastAutoPushAccount: ""
        property bool   filterLoaded: false
        property bool   pipelineLoaded: false
        // autoWhiteBalanceEnabled 已移除 — 改为"运用白平衡"单次触发
        readonly property var lutOptions: [
            { name: "lookup",                 label: I18n.t("flt.preset_standard") },
            { name: "lookup_soft_elegance_1", label: I18n.t("flt.preset_soft1") },
            { name: "lookup_soft_elegance_2", label: I18n.t("flt.preset_soft2") },
            { name: "lookup_amatorka",        label: "Amatorka" },
            { name: "lookup_miss_etikate",    label: "Etikate" }
        ]

        // ⭐ 上下限 / 步进 / 出厂默认 — 跟默认值一样从后台动态拉取 (硬编码仅作 server fetch 失败时的 fallback)
        property double brightnessFrom: 0.8;   property double brightnessTo: 2.0;   property double brightnessStep: 0.02; property double brightnessDefault: 1.10
        property double gammaFrom:      0.8;   property double gammaTo:      2.0;   property double gammaStep:      0.01; property double gammaDefault:      1.10
        property double contrastFrom:   0.8;   property double contrastTo:   1.30;  property double contrastStep:   0.02; property double contrastDefault:   1.10
        property double saturationFrom: 0.0;   property double saturationTo: 2.0;   property double saturationStep: 0.02; property double saturationDefault: 1.10
        property double exposureFrom:   0.6;   property double exposureTo:   1.6;   property double exposureStep:   0.02; property double exposureDefault:   1.10
        property double redBoostDefault: 0.02
        property double blackPointDefault: 0.10   // ⭐ 后台可调; 压 H.264 limited-range 伪黑
        // ⭐ 玉麒麟扩展参数
        property double sharpnessFrom: 0;   property double sharpnessTo: 1.0;  property double sharpnessStep: 0.05; property double sharpnessDefault: 0.20
        property double highlightLiftFrom: 0; property double highlightLiftTo: 1.0; property double highlightLiftStep: 0.02; property double highlightLiftDefault: 0.0
        // ⭐ 色度（黄色拉白，保留红色）— 独立滑块, 不参与综合联动
        property double chromaFrom: 0.0; property double chromaTo: 1.0; property double chromaStep: 0.05; property double chromaDefault: 0.0
        property double fSharpness: 0.20
        property double fHighlightLift: 0.0
        property double fChroma: 0.0
        property double prevSharpness: 0.20
        property double prevHighlightLift: 0.0
        property double prevChroma: 0.0

        // ⭐ 增益（从硬件参数区移入滤镜统一联动）
        property double gainFrom: 0; property double gainTo: 100; property double gainStep: 1; property double gainDefault: 20
        property double fGain: 20
        // 非 SRT直推时「综合亮度」就是增益：被别处改离默认值，综合亮度转手动
        onFGainChanged: if (iosCameraSettingsPopup && Math.round(fGain) !== Math.round(gainDefault)) iosCameraSettingsPopup.brightManual = true
        property double prevGain: 20

        // ⭐ 联动分组模式（替代旧的 boolean 联动）
        //   groupId(1-100): 同编号参数组成联动组, 0=不参与
        //   groupDirection(-1/1): -1=向左, 1=向右
        //   brightSwitch: 综合亮度联动开关（后台配置）
        //   brightDirection(-1/1): 综合亮度方向
        //   pcFreeConfig: 后台开关, 打开后 PC 端显示方向配置
        property bool pcFreeConfig: false
        property var linkageConfig: ({
            brightness:    { groupEnabled: true, groupId: 1, groupDirection: -1, brightSwitch: false, brightDirection: 1, brightContrastSwitch: false, brightContrastDirection: 1, brightExposureSwitch: false, brightExposureDirection: 1 },
            gamma:         { groupEnabled: true, groupId: 1, groupDirection: 1,  brightSwitch: false, brightDirection: 1, brightContrastSwitch: false, brightContrastDirection: 1, brightExposureSwitch: false, brightExposureDirection: 1 },
            contrast:      { groupEnabled: true, groupId: 0, groupDirection: 1,  brightSwitch: false, brightDirection: 1, brightContrastSwitch: false, brightContrastDirection: 1, brightExposureSwitch: false, brightExposureDirection: 1 },
            saturation:    { groupEnabled: true, groupId: 0, groupDirection: 1,  brightSwitch: false, brightDirection: 1, brightContrastSwitch: false, brightContrastDirection: 1, brightExposureSwitch: false, brightExposureDirection: 1 },
            exposure:      { groupEnabled: true, groupId: 0, groupDirection: 1,  brightSwitch: false, brightDirection: 1, brightContrastSwitch: false, brightContrastDirection: 1, brightExposureSwitch: false, brightExposureDirection: 1 },
            sharpness:     { groupEnabled: true, groupId: 0, groupDirection: 1,  brightSwitch: false, brightDirection: 1, brightContrastSwitch: false, brightContrastDirection: 1, brightExposureSwitch: false, brightExposureDirection: 1 },
            highlightLift: { groupEnabled: true, groupId: 0, groupDirection: 1,  brightSwitch: false, brightDirection: 1, brightContrastSwitch: false, brightContrastDirection: 1, brightExposureSwitch: false, brightExposureDirection: 1 },
            chroma:        { groupEnabled: true, groupId: 0, groupDirection: 1,  brightSwitch: false, brightDirection: 1, brightContrastSwitch: false, brightContrastDirection: 1, brightExposureSwitch: false, brightExposureDirection: 1 },
            gain:          { groupEnabled: true, groupId: 0, groupDirection: 1,  brightSwitch: false, brightDirection: 1, brightContrastSwitch: false, brightContrastDirection: 1, brightExposureSwitch: false, brightExposureDirection: 1 }
        })
        property var linkageConfigDefault: null
        property string editingGroupParam: ""
        property int groupIdInput: 0
        property bool restorePushPending: false
        property string pendingIosPushReason: ""

        // ⭐ 滤镜 / LUT / 硬件 统一下发入口：固定延迟 2s（首推、还原、STOMP 连上兜底共用）
        //   §56.13 延迟 1s→2s：给"别的 PC 的 PC_PRESENCE（每秒一条）"留一个完整到达周期，
        //   加入观看时才能准确判定是不是多人场景。
        Timer {
            id: unifiedIosPushTimer
            interval: 2000
            repeat: false
            onTriggered: {
                var reason = iosFilterPopup.pendingIosPushReason
                iosFilterPopup.pendingIosPushReason = ""
                // ⭐ §56.13b 第二台 PC 加入观看（SRS 多人）：下发前主动问后端观看数，
                //   count>0（已有别的 PC 在看）→ 跳过账号首推，只拉流不下发任何参数
                //  （否则会把第一台正在看的画面参数全量重置）。
                //   仅拦「account-first」自动首推；还原/手动路径 reason 不同，照常下发。
                if ((mainPage.connectMode === 0 || mainPage.connectMode === 3) && reason === "account-first") {
                    mainPage.queryViewerCountThen(function(count) {
                        if (count > 0) {
                            console.log("⏭️ [iOS] §56.13b 后端确认已有 " + count + " 台PC在观看，跳过自动参数下发(account-first)，仅拉流")
                            return
                        }
                        console.log("⬆️ [iOS] 统一下发(" + reason + "): 滤镜/LUT/硬件（后端确认观看数=0）")
                        iosFilterPopup.pushAllStomp()
                    })
                    return
                }
                console.log("⬆️ [iOS] 统一下发(" + reason + "): 滤镜/LUT/硬件")
                iosFilterPopup.pushAllStomp()
            }
        }

        function scheduleUnifiedIosPush(reason) {
            pendingIosPushReason = reason || ""
            unifiedIosPushTimer.restart()
        }

        // 还原等强制全量：不检查 lastAutoPushAccount，仍走 1s 统一下发
        function requestDelayedIosPush(reason) {
            if (!filterLoaded || !pipelineLoaded) {
                console.warn("⏳ [iOS] 配置未齐，跳过延迟下发:", reason)
                return
            }
            scheduleUnifiedIosPush(reason || "manual")
        }

        // ⭐ 应用从后台拉到的默认配置 JSON
        //   后端 GET /api/config/ios-filter-defaults 返回 { config: "<JSON>" }
        //   解析后覆盖 popup 上述属性, 滑块自动 rebind
        function applyServerDefaults(configJson) {
            var c
            try { c = JSON.parse(configJson) }
            catch (e) { console.warn("🎨 [iOS-Filter] 后台默认值 JSON 解析失败:", e); return }

            // ⭐ PC端自由配置开关
            if (c.pcFreeConfig && c.pcFreeConfig.enabled !== undefined)
                iosFilterPopup.pcFreeConfig = c.pcFreeConfig.enabled

            function applyOne(key, fromProp, toProp, stepProp, defaultProp, currProp, prevProp) {
                if (!c[key]) return
                var entry = c[key]
                if (entry.from      !== undefined) iosFilterPopup[fromProp]    = entry.from
                if (entry.to        !== undefined) iosFilterPopup[toProp]      = entry.to
                if (entry.stepSize  !== undefined) iosFilterPopup[stepProp]    = entry.stepSize
                if (entry.default   !== undefined) {
                    iosFilterPopup[defaultProp] = entry.default
                    iosFilterPopup[currProp]    = entry.default
                    iosFilterPopup[prevProp]    = entry.default
                }
            }
            applyOne("brightness",    "brightnessFrom",    "brightnessTo",    "brightnessStep",    "brightnessDefault",    "fBrightness",    "prevBrightness")
            applyOne("gamma",         "gammaFrom",         "gammaTo",         "gammaStep",         "gammaDefault",         "fGamma",         "prevGamma")
            applyOne("contrast",      "contrastFrom",      "contrastTo",      "contrastStep",      "contrastDefault",      "fContrast",      "prevContrast")
            applyOne("saturation",    "saturationFrom",    "saturationTo",    "saturationStep",    "saturationDefault",    "fSaturation",    "prevSaturation")
            applyOne("exposure",      "exposureFrom",      "exposureTo",      "exposureStep",      "exposureDefault",      "fExposure",      "prevExposure")
            applyOne("sharpness",     "sharpnessFrom",     "sharpnessTo",     "sharpnessStep",     "sharpnessDefault",     "fSharpness",     "prevSharpness")
            applyOne("highlightLift", "highlightLiftFrom", "highlightLiftTo", "highlightLiftStep", "highlightLiftDefault", "fHighlightLift", "prevHighlightLift")
            applyOne("chroma",        "chromaFrom",        "chromaTo",        "chromaStep",        "chromaDefault",        "fChroma",        "prevChroma")
            applyOne("gain",          "gainFrom",          "gainTo",          "gainStep",          "gainDefault",          "fGain",          "prevGain")

            // ⭐ 联动分组配置
            var lc = JSON.parse(JSON.stringify(iosFilterPopup.linkageConfig))
            var params = ["brightness", "gamma", "contrast", "saturation", "exposure", "sharpness", "highlightLift", "chroma", "gain"]
            for (var i = 0; i < params.length; i++) {
                var key = params[i]
                if (c[key]) {
                    if (c[key].groupEnabled !== undefined) lc[key].groupEnabled = c[key].groupEnabled
                    if (c[key].groupId !== undefined) lc[key].groupId = c[key].groupId
                    if (c[key].groupDirection !== undefined) lc[key].groupDirection = c[key].groupDirection
                    if (c[key].brightSwitch !== undefined) lc[key].brightSwitch = c[key].brightSwitch
                    if (c[key].brightDirection !== undefined) lc[key].brightDirection = c[key].brightDirection
                    if (c[key].brightContrastSwitch !== undefined) lc[key].brightContrastSwitch = c[key].brightContrastSwitch
                    if (c[key].brightContrastDirection !== undefined) lc[key].brightContrastDirection = c[key].brightContrastDirection
                    if (c[key].brightExposureSwitch !== undefined) lc[key].brightExposureSwitch = c[key].brightExposureSwitch
                    if (c[key].brightExposureDirection !== undefined) lc[key].brightExposureDirection = c[key].brightExposureDirection
                }
            }
            iosFilterPopup.linkageConfig = lc
            iosFilterPopup.linkageConfigDefault = JSON.parse(JSON.stringify(lc))

            if (c.redBoost && c.redBoost.locked !== undefined) {
                iosFilterPopup.redBoostDefault = c.redBoost.locked
                iosFilterPopup.fRedBoost       = c.redBoost.locked
            }
            if (c.blackPoint && c.blackPoint.locked !== undefined) {
                iosFilterPopup.blackPointDefault = c.blackPoint.locked
                iosFilterPopup.fBlackPoint       = c.blackPoint.locked
            }
            iosCameraSettingsPopup.hardwareBrightness = Math.round(iosFilterPopup.fGain)
            console.log("✅ [iOS-Filter] 已应用后台默认值")

            syncIndividualParamUiFromFilter()
            syncOverallSlidersFromCurrentFilter()
            filterLoaded = true
            if (restorePushPending) {
                restorePushPending = false
                requestDelayedIosPush("camera-restore")
            } else {
                tryAutoPush()
            }
        }

        Component.onCompleted: {
            // 启动时连接 HttpClient 的 iOS 滤镜默认值信号 + 主动拉取一次
            HttpClient.iosFilterDefaultsReceived.connect(applyServerDefaults)
            HttpClient.iosFilterDefaultsFailed.connect(function(code, msg) {
                console.warn("🎨 [iOS-Filter] 拉默认值失败 (用前端 fallback): code=" + code + ", msg=" + msg)
                iosFilterPopup.filterLoaded = true   // 失败也标记加载完, 用前端 fallback 值
                iosFilterPopup.tryAutoPush()
            })
            // ⭐ 三链路开关/硬件/LUT 配置
            HttpClient.iosPipelineReceived.connect(applyServerPipeline)
            HttpClient.iosPipelineFailed.connect(function(code, msg) {
                console.warn("🔀 [iOS-Pipeline] 拉配置失败 (用前端 fallback): code=" + code + ", msg=" + msg)
                iosFilterPopup.pipelineLoaded = true
                iosFilterPopup.tryAutoPush()
            })
            HttpClient.getIosFilterDefaults()
            HttpClient.getIosPipeline()
        }

        // ⭐ 应用后端三链路配置 (switches / hardware / lut) — 初始化弹框开关与硬件默认值
        function applyServerPipeline(configJson) {
            var c
            try { c = JSON.parse(configJson) }
            catch (e) {
                console.warn("🔀 [iOS-Pipeline] JSON 解析失败:", e)
                pipelineLoaded = true; tryAutoPush(); return
            }
            if (c.switches) {
                if (c.switches.filter !== undefined) {
                    fEnabled = !!c.switches.filter
                    iosCameraSettingsPopup.filterModeEnabled = fEnabled
                }
                if (c.switches.lut !== undefined) {
                    lutEnabled = !!c.switches.lut
                    iosCameraSettingsPopup.lutModeEnabled = lutEnabled
                }
                if (c.switches.hardware !== undefined) hardwareEnabled = !!c.switches.hardware
            }
            selectedLutName = "lookup"
            if (c.hardware && c.hardware.gain && c.hardware.gain.default !== undefined)
                iosCameraSettingsPopup.hardwareBrightness = c.hardware.gain.default
            console.log("✅ [iOS-Pipeline] 开关 filter=" + fEnabled + " lut=" + lutEnabled + " hardware=" + hardwareEnabled)
            pipelineLoaded = true
            tryAutoPush()
        }

        // ⭐ 账号级「第一次自动下发」：滤镜默认值 + 三链路开关都加载完、且该账号尚未推过时，推一次全量
        //   账号切换会在 onLoginSuccess 重置 lastAutoPushAccount/filterLoaded/pipelineLoaded，从而对新账号重新首推
        function tryAutoPush() {
            var acct = HttpClient.loggedInUsername() || ""
            if (acct === "") return                          // 未登录不推
            if (!filterLoaded || !pipelineLoaded) return     // 两份配置都到齐才推
            if (acct === lastAutoPushAccount) return          // 该账号已首推过, 不重复
            lastAutoPushAccount = acct
            console.log("⏳ [iOS-Filter] 账号[" + acct + "] 首次自动下发 — 1秒后推送")
            scheduleUnifiedIosPush("account-first")
        }

        // 内部 prev 值 — 用于计算每次 onMoved 的 delta (slider 的 value 已经是新值)
        property double prevBrightness: 1.10
        property double prevGamma:      1.10
        property double prevContrast:   1.10
        property double prevSaturation: 1.10
        property double prevExposure:   1.10

        // ⭐ 联动 helper
        function clampVal(v, lo, hi) { return Math.max(lo, Math.min(hi, v)) }

        function getParamRange(pid) {
            if (pid === "brightness") return brightnessTo - brightnessFrom
            if (pid === "gamma") return gammaTo - gammaFrom
            if (pid === "contrast") return contrastTo - contrastFrom
            if (pid === "saturation") return saturationTo - saturationFrom
            if (pid === "exposure") return exposureTo - exposureFrom
            if (pid === "sharpness") return sharpnessTo - sharpnessFrom
            if (pid === "highlightLift") return highlightLiftTo - highlightLiftFrom
            if (pid === "chroma") return chromaTo - chromaFrom
            if (pid === "gain") return gainTo - gainFrom
            return 1
        }

        function getParamPrev(pid) {
            if (pid === "brightness") return prevBrightness
            if (pid === "gamma") return prevGamma
            if (pid === "contrast") return prevContrast
            if (pid === "saturation") return prevSaturation
            if (pid === "exposure") return prevExposure
            if (pid === "sharpness") return prevSharpness
            if (pid === "highlightLift") return prevHighlightLift
            if (pid === "chroma") return prevChroma
            if (pid === "gain") return prevGain
            return 0
        }

        function setParamValue(pid, val) {
            if (pid === "brightness") {
                var nv = clampVal(val, brightnessFrom, brightnessTo)
                prevBrightness = nv; fBrightness = nv
                if (typeof ifMasterSlider !== 'undefined') ifMasterSlider.value = nv
                pushParam("brightness", nv)
            } else if (pid === "gamma") {
                var nv = clampVal(val, gammaFrom, gammaTo)
                prevGamma = nv; fGamma = nv
                if (typeof ifGammaSlider !== 'undefined') ifGammaSlider.value = nv
                pushParam("gamma", nv)
            } else if (pid === "contrast") {
                var nv = clampVal(val, contrastFrom, contrastTo)
                prevContrast = nv; fContrast = nv
                if (typeof ifContrastSlider !== 'undefined') ifContrastSlider.value = nv
                pushParam("contrast", nv)
            } else if (pid === "saturation") {
                var nv = clampVal(val, saturationFrom, saturationTo)
                prevSaturation = nv; fSaturation = nv
                if (typeof ifSaturationSlider !== 'undefined') ifSaturationSlider.value = nv
                if (typeof cameraSaturationSlider !== 'undefined') cameraSaturationSlider.value = nv
                pushParam("saturation", nv)
            } else if (pid === "exposure") {
                var nv = clampVal(val, exposureFrom, exposureTo)
                prevExposure = nv; fExposure = nv
                if (typeof ifExposureSlider !== 'undefined') ifExposureSlider.value = nv
                pushParam("exposure", Math.log2(nv))
            } else if (pid === "sharpness") {
                var nv = clampVal(val, sharpnessFrom, sharpnessTo)
                prevSharpness = nv; fSharpness = nv
                if (typeof ifSharpnessSlider !== 'undefined') ifSharpnessSlider.value = nv
                pushParam("sharpness", nv)
            } else if (pid === "highlightLift") {
                var nv = clampVal(val, highlightLiftFrom, highlightLiftTo)
                prevHighlightLift = nv; fHighlightLift = nv
                if (typeof ifHighlightLiftSlider !== 'undefined') ifHighlightLiftSlider.value = nv
                pushParam("highlightLift", nv)
            } else if (pid === "chroma") {
                var nv = clampVal(val, chromaFrom, chromaTo)
                prevChroma = nv; fChroma = nv
                if (typeof ifChromaSlider !== 'undefined') ifChromaSlider.value = nv
                pushParam("chroma", nv)
            } else if (pid === "gain") {
                var nv = clampVal(val, gainFrom, gainTo)
                nv = Math.round(nv)
                prevGain = nv; fGain = nv
                if (typeof ifGainSlider !== 'undefined') ifGainSlider.value = nv
                mainPage.sendTestBrightnessConfig(nv)
            }
        }

        // ⭐ 分组联动：同 groupId 的参数按百分比同步, 方向由 groupDirection 决定
        //   rawDelta: 源参数的原始值变化量（非步进数）
        function applyLinkedDelta(sourceId, rawDelta) {
            var cfg = JSON.parse(JSON.stringify(iosFilterPopup.linkageConfig))
            var sc = cfg[sourceId]
            if (!sc || sc.groupId === 0 || !sc.groupEnabled) return
            var sourceRange = getParamRange(sourceId)
            if (sourceRange === 0) return
            var deltaPercent = rawDelta / sourceRange

            var params = ["brightness", "gamma", "contrast", "saturation", "exposure", "sharpness", "highlightLift", "chroma", "gain"]
            for (var i = 0; i < params.length; i++) {
                var tid = params[i]
                if (tid === sourceId) continue
                var tc = cfg[tid]
                if (!tc || tc.groupId !== sc.groupId || !tc.groupEnabled) continue
                var dirMul = tc.groupDirection / sc.groupDirection
                var targetRange = getParamRange(tid)
                var targetDelta = deltaPercent * targetRange * dirMul
                setParamValue(tid, getParamPrev(tid) + targetDelta)
            }
        }

        // ⭐ v3 STOMP 直推: 单参数 → /topic/device/{id}/config
        function pushParam(ptype, val) {
            // ⭐ Android：颜色类滤镜不下发设备，改 PC 本地处理（快门 cjfps / 增益 gain 不走此函数，仍下发设备）
            // 颜色在 PC 本地调：Android 全部模式 + SRT 直推（iOS 改 SRT 后同样），手机端只管拍摄参数
            if (HttpClient.currentIsAndroid() || mainPage.connectMode === 3) {
                if (mainPage.isLocalColorPtype(ptype) || ptype === "filterEnabled") {
                    mainPage.applyLocalColorFilter()
                }
                // 边缘锐化：安卓用相机硬件边缘增强（关/标准/强三档），照常下发
                if (ptype === "sharpness") mainPage.sendConfigUpdate("sharpness", { "sharpness": val })
                // lutName / 其它设备端专有项：Android 无对应能力，忽略
                return
            }
            var c = {}
            c[ptype] = val
            mainPage.sendConfigUpdate(ptype, c)
        }

        // ⭐ STOMP 全量推送 — 只下发「开关打开」的链路；白平衡任何时候都不在这里推（只手动纠正）
        function pushAllStomp() {
            // ⭐ Android：颜色类滤镜走 PC 本地；仅 ISO 增益仍下发设备（快门 cjfps 由超级帧率滑块单独下发，不在此）
            if (HttpClient.currentIsAndroid()) {
                mainPage.applyLocalColorFilter()
                if (iosFilterPopup.hardwareEnabled) mainPage.sendTestBrightnessConfig(Math.round(iosFilterPopup.fGain))
                console.log("🎨 Android 滤镜走 PC 本地处理（仅 ISO 增益下发设备）")
                return
            }
            // ⭐ 2026-07-14：低功率/高功率采集状态也在这批统一下发里补发一次
            //   （登录/重连/还原都会走到这里，避免"PC 重启前设过低功率，iOS 重连后又变回默认高功率"）
            mainPage.sendConfigUpdate("lowPowerCapture", {"lowPowerCapture": appSettings.iosLowPowerCapture})

            // 滤镜链路：始终告知 iOS 开关状态；仅在打开时下发各滤镜值
            pushParam("filterEnabled", iosFilterPopup.fEnabled)
            if (iosFilterPopup.fEnabled) {
                pushParam("brightness",    iosFilterPopup.fBrightness)
                pushParam("contrast",      iosFilterPopup.fContrast)
                pushParam("saturation",    iosFilterPopup.fSaturation)
                pushParam("redBoost",      iosFilterPopup.fRedBoost)
                pushParam("gamma",         iosFilterPopup.fGamma)
                pushParam("exposure",      Math.log2(iosFilterPopup.fExposure))
                pushParam("blackPoint",    iosFilterPopup.fBlackPoint)
                pushParam("sharpness",     iosFilterPopup.fSharpness)
                pushParam("highlightLift", iosFilterPopup.fHighlightLift)
                pushParam("chroma",        iosFilterPopup.fChroma)
            }
            mainPage.sendConfigUpdate("videoHDR", { "videoHDR": iosFilterPopup.videoHDREnabled })
            mainPage.sendConfigUpdate("autoHDR", { "autoHDR": iosFilterPopup.autoHDREnabled })
            // 硬件链路：增益(0-100→iOS 映射到 ISO)；白平衡始终自动，不在此下发
            if (iosFilterPopup.hardwareEnabled) {
                mainPage.sendTestBrightnessConfig(Math.round(iosFilterPopup.fGain))
            }
            // LUT 链路：开=启用并下发 LUT 名；关=明确关闭
            if (iosFilterPopup.lutEnabled) {
                mainPage.sendConfigUpdate("test_mode", { "cmd": "test_mode", "enabled": true })
                pushParam("lutName", iosFilterPopup.selectedLutName)
            } else {
                mainPage.sendConfigUpdate("test_mode", { "cmd": "test_mode", "enabled": false })
            }
        }

        // ⭐ LUT 开关 → STOMP test_mode（与相机设定同步）
        function pushLutEnabled(enabled) {
            lutEnabled = enabled
            iosCameraSettingsPopup.lutModeEnabled = enabled
            mainPage.sendConfigUpdate("test_mode", { "cmd": "test_mode", "enabled": enabled })
        }

        function pushVideoHDREnabled(enabled) {
            videoHDREnabled = enabled
            mainPage.sendConfigUpdate("videoHDR", { "videoHDR": enabled })
        }

        function pushAutoHDREnabled(enabled) {
            autoHDREnabled = enabled
            mainPage.sendConfigUpdate("autoHDR", { "autoHDR": enabled })
        }

        function pushApplyWhiteBalance() {
            mainPage.sendConfigUpdate("applyWhiteBalance", { "cmd": "applyWhiteBalance" })
        }

        // ⭐ 滤镜栈开关
        function pushFilterEnabled(enabled) {
            fEnabled = enabled
            iosCameraSettingsPopup.filterModeEnabled = enabled
            pushParam("filterEnabled", enabled)
        }

        // ⭐ 硬件链路开关（增益）。开=下发当前增益默认值；白平衡始终自动，不在此下发
        function pushHardwareEnabled(enabled) {
            hardwareEnabled = enabled
            if (enabled) mainPage.sendTestBrightnessConfig(iosCameraSettingsPopup.hardwareBrightness)
            console.log("🎛️ 硬件链路:", enabled ? "开启" : "关闭")
        }

        // ⭐ 切换 LUT 图
        function selectLut(name) {
            selectedLutName = name
            pushParam("lutName", name)
        }

        // 单项 f* → 综合滑块(0-100)：syncFromOverall* 的逆映射；只更新 UI，不下发
        function filterValueToOverallX(v, def, lo, hi, direction) {
            var actualT = 0
            if (Math.abs(v - def) < 1e-6)
                actualT = 0
            else if (v < def) {
                if (Math.abs(def - lo) < 1e-9) actualT = 0
                else actualT = (v - def) / (def - lo)
            } else {
                if (Math.abs(hi - def) < 1e-9) actualT = 0
                else actualT = (v - def) / (hi - def)
            }
            actualT = clampVal(actualT, -1, 1)
            var t = (direction === -1) ? -actualT : actualT
            return Math.round(clampVal(50 + t * 50, 0, 100))
        }

        function computeOverallForChannel(switchKey, directionKey) {
            var lc = linkageConfig
            var rows = [
                ["brightness",    "fBrightness",    "brightnessDefault",    "brightnessFrom",    "brightnessTo"],
                ["gamma",         "fGamma",         "gammaDefault",         "gammaFrom",         "gammaTo"],
                ["contrast",      "fContrast",      "contrastDefault",      "contrastFrom",      "contrastTo"],
                ["saturation",    "fSaturation",    "saturationDefault",    "saturationFrom",    "saturationTo"],
                ["exposure",      "fExposure",      "exposureDefault",      "exposureFrom",      "exposureTo"],
                ["sharpness",     "fSharpness",     "sharpnessDefault",     "sharpnessFrom",     "sharpnessTo"],
                ["highlightLift", "fHighlightLift", "highlightLiftDefault", "highlightLiftFrom", "highlightLiftTo"],
                ["chroma",        "fChroma",        "chromaDefault",        "chromaFrom",        "chromaTo"],
                ["gain",          "fGain",          "gainDefault",          "gainFrom",          "gainTo"]
            ]
            var sum = 0, n = 0
            for (var i = 0; i < rows.length; i++) {
                var pid = rows[i][0]
                var cfg = lc[pid]
                if (!cfg || !cfg[switchKey]) continue
                sum += filterValueToOverallX(
                    iosFilterPopup[rows[i][1]],
                    iosFilterPopup[rows[i][2]],
                    iosFilterPopup[rows[i][3]],
                    iosFilterPopup[rows[i][4]],
                    cfg[directionKey])
                n++
            }
            return n > 0 ? Math.round(sum / n) : 50
        }

        function syncOverallSlidersFromCurrentFilter() {
            var contrast = computeOverallForChannel("brightContrastSwitch", "brightContrastDirection")
            var exposure = computeOverallForChannel("brightExposureSwitch", "brightExposureDirection")
            iosCameraSettingsPopup.overallContrastValue = contrast
            iosCameraSettingsPopup.overallExposureValue = exposure
            if (typeof cameraBrightnessSlider !== 'undefined') cameraBrightnessSlider.value = contrast
            if (typeof cameraFakeExposureSlider !== 'undefined') cameraFakeExposureSlider.value = exposure
        }

        // 综合 → 单项：刷新滤镜弹框 + 相机设定里绑 f* 的滑块（红外等）；不碰综亮/综对/综曝 三个 0-100
        function syncIndividualParamUiFromFilter() {
            if (typeof ifMasterSlider     !== 'undefined') ifMasterSlider.value     = fBrightness
            if (typeof ifGammaSlider      !== 'undefined') ifGammaSlider.value      = fGamma
            if (typeof ifContrastSlider   !== 'undefined') ifContrastSlider.value   = fContrast
            if (typeof ifSaturationSlider !== 'undefined') ifSaturationSlider.value = fSaturation
            if (typeof ifExposureSlider   !== 'undefined') ifExposureSlider.value   = fExposure
            if (typeof ifSharpnessSlider  !== 'undefined') ifSharpnessSlider.value  = fSharpness
            if (typeof ifHighlightLiftSlider !== 'undefined') ifHighlightLiftSlider.value = fHighlightLift
            if (typeof ifChromaSlider     !== 'undefined') ifChromaSlider.value     = fChroma
            if (typeof ifGainSlider       !== 'undefined') ifGainSlider.value       = fGain
            if (typeof cameraSaturationSlider !== 'undefined') cameraSaturationSlider.value = fSaturation
        }

        // ⭐ 综合亮度(0-100) → 驱动所有 brightSwitch=true 的参数
        //   X=0 → from (最暗), X=50 → default (出厂), X=100 → to (最亮)
        //   方向由 brightDirection 决定: -1 时 X 增大→值减小, 1 时 X 增大→值增大
        function syncFromOverallBrightness(X) {
            var t = (X - 50) / 50   // -1 .. +1
            var lc = linkageConfig
            function setOne(pid, currProp, prevProp, defProp, fromProp, toProp) {
                var cfg = lc[pid]
                if (!cfg || !cfg.brightSwitch) return
                var def = iosFilterPopup[defProp]
                var lo  = iosFilterPopup[fromProp]
                var hi  = iosFilterPopup[toProp]
                var actualT = cfg.brightDirection === -1 ? -t : t
                var v   = actualT < 0 ? def + actualT * (def - lo) : def + actualT * (hi - def)
                v = clampVal(v, lo, hi)
                iosFilterPopup[currProp] = v
                iosFilterPopup[prevProp] = v
                if (pid === "gain") { mainPage.sendTestBrightnessConfig(Math.round(v)) }
                else if (pid === "exposure") { pushParam("exposure", Math.log2(v)) }
                else { pushParam(pid, v) }
            }
            setOne("brightness",    "fBrightness",    "prevBrightness",    "brightnessDefault",    "brightnessFrom",    "brightnessTo")
            setOne("gamma",         "fGamma",         "prevGamma",         "gammaDefault",         "gammaFrom",         "gammaTo")
            setOne("contrast",      "fContrast",      "prevContrast",      "contrastDefault",      "contrastFrom",      "contrastTo")
            setOne("saturation",    "fSaturation",    "prevSaturation",    "saturationDefault",    "saturationFrom",    "saturationTo")
            setOne("exposure",      "fExposure",      "prevExposure",      "exposureDefault",      "exposureFrom",      "exposureTo")
            setOne("sharpness",     "fSharpness",     "prevSharpness",     "sharpnessDefault",     "sharpnessFrom",     "sharpnessTo")
            setOne("highlightLift", "fHighlightLift", "prevHighlightLift", "highlightLiftDefault", "highlightLiftFrom", "highlightLiftTo")
            setOne("chroma",        "fChroma",        "prevChroma",        "chromaDefault",        "chromaFrom",        "chromaTo")
            setOne("gain",          "fGain",          "prevGain",          "gainDefault",          "gainFrom",          "gainTo")
            syncIndividualParamUiFromFilter()
        }

        // ⭐ 综合亮度-对比度(0-100) → 驱动所有 brightContrastSwitch=true 的参数
        function syncFromOverallContrast(X) {
            var t = (X - 50) / 50
            var lc = linkageConfig
            function setOne(pid, currProp, prevProp, defProp, fromProp, toProp) {
                var cfg = lc[pid]
                if (!cfg || !cfg.brightContrastSwitch) return
                var def = iosFilterPopup[defProp]
                var lo  = iosFilterPopup[fromProp]
                var hi  = iosFilterPopup[toProp]
                var actualT = cfg.brightContrastDirection === -1 ? -t : t
                var v   = actualT < 0 ? def + actualT * (def - lo) : def + actualT * (hi - def)
                v = clampVal(v, lo, hi)
                iosFilterPopup[currProp] = v
                iosFilterPopup[prevProp] = v
                if (pid === "gain") { mainPage.sendTestBrightnessConfig(Math.round(v)) }
                else if (pid === "exposure") { pushParam("exposure", Math.log2(v)) }
                else { pushParam(pid, v) }
            }
            setOne("brightness",    "fBrightness",    "prevBrightness",    "brightnessDefault",    "brightnessFrom",    "brightnessTo")
            setOne("gamma",         "fGamma",         "prevGamma",         "gammaDefault",         "gammaFrom",         "gammaTo")
            setOne("contrast",      "fContrast",      "prevContrast",      "contrastDefault",      "contrastFrom",      "contrastTo")
            setOne("saturation",    "fSaturation",    "prevSaturation",    "saturationDefault",    "saturationFrom",    "saturationTo")
            setOne("exposure",      "fExposure",      "prevExposure",      "exposureDefault",      "exposureFrom",      "exposureTo")
            setOne("sharpness",     "fSharpness",     "prevSharpness",     "sharpnessDefault",     "sharpnessFrom",     "sharpnessTo")
            setOne("highlightLift", "fHighlightLift", "prevHighlightLift", "highlightLiftDefault", "highlightLiftFrom", "highlightLiftTo")
            setOne("chroma",        "fChroma",        "prevChroma",        "chromaDefault",        "chromaFrom",        "chromaTo")
            setOne("gain",          "fGain",          "prevGain",          "gainDefault",          "gainFrom",          "gainTo")
            syncIndividualParamUiFromFilter()
        }

        // ⭐ 综合亮度-曝光度(0-100) → 驱动所有 brightExposureSwitch=true 的参数
        function syncFromOverallExposure(X) {
            var t = (X - 50) / 50
            var lc = linkageConfig
            function setOne(pid, currProp, prevProp, defProp, fromProp, toProp) {
                var cfg = lc[pid]
                if (!cfg || !cfg.brightExposureSwitch) return
                var def = iosFilterPopup[defProp]
                var lo  = iosFilterPopup[fromProp]
                var hi  = iosFilterPopup[toProp]
                var actualT = cfg.brightExposureDirection === -1 ? -t : t
                var v   = actualT < 0 ? def + actualT * (def - lo) : def + actualT * (hi - def)
                v = clampVal(v, lo, hi)
                iosFilterPopup[currProp] = v
                iosFilterPopup[prevProp] = v
                if (pid === "gain") { mainPage.sendTestBrightnessConfig(Math.round(v)) }
                else if (pid === "exposure") { pushParam("exposure", Math.log2(v)) }
                else { pushParam(pid, v) }
            }
            setOne("brightness",    "fBrightness",    "prevBrightness",    "brightnessDefault",    "brightnessFrom",    "brightnessTo")
            setOne("gamma",         "fGamma",         "prevGamma",         "gammaDefault",         "gammaFrom",         "gammaTo")
            setOne("contrast",      "fContrast",      "prevContrast",      "contrastDefault",      "contrastFrom",      "contrastTo")
            setOne("saturation",    "fSaturation",    "prevSaturation",    "saturationDefault",    "saturationFrom",    "saturationTo")
            setOne("exposure",      "fExposure",      "prevExposure",      "exposureDefault",      "exposureFrom",      "exposureTo")
            setOne("sharpness",     "fSharpness",     "prevSharpness",     "sharpnessDefault",     "sharpnessFrom",     "sharpnessTo")
            setOne("highlightLift", "fHighlightLift", "prevHighlightLift", "highlightLiftDefault", "highlightLiftFrom", "highlightLiftTo")
            setOne("chroma",        "fChroma",        "prevChroma",        "chromaDefault",        "chromaFrom",        "chromaTo")
            setOne("gain",          "fGain",          "prevGain",          "gainDefault",          "gainFrom",          "gainTo")
            syncIndividualParamUiFromFilter()
        }

        // ⭐ 相机设定弹框里 红外模式(saturation) 等单项滑块：只改 f* + 推 iOS，不反写综亮/综对/综曝
        function syncSingle(ptype, v) {
            if (ptype === "brightness") {
                v = clampVal(v, brightnessFrom, brightnessTo)
                fBrightness = v;  prevBrightness = v
                if (typeof ifMasterSlider !== 'undefined') ifMasterSlider.value = v
                pushParam("brightness", v)
            } else if (ptype === "contrast") {
                v = clampVal(v, contrastFrom, contrastTo)
                fContrast = v;   prevContrast = v
                if (typeof ifContrastSlider !== 'undefined') ifContrastSlider.value = v
                pushParam("contrast", v)
            } else if (ptype === "saturation") {
                v = clampVal(v, saturationFrom, saturationTo)
                fSaturation = v;  prevSaturation = v
                if (typeof ifSaturationSlider !== 'undefined') ifSaturationSlider.value = v
                if (typeof cameraSaturationSlider !== 'undefined') cameraSaturationSlider.value = v
                pushParam("saturation", v)
            }
        }

        // ⭐ 滚轮调节滑块: 一格 = 2 × stepSize (0.02), 直接 STOMP, 无防抖
        function adjustSliderByWheel(slider, propName, ptype, angleDeltaY) {
            if (angleDeltaY === 0) return
            var dir = angleDeltaY > 0 ? 1 : -1
            var step = slider.stepSize > 0 ? slider.stepSize * 2 : (slider.to - slider.from) / 100
            var newVal = slider.value + dir * step
            newVal = Math.max(slider.from, Math.min(slider.to, newVal))
            slider.value = newVal
            iosFilterPopup[propName] = newVal
            pushParam(ptype, newVal)
        }

        // 窗口背景（白底+绿描边，跟相机设定一致）
        Rectangle {
            anchors.fill: parent
            color: "#FFFFFF"
            radius: 4
            border.color: "#A5D6A7"
            border.width: 1

            ColumnLayout {
                spacing: 12
                anchors.fill: parent
                anchors.margins: 24

                // ===== 标题栏（拖动区 + 还原 + ✕）=====
                Rectangle {
                    Layout.fillWidth: true
                    Layout.preferredHeight: 40
                    color: "transparent"

                    MouseArea {
                        anchors.fill: parent
                        cursorShape: Qt.ClosedHandCursor
                        propagateComposedEvents: false
                        property point startPos: Qt.point(0, 0)
                        property point dragStartGlobal: Qt.point(0, 0)
                        onPressed: function(mouse) {
                            startPos = Qt.point(iosFilterPopup.x, iosFilterPopup.y)
                            dragStartGlobal = mapToGlobal(mouse.x, mouse.y)
                            iosFilterPopup.dragging = true
                            mouse.accepted = true
                        }
                        onPositionChanged: function(mouse) {
                            if (iosFilterPopup.dragging) {
                                var g = mapToGlobal(mouse.x, mouse.y)
                                iosFilterPopup.x = startPos.x + (g.x - dragStartGlobal.x)   // 只左右拖：上下已铺满
                            }
                        }
                        onReleased: iosFilterPopup.dragging = false
                    }

                    // 还原按钮
                    Rectangle {
                        anchors.left: parent.left
                        anchors.verticalCenter: parent.verticalCenter
                        width: filterResetText.width + 20
                        height: 28
                        radius: 6
                        color: filterResetArea.containsMouse ? "#C8E6C9" : "#E8F5E9"
                        border.color: "#A5D6A7"
                        border.width: 1
                        Text {
                            id: filterResetText
                            anchors.centerIn: parent
                            text: I18n.t("cam.restore")
                            font.family: "PingFang HK"
                            font.pixelSize: 14
                            color: "#263238"
                        }
                        MouseArea {
                            id: filterResetArea
                            anchors.fill: parent
                            hoverEnabled: true
                            cursorShape: Qt.PointingHandCursor
                            onClicked: {
                                // ⭐ 还原 — 用从后台拉到的出厂默认值 + 联动配置
                                iosFilterPopup.fBrightness = iosFilterPopup.brightnessDefault
                                iosFilterPopup.fGamma      = iosFilterPopup.gammaDefault
                                iosFilterPopup.fContrast   = iosFilterPopup.contrastDefault
                                iosFilterPopup.fSaturation = iosFilterPopup.saturationDefault
                                iosFilterPopup.fExposure   = iosFilterPopup.exposureDefault
                                iosFilterPopup.fSharpness  = iosFilterPopup.sharpnessDefault
                                iosFilterPopup.fHighlightLift = iosFilterPopup.highlightLiftDefault
                                iosFilterPopup.fChroma     = iosFilterPopup.chromaDefault
                                iosFilterPopup.fGain       = iosFilterPopup.gainDefault
                                iosFilterPopup.fRedBoost   = iosFilterPopup.redBoostDefault
                                iosFilterPopup.fBlackPoint = iosFilterPopup.blackPointDefault   // ⭐ 修复：原逻辑漏还原 blackPoint
                                // ⭐ 修复：还原必须保持滤镜开启。pushAllStomp 仅在 fEnabled=true 时才下发各滤镜值，
                                //   原来这里置 false → 还原反而关掉滤镜、且默认值一个都推不到 iOS（与“还原”语义相反，
                                //   也违反“启用滤镜永远 true”）。改为 true，并同步相机设定弹框的滤镜开关。
                                iosFilterPopup.fEnabled    = true
                                iosCameraSettingsPopup.filterModeEnabled = true
                                iosFilterPopup.prevBrightness = iosFilterPopup.brightnessDefault
                                iosFilterPopup.prevGamma      = iosFilterPopup.gammaDefault
                                iosFilterPopup.prevContrast   = iosFilterPopup.contrastDefault
                                iosFilterPopup.prevSaturation = iosFilterPopup.saturationDefault
                                iosFilterPopup.prevExposure   = iosFilterPopup.exposureDefault
                                iosFilterPopup.prevSharpness  = iosFilterPopup.sharpnessDefault
                                iosFilterPopup.prevHighlightLift = iosFilterPopup.highlightLiftDefault
                                iosFilterPopup.prevChroma      = iosFilterPopup.chromaDefault
                                iosFilterPopup.prevGain        = iosFilterPopup.gainDefault
                                // ⭐ 还原联动配置到后台默认
                                if (iosFilterPopup.linkageConfigDefault)
                                    iosFilterPopup.linkageConfig = JSON.parse(JSON.stringify(iosFilterPopup.linkageConfigDefault))
                                if (typeof ifMasterSlider     !== 'undefined') ifMasterSlider.value     = iosFilterPopup.brightnessDefault
                                if (typeof ifGammaSlider      !== 'undefined') ifGammaSlider.value      = iosFilterPopup.gammaDefault
                                if (typeof ifContrastSlider   !== 'undefined') ifContrastSlider.value   = iosFilterPopup.contrastDefault
                                if (typeof ifSaturationSlider !== 'undefined') ifSaturationSlider.value = iosFilterPopup.saturationDefault
                                if (typeof ifExposureSlider   !== 'undefined') ifExposureSlider.value   = iosFilterPopup.exposureDefault
                                if (typeof ifSharpnessSlider  !== 'undefined') ifSharpnessSlider.value  = iosFilterPopup.sharpnessDefault
                                if (typeof ifHighlightLiftSlider !== 'undefined') ifHighlightLiftSlider.value = iosFilterPopup.highlightLiftDefault
                                if (typeof ifChromaSlider     !== 'undefined') ifChromaSlider.value     = iosFilterPopup.chromaDefault
                                if (typeof ifGainSlider       !== 'undefined') ifGainSlider.value       = iosFilterPopup.gainDefault
                                iosCameraSettingsPopup.hardwareBrightness = Math.round(iosFilterPopup.gainDefault)
                                iosFilterPopup.syncOverallSlidersFromCurrentFilter()
                                iosFilterPopup.requestDelayedIosPush("filter-restore")
                            }
                        }
                    }

                    // 标题
                    Text {
                        anchors.centerIn: parent
                        text: I18n.t("flt.title")
                        font.family: "PingFang HK"
                        font.pixelSize: 16
                        font.bold: true
                        color: "#263238"
                    }

                    // ✕ 关闭按钮
                    Rectangle {
                        anchors.right: parent.right
                        anchors.verticalCenter: parent.verticalCenter
                        width: 24
                        height: 24
                        radius: 12
                        color: filterCloseBtn.containsMouse ? "#C8E6C9" : "transparent"
                        Text {
                            anchors.centerIn: parent
                            text: "✕"
                            font.pixelSize: 14
                            color: "#546E7A"
                        }
                        MouseArea {
                            id: filterCloseBtn
                            anchors.fill: parent
                            hoverEnabled: true
                            cursorShape: Qt.PointingHandCursor
                            onClicked: iosFilterPopup.close()
                        }
                    }
                }

                // ===== 启用滤镜 永远 true, UI 不再显示 (用户需求) =====
                // ===== "GPU 后处理" 提示文字已移除 =====

                // ===== 联动分组提示文字 =====
                Text {
                    Layout.fillWidth: true
                    horizontalAlignment: Text.AlignHCenter
                    text: iosFilterPopup.pcFreeConfig ? I18n.t("flt.group_link_tip") : I18n.t("flt.group_link")
                    font.family: "PingFang HK"
                    font.pixelSize: 12
                    color: "#90A4AE"
                    wrapMode: Text.WordWrap
                }

                // ===== 亮度滑块 (range 0.8/1.10/2.0, stepSize 0.02) =====
                RowLayout {
                    Layout.fillWidth: true
                    spacing: 8
                    Text { Layout.preferredWidth: 28; text: iosFilterPopup.linkageConfig.brightness.groupEnabled ? "●" : "○"; font.pixelSize: 22; color: iosFilterPopup.linkageConfig.brightness.groupEnabled ? "#4DB6AC" : "#BDBDBD"; horizontalAlignment: Text.AlignHCenter; MouseArea { anchors.fill: parent; cursorShape: Qt.PointingHandCursor; onClicked: { var lc = JSON.parse(JSON.stringify(iosFilterPopup.linkageConfig)); lc.brightness.groupEnabled = !lc.brightness.groupEnabled; iosFilterPopup.linkageConfig = lc } } }
                    Text { Layout.preferredWidth: 30; visible: iosFilterPopup.pcFreeConfig; text: iosFilterPopup.linkageConfig.brightness.groupId > 0 ? I18n.t("flt.group_prefix") + iosFilterPopup.linkageConfig.brightness.groupId : "—"; font.family: "PingFang HK"; font.pixelSize: 11; color: iosFilterPopup.linkageConfig.brightness.groupId > 0 ? "#4DB6AC" : "#BDBDBD"; horizontalAlignment: Text.AlignHCenter; MouseArea { anchors.fill: parent; cursorShape: Qt.PointingHandCursor; onClicked: { iosFilterPopup.editingGroupParam = "brightness"; iosFilterPopup.groupIdInput = iosFilterPopup.linkageConfig.brightness.groupId; groupIdDialog.open() } } }
                    Text { Layout.preferredWidth: 20; visible: iosFilterPopup.pcFreeConfig; text: iosFilterPopup.linkageConfig.brightness.groupDirection === -1 ? "←" : "→"; font.pixelSize: 16; font.bold: true; color: iosFilterPopup.linkageConfig.brightness.groupId > 0 ? "#4DB6AC" : "#BDBDBD"; horizontalAlignment: Text.AlignHCenter; MouseArea { anchors.fill: parent; cursorShape: Qt.PointingHandCursor; enabled: iosFilterPopup.linkageConfig.brightness.groupId > 0; onClicked: { var lc = JSON.parse(JSON.stringify(iosFilterPopup.linkageConfig)); lc.brightness.groupDirection *= -1; iosFilterPopup.linkageConfig = lc } } }
                    Text { text: I18n.t("cam.brightness"); font.family: "PingFang HK"; font.pixelSize: 20; font.bold: true; color: "#E53935"; Layout.preferredWidth: 70 }
                    Slider {
                        id: ifMasterSlider
                        Layout.fillWidth: true
                        from: iosFilterPopup.brightnessFrom; to: iosFilterPopup.brightnessTo; stepSize: iosFilterPopup.brightnessStep
                        value: iosFilterPopup.fBrightness
                        onMoved: {
                            var delta = value - iosFilterPopup.prevBrightness
                            iosFilterPopup.prevBrightness = value
                            iosFilterPopup.fBrightness = value
                            iosFilterPopup.pushParam("brightness", value)
                            iosFilterPopup.applyLinkedDelta("brightness", delta)
                        }
                        onPressedChanged: if (!pressed) iosFilterPopup.pushParam("brightness", value)
                        background: Rectangle {
                            x: ifMasterSlider.leftPadding
                            y: ifMasterSlider.topPadding + ifMasterSlider.availableHeight / 2 - height / 2
                            implicitWidth: 200; implicitHeight: 4
                            width: ifMasterSlider.availableWidth; height: 4
                            radius: 999; color: "#C8E6C9"
                            Rectangle {
                                width: ifMasterSlider.visualPosition * parent.width
                                height: parent.height; radius: 999; color: "#4DB6AC"
                            }
                        }
                        handle: Rectangle {
                            x: ifMasterSlider.leftPadding + ifMasterSlider.visualPosition * (ifMasterSlider.availableWidth - width)
                            y: ifMasterSlider.topPadding + ifMasterSlider.availableHeight / 2 - height / 2
                            implicitWidth: 14; implicitHeight: 14
                            width: 14; height: 14; radius: 7; color: "#4DB6AC"
                        }
                        WheelHandler {
                            onWheel: function(event) {
                                if (event.angleDelta.y === 0) return
                                var dir = event.angleDelta.y > 0 ? 1 : -1
                                var nv = iosFilterPopup.clampVal(ifMasterSlider.value + dir * ifMasterSlider.stepSize, ifMasterSlider.from, ifMasterSlider.to)
                                var delta = nv - iosFilterPopup.prevBrightness
                                ifMasterSlider.value = nv
                                iosFilterPopup.prevBrightness = nv
                                iosFilterPopup.fBrightness = nv
                                iosFilterPopup.pushParam("brightness", nv)
                                iosFilterPopup.applyLinkedDelta("brightness", delta)
                            }
                        }
                    }
                    Text { text: iosFilterPopup.fBrightness.toFixed(2); font.family: "PingFang HK"; font.pixelSize: 16; color: "#263238"; Layout.preferredWidth: 50 }
                    // 综合亮度已改成 ISO，不带亮度，不给开关 / 方向
                    Text { Layout.preferredWidth: 20; visible: iosFilterPopup.pcFreeConfig; opacity: 0; enabled: false; text: iosFilterPopup.linkageConfig.brightness.brightSwitch ? "☀" : "·"; font.pixelSize: 14; color: iosFilterPopup.linkageConfig.brightness.brightSwitch ? "#FF9800" : "#BDBDBD"; horizontalAlignment: Text.AlignHCenter; MouseArea { anchors.fill: parent; cursorShape: Qt.PointingHandCursor; onClicked: { var lc = JSON.parse(JSON.stringify(iosFilterPopup.linkageConfig)); lc.brightness.brightSwitch = !lc.brightness.brightSwitch; iosFilterPopup.linkageConfig = lc } } }
                    Text { Layout.preferredWidth: 20; visible: iosFilterPopup.pcFreeConfig; opacity: 0; enabled: false; text: iosFilterPopup.linkageConfig.brightness.brightDirection === -1 ? "←" : "→"; font.pixelSize: 16; font.bold: true; color: iosFilterPopup.linkageConfig.brightness.brightSwitch ? "#FF9800" : "#BDBDBD"; horizontalAlignment: Text.AlignHCenter; MouseArea { anchors.fill: parent; cursorShape: Qt.PointingHandCursor; enabled: iosFilterPopup.linkageConfig.brightness.brightSwitch; onClicked: { var lc = JSON.parse(JSON.stringify(iosFilterPopup.linkageConfig)); lc.brightness.brightDirection *= -1; iosFilterPopup.linkageConfig = lc } } }
                    Text { Layout.preferredWidth: 20; visible: iosFilterPopup.pcFreeConfig; text: iosFilterPopup.linkageConfig.brightness.brightContrastSwitch ? "◆" : "·"; font.pixelSize: 14; color: iosFilterPopup.linkageConfig.brightness.brightContrastSwitch ? "#2196F3" : "#BDBDBD"; horizontalAlignment: Text.AlignHCenter; MouseArea { anchors.fill: parent; cursorShape: Qt.PointingHandCursor; onClicked: { var lc = JSON.parse(JSON.stringify(iosFilterPopup.linkageConfig)); lc.brightness.brightContrastSwitch = !lc.brightness.brightContrastSwitch; iosFilterPopup.linkageConfig = lc } } }
                    Text { Layout.preferredWidth: 20; visible: iosFilterPopup.pcFreeConfig; text: iosFilterPopup.linkageConfig.brightness.brightContrastDirection === -1 ? "←" : "→"; font.pixelSize: 16; font.bold: true; color: iosFilterPopup.linkageConfig.brightness.brightContrastSwitch ? "#2196F3" : "#BDBDBD"; horizontalAlignment: Text.AlignHCenter; MouseArea { anchors.fill: parent; cursorShape: Qt.PointingHandCursor; enabled: iosFilterPopup.linkageConfig.brightness.brightContrastSwitch; onClicked: { var lc = JSON.parse(JSON.stringify(iosFilterPopup.linkageConfig)); lc.brightness.brightContrastDirection *= -1; iosFilterPopup.linkageConfig = lc } } }
                    Text { Layout.preferredWidth: 20; visible: iosFilterPopup.pcFreeConfig; text: iosFilterPopup.linkageConfig.brightness.brightExposureSwitch ? "◇" : "·"; font.pixelSize: 14; color: iosFilterPopup.linkageConfig.brightness.brightExposureSwitch ? "#9C27B0" : "#BDBDBD"; horizontalAlignment: Text.AlignHCenter; MouseArea { anchors.fill: parent; cursorShape: Qt.PointingHandCursor; onClicked: { var lc = JSON.parse(JSON.stringify(iosFilterPopup.linkageConfig)); lc.brightness.brightExposureSwitch = !lc.brightness.brightExposureSwitch; iosFilterPopup.linkageConfig = lc } } }
                    Text { Layout.preferredWidth: 20; visible: iosFilterPopup.pcFreeConfig; text: iosFilterPopup.linkageConfig.brightness.brightExposureDirection === -1 ? "←" : "→"; font.pixelSize: 16; font.bold: true; color: iosFilterPopup.linkageConfig.brightness.brightExposureSwitch ? "#9C27B0" : "#BDBDBD"; horizontalAlignment: Text.AlignHCenter; MouseArea { anchors.fill: parent; cursorShape: Qt.PointingHandCursor; enabled: iosFilterPopup.linkageConfig.brightness.brightExposureSwitch; onClicked: { var lc = JSON.parse(JSON.stringify(iosFilterPopup.linkageConfig)); lc.brightness.brightExposureDirection *= -1; iosFilterPopup.linkageConfig = lc } } }
                }

                // ===== 伽马滑块 (range 0.8/1.10/2.0, stepSize 0.01 ⭐ 比亮度细一倍) =====
                //   联动时双向 — 拖伽马也会驱动亮度等其他勾选项
                RowLayout {
                    Layout.fillWidth: true
                    spacing: 8
                    Text { Layout.preferredWidth: 28; text: iosFilterPopup.linkageConfig.gamma.groupEnabled ? "●" : "○"; font.pixelSize: 22; color: iosFilterPopup.linkageConfig.gamma.groupEnabled ? "#4DB6AC" : "#BDBDBD"; horizontalAlignment: Text.AlignHCenter; MouseArea { anchors.fill: parent; cursorShape: Qt.PointingHandCursor; onClicked: { var lc = JSON.parse(JSON.stringify(iosFilterPopup.linkageConfig)); lc.gamma.groupEnabled = !lc.gamma.groupEnabled; iosFilterPopup.linkageConfig = lc } } }
                    Text { Layout.preferredWidth: 30; visible: iosFilterPopup.pcFreeConfig; text: iosFilterPopup.linkageConfig.gamma.groupId > 0 ? I18n.t("flt.group_prefix") + iosFilterPopup.linkageConfig.gamma.groupId : "—"; font.family: "PingFang HK"; font.pixelSize: 11; color: iosFilterPopup.linkageConfig.gamma.groupId > 0 ? "#4DB6AC" : "#BDBDBD"; horizontalAlignment: Text.AlignHCenter; MouseArea { anchors.fill: parent; cursorShape: Qt.PointingHandCursor; onClicked: { iosFilterPopup.editingGroupParam = "gamma"; iosFilterPopup.groupIdInput = iosFilterPopup.linkageConfig.gamma.groupId; groupIdDialog.open() } } }
                    Text { Layout.preferredWidth: 20; visible: iosFilterPopup.pcFreeConfig; text: iosFilterPopup.linkageConfig.gamma.groupDirection === -1 ? "←" : "→"; font.pixelSize: 16; font.bold: true; color: iosFilterPopup.linkageConfig.gamma.groupId > 0 ? "#4DB6AC" : "#BDBDBD"; horizontalAlignment: Text.AlignHCenter; MouseArea { anchors.fill: parent; cursorShape: Qt.PointingHandCursor; enabled: iosFilterPopup.linkageConfig.gamma.groupId > 0; onClicked: { var lc = JSON.parse(JSON.stringify(iosFilterPopup.linkageConfig)); lc.gamma.groupDirection *= -1; iosFilterPopup.linkageConfig = lc } } }
                    Text { text: I18n.t("cam.gamma"); font.family: "PingFang HK"; font.pixelSize: 20; font.bold: true; color: "#E53935"; Layout.preferredWidth: 70 }
                    Slider {
                        id: ifGammaSlider
                        Layout.fillWidth: true
                        from: iosFilterPopup.gammaFrom; to: iosFilterPopup.gammaTo; stepSize: iosFilterPopup.gammaStep
                        value: iosFilterPopup.fGamma
                        onMoved: {
                            var delta = value - iosFilterPopup.prevGamma
                            iosFilterPopup.prevGamma = value
                            iosFilterPopup.fGamma = value
                            iosFilterPopup.pushParam("gamma", value)
                            iosFilterPopup.applyLinkedDelta("gamma", delta)
                        }
                        onPressedChanged: if (!pressed) iosFilterPopup.pushParam("gamma", value)
                        background: Rectangle {
                            x: ifGammaSlider.leftPadding
                            y: ifGammaSlider.topPadding + ifGammaSlider.availableHeight / 2 - height / 2
                            implicitWidth: 200; implicitHeight: 4
                            width: ifGammaSlider.availableWidth; height: 4
                            radius: 999; color: "#C8E6C9"
                            Rectangle {
                                width: ifGammaSlider.visualPosition * parent.width
                                height: parent.height; radius: 999; color: "#4DB6AC"
                            }
                        }
                        handle: Rectangle {
                            x: ifGammaSlider.leftPadding + ifGammaSlider.visualPosition * (ifGammaSlider.availableWidth - width)
                            y: ifGammaSlider.topPadding + ifGammaSlider.availableHeight / 2 - height / 2
                            implicitWidth: 14; implicitHeight: 14
                            width: 14; height: 14; radius: 7; color: "#4DB6AC"
                        }
                        WheelHandler {
                            onWheel: function(event) {
                                if (event.angleDelta.y === 0) return
                                var dir = event.angleDelta.y > 0 ? 1 : -1
                                var nv = iosFilterPopup.clampVal(ifGammaSlider.value + dir * ifGammaSlider.stepSize, ifGammaSlider.from, ifGammaSlider.to)
                                var delta = nv - iosFilterPopup.prevGamma
                                ifGammaSlider.value = nv
                                iosFilterPopup.prevGamma = nv
                                iosFilterPopup.fGamma = nv
                                iosFilterPopup.pushParam("gamma", nv)
                                iosFilterPopup.applyLinkedDelta("gamma", delta)
                            }
                        }
                    }
                    Text { text: iosFilterPopup.fGamma.toFixed(2); font.family: "PingFang HK"; font.pixelSize: 16; color: "#263238"; Layout.preferredWidth: 50 }
                    Text { Layout.preferredWidth: 20; visible: iosFilterPopup.pcFreeConfig; text: iosFilterPopup.linkageConfig.gamma.brightSwitch ? "☀" : "·"; font.pixelSize: 14; color: iosFilterPopup.linkageConfig.gamma.brightSwitch ? "#FF9800" : "#BDBDBD"; horizontalAlignment: Text.AlignHCenter; MouseArea { anchors.fill: parent; cursorShape: Qt.PointingHandCursor; onClicked: { var lc = JSON.parse(JSON.stringify(iosFilterPopup.linkageConfig)); lc.gamma.brightSwitch = !lc.gamma.brightSwitch; iosFilterPopup.linkageConfig = lc } } }
                    Text { Layout.preferredWidth: 20; visible: iosFilterPopup.pcFreeConfig; text: iosFilterPopup.linkageConfig.gamma.brightDirection === -1 ? "←" : "→"; font.pixelSize: 16; font.bold: true; color: iosFilterPopup.linkageConfig.gamma.brightSwitch ? "#FF9800" : "#BDBDBD"; horizontalAlignment: Text.AlignHCenter; MouseArea { anchors.fill: parent; cursorShape: Qt.PointingHandCursor; enabled: iosFilterPopup.linkageConfig.gamma.brightSwitch; onClicked: { var lc = JSON.parse(JSON.stringify(iosFilterPopup.linkageConfig)); lc.gamma.brightDirection *= -1; iosFilterPopup.linkageConfig = lc } } }
                    Text { Layout.preferredWidth: 20; visible: iosFilterPopup.pcFreeConfig; text: iosFilterPopup.linkageConfig.gamma.brightContrastSwitch ? "◆" : "·"; font.pixelSize: 14; color: iosFilterPopup.linkageConfig.gamma.brightContrastSwitch ? "#2196F3" : "#BDBDBD"; horizontalAlignment: Text.AlignHCenter; MouseArea { anchors.fill: parent; cursorShape: Qt.PointingHandCursor; onClicked: { var lc = JSON.parse(JSON.stringify(iosFilterPopup.linkageConfig)); lc.gamma.brightContrastSwitch = !lc.gamma.brightContrastSwitch; iosFilterPopup.linkageConfig = lc } } }
                    Text { Layout.preferredWidth: 20; visible: iosFilterPopup.pcFreeConfig; text: iosFilterPopup.linkageConfig.gamma.brightContrastDirection === -1 ? "←" : "→"; font.pixelSize: 16; font.bold: true; color: iosFilterPopup.linkageConfig.gamma.brightContrastSwitch ? "#2196F3" : "#BDBDBD"; horizontalAlignment: Text.AlignHCenter; MouseArea { anchors.fill: parent; cursorShape: Qt.PointingHandCursor; enabled: iosFilterPopup.linkageConfig.gamma.brightContrastSwitch; onClicked: { var lc = JSON.parse(JSON.stringify(iosFilterPopup.linkageConfig)); lc.gamma.brightContrastDirection *= -1; iosFilterPopup.linkageConfig = lc } } }
                    Text { Layout.preferredWidth: 20; visible: iosFilterPopup.pcFreeConfig; text: iosFilterPopup.linkageConfig.gamma.brightExposureSwitch ? "◇" : "·"; font.pixelSize: 14; color: iosFilterPopup.linkageConfig.gamma.brightExposureSwitch ? "#9C27B0" : "#BDBDBD"; horizontalAlignment: Text.AlignHCenter; MouseArea { anchors.fill: parent; cursorShape: Qt.PointingHandCursor; onClicked: { var lc = JSON.parse(JSON.stringify(iosFilterPopup.linkageConfig)); lc.gamma.brightExposureSwitch = !lc.gamma.brightExposureSwitch; iosFilterPopup.linkageConfig = lc } } }
                    Text { Layout.preferredWidth: 20; visible: iosFilterPopup.pcFreeConfig; text: iosFilterPopup.linkageConfig.gamma.brightExposureDirection === -1 ? "←" : "→"; font.pixelSize: 16; font.bold: true; color: iosFilterPopup.linkageConfig.gamma.brightExposureSwitch ? "#9C27B0" : "#BDBDBD"; horizontalAlignment: Text.AlignHCenter; MouseArea { anchors.fill: parent; cursorShape: Qt.PointingHandCursor; enabled: iosFilterPopup.linkageConfig.gamma.brightExposureSwitch; onClicked: { var lc = JSON.parse(JSON.stringify(iosFilterPopup.linkageConfig)); lc.gamma.brightExposureDirection *= -1; iosFilterPopup.linkageConfig = lc } } }
                }

                // ===== 对比度滑块 (0.8/1.10/1.30, stepSize 0.02) =====
                RowLayout {
                    Layout.fillWidth: true
                    spacing: 8
                    Text { Layout.preferredWidth: 28; text: iosFilterPopup.linkageConfig.contrast.groupEnabled ? "●" : "○"; font.pixelSize: 22; color: iosFilterPopup.linkageConfig.contrast.groupEnabled ? "#4DB6AC" : "#BDBDBD"; horizontalAlignment: Text.AlignHCenter; MouseArea { anchors.fill: parent; cursorShape: Qt.PointingHandCursor; onClicked: { var lc = JSON.parse(JSON.stringify(iosFilterPopup.linkageConfig)); lc.contrast.groupEnabled = !lc.contrast.groupEnabled; iosFilterPopup.linkageConfig = lc } } }
                    Text { Layout.preferredWidth: 30; visible: iosFilterPopup.pcFreeConfig; text: iosFilterPopup.linkageConfig.contrast.groupId > 0 ? I18n.t("flt.group_prefix") + iosFilterPopup.linkageConfig.contrast.groupId : "—"; font.family: "PingFang HK"; font.pixelSize: 11; color: iosFilterPopup.linkageConfig.contrast.groupId > 0 ? "#4DB6AC" : "#BDBDBD"; horizontalAlignment: Text.AlignHCenter; MouseArea { anchors.fill: parent; cursorShape: Qt.PointingHandCursor; onClicked: { iosFilterPopup.editingGroupParam = "contrast"; iosFilterPopup.groupIdInput = iosFilterPopup.linkageConfig.contrast.groupId; groupIdDialog.open() } } }
                    Text { Layout.preferredWidth: 20; visible: iosFilterPopup.pcFreeConfig; text: iosFilterPopup.linkageConfig.contrast.groupDirection === -1 ? "←" : "→"; font.pixelSize: 16; font.bold: true; color: iosFilterPopup.linkageConfig.contrast.groupId > 0 ? "#4DB6AC" : "#BDBDBD"; horizontalAlignment: Text.AlignHCenter; MouseArea { anchors.fill: parent; cursorShape: Qt.PointingHandCursor; enabled: iosFilterPopup.linkageConfig.contrast.groupId > 0; onClicked: { var lc = JSON.parse(JSON.stringify(iosFilterPopup.linkageConfig)); lc.contrast.groupDirection *= -1; iosFilterPopup.linkageConfig = lc } } }
                    Text { text: I18n.t("cam.contrast"); font.family: "PingFang HK"; font.pixelSize: 20; font.bold: true; color: "#E53935"; Layout.preferredWidth: 70 }
                    Slider {
                        id: ifContrastSlider
                        Layout.fillWidth: true
                        from: iosFilterPopup.contrastFrom; to: iosFilterPopup.contrastTo; stepSize: iosFilterPopup.contrastStep
                        value: iosFilterPopup.fContrast
                        onMoved: {
                            var delta = value - iosFilterPopup.prevContrast
                            iosFilterPopup.prevContrast = value
                            iosFilterPopup.fContrast = value
                            iosFilterPopup.pushParam("contrast", value)
                            iosFilterPopup.applyLinkedDelta("contrast", delta)
                        }
                        onPressedChanged: if (!pressed) iosFilterPopup.pushParam("contrast", value)
                        background: Rectangle {
                            x: ifContrastSlider.leftPadding
                            y: ifContrastSlider.topPadding + ifContrastSlider.availableHeight / 2 - height / 2
                            implicitWidth: 200; implicitHeight: 4
                            width: ifContrastSlider.availableWidth; height: 4
                            radius: 999; color: "#C8E6C9"
                            Rectangle {
                                width: ifContrastSlider.visualPosition * parent.width
                                height: parent.height; radius: 999; color: "#4DB6AC"
                            }
                        }
                        handle: Rectangle {
                            x: ifContrastSlider.leftPadding + ifContrastSlider.visualPosition * (ifContrastSlider.availableWidth - width)
                            y: ifContrastSlider.topPadding + ifContrastSlider.availableHeight / 2 - height / 2
                            implicitWidth: 14; implicitHeight: 14
                            width: 14; height: 14; radius: 7; color: "#4DB6AC"
                        }
                        WheelHandler {
                            onWheel: function(event) {
                                if (event.angleDelta.y === 0) return
                                var dir = event.angleDelta.y > 0 ? 1 : -1
                                var nv = iosFilterPopup.clampVal(ifContrastSlider.value + dir * ifContrastSlider.stepSize, ifContrastSlider.from, ifContrastSlider.to)
                                var delta = nv - iosFilterPopup.prevContrast
                                ifContrastSlider.value = nv
                                iosFilterPopup.prevContrast = nv
                                iosFilterPopup.fContrast = nv
                                iosFilterPopup.pushParam("contrast", nv)
                                iosFilterPopup.applyLinkedDelta("contrast", delta)
                            }
                        }
                    }
                    Text { text: iosFilterPopup.fContrast.toFixed(2); font.family: "PingFang HK"; font.pixelSize: 16; color: "#263238"; Layout.preferredWidth: 50 }
                    Text { Layout.preferredWidth: 20; visible: iosFilterPopup.pcFreeConfig; text: iosFilterPopup.linkageConfig.contrast.brightSwitch ? "☀" : "·"; font.pixelSize: 14; color: iosFilterPopup.linkageConfig.contrast.brightSwitch ? "#FF9800" : "#BDBDBD"; horizontalAlignment: Text.AlignHCenter; MouseArea { anchors.fill: parent; cursorShape: Qt.PointingHandCursor; onClicked: { var lc = JSON.parse(JSON.stringify(iosFilterPopup.linkageConfig)); lc.contrast.brightSwitch = !lc.contrast.brightSwitch; iosFilterPopup.linkageConfig = lc } } }
                    Text { Layout.preferredWidth: 20; visible: iosFilterPopup.pcFreeConfig; text: iosFilterPopup.linkageConfig.contrast.brightDirection === -1 ? "←" : "→"; font.pixelSize: 16; font.bold: true; color: iosFilterPopup.linkageConfig.contrast.brightSwitch ? "#FF9800" : "#BDBDBD"; horizontalAlignment: Text.AlignHCenter; MouseArea { anchors.fill: parent; cursorShape: Qt.PointingHandCursor; enabled: iosFilterPopup.linkageConfig.contrast.brightSwitch; onClicked: { var lc = JSON.parse(JSON.stringify(iosFilterPopup.linkageConfig)); lc.contrast.brightDirection *= -1; iosFilterPopup.linkageConfig = lc } } }
                    Text { Layout.preferredWidth: 20; visible: iosFilterPopup.pcFreeConfig; text: iosFilterPopup.linkageConfig.contrast.brightContrastSwitch ? "◆" : "·"; font.pixelSize: 14; color: iosFilterPopup.linkageConfig.contrast.brightContrastSwitch ? "#2196F3" : "#BDBDBD"; horizontalAlignment: Text.AlignHCenter; MouseArea { anchors.fill: parent; cursorShape: Qt.PointingHandCursor; onClicked: { var lc = JSON.parse(JSON.stringify(iosFilterPopup.linkageConfig)); lc.contrast.brightContrastSwitch = !lc.contrast.brightContrastSwitch; iosFilterPopup.linkageConfig = lc } } }
                    Text { Layout.preferredWidth: 20; visible: iosFilterPopup.pcFreeConfig; text: iosFilterPopup.linkageConfig.contrast.brightContrastDirection === -1 ? "←" : "→"; font.pixelSize: 16; font.bold: true; color: iosFilterPopup.linkageConfig.contrast.brightContrastSwitch ? "#2196F3" : "#BDBDBD"; horizontalAlignment: Text.AlignHCenter; MouseArea { anchors.fill: parent; cursorShape: Qt.PointingHandCursor; enabled: iosFilterPopup.linkageConfig.contrast.brightContrastSwitch; onClicked: { var lc = JSON.parse(JSON.stringify(iosFilterPopup.linkageConfig)); lc.contrast.brightContrastDirection *= -1; iosFilterPopup.linkageConfig = lc } } }
                    Text { Layout.preferredWidth: 20; visible: iosFilterPopup.pcFreeConfig; text: iosFilterPopup.linkageConfig.contrast.brightExposureSwitch ? "◇" : "·"; font.pixelSize: 14; color: iosFilterPopup.linkageConfig.contrast.brightExposureSwitch ? "#9C27B0" : "#BDBDBD"; horizontalAlignment: Text.AlignHCenter; MouseArea { anchors.fill: parent; cursorShape: Qt.PointingHandCursor; onClicked: { var lc = JSON.parse(JSON.stringify(iosFilterPopup.linkageConfig)); lc.contrast.brightExposureSwitch = !lc.contrast.brightExposureSwitch; iosFilterPopup.linkageConfig = lc } } }
                    Text { Layout.preferredWidth: 20; visible: iosFilterPopup.pcFreeConfig; text: iosFilterPopup.linkageConfig.contrast.brightExposureDirection === -1 ? "←" : "→"; font.pixelSize: 16; font.bold: true; color: iosFilterPopup.linkageConfig.contrast.brightExposureSwitch ? "#9C27B0" : "#BDBDBD"; horizontalAlignment: Text.AlignHCenter; MouseArea { anchors.fill: parent; cursorShape: Qt.PointingHandCursor; enabled: iosFilterPopup.linkageConfig.contrast.brightExposureSwitch; onClicked: { var lc = JSON.parse(JSON.stringify(iosFilterPopup.linkageConfig)); lc.contrast.brightExposureDirection *= -1; iosFilterPopup.linkageConfig = lc } } }
                }

                // ===== 红外模式 (饱和度) (0.0/1.10/2.0, stepSize 0.02, 0=黑白) =====
                RowLayout {
                    Layout.fillWidth: true
                    spacing: 8
                    Text { Layout.preferredWidth: 28; text: iosFilterPopup.linkageConfig.saturation.groupEnabled ? "●" : "○"; font.pixelSize: 22; color: iosFilterPopup.linkageConfig.saturation.groupEnabled ? "#4DB6AC" : "#BDBDBD"; horizontalAlignment: Text.AlignHCenter; MouseArea { anchors.fill: parent; cursorShape: Qt.PointingHandCursor; onClicked: { var lc = JSON.parse(JSON.stringify(iosFilterPopup.linkageConfig)); lc.saturation.groupEnabled = !lc.saturation.groupEnabled; iosFilterPopup.linkageConfig = lc } } }
                    Text { Layout.preferredWidth: 30; visible: iosFilterPopup.pcFreeConfig; text: iosFilterPopup.linkageConfig.saturation.groupId > 0 ? I18n.t("flt.group_prefix") + iosFilterPopup.linkageConfig.saturation.groupId : "—"; font.family: "PingFang HK"; font.pixelSize: 11; color: iosFilterPopup.linkageConfig.saturation.groupId > 0 ? "#4DB6AC" : "#BDBDBD"; horizontalAlignment: Text.AlignHCenter; MouseArea { anchors.fill: parent; cursorShape: Qt.PointingHandCursor; onClicked: { iosFilterPopup.editingGroupParam = "saturation"; iosFilterPopup.groupIdInput = iosFilterPopup.linkageConfig.saturation.groupId; groupIdDialog.open() } } }
                    Text { Layout.preferredWidth: 20; visible: iosFilterPopup.pcFreeConfig; text: iosFilterPopup.linkageConfig.saturation.groupDirection === -1 ? "←" : "→"; font.pixelSize: 16; font.bold: true; color: iosFilterPopup.linkageConfig.saturation.groupId > 0 ? "#4DB6AC" : "#BDBDBD"; horizontalAlignment: Text.AlignHCenter; MouseArea { anchors.fill: parent; cursorShape: Qt.PointingHandCursor; enabled: iosFilterPopup.linkageConfig.saturation.groupId > 0; onClicked: { var lc = JSON.parse(JSON.stringify(iosFilterPopup.linkageConfig)); lc.saturation.groupDirection *= -1; iosFilterPopup.linkageConfig = lc } } }
                    Text { text: I18n.t("cam.infrared"); font.family: "PingFang HK"; font.pixelSize: 20; font.bold: true; color: "#E53935"; Layout.preferredWidth: 90 }
                    Slider {
                        id: ifSaturationSlider
                        Layout.fillWidth: true
                        from: iosFilterPopup.saturationFrom; to: iosFilterPopup.saturationTo; stepSize: iosFilterPopup.saturationStep
                        value: iosFilterPopup.fSaturation
                        onMoved: {
                            var delta = value - iosFilterPopup.prevSaturation
                            iosFilterPopup.prevSaturation = value
                            iosFilterPopup.fSaturation = value
                            if (typeof cameraSaturationSlider !== 'undefined') cameraSaturationSlider.value = value
                            iosFilterPopup.pushParam("saturation", value)
                            iosFilterPopup.applyLinkedDelta("saturation", delta)
                        }
                        onPressedChanged: if (!pressed) {
                            if (typeof cameraSaturationSlider !== 'undefined') cameraSaturationSlider.value = value
                            iosFilterPopup.pushParam("saturation", value)
                        }
                        background: Rectangle {
                            x: ifSaturationSlider.leftPadding
                            y: ifSaturationSlider.topPadding + ifSaturationSlider.availableHeight / 2 - height / 2
                            implicitWidth: 200; implicitHeight: 4
                            width: ifSaturationSlider.availableWidth; height: 4
                            radius: 999; color: "#C8E6C9"
                            Rectangle {
                                width: ifSaturationSlider.visualPosition * parent.width
                                height: parent.height; radius: 999; color: "#4DB6AC"
                            }
                        }
                        handle: Rectangle {
                            x: ifSaturationSlider.leftPadding + ifSaturationSlider.visualPosition * (ifSaturationSlider.availableWidth - width)
                            y: ifSaturationSlider.topPadding + ifSaturationSlider.availableHeight / 2 - height / 2
                            implicitWidth: 14; implicitHeight: 14
                            width: 14; height: 14; radius: 7; color: "#4DB6AC"
                        }
                        WheelHandler {
                            onWheel: function(event) {
                                if (event.angleDelta.y === 0) return
                                var dir = event.angleDelta.y > 0 ? 1 : -1
                                var nv = iosFilterPopup.clampVal(ifSaturationSlider.value + dir * ifSaturationSlider.stepSize, ifSaturationSlider.from, ifSaturationSlider.to)
                                var delta = nv - iosFilterPopup.prevSaturation
                                ifSaturationSlider.value = nv
                                iosFilterPopup.prevSaturation = nv
                                iosFilterPopup.fSaturation = nv
                                iosFilterPopup.pushParam("saturation", nv)
                                iosFilterPopup.applyLinkedDelta("saturation", delta)
                            }
                        }
                    }
                    Text { text: iosFilterPopup.fSaturation.toFixed(2); font.family: "PingFang HK"; font.pixelSize: 16; color: "#263238"; Layout.preferredWidth: 50 }
                    Text { Layout.preferredWidth: 20; visible: iosFilterPopup.pcFreeConfig; text: iosFilterPopup.linkageConfig.saturation.brightSwitch ? "☀" : "·"; font.pixelSize: 14; color: iosFilterPopup.linkageConfig.saturation.brightSwitch ? "#FF9800" : "#BDBDBD"; horizontalAlignment: Text.AlignHCenter; MouseArea { anchors.fill: parent; cursorShape: Qt.PointingHandCursor; onClicked: { var lc = JSON.parse(JSON.stringify(iosFilterPopup.linkageConfig)); lc.saturation.brightSwitch = !lc.saturation.brightSwitch; iosFilterPopup.linkageConfig = lc } } }
                    Text { Layout.preferredWidth: 20; visible: iosFilterPopup.pcFreeConfig; text: iosFilterPopup.linkageConfig.saturation.brightDirection === -1 ? "←" : "→"; font.pixelSize: 16; font.bold: true; color: iosFilterPopup.linkageConfig.saturation.brightSwitch ? "#FF9800" : "#BDBDBD"; horizontalAlignment: Text.AlignHCenter; MouseArea { anchors.fill: parent; cursorShape: Qt.PointingHandCursor; enabled: iosFilterPopup.linkageConfig.saturation.brightSwitch; onClicked: { var lc = JSON.parse(JSON.stringify(iosFilterPopup.linkageConfig)); lc.saturation.brightDirection *= -1; iosFilterPopup.linkageConfig = lc } } }
                    Text { Layout.preferredWidth: 20; visible: iosFilterPopup.pcFreeConfig; text: iosFilterPopup.linkageConfig.saturation.brightContrastSwitch ? "◆" : "·"; font.pixelSize: 14; color: iosFilterPopup.linkageConfig.saturation.brightContrastSwitch ? "#2196F3" : "#BDBDBD"; horizontalAlignment: Text.AlignHCenter; MouseArea { anchors.fill: parent; cursorShape: Qt.PointingHandCursor; onClicked: { var lc = JSON.parse(JSON.stringify(iosFilterPopup.linkageConfig)); lc.saturation.brightContrastSwitch = !lc.saturation.brightContrastSwitch; iosFilterPopup.linkageConfig = lc } } }
                    Text { Layout.preferredWidth: 20; visible: iosFilterPopup.pcFreeConfig; text: iosFilterPopup.linkageConfig.saturation.brightContrastDirection === -1 ? "←" : "→"; font.pixelSize: 16; font.bold: true; color: iosFilterPopup.linkageConfig.saturation.brightContrastSwitch ? "#2196F3" : "#BDBDBD"; horizontalAlignment: Text.AlignHCenter; MouseArea { anchors.fill: parent; cursorShape: Qt.PointingHandCursor; enabled: iosFilterPopup.linkageConfig.saturation.brightContrastSwitch; onClicked: { var lc = JSON.parse(JSON.stringify(iosFilterPopup.linkageConfig)); lc.saturation.brightContrastDirection *= -1; iosFilterPopup.linkageConfig = lc } } }
                    Text { Layout.preferredWidth: 20; visible: iosFilterPopup.pcFreeConfig; text: iosFilterPopup.linkageConfig.saturation.brightExposureSwitch ? "◇" : "·"; font.pixelSize: 14; color: iosFilterPopup.linkageConfig.saturation.brightExposureSwitch ? "#9C27B0" : "#BDBDBD"; horizontalAlignment: Text.AlignHCenter; MouseArea { anchors.fill: parent; cursorShape: Qt.PointingHandCursor; onClicked: { var lc = JSON.parse(JSON.stringify(iosFilterPopup.linkageConfig)); lc.saturation.brightExposureSwitch = !lc.saturation.brightExposureSwitch; iosFilterPopup.linkageConfig = lc } } }
                    Text { Layout.preferredWidth: 20; visible: iosFilterPopup.pcFreeConfig; text: iosFilterPopup.linkageConfig.saturation.brightExposureDirection === -1 ? "←" : "→"; font.pixelSize: 16; font.bold: true; color: iosFilterPopup.linkageConfig.saturation.brightExposureSwitch ? "#9C27B0" : "#BDBDBD"; horizontalAlignment: Text.AlignHCenter; MouseArea { anchors.fill: parent; cursorShape: Qt.PointingHandCursor; enabled: iosFilterPopup.linkageConfig.saturation.brightExposureSwitch; onClicked: { var lc = JSON.parse(JSON.stringify(iosFilterPopup.linkageConfig)); lc.saturation.brightExposureDirection *= -1; iosFilterPopup.linkageConfig = lc } } }
                }

                // ===== 曝光度滑块 (0.6/1.10/1.6, stepSize 0.02, PC 端线性倍数, 发送 log2) =====
                RowLayout {
                    Layout.fillWidth: true
                    spacing: 8
                    Text { Layout.preferredWidth: 28; text: iosFilterPopup.linkageConfig.exposure.groupEnabled ? "●" : "○"; font.pixelSize: 22; color: iosFilterPopup.linkageConfig.exposure.groupEnabled ? "#4DB6AC" : "#BDBDBD"; horizontalAlignment: Text.AlignHCenter; MouseArea { anchors.fill: parent; cursorShape: Qt.PointingHandCursor; onClicked: { var lc = JSON.parse(JSON.stringify(iosFilterPopup.linkageConfig)); lc.exposure.groupEnabled = !lc.exposure.groupEnabled; iosFilterPopup.linkageConfig = lc } } }
                    Text { Layout.preferredWidth: 30; visible: iosFilterPopup.pcFreeConfig; text: iosFilterPopup.linkageConfig.exposure.groupId > 0 ? I18n.t("flt.group_prefix") + iosFilterPopup.linkageConfig.exposure.groupId : "—"; font.family: "PingFang HK"; font.pixelSize: 11; color: iosFilterPopup.linkageConfig.exposure.groupId > 0 ? "#4DB6AC" : "#BDBDBD"; horizontalAlignment: Text.AlignHCenter; MouseArea { anchors.fill: parent; cursorShape: Qt.PointingHandCursor; onClicked: { iosFilterPopup.editingGroupParam = "exposure"; iosFilterPopup.groupIdInput = iosFilterPopup.linkageConfig.exposure.groupId; groupIdDialog.open() } } }
                    Text { Layout.preferredWidth: 20; visible: iosFilterPopup.pcFreeConfig; text: iosFilterPopup.linkageConfig.exposure.groupDirection === -1 ? "←" : "→"; font.pixelSize: 16; font.bold: true; color: iosFilterPopup.linkageConfig.exposure.groupId > 0 ? "#4DB6AC" : "#BDBDBD"; horizontalAlignment: Text.AlignHCenter; MouseArea { anchors.fill: parent; cursorShape: Qt.PointingHandCursor; enabled: iosFilterPopup.linkageConfig.exposure.groupId > 0; onClicked: { var lc = JSON.parse(JSON.stringify(iosFilterPopup.linkageConfig)); lc.exposure.groupDirection *= -1; iosFilterPopup.linkageConfig = lc } } }
                    Text { text: I18n.t("cam.exposure"); font.family: "PingFang HK"; font.pixelSize: 20; font.bold: true; color: "#E53935"; Layout.preferredWidth: 70 }
                    Slider {
                        id: ifExposureSlider
                        Layout.fillWidth: true
                        from: iosFilterPopup.exposureFrom; to: iosFilterPopup.exposureTo; stepSize: iosFilterPopup.exposureStep
                        value: iosFilterPopup.fExposure
                        onMoved: {
                            var delta = value - iosFilterPopup.prevExposure
                            iosFilterPopup.prevExposure = value
                            iosFilterPopup.fExposure = value
                            iosFilterPopup.pushParam("exposure", Math.log2(value))
                            iosFilterPopup.applyLinkedDelta("exposure", delta)
                        }
                        onPressedChanged: if (!pressed) iosFilterPopup.pushParam("exposure", Math.log2(value))
                        background: Rectangle {
                            x: ifExposureSlider.leftPadding
                            y: ifExposureSlider.topPadding + ifExposureSlider.availableHeight / 2 - height / 2
                            implicitWidth: 200; implicitHeight: 4
                            width: ifExposureSlider.availableWidth; height: 4
                            radius: 999; color: "#C8E6C9"
                            Rectangle {
                                width: ifExposureSlider.visualPosition * parent.width
                                height: parent.height; radius: 999; color: "#4DB6AC"
                            }
                        }
                        handle: Rectangle {
                            x: ifExposureSlider.leftPadding + ifExposureSlider.visualPosition * (ifExposureSlider.availableWidth - width)
                            y: ifExposureSlider.topPadding + ifExposureSlider.availableHeight / 2 - height / 2
                            implicitWidth: 14; implicitHeight: 14
                            width: 14; height: 14; radius: 7; color: "#4DB6AC"
                        }
                        WheelHandler {
                            onWheel: function(event) {
                                if (event.angleDelta.y === 0) return
                                var dir = event.angleDelta.y > 0 ? 1 : -1
                                var nv = iosFilterPopup.clampVal(ifExposureSlider.value + dir * ifExposureSlider.stepSize, ifExposureSlider.from, ifExposureSlider.to)
                                var delta = nv - iosFilterPopup.prevExposure
                                ifExposureSlider.value = nv
                                iosFilterPopup.prevExposure = nv
                                iosFilterPopup.fExposure = nv
                                iosFilterPopup.pushParam("exposure", Math.log2(nv))
                                iosFilterPopup.applyLinkedDelta("exposure", delta)
                            }
                        }
                    }
                    Text { text: iosFilterPopup.fExposure.toFixed(2); font.family: "PingFang HK"; font.pixelSize: 16; color: "#263238"; Layout.preferredWidth: 50 }
                    Text { Layout.preferredWidth: 20; visible: iosFilterPopup.pcFreeConfig; text: iosFilterPopup.linkageConfig.exposure.brightSwitch ? "☀" : "·"; font.pixelSize: 14; color: iosFilterPopup.linkageConfig.exposure.brightSwitch ? "#FF9800" : "#BDBDBD"; horizontalAlignment: Text.AlignHCenter; MouseArea { anchors.fill: parent; cursorShape: Qt.PointingHandCursor; onClicked: { var lc = JSON.parse(JSON.stringify(iosFilterPopup.linkageConfig)); lc.exposure.brightSwitch = !lc.exposure.brightSwitch; iosFilterPopup.linkageConfig = lc } } }
                    Text { Layout.preferredWidth: 20; visible: iosFilterPopup.pcFreeConfig; text: iosFilterPopup.linkageConfig.exposure.brightDirection === -1 ? "←" : "→"; font.pixelSize: 16; font.bold: true; color: iosFilterPopup.linkageConfig.exposure.brightSwitch ? "#FF9800" : "#BDBDBD"; horizontalAlignment: Text.AlignHCenter; MouseArea { anchors.fill: parent; cursorShape: Qt.PointingHandCursor; enabled: iosFilterPopup.linkageConfig.exposure.brightSwitch; onClicked: { var lc = JSON.parse(JSON.stringify(iosFilterPopup.linkageConfig)); lc.exposure.brightDirection *= -1; iosFilterPopup.linkageConfig = lc } } }
                    Text { Layout.preferredWidth: 20; visible: iosFilterPopup.pcFreeConfig; text: iosFilterPopup.linkageConfig.exposure.brightContrastSwitch ? "◆" : "·"; font.pixelSize: 14; color: iosFilterPopup.linkageConfig.exposure.brightContrastSwitch ? "#2196F3" : "#BDBDBD"; horizontalAlignment: Text.AlignHCenter; MouseArea { anchors.fill: parent; cursorShape: Qt.PointingHandCursor; onClicked: { var lc = JSON.parse(JSON.stringify(iosFilterPopup.linkageConfig)); lc.exposure.brightContrastSwitch = !lc.exposure.brightContrastSwitch; iosFilterPopup.linkageConfig = lc } } }
                    Text { Layout.preferredWidth: 20; visible: iosFilterPopup.pcFreeConfig; text: iosFilterPopup.linkageConfig.exposure.brightContrastDirection === -1 ? "←" : "→"; font.pixelSize: 16; font.bold: true; color: iosFilterPopup.linkageConfig.exposure.brightContrastSwitch ? "#2196F3" : "#BDBDBD"; horizontalAlignment: Text.AlignHCenter; MouseArea { anchors.fill: parent; cursorShape: Qt.PointingHandCursor; enabled: iosFilterPopup.linkageConfig.exposure.brightContrastSwitch; onClicked: { var lc = JSON.parse(JSON.stringify(iosFilterPopup.linkageConfig)); lc.exposure.brightContrastDirection *= -1; iosFilterPopup.linkageConfig = lc } } }
                    Text { Layout.preferredWidth: 20; visible: iosFilterPopup.pcFreeConfig; text: iosFilterPopup.linkageConfig.exposure.brightExposureSwitch ? "◇" : "·"; font.pixelSize: 14; color: iosFilterPopup.linkageConfig.exposure.brightExposureSwitch ? "#9C27B0" : "#BDBDBD"; horizontalAlignment: Text.AlignHCenter; MouseArea { anchors.fill: parent; cursorShape: Qt.PointingHandCursor; onClicked: { var lc = JSON.parse(JSON.stringify(iosFilterPopup.linkageConfig)); lc.exposure.brightExposureSwitch = !lc.exposure.brightExposureSwitch; iosFilterPopup.linkageConfig = lc } } }
                    Text { Layout.preferredWidth: 20; visible: iosFilterPopup.pcFreeConfig; text: iosFilterPopup.linkageConfig.exposure.brightExposureDirection === -1 ? "←" : "→"; font.pixelSize: 16; font.bold: true; color: iosFilterPopup.linkageConfig.exposure.brightExposureSwitch ? "#9C27B0" : "#BDBDBD"; horizontalAlignment: Text.AlignHCenter; MouseArea { anchors.fill: parent; cursorShape: Qt.PointingHandCursor; enabled: iosFilterPopup.linkageConfig.exposure.brightExposureSwitch; onClicked: { var lc = JSON.parse(JSON.stringify(iosFilterPopup.linkageConfig)); lc.exposure.brightExposureDirection *= -1; iosFilterPopup.linkageConfig = lc } } }
                }

                Rectangle {
                    visible: false
                    Layout.fillWidth: true
                    Layout.preferredHeight: 1
                    color: "#E0E0E0"
                }

                Text {
                    visible: false
                    Layout.fillWidth: true
                    horizontalAlignment: Text.AlignHCenter
                    text: I18n.t("flt.yql_extra")
                    font.family: "PingFang HK"
                    font.pixelSize: 12
                    color: "#90A4AE"
                }

                // ===== 色调(H) — iOS 无 STOMP =====
                RowLayout {
                    visible: false
                    Layout.fillWidth: true
                    spacing: 8
                    Item { Layout.preferredWidth: 28; Layout.preferredHeight: 28 }
                    Text { text: I18n.t("cam.hue_h"); font.family: "PingFang HK"; font.pixelSize: 16; font.bold: true; color: "#90A4AE"; Layout.preferredWidth: 70 }
                    Text { text: I18n.t("flt.cannot_adjust"); font.family: "PingFang HK"; font.pixelSize: 14; color: "#90A4AE"; Layout.fillWidth: true }
                    Text { text: "—"; font.family: "PingFang HK"; font.pixelSize: 16; color: "#90A4AE"; Layout.preferredWidth: 50 }
                }

                // ===== 边缘锐化（原「清晰度(P)」，改名免得和码流「清晰度」撞名）=====
                //   SRT直推手机默认值来自总后台「SRT管理→参数设置」边缘锐化，手机回报实际值后这里跟着摆
                //   iOS：连续软件锐化；Android / Android-srt：相机硬件边缘增强三档（<0.1 关 / <0.5 标准 / 其余 强）
                RowLayout {
                    Layout.fillWidth: true
                    spacing: 8
                    Text { Layout.preferredWidth: 28; text: iosFilterPopup.linkageConfig.sharpness.groupEnabled ? "●" : "○"; font.pixelSize: 22; color: iosFilterPopup.linkageConfig.sharpness.groupEnabled ? "#4DB6AC" : "#BDBDBD"; horizontalAlignment: Text.AlignHCenter; MouseArea { anchors.fill: parent; cursorShape: Qt.PointingHandCursor; onClicked: { var lc = JSON.parse(JSON.stringify(iosFilterPopup.linkageConfig)); lc.sharpness.groupEnabled = !lc.sharpness.groupEnabled; iosFilterPopup.linkageConfig = lc } } }
                    Text { Layout.preferredWidth: 30; visible: iosFilterPopup.pcFreeConfig; text: iosFilterPopup.linkageConfig.sharpness.groupId > 0 ? I18n.t("flt.group_prefix") + iosFilterPopup.linkageConfig.sharpness.groupId : "—"; font.family: "PingFang HK"; font.pixelSize: 11; color: iosFilterPopup.linkageConfig.sharpness.groupId > 0 ? "#4DB6AC" : "#BDBDBD"; horizontalAlignment: Text.AlignHCenter; MouseArea { anchors.fill: parent; cursorShape: Qt.PointingHandCursor; onClicked: { iosFilterPopup.editingGroupParam = "sharpness"; iosFilterPopup.groupIdInput = iosFilterPopup.linkageConfig.sharpness.groupId; groupIdDialog.open() } } }
                    Text { Layout.preferredWidth: 20; visible: iosFilterPopup.pcFreeConfig; text: iosFilterPopup.linkageConfig.sharpness.groupDirection === -1 ? "←" : "→"; font.pixelSize: 16; font.bold: true; color: iosFilterPopup.linkageConfig.sharpness.groupId > 0 ? "#4DB6AC" : "#BDBDBD"; horizontalAlignment: Text.AlignHCenter; MouseArea { anchors.fill: parent; cursorShape: Qt.PointingHandCursor; enabled: iosFilterPopup.linkageConfig.sharpness.groupId > 0; onClicked: { var lc = JSON.parse(JSON.stringify(iosFilterPopup.linkageConfig)); lc.sharpness.groupDirection *= -1; iosFilterPopup.linkageConfig = lc } } }
                    Text { text: I18n.t("cam.sharpness_p"); font.family: "PingFang HK"; font.pixelSize: 16; font.bold: true; color: "#E53935"; Layout.preferredWidth: 130 }
                    Slider {
                        id: ifSharpnessSlider
                        Layout.fillWidth: true
                        from: iosFilterPopup.sharpnessFrom; to: iosFilterPopup.sharpnessTo; stepSize: iosFilterPopup.sharpnessStep
                        value: iosFilterPopup.fSharpness
                        onMoved: {
                            var delta = value - iosFilterPopup.prevSharpness
                            iosFilterPopup.prevSharpness = value
                            iosFilterPopup.fSharpness = value
                            iosFilterPopup.pushParam("sharpness", value)
                            iosFilterPopup.applyLinkedDelta("sharpness", delta)
                        }
                        onPressedChanged: if (!pressed) iosFilterPopup.pushParam("sharpness", value)
                        background: Rectangle {
                            x: ifSharpnessSlider.leftPadding
                            y: ifSharpnessSlider.topPadding + ifSharpnessSlider.availableHeight / 2 - height / 2
                            implicitWidth: 200; implicitHeight: 4
                            width: ifSharpnessSlider.availableWidth; height: 4
                            radius: 999; color: "#C8E6C9"
                            Rectangle {
                                width: ifSharpnessSlider.visualPosition * parent.width
                                height: parent.height; radius: 999; color: "#4DB6AC"
                            }
                        }
                        handle: Rectangle {
                            x: ifSharpnessSlider.leftPadding + ifSharpnessSlider.visualPosition * (ifSharpnessSlider.availableWidth - width)
                            y: ifSharpnessSlider.topPadding + ifSharpnessSlider.availableHeight / 2 - height / 2
                            implicitWidth: 14; implicitHeight: 14
                            width: 14; height: 14; radius: 7; color: "#4DB6AC"
                        }
                        WheelHandler {
                            onWheel: function(event) {
                                if (event.angleDelta.y === 0) return
                                var dir = event.angleDelta.y > 0 ? 1 : -1
                                var nv = iosFilterPopup.clampVal(ifSharpnessSlider.value + dir * ifSharpnessSlider.stepSize, ifSharpnessSlider.from, ifSharpnessSlider.to)
                                var delta = nv - iosFilterPopup.prevSharpness
                                ifSharpnessSlider.value = nv
                                iosFilterPopup.prevSharpness = nv
                                iosFilterPopup.fSharpness = nv
                                iosFilterPopup.pushParam("sharpness", nv)
                                iosFilterPopup.applyLinkedDelta("sharpness", delta)
                            }
                        }
                    }
                    Text { text: iosFilterPopup.fSharpness.toFixed(2); font.family: "PingFang HK"; font.pixelSize: 16; color: "#263238"; Layout.preferredWidth: 50 }
                    Text { Layout.preferredWidth: 20; visible: iosFilterPopup.pcFreeConfig; text: iosFilterPopup.linkageConfig.sharpness.brightSwitch ? "☀" : "·"; font.pixelSize: 14; color: iosFilterPopup.linkageConfig.sharpness.brightSwitch ? "#FF9800" : "#BDBDBD"; horizontalAlignment: Text.AlignHCenter; MouseArea { anchors.fill: parent; cursorShape: Qt.PointingHandCursor; onClicked: { var lc = JSON.parse(JSON.stringify(iosFilterPopup.linkageConfig)); lc.sharpness.brightSwitch = !lc.sharpness.brightSwitch; iosFilterPopup.linkageConfig = lc } } }
                    Text { Layout.preferredWidth: 20; visible: iosFilterPopup.pcFreeConfig; text: iosFilterPopup.linkageConfig.sharpness.brightDirection === -1 ? "←" : "→"; font.pixelSize: 16; font.bold: true; color: iosFilterPopup.linkageConfig.sharpness.brightSwitch ? "#FF9800" : "#BDBDBD"; horizontalAlignment: Text.AlignHCenter; MouseArea { anchors.fill: parent; cursorShape: Qt.PointingHandCursor; enabled: iosFilterPopup.linkageConfig.sharpness.brightSwitch; onClicked: { var lc = JSON.parse(JSON.stringify(iosFilterPopup.linkageConfig)); lc.sharpness.brightDirection *= -1; iosFilterPopup.linkageConfig = lc } } }
                    Text { Layout.preferredWidth: 20; visible: iosFilterPopup.pcFreeConfig; text: iosFilterPopup.linkageConfig.sharpness.brightContrastSwitch ? "◆" : "·"; font.pixelSize: 14; color: iosFilterPopup.linkageConfig.sharpness.brightContrastSwitch ? "#2196F3" : "#BDBDBD"; horizontalAlignment: Text.AlignHCenter; MouseArea { anchors.fill: parent; cursorShape: Qt.PointingHandCursor; onClicked: { var lc = JSON.parse(JSON.stringify(iosFilterPopup.linkageConfig)); lc.sharpness.brightContrastSwitch = !lc.sharpness.brightContrastSwitch; iosFilterPopup.linkageConfig = lc } } }
                    Text { Layout.preferredWidth: 20; visible: iosFilterPopup.pcFreeConfig; text: iosFilterPopup.linkageConfig.sharpness.brightContrastDirection === -1 ? "←" : "→"; font.pixelSize: 16; font.bold: true; color: iosFilterPopup.linkageConfig.sharpness.brightContrastSwitch ? "#2196F3" : "#BDBDBD"; horizontalAlignment: Text.AlignHCenter; MouseArea { anchors.fill: parent; cursorShape: Qt.PointingHandCursor; enabled: iosFilterPopup.linkageConfig.sharpness.brightContrastSwitch; onClicked: { var lc = JSON.parse(JSON.stringify(iosFilterPopup.linkageConfig)); lc.sharpness.brightContrastDirection *= -1; iosFilterPopup.linkageConfig = lc } } }
                    Text { Layout.preferredWidth: 20; visible: iosFilterPopup.pcFreeConfig; text: iosFilterPopup.linkageConfig.sharpness.brightExposureSwitch ? "◇" : "·"; font.pixelSize: 14; color: iosFilterPopup.linkageConfig.sharpness.brightExposureSwitch ? "#9C27B0" : "#BDBDBD"; horizontalAlignment: Text.AlignHCenter; MouseArea { anchors.fill: parent; cursorShape: Qt.PointingHandCursor; onClicked: { var lc = JSON.parse(JSON.stringify(iosFilterPopup.linkageConfig)); lc.sharpness.brightExposureSwitch = !lc.sharpness.brightExposureSwitch; iosFilterPopup.linkageConfig = lc } } }
                    Text { Layout.preferredWidth: 20; visible: iosFilterPopup.pcFreeConfig; text: iosFilterPopup.linkageConfig.sharpness.brightExposureDirection === -1 ? "←" : "→"; font.pixelSize: 16; font.bold: true; color: iosFilterPopup.linkageConfig.sharpness.brightExposureSwitch ? "#9C27B0" : "#BDBDBD"; horizontalAlignment: Text.AlignHCenter; MouseArea { anchors.fill: parent; cursorShape: Qt.PointingHandCursor; enabled: iosFilterPopup.linkageConfig.sharpness.brightExposureSwitch; onClicked: { var lc = JSON.parse(JSON.stringify(iosFilterPopup.linkageConfig)); lc.sharpness.brightExposureDirection *= -1; iosFilterPopup.linkageConfig = lc } } }
                }

                // ===== 色度(C)（滤镜）— 黄色拉白, 保留红色, 与亮度一致参与联动 =====
                RowLayout {
                    visible: false  // 玉麟麟扩展参数隐藏
                    Layout.fillWidth: true
                    spacing: 8
                    Text { Layout.preferredWidth: 28; text: iosFilterPopup.linkageConfig.chroma.groupEnabled ? "●" : "○"; font.pixelSize: 22; color: iosFilterPopup.linkageConfig.chroma.groupEnabled ? "#4DB6AC" : "#BDBDBD"; horizontalAlignment: Text.AlignHCenter; MouseArea { anchors.fill: parent; cursorShape: Qt.PointingHandCursor; onClicked: { var lc = JSON.parse(JSON.stringify(iosFilterPopup.linkageConfig)); lc.chroma.groupEnabled = !lc.chroma.groupEnabled; iosFilterPopup.linkageConfig = lc } } }
                    Text { Layout.preferredWidth: 30; visible: iosFilterPopup.pcFreeConfig; text: iosFilterPopup.linkageConfig.chroma.groupId > 0 ? I18n.t("flt.group_prefix") + iosFilterPopup.linkageConfig.chroma.groupId : "—"; font.family: "PingFang HK"; font.pixelSize: 11; color: iosFilterPopup.linkageConfig.chroma.groupId > 0 ? "#4DB6AC" : "#BDBDBD"; horizontalAlignment: Text.AlignHCenter; MouseArea { anchors.fill: parent; cursorShape: Qt.PointingHandCursor; onClicked: { iosFilterPopup.editingGroupParam = "chroma"; iosFilterPopup.groupIdInput = iosFilterPopup.linkageConfig.chroma.groupId; groupIdDialog.open() } } }
                    Text { Layout.preferredWidth: 20; visible: iosFilterPopup.pcFreeConfig; text: iosFilterPopup.linkageConfig.chroma.groupDirection === -1 ? "←" : "→"; font.pixelSize: 16; font.bold: true; color: iosFilterPopup.linkageConfig.chroma.groupId > 0 ? "#4DB6AC" : "#BDBDBD"; horizontalAlignment: Text.AlignHCenter; MouseArea { anchors.fill: parent; cursorShape: Qt.PointingHandCursor; enabled: iosFilterPopup.linkageConfig.chroma.groupId > 0; onClicked: { var lc = JSON.parse(JSON.stringify(iosFilterPopup.linkageConfig)); lc.chroma.groupDirection *= -1; iosFilterPopup.linkageConfig = lc } } }
                    Text { text: I18n.t("flt.chroma_c"); font.family: "PingFang HK"; font.pixelSize: 16; font.bold: true; color: "#E53935"; Layout.preferredWidth: 130 }
                    Slider {
                        id: ifChromaSlider
                        Layout.fillWidth: true
                        from: iosFilterPopup.chromaFrom; to: iosFilterPopup.chromaTo; stepSize: iosFilterPopup.chromaStep
                        value: iosFilterPopup.fChroma
                        onMoved: {
                            var delta = value - iosFilterPopup.prevChroma
                            iosFilterPopup.prevChroma = value
                            iosFilterPopup.fChroma = value
                            iosFilterPopup.pushParam("chroma", value)
                            iosFilterPopup.applyLinkedDelta("chroma", delta)
                        }
                        onPressedChanged: if (!pressed) iosFilterPopup.pushParam("chroma", value)
                        background: Rectangle {
                            x: ifChromaSlider.leftPadding
                            y: ifChromaSlider.topPadding + ifChromaSlider.availableHeight / 2 - height / 2
                            implicitWidth: 200; implicitHeight: 4
                            width: ifChromaSlider.availableWidth; height: 4
                            radius: 999; color: "#C8E6C9"
                            Rectangle {
                                width: ifChromaSlider.visualPosition * parent.width
                                height: parent.height; radius: 999; color: "#4DB6AC"
                            }
                        }
                        handle: Rectangle {
                            x: ifChromaSlider.leftPadding + ifChromaSlider.visualPosition * (ifChromaSlider.availableWidth - width)
                            y: ifChromaSlider.topPadding + ifChromaSlider.availableHeight / 2 - height / 2
                            implicitWidth: 14; implicitHeight: 14
                            width: 14; height: 14; radius: 7; color: "#4DB6AC"
                        }
                        WheelHandler {
                            onWheel: function(event) {
                                if (event.angleDelta.y === 0) return
                                var dir = event.angleDelta.y > 0 ? 1 : -1
                                var nv = iosFilterPopup.clampVal(ifChromaSlider.value + dir * ifChromaSlider.stepSize, ifChromaSlider.from, ifChromaSlider.to)
                                var delta = nv - iosFilterPopup.prevChroma
                                ifChromaSlider.value = nv
                                iosFilterPopup.prevChroma = nv
                                iosFilterPopup.fChroma = nv
                                iosFilterPopup.pushParam("chroma", nv)
                                iosFilterPopup.applyLinkedDelta("chroma", delta)
                            }
                        }
                    }
                    Text { text: iosFilterPopup.fChroma.toFixed(2); font.family: "PingFang HK"; font.pixelSize: 16; color: "#263238"; Layout.preferredWidth: 50 }
                    Text { Layout.preferredWidth: 20; visible: iosFilterPopup.pcFreeConfig; text: iosFilterPopup.linkageConfig.chroma.brightSwitch ? "☀" : "·"; font.pixelSize: 14; color: iosFilterPopup.linkageConfig.chroma.brightSwitch ? "#FF9800" : "#BDBDBD"; horizontalAlignment: Text.AlignHCenter; MouseArea { anchors.fill: parent; cursorShape: Qt.PointingHandCursor; onClicked: { var lc = JSON.parse(JSON.stringify(iosFilterPopup.linkageConfig)); lc.chroma.brightSwitch = !lc.chroma.brightSwitch; iosFilterPopup.linkageConfig = lc } } }
                    Text { Layout.preferredWidth: 20; visible: iosFilterPopup.pcFreeConfig; text: iosFilterPopup.linkageConfig.chroma.brightDirection === -1 ? "←" : "→"; font.pixelSize: 16; font.bold: true; color: iosFilterPopup.linkageConfig.chroma.brightSwitch ? "#FF9800" : "#BDBDBD"; horizontalAlignment: Text.AlignHCenter; MouseArea { anchors.fill: parent; cursorShape: Qt.PointingHandCursor; enabled: iosFilterPopup.linkageConfig.chroma.brightSwitch; onClicked: { var lc = JSON.parse(JSON.stringify(iosFilterPopup.linkageConfig)); lc.chroma.brightDirection *= -1; iosFilterPopup.linkageConfig = lc } } }
                    Text { Layout.preferredWidth: 20; visible: iosFilterPopup.pcFreeConfig; text: iosFilterPopup.linkageConfig.chroma.brightContrastSwitch ? "◆" : "·"; font.pixelSize: 14; color: iosFilterPopup.linkageConfig.chroma.brightContrastSwitch ? "#2196F3" : "#BDBDBD"; horizontalAlignment: Text.AlignHCenter; MouseArea { anchors.fill: parent; cursorShape: Qt.PointingHandCursor; onClicked: { var lc = JSON.parse(JSON.stringify(iosFilterPopup.linkageConfig)); lc.chroma.brightContrastSwitch = !lc.chroma.brightContrastSwitch; iosFilterPopup.linkageConfig = lc } } }
                    Text { Layout.preferredWidth: 20; visible: iosFilterPopup.pcFreeConfig; text: iosFilterPopup.linkageConfig.chroma.brightContrastDirection === -1 ? "←" : "→"; font.pixelSize: 16; font.bold: true; color: iosFilterPopup.linkageConfig.chroma.brightContrastSwitch ? "#2196F3" : "#BDBDBD"; horizontalAlignment: Text.AlignHCenter; MouseArea { anchors.fill: parent; cursorShape: Qt.PointingHandCursor; enabled: iosFilterPopup.linkageConfig.chroma.brightContrastSwitch; onClicked: { var lc = JSON.parse(JSON.stringify(iosFilterPopup.linkageConfig)); lc.chroma.brightContrastDirection *= -1; iosFilterPopup.linkageConfig = lc } } }
                    Text { Layout.preferredWidth: 20; visible: iosFilterPopup.pcFreeConfig; text: iosFilterPopup.linkageConfig.chroma.brightExposureSwitch ? "◇" : "·"; font.pixelSize: 14; color: iosFilterPopup.linkageConfig.chroma.brightExposureSwitch ? "#9C27B0" : "#BDBDBD"; horizontalAlignment: Text.AlignHCenter; MouseArea { anchors.fill: parent; cursorShape: Qt.PointingHandCursor; onClicked: { var lc = JSON.parse(JSON.stringify(iosFilterPopup.linkageConfig)); lc.chroma.brightExposureSwitch = !lc.chroma.brightExposureSwitch; iosFilterPopup.linkageConfig = lc } } }
                    Text { Layout.preferredWidth: 20; visible: iosFilterPopup.pcFreeConfig; text: iosFilterPopup.linkageConfig.chroma.brightExposureDirection === -1 ? "←" : "→"; font.pixelSize: 16; font.bold: true; color: iosFilterPopup.linkageConfig.chroma.brightExposureSwitch ? "#9C27B0" : "#BDBDBD"; horizontalAlignment: Text.AlignHCenter; MouseArea { anchors.fill: parent; cursorShape: Qt.PointingHandCursor; enabled: iosFilterPopup.linkageConfig.chroma.brightExposureSwitch; onClicked: { var lc = JSON.parse(JSON.stringify(iosFilterPopup.linkageConfig)); lc.chroma.brightExposureDirection *= -1; iosFilterPopup.linkageConfig = lc } } }
                }

                // ===== 白平衡(WD) — iOS 无 STOMP =====
                RowLayout {
                    visible: false
                    Layout.fillWidth: true
                    spacing: 8
                    Item { Layout.preferredWidth: 28; Layout.preferredHeight: 28 }
                    Text { text: I18n.t("flt.wb_wd"); font.family: "PingFang HK"; font.pixelSize: 16; font.bold: true; color: "#90A4AE"; Layout.preferredWidth: 90 }
                    Text { text: I18n.t("flt.cannot_adjust"); font.family: "PingFang HK"; font.pixelSize: 14; color: "#90A4AE"; Layout.fillWidth: true }
                    Text { text: "—"; font.family: "PingFang HK"; font.pixelSize: 16; color: "#90A4AE"; Layout.preferredWidth: 50 }
                }

                // ===== 逆光对比(B)（滤镜） =====
                RowLayout {
                    visible: false  // 玉麟麟扩展参数隐藏
                    Layout.fillWidth: true
                    spacing: 8
                    Text { Layout.preferredWidth: 28; text: iosFilterPopup.linkageConfig.highlightLift.groupEnabled ? "●" : "○"; font.pixelSize: 22; color: iosFilterPopup.linkageConfig.highlightLift.groupEnabled ? "#4DB6AC" : "#BDBDBD"; horizontalAlignment: Text.AlignHCenter; MouseArea { anchors.fill: parent; cursorShape: Qt.PointingHandCursor; onClicked: { var lc = JSON.parse(JSON.stringify(iosFilterPopup.linkageConfig)); lc.highlightLift.groupEnabled = !lc.highlightLift.groupEnabled; iosFilterPopup.linkageConfig = lc } } }
                    Text { Layout.preferredWidth: 30; visible: iosFilterPopup.pcFreeConfig; text: iosFilterPopup.linkageConfig.highlightLift.groupId > 0 ? I18n.t("flt.group_prefix") + iosFilterPopup.linkageConfig.highlightLift.groupId : "—"; font.family: "PingFang HK"; font.pixelSize: 11; color: iosFilterPopup.linkageConfig.highlightLift.groupId > 0 ? "#4DB6AC" : "#BDBDBD"; horizontalAlignment: Text.AlignHCenter; MouseArea { anchors.fill: parent; cursorShape: Qt.PointingHandCursor; onClicked: { iosFilterPopup.editingGroupParam = "highlightLift"; iosFilterPopup.groupIdInput = iosFilterPopup.linkageConfig.highlightLift.groupId; groupIdDialog.open() } } }
                    Text { Layout.preferredWidth: 20; visible: iosFilterPopup.pcFreeConfig; text: iosFilterPopup.linkageConfig.highlightLift.groupDirection === -1 ? "←" : "→"; font.pixelSize: 16; font.bold: true; color: iosFilterPopup.linkageConfig.highlightLift.groupId > 0 ? "#4DB6AC" : "#BDBDBD"; horizontalAlignment: Text.AlignHCenter; MouseArea { anchors.fill: parent; cursorShape: Qt.PointingHandCursor; enabled: iosFilterPopup.linkageConfig.highlightLift.groupId > 0; onClicked: { var lc = JSON.parse(JSON.stringify(iosFilterPopup.linkageConfig)); lc.highlightLift.groupDirection *= -1; iosFilterPopup.linkageConfig = lc } } }
                    Text { text: I18n.t("flt.backlight_b"); font.family: "PingFang HK"; font.pixelSize: 16; font.bold: true; color: "#E53935"; Layout.preferredWidth: 130 }
                    Slider {
                        id: ifHighlightLiftSlider
                        Layout.fillWidth: true
                        from: iosFilterPopup.highlightLiftFrom; to: iosFilterPopup.highlightLiftTo; stepSize: iosFilterPopup.highlightLiftStep
                        value: iosFilterPopup.fHighlightLift
                        onMoved: {
                            var delta = value - iosFilterPopup.prevHighlightLift
                            iosFilterPopup.prevHighlightLift = value
                            iosFilterPopup.fHighlightLift = value
                            iosFilterPopup.pushParam("highlightLift", value)
                            iosFilterPopup.applyLinkedDelta("highlightLift", delta)
                        }
                        onPressedChanged: if (!pressed) iosFilterPopup.pushParam("highlightLift", value)
                        background: Rectangle {
                            x: ifHighlightLiftSlider.leftPadding
                            y: ifHighlightLiftSlider.topPadding + ifHighlightLiftSlider.availableHeight / 2 - height / 2
                            implicitWidth: 200; implicitHeight: 4
                            width: ifHighlightLiftSlider.availableWidth; height: 4
                            radius: 999; color: "#C8E6C9"
                            Rectangle {
                                width: ifHighlightLiftSlider.visualPosition * parent.width
                                height: parent.height; radius: 999; color: "#4DB6AC"
                            }
                        }
                        handle: Rectangle {
                            x: ifHighlightLiftSlider.leftPadding + ifHighlightLiftSlider.visualPosition * (ifHighlightLiftSlider.availableWidth - width)
                            y: ifHighlightLiftSlider.topPadding + ifHighlightLiftSlider.availableHeight / 2 - height / 2
                            implicitWidth: 14; implicitHeight: 14
                            width: 14; height: 14; radius: 7; color: "#4DB6AC"
                        }
                        WheelHandler {
                            onWheel: function(event) {
                                if (event.angleDelta.y === 0) return
                                var dir = event.angleDelta.y > 0 ? 1 : -1
                                var nv = iosFilterPopup.clampVal(ifHighlightLiftSlider.value + dir * ifHighlightLiftSlider.stepSize, ifHighlightLiftSlider.from, ifHighlightLiftSlider.to)
                                var delta = nv - iosFilterPopup.prevHighlightLift
                                ifHighlightLiftSlider.value = nv
                                iosFilterPopup.prevHighlightLift = nv
                                iosFilterPopup.fHighlightLift = nv
                                iosFilterPopup.pushParam("highlightLift", nv)
                                iosFilterPopup.applyLinkedDelta("highlightLift", delta)
                            }
                        }
                    }
                    Text { text: iosFilterPopup.fHighlightLift.toFixed(2); font.family: "PingFang HK"; font.pixelSize: 16; color: "#263238"; Layout.preferredWidth: 50 }
                    Text { Layout.preferredWidth: 20; visible: iosFilterPopup.pcFreeConfig; text: iosFilterPopup.linkageConfig.highlightLift.brightSwitch ? "☀" : "·"; font.pixelSize: 14; color: iosFilterPopup.linkageConfig.highlightLift.brightSwitch ? "#FF9800" : "#BDBDBD"; horizontalAlignment: Text.AlignHCenter; MouseArea { anchors.fill: parent; cursorShape: Qt.PointingHandCursor; onClicked: { var lc = JSON.parse(JSON.stringify(iosFilterPopup.linkageConfig)); lc.highlightLift.brightSwitch = !lc.highlightLift.brightSwitch; iosFilterPopup.linkageConfig = lc } } }
                    Text { Layout.preferredWidth: 20; visible: iosFilterPopup.pcFreeConfig; text: iosFilterPopup.linkageConfig.highlightLift.brightDirection === -1 ? "←" : "→"; font.pixelSize: 16; font.bold: true; color: iosFilterPopup.linkageConfig.highlightLift.brightSwitch ? "#FF9800" : "#BDBDBD"; horizontalAlignment: Text.AlignHCenter; MouseArea { anchors.fill: parent; cursorShape: Qt.PointingHandCursor; enabled: iosFilterPopup.linkageConfig.highlightLift.brightSwitch; onClicked: { var lc = JSON.parse(JSON.stringify(iosFilterPopup.linkageConfig)); lc.highlightLift.brightDirection *= -1; iosFilterPopup.linkageConfig = lc } } }
                    Text { Layout.preferredWidth: 20; visible: iosFilterPopup.pcFreeConfig; text: iosFilterPopup.linkageConfig.highlightLift.brightContrastSwitch ? "◆" : "·"; font.pixelSize: 14; color: iosFilterPopup.linkageConfig.highlightLift.brightContrastSwitch ? "#2196F3" : "#BDBDBD"; horizontalAlignment: Text.AlignHCenter; MouseArea { anchors.fill: parent; cursorShape: Qt.PointingHandCursor; onClicked: { var lc = JSON.parse(JSON.stringify(iosFilterPopup.linkageConfig)); lc.highlightLift.brightContrastSwitch = !lc.highlightLift.brightContrastSwitch; iosFilterPopup.linkageConfig = lc } } }
                    Text { Layout.preferredWidth: 20; visible: iosFilterPopup.pcFreeConfig; text: iosFilterPopup.linkageConfig.highlightLift.brightContrastDirection === -1 ? "←" : "→"; font.pixelSize: 16; font.bold: true; color: iosFilterPopup.linkageConfig.highlightLift.brightContrastSwitch ? "#2196F3" : "#BDBDBD"; horizontalAlignment: Text.AlignHCenter; MouseArea { anchors.fill: parent; cursorShape: Qt.PointingHandCursor; enabled: iosFilterPopup.linkageConfig.highlightLift.brightContrastSwitch; onClicked: { var lc = JSON.parse(JSON.stringify(iosFilterPopup.linkageConfig)); lc.highlightLift.brightContrastDirection *= -1; iosFilterPopup.linkageConfig = lc } } }
                    Text { Layout.preferredWidth: 20; visible: iosFilterPopup.pcFreeConfig; text: iosFilterPopup.linkageConfig.highlightLift.brightExposureSwitch ? "◇" : "·"; font.pixelSize: 14; color: iosFilterPopup.linkageConfig.highlightLift.brightExposureSwitch ? "#9C27B0" : "#BDBDBD"; horizontalAlignment: Text.AlignHCenter; MouseArea { anchors.fill: parent; cursorShape: Qt.PointingHandCursor; onClicked: { var lc = JSON.parse(JSON.stringify(iosFilterPopup.linkageConfig)); lc.highlightLift.brightExposureSwitch = !lc.highlightLift.brightExposureSwitch; iosFilterPopup.linkageConfig = lc } } }
                    Text { Layout.preferredWidth: 20; visible: iosFilterPopup.pcFreeConfig; text: iosFilterPopup.linkageConfig.highlightLift.brightExposureDirection === -1 ? "←" : "→"; font.pixelSize: 16; font.bold: true; color: iosFilterPopup.linkageConfig.highlightLift.brightExposureSwitch ? "#9C27B0" : "#BDBDBD"; horizontalAlignment: Text.AlignHCenter; MouseArea { anchors.fill: parent; cursorShape: Qt.PointingHandCursor; enabled: iosFilterPopup.linkageConfig.highlightLift.brightExposureSwitch; onClicked: { var lc = JSON.parse(JSON.stringify(iosFilterPopup.linkageConfig)); lc.highlightLift.brightExposureDirection *= -1; iosFilterPopup.linkageConfig = lc } } }
                }

                // ===== 增益(G) — 移入滤镜联动区 =====
                RowLayout {
                    visible: false
                    Layout.fillWidth: true
                    spacing: 8
                    Text { Layout.preferredWidth: 28; text: iosFilterPopup.linkageConfig.gain.groupEnabled ? "●" : "○"; font.pixelSize: 22; color: iosFilterPopup.linkageConfig.gain.groupEnabled ? "#4DB6AC" : "#BDBDBD"; horizontalAlignment: Text.AlignHCenter; MouseArea { anchors.fill: parent; cursorShape: Qt.PointingHandCursor; onClicked: { var lc = JSON.parse(JSON.stringify(iosFilterPopup.linkageConfig)); lc.gain.groupEnabled = !lc.gain.groupEnabled; iosFilterPopup.linkageConfig = lc } } }
                    Text { Layout.preferredWidth: 30; visible: iosFilterPopup.pcFreeConfig; text: iosFilterPopup.linkageConfig.gain.groupId > 0 ? I18n.t("flt.group_prefix") + iosFilterPopup.linkageConfig.gain.groupId : "—"; font.family: "PingFang HK"; font.pixelSize: 11; color: iosFilterPopup.linkageConfig.gain.groupId > 0 ? "#4DB6AC" : "#BDBDBD"; horizontalAlignment: Text.AlignHCenter; MouseArea { anchors.fill: parent; cursorShape: Qt.PointingHandCursor; onClicked: { iosFilterPopup.editingGroupParam = "gain"; iosFilterPopup.groupIdInput = iosFilterPopup.linkageConfig.gain.groupId; groupIdDialog.open() } } }
                    Text { Layout.preferredWidth: 20; visible: iosFilterPopup.pcFreeConfig; text: iosFilterPopup.linkageConfig.gain.groupDirection === -1 ? "←" : "→"; font.pixelSize: 16; font.bold: true; color: iosFilterPopup.linkageConfig.gain.groupId > 0 ? "#4DB6AC" : "#BDBDBD"; horizontalAlignment: Text.AlignHCenter; MouseArea { anchors.fill: parent; cursorShape: Qt.PointingHandCursor; enabled: iosFilterPopup.linkageConfig.gain.groupId > 0; onClicked: { var lc = JSON.parse(JSON.stringify(iosFilterPopup.linkageConfig)); lc.gain.groupDirection *= -1; iosFilterPopup.linkageConfig = lc } } }
                    Text { text: I18n.t("flt.gain_g"); font.family: "PingFang HK"; font.pixelSize: 16; font.bold: true; color: "#E53935"; Layout.preferredWidth: 130 }
                    Slider {
                        id: ifGainSlider
                        Layout.fillWidth: true
                        from: iosFilterPopup.gainFrom; to: iosFilterPopup.gainTo; stepSize: iosFilterPopup.gainStep
                        value: iosFilterPopup.fGain
                        onMoved: {
                            var delta = value - iosFilterPopup.prevGain
                            iosFilterPopup.prevGain = value
                            iosFilterPopup.fGain = value
                            mainPage.sendTestBrightnessConfig(Math.round(value))
                            iosFilterPopup.applyLinkedDelta("gain", delta)
                        }
                        onPressedChanged: if (!pressed) mainPage.sendTestBrightnessConfig(Math.round(value))
                        background: Rectangle {
                            x: ifGainSlider.leftPadding
                            y: ifGainSlider.topPadding + ifGainSlider.availableHeight / 2 - height / 2
                            implicitWidth: 200; implicitHeight: 4
                            width: ifGainSlider.availableWidth; height: 4
                            radius: 999; color: "#C8E6C9"
                            Rectangle {
                                width: ifGainSlider.visualPosition * parent.width
                                height: parent.height; radius: 999; color: "#4DB6AC"
                            }
                        }
                        handle: Rectangle {
                            x: ifGainSlider.leftPadding + ifGainSlider.visualPosition * (ifGainSlider.availableWidth - width)
                            y: ifGainSlider.topPadding + ifGainSlider.availableHeight / 2 - height / 2
                            implicitWidth: 14; implicitHeight: 14
                            width: 14; height: 14; radius: 7; color: "#4DB6AC"
                        }
                        WheelHandler {
                            onWheel: function(event) {
                                if (event.angleDelta.y === 0) return
                                var dir = event.angleDelta.y > 0 ? 1 : -1
                                var nv = iosFilterPopup.clampVal(ifGainSlider.value + dir * ifGainSlider.stepSize, ifGainSlider.from, ifGainSlider.to)
                                var delta = nv - iosFilterPopup.prevGain
                                ifGainSlider.value = nv
                                iosFilterPopup.prevGain = nv
                                iosFilterPopup.fGain = nv
                                mainPage.sendTestBrightnessConfig(Math.round(nv))
                                iosFilterPopup.applyLinkedDelta("gain", delta)
                            }
                        }
                    }
                    Text {
                        text: iosCameraSettingsPopup.hardwareEVText()
                        font.family: "PingFang HK"; font.pixelSize: 14; color: "#263238"; Layout.preferredWidth: 50
                    }
                    Text { Layout.preferredWidth: 20; visible: iosFilterPopup.pcFreeConfig; text: iosFilterPopup.linkageConfig.gain.brightSwitch ? "☀" : "·"; font.pixelSize: 14; color: iosFilterPopup.linkageConfig.gain.brightSwitch ? "#FF9800" : "#BDBDBD"; horizontalAlignment: Text.AlignHCenter; MouseArea { anchors.fill: parent; cursorShape: Qt.PointingHandCursor; onClicked: { var lc = JSON.parse(JSON.stringify(iosFilterPopup.linkageConfig)); lc.gain.brightSwitch = !lc.gain.brightSwitch; iosFilterPopup.linkageConfig = lc } } }
                    Text { Layout.preferredWidth: 20; visible: iosFilterPopup.pcFreeConfig; text: iosFilterPopup.linkageConfig.gain.brightDirection === -1 ? "←" : "→"; font.pixelSize: 16; font.bold: true; color: iosFilterPopup.linkageConfig.gain.brightSwitch ? "#FF9800" : "#BDBDBD"; horizontalAlignment: Text.AlignHCenter; MouseArea { anchors.fill: parent; cursorShape: Qt.PointingHandCursor; enabled: iosFilterPopup.linkageConfig.gain.brightSwitch; onClicked: { var lc = JSON.parse(JSON.stringify(iosFilterPopup.linkageConfig)); lc.gain.brightDirection *= -1; iosFilterPopup.linkageConfig = lc } } }
                    Text { Layout.preferredWidth: 20; visible: iosFilterPopup.pcFreeConfig; text: iosFilterPopup.linkageConfig.gain.brightContrastSwitch ? "◆" : "·"; font.pixelSize: 14; color: iosFilterPopup.linkageConfig.gain.brightContrastSwitch ? "#2196F3" : "#BDBDBD"; horizontalAlignment: Text.AlignHCenter; MouseArea { anchors.fill: parent; cursorShape: Qt.PointingHandCursor; onClicked: { var lc = JSON.parse(JSON.stringify(iosFilterPopup.linkageConfig)); lc.gain.brightContrastSwitch = !lc.gain.brightContrastSwitch; iosFilterPopup.linkageConfig = lc } } }
                    Text { Layout.preferredWidth: 20; visible: iosFilterPopup.pcFreeConfig; text: iosFilterPopup.linkageConfig.gain.brightContrastDirection === -1 ? "←" : "→"; font.pixelSize: 16; font.bold: true; color: iosFilterPopup.linkageConfig.gain.brightContrastSwitch ? "#2196F3" : "#BDBDBD"; horizontalAlignment: Text.AlignHCenter; MouseArea { anchors.fill: parent; cursorShape: Qt.PointingHandCursor; enabled: iosFilterPopup.linkageConfig.gain.brightContrastSwitch; onClicked: { var lc = JSON.parse(JSON.stringify(iosFilterPopup.linkageConfig)); lc.gain.brightContrastDirection *= -1; iosFilterPopup.linkageConfig = lc } } }
                    Text { Layout.preferredWidth: 20; visible: iosFilterPopup.pcFreeConfig; text: iosFilterPopup.linkageConfig.gain.brightExposureSwitch ? "◇" : "·"; font.pixelSize: 14; color: iosFilterPopup.linkageConfig.gain.brightExposureSwitch ? "#9C27B0" : "#BDBDBD"; horizontalAlignment: Text.AlignHCenter; MouseArea { anchors.fill: parent; cursorShape: Qt.PointingHandCursor; onClicked: { var lc = JSON.parse(JSON.stringify(iosFilterPopup.linkageConfig)); lc.gain.brightExposureSwitch = !lc.gain.brightExposureSwitch; iosFilterPopup.linkageConfig = lc } } }
                    Text { Layout.preferredWidth: 20; visible: iosFilterPopup.pcFreeConfig; text: iosFilterPopup.linkageConfig.gain.brightExposureDirection === -1 ? "←" : "→"; font.pixelSize: 16; font.bold: true; color: iosFilterPopup.linkageConfig.gain.brightExposureSwitch ? "#9C27B0" : "#BDBDBD"; horizontalAlignment: Text.AlignHCenter; MouseArea { anchors.fill: parent; cursorShape: Qt.PointingHandCursor; enabled: iosFilterPopup.linkageConfig.gain.brightExposureSwitch; onClicked: { var lc = JSON.parse(JSON.stringify(iosFilterPopup.linkageConfig)); lc.gain.brightExposureDirection *= -1; iosFilterPopup.linkageConfig = lc } } }
                }

                Rectangle {
                    visible: false
                    Layout.fillWidth: true
                    Layout.preferredHeight: 1
                    color: "#E0E0E0"
                }

                Text {
                    Layout.fillWidth: true
                    horizontalAlignment: Text.AlignHCenter
                    text: I18n.t("flt.hw_params_desc")
                    font.family: "PingFang HK"
                    font.pixelSize: 12
                    font.bold: true
                    color: "#546E7A"
                    visible: false
                }

                // ===== 白平衡(WB)：色温 2000K-8000K =====
                RowLayout {
                    visible: false
                    Layout.fillWidth: true
                    spacing: 8
                    Item { Layout.preferredWidth: 28; Layout.preferredHeight: 28 }
                    Text { text: I18n.t("flt.wb"); font.family: "PingFang HK"; font.pixelSize: 16; font.bold: true; color: "#263238"; Layout.preferredWidth: 72 }
                    Slider {
                        id: ifFilterWhiteBalanceSlider
                        Layout.fillWidth: true
                        from: 0
                        to: 100
                        stepSize: 1
                        value: iosCameraSettingsPopup.hardwareWhiteBalance
                        onMoved: mainPage.sendWhiteBalanceConfig(value)
                        onPressedChanged: if (!pressed) mainPage.sendWhiteBalanceConfig(value)
                        background: Rectangle {
                            x: ifFilterWhiteBalanceSlider.leftPadding
                            y: ifFilterWhiteBalanceSlider.topPadding + ifFilterWhiteBalanceSlider.availableHeight / 2 - height / 2
                            implicitWidth: 200; implicitHeight: 4
                            width: ifFilterWhiteBalanceSlider.availableWidth; height: 4
                            radius: 999; color: "#C8E6C9"
                            Rectangle {
                                width: ifFilterWhiteBalanceSlider.visualPosition * parent.width
                                height: parent.height; radius: 999; color: "#FF8A65"
                            }
                        }
                        handle: Rectangle {
                            x: ifFilterWhiteBalanceSlider.leftPadding + ifFilterWhiteBalanceSlider.visualPosition * (ifFilterWhiteBalanceSlider.availableWidth - width)
                            y: ifFilterWhiteBalanceSlider.topPadding + ifFilterWhiteBalanceSlider.availableHeight / 2 - height / 2
                            implicitWidth: 14; implicitHeight: 14
                            width: 14; height: 14; radius: 7; color: "#FF8A65"
                        }
                        WheelHandler {
                            onWheel: function(event) {
                                if (event.angleDelta.y === 0) return
                                var dir = event.angleDelta.y > 0 ? 1 : -1
                                var nv = Math.max(0, Math.min(100, ifFilterWhiteBalanceSlider.value + dir))
                                ifFilterWhiteBalanceSlider.value = nv
                                mainPage.sendWhiteBalanceConfig(nv)
                            }
                        }
                    }
                    Text {
                        text: iosCameraSettingsPopup.whiteBalanceText()
                        font.family: "PingFang HK"
                        font.pixelSize: 14
                        color: "#263238"
                        Layout.preferredWidth: 50
                    }
                    Rectangle {
                        width: 40; height: 22; radius: 4
                        color: applyWBMouseArea.containsMouse ? "#1565C0" : "#1976D2"
                        Text {
                            anchors.centerIn: parent
                            text: I18n.t("flt.apply")
                            font.family: "PingFang HK"
                            font.pixelSize: 12
                            font.bold: true
                            color: "#FFFFFF"
                        }
                        MouseArea {
                            id: applyWBMouseArea
                            anchors.fill: parent
                            cursorShape: Qt.PointingHandCursor
                            hoverEnabled: true
                            onClicked: iosFilterPopup.pushApplyWhiteBalance()
                        }
                    }
                }

                // ===== 自动 — 相机 AE，PC 暂无 STOMP =====
                RowLayout {
                    visible: false
                    Layout.fillWidth: true
                    spacing: 8
                    Item { Layout.preferredWidth: 28; Layout.preferredHeight: 28 }
                    Text { text: I18n.t("cam.auto"); font.family: "PingFang HK"; font.pixelSize: 16; font.bold: true; color: "#90A4AE"; Layout.preferredWidth: 72 }
                    Text { text: I18n.t("flt.cannot_adjust"); font.family: "PingFang HK"; font.pixelSize: 14; color: "#90A4AE"; Layout.fillWidth: true }
                    Text { text: "—"; font.family: "PingFang HK"; font.pixelSize: 16; color: "#90A4AE"; Layout.preferredWidth: 50 }
                }

                // ===== 红色增强已锁死 0.02 (无滑块, 启动时由 pushAllStomp 推) =====

                // ===== 滤镜 / LUT 开关 + LUT 切换 =====
                Rectangle {
                    Layout.fillWidth: true
                    Layout.preferredHeight: 1
                    color: "#E0E0E0"
                }

                RowLayout {
                    Layout.fillWidth: true
                    spacing: 12

                    Repeater {
                        model: [
                            { label: I18n.t("flt.filter_mode"), checked: iosFilterPopup.fEnabled, action: "filter" },
                            { label: I18n.t("flt.lut_mode"), checked: iosFilterPopup.lutEnabled, action: "lut" }
                        ]

                        delegate: RowLayout {
                            spacing: 6
                            Layout.preferredWidth: 96

                            Text {
                                text: modelData.label
                                font.family: "PingFang HK"
                                font.pixelSize: 13
                                font.bold: true
                                color: "#1976D2"
                                Layout.preferredWidth: 52
                                elide: Text.ElideRight
                            }
                            Rectangle {
                                width: 38; height: 22; radius: 11
                                color: modelData.checked ? "#1976D2" : "#E0E0E0"
                                Rectangle {
                                    width: 18; height: 18; radius: 9
                                    color: "#FFFFFF"
                                    x: modelData.checked ? 18 : 2
                                    anchors.verticalCenter: parent.verticalCenter
                                    Behavior on x { NumberAnimation { duration: 150 } }
                                }
                                MouseArea {
                                    anchors.fill: parent
                                    cursorShape: Qt.PointingHandCursor
                                    onClicked: {
                                        if (modelData.action === "filter") iosFilterPopup.pushFilterEnabled(!iosFilterPopup.fEnabled)
                                        else if (modelData.action === "lut") iosFilterPopup.pushLutEnabled(!iosFilterPopup.lutEnabled)
                                        else if (modelData.action === "hardware") iosFilterPopup.pushHardwareEnabled(!iosFilterPopup.hardwareEnabled)
                                        else if (modelData.action === "videoHDR") iosFilterPopup.pushVideoHDREnabled(!iosFilterPopup.videoHDREnabled)
                                        else if (modelData.action === "autoHDR") iosFilterPopup.pushAutoHDREnabled(!iosFilterPopup.autoHDREnabled)
                                        // applyWhiteBalance 已移到独立按钮
                                    }
                                }
                            }
                        }
                    }
                }

                Text {
                    visible: false
                    Layout.fillWidth: true
                    horizontalAlignment: Text.AlignHCenter
                    text: I18n.t("flt.lut_switch")
                    font.family: "PingFang HK"
                    font.pixelSize: 12
                    color: "#1976D2"
                    font.bold: true
                }

                Flow {
                    visible: false
                    Layout.fillWidth: true
                    spacing: 6

                    Repeater {
                        model: iosFilterPopup.lutOptions
                        delegate: Rectangle {
                            width: 84
                            height: 28
                            radius: 6
                            property bool isSelected: iosFilterPopup.selectedLutName === modelData.name
                            color: isSelected ? "#1976D2" : (lutBtnArea.containsMouse ? "#E3F2FD" : "#F5F5F5")
                            border.color: isSelected ? "#1565C0" : "#B0BEC5"
                            border.width: 1
                            opacity: iosFilterPopup.lutEnabled ? 1.0 : 0.55

                            Text {
                                anchors.centerIn: parent
                                text: modelData.label
                                font.family: "PingFang HK"
                                font.pixelSize: 12
                                font.bold: parent.isSelected
                                color: parent.isSelected ? "#FFFFFF" : "#37474F"
                            }

                            MouseArea {
                                id: lutBtnArea
                                anchors.fill: parent
                                hoverEnabled: true
                                cursorShape: Qt.PointingHandCursor
                                onClicked: iosFilterPopup.selectLut(modelData.name)
                            }
                        }
                    }
                }

                // ===== SRT 设置（由 SrtContent.qml 内嵌，替代玉麟麟扩展） =====
                //   吃满窗口剩余高度（窗口已上下铺满屏幕），左右两栏全部展开，屏幕矮时两栏各自滚
                SrtContent {
                    id: srtContent
                    Layout.fillWidth: true
                    Layout.fillHeight: true
                    Layout.minimumHeight: 300
                    mainPage: iosFilterPopup.mainPage
                    gstPlayer: iosFilterPopup.gstPlayer
                    appSettings: iosFilterPopup.appSettings
                    iosCameraSettingsPopup: iosFilterPopup.iosCameraSettingsPopup
                    visible: allowed && !dismissed && !(iosFilterPopup.mainPage && iosFilterPopup.mainPage.srsSettingsPhone())
                }

                // ===== SRS 设置（手机是 SRS / 省流模式时，和 SRT 分开一份免得搞混；SRT 专用参数变灰）=====
                SrtContent {
                    id: srsContent
                    srsMode: true
                    Layout.fillWidth: true
                    Layout.fillHeight: true
                    Layout.minimumHeight: 300
                    mainPage: iosFilterPopup.mainPage
                    gstPlayer: iosFilterPopup.gstPlayer
                    appSettings: iosFilterPopup.appSettings
                    iosCameraSettingsPopup: iosFilterPopup.iosCameraSettingsPopup
                    allowed: srtContent.allowed
                    visible: allowed && !dismissed && !!(iosFilterPopup.mainPage && iosFilterPopup.mainPage.srsSettingsPhone())
                }

                // SRT / SRS 区被它自己的 ✕ 收起时，底部留空把剩余高度吃掉（上面的滑条不被拉散）
                Item { Layout.fillWidth: true; Layout.fillHeight: true; visible: !srtContent.visible && !srsContent.visible }
            }
        }
    }
