import SwiftUI

enum LogKind: String, CaseIterable, Identifiable {
    case activation, member, quota, transfer, pc

    var id: String { return rawValue }

    var title: String {
        switch self {
        case .activation: return "开通"
        case .member: return "会员变更"
        case .quota: return "配额"
        case .transfer: return "移机"
        case .pc: return "PC"
        }
    }

    var path: String {
        switch self {
        case .activation: return "/agent/activation-logs"
        case .member: return "/agent/member-change-logs"
        case .quota: return "/agent/quota-logs"
        case .transfer: return "/agent/transfer-logs"
        case .pc: return "/agent/pc-codes/logs"
        }
    }

    var searchPrompt: String {
        switch self {
        case .quota: return "原因 / 操作人"
        case .transfer: return "昵称 / 设备号 / 移机码 / 备注"
        default: return "昵称 / 设备号 / 备注"
        }
    }

    /// 会员变更的类型，后端 MemberChangeLog.changeType
    static let changeTypes = [
        FilterOption("BACKEND_ACTIVATE", "后台开通"), FilterOption("ACTIVATE", "激活"), FilterOption("LEVEL_CHANGE", "等级变更"),
        FilterOption("EXPIRE_CHANGE", "到期变更"), FilterOption("INFO_CHANGE", "信息变更"), FilterOption("TO_TRIAL", "改为试用"),
        FilterOption("TRANSFER_OUT", "移机转出"), FilterOption("TRANSFER_IN", "移机转入"),
        FilterOption("OWNER_OUT", "过户转出"), FilterOption("OWNER_IN", "过户转入"), FilterOption("STAFF_MOVE", "子帐户过户"), FilterOption("BAN", "封禁"), FilterOption("UNBAN", "解封")
    ]

    var filters: [FilterItem] {
        switch self {
        case .activation:
            return [.keywordField, .platform, .level(), .codeType, FilterItem("success", "结果", [FilterOption("1", "成功"), FilterOption("0", "失败")]), .banned]
        case .member:
            return [.keywordField, .platform, .level(zero: "试用"), FilterItem("type", "变更类型", LogKind.changeTypes), .banned]
        case .quota:
            return [FilterItem("type", "配额类型", [FilterOption("1,2,3,4,17", "开通配额"), FilterOption("5,6,7,18,20,21,22", "升级码"), FilterOption("8", "日试用"),
                                                FilterOption("9", "移机"), FilterOption("11,13,14,15,16", "OTG码"), FilterOption("12", "SRT全码"), FilterOption("10,19", "PC 端"), FilterOption("19", "PC原画质")]),
                    FilterItem("status", "增加 / 扣减", [FilterOption("out", "扣减"), FilterOption("in", "增加")])]
        case .transfer:
            return [.platform, .level(), .banned]
        case .pc:
            return [.pcKeywordField, .pcLevel,
                    FilterItem("type", "操作类型", [FilterOption("1", "激活"), FilterOption("2", "续期"), FilterOption("3", "管理员修改"), FilterOption("4", "系统降级")]), .banned]
        }
    }
}

struct LogRow: Identifiable {
    let kind: LogKind
    let json: JSON
    let id: Int
    let title: String
    let tag: String
    let tagColor: Color
    let detail: String?
    /// 升级 / 改等级的：高清 → 超清 → 超高清。首次开通的从首次开通的等级开始，每升一次加一级
    let levelMove: String?
    /// 只有一步的写明从几级到几级
    let levelNote: String?
    /// 首次开通后又移过机的：会员现在在哪个账号上
    let movedTo: String?
    /// 子帐户(xx)-二级代理(yy)；不是子帐户操作的显示原来的操作人
    let operatorText: String?
    let bySubAccount: Bool
    let time: String?
    /// 会员类型；移机是 [移出方, 移入方]，配额和 PC 日志没有
    let platforms: [String]

