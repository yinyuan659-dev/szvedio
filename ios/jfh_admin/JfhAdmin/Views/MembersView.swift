import SwiftUI

struct MembersView: View {
    @EnvironmentObject private var auth: AuthStore
    @StateObject private var pager = Pager<Member>()
    @State private var keyword = ""
    @State private var searched = ""
    @State private var filter = FilterValue()
    @State private var filtering = false
    @State private var loaded = false
    /// 详情页改过东西，回到列表时再刷新（在详情页里直接刷新会让这一行消失、把详情页弹回来）
    @State private var stale = false

    /// 有全网权限的才搜得到别人名下的，后端同样控制（SubAccountPerms.canSearchAll）
    private var wide: Bool { return auth.can("scopeGlobal") }
    private var canList: Bool { return auth.can("canViewMemberList") }

    var body: some View {
        PagedList(pager: pager, emptyText: emptyText) { member in
            NavigationLink(destination: MemberDetailView(member: member) { stale = true }) {
                MemberRow(member: member)
            }
        }
        .searchable(text: $keyword, placement: .navigationBarDrawer(displayMode: .always), prompt: LocalizedStringKey(wide ? "昵称 / 设备号搜全网，备注搜名下" : "昵称 / 设备号 / 备注，搜名下的"))
        .onSubmit(of: .search) { search() }
        .onChange(of: keyword) { value in
            // 点了搜索框的叉：回到自己名下的列表
            if value.isEmpty && !searched.isEmpty { search() }
        }
        .navigationTitle("会员")
        .toolbar {
            // iOS 15 的 toolbar 里不能直接写 if，条件放在 ToolbarItem 里面
            ToolbarItem(placement: .navigationBarTrailing) {
                HStack(spacing: 16) {
                    FilterButton(count: filter.count) { filtering = true }
                    if auth.can("canActivateMembers") {
                        NavigationLink("开通", destination: ActivateView(member: nil))
                    }
                }
            }
        }
        .sheet(isPresented: $filtering) {
            FilterSheet(items: [.keywordField, .platform, .level(zero: "未开通"), .openType, .banned], timeFields: FilterItem.timeFields, subTitle: "现在归谁", value: filter) { value in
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

    private var emptyText: String {
        if !searched.isEmpty { return "没有找到“\(searched)”" + (filter.count > 0 ? "，可以去掉筛选再试" : wide ? "" : "。别人名下的会员要有「全网」权限才搜得到") }
        if filter.count > 0 && canList { return "没有符合筛选条件的会员" }
        return canList ? "名下还没有会员" : "没有浏览会员列表的权限，请搜索具体会员"
    }

    private func search() {
        searched = keyword.trimmed
        let key = searched
        if key.isEmpty && !canList {
            pager.clear()
            return
        }
        let conditions = filter.query(keyword: key)
        Task {
            await pager.start { page, size in
                let json = try await APIClient.shared.get("/agent/members", paged: conditions, page, size)
                return (json["content"].array.map { Member($0) }, json["totalElements"].int)
            }
        }
    }
}

struct MemberRow: View {
    let member: Member

    var body: some View {
        VStack(alignment: .leading, spacing: 5) {
            HStack(spacing: 6) {
                Text(member.nickname).font(.headline).lineLimit(1)
                Spacer(minLength: 8)
                if member.banned { Tag(text: "封禁", color: .red) }
                Tag(text: member.levelText, color: member.activated ? .orange : .gray)
            }
            HStack {
                PlatformTag(name: member.platform)
                Spacer()
                Text(member.activated ? (member.openText ?? "") : "注册 " + Format.time(member.createdAt))
            }
            .font(.footnote)
            .foregroundColor(.secondary)
            if member.activated { PeriodText(openedAt: member.openedAt, expireAt: member.expireAt) }
            if let trial = member.trialCardExpireAt {
                Text("日试用到 " + Format.time(trial)).font(.footnote).foregroundColor(.orange)
            }
            if let free = member.trialFreeUntil {
                Text("不扣流量到 " + Format.time(free)).font(.footnote).foregroundColor(.orange)
            }
            if let name = member.openedBy {
                Text("谁开通的：" + name).font(.footnote).foregroundColor(.secondary).lineLimit(1)
            }
            if let name = member.heldBy {
                Text("现在归：" + name).font(.footnote).foregroundColor(.secondary).lineLimit(1)
            }
            Text("账号所属人备注：" + (member.ownerRemark ?? "-")).font(.footnote).foregroundColor(.secondary).lineLimit(2)
            Text("备注：" + (member.remark ?? "-")).font(.footnote).foregroundColor(.secondary).lineLimit(2)
        }
        .padding(.vertical, 3)
    }
}

struct MemberDetailView: View {
    @EnvironmentObject private var auth: AuthStore
    @StateObject private var runner = ActionRunner()
    @State private var member: Member
    @State private var showPassword = false
    @State private var editor: TextEditorSheet.Content?
    private let onChanged: () -> Void

    init(member: Member, onChanged: @escaping () -> Void) {
        _member = State(initialValue: member)
        self.onChanged = onChanged
    }

    var body: some View {
        List {
            Section {
                InfoRow("昵称", member.nickname)
                InfoRow("ID", "\(member.id)")
                PlatformRow(name: member.platform)
                InfoRow("等级", member.levelText)
                InfoRow("开通时间", member.activated ? Format.time(member.openedAt) : "-")
                InfoRow("到期时间", member.activated ? Format.time(member.expireAt) : "-")
                if let trial = member.trialCardExpireAt { InfoRow("日试用", Format.time(trial) + " 到期，之后回到原等级") }
                if let free = member.trialFreeUntil { InfoRow("其中不扣流量到", Format.time(free)) }
                InfoRow("开通方式", member.openText)
                InfoRow("谁开通的", member.openedBy)
                if let name = member.heldBy { InfoRow("现在归", name) }
                if member.srtCode { InfoRow("SRT码", member.srtCodeExpireAt.map { Format.time($0) + " 到期" } ?? "永久") }
                InfoRow("流量", Format.gb(member.points))
                InfoRow("日试用次数", "\(member.dailyTrialCount)")
                InfoRow("状态", member.banned ? "已封禁" : "正常")
                InfoRow("账号所属人备注", member.ownerRemark)
                InfoRow("备注", member.remark)
                InfoRow("最近登录", Format.time(member.lastLoginAt))
                InfoRow("登录IP", member.lastLoginIp)
                InfoRow("注册时间", Format.time(member.createdAt))
                InfoRow("设备号", member.deviceId.isEmpty ? "-" : member.deviceId)
            }

            if member.canViewPassword {
                Section("密码") {
                    if showPassword {
                        InfoRow("登录密码", member.password)
                        InfoRow("管理密码", member.secondaryPassword)
                    } else {
                        Button("显示密码") { showPassword = true }
                    }
                }
            }

            levelSection
            manageSection
            deviceSection
        }
        .navigationTitle(member.nickname)
        .navigationBarTitleDisplayMode(.inline)
        .refreshable { await refresh() }
        .sheet(item: $editor) { content in TextEditorSheet(content: content) }
        .feedback(runner)
    }

    // MARK: - 等级

    @ViewBuilder
    private var levelSection: some View {
        let canOpen = auth.can("canActivateMembers")
        let canUp = member.canUpgrade && member.activated && member.level < member.maxLevel
        if canOpen || canUp || member.canChangeLevel {
            Section("会员等级") {
                if canOpen {
                    NavigationLink(member.activated ? "续费 / 改等级 / 日试用" : "开通", destination: ActivateView(member: member, onDone: changed))
                }
                if canUp {
                    NavigationLink("升级", destination: UpgradeView(member: member, onDone: changed))
                }
                if member.canChangeLevel {
                    NavigationLink("改等级", destination: ChangeLevelView(member: member, onDone: changed))
                }
            }
        }
    }

    // MARK: - 管理

    @ViewBuilder
    private var manageSection: some View {
        if member.canRemark || member.canResetPassword || member.canBan || member.canViewTransferLog || member.canTransferOwner {
            Section("管理") {
                if member.canRemark {
                    Button("修改账号所属人备注") { editOwnerRemark() }
                    Button("修改备注") { editRemark() }
                }
                if member.canResetPassword {
                    Button("重置密码") { resetPassword() }
                }
                if member.canViewTransferLog {
                    NavigationLink("移机记录", destination: TransferChainView(userId: member.id))
                }
                if member.canTransferOwner {
                    NavigationLink("过户", destination: OwnerTransferView(ids: [member.id], foreignCount: member.foreign ? 1 : 0, member: member, onDone: changed))
                }
                if member.canBan {
                    if member.banned {
                        Button("解封") { setBan(false, reason: nil) }
                    } else {
                        Button("封禁", role: .destructive) { askBan() }
                    }
                }
            }
        }
    }

    @ViewBuilder
    private var deviceSection: some View {
        if member.canDeviceOps {
            Section {
                DeviceOpButtons(userId: member.id, name: member.nickname, deviceId: member.deviceId, runner: runner, onDone: changed)
            } header: {
                Text("设备")
            } footer: {
                Text(DeviceOpButtons.hint)
            }
        }
    }

    private func editOwnerRemark() {
        let id = member.id
        editor = TextEditorSheet.Content(title: "账号所属人备注", placeholder: "会员是谁的，最多 200 字", text: member.ownerRemark ?? "", limit: 200, multiline: true,
                                         allowEmpty: !member.activated, note: "记会员归谁，移机时跟着会员走。账号现在谁在用，写在「备注」里。") { text in
            _ = try await APIClient.shared.post("/agent/members/\(id)/set-owner-remark", ["ownerRemark": text])
            changed()
        }
    }

    private func editRemark() {
        let id = member.id
        editor = TextEditorSheet.Content(title: "备注", placeholder: "最多 500 字，留空为清空", text: member.remark ?? "", limit: 500, multiline: true, allowEmpty: true) { text in
            _ = try await APIClient.shared.post("/agent/members/\(id)/set-remark", ["remark": text])
            changed()
        }
    }

    private func resetPassword() {
        let id = member.id
        editor = TextEditorSheet.Content(title: "重置密码", placeholder: "新密码，6-20 位", text: "", limit: 20, multiline: false, allowEmpty: false,
                                         note: "登录密码和管理密码都会改成这个，会员需要重新登录。") { text in
            _ = try await APIClient.shared.post("/agent/members/\(id)/reset-password", ["newPassword": text])
            changed()
        }
    }

    private func askBan() {
        editor = TextEditorSheet.Content(title: "封禁 \(member.nickname)", placeholder: "封禁原因，可不填", text: "", limit: 200, multiline: true, allowEmpty: true,
                                         note: "封禁后会员立刻被踢下线，不能登录。") { text in
            try await sendBan(true, reason: text)
        }
    }

    private func setBan(_ ban: Bool, reason: String?) {
        runner.ask("解封 \(member.nickname)？", message: "解封后会员可以重新登录。", button: "解封") {
            runner.run {
                try await sendBan(ban, reason: reason)
                return "已解封"
            }
        }
    }

    private func sendBan(_ ban: Bool, reason: String?) async throws {
        _ = try await APIClient.shared.post("/agent/members/\(member.id)/toggle-ban", ["ban": ban, "reason": reason ?? ""])
        changed()
    }

    // MARK: - 刷新

    private func changed() {
        onChanged()
        Task {
            await refresh()
            await auth.refreshProfile()
        }
    }

    private func refresh() async {
        if let fresh = try? await Member.load(member.id) { member = fresh }
    }
}

extension Member {
    /// 按 ID 取一个会员；已经删除的返回 nil
    @MainActor
    static func load(_ id: Int) async throws -> Member? {
        let json = try await APIClient.shared.get("/agent/members", ["userId": "\(id)", "page": "0", "size": "1"])
        return json["content"].array.first.map { Member($0) }
    }
}

/// 从日志点进来：先按 ID 取到会员再显示详情
struct MemberLoaderView: View {
    let userId: Int
    @State private var member: Member?
    @State private var errorText: String?

    var body: some View {
        Group {
            if let member = member {
                MemberDetailView(member: member) {}
            } else if let text = errorText {
                Text(text).foregroundColor(.secondary)
            } else {
                ProgressView()
            }
        }
        .navigationTitle(member?.nickname ?? "会员")
        .navigationBarTitleDisplayMode(.inline)
        .task { await load() }
    }

    @MainActor
    private func load() async {
        guard member == nil else { return }
        do {
            member = try await Member.load(userId)
            if member == nil { errorText = "没有找到这个会员，可能已经删除" }
        } catch is CancellationError {
            return
        } catch {
            errorText = error.localizedDescription
        }
    }
}

/// 单个输入框的弹窗：备注、重置密码、封禁原因、留言回复共用
struct TextEditorSheet: View {
    struct Content: Identifiable {
        let id = UUID()
        let title: String
        let placeholder: String
        let text: String
        let limit: Int
        let multiline: Bool
        let allowEmpty: Bool
        var note: String? = nil
        let save: @MainActor (String) async throws -> Void
    }

    let content: Content
    @Environment(\.dismiss) private var dismiss
    @StateObject private var runner = ActionRunner()
    @State private var text: String

    init(content: Content) {
        self.content = content
        _text = State(initialValue: content.text)
    }

    var body: some View {
        NavigationView {
            Form {
                Section {
                    if content.multiline {
                        ZStack(alignment: .topLeading) {
                            if text.isEmpty {
                                Text(content.placeholder).foregroundColor(Color(.placeholderText)).padding(.top, 8).padding(.leading, 5)
                            }
                            TextEditor(text: $text).frame(minHeight: 120)
                        }
                    } else {
                        TextField(content.placeholder, text: $text).plainInput()
                    }
                } footer: {
                    if let note = content.note { Text(note) }
                }
            }
            .navigationTitle(content.title)
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) { Button("取消") { dismiss() } }
                ToolbarItem(placement: .confirmationAction) {
                    Button("确定") { submit() }.disabled(!content.allowEmpty && text.trimmed.isEmpty)
                }
            }
        }
        .navigationViewStyle(.stack)
        .feedback(runner)
    }

    private func submit() {
        let value = text.trimmed
        guard value.count <= content.limit else {
            runner.warn("最多 \(content.limit) 个字")
            return
        }
        runner.run {
            try await content.save(value)
            return nil
        } after: {
            dismiss()
        }
    }
}

/// 过户第一步：搜索、选人（点一下选一个，可以选很多个，也可以全选），选好再填过给谁
struct OwnerTransferPickView: View {
    @EnvironmentObject private var auth: AuthStore
    @StateObject private var pager = Pager<Member>()
    @StateObject private var runner = ActionRunner()
    @State private var keyword = ""
    @State private var searched = ""
    @State private var sub = ""
    /// 换搜索条件不清空，可以搜一批选一批
    @State private var selected: Set<Int> = []
    /// 选过的里面不在自己名下的（只有「过户·全网」才会有）
    @State private var foreign: Set<Int> = []
    /// 搜全网，不只是自己名下的
    @State private var wide = false
    /// 当前条件下的全部会员，点过「全选」才有
    @State private var all: Set<Int>?
    @State private var loaded = false
    /// 过户完回来再刷新
    @State private var stale = false

