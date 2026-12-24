import SwiftUI

struct TransferView: View {
    @EnvironmentObject private var auth: AuthStore
    @StateObject private var runner = ActionRunner()
    @State private var from = ""
    @State private var to = ""
    @State private var carryTraffic = true
    @State private var remark = ""
    @State private var preview: JSON?

    private var canSubmit: Bool {
        guard let p = preview else { return false }
        return p["a"]["found"].bool && p["b"]["found"].bool && p["blockReason"].string == nil
            && auth.quota("quotaTransfer") > 0
    }

    var body: some View {
        Form {
            Section {
                TextField("用户A 昵称（会员，转出）", text: $from).plainInput()
                TextField("用户B 昵称（普通用户，转入）", text: $to).plainInput()
                Button("核对两个账号") { check() }.disabled(from.trimmed.isEmpty || to.trimmed.isEmpty)
            } footer: {
                Text("会员从 A 转到 B：A 变成普通用户，B 得到 A 的等级和到期时间。")
            }
            .onChange(of: from) { _ in preview = nil }
            .onChange(of: to) { _ in preview = nil }

            if let p = preview {
                account("用户A（转出）", p["a"])
                account("用户B（转入）", p["b"])
                if let reason = p["blockReason"].string {
                    Section { Text(reason).foregroundColor(.red) }
                }
                Section {
                    Toggle("流量一起移走", isOn: $carryTraffic)
                    TextField("备注，可不填", text: $remark)
                    InfoRow("剩余移机配额", "\(auth.quota("quotaTransfer"))")
                } footer: {
                    Text("不勾选时流量余额留在用户A；SRT全码始终跟会员一起转。")
                }
                Section {
                    SubmitButton(title: "执行移机", disabled: !canSubmit) { confirm() }
                }
            }
        }
        .navigationTitle("执行移机")
        .navigationBarTitleDisplayMode(.inline)
        .feedback(runner)
    }

    @ViewBuilder
    private func account(_ title: String, _ info: JSON) -> some View {
        Section(title) {
            if info["found"].bool {
                InfoRow("昵称", info["nickname"].string)
                InfoRow("机型", [info["platform"].string, info["deviceModel"].string].compactMap { $0 }.joined(separator: " · "))
                InfoRow("等级", info["member"].bool ? (info["activationLevelName"].string ?? "会员") : "普通用户")
                if info["member"].bool { InfoRow("到期", Format.time(info["activationExpireAt"].string)) }
                InfoRow("SRT全码", info["srtFull"].bool ? "有" : "无")
                InfoRow("归属", info["ownerAgent"].string)
                InfoRow("备注", info["remark"].string)
            } else {
                Text(info["message"].string ?? "没有找到").foregroundColor(.red)
            }
        }
    }

    private func check() {
        let query = ["a": from.trimmed, "b": to.trimmed]
        runner.run {
            preview = try await APIClient.shared.get("/agent/transfer/preview", query)
            return nil
        }
    }

    private func confirm() {
        runner.ask("把 \(from.trimmed) 的会员移到 \(to.trimmed)？",
                   message: "会扣 1 个移机配额。流量\(carryTraffic ? "一起移走" : "留在用户A")。",
                   button: "确认移机", destructive: true) { submit() }
    }

    private func submit() {
        let body: [String: Any] = ["usernameA": from.trimmed, "usernameB": to.trimmed,
                                   "remark": remark.trimmed, "carryTraffic": carryTraffic]
        runner.run {
            let json = try await APIClient.shared.post("/agent/transfer/direct", body)
            await auth.refreshProfile()
            return json["message"].string ?? "移机成功"
        } after: {
            from = ""
            to = ""
            remark = ""
            carryTraffic = true
            preview = nil
        }
    }
}
