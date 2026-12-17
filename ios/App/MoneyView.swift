import SwiftUI
import Charts
import PhotosUI

/// 돈: 쓰기(하루 용돈 · 바로 기록) · 고정지출(수입·지출 체크) · 자산(엔화 · 원화 · 잔고). 한 화면에 한 가지 일 (12/8 후기)
/// 앱 화면이라 바로 뜨고, 마지막으로 받은 값을 먼저 보여 준 뒤 맥에서 새로 받아 바꾼다.
struct MoneyView: View {
    @EnvironmentObject var outbox: Outbox
    @State private var tab: Int
    init(start: Int = 0) { _tab = State(initialValue: start) }   // 다른 메뉴에 다녀와도 보던 칸 그대로
    @State private var wallet: [String: Any]?
    @State private var ledger: [String: Any]?
    @State private var showTable = false
    @State private var history: Month?   // 지출 내역 창 (처음 볼 달)
    @ObservedObject private var router = AppRouter.shared
    @Environment(\.scenePhase) private var phase
    struct Month: Identifiable { let id: String }

    var body: some View {
        VStack(spacing: 0) {
            // 지출 내역은 화면에서 빼고 오른쪽 위 버튼으로 (12/8 후기). 잘못 적은 지출은 여기서 고침
            PageTitle(title: MainTab.money.title) {
                Button { history = Month(id: String(todayStr.prefix(7))) } label: {
                    Image(systemName: "list.bullet").font(.system(size: 19, weight: .medium)).foregroundStyle(Palette.lit)
                        .frame(width: 44, height: 44).background(Color.white.opacity(0.1), in: Circle()).contentShape(Circle())
                }
                .buttonStyle(PressStyle()).accessibilityLabel(L("지출 내역")).disabled(wallet == nil)
            }
            Picker("", selection: $tab) {
                Text(L("지갑")).tag(0); Text(L("고정지출")).tag(1); Text(L("자산")).tag(2)
            }
            .pickerStyle(.segmented)
            .padding(.horizontal, 16).padding(.vertical, 8)
            ScrollView {
                VStack(spacing: 14) {
                    if let w = wallet.map({ liveWallet($0, outbox) }) {
                        switch tab {
                        case 0: WalletTab(w: w, reload: { await load() })
                        case 1: MonthTab(w: w, reload: { await load() }, openHistory: { history = Month(id: $0) })
                        default: AssetTab(w: w, ledger: ledger, reload: { await load() }, openTable: { showTable = true })
                        }
                    } else {
                        ProgressView().padding(.top, 60)
                    }
                }
                .padding(.horizontal, 16).padding(.bottom, 12)
            }
            .refreshable { await load() }
            .scrollBounceBehavior(.basedOnSize)   // 한 화면에 들어오면 안 움직임
            .scrollDismissesKeyboard(.immediately)   // 숫자 키보드엔 닫기가 없어서: 화면을 밀면 닫히고 아래 메뉴가 다시 보임
        }
        .background(AlfredBackground())
        .onChange(of: outbox.pending.isEmpty) { _, empty in if empty { Task { await load() } } }   // 뒤에서 다 올라갔으면 맥 값으로 다시
        .task {
            wallet = JCache.cached("/api/wallet")
            ledger = JCache.cached("/api/money/\(Calendar.current.component(.year, from: Date()))")
            await load()
        }
        // 당겨서 새로고침 대신: 돈 화면으로 오거나 앱으로 돌아오면 다시 받음
        .onChange(of: router.page) { _, p in if p == .money { Task { await load() } } }
        .onChange(of: phase) { _, p in if p == .active && router.page == .money { Task { await load() } } }
        .sheet(item: $history) { m in if let w = wallet.map({ liveWallet($0, outbox) }) { HistorySheet(w: w, month: m.id, reload: { await load() }) } }
        .sheet(isPresented: $showTable) {
            NavigationStack {
                WebTab(path: "/money.html", title: L("가계부"), ignoreTop: false)
                    .navigationTitle(L("가계부")).navigationBarTitleDisplayMode(.inline)
                    .toolbar { ToolbarItem(placement: .confirmationAction) { Button(L("닫기")) { showTable = false } } }
            }
        }
    }

    func load() async {
        await outbox.flush()
        if let w = await JCache.fetch("/api/wallet") { wallet = w }
        if let l = await JCache.fetch("/api/money/\(Calendar.current.component(.year, from: Date()))") { ledger = l }
    }
}

// ───── 공통 ─────

/// 맥에서 받은 JSON 을 폰에 저장해 두고 먼저 보여 주기
enum JCache {
    static func file(_ path: String) -> URL {
        let name = path.replacingOccurrences(of: "/", with: "_")
        return FileManager.default.urls(for: .cachesDirectory, in: .userDomainMask)[0].appendingPathComponent("native\(name).json")
    }
    static func cached(_ path: String) -> [String: Any]? {
        (try? Data(contentsOf: file(path))).flatMap { try? JSONSerialization.jsonObject(with: $0) as? [String: Any] }
    }
    static func fetch(_ path: String) async -> [String: Any]? {
        guard let (d, r) = try? await URLSession.shared.data(for: Api.request(path, timeout: 6)),
              (r as? HTTPURLResponse)?.statusCode == 200,
              let obj = try? JSONSerialization.jsonObject(with: d) as? [String: Any] else { return nil }
        try? d.write(to: file(path), options: [.atomic, .completeFileProtectionUntilFirstUserAuthentication])
        if path == "/api/wallet" { AlfredScheme.saveAccounts(d) }
        return obj
    }
}

func n(_ v: Any?) -> Double { (v as? NSNumber)?.doubleValue ?? Double(v as? String ?? "") ?? 0 }
func s(_ v: Any?) -> String { v as? String ?? "" }
func arr(_ v: Any?) -> [[String: Any]] { v as? [[String: Any]] ?? [] }

/// 금액 칸: 숫자만 받고 쉼표를 바로 찍음
/// (12/2 점검: Binding set 에서 바꾸면 화면 글자가 안 바뀌어 쉼표가 안 보이고, 맥 키보드·붙여넣기로 글자도 들어갔음)
struct MoneyField: View {
    var placeholder = "¥"
    @Binding var text: String
    var body: some View {
        TextField(placeholder, text: $text).keyboardType(.numberPad)
            .onChange(of: text) { _, v in let f = Fmt.commas(v); if f != v { text = f } }
    }
}

struct MCard<C: View>: View {
    var title: String? = nil
    var trailing: String? = nil
    var tint: Color? = nil   // 수입은 초록, 나가는 돈은 빨강 (12/1 후기)
    @ViewBuilder var content: C
    var body: some View {
        VStack(alignment: .leading, spacing: 10) {
            if title != nil || trailing != nil {
                HStack {
                    // 카드 제목은 크게 (12/1 후기: [통장] 같은 제목이 작아서 안 보임)
                    if let title { Text(title).font(.title3.weight(.bold)).foregroundStyle(tint ?? Palette.ink).fixedSize() }
                    Spacer(minLength: 8)
                    if let trailing { Text(trailing).font(.headline).monospacedDigit().foregroundStyle(.secondary).oneLine() }
                }
            }
            content
        }
        .padding(16)
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(Palette.card, in: RoundedRectangle(cornerRadius: 20, style: .continuous))
        .overlay(alignment: .leading) {
            if let tint { UnevenRoundedRectangle(topLeadingRadius: 20, bottomLeadingRadius: 20).fill(tint).frame(width: 5) }
        }
    }
}

func row(_ name: String, _ value: String, color: Color? = nil) -> some View {
    HStack {
        Text(name).lineLimit(1)
        Spacer(minLength: 4)
        Text(value).monospacedDigit().fontWeight(.semibold).foregroundStyle(color ?? Palette.ink).oneLine().layoutPriority(1)
    }
    .font(.subheadline)
}

var todayStr: String { todayString() }

/// 아직 맥에 안 올라간 돈 기록이 잔고·오늘 쓴 돈을 얼마나 바꾸는지 (새로 적은 것 − 고치기 전 값)
struct PendingMoney {
    var spendToday = 0.0, monthLeft = 0.0, autoPaid = 0.0, cardAhead = 0.0   // autoPaid = 이미 '나갈 돈'에 있던 고정 지출·카드값을 낸 것 · cardAhead = 카드로 써서 생활비통장에 넣어 둘 돈
    var balance: [String: Double] = [:]

    init(_ pending: [Outbox.Change], _ w: [String: Any]) {
        let list = pending.filter { $0.kind == "money_tx" }
        guard !list.isEmpty else { return }
        let old = Dictionary(arr(w["txs"]).map { (s($0["id"]), $0) }, uniquingKeysWith: { a, _ in a })
        let cards = Set(arr(w["accounts"]).filter { s($0["kind"]) == "CARD" }.map { s($0["id"]) })
        let living = s((w["livingNeed"] as? [String: Any])?["id"])
        for p in list {
            let auto = p.id.hasPrefix("fxtx-") || p.id.hasPrefix("billtx-")
            for (t, sign) in [(old[p.id], -1.0), (p.deleted ? nil : p.plain, 1.0)] {
                guard let t, (t["planned"] as? Bool) != true, s(t["tx_date"]) <= todayStr else { continue }
                let a = n(t["amount"]) * sign, acc = s(t["account_id"]), kind = s(t["kind"])
                balance[acc, default: 0] += kind == "INCOME" || kind == "ADJUST" ? a : -a
                if kind == "TRANSFER" { balance[s(t["to_account"]), default: 0] += a }
                if auto { if acc == living { autoPaid += a }; if kind == "EXPENSE" && (t["essential"] as? Bool) != true && s(t["tx_date"]) == todayStr { spendToday += a }; continue }
                if cards.contains(acc), kind == "EXPENSE" || kind == "TRANSFER", s(t["bill_month"]) > String(todayStr.prefix(7)) { cardAhead += a }
                if kind == "EXPENSE" {
                    if s(t["tx_date"]) == todayStr && (t["essential"] as? Bool) != true { spendToday += a }   // 꼭 필요한 지출은 맥도 안 셈
                    monthLeft -= a   // 카드도 쓴 달의 용돈에서 (생활비통장에 미리 넣어 둠 · 12/7 후기)
                }
                if kind == "ADJUST" { monthLeft += a }
            }
        }
    }
}

