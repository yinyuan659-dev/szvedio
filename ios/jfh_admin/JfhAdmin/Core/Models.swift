import Foundation

enum Level {
    /// 第 5 级名字总后台可以改，登录后从 profile 里取
    static var five = "超超高帧"

    static func name(_ level: Int?) -> String {
        switch level ?? 0 {
        case 0: return "试用"
        case 1: return "高清"
        case 2: return "超清"
        case 3: return "超高清"
        case 4: return "超高帧"
        case 5: return five
        default: return "未知"
        }
    }

    /// 激活码类型
    static func codeTypeName(_ type: Int) -> String {
        switch type {
        case 1: return "普通激活码"
        case 2: return "升级码"
        case 3: return "日试用码"
        case 4: return "OTG码"
        case 5: return "SRT全码"
        case 6: return "OTG升级码"
        default: return "-"
        }
    }

    /// 配额类型编号，和后端 AgentService.allocateQuota 一致
    static func quotaTypeName(_ type: Int) -> String {
        switch type {
        case 1...4: return name(type)
        case 5: return "超清升级"
        case 6: return "超高清升级"
        case 7: return "超高帧升级"
        case 8: return "日试用"
        case 9: return "移机"
        case 10: return "PC至尊版"
        case 11: return "OTG码(旧)"
        case 12: return "SRT全码"
        case 13...16: return "OTG-\(type - 12)"
        case 17: return five
        case 18: return five + "升级"
        case 19: return "PC原画质"
        case 20...22: return "OTG-\(type - 18)升级"
        default: return "类型\(type)"
        }
    }
}

enum Format {
    /// 后端时间是北京时间、不带时区，如 2026-12-24T05:35:13.757
    static func time(_ value: String?) -> String {
        guard let value = value else { return "-" }
        return String(value.replacingOccurrences(of: "T", with: " ").prefix(16))
    }

    static func gb(_ mb: Int) -> String {
        let value = Double(mb) / 1024
        return value == value.rounded() ? "\(Int(value))GB" : String(format: "%.2fGB", value)
    }

    static func serverDate(_ value: String?) -> Date? {
        guard var text = value else { return nil }
        if text.count == 16 { text += ":00" }   // 整分钟时后端可能不带秒
        return serverFormatter.date(from: String(text.prefix(19)))
    }

    static func serverString(_ date: Date) -> String { return serverFormatter.string(from: date) }

    /// 搜索条件用，精确到分
    static func serverMinute(_ date: Date) -> String { return time(serverString(date)) }

    static let beijing = TimeZone(identifier: "Asia/Shanghai") ?? .current

    private static let beijingCalendar: Calendar = {
        var c = Calendar(identifier: .gregorian)
        c.timeZone = beijing
        return c
    }()

    /// 北京时间某天的 0 点
    static func dayStart(daysAgo: Int = 0) -> Date {
        let today = beijingCalendar.startOfDay(for: Date())
        return beijingCalendar.date(byAdding: .day, value: -daysAgo, to: today) ?? today
    }

    /// 北京时间今天的 23:59
    static func dayEnd() -> Date { return dayStart().addingTimeInterval(24 * 3600 - 60) }

    /// 北京时间本月 1 号的 0 点
    static func monthStart() -> Date {
        return beijingCalendar.dateInterval(of: .month, for: Date())?.start ?? dayStart()
    }

    private static let serverFormatter: DateFormatter = {
        let f = DateFormatter()
        f.locale = Locale(identifier: "en_US_POSIX")
        f.timeZone = beijing
        f.dateFormat = "yyyy-MM-dd'T'HH:mm:ss"
        return f
    }()
}

