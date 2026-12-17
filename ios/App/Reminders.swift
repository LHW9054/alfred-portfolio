import Foundation
import SwiftUI
import UserNotifications

/// 화면 이동 (알림을 눌렀을 때 입력창 열기 등)
@MainActor
final class AppRouter: ObservableObject {
    static let shared = AppRouter()
    @Published var sheet: QuickKind? { didSet { if sheet == nil { entryDay = nil } } }
    var entryDay: String?               // 알림에서 열 때: 알림이 온 날 (어제 알림을 오늘 눌러도 어제 기록으로)
    @Published var closeAll = 0         // 홈에 떠 있는 다른 창 닫기
    /// 아래 메뉴에서 고른 화면
    @Published var page: MainTab = .home { didSet { if page != oldValue, page != .home { AppLog.info("open_\(page == .money ? "wallet" : page.rawValue)") } } }
    var sportStart = 0                  // 운동 화면을 열 때 주짓수 0 · 몸무게 1
    @Published var sportToken = 0
    var morePath = "/more.html"        // 더보기에서 바로 열 화면 (수면 → 오늘, 공부 → 공부)
    @Published var moreToken = 0
    var moneyStart = 0                  // 돈 화면을 열 때 쓰기 0 · 고정지출 1 · 자산 2
    @Published var moneyToken = 0       // 바뀌면 돈 화면을 새로 엶 (떠 있던 창 닫기 · 금액 칸 커서)
    @Published var focusSpend = false   // 단축어 주소로 열면 쓰기의 금액 칸에 바로 커서
    var openBalance = false             // 일요일 밤 잔고 알림에서 열면 잔고 맞추기 창

    /// 알림을 눌렀을 때: 떠 있는 창이 있으면 먼저 닫고 연다 (창이 떠 있으면 새 창이 안 열림 · 12/5 후기)
    func show(_ k: QuickKind, day: String? = nil) { clear { self.entryDay = day; self.sheet = k } }
    func show(_ d: Detail) { clear { self.go(d) } }

    /// 아래 메뉴의 그 화면으로
    func go(_ d: Detail) {
        switch d {
        case .wallet, .ledger, .assets: moneyStart = d == .wallet ? 0 : d == .ledger ? 1 : 2; moneyToken += 1; page = .money
        case .bjj, .body: sportStart = d == .bjj ? 0 : 1; sportToken += 1; page = .sport
        case .more: morePath = "/more.html"; moreToken += 1; page = .more
        case .settings: page = .settings
        }
    }

    /// 홈의 수면·공부 칸 → 더보기 안의 그 화면
    func more(_ path: String) { morePath = path; moreToken += 1; page = .more }

    private func clear(_ then: @escaping @MainActor () -> Void) {
        let open = UIApplication.shared.connectedScenes.compactMap { $0 as? UIWindowScene }.flatMap(\.windows).contains { $0.rootViewController?.presentedViewController != nil }
        page = .home
        guard open || sheet != nil else { then(); return }
        sheet = nil; closeAll += 1; moneyToken += 1
        Task { try? await Task.sleep(for: .milliseconds(700)); then() }
    }

    /// 위젯·제어 센터·단축어에서 여는 주소: alfredapp://quick/spend 등
    func open(_ url: URL) {
        guard url.scheme == "alfredapp" else { return }
        let k = url.lastPathComponent
        if url.host == "tab" { k == "money" ? show(.wallet) : k == "health" ? show(.bjj as Detail) : clear {}; return }
        switch k {
        case "wallet": focusSpend = true; show(.wallet)
        case "balance": openBalance = true; show(.assets)
        case "spend": show(.spend)
        case "weight": show(.weight)
        case "bjj": show(.bjj as QuickKind)
        default: break
        }
    }
}

/// 아래 메뉴
enum MainTab: String, CaseIterable, Identifiable {
    case home, money, sport, more, settings
    var id: String { rawValue }
    var title: String { L(["home": "홈", "money": "돈", "sport": "운동", "more": "더보기", "settings": "설정"][rawValue]!) }
    var icon: String { ["home": "house", "money": "yensign.circle", "sport": "dumbbell", "more": "square.grid.2x2", "settings": "gearshape"][rawValue]! }
}

/// 자세한 화면들
enum Detail: String, Identifiable {
    case wallet, ledger, assets, bjj, body, more, settings
    var id: String { rawValue }
}