/// 맥에서 받은 지갑 + 아직 안 올라간 기록 = 지금 상태 (12/7 점검)
///  - 밖에서 적은 지출이 현금·생활비통장 잔고에 안 빠져서, 그 상태로 '잔고 맞추기'를 하면 나중에 두 번 빠졌음
///  - 밖에서 고정 지출·카드값을 체크해도 동그라미가 그대로였음
@MainActor func liveWallet(_ w: [String: Any], _ outbox: Outbox) -> [String: Any] {
    var o = w
    var b = w["budget"] as? [String: Any] ?? [:], wk = w["week"] as? [String: Any] ?? [:]
    // 어제 받은 값이면 오늘 쓴 돈은 0부터
    if !b.isEmpty, !s(w["today"]).isEmpty, s(w["today"]) < todayStr, let a = EditTxSheet.parse(s(w["today"])), let z = EditTxSheet.parse(todayStr) {
        let gap = (z.timeIntervalSince(a) / 86400).rounded()
        b["daily"] = HomeData.Budget.next(daily: n(b["daily"]), spend: n(b["spend"]), available: n(b["available"]), days: n(b["days"]), gap: gap,
                                              onHand: b["onHand"] == nil ? nil : n(b["onHand"]), capDays: b["capDays"] == nil ? nil : n(b["capDays"]),
                                              cashSpent: b["money"] == nil ? 0 : n(b["money"]) - n(w["cash"]))
        // 새 주(월요일)로 넘어갔으면 이번 주도 0부터
        if let end = EditTxSheet.parse(s(wk["start"])).map({ $0.addingTimeInterval(7 * 86400) }), z >= end { wk["spend"] = 0.0; wk["budget"] = n(b["daily"]) * 7 }
        b["available"] = n(b["available"]) - n(b["spend"]); b["days"] = max(1, n(b["days"]) - gap); b["spend"] = 0.0; b["capped"] = false
    }
    let p = PendingMoney(outbox.pending, w)
    b["spend"] = n(b["spend"]) + p.spendToday
    if b["monthLeft"] != nil { b["monthLeft"] = n(b["monthLeft"]) + p.monthLeft }
    wk["spend"] = n(wk["spend"]) + p.spendToday
    if w["budget"] is [String: Any] { o["budget"] = b }
    if w["week"] is [String: Any] { o["week"] = wk }
    func moved(_ list: Any?) -> [[String: Any]] {
        arr(list).map { x in var x = x; if x["balance"] is NSNumber, let d = p.balance[s(x["id"])] { x["balance"] = n(x["balance"]) + d }; return x }
    }
    o["accounts"] = moved(w["accounts"])
    o["living"] = moved(w["living"])
    if var need = w["livingNeed"] as? [String: Any], case let d = p.balance[s(need["id"])] ?? 0, d != 0 || p.cardAhead != 0 {
        need["balance"] = n(need["balance"]) + d; need["need"] = n(need["need"]) - p.autoPaid + p.cardAhead
        need["left"] = n(need["balance"]) - n(need["need"]); need["deposit"] = max(0, -n(need["left"]))
        if need["spareBeforePayday"] != nil { need["spareBeforePayday"] = max(0, n(need["spareBeforePayday"]) + d + p.autoPaid) }
        o["livingNeed"] = need
    }
    func latest(_ kind: String, _ id: String) -> Outbox.Change? { outbox.pending.last { $0.kind == kind && $0.id == id } }
    o["fixed"] = arr(w["fixed"]).map { f in
        guard let c = latest("money_fixed_pay", s(f["pay_id"])) else { return f }
        var f = f; f["paid"] = c.plain["paid"]; f["paid_date"] = c.plain["paid_date"]; f["amount"] = c.plain["amount"]; f["estimated"] = false; return f
    }
    o["bills"] = arr(w["bills"]).map { x in
        guard let c = latest("money_bill", (x["bill_id"] as? String) ?? "bill-\(s(x["account_id"]))-\(s(x["bill_month"]))") else { return x }
        var x = x; x["paid"] = c.plain["paid"]; return x
    }
    return o
}

/// 아직 맥에 안 올라간 지출을 목록에 겹쳐 보여 주기
@MainActor func mergedTxs(_ w: [String: Any], _ outbox: Outbox) -> [[String: Any]] {
    var map: [String: [String: Any]] = [:]
    var order: [String] = []
    for t in arr(w["txs"]) { let id = s(t["id"]); map[id] = t; order.append(id) }
    for p in outbox.pending where p.kind == "money_tx" {
        if p.deleted { map[p.id] = nil; continue }
        var t: [String: Any] = ["id": p.id, "_pending": true]
        for (k, v) in p.plain where !(v is NSNull) { t[k] = v }
        if let a = arr(w["accounts"]).first(where: { s($0["id"]) == s(t["account_id"]) }) { t["account"] = a["name"] }
        if map[p.id] == nil { order.insert(p.id, at: 0) }
        map[p.id] = t
    }
    return order.compactMap { map[$0] }
}

// ───── 지갑 ─────
/// 돈 기록 한 줄 (지갑 거래)
func txData(_ kind: String, _ from: String, _ to: String? = nil, _ amount: Double, item: String, category: String, date: String = todayStr, memo: String? = nil) -> [String: JSONValue] {
    ["tx_date": .string(date), "kind": .string(kind), "account_id": .string(from), "to_account": to.map { .string($0) } ?? .null,
     "amount": .number(amount), "place": .null, "item": .string(item), "category": .string(category),
     "essential": true, "planned": false, "bill_month": .null, "memo": memo.map { .string($0) } ?? .null]
}

/// 잔고 맞추기: 통장마다 실제 잔고를 넣으면 앱 잔고와의 차이를 '잔액 최신화'로 기록 (기록 못 한 지출 등)
struct BalanceSheet: View {
    let accounts: [[String: Any]]
    var done: () async -> Void
    @EnvironmentObject var outbox: Outbox
    @Environment(\.dismiss) private var dismiss
    @State private var values: [String: String] = [:]
    @State private var saving = false

    var targets: [[String: Any]] { accounts.filter { ["CASH", "BANK"].contains(s($0["kind"])) } }

    var body: some View {
        NavigationStack {
            Form {
                Section {
                    ForEach(targets.indices, id: \.self) { i in
                        let a = targets[i], id = s(a["id"])
                        HStack {
                            VStack(alignment: .leading, spacing: 2) {
                                Text(s(a["name"]))
                                Text("\(L("앱")) \(Fmt.yen(n(a["balance"])))").font(.caption).foregroundStyle(.secondary)
                            }
                            Spacer()
                            MoneyField(text: Binding(get: { values[id] ?? "" }, set: { values[id] = $0 }))
                                .multilineTextAlignment(.trailing).font(.title3.weight(.semibold)).frame(width: 140)
                        }
                    }
                } footer: { Text(L("실제 잔고만 넣으면 차이를 '잔액 최신화'로 맞춰요. 비워 두면 그대로예요.")) }
            }
            .navigationTitle(L("잔고 맞추기"))
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) { Button(L("취소")) { dismiss() } }
                ToolbarItem(placement: .confirmationAction) { Button(L("저장")) { Task { await save() } }.disabled(saving) }
            }
            // 마이너스 잔고는 비워 둠 (12/7 점검: −5,000 이 5,000 으로 채워져, 그냥 저장만 눌러도 잔고가 바뀌었음)
            .onAppear { for a in targets where values[s(a["id"])] == nil { values[s(a["id"])] = start(a) } }
        }
    }

    func start(_ a: [String: Any]) -> String { n(a["balance"]) < 0 ? "" : Fmt.commas(String(format: "%.0f", n(a["balance"]))) }

    func save() async {
        guard !saving else { return }
        saving = true
        // 어제 날짜로: 하루 용돈 계산(그날 아침 기준)에 바로 반영되게
        let y = Calendar.current.date(byAdding: .day, value: -1, to: Date())!
        let f = DateFormatter(); f.dateFormat = "yyyy-MM-dd"; f.timeZone = TimeZone(identifier: "Asia/Tokyo")
        for a in targets {
            let id = s(a["id"]), now = n(a["balance"])
            guard values[id] != start(a), let v = Double((values[id] ?? "").filter(\.isNumber)), v != now else { continue }   // 손대지 않은 통장은 그대로
            await outbox.save(kind: "money_tx", id: uuid(), data: txData("ADJUST", id, nil, v - now, item: "잔액 최신화", category: "잔액", date: f.string(from: y),
                                                                       memo: "\(Fmt.yen(now)) → \(Fmt.yen(v))"))
        }
        await done()
        dismiss()
    }
}

/// 생활비통장에서 나갈 돈(카드값 + 고정지출)과 넣을 돈만 (12/8 후기: 잔고·설명 글은 뺌 · 12/15: 버튼도 뺌)
struct NeedCard: View {
    let need: [String: Any]
    let w: [String: Any]
    var reload: (() async -> Void)? = nil

    var body: some View {
        let budget0 = w["budget"] as? [String: Any] ?? [:]
        // 넣을 돈 = 나갈 돈 모자란 만큼 + 용돈 자투리(천 엔 아래) — 급여통장 에는 남길 돈만 (12/1 · 12/14 후기)
        // 자투리는 월급이 급여통장 에 들어왔거나(평소 달: 생활비통장가 충분해도) 넣을 돈이 있을 때 같이 넣음
        let mainBal0 = n(arr(w["accounts"]).first { s($0["role"]) == "SAVE" }?["balance"])
        let salaryIn = mainBal0 >= n(budget0["mainKeep"]) + n(budget0["pocketCash"]) + n(budget0["pocketToLiving"]) && n(budget0["pocketToLiving"]) > 0
        let need0 = n(need["deposit"]), extra = (need0 > 0 || salaryIn) ? n(budget0["pocketToLiving"]) : 0
        let deposit = need0 + extra
        MCard {
            VStack(alignment: .leading, spacing: 2) {
                Text(L("생활비통장에서 나갈 돈")).font(.subheadline.weight(.semibold)).foregroundStyle(.secondary)
                Text(Fmt.yen(n(need["need"]))).font(.system(size: 40, weight: .heavy, design: .rounded)).monospacedDigit().oneLine()
            }
            HStack {
                Text(L("넣을 돈")).font(.headline)
                Spacer()
                Text(deposit > 0 ? Fmt.yen(deposit) : L("없음 ✓")).font(.title2.weight(.bold)).monospacedDigit().oneLine()
                    .foregroundStyle(deposit > 0 ? MCardTint.expense : MCardTint.income)
            }
            // 12/15 후기: '넣었어요·뺐어요' 버튼은 뺌 — 옮기기는 직접 하고, 용돈은 급여통장 잔고로 계산되니 기록 안 해도 하루 용돈은 맞음
        }
    }
}

/// 작은 글씨 줄 + 화살표 (누르면 다른 창)
func linkRow(_ title: String, _ value: String = "", icon: String = "chevron.right") -> some View {
    HStack {
        Text(title).font(.body.weight(.semibold))
        Spacer()
        if !value.isEmpty { Text(value).font(.subheadline.weight(.semibold)).monospacedDigit().foregroundStyle(.secondary).oneLine() }
        Image(systemName: icon).font(.footnote.weight(.bold)).foregroundStyle(.secondary)
    }
    .foregroundStyle(Palette.ink).padding(.vertical, 4).contentShape(Rectangle())
}

