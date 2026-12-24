import SwiftUI

struct UserMessage: Identifiable {
    struct Reply: Identifiable {
        let id: Int
        let content: String
        let author: String
        let time: String?
        let read: Bool
    }

    let id: Int
    let nickname: String
    let content: String
    let status: Int
    let statusName: String
    let time: String?
    let replies: [Reply]

    init(_ j: JSON) {
        id = j["id"].int
        nickname = j["nickname"].string ?? j["username"].string ?? "-"
        content = j["content"].text
        status = j["status"].int
        statusName = j["statusName"].string ?? "-"
        time = j["createdAt"].string
        replies = j["replies"].array.map {
            Reply(id: $0["id"].int, content: $0["content"].text, author: $0["adminName"].string ?? "客服",
                  time: $0["createdAt"].string, read: $0["readByUser"].bool)
        }
    }

    var color: Color { return status == 0 ? .orange : (status == 1 ? .green : .gray) }
}

struct MessagesView: View {
    @StateObject private var pager = Pager<UserMessage>()
    /// -1 = 全部
    @State private var status = 0
    @State private var loaded = false
    @State private var stale = false

    var body: some View {
        VStack(spacing: 0) {
            Picker("状态", selection: $status) {
                Text("待回复").tag(0)
                Text("已回复").tag(1)
                Text("已关闭").tag(2)
                Text("全部").tag(-1)
            }
            .pickerStyle(.segmented)
            .padding()
            PagedList(pager: pager, emptyText: "没有留言") { message in
                NavigationLink(destination: MessageDetailView(message: message) { stale = true }) {
                    VStack(alignment: .leading, spacing: 4) {
                        HStack {
                            Text(message.nickname).font(.headline)
                            Spacer()
                            Tag(text: message.statusName, color: message.color)
                        }
                        Text(message.content).font(.subheadline).lineLimit(2)
                        Text(Format.time(message.time)).font(.footnote).foregroundColor(.secondary)
                    }
                    .padding(.vertical, 2)
                }
            }
        }
        .navigationTitle("留言管理")
        .navigationBarTitleDisplayMode(.inline)
        .onChange(of: status) { _ in load() }
        .onAppear {
            if !loaded {
                loaded = true
                load()
            } else if stale {
                stale = false
                Task { await pager.reload() }
            }
        }
    }

    private func load() {
        let filter = status
        Task {
            await pager.start { page, size in
                var query = ["page": "\(page)", "size": "\(size)"]
                if filter >= 0 { query["status"] = "\(filter)" }
                let json = try await APIClient.shared.get("/admin/messages", query)
                return (json["content"].array.map { UserMessage($0) }, json["totalElements"].int)
            }
        }
    }
}

struct MessageDetailView: View {
    @Environment(\.dismiss) private var dismiss
    @StateObject private var runner = ActionRunner()
    @State private var reply = ""
    @State private var sent: [String] = []
    let message: UserMessage
    let onChanged: () -> Void

    init(message: UserMessage, onChanged: @escaping () -> Void) {
        self.message = message
        self.onChanged = onChanged
    }

    var body: some View {
        List {
            Section(message.nickname) {
                Text(message.content).textSelection(.enabled)
                Text(Format.time(message.time)).font(.footnote).foregroundColor(.secondary)
            }
            if !message.replies.isEmpty || !sent.isEmpty {
                Section("回复") {
                    ForEach(message.replies) { item in
                        VStack(alignment: .leading, spacing: 4) {
                            Text(item.content).textSelection(.enabled)
                            Text("\(item.author) · \(Format.time(item.time)) · \(item.read ? "已读" : "未读")")
                                .font(.footnote)
                                .foregroundColor(.secondary)
                        }
                    }
                    ForEach(sent.indices, id: \.self) { index in
                        VStack(alignment: .leading, spacing: 4) {
                            Text(sent[index])
                            Text("刚刚").font(.footnote).foregroundColor(.secondary)
                        }
                    }
                }
            }
            Section {
                TextEditor(text: $reply).frame(minHeight: 90)
                SubmitButton(title: "发送回复", disabled: reply.trimmed.isEmpty) { send() }
            } header: {
                Text("回复客户")
            } footer: {
                Text("客户看到的回复人是所属二级代理。")
            }
            if message.status != 2 {
                Section {
                    Button("关闭留言", role: .destructive) {
                        runner.ask("关闭这条留言？", message: "关闭后表示已处理完。", button: "关闭", destructive: true) { close() }
                    }
                }
            }
        }
        .navigationTitle("留言")
        .navigationBarTitleDisplayMode(.inline)
        .feedback(runner)
    }

    private func send() {
        let text = reply.trimmed
        runner.run {
            _ = try await APIClient.shared.post("/admin/messages/\(message.id)/reply", ["content": text])
            sent.append(text)
            reply = ""
            onChanged()
            return "回复成功"
        }
    }

    private func close() {
        runner.run {
            _ = try await APIClient.shared.post("/admin/messages/\(message.id)/close")
            onChanged()
            return "留言已关闭"
        } after: {
            dismiss()
        }
    }
}
