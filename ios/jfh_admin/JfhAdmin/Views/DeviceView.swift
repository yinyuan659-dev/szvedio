import SwiftUI

struct DeviceUser: Identifiable {
    let id: Int
    let username: String
    let nickname: String?
    let platform: String
    let activated: Bool
    let own: Bool
    let deviceId: String
    let canReset: Bool
    let canSetNode: Bool
    let srsId: Int?
    let srsNode: String?
    let srsExpireAt: String?
    let srsExpired: Bool
    let srsHours: Int
    let srtId: Int?
    let srtNode: String?
    let srtExpireAt: String?
    let srtExpired: Bool
    let srtHours: Int

    init(_ j: JSON) {
        id = j["id"].int
        username = j["username"].text
        nickname = j["nickname"].string
        platform = j["platform"].string ?? "-"
        activated = j["activated"].bool
        own = j["own"].bool
        deviceId = j["deviceId"].text
        canReset = j["canReset"].bool
        canSetNode = j["canSetNode"].bool
        srsId = j["assignedStreamIpId"].optInt
        srsNode = j["srsNode"].string
        srsExpireAt = j["srsExpireAt"].string
        srsExpired = j["srsExpired"].bool
        srsHours = j["srsRemainingHours"].int
        srtId = j["srtNodeId"].optInt
        srtNode = j["srtNode"].string
        srtExpireAt = j["srtExpireAt"].string
        srtExpired = j["srtExpired"].bool
        srtHours = j["srtRemainingHours"].int
    }

    static func nodeText(_ node: String?, _ expireAt: String?, _ expired: Bool) -> String {
        guard let node = node else { return "自动" }
        guard let expireAt = expireAt else { return node + "，不到期" }
        return node + (expired ? "，已到期 " : "，到 ") + Format.time(expireAt)
    }
}

struct DeviceView: View {
    @StateObject private var runner = ActionRunner()
    @State private var keyword = ""
    @State private var users: [DeviceUser] = []
    @State private var searched = false

    var body: some View {
        List {
            Section {
                HStack {
                    TextField("账号、昵称或设备号", text: $keyword)
                        .plainInput()
                        .submitLabel(.search)
                        .onSubmit(search)
                    Button("搜索", action: search).disabled(keyword.trimmed.count < 2)
                }
            } footer: {
                Text("设备号写 6 位以上就能搜。只显示你有权限操作的账号。")
            }
            if searched && users.isEmpty {
                Text("没有可操作的账号").foregroundColor(.secondary)
            }
            ForEach(users) { user in
                Section {
                    InfoRow("账号", user.username)
                    InfoRow("昵称", user.nickname)
                    InfoRow("类型", user.platform + (user.activated ? "，已激活" : "，未激活") + (user.own ? "，名下" : ""))
                    InfoRow("SRS 节点", DeviceUser.nodeText(user.srsNode, user.srsExpireAt, user.srsExpired))
                    InfoRow("SRT 节点", DeviceUser.nodeText(user.srtNode, user.srtExpireAt, user.srtExpired))
                    if user.canSetNode {
                        NavigationLink("设置推流节点", destination: NodeView(user: user, onDone: reload))
                    }
                    if user.canReset {
                        DeviceOpButtons(userId: user.id, name: user.username, deviceId: user.deviceId, runner: runner, onDone: reload)
                    }
                }
            }
        }
        .navigationTitle("用户节点 / 设备重置")
        .navigationBarTitleDisplayMode(.inline)
        .feedback(runner)
    }

    private func search() {
        guard keyword.trimmed.count >= 2 else { return }
        runner.run {
            try await load()
            return nil
        }
    }

    private func reload() {
        Task { try? await load() }
    }

    private func load() async throws {
        let json = try await APIClient.shared.get("/agent/device-users/search", ["keyword": keyword.trimmed])
        users = json["rows"].array.map { DeviceUser($0) }
        searched = true
    }
}

/// 重置芯片 / 重置设备覆盖 / 退出程序，会员详情和设备页共用
struct DeviceOpButtons: View {
    static let hint = "客户卸载重装后提示“已绑定其他手机的安全密钥”：用重置芯片。客户换手机：用重置设备覆盖。"

    let userId: Int
    let name: String
    let deviceId: String
    @ObservedObject var runner: ActionRunner
    let onDone: () -> Void

    var body: some View {
        Button("重置芯片") {
            ask("重置 \(name) 的芯片？", "客户重新登录时会登记手机新的安全密钥。请先确认是客户本人。", "重置", "reset-chip")
        }
        .disabled(deviceId.isEmpty)
        Button("重置设备覆盖") {
            ask("重置 \(name) 的设备？", "会清空设备号，下次登录重新绑定手机。清空后就不能再重置芯片了。", "重置", "reset-device-override")
        }
        Button("退出程序") {
            ask("让 \(name) 的手机退出程序？", "手机会停止推流并直接关闭 App，不提示，要客户自己重新打开。", "退出程序", "exit-app")
        }
        .disabled(deviceId.isEmpty)
    }

