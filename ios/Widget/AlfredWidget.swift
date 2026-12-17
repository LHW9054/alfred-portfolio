import SwiftUI
import WidgetKit
import AppIntents

/// 홈 화면 / 잠금 화면 위젯: D-day · 오늘 6가지 · 돈 (몸무게는 보여 주지 않음). 30분마다 맥에서 새로 받고, 못 받으면 마지막 값을 보여 준다.
struct Entry: TimelineEntry {
    let date: Date
    let home: HomeData?
    let stale: Bool
    var target: WidgetTarget = .wallet
}

/// 위젯을 눌렀을 때 열 화면 — 위젯을 길게 눌러 '위젯 편집'에서 고른다
enum WidgetTarget: String, AppEnum {
    case wallet, home, spend
    static var typeDisplayRepresentation: TypeDisplayRepresentation { "열 화면" }
    static var caseDisplayRepresentations: [WidgetTarget: DisplayRepresentation] {
        [.wallet: "💳 돈 · 쓰기", .home: "🏠 홈 (오늘)", .spend: "💴 지출 입력"]
    }
    var url: URL {
        switch self {
        case .wallet: URL(string: "alfredapp://quick/wallet")!
        case .home: URL(string: "alfredapp://tab/today")!
        case .spend: URL(string: "alfredapp://quick/spend")!
        }
    }
}

struct WidgetTapIntent: WidgetConfigurationIntent {
    static var title: LocalizedStringResource = "Alfred 위젯"
    static var description = IntentDescription("눌렀을 때 열 화면을 골라요")
    @Parameter(title: "누르면 열기", default: .wallet) var target: WidgetTarget
}

struct Provider: AppIntentTimelineProvider {
    func placeholder(in context: Context) -> Entry { Entry(date: Date(), home: nil, stale: false) }

    func snapshot(for c: WidgetTapIntent, in context: Context) async -> Entry { await fetch(c.target) }

    func timeline(for c: WidgetTapIntent, in context: Context) async -> Timeline<Entry> {
        Timeline(entries: [await fetch(c.target)], policy: .after(Date().addingTimeInterval(30 * 60)))
    }

    func fetch(_ t: WidgetTarget) async -> Entry {
        if let r = try? await Api.home() { return Entry(date: r.savedAt ?? Date(), home: r.data, stale: r.fromCache, target: t) }
        return Entry(date: Date(), home: nil, stale: true, target: t)
    }
}

struct WidgetView: View {
    @Environment(\.widgetFamily) var family
    let entry: Entry

    var body: some View {
        if let h = entry.home {
            switch family {
            case .accessoryCircular: circular(h)
            case .accessoryRectangular: rectangular(h)
            case .accessoryInline: Text(h.ddays.first.map { "\($0.title) \($0.dday)" } ?? "Alfred")
            case .systemMedium: medium(h)
            case .systemLarge, .systemExtraLarge: large(h)
            default: small(h)
            }
        } else {
            VStack(spacing: 6) {
                ZStack {
                    Circle().fill(Palette.navy)
                    Circle().stroke(.white.opacity(0.9), lineWidth: 1.2).padding(4)
                    Text("AL").font(.custom("AvenirNext-DemiBold", size: 11)).foregroundStyle(.white)
                }.frame(width: 34, height: 34)
                Text("앱을 한 번 열어 주세요").font(.caption2).opacity(0.65)
            }
        }
    }

    func small(_ h: HomeData) -> some View {
        VStack(alignment: .leading, spacing: 4) {
            Text("하루 용돈").font(.caption.weight(.semibold)).opacity(0.7)
            Text(h.wallet?.budget.map { Fmt.yen($0.daily - $0.spend) } ?? "¥ —")
                .font(.system(size: 30, weight: .heavy, design: .rounded)).oneLine(0.4).monospacedDigit()
            if let w = h.wallet?.week { Text("이번 주 \(Fmt.yen(w.budget - w.spend))").font(.caption2.weight(.semibold)).opacity(0.7).oneLine() }
            Spacer(minLength: 0)
            if let d = h.ddays.first { Text("\(d.repeat_type == "PAY15" ? "💴 월급날" : d.title) \(d.dday)").font(.caption2.weight(.bold)).lineLimit(1) }
        }
        .frame(maxWidth: .infinity, alignment: .leading)
    }

