import SwiftUI
import WidgetKit

/// 홈: 타일형 (12/7 후기 'B안' · 그라데이션·그림자 없이 한 가지 색)
///  프로필(테두리 색 = 맥에 올라갔는지) · 날짜와 D-day(세로로) · 하루 용돈 · 운동[주짓수|몸무게] · [금연][금주]
///  한 화면에 다 들어옴(스크롤 없음): 남는 높이는 D-day 칸이 씀. 칸을 누르면 바로 기록
///  맨 아래 얇은 두 칸은 수면·공부 (누르면 더보기 안의 그 화면)
struct HomeView: View {
    @EnvironmentObject var outbox: Outbox
    @Environment(\.scenePhase) private var phase
    @ObservedObject var router = AppRouter.shared
    @ObservedObject var status = SyncStatus.shared
    @State private var home: HomeData?
    @State private var base: HomeData?          // 맥에서 받은 그대로 (안 올라간 기록은 매번 여기에 다시 겹침 → 두 번 세지 않게)
    @State private var noData = false
    @State private var showSync = false
    @State private var showDday = false
    @State private var ask: HabitItem?          // 금연·금주 실패 확인
    @State private var bump = 0                 // 눌렀을 때 진동·반응

    var body: some View {
        Group {
            VStack(alignment: .leading, spacing: 10) {
                header
                if let h = home {
                    dayCard(h)
                    grid(h).fixedSize(horizontal: false, vertical: true)   // 숫자가 눌려 작아지지 않게. 줄어드는 건 D-day 칸
                } else if noData {
                    emptyCard
                } else {
                    HomeSkeleton()   // 불러오는 동안 빈 틀 (후기 11/27)
                }
            }
            .padding(.horizontal, 16).padding(.top, 2).padding(.bottom, 12)
            .frame(maxWidth: .infinity)
            .frame(maxHeight: .infinity, alignment: .top)
            .background(AlfredBackground())
            .onChange(of: router.page) { _, p in if p == .home { Task { await load() } } }   // 당겨서 새로고침 대신
            .sensoryFeedback(.impact(weight: .medium), trigger: bump)
            .sheet(item: $router.sheet) { k in
                QuickEntry(kind: k, latestKg: home?.body.latest, habits: home?.habits, home: home, day: router.entryDay) { Task { await load() } }
            }
            .sheet(isPresented: $showSync, onDismiss: { Task { await load() } }) { SyncSheet() }
            .sheet(isPresented: $showDday, onDismiss: { Task { await load() } }) { DdayView(ddays: home?.ddays ?? []) }
            .alert(ask == .smoke ? L("오늘 담배 피웠어요?") : L("오늘 술 마셨어요?"), isPresented: Binding(get: { ask != nil }, set: { if !$0 { ask = nil } })) {
                if let a = ask, let hb = home?.habits {
                    if failed(a, hb) {
                        Button(L("되돌리기")) { Task { await setFail(a, false) } }
                    } else {
                        Button(a == .smoke ? L("네, 피웠어요") : L("네, 마셨어요"), role: .destructive) { Task { await setFail(a, true) } }
                    }
                    // 어젯밤 답을 잘못 눌렀을 때 고치는 길 (예전엔 칸을 길게 눌러야 나왔음)
                    Button(L("어젯밤 기록 고치기")) { router.sheet = .night }
                    Button(L("취소"), role: .cancel) {}
                }
            } message: {
                if let a = ask, let hb = home?.habits, failed(a, hb) { Text(L("다시 성공으로 돌릴까요?")) }
                else if ask == .drink, let hb = home?.habits, let lim = hb.drinkLimit, lim > 0 { Text("\(L("한 주에")) \(lim)\(L("번까지는 괜찮아요. 이번 주")) \(hb.drinkWeek ?? 0)/\(lim)") }
            }
            .onChange(of: router.closeAll) { _, _ in showSync = false; showDday = false; ask = nil }
            .task { await load() }
            // 알림 버튼으로 밖에서 기록하고 돌아오면 바로 다시 그림
            .onChange(of: phase) { _, p in if p == .active { Task { await load() } } }
            .onChange(of: outbox.pending.map(\.uid)) { _, ids in
                if let b = base { home = applyPending(b) }
                if ids.isEmpty { Task { await load() } }   // 뒤에서 다 올라갔으면 맥 값으로 다시
            }
        }
    }