    private func ask(_ title: String, _ message: String, _ button: String, _ action: String) {
        runner.ask(title, message: message, button: button, destructive: true) {
            runner.run {
                let json = try await APIClient.shared.post("/agent/device-users/\(userId)/\(action)")
                return json["message"].string ?? "已完成"
            } after: {
                onDone()
            }
        }
    }
}

struct NodeView: View {
    private struct Node: Identifiable {
        let id: Int
        let title: String
    }

    @Environment(\.dismiss) private var dismiss
    @StateObject private var runner = ActionRunner()
    @State private var srsNodes: [Node] = []
    @State private var srtNodes: [Node] = []
    /// 0 = 自动
    @State private var srsId: Int
    @State private var srtId: Int
    @State private var srsHours: String
    @State private var srtHours: String
    private let user: DeviceUser
    private let onDone: () -> Void
    private let originalSrsHours: String
    private let originalSrtHours: String

    init(user: DeviceUser, onDone: @escaping () -> Void) {
        self.user = user
        self.onDone = onDone
        let srs = user.srsExpireAt == nil || user.srsExpired ? "0" : "\(user.srsHours)"
        let srt = user.srtExpireAt == nil || user.srtExpired ? "0" : "\(user.srtHours)"
        originalSrsHours = srs
        originalSrtHours = srt
        _srsId = State(initialValue: user.srsId ?? 0)
        _srtId = State(initialValue: user.srtId ?? 0)
        _srsHours = State(initialValue: srs)
        _srtHours = State(initialValue: srt)
    }

    var body: some View {
        Form {
            Section("SRS 节点") {
                picker(selection: $srsId, nodes: srsNodes, current: user.srsId, currentName: user.srsNode)
                if srsId != 0 { TextField("几小时后到期，0 = 不到期", text: $srsHours).keyboardType(.numberPad) }
            }
            Section {
                picker(selection: $srtId, nodes: srtNodes, current: user.srtId, currentName: user.srtNode)
                if srtId != 0 { TextField("几小时后到期，0 = 不到期", text: $srtHours).keyboardType(.numberPad) }
            } header: {
                Text("SRT 节点")
            } footer: {
                Text("账号下次登录生效。到期按小时算，到期后回到自动分配。")
            }
            Section {
                SubmitButton(title: "保存") { save() }
            }
        }
        .navigationTitle(user.username)
        .navigationBarTitleDisplayMode(.inline)
        .feedback(runner)
        .onAppear { if srsNodes.isEmpty && srtNodes.isEmpty { loadNodes() } }
    }

    private func picker(selection: Binding<Int>, nodes: [Node], current: Int?, currentName: String?) -> some View {
        return Picker("节点", selection: selection) {
            Text("自动").tag(0)
            // 节点列表没回来之前 / 当前节点已被删掉时，也要有对应的选项
            if let current = current, !nodes.contains(where: { $0.id == current }) {
                Text(currentName ?? "#\(current)").tag(current)
            }
            ForEach(nodes) { node in Text(node.title).tag(node.id) }
        }
    }

    private func loadNodes() {
        runner.run {
            let json = try await APIClient.shared.get("/agent/device-users/nodes")
            srsNodes = json["srs"].array.map { node in
                let remark = node["remark"].string.map { "（\($0)）" } ?? ""
                return Node(id: node["id"].int, title: node["ip"].text + remark + NodeView.stopped(node))
            }
            srtNodes = json["srt"].array.map { node in
                return Node(id: node["id"].int, title: node["name"].text + "（\(node["host"].text)）" + NodeView.stopped(node))
            }
            return nil
        }
    }

    private static func stopped(_ node: JSON) -> String {
        return !node["enabled"].isNull && !node["enabled"].bool ? " [停用]" : ""
    }

    private func save() {
        guard let srs = Int(srsHours.trimmed.isEmpty ? "0" : srsHours.trimmed), srs >= 0,
              let srt = Int(srtHours.trimmed.isEmpty ? "0" : srtHours.trimmed), srt >= 0 else {
            runner.warn("到期小时数填整数，0 = 不到期")
            return
        }
        var body: [String: Any] = [
            "streamIpId": srsId == 0 ? NSNull() : srsId as Any,
            "srtNodeId": srtId == 0 ? NSNull() : srtId as Any
        ]
        // 没改就不传小时，后端保持原到期；传了会按「现在起 N 小时」重新算
        if srsId != (user.srsId ?? 0) || srsHours != originalSrsHours { body["srsExpireHours"] = srs }
        if srtId != (user.srtId ?? 0) || srtHours != originalSrtHours { body["srtExpireHours"] = srt }
        let request = body
        runner.run {
            let json = try await APIClient.shared.post("/agent/device-users/\(user.id)/stream-node", request)
            return json["message"].string ?? "已保存（下次登录生效）"
        } after: {
            onDone()
            dismiss()
        }
    }
}
