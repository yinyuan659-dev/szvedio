import SwiftUI

struct SettingsView: View {
    @EnvironmentObject private var auth: AuthStore
    @StateObject private var runner = ActionRunner()

    var body: some View {
        List {
            Section {
                if auth.isAgent {
                    InfoRow("账号", auth.profile?["username"].string)
                    InfoRow("昵称", auth.profile?["nickname"].string)
                    InfoRow("身份", "二级代理")
                } else {
                    InfoRow("账号", auth.profile?["subUsername"].string)
                    InfoRow("昵称", auth.profile?["subNickname"].string)
                    InfoRow("身份", "子帐户-二级代理")
                    InfoRow("所属二级代理", auth.agentName)
                }
            } footer: {
                Text("你的操作在日志里记为：\(auth.identityText)")
            }
            if auth.canManageSubAccounts {
                Section {
                    NavigationLink("子帐户管理", destination: SubAccountsView())
                } footer: {
                    Text("给员工开子帐户登录本 App。配额、流量、开通的会员都算你（二级代理）头上。")
                }
            }
            Section {
                NavigationLink("修改密码", destination: ChangePasswordView())
            }
            Section {
                InfoRow("版本", Bundle.main.object(forInfoDictionaryKey: "CFBundleShortVersionString") as? String)
                Button("退出登录", role: .destructive) {
                    runner.ask("退出登录？", message: "退出后需要重新输入密码。", button: "退出", destructive: true) {
                        auth.logout(kicked: false)
                    }
                }
            }
        }
        .navigationTitle("我的")
        .feedback(runner)
    }
}

struct ChangePasswordView: View {
    @EnvironmentObject private var auth: AuthStore
    @Environment(\.dismiss) private var dismiss
    @StateObject private var runner = ActionRunner()
    @State private var oldPassword = ""
    @State private var newPassword = ""
    @State private var repeated = ""

    var body: some View {
        Form {
            Section {
                SecureField("原密码", text: $oldPassword)
                SecureField("新密码", text: $newPassword)
                SecureField("再输一次新密码", text: $repeated)
            } footer: {
                Text(auth.isAgent ? "6-20 位，不能太简单。" : "6-20 位，不能太简单。改完后其他手机上的登录会失效。")
            }
            Section {
                SubmitButton(title: "保存", disabled: oldPassword.isEmpty || newPassword.isEmpty || repeated.isEmpty) {
                    submit()
                }
            }
        }
        .navigationTitle("修改密码")
        .navigationBarTitleDisplayMode(.inline)
        .feedback(runner)
    }

    private func submit() {
        guard newPassword == repeated else {
            runner.warn("两次输入的新密码不一样")
            return
        }
        // 后端会去掉首尾空格再存，这里先去掉，免得记住的密码和实际的对不上
        let password = newPassword.trimmed
        runner.run {
            try await auth.changePassword(old: oldPassword, new: password)
            return "密码已修改"
        } after: {
            dismiss()
        }
    }
}


// ==================== 子帐户管理（二级代理本人登录时可见） ====================

/// 一个子帐户
struct SubAccount: Identifiable {
    let id: Int
    let username: String
    /// 登录密码；以前开的没记过 = nil，对方下次用密码登录后才有
    let password: String?
    let nickname: String?
    let remark: String?
    let status: Int
    let createdByType: String?
    let lastLoginAt: String?
    var permissions: [String: Int]

    init(_ j: JSON) {
        id = j["id"].int
        username = j["username"].text
        password = j["passwordPlain"].string
        nickname = j["nickname"].string
        remark = j["remark"].string
        status = j["status"].int
        createdByType = j["createdByType"].string
        lastLoginAt = j["lastLoginAt"].string
        permissions = j["permissions"].intMap
    }

    var enabled: Bool { return status == 1 }
}

/// 一项可分配的权限
struct SubPerm: Identifiable {
    enum Kind { case toggle; case scope(min: Int, labels: [Int: String]) }
    let key: String
    let label: String
    let kind: Kind
    var id: String { return key }
}

struct SubPermGroup: Identifiable {
    let title: String
    let items: [SubPerm]
    var id: String { return title }
}