    // ───── 데이터 ─────
    func load() async {
        // 맥을 찾는 동안(몇 초) 빈 화면 대신 마지막으로 받은 값을 먼저
        if home == nil, let d = try? Data(contentsOf: Api.cacheFile), let h = try? JSONDecoder().decode(HomeData.self, from: d) { base = h.rolled(); home = applyPending(h.rolled()) }
        _ = await Api.ready()
        await outbox.flush()
        do {
            let r = try await Api.home()
            base = r.data
            home = applyPending(r.data)
            noData = false
            status.reachable = !r.fromCache
            if !r.fromCache { WidgetCenter.shared.reloadAllTimelines() }
        } catch {
            status.reachable = false
            noData = home == nil
        }
    }

    /// 맥에 아직 안 올라간 오늘 기록을 화면에 먼저 반영 (밖에서 눌러도 바로 바뀌어 보이게)
    func applyPending(_ data: HomeData) -> HomeData {
        var h = data
        // 안 올라간 몸무게 (맥에 있는 것보다 새 날짜면)
        for p in outbox.pending where p.kind == "body_weight" && !p.deleted {
            guard case .string(let d) = p.data["record_date"], case .number(let kg) = p.data["kg"], d >= (h.body.latestDate ?? "") else { continue }
            if let was = h.body.latest, let wd = h.body.latestDate { h.body.dayDiff = d == wd ? h.body.dayDiff.map { $0 + kg - was } : kg - was }
            h.body.latest = kg; h.body.latestDate = d
        }
        guard var hb = h.habits else { return h }
        func onDay(_ c: Outbox.Change, _ key: String) -> Bool { if case .string(let d) = c.data[key] { return d == hb.day } else { return false } }
        if let p = outbox.pending.last(where: { $0.kind == "habit_day" && $0.id == hb.day })?.data {
            // 실패로 적었으면 맥에 올라가기 전이라도 바로 D+0 으로
            if case .bool(let v) = p["no_smoke"] { hb.items.smoke = v; hb.record?.no_smoke = v; if !v, hb.smokeDays != nil { hb.smokeDays = 0 } }
            if case .bool(let v) = p["no_drink"] {
                // 금주는 주 1회까지 괜찮음: 마셨다고 적어도 이번 주 횟수가 넘지 않으면 불은 켜 둠
                let was = hb.drank == true
                let week = (hb.drinkWeek ?? 0) + (v ? (was ? -1 : 0) : (was ? 0 : 1))
                hb.drank = !v; hb.drinkWeek = max(0, week)
                hb.items.drink = v || week <= (hb.drinkLimit ?? 0)
                hb.record?.no_drink = v
                if !v { hb.drinkDays = hb.drinkDays == nil ? nil : 0; hb.lastDrink = hb.day }
            }
        }
        if let a = outbox.pending.last(where: { $0.kind == "bjj_session" && $0.id == "att-\(hb.day)" }) { hb.items.bjj = !a.deleted }
        if outbox.pending.contains(where: { $0.kind == "bjj_session" && !$0.deleted && onDay($0, "session_date") }) { hb.items.bjj = true }
        if let w = h.bjj.week, let p = outbox.pending.last(where: { $0.kind == "bjj_week" && $0.id == w.start }), case .string(let t) = p.data["title"] {
            var m: String? = nil; if case .string(let v) = p.data["memo"] { m = v }
            h.bjj.week?.focus = .init(id: w.start, title: t, memo: m, done: nil)
        }
        h.habits = hb
        // 안 올라간 지출도 '하루 용돈'에 바로 (12/7 점검: 밖에서 적으면 지갑만 줄고 홈 숫자는 그대로였음)
        let cw = JCache.cached("/api/wallet") ?? [:], pm = PendingMoney(outbox.pending, cw), spent = pm.spendToday
        if spent != 0 { h.wallet?.budget?.spend += spent; h.wallet?.week?.spend += spent }
        return h
    }

    /// 오늘 '못 지켰다'고 적었는지 (금주는 주 1회 안이면 불은 켜져 있어도 마신 걸로 봄)
    func failed(_ i: HabitItem, _ hb: HomeData.Habits) -> Bool {
        i == .drink ? (hb.drank ?? (hb.items.drink == false)) : i.value(hb.items) == false
    }