/// 모든 알림을 한곳에서: 설정의 켜기/끄기 · 시간대로 다시 건다
enum Reminders {
    static let night = "NIGHT", clean = "NIGHT_CLEAN", drank = "NIGHT_DRINK", smoked = "NIGHT_SMOKE", both = "NIGHT_BOTH"
    static let weight = "WEIGHT", reinstall = "REINSTALL"
    static let weightInput = "WEIGHT_INPUT", spend = "SPEND", spendInput = "SPEND_INPUT", pending = "PENDING"
    static let bjj = "BJJ", bjjWent = "BJJ_WENT", bjjRest = "BJJ_REST"
    static let balance = "BALANCE"

    /// 알림 버튼 종류 (앱 시작할 때도 등록)
    static func registerCategories() {
        let c = UNUserNotificationCenter.current()
        c.setNotificationCategories([
            UNNotificationCategory(identifier: night, actions: [
                UNNotificationAction(identifier: clean, title: "👍 금연·금주 둘 다 지켰어요", options: []),
                UNNotificationAction(identifier: drank, title: "🍺 술만 마셨어요", options: []),
                UNNotificationAction(identifier: smoked, title: "🚬 담배만 피웠어요", options: []),
                UNNotificationAction(identifier: both, title: "둘 다 못 지켰어요", options: []),
            ], intentIdentifiers: []),
            UNNotificationCategory(identifier: weight, actions: [
                UNTextInputNotificationAction(identifier: weightInput, title: "⚖️ 몸무게 입력", options: [], textInputButtonTitle: "저장", textInputPlaceholder: "72.4"),
            ], intentIdentifiers: []),
            UNNotificationCategory(identifier: bjj, actions: [
                UNNotificationAction(identifier: bjjWent, title: "🥋 다녀왔어요", options: []),
                UNNotificationAction(identifier: bjjRest, title: "오늘은 쉬었어요", options: []),
            ], intentIdentifiers: []),
            UNNotificationCategory(identifier: spend, actions: [
                UNTextInputNotificationAction(identifier: spendInput, title: "💴 지출 입력", options: [], textInputButtonTitle: "저장", textInputPlaceholder: "금액 내용 (예: 500 커피)"),
            ], intentIdentifiers: []),
            UNNotificationCategory(identifier: balance, actions: [], intentIdentifiers: []),
        ])
    }