enum SubPermSpec {
    static let allStaff = "scopeAllStaff"
    static let global = "scopeGlobal"

    /// 操作范围：两个都关 = 只能操作自己开通的会员；全网包含全部员工
    static let scopes = [
        SubPerm(key: allStaff, label: "全部员工的会员", kind: .toggle),
        SubPerm(key: global, label: "全网的会员", kind: .toggle)
    ]

    static let groups: [SubPermGroup] = [
        SubPermGroup(title: "会员", items: [
            SubPerm(key: "canManageMembers", label: "会员管理", kind: .toggle),
            SubPerm(key: "canViewMemberList", label: "会员列表", kind: .toggle),
            SubPerm(key: "canActivateMembers", label: "开通会员", kind: .toggle),
            SubPerm(key: "canUpgradeMembers", label: "升级会员", kind: .toggle),
            SubPerm(key: "permLv5Scope", label: "开通\(Level.five)", kind: .scope(min: 1, labels: [1: "名下", 2: "名下 + 新账号"])),
            SubPerm(key: "canChangeMemberLevel", label: "改等级", kind: .toggle),
            SubPerm(key: "canRemarkMembers", label: "备注会员", kind: .toggle),
            SubPerm(key: "canBanMembers", label: "封禁会员", kind: .toggle),
            SubPerm(key: "canResetMembers", label: "重置密码", kind: .toggle),
            SubPerm(key: "canViewMemberPassword", label: "查看密码", kind: .toggle),
            SubPerm(key: "permOwnerTransfer", label: "过户", kind: .toggle)
        ]),
        SubPermGroup(title: "移机", items: [
            SubPerm(key: "canTransfer", label: "执行移机", kind: .toggle),
            SubPerm(key: "canTransferCrossPlatform", label: "三端移机", kind: .toggle),
            SubPerm(key: "canViewTransferLog", label: "移机记录", kind: .toggle)
        ]),
        SubPermGroup(title: "PC 端", items: [
            SubPerm(key: "canUsePc", label: "操作 PC 端", kind: .toggle),
            SubPerm(key: "canChangePcLevel", label: "改 PC 等级", kind: .toggle),
            SubPerm(key: "canChangePcExpire", label: "延长 PC 时间", kind: .toggle),
            SubPerm(key: "permPcRename", label: "PC 账号改名", kind: .toggle),
            SubPerm(key: "permPcPassword", label: "查看 PC 密码", kind: .toggle)
        ]),
        SubPermGroup(title: "流量", items: [
            SubPerm(key: "canUseSrtPoints", label: "充值流量", kind: .toggle)
        ]),
        SubPermGroup(title: "其它", items: [
            SubPerm(key: "permResetOverride", label: "设备重置", kind: .toggle),
            SubPerm(key: "permStreamNode", label: "节点调整", kind: .toggle),
            SubPerm(key: "permMessages", label: "留言管理", kind: .toggle),
            SubPerm(key: "canViewOperationLogs", label: "操作日志", kind: .toggle)
        ])
    ]
}

enum SubAccountSheet: Identifiable {
    case create
    case edit(SubAccount)
    var id: String {
        switch self {
        case .create: return "create"
        case .edit(let s): return "edit-\(s.id)"
        }
    }
}

struct SubAccountsView: View {
    @EnvironmentObject private var auth: AuthStore
    @StateObject private var runner = ActionRunner()
    @State private var rows: [SubAccount] = []
    @State private var loading = false
    @State private var errorText: String?
    @State private var sheet: SubAccountSheet?
    /// 新建时的默认权限，后端给的，和网页一样；没加载到之前不让新建
    @State private var defaults: [String: Int] = [:]

