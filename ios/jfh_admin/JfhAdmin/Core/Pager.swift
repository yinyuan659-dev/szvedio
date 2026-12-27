import Foundation

/// 分页列表：下拉刷新 + 滚到底加载下一页
@MainActor
final class Pager<Item: Identifiable>: ObservableObject {
    typealias Page = (items: [Item], total: Int)
    typealias Fetch = @MainActor (_ page: Int, _ size: Int) async throws -> Page

    @Published private(set) var items: [Item] = []
    @Published private(set) var total = 0
    @Published private(set) var loading = false
    @Published private(set) var errorText: String?
    /// 屏幕上最下面那一行在第几页（从 1 开始）
    @Published private(set) var currentPage = 1

    private let pageSize = 20
    private var visible: Set<Item.ID> = []
    private var fetch: Fetch?
    private var nextPage = 0
    private(set) var finished = false
    /// 换了搜索条件后，之前没回来的请求结果要丢掉
    private var generation = 0

    func start(_ fetch: @escaping Fetch) async {
        self.fetch = fetch
        await reload()
    }

    func reload() async {
        generation += 1
        nextPage = 0
        finished = false
        await loadNext(replace: true)
    }

    func clear() {
        generation += 1
        fetch = nil
        items = []
        total = 0
        errorText = nil
        loading = false
        visible = []
        updateCurrentPage()
    }

    // MARK: - 页数

    var pageCount: Int { return max(1, (total + pageSize - 1) / pageSize) }

    /// 当前页有几条：最后一页可能不满
    var currentPageCount: Int { return max(0, min(pageSize, items.count - (currentPage - 1) * pageSize)) }

    func rowAppeared(_ item: Item) {
        visible.insert(item.id)
        updateCurrentPage()
        loadMoreIfNeeded(item)
    }

    func rowDisappeared(_ item: Item) {
        visible.remove(item.id)
        // 进详情页时所有行都会消失，这时保持原来的页数
        if !visible.isEmpty { updateCurrentPage() }
    }

    private func updateCurrentPage() {
        let last = items.lastIndex { visible.contains($0.id) } ?? 0
        let page = last / pageSize + 1
        if page != currentPage { currentPage = page }
    }

    private func loadMoreIfNeeded(_ item: Item) {
        guard !loading, !finished, let last = items.last, item.id == last.id else { return }
        Task { await loadNext(replace: false) }
    }

    private func loadNext(replace: Bool) async {
        guard let fetch = fetch else { return }
        let current = generation
        loading = true
        errorText = nil
        do {
            let page = try await fetch(nextPage, pageSize)
            guard current == generation else { return }
            items = replace ? page.items : items + page.items
            if replace { visible.formIntersection(page.items.map { $0.id }) }
            total = page.total
            nextPage += 1
            finished = page.items.count < pageSize || items.count >= page.total
            updateCurrentPage()
        } catch is CancellationError {
            // 页面离开 / 手势中断，不提示
        } catch {
            guard current == generation else { return }
            errorText = error.localizedDescription
        }
        if current == generation { loading = false }
    }
}
