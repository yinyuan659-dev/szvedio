import Foundation

/// 宽松的 JSON 读取：后端字段多、可能为 null，数字和布尔也有混用，逐个取比 Codable 省事，也不会因为一个字段解析不了整页失败。
struct JSON {
    private let raw: Any?

    init(_ value: Any?) {
        if value is NSNull {
            raw = nil
        } else {
            raw = value
        }
    }

    subscript(_ key: String) -> JSON {
        return JSON((raw as? [String: Any])?[key])
    }

    var isNull: Bool { return raw == nil }

    /// 空字符串也当没有
    var string: String? {
        if let s = raw as? String { return s.isEmpty ? nil : s }
        if let n = raw as? NSNumber { return n.stringValue }
        return nil
    }

    var text: String { return string ?? "" }

    var int: Int {
        if let n = raw as? NSNumber { return n.intValue }
        if let s = raw as? String { return Int(s) ?? 0 }
        return 0
    }

    var optInt: Int? { return raw == nil ? nil : int }

    var bool: Bool {
        if let n = raw as? NSNumber { return n.boolValue }
        return (raw as? String) == "true"
    }

    var array: [JSON] {
        guard let list = raw as? [Any] else { return [] }
        return list.map { JSON($0) }
    }

    var stringMap: [String: String] {
        guard let map = raw as? [String: Any] else { return [:] }
        return map.compactMapValues { JSON($0).string }
    }

    var intMap: [String: Int] {
        guard let map = raw as? [String: Any] else { return [:] }
        return map.mapValues { JSON($0).int }
    }
}
