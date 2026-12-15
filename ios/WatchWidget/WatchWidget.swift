import SwiftUI
import WidgetKit

/// 워치 페이스 컴플리케이션: 하루 용돈 · 금연/금주 며칠째
struct WEntry: TimelineEntry { let date: Date; let home: HomeData? }

struct WProvider: TimelineProvider {
    func placeholder(in context: Context) -> WEntry { WEntry(date: Date(), home: nil) }
    func getSnapshot(in context: Context, completion: @escaping (WEntry) -> Void) { Task { completion(await fetch()) } }
    func getTimeline(in context: Context, completion: @escaping (Timeline<WEntry>) -> Void) {
        Task { completion(Timeline(entries: [await fetch()], policy: .after(Date().addingTimeInterval(30 * 60)))) }
    }
    func fetch() async -> WEntry { WEntry(date: Date(), home: (try? await Api.home())?.data) }
}

struct WView: View {
    @Environment(\.widgetFamily) var family
    let e: WEntry

    var body: some View {
        let hb = e.home?.habits
        let b = e.home?.wallet?.budget
        switch family {
        case .accessoryCircular:
            VStack(spacing: 0) {
                Text("🚭").font(.system(size: 12))
                Text(hb?.smokeDays.map { "\($0)" } ?? "-").font(.title3.bold())
            }
        case .accessoryCorner:
            Text(b.map { Fmt.yen($0.daily - $0.spend) } ?? "¥-").widgetLabel { Text("하루 용돈") }
        case .accessoryInline:
            Text([hb?.smokeDays.map { "🚭\($0)" }, hb?.drinkDays.map { "🍺\($0)" }, b.map { Fmt.yen($0.daily - $0.spend) }].compactMap { $0 }.joined(separator: " · "))
        default:
            VStack(alignment: .leading, spacing: 1) {
                Text("하루 용돈").font(.caption2).opacity(0.8)
                Text(b.map { Fmt.yen($0.daily - $0.spend) } ?? "¥-").font(.headline)
                Text([hb?.smokeDays.map { "🚭\($0)일" }, hb?.drinkDays.map { "🍺\($0)일" }].compactMap { $0 }.joined(separator: " · ")).font(.caption2)
            }
        }
    }
}

@main
struct AlfredWatchWidget: Widget {
    var body: some WidgetConfiguration {
        StaticConfiguration(kind: "AlfredWatchWidget", provider: WProvider()) { e in
            WView(e: e).containerBackground(for: .widget) { Color.clear }
        }
        .configurationDisplayName("Alfred")
        .description("하루 용돈 · 금연/금주")
        .supportedFamilies([.accessoryCircular, .accessoryRectangular, .accessoryCorner, .accessoryInline])
    }
}