    /// 금주 칸 아래 작은 글씨: 최근 마신 날 · 이번 주 횟수
    func drinkSub(_ hb: HomeData.Habits?) -> String {
        guard let hb else { return "" }
        var parts: [String] = []
        if let d = hb.lastDrink { parts.append("\(L("최근")) \(Fmt.shortDate(d))") }
        if let lim = hb.drinkLimit, lim > 0 { parts.append("\(L("이번 주")) \(hb.drinkWeek ?? 0)/\(lim)") }
        return parts.joined(separator: " · ")
    }

    func setFail(_ i: HabitItem, _ failed: Bool) async {
        guard let hb = home?.habits else { return }
        bump += 1
        await outbox.saveHabit(day: max(hb.day, todayString()), patch: [i == .smoke ? "no_smoke" : "no_drink": .bool(!failed)])
        await load()
    }

    // ───── 맨 위: 프로필(상태) · 한/日 ─────
    /// 태어난 날부터 오늘까지 (작게): D+10,000 (만 27세)
    func birthText(_ b: String) -> some View {
        let p = b.prefix(10).split(separator: "-").compactMap { Int($0) }
        var age = 0, days = 0
        if p.count == 3, let born = Calendar.current.date(from: DateComponents(year: p[0], month: p[1], day: p[2])) {
            let cal = Calendar.current
            let t = cal.dateComponents([.year, .month, .day], from: Date())
            age = (t.year ?? 0) - p[0] - (((t.month ?? 0), (t.day ?? 0)) < (p[1], p[2]) ? 1 : 0)
            days = (cal.dateComponents([.day], from: cal.startOfDay(for: born), to: cal.startOfDay(for: Date())).day ?? 0) + 1   // 태어난 날 = D+1
        }
        let f = NumberFormatter(); f.numberStyle = .decimal
        return Text("D+\(f.string(from: NSNumber(value: days)) ?? "\(days)") (만 \(age)세)")
            .font(.caption2.weight(.semibold)).monospacedDigit().foregroundStyle(Palette.ink.opacity(0.55)).padding(.leading, 4)
    }

    var header: some View {
        HStack {
            Button { showSync = true } label: { ProfileMark(size: 44, ring: status.color(outbox)) }
                .buttonStyle(PressStyle())
            if let b = home?.body.birth, b.count >= 10 { birthText(b) }
            Spacer()
        }
    }