    var body: some View {
        List {
            if let errorText = errorText {
                Section {
                    Text(errorText).font(.footnote).foregroundColor(.secondary)
                    Button("重试") { Task { await load() } }
                }
            }
            if rows.isEmpty && !loading && errorText == nil {
                Text("还没有子帐户，点右上角加号新建。")
                    .foregroundColor(.secondary)
                    .frame(maxWidth: .infinity)
                    .padding(.vertical, 30)
                    .listRowSeparator(.hidden)
            }
            ForEach(rows) { row in
                Button { sheet = .edit(row) } label: { SubAccountRow(row: row) }
                    .buttonStyle(.plain)
            }
            if !rows.isEmpty {
                Text("共 \(rows.count) 个子帐户")
                    .font(.footnote)
                    .foregroundColor(.secondary)
                    .frame(maxWidth: .infinity)
                    .listRowSeparator(.hidden)
            }
        }
        .listStyle(.plain)
        .overlay { if loading && rows.isEmpty { ProgressView() } }
        .refreshable { await load() }
        .navigationTitle("子帐户管理")
        .toolbar {
            ToolbarItem(placement: .navigationBarTrailing) {
                Button { sheet = .create } label: { Image(systemName: "plus") }.disabled(defaults.isEmpty)
            }
        }
        .sheet(item: $sheet) { which in
            switch which {
            case .create:
                SubAccountEditView(existing: nil, permissions: initialPermissions) { Task { await load() } }
            case .edit(let row):
                SubAccountEditView(existing: row, others: rows.filter { $0.id != row.id && $0.enabled }, permissions: row.permissions) { Task { await load() } }
            }
        }
        .feedback(runner)
        .task { if rows.isEmpty { await load() } }
    }

    /// 默认值不超过二级代理自己有的
    private var initialPermissions: [String: Int] {
        var out: [String: Int] = [:]
        for (key, value) in defaults { out[key] = min(value, auth.scope(key)) }
        return out
    }

    private func load() async {
        loading = true
        errorText = nil
        do {
            let json = try await APIClient.shared.get("/agent/sub-accounts")
            defaults = json["defaults"].intMap
            rows = json["list"].array.map { SubAccount($0) }
        } catch is CancellationError {
        } catch {
            errorText = error.localizedDescription
        }
        loading = false
    }
}

struct SubAccountRow: View {
    let row: SubAccount

    var body: some View {
        VStack(alignment: .leading, spacing: 5) {
            HStack(spacing: 6) {
                Text(row.nickname ?? row.username).font(.headline).lineLimit(1)
                Spacer(minLength: 8)
                if !row.enabled { Tag(text: "禁用", color: .red) }
                Tag(text: row.createdByType == "ADMIN" ? "总后台建" : "我建的",
                    color: row.createdByType == "ADMIN" ? .gray : .blue)
            }
            HStack {
                Text(row.username)
                Spacer()
                Text(row.lastLoginAt == nil ? "未登录过" : "登录 " + Format.time(row.lastLoginAt))
            }
            .font(.footnote).foregroundColor(.secondary)
            Text("登录密码：" + (row.password ?? "未记录")).font(.footnote).foregroundColor(.secondary)
            if let remark = row.remark {
                Text(remark).font(.footnote).foregroundColor(.secondary).lineLimit(1)
            }
        }
        .padding(.vertical, 2)
        .contentShape(Rectangle())
    }
}

struct SubAccountEditView: View {
    @EnvironmentObject private var auth: AuthStore
    @Environment(\.dismiss) private var dismiss
    @StateObject private var runner = ActionRunner()

    private let existing: SubAccount?
    /// 其他子帐户，整体过户时选
    private let others: [SubAccount]
    private let onChanged: () -> Void

    @State private var username: String
    @State private var password = ""
    @State private var nickname: String
    @State private var remark: String
    @State private var enabled: Bool
    @State private var perm: [String: Int]
    /// 编辑时显示的登录密码，重置后跟着变
    @State private var savedPassword: String?
    @State private var editor: TextEditorSheet.Content?

    /// 初始值在这里给，不放 onAppear：从选择页返回时 onAppear 会再触发，会把没保存的修改冲掉
    init(existing: SubAccount?, others: [SubAccount] = [], permissions: [String: Int], onChanged: @escaping () -> Void) {
        self.existing = existing
        self.others = others
        self.onChanged = onChanged
        _username = State(initialValue: existing?.username ?? "")
        _nickname = State(initialValue: existing?.nickname ?? "")
        _remark = State(initialValue: existing?.remark ?? "")
        _enabled = State(initialValue: existing?.enabled ?? true)
        _perm = State(initialValue: permissions)
        _savedPassword = State(initialValue: existing?.password)
    }

    private var isEdit: Bool { return existing != nil }

