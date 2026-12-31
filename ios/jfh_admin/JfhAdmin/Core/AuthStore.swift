import Foundation

/// 登录状态 + 当前子帐户的资料、权限、配额
@MainActor
final class AuthStore: ObservableObject {
    static let shared = AuthStore()

    @Published private(set) var isLoggedIn = false
    /// 打开 App 先显示记事本，写对了那句话才到登录页。不存下来：重新打开 App、退出登录又回到记事本
    @Published private(set) var unlocked = false
    /// /agent/profile 的返回：配额是所属二级代理的，permissions 是本子帐户的实际权限
    @Published private(set) var profile: JSON?
    @Published private(set) var profileError: String?
    /// 被动退出登录（被禁用 / 密码被改 / 过期），登录页弹「请联系客服」，不显示具体原因
    @Published var kickedOut = false

    private(set) var token: String?
    private var permissions: [String: Int] = [:]
    private var tokenDeadline = Date.distantPast
    private var reloginTask: Task<Void, Error>?

    private enum Key {
        static let token = "token"
        static let password = "password"
        static let username = "admin_username"
        static let deadline = "admin_token_deadline"
    }

    private init() {
        token = Keychain.get(Key.token)
        tokenDeadline = Date(timeIntervalSince1970: UserDefaults.standard.double(forKey: Key.deadline))
        isLoggedIn = token != nil
    }

    // MARK: - 权限

    /// 开关型权限
    func can(_ key: String) -> Bool { return (permissions[key] ?? 0) > 0 }

    /// 范围型权限：0 无 / 1 名下 / 2 全网
    func scope(_ key: String) -> Int { return permissions[key] ?? 0 }

    var canSearchMember: Bool { return can("canManageMembers") || can("canActivateMembers") }
    var canPcPage: Bool { return can("canUsePc") || can("canChangePcLevel") || can("canChangePcExpire") || can("permPcRename") || can("permPcPassword") }
    var canDevicePage: Bool { return scope("permResetOverride") > 0 || scope("permStreamNode") > 0 }

    // MARK: - 资料

    var savedUsername: String { return UserDefaults.standard.string(forKey: Key.username) ?? "" }
    var hasSavedPassword: Bool { return Keychain.get(Key.password) != nil }

    var displayName: String {
        guard let p = profile else { return savedUsername }
        if p["accountKind"].string == "agent" {
            return p["nickname"].string ?? p["username"].string ?? savedUsername
        }
        return p["subNickname"].string ?? p["subUsername"].string ?? savedUsername
    }

    var agentName: String { return profile?["agentName"].text ?? "" }

    /// 子帐户能操作哪些会员（二级代理在子帐户里设的）
    var scopeText: String {
        if can("scopeGlobal") { return "全网的会员" }
        return can("scopeAllStaff") ? "全部员工开通的会员" : "只有自己开通的会员"
    }

    /// 二级代理本人登录（而不是它名下的子帐户）
    var isAgent: Bool { return profile?["accountKind"].string == "agent" }

    /// 二级代理能不能管理自己的子帐户（总后台可关）；子帐户登录时恒为 false
    var canManageSubAccounts: Bool { return profile?["canManageSubAccounts"].bool ?? false }

    /// 能不能过户：开了过户权限；二级代理本人在自己的子帐户之间换不用另外开（后端 AgentTransferService.canTransfer 同一口径）
    var canTransferOwner: Bool { return can("permOwnerTransfer") || canManageSubAccounts }

    /// 二级代理能不能管理下级代理（总后台单独开通，默认关）；子帐户永远没有
    var canManageAgents: Bool { return isAgent && (profile?["canManageAgents"].bool ?? false) }

    /// 日志里会记成的样子
    var identityText: String {
        if isAgent { return "二级代理(\(displayName))" }
        return "子帐户(\(displayName))-二级代理(\(agentName))"
    }

    func quota(_ key: String) -> Int { return profile?[key].int ?? 0 }

    func refreshProfile() async {
        guard isLoggedIn else { return }
        do {
            let json = try await APIClient.shared.get("/agent/profile")
            guard isLoggedIn else { return }
            permissions = json["permissions"].intMap
            Level.five = json["level5Name"].string ?? Level.five
            profile = json
            profileError = nil
        } catch is CancellationError {
            return
        } catch {
            profileError = error.localizedDescription
        }
    }