/// 会员：列表接口和按昵称搜索接口共用（搜索接口没有的字段就是默认值）
struct Member: Identifiable {
    let id: Int
    let nickname: String
    let deviceId: String
    let banned: Bool
    let activated: Bool
    let level: Int
    let openedAt: String?
    let expireAt: String?
    let lastLoginAt: String?
    let lastLoginIp: String?
    let createdAt: String?
    let password: String?
    let secondaryPassword: String?
    /// 备注：账号现在谁在用，不跟着会员走
    let remark: String?
    /// 账号所属人备注：会员是谁的，移机跟着会员走
    let ownerRemark: String?
    let dailyTrialCount: Int
    let points: Int
    /// 以前单独开的 SRT码还没到期（原画质 / 日试用自带的不算）；到期自动没
    let srtCode: Bool
    let srtCodeExpireAt: String?
    /// 会员叠加的日试用到什么时候（原等级和到期不变，到点自动没）；没有 = nil
    let trialCardExpireAt: String?
    /// 两种日试用混着叠时，其中不扣流量到什么时候；没有 = nil
    let trialFreeUntil: String?
    /// 不能开日试用的原因（正在日试用、已是原画质、在别的代理名下）；只有按昵称查找时后端才给
    let dailyTrialBlock: String?
    let canDailyTrial: Bool
    // 自己名下的才有：开通用的码类型、开通时的等级、谁开通的
    let openCodeType: Int
    let openLevel: Int
    let openedBy: String?
    /// 子帐户之间过户过的：现在归谁；没过户过 = nil（过户选人页里一定有）
    let heldBy: String?
    // 这一行能做什么由后端按「权限 + 是不是名下」算好
    let canViewPassword: Bool
    let canDeviceOps: Bool
    let canResetPassword: Bool
    let canRemark: Bool
    let canBan: Bool
    let canViewTransferLog: Bool
    let canUpgrade: Bool
    let canChangeLevel: Bool
    let canTransferOwner: Bool
    /// 过户时：现在不在自己名下
    let foreign: Bool

    init(_ j: JSON) {
        id = j["id"].int
        nickname = j["nickname"].string ?? "（无昵称）"
        deviceId = j["deviceId"].text
        banned = j["banned"].bool
        activated = j["activated"].int == 1
        level = j["activationLevel"].int
        openedAt = j["activationTime"].string
        expireAt = j["activationExpireAt"].string
        lastLoginAt = j["lastLoginAt"].string
        lastLoginIp = j["lastLoginIp"].string
        createdAt = j["createdAt"].string
        password = j["passwordPlain"].string
        secondaryPassword = j["secondaryPasswordPlain"].string
        remark = j["remark"].string
        ownerRemark = j["ownerRemark"].string
        dailyTrialCount = j["dailyTrialCount"].int
        points = j["points"].int
        srtCode = j["srtFullActivated"].int == 1
        srtCodeExpireAt = j["srtFullExpireAt"].string
        trialCardExpireAt = j["trialCardExpireAt"].string
        trialFreeUntil = j["trialFreeUntil"].string
        dailyTrialBlock = j["dailyTrialBlock"].string
        canDailyTrial = j["canDailyTrial"].bool
        openCodeType = j["openCodeType"].int
        openLevel = j["openLevel"].int
        openedBy = j["openedBy"].string
        heldBy = j["heldBy"].string
        canViewPassword = j["canViewPassword"].bool
        canDeviceOps = j["canDeviceOps"].bool
        canResetPassword = j["canResetPassword"].bool
        canRemark = j["canRemark"].bool
        canBan = j["canBan"].bool
        canViewTransferLog = j["canViewTransferLog"].bool
        canUpgrade = j["canUpgrade"].bool
        canChangeLevel = j["canChangeLevel"].bool
        canTransferOwner = j["canTransferOwner"].bool
        foreign = j["foreign"].bool || j["transferForeign"].bool
    }

    /// OTG 专版账号：开通 / 升级扣 OTG 配额，最高 OTG-4
    var isOtg: Bool {
        let d = deviceId.lowercased()
        return d.hasPrefix("android") && d.hasSuffix("otg")
    }

    var maxLevel: Int { return isOtg ? 4 : 5 }

    /// 叫法和网页后台一致
    var platform: String {
        let d = deviceId.lowercased()
        if d.isEmpty { return "-" }
        if !d.hasPrefix("android") { return "iOS" }
        if d.hasSuffix("otg") { return "Android-otg" }
        if d.hasPrefix("androidsrt") { return "Android-srt" }
        if d.hasPrefix("androidjfq") { return "Android-jfq" }
        if d.hasPrefix("androidcs") { return "Android-cs" }
        return "Android"
    }

    var levelText: String { return activated ? Level.name(level) : "未激活" }

    /// 怎么开通的，如「普通激活码」「普通激活码，高清升级上来的」
    var openText: String? {
        guard activated, openCodeType > 0 else { return nil }
        return Level.codeTypeName(openCodeType) + (openLevel > 0 && openLevel < level ? "，\(Level.name(openLevel))升级上来的" : "")
    }
}
