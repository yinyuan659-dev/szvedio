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

    init(_ j: JSON) {
        id = j["id"].int
        nickname = j["nickname"].string ?? "（无昵称）"
        levelName = j["pcActivationLevelName"].string ?? "豪华版"
        expireAt = j["pcActivationExpireAt"].string
        valid = j["pcActivationValid"].bool
        supreme = j["pcActivationLevel"].int == 2
        originalActive = j["pcOriginalActive"].bool
        originalExpireAt = j["pcOriginalExpireAt"].string
    }
}

struct PcView: View {
    @EnvironmentObject private var auth: AuthStore
    @StateObject private var runner = ActionRunner()
    @State private var keyword = ""
    @State private var users: [PcUser] = []
    @State private var searched = false

    var body: some View {
        List {
            Section {
                HStack {
                    TextField("PC 账号或昵称", text: $keyword)
                        .plainInput()
                        .submitLabel(.search)
                        .onSubmit(search)
                    Button("搜索", action: search).disabled(keyword.trimmed.isEmpty)
                }
            } footer: {
                Text("剩余配额：PC至尊版 \(auth.quota("quotaPcSupreme"))，PC原画质 \(auth.quota("quotaPcOriginal"))")
            }
            if searched && users.isEmpty {
                Text("没有找到").foregroundColor(.secondary)
            }
            ForEach(users) { user in
                NavigationLink(destination: PcUserView(user: user, onChanged: reload)) {
                    VStack(alignment: .leading, spacing: 4) {
                        HStack {
                            Text(user.nickname).font(.headline)
                            Spacer()
                            Tag(text: user.levelName, color: user.supreme ? .orange : .blue)
                        }
                        Text("到期 \(Format.time(user.expireAt))" + (user.originalActive ? " · 原画质已开通" : ""))
                            .font(.footnote)
                            .foregroundColor(.secondary)
                    }
                    .padding(.vertical, 2)
                }
            }
        }
        .navigationTitle("PC 端账号")
        .navigationBarTitleDisplayMode(.inline)
        .feedback(runner)
    }

    private func search() {
        guard !keyword.trimmed.isEmpty else { return }
        runner.run {
            try await load()
            return nil
        }
    }

    private func reload() {
        Task {
            try? await load()
            await auth.refreshProfile()
        }
    }

    private func load() async throws {
        let json = try await APIClient.shared.get("/agent/pc-codes/search-user", ["keyword": keyword.trimmed])
        users = json.array.map { PcUser($0) }
        searched = true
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
                InfoRow("到期", Format.time(user.expireAt))
                InfoRow("PC原画质", user.originalActive ? "到 " + Format.time(user.originalExpireAt) : "未开通")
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