    // MARK: - 从记事本到登录页

    /// 整条记事就是这一句才算，前后的空格、换行、标点不管
    nonisolated static func isUnlockPhrase(_ text: String) -> Bool {
        let ignored = CharacterSet.whitespacesAndNewlines.union(.punctuationCharacters)
        return text.components(separatedBy: ignored).joined() == "我是后端管理"
    }

    func unlock() { unlocked = true }

    // MARK: - 登录

    func login(username: String, password: String) async throws {
        let json = try await APIClient.shared.login(username: username, password: password)
        UserDefaults.standard.set(username, forKey: Key.username)
        // 后端凭证只有 24 小时，存着密码才能自动续登；退出登录时清掉
        Keychain.set(password, for: Key.password)
        try accept(json)
        kickedOut = false
        await refreshProfile()
    }

    func changePassword(old: String, new: String) async throws {
        // 二级代理走 /agent/change-password，子帐户走 /agent/sub/change-password
        let path = isAgent ? "/agent/change-password" : "/agent/sub/change-password"
        let json = try await APIClient.shared.post(path, ["oldPassword": old, "newPassword": new])
        if hasSavedPassword { Keychain.set(new, for: Key.password) }
        // 二级代理改密码接口不返回新 token（只返回 message），沿用当前登录即可
        if json["token"].string != nil { try accept(json) }
    }

    func logout(kicked: Bool) {
        token = nil
        Keychain.set(nil, for: Key.token)
        // 被动退出（密码被改 / 被禁用）时存的密码已经没用了；自己点退出的也一起清
        Keychain.set(nil, for: Key.password)
        UserDefaults.standard.removeObject(forKey: Key.deadline)
        tokenDeadline = Date.distantPast
        permissions = [:]
        profile = nil
        profileError = nil
        kickedOut = kicked
        unlocked = false
        isLoggedIn = false
    }

    private func accept(_ json: JSON) throws {
        guard let newToken = json["token"].string else {
            throw APIError(status: 0, message: "登录返回异常，请稍后再试")
        }
        token = newToken
        Keychain.set(newToken, for: Key.token)
        // 用「有效时长」推算本机上的到期时刻，手机时间不准也不受影响
        tokenDeadline = Date().addingTimeInterval(AuthStore.lifetime(of: newToken))
        UserDefaults.standard.set(tokenDeadline.timeIntervalSince1970, forKey: Key.deadline)
        isLoggedIn = true
    }

    // MARK: - 过期自动续登（后端凭证 24 小时有效）

    var tokenExpiringSoon: Bool {
        return token != nil && Date().addingTimeInterval(300) > tokenDeadline
    }

    /// 用存着的密码重新登录；同时有多个请求过期时只登录一次
    func relogin() async throws {
        if let running = reloginTask {
            return try await running.value
        }
        let task = Task { try await self.performRelogin() }
        reloginTask = task
        defer { reloginTask = nil }
        try await task.value
    }

    private func performRelogin() async throws {
        guard let password = Keychain.get(Key.password), !savedUsername.isEmpty else {
            logout(kicked: true)
            throw CancellationError()
        }
        do {
            try accept(try await APIClient.shared.login(username: savedUsername, password: password))
        } catch let error as APIError {
            // 400 = 密码不对 / 被禁用；没网、被限流、服务器忙时保留登录状态，下次再试
            if error.status == 400 {
                logout(kicked: true)
                throw CancellationError()
            }
            throw error
        }
    }

    private static func lifetime(of token: String) -> TimeInterval {
        let fallback: TimeInterval = 23 * 3600
        let parts = token.split(separator: ".")
        guard parts.count == 3 else { return fallback }
        var base64 = String(parts[1]).replacingOccurrences(of: "-", with: "+").replacingOccurrences(of: "_", with: "/")
        while base64.count % 4 != 0 { base64 += "=" }
        guard let data = Data(base64Encoded: base64) else { return fallback }
        let json = JSON(try? JSONSerialization.jsonObject(with: data))
        let seconds = json["exp"].int - json["iat"].int
        return seconds > 0 ? TimeInterval(seconds) : fallback
    }
}