    init(_ kind: LogKind, _ j: JSON) {
        self.kind = kind
        json = j
        id = j["id"].int
        time = j["createdAt"].string
        switch kind {
        case .activation, .member: platforms = [j["platform"].string].compactMap { $0 }
        // 后端没更新时没有这两项，就不显示
        case .transfer: platforms = [j["platformA"].string, j["platformB"].string].compactMap { $0 }
        case .quota, .pc: platforms = []
        }
        let sub = j["subOperator"].string
        bySubAccount = sub != nil
        let name = j["nickname"].string ?? j["username"].string ?? "-"
        let path = LogRow.levelPath(kind, j)
        levelMove = path.count > 1 ? path.map { Level.name($0) }.joined(separator: " → ") : nil
        levelNote = LogRow.levelNote(kind, j, path)
        movedTo = kind == .activation ? j["movedTo"].string : nil
        switch kind {
        case .activation:
            let ok = j["success"].bool
            title = name
            tag = !ok ? "失败" : LogRow.isUpgrade(j) ? "升级" : Level.name(j["level"].int)
            tagColor = ok ? .orange : .red
            detail = ok ? j["activationCode"].string : j["failReason"].string
            operatorText = sub
        case .member:
            title = name
            tag = LogRow.changeName(j["changeType"].text)
            tagColor = j["changeType"].text == "BAN" ? .red : .blue
            detail = j["remark"].string
            operatorText = sub ?? j["operatorName"].string
        case .quota:
            let amount = j["amount"].int
            title = Level.quotaTypeName(j["level"].int)
            tag = amount > 0 ? "+\(amount)" : "\(amount)"
            tagColor = amount > 0 ? .green : .red
            detail = j["reason"].string
            operatorText = sub ?? j["adminUsername"].string
        case .transfer:
            title = (j["nicknameA"].string ?? "-") + " → " + (j["nicknameB"].string ?? "-")
            tag = "移机"
            tagColor = .purple
            detail = j["remark"].string
            operatorText = sub ?? j["operatorName"].string
        case .pc:
            title = name
            tag = j["operationTypeName"].string ?? "操作"
            tagColor = .blue
            detail = LogRow.pcLevel(j["newLevel"].int) + "，到期 " + Format.time(j["newExpireAt"].string)
            operatorText = sub ?? j["operator"].string ?? j["agentUsername"].string
        }
    }

    private static func levelPath(_ kind: LogKind, _ j: JSON) -> [Int] {
        switch kind {
        case .activation:
            guard j["success"].bool else { return [] }
            let path = j["levelPath"].array.map { $0.int }
            // 后端没更新时没有升级路径，只有原等级
            return path.isEmpty ? step(j["oldLevel"].int, j["level"].int) : path
        // 说明里已经写了的不重复
        case .member: return j["remark"].text.contains("→") ? [] : step(j["oldLevel"].int, j["newLevel"].int)
        default: return []
        }
    }

    private static func step(_ old: Int, _ new: Int) -> [Int] { return old > 0 && new > 0 && old != new ? [old, new] : [] }

    private static func levelNote(_ kind: LogKind, _ j: JSON, _ path: [Int]) -> String? {
        if path.count == 2 {
            return "从 " + Level.name(path[0]) + (path[1] > path[0] ? " 升级到 " : " 改成 ") + Level.name(path[1])
        }
        return kind == .activation && path.count < 2 && isUpgrade(j) ? "升级到 " + Level.name(j["level"].int) + "（原等级没有记录）" : nil
    }

    /// 用升级码升的，或者没到期时用开通码改高等级的
    private static func isUpgrade(_ j: JSON) -> Bool {
        let old = j["oldLevel"].int
        return j["success"].bool && ([2, 6].contains(j["codeType"].int) || (old > 0 && old < j["level"].int))
    }

    /// 配额日志不对应某个会员；账号已经删除的也没有资料
    var hasMember: Bool { return kind != .quota && !json["memberDeleted"].bool && json["userId"].int > 0 }

