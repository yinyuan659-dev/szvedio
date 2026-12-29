import SwiftUI

/// 分页列表：空态、出错重试、滚到底加载更多、下拉刷新，底部固定显示总条数 / 页数 / 本页条数
struct PagedList<Item: Identifiable, Row: View>: View {
    @ObservedObject private var pager: Pager<Item>
    private let emptyText: String
    /// 列表最上面的一块，跟着列表一起滚
    private let header: AnyView?
    /// 下拉刷新时除了列表还要做的
    private let onRefresh: () -> Void
    private let row: (Item) -> Row

    init(pager: Pager<Item>, emptyText: String, header: AnyView? = nil, onRefresh: @escaping () -> Void = {}, @ViewBuilder row: @escaping (Item) -> Row) {
        self.pager = pager
        self.emptyText = emptyText
        self.header = header
        self.onRefresh = onRefresh
        self.row = row
    }

    var body: some View {
        List {
            if let header = header { header.listRowSeparator(.hidden) }
            ForEach(pager.items) { item in
                row(item)
                    .onAppear { pager.rowAppeared(item) }
                    .onDisappear { pager.rowDisappeared(item) }
            }
            footer
        }
        .listStyle(.plain)
        .refreshable {
            onRefresh()
            await pager.reload()
        }
        .safeAreaInset(edge: .bottom, spacing: 0) { pageBar }
    }

    @ViewBuilder
    private var pageBar: some View {
        if !pager.items.isEmpty {
            HStack {
                Text("共 \(pager.total) 条")
                Spacer()
                Text("第 \(pager.currentPage) / \(pager.pageCount) 页")
                Spacer()
                Text("本页 \(pager.currentPageCount) 条")
            }
            .font(.footnote.monospacedDigit())
            .foregroundColor(.secondary)
            .padding(.horizontal, 16)
            .padding(.vertical, 8)
            .background(.bar)
            .overlay(alignment: .top) { Divider() }
        }
    }

    @ViewBuilder
    private var footer: some View {
        if pager.loading {
            HStack { Spacer(); ProgressView(); Spacer() }
                .listRowSeparator(.hidden)
        } else if let text = pager.errorText {
            VStack(spacing: 8) {
                Text(text).font(.footnote).foregroundColor(.secondary).multilineTextAlignment(.center)
                Button("重试") { Task { await pager.reload() } }
            }
            .frame(maxWidth: .infinity)
            .listRowSeparator(.hidden)
        } else if pager.items.isEmpty {
            Text(emptyText)
                .foregroundColor(.secondary)
                .multilineTextAlignment(.center)
                .frame(maxWidth: .infinity)
                .padding(.vertical, 40)
                .listRowSeparator(.hidden)
        } else if pager.finished {
            Text("没有更多了")
                .font(.footnote)
                .foregroundColor(.secondary)
                .frame(maxWidth: .infinity)
                .listRowSeparator(.hidden)
        }
    }
}

/// 左标题右内容，内容可长按复制
struct InfoRow: View {
    let title: String
    let value: String

    init(_ title: String, _ value: String?) {
        self.title = title
        self.value = value ?? "-"
    }

    var body: some View {
        HStack(alignment: .top) {
            Text(title).foregroundColor(.secondary)
            Spacer(minLength: 16)
            Text(value).multilineTextAlignment(.trailing).textSelection(.enabled)
        }
    }
}

/// 列表行里的「开通 … 到期 …」
struct PeriodText: View {
    let openedAt: String?
    let expireAt: String?

    var body: some View {
        HStack {
            Text("开通 " + Format.time(openedAt))
            Spacer(minLength: 8)
            Text("到期 " + Format.time(expireAt))
        }
        .font(.footnote)
        .foregroundColor(.secondary)
        .lineLimit(1)
        .minimumScaleFactor(0.8)
    }
}

struct Tag: View {
    let text: String
    let color: Color

    var body: some View {
        Text(text)
            .font(.caption)
            .foregroundColor(color)
            .padding(.horizontal, 7)
            .padding(.vertical, 2)
            .background(color.opacity(0.13), in: Capsule())
    }
}

/// 会员类型：iOS 和几种安卓各一个颜色，列表里一眼能分开
struct PlatformTag: View {
    let name: String

    private var color: Color {
        switch name {
        case "iOS": return .blue
        case "Android": return .green
        case "Android-otg": return .purple
        case "Android-srt": return .cyan
        case "Android-cs": return .pink
        case "Android-jfq": return .teal
        default: return .gray
        }
    }

    var body: some View { Tag(text: name, color: color) }
}

/// 表单里的「类型」一行
struct PlatformRow: View {
    let name: String?

    var body: some View {
        HStack {
            Text("类型").foregroundColor(.secondary)
            Spacer()
            PlatformTag(name: name ?? "-")
        }
    }
}

/// 表单底部的主按钮
struct SubmitButton: View {
    let title: String
    var disabled: Bool = false
    let action: () -> Void

    var body: some View {
        Button(action: action) {
            Text(title).fontWeight(.semibold).frame(maxWidth: .infinity)
        }
        .disabled(disabled)
    }
}

extension View {
    /// 账号 / 昵称 / 激活码输入：不要自动大写和纠错
    func plainInput() -> some View {
        return self
            .textInputAutocapitalization(.never)
            .disableAutocorrection(true)
    }
}

extension String {
    var trimmed: String { return trimmingCharacters(in: .whitespacesAndNewlines) }
}