    var body: some View {
        NavigationView {
            Form {
                Section {
                    if isEdit {
                        InfoRow("账号", username)
                        InfoRow("登录密码", savedPassword ?? "未记录，对方下次登录后显示")
                    } else {
                        TextField("账号 4-32 位字母、数字或下划线", text: $username).plainInput()
                        SecureField("密码 6-20 位", text: $password)
                    }
                    TextField("昵称（日志里显示，方便认人）", text: $nickname)
                    TextField("备注（选填）", text: $remark)
                    if isEdit {
                        Toggle("启用", isOn: $enabled)
                    }
                }

                Section {
                    ForEach(SubPermSpec.scopes) { item in permRow(item) }
                } header: {
                    Text("操作范围")
                } footer: {
                    Text("两个都关：只能操作自己开通的会员。全部员工：你名下所有会员，不管是哪个子帐户开通的。全网：所有代理的会员，你自己哪几项有全网权限，对方就是哪几项。")
                }

                ForEach(SubPermSpec.groups, id: \.title) { group in
                    Section(group.title) {
                        ForEach(group.items) { item in
                            permRow(item)
                        }
                    }
                }

                if isEdit {
                    Section {
                        if let from = existing {
                            NavigationLink("会员整体过户", destination: HandoverView(from: from, targets: others))
                        }
                        Button("重置密码", action: resetPassword)
                        Button("删除子帐户", role: .destructive, action: remove)
                    }
                }
            }
            .navigationTitle(isEdit ? "编辑子帐户" : "新建子帐户")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) { Button("取消") { dismiss() } }
                ToolbarItem(placement: .confirmationAction) {
                    Button("保存", action: save).disabled(!canSave)
                }
            }
            .sheet(item: $editor) { content in TextEditorSheet(content: content) }
        }
        .navigationViewStyle(.stack)
        .feedback(runner)
    }

    // 二级代理自己有没有这项权限（上限）。子帐户不能超过它
    private func cap(_ key: String) -> Int { return auth.scope(key) }

    @ViewBuilder
    private func permRow(_ item: SubPerm) -> some View {
        switch item.kind {
        case .toggle:
            if cap(item.key) < 1 {
                HStack { Text(item.label); Spacer(); Text("无此权限").font(.caption).foregroundColor(.secondary) }
            } else {
                Toggle(item.label, isOn: Binding(
                    get: { (perm[item.key] ?? 0) > 0 },
                    set: { set(item.key, $0) }))
            }
        case .scope(let min, let labels):
            let limit = cap(item.key)
            if limit < min {
                HStack { Text(item.label); Spacer(); Text("无此权限").font(.caption).foregroundColor(.secondary) }
            } else {
                let values = labels.keys.filter { $0 >= min && $0 <= limit }.sorted()
                Picker(item.label, selection: Binding(
                    get: { Swift.max(min, Swift.min(perm[item.key] ?? min, limit)) },
                    set: { perm[item.key] = $0 })) {
                    ForEach(values, id: \.self) { v in Text(labels[v] ?? "\(v)").tag(v) }
                }
            }
        }
    }

    private func set(_ key: String, _ on: Bool) {
        perm[key] = on ? 1 : 0
        if key == SubPermSpec.global && on { perm[SubPermSpec.allStaff] = 1 }
        if key == SubPermSpec.allStaff && !on { perm[SubPermSpec.global] = 0 }
    }

    private var canSave: Bool {
        if isEdit { return true }
        return username.trimmed.count >= 4 && (6...20).contains(password.count)
    }

    private func save() {
        // 二级代理自己没有的权限原样带回去，不清掉：后端不会让它生效，和网页一致
        let perms = perm
        if isEdit, let s = existing {
            runner.run {
                _ = try await APIClient.shared.put("/agent/sub-accounts/\(s.id)", [
                    "nickname": nickname.trimmed,
                    "remark": remark.trimmed,
                    "status": enabled ? 1 : 0,
                    "permissions": perms
                ])
                return "已保存"
            } after: { onChanged(); dismiss() }
        } else {
            runner.run {
                _ = try await APIClient.shared.post("/agent/sub-accounts", [
                    "username": username.trimmed,
                    "password": password,
                    "nickname": nickname.trimmed,
                    "remark": remark.trimmed,
                    "permissions": perms
                ])
                return "已新建"
            } after: { onChanged(); dismiss() }
        }
    }

    private func resetPassword() {
        guard let s = existing else { return }
        editor = TextEditorSheet.Content(title: "重置密码", placeholder: "新密码，6-20 位", text: "", limit: 20, multiline: false, allowEmpty: false,
                                         note: "重置后对方手机上要用新密码重新登录。") { text in
            guard text.count >= 6 else { throw APIError(status: 0, message: "密码需 6-20 位") }
            _ = try await APIClient.shared.post("/agent/sub-accounts/\(s.id)/reset-password", ["newPassword": text])
            savedPassword = text
            onChanged()
        }
    }

    private func remove() {
        runner.ask("删除子帐户 \(username)？", message: "删除后不能恢复。会员还在你名下，要交给别的子帐户管，请先用「会员整体过户」。以前的操作日志保留。", button: "删除", destructive: true) {
            guard let s = existing else { return }
            runner.run {
                try await APIClient.shared.delete("/agent/sub-accounts/\(s.id)")
                return "已删除"
            } after: { onChanged(); dismiss() }
        }
    }
}

