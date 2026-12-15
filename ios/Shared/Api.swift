import Foundation

/// 맥 서버와 통신. 마지막으로 받은 홈 데이터는 파일로 남겨 두어 맥이 꺼져 있어도 보여 준다.
///
/// 맥 주소는 와이파이에 따라 바뀌므로 여러 후보를 차례로 시도하고, 되는 주소를 기억한다:
///  1) 설정에서 직접 넣은 주소  2) 맥 이름 주소(xxx.local)  3) 마지막으로 성공한 주소  4) 맥이 알려 준 IP 주소들
enum Api {
    static let defaults = UserDefaults.standard

    static var plistServer: String {
        (Bundle.main.object(forInfoDictionaryKey: "AlfredServer") as? String) ?? "http://localhost:8100"
    }

    /// 서버 포트: 빌드 때 넣은 주소에서 읽음 (평소 8100, 포트폴리오 데모 앱은 8200 — 12/15)
    static var port: Int { URL(string: plistServer)?.port ?? 8100 }

    /// 지금 쓰는 주소: 실제로 연결에 성공한 주소가 항상 먼저.
    /// (예전에는 설정에 저장된 주소를 먼저 써서, 맥 IP 가 바뀐 뒤 옛 주소로 계속 접속하다 화면이 비는 문제가 있었음)
    static var server: String {
        if let only { return only }
        if let s = defaults.string(forKey: "lastGood"), !s.isEmpty { return s }
        if let s = defaults.string(forKey: "server"), !s.isEmpty { return s }
        return plistServer
    }

    /// 시험용 빌드: 이 주소에만 붙음 (12/7 점검: 시험 서버를 끄자 앱이 진짜 맥을 찾아 시험 기록을 보냈음). 평소엔 비어 있음
    static var only: String? { (Bundle.main.object(forInfoDictionaryKey: "AlfredOnly") as? String).flatMap { $0.hasPrefix("http") ? $0 : nil } }

    static var candidates: [String] {
        if let only { return [only] }
        var list: [String] = []
        func add(_ s: String?) { if let s, !s.isEmpty, !list.contains(s) { list.append(s) } }
        // IP 주소를 먼저: 'xxx.local' 이름 주소는 폰에서 찾는 데 몇 초씩 걸리거나 가끔 실패해서
        // 화면이 늦게 뜨고 옛 값이 보이던 원인이었음
        add(defaults.string(forKey: "server"))
        if let g = defaults.string(forKey: "lastGood"), !g.contains(".local") { add(g) }
        for ip in defaults.stringArray(forKey: "knownIPs") ?? [] { add("http://\(ip):\(port)") }
        add(Bundle.main.object(forInfoDictionaryKey: "AlfredFallback") as? String)   // 빌드할 때의 맥 IP
        add(defaults.string(forKey: "lastGood"))
        add(plistServer)
        return list
    }

    static func base(_ s: String) -> String { s.trimmingCharacters(in: CharacterSet(charactersIn: "/ ")) }
    static func url(_ path: String) -> URL { URL(string: base(server) + path)! }

    /// 맥 서버 접근 열쇠 (빌드할 때 local-data/access-key 에서 넣음. 저장소에는 없음)
    static var key: String { (Bundle.main.object(forInfoDictionaryKey: "AlfredKey") as? String) ?? "" }

    /// 모든 요청은 여기서: 열쇠 헤더 + 짧은 대기 시간
    static func request(_ url: URL, timeout: TimeInterval = 8) -> URLRequest {
        var r = URLRequest(url: url)
        r.timeoutInterval = timeout
        r.setValue(key, forHTTPHeaderField: "X-Alfred-Key")
        r.cachePolicy = .reloadIgnoringLocalCacheData
        return r
    }
    static func request(_ path: String, timeout: TimeInterval = 8) -> URLRequest { request(url(path), timeout: timeout) }

