import Foundation
import SwiftUI

// 맥 서버의 /api/home 응답 (필요한 칸만)
struct HomeData: Codable {
    var today: String
    var ddays: [DDay]
    var money: MoneyStatus
    var bjj: Bjj
    var body: Body
    var habits: Habits?
    var wallet: Wallet?
    var study: Study?
    var quote: Quote?

    struct Study: Codable { var streak: Int?; var todayMinutes: Int?; var monthMinutes: Int? }
    struct Quote: Codable { var text: String }

    struct DDay: Codable, Identifiable {
        var id: String
        var title: String
        var dday: String
        var next_date: String
        var days_left: Int
        var source: String?
        var repeat_type: String?
        var category: String?
        var target_date: String?
        var pinned: Bool?
        var memo: String?
        /// 화면에 보이는 이름: 서버가 만든 '몸무게 목표'(예: 68kg 목표)는 앱 언어로 (일본어 데모 · 12/15)
        var shownTitle: String { source == "body" ? title.replacingOccurrences(of: "목표", with: L("목표")) : title }
    }

    struct Summary: Codable {
        var income: Double
        var spend: Double
        var saving: Double
        var allowance: Double
        var status: String?
    }

    struct MoneyStatus: Codable {
        var year: Int
        var month: Int
        var form: String?
        var hasData: Bool
        var isCurrentMonth: Bool?
        var summary: Summary
        var prev: Summary?
    }

    struct Bjj: Codable {
        struct Profile: Codable { var belt: String; var stripes: Int }
        struct Stats: Codable { var thisWeek: Int; var thisMonth: Int; var trainingMonths: Int; var sinceStripeDays: Int? }
        struct Day: Codable, Identifiable { var date: String; var dow: String; var went: Bool; var today: Bool; var future: Bool; var id: String { date } }
        struct Focus: Codable {
            var id: String; var title: String; var memo: String?; var done: Bool?
            /// 커리큘럼 주간이면 메모의 "자세: ① a · ② b · ③ c" 에서 자세 3개
            var moves: [String] {
                guard let line = memo?.split(separator: "\n").first(where: { $0.hasPrefix("자세:") }) else { return [] }
                return line.dropFirst(3).components(separatedBy: CharacterSet(charactersIn: "①②③④⑤"))
                    .map { $0.trimmingCharacters(in: CharacterSet(charactersIn: " ·")) }.filter { !$0.isEmpty }
            }
        }
        struct Week: Codable { var start: String; var days: [Day]; var count: Int; var focus: Focus? }
        var profile: Profile
        var stats: Stats
        var week: Week?
    }

    struct Goal: Codable { var target_kg: Double; var target_date: String }

    struct Body: Codable {
        var latest: Double?
        var birth: String?
        var latestDate: String?
        var bmi: Double?
        var bmiLabel: String?
        var dayDiff: Double?
        var weekDiff: Double?
        var monthDiff: Double?
        var yearDaysLeft: Int
        var goal: Goal?
        var goalDaysLeft: Int?
        var goalKgLeft: Double?
    }

    /// 오늘 6가지: 수면 · 금연 · 금주 · 절약 · 주짓수 · 공부
    struct Habits: Codable {
        struct Items: Codable { var sleep: Bool? = nil; var smoke: Bool?; var drink: Bool?; var saving: Bool?; var bjj: Bool?; var study: Bool? = nil }
        struct Record: Codable { var no_smoke: Bool?; var no_drink: Bool?; var memo: String? }
        var day: String
        var items: Items
        var score: Int
        var label: String?
        var record: Record?
        var sleepHours: Double?
        var smokeDays: Int?
        var drinkDays: Int?
        var drinkWeek: Int?       // 이번 주(월~) 마신 날
        var drinkLimit: Int?      // 한 주에 괜찮은 날 (1)
        var lastDrink: String?    // 최근 마신 날
        var drank: Bool?          // 오늘 마셨다고 적었는지 (주 1회 안이면 items.drink 는 그래도 true)
        var smokeStart: String?
        var drinkStart: String?
    }