/// 지출 한 줄: 무엇을 · 어디서 · 분류. 누르면 고치기
struct TxRow: View {
    let t: [String: Any]
    var tap: () -> Void
    var body: some View {
        Button(action: tap) {
            HStack(alignment: .top) {
                VStack(alignment: .leading, spacing: 1) {
                    HStack(spacing: 4) {
                        Text(s(t["item"]).isEmpty ? L(s(t["category"])) : s(t["item"])).font(.subheadline.weight(.semibold)).lineLimit(1)
                        if t["_pending"] as? Bool == true { Text("📱").font(.caption2) }
                    }
                    Text([s(t["place"]), s(t["account"]), s(t["item"]).isEmpty ? "" : L(s(t["category"]))].filter { !$0.isEmpty }.joined(separator: " · "))
                        .font(.caption).foregroundStyle(.secondary).lineLimit(1)
                    let m = s(t["memo"])
                    if !m.isEmpty && m != "잠금화면" { Text(m).font(.caption).foregroundStyle(.secondary).lineLimit(1) }
                }
                Spacer()
                Text("−" + Fmt.yen(n(t["amount"]))).monospacedDigit().fontWeight(.semibold).fixedSize()
            }
            .foregroundStyle(Palette.ink).contentShape(Rectangle())
        }.buttonStyle(.plain)
    }
}

/// 쓰기: 하루 용돈 보고 바로 기록 (12/8: 통장 잔고·이번 주·설명 글은 빼고, 가게·무엇을·날짜는 '더 보기'로)
struct WalletTab: View {
    let w: [String: Any]
    var reload: () async -> Void
    @EnvironmentObject var outbox: Outbox
    @State private var amount = ""
    @State private var account = ""
    @State private var cat = "식비"
    @State private var catPicked = false
    @FocusState private var focus: Bool
    @State private var bump = 0
    @State private var editing: EditTarget? = nil
    @State private var showCamera = false
    @State private var showPhotos = false
    @State private var photo: PhotosPickerItem? = nil
    @State private var reading = false
    @State private var unreadable = false
    static let cats = ["식비", "카페·간식", "생활", "교통", "쇼핑", "술·담배", "데이트·선물", "취미", "병원", "기타"]
    /// 자주 가는 곳 (후기 11/29: 편의점·동키·드럭스토어·교무수퍼)
    static let places = ["편의점", "돈키호테", "드럭스토어", "교무수퍼", "다이소", "슈퍼", "온라인"]
    /// 맥이 알려 준 순서(최근 60일 많이 쓴 것부터). 맥이 꺼져 있으면 마지막으로 받은 순서, 그것도 없으면 기본 순서
    static func order(_ key: String, _ base: [String], _ w: [String: Any]? = JCache.cached("/api/wallet")) -> [String] {
        let o = (w?[key] as? [String]) ?? []
        return o.isEmpty ? base : o + base.filter { !o.contains($0) }
    }
    /// 직접 넣은 가게·분류가 목록에 없으면 끝에 붙여서 보이게
    static func withPicked(_ list: [String], _ picked: String) -> [String] {
        picked.isEmpty || list.contains(picked) ? list : list + [picked]
    }
    static func addMonth(_ ym: String, _ d: Int) -> String {
        let p = ym.split(separator: "-").compactMap { Int($0) }
        guard p.count == 2 else { return ym }
        let t = p[0] * 12 + (p[1] - 1) + d
        return String(format: "%04d-%02d", t / 12, t % 12 + 1)
    }

    var budget: [String: Any] { w["budget"] as? [String: Any] ?? [:] }
    var accounts: [[String: Any]] { arr(w["accounts"]).filter { s($0["kind"]) != "ENVELOPE" } }
    /// 바로 고르는 것: 현금 · 생활비통장 · 카드 (12/8 후기: 이름은 짧게, 12/9 후기: 이 순서). 나머지 통장은 '더 보기'에서
    var quickAccounts: [(name: String, id: String)] {
        [("현금", accounts.first { s($0["role"]) == "POCKET" } ?? accounts.first { s($0["kind"]) == "CASH" }),
         ("생활비통장", accounts.first { s($0["role"]) == "LIVING" }),
         ("카드", accounts.first { s($0["kind"]) == "CARD" }),
         ("스이카", accounts.first { s($0["id"]) == SuicaSheet.id })].compactMap { n, a in a.map { (L(n), s($0["id"])) } }   // 12/14: 스이카(교통카드)는 통장이 있을 때만
    }
    var value: Int { Int(amount.filter(\.isNumber)) ?? 0 }

    var body: some View {
        let daily = n(budget["daily"]), spend = n(budget["spend"])   // 안 올라간 지출은 liveWallet 이 이미 넣음
        let left = budget["monthLeft"] != nil ? n(budget["monthLeft"]) : n(budget["available"]) - spend
        // 아직 안 낸 카드값 (12/13 후기: 하루 용돈 위에, 있을 때만). 나가는 달 순서로 "12월 · 29일 결제 ¥12,345"
        let bills = arr(w["bills"]).filter { !(($0["paid"] as? Bool) ?? false) && n($0["amount"]) > 0 }.sorted { s($0["due_date"]) < s($1["due_date"]) }
        VStack(spacing: 12) {
            if !bills.isEmpty {
                MCard(title: "💳 \(L("카드값"))", tint: MCardTint.expense) {
                    ForEach(bills.indices, id: \.self) { i in
                        let d = s(bills[i]["due_date"])
                        row("\(Int(d.dropFirst(5).prefix(2)) ?? 0)\(L("월")) · \(Int(d.suffix(2)) ?? 0)\(L("일 결제"))", Fmt.yen(n(bills[i]["amount"])))
                    }
                    if bills.count > 1 {   // 12/13 후기: 밑에 총합
                        Divider()
                        row(L("총합"), Fmt.yen(bills.reduce(0) { $0 + n($1["amount"]) }), color: MCardTint.expense)
                    }
                }
            }
            MCard {
                VStack(alignment: .leading, spacing: 2) {
                    Text(L("하루 용돈")).font(.subheadline.weight(.semibold)).foregroundStyle(.secondary)
                    Text(Fmt.yen(daily - spend)).font(.system(size: 44, weight: .heavy, design: .rounded)).monospacedDigit().oneLine(0.4)
                        .foregroundStyle(daily - spend < 0 ? MCardTint.expense : Palette.ink)
                }
                row(L("이번 달 남은 돈"), Fmt.yen(left), color: left < 0 ? MCardTint.expense : nil)
            }
            MCard {
                HStack(spacing: 10) {   // 기록 버튼은 금액 옆: 숫자판이 떠도 가려지지 않게
                    MoneyField(placeholder: "¥ " + L("금액"), text: $amount).focused($focus)
                        .font(.system(size: 28, weight: .bold, design: .rounded))
                        .padding(.horizontal, 14).padding(.vertical, 10)
                        .background(soft, in: RoundedRectangle(cornerRadius: 14))
                    Button { Task { await save() } } label: {
                        Text(L("기록")).font(.headline).frame(width: 88, height: 54)
                            .background(Palette.ink.opacity(value > 0 ? 1 : 0.25), in: RoundedRectangle(cornerRadius: 14)).foregroundStyle(Palette.card)
                    }
                    .buttonStyle(PressStyle()).disabled(value <= 0 || account.isEmpty)
                }
                // 영수증 사진 → 폰 안에서 글자 읽기 → '영수증 확인' 창에 채워서 보여 줌 (12/9: 구독 없이 무료)
                // 고르는 메뉴는 버튼 바로 옆에 (12/9 후기: 화면 맨 아래에 떠서 어색함)
                Menu {
                    if UIImagePickerController.isSourceTypeAvailable(.camera) { Button(L("사진 찍기"), systemImage: "camera") { showCamera = true } }
                    Button(L("사진에서 고르기"), systemImage: "photo.on.rectangle") { showPhotos = true }
                } label: {
                    Label(reading ? L("영수증 읽는 중…") : L("영수증으로 기록"), systemImage: "doc.text.viewfinder")
                        .font(.subheadline.weight(.semibold)).frame(maxWidth: .infinity).frame(height: 44)
                        .background(soft, in: RoundedRectangle(cornerRadius: 12)).foregroundStyle(Palette.ink)
                }.buttonStyle(.plain).disabled(reading).simultaneousGesture(TapGesture().onEnded { focus = false })
                // 금액은 직접 입력 (12/8 후기: + 버튼은 안 씀) → 지출방법 → 분류 순서
                label(L("지출방법"))
                grid { ForEach(quickAccounts, id: \.id) { a in chip(a.name, account == a.id) { account = a.id; focus = false } } }   // 숫자판을 닫아야 분류 둘째 줄이 보임
                label(L("분류"))
                grid {
                    ForEach(topCats, id: \.self) { c in chip(L(c), cat == c) { cat = c; catPicked = true; focus = false } }
                    chip(L("더 보기"), false) { focus = false; editing = EditTarget(id: uuid(), t: draft, isNew: true) }
                }
            }
            .sensoryFeedback(.success, trigger: bump)
        }
        .contentShape(Rectangle()).onTapGesture { focus = false }   // 숫자 키보드엔 닫기가 없어서 빈 곳을 누르면 닫힘
        .sheet(item: $editing) { e in
            EditTxSheet(t: e.t, accounts: accounts, w: w, isNew: e.isNew, title: e.t["receipt"] != nil ? L("영수증 확인") : nil) { if e.isNew { amount = ""; bump += 1 }; await reload() }
        }
        .photosPicker(isPresented: $showPhotos, selection: $photo, matching: .images)
        .onChange(of: photo) { _, p in
            guard let p else { return }
            photo = nil
            Task { if let d = try? await p.loadTransferable(type: Data.self), let img = UIImage(data: d) { await readReceipt(img) } }
        }
        .fullScreenCover(isPresented: $showCamera) {
            CameraPicker { img in showCamera = false; if let img { Task { await readReceipt(img) } } }.ignoresSafeArea()
        }
        .alert(L("영수증 글자를 못 읽었어요"), isPresented: $unreadable) { Button(L("확인"), role: .cancel) {} } message: {
            Text(L("밝은 곳에서 영수증이 화면에 꽉 차게 다시 찍어 주세요"))
        }
        .task {
            // 처음 고른 분류 = 가장 많이 쓴 것
            if !catPicked, let first = Self.order("catOrder", Self.cats, w).first { cat = first }
            // 단축어(alfredapp://quick/wallet)로 열었으면 금액 칸에 바로 커서
            if AppRouter.shared.focusSpend { AppRouter.shared.focusSpend = false; try? await Task.sleep(for: .milliseconds(400)); focus = true }
        }
        .onAppear { if account.isEmpty { account = quickAccounts.first?.id ?? s(accounts.first?["id"]) } }
    }

    var soft: Color { Color.white.opacity(0.06) }
    var topCats: [String] { Array(Self.order("catOrder", Self.cats, w).prefix(5)) }

    /// 모든 버튼을 세 칸 · 같은 높이로 (12/8 후기: 레이아웃 맞추기)
    func grid<C: View>(@ViewBuilder _ c: () -> C) -> some View {
        LazyVGrid(columns: Array(repeating: GridItem(.flexible(), spacing: 8), count: 3), spacing: 8) { c() }
    }
    func label(_ title: String) -> some View { Text(title).font(.caption.weight(.semibold)).foregroundStyle(.secondary) }

    func chip(_ title: String, _ on: Bool, _ tap: @escaping () -> Void) -> some View {
        Button(action: tap) {
            Text(title).font(.subheadline.weight(.semibold)).lineLimit(1).minimumScaleFactor(0.7)
                .padding(.horizontal, 4).frame(maxWidth: .infinity).frame(height: 44)
                .background(on ? Palette.ink : soft, in: RoundedRectangle(cornerRadius: 12))
                .foregroundStyle(on ? Palette.card : Palette.ink)
        }.buttonStyle(.plain).accessibilityAddTraits(on ? .isSelected : [])
    }