    private var allSelected: Bool {
        guard let all = all, !all.isEmpty else { return false }
        return all.isSubset(of: selected)
    }

    var body: some View {
        VStack(spacing: 0) {
            if auth.can("permOwnerTransferAll") {
                Picker("范围", selection: $wide) {
                    Text("名下的会员").tag(false)
                    Text("全网的会员").tag(true)
                }
                .pickerStyle(.segmented)
                .padding(.horizontal, 16)
                .padding(.top, 10)
            }
            if auth.isAgent && !wide { StaffBar(selected: $sub).padding(.horizontal, 16).padding(.vertical, 8) }
            PagedList(pager: pager, emptyText: emptyText) { member in
                Button { toggle(member) } label: { row(member) }.buttonStyle(.plain)
            }
            bottomBar
        }
        .searchable(text: $keyword, placement: .navigationBarDrawer(displayMode: .always), prompt: LocalizedStringKey(wide ? "昵称 / 设备号（6 位以上）" : "昵称 / 设备号 / 备注 / 所属人"))
        .onSubmit(of: .search) { search() }
        .onChange(of: keyword) { value in
            if value.isEmpty && !searched.isEmpty { search() }
        }
        .onChange(of: sub) { _ in search() }
        .onChange(of: wide) { _ in search() }
        .navigationTitle("过户")
        .navigationBarTitleDisplayMode(.inline)
        .toolbar {
            ToolbarItem(placement: .navigationBarTrailing) {
                Button(allSelected ? "取消全选" : "全选") { toggleAll() }.disabled(pager.total == 0)
            }
        }
        .feedback(runner)
        .onAppear {
            if !loaded || stale {
                if stale { selected = [] }
                loaded = true
                stale = false
                search()
            }
        }
    }