    struct Budget: Codable {
        var daily: Double
        var spend: Double
        var available: Double
        var days: Int
        var nextPayday: String
        var grade: String
        var ratio: Double?
        var money: Double?      // 아침에 있던 현금
        var onHand: Double?     // 월급날까지 손에 있는 돈
        var capDays: Double?    // 월급날까지 남은 날
    }

    struct Bill: Codable { var bill_month: String; var due_date: String; var amount: Double }

    struct WeekDay: Codable, Identifiable { var date: String; var dow: String; var spend: Double; var future: Bool; var today: Bool; var id: String { date } }
    struct Week: Codable { var start: String; var spend: Double; var budget: Double; var days: [WeekDay] }
    struct Upcoming: Codable { var name: String; var amount: Double; var due: String }
    struct Living: Codable { var id: String; var name: String; var balance: Double; var upcoming: [Upcoming]; var upcomingSum: Double; var free: Double; var nextPayday: String }
    struct Save: Codable { var id: String; var name: String; var balance: Double; var rounded: Bool; var remainder: Double }

    struct Wallet: Codable {
        var cash: Double
        var bank: Double
        var envelope: Double
        var budget: Budget?
        var bills: [Bill]
        var week: Week?
        var living: [Living]?
        var save: [Save]?
    }
}

extension HomeData {
    /// 맥이 안 닿아 어제(또는 그 전)에 받은 값을 보여 줄 때: 날짜를 오늘로 넘기고 '오늘 기록'은 비운다
    /// (12/7 점검: 날짜가 어제로 남아, 아침에 적은 금연·금주가 어제 기록을 덮어쓸 수 있었음)
    func rolled(to day: String = todayString()) -> HomeData {
        let f = DateFormatter(); f.calendar = Calendar(identifier: .gregorian); f.timeZone = TimeZone(identifier: "Asia/Tokyo"); f.dateFormat = "yyyy-MM-dd"
        var cal = Calendar(identifier: .gregorian); cal.timeZone = f.timeZone
        guard today < day, let a = f.date(from: today), let b = f.date(from: day),
              let gap = cal.dateComponents([.day], from: a, to: b).day, gap > 0 else { return self }
        func monday(_ d: Date) -> Date { cal.date(byAdding: .day, value: -((cal.component(.weekday, from: d) + 5) % 7), to: d)! }
        let newWeek = monday(a) != monday(b)
        var h = self
        h.today = day
        h.ddays = ddays.compactMap { d in
            var d = d; d.days_left -= gap
            if d.days_left < 0 && (d.repeat_type ?? "NONE") != "NONE" { return nil }   // 다음 번 날짜는 맥이 계산
            d.dday = d.days_left == 0 ? "D-Day" : d.days_left > 0 ? "D-\(d.days_left)" : "D+\(-d.days_left)"
            return d
        }
        if let end = f.date(from: "\(day.prefix(4))-12-31") { h.body.yearDaysLeft = cal.dateComponents([.day], from: b, to: end).day ?? 0 }
        if var hb = habits {
            hb.day = day; hb.record = nil; hb.drank = false; hb.score = 0; hb.label = nil
            hb.items = .init(smoke: true, drink: true, saving: nil, bjj: false); hb.sleepHours = nil
            h.study?.todayMinutes = 0
            hb.smokeDays = hb.smokeDays.map { $0 + gap }; hb.drinkDays = hb.drinkDays.map { $0 + gap }
            if newWeek { hb.drinkWeek = 0 }
            h.habits = hb
        }
        if newWeek {   // 새 주: 지난주에 간 날은 비움 (새 주 자세는 맥에 닿으면 나옴)
            func shift(_ base: Date, _ n: Int) -> String { f.string(from: cal.date(byAdding: .day, value: n, to: base)!) }
            let mon = monday(b)
            if let w = bjj.week {
                h.bjj.week = .init(start: shift(mon, 1), days: w.days.enumerated().map { i, d in
                    let date = shift(mon, i + 1)
                    return .init(date: date, dow: d.dow, went: false, today: date == day, future: date > day)
                }, count: 0, focus: nil)
            }
            h.bjj.stats.thisWeek = 0
        }
        if var bu = wallet?.budget {
            let n = Budget.next(daily: bu.daily, spend: bu.spend, available: bu.available, days: Double(bu.days), gap: Double(gap),
                                onHand: bu.onHand, capDays: bu.capDays, cashSpent: bu.money.map { $0 - (wallet?.cash ?? $0) } ?? 0)
            bu.onHand = bu.onHand.map { $0 - max(0, (bu.money ?? 0) - (wallet?.cash ?? 0)) }; bu.money = wallet?.cash; bu.capDays = bu.capDays.map { $0 > Double(gap) ? $0 - Double(gap) : 0 }
            bu.available -= bu.spend; bu.days = max(1, bu.days - gap); bu.daily = n; bu.spend = 0
            h.wallet?.budget = bu
            if newWeek { h.wallet?.week?.spend = 0; h.wallet?.week?.budget = n * 7 }
        }
        return h
    }
}