    /// 읽은 영수증으로 '영수증 확인' 창 열기. 못 찾은 칸은 지금 고른 값(지출방법·분류)·오늘 그대로
    func readReceipt(_ img: UIImage) async {
        guard let cg = img.cgImage else { unreadable = true; return }
        reading = true
        let lines = await Receipt.read(cg, orientation: CGImagePropertyOrientation(img.imageOrientation))
        reading = false
        let r = Receipt.parse(lines)
        guard r.amount > 0 || !lines.isEmpty else { unreadable = true; return }
        let ids = Dictionary(uniqueKeysWithValues: quickAccounts.map { ($0.name, $0.id) })
        let acc = r.payment == "CARD" ? ids[L("카드")] : r.payment == "CASH" ? ids[L("현금")] : nil
        var t = draft
        t["amount"] = Double(r.amount); t["tx_date"] = r.date ?? todayStr; t["account_id"] = acc ?? account
        t["category"] = r.category ?? cat; t["place"] = r.place ?? ""; t["item"] = r.item ?? ""
        t["memo"] = Limit.cut(r.memo, Limit.memo); t["receipt"] = true
        editing = EditTarget(id: uuid(), t: t, isNew: true)
    }

    /// '더 보기' 창에 지금 넣던 값 그대로
    var draft: [String: Any] { ["kind": "EXPENSE", "tx_date": todayStr, "amount": Double(value), "account_id": account, "category": cat] }

    func save() async {
        let a = value
        guard a > 0 else { return }
        let acc = accounts.first { s($0["id"]) == account }
        let billMonth: JSONValue = s(acc?["kind"]) == "CARD" ? .string(Self.addMonth(String(todayStr.prefix(7)), 1)) : .null
        bump += 1
        // 칸을 먼저 비워서 다시 눌러도 두 번 적히지 않게 (12/3 후기: 맥 연결이 느릴 때 여러 번 눌러 중복)
        amount = ""; focus = false
        await outbox.save(kind: "money_tx", id: uuid(), data: [
            "tx_date": .string(todayStr), "kind": "EXPENSE", "account_id": .string(account), "to_account": .null,
            "amount": .number(Double(a)), "place": .null, "item": .null,
            "category": .string(cat), "essential": false, "planned": false, "bill_month": billMonth, "memo": .null])
        await reload()
    }
}

/// 지출 내역: 달마다 따로(‹ ›) · 분류별 합계 · 날짜별 목록. 줄을 누르면 고치기·지우기
struct HistorySheet: View {
    let w: [String: Any]
    @State var month: String
    var reload: () async -> Void
    @EnvironmentObject var outbox: Outbox
    @Environment(\.dismiss) private var dismiss
    @State private var editing: EditTarget? = nil
    @State private var openDays: Set<String> = []   // 12/13 후기: 날짜별은 접어서 짧게, 누르면 펼침

    var body: some View {
        let all = mergedTxs(w, outbox).filter { s($0["kind"]) == "EXPENSE" && s($0["tx_date"]) <= todayStr && ($0["planned"] as? Bool) != true }
        let spends = all.filter { s($0["tx_date"]).hasPrefix(month) }
        let sum = spends.reduce(0) { $0 + n($1["amount"]) }
        let days = Array(Set(spends.map { s($0["tx_date"]) })).sorted(by: >)
        let first = all.map { String(s($0["tx_date"]).prefix(7)) }.min() ?? month
        let byCat = Dictionary(grouping: spends) { s($0["category"]).isEmpty ? "기타" : s($0["category"]) }
            .map { (name: $0.key, v: $0.value.reduce(0) { $0 + n($1["amount"]) }) }.sorted { $0.v > $1.v }
        NavigationStack {
            ScrollView {
                VStack(spacing: 14) {
                    HStack {
                        Button { month = WalletTab.addMonth(month, -1) } label: { Image(systemName: "chevron.left").padding(10) }.disabled(month <= first)
                        Spacer()
                        Text("\(Int(month.suffix(2)) ?? 0)\(L("월"))  −\(Fmt.yen(sum))").font(.title2.weight(.bold)).monospacedDigit().oneLine()
                        Spacer()
                        Button { month = WalletTab.addMonth(month, 1) } label: { Image(systemName: "chevron.right").padding(10) }.disabled(month >= String(todayStr.prefix(7)))
                    }
                    .tint(Palette.ink)
                    if spends.isEmpty { Text(L("이 달은 지출이 없어요")).foregroundStyle(.secondary).padding(.top, 30) }
                    else {
                        MCard(title: L("분류별")) { ForEach(byCat, id: \.name) { c in row(L(c.name), Fmt.yen(c.v)) } }
                    }
                    if !days.isEmpty {
                        MCard(title: L("날짜별")) {
                            ForEach(days, id: \.self) { d in
                                let list = spends.filter { s($0["tx_date"]) == d }
                                let open = openDays.contains(d)
                                if d != days.first { Divider() }
                                Button {
                                    withAnimation(.easeInOut(duration: 0.2)) { if open { openDays.remove(d) } else { openDays.insert(d) } }
                                } label: {
                                    HStack(spacing: 8) {
                                        Text(d == todayStr ? L("오늘") : Fmt.shortDate(d)).fontWeight(.semibold).lineLimit(1)
                                        Text("\(list.count)\(L("건"))").font(.footnote).foregroundStyle(.secondary)
                                        Spacer(minLength: 4)
                                        Text("−" + Fmt.yen(list.reduce(0) { $0 + n($1["amount"]) })).monospacedDigit().fontWeight(.semibold).oneLine()
                                        Image(systemName: "chevron.down").font(.footnote.weight(.semibold)).foregroundStyle(.tertiary)
                                            .rotationEffect(.degrees(open ? 180 : 0))
                                    }.contentShape(Rectangle())
                                }.buttonStyle(.plain).foregroundStyle(Palette.ink)
                                if open {
                                    ForEach(list.indices, id: \.self) { i in TxRow(t: list[i]) { editing = EditTarget(id: s(list[i]["id"]), t: list[i]) } }
                                        .padding(.leading, 10)
                                }
                            }
                        }
                    }
                }
                .padding(.horizontal, 16).padding(.bottom, 30)
            }
            .scrollIndicators(.hidden)
            .background(AlfredBackground())
            .navigationTitle(L("지출 내역")).navigationBarTitleDisplayMode(.inline)
            .toolbar { ToolbarItem(placement: .confirmationAction) { Button(L("닫기")) { dismiss() } } }
            .sheet(item: $editing) { e in
                EditTxSheet(t: e.t, accounts: arr(w["accounts"]).filter { s($0["kind"]) != "ENVELOPE" }, w: w) { await reload() }
            }
        }
    }
}

struct EditTarget: Identifiable { let id: String; var t: [String: Any]; var isNew = false }

/// 지출 고치기: 금액·무엇으로·무엇을·어디서·분류·날짜·메모. 같은 id 로 다시 저장 (12/2)
struct EditTxSheet: View {
    let t: [String: Any]
    let accounts: [[String: Any]]
    let w: [String: Any]
    var isNew = false   // 쓰기의 더 보기: 자세히 적어서 새로 기록
    var title: String? = nil   // 영수증으로 채운 창은 '영수증 확인'
    var ahead = false          // 예상외 지출: 앞날 날짜도 고를 수 있음 (그날까지는 '예정')
    var done: () async -> Void
    @EnvironmentObject var outbox: Outbox
    @Environment(\.dismiss) private var dismiss
    @State private var amount = ""
    @State private var saving = false
    @State private var account = ""
    @State private var item = ""
    @State private var place = ""
    @State private var cat = ""
    @State private var memo = ""
    @State private var date = Date()
    @State private var essential = false
    @State private var ask: String? = nil
    @State private var newName = ""
    @State private var confirmDelete = false
    static let addTag = "＋__add"

    static func day(_ d: Date) -> String {
        let f = DateFormatter(); f.calendar = Calendar(identifier: .gregorian); f.timeZone = TimeZone(identifier: "Asia/Tokyo"); f.dateFormat = "yyyy-MM-dd"
        return f.string(from: d)
    }
    static func parse(_ s: String) -> Date? {
        let f = DateFormatter(); f.calendar = Calendar(identifier: .gregorian); f.timeZone = TimeZone(identifier: "Asia/Tokyo"); f.dateFormat = "yyyy-MM-dd"
        return f.date(from: s)
    }

    var body: some View {
        NavigationStack {
            Form {
                Section {
                    MoneyField(text: $amount).font(.system(size: 30, weight: .bold, design: .rounded))
                    Picker(L("무엇으로"), selection: $account) { ForEach(accounts.indices, id: \.self) { i in Text(s(accounts[i]["name"])).tag(s(accounts[i]["id"])) } }
                    TextField(L("무엇을"), text: $item).limit($item, Limit.item)
                    Picker(L("어디서"), selection: $place) {
                        Text(L("안 적음")).tag("")
                        ForEach(WalletTab.withPicked(WalletTab.order("placeOrder", WalletTab.places, w), place), id: \.self) { Text(L($0)).tag($0) }
                        Text(L("＋ 새 가게…")).tag(Self.addTag)
                    }
                    Picker(L("분류"), selection: $cat) {
                        ForEach(WalletTab.withPicked(WalletTab.order("catOrder", WalletTab.cats, w), cat), id: \.self) { Text(L($0)).tag($0) }
                        Text(L("＋ 새 분류…")).tag(Self.addTag)
                    }
                    DatePicker(L("날짜"), selection: $date, in: ...(ahead ? Date.distantFuture : Date()), displayedComponents: .date)
                    Toggle(L("꼭 필요한 지출"), isOn: $essential)
                    TextField(L("메모"), text: $memo).limit($memo, Limit.memo)
                }
                if !isNew {
                    Section { Button(L("이 지출 지우기"), role: .destructive) { confirmDelete = true } }
                }
            }
            .navigationTitle(title ?? (isNew ? L("자세히 기록") : L("지출 고치기")))
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) { Button(L("취소")) { dismiss() } }
                ToolbarItem(placement: .confirmationAction) { Button(L("저장")) { Task { await save() } }.disabled(saving || (Int(amount.filter(\.isNumber)) ?? 0) <= 0) }
            }
            .onChange(of: place) { old, v in if v == Self.addTag { place = old; ask = "place" } }
            .onChange(of: cat) { old, v in if v == Self.addTag { cat = old; ask = "cat" } }
            .alert(ask == "cat" ? L("새 분류") : L("새 가게"), isPresented: Binding(get: { ask != nil }, set: { if !$0 { ask = nil } })) {
                TextField(ask == "cat" ? L("예: 경조사") : L("예: 마츠모토키요시"), text: $newName)
                Button(L("확인")) {
                    let v = newName.trimmingCharacters(in: .whitespaces)
                    if !v.isEmpty { if ask == "cat" { cat = Limit.cut(v, Limit.category) } else { place = Limit.cut(v, Limit.place) } }
                    newName = ""; ask = nil
                }
                Button(L("취소"), role: .cancel) { newName = ""; ask = nil }
            }
            .alert(L("이 지출을 지울까요?"), isPresented: $confirmDelete) {
                Button(L("지우기"), role: .destructive) { Task { await save(delete: true) } }
                Button(L("취소"), role: .cancel) {}
            }
            .onAppear {
                amount = n(t["amount"]) > 0 ? Fmt.commas(String(format: "%.0f", n(t["amount"]))) : ""
                account = s(t["account_id"]); item = s(t["item"]); place = s(t["place"]); cat = s(t["category"]).isEmpty ? "기타" : s(t["category"])
                memo = s(t["memo"]); essential = (t["essential"] as? Bool) ?? false
                date = Self.parse(s(t["tx_date"])) ?? Date()
            }
        }
    }

    func save(delete: Bool = false) async {
        guard !saving else { return }
        saving = true
        let acc = accounts.first { s($0["id"]) == account }
        let d = Self.day(date)
        var billMonth: JSONValue = .null
        if s(acc?["kind"]) == "CARD" {
            // 카드: 계좌·날짜를 안 바꿨으면 원래 청구 달 그대로, 바꿨으면 쓴 날 다음 달
            if account == s(t["account_id"]), d == s(t["tx_date"]), !s(t["bill_month"]).isEmpty { billMonth = .string(s(t["bill_month"])) }
            else if let dt = Self.parse(d), let nx = Calendar(identifier: .gregorian).date(byAdding: .month, value: 1, to: dt) { billMonth = .string(String(Self.day(nx).prefix(7))) }
        }
        let opt: (String) -> JSONValue = { $0.trimmingCharacters(in: .whitespaces).isEmpty ? .null : .string($0.trimmingCharacters(in: .whitespaces)) }
        await outbox.save(kind: "money_tx", id: isNew ? uuid() : s(t["id"]), data: [
            "tx_date": .string(d), "kind": .string(s(t["kind"]).isEmpty ? "EXPENSE" : s(t["kind"])), "account_id": .string(account), "to_account": .null,
            "amount": .number(Double(Int(amount.filter(\.isNumber)) ?? 0)), "place": opt(place), "item": opt(item),
            "category": .string(cat), "essential": .bool(essential), "planned": .bool(ahead ? d > todayStr : (t["planned"] as? Bool) ?? false), "bill_month": billMonth, "memo": opt(memo)],
                          deleted: delete)
        await done()
        dismiss()
    }
}

