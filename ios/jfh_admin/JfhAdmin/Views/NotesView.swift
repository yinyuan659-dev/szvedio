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

/// 记事只存在这台手机上，不上传；换账号、退出登录都还在，删 App 才没。第一次打开放 5 篇现成的，删掉就不会再出来
@MainActor
final class NoteStore: ObservableObject {
    @Published private(set) var notes: [Note] = []

    private static let file = FileManager.default.urls(for: .documentDirectory, in: .userDomainMask)[0].appendingPathComponent("notes.json")

    init() {
        if let data = try? Data(contentsOf: NoteStore.file), let saved = try? JSONDecoder().decode([Note].self, from: data) {
            notes = saved
        }
        if !UserDefaults.standard.bool(forKey: NoteStore.seededKey) {
            let all = notes + SampleNotes.make()
            if (try? write(all)) != nil { UserDefaults.standard.set(true, forKey: NoteStore.seededKey) } else { notes = all }
        }
    }

    private static let seededKey = "notes_seeded"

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

/// 打开 App 先进这里，不用登录，是个能正常用的记事本。写「我是后端管理」点保存到登录页（见 AuthStore.unlock），这句话不会存成记事。
/// 每次重新打开 App、退出登录都先回到这里。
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

/// 自带的 5 篇
private enum SampleNotes {
    /// 几天前、几点几分写的
    private static let all: [(day: Int, hour: Int, minute: Int, text: String)] = [
        (2, 21, 36, """
        雨天的面馆

        下班的时候雨正大，没带伞，躲进了巷口那家面馆。店里只有四张桌子，老板一个人又煮面又收钱，围裙上全是面粉。

        我要了一碗牛肉面，他问我要不要加个蛋，说下雨天该吃热乎点。面端上来，汤是滚的，眼镜一下就白了。旁边坐着个中学生，边吃边背单词，背错了自己先笑。

        吃完雨还没停。老板从柜台底下抽出一把旧伞，说哪天路过再还。伞骨断了一根，撑起来歪歪的，我却觉得那晚一点也没淋着。

        明天记得去还伞，再吃一碗。
        """),
        (6, 8, 12, """
        爸爸的菜园

        爸爸退休以后，在楼下要了一小块地，种了辣椒、豆角，还有两排小葱。他每天早上六点去浇水，比以前上班还准时。

        上个月刮大风，豆角架子倒了一半。我说算了吧，菜市场两块钱一把。他没接话，第二天自己削了竹竿，一根一根重新绑好，手上磨了两个泡。

        周末回家，桌上有一盘清炒豆角。他装作不在意，眼睛却一直看着我的筷子。我说真甜，他才笑，说那当然，没打过药。

        原来他种的不是菜，是等我们回来的由头。
        """),
        (11, 22, 5, """
        第一次跑完五公里

        三个月前，我跑四百米就要扶着树喘气。今天，我跑完了五公里。

        前两公里还好，第三公里小腿开始发酸，心里有个声音一直说，走两步吧，没人看见。我就盯着前面一个穿红衣服的大爷，想着跟到他停下来为止。结果他一直没停。

        最后一圈天已经黑了，操场的灯亮起来，影子一会儿在前一会儿在后。到终点的时候我没有欢呼，只是坐在地上，听自己的心跳慢慢变轻。

        三十八分钟，不快。可是比昨天的我快。
        """),
        (17, 19, 48, """
        搬家

        住了六年的房子，东西收拾出来一共二十三个箱子。最重的那箱是书，最轻的那箱是照片。

        柜子后面找到一只丢了很久的袜子，还有一张电影票，字都褪没了，想不起来看的是哪一部。冰箱上的磁铁一个个取下来，留下一圈一圈浅浅的印子，像房子也在记事。

        楼下修鞋的师傅问，搬哪儿去啊？我说不远，坐车四十分钟。他点点头，说那鞋坏了还拿回来修。

        关灯的时候我站了一会儿。空房间说话有回声，我轻轻说了句谢谢，它也跟我说了一句。
        """),
        (25, 7, 30, """
        早市

        周六起了个大早，跟着妈妈去早市。天刚亮，路两边已经摆满了，喊价的声音一个比一个高。

        妈妈买菜有自己的一套：先走一圈不出手，只看不问；第二圈才停下来，捏捏茄子，掰一根豆角，说得老板自己把零头抹了。我拎着袋子跟在后面，手越来越沉。

        卖豆腐的阿姨认得她，多切了一小块塞进来，说给孩子。我都三十多了，还是红着脸说了谢谢。

        回去的路上，我们一人一根油条，边走边吃。太阳刚好照在脸上，不烫。这样的早上，应该多有几个。
        """)
    ]

    static func make() -> [Note] {
        let calendar = Calendar.current
        return all.map { item in
            let day = calendar.date(byAdding: .day, value: -item.day, to: Date()) ?? Date()
            let time = calendar.date(bySettingHour: item.hour, minute: item.minute, second: 0, of: day) ?? day
            return Note(id: UUID(), text: item.text, updatedAt: time)
        }
    }
}