    /// GET 해서 JSON 으로
    static func get<T: Decodable>(_ path: String, as: T.Type) async throws -> T {
        let (d, r) = try await URLSession.shared.data(for: request(path))
        guard (r as? HTTPURLResponse)?.statusCode == 200 else { throw URLError(.badServerResponse) }
        return try JSONDecoder().decode(T.self, from: d)
    }

    static var cacheFile: URL {
        FileManager.default.urls(for: .cachesDirectory, in: .userDomainMask)[0].appendingPathComponent("home.json")
    }

    /// 후보 주소를 차례로 시도해서 되는 주소를 찾는다
    @discardableResult
    static func findServer() async -> String? {
        struct Ping: Codable { var ok: Bool; var addresses: [String]? }
        for c in candidates {
            guard let u = URL(string: base(c) + "/api/sync/ping") else { continue }
            let req = request(u, timeout: c.contains(".local") ? 3 : 1.5)
            if let (d, r) = try? await URLSession.shared.data(for: req), (r as? HTTPURLResponse)?.statusCode == 200 {
                if let p = try? JSONDecoder().decode(Ping.self, from: d), let ips = p.addresses, !ips.isEmpty {
                    defaults.set(ips, forKey: "knownIPs")
                }
                var good = c
                // 이름 주소로 됐으면, 맥이 알려 준 IP 로 바로 되는지 보고 그걸 기억 (다음부터 빠르게)
                if c.contains(".local") {
                    for ip in defaults.stringArray(forKey: "knownIPs") ?? [] where await ping("http://\(ip):\(port)") { good = "http://\(ip):\(port)"; break }
                }
                defaults.set(good, forKey: "lastGood")
                // 직접 넣은 주소가 안 되고 다른 주소가 됐으면, 옛 주소는 지운다
                if let manual = defaults.string(forKey: "server"), base(manual) != base(c) { defaults.removeObject(forKey: "server") }
                return good
            }
        }
        return nil
    }

    /// 화면을 열기 전에 한 번: 마지막 주소가 살아 있는지 빠르게 보고, 아니면 다른 주소를 찾는다
    static func ready() async -> String {
        if let s = defaults.string(forKey: "lastGood"), !s.contains(".local"), await ping(s) { return s }
        return await findServer() ?? server
    }

    static func ping(_ s: String) async -> Bool {
        guard let u = URL(string: base(s) + "/api/sync/ping") else { return false }
        let req = request(u, timeout: 2)
        guard let (_, r) = try? await URLSession.shared.data(for: req) else { return false }
        return (r as? HTTPURLResponse)?.statusCode == 200
    }

    struct Result { var data: HomeData; var fromCache: Bool; var savedAt: Date? }

    static func fetchHome(_ server: String) async throws -> (HomeData, Data) {
        let req = request(URL(string: base(server) + "/api/home")!, timeout: 6)
        let (d, res) = try await URLSession.shared.data(for: req)
        guard (res as? HTTPURLResponse)?.statusCode == 200 else { throw URLError(.badServerResponse) }
        return (try JSONDecoder().decode(HomeData.self, from: d), d)
    }

    static func home() async throws -> Result {
        do {
            let (h, d) = try await fetchHome(server)
            try? d.write(to: cacheFile, options: [.atomic, .completeFileProtectionUntilFirstUserAuthentication])
            return Result(data: h, fromCache: false, savedAt: Date())
        } catch {
            AppLog.warn("home_fail", String(String(describing: error).prefix(200)))
            // 주소가 바뀌었을 수 있음 → 다른 후보로 다시
            if let found = await findServer(), let (h, d) = try? await fetchHome(found) {
                try? d.write(to: cacheFile, options: [.atomic, .completeFileProtectionUntilFirstUserAuthentication])
                return Result(data: h, fromCache: false, savedAt: Date())
            }
            if let d = try? Data(contentsOf: cacheFile), let home = try? JSONDecoder().decode(HomeData.self, from: d) {
                let at = (try? FileManager.default.attributesOfItem(atPath: cacheFile.path)[.modificationDate]) as? Date
                return Result(data: home.rolled(), fromCache: true, savedAt: at)
            }
            throw error
        }
    }
}