    // ───── 날짜 · D-day (고정한 것 먼저, 세로로. 화면 높이에 들어가는 만큼 최대 5개) ─────
    func dayCard(_ h: HomeData) -> some View {
        Button { bump += 1; showDday = true } label: {
            VStack(alignment: .leading, spacing: 12) {
                HStack(alignment: .firstTextBaseline) {
                    Text(Self.longDate(h.today)).font(.system(size: 24, weight: .bold, design: .rounded)).oneLine(0.6).layoutPriority(1)
                    Spacer()
                    Text("\(L("올해 남은 날")) \(h.body.yearDaysLeft)\(L("일"))").font(.caption.weight(.semibold)).foregroundStyle(.secondary).oneLine(0.7)
                }
                let top = Self.topDdays(h.ddays)
                ViewThatFits(in: .vertical) {
                    ForEach(Array((1...max(1, top.count)).reversed()), id: \.self) { n in ddayRows(Array(top.prefix(n))) }
                }
                .frame(maxHeight: .infinity, alignment: .top)
            }
            .foregroundStyle(Palette.ink)
            .padding(16)
            .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .topLeading)
            .background(Palette.card, in: RoundedRectangle(cornerRadius: 20, style: .continuous))
        }
        .buttonStyle(PressStyle())
    }

    func ddayRows(_ list: [HomeData.DDay]) -> some View {
        VStack(spacing: 0) {
            ForEach(list) { d in
                HStack(spacing: 8) {
                    Text(d.repeat_type == "PAY15" ? L("월급날") : d.shownTitle).font(.system(size: 16, weight: .medium, design: .rounded)).lineLimit(1)
                    Spacer(minLength: 4)
                    Text(Fmt.shortDate(d.next_date)).font(.caption).monospacedDigit().foregroundStyle(.secondary).fixedSize()
                    Text(d.dday).font(.system(size: 21, weight: .bold, design: .rounded)).monospacedDigit().fixedSize().frame(minWidth: 74, alignment: .trailing)
                }
                .frame(minHeight: 32, maxHeight: 54)
            }
        }
    }

    static func topDdays(_ list: [HomeData.DDay]) -> [HomeData.DDay] {
        Array((list.filter { $0.pinned == true } + list.filter { $0.pinned != true }).prefix(5))
    }

    static func longDate(_ s: String) -> String {
        let f = DateFormatter(); f.dateFormat = "yyyy-MM-dd"; f.timeZone = TimeZone(identifier: "Asia/Tokyo")
        guard let d = f.date(from: s) else { return s }
        let o = DateFormatter(); o.locale = Lang.locale; o.timeZone = TimeZone(identifier: "Asia/Tokyo")
        o.dateFormat = L("M월 d일 EEEE")
        return o.string(from: d)
    }

    // ───── 타일 ─────
    static let red = Color(red: 0.94, green: 0.5, blue: 0.53)

    func grid(_ h: HomeData) -> some View {
        let hb = h.habits
        return VStack(spacing: 10) {
            moneyTile(h)
            sportCard(h)
            // 금연·금주: 평소엔 켜져 있고, 실패했을 때 눌러서 확인 → 꺼짐
            pair {
                tile("nosign", L("금연"), hb?.smokeDays.map { "D+\($0)" } ?? "—", sub: "", lit: hb != nil && hb?.items.smoke != false) { ask = .smoke }
                tile("wineglass", L("금주"), hb?.drinkDays.map { "D+\($0)" } ?? "—", sub: drinkSub(hb), lit: hb != nil && hb?.items.drink != false) { ask = .drink }
            }
            pair {
                slim("bed.double", L("수면"), hb?.sleepHours.map { String(format: "%.1fh", $0) } ?? "—", lit: hb?.items.sleep == true) { router.more("/today.html") }
                slim("book", L("공부"), h.study?.todayMinutes.map { "\($0)\(L("분"))" } ?? "—", lit: hb?.items.study == true) { router.more("/study.html") }
            }
        }
    }

    /// 운동: 주짓수와 몸무게를 한 칸에 (왼쪽·오른쪽을 누르면 각각 기록)
    func sportCard(_ h: HomeData) -> some View {
        HStack(spacing: 0) {
            tile("figure.martial.arts", L("주짓수"), h.bjj.week?.focus?.title ?? L("자세 정하기"),
                 sub: h.bjj.week.map { w in w.days.map { $0.went ? "●" : "○" }.joined() } ?? "",
                 note: (h.bjj.week?.focus?.moves ?? []).joined(separator: " · "), lit: h.habits?.items.bjj == true, small: true, corner: 0) { router.sheet = h.bjj.week?.focus == nil ? .bjjWeek : .bjj }
            Rectangle().fill(Palette.ink.opacity(0.12)).frame(width: 1).padding(.vertical, 14).background(Palette.card)
            tile("scalemass", L("몸무게"), h.body.latest.map { String(format: "%.1fkg", $0) } ?? "—",
                 sub: h.body.latestDate.map { $0 == h.today ? (h.body.dayDiff.map { "\(L("어제보다")) \(Fmt.kg($0))" } ?? L("오늘")) : Fmt.shortDate($0) } ?? "",
                 lit: false, corner: 0) { router.sheet = .weight }
        }
        .fixedSize(horizontal: false, vertical: true)
        .clipShape(RoundedRectangle(cornerRadius: 20, style: .continuous))
    }

    /// 두 칸 높이를 같게
    func pair<C: View>(@ViewBuilder _ c: () -> C) -> some View { HStack(spacing: 10) { c() }.fixedSize(horizontal: false, vertical: true) }

    /// 하루 용돈 → 누르면 지출 입력
    func moneyTile(_ h: HomeData) -> some View {
        let b = h.wallet?.budget, left = b.map { $0.daily - $0.spend }
        return Button { bump += 1; router.sheet = .spend } label: {
            VStack(alignment: .leading, spacing: 4) {
                HStack {
                    Text(L("하루 용돈")).font(.subheadline.weight(.semibold)).foregroundStyle(.secondary)
                    Spacer()
                    Image(systemName: "plus").font(.headline).foregroundStyle(.secondary)
                }
                Text(left.map { Fmt.yen($0) } ?? "¥ —").font(.system(size: 38, weight: .bold, design: .rounded)).monospacedDigit().oneLine(0.5)
                    .foregroundStyle((left ?? 0) < 0 ? Self.red : Palette.ink)
                HStack {
                    if let b { Text("\(L("오늘 쓴 돈")) \(Fmt.yen(b.spend))").oneLine(0.7) }
                    Spacer()
                    if let w = h.wallet?.week { Text("\(L("이번 주")) \(Fmt.yen(w.budget - w.spend))").oneLine(0.7) }
                }
                .font(.caption.weight(.semibold)).monospacedDigit().foregroundStyle(.secondary)
            }
            .foregroundStyle(Palette.ink)
            .padding(16).frame(maxWidth: .infinity, alignment: .leading)
            .background(Palette.card, in: RoundedRectangle(cornerRadius: 20, style: .continuous))
        }
        .buttonStyle(PressStyle())
        .accessibilityHint(L("지출 기록"))
    }

    func tile(_ icon: String, _ title: String, _ value: String, sub: String, note: String = "", lit: Bool, small: Bool = false, corner: CGFloat = 20, action: @escaping () -> Void) -> some View {
        let ink = lit ? Palette.onLit : Palette.ink, soft = ink.opacity(lit ? 0.75 : 0.6)
        return Button { bump += 1; action() } label: {
            VStack(alignment: .leading, spacing: 4) {
                HStack(spacing: 6) {
                    Image(systemName: icon).font(.system(size: 17, weight: .medium)).frame(width: 22, alignment: .leading)
                    Text(title).font(.caption.weight(.semibold)).oneLine(0.8)
                    Spacer(minLength: 0)
                }
                .foregroundStyle(soft)
                Spacer(minLength: 6)
                Text(value)
                    .font(.system(size: small ? 16 : 23, weight: .bold, design: .rounded)).monospacedDigit()
                    .lineLimit(small ? 2 : 1).minimumScaleFactor(small ? 0.8 : 0.5).multilineTextAlignment(.leading)
                if !note.isEmpty { Text(note).font(.caption2).lineLimit(2).multilineTextAlignment(.leading).foregroundStyle(soft).fixedSize(horizontal: false, vertical: true) }
                if !sub.isEmpty { Text(sub).font(.caption2.weight(.semibold)).foregroundStyle(soft).oneLine(0.7) }
            }
            .foregroundStyle(ink)
            .padding(14)
            .frame(maxWidth: .infinity, minHeight: 104, maxHeight: .infinity, alignment: .topLeading)
            .background(lit ? Palette.lit : Palette.card, in: RoundedRectangle(cornerRadius: corner, style: .continuous))
            .animation(.easeInOut(duration: 0.25), value: lit)
        }
        .buttonStyle(PressStyle())
    }

    /// 한 줄짜리 얇은 칸 (수면 · 공부)
    func slim(_ icon: String, _ title: String, _ value: String, lit: Bool, action: @escaping () -> Void) -> some View {
        Button { bump += 1; action() } label: {
            HStack(spacing: 8) {
                Image(systemName: icon).font(.system(size: 15, weight: .medium)).frame(width: 22, alignment: .leading)
                Text(title).font(.caption.weight(.semibold)).oneLine(0.8)
                Spacer(minLength: 4)
                Text(value).font(.system(size: 17, weight: .bold, design: .rounded)).monospacedDigit().oneLine(0.6)
            }
            .foregroundStyle(lit ? Palette.onLit : Palette.ink)
            .padding(.horizontal, 14).frame(maxWidth: .infinity, minHeight: 46)
            .background(lit ? Palette.lit : Palette.card, in: RoundedRectangle(cornerRadius: 16, style: .continuous))
        }
        .buttonStyle(PressStyle())
    }

    /// 한 번도 맥에서 받아 본 적이 없을 때만
    var emptyCard: some View {
        VStack(spacing: 12) {
            Image(systemName: "wifi").font(.title).foregroundStyle(.secondary)
            Text(L("집 와이파이에서 한 번 열어 주세요")).font(.headline)
            Button(L("다시 시도")) { Task { await load() } }.buttonStyle(.borderedProminent)
        }
        .frame(maxWidth: .infinity).padding(.vertical, 60)
    }
}