extension HomeData.Budget {
    /// 다음 날 하루 금액 (맥과 같은 방식, 맥에 닿으면 정확한 값으로 바뀜):
    /// 이번 달 남은 돈 ÷ 남은 날, 월급 전이면 손에 있는 돈 ÷ 월급날까지 남은 날이 더 작을 때 그걸로
    static func next(daily: Double, spend: Double, available: Double, days: Double, gap: Double,
                     onHand: Double? = nil, capDays: Double? = nil, cashSpent: Double = 0) -> Double {
        guard days > gap else { return daily }   // 다음 달 금액은 맥만 앎
        var v = ((available - spend) / (days - gap)).rounded(.down)
        if let onHand, let capDays, capDays > gap { v = min(v, ((onHand - max(0, cashSpent)) / (capDays - gap)).rounded(.down)) }
        return max(0, v)
    }
}

/// 글자 수 한도 (맥 DB 칸 크기와 같음). 이모지가 반으로 잘리지 않게 글자 단위로 자른다
enum Limit {
    static let name = 50, title = 100, place = 100, category = 30, item = 200, memo = 300, note = 500, long = 2000
    static func cut(_ s: String, _ n: Int) -> String {
        guard s.unicodeScalars.count > n else { return s }
        var out = "", k = 0
        for c in s { k += c.unicodeScalars.count; if k > n { break }; out.append(c) }
        return out
    }
    /// 몸무게로 볼 수 있는 값만 (오타로 999kg·0kg 이 들어가지 않게)
    static func kg(_ s: String) -> Double? { Double(s.replacingOccurrences(of: ",", with: ".")).flatMap { $0 > 20 && $0 <= 300 ? $0 : nil } }
}

extension View {
    /// 입력 칸 글자 수 막기
    func limit(_ text: Binding<String>, _ n: Int) -> some View {
        onChange(of: text.wrappedValue) { _, v in let c = Limit.cut(v, n); if c != v { text.wrappedValue = c } }
    }
    /// 금액은 항상 한 줄 (길면 작아짐)
    func oneLine(_ scale: CGFloat = 0.5) -> some View { lineLimit(1).minimumScaleFactor(scale) }
}

/// 오늘 6가지 이름·아이콘 (웹과 같은 순서)
enum HabitItem: String, CaseIterable, Identifiable {
    case sleep, smoke, drink, saving, bjj, study
    var id: String { rawValue }
    var name: String { ["sleep": "수면", "smoke": "금연", "drink": "금주", "saving": "절약", "bjj": "주짓수", "study": "공부"][rawValue]! }
    var icon: String { ["sleep": "😴", "smoke": "🚭", "drink": "🍺", "saving": "💰", "bjj": "🥋", "study": "📚"][rawValue]! }
    func value(_ i: HomeData.Habits.Items) -> Bool? {
        switch self { case .sleep: i.sleep; case .study: i.study; case .smoke: i.smoke; case .drink: i.drink; case .saving: i.saving; case .bjj: i.bjj }
    }
}

enum Fmt {
    static func yen(_ v: Double?) -> String {
        guard let v else { return "-" }
        let f = NumberFormatter()
        f.numberStyle = .decimal
        return (v < 0 ? "-¥" : "¥") + (f.string(from: NSNumber(value: abs(v.rounded()))) ?? "0")
    }

