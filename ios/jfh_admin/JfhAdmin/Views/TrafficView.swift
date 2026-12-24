import SwiftUI

struct TrafficLog: Identifiable {
    let id: Int
    let amount: Int
    let balance: Int
    let reason: String?
    let operatorText: String
    let time: String?

    init(_ j: JSON) {
        id = j["id"].int
        amount = j["amount"].int
        balance = j["balanceAfter"].int
        reason = j["reason"].string
        operatorText = j["subOperator"].string ?? j["operatorUsername"].string ?? "-"
        time = j["createdAt"].string
    }
}

struct TrafficView: View {
    @EnvironmentObject private var auth: AuthStore
    @StateObject private var runner = ActionRunner()
    @State private var user = ""
    @State private var amount = ""
    @State private var reason = ""
    @State private var hours = ""

    private var gigabytes: Double? {
        guard let value = Double(amount.trimmed), value >= 0.01 else { return nil }
        return value
    }

    var body: some View {
        Form {
            Section {
                InfoRow("流量余额", Format.gb(auth.quota("points")))
                InfoRow("SRT全码配额", "\(auth.quota("quotaSrtFull"))")
                NavigationLink("流量流水", destination: TrafficLogView())
            }
            Section {
                TextField("用户ID / 账号 / 昵称", text: $user).plainInput()
            } footer: {
                Text(auth.can("canRechargeAllMembers") ? "充值：全网会员都能充，不改变归属。" : (auth.isAgent ? "充值：只能充自己名下的会员。" : "充值：只能充所属二级代理名下的会员。"))
            }
            Section("充值流量") {
                TextField("流量（GB）", text: $amount).keyboardType(.decimalPad)
                TextField("原因，可不填", text: $reason)
                SubmitButton(title: "充值", disabled: user.trimmed.isEmpty || gigabytes == nil) { confirmGrant() }
            }
            Section {
                TextField("时长（小时），留空按后台默认", text: $hours).keyboardType(.numberPad)
                SubmitButton(title: "开通 SRT全码", disabled: user.trimmed.isEmpty || auth.quota("quotaSrtFull") <= 0) { confirmOpen() }
            } header: {
                Text("SRT全码")
            } footer: {
                Text(auth.scope("permSrtFullScope") == 2 ? "全网账号都能开。" : "只能开名下的会员。")
            }
        }
        .navigationTitle("流量 / SRT全码")
        .navigationBarTitleDisplayMode(.inline)
        .feedback(runner)
    }

    private func confirmGrant() {
        guard let value = gigabytes else { return }
        let target = user.trimmed
        let body: [String: Any] = ["user": target, "amount": value, "reason": reason.trimmed]
        runner.ask("给 \(target) 充值 \(amount.trimmed)GB？", message: auth.isAgent ? "从你的流量余额里扣。" : "从所属二级代理的流量余额里扣。", button: "确认充值") {
            send("/agent/srt-points/grant-to-user", body, success: "充值成功")
        }
    }

    private func confirmOpen() {
        let target = user.trimmed
        var body: [String: Any] = ["user": target]
        let length = Int(hours.trimmed)
        if !hours.trimmed.isEmpty {
            guard let h = length, h >= 1, h <= 87600 else {
                runner.warn("时长填 1-87600 的整数，或者留空")
                return
            }
            body["hours"] = h
        }
        let request = body
        runner.ask("给 \(target) 开通 SRT全码？", message: (length.map { "\($0) 小时" } ?? "时长按后台默认") + "，扣 1 个 SRT全码配额。", button: "确认开通") {
            send("/agent/srt-points/open-srt-full", request, success: "SRT全码开通成功")
        }
    }

    private func send(_ path: String, _ body: [String: Any], success: String) {
        runner.run {
            let json = try await APIClient.shared.post(path, body)
            await auth.refreshProfile()
            // 按昵称也能充，结果里带上实际操作到的人，免得同名弄错
            var text = success
            if let name = json["username"].string {
                text += "\nID \(json["userId"].text)，账号 \(name)"
                if let nick = json["nickname"].string { text += "，昵称 \(nick)" }
            }
            return text
        } after: {
            amount = ""
            reason = ""
            hours = ""
        }
    }
}

struct TrafficLogView: View {
    @StateObject private var pager = Pager<TrafficLog>()

    var body: some View {
        PagedList(pager: pager, emptyText: "还没有流水") { log in
            VStack(alignment: .leading, spacing: 4) {
                HStack {
                    Text((log.amount >= 0 ? "+" : "") + Format.gb(log.amount))
                        .font(.headline)
                        .foregroundColor(log.amount >= 0 ? .green : .red)
                    Spacer()
                    Text("余 " + Format.gb(log.balance)).font(.footnote).foregroundColor(.secondary)
                }
                if let reason = log.reason { Text(reason).font(.subheadline) }
                Text(log.operatorText).font(.footnote).foregroundColor(.secondary)
                Text(Format.time(log.time)).font(.footnote).foregroundColor(.secondary)
            }
            .padding(.vertical, 2)
        }
        .navigationTitle("流量流水")
        .navigationBarTitleDisplayMode(.inline)
        .task {
            await pager.start { page, size in
                let json = try await APIClient.shared.get("/agent/srt-points/my-logs", ["page": "\(page)", "size": "\(size)"])
                return (json["list"].array.map { TrafficLog($0) }, json["total"].int)
            }
        }
    }
}
