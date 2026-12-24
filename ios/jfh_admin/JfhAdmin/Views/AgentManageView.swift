import SwiftUI

/// 二级代理管理的下级代理（名单由总后台指定）
struct ManagedAgent: Identifiable {
    let id: Int
    let username: String
    let nickname: String?
    let phone: String?
    private let raw: JSON

    init(_ j: JSON) {
        id = j["id"].int
        username = j["username"].text
        nickname = j["nickname"].string
        phone = j["phone"].string
        raw = j
    }

    var name: String { return nickname ?? username }

    func quota(_ kind: QuotaKind) -> Int { return raw[kind.key].int }
}

/// 可以转移的配额。type 编号和后端 transferQuotaBetweenAgents 一致，key 是配额字段名
struct QuotaKind: Identifiable, Equatable {
    let type: Int
    let key: String
    var id: Int { return type }
    var name: String { return Level.quotaTypeName(type) }

    static let all: [QuotaKind] = [
        QuotaKind(type: 1, key: "quotaSd"),
        QuotaKind(type: 2, key: "quotaHd"),
        QuotaKind(type: 3, key: "quotaFhd"),
        QuotaKind(type: 4, key: "quota4k"),
        QuotaKind(type: 17, key: "quotaLv5"),
        QuotaKind(type: 5, key: "quotaUpgradeHd"),
        QuotaKind(type: 6, key: "quotaUpgradeFhd"),
        QuotaKind(type: 7, key: "quotaUpgrade4k"),
        QuotaKind(type: 18, key: "quotaUpgradeLv5"),
        QuotaKind(type: 13, key: "quotaOtg1"),
        QuotaKind(type: 14, key: "quotaOtg2"),
        QuotaKind(type: 15, key: "quotaOtg3"),
        QuotaKind(type: 16, key: "quotaOtg4"),
        QuotaKind(type: 20, key: "quotaOtgUpgrade2"),
        QuotaKind(type: 21, key: "quotaOtgUpgrade3"),
        QuotaKind(type: 22, key: "quotaOtgUpgrade4"),
        QuotaKind(type: 8, key: "quotaDailyTrial"),
        QuotaKind(type: 9, key: "quotaTransfer"),
        QuotaKind(type: 12, key: "quotaSrtFull"),
        QuotaKind(type: 10, key: "quotaPcSupreme"),
        QuotaKind(type: 19, key: "quotaPcOriginal")
    ]
}

struct AgentManageView: View {
    @State private var agents: [ManagedAgent] = []
    @State private var loaded = false
    @State private var errorText: String?

    var body: some View {
        List {
            if let errorText = errorText {
                Section {
                    Text(errorText).font(.footnote).foregroundColor(.secondary)
                    Button("重试") { Task { await load() } }
                }
            }
            if loaded && agents.isEmpty && errorText == nil {
                Text("暂无管理的代理，请联系总后台添加。").foregroundColor(.secondary)
            }
            if !agents.isEmpty {
                Section {
                    ForEach(agents) { agent in
                        NavigationLink(destination: ManagedAgentView(agent: agent, onChanged: reload)) {
                            VStack(alignment: .leading, spacing: 4) {
                                Text(agent.name).font(.headline)
                                Text("账号 " + agent.username + (agent.phone.map { " · " + $0 } ?? ""))
                                    .font(.footnote)
                                    .foregroundColor(.secondary)
                            }
                            .padding(.vertical, 2)
                        }
                    }
                } footer: {
                    Text("共 \(agents.count) 个代理，名单由总后台指定。点进去看配额、转移配额。")
                }
            }
        }
        .overlay { if !loaded { ProgressView() } }
        .refreshable { await load() }
        .navigationTitle("代理管理")
        .navigationBarTitleDisplayMode(.inline)
        .task { if !loaded { await load() } }
    }

    private func reload() { Task { await load() } }

    private func load() async {
        do {
            let json = try await APIClient.shared.get("/agent/managed-agents")
            agents = json.array.map { ManagedAgent($0) }
            errorText = nil
        } catch is CancellationError {
            return
        } catch {
            errorText = error.localizedDescription
        }
        loaded = true
    }
}

struct ManagedAgentView: View {
    let agent: ManagedAgent
    let onChanged: () -> Void

    var body: some View {
        List {
            Section {
                InfoRow("账号", agent.username)
                InfoRow("昵称", agent.nickname)
                InfoRow("电话", agent.phone)
            }
            Section {
                NavigationLink("转移配额给他", destination: QuotaTransferView(agent: agent, onDone: onChanged))
            }
            Section("他的剩余配额") {
                ForEach(QuotaKind.all) { kind in
                    InfoRow(kind.name, "\(agent.quota(kind))")
                }
            }
        }
        .navigationTitle(agent.name)
        .navigationBarTitleDisplayMode(.inline)
    }
}

struct QuotaTransferView: View {
    @EnvironmentObject private var auth: AuthStore
    @Environment(\.dismiss) private var dismiss
    @StateObject private var runner = ActionRunner()
    @State private var type = 0
    @State private var amount = ""
    let agent: ManagedAgent
    let onDone: () -> Void

    init(agent: ManagedAgent, onDone: @escaping () -> Void) {
        self.agent = agent
        self.onDone = onDone
    }

    private var kind: QuotaKind? { return QuotaKind.all.first { $0.type == type } }

    var body: some View {
        Form {
            Section {
                InfoRow("转给", "\(agent.name)（\(agent.username)）")
                Picker("配额类型", selection: $type) {
                    Text("请选择").tag(0)
                    ForEach(QuotaKind.all) { kind in
                        Text("\(kind.name)（剩 \(auth.quota(kind.key))）").tag(kind.type)
                    }
                }
                TextField("数量", text: $amount).keyboardType(.numberPad)
            } footer: {
                Text("从你的配额里扣，加到对方名下，不能撤销。")
            }
            Section {
                SubmitButton(title: "转移", disabled: kind == nil || amount.trimmed.isEmpty) { check() }
            }
        }
        .navigationTitle("转移配额")
        .navigationBarTitleDisplayMode(.inline)
        .feedback(runner)
        .task { await auth.refreshProfile() }
    }

    private func check() {
        guard let kind = kind else { return }
        guard let count = Int(amount.trimmed), (1...10000).contains(count) else {
            runner.warn("数量请填 1 到 10000 的整数")
            return
        }
        let mine = auth.quota(kind.key)
        guard count <= mine else {
            runner.warn("配额不足，\(kind.name)只剩 \(mine) 个")
            return
        }
        runner.ask("转给 \(agent.name)？",
                   message: "\(count) 个\(kind.name)配额，转出后不能撤销。",
                   button: "确认转移") { submit(kind, count) }
    }

    private func submit(_ kind: QuotaKind, _ count: Int) {
        runner.run {
            _ = try await APIClient.shared.post("/agent/managed-agents/transfer-quota",
                                                ["toAgentId": agent.id, "quotaType": kind.type, "amount": count])
            await auth.refreshProfile()
            return "已转给 \(agent.name) \(count) 个\(kind.name)配额"
        } after: {
            onDone()
            dismiss()
        }
    }
}