    /// 입력 칸용: 숫자만 남기고 쉼표 넣기 ("12345" → "12,345")
    static func commas(_ s: String) -> String {
        let digits = String(s.filter { ("0"..."9").contains($0) }.prefix(9))   // 9자리(9억)까지 — 더 길면 칸이 통째로 비워졌음
        guard let v = Int(digits) else { return "" }
        let f = NumberFormatter(); f.numberStyle = .decimal
        return f.string(from: NSNumber(value: v)) ?? digits
    }

    /// 원화도 쉼표 (₩40,000)
    static func won(_ v: Double?) -> String {
        guard let v else { return "-" }
        let f = NumberFormatter()
        f.numberStyle = .decimal
        return (v < 0 ? "-₩" : "₩") + (f.string(from: NSNumber(value: abs(v.rounded()))) ?? "0")
    }

    static func kg(_ v: Double?) -> String {
        guard let v else { return "-" }
        if v == 0 { return "±0kg" }
        return (v > 0 ? "+" : "−") + String(format: "%.1f", abs(v)) + "kg"
    }

    /// 상태 문구 → 색
    static func statusColor(_ s: String?) -> Color {
        guard let s else { return .gray }
        if s.hasPrefix("🟢") { return Color(red: 0.18, green: 0.68, blue: 0.49) }
        if s.hasPrefix("🟡") { return Color(red: 0.84, green: 0.61, blue: 0.09) }
        if s.hasPrefix("🔴") { return Color(red: 0.88, green: 0.38, blue: 0.42) }
        return .gray
    }

    /// 좋아짐(밝은 초록) / 나빠짐(차분한 어두운 칸)
    static func tone(now: Double, prev: Double?, moreIsGood: Bool) -> Color {
        guard let prev, now != prev else { return Color(red: 0.96, green: 0.95, blue: 0.92) }
        let good = moreIsGood ? now > prev : now < prev
        return good ? Color(red: 0.89, green: 0.97, blue: 0.93) : Color(red: 0.89, green: 0.87, blue: 0.91)
    }

    static func shortDate(_ s: String) -> String {
        let p = s.split(separator: "-")
        guard p.count == 3, let m = Int(p[1]), let d = Int(p[2]) else { return s }
        return "\(m)/\(d)"
    }
}

/// 앱 색은 알프레드 하나 (12/8 후기: 다른 테마는 버림)
enum Palette {
    static let bg = Color(red: 0.059, green: 0.078, blue: 0.114)
    static let accent = Color(red: 0.56, green: 0.65, blue: 0.80)
    static let soft = Color(red: 0.14, green: 0.17, blue: 0.24)
    static let tint = Color(red: 0.62, green: 0.71, blue: 0.86)
    // 알프레드: 남색 · 회청색 · 흰색 (테마와 상관없이 로고·머리에 쓰는 색)
    static let navy = Color(red: 0.12, green: 0.17, blue: 0.26)
    static let navyDeep = Color(red: 0.08, green: 0.11, blue: 0.18)
    static let brass = Color(red: 0.55, green: 0.62, blue: 0.74)   // (이름은 그대로) 금색 대신 차분한 회청색
    static let ivory = Color(red: 0.96, green: 0.96, blue: 0.97)
    /// 카드 바탕 · 글자색
    static let card = Color(red: 0.10, green: 0.13, blue: 0.19)
    static let ink = Color(red: 0.91, green: 0.92, blue: 0.95)
    /// 지킨 칸(불 켜짐) 색과 그 위의 글자색 · 한 가지 색으로 (12/7 후기: 그라데이션 없는 깔끔한 디자인)
    static let lit = Color(red: 0.55, green: 0.64, blue: 0.81)
    static let onLit = navyDeep
    static let off = Color(red: 0.035, green: 0.045, blue: 0.07)
    static let good = Color(red: 0.89, green: 0.97, blue: 0.93)
    static let goodText = Color(red: 0.18, green: 0.68, blue: 0.49)
}

import SwiftUI
