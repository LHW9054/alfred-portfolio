import SwiftUI

/// 폰에만 저장되는 설정 (앱 잠금 · 알림 시간 · 켜기/끄기). 서버에는 안 보냄.
final class AppSettings: ObservableObject {
    static let shared = AppSettings()

    // 보안
    static let isDemo = Bundle.main.bundleIdentifier == "local.alfred.demo"
    @AppStorage("lockEnabled") var lockEnabled = !AppSettings.isDemo   // 데모 앱(가짜 데이터)은 남에게 건네 보여 주므로 기본 꺼짐. 본 앱은 기본 켜짐
    @AppStorage("lockDelay") var lockDelay = 0            // 앱을 나갔다 온 뒤 몇 초 지나면 잠글지 (0 = 바로)

    // 알림 (분 단위: 7*60 = 07:00)
    @AppStorage("notiWeight") var notiWeight = true
    @AppStorage("notiWeightAt") var notiWeightAt = 7 * 60 + 15
    @AppStorage("notiNight") var notiNight = true
    @AppStorage("notiNightAt") var notiNightAt = 23 * 60 + 30
    @AppStorage("notiReinstall") var notiReinstall = true
    @AppStorage("notiSpend") var notiSpend = false   // 매일 밤 지출 물어보기: 필요 없다는 후기(11/28)로 기본 꺼짐
    @AppStorage("notiBalance") var notiBalance = true   // 일요일 밤 잔고 맞추기
    @AppStorage("notiBjj") var notiBjj = true
    @AppStorage("notiBjjAt") var notiBjjAt = 22 * 60
    @AppStorage("notiSpendAt") var notiSpendAt = 21 * 60

    /// 없앤 설정의 저장값 지우기 (12/8: 테마·금액 가리기·나의 문장·서버 주소). 서버 주소는 늘 자동으로 찾음
    func dropOldSettings() {
        for k in ["theme", "hideAmounts", "homeQuote", "alfredMigrated", "server"] { UserDefaults.standard.removeObject(forKey: k) }
    }

    /// 테스트 후기(11/28): "580 점심 알림 필요 없어" → 매일 지출 알림을 한 번만 꺼 둔다 (설정에서 다시 켤 수 있음)
    func migrateSpendNotiOff() {
        let d = UserDefaults.standard
        guard !d.bool(forKey: "spendNotiOff1") else { return }
        d.set(true, forKey: "spendNotiOff1")
        notiSpend = false
    }

    static func hm(_ minutes: Int) -> String { String(format: "%02d:%02d", minutes / 60, minutes % 60) }

    /// 분 ↔ DatePicker 용 Date
    static func date(_ minutes: Int) -> Date {
        Calendar.current.date(bySettingHour: minutes / 60, minute: minutes % 60, second: 0, of: Date()) ?? Date()
    }
    static func minutes(_ d: Date) -> Int {
        let c = Calendar.current.dateComponents([.hour, .minute], from: d)
        return (c.hour ?? 0) * 60 + (c.minute ?? 0)
    }
}

/// 이 앱 설치가 언제 만료되는지 (무료 개발자 계정은 설치 후 7일)
enum AppInfo {
    static var expiry: Date? {
        guard let url = Bundle.main.url(forResource: "embedded", withExtension: "mobileprovision"),
              let data = try? Data(contentsOf: url),
              let text = String(data: data, encoding: .isoLatin1),
              let r = text.range(of: "<key>ExpirationDate</key>") else { return nil }
        let rest = text[r.upperBound...]
        guard let s = rest.range(of: "<date>"), let e = rest.range(of: "</date>"), s.upperBound < e.lowerBound else { return nil }
        return ISO8601DateFormatter().date(from: String(rest[s.upperBound..<e.lowerBound]))
    }

    static var expiryText: String {
        guard let d = expiry else { return "알 수 없음 (시뮬레이터)" }
        let days = Calendar.current.dateComponents([.day], from: Calendar.current.startOfDay(for: Date()), to: Calendar.current.startOfDay(for: d)).day ?? 0
        let f = DateFormatter(); f.locale = Lang.locale; f.dateFormat = L("M월 d일 (E) HH:mm")
        return "\(f.string(from: d)) · \(days > 0 ? "\(days)일 남음" : days == 0 ? "오늘 만료" : "만료됨")"
    }
}
