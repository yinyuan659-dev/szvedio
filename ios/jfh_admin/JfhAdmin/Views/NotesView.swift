import SwiftUI

struct Note: Codable, Identifiable {
    let id: UUID
    var text: String
    var updatedAt: Date

    private var lines: [String] {
        return text.components(separatedBy: .newlines).map { $0.trimmed }.filter { !$0.isEmpty }
    }

    var title: String { return lines.first ?? "" }
    var preview: String { return lines.dropFirst().joined(separator: " ") }
    var timeText: String { return Note.formatter.string(from: updatedAt) }

    private static let formatter: DateFormatter = {
        let f = DateFormatter()
        f.dateFormat = "yyyy-MM-dd HH:mm"
        return f
    }()
}

/// 记事只存在这台手机上，不上传；换账号、退出登录都还在，删 App 才没
@MainActor
final class NoteStore: ObservableObject {
    @Published private(set) var notes: [Note] = []

    private static let file = FileManager.default.urls(for: .documentDirectory, in: .userDomainMask)[0].appendingPathComponent("notes.json")

    init() {
        if let data = try? Data(contentsOf: NoteStore.file), let saved = try? JSONDecoder().decode([Note].self, from: data) {
            notes = saved
        }
    }

    func save(_ text: String, id: UUID) throws {
        try write([Note(id: id, text: text, updatedAt: Date())] + notes.filter { $0.id != id })
    }

    func delete(_ id: UUID) throws {
        try write(notes.filter { $0.id != id })
    }

    /// 写成功了才算数
    private func write(_ new: [Note]) throws {
        try JSONEncoder().encode(new).write(to: NoteStore.file, options: .atomic)
        notes = new
    }
}

/// 登录后先进这里，是个能正常用的记事本。写「我是后端管理」点保存进管理界面（见 AuthStore.unlock），这句话不会存成记事。
/// 每次重新打开 App、重新登录都先回到这里。
struct NotesView: View {
    @StateObject private var store = NoteStore()
    @StateObject private var runner = ActionRunner()
    @State private var keyword = ""

    private var shown: [Note] {
        let word = keyword.trimmed
        return word.isEmpty ? store.notes : store.notes.filter { $0.text.localizedCaseInsensitiveContains(word) }
    }

    var body: some View {
        NavigationView {
            List {
                if shown.isEmpty {
                    Text(store.notes.isEmpty ? "还没有记事，点右上角新建" : "没有找到")
                        .foregroundColor(.secondary)
                        .frame(maxWidth: .infinity)
                        .padding(.vertical, 40)
                        .listRowSeparator(.hidden)
                }
                ForEach(shown) { note in
                    NavigationLink(destination: NoteEditorView(store: store, note: note)) { row(note) }
                }
                .onDelete { indexes in delete(indexes) }
            }
            .listStyle(.plain)
            .searchable(text: $keyword, placement: .navigationBarDrawer(displayMode: .always), prompt: "搜索")
            .navigationTitle("记事本")
            .toolbar {
                ToolbarItem(placement: .navigationBarTrailing) {
                    NavigationLink(destination: NoteEditorView(store: store, note: nil)) { Image(systemName: "square.and.pencil") }
                }
            }
        }
        .navigationViewStyle(.stack)
        .feedback(runner)
    }

    private func row(_ note: Note) -> some View {
        VStack(alignment: .leading, spacing: 4) {
            Text(note.title).font(.headline).lineLimit(1)
            if !note.preview.isEmpty {
                Text(note.preview).font(.subheadline).foregroundColor(.secondary).lineLimit(1)
            }
            Text(note.timeText).font(.footnote).foregroundColor(.secondary)
        }
        .padding(.vertical, 2)
    }

    private func delete(_ indexes: IndexSet) {
        let ids = indexes.map { shown[$0].id }
        do {
            for id in ids { try store.delete(id) }
        } catch {
            runner.warn("没有删除成功：" + error.localizedDescription)
        }
    }
}

private struct NoteEditorView: View {
    @EnvironmentObject private var auth: AuthStore
    @Environment(\.dismiss) private var dismiss
    @StateObject private var runner = ActionRunner()
    @ObservedObject private var store: NoteStore
    @State private var text: String
    /// 上次存下的内容，没改过就不用再存
    @State private var savedText: String
    /// 新建的先占一个 id，存几次都是同一条
    @State private var id: UUID

    init(store: NoteStore, note: Note?) {
        self.store = store
        _text = State(initialValue: note?.text ?? "")
        _savedText = State(initialValue: note?.text ?? "")
        _id = State(initialValue: note?.id ?? UUID())
    }

    var body: some View {
        TextEditor(text: $text)
            .padding(.horizontal, 12)
            .navigationTitle(savedText.isEmpty ? "新建" : "编辑")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .navigationBarTrailing) {
                    Button("保存") { submit() }.disabled(text.trimmed.isEmpty)
                }
            }
            .feedback(runner)
            // 没点保存就返回，写的也留着
            .onDisappear { try? keep() }
    }

    private func submit() {
        if AuthStore.isUnlockPhrase(text) {
            text = savedText
            auth.unlock()
            return
        }
        do {
            try keep()
            dismiss()
        } catch {
            runner.warn("没有保存成功：" + error.localizedDescription)
        }
    }

    private func keep() throws {
        guard text != savedText, !text.trimmed.isEmpty, !AuthStore.isUnlockPhrase(text) else { return }
        try store.save(text, id: id)
        savedText = text
    }
}
