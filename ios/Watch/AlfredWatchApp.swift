import SwiftUI
import WidgetKit

/// 애플워치: 오늘 4가지(눌러서 체크) · 하루 용돈 · 금연/금주·D-day
@main
struct AlfredWatchApp: App {
    @StateObject private var outbox = Outbox.shared

    var body: some Scene {
        WindowGroup {
            WatchRoot().environmentObject(outbox)
        }
    }
}

struct WatchRoot: View {
    @EnvironmentObject var outbox: Outbox
    @Environment(\.scenePhase) private var phase
    @State private var home: HomeData?
    @State private var offline = false
    @State private var page = UserDefaults.standard.integer(forKey: "page")   // 테스트용: -page 1 로 시작 페이지

    var body: some View {
        TabView(selection: $page) {
            scorePage.tag(0)
            WatchBjj(home: home, reload: load).tag(1)
            checkPage.tag(2)
            infoPage.tag(3)
        }
        .tabViewStyle(.verticalPage)
        .task { await load() }
        .onChange(of: phase) { _, p in if p == .active { AppLog.info("app_open"); Task { await load() } } }
    }

    func load() async {
        await outbox.flush()
        if let r = try? await Api.home() { home = r.data; offline = r.fromCache }
        else { offline = true }
        WidgetCenter.shared.reloadAllTimelines()
    }

    func save(_ patch: [String: JSONValue]) async {
        guard let hb = home?.habits else { return }
        await outbox.saveHabit(day: max(hb.day, todayString()), patch: patch)
        await load()
    }

    // 1) 오늘: 날짜 · 하루 4가지 (둥근 네모, 누르면 체크)
    var scorePage: some View {
        VStack(spacing: 6) {
            if let h = home, let hb = h.habits {
                HStack(spacing: 6) {
                    WatchMark(dot: offline || !outbox.pending.isEmpty ? .orange : .green)
                    Text(Fmt.shortDate(h.today)).font(.headline)
                    Spacer()
                }
                LazyVGrid(columns: Array(repeating: GridItem(.flexible(), spacing: 5), count: 2), spacing: 5) {
                    ForEach(HabitItem.allCases) { i in
                        let on = i.value(hb.items) == true
                        Button { Task { await tap(i, hb) } } label: {
                            Text(i.icon).font(.system(size: 26))
                                .grayscale(on ? 0 : 1).opacity(on ? 1 : 0.4)
                                .frame(maxWidth: .infinity).frame(height: 56)
                                .background(on ? Color.white.opacity(0.22) : Color.white.opacity(0.06), in: RoundedRectangle(cornerRadius: 10, style: .continuous))
                                .overlay(RoundedRectangle(cornerRadius: 10, style: .continuous).stroke(on ? Color.white.opacity(0.8) : .clear, lineWidth: 1))
                        }
                        .buttonStyle(.plain)
                    }
                }
            } else {
                WatchMark(size: 40, dot: nil)
                ProgressView()
            }
        }
    }

    func tap(_ i: HabitItem, _ hb: HomeData.Habits) async {
        switch i {
        case .smoke: await save(["no_smoke": .bool(hb.items.smoke == false)])
        // 금주는 주 1회까지 마셔도 불이 켜져 있으므로, 불이 아니라 '오늘 마셨다고 적었는지'로 되돌린다 (폰 홈과 같은 규칙)
        case .drink: await save(["no_drink": .bool(hb.drank ?? (hb.items.drink == false))])
        case .bjj:
            // 메모·스파링을 적어 둔 날은 지우거나 덮어쓰지 않음 (주짓수 페이지에서 고치기)
            let day = await BjjDay.fetch(hb.day)
            if day?.detail == true { return }
            if hb.items.bjj == true && day == nil && outbox.pending.isEmpty { await load(); return }
            await outbox.save(kind: "bjj_session", id: "att-\(hb.day)", data: BjjDay.data(hb.day, took: true, rounds: 0, memo: ""), deleted: hb.items.bjj == true)
            await load()
        default: break
        }
    }

    // 2) 하루 용돈 · 이번 주
    var checkPage: some View {
        VStack(alignment: .leading, spacing: 4) {
            if let b = home?.wallet?.budget {
                Text("하루 용돈").font(.caption).foregroundStyle(.secondary)
                Text(Fmt.yen(b.daily - b.spend)).font(.system(size: 34, weight: .heavy, design: .rounded)).oneLine(0.4)
                    .foregroundStyle(b.daily - b.spend < 0 ? .red : .white)
                if let w = home?.wallet?.week {
                    Text("이번 주 \(Fmt.yen(w.budget - w.spend))").font(.footnote.bold()).foregroundStyle(.secondary)
                }
            } else { Text("¥ —").font(.title) }
        }
        .frame(maxWidth: .infinity, alignment: .leading)
    }

    // 3) D-day · 금연 · 금주
    var infoPage: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 6) {
                if let h = home {
                    if let s = h.habits?.smokeDays { row("🚭 금연", "\(s)일째") }
                    if let s = h.habits?.drinkDays {
                        let w = h.habits?.drinkLimit.map { " · 이번 주 \(h.habits?.drinkWeek ?? 0)/\($0)" } ?? ""
                        row("🍺 금주", "\(s)일째\(w)")
                    }
                    ForEach(h.ddays.prefix(4)) { d in row(d.title, d.dday) }
                }
            }
            .frame(maxWidth: .infinity, alignment: .leading)
        }
    }

    func row(_ t: String, _ v: String) -> some View {
        HStack { Text(t).font(.footnote).lineLimit(1); Spacer(); Text(v).font(.headline) }
    }
}