    private var emptyText: String {
        if !searched.isEmpty { return "没有找到“\(searched)”" }
        return wide ? "先在上面搜索昵称或设备号" : "名下没有会员"
    }

    private func row(_ member: Member) -> some View {
        let on = selected.contains(member.id)
        return HStack(spacing: 12) {
            Image(systemName: on ? "checkmark.circle.fill" : "circle")
                .font(.title2)
                .foregroundColor(on ? .accentColor : .secondary)
            MemberRow(member: member)
        }
        .contentShape(Rectangle())
    }

    private var bottomBar: some View {
        HStack {
            Text("已选 \(selected.count) 个")
            if !selected.isEmpty { Button("清空") { selected = [] } }
            Spacer()
            NavigationLink(destination: OwnerTransferView(ids: Array(selected), foreignCount: selected.intersection(foreign).count, member: nil, onDone: finished)) {
                Text("下一步").fontWeight(.semibold)
            }
            .disabled(selected.isEmpty)
        }
        .padding(.horizontal, 16)
        .padding(.vertical, 12)
        .background(.bar)
        .overlay(alignment: .top) { Divider() }
    }

    private func toggle(_ member: Member) {
        if member.foreign { foreign.insert(member.id) }
        if selected.contains(member.id) { selected.remove(member.id) } else { selected.insert(member.id) }
    }

