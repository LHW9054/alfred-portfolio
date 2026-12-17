import SwiftUI
import WidgetKit

/// 맥 바탕화면 위젯: 날짜·D-day · 하루 6가지 · 하루 용돈 (이 맥의 서버에서 30분마다)
struct MEntry: TimelineEntry { let date: Date; let home: HomeData? }

struct MProvider: TimelineProvider {
    func placeholder(in context: Context) -> MEntry { MEntry(date: Date(), home: nil) }
    func getSnapshot(in context: Context, completion: @escaping (MEntry) -> Void) { Task { completion(await fetch()) } }
    func getTimeline(in context: Context, completion: @escaping (Timeline<MEntry>) -> Void) {
        Task { completion(Timeline(entries: [await fetch()], policy: .after(Date().addingTimeInterval(30 * 60)))) }
    }
    func fetch() async -> MEntry { MEntry(date: Date(), home: (try? await Api.home())?.data) }
}

struct MView: View {
    @Environment(\.widgetFamily) var family
    /// 바탕화면에 놓으면(앱 밖) macOS 가 색을 빼고 반투명(vibrant)으로 그림 → 남색 글자가 어두운 배경에서 안 보였음 (후기 12/1)
    @Environment(\.widgetRenderingMode) var mode
    let e: MEntry
    var vib: Bool { mode == .vibrant }
    var ink: Color { vib ? .primary : Palette.navy }
    var sub: Color { vib ? .primary.opacity(0.75) : .secondary }
    var chip: Color { vib ? .primary.opacity(0.12) : .white.opacity(0.7) }

    var body: some View {
        content.foregroundStyle(ink)
    }

    @ViewBuilder var content: some View {
        if let h = e.home {
            switch family {
            case .systemSmall: small(h)
            case .systemMedium: medium(h)
            default: large(h)
            }
        } else {
            VStack(spacing: 6) {
                mark(30)
                Text("서버가 꺼져 있어요").font(.callout).foregroundStyle(sub)
            }
        }
    }

    func mark(_ s: CGFloat) -> some View {
        ZStack {
            Circle().fill(vib ? Color.primary.opacity(0.85) : Palette.navy)
            Circle().stroke(.white.opacity(0.9), lineWidth: 1).padding(s * 0.12)
            Text("AL").font(.custom("AvenirNext-DemiBold", size: s * 0.32)).foregroundStyle(vib ? Color.black : .white)
        }.frame(width: s, height: s)
    }

    func dateText(_ h: HomeData) -> String {
        let f = DateFormatter(); f.dateFormat = "yyyy-MM-dd"; f.timeZone = TimeZone(identifier: "Asia/Tokyo")
        guard let d = f.date(from: h.today) else { return h.today }
        let o = DateFormatter(); o.locale = Lang.locale; o.timeZone = TimeZone(identifier: "Asia/Tokyo"); o.dateFormat = "M월 d일 EEEE"
        return o.string(from: d)
    }

    func remain(_ h: HomeData) -> String { h.wallet?.budget.map { Fmt.yen($0.daily - $0.spend) } ?? "¥ —" }

    func small(_ h: HomeData) -> some View {
        VStack(alignment: .leading, spacing: 4) {
            Text(dateText(h)).font(.subheadline.weight(.semibold)).foregroundStyle(sub)
            if let d = h.ddays.first {
                Text(d.dday).font(.system(size: 32, weight: .heavy, design: .rounded))
                Text(d.repeat_type == "PAY15" ? "💴 월급날" : d.title).font(.callout.weight(.medium)).lineLimit(1)
            }
            Spacer(minLength: 0)
            Text(remain(h)).font(.title3.bold().monospacedDigit())
        }
        .frame(maxWidth: .infinity, alignment: .leading)
    }