    static func changeName(_ type: String) -> String {
        return LogKind.changeTypes.first { $0.value == type }?.label ?? type
    }

    static func pcLevel(_ level: Int) -> String { return level == 2 ? "至尊版" : "豪华版" }
}

/// 「日志」页，从上到下：类型、时间和工号、各项数量、日志列表。
/// 搜索和筛选只管列表；数量只看时间和工号。点一项数量，下面的列表就只剩这一项，再点一下恢复。
struct LogsView: View {
    @EnvironmentObject private var auth: AuthStore
    @StateObject private var pager = Pager<LogRow>()
    @State private var kind = LogKind.activation
    @State private var keyword = ""
    @State private var searched = ""
    /// 时间、工号也在里面，上面的按钮和筛选页改的是同一份
    @State private var filter = FilterValue(values: [:], from: LogRange.today.from, to: LogRange.today.to)
    /// nil = 自己选的时间
    @State private var range: LogRange? = .today
    @State private var filtering = false
    @State private var loaded = false
    /// 转时间滚轮时会连着变，停一下再查
    @State private var pendingList: Task<Void, Never>?
    @State private var pendingStats: Task<Void, Never>?
    @State private var stats: [LogStat] = []
    @State private var statsLoading = false
    @State private var statsError: String?

    private let columns = [GridItem(.adaptive(minimum: 76), spacing: 8)]

    private struct ListKey: Equatable {
        let kind: LogKind
        let query: [String: String]
    }

    private var listKey: ListKey { return ListKey(kind: kind, query: filter.query(keyword: searched)) }

    private var statsKey: [String: String] {
        return listKey.query.filter { ["from", "to", "sub"].contains($0.key) }
    }

    private var wrongRange: Bool {
        guard let from = filter.from, let to = filter.to else { return false }
        return from > to
    }

    private var kinds: [LogKind] {
        return LogKind.allCases.filter { $0 != .pc || auth.can("canUsePc") }
    }

    /// 「筛选」上的数字：时间和工号页面上已经看得到，不算
    private var filterCount: Int { return picked.keys.filter { $0 != "keywordField" }.count }

    private var picked: [String: String] { return filter.values.filter { $0.key != "sub" && $0.key != "timeField" } }

    var body: some View {
        VStack(spacing: 0) {
            Picker("类型", selection: Binding(get: { kind }, set: { switchKind($0) })) {
                ForEach(kinds) { item in Text(item.title).tag(item) }
            }
            .pickerStyle(.segmented)
            .padding(.horizontal, 16)
            .padding(.vertical, 10)
            PagedList(pager: pager, emptyText: emptyText, header: AnyView(header), onRefresh: reloadStats) { row in
                NavigationLink(destination: LogDetailView(row: row)) { LogRowView(row: row) }
            }
        }
        .searchable(text: $keyword, placement: .navigationBarDrawer(displayMode: .always), prompt: LocalizedStringKey(kind.searchPrompt))
        .onSubmit(of: .search) { searched = keyword.trimmed }
        .onChange(of: keyword) { value in
            if value.isEmpty { searched = "" }
        }
        .navigationTitle("日志")
        .navigationBarTitleDisplayMode(.inline)
        .toolbar {
            ToolbarItem(placement: .navigationBarTrailing) {
                FilterButton(count: filterCount) { filtering = true }
            }
        }
        .sheet(isPresented: $filtering) {
            FilterSheet(items: kind.filters, value: filter) { value in
                filter = value
                range = LogRange.matching(value.from, value.to)
            }
        }
        .onChange(of: listKey) { _ in loadList(delay: true) }
        .onChange(of: statsKey) { _ in loadStats(delay: true) }
        .onAppear {
            // 选着「今天」过了零点再回来，时间跟着变
            if let range = range { pick(range) }
            guard !loaded else { return }
            loaded = true
            loadList(delay: false)
            loadStats(delay: false)
        }
    }

