import SwiftUI

enum QuickKind: String, Identifiable {
    case weight, bjj, spend, night, bjjWeek, feedback
    var id: String { rawValue }
}

/// 빠른 기록: 맥이 꺼져 있어도 폰에 보관했다가 연결되면 보낸다
struct QuickEntry: View {
    let kind: QuickKind
    var latestKg: Double?
    var habits: HomeData.Habits? = nil
    var home: HomeData? = nil
    var day: String? = nil   // 알림에서 열었으면 그 알림이 온 날
    var onSaved: () -> Void
    @EnvironmentObject var outbox: Outbox
    @Environment(\.dismiss) private var dismiss

    @State private var date = Date()
    @State private var kg = ""
    @State private var memo = ""
    @State private var classType = "GI"
    @State private var duration = "90"
    @State private var techniques = ""
    @State private var rounds = ""
    @State private var sparringNote = ""
    @State private var tookClass = true
    @State private var sparCount = 0
    @State private var moreBjj = false
    @State private var loadedBjj = false   // 예전 기록을 칸에 채웠는지
    @State private var bjjKnown = false    // 그날 기록을 맥에서 확인했는지
    @State private var result: String? = nil   // 저장 뒤 "몇 번째" 알림
    /// 저장 중이면 버튼을 막고, 새 기록 id 는 화면 하나에 한 번만 만든다 → 여러 번 눌러도 한 건 (12/3 후기: 3번 등록)
    @State private var saving = false
    @State private var newId = uuid()
    @State private var fbKind = "BAD"
    @State private var fbScreen = "홈"
    static let fbKinds: [(String, String)] = [("BAD", "😣 불편"), ("BUG", "🐞 버그"), ("IDEA", "💡 아이디어"), ("GOOD", "👍 좋아요")]
    static let fbScreens = ["홈", "지갑", "고정지출", "자산", "가계부", "운동", "설정", "알림", "워치", "맥", "기타"]
    // 지출
    struct Account: Codable, Hashable { var id: String; var name: String; var kind: String }
    @State private var accounts: [Account] = []
    @State private var accountId = ""
    @State private var amount = ""
    @State private var place = ""
    @State private var item = ""
    @State private var category = "식비"
    @State private var essential = false
    // 밤 질문
    @State private var drank: Bool? = nil
    @State private var smoked: Bool? = nil
    @State private var ask: String? = nil   // "place" / "cat"
    @State private var newName = ""
    static let addTag = "＋__add"
    /// 술·담배는 '어느 밤' 기록인지: 낮 12시 전이면 어젯밤이 기본 (12/2 후기: 아침에 적으면 어제 것이 되는지)
    @State private var nightDay = Self.defaultNightDay()
    @FocusState private var focused: Bool
    @State private var text = ""   // 이번 주 자세, 후기
    static let cats = ["식비", "카페·간식", "생활", "교통", "쇼핑", "술·담배", "데이트·선물", "취미", "병원", "기타"]

    var dateString: String {
        let f = DateFormatter()
        f.calendar = Calendar(identifier: .gregorian)
        f.timeZone = TimeZone(identifier: "Asia/Tokyo")
        f.dateFormat = "yyyy-MM-dd"
        return f.string(from: date)
    }