/// 워치용 AL 표시 (남색 동그라미 · 흰 AL)
struct WatchMark: View {
    var size: CGFloat = 22
    var dot: Color?
    var body: some View {
        ZStack {
            Circle().fill(Color(red: 0.12, green: 0.17, blue: 0.26))
            Circle().stroke(.white.opacity(0.9), lineWidth: max(0.8, size * 0.04)).padding(size * 0.12)
            Text("AL").font(.custom("AvenirNext-DemiBold", size: size * 0.32)).foregroundStyle(.white)
        }
        .frame(width: size, height: size)
        .overlay(alignment: .topTrailing) { if let dot { Circle().fill(dot).frame(width: size * 0.3, height: size * 0.3) } }
    }
}


/// 그날 주짓수 기록 (맥에서): 몇 번째 · 수업 · 스파링 · 메모
struct BjjDay: Decodable {
    var nth: Int?; var tookClass: Bool?; var rounds: Int?; var memo: String?; var detail: Bool?; var classes: Int; var sparringRounds: Int
    static func fetch(_ day: String) async -> BjjDay? {
        guard let (d, r) = try? await URLSession.shared.data(for: Api.request("/api/bjj/counts?id=att-\(day)", timeout: 4)),
              (r as? HTTPURLResponse)?.statusCode == 200, let c = try? JSONDecoder().decode(BjjDay.self, from: d), c.nth != nil else { return nil }
        return c
    }
    static func data(_ day: String, took: Bool, rounds: Int, memo: String) -> [String: JSONValue] {
        ["session_date": .string(day), "class_type": .string(took ? "GI" : "OPEN_MAT"), "took_class": .bool(took), "duration_min": 90, "techniques": .null,
         "sparring_rounds": .number(Double(rounds)), "sparring_note": .null, "memo": memo.isEmpty ? .null : .string(memo)]
    }
}

/// 워치 주짓수: 이번 주 자세 3개 · 오늘 수업 들었는지 · 스파링 몇 번 · 메모(받아쓰기) → 저장하면 몇 번째
struct WatchBjj: View {
    let home: HomeData?
    let reload: () async -> Void
    @EnvironmentObject var outbox: Outbox
    @State private var took = true
    @State private var rounds = 0
    @State private var memo = ""
    @State private var result: String?
    @State private var loadedDay = ""

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 6) {
                if let w = home?.bjj.week {
                    Text("🥋 \(w.focus?.title ?? "이번 주 자세 없음")").font(.headline).lineLimit(2)
                    ForEach(Array((w.focus?.moves ?? []).enumerated()), id: \.offset) { i, m in
                        Text("\(["①", "②", "③", "④", "⑤"][min(i, 4)]) \(m)").font(.footnote).foregroundStyle(.secondary)
                    }
                    Text(w.days.map { $0.went ? "●" : "○" }.joined() + "  \(w.count)/3").font(.caption2.monospaced()).foregroundStyle(.secondary)
                    Divider()
                    Toggle("수업 들었어요", isOn: $took)
                    HStack(spacing: 6) {
                        Button { rounds = max(0, rounds - 1) } label: { Image(systemName: "minus") }.frame(width: 40)
                        Text("🤼 \(rounds)번").font(.headline.monospacedDigit()).frame(maxWidth: .infinity)
                        Button { rounds = min(30, rounds + 1) } label: { Image(systemName: "plus") }.frame(width: 40)
                    }
                    Text("스파링").font(.caption2).foregroundStyle(.secondary).frame(maxWidth: .infinity)
                    TextField("메모", text: $memo).limit($memo, Limit.long)
                    Button { Task { await save() } } label: { Text("저장").frame(maxWidth: .infinity) }
                        .buttonStyle(.borderedProminent).tint(.orange)
                    if let result { Text(result).font(.footnote).foregroundStyle(.green) }
                } else {
                    ProgressView()
                }
            }
        }
        .task(id: home?.habits?.day) { await fill() }
    }

    var day: String { home?.habits?.day ?? todayString() }

    /// 오늘 이미 적은 게 있으면 불러오기
    func fill() async {
        guard loadedDay != day else { return }
        loadedDay = day
        if let d = await BjjDay.fetch(day) {
            took = d.tookClass ?? true; rounds = d.rounds ?? 0; memo = d.memo ?? ""
        }
    }

    func save() async {
        await outbox.save(kind: "bjj_session", id: "att-\(day)", data: BjjDay.data(day, took: took, rounds: rounds, memo: memo))
        if outbox.pending.isEmpty, let d = await BjjDay.fetch(day), let n = d.nth {
            result = "\(n)번째 수련" + (rounds > 0 ? " · 스파링 누적 \(d.sparringRounds)번" : "")
        } else {
            result = "저장했어요 (맥에 연결되면 보내요)"
        }
        await reload()
    }
}
