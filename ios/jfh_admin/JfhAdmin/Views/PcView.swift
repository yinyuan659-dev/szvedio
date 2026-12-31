import SwiftUI

struct PcUser: Identifiable {
    let id: Int
    let nickname: String
    let levelName: String
    let expireAt: String?
    let valid: Bool
    let supreme: Bool
    let originalActive: Bool
    let originalExpireAt: String?
    let banned: Bool
    // 自己开通 / 操作过的才有
    let remark: String?
    let deviceId: String?
    let openedAt: String?
    let createdAt: String?
    let lastLoginAt: String?
    // 这个账号能不能看密码由后端按「查看 PC 密码」权限 + 是不是名下算好，不能看就不返回
    let canViewPassword: Bool
    let password: String?
    let secondaryPassword: String?

    init(_ j: JSON) {
        id = j["id"].int
        nickname = j["nickname"].string ?? "（无昵称）"
        levelName = j["pcActivationLevelName"].string ?? "豪华版"
        expireAt = j["pcActivationExpireAt"].string
        valid = j["pcActivationValid"].bool
        supreme = j["pcActivationLevel"].int == 2
        originalActive = j["pcOriginalActive"].bool
        originalExpireAt = j["pcOriginalExpireAt"].string
        banned = j["banned"].bool
        remark = j["remark"].string
        deviceId = j["deviceId"].string
        openedAt = j["pcActivationTime"].string
        createdAt = j["createdAt"].string
        lastLoginAt = j["lastLoginAt"].string
        canViewPassword = j["canViewPassword"].bool
        password = j["passwordPlain"].string
        secondaryPassword = j["secondaryPasswordPlain"].string
    }

    @MainActor
    static func load(_ id: Int) async throws -> PcUser? {
        let json = try await APIClient.shared.get("/agent/pc-codes/users", ["userId": "\(id)", "page": "0", "size": "1"])
        return json["content"].array.first.map { PcUser($0) }
    }
}

struct PcView: View {
    @EnvironmentObject private var auth: AuthStore
    @StateObject private var pager = Pager<PcUser>()
    @State private var keyword = ""
    @State private var searched = ""
    @State private var filter = FilterValue()
    @State private var filtering = false
    @State private var loaded = false
    /// 详情页改过东西，回到列表时再刷新（和会员列表一样）
    @State private var stale = false

    var body: some View {
        VStack(spacing: 0) {
            Text("剩余配额：PC至尊版 \(auth.quota("quotaPcSupreme"))，PC原画质 \(auth.quota("quotaPcOriginal"))")
                .font(.footnote)
                .foregroundColor(.secondary)
                .padding(.vertical, 8)
            PagedList(pager: pager, emptyText: searched.isEmpty && filter.count == 0 ? "还没有开通过 PC 账号，可以搜索昵称或账号" : "没有找到") { user in
                NavigationLink(destination: PcUserView(user: user) { changed() }) { PcUserRow(user: user) }
            }
        }
        .searchable(text: $keyword, placement: .navigationBarDrawer(displayMode: .always), prompt: "昵称 / 账号 / 设备号 / 备注")
        .onSubmit(of: .search) { search() }
        .onChange(of: keyword) { value in
            if value.isEmpty && !searched.isEmpty { search() }
        }
        .navigationTitle("PC 端账号")
        .navigationBarTitleDisplayMode(.inline)
        .toolbar {
            ToolbarItem(placement: .navigationBarTrailing) {
                FilterButton(count: filter.count) { filtering = true }
            }
        }
        .sheet(isPresented: $filtering) {
            FilterSheet(items: [.pcKeywordField, .pcLevel,
                                FilterItem("status", "状态", [FilterOption("valid", "有效期内"), FilterOption("expired", "已过期"), FilterOption("original", "已开原画质")]),
                                .banned],
                        timeFields: FilterItem.timeFields, value: filter) { value in
                filter = value
                search()
            }
        }
        .onAppear {
            if !loaded {
                loaded = true
                search()
            } else if stale {
                stale = false
                Task { await pager.reload() }
            }
        }
    }