    var body: some View {
        NavigationStack {
            Form {
                if ![.night, .bjjWeek, .feedback].contains(kind) { DatePicker(L("날짜"), selection: $date, in: ...Date(), displayedComponents: .date) }   // 앞날로 적으면 그날까지 목록에서 안 보임
                switch kind {
                case .bjjWeek:
                    Section(L("이번 주 자세")) {
                        TextField("", text: $text, axis: .vertical).lineLimit(1...4).focused($focused).limit($text, Limit.title)
                    }
                case .feedback:
                    Section {
                        Picker("", selection: $fbKind) { ForEach(Self.fbKinds, id: \.0) { Text($0.1).tag($0.0) } }.pickerStyle(.segmented)
                        Picker(L("어느 화면"), selection: $fbScreen) { ForEach(Self.fbScreens, id: \.self) { Text($0).tag($0) } }
                        TextField(L("무엇이 좋았거나 불편했나요?"), text: $text, axis: .vertical).lineLimit(3...8).focused($focused).limit($text, Limit.long)
                    } footer: { Text(L("불편한 점이나 바라는 점을 짧게 적어요. 맥에 모여요.")) }
                case .night:
                    Section {
                        Picker("", selection: $nightDay) {
                            if let day, day < Self.yesterday() { Text(Self.md(day)).tag(day) }   // 이틀 넘게 지난 알림
                            Text("어젯밤 (\(Self.md(Self.yesterday())))").tag(Self.yesterday())
                            Text("오늘 (\(Self.md(todayString())))").tag(todayString())
                        }.pickerStyle(.segmented)
                        yesNo(nightDay == todayString() ? "🍺 오늘 술 마셨어요?" : nightDay < Self.yesterday() ? "🍺 \(Self.md(nightDay)) 술 마셨어요?" : "🍺 어젯밤 술 마셨어요?", $drank)
                        yesNo(nightDay == todayString() ? "🚬 오늘 담배 피웠어요?" : nightDay < Self.yesterday() ? "🚬 \(Self.md(nightDay)) 담배 피웠어요?" : "🚬 어젯밤 담배 피웠어요?", $smoked)
                    } footer: { Text("솔직하게! 했으면 그날 금주·금연이 꺼지고, 며칠째는 다음 날부터 다시 세요. 낮 12시 전에는 어젯밤이 먼저 골라져 있어요.") }
                case .weight:
                    Section(L("몸무게")) {
                        TextField(latestKg.map { String(format: "%.1f", $0) } ?? "70.0", text: $kg).keyboardType(.decimalPad).limit($kg, 5)
                            .font(.system(size: 34, weight: .bold, design: .rounded)).focused($focused)
                    }
                case .spend:
                    Section("지출") {
                        MoneyField(text: $amount)
                            .font(.system(size: 34, weight: .bold, design: .rounded)).focused($focused)
                        Picker(L("무엇으로"), selection: $accountId) {
                            ForEach(accounts.filter { $0.kind != "ENVELOPE" }, id: \.id) { a in Text(a.name).tag(a.id) }
                        }
                        TextField(L("무엇을"), text: $item).limit($item, Limit.item)
                        Picker(L("어디서"), selection: $place) {
                            Text(L("안 적음")).tag("")
                            ForEach(WalletTab.withPicked(WalletTab.order("placeOrder", WalletTab.places), place), id: \.self) { Text(L($0)).tag($0) }
                            Text(L("＋ 새 가게…")).tag(Self.addTag)
                        }
                        Picker(L("분류"), selection: $category) {
                            ForEach(WalletTab.withPicked(WalletTab.order("catOrder", Self.cats), category), id: \.self) { Text(L($0)).tag($0) }
                            Text(L("＋ 새 분류…")).tag(Self.addTag)
                        }
                        Toggle(L("꼭 필요한 지출"), isOn: $essential)
                    }
                case .bjj:
                    Section {
                        Toggle(L("🥋 수업 들었어요"), isOn: Binding(get: { tookClass }, set: { tookClass = $0; classType = $0 ? "GI" : "OPEN_MAT" }))   // 수업 없이 스파링만 = 오픈매트 (12/1 후기)
                            .toggleStyle(SwitchToggleStyle(tint: Palette.goodText))
                        Stepper(value: $sparCount, in: 0...30) {
                            HStack { Text(L("🤼 스파링")); Spacer(); Text("\(sparCount)\(L("번"))").font(.headline.monospacedDigit()) }
                        }
                        TextField(L("메모"), text: $memo, axis: .vertical).lineLimit(2...5).focused($focused).limit($memo, Limit.long)
                    } header: { Text(L("주짓수")) } footer: { Text(L("같은 날 다시 저장하면 그날 기록을 고쳐요")) }
                    Section {
                        DisclosureGroup(L("더 적기 (기술·수업 종류·시간)"), isExpanded: $moreBjj) {
                            TextField(L("연습한 기술 (예: 암바, 트라이앵글)"), text: $techniques).limit($techniques, Limit.note)
                            TextField(L("스파링 메모"), text: $sparringNote).limit($sparringNote, Limit.note)
                            Picker(L("수업"), selection: $classType) {
                                Text("기").tag("GI"); Text("오픈매트").tag("OPEN_MAT"); Text("개인레슨").tag("PRIVATE")
                            }
                            HStack { Text(L("시간(분)")); TextField("90", text: $duration).keyboardType(.numberPad).limit($duration, 3).multilineTextAlignment(.trailing) }
                        }
                    }
                    if home != nil { Section { Button { AppRouter.shared.sheet = .bjjWeek } label: { Label(L("이번 주 자세 바꾸기"), systemImage: "target") } } }
                }
            }
            .navigationTitle(L(Self.titles[kind] ?? ""))
            .onChange(of: dateString) { _, _ in if kind == .bjj { Task { await loadBjj() } } }
            .onChange(of: nightDay) { _, _ in Task { await loadNight() } }
            // '＋ 새 가게/분류' 를 고르면 이름 넣는 창 (12/2 점검: 목록에 없는 곳은 넣을 수가 없었음)
            .onChange(of: place) { old, v in if v == Self.addTag { place = old; ask = "place" } }
            .onChange(of: category) { old, v in if v == Self.addTag { category = old; ask = "cat" } }
            .alert(ask == "cat" ? L("새 분류") : L("새 가게"), isPresented: Binding(get: { ask != nil }, set: { if !$0 { ask = nil } })) {
                TextField(ask == "cat" ? L("예: 경조사") : L("예: 마츠모토키요시"), text: $newName)
                Button(L("확인")) {
                    let v = newName.trimmingCharacters(in: .whitespaces)
                    if !v.isEmpty { if ask == "cat" { category = Limit.cut(v, Limit.category) } else { place = Limit.cut(v, Limit.place) } }
                    newName = ""; ask = nil
                }
                Button(L("취소"), role: .cancel) { newName = ""; ask = nil }
            } message: { Text(L("한 번 쓰면 다음부터 목록에 나와요")) }
            .task {
                AppLog.info("open_\(kind.rawValue)")
                if let day {
                    nightDay = day
                    let f = DateFormatter(); f.calendar = Calendar(identifier: .gregorian); f.timeZone = TimeZone(identifier: "Asia/Tokyo"); f.dateFormat = "yyyy-MM-dd HH"
                    if let d = f.date(from: day + " 12") { date = d }
                }
                if kind == .spend { await loadAccounts() }
                if kind == .night { await loadNight() }
                if kind == .bjj { await loadBjj() }
                if kind == .bjjWeek { text = home?.bjj.week?.focus?.title ?? "" }
                if [.weight, .spend, .bjj, .bjjWeek, .feedback].contains(kind) { focused = true }
            }
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) { Button(L("취소")) { dismiss() } }
                ToolbarItem(placement: .confirmationAction) {
                    if saving { ProgressView() } else { Button(L("저장")) { Task { await save() } }.disabled(!valid) }
                }
            }
            .alert(L("기록했어요 🥋"), isPresented: Binding(get: { result != nil }, set: { if !$0 { result = nil; onSaved(); dismiss() } })) {
                Button(L("닫기")) {}
            } message: { Text(result ?? "") }
        }
    }

    /// 저장 직후 맥에 물어서 "전체 몇 번째" 문장 만들기 (맥이 안 닿으면 nil)
    func bjjCounts(id: String) async -> String? {
        struct C: Decodable { var nth: Int?; var classes: Int; var sparringRounds: Int; var mine: [String: Int]? }
        var req = Api.request("/api/bjj/counts?id=\(id)", timeout: 3)
        req.httpMethod = "GET"
        guard let (d, r) = try? await URLSession.shared.data(for: req), (r as? HTTPURLResponse)?.statusCode == 200,
              let c = try? JSONDecoder().decode(C.self, from: d), let nth = c.nth else { return nil }
        var lines = ["\(nth)\(L("번째 수련이에요"))"]
        if tookClass { lines.append("\(L("수업 누적")) \(c.classes)\(L("번"))") }
        if sparCount > 0 { lines.append("\(L("스파링 누적")) \(c.sparringRounds)\(L("번"))") }
        for (m, n) in (c.mine ?? [:]).sorted(by: { $0.value > $1.value }) { lines.append("\(m) \(n)\(L("번째!"))") }
        return lines.joined(separator: "\n")
    }

    var valid: Bool {
        switch kind {
        case .weight: return Limit.kg(kg) != nil
        case .bjj: return true
        case .spend: return (Int(amount.filter(\.isNumber)) ?? 0) > 0 && !accountId.isEmpty
        case .night: return drank != nil && smoked != nil
        case .bjjWeek: return !text.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
        case .feedback: return !text.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
        }
    }

    /// 고른 밤의 기록을 불러와 버튼에 표시
    func loadNight() async {
        let rec = nightDay == habits?.day ? habits?.record : await outbox.habitRecord(nightDay)
        drank = rec?.no_drink.map { !$0 }; smoked = rec?.no_smoke.map { !$0 }
    }

    /// 고른 날에 이미 적은 주짓수 기록을 칸에 채움 (12/7 점검: 빈칸으로 열려서, 다시 저장하면 메모·기술·스파링이 지워졌음)
    func loadBjj() async {
        let day = dateString
        let before = bjjForm
        let live = await JCache.fetch("/api/bjj")
        guard day == dateString else { return }   // 그사이 날짜를 또 바꿈
        bjjKnown = live != nil
        var old = arr((live ?? JCache.cached("/api/bjj"))?["sessions"]).first { s($0["id"]) == "att-\(day)" }
        if let p = outbox.pending.last(where: { $0.kind == "bjj_session" && $0.id == "att-\(day)" }) {
            if p.deleted { old = nil } else if old == nil || p.data["_only_new"] == nil { old = (old ?? [:]).merging(p.plain) { $1 } }
        }
        guard before == bjjForm else { return }   // 불러오는 동안 이미 적기 시작했으면 그대로 둠
        guard let old else { if loadedBjj { fillBjj([:]); loadedBjj = false }; return }
        fillBjj(old); loadedBjj = true
    }
    var bjjForm: [String] { ["\(tookClass)", classType, "\(sparCount)", duration, techniques, sparringNote, memo] }
    func fillBjj(_ o: [String: Any]) {
        tookClass = (o["took_class"] as? Bool) ?? true
        classType = s(o["class_type"]).isEmpty ? "GI" : s(o["class_type"])
        sparCount = min(30, max(0, Int(n(o["sparring_rounds"]))))
        duration = n(o["duration_min"]) > 0 ? String(Int(n(o["duration_min"]))) : "90"
        techniques = s(o["techniques"]); sparringNote = s(o["sparring_note"]); memo = s(o["memo"])
        if !techniques.isEmpty || !sparringNote.isEmpty { moreBjj = true }
    }

    static func yesterday() -> String {
        var cal = Calendar(identifier: .gregorian); cal.timeZone = TimeZone(identifier: "Asia/Tokyo")!
        return dayString(cal.date(byAdding: .day, value: -1, to: Date())!)
    }
    static func defaultNightDay() -> String {
        var cal = Calendar(identifier: .gregorian); cal.timeZone = TimeZone(identifier: "Asia/Tokyo")!
        return cal.component(.hour, from: Date()) < 12 ? yesterday() : todayString()
    }
    static func md(_ day: String) -> String {
        let p = day.split(separator: "-"); return p.count == 3 ? "\(Int(p[1]) ?? 0)/\(Int(p[2]) ?? 0)" : day
    }

    func yesNo(_ title: String, _ v: Binding<Bool?>) -> some View {
        VStack(alignment: .leading, spacing: 8) {
            Text(title).font(.headline)
            HStack {
                Button { v.wrappedValue = false } label: { Text("아니요 👍").frame(maxWidth: .infinity) }
                    .buttonStyle(.borderedProminent).tint(v.wrappedValue == false ? Palette.goodText : .gray.opacity(0.35))
                Button { v.wrappedValue = true } label: { Text("네…").frame(maxWidth: .infinity) }
                    .buttonStyle(.borderedProminent).tint(v.wrappedValue == true ? .indigo : .gray.opacity(0.35))
            }
        }
        .padding(.vertical, 4)
    }

    /// 지갑 계좌 목록 (맥이 꺼져 있으면 마지막으로 받은 목록)
    func loadAccounts() async {
        struct W: Codable { var accounts: [Account] }
        let cache = FileManager.default.urls(for: .cachesDirectory, in: .userDomainMask)[0].appendingPathComponent("accounts.json")
        var list: [Account] = []
        if let w = try? await Api.get("/api/wallet", as: W.self) {
            list = w.accounts
            try? JSONEncoder().encode(list).write(to: cache, options: [.atomic, .completeFileProtectionUntilFirstUserAuthentication])
        } else if let d = try? Data(contentsOf: cache), let l = try? JSONDecoder().decode([Account].self, from: d) {
            list = l
        }
        accounts = list
        if kind == .spend, let first = WalletTab.order("catOrder", Self.cats).first { category = first }   // 가장 많이 쓴 분류부터
        if accountId.isEmpty { accountId = list.first { $0.kind == "CASH" }?.id ?? list.first?.id ?? "" }
    }

    static let titles: [QuickKind: String] = [.weight: "몸무게", .spend: "지출", .night: "오늘 하루", .bjj: "주짓수",
                                              .bjjWeek: "이번 주 자세", .feedback: "후기 남기기"]

    func num(_ s: String) -> JSONValue { Double(s).map { .number($0) } ?? .null }
    func str(_ s: String) -> JSONValue { s.isEmpty ? .null : .string(s) }

    func save() async {
        guard !saving else { return }
        saving = true
        defer { saving = false }
        switch kind {
        case .feedback:
            await outbox.save(kind: "app_feedback", id: newId, data: ["day": .string(todayString()), "kind": .string(fbKind), "screen": .string(fbScreen),
                                                                        "text": .string(text.trimmingCharacters(in: .whitespacesAndNewlines)), "done": false])
        case .bjjWeek:
            guard let w = home?.bjj.week else { break }
            let title = text.trimmingCharacters(in: .whitespacesAndNewlines)
            let keep = w.focus?.title == title ? w.focus?.memo : nil   // 제목 그대로면 커리큘럼 메모(자세 3개) 유지
            await outbox.save(kind: "bjj_week", id: w.start, data: ["week_start": .string(w.start), "title": .string(title),
                                                                     "memo": keep.map { .string($0) } ?? .null, "done": .bool(home?.bjj.week?.focus?.done ?? false)])
        case .night:
            await outbox.saveHabit(day: nightDay, patch: ["no_drink": .bool(!(drank ?? false)), "no_smoke": .bool(!(smoked ?? false))])
        case .weight:
            // 하루 한 건 (같은 날짜는 덮어쓰기) — 웹과 같은 id 규칙
            await outbox.save(kind: "body_weight", id: "w-" + dateString, data: [
                "record_date": .string(dateString), "kg": Limit.kg(kg).map { .number($0) } ?? .null, "memo": str(memo)])
        case .spend:
            let isCard = accounts.first { $0.id == accountId }?.kind == "CARD"
            var billMonth: JSONValue = .null
            if isCard {
                let c = Calendar(identifier: .gregorian)
                let next = c.date(byAdding: .month, value: 1, to: date)!
                let f = DateFormatter(); f.dateFormat = "yyyy-MM"; f.timeZone = TimeZone(identifier: "Asia/Tokyo")
                billMonth = .string(f.string(from: next))
            }
            await outbox.save(kind: "money_tx", id: newId, data: [
                "tx_date": .string(dateString), "kind": "EXPENSE", "account_id": .string(accountId), "to_account": .null,
                "amount": .number(Double(Int(amount.filter(\.isNumber)) ?? 0)), "place": str(place), "item": str(item),
                "category": .string(category), "essential": .bool(essential), "planned": false, "bill_month": billMonth, "memo": str(memo)])
        case .bjj:
            // 하루 한 건 (출석 버튼·알림과 같은 id) → 같은 날 두 번 세지 않음
            let id = "att-" + dateString
            var data: [String: JSONValue] = [
                "session_date": .string(dateString), "class_type": .string(classType), "took_class": .bool(tookClass), "duration_min": num(duration),
                "techniques": str(techniques), "sparring_rounds": .number(Double(sparCount)), "sparring_note": str(sparringNote), "memo": str(memo)]
            // 맥에서 확인을 못 했으면 빈칸은 안 보냄 → 맥에 이미 적어 둔 메모·기술이 있으면 남음
            if !bjjKnown {
                for k in ["techniques", "sparring_note", "memo"] { if case .null? = data[k] { data[k] = nil } }
                if sparCount == 0 { data["sparring_rounds"] = nil }
            }
            await outbox.save(kind: "bjj_session", id: id, data: data)
            // 오늘 기록했으면 오늘 밤 '주짓수 다녀왔나요?' 알림은 빼기
            if dateString == todayString() { await Reminders.scheduleBjj() }
            if outbox.pending.isEmpty, let text = await bjjCounts(id: id) { result = text; return }
        }
        onSaved()
        dismiss()
    }
}