    static func schedule() async {
        let c = UNUserNotificationCenter.current()
        c.delegate = NotificationHandler.shared
        guard (try? await c.requestAuthorization(options: [.alert, .sound, .badge])) == true else { return }
        registerCategories()
        c.removeDeliveredNotifications(withIdentifiers: ["night-done", "bjj-kept"])   // 예전 앱이 띄운 일회성 알림 치우기
        c.removePendingNotificationRequests(withIdentifiers: ["wake", "night", "weight", "study", "spend", "bjj", "bjj-1", "bjj-3", "bjj-4", "bjj-5", "bjj-6", "bjj-7", "reinstall", "reinstall2", "reinstall3", "reinstall4", "plan1", "plan2", "balance"])
        let s = AppSettings.shared

        // 기상·공부 알림은 12/8 에 뺌 (위에서 예전에 걸어 둔 것도 지움)
        if s.notiWeight { await add("weight", "⚖️ 몸무게", "길게 눌러 바로 입력", s.notiWeightAt, weight) }
        await scheduleBjj()
        if s.notiSpend { await add("spend", "💴 오늘 쓴 돈 적었나요?", "길게 눌러 '금액 내용' 입력 (예: 500 커피). 알림은 설정에서 끌 수 있어요", s.notiSpendAt, spend) }
        if s.notiNight { await add("night", "🌙 오늘 하루", "술·담배 — 길게 눌러 바로 답하기", s.notiNightAt, night) }
        // 매주 일요일 밤 9시: 잔고 맞추기 (기록을 깜빡해 어긋난 잔고 바로잡기)
        if s.notiBalance {
            let content = UNMutableNotificationContent()
            // 왜 묻는지 알 수 있게 (12/6 후기: "왜 물어보는 거야? 테스트?")
            content.title = "💴 일주일에 한 번 잔고 맞추기"; content.body = "깜빡하고 안 적은 지출이 있으면 앱 잔고가 실제와 달라져요. 다르면 눌러서 고치고, 같으면 넘겨도 돼요"; content.sound = .default
            content.categoryIdentifier = balance
            var dc = DateComponents(); dc.weekday = 1; dc.hour = 21; dc.minute = 0
            try? await c.add(UNNotificationRequest(identifier: "balance", content: content, trigger: UNCalendarNotificationTrigger(dateMatching: dc, repeats: true)))
        }

        // 앱 만료 전에: 하루 전 저녁 8시 + 당일 아침 9시
        if s.notiReinstall, let exp = AppInfo.expiry {
            let cal = Calendar.current
            func at(_ d: Int, _ h: Int) -> Date { cal.date(bySettingHour: h, minute: 0, second: 0, of: cal.date(byAdding: .day, value: -d, to: exp)!)! }
            // 3일 전부터 매일 알려 줌 (하루 전만으로는 놓치기 쉬워서)
            for (id, when, body) in [("reinstall3", at(3, 20), "3일 뒤 Alfred 앱 사용 기간이 끝나요. 시간 날 때 아이폰을 맥에 연결해 주세요."),
                                     ("reinstall4", at(2, 20), "모레 Alfred 앱 사용 기간이 끝나요. 아이폰을 맥에 연결해 주세요."),
                                     ("reinstall", at(1, 20), "내일 Alfred 앱 사용 기간이 끝나요. 맥에서 '아이폰 앱 다시 설치'를 눌러 주세요."),
                                     ("reinstall2", at(0, 9), "오늘 Alfred 앱 사용 기간이 끝나요. 아이폰을 맥에 연결하고 다시 설치해 주세요.")] where when > Date() {
                let content = UNMutableNotificationContent()
                content.title = "🔄 앱 다시 설치할 때예요"
                content.body = body
                content.sound = .default
                let dc = cal.dateComponents([.year, .month, .day, .hour, .minute], from: when)
                try? await c.add(UNNotificationRequest(identifier: id, content: content, trigger: UNCalendarNotificationTrigger(dateMatching: dc, repeats: false)))
            }
        }
        await schedulePlan()
    }

    /// 주짓수: 날짜마다 한 번씩 3주 치 예약 (앱을 열 때마다 다시 채움)
    /// - 월요일은 도장 쉬는 날이라 안 물어봄 (후기 11/30)
    /// - 그날 이미 기록했으면 그날은 안 물어봄 (후기 12/2: 운동하고 기록했는데 또 물어봄)
    static func scheduleBjj() async {
        let c = UNUserNotificationCenter.current()
        let old = await c.pendingNotificationRequests().map(\.identifier).filter { $0.hasPrefix("bjj") }
        c.removePendingNotificationRequests(withIdentifiers: old)
        let s = AppSettings.shared
        guard s.notiBjj else { return }
        let today = todayString()
        let done = await NotificationHandler.hasBjj(today)
        if done {
            // 이미 와 있는 오늘 알림도 치움
            let shown = await c.deliveredNotifications().filter { $0.request.content.categoryIdentifier == bjj && dayString($0.date) == today }
            c.removeDeliveredNotifications(withIdentifiers: shown.map(\.request.identifier))
        }
        var cal = Calendar(identifier: .gregorian)
        cal.timeZone = TimeZone(identifier: "Asia/Tokyo")!
        for i in 0..<21 {
            guard let d = cal.date(byAdding: .day, value: i, to: Date()), cal.component(.weekday, from: d) != 2 else { continue }
            if i == 0 && done { continue }
            var dc = cal.dateComponents([.year, .month, .day], from: d)
            dc.hour = s.notiBjjAt / 60; dc.minute = s.notiBjjAt % 60
            dc.timeZone = cal.timeZone
            guard let when = cal.date(from: dc), when > Date() else { continue }
            let content = UNMutableNotificationContent()
            content.title = "🥋 오늘 주짓수"; content.body = "길게 눌러 바로 답하기"; content.sound = .default
            content.categoryIdentifier = bjj
            try? await c.add(UNNotificationRequest(identifier: "bjj-\(dayString(d))", content: content,
                                                   trigger: UNCalendarNotificationTrigger(dateMatching: dc, repeats: false)))
        }
    }