    private var conditions: [String: String] {
        var query: [String: String] = [:]
        if !searched.isEmpty { query["keyword"] = searched }
        if wide { query["scope"] = "all" } else if !sub.isEmpty { query["sub"] = sub }
        return query
    }

    /// 全选的是当前搜索条件下的全部，不只是已经滑出来的
    private func toggleAll() {
        if allSelected, let all = all {
            selected.subtract(all)
            return
        }
        let query = conditions
        runner.run {
            let json = try await APIClient.shared.get("/agent/owner-transfer/ids", query)
            let ids = Set(json["ids"].array.map { $0.int })
            all = ids
            foreign.formUnion(json["foreignIds"].array.map { $0.int })
            selected.formUnion(ids)
            return nil
        }
    }

    private func finished() { stale = true }

    private func search() {
        searched = keyword.trimmed
        all = nil
        // 全网的必须先搜索，后端也不让空着列
        if wide && searched.isEmpty {
            pager.clear()
            return
        }
        let query = conditions
        Task {
            await pager.start { page, size in
                let json = try await APIClient.shared.get("/agent/owner-transfer/members", paged: query, page, size)
                return (json["content"].array.map { Member($0) }, json["totalElements"].int)
            }
        }
    }
}

/// 过户第二步：过给谁。自己的子帐户直接选；别的二级代理（或它的子帐户）只能手动输入帐户，不列出其他代理
struct OwnerTransferView: View {
    @EnvironmentObject private var auth: AuthStore
    @Environment(\.dismiss) private var dismiss
    @StateObject private var runner = ActionRunner()
    @State private var account = ""
    @State private var remark = ""
    @State private var staff: [FilterOption] = []
    /// 后端按帐户查到的对方
    @State private var target: JSON?
    let ids: [Int]
    /// 其中现在不在自己名下的有几个
    let foreignCount: Int
    /// 从会员详情进来的才有
    let member: Member?
    let onDone: () -> Void