/// D-day 모아 보기 · 추가 · 지우기 (오늘 화면의 날짜 카드를 누르면)
struct DdayView: View {
    let ddays: [HomeData.DDay]
    @EnvironmentObject var outbox: Outbox
    @Environment(\.dismiss) private var dismiss
    @State private var title = ""
    @State private var date = Date()
    @State private var repeatType = "NONE"
    @State private var removed: Set<String> = []
    @State private var edited: [String: HomeData.DDay] = [:]
    @State private var editing: HomeData.DDay?
    @State private var added: [HomeData.DDay] = []   // 방금 추가한 것 (맥에서 다시 받기 전에도 바로 보이게)
    @State private var savedBump = 0

    var body: some View {
        NavigationStack {
            Form {
                Section {
                    ForEach((added + ddays).filter { !removed.contains($0.id) }.map { edited[$0.id] ?? $0 }) { d in
                        Button { editing = d } label: {
                            HStack {
                                if d.pinned == true { Image(systemName: "pin.fill").font(.caption).foregroundStyle(.orange) }
                                Text(d.repeat_type == "PAY15" ? "💴 \(L("월급날"))" : d.shownTitle).foregroundStyle(Palette.ink).lineLimit(2).multilineTextAlignment(.leading)
                                Spacer()
                                Text(Fmt.shortDate(d.next_date)).font(.caption).foregroundStyle(.secondary).fixedSize()
                                Text(d.dday).font(.headline.monospacedDigit()).fixedSize().frame(minWidth: 64, alignment: .trailing).foregroundStyle(Palette.ink)
                                Image(systemName: "chevron.right").font(.caption2).foregroundStyle(.tertiary)
                            }
                        }
                    }
                } footer: { Text(L("눌러서 고치기")) }
                Section(L("추가")) {
                    TextField(L("이름"), text: $title).limit($title, Limit.title)
                    DatePicker(L("날짜"), selection: $date, displayedComponents: .date)
                    Picker(L("반복"), selection: $repeatType) {
                        Text(L("없음")).tag("NONE"); Text(L("매월")).tag("MONTHLY"); Text(L("매년")).tag("YEARLY"); Text(L("월급날")).tag("PAY15")
                    }
                    Button(L("저장")) { Task { await add() } }.disabled(title.trimmingCharacters(in: .whitespaces).isEmpty && repeatType != "PAY15")
                }
            }
            .navigationTitle(L("D-day"))
            .navigationBarTitleDisplayMode(.inline)
            .toolbar { ToolbarItem(placement: .confirmationAction) { Button(L("닫기")) { dismiss() } } }
            .sensoryFeedback(.success, trigger: savedBump)
            .sheet(item: $editing) { d in
                DdayEditor(d: d) { new in
                    if let new { edited[d.id] = new } else { removed.insert(d.id) }
                }
            }
        }
    }