    private func search() {
        searched = keyword.trimmed
        let conditions = filter.query(keyword: searched)
        Task {
            await pager.start { page, size in
                let json = try await APIClient.shared.get("/agent/pc-codes/users", paged: conditions, page, size)
                return (json["content"].array.map { PcUser($0) }, json["totalElements"].int)
            }
        }
    }

    private func changed() {
        stale = true
        Task { await auth.refreshProfile() }
    }
}

struct PcUserRow: View {
    let user: PcUser

    var body: some View {
        VStack(alignment: .leading, spacing: 4) {
            HStack(spacing: 6) {
                Text(user.nickname).font(.headline).lineLimit(1)
                Spacer(minLength: 8)
                if user.banned { Tag(text: "封禁", color: .red) }
                if user.originalActive { Tag(text: "原画质", color: .green) }
                Tag(text: user.levelName, color: user.supreme ? .orange : .blue)
            }
            PeriodText(openedAt: user.openedAt, expireAt: user.expireAt)
            Text("备注：" + (user.remark ?? "-")).font(.footnote).foregroundColor(.secondary).lineLimit(2)
        }
        .padding(.vertical, 2)
    }
}

/// 从日志点进来：先按 ID 取到账号再显示
struct PcUserLoaderView: View {
    @EnvironmentObject private var auth: AuthStore
    let userId: Int
    @State private var user: PcUser?
    @State private var errorText: String?

    var body: some View {
        Group {
            if let user = user {
                PcUserView(user: user) { Task { await auth.refreshProfile() } }
            } else if let text = errorText {
                Text(text).foregroundColor(.secondary)
            } else {
                ProgressView()
            }
        }
        .navigationTitle(user?.nickname ?? "PC 账号")
        .navigationBarTitleDisplayMode(.inline)
        .task { await load() }
    }

    @MainActor
    private func load() async {
        guard user == nil else { return }
        do {
            user = try await PcUser.load(userId)
            if user == nil { errorText = "没有找到这个账号，可能已经删除" }
        } catch is CancellationError {
            return
        } catch {
            errorText = error.localizedDescription
        }
    }
}

struct PcUserView: View {
    @EnvironmentObject private var auth: AuthStore
    @Environment(\.dismiss) private var dismiss
    @StateObject private var runner = ActionRunner()
    @State private var level = 2
    @State private var months = 12
    @State private var expireDate: Date
    @State private var newUsername = ""
    @State private var newNickname = ""
    @State private var newPassword = ""
    @State private var showPassword = false
    private let user: PcUser
    private let onChanged: () -> Void

    init(user: PcUser, onChanged: @escaping () -> Void) {
        self.user = user
        self.onChanged = onChanged
        _expireDate = State(initialValue: Format.serverDate(user.expireAt) ?? Date())
    }

    var body: some View {
        Form {
            Section {
                InfoRow("昵称", user.nickname)
                InfoRow("等级", user.levelName + (user.supreme && !user.valid ? "（已过期）" : ""))
                InfoRow("开通时间", Format.time(user.openedAt))
                InfoRow("到期时间", Format.time(user.expireAt))
                InfoRow("PC原画质", user.originalActive ? "到 " + Format.time(user.originalExpireAt) : "未开通")
                InfoRow("状态", user.banned ? "已封禁" : "正常")
                InfoRow("备注", user.remark)
                InfoRow("设备号", user.deviceId)
                InfoRow("最近登录", Format.time(user.lastLoginAt))
                InfoRow("注册时间", Format.time(user.createdAt))
            }
            if user.canViewPassword {
                Section("密码") {
                    if showPassword {
                        InfoRow("登录密码", user.password ?? "未记录")
                        InfoRow("二级密码", user.secondaryPassword ?? "未开启")
                    } else {
                        Button("显示密码") { showPassword = true }
                    }
                }
            }
            if auth.can("canUsePc") { upgradeSection }
            if auth.can("canChangePcLevel") { levelSection }
            if auth.can("canChangePcExpire") { expireSection }
            if auth.can("permPcRename") { renameSection }
        }
        .navigationTitle(user.nickname)
        .navigationBarTitleDisplayMode(.inline)
        .feedback(runner)
    }