    private var emptyText: String {
        if wrongRange { return "开始时间不能晚于结束时间" }
        let what = searched.isEmpty && filterCount == 0 ? "没有记录" : "没有符合条件的记录"
        return range == .all ? what : "这段时间" + what + "，上面可以换时间"
    }

    // MARK: - 条件

    private func switchKind(_ new: LogKind) {
        guard new != kind else { return }
        // 各种日志能筛的不一样，换一种只留时间和工号
        clearPicked()
        kind = new
    }

    private func clearPicked() {
        filter.values = filter.values.filter { $0.key == "sub" }
    }

    private func pick(_ item: LogRange) {
        range = item
        filter.from = item.from
        filter.to = item.to
    }

    private var header: some View {
        VStack(alignment: .leading, spacing: 12) {
            timeBox
            if auth.isAgent {
                StaffBar(selected: Binding(get: { filter.values["sub"] ?? "" }, set: { filter.values["sub"] = $0.isEmpty ? nil : $0 }))
            } else {
                Text("只看你自己操作的").font(.footnote).foregroundColor(.secondary)
            }
            if !wrongRange { dashboard }
        }
        .padding(.bottom, 4)
    }

    private var timeBox: some View {
        VStack(spacing: 8) {
            ScrollView(.horizontal, showsIndicators: false) {
                HStack(spacing: 8) {
                    ForEach(LogRange.allCases) { item in
                        Chip(title: item.rawValue, selected: range == item) { pick(item) }
                    }
                }
            }
            if filter.from != nil {
                DatePicker("从", selection: Binding(get: { filter.from ?? Date() }, set: { filter.from = $0; range = nil }))
            }
            if filter.to != nil {
                DatePicker("到", selection: Binding(get: { filter.to ?? Date() }, set: { filter.to = $0; range = nil }))
            }
        }
        .environment(\.timeZone, Format.beijing)
    }

    // MARK: - 数量

    /// 当前类型的各项；PC原画质记在配额日志里，PC 类型下也要看得到
    private var shownStats: [LogStat] {
        return stats.filter { $0.isAll || !$0.conditions.isEmpty }   // 「移机」没有条件，和「全部」是同一个数
            .filter { $0.kind == kind || (kind == .pc && $0.id.hasPrefix("pc")) }
            .sorted { $0.isAll && !$1.isAll }
    }

    @ViewBuilder
    private var dashboard: some View {
        if let text = statsError {
            HStack {
                Text("数量没取到：" + text).font(.footnote).foregroundColor(.secondary)
                Spacer()
                Button("重试") { reloadStats() }.font(.footnote).buttonStyle(.borderless)
            }
        } else if stats.isEmpty {
            HStack { Spacer(); ProgressView(); Spacer() }
        } else {
            LazyVGrid(columns: columns, spacing: 8) {
                ForEach(shownStats) { stat in
                    Button { tap(stat) } label: { cell(stat) }.buttonStyle(.plain)
                }
            }
            // 换条件重新统计时先变淡，免得把旧数字当成新的
            .opacity(statsLoading ? 0.4 : 1)
        }
    }

    private func cell(_ stat: LogStat) -> some View {
        let on = isSelected(stat)
        return VStack(spacing: 2) {
            Text("\(stat.count)").font(.title3.bold().monospacedDigit()).foregroundColor(on ? .white : stat.count > 0 ? stat.color : .secondary)
            Text(stat.isAll ? "全部" : stat.title).font(.caption2).foregroundColor(on ? .white : .secondary).lineLimit(1).minimumScaleFactor(0.6)
        }
        .frame(maxWidth: .infinity)
        .padding(.horizontal, 4)
        .padding(.vertical, 8)
        .background(on ? Color.accentColor : stat.count > 0 ? stat.color.opacity(0.12) : Color(.secondarySystemBackground), in: RoundedRectangle(cornerRadius: 8))
        .contentShape(Rectangle())
    }

