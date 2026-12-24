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
}

struct LogRow: Identifiable {
    let id: Int
    let title: String
    let tag: String
    let tagColor: Color
    let detail: String?
    /// 子帐户(xx)-二级代理(yy)；不是子帐户操作的显示原来的操作人
    let operatorText: String?
    let bySubAccount: Bool
    let time: String?

    init(_ kind: LogKind, _ j: JSON) {
        id = j["id"].int
        time = j["createdAt"].string
        let sub = j["subOperator"].string
        bySubAccount = sub != nil
        switch kind {
        case .activation:
            let ok = j["success"].bool
            title = j["nickname"].string ?? j["username"].string ?? "-"
            tag = ok ? Level.name(j["level"].int) : "失败"
            tagColor = ok ? .orange : .red
            detail = ok ? j["activationCode"].string : j["failReason"].string
            operatorText = sub
        case .member:
            title = j["nickname"].string ?? j["username"].string ?? "-"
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
            operatorText = sub
        case .pc:
            title = j["username"].string ?? "-"
            tag = j["operationTypeName"].string ?? "操作"
            tagColor = .blue
            let level = j["newLevel"].int == 2 ? "至尊版" : "豪华版"
            detail = level + "，到期 " + Format.time(j["newExpireAt"].string)
            operatorText = sub ?? j["operator"].string ?? j["agentUsername"].string
        }
    }

    private static func changeName(_ type: String) -> String {
        let names = ["LEVEL_CHANGE": "等级变更", "EXPIRE_CHANGE": "到期变更", "INFO_CHANGE": "信息变更",
                     "TO_TRIAL": "改为试用", "TRANSFER_OUT": "移机转出", "TRANSFER_IN": "移机转入",
                     "BAN": "封禁", "UNBAN": "解封", "BACKEND_ACTIVATE": "后台开通", "ACTIVATE": "激活"]
        return names[type] ?? type
    }
}

struct LogsView: View {
    @EnvironmentObject private var auth: AuthStore
    @StateObject private var pager = Pager<LogRow>()
    @State private var kind = LogKind.activation
    @State private var loaded = false

    private var kinds: [LogKind] {
        return LogKind.allCases.filter { $0 != .pc || auth.can("canUsePc") }
    }

    var body: some View {
        VStack(spacing: 0) {
            Picker("类型", selection: $kind) {
                ForEach(kinds) { item in Text(item.title).tag(item) }
            }
            .pickerStyle(.segmented)
            .padding()
            PagedList(pager: pager, emptyText: "还没有记录") { row in
                VStack(alignment: .leading, spacing: 4) {
                    HStack {
                        Text(row.title).font(.headline).lineLimit(1)
                        Spacer()
                        Tag(text: row.tag, color: row.tagColor)
                    }
                    if let detail = row.detail {
                        Text(detail).font(.subheadline).textSelection(.enabled)
                    }
                    if let text = row.operatorText {
                        Text(text).font(.footnote).foregroundColor(row.bySubAccount ? .accentColor : .secondary)
                    }
                    Text(Format.time(row.time)).font(.footnote).foregroundColor(.secondary)
                }
                .padding(.vertical, 2)
            }
        }
        .navigationTitle("日志")
        .navigationBarTitleDisplayMode(.inline)
        .onChange(of: kind) { _ in load() }
        .onAppear {
            guard !loaded else { return }
            loaded = true
            load()
        }
    }

    private func load() {
        let current = kind
        Task {
            await pager.start { page, size in
                let json = try await APIClient.shared.get(current.path, ["page": "\(page)", "size": "\(size)"])
                return (json["content"].array.map { LogRow(current, $0) }, json["totalElements"].int)
            }
        }
    }
}
