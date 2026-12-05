pragma Singleton
import QtQuick
import QtCore

// ⭐ 第一百零三章：PC 端多语言词表（中 / 英 / 俄，默认中文）
//
// 为什么是单例词表、不走 Qt Linguist：
//   MainPage.qml 800KB+，逐串包 qsTr + 挂 LinguistTools + 生成 .qm 改动面太大。
//   这里用一个 QML 单例存词表 + 当前语言，界面里 `text: I18n.t("key")` 即可。
//
// 反应式：QML 绑定求值时会读到本单例的 `lang` 属性（在 t() 内），依赖被捕获；
//   `I18n.lang` 一改，所有 `I18n.t(...)` 绑定自动重算，无需 retranslate。
//
// 语言用 Settings 持久化（Acard/Phoenix 同域，category=i18n），默认 "zh"。
QtObject {
    id: root

    // ===== 当前语言（"zh" | "en" | "ru"），读写即持久化 =====
    property alias lang: cfg.lang

    property Settings _cfg: Settings {
        id: cfg
        category: "i18n"
        property string lang: "zh"
    }

    // ===== 可选语言（各自用母语显示）=====
    readonly property var languages: [
        { "code": "zh", "name": "中文" },
        { "code": "en", "name": "English" },
        { "code": "ru", "name": "Русский" }
    ]

    function nameOf(code) {
        for (var i = 0; i < languages.length; i++)
            if (languages[i].code === code) return languages[i].name
        return code
    }

    // ===== 取词：按当前 lang 取值，缺失回退 zh，再回退 key 本身 =====
    function t(key) {
        var e = texts[key]
        if (e === undefined)
            return key
        if (e[lang] !== undefined)
            return e[lang]
        if (e["zh"] !== undefined)
            return e["zh"]
        return key
    }

    // ===== 画质名显示映射 =====
    // 画质中文名（超低网/高清/超清/超高帧/超高清/超快帧）在业务逻辑里当标识符用
    //   （isQualityAccessible / uiQualityToServerName / 当前档位比较），绝不能改字面量。
    // 这里只负责「中文标识符 → 当前语言显示名」，仅在纯显示处 I18n.q(name) 调用。
    // 第 5 级档（p1440，1920×1440）标识符固定「超超高帧」，显示名总后台可改（登录 / TryDisconnect 的 level5Name）
    property string level5Name: "超超高帧"
    function q(name) {
        if (name === "超超高帧") return level5Name
        var k = _qkey[name]
        if (k === undefined) return name
        return t(k)
    }
    readonly property var _qkey: ({
        "超低网": "q.low", "高清": "q.hd", "超清": "q.uhd",
        "超高帧": "q.hfps", "超高清": "q.p4k", "超快帧": "q.ufps"
    })

    // ===== 词表 =====
    readonly property var texts: ({
        // —— 顶栏 / 通用 ——
        "app.name":              { "zh": "金凤凰",        "en": "Phoenix",             "ru": "Феникс" },
        "btn.latest_download":   { "zh": "最新版下载",     "en": "Latest version",      "ru": "Скачать новую версию" },
        "label.device_id":       { "zh": "设备号: ",       "en": "Device ID: ",         "ru": "ID устройства: " },
        "btn.copy":              { "zh": "复制",          "en": "Copy",                "ru": "Копировать" },
        "toast.device_id_copied":{ "zh": "设备号已复制",   "en": "Device ID copied",    "ru": "ID устройства скопирован" },
        "lang.label":            { "zh": "语言",          "en": "Language",            "ru": "Язык" },
        "common.cancel":         { "zh": "取消",          "en": "Cancel",              "ru": "Отмена" },
        "common.confirm":        { "zh": "确定",          "en": "OK",                  "ru": "ОК" },

        // —— 登录 ——
        "login.username_ph":     { "zh": "请输入用户名",   "en": "Enter username",      "ru": "Введите имя пользователя" },
        "login.password_ph":     { "zh": "请输入密码",     "en": "Enter password",      "ru": "Введите пароль" },
        "login.remember":        { "zh": "记住密码",       "en": "Remember password",   "ru": "Запомнить пароль" },
        "login.kernel":          { "zh": "播放内核",       "en": "Playback engine",     "ru": "Движок воспроизведения" },
        "login.kernel_high":     { "zh": "高配电脑",       "en": "High-end PC",         "ru": "Мощный ПК" },
        "login.kernel_low":      { "zh": "低端电脑",       "en": "Low-end PC",          "ru": "Слабый ПК" },
        "login.has_gpu":         { "zh": "有显卡",         "en": "With GPU",            "ru": "С видеокартой" },
        "login.no_gpu":          { "zh": "无显卡",         "en": "No GPU",              "ru": "Без видеокарты" },
        "login.account_manage":  { "zh": "账号管理",       "en": "Manage accounts",     "ru": "Управление аккаунтами" },
        "login.select_monitor":  { "zh": "请选择监控账号(非必选)", "en": "Select monitor account (optional)", "ru": "Выберите аккаунт мониторинга (необязательно)" },
        "login.btn_deluxe":      { "zh": "豪华版登录",     "en": "Deluxe login",        "ru": "Вход (Deluxe)" },
        "login.btn_ai":          { "zh": "AI全能版登录",   "en": "AI Pro login",        "ru": "Вход (AI Pro)" },
        "login.logging_in":      { "zh": "登录中...",      "en": "Signing in...",       "ru": "Вход..." },
        "login.btn_register":    { "zh": "注 册",          "en": "Register",            "ru": "Регистрация" },
        "err.timeout":           { "zh": "连接超时，请重试", "en": "Connection timed out, please retry", "ru": "Время ожидания истекло, повторите попытку" },
        "err.no_remembered_pwd": { "zh": "请输入密码后登录", "en": "Enter password to sign in", "ru": "Введите пароль для входа" },
        "err.need_user_pwd":     { "zh": "请输入用户名和密码", "en": "Enter username and password", "ru": "Введите имя пользователя и пароль" },
        "err.ai_expired":        { "zh": "AI全能版已到期或未开通，请联系管理员", "en": "AI Pro expired or not activated, contact admin", "ru": "AI Pro истёк или не активирован, обратитесь к администратору" },
        "toast.fetching_download":{ "zh": "正在获取下载地址...", "en": "Fetching download link...", "ru": "Получение ссылки на скачивание..." },
        "toast.no_download_url": { "zh": "未获取到下载地址，请联系管理员", "en": "Download link unavailable, contact admin", "ru": "Ссылка недоступна, обратитесь к администратору" },

        // —— 注册 ——
        "reg.title":             { "zh": "注册账号",       "en": "Create account",      "ru": "Создать аккаунт" },
        "reg.username_ph":       { "zh": "请输入账号 (11-14位字母数字)", "en": "Enter account (11-14 letters/digits)", "ru": "Введите аккаунт (11–14 букв/цифр)" },
        "reg.password_ph":       { "zh": "请输入密码 (6-20位)", "en": "Enter password (6-20 chars)", "ru": "Введите пароль (6–20 символов)" },
        "reg.confirm_ph":        { "zh": "请确认密码 (6-20位)", "en": "Confirm password (6-20 chars)", "ru": "Подтвердите пароль (6–20 символов)" },
        "reg.submit":            { "zh": "注册",           "en": "Register",            "ru": "Регистрация" },
        "reg.back_login":        { "zh": "返回登录",       "en": "Back to login",       "ru": "Назад ко входу" },
        "reg.toast_need_account":{ "zh": "请输入账号",     "en": "Enter account",       "ru": "Введите аккаунт" },
        "reg.toast_account_rule":{ "zh": "账号必须是11-14位字母或数字", "en": "Account must be 11-14 letters or digits", "ru": "Аккаунт: 11–14 букв или цифр" },
        "reg.toast_need_pwd":    { "zh": "请输入密码",     "en": "Enter password",      "ru": "Введите пароль" },
        "reg.toast_pwd_len":     { "zh": "密码长度必须在6到20位之间", "en": "Password must be 6-20 characters", "ru": "Пароль должен быть 6–20 символов" },
        "reg.toast_pwd_mismatch":{ "zh": "两次输入的密码不一致", "en": "Passwords do not match", "ru": "Пароли не совпадают" },
        "reg.toast_success":     { "zh": "注册成功！",     "en": "Registration successful!", "ru": "Регистрация успешна!" },
        "reg.toast_fail":        { "zh": "注册失败",       "en": "Registration failed", "ru": "Ошибка регистрации" },

        // —— 绑定弹框 ——
        "bind.title":            { "zh": "绑定账号",       "en": "Bind account",        "ru": "Привязать аккаунт" },
        "bind.account_ph":       { "zh": "请输入账号",     "en": "Enter account",       "ru": "Введите аккаунт" },
        "bind.secpwd_ph":        { "zh": "请输入安全密码", "en": "Enter security password", "ru": "Введите защитный пароль" },
        "bind.code_ph":          { "zh": "请输入验证码",   "en": "Enter verification code", "ru": "Введите код подтверждения" },

        // —— 账号管理弹框 ——
        "acct.title":            { "zh": "账号管理",       "en": "Account management",  "ru": "Управление аккаунтами" },
        "acct.empty":            { "zh": "暂无保存的账号", "en": "No saved accounts",   "ru": "Нет сохранённых аккаунтов" },

        // —— 版本过低·更新弹框 ——
        "upd.title":             { "zh": "需要更新版本",   "en": "Update required",     "ru": "Требуется обновление" },
        "upd.download_prefix":   { "zh": "下载地址：",     "en": "Download link: ",     "ru": "Ссылка: " },
        "upd.download_now":      { "zh": "立即下载",       "en": "Download now",        "ru": "Скачать сейчас" },
        "upd.default_msg":       { "zh": "您的版本过低，请更新到最新版本后再登录", "en": "Your version is too old, please update before signing in", "ru": "Ваша версия устарела, обновитесь перед входом" },

        // —— 删除账号确认弹框 ——
        "del.title":             { "zh": "删除账号",       "en": "Delete account",      "ru": "Удалить аккаунт" },
        "del.warn_prefix":       { "zh": "将永久删除账号 ", "en": "This will permanently delete account ", "ru": "Аккаунт будет удалён навсегда: " },
        "del.warn_suffix":       { "zh": " ，并解除其关联的所有 iOS 设备绑定。此操作不可恢复。", "en": " and unbind all its iOS devices. This action cannot be undone.", "ru": " и все привязки iOS-устройств будут сняты. Действие необратимо." },
        "del.pwd_ph":            { "zh": "请输入该账号的登录密码", "en": "Enter this account's login password", "ru": "Введите пароль входа этого аккаунта" },
        "del.confirm":           { "zh": "确认删除",       "en": "Confirm delete",      "ru": "Удалить" },
        "del.toast_deleting":    { "zh": "正在删除账号...", "en": "Deleting account...", "ru": "Удаление аккаунта..." },
        "del.toast_deleted":     { "zh": "账号已删除",     "en": "Account deleted",     "ru": "Аккаунт удалён" },
        "del.toast_del_fail_prefix":{ "zh": "删除账号失败: ", "en": "Delete failed: ",  "ru": "Ошибка удаления: " },

        // ===== §113 主界面 MainPage —— 相机设定 / 曝光 / iOS 滤镜弹框 =====
        "cam.title":             { "zh": "相机设定",       "en": "Camera settings",     "ru": "Настройки камеры" },
        "cam.exposure":          { "zh": "曝光度",         "en": "Exposure",            "ru": "Экспозиция" },
        "cam.brightness":        { "zh": "亮度",           "en": "Brightness",          "ru": "Яркость" },
        "cam.contrast":          { "zh": "对比度",         "en": "Contrast",            "ru": "Контраст" },
        "cam.saturation":        { "zh": "饱和度",         "en": "Saturation",          "ru": "Насыщенность" },
        "cam.hue":               { "zh": "色调",           "en": "Hue",                 "ru": "Оттенок" },
        "cam.gamma":             { "zh": "伽马",           "en": "Gamma",               "ru": "Гамма" },
        "cam.restore":           { "zh": "还原",           "en": "Reset",               "ru": "Сброс" },
        "cam.exit_app":          { "zh": "退出程序",       "en": "Exit app",            "ru": "Закрыть прил." },
        "cam.lens":              { "zh": "镜头",           "en": "Lens",                "ru": "Объектив" },
        "cam.focus":             { "zh": "对焦",           "en": "Focus",               "ru": "Фокус" },
        "cam.auto":              { "zh": "自动",           "en": "Auto",                "ru": "Авто" },
        "cam.manual":            { "zh": "手动",           "en": "Manual",              "ru": "Вручную" },
        "cam.sharpness":         { "zh": "清晰度",         "en": "Sharpness",           "ru": "Резкость" },
        "cam.fps":               { "zh": "帧率",           "en": "Frame rate",          "ru": "Кадры/с" },
        "cam.super_fps":         { "zh": "超级帧率",       "en": "Super FPS",           "ru": "Супер FPS" },
        "cam.resolution":        { "zh": "分辨率",         "en": "Resolution",          "ru": "Разрешение" },
        "cam.infrared":          { "zh": "红外模式",       "en": "Infrared",            "ru": "ИК-режим" },
        "cam.antiflicker":       { "zh": "抗频闪",         "en": "Anti-flicker",        "ru": "Антимерцание" },
        "cam.high_power":        { "zh": "高功率",         "en": "High power",          "ru": "Выс. мощн." },
        "cam.low_power":         { "zh": "低功率",         "en": "Low power",           "ru": "Низ. мощн." },
        "cam.combo_desc":        { "zh": "综合调节亮度、对比度、饱和度、色调、伽马", "en": "Adjusts brightness, contrast, saturation, hue, gamma together", "ru": "Совместно: яркость, контраст, насыщенность, оттенок, гамма" },
        "cam.high_power_desc":   { "zh": "高功率画质佳续航短略微发热", "en": "High power: better image, shorter battery, slight heat", "ru": "Выс. мощн.: лучше качество, меньше заряда, лёгкий нагрев" },
        "cam.main_1x":           { "zh": "1x 主摄",        "en": "1x Main",             "ru": "1x Осн." },
        "cam.ultra_05x":         { "zh": "0.5x 广角",      "en": "0.5x Wide",           "ru": "0.5x Широк." },
        "cam.ultra_unsupported": { "zh": "当前摄像头不支持 0.5 倍（前置或机型无超广角）", "en": "0.5x not supported (front camera or no ultra-wide)", "ru": "0.5x не поддерживается (фронтальная или нет сверхширокой)" },
        "cam.net_fluct_desc":    { "zh": "网络波动大请先降低：清晰度 → 分辨率 → 帧率", "en": "On unstable network, lower: Sharpness → Resolution → FPS", "ru": "При нестабильной сети снижайте: резкость → разрешение → FPS" },
        "cam.focus_desc":        { "zh": "数值越大远距离图像清楚，数值越小近距离图像清楚", "en": "Higher = sharper far away, lower = sharper up close", "ru": "Больше — чётко вдали, меньше — чётко вблизи" },
        "cam.sharp_desc":        { "zh": "数值越高图片像素越高，对网速要求越高，建议远距离使用", "en": "Higher = more pixels and bandwidth; best for long distance", "ru": "Больше — больше пикселей и трафика; для дальних дистанций" },
        "cam.fps_desc":          { "zh": "数值越高每秒钟看到图片张数越多，对网速要求越高", "en": "Higher = more frames per second and bandwidth", "ru": "Больше — больше кадров/с и трафика" },
        "cam.combo_bright":      { "zh": "综合亮度",       "en": "Combined brightness", "ru": "Общая яркость" },
        "cam.combo_bright_contrast":{ "zh": "综合亮度-对比度", "en": "Brightness-Contrast", "ru": "Яркость-контраст" },
        "cam.combo_bright_exposure":{ "zh": "综合亮度-曝光度", "en": "Brightness-Exposure", "ru": "Яркость-экспозиция" },
        "cam.exposure_set":      { "zh": "📷 曝光值设定",  "en": "📷 Exposure value",   "ru": "📷 Экспозиция" },
        "cam.select_panel_color":{ "zh": "选择面板颜色",   "en": "Panel color",         "ru": "Цвет панели" },
        "cam.preview":           { "zh": "预览",           "en": "Preview",             "ru": "Просмотр" },
        "cam.current":           { "zh": "当前",           "en": "Current",             "ru": "Текущий" },
        "cam.restore_default_green":{ "zh": "还原默认淡绿色", "en": "Reset to default green", "ru": "Сбросить на зелёный" },
        "cam.hue_h":             { "zh": "色调(H)",        "en": "Hue (H)",             "ru": "Оттенок (H)" },
        "cam.sharpness_p":       { "zh": "边缘锐化",       "en": "Edge sharpen",        "ru": "Резкость краёв" },

        // —— iOS 视频滤镜弹框 ——
        "flt.title":             { "zh": "iOS 视频滤镜",   "en": "iOS video filter",    "ru": "iOS видеофильтр" },
        "flt.ios_color_title":   { "zh": "iOS 采集颜色调节", "en": "iOS color adjust",  "ru": "Цвет iOS" },
        "flt.yql_extra":         { "zh": "玉麒麟补充",     "en": "Extra",               "ru": "Доп." },
        "flt.cannot_adjust":     { "zh": "无法调",         "en": "N/A",                 "ru": "Нет" },
        "flt.chroma_c":          { "zh": "色度(C)",        "en": "Chroma (C)",          "ru": "Цветность (C)" },
        "flt.wb_wd":             { "zh": "白平衡(WD)",     "en": "White bal. (WD)",     "ru": "Баланс б. (WD)" },
        "flt.wb":                { "zh": "白平衡",         "en": "White balance",       "ru": "Баланс белого" },
        "flt.backlight_b":       { "zh": "逆光对比(B)",    "en": "Backlight (B)",       "ru": "Контражур (B)" },
        "flt.gain_g":            { "zh": "增益(G)",        "en": "Gain (G)",            "ru": "Усиление (G)" },
        "flt.hw_params_desc":    { "zh": "硬件参数（不受滤镜/LUT 开关影响）", "en": "Hardware params (not affected by filter/LUT toggles)", "ru": "Аппаратные параметры (не зависят от фильтра/LUT)" },
        "flt.apply":             { "zh": "运用",           "en": "Apply",               "ru": "Применить" },
        "flt.filter_mode":       { "zh": "滤镜模式",       "en": "Filter mode",         "ru": "Режим фильтра" },
        "flt.lut_mode":          { "zh": "LUT模式",        "en": "LUT mode",            "ru": "Режим LUT" },
        "flt.lut_switch":        { "zh": "LUT 切换",       "en": "LUT switch",          "ru": "Переключить LUT" },
        "flt.warmcool":          { "zh": "冷暖",           "en": "Warm/Cool",           "ru": "Тепло/холод" },
        "flt.yellow_amber":      { "zh": "黄/琥珀",        "en": "Yellow/Amber",        "ru": "Жёлтый/янтарь" },
        "flt.green_purple":      { "zh": "绿紫",           "en": "Green/Purple",        "ru": "Зелён./фиол." },
        "flt.red":               { "zh": "红",             "en": "Red",                 "ru": "Красный" },
        "flt.green":             { "zh": "绿",             "en": "Green",               "ru": "Зелёный" },
        "flt.blue":              { "zh": "蓝",             "en": "Blue",                "ru": "Синий" },
        "flt.black":             { "zh": "黑",             "en": "Black",               "ru": "Чёрный" },
        "flt.white":             { "zh": "白",             "en": "White",               "ru": "Белый" },
        "flt.drag_hint":         { "zh": "拖动滑块松手即推送 iOS（滚轮亦可），无需额外点击", "en": "Release slider to push to iOS (wheel works too), no extra click", "ru": "Отпустите ползунок — отправится на iOS (и колесо), без доп. клика" },
        "flt.group_link":        { "zh": "分组联动(后台配置)", "en": "Group linkage (server config)", "ru": "Групп. связь (настр. сервера)" },
        "flt.group_link_tip":    { "zh": "分组联动: 箭头=联动方向(点击切换)", "en": "Group linkage: arrow = direction (click to switch)", "ru": "Групп. связь: стрелка = направление (клик для смены)" },
        "flt.preset_standard":   { "zh": "标准",           "en": "Standard",            "ru": "Стандарт" },
        "flt.preset_soft1":      { "zh": "柔雅1",          "en": "Soft 1",              "ru": "Мягкий 1" },
        "flt.preset_soft2":      { "zh": "柔雅2",          "en": "Soft 2",              "ru": "Мягкий 2" },
        "flt.set_link_no":       { "zh": "设置联动编号",   "en": "Set linkage number",  "ru": "Номер связи" },
        "flt.link_no_ph":        { "zh": "输入编号 0-100（0=不联动）", "en": "Enter number 0-100 (0 = no linkage)", "ru": "Введите 0-100 (0 = без связи)" },

        // —— 顶栏菜单 / 工具条 ——
        "m.win_layout":          { "zh": "窗口布局 ▼",     "en": "Layout ▼",            "ru": "Макет ▼" },
        "m.snap_fs_prefix":      { "zh": "抓拍全屏 (",     "en": "Snap fullscreen (",   "ru": "Снимок на весь экран (" },
        "m.rt_win_prefix":       { "zh": "实时窗口切换 (", "en": "Swap live window (",  "ru": "Смена окна (" },
        "m.slow_win_prefix":     { "zh": "慢放窗口切换 (", "en": "Swap slow-mo window (", "ru": "Смена окна замедл. (" },
        "m.shortcut_help":       { "zh": "快捷键说明",     "en": "Shortcuts",           "ru": "Горячие клавиши" },
        "m.device_bind":         { "zh": "设备绑定",       "en": "Device binding",      "ru": "Привязка" },
        "m.scan_bind":           { "zh": "扫码绑定",       "en": "Scan to bind",        "ru": "Привязка по QR" },
        "m.manual_bind":         { "zh": "手动绑定",       "en": "Manual bind",         "ru": "Вручную" },
        "m.cam_setting_r":       { "zh": "相机设定(R)",    "en": "Camera (R)",          "ru": "Камера (R)" },
        "m.otg_cam_setting_o":   { "zh": "外接摄像头设定(O)", "en": "OTG camera (O)",   "ru": "OTG камера (O)" },
        "m.snap_fs":             { "zh": "抓拍全屏",       "en": "Snap fullscreen",     "ru": "Снимок на весь экран" },
        "m.horizontal":          { "zh": "横向",           "en": "Landscape",           "ru": "Гориз." },
        "m.vertical":            { "zh": "纵向",           "en": "Portrait",            "ru": "Верт." },
        "m.shot_quality":        { "zh": "截图质量",       "en": "Shot quality",        "ru": "Качество" },
        "m.shot_quality_tip":    { "zh": "质量越高 电脑配置越高", "en": "Higher quality needs a better PC", "ru": "Выше качество — мощнее ПК" },
        "m.half_screen":         { "zh": "半屏",           "en": "Half screen",         "ru": "Полэкрана" },
        "m.zoom_mode_tip":       { "zh": "放大查看模式（A键单张放大 / 数字键列预览）：关闭=全屏，打开=只覆盖截图区域、不遮实时流", "en": "Zoom view (A = zoom one / number keys = column preview): off = fullscreen, on = covers capture area only, keeps live stream", "ru": "Режим увеличения (A — один кадр / цифры — предпросмотр столбца): выкл = весь экран, вкл = только область захвата, не закрывает поток" },
        "m.auto_zoom":           { "zh": "自动放大",       "en": "Auto zoom",           "ru": "Автоувелич." },
        "m.ai_card_zoom_tip":    { "zh": "AI牌位置放大：开启后滚动到哪一帧就识别哪一帧，放大居中到牌位（CPU 推理，不影响实时流；识别不到的帧保持上一帧放大）", "en": "AI card zoom: detects whichever frame you scroll to and centers the zoom on the card (CPU inference, no effect on live stream; frames without a detection keep the previous zoom)", "ru": "Увеличение карты ИИ: распознаёт кадр при прокрутке и центрирует на карте (расчёт на CPU, не влияет на поток; кадры без распознавания сохраняют прежнее увеличение)" },
        "m.panel_color":         { "zh": "面板色",         "en": "Panel color",         "ru": "Цвет панели" },
        "m.panel_color_tip":     { "zh": "点击选择面板颜色", "en": "Click to choose panel color", "ru": "Нажмите, чтобы выбрать цвет панели" },
        "m.ai_auto_recognize":   { "zh": "AI自动识别",     "en": "AI auto-detect",      "ru": "ИИ-распознавание" },
        "m.coming_soon":         { "zh": "敬请期待",       "en": "Coming soon",         "ru": "Скоро" },
        "m.wheel_frames_prefix": { "zh": "滚轮帧数: ",     "en": "Wheel frames: ",      "ru": "Кадров колесом: " },
        "m.wheel_frames_tip":    { "zh": "F5=1 F6=2 F7=3 F8=4 帧", "en": "F5=1 F6=2 F7=3 F8=4 frames", "ru": "F5=1 F6=2 F7=3 F8=4 кадра" },
        "m.frame_unit":          { "zh": "帧",             "en": "fr",                  "ru": "кадр" },

        // —— 状态栏 / 会员 / 头像菜单 ——
        "m.dev_offline":         { "zh": "设备离线",       "en": "Device offline",      "ru": "Устр. офлайн" },
        "m.dev_online":          { "zh": "设备在线",       "en": "Device online",       "ru": "Устр. онлайн" },
        "m.dev_online_nopush":   { "zh": "在线·未推流",    "en": "Online · idle",       "ru": "Онлайн · без потока" },
        "m.dev_wait_pick":       { "zh": "已连接·待观看",  "en": "Connected · pick",    "ru": "Подключено · выбор" },
        "m.dev_wait_pick_tip":   { "zh": "手机已连接。点这里选择要观看的手机，选好后开始拉流", "en": "Phone connected. Click here to choose the phone to watch; the stream starts after you choose", "ru": "Телефон подключён. Нажмите, чтобы выбрать телефон; трансляция начнётся после выбора" },
        "m.dev_decision_prefix": { "zh": "设备端决策：",   "en": "Device choice: ",     "ru": "Выбор устройства: " },
        "m.battery":             { "zh": "电量",           "en": "Battery",             "ru": "Заряд" },
        "m.exit_fullscreen":     { "zh": "退出全屏",       "en": "Exit fullscreen",     "ru": "Выйти из полн. экрана" },
        "m.fullscreen":          { "zh": "全屏",           "en": "Fullscreen",          "ru": "Весь экран" },
        "m.ver_ai_pro":          { "zh": "AI全能版",       "en": "AI Pro",              "ru": "AI Pro" },
        "m.ver_deluxe":          { "zh": "豪华版",         "en": "Deluxe",              "ru": "Deluxe" },
        "m.expired_suffix":      { "zh": " 已到期",        "en": " expired",            "ru": " истёк" },
        "m.expire_today_suffix": { "zh": " 今天到期",      "en": " expires today",      "ru": " истекает сегодня" },
        "m.days_suffix":         { "zh": "天",             "en": "d",                   "ru": "дн" },
        "m.switch_account":      { "zh": "切换账号",       "en": "Switch account",      "ru": "Сменить аккаунт" },
        "m.change_login_pwd":    { "zh": "修改登录密码",   "en": "Change password",     "ru": "Сменить пароль" },
        "m.logout":              { "zh": "退出登录",       "en": "Log out",             "ru": "Выйти" },
        "m.minimize":            { "zh": "最小化",         "en": "Minimize",            "ru": "Свернуть" },
        "m.close":               { "zh": "关闭",           "en": "Close",               "ru": "Закрыть" },

        // —— 画面区 / 播放控制 / 抓拍 / 连接态 ——
        "m.sleeping":            { "zh": "睡眠中...",      "en": "Sleeping...",         "ru": "Сон..." },
        "m.waking":              { "zh": "唤醒中...",      "en": "Waking...",           "ru": "Пробуждение..." },
        "m.no_video":            { "zh": "暂无画面",       "en": "No video",            "ru": "Нет видео" },
        "m.unsupported":         { "zh": "不支持",         "en": "Unsupported",         "ru": "Не поддерж." },
        "m.ufps_dev":            { "zh": "超快帧（开发中）", "en": "Ultra FPS (in dev)", "ru": "Сверх FPS (в разработке)" },
        "m.zoom_x_suffix":       { "zh": "倍",             "en": "x",                   "ru": "x" },
        "m.cam_front":           { "zh": "前",             "en": "Front",               "ru": "Фронт" },
        "m.cam_back":            { "zh": "后",             "en": "Back",                "ru": "Тыл" },
        "m.mirror_h":            { "zh": "水平",           "en": "Horiz.",              "ru": "Гориз." },
        "m.mirror_v":            { "zh": "垂直",           "en": "Vert.",               "ru": "Верт." },
        "m.mirror":              { "zh": "镜像",           "en": "Mirror",              "ru": "Зерк." },
        "m.mirror_off":          { "zh": "关闭",           "en": "Off",                 "ru": "Выкл" },
        "m.sleep":               { "zh": "睡眠",           "en": "Sleep",               "ru": "Сон" },
        "m.work":                { "zh": "工作",           "en": "Work",                "ru": "Работа" },
        "m.no_image":            { "zh": "暂无图片",       "en": "No image",            "ru": "Нет изображения" },
        "m.recording":           { "zh": "● 录制中",       "en": "● Recording",         "ru": "● Запись" },
        "m.pause_q":             { "zh": "暂停(Q)",        "en": "Pause(Q)",            "ru": "Пауза(Q)" },
        "m.play_q":              { "zh": "播放(Q)",        "en": "Play(Q)",             "ru": "Воспр.(Q)" },
        "m.stop_w":              { "zh": "停止(W)",        "en": "Stop(W)",             "ru": "Стоп(W)" },
        "m.slowmo_w":            { "zh": "慢放(W)",        "en": "Slow-mo(W)",          "ru": "Замедл.(W)" },
        "m.capture_space":       { "zh": "抓拍(Space)",    "en": "Snap(Space)",         "ru": "Снимок(Space)" },
        "m.slowmo_clear_e":      { "zh": "慢放清空(E)",    "en": "Clear slow-mo(E)",    "ru": "Очист. замедл.(E)" },
        "m.capture_clear_c":     { "zh": "抓拍清空(C)",    "en": "Clear snaps(C)",      "ru": "Очист. снимки(C)" },
        "m.capture_mode":        { "zh": "抓拍模式",       "en": "Capture mode",        "ru": "Режим съёмки" },
        "m.row_unit":            { "zh": "行",             "en": "Rows",                "ru": "Строки" },
        "m.col_unit":            { "zh": "列",             "en": "Cols",                "ru": "Столбцы" },
        "m.pre_capture_count":   { "zh": "预抓拍张数",     "en": "Pre-capture frames",  "ru": "Кадров до" },
        "m.post_capture_count":  { "zh": "后抓拍张数",     "en": "Post-capture frames", "ru": "Кадров после" },
        "m.unlimited":           { "zh": "无限",           "en": "Unlimited",           "ru": "Без лимита" },
        "m.connecting_webrtc":   { "zh": "正在连接 WebRTC...", "en": "Connecting WebRTC...", "ru": "Подключение WebRTC..." },
        "m.waiting_ios":         { "zh": "等待 iOS 设备连接...", "en": "Waiting for iOS device...", "ru": "Ожидание устройства iOS..." },
        "m.establishing_p2p":    { "zh": "正在建立 P2P 直连...", "en": "Establishing P2P...", "ru": "Установка P2P..." },

        // —— 快捷键说明弹框 ——
        "sc_k.lclick":           { "zh": "左键",           "en": "L-click",             "ru": "ЛКМ" },
        "sc_k.rclick":           { "zh": "右键",           "en": "R-click",             "ru": "ПКМ" },
        "sc_k.wheel":            { "zh": "滚轮",           "en": "Wheel",               "ru": "Колесо" },
        "sc_k.s_wheel":          { "zh": "S+滚轮",         "en": "S+Wheel",             "ru": "S+колесо" },
        "sc_k.shift_click":      { "zh": "Shift+点击",     "en": "Shift+Click",         "ru": "Shift+клик" },
        "sc_k.z_drag":           { "zh": "Z+左键拖动",     "en": "Z+Drag",              "ru": "Z+тащить" },
        "sc_k.ctrl_wheel":       { "zh": "Ctrl+滚轮",      "en": "Ctrl+Wheel",          "ru": "Ctrl+колесо" },
        "sc_k.ctrl_s_wheel":     { "zh": "Ctrl+S+滚轮",    "en": "Ctrl+S+Wheel",        "ru": "Ctrl+S+колесо" },
        "sc_k.ctrl_lr":          { "zh": "Ctrl+左/右键",   "en": "Ctrl+L/R",            "ru": "Ctrl+Л/П" },
        "sc.snap":               { "zh": "抓拍",           "en": "Snapshot",            "ru": "Снимок" },
        "sc.prev_frame":         { "zh": "上一帧(实时流=抓拍)", "en": "Prev frame (live = snap)", "ru": "Пред. кадр (поток = снимок)" },
        "sc.next_frame":         { "zh": "下一帧",         "en": "Next frame",          "ru": "След. кадр" },
        "sc.toggle_fs":          { "zh": "全屏切换",       "en": "Toggle fullscreen",   "ru": "Полн. экран" },
        "sc.snap_fs":            { "zh": "抓拍全屏(仅AI全能版)", "en": "Snap fullscreen (AI Pro only)", "ru": "Снимок на весь экран (только AI Pro)" },
        "sc.swap_live":          { "zh": "实时窗口切换",   "en": "Swap live window",    "ru": "Смена окна потока" },
        "sc.swap_slow":          { "zh": "慢放窗口切换",   "en": "Swap slow-mo window", "ru": "Смена окна замедл." },
        "sc.toggle_slow":        { "zh": "开启/停止慢放",  "en": "Start/stop slow-mo",  "ru": "Вкл/выкл замедл." },
        "sc.slow_play":          { "zh": "慢放播放/暂停",  "en": "Slow-mo play/pause",  "ru": "Замедл. воспр./пауза" },
        "sc.slow_clear":         { "zh": "慢放清空",       "en": "Clear slow-mo",       "ru": "Очист. замедл." },
        "sc.snap_clear":         { "zh": "抓拍清空",       "en": "Clear snaps",         "ru": "Очист. снимки" },
        "sc.del_last":           { "zh": "删除最后抓拍",   "en": "Delete last snap",    "ru": "Удал. последний снимок" },
        "sc.cam_set":            { "zh": "相机设定",       "en": "Camera settings",     "ru": "Настр. камеры" },
        "sc.otg_set":            { "zh": "外接摄像头设定(OTG)", "en": "OTG camera settings", "ru": "Настр. OTG-камеры" },
        "sc.cam_fine":           { "zh": "相机参数精调",   "en": "Fine camera tuning",  "ru": "Точн. настр. камеры" },
        "sc.ios_color":          { "zh": "iOS采集颜色调节", "en": "iOS color adjust",   "ru": "Цвет iOS" },
        "sc.rows_inc":           { "zh": "行数增加",       "en": "Rows +",              "ru": "Строк +" },
        "sc.rows_dec":           { "zh": "行数减少",       "en": "Rows −",              "ru": "Строк −" },
        "sc.cols_inc":           { "zh": "列数增加",       "en": "Cols +",              "ru": "Столбцов +" },
        "sc.cols_dec":           { "zh": "列数减少",       "en": "Cols −",              "ru": "Столбцов −" },
        "sc.frame_step":         { "zh": "上下帧步长 1/2/3/4 (滚轮/左右键, 不影响慢放)", "en": "Frame step 1/2/3/4 (wheel/arrows, not slow-mo)", "ru": "Шаг кадра 1/2/3/4 (колесо/стрелки, не замедл.)" },
        "sc.esc":                { "zh": "退出全屏/关闭弹框", "en": "Exit fullscreen / close dialog", "ru": "Выход / закрыть окно" },
        "sc.lens_zoom":          { "zh": "镜头变倍/缩放",  "en": "Lens zoom",           "ru": "Зум объектива" },
        "sc.local_zoom":         { "zh": "本地缩放/切帧",  "en": "Local zoom / frame",  "ru": "Лок. зум / кадр" },
        "sc.zoom_view":          { "zh": "放大查看(列预览/截图)", "en": "Zoom view (column/snaps)", "ru": "Увелич. (столбец/снимки)" },
        "sc.col_preview":        { "zh": "列预览(2-5张,0=第10列)", "en": "Column preview (2-5, 0 = 10th)", "ru": "Предпросм. столбца (2-5, 0 = 10-й)" },
        "sc.col_click":          { "zh": "列预览(点击item所在列)", "en": "Column preview (clicked column)", "ru": "Предпросм. (столбец клика)" },
        "sc.col_switch":         { "zh": "列预览:上/下列切换", "en": "Column preview: up/down", "ru": "Столбец: вверх/вниз" },
        "sc.pan_zoom":           { "zh": "放大后平移截图(截图grid/全屏查看)", "en": "Pan zoomed snap (grid/fullscreen)", "ru": "Сдвиг увелич. (сетка/полн.)" },
        "sc.sync_frame":         { "zh": "全grid/列预览同步切帧", "en": "Sync frame (all grid/column)", "ru": "Синхр. кадр (вся сетка/столбец)" },
        "sc.sync_zoom":          { "zh": "全grid/列预览同步缩放", "en": "Sync zoom (all grid/column)", "ru": "Синхр. зум (вся сетка/столбец)" },
        "sc.sync_prevnext":      { "zh": "全grid/列预览同步上/下一帧", "en": "Sync prev/next (all grid/column)", "ru": "Синхр. пред/след (вся сетка/столбец)" },
        "sc.fs_help_title":      { "zh": "抓拍全屏功能说明", "en": "About snap fullscreen", "ru": "О снимке на весь экран" },
        "sc.fs_help_body":       { "zh": "• 豪华版(pc=1)：不支持手动打开抓拍全屏，不支持自动触发\n• AI全能版(pc=2)：支持手动打开/关闭抓拍全屏，支持自动触发（当截图个数达到行×列时）", "en": "• Deluxe (pc=1): cannot open snap fullscreen manually, no auto trigger\n• AI Pro (pc=2): open/close snap fullscreen manually, auto trigger when snaps reach rows×cols", "ru": "• Deluxe (pc=1): нельзя открыть снимок на весь экран вручную, без автозапуска\n• AI Pro (pc=2): открытие/закрытие вручную, автозапуск при достижении строк×столбцов" },

        // —— 版本功能对比弹框 ——
        "vc.title_prefix":       { "zh": "版本功能对比（当前：", "en": "Feature comparison (current: ", "ru": "Сравнение версий (текущая: " },
        "vc.feature":            { "zh": "功能",           "en": "Feature",             "ru": "Функция" },
        "vc.h264_lossless":      { "zh": "H.264 无损",     "en": "H.264 lossless",      "ru": "H.264 без потерь" },
        "vc.fps_cap":            { "zh": "帧率上限",       "en": "Max FPS",             "ru": "Макс. FPS" },
        "vc.unlimited":          { "zh": "不限制",         "en": "Unlimited",           "ru": "Без лимита" },
        "vc.superfps_cap":       { "zh": "超级帧率上限",   "en": "Max super FPS",       "ru": "Макс. супер FPS" },
        "vc.rt_zoom":            { "zh": "实时流局部放大", "en": "Live stream zoom",    "ru": "Зум потока" },
        "vc.support":            { "zh": "✅ 支持",        "en": "✅ Yes",              "ru": "✅ Да" },
        "vc.inherit_zoom":       { "zh": "截图/慢放继承放大", "en": "Snap/slow-mo keep zoom", "ru": "Снимок/замедл. хранят зум" },
        "vc.no_inherit":         { "zh": "❌ 不继承",      "en": "❌ No",               "ru": "❌ Нет" },
        "vc.inherit":            { "zh": "✅ 继承",        "en": "✅ Yes",              "ru": "✅ Да" },
        "vc.snap_swheel":        { "zh": "截图项S+滚轮缩放", "en": "Snap S+wheel zoom", "ru": "Зум снимка S+колесо" },
        "vc.fs_zoom_view":       { "zh": "全屏放大查看",   "en": "Fullscreen zoom view", "ru": "Полноэкр. увелич." },
        "vc.no_support":         { "zh": "❌ 不支持",      "en": "❌ No",               "ru": "❌ Нет" },
        "vc.snap_fs":            { "zh": "抓拍全屏",       "en": "Snap fullscreen",     "ru": "Снимок на весь экран" },
        "vc.support_auto":       { "zh": "✅ 支持（手动+自动）", "en": "✅ Yes (manual+auto)", "ru": "✅ Да (ручн.+авто)" },
        "vc.navbar_color":       { "zh": "导航栏默认颜色", "en": "Default nav color",   "ru": "Цвет панели по умолч." },
        "vc.blue":               { "zh": "蓝色系",         "en": "Blue",                "ru": "Синий" },
        "vc.green":              { "zh": "绿色系",         "en": "Green",               "ru": "Зелёный" },

        // —— 通用 / 手动绑定 / 扫码绑定弹框 ——
        "m.loading":             { "zh": "加载中...",      "en": "Loading...",          "ru": "Загрузка..." },
        "mb.unbound_title":      { "zh": "设备已解绑",     "en": "Device unbound",      "ru": "Устр. отвязано" },
        "mb.unbound_body":       { "zh": "iOS 设备已解除绑定\n\n如需继续使用请重新绑定设备", "en": "iOS device has been unbound\n\nBind a device again to continue", "ru": "Устройство iOS отвязано\n\nПривяжите устройство снова, чтобы продолжить" },
        "mb.manual_title":       { "zh": "手动绑定设备",   "en": "Bind device manually", "ru": "Привязать вручную" },
        "mb.manual_hint":        { "zh": "请输入设备端的账号前8位和密码进行绑定", "en": "Enter the device account's first 8 characters and password to bind", "ru": "Введите первые 8 символов аккаунта устройства и пароль" },
        "mb.acct_first8":        { "zh": "设备端账号前8位", "en": "Device account (first 8)", "ru": "Аккаунт устр. (первые 8)" },
        "mb.acct_first8_ph":     { "zh": "请输入账号前8位", "en": "Enter first 8 characters", "ru": "Введите первые 8 символов" },
        "mb.bind_pwd":           { "zh": "绑定密码",       "en": "Bind password",       "ru": "Пароль привязки" },
        "mb.bind_pwd_ph":        { "zh": "请输入绑定密码", "en": "Enter bind password", "ru": "Введите пароль привязки" },
        "mb.binding":            { "zh": "绑定中...",      "en": "Binding...",          "ru": "Привязка..." },
        "mb.bind_btn":           { "zh": "绑定",           "en": "Bind",                "ru": "Привязать" },
        "mb.toast_success":      { "zh": "绑定成功",       "en": "Bound",               "ru": "Привязано" },
        "mb.success_body":       { "zh": "设备绑定成功！", "en": "Device bound!",       "ru": "Устройство привязано!" },
        "mb.err_need_acct":      { "zh": "请输入设备端账号前8位", "en": "Enter the account's first 8 characters", "ru": "Введите первые 8 символов аккаунта" },
        "mb.err_qr_prefix":      { "zh": "获取二维码失败: ", "en": "Failed to get QR code: ", "ru": "Не удалось получить QR-код: " },

        // —— 账号管理 / 设备列表面板 ——
        "dev.loading_short":     { "zh": "加载中",         "en": "Loading",             "ru": "Загрузка" },
        "dev.refresh":           { "zh": "🔄 刷新",        "en": "🔄 Refresh",          "ru": "🔄 Обновить" },
        "dev.not_logged_in":     { "zh": "未登录",         "en": "Not logged in",       "ru": "Не вошли" },
        "dev.n_devices_mid":     { "zh": " 个设备，",      "en": " devices, ",          "ru": " устр., " },
        "dev.n_online_suffix":   { "zh": " 个在线",        "en": " online",             "ru": " онлайн" },
        "dev.no_bound_device":   { "zh": "未绑定设备",     "en": "No bound device",     "ru": "Нет привязок" },
        "dev.search_ph":         { "zh": "搜索设备：昵称 / 完整号 / 备注", "en": "Search: nickname / full ID / note", "ru": "Поиск: имя / ID / заметка" },
        "dev.bound_devices":     { "zh": "绑定的设备",     "en": "Bound devices",       "ru": "Привязанные устройства" },
        "dev.bound_devices_match_prefix": { "zh": "绑定的设备（匹配 ", "en": "Bound devices (match ", "ru": "Привязанные (совпад. " },
        "dev.unknown_device":    { "zh": "未知设备",       "en": "Unknown device",      "ru": "Неизв. устройство" },
        "dev.trial":             { "zh": "试用",           "en": "Trial",               "ru": "Пробный" },
        "dev.current_use":       { "zh": "当前使用",       "en": "In use",              "ru": "Исп." },
        "dev.remark_btn":        { "zh": "备注",           "en": "Note",                "ru": "Заметка" },
        "dev.change_pwd_btn":    { "zh": "修改密码",       "en": "Password",            "ru": "Пароль" },
        "dev.err_no_binding":    { "zh": "无法获取绑定信息，请刷新后重试", "en": "Cannot get binding info, refresh and retry", "ru": "Нет данных привязки, обновите и повторите" },
        "dev.no_bound_devices2": { "zh": "暂无绑定设备",   "en": "No bound devices",    "ru": "Нет привязанных устройств" },
        "dev.no_match_prefix":   { "zh": "没有匹配「",     "en": "No match for \"",     "ru": "Нет совпадений «" },
        "dev.no_match_suffix":   { "zh": "」的设备",       "en": "\"",                  "ru": "»" },
        "dev.loading_devices":   { "zh": "正在加载设备信息...", "en": "Loading device info...", "ru": "Загрузка устройств..." },
        "dev.toast_status_fail": { "zh": "获取设备状态失败", "en": "Failed to get device status", "ru": "Не удалось получить статус устройств" },
        "dev.toast_remark_ok":   { "zh": "备注设置成功",   "en": "Note saved",          "ru": "Заметка сохранена" },
        "dev.toast_remark_fail": { "zh": "设置备注失败: ", "en": "Failed to save note: ", "ru": "Не удалось сохранить заметку: " },
        "dev.toast_unbind_ok":   { "zh": "解绑成功: ",     "en": "Unbound: ",           "ru": "Отвязано: " },
        "dev.reason_cur_unbound":{ "zh": "当前拉流设备被解绑", "en": "Current streaming device unbound", "ru": "Текущее устройство отвязано" },
        "dev.toast_unbind_fail": { "zh": "解绑失败: (",    "en": "Unbind failed: (",    "ru": "Ошибка отвязки: (" },
        "dev.unbound_others_prefix": { "zh": " (已解绑 ",  "en": " (unbound ",          "ru": " (отвязано " },
        "dev.unbound_others_suffix": { "zh": " 个其他PC端)", "en": " other PCs)",       "ru": " других ПК)" },
        "dev.toast_chpwd_fail":  { "zh": "修改密码失败: ", "en": "Change password failed: ", "ru": "Ошибка смены пароля: " },
        "dev.toast_chlogin_ok":  { "zh": "登录密码修改成功", "en": "Login password changed", "ru": "Пароль входа изменён" },
        "dev.toast_chlogin_fail":{ "zh": "修改登录密码失败: ", "en": "Change login password failed: ", "ru": "Ошибка смены пароля входа: " },

        // —— 备注 / 修改密码 / 清空 / 解绑 / 切换账号弹框 ——
        "dlg.set_note_prefix":   { "zh": "设置备注 - ",    "en": "Set note - ",         "ru": "Заметка - " },
        "dlg.note_ph":           { "zh": "请输入备注（可为空）", "en": "Enter a note (optional)", "ru": "Введите заметку (необязательно)" },
        "dlg.change_pwd_title":  { "zh": "修改密码",       "en": "Change password",     "ru": "Смена пароля" },
        "dlg.device_prefix":     { "zh": "设备: ",         "en": "Device: ",            "ru": "Устройство: " },
        "dlg.cur_bind_code":     { "zh": "当前绑定码",     "en": "Current bind code",   "ru": "Текущий код привязки" },
        "dlg.cur_bind_code_ph":  { "zh": "请输入当前绑定码", "en": "Enter current bind code", "ru": "Введите текущий код привязки" },
        "dlg.new_login_pwd_opt": { "zh": "新登录密码（留空=不修改）", "en": "New password (blank = keep)", "ru": "Новый пароль (пусто = без изменений)" },
        "dlg.new_login_pwd_hint":{ "zh": "不填 = 登录密码保持不变", "en": "Blank = password unchanged", "ru": "Пусто = пароль без изменений" },
        "dlg.new_bind_code_opt": { "zh": "新绑定码（留空=保持当前）", "en": "New bind code (blank = keep)", "ru": "Новый код привязки (пусто = оставить)" },
        "dlg.new_bind_code_hint":{ "zh": "不填 = 绑定码保持当前", "en": "Blank = bind code unchanged", "ru": "Пусто = код привязки без изменений" },
        "dlg.confirm_change":    { "zh": "确认修改",       "en": "Confirm",             "ru": "Подтвердить" },
        "dlg.err_login_pwd_max20":{ "zh": "新登录密码最长20位", "en": "New password max 20 characters", "ru": "Новый пароль не более 20 символов" },
        "dlg.err_bind_code_max20":{ "zh": "新绑定码最长20位", "en": "New bind code max 20 characters", "ru": "Код привязки не более 20 символов" },
        "dlg.toast_nothing_changed":{ "zh": "未填写新密码，登录密码与绑定码保持不变", "en": "No new password entered; password and bind code unchanged", "ru": "Новый пароль не введён; пароль и код привязки без изменений" },
        "dlg.changing_pwd":      { "zh": "正在修改密码...", "en": "Changing password...", "ru": "Смена пароля..." },
        "dlg.account_prefix":    { "zh": "账号: ",         "en": "Account: ",           "ru": "Аккаунт: " },
        "dlg.cur_login_pwd":     { "zh": "当前登录密码",   "en": "Current password",    "ru": "Текущий пароль" },
        "dlg.cur_login_pwd_ph":  { "zh": "请输入当前登录密码", "en": "Enter current password", "ru": "Введите текущий пароль" },
        "dlg.new_login_pwd_120": { "zh": "新登录密码 (1-20位)", "en": "New password (1-20 chars)", "ru": "Новый пароль (1-20 символов)" },
        "dlg.new_login_pwd_ph":  { "zh": "请输入新登录密码", "en": "Enter new password",  "ru": "Введите новый пароль" },
        "dlg.confirm_new_login_pwd":{ "zh": "确认新登录密码", "en": "Confirm new password", "ru": "Подтвердите новый пароль" },
        "dlg.confirm_new_login_pwd_ph":{ "zh": "请再次输入新登录密码", "en": "Re-enter new password", "ru": "Повторите новый пароль" },
        "dlg.err_login_pwd_120": { "zh": "新登录密码长度需为1-20位", "en": "New password must be 1-20 characters", "ru": "Новый пароль: 1-20 символов" },
        "dlg.err_pwd_mismatch":  { "zh": "两次输入的新密码不一致", "en": "The two passwords do not match", "ru": "Пароли не совпадают" },
        "dlg.changing_login_pwd":{ "zh": "正在修改登录密码...", "en": "Changing password...", "ru": "Смена пароля..." },
        "dlg.confirm_clear":     { "zh": "确认清空",       "en": "Confirm clear",       "ru": "Очистить?" },
        "dlg.exit_app_title":    { "zh": "让手机退出程序", "en": "Close the phone app", "ru": "Закрыть приложение на телефоне" },
        "dlg.exit_app_body":     { "zh": "确定让手机退出程序吗？<br><font color='#E53935'>手机会停止推流并直接关闭 App（手机上不提示），要在手机上重新打开。</font>", "en": "Close the app on the phone?<br><font color='#E53935'>The phone stops streaming and the app closes without notice; it must be reopened on the phone.</font>", "ru": "Закрыть приложение на телефоне?<br><font color='#E53935'>Трансляция остановится, приложение закроется без уведомления; откройте его на телефоне заново.</font>" },
        "dlg.exit_app_ok":       { "zh": "退出程序",       "en": "Exit app",            "ru": "Закрыть" },
        "st.exit_app_sent":      { "zh": "已让手机退出程序", "en": "Exit command sent to the phone", "ru": "Команда закрытия отправлена" },
        "dlg.clear_confirm_body":{ "zh": "确定要清空所有抓拍内容吗？<br><font color='#E53935'>提示：按 空格键 可直接确认清空</font>", "en": "Clear all snapshots?<br><font color='#E53935'>Tip: press Space to confirm</font>", "ru": "Очистить все снимки?<br><font color='#E53935'>Подсказка: нажмите Пробел для подтверждения</font>" },
        "dlg.confirm_clear_space":{ "zh": "确认清空(空格键)", "en": "Confirm clear (Space)", "ru": "Очистить (Пробел)" },
        "dlg.confirm_unbind":    { "zh": "确认解绑",       "en": "Confirm unbind",      "ru": "Отвязать?" },
        "dlg.unbind_confirm_prefix":{ "zh": "确定要解绑设备「", "en": "Unbind device \"", "ru": "Отвязать устройство «" },
        "dlg.unbind_confirm_suffix":{ "zh": "」吗？\n解绑后需要重新在iOS端扫码或手动绑定。", "en": "\"?\nAfter unbinding you must scan or bind again on iOS.", "ru": "»?\nПосле отвязки нужно снова привязать на iOS." },
        "dlg.err_no_acct_pwd":   { "zh": "无法获取账号密码，请重新登录", "en": "Cannot get account password, please sign in again", "ru": "Не удалось получить пароль аккаунта, войдите снова" },
        "dlg.err_bind_id_invalid":{ "zh": "绑定ID无效",   "en": "Invalid binding ID",  "ru": "Неверный ID привязки" },
        "dlg.unbinding":         { "zh": "正在解绑...",    "en": "Unbinding...",        "ru": "Отвязка..." },
        "dlg.err_acct_expired":  { "zh": "不保存其他账号的密码，请退出登录后用该账号登录", "en": "Passwords of other accounts are not saved, sign out and sign in with that account", "ru": "Пароли других аккаунтов не сохраняются, выйдите и войдите под этим аккаунтом" },
        "dlg.switching_account": { "zh": "正在切换账号...", "en": "Switching account...", "ru": "Смена аккаунта..." },
        "dlg.switching_to_prefix":{ "zh": "正在切换到 ",   "en": "Switching to ",       "ru": "Переключение на " },
        "dlg.logged_out":        { "zh": "已退出登录",     "en": "Logged out",          "ru": "Выход выполнен" },

        // —— P2P 连接阶段 / 状态栏提示 ——
        "m.p2p_reconnecting":    { "zh": "切网重连中…",    "en": "Reconnecting (net switch)…", "ru": "Переподключение (смена сети)…" },
        "m.p2p_reconnecting_n":  { "zh": "重连中",         "en": "Reconnecting",        "ru": "Переподключение" },
        "m.p2p_reconnecting2":   { "zh": "重连中…",        "en": "Reconnecting…",       "ru": "Переподключение…" },
        "m.p2p_waiting_phone":   { "zh": "等待手机响应…",  "en": "Waiting for phone…",  "ru": "Ожидание телефона…" },
        "m.p2p_checking":        { "zh": "连通中…",        "en": "Connecting…",         "ru": "Соединение…" },
        "m.p2p_connecting":      { "zh": "连接中…",        "en": "Connecting…",         "ru": "Подключение…" },
        "m.p2p_reconnect_failed":{ "zh": "重连失败,请重试", "en": "Reconnect failed, retry", "ru": "Сбой, повторите" },
        "m.p2p_connect_failed":  { "zh": "连接失败",       "en": "Connection failed",   "ru": "Сбой подключения" },
        "m.p2p_disconnected":    { "zh": "已断开",         "en": "Disconnected",        "ru": "Отключено" },
        "st.dev_offline2":       { "zh": "设备已离线",     "en": "Device offline",      "ru": "Устройство офлайн" },
        "st.hw_accel_unavailable":{ "zh": "硬件加速不可用", "en": "Hardware acceleration unavailable", "ru": "Аппаратное ускорение недоступно" },
        "st.single_mode_title":  { "zh": "单人直连模式",   "en": "Single direct-connect mode", "ru": "Режим прямого подключения" },
        "st.single_mode_body":   { "zh": "该设备当前处于「单人直连(P2P)」模式，已被其他电脑连接占用。\n\n请等对方断开后重试，或让设备切换到多人线路。", "en": "This device is in single direct-connect (P2P) mode and is already in use by another PC.\n\nWait for it to disconnect and retry, or switch the device to a multi-viewer route.", "ru": "Устройство в режиме прямого подключения (P2P) и уже занято другим ПК.\n\nДождитесь отключения и повторите, или переключите устройство на многопользовательский маршрут." },
        "st.gst_error_prefix":   { "zh": "GStreamer 错误: ", "en": "GStreamer error: ", "ru": "Ошибка GStreamer: " },
        "st.device_occupied":    { "zh": "该设备正被其他电脑单人直连占用", "en": "This device is in direct-connect use by another PC", "ru": "Устройство занято прямым подключением другого ПК" },
        "st.webrtc_connected":   { "zh": "WebRTC 已连接 (GStreamer WebRTCBin)", "en": "WebRTC connected (GStreamer WebRTCBin)", "ru": "WebRTC подключён (GStreamer WebRTCBin)" },
        "st.webrtc_disconnected":{ "zh": "WebRTC 已断开", "en": "WebRTC disconnected",  "ru": "WebRTC отключён" },
        "st.exposure_tip":       { "zh": "不影响网速，数值越高每张图片拖影越小画面越暗\n超过光速会看到光闪，建议配合亮度使用", "en": "No bandwidth impact; higher = less motion blur but darker\nAbove light speed you'll see flashes; use with brightness", "ru": "Не влияет на сеть; выше — меньше смаза, но темнее\nВыше скорости света видны вспышки; используйте с яркостью" },
        "st.not_otg":            { "zh": "当前设备不是外接OTG摄像头", "en": "Current device is not an OTG camera", "ru": "Текущее устройство не является OTG-камерой" },
        "st.no_device":          { "zh": "未连接设备",     "en": "No device connected", "ru": "Устройство не подключено" },
        "st.admin_op":           { "zh": "后台管理员操作", "en": "Admin action",        "ru": "Действие администратора" },
        "st.rebind_auto":        { "zh": "原绑定设备已解绑，已自动切换到当前绑定设备", "en": "Previous device was unbound; switched to the current bound device", "ru": "Прежнее устройство отвязано; переключено на текущее" },
        "st.waiting_bind":       { "zh": "等待绑定设备...", "en": "Waiting to bind device...", "ru": "Ожидание привязки устройства..." },
        "st.stomp_connected":    { "zh": "STOMP 已连接",   "en": "STOMP connected",     "ru": "STOMP подключён" },
        "st.stomp_disconnected_prefix":{ "zh": "STOMP 断开: ", "en": "STOMP disconnected: ", "ru": "STOMP отключён: " },
        "st.signal_lost":        { "zh": "信令已断开（P2P 画面直连中，等待重连）", "en": "Signaling lost (P2P video still live, reconnecting)", "ru": "Сигнализация потеряна (видео P2P идёт, переподключение)" },
        "st.stomp_error_prefix": { "zh": "STOMP 错误: ",   "en": "STOMP error: ",       "ru": "Ошибка STOMP: " },
        "st.new_version_prefix": { "zh": "发现新版本 v",   "en": "New version v",       "ru": "Новая версия v" },
        "st.new_version_cur":    { "zh": "（当前 v",       "en": " (current v",         "ru": " (текущая v" },
        "st.new_version_suffix": { "zh": "），请更新 PC 端", "en": "), please update the PC app", "ru": "), обновите ПК-клиент" },
        "st.new_version_suffix2":{ "zh": "，请更新 PC 端", "en": ", please update the PC app", "ru": ", обновите ПК-клиент" },
        "st.login_failed_prefix":{ "zh": "登录失败: ",     "en": "Login failed: ",      "ru": "Ошибка входа: " },
        "st.offline_hint":       { "zh": "（PC 会一直显示设备离线，检查是否登录/切换到了正确的设备）", "en": "(The PC will keep showing device offline; check you signed in / switched to the right device)", "ru": "(ПК будет показывать офлайн; проверьте вход / правильное устройство)" },
        "st.connecting_video":   { "zh": "正在连接视频流...", "en": "Connecting video stream...", "ru": "Подключение видеопотока..." },
        "st.pick_device":        { "zh": "请选择要观看的手机", "en": "Please choose a phone to watch", "ru": "Выберите телефон для просмотра" },
        "pick.banner":           { "zh": "请点击下面要观看的手机，点击后才开始拉流", "en": "Click the phone you want to watch below to start the stream", "ru": "Нажмите на телефон ниже, чтобы начать просмотр" },
        "pick.hint":             { "zh": "还没选择手机，选好后才会开始拉流", "en": "No phone selected yet. The stream starts after you choose one", "ru": "Телефон не выбран. Трансляция начнётся после выбора" },
        "pick.btn":              { "zh": "选择手机", "en": "Choose phone", "ru": "Выбрать телефон" },
        "pick.row_tip":          { "zh": "点击观看", "en": "Click to watch", "ru": "Смотреть" },
        "st.device_not_online":  { "zh": "设备未上线",     "en": "Device not online",   "ru": "Устройство не в сети" },
        "st.ios_disconnected":   { "zh": "iOS 设备已断线", "en": "iOS device disconnected", "ru": "Устройство iOS отключилось" },
        "st.unbound_waiting":    { "zh": "设备已解绑，等待绑定新设备...", "en": "Device unbound, waiting to bind a new device...", "ru": "Устройство отвязано, ожидание новой привязки..." },
        "st.dev_pwd_updated":    { "zh": "设备端密码已更新，断开重登", "en": "Device password updated; reconnecting", "ru": "Пароль устройства обновлён; переподключение" },
        "st.dev_acct_updated":   { "zh": "设备端账号密码已更新，请重新登录", "en": "Device account/password updated; please sign in again", "ru": "Аккаунт/пароль устройства обновлён; войдите снова" },
        "st.battery_mid":        { "zh": "kbps | 电量: ",  "en": "kbps | Battery: ",    "ru": "kbps | Заряд: " },
        "st.dev_status_offline": { "zh": "📱 设备未上线",  "en": "📱 Device not online", "ru": "📱 Устройство не в сети" },
        "st.dev_status_unbound": { "zh": "📱 设备已解绑",  "en": "📱 Device unbound",   "ru": "📱 Устройство отвязано" },

        // —— 列预览 / 全屏查看 提示条 ——
        "g.hint_fullscreen_prefix":{ "zh": "左键/滚轮↑: 上一帧 | 右键/滚轮↓: 下一帧 | S+滚轮: 缩放 | ", "en": "L-click/Wheel↑: prev | R-click/Wheel↓: next | S+Wheel: zoom | ", "ru": "ЛКМ/колесо↑: пред | ПКМ/колесо↓: след | S+колесо: зум | " },
        "g.hint_fullscreen_suffix":{ "zh": ": 全屏/半屏 | Esc: 关闭", "en": ": full/half | Esc: close", "ru": ": экран/полэкрана | Esc: закрыть" },
        "g.col_prefix":          { "zh": "第 ",           "en": "Col ",                "ru": "Столбец " },
        "g.col_mid":             { "zh": " 列  （共 ",     "en": "  (",                 "ru": "  (всего " },
        "g.col_suffix":          { "zh": " 张）",         "en": ")",                   "ru": ")" },
        "g.stretch_on":          { "zh": "拉伸:开",        "en": "Stretch: on",         "ru": "Растяж.: вкл" },
        "g.stretch_off":         { "zh": "拉伸:关",        "en": "Stretch: off",        "ru": "Растяж.: выкл" },
        "g.press_a_zoom":        { "zh": "按 A 放大",      "en": "Press A to zoom",     "ru": "A — увеличить" },
        "g.hint_grid":           { "zh": "左键/滚轮↑: 上一帧 | 右键/滚轮↓: 下一帧 | ←→: 切帧(全部) | S+滚轮: 缩放 | A: 放大 | Z/X: 上/下列 | Esc: 关闭", "en": "L-click/Wheel↑: prev | R-click/Wheel↓: next | ←→: frame (all) | S+Wheel: zoom | A: zoom | Z/X: up/down col | Esc: close", "ru": "ЛКМ/колесо↑: пред | ПКМ/колесо↓: след | ←→: кадр (все) | S+колесо: зум | A: увелич | Z/X: столбец | Esc: закрыть" },
        "g.hint_fullscreen2":    { "zh": "左键/滚轮↑: 上一帧 | 右键/滚轮↓: 下一帧 | ←→: 切帧 | S+滚轮: 缩放 | 放大后左键拖动: 平移 | A/Esc: 关闭", "en": "L-click/Wheel↑: prev | R-click/Wheel↓: next | ←→: frame | S+Wheel: zoom | drag when zoomed: pan | A/Esc: close", "ru": "ЛКМ/колесо↑: пред | ПКМ/колесо↓: след | ←→: кадр | S+колесо: зум | тащить при зуме: сдвиг | A/Esc: закрыть" },
        "flt.group_prefix":      { "zh": "组",             "en": "G",                   "ru": "Гр" },

        // —— 内核测试浮窗 ——
        "kt.title_desc":         { "zh": "内核测试 · Chromium · 拖标题移动 / 拖右下角缩放 / 对比下方 GStreamer", "en": "Engine test · Chromium · drag title to move / drag corner to resize / compare GStreamer below", "ru": "Тест движка · Chromium · тащите заголовок / угол для размера / сравните GStreamer ниже" },
        "kt.not_enabled":        { "zh": "未启用内核测试：Qt WebEngine 模块缺失或未编译。\n请确认 CMake 检测到 WebEngineQuick 并重新构建。", "en": "Engine test disabled: Qt WebEngine module missing or not built.\nEnsure CMake detected WebEngineQuick and rebuild.", "ru": "Тест движка отключён: модуль Qt WebEngine отсутствует или не собран.\nУбедитесь, что CMake нашёл WebEngineQuick, и пересоберите." },

        // —— 画质名（显示用，逻辑仍用中文标识符）——
        "m.q_current":           { "zh": "当前",           "en": "Current",             "ru": "Текущий" },
        "m.q_not_support":       { "zh": "会员不支持",     "en": " plan does not support ", "ru": " тариф не поддерживает " },
        "m.q_please_upgrade":    { "zh": "画质，请升级会员", "en": " quality, please upgrade your plan", "ru": " качество, обновите тариф" },
        "q.low":                 { "zh": "超低网",         "en": "Low net",             "ru": "Слаб. сеть" },
        "q.hd":                  { "zh": "高清",           "en": "HD",                  "ru": "HD" },
        "q.uhd":                 { "zh": "超清",           "en": "Ultra HD",            "ru": "Ultra HD" },
        "q.hfps":                { "zh": "超高帧",         "en": "High FPS",            "ru": "Выс. FPS" },
        "q.p4k":                 { "zh": "超高清",         "en": "4K",                  "ru": "4K" },
        "q.ufps":                { "zh": "超快帧",         "en": "Ultra FPS",           "ru": "Сверх FPS" }
    })
}
