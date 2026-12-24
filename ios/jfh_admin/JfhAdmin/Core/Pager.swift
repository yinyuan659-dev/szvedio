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

    private let pageSize = 20
    private var fetch: Fetch?
    private var nextPage = 0
    private var finished = false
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
    }

    func loadMoreIfNeeded(_ item: Item) {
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
            total = page.total
            nextPage += 1
            finished = page.items.count < pageSize || items.count >= page.total
        } catch is CancellationError {
            // 页面离开 / 手势中断，不提示
        } catch {
            guard current == generation else { return }
            errorText = error.localizedDescription
        }
        if current == generation { loading = false }
    }
}