    /// 列表现在的条件是不是正好就是这一项
    private func isSelected(_ stat: LogStat) -> Bool {
        return stat.kind == kind && picked == stat.conditions && searched == stat.keyword
    }

    private func tap(_ stat: LogStat) {
        let off = isSelected(stat)
        clearPicked()
        keyword = off ? "" : stat.keyword
        searched = keyword
        guard !off else { return }
        kind = stat.kind
        filter.values.merge(stat.conditions) { $1 }
    }

    // MARK: - 取数据

    private func loadList(delay: Bool) {
        pendingList?.cancel()
        guard !wrongRange else {
            pager.clear()
            return
        }
        let key = listKey
        pendingList = Task { @MainActor in
            if delay { try? await Task.sleep(nanoseconds: 250_000_000) }
            guard !Task.isCancelled else { return }
            await pager.start { page, size in
                let json = try await APIClient.shared.get(key.kind.path, paged: key.query, page, size)
                return (json["content"].array.map { LogRow(key.kind, $0) }, json["totalElements"].int)
            }
        }
    }

    private func reloadStats() { loadStats(delay: false) }

    private func loadStats(delay: Bool) {
        pendingStats?.cancel()
        guard !wrongRange else { return }
        let query = statsKey
        statsLoading = true
        pendingStats = Task { @MainActor in
            if delay { try? await Task.sleep(nanoseconds: 250_000_000) }
            guard !Task.isCancelled else { return }
            do {
                let json = try await APIClient.shared.get("/agent/log-stats", query)
                guard !Task.isCancelled else { return }
                stats = json["groups"].array.flatMap { $0["cards"].array }.compactMap { LogStat($0) }
                statsError = nil
            } catch {
                guard !Task.isCancelled, !(error is CancellationError) else { return }
                stats = []
                statsError = error.localizedDescription
            }
            statsLoading = false
        }
    }
}

struct LogRowView: View {
    let row: LogRow

    var body: some View {
        VStack(alignment: .leading, spacing: 4) {
            HStack {
                Text(row.title).font(.headline).lineLimit(1)
                Spacer()
                if row.json["banned"].bool { Tag(text: "封禁", color: .red) }
                Tag(text: row.tag, color: row.tagColor)
            }
            if !row.platforms.isEmpty {
                HStack(spacing: 6) {
                    ForEach(Array(row.platforms.enumerated()), id: \.offset) { item in
                        if item.offset > 0 { Text("→").font(.caption).foregroundColor(.secondary) }
                        PlatformTag(name: item.element)
                    }
                }
            }
            if let move = row.levelMove {
                Text(move).font(.subheadline.bold()).foregroundColor(.blue)
            }
            if let note = row.levelNote {
                Text(note).font(.footnote).foregroundColor(.blue)
            }
            if let name = row.movedTo {
                Text("已移机到：" + name).font(.footnote).foregroundColor(.purple).lineLimit(1)
            }
            if let detail = row.detail {
                Text(detail).font(.subheadline).lineLimit(2)
            }
            if row.hasMember {
                if row.kind != .pc {
                    Text("账号所属人备注：" + (row.json["ownerRemark"].string ?? "-")).font(.footnote).foregroundColor(.secondary).lineLimit(2)
                }
                Text("备注：" + (row.json["memberRemark"].string ?? "-")).font(.footnote).foregroundColor(.secondary).lineLimit(2)
                PeriodText(openedAt: row.json["openedAt"].string, expireAt: row.json["expireAt"].string)
                if let name = row.json["openedBy"].string {
                    Text("谁开通的：" + name).font(.footnote).foregroundColor(.secondary).lineLimit(1)
                }
            }
            if let text = row.operatorText {
                Text(text).font(.footnote).foregroundColor(row.bySubAccount ? .accentColor : .secondary)
            }
            Text(Format.time(row.time)).font(.footnote).foregroundColor(.secondary)
        }
        .padding(.vertical, 2)
    }
}

