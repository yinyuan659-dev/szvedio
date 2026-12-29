import Foundation

struct APIError: LocalizedError {
    let status: Int
    let message: String
    /// 登录凭证过期：后端把过期的 token 当没登录，回 403 且不带 error
    var expired: Bool = false

    var errorDescription: String? { return message }
}

@MainActor
final class APIClient {
    static let shared = APIClient()

    private let baseURL = "https://api.jinfenghuang.vip/api"
    private let urlSession: URLSession

    private init() {
        let config = URLSessionConfiguration.default
        config.timeoutIntervalForRequest = 25
        config.requestCachePolicy = .reloadIgnoringLocalCacheData
        config.urlCache = nil
        urlSession = URLSession(configuration: config)
    }

    // MARK: - 对外

    func get(_ path: String, _ query: [String: String] = [:]) async throws -> JSON {
        return try await authorized(method: "GET", path: path, query: query, body: nil)
    }

    /// 带搜索条件的分页列表
    func get(_ path: String, paged query: [String: String], _ page: Int, _ size: Int) async throws -> JSON {
        var all = query
        all["page"] = "\(page)"
        all["size"] = "\(size)"
        return try await get(path, all)
    }

    func post(_ path: String, _ body: [String: Any] = [:]) async throws -> JSON {
        return try await authorized(method: "POST", path: path, query: [:], body: body)
    }

    func put(_ path: String, _ body: [String: Any] = [:]) async throws -> JSON {
        return try await authorized(method: "PUT", path: path, query: [:], body: body)
    }

    @discardableResult
    func delete(_ path: String) async throws -> JSON {
        return try await authorized(method: "DELETE", path: path, query: [:], body: nil)
    }

    /// 登录不带 token
    func login(username: String, password: String) async throws -> JSON {
        // 统一登录：二级代理和子帐户都走这里，后端分辨身份
        return try await send(method: "POST", path: "/agent/app-login", query: [:],
                              body: ["username": username, "password": password], token: nil)
    }

    // MARK: - 内部

    private func authorized(method: String, path: String, query: [String: String], body: [String: Any]?) async throws -> JSON {
        let auth = AuthStore.shared
        if auth.tokenExpiringSoon {
            try await auth.relogin()
        }
        do {
            return try await send(method: method, path: path, query: query, body: body, token: auth.token)
        } catch let error as APIError {
            if error.expired {
                // 请求在鉴权那一步就被挡了，没有执行过，重新登录后可以放心重发
                try await auth.relogin()
                do {
                    return try await send(method: method, path: path, query: query, body: body, token: auth.token)
                } catch let again as APIError where again.expired {
                    // 刚登录成功还是这个结果，就不是登录的问题：后端没有这个接口时也回空的 403
                    throw APIError(status: again.status, message: "后台还没有更新这个功能，请先更新后端")
                }
            }
            if error.status == 401 {
                // 已经退回登录页并弹提示，原来的页面不用再报错
                auth.logout(kicked: true)
                throw CancellationError()
            }
            throw error
        }
    }

    private func send(method: String, path: String, query: [String: String], body: [String: Any]?, token: String?) async throws -> JSON {
        guard var components = URLComponents(string: baseURL + path) else {
            throw APIError(status: 0, message: "地址无效")
        }
        if !query.isEmpty {
            components.queryItems = query.map { URLQueryItem(name: $0.key, value: $0.value) }
            // URLComponents 不转义加号，后端会把它当空格
            components.percentEncodedQuery = components.percentEncodedQuery?.replacingOccurrences(of: "+", with: "%2B")
        }
        guard let url = components.url else {
            throw APIError(status: 0, message: "地址无效")
        }
        var request = URLRequest(url: url)
        request.httpMethod = method
        request.setValue("application/json", forHTTPHeaderField: "Accept")
        if let token = token {
            request.setValue("Bearer \(token)", forHTTPHeaderField: "Authorization")
        }
        if let body = body {
            request.setValue("application/json", forHTTPHeaderField: "Content-Type")
            request.httpBody = try JSONSerialization.data(withJSONObject: body)
        }

        let data: Data
        let response: URLResponse
        do {
            (data, response) = try await urlSession.data(for: request)
        } catch let error as URLError {
            if error.code == .cancelled { throw CancellationError() }
            throw APIError(status: 0, message: error.code == .timedOut && method != "GET"
                           ? "网络超时。操作可能已经生效，请先到日志里核对，不要直接重复提交"
                           : "网络连接失败，请检查网络")
        }

        let status = (response as? HTTPURLResponse)?.statusCode ?? 0
        let json = JSON(try? JSONSerialization.jsonObject(with: data, options: [.fragmentsAllowed]))
        if (200..<300).contains(status) {
            return json
        }
        let message = json["error"].string
        if status == 403 && json["code"].isNull && (message == nil || message == "Forbidden") {
            throw APIError(status: status, message: "登录已过期，请重新登录", expired: true)
        }
        if status >= 500 {
            throw APIError(status: status, message: "服务器繁忙，请稍后再试（\(status)）")
        }
        throw APIError(status: status, message: message ?? json["message"].string ?? "请求失败（\(status)）")
    }
}
