import SwiftUI

/// 会员 / 日志 / PC 账号列表共用的筛选，参数和网页后台是同一套（后端 AgentSearchQuery）
struct FilterOption: Identifiable, Hashable {
    let value: String
    let label: String
    var id: String { return value }

    init(_ value: String, _ label: String) {
        self.value = value
        self.label = label
    }
}

struct FilterItem: Identifiable {
    let key: String
    let title: String
    let options: [FilterOption]
    var id: String { return key }

    init(_ key: String, _ title: String, _ options: [FilterOption]) {
        self.key = key
        self.title = title
        self.options = options
    }

    static let keywordField = FilterItem("keywordField", "搜索框搜哪一项",
                                         [FilterOption("nickname", "昵称 / 账号"), FilterOption("deviceId", "设备号"), FilterOption("remark", "备注"),
                                          FilterOption("ownerRemark", "账号所属人备注")])
    /// PC 账号没有账号所属人备注
    static let pcKeywordField = FilterItem("keywordField", keywordField.title, keywordField.options.filter { $0.value != "ownerRemark" })
    static let platform = FilterItem("platform", "会员类型",
                                     [FilterOption("VIP_VIEW", "iOS"), FilterOption("ANDROID_VIEW", "Android"), FilterOption("ANDROID_OTG_VIEW", "Android-otg"),
                                      FilterOption("ANDROID_SRT_VIEW", "Android-srt"), FilterOption("ANDROID_CS_VIEW", "Android-cs"), FilterOption("ANDROID_JFQ_VIEW", "Android-jfq")])
    static let banned = FilterItem("banned", "封禁", [FilterOption("0", "正常"), FilterOption("1", "已封禁")])
    static let openType = FilterItem("openType", "开通方式",
                                     [FilterOption("normal", "正式"), FilterOption("trial", "日试用"), FilterOption("otg", "OTG码"),
                                      FilterOption("upgraded", "升级过的")])
    static let codeType = FilterItem("type", "码类型",
                                     [FilterOption("1", "普通激活码"), FilterOption("1,4", "普通激活码 + OTG码"), FilterOption("2,6", "升级码"), FilterOption("3", "日试用码"),
                                      FilterOption("4", "OTG码"), FilterOption("5", "SRT全码")])
    static let pcLevel = FilterItem("level", "等级", [FilterOption("1", "豪华版"), FilterOption("2", "至尊版")])

    /// zero：0 级叫什么，不写就没有这一项
    static func level(zero: String? = nil) -> FilterItem {
        let levels = [1, 2, 3, 4, 5].map { (n: Int) in FilterOption("\(n)", Level.name(n)) }
        return FilterItem("level", "等级", (zero.map { [FilterOption("0", $0)] } ?? []) + levels)
    }

    static let timeFields = [FilterOption("activated", "开通时间"), FilterOption("expire", "到期时间"),
                             FilterOption("created", "注册时间"), FilterOption("login", "最近登录")]
}

struct FilterValue: Equatable {
    /// key → 选中的值；没选的不在里面
    var values: [String: String] = [:]
    var from: Date?
    var to: Date?

    /// 几项生效了（按时间搜算一项；「搜哪一项」「哪个时间」只是说明，不算）
    var count: Int {
        let picked = values.keys.filter { $0 != "keywordField" && $0 != "timeField" }.count
        return picked + (from != nil || to != nil ? 1 : 0)
    }

    func query(keyword: String) -> [String: String] {
        var query = values
        if keyword.isEmpty {
            query["keywordField"] = nil
        } else {
            query["keyword"] = keyword
        }
        if let from = from { query["from"] = Format.serverMinute(from) }
        if let to = to { query["to"] = Format.serverMinute(to) }
        if from == nil && to == nil { query["timeField"] = nil }
        return query
    }
}

/// 导航栏上的「筛选」，生效几项就显示几
struct FilterButton: View {
    let count: Int
    let action: () -> Void

    var body: some View {
        Button(action: action) {
            Text(count > 0 ? "筛选(\(count))" : "筛选")
        }
    }
}

struct FilterSheet: View {
    let items: [FilterItem]
    /// 能搜好几种时间时的选项，第一个是默认；只有一种时间就留空
    let timeFields: [FilterOption]
    /// 按工号筛的那一项叫什么
    let subTitle: String
    let onApply: (FilterValue) -> Void

    @EnvironmentObject private var auth: AuthStore
    @Environment(\.dismiss) private var dismiss
    @State private var value: FilterValue
    @State private var subAccounts: [FilterOption]?

    init(items: [FilterItem], timeFields: [FilterOption] = [], subTitle: String = "谁开通 / 操作的", value: FilterValue, onApply: @escaping (FilterValue) -> Void) {
        self.items = items
        self.timeFields = timeFields
        self.subTitle = subTitle
        self.onApply = onApply
        _value = State(initialValue: value)
    }