/// 点一条日志进来：这条日志的全部内容 + 会员现在的资料
struct LogDetailView: View {
    @EnvironmentObject private var auth: AuthStore
    let row: LogRow

    private struct Line: Identifiable {
        let id: Int
        let title: String
        let value: String?
    }

    var body: some View {
        List {
            Section("日志") {
                ForEach(lines(logInfo)) { line in InfoRow(line.title, line.value) }
            }
            if row.hasMember {
                Section(memberTitle) {
                    ForEach(lines(memberInfo)) { line in InfoRow(line.title, line.value) }
                    // 会员详情里能接着改备注、升级、封禁
                    if row.kind != .pc {
                        if auth.can("canViewTransferLog") {
                            NavigationLink("移机记录", destination: TransferChainView(userId: row.json["userId"].int))
                        }
                        NavigationLink("打开会员详情", destination: MemberLoaderView(userId: row.json["userId"].int))
                    } else if auth.can("canUsePc") {
                        NavigationLink("打开 PC 账号", destination: PcUserLoaderView(userId: row.json["userId"].int))
                    }
                }
            } else if row.kind != .quota {
                Section { Text("账号已经删除").foregroundColor(.secondary) }
            }
        }
        .navigationTitle(row.kind.title + "日志")
        .navigationBarTitleDisplayMode(.inline)
    }

    private func lines(_ pairs: [(String, String?)]) -> [Line] {
        return pairs.enumerated().map { Line(id: $0.offset, title: $0.element.0, value: $0.element.1) }
    }

    private var memberTitle: String {
        switch row.kind {
        case .pc: return "PC 账号现在的资料"
        case .transfer: return "移入账号现在的资料"
        default: return "会员现在的资料"
        }
    }

    private func levelChange(_ name: (Int) -> String) -> String {
        return name(row.json["oldLevel"].int) + " → " + name(row.json["newLevel"].int)
    }

    private var logInfo: [(String, String?)] {
        let j = row.json
        let time = ("时间", Optional(Format.time(row.time)))
        switch row.kind {
        case .activation:
            return [("昵称", row.title), time,
                    ("结果", j["success"].bool ? "成功" : "失败"),
                    ("失败原因", j["failReason"].string),
                    ("等级", row.levelMove ?? Level.name(j["level"].int)),
                    ("升级说明", row.levelNote),
                    ("已移机到", row.movedTo),
                    ("激活码", j["activationCode"].string),
                    ("码类型", Level.codeTypeName(j["codeType"].int)),
                    ("方式", j["deviceInfo"].string),
                    ("子帐户操作", row.operatorText),
                    ("IP", j["ipAddress"].string)]
        case .member:
            return [("昵称", row.title), time,
                    ("变更类型", row.tag),
                    ("等级变化", levelChange { Level.name($0) }),
                    ("原到期时间", Format.time(j["oldExpireAt"].string)),
                    ("新到期时间", Format.time(j["newExpireAt"].string)),
                    ("激活码", j["activationCode"].string),
                    ("说明", j["remark"].string),
                    ("操作人", row.operatorText),
                    ("IP", j["ipAddress"].string)]
        case .quota:
            return [("配额类型", row.title), ("变动数量", row.tag), time, ("原因", row.detail), ("操作人", row.operatorText)]
        case .transfer:
            return [("移出账号", j["nicknameA"].string), ("移出方类型", j["platformA"].string),
                    ("移入账号", j["nicknameB"].string), ("移入方类型", j["platformB"].string), time,
                    ("原归属代理", j["fromAgentName"].string),
                    ("移出方原设备", j["oldDeviceA"].string),
                    ("移入方原设备", j["oldDeviceB"].string),
                    ("移机码", j["transferCode"].string),
                    ("移机备注", j["remark"].string),
                    ("移出方备注", j["remarkA"].string),
                    ("操作人", row.operatorText),
                    ("IP", j["ipAddress"].string)]
        case .pc:
            return [("昵称", row.title), time,
                    ("操作类型", row.tag),
                    ("等级变化", levelChange(LogRow.pcLevel)),
                    ("时长", j["durationMonths"].int > 0 ? "\(j["durationMonths"].int) 个月" : nil),
                    ("原到期时间", Format.time(j["oldExpireAt"].string)),
                    ("新到期时间", Format.time(j["newExpireAt"].string)),
                    ("激活码", j["code"].string),
                    ("说明", j["remark"].string),
                    ("操作人", row.operatorText)]
        }
    }