    /// 12/15 후기: 1일·월급날 생활비통장 알림은 뺌 (관리는 직접). 전에 걸어 둔 알림만 지움
    static func schedulePlan() async {
        UNUserNotificationCenter.current().removePendingNotificationRequests(withIdentifiers: ["plan1", "plan2"])
    }

    /// 맥에 안 올라간 기록이 남아 있으면 6시간 뒤 한 번 알려 준다 (다 올라가면 취소)
    static func pendingNotice(_ count: Int) async {
        let c = UNUserNotificationCenter.current()
        c.removePendingNotificationRequests(withIdentifiers: ["pending"])
        guard count > 0 else { return }
        let content = UNMutableNotificationContent()
        content.title = "Alfred"
        content.body = "맥에 아직 안 올라간 기록이 \(count)건 있어요. 집 와이파이에서 앱을 열면 올라가요."
        content.sound = .default   // 12/13 후기: 알림은 모두 소리·진동
        content.categoryIdentifier = pending
        try? await c.add(UNNotificationRequest(identifier: "pending", content: content, trigger: UNTimeIntervalNotificationTrigger(timeInterval: 6 * 3600, repeats: false)))
    }

    private static func add(_ id: String, _ title: String, _ body: String, _ minutes: Int, _ category: String, timeSensitive: Bool = false, weekday: Int? = nil) async {
        let content = UNMutableNotificationContent()
        content.title = title
        content.body = body
        content.sound = .default
        content.categoryIdentifier = category
        if timeSensitive { content.interruptionLevel = .timeSensitive }
        var dc = DateComponents(); dc.hour = minutes / 60; dc.minute = minutes % 60; dc.weekday = weekday
        try? await UNUserNotificationCenter.current().add(UNNotificationRequest(identifier: id, content: content, trigger: UNCalendarNotificationTrigger(dateMatching: dc, repeats: true)))
    }
}

final class NotificationHandler: NSObject, UNUserNotificationCenterDelegate {
    static let shared = NotificationHandler()

    /// 끝났다는 신호(done)는 반드시 메인 스레드에서: async 버전은 다른 스레드에서 불려서, 알림에 답할 때마다 앱이 꺼졌음 (12/5 후기 · 충돌 기록 23건)
    func userNotificationCenter(_ c: UNUserNotificationCenter, didReceive r: UNNotificationResponse, withCompletionHandler done: @escaping () -> Void) {
        Task { @MainActor in
            await handle(r)
            AutoSync.scheduleIfNeeded()   // 맥에 못 보낸 답이 남았으면 나중에 다시
            let left = SyncStatus.shared.total(Outbox.shared)
            if left > 0 { await Reminders.pendingNotice(left) }   // 앱을 안 열고 답만 해도 6시간 뒤 알려 줌 (다 올라가면 취소)
            done()
        }
    }