    var body: some View {
        NavigationView {
            Form {
                Section {
                    ForEach(items) { item in picker(item) }
                    // 哪个子帐户开通 / 操作的：只有二级代理本人能搜
                    if auth.isAgent {
                        if let options = subAccounts {
                            picker(FilterItem("sub", subTitle, options))
                        } else {
                            HStack { Text(subTitle); Spacer(); ProgressView() }
                        }
                    }
                }
                timeSection
                Section {
                    Button("清空筛选", role: .destructive) { value = FilterValue() }
                }
            }
            .navigationTitle("筛选")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) { Button("取消") { dismiss() } }
                ToolbarItem(placement: .confirmationAction) {
                    Button("搜索") {
                        // 没动过「按哪个时间」就是选着第一个，要明确带上，后端不传时默认按注册时间
                        if value.values["timeField"] == nil { value.values["timeField"] = timeFields.first?.value }
                        onApply(value)
                        dismiss()
                    }
                    .disabled(wrongRange)
                }
            }
        }
        .navigationViewStyle(.stack)
        .task { await loadSubAccounts() }
    }

    private func picker(_ item: FilterItem) -> some View {
        Picker(item.title, selection: binding(item.key)) {
            Text("全部").tag("")
            ForEach(item.options) { option in Text(option.label).tag(option.value) }
        }
    }

    private func binding(_ key: String, fallback: String = "") -> Binding<String> {
        return Binding(get: { value.values[key] ?? fallback }, set: { value.values[key] = $0.isEmpty ? nil : $0 })
    }

    // MARK: - 时间

    private var wrongRange: Bool {
        guard let from = value.from, let to = value.to else { return false }
        return from > to
    }

    private var timeSection: some View {
        Section {
            if let first = timeFields.first {
                Picker("按哪个时间", selection: binding("timeField", fallback: first.value)) {
                    ForEach(timeFields) { option in Text(option.label).tag(option.value) }
                }
            }
            HStack {
                Button("今天") { recent(days: 1) }
                Spacer()
                Button("近 7 天") { recent(days: 7) }
                Spacer()
                Button("近 30 天") { recent(days: 30) }
            }
            .buttonStyle(.borderless)
            Toggle("开始时间", isOn: Binding(get: { value.from != nil }, set: { value.from = $0 ? Format.dayStart() : nil }))
            if value.from != nil {
                DatePicker("从", selection: Binding(get: { value.from ?? Date() }, set: { value.from = $0 }))
            }
            Toggle("结束时间", isOn: Binding(get: { value.to != nil }, set: { value.to = $0 ? Format.dayEnd() : nil }))
            if value.to != nil {
                DatePicker("到", selection: Binding(get: { value.to ?? Date() }, set: { value.to = $0 }))
            }
        } header: {
            Text("时间（北京时间）")
        } footer: {
            if wrongRange { Text("开始时间不能晚于结束时间") }
        }
        .environment(\.timeZone, Format.beijing)
    }

    private func recent(days: Int) {
        value.from = Format.dayStart(daysAgo: days - 1)
        value.to = Format.dayEnd()
    }

    @MainActor
    private func loadSubAccounts() async {
        guard auth.isAgent, subAccounts == nil else { return }
        let json = try? await APIClient.shared.get("/agent/sub-account-options")
        let subs = (json?.array ?? []).map { FilterOption($0["id"].text, $0["name"].text) }
        var options = [FilterOption("none", "二级代理本人"), FilterOption("any", "全部子帐户")] + subs
        // 名单没取到时，之前选中的那个也要留在选项里
        if let picked = value.values["sub"], !options.contains(where: { $0.value == picked }) {
            options.append(FilterOption(picked, "子帐户 \(picked)"))
        }
        subAccounts = options
    }
}

/// 圆角小按钮，选中的变成主色
struct Chip: View {
    let title: String
    let selected: Bool
    let action: () -> Void

    var body: some View {
        Button(action: action) {
            Text(title)
                .font(.subheadline)
                .lineLimit(1)
                .foregroundColor(selected ? .white : .primary)
                .padding(.horizontal, 12)
                .padding(.vertical, 7)
                .background(selected ? Color.accentColor : Color(.secondarySystemBackground), in: Capsule())
        }
        .buttonStyle(.plain)
    }
}

/// 一排工号，点一下切换：空 = 全部，none = 二级代理本人，数字 = 子帐户 id。只有二级代理本人能用
struct StaffBar: View {
    @Binding var selected: String
    @State private var subs: [FilterOption] = []

    var body: some View {
        ScrollView(.horizontal, showsIndicators: false) {
            HStack(spacing: 8) {
                ForEach([FilterOption("", "全部工号"), FilterOption("none", "二级代理本人")] + subs) { item in
                    Chip(title: item.label, selected: selected == item.value) { selected = item.value }
                }
            }
        }
        .task {
            guard subs.isEmpty, let json = try? await APIClient.shared.get("/agent/sub-account-options") else { return }
            subs = json.array.map { FilterOption($0["id"].text, $0["name"].text) }
        }
    }
}