    private var memberInfo: [(String, String?)] {
        let j = row.json
        let level = j["currentLevel"].int
        var info: [(String, String?)] = []
        if row.kind == .pc {
            info.append(("等级", LogRow.pcLevel(level)))
        } else {
            info.append(("类型", j["platform"].string))
            info.append(("等级", level > 0 ? Level.name(level) : "未激活"))
        }
        info.append(("开通时间", Format.time(j["openedAt"].string)))
        info.append(("到期时间", Format.time(j["expireAt"].string)))
        if let trial = j["trialCardExpireAt"].string { info.append(("日试用", Format.time(trial) + " 到期，原等级不变")) }
        if row.kind != .pc { info.append(("谁开通的", j["openedBy"].string)) }
        if row.kind != .pc { info.append(("注册时间", Format.time(j["registeredAt"].string))) }
        info.append(("状态", j["banned"].bool ? "已封禁" : "正常"))
        if row.kind != .pc { info.append(("账号所属人备注", j["ownerRemark"].string)) }
        info.append(("备注", j["memberRemark"].string))
        info.append(("设备号", j["deviceId"].string))
        return info
    }
}

// MARK: - 统计

/// 一项数量。名称、点开用什么条件都由后端给（AgentLogService.cards），所以数字和列表一定对得上
struct LogStat: Identifiable {
    let id: String
    let title: String
    let kind: LogKind
    let count: Int
    /// 列表要带的条件；keyword 单独放，它在搜索框里
    let conditions: [String: String]
    let keyword: String

    /// 这种日志的总条数，没有条件
    var isAll: Bool { return conditions.isEmpty && keyword.isEmpty && id.hasPrefix("all") }

    init?(_ j: JSON) {
        guard let kind = LogKind(rawValue: j["kind"].text), let key = j["key"].string else { return nil }
        self.kind = kind
        id = key
        title = j["title"].text
        count = j["count"].int
        let query = j["query"].stringMap
        conditions = query.filter { $0.key != "keyword" }
        keyword = query["keyword"] ?? ""
    }

    var color: Color {
        if id.hasPrefix("otg") { return .purple }
        switch id {
        case "opened", "pcOpen": return .green
        case "trial": return .pink
        case "upgrade", "level2", "levelChange", "pcRenew": return .blue
        case "failed", "ban": return .red
        case "level3", "level4", "ownerOut": return .orange
        case "level5", "transfer", "pcOriginal": return .purple
        case "level1": return .teal
        default: return .gray
        }
    }
}

enum LogRange: String, CaseIterable, Identifiable {
    case today = "今天", yesterday = "昨天", week = "近 7 天", month = "本月", all = "全部时间"

    var id: String { return rawValue }

    /// 全部时间 = 没有开始和结束
    var from: Date? {
        switch self {
        case .today: return Format.dayStart()
        case .yesterday: return Format.dayStart(daysAgo: 1)
        case .week: return Format.dayStart(daysAgo: 6)
        case .month: return Format.monthStart()
        case .all: return nil
        }
    }

    var to: Date? {
        switch self {
        case .yesterday: return Format.dayStart().addingTimeInterval(-60)
        case .all: return nil
        default: return Format.dayEnd()
        }
    }

    /// 筛选页里选的时间正好是哪一个，都不是 = nil
    static func matching(_ from: Date?, _ to: Date?) -> LogRange? {
        return allCases.first { $0.from == from && $0.to == to }
    }
}