// ───── 고정지출 ─────
/// 엑셀 가계부처럼 수입 → 고정지출 순서로, 제목 옆에 합계. 낸 것은 '지불 완료'로 접음 (12/8)
struct MonthTab: View {
    let w: [String: Any]
    var reload: () async -> Void
    var openHistory: (String) -> Void
    @EnvironmentObject var outbox: Outbox
    @State private var offset = 0   // 0 = 이번 달, -1 = 지난달 …
    @State private var payBill: [String: Any]? = nil    // 체크할 카드값
    @State private var showDone = false
    // 12/9: 구독 없이 직접 — 이번 달 금액 고치기(고정 항목·카드값) · 끝내기 · 추가
    @State private var amountEdit: [String: Any]? = nil
    @State private var amountText = ""
    @State private var stopTarget: [String: Any]? = nil
    @State private var showAdd = false
    @State private var failMsg: String? = nil
    @State private var extraEdit: EditTarget? = nil   // 예상외 지출 쓰기·고치기

    /// 고정지출 한 줄: 고정 지출 또는 카드값
    struct Out: Identifiable { let id: String; let day: Int; let krw: Bool; let paid: Bool; let bill: Bool; let raw: [String: Any] }

    /// 폰에 남아 있던 게 지난달 자료면(맥 연결 전 새 달 시작) 체크는 비우고 금액은 예상으로 (후기 12/1: 아무것도 안 했는데 다 체크돼 있음)
    func fixedNow(_ f: [String: Any]) -> [String: Any] {
        let month = String(todayStr.prefix(7))
        guard !s(w["today"]).hasPrefix(month) else { return f }
        var o = f
        o["paid"] = false; o["paid_date"] = nil; o["estimated"] = true
        o["amount"] = f["base_amount"] ?? f["amount"]
        o["pay_id"] = "\(month):\(s(f["id"]))"
        return o
    }

    /// 체크하는 줄 (고정 항목·카드값 같은 모양)
    func checkRow(_ name: String, day: Int, amount: String, paid: Bool, est: Bool, color: Color, _ tap: @escaping () -> Void) -> some View {
        Button(action: tap) {
            HStack(spacing: 12) {
                Image(systemName: paid ? "checkmark.circle.fill" : "circle").font(.system(size: 26)).foregroundStyle(paid ? MCardTint.income : .secondary)
                VStack(alignment: .leading, spacing: 1) {
                    Text(name).foregroundStyle(color).strikethrough(paid).opacity(paid ? 0.6 : 1).lineLimit(2).multilineTextAlignment(.leading)
                    if day > 0 { Text("\(day)\(L("일"))").font(.caption2).foregroundStyle(.secondary) }
                }
                Spacer()
                if est { Text(L("예상")).font(.caption2.weight(.semibold)).foregroundStyle(.secondary) }
                Text(amount).monospacedDigit().fixedSize().foregroundStyle(est || paid ? Color.secondary : color)
            }
            .font(.body).foregroundStyle(Palette.ink).padding(.vertical, 5).contentShape(Rectangle())
        }.buttonStyle(.plain)
    }

    func fixedRow(_ f: [String: Any]) -> some View {
        let paid = (f["paid"] as? Bool) ?? false
        let est = !paid && ((f["estimated"] as? Bool) ?? false) && n(f["amount"]) > 0
        return checkRow(s(f["name"]), day: Int(n(f["pay_day"])), amount: (s(f["currency"]) == "KRW" ? Fmt.won(n(f["amount"])) : Fmt.yen(n(f["amount"]))),
                        paid: paid, est: est, color: Palette.ink) { Task { await togglePay(f) } }   // 공과금 금액은 가계부 표에서 고친 값을 씀 (12/1 후기)
            // 꾹 누르면: 이번 달 금액 고치기 · 끝내기 (12/9: 월급·관리비가 달마다 다를 때, 구독 해지할 때)
            .contextMenu {
                Button(L("이번 달 금액 고치기"), systemImage: "pencil") { editAmount(f) }
                Button(L("끝내기 (해지·그만 냄)"), systemImage: "xmark.circle", role: .destructive) { stopTarget = f }
            }
    }

    func editAmount(_ x: [String: Any]) { amountText = n(x["amount"]) > 0 ? String(format: "%.0f", n(x["amount"])) : ""; amountEdit = x }

    @ViewBuilder func outRow(_ o: Out) -> some View {
        if o.bill {
            checkRow("\(Int(s(o.raw["bill_month"]).suffix(2)) ?? 0)\(L("월 카드값"))", day: o.day, amount: Fmt.yen(n(o.raw["amount"])), paid: o.paid, est: false, color: MCardTint.expense) { payBill = o.raw }
                .contextMenu { Button(L("카드값 금액 고치기 (명세서)"), systemImage: "pencil") { editAmount(o.raw) } }
        } else { fixedRow(o.raw) }
    }

    var ym: String { WalletTab.addMonth(String(todayStr.prefix(7)), offset) }

    var body: some View {
        let txs = mergedTxs(w, outbox).filter { s($0["tx_date"]).hasPrefix(ym) && !((($0["planned"] as? Bool) ?? false)) }
        let income = txs.filter { s($0["kind"]) == "INCOME" }
        VStack(spacing: 12) {
            HStack {
                Button { offset -= 1 } label: { Image(systemName: "chevron.left").padding(10) }
                Spacer()
                Text((ym.prefix(4) != todayStr.prefix(4) ? "\(ym.prefix(4))년 " : "") + "\(Int(ym.suffix(2)) ?? 0)월").font(.title2.weight(.bold))
                Spacer()
                Button { offset += 1 } label: { Image(systemName: "chevron.right").padding(10) }.disabled(offset >= 1).opacity(offset >= 1 ? 0.25 : 1)   // 다음 달은 미리 보기까지
            }
            .foregroundStyle(Palette.ink)
            if offset == 0 { now(income) }
            else if offset > 0 {
                // 다음 달 미리 보기 (체크는 그 달이 되면)
                let nx = w["nextNeed"] as? [String: Any] ?? [:]
                let items = arr(nx["items"]), ni = arr(w["nextIncome"]).filter { s($0["currency"]) != "KRW" }
                MCard(title: L("수입"), trailing: Fmt.yen(ni.reduce(0) { $0 + n($1["amount"]) }), tint: MCardTint.excelIn) {
                    ForEach(ni.indices, id: \.self) { i in row(s(ni[i]["name"]), Fmt.yen(n(ni[i]["amount"]))) }
                    if ni.isEmpty { Text("—").foregroundStyle(.secondary) }
                }
                MCard(title: L("고정지출"), trailing: Fmt.yen(n(nx["need"])), tint: MCardTint.expense) {
                    ForEach(items.indices, id: \.self) { i in
                        let name = s(items[i]["name"])
                        row("\(Fmt.shortDate(s(items[i]["due"])))  \(name)", Fmt.yen(n(items[i]["amount"])), color: name.contains("카드값") ? MCardTint.expense : nil)
                    }
                }
                extraAndPocket(ni.reduce(0) { $0 + n($1["amount"]) }, n(nx["need"]))
            } else {
                // 지난달: 수입 · 쓴 돈
                MCard(title: L("수입"), trailing: Fmt.yen(income.reduce(0) { $0 + n($1["amount"]) }), tint: MCardTint.excelIn) {
                    if income.isEmpty { Text("—").foregroundStyle(.secondary) }
                    ForEach(income.indices, id: \.self) { i in row(s(income[i]["item"]).isEmpty ? L("수입") : s(income[i]["item"]), Fmt.yen(n(income[i]["amount"]))) }
                }
                MCard {
                    Button { openHistory(ym) } label: { linkRow(L("지출 내역"), "−" + Fmt.yen(txs.filter { s($0["kind"]) == "EXPENSE" }.reduce(0) { $0 + n($1["amount"]) })) }.buttonStyle(.plain)
                }
            }
        }
        .alert(((payBill?["paid"] as? Bool) ?? false) ? L("카드값 체크를 풀까요?") : L("카드값이 나갔나요?"), isPresented: Binding(get: { payBill != nil }, set: { if !$0 { payBill = nil } })) {
            Button(((payBill?["paid"] as? Bool) ?? false) ? L("체크 풀기") : L("나갔어요")) { if let b = payBill { Task { await toggleBill(b) } }; payBill = nil }
            Button(L("금액 고치기")) { if let b = payBill { editAmount(b) }; payBill = nil }
            Button(L("취소"), role: .cancel) { payBill = nil }
        } message: { Text(payBill.map { "\(Fmt.yen(n($0["amount"]))) · \(L("생활비통장")) → \(s($0["account"]))" } ?? "") }
        .alert(amountEdit?["bill_month"] != nil ? L("카드값 금액") : L("이번 달 금액"), isPresented: Binding(get: { amountEdit != nil }, set: { if !$0 { amountEdit = nil } })) {
            TextField(L("금액"), text: $amountText).keyboardType(.numberPad)
            Button(L("저장")) { if let x = amountEdit, let v = Double(amountText.filter(\.isNumber)) { Task { await saveAmount(x, v) } }; amountEdit = nil }
            Button(L("취소"), role: .cancel) { amountEdit = nil }
        } message: { Text(amountEdit.map { $0["bill_month"] != nil ? L("카드 명세서에 나온 금액") : s($0["name"]) } ?? "") }
        .alert(L("이 항목을 끝낼까요?"), isPresented: Binding(get: { stopTarget != nil }, set: { if !$0 { stopTarget = nil } })) {
            if let f = stopTarget, !((f["paid"] as? Bool) ?? false) { Button(L("이번 달부터 안 나감"), role: .destructive) { Task { await stop(f, String(todayStr.prefix(7))) }; stopTarget = nil } }
            if let f = stopTarget { Button(L("다음 달부터 안 나감"), role: .destructive) { Task { await stop(f, WalletTab.addMonth(String(todayStr.prefix(7)), 1)) }; stopTarget = nil } }
            Button(L("취소"), role: .cancel) { stopTarget = nil }
        } message: { Text(stopTarget.map { "\(s($0["name"])) · \(L("지난 기록은 그대로 남아요")) " } ?? "") }
        .alert(failMsg ?? "", isPresented: Binding(get: { failMsg != nil }, set: { if !$0 { failMsg = nil } })) { Button(L("확인"), role: .cancel) {} }
        .sheet(item: $extraEdit) { e in
            EditTxSheet(t: e.t, accounts: arr(w["accounts"]).filter { s($0["kind"]) != "ENVELOPE" }, w: w, isNew: e.isNew, title: L("예상외 지출"), ahead: true) { await reload() }
        }
        .sheet(isPresented: $showAdd) { AddFixedSheet(accounts: arr(w["accounts"]).filter { s($0["kind"]) != "ENVELOPE" }) { await reload() } }
    }