    func medium(_ h: HomeData) -> some View {
        HStack(alignment: .top, spacing: 12) {
            VStack(alignment: .leading, spacing: 6) {
                ForEach(h.ddays.prefix(3)) { d in
                    HStack {
                        Text(d.dday).font(.system(.headline, design: .rounded).weight(.heavy)).frame(minWidth: 52, alignment: .leading)
                        Text(d.title).font(.caption).lineLimit(1)
                    }
                }
                Spacer(minLength: 0)
                footer
            }
            .frame(maxWidth: .infinity, alignment: .leading)
            VStack(alignment: .leading, spacing: 6) {
                if let hb = h.habits { habitStrip(hb, size: 11) }
                if let b = h.wallet?.budget {
                    Text("하루 용돈").font(.caption2).opacity(0.65)
                    Text(Fmt.yen(b.daily - b.spend)).font(.title3.bold()).monospacedDigit().oneLine()
                }
                if let w = h.wallet?.week {
                    Text("이번 주 \(Fmt.yen(w.budget - w.spend))").font(.caption2).monospacedDigit().opacity(0.65).oneLine()
                }
                Text([h.habits?.smokeDays.map { "🚭\($0)" }, h.habits?.drinkDays.map { "🍺\($0)" }].compactMap { $0 }.joined(separator: " ")).font(.caption2)
            }
            .frame(width: 140, alignment: .leading)
        }
    }

    /// 가장 큰 위젯: D-day · 하루 6가지 · 하루 용돈 · 생활비 · 운동
    func large(_ h: HomeData) -> some View {
        VStack(alignment: .leading, spacing: 10) {
            // D-day
            HStack(alignment: .firstTextBaseline) {
                if let d = h.ddays.first {
                    Text(d.dday).font(.system(size: 30, weight: .heavy, design: .rounded))
                    Text(d.title).font(.subheadline.bold()).lineLimit(1)
                }
                Spacer()
                VStack(alignment: .trailing, spacing: 1) {
                    ForEach(h.ddays.dropFirst().prefix(2)) { d in
                        Text("\(d.title) \(d.dday)").font(.caption2).lineLimit(1).opacity(0.65)
                    }
                }
            }
            // 오늘 6가지
            if let hb = h.habits {
                VStack(alignment: .leading, spacing: 6) {
                    habitStrip(hb, size: 18)
                    Text([hb.smokeDays.map { "🚭 금연 \($0)일째" }, hb.drinkDays.map { "🍺 금주 \($0)일째" }].compactMap { $0 }.joined(separator: " · ")).font(.caption2)
                }
            }
            Divider()
            // 돈 · 몸
            HStack(alignment: .top, spacing: 12) {
                VStack(alignment: .leading, spacing: 4) {
                    Text("💳 돈").font(.caption.bold()).opacity(0.65)
                    if let b = h.wallet?.budget {
                        Text("하루 용돈 \(Fmt.yen(b.daily - b.spend))").font(.subheadline.bold()).monospacedDigit().oneLine()
                        Text("오늘 −\(Fmt.yen(b.spend))").font(.caption2).monospacedDigit()
                        Text("이번 달 \(b.days)일 남음").font(.caption2).opacity(0.65)
                    }
                    if let bill = h.wallet?.bills.first {
                        Text("카드 \(Fmt.yen(bill.amount)) · \(Fmt.shortDate(bill.due_date))").font(.caption2).opacity(0.65).lineLimit(1)
                    }
                    if let st = h.money.summary.status, !st.isEmpty {
                        HStack(spacing: 4) { Circle().fill(Fmt.statusColor(st)).frame(width: 7, height: 7); Text("\(h.money.month)월 가계부").font(.caption2) }
                    }
                }
                .frame(maxWidth: .infinity, alignment: .leading)
                VStack(alignment: .leading, spacing: 4) {
                    Text("🏤 생활비").font(.caption.bold()).opacity(0.65)
                    if let l = h.wallet?.living?.first {
                        Text(Fmt.yen(l.balance)).font(.subheadline.bold()).monospacedDigit()
                        // free = 이번 달 카드값·고정 지출 다 내고 남는 돈 (모자라면 −) → 모자라면 '넣을 돈'으로
                        Text(l.free < 0 ? "생활비통장에 넣을 돈" : "이번 달 다 내고 남는 돈").font(.caption2).opacity(0.65)
                        Text(Fmt.yen(abs(l.free))).font(.caption.bold()).monospacedDigit().foregroundStyle(l.free < 0 ? Color(red: 0.88, green: 0.38, blue: 0.42) : .primary)
                    }
                    if let w = h.wallet?.week {
                        Text("이번 주 \(Fmt.yen(w.spend)) / \(Fmt.yen(w.budget))").font(.caption2).monospacedDigit()
                    }
                }
                .frame(maxWidth: .infinity, alignment: .leading)
            }
            Divider()
            // 운동
            HStack {
                Text("🥋 이번 주 \(h.bjj.stats.thisWeek)회").font(.caption2)
                if let s = h.habits?.sleepHours { Text("😴 \(String(format: "%.1f", s))h").font(.caption2) }
                if let m = h.study?.todayMinutes { Text("📚 \(m)분").font(.caption2) }
                Spacer()
            }
            Spacer(minLength: 0)
            footer
        }
    }