    private var upgradeSection: some View {
        Section {
            Button("升级至尊版（剩 \(auth.quota("quotaPcSupreme"))）") {
                runner.ask("把 \(user.nickname) 升级到至尊版？", message: "扣 1 个 PC至尊版配额，时长按后台默认。", button: "确认升级") {
                    send("/agent/pc-codes/upgrade-user", ["userId": user.id], fallback: "升级成功")
                }
            }
            .disabled(auth.quota("quotaPcSupreme") <= 0 || (user.supreme && user.valid))
            Button("\(user.originalActive ? "续期" : "开通") PC原画质（剩 \(auth.quota("quotaPcOriginal"))）") {
                runner.ask("给 \(user.nickname) \(user.originalActive ? "续期" : "开通") PC原画质？", message: "扣 1 个 PC原画质配额，时长按后台默认。", button: "确认") {
                    send("/agent/pc-original/\(user.id)", [:], fallback: "PC原画质已开通")
                }
            }
            .disabled(auth.quota("quotaPcOriginal") <= 0)
        } header: {
            Text("升级")
        } footer: {
            if user.supreme && user.valid { Text("已经是有效的至尊版，不用再升。") }
        }
    }

    private var levelSection: some View {
        Section {
            Picker("等级", selection: $level) {
                Text("豪华版").tag(1)
                Text("至尊版").tag(2)
            }
            Stepper("时长 \(months) 个月", value: $months, in: 1...120)
            Button("保存等级") {
                runner.ask("修改 \(user.nickname) 的 PC 等级？", message: "\(level == 2 ? "至尊版" : "豪华版")，\(months) 个月。不扣配额。", button: "确认修改") {
                    send("/agent/pc-codes/change-level", ["userId": user.id, "level": level, "durationMonths": months], fallback: "等级修改成功")
                }
            }
        } header: {
            Text("改等级")
        }
    }

    private var expireSection: some View {
        Section {
            DatePicker("到期时间", selection: $expireDate)
                .environment(\.timeZone, TimeZone(identifier: "Asia/Shanghai") ?? .current)
            Button("保存到期时间") {
                let value = Format.serverString(expireDate)
                runner.ask("修改 \(user.nickname) 的到期时间？", message: "改为 \(Format.time(value))。不扣配额。", button: "确认修改") {
                    send("/agent/pc-codes/change-expire", ["userId": user.id, "expireAt": value], fallback: "到期时间修改成功")
                }
            }
        } header: {
            Text("改到期时间（北京时间）")
        }
    }

    private var renameSection: some View {
        Section {
            TextField("新账号，11-24 位字母数字", text: $newUsername).plainInput()
            TextField("新昵称", text: $newNickname).plainInput()
            TextField("新登录密码", text: $newPassword).plainInput()
            Button("保存账号修改") {
                runner.ask("修改 \(user.nickname) 的账号信息？", message: "改了账号或密码后，旧账号会立刻下线。", button: "确认修改", destructive: true) {
                    var body: [String: Any] = [:]
                    if !newUsername.trimmed.isEmpty { body["newUsername"] = newUsername.trimmed }
                    if !newNickname.trimmed.isEmpty { body["newNickname"] = newNickname.trimmed }
                    if !newPassword.trimmed.isEmpty { body["newPassword"] = newPassword.trimmed }
                    send("/agent/pc-accounts/\(user.id)/rename", body, fallback: "已修改")
                }
            }
            .disabled(newUsername.trimmed.isEmpty && newNickname.trimmed.isEmpty && newPassword.trimmed.isEmpty)
        } header: {
            Text("修改账号")
        } footer: {
            Text("只填要改的，留空的不变。用于应对泄露的 PC 账号。")
        }
    }

    private func send(_ path: String, _ body: [String: Any], fallback: String) {
        runner.run {
            let json = try await APIClient.shared.post(path, body)
            return json["message"].string ?? fallback
        } after: {
            onChanged()
            dismiss()
        }
    }
}