    /// 이번 달 금액: 카드값은 명세서 금액, 고정 항목은 그 달 기록(체크했으면 지갑 거래도 같은 금액으로)
    func saveAmount(_ x: [String: Any], _ v: Double) async {
        if x["bill_month"] != nil {
            let card = s(x["account_id"]), bm = s(x["bill_month"]), paid = (x["paid"] as? Bool) ?? false
            await outbox.save(kind: "money_bill", id: (x["bill_id"] as? String) ?? "bill-\(card)-\(bm)", data: [
                "account_id": .string(card), "bill_month": .string(bm), "due_date": .string(s(x["due_date"])), "amount": .number(v),
                "paid": .bool(paid), "reserved": .number(n(x["reserved"])), "memo": (x["memo"] as? String).map { .string($0) } ?? .null])
            if paid {   // 이미 냈으면 결제 이체도 같은 금액으로
                let date = todayStr < s(x["due_date"]) ? todayStr : s(x["due_date"])
                await outbox.save(kind: "money_tx", id: "billtx-\(bm)-\(card)", data: ["tx_date": .string(date), "kind": "TRANSFER", "account_id": .string(s(x["pay_account"])),
                    "to_account": .string(card), "amount": .number(v), "place": .null, "item": .string("\(bm) 카드값 결제"), "category": "카드값",
                    "essential": true, "planned": false, "bill_month": .null, "memo": .null])
            }
            // 명세서와 적은 카드 지출의 차이는 '카드값 차이' 한 줄로 맞춤 (12/13: 혼자 명세 금액을 고쳐도 데이터 점검이 안 틀어지게)
            let diffs = arr(w["txs"]).filter { s($0["bill_month"]) == bm && s($0["account_id"]) == card && s($0["item"]).hasPrefix("카드값 차이") }
            let recorded = n(x["usage"]) - diffs.reduce(0) { $0 + n($1["amount"]) }
            let gap = v - recorded
            let did = diffs.first.map { s($0["id"]) } ?? "carddiff-\(bm)-\(card)"
            let ddate = diffs.first.map { s($0["tx_date"]) } ?? todayStr
            for extra in diffs.dropFirst() { await outbox.save(kind: "money_tx", id: s(extra["id"]), data: txData("EXPENSE", card, nil, n(extra["amount"]), item: s(extra["item"]), category: "기타", date: s(extra["tx_date"])), deleted: true) }
            if gap > 0 || !diffs.isEmpty {
                var d: [String: JSONValue] = ["tx_date": .string(ddate), "kind": "EXPENSE", "account_id": .string(card), "to_account": .null,
                    "amount": .number(max(gap, 1)), "place": .null, "item": .string("카드값 차이 (명세서 − 적은 것)"), "category": "기타",
                    "essential": true, "planned": false, "bill_month": .string(bm),
                    "memo": .string("명세 \(Fmt.yen(v)) − 기록 \(Fmt.yen(recorded)) = \(Fmt.yen(gap))")]
                if gap <= 0 { d["amount"] = .number(max(n(diffs.first?["amount"]), 1)) }
                await outbox.save(kind: "money_tx", id: did, data: d, deleted: gap <= 0)
            }
            await reload()
        } else {
            var f = x; f["paid"] = !((x["paid"] as? Bool) ?? false)   // togglePay 가 뒤집으니 미리 반대로 → 체크 상태 그대로 금액만
            await togglePay(f, amount: v, keepDate: s(x["paid_date"]))
        }
    }

    /// 끝내기: 맥에 바로 보냄 (그 달 전 기록은 남고, 그 달부터 목록에서 빠짐)
    func stop(_ f: [String: Any], _ from: String) async {
        var r = Api.request("/api/money/fixed-stop?fixedId=\(s(f["id"]).addingPercentEncoding(withAllowedCharacters: .urlQueryAllowed) ?? "")&ym=\(from)")
        r.httpMethod = "POST"
        let ok = ((try? await URLSession.shared.data(for: r))?.1 as? HTTPURLResponse)?.statusCode == 200
        if ok { await reload() } else { failMsg = L("맥에 연결됐을 때 다시 해 주세요 (집 와이파이 · 맥 켜짐)") }
    }

    // ───── 예상외 지출 · 용돈 (체크하는 줄이 아니라 자동으로 계산해서 보여 주는 칸) ─────
    /// 그 달의 예상외 지출: '꼭 필요한 지출'로 적은 것 (고정 항목·카드값 체크로 생긴 기록은 빼고). 앞날 날짜면 '예정'
    func extras(_ ym: String) -> [[String: Any]] {
        mergedTxs(w, outbox).filter { t in
            let id = s(t["id"])
            return s(t["kind"]) == "EXPENSE" && (t["essential"] as? Bool) == true && s(t["tx_date"]).hasPrefix(ym)
                && !["fxtx-", "billtx-", "carddiff-"].contains(where: id.hasPrefix) && !s(t["item"]).hasPrefix("카드값 차이")
        }.sorted { s($0["tx_date"]) < s($1["tx_date"]) }
    }

    /// 용돈 = 수입 − 고정지출 − 예상외 지출. 카드로 낸 예상외 지출은 다음 달 카드값으로 나가니 여기서는 안 뺌 (두 번 빼지 않게)
    @ViewBuilder func extraAndPocket(_ sumIn: Double, _ sumOut: Double) -> some View {
        let cards = Set(arr(w["accounts"]).filter { s($0["kind"]) == "CARD" }.map { s($0["id"]) })
        let list = extras(ym), sum = list.reduce(0) { $0 + (cards.contains(s($1["account_id"])) ? 0 : n($1["amount"])) }
        let pocket = sumIn - sumOut - sum
        MCard(title: L("예상외 지출"), trailing: Fmt.yen(sum), tint: MCardTint.expense) {
            ForEach(list.indices, id: \.self) { i in
                let t = list[i], card = cards.contains(s(t["account_id"])), plan = (t["planned"] as? Bool) == true
                Button { extraEdit = EditTarget(id: s(t["id"]), t: t) } label: {
                    HStack(spacing: 12) {
                        VStack(alignment: .leading, spacing: 1) {
                            Text([s(t["item"]), s(t["place"]), L(s(t["category"]))].first { !$0.isEmpty } ?? L("지출")).lineLimit(2).multilineTextAlignment(.leading)
                            Text([Fmt.shortDate(s(t["tx_date"])), plan ? L("예정") : "", card ? L("다음 달 카드값으로") : ""].filter { !$0.isEmpty }.joined(separator: " · "))
                                .font(.caption2).foregroundStyle(plan && s(t["tx_date"]) < todayStr ? MCardTint.expense : .secondary)
                        }
                        Spacer()
                        Text(Fmt.yen(n(t["amount"]))).monospacedDigit().fixedSize().foregroundStyle(plan || card ? Color.secondary : Palette.ink)
                    }
                    .font(.body).foregroundStyle(Palette.ink).padding(.vertical, 5).contentShape(Rectangle())
                }.buttonStyle(.plain)
            }
            Button {
                let pay = arr(w["accounts"]).first { s($0["role"]) == "POCKET" } ?? arr(w["accounts"]).first
                extraEdit = EditTarget(id: "new", t: ["kind": "EXPENSE", "tx_date": ym == String(todayStr.prefix(7)) ? todayStr : "\(ym)-01", "account_id": s(pay?["id"]), "category": "기타", "essential": true], isNew: true)
            } label: { linkRow(L("＋ 추가"), icon: "plus.circle") }.buttonStyle(.plain)
        }
        MCard {
            HStack(alignment: .firstTextBaseline) {
                VStack(alignment: .leading, spacing: 2) {
                    Text(L("용돈")).font(.headline)
                    Text(L("수입 − 고정지출 − 예상외 지출")).font(.caption2).foregroundStyle(.secondary)
                }
                Spacer()
                Text((pocket < 0 ? "−" : "") + Fmt.yen(abs(pocket))).font(.title2.weight(.heavy)).monospacedDigit().oneLine().foregroundStyle(pocket < 0 ? MCardTint.expense : Palette.ink)
            }
            .foregroundStyle(Palette.ink)
        }
    }