    func circular(_ h: HomeData) -> some View {
        VStack(spacing: 0) {
            Text(h.ddays.first.map { $0.days_left == 0 ? "D" : "D-" } ?? "").font(.caption2)
            Text(h.ddays.first.map { $0.days_left == 0 ? "Day" : "\($0.days_left)" } ?? "-").font(.title3.bold())
        }
    }

    func rectangular(_ h: HomeData) -> some View {
        VStack(alignment: .leading, spacing: 1) {
            if let b = h.wallet?.budget {
                Text("하루 용돈").font(.caption2).opacity(0.8)
                Text(Fmt.yen(b.daily - b.spend)).font(.headline).monospacedDigit().oneLine()
            }
            Text([h.habits?.smokeDays.map { "🚭\($0)" }, h.habits?.drinkDays.map { "🍺\($0)" }, h.ddays.first.map { "\($0.title) \($0.dday)" }]
                    .compactMap { $0 }.joined(separator: " · ")).font(.caption2).lineLimit(1)
        }
    }

    /// 하루 6가지: 둥근 네모 이모지 줄
    func habitStrip(_ hb: HomeData.Habits, size: CGFloat) -> some View {
        HStack(spacing: 4) {
            ForEach(HabitItem.allCases) { i in
                let on = i.value(hb.items) == true
                Text(i.icon).font(.system(size: size))
                    .grayscale(on ? 0 : 1).opacity(on ? 1 : 0.4)
                    .frame(maxWidth: .infinity).padding(.vertical, size * 0.3)
                    .background(RoundedRectangle(cornerRadius: size * 0.5, style: .continuous).fill(on ? Color(red: 0.55, green: 0.64, blue: 0.81) : Color.white.opacity(0.06)))
            }
        }
    }

    var footer: some View {
        Text(entry.stale ? "오프라인 · \(entry.date.formatted(date: .omitted, time: .shortened))" : "갱신 \(entry.date.formatted(date: .omitted, time: .shortened))")
            .font(.system(size: 9)).foregroundStyle(.tertiary)
    }
}

