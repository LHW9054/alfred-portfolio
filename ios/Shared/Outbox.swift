import Foundation

/// 폰에 먼저 저장했다가 맥에 연결되면 보내는 대기열. 웹 화면과 같은 /api/sync/push 형식, 나중에 고친 쪽이 이긴다.
@MainActor
final class Outbox: ObservableObject {
    static let shared = Outbox()
    struct Change: Codable, Identifiable {
        var uid: String { "\(kind)|\(id)|\(updatedAt)" }
        var kind: String
        var id: String
        var updatedAt: Int64
        var deleted: Bool
        var data: [String: JSONValue]
        /// 화면에서 맥이 준 값과 겹쳐 보기 좋게 (빈 값은 NSNull)
        var plain: [String: Any] {
            data.mapValues { v -> Any in
                switch v { case .string(let x): return x; case .number(let x): return x; case .bool(let x): return x; case .null: return NSNull() }
            }
        }
    }

    @Published private(set) var pending: [Change] = []
    @Published var online = true

    private let file = PrivateFile.url("outbox.json")

    /// 파일을 읽었는지. 폰이 잠긴 채 알림 버튼으로 앱이 깨어나면 예전 파일(잠금 보호)을 못 읽을 수 있어서,
    /// 그때는 덮어쓰지 않고 나중에 다시 읽어 합친다 (기존 대기 기록을 잃지 않게)
    private var loaded = false

    init() { reload() }

    private func reload() {
        guard !loaded else { return }
        var list: [Change] = []
        if FileManager.default.fileExists(atPath: file.path) {
            guard let d = try? Data(contentsOf: file) else { return }   // 아직 못 염 (잠금 보호) → 다음에
            list = (try? JSONDecoder().decode([Change].self, from: d)) ?? []
        }
        if let sd = try? Data(contentsOf: sideFile), let side = try? JSONDecoder().decode([Change].self, from: sd) {
            for c in side {
                if let i = list.firstIndex(where: { $0.kind == c.kind && $0.id == c.id }) { if list[i].updatedAt <= c.updatedAt { list[i] = c } }
                else { list.append(c) }
            }
        }
        // 파일 쪽 + 메모리 쪽(읽기 전에 새로 적은 것) 합치기, 같은 기록은 나중 것
        var merged = list
        for c in pending {
            if let i = merged.firstIndex(where: { $0.kind == c.kind && $0.id == c.id }) {
                if merged[i].updatedAt <= c.updatedAt { merged[i] = c }
            } else { merged.append(c) }
        }
        let changed = merged.count != pending.count || FileManager.default.fileExists(atPath: sideFile.path)
        pending = merged
        loaded = true
        if changed || !list.isEmpty { persist() }   // 잠금 중에도 읽고 쓸 수 있는 보호 등급으로 다시 저장
    }

    private func persist() {
        if !loaded { reload(); if !loaded { persistSide(); return } }
        // 잠긴 폰에서도 알림 버튼 기록을 저장할 수 있게: 처음 한 번 잠금 해제한 뒤로는 열 수 있는 등급
        try? JSONEncoder().encode(pending).write(to: file, options: [.atomic, .completeFileProtectionUntilFirstUserAuthentication])
        try? FileManager.default.removeItem(at: sideFile)
    }

    /// 본 파일을 아직 못 열 때 새 기록을 따로 적어 둔다 (다음에 열면 합침)
    private let sideFile = PrivateFile.url("outbox-new.json")
    private func persistSide() {
        try? JSONEncoder().encode(pending).write(to: sideFile, options: [.atomic, .completeFileProtectionUntilFirstUserAuthentication])
    }

    /// 대기 중인 기록 하나를 지운다 (설정 → 동기화 대기에서)
    func discard(_ c: Change) {
        pending.removeAll { $0.kind == c.kind && $0.id == c.id && $0.updatedAt == c.updatedAt }
        persist()
    }

    func save(kind: String, id: String, data: [String: JSONValue], deleted: Bool = false) async {
        pending.removeAll { $0.kind == kind && $0.id == id }
        pending.append(Change(kind: kind, id: id, updatedAt: Int64(Date().timeIntervalSince1970 * 1000), deleted: deleted, data: data))
        AppLog.info(deleted ? "delete_\(kind)" : "save_\(kind)")
        persist()
        // 폰에는 이미 저장됨. 맥이 안 닿을 때 보내기를 끝까지(최대 ~18초) 기다리면 저장 버튼이 멈춘 것처럼 보여
        // 여러 번 누르게 됨 (12/3 후기: 후기 3번 등록) → 최대 2.5초만 기다리고 나머지는 뒤에서 계속 보냄
        _ = await flushWithin(2.5)
    }

    /// 보내기를 시작하고 최대 `seconds` 초만 기다린다. 그 안에 끝나면 결과, 아니면 nil (보내기는 뒤에서 계속)
    func flushWithin(_ seconds: Double) async -> Bool? {
        let once = Once()
        return await withCheckedContinuation { (cont: CheckedContinuation<Bool?, Never>) in
            Task { @MainActor in
                let ok = await self.flush()
                if !ok { self.onUnsent?() }
                if !once.done { once.done = true; cont.resume(returning: ok) }
            }
            Task { @MainActor in
                try? await Task.sleep(nanoseconds: UInt64(seconds * 1_000_000_000))
                if !once.done { once.done = true; cont.resume(returning: nil) }
            }
        }
    }
    @MainActor private final class Once { var done = false }