    @ViewBuilder func now(_ income: [[String: Any]]) -> some View {
        let fixed = arr(w["fixed"]).map(fixedNow)
        let ins = fixed.filter { s($0["flow"]) == "IN" }
        let bills = arr(w["bills"]).filter { s($0["due_date"]).hasPrefix(String(todayStr.prefix(7))) }   // 이번 달에 나가는 카드값
        let outs = (fixed.filter { s($0["flow"]) != "IN" }.map { Out(id: s($0["id"]), day: Int(n($0["pay_day"])), krw: s($0["currency"]) == "KRW", paid: ($0["paid"] as? Bool) ?? false, bill: false, raw: $0) }
            + bills.map { Out(id: "bill-\(s($0["account_id"]))-\(s($0["bill_month"]))", day: Int(s($0["due_date"]).suffix(2)) ?? 0, krw: false, paid: ($0["paid"] as? Bool) ?? false, bill: true, raw: $0) })
            .sorted { ($0.day == 0 ? 99 : $0.day) < ($1.day == 0 ? 99 : $1.day) }   // 나가는 날 순서
        if let need = w["livingNeed"] as? [String: Any] { NeedCard(need: need, w: w, reload: reload) }
        // 고정 항목이 아닌 수입 (체크로 생긴 fxtx- 기록은 빼고)
        let other = income.filter { !s($0["id"]).hasPrefix("fxtx-") }
        let yenIn = ins.filter { s($0["currency"]) != "KRW" }, wonIn = ins.filter { s($0["currency"]) == "KRW" }
        let yen = outs.filter { !$0.krw }, won = outs.filter(\.krw)
        MCard(title: L("수입"), trailing: Fmt.yen(yenIn.reduce(0) { $0 + n($1["amount"]) } + other.reduce(0) { $0 + n($1["amount"]) }), tint: MCardTint.excelIn) {
            ForEach(yenIn.indices, id: \.self) { fixedRow(yenIn[$0]) }
            ForEach(other.indices, id: \.self) { i in row(s(other[i]["item"]).isEmpty ? L("수입") : s(other[i]["item"]), Fmt.yen(n(other[i]["amount"]))) }
            if yenIn.isEmpty && other.isEmpty { Text("—").foregroundStyle(.secondary) }
        }
        let todo = yen.filter { !$0.paid }, done = yen.filter(\.paid)
        MCard(title: L("고정지출"), trailing: Fmt.yen(yen.reduce(0) { $0 + n($1.raw["amount"]) }), tint: MCardTint.expense) {
            if todo.isEmpty { Text(L("이번 달은 다 냈어요 ✅")).foregroundStyle(.secondary) }
            ForEach(todo) { outRow($0) }
            // 새 고정지출·한 번만 나가는 돈(기부 같은) 추가 · 꾹 누르면 금액 고치기·끝내기 (12/9: 구독 없이 직접)
            Button { showAdd = true } label: { linkRow(L("＋ 추가"), L("꾹 누르면 고치기·끝내기"), icon: "plus.circle") }.buttonStyle(.plain)
            if !done.isEmpty {
                Button { withAnimation(.snappy) { showDone.toggle() } } label: { linkRow("\(L("지불 완료")) \(done.count)\(L("개"))", icon: showDone ? "chevron.up" : "chevron.down") }.buttonStyle(.plain)
                if showDone {
                    ForEach(done) { outRow($0) }
                }
            }
        }
        extraAndPocket((yenIn + other).reduce(0) { $0 + n($1["amount"]) }, yen.reduce(0) { $0 + n($1.raw["amount"]) })
        // 원화는 엔화와 섞지 않고 맨 아래 따로 (12/8 후기). 원화 수입은 있을 때만 · 몇 줄 안 되니 접지 않고 체크만
        if !wonIn.isEmpty {
            MCard(title: "🇰🇷 \(L("원화 수입"))", trailing: Fmt.won(wonIn.reduce(0) { $0 + n($1["amount"]) }), tint: MCardTint.excelIn) { ForEach(wonIn.indices, id: \.self) { fixedRow(wonIn[$0]) } }
        }
        if !won.isEmpty {
            MCard(title: "🇰🇷 \(L("원화 고정지출"))", trailing: Fmt.won(won.reduce(0) { $0 + n($1.raw["amount"]) }), tint: MCardTint.expense) { ForEach(won) { outRow($0) } }
        }
    }

    /// 카드값 체크: 생활비통장 → 카드 이체(결제) 기록 + 명세서 '냈음' (다시 누르면 둘 다 되돌림)
    func toggleBill(_ b: [String: Any]) async {
        let paid = !((b["paid"] as? Bool) ?? false)
        let card = s(b["account_id"]), from = s(b["pay_account"]), bm = s(b["bill_month"])
        let date = todayStr < s(b["due_date"]) ? todayStr : s(b["due_date"])
        let tx: [String: JSONValue] = ["tx_date": .string(date), "kind": .string("TRANSFER"), "account_id": .string(from), "to_account": .string(card),
                                       "amount": .number(n(b["amount"])), "place": .null, "item": .string("\(bm) 카드값 결제"), "category": .string("카드값"),
                                       "essential": true, "planned": false, "bill_month": .null, "memo": .null]
        await outbox.save(kind: "money_tx", id: "billtx-\(bm)-\(card)", data: tx, deleted: !paid)
        let bid = (b["bill_id"] as? String) ?? "bill-\(card)-\(bm)"
        await outbox.save(kind: "money_bill", id: bid, data: [
            // 명세서 금액은 그대로 (amount 에는 아직 명세서에 없는 예정 사용이 더해져 있을 수 있음) · 메모도 그대로
            "account_id": .string(card), "bill_month": .string(bm), "due_date": .string(s(b["due_date"])),
            "amount": .number((b["statement"] as? Bool) == true ? n(b["confirmed"]) : n(b["amount"])),
            "paid": .bool(paid), "reserved": .number(n(b["reserved"])), "memo": (b["memo"] as? String).map { .string($0) } ?? .null])
        await reload()
    }

    /// 고정 항목 체크: 그 달 기록 + (엔화·계좌가 있으면) 잔액에 반영되는 거래도 같이
    func togglePay(_ f: [String: Any], amount override: Double? = nil, keepDate: String = "") async {
        let paid = !((f["paid"] as? Bool) ?? false)
        let ym = String(todayStr.prefix(7))
        // 체크하는 날짜 = 오늘 (12/2: 체크를 풀었다 다시 하면 예전 날짜가 남아 있던 것 고침) · 풀면 날짜도 비움 · 금액만 고칠 땐 원래 날짜
        let date: String? = paid ? (keepDate.isEmpty ? todayStr : keepDate) : nil
        let txDate = (f["paid_date"] as? String) ?? todayStr   // 지울 거래의 날짜
        let amount = override ?? n(f["amount"])
        await outbox.save(kind: "money_fixed_pay", id: s(f["pay_id"]), data: [
            "month": .string(ym), "fixed_id": .string(s(f["id"])), "amount": .number(amount), "paid": .bool(paid),
            "paid_date": date.map { .string($0) } ?? .null, "memo": .null])
        // 카드로 나가는 항목은 카드 명세서로 들어오니 체크만 (지갑 거래는 안 만듦: 두 번 세지 않게)
        let isCard = arr(w["accounts"]).contains { s($0["id"]) == s(f["account_id"]) && s($0["kind"]) == "CARD" }
        if s(f["currency"]) == "JPY", !isCard, let acc = f["account_id"] as? String, amount > 0 {
            let income = s(f["flow"]) == "IN"
            let tx: [String: JSONValue] = ["tx_date": .string(date ?? txDate), "kind": .string(income ? "INCOME" : "EXPENSE"), "account_id": .string(acc),
                                           "to_account": .null, "amount": .number(amount), "place": .null, "item": .string(s(f["name"])),
                                           "category": .string(s(f["category"]).isEmpty ? (income ? "수입" : "고정 지출") : s(f["category"])),
                                           "essential": true, "planned": false, "bill_month": .null, "memo": .string(income ? "고정 수입" : "고정 지출")]
            await outbox.save(kind: "money_tx", id: "fxtx-\(ym)-\(s(f["id"]))", data: tx, deleted: !paid)
        }
        await reload()
    }
}

enum MCardTint {
    static let income = Color(red: 0.36, green: 0.77, blue: 0.59)
    static let expense = Color(red: 0.94, green: 0.5, blue: 0.53)
    static let excelIn = Color(red: 0.44, green: 0.69, blue: 0.96)   // 엑셀 가계부의 수입 제목 색(파랑)
}

// ───── 자산 ─────
/// 엔화와 원화를 따로 (12/8 후기: 섞지 않기 → 합친 금액·환율은 뺌). 주식·금은 가계부에 적으면 저절로 생기고 0 이면 안 보임
struct AssetTab: View {
    let w: [String: Any]
    let ledger: [String: Any]?
    var reload: () async -> Void
    var openTable: () -> Void
    struct Item: Identifiable { var id: String { group + name }; var group: String; var name: String; var krw: Bool; var amount: Double }
    var items: [Item] {
        var out: [Item] = []
        // 자산 = 안 건드리는 돈 (12/1 후기): 통장·현금은 어차피 나갈 돈이라 빼고, 가계부의 '모인 돈'(저금)·적금·주식만
        guard let l = ledger, let months = l["months"] as? [[String: Any]] else { return out }
        let m = Calendar.current.component(.month, from: Date())
        let mo = months.prefix(m).last(where: { ($0["hasData"] as? Bool) ?? false }) ?? months[min(m, months.count) - 1]
        if s(l["form"]) == "2026" {
            for x in arr(mo["save"]) where ["S_SAVE1", "S_SAVE2"].contains(s(x["slot"])) {
                out.append(Item(group: "모인 돈", name: s(x["label"]), krw: false, amount: n(x["cumulative"])))
            }
            for x in arr(mo["save"]) where ["S_YOUTH", "S_HOUSING"].contains(s(x["slot"])) {
                out.append(Item(group: "한국 적금", name: s(x["label"]), krw: true, amount: n(x["cumulative"])))
            }
            for x in arr(mo["assets"]) {
                let label = s(x["label"]); let parts = label.split(separator: "|").map(String.init)
                if parts.first == "미획득 자산" { continue }
                let v = x["total"] is NSNumber ? n(x["total"]) : n(x["amount"])
                out.append(Item(group: label.contains("현금") ? "원화 현금" : "원화 투자", name: parts.last ?? label, krw: true, amount: v))
            }
        } else {
            for x in arr(mo["jpy"]) {
                let code = s(x["code"])
                if code.hasPrefix("JS_CASH") { out.append(Item(group: "모인 돈", name: s(x["label"]), krw: false, amount: n(x["cumulative"]))) }
                if code == "JS_STOCK" { out.append(Item(group: "일본 주식", name: s(x["label"]), krw: false, amount: n(x["cumulative"]))) }
                if code == "JS_GOLD" { out.append(Item(group: "금", name: s(x["label"]), krw: false, amount: n(x["cumulative"]))) }
            }
            for x in arr(mo["krw"]) {
                let code = s(x["code"])
                if code == "KS_KAKAO" { out.append(Item(group: "원화 현금", name: s(x["label"]), krw: true, amount: n(x["cumulative"]))) }
                if code == "KS_YOUTH" || code == "KS_HOUSING" { out.append(Item(group: "한국 적금", name: s(x["label"]), krw: true, amount: n(x["cumulative"]))) }
            }
        }
        // 원화 현금은 마이너스여도 보여 줌
        return out.filter { $0.amount > 0 || ($0.group == "원화 현금" && $0.amount != 0) }
    }

    @State private var showBalance = false
    @State private var showSuica = false