    func add() async {
        let f = DateFormatter(); f.dateFormat = "yyyy-MM-dd"; f.timeZone = TimeZone(identifier: "Asia/Tokyo")
        let t = title.trimmingCharacters(in: .whitespaces)
        let id = uuid(), day = f.string(from: date)
        let name = t.isEmpty ? "월급날" : t
        let rep = repeatType
        // 저장하자마자 목록 맨 위에 보이고 칸은 비움 (예전엔 아무 반응이 없어 여러 번 누르게 됐음)
        let days = Calendar.current.dateComponents([.day], from: Calendar.current.startOfDay(for: Date()), to: Calendar.current.startOfDay(for: date)).day ?? 0
        added.insert(HomeData.DDay(id: id, title: name, dday: days == 0 ? "D-Day" : days > 0 ? "D-\(days)" : "D+\(-days)", next_date: day, days_left: days,
                                   source: "dday", repeat_type: rep, category: rep == "PAY15" ? "MONEY" : "ETC", target_date: day, pinned: false, memo: nil), at: 0)
        title = ""; repeatType = "NONE"; date = Date()
        savedBump += 1
        await outbox.save(kind: "schedule_dday", id: id, data: [
            "title": .string(name), "target_date": .string(day),
            "category": .string(rep == "PAY15" ? "MONEY" : "ETC"), "repeat_type": .string(rep), "pinned": false, "memo": .null])
    }
}


/// D-day 하나 고치기: 이름 · 날짜 · 반복 · 맨 위 고정 · 지우기 (몸무게 목표는 kg·날짜)
struct DdayEditor: View {
    let d: HomeData.DDay
    var done: (HomeData.DDay?) -> Void
    @EnvironmentObject var outbox: Outbox
    @Environment(\.dismiss) private var dismiss
    @State private var title = ""
    @State private var date = Date()
    @State private var repeatType = "NONE"
    @State private var pinned = false
    @State private var kg = ""
    @State private var askDelete = false

    var kind: String { d.source ?? "dday" }
    static let f: DateFormatter = { let f = DateFormatter(); f.dateFormat = "yyyy-MM-dd"; f.timeZone = TimeZone(identifier: "Asia/Tokyo"); return f }()