@main
struct AlfredWidgets: WidgetBundle {
    var body: some Widget {
        AlfredWidget()
        QuickSpendWidget()
        QuickWeightWidget()
        if #available(iOS 18.0, *) {
            SpendControl()
            WeightControl()
        }
    }
}

/// 잠금화면 동그라미 위젯: 누르면 앱이 그 입력창으로 바로 열림
struct QuickEntryTimeline: TimelineProvider {
    struct E: TimelineEntry { let date: Date }
    func placeholder(in context: Context) -> E { E(date: Date()) }
    func getSnapshot(in context: Context, completion: @escaping (E) -> Void) { completion(E(date: Date())) }
    func getTimeline(in context: Context, completion: @escaping (Timeline<E>) -> Void) { completion(Timeline(entries: [E(date: Date())], policy: .never)) }
}

func quickConfig(kind: String, name: String, icon: String, target: String) -> some WidgetConfiguration {
    StaticConfiguration(kind: kind, provider: QuickEntryTimeline()) { _ in
        ZStack {
            AccessoryWidgetBackground()
            Image(systemName: icon).font(.title2.weight(.semibold))
        }
        .widgetURL(URL(string: "alfredapp://quick/\(target)"))
        .containerBackground(for: .widget) { Color.clear }
    }
    .configurationDisplayName(name)
    .description("누르면 바로 입력")
    .supportedFamilies([.accessoryCircular])
}

struct QuickSpendWidget: Widget {
    var body: some WidgetConfiguration { quickConfig(kind: "AlfredQuickSpend", name: "💴 지출 입력", icon: "yensign.circle.fill", target: "spend") }
}
struct QuickWeightWidget: Widget {
    var body: some WidgetConfiguration { quickConfig(kind: "AlfredQuickWeight", name: "⚖️ 몸무게 입력", icon: "scalemass.fill", target: "weight") }
}

/// 잠금화면 아래 버튼 / 제어 센터 (iOS 18+): 누르면 앱이 그 입력창으로 바로 열림
@available(iOS 18.0, *)
struct SpendControl: ControlWidget {
    var body: some ControlWidgetConfiguration {
        StaticControlConfiguration(kind: "AlfredControlSpend") {
            ControlWidgetButton(action: OpenURLIntent(URL(string: "alfredapp://quick/spend")!)) { Label("지출 입력", systemImage: "yensign.circle.fill") }
        }
        .displayName("지출 입력")
    }
}
@available(iOS 18.0, *)
struct WeightControl: ControlWidget {
    var body: some ControlWidgetConfiguration {
        StaticControlConfiguration(kind: "AlfredControlWeight") {
            ControlWidgetButton(action: OpenURLIntent(URL(string: "alfredapp://quick/weight")!)) { Label("몸무게 입력", systemImage: "scalemass.fill") }
        }
        .displayName("몸무게 입력")
    }
}

struct AlfredWidget: Widget {
    var body: some WidgetConfiguration {
        AppIntentConfiguration(kind: "AlfredWidget", intent: WidgetTapIntent.self, provider: Provider()) { e in
            WidgetView(entry: e)
                .widgetURL(e.target.url)   // 기본은 지갑 → 지출 입력. 위젯 편집에서 홈·지출 입력으로 바꿀 수 있음
                .environment(\.colorScheme, .dark)
                .foregroundStyle(Color(red: 0.93, green: 0.94, blue: 0.97))
                .fontDesign(.rounded)
                .containerBackground(for: .widget) {
                    Color(red: 0.10, green: 0.13, blue: 0.19)
                }
        }
        .configurationDisplayName("Alfred")
        .description("D-day · 하루 용돈 · 금연/금주")
        .supportedFamilies([.systemSmall, .systemMedium, .systemLarge, .systemExtraLarge, .accessoryCircular, .accessoryRectangular, .accessoryInline])
    }
}
