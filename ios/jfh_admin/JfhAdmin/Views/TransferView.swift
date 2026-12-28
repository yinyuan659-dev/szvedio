import SwiftUI

struct TransferView: View {
    @EnvironmentObject private var auth: AuthStore
    @StateObject private var runner = ActionRunner()
    @State private var from = ""
    @State private var to = ""
    @State private var carryTraffic = true
    @State private var remark = ""
    @State private var remarkA = ""
    @State private var remarkB = ""
    @State private var ownerRemark = ""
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
                Text("会员从 A 转到 B：A 变成普通用户，B 得到 A 的等级、到期时间和账号所属人备注。")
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
                    TextField("移机备注，可不填", text: $remark)
                    InfoRow("剩余移机配额", "\(auth.quota("quotaTransfer"))")
                } footer: {
                    Text("不勾选时流量余额留在用户A；原画质始终跟会员一起转。")
                }
                Section {
                    HStack {
                        Text("用户A")
                        TextField("新备注，留空不改", text: $remarkA).multilineTextAlignment(.trailing)
                    }
                    HStack {
                        Text("用户B")
                        TextField("新备注，留空不改", text: $remarkB).multilineTextAlignment(.trailing)
                    }
                } header: {
                    Text("修改备注（账号现在谁在用）")
                } footer: {
                    Text("可不填，留空不改。")
                }
                Section {
                    TextField("留空不变", text: $ownerRemark)
                } header: {
                    Text("账号所属人备注")
                } footer: {
                    Text("跟着会员移到用户B。要变更所属人就改这里。")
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
                PlatformRow(name: info["platform"].string)
                if let model = info["deviceModel"].string { InfoRow("机型", model) }
                InfoRow("等级", info["member"].bool ? (info["activationLevelName"].string ?? "会员") : "普通用户")
                if info["member"].bool { InfoRow("到期", Format.time(info["activationExpireAt"].string)) }
                InfoRow("原画质", info["srtFull"].bool ? "有" : "无")
                InfoRow("归属", info["ownerAgent"].string)
                InfoRow("账号所属人备注", info["ownerRemark"].string)
                InfoRow("备注", info["remark"].string)
            } else {
                Text(info["message"].string ?? "没有找到").foregroundColor(.red)
            }
        }
    }

    private func check() {
        let query = ["a": from.trimmed, "b": to.trimmed]
        runner.run {
            let p = try await APIClient.shared.get("/agent/transfer/preview", query)
            preview = p
            // 预填当前备注，方便在原有基础上修改
            remarkA = p["a"]["remark"].string ?? ""
            remarkB = p["b"]["remark"].string ?? ""
            ownerRemark = p["a"]["ownerRemark"].string ?? ""
            return nil
        }
    }

    private var ownerText: String {
        let old = preview?["a"]["ownerRemark"].string ?? "没填"
        let new = ownerRemark.trimmed
        return new.isEmpty || new == old ? "\(old)，跟着会员走" : "\(old) 改成 \(new)"
    }

    private func confirm() {
        let typeA = preview?["a"]["platform"].string ?? "-"
        let typeB = preview?["b"]["platform"].string ?? "-"
        runner.ask("把 \(from.trimmed) 的会员移到 \(to.trimmed)？",
                   message: "类型：\(typeA) → \(typeB)。账号所属人：\(ownerText)。会扣 1 个移机配额。流量\(carryTraffic ? "一起移走" : "留在用户A")。",
                   button: "确认移机", destructive: true) { submit() }
    }

    private func submit() {
        var body: [String: Any] = ["usernameA": from.trimmed, "usernameB": to.trimmed,
                                   "remark": remark.trimmed, "carryTraffic": carryTraffic]
        if !remarkA.trimmed.isEmpty { body["remarkA"] = remarkA.trimmed }
        if !remarkB.trimmed.isEmpty { body["remarkB"] = remarkB.trimmed }
        if !ownerRemark.trimmed.isEmpty { body["ownerRemark"] = ownerRemark.trimmed }
        let request = body
        runner.run {
            let json = try await APIClient.shared.post("/agent/transfer/direct", request)
            await auth.refreshProfile()
            return json["message"].string ?? "移机成功"
        } after: {
            from = ""
            to = ""
            remark = ""
            remarkA = ""
            remarkB = ""
            ownerRemark = ""
            carryTraffic = true
            preview = nil
        }
    }
}