    @MainActor private func handle(_ r: UNNotificationResponse) async {
        let cat = r.notification.request.content.categoryIdentifier
        let tapped = r.actionIdentifier == UNNotificationDefaultActionIdentifier
        AppLog.info("noti_\(cat.isEmpty ? r.notification.request.identifier : cat)", tapped ? "열기" : r.actionIdentifier)
        var base: HomeData.Habits.Record?
        if let d = try? Data(contentsOf: Api.cacheFile), let h = try? JSONDecoder().decode(HomeData.self, from: d), h.habits?.day == todayString() { base = h.habits?.record }

        switch cat {
        case Reminders.balance:
            AppRouter.shared.openBalance = true
            AppRouter.shared.show(.assets)
        case Reminders.night:
            // 밤 12시가 넘어서 답해도 '오늘'은 알림이 온 날
            let day = Self.day(r)
            switch r.actionIdentifier {
            case Reminders.clean: await Outbox.shared.saveHabit(day: day, base: base, patch: ["no_smoke": .bool(true), "no_drink": .bool(true)])
            case Reminders.drank: await Outbox.shared.saveHabit(day: day, base: base, patch: ["no_smoke": .bool(true), "no_drink": .bool(false)])
            case Reminders.smoked: await Outbox.shared.saveHabit(day: day, base: base, patch: ["no_smoke": .bool(false), "no_drink": .bool(true)])
            case Reminders.both: await Outbox.shared.saveHabit(day: day, base: base, patch: ["no_smoke": .bool(false), "no_drink": .bool(false)])
            default: if tapped { AppRouter.shared.show(.night, day: day) }
            }
            // 답한 뒤 '✅ 기록했어요' 알림은 없앰 (12/7 후기: 일회성 알림 없이). 고치기는 홈 금연·금주 칸 → 어젯밤 기록 고치기
        case Reminders.weight:
            if let t = (r as? UNTextInputNotificationResponse)?.userText {
                guard let kg = Limit.kg(t.filter { $0.isNumber || $0 == "." || $0 == "," }) else { await Self.retry(t, "몸무게는 72.4 처럼 숫자로", cat); break }
                let day = todayString()
                await Outbox.shared.save(kind: "body_weight", id: "w-" + day, data: ["record_date": .string(day), "kg": .number(kg), "memo": .null])
            } else if tapped {
                AppRouter.shared.show(.weight)
            }
        case Reminders.bjj:
            let day = Self.day(r)
            let data: [String: JSONValue] = ["session_date": .string(day), "class_type": "GI", "took_class": true, "duration_min": 90, "techniques": .null,
                                             "sparring_rounds": .null, "sparring_note": .null, "memo": .null, "_only_new": true]   // 맥에 이미 있으면 안 건드림
            switch r.actionIdentifier {
            case Reminders.bjjWent:
                // 이미 자세히 적은 기록이 있으면 덮어쓰지 않음 (메모·스파링이 지워지지 않게)
                if await Self.hasBjj(day) { break }
                await Outbox.shared.save(kind: "bjj_session", id: "att-\(day)", data: data)
            case Reminders.bjjRest:
                break   // 쉰 날은 기록이 없는 날 → 저장할 것이 없고, 이미 적은 기록도 그대로 둠
            default: if tapped { AppRouter.shared.show(.bjj, day: day) }
            }
        case Reminders.spend:
            let day = Self.day(r)   // 밤 12시가 넘어서 답해도 알림이 온 날의 지출 (12/8 점검: 다음 날로 적혔음)
            if let t = (r as? UNTextInputNotificationResponse)?.userText {
                guard let tx = QuickSpend.parse(t) else { await Self.retry(t, "500 커피 처럼 금액을 넣어서", cat, day: day); break }
                if !(await QuickSpend.save(amount: tx.amount, item: tx.item, day: day)) { await Self.retry(t, "앱을 한 번 연 뒤", cat, day: day) }
            } else if tapped {
                AppRouter.shared.show(.spend, day: day)
            }
        default: break
        }
    }

    /// 12/13 후기 "알림에 소리나 진동": 아이폰 쪽 Alfred 알림 설정에서 소리가 꺼져 있으면 알려 주기
    static func soundOff() async -> Bool {
        let st = await UNUserNotificationCenter.current().notificationSettings()
        return st.authorizationStatus != .authorized || st.soundSetting != .enabled
    }

    /// 소리·진동 시험: 5초 뒤 알림 (그 사이 폰을 잠가 보면 실제처럼)
    static func test() async {
        let content = UNMutableNotificationContent()
        content.title = "🔔 Alfred 알림 시험"; content.body = "소리나 진동이 났나요? 안 났으면 무음 모드·집중 모드·아이폰 설정 → 알림 → Alfred 를 확인해요"
        content.sound = .default
        try? await UNUserNotificationCenter.current().add(UNNotificationRequest(identifier: "test", content: content, trigger: UNTimeIntervalNotificationTrigger(timeInterval: 5, repeats: false)))
    }

    /// 알림에 적은 글을 못 알아들었을 때: 조용히 사라지지 않게 같은 알림을 다시 (길게 눌러 바로 고쳐 적기 · 12/8 점검)
    static func retry(_ text: String, _ how: String, _ category: String, day: String? = nil) async {
        let content = UNMutableNotificationContent()
        content.title = "⚠️ 아직 안 적혔어요"; content.body = "'\(Limit.cut(text, 40))' → \(how) 다시 적어 주세요"; content.sound = .default
        content.categoryIdentifier = category
        if let day { content.userInfo = ["day": day] }   // 어제 알림에 오늘 답하다 다시 묻게 돼도 어제 기록으로
        try? await UNUserNotificationCenter.current().add(UNNotificationRequest(identifier: "retry-\(category)", content: content, trigger: nil))
    }

    /// 이 알림이 묻는 날
    static func day(_ r: UNNotificationResponse) -> String {
        r.notification.request.content.userInfo["day"] as? String ?? answerDay(r.notification.date)
    }