/// 把一个子帐户的会员和 PC 账号整体过给另一个子帐户（员工离职交接用）
struct HandoverView: View {
    @Environment(\.dismiss) private var dismiss
    @StateObject private var runner = ActionRunner()
    /// "" = 没选，"0" = 二级代理本人
    @State private var toId = ""
    @State private var remark = ""
    @State private var preview: JSON?
    @State private var errorText: String?
    let from: SubAccount
    let targets: [SubAccount]

    private var options: [FilterOption] {
        return targets.map { s in FilterOption("\(s.id)", s.nickname.map { "\($0)（\(s.username)）" } ?? s.username) } + [FilterOption("0", "二级代理本人")]
    }

    private var isEmpty: Bool { return preview.map { $0["members"].int + $0["pcAccounts"].int == 0 } ?? true }

    var body: some View {
        Form {
            Section("从") {
                InfoRow("子帐户", from.nickname ?? from.username)
                if let p = preview {
                    InfoRow("会员（含已到期）", "\(p["members"].int) 个")
                    InfoRow("PC 账号", "\(p["pcAccounts"].int) 个")
                } else if let text = errorText {
                    Text(text).foregroundColor(.secondary)
                } else {
                    ProgressView()
                }
            }
            Section {
                Picker("过户给", selection: $toId) {
                    Text("请选择").tag("")
                    ForEach(options) { item in Text(item.label).tag(item.value) }
                }
                TextField("备注，可不填", text: $remark)
            } footer: {
                Text("会员还在你名下，只是换人管。等级、到期时间、流量、备注和以前的日志都不变。只想过一部分，用首页的「过户」。")
            }
            Section {
                SubmitButton(title: "整体过户", disabled: toId.isEmpty || isEmpty) { confirm() }
            }
        }
        .navigationTitle("会员整体过户")
        .navigationBarTitleDisplayMode(.inline)
        .feedback(runner)
        .task { await load() }
    }

    private func load() async {
        do {
            preview = try await APIClient.shared.get("/agent/sub-accounts/\(from.id)/handover")
            errorText = nil
        } catch is CancellationError {
        } catch {
            errorText = error.localizedDescription
        }
    }

    private func confirm() {
        let name = options.first { $0.value == toId }?.label ?? ""
        runner.ask("把 \(from.nickname ?? from.username) 的全部会员过户给 \(name)？",
                   message: "会员 \(preview?["members"].int ?? 0) 个，PC 账号 \(preview?["pcAccounts"].int ?? 0) 个。过完会和对方原有的会员合在一起，不能自动拆回来。",
                   button: "确认过户", destructive: true) { submit() }
    }

    private func submit() {
        let body: [String: Any] = ["toId": Int(toId) ?? 0, "remark": remark.trimmed]
        runner.run {
            let json = try await APIClient.shared.post("/agent/sub-accounts/\(from.id)/handover", body)
            return json["message"].string ?? "已过户"
        } after: { dismiss() }
    }
}