    /// 보내지 못했을 때 (앱에서 백그라운드 재시도 예약에 씀)
    var onUnsent: (() -> Void)?
    /// 다 보냈을 때 (앱에서 '안 올라간 기록' 알림을 취소)
    var onSent: (() -> Void)?

    /// 하루 기록(habit_day)의 일부 칸만 바꿔 저장. 보낸 칸만 맥에서 바뀌고 나머지는 맥에 있는 값 그대로
    /// (12/2: 다음 날 아침에 어젯밤 술·담배를 답할 때 오늘 값이 어제 칸을 덮어쓰지 않게 — base 는 더 쓰지 않음)
    func saveHabit(day: String, base: HomeData.Habits.Record? = nil, patch: [String: JSONValue]) async {
        var data: [String: JSONValue] = ["day": .string(day)]
        // 아직 못 보낸 같은 날 기록이 있으면 그 칸도 함께 (같은 id 라 덮어써지므로)
        for (k, v) in pending.first(where: { $0.kind == "habit_day" && $0.id == day })?.data ?? [:] { data[k] = v }
        for (k, v) in patch { data[k] = v }
        await save(kind: "habit_day", id: day, data: data)
    }

    /// 그날 하루 기록 (맥에서 받음, 아직 못 보낸 값이 있으면 그걸 우선)
    func habitRecord(_ day: String) async -> HomeData.Habits.Record? {
        struct R: Decodable { struct D: Decodable { var record: HomeData.Habits.Record? }; var days: [D] }
        var rec = (try? await Api.get("/api/habits?from=\(day)&to=\(day)", as: R.self))?.days.first?.record
        if let p = pending.first(where: { $0.kind == "habit_day" && $0.id == day })?.data {
            if rec == nil { rec = HomeData.Habits.Record() }
            if case .bool(let b)? = p["no_smoke"] { rec?.no_smoke = b }
            if case .bool(let b)? = p["no_drink"] { rec?.no_drink = b }
        }
        return rec
    }

    @discardableResult
    func flush() async -> Bool {
        reload()
        guard !pending.isEmpty else { await AppLog.shared.flush(); return true }
        if await send() { await AppLog.shared.flush(); return true }
        // 실패하면 맥 주소를 다시 찾아서 한 번 더 (잠금 화면에서 깨어났을 때 예전 주소가 안 맞는 경우)
        _ = await Api.ready()
        let ok = await send()
        if ok { await AppLog.shared.flush() } else { AppLog.warn("sync_fail", "\(pending.count)건 대기") }
        return ok
    }

    private func send() async -> Bool {
        guard !pending.isEmpty else { return true }
        let sending = pending
        var req = Api.request("/api/sync/push")
        req.httpMethod = "POST"
        req.setValue("application/json", forHTTPHeaderField: "Content-Type")
        req.httpBody = try? JSONEncoder().encode(["changes": sending])
        do {
            let (body, res) = try await URLSession.shared.data(for: req)
            let code = (res as? HTTPURLResponse)?.statusCode ?? 0
            if code == 200 {
                // 값이 잘못된 기록만 맥이 거절하고 나머지는 저장함 (12/7 점검: 하나 때문에 전부 막히거나 버려졌음)
                struct R: Decodable { struct X: Decodable { var kind: String; var error: String }; var rejected: [X]? }
                for x in (try? JSONDecoder().decode(R.self, from: body))?.rejected ?? [] { AppLog.warn("sync_rejected", "\(x.kind) \(x.error)") }
                pending.removeAll { p in sending.contains { $0.kind == p.kind && $0.id == p.id && $0.updatedAt == p.updatedAt } }
                persist()
                if pending.isEmpty { onSent?() }
            }
            online = code == 200
            return code == 200
        } catch {
            online = false
            return false
        }
    }
}

/// [String: Any] 를 Codable 로 다루기 위한 값
enum JSONValue: Codable {
    case string(String), number(Double), bool(Bool), null

    init(from decoder: Decoder) throws {
        let c = try decoder.singleValueContainer()
        if c.decodeNil() { self = .null }
        else if let b = try? c.decode(Bool.self) { self = .bool(b) }
        else if let n = try? c.decode(Double.self) { self = .number(n) }
        else { self = .string(try c.decode(String.self)) }
    }

    func encode(to encoder: Encoder) throws {
        var c = encoder.singleValueContainer()
        switch self {
        case .string(let s): try c.encode(s)
        case .number(let n): try c.encode(n)
        case .bool(let b): try c.encode(b)
        case .null: try c.encodeNil()
        }
    }
}

extension JSONValue: ExpressibleByStringLiteral, ExpressibleByFloatLiteral, ExpressibleByIntegerLiteral, ExpressibleByBooleanLiteral {
    init(stringLiteral v: String) { self = .string(v) }
    init(floatLiteral v: Double) { self = .number(v) }
    init(integerLiteral v: Int) { self = .number(Double(v)) }
    init(booleanLiteral v: Bool) { self = .bool(v) }
}

func uuid() -> String { UUID().uuidString.lowercased() }

func todayString() -> String {
    let f = DateFormatter()
    f.calendar = Calendar(identifier: .gregorian)
    f.timeZone = TimeZone(identifier: "Asia/Tokyo")
    f.dateFormat = "yyyy-MM-dd"
    return f.string(from: Date())
}