    private var who: String { return member?.nickname ?? "选中的 \(ids.count) 个会员" }

    var body: some View {
        Form {
            Section("会员") {
                if let member = member {
                    InfoRow("昵称", member.nickname)
                    PlatformRow(name: member.platform)
                    InfoRow("等级", member.levelText)
                    InfoRow("账号所属人备注", member.ownerRemark)
                } else {
                    InfoRow("已选", "\(ids.count) 个")
                    if foreignCount > 0 { InfoRow("其中不在自己名下", "\(foreignCount) 个") }
                }
            }
            if !staff.isEmpty {
                Section {
                    Picker("自己的子帐户", selection: Binding(get: { staff.contains { $0.value == account } ? account : "" }, set: { account = $0 })) {
                        Text("请选择").tag("")
                        ForEach(staff) { item in Text(item.label).tag(item.value) }
                    }
                } footer: {
                    Text("过户后会员在你名下，归选的这个帐户管。")
                }
            }
            if auth.can("permOwnerTransfer") {
                Section {
                    TextField(auth.isAgent ? "别的二级代理的帐户，或它的子帐户" : "对方的帐户", text: $account).plainInput()
                } footer: {
                    Text("填对方登录用的帐户，不是昵称。过给别的二级代理后，会员不再在\(auth.isAgent ? "你" : "你们")名下，自己不能撤回。")
                }
            }
            Section {
                TextField("备注，可不填", text: $remark)
            } footer: {
                Text("等级、到期时间、流量和会员的备注都不变。")
            }
            Section {
                SubmitButton(title: "下一步", disabled: account.trimmed.isEmpty) { check() }
            }
        }
        .navigationTitle("过户给")
        .navigationBarTitleDisplayMode(.inline)
        .feedback(runner)
        .task { await loadStaff() }
    }