    func medium(_ h: HomeData) -> some View {
        HStack(alignment: .top, spacing: 14) {
            VStack(alignment: .leading, spacing: 4) {
                Text(dateText(h)).font(.title3.bold())
                ForEach(h.ddays.prefix(3)) { d in
                    HStack { Text(d.dday).font(.headline.weight(.heavy).monospacedDigit()).frame(minWidth: 56, alignment: .leading); Text(d.repeat_type == "PAY15" ? "💴 월급날" : d.title).font(.callout.weight(.medium)).lineLimit(1) }
                }
                Spacer(minLength: 0)
            }
            .frame(maxWidth: .infinity, alignment: .leading)
            VStack(alignment: .leading, spacing: 6) {
                Text("하루 용돈").font(.caption.weight(.semibold)).foregroundStyle(sub)
                Text(remain(h)).font(.title2.bold().monospacedDigit())
                if let hb = h.habits { strip(hb, 15) }
            }
            .frame(width: 140, alignment: .leading)
        }
    }

    func large(_ h: HomeData) -> some View {
        VStack(alignment: .leading, spacing: 10) {
            HStack { Text(dateText(h)).font(.title3.bold()); Spacer(); mark(26) }
            HStack(spacing: 8) {
                ForEach(h.ddays.prefix(3)) { d in
                    VStack(alignment: .leading, spacing: 0) {
                        Text(d.repeat_type == "PAY15" ? "💴 월급날" : d.title).font(.caption.weight(.medium)).lineLimit(1).foregroundStyle(sub)
                        Text(d.dday).font(.title3.bold().monospacedDigit())
                    }
                    .padding(8).frame(maxWidth: .infinity, alignment: .leading)
                    .background(chip, in: RoundedRectangle(cornerRadius: 10))
                }
            }
            if let hb = h.habits {
                let tiles: [(String, String, Bool?)] = [
                    ("💴", remain(h), nil), ("🥋", h.bjj.week?.focus?.title ?? "—", hb.items.bjj),
                    ("🚭", hb.smokeDays.map { "D+\($0)" } ?? "—", hb.items.smoke != false), ("🍺", hb.drinkDays.map { "D+\($0)" } ?? "—", hb.items.drink != false),
                ]
                LazyVGrid(columns: [GridItem(.flexible()), GridItem(.flexible())], spacing: 6) {
                    ForEach(tiles.indices, id: \.self) { i in
                        let t = tiles[i]
                        HStack(spacing: 6) {
                            Text(t.0).grayscale(t.2 == false ? 1 : 0)
                            Text(t.1).font(.callout.weight(.semibold)).lineLimit(1).minimumScaleFactor(0.7)
                            Spacer(minLength: 0)
                            if vib, let done = t.2 { Image(systemName: done ? "checkmark.circle.fill" : "circle").font(.callout) }
                        }
                        .padding(8)
                        .background(vib ? Color.primary.opacity(t.2 == true ? 0.22 : 0.1)
                                        : t.2 == true ? Color(red: 1, green: 0.88, blue: 0.7) : t.2 == false ? Palette.navy.opacity(0.85) : Color.white,
                                    in: RoundedRectangle(cornerRadius: 10))
                        .foregroundStyle(vib ? Color.primary : t.2 == false ? Color.white.opacity(0.85) : Palette.navy)
                    }
                }
            }
            Spacer(minLength: 0)
        }
    }

    func strip(_ hb: HomeData.Habits, _ size: CGFloat) -> some View {
        HStack(spacing: 3) {
            ForEach(HabitItem.allCases) { i in
                let on = i.value(hb.items) == true
                Text(i.icon).font(.system(size: size)).grayscale(on ? 0 : 1).opacity(on ? 1 : (vib ? 0.3 : 0.4))
            }
        }
    }
}

@main
struct AlfredMacWidget: Widget {
    var body: some WidgetConfiguration {
        StaticConfiguration(kind: "AlfredMacWidget", provider: MProvider()) { e in
            MView(e: e)
                .containerBackground(for: .widget) { Palette.bg }
        }
        .configurationDisplayName("Alfred")
        .description("날짜 · D-day · 하루 6가지 · 하루 용돈")
        .supportedFamilies([.systemSmall, .systemMedium, .systemLarge])
    }
}