    var body: some View {
        let list = items
        let accs = arr(w["accounts"]).filter { s($0["kind"]) != "CARD" }
        VStack(spacing: 12) {
            MCard {
                total("🇯🇵 \(L("엔화저축"))", list.filter { !$0.krw }) { Fmt.yen($0) }
                YenMix(list: list.filter { !$0.krw })
                Divider().opacity(0.3)
                Text(L("잔고")).font(.subheadline.weight(.semibold)).foregroundStyle(.secondary)
                ForEach(accs.indices, id: \.self) { i in
                    row(s(accs[i]["name"]), Fmt.yen(n(accs[i]["balance"])), color: n(accs[i]["balance"]) < 0 ? MCardTint.expense : nil)
                }
                if accs.contains(where: { s($0["id"]) == SuicaSheet.id }) {
                    Button { showSuica = true } label: {
                        Text("🚃 \(L("스이카 충전"))").font(.subheadline.weight(.semibold))
                            .frame(maxWidth: .infinity).frame(height: 44)
                            .background(Color.white.opacity(0.06), in: RoundedRectangle(cornerRadius: 12))
                            .foregroundStyle(Palette.ink)
                    }.buttonStyle(PressStyle())
                }
                Button { showBalance = true } label: {
                    Text(L("잔고 맞추기")).font(.subheadline.weight(.semibold))
                        .frame(maxWidth: .infinity).frame(height: 44)
                        .background(Color.white.opacity(0.06), in: RoundedRectangle(cornerRadius: 12))
                        .foregroundStyle(Palette.ink)
                }.buttonStyle(PressStyle())
            }
            .sheet(isPresented: $showBalance) { BalanceSheet(accounts: arr(w["accounts"])) { await reload() } }
            .sheet(isPresented: $showSuica) { SuicaSheet(w: w) { await reload() } }
            // 일요일 밤 '잔고 맞추기' 알림으로 열었으면 잔고 맞추기 창
            .task { if AppRouter.shared.openBalance { AppRouter.shared.openBalance = false; try? await Task.sleep(for: .milliseconds(400)); showBalance = true } }
            if list.contains(where: \.krw) { MCard { total("🇰🇷 \(L("원화저축"))", list.filter(\.krw)) { Fmt.won($0) } } }
            MCard { Button { openTable() } label: { linkRow(L("가계부")) }.buttonStyle(.plain) }
        }
    }

    /// 모인 돈 합계(크게)와 항목들
    @ViewBuilder func total(_ title: String, _ list: [Item], _ money: @escaping (Double) -> String) -> some View {
        VStack(alignment: .leading, spacing: 2) {
            Text(title).font(.subheadline.weight(.semibold)).foregroundStyle(.secondary)
            Text(money(list.reduce(0) { $0 + $1.amount })).font(.system(size: 34, weight: .heavy, design: .rounded)).monospacedDigit().oneLine()
        }
        ForEach(list) { x in row(L(x.name), money(x.amount), color: x.amount < 0 ? MCardTint.expense : nil) }
    }
}

/// 카메라로 영수증 찍기 (사진 앱에는 저장하지 않음)
struct CameraPicker: UIViewControllerRepresentable {
    var done: (UIImage?) -> Void
    func makeUIViewController(context: Context) -> UIImagePickerController {
        let c = UIImagePickerController(); c.sourceType = .camera; c.delegate = context.coordinator; return c
    }
    func updateUIViewController(_ c: UIImagePickerController, context: Context) {}
    func makeCoordinator() -> Coord { Coord(done) }
    final class Coord: NSObject, UIImagePickerControllerDelegate, UINavigationControllerDelegate {
        let done: (UIImage?) -> Void
        init(_ d: @escaping (UIImage?) -> Void) { done = d }
        func imagePickerController(_ p: UIImagePickerController, didFinishPickingMediaWithInfo info: [UIImagePickerController.InfoKey: Any]) { done(info[.originalImage] as? UIImage) }
        func imagePickerControllerDidCancel(_ p: UIImagePickerController) { done(nil) }
    }
}

extension CGImagePropertyOrientation {
    init(_ o: UIImage.Orientation) {
        switch o {
        case .up: self = .up; case .down: self = .down; case .left: self = .left; case .right: self = .right
        case .upMirrored: self = .upMirrored; case .downMirrored: self = .downMirrored
        case .leftMirrored: self = .leftMirrored; case .rightMirrored: self = .rightMirrored
        @unknown default: self = .up
        }
    }
}

/// 고정 수입·지출 추가 (12/9: 구독 없이 직접). '이번 달만'이면 그 달 한 번 (기부 같은 것)
struct AddFixedSheet: View {
    let accounts: [[String: Any]]
    var done: () async -> Void
    @EnvironmentObject var outbox: Outbox
    @Environment(\.dismiss) private var dismiss
    @State private var name = ""
    @State private var amount = ""
    @State private var income = false
    @State private var won = false
    @State private var account = ""
    @State private var day = Calendar.current.component(.day, from: Date())
    @State private var once = false
    @State private var saving = false

    var body: some View {
        NavigationStack {
            Form {
                Section {
                    TextField(L("이름 (예: 넷플릭스)"), text: $name).limit($name, Limit.name)
                    MoneyField(placeholder: (won ? "₩ " : "¥ ") + L("금액"), text: $amount)
                    Picker(L("종류"), selection: $income) { Text(L("지출")).tag(false); Text(L("수입")).tag(true) }.pickerStyle(.segmented)
                    Toggle(L("원화 (한국)"), isOn: $won)
                    if !won {
                        Picker(income ? L("들어오는 곳") : L("나가는 곳"), selection: $account) {
                            ForEach(accounts.indices, id: \.self) { i in Text(s(accounts[i]["name"])).tag(s(accounts[i]["id"])) }
                        }
                    }
                    Picker(L("날짜 (매달)"), selection: $day) { ForEach(1...31, id: \.self) { Text("\($0)\(L("일"))").tag($0) } }
                    Toggle(L("이번 달만 (한 번)"), isOn: $once)
                } footer: { Text(L("카드로 나가는 건 다음 달 카드값으로 같이 나가요. 고치기·끝내기는 목록에서 꾹 누르기")) }
            }
            .navigationTitle(L("고정 수입·지출 추가")).navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) { Button(L("취소")) { dismiss() } }
                ToolbarItem(placement: .confirmationAction) {
                    Button(L("저장")) { Task { await save() } }
                        .disabled(saving || name.trimmingCharacters(in: .whitespaces).isEmpty || (Int(amount.filter(\.isNumber)) ?? 0) <= 0)
                }
            }
            .onAppear { if account.isEmpty { account = s((accounts.first { s($0["role"]) == "LIVING" } ?? accounts.first)?["id"]) } }
        }
    }

    func save() async {
        saving = true
        let ym = String(todayStr.prefix(7))
        let card = accounts.contains { s($0["id"]) == account && s($0["kind"]) == "CARD" }
        await outbox.save(kind: "money_fixed", id: uuid(), data: [
            "name": .string(name.trimmingCharacters(in: .whitespaces)), "flow": .string(income ? "IN" : "OUT"),
            "amount": .number(Double(Int(amount.filter(\.isNumber)) ?? 0)), "currency": .string(won ? "KRW" : "JPY"), "pay_day": .number(Double(day)),
            "start_month": .string(ym), "end_month": once ? .string(ym) : .null, "account_id": won ? .null : .string(account),
            "category": card && !income ? .string("구독") : .null, "sort": .number(50), "active": true, "memo": .null])
        await done()
        dismiss()
    }
}

/// 12/14 후기: 엔화저축이 현금 · 주식 · 금으로 얼마씩인지 동그라미로 (두 가지 이상 있을 때만)
struct YenMix: View {
    let list: [AssetTab.Item]
    var parts: [(name: String, v: Double, color: Color)] {
        let sum = { (g: String) in list.filter { $0.group == g }.reduce(0) { $0 + $1.amount } }
        return [("현금", sum("모인 돈"), Color(red: 0.18, green: 0.83, blue: 0.75)),
                ("주식", sum("일본 주식"), Color(red: 0.38, green: 0.65, blue: 0.98)),
                ("금", sum("금"), Color(red: 0.98, green: 0.75, blue: 0.14))].filter { $0.1 > 0 }
    }
    var body: some View {
        let p = parts, all = p.reduce(0) { $0 + $1.v }
        if all > 0, p.count > 1 {   // 현금만 있을 땐 100% 동그라미라 안 보여 줌
            HStack(spacing: 18) {
                Chart(p, id: \.name) { x in
                    SectorMark(angle: .value(x.name, x.v), innerRadius: .ratio(0.62), angularInset: p.count > 1 ? 1.5 : 0)
                        .foregroundStyle(x.color).cornerRadius(3)
                }
                .frame(width: 92, height: 92)
                VStack(alignment: .leading, spacing: 6) {
                    ForEach(p, id: \.name) { x in
                        HStack(spacing: 8) {
                            Circle().fill(x.color).frame(width: 9, height: 9)
                            Text(L(x.name)).font(.subheadline)
                            Spacer(minLength: 4)
                            Text("\(Int((x.v / all * 100).rounded()))%").font(.subheadline.weight(.semibold)).monospacedDigit()
                        }
                    }
                }
            }
            .padding(.vertical, 4)
        }
    }
}

/// 12/14 후기: 스이카(교통카드) 충전 = 현금 → 스이카 옮기기. 용돈 안에서 옮기는 거라 하루 용돈은 그대로이고,
/// 스이카로 쓴 돈은 지갑에서 지출방법 '스이카'로 적으면 스이카 잔고에서 빠짐 (교통이면 가계부 교통비로)
struct SuicaSheet: View {
    static let id = "acc-suica"
    let w: [String: Any]
    var done: () async -> Void
    @EnvironmentObject var outbox: Outbox
    @Environment(\.dismiss) private var dismiss
    @State private var amount = ""
    @State private var saving = false
    var cash: [String: Any]? { arr(w["accounts"]).first { s($0["role"]) == "POCKET" } }
    var suica: [String: Any]? { arr(w["accounts"]).first { s($0["id"]) == Self.id } }
    var value: Int { Int(amount.filter(\.isNumber)) ?? 0 }

    var body: some View {
        NavigationStack {
            Form {
                Section {
                    MoneyField(text: $amount).font(.system(size: 30, weight: .bold, design: .rounded))
                    HStack(spacing: 8) {
                        ForEach([1000, 2000, 3000, 5000], id: \.self) { v in
                            Button(Fmt.yen(Double(v))) { amount = Fmt.commas(String(v)) }
                                .buttonStyle(.bordered).font(.footnote.weight(.semibold)).frame(maxWidth: .infinity)
                        }
                    }
                } footer: {
                    Text("\(L("현금")) \(Fmt.yen(n(cash?["balance"]))) → \(L("스이카")) \(Fmt.yen(n(suica?["balance"]))). \(L("용돈 안에서 옮기는 거라 하루 용돈은 그대로예요. 스이카로 쓰면 지갑에서 지출방법 '스이카'로 적어요."))")
                }
            }
            .navigationTitle(L("스이카 충전")).navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) { Button(L("취소")) { dismiss() } }
                ToolbarItem(placement: .confirmationAction) {
                    Button(L("충전")) { Task {
                        guard let c = cash else { return }
                        saving = true
                        await outbox.save(kind: "money_tx", id: uuid(), data: txData("TRANSFER", s(c["id"]), Self.id, Double(value), item: "스이카 충전", category: "이체"))
                        await done(); dismiss()
                    } }.disabled(saving || value <= 0 || cash == nil)
                }
            }
        }
        .presentationDetents([.medium])
    }
}