    private func loadStaff() async {
        guard auth.canManageSubAccounts, staff.isEmpty,
              let json = try? await APIClient.shared.get("/agent/sub-account-options") else { return }
        let subs = json.array.filter { $0["enabled"].bool }.map { FilterOption($0["username"].text, $0["name"].text) }
        guard !subs.isEmpty || auth.can("permOwnerTransferAll"), let me = auth.profile?["username"].string else { return }
        staff = subs + [FilterOption(me, "二级代理本人")]
    }

    /// 先让后端核对帐户，把对方昵称亮出来确认，防止输错一个字过给别人
    private func check() {
        guard remark.trimmed.count <= 100 else {
            runner.warn("备注最多 100 个字")
            return
        }
        let query = ["account": account.trimmed]
        runner.run {
            target = try await APIClient.shared.get("/agent/owner-transfer/target", query)
            return nil
        } after: {
            confirm()
        }
    }

    private func confirm() {
        guard let t = target, let username = t["username"].string else { return }
        let nickname = t["nickname"].string ?? username
        var name = nickname == username ? username : "\(nickname)（\(username)）"
        let inside = t["sameAgent"].bool
        if t["subAccount"].bool { name = (inside ? "子帐户 " : "\(t["agentName"].text) 的子帐户 ") + name }
        runner.ask("把 \(who) 过户给 \(name)？",
                   message: (foreignCount > 0 ? "其中 \(foreignCount) 个现在不在自己名下。" : "")
                       + (inside ? "过户后在二级代理名下，归对方管。" : "过户后就不在\(auth.isAgent ? "你" : "你们")名下了，自己不能撤回。"),
                   button: "确认过户", destructive: !inside) { submit(username) }
    }

    private func submit(_ username: String) {
        let body: [String: Any] = ["ids": ids, "account": username, "remark": remark.trimmed]
        runner.run {
            let json = try await APIClient.shared.post("/agent/owner-transfer", body)
            return json["message"].string ?? "过户成功"
        } after: {
            // 等用户看完提示再通知上一页刷新：刷新后「过户」入口就没了，会把这页直接弹回去
            onDone()
            dismiss()
        }
    }
}

struct TransferChainView: View {
    let userId: Int
    @State private var chain: JSON?
    @State private var errorText: String?

    private struct Hop: Identifiable {
        let id: Int
        let json: JSON
    }

    /// 昵称（移机当时的类型）；老记录没存设备号的只有昵称
    private static func account(_ name: JSON, _ platform: JSON) -> String? {
        guard let name = name.string else { return nil }
        guard let platform = platform.string, platform != "-" else { return name }
        return "\(name)（\(platform)）"
    }

    private var hops: [Hop] {
        return (chain?["hops"].array ?? []).enumerated().map { Hop(id: $0.offset, json: $0.element) }
    }

    var body: some View {
        List {
            if let chain = chain {
                Section("起点账号") {
                    InfoRow("账号", chain["origin"]["name"].string)
                    InfoRow("开通时间", Format.time(chain["origin"]["openedAt"].string))
                    InfoRow("谁开通的", chain["origin"]["openedByName"].string)
                }
                if hops.isEmpty {
                    Text("没有移过机").foregroundColor(.secondary)
                }
                ForEach(hops) { hop in
                    Section("第 \(hop.id + 1) 次") {
                        InfoRow("从", TransferChainView.account(hop.json["fromName"], hop.json["fromPlatform"]))
                        InfoRow("到", TransferChainView.account(hop.json["toName"], hop.json["toPlatform"]))
                        InfoRow("操作人", hop.json["operatorName"].string)
                        InfoRow("时间", Format.time(hop.json["createdAt"].string))
                        if let owner = hop.json["ownerRemark"].string { InfoRow("账号所属人备注", owner) }
                        if let remark = hop.json["remark"].string { InfoRow("备注", remark) }
                    }
                }
            } else if let text = errorText {
                Text(text).foregroundColor(.secondary)
            } else {
                ProgressView().frame(maxWidth: .infinity)
            }
        }
        .navigationTitle("移机记录")
        .navigationBarTitleDisplayMode(.inline)
        .task { await load() }
        .refreshable { await load() }
    }

    @MainActor
    private func load() async {
        do {
            chain = try await APIClient.shared.get("/agent/members/\(userId)/transfer-chain")
            errorText = nil
        } catch is CancellationError {
            return
        } catch {
            errorText = error.localizedDescription
        }
    }
}
