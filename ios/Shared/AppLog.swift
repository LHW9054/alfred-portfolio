import Foundation

/// 테스트 기간 사용·오류 기록: 폰(워치)에 모아 뒀다가 맥에 닿을 때 /api/log 로 보냄.
/// 금액·메모 같은 내용은 남기지 않고 "무엇을 했는지"만 (예: save_money_tx, open_bjj, sync_fail).
final class AppLog {
    static let shared = AppLog()
    struct E: Codable { var at: Int64; var device: String; var level: String; var event: String; var detail: String? }

    private var list: [E] = []
    private let q = DispatchQueue(label: "alfred.applog")
    private var sending = false
    #if os(watchOS)
    static let device = "watch"
    #else
    static let device = "phone"
    #endif

    private let file = PrivateFile.url("applog.json")

    init() {
        if let d = try? Data(contentsOf: file), let l = try? JSONDecoder().decode([E].self, from: d) { list = l }
    }

    static func info(_ event: String, _ detail: String? = nil) { shared.add("info", event, detail) }
    static func warn(_ event: String, _ detail: String? = nil) { shared.add("warn", event, detail) }
    static func error(_ event: String, _ detail: String? = nil) { shared.add("error", event, detail) }

    private func add(_ level: String, _ event: String, _ detail: String?) {
        q.sync {
            list.append(E(at: Int64(Date().timeIntervalSince1970 * 1000), device: Self.device, level: level, event: event, detail: detail.map { String($0.prefix(300)) }))
            if list.count > 2000 { list.removeFirst(list.count - 2000) }
            try? JSONEncoder().encode(list).write(to: file, options: [.atomic, .completeFileProtectionUntilFirstUserAuthentication])
        }
    }

    /// 맥으로 보내기 (실패하면 다음에 다시)
    func flush() async {
        let batch: [E] = q.sync { if sending || list.isEmpty { return [] }; sending = true; return Array(list.prefix(500)) }
        guard !batch.isEmpty else { return }
        defer { q.sync { sending = false } }
        var req = Api.request("/api/log", timeout: 6)
        req.httpMethod = "POST"
        req.setValue("application/json", forHTTPHeaderField: "Content-Type")
        req.httpBody = try? JSONEncoder().encode(["entries": batch])
        guard let (_, r) = try? await URLSession.shared.data(for: req), (r as? HTTPURLResponse)?.statusCode == 200 else { return }
        q.sync {
            list.removeFirst(min(batch.count, list.count))
            try? JSONEncoder().encode(list).write(to: file, options: [.atomic, .completeFileProtectionUntilFirstUserAuthentication])
        }
    }
}