    var body: some View {
        NavigationStack {
            Form {
                switch kind {
                case "body":
                    Section(L("몸무게 목표")) {
                        HStack { TextField("80", text: $kg).keyboardType(.decimalPad).limit($kg, 5); Text("kg").foregroundStyle(.secondary) }
                        DatePicker(L("날짜"), selection: $date, displayedComponents: .date)
                    }
                case "bjj":
                    Section { Text(L("대회는 주짓수 화면에서 고쳐요")).foregroundStyle(.secondary) }
                default:
                    Section {
                        TextField(L("이름"), text: $title).limit($title, Limit.title)
                        DatePicker(L("날짜"), selection: $date, displayedComponents: .date)
                        Picker(L("반복"), selection: $repeatType) {
                            Text(L("없음")).tag("NONE"); Text(L("매월")).tag("MONTHLY"); Text(L("매년")).tag("YEARLY"); Text(L("월급날")).tag("PAY15")
                        }
                        Toggle(L("맨 위 고정"), isOn: $pinned)
                    }
                    Section {
                        Button(L("지우기"), role: .destructive) { askDelete = true }
                    }
                }
            }
            .navigationTitle(L("D-day 고치기"))
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) { Button(L("취소")) { dismiss() } }
                if kind != "bjj" { ToolbarItem(placement: .confirmationAction) { Button(L("저장")) { Task { await save() } } } }
            }
            .alert(L("이 D-day를 지울까요?"), isPresented: $askDelete) {
                Button(L("지우기"), role: .destructive) { Task { await remove() } }
                Button(L("취소"), role: .cancel) {}
            }
            .onAppear {
                title = d.title; repeatType = d.repeat_type ?? "NONE"; pinned = d.pinned == true
                date = Self.f.date(from: d.target_date ?? d.next_date) ?? Date()
                kg = d.memo ?? ""
            }
        }
    }

    func save() async {
        let day = Self.f.string(from: date)
        if kind == "body" {
            guard let v = Limit.kg(kg) else { return }
            await outbox.save(kind: "body_goal", id: "current", data: ["target_kg": .number(v), "target_date": .string(day), "memo": .null])
            var n = d; n.next_date = day; n.target_date = day
            n.title = "\(v.truncatingRemainder(dividingBy: 1) == 0 ? String(Int(v)) : String(v))kg \(L("목표"))"
            done(n)
        } else {
            let t = title.trimmingCharacters(in: .whitespaces)
            await outbox.save(kind: "schedule_dday", id: d.id, data: [
                "title": .string(t.isEmpty ? d.title : t), "target_date": .string(day), "category": .string(d.category ?? "ETC"),
                "repeat_type": .string(repeatType), "pinned": .bool(pinned), "memo": d.memo.map { .string($0) } ?? .null])
            var n = d; n.title = t.isEmpty ? d.title : t; n.target_date = day; n.repeat_type = repeatType; n.pinned = pinned
            if repeatType == "NONE" { n.next_date = day }
            done(n)
        }
        dismiss()
    }

    func remove() async {
        await outbox.save(kind: "schedule_dday", id: d.id, data: [
            "title": .string(d.title), "target_date": .string(d.target_date ?? d.next_date), "category": .string(d.category ?? "ETC"),
            "repeat_type": .string(d.repeat_type ?? "NONE"), "pinned": false, "memo": .null], deleted: true)
        done(nil)
        dismiss()
    }
}

/// 홈을 처음 불러오는 동안 보여 주는 빈 틀: 홈과 같은 칸 모양, 천천히 깜빡임
struct HomeSkeleton: View {
    @State private var dim = false
    var body: some View {
        let box = { (h: CGFloat) in RoundedRectangle(cornerRadius: 20, style: .continuous).fill(Palette.card).frame(height: h) }
        VStack(spacing: 10) {
            RoundedRectangle(cornerRadius: 20, style: .continuous).fill(Palette.card)
            box(118); box(124)
            HStack(spacing: 10) { box(104); box(104) }
            HStack(spacing: 10) { box(46); box(46) }
        }
        .opacity(dim ? 0.45 : 1)
        .animation(.easeInOut(duration: 0.9).repeatForever(autoreverses: true), value: dim)
        .onAppear { dim = true }
        .accessibilityLabel(L("불러오는 중"))
    }
}