    /// 그날 주짓수 기록이 맥에 이미 있는지 (맥이 안 닿으면 폰에 대기 중인 것만 봄)
    static func hasBjj(_ day: String) async -> Bool {
        if await Outbox.shared.pending.contains(where: { $0.kind == "bjj_session" && $0.id == "att-\(day)" && !$0.deleted }) { return true }
        struct C: Decodable { var nth: Int? }
        guard let (d, r) = try? await URLSession.shared.data(for: Api.request("/api/bjj/counts?id=att-\(day)", timeout: 3)),
              (r as? HTTPURLResponse)?.statusCode == 200, let c = try? JSONDecoder().decode(C.self, from: d) else { return false }
        return c.nth != nil
    }

    func userNotificationCenter(_ c: UNUserNotificationCenter, willPresent n: UNNotification, withCompletionHandler done: @escaping (UNNotificationPresentationOptions) -> Void) {
        done([.banner, .sound])
    }
}

func dayString(_ d: Date) -> String {
    let f = DateFormatter()
    f.calendar = Calendar(identifier: .gregorian)
    f.timeZone = TimeZone(identifier: "Asia/Tokyo")
    f.dateFormat = "yyyy-MM-dd"
    return f.string(from: d)
}

/// 알림이 묻는 날: 알림이 온 날. 알림 시간을 새벽(5시 전)으로 바꿔 두었으면 그 전날 밤을 묻는 것
func answerDay(_ delivered: Date) -> String {
    var cal = Calendar(identifier: .gregorian)
    cal.timeZone = TimeZone(identifier: "Asia/Tokyo")!
    return dayString(cal.component(.hour, from: delivered) < 5 ? cal.date(byAdding: .day, value: -1, to: delivered)! : delivered)
}

/// 잠금화면에서 '500 커피' 처럼 적은 지출을 저장 (계좌는 지갑의 현금, 없으면 첫 계좌)
enum QuickSpend {
    static func parse(_ text: String) -> (amount: Int, item: String?)? {
        // '500 커피' · '커피 500' · '¥980엔 점심' 모두. 전각 숫자(５００)도 (일본어 키보드)
        let half = String(String.UnicodeScalarView(text.unicodeScalars.map { u in
            (0xFF10...0xFF19).contains(u.value) ? Unicode.Scalar(u.value - 0xFEE0)! : u == "，" ? "," : u == "\u{3000}" ? " " : u }))
        let t = half.trimmingCharacters(in: .whitespacesAndNewlines)
        // 금액은 맨 앞 또는 맨 뒤의 숫자 ('커피 2잔 500' 은 500)
        let num = "[¥￥]?\\s*([0-9][0-9,]*)\\s*[엔円]?"
        guard let m = t.range(of: "^" + num, options: .regularExpression) ?? t.range(of: num + "$", options: .regularExpression) else { return nil }
        guard let n = Int(t[m].filter(\.isNumber)), n > 0, n < 1_000_000_000 else { return nil }
        let rest = t.replacingCharacters(in: m, with: "").trimmingCharacters(in: .whitespacesAndNewlines)
        return (n, rest.isEmpty ? nil : Limit.cut(rest, Limit.item))
    }

    /// 계좌를 아직 모르면(앱을 한 번도 안 연 폰) false
    static func save(amount: Int, item: String?, day: String) async -> Bool {
        struct A: Codable { var id: String; var name: String; var kind: String }
        let cache = FileManager.default.urls(for: .cachesDirectory, in: .userDomainMask)[0].appendingPathComponent("accounts.json")
        let list = (try? JSONDecoder().decode([A].self, from: Data(contentsOf: cache))) ?? []
        guard let acc = list.first(where: { $0.kind == "CASH" }) ?? list.first(where: { $0.kind != "ENVELOPE" && $0.kind != "CARD" }) else { return false }
        await Outbox.shared.save(kind: "money_tx", id: uuid(), data: [
            "tx_date": .string(day), "kind": "EXPENSE", "account_id": .string(acc.id), "to_account": .null,
            "amount": .number(Double(amount)), "place": .null, "item": item.map { .string($0) } ?? .null,
            "category": "기타", "essential": false, "planned": false, "bill_month": .null, "memo": "잠금화면"])
        return true
    }
}
