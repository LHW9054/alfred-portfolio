import SwiftUI

/// 설정: 앱 잠금 · 알림 · 앱 상태만 (12/8 후기: 초기 설정·테마·나의 문장·금액 가리기·서버 주소 뺌)
struct SettingsView: View {
    @EnvironmentObject var outbox: Outbox
    @EnvironmentObject var s: AppSettings
    @ObservedObject private var status = SyncStatus.shared
    @ObservedObject private var backup = Backup.shared

    var body: some View {
        VStack(spacing: 0) {
            PageTitle(title: MainTab.settings.title)
            Form { Group {
                Section("🔔 알림") {
                    timeRow("⚖️ 아침 몸무게", on: $s.notiWeight, at: $s.notiWeightAt)
                    timeRow("🌙 술·담배 물어보기", on: $s.notiNight, at: $s.notiNightAt)
                    timeRow("💴 오늘 지출", on: $s.notiSpend, at: $s.notiSpendAt)
                    timeRow("🥋 주짓수 다녀왔나요?", on: $s.notiBjj, at: $s.notiBjjAt)
                    Toggle("💴 일요일 밤 잔고 맞추기", isOn: $s.notiBalance)
                    Toggle("🔄 앱 다시 설치", isOn: $s.notiReinstall)
                    // 12/13: 소리·진동 (아이폰 설정에서 꺼져 있으면 앱이 켤 수 없어 바로 가기만)
                    if soundOff {
                        Button { if let u = URL(string: UIApplication.openNotificationSettingsURLString) { UIApplication.shared.open(u) } } label: {
                            LabeledContent("🔇 알림 소리가 꺼져 있어요", value: "켜러 가기 ›")
                        }.foregroundStyle(.orange)
                    }
                    Button { Task { await NotificationHandler.test(); testSent = true } } label: {
                        LabeledContent("🔔 소리·진동 시험", value: testSent ? L("5초 뒤 울려요") : L("보내기"))
                    }.foregroundStyle(Palette.ink)
                }

                Section("🔒 앱 잠금") {
                    Toggle("얼굴 인식 · 아이폰 암호", isOn: $s.lockEnabled)
                    if s.lockEnabled {
                        Picker("언제 잠글까요", selection: $s.lockDelay) {
                            Text("나가면 바로").tag(0); Text("1분 뒤").tag(60); Text("5분 뒤").tag(300)
                        }
                    }
                }

                // 바탕화면 가계부·몸관리 폴더와 같은 양식으로 내 메일에 (맥이 만들어 보냄 · 12/8 후기)
                Section("✉️ 이메일 보내기") {
                    mailRow("💴 자산", "가계부 · 내총자산", "money")
                    mailRow("💪 몸", "금주·금연 · 주짓수 · 몸무게", "body")
                }

                Section("📱 앱") {
                    let n = status.total(outbox)
                    Button { showCheck = true } label: {
                        LabeledContent("데이터 점검") { Image(systemName: "chevron.right").font(.footnote.weight(.semibold)).foregroundStyle(.tertiary) }
                    }.foregroundStyle(Palette.ink)
                    Button { showPending = true } label: {
                        LabeledContent("맥에 안 올라간 기록") {
                            HStack(spacing: 6) {
                                Text("\(n)건").foregroundStyle(n == 0 ? Color.secondary : Color.orange)
                                Image(systemName: "chevron.right").font(.footnote.weight(.semibold)).foregroundStyle(.tertiary)
                            }
                        }
                    }.foregroundStyle(Palette.ink)
                    // 맥이 고장 나거나 바뀔 때 쓰는 사본. 누르면 새 맥으로 보내기(AirDrop)
                    if let f = backup.latest {
                        ShareLink(item: f) { LabeledContent("맥 백업 사본", value: "\(backup.day ?? "") ↗") }.foregroundStyle(Palette.ink)
                    } else {
                        LabeledContent("맥 백업 사본", value: backup.working ? "받는 중…" : "집 와이파이에서 받아요")
                    }
                    LabeledContent("앱 사용 기간", value: AppInfo.expiryText)
                }
            }.listRowBackground(Palette.card) }
            .scrollContentBackground(.hidden).contentMargins(.horizontal, 16, for: .scrollContent)   // 다른 화면과 같은 여백
            .sheet(isPresented: $showPending) {
                NavigationStack {
                    PendingView().navigationBarTitleDisplayMode(.inline)
                        .toolbar { ToolbarItem(placement: .cancellationAction) { Button("닫기") { showPending = false } } }
                }
            }
            .sheet(isPresented: $showCheck) { CheckView() }
            .alert(mailResult ?? "", isPresented: Binding(get: { mailResult != nil }, set: { if !$0 { mailResult = nil } })) { Button("확인") {} }
            .onChange(of: [s.notiWeight, s.notiNight, s.notiReinstall, s.notiSpend, s.notiBjj, s.notiBalance]) { _, _ in Task { await Reminders.schedule() } }
            .onChange(of: [s.notiWeightAt, s.notiNightAt, s.notiSpendAt, s.notiBjjAt]) { _, _ in Task { await Reminders.schedule() } }
        }
        .background(AlfredBackground())
        .task { soundOff = await NotificationHandler.soundOff() }
        .onReceive(NotificationCenter.default.publisher(for: UIApplication.willEnterForegroundNotification)) { _ in Task { soundOff = await NotificationHandler.soundOff() } }
    }

    @State private var soundOff = false      // 아이폰 설정에서 Alfred 알림 소리가 꺼짐
    @State private var testSent = false
    @State private var showCheck = false     // 데이터 점검
    @State private var showPending = false   // 맥에 안 올라간 기록 목록

    @State private var mailing: String?      // 보내는 중인 것
    @State private var mailResult: String?

    func mailRow(_ title: String, _ what: String, _ kind: String) -> some View {
        Button { Task { await mail(kind) } } label: {
            HStack {
                Text(title).foregroundStyle(Palette.ink)
                Text(what).font(.footnote).foregroundStyle(.secondary)
                Spacer()
                if mailing == kind { ProgressView() } else { Image(systemName: "paperplane").foregroundStyle(.secondary) }
            }.contentShape(Rectangle())
        }.disabled(mailing != nil)
    }

    func mail(_ kind: String) async {
        guard mailing == nil else { return }
        mailing = kind
        defer { mailing = nil }
        // 방금 폰에 적은 것까지 표에 들어가게 먼저 올린다
        guard await Api.ping(await Api.ready()) else { mailResult = "맥에 연결되지 않아 못 보냈어요. 집 와이파이에서 다시 눌러 주세요"; return }
        guard await outbox.flush() else { mailResult = "폰 기록을 맥에 못 올려서 메일을 안 보냈어요. 다시 눌러 주세요"; return }
        struct R: Decodable { var to: String?; var files: [String]?; var error: String?; var message: String? }
        var req = Api.request("/api/mail/\(kind)", timeout: 150)
        req.httpMethod = "POST"
        guard let (d, res) = try? await URLSession.shared.data(for: req) else { mailResult = "보내는 중에 연결이 끊겼어요. 메일함을 먼저 확인해 주세요"; return }
        let r = try? JSONDecoder().decode(R.self, from: d)
        mailResult = (res as? HTTPURLResponse)?.statusCode == 200 ? "\(r?.to ?? "내 메일")로 보냈어요\n\((r?.files ?? []).joined(separator: " · "))" : r?.message ?? r?.error ?? "메일을 보내지 못했어요"
    }

    /// 켜기/끄기 줄과 시간 줄을 따로 (붙어 있으면 누르기 어려워서)
    @ViewBuilder func timeRow(_ title: String, on: Binding<Bool>, at: Binding<Int>) -> some View {
        Toggle(L(title), isOn: on)
        if on.wrappedValue {
            DatePicker(selection: Binding(get: { AppSettings.date(at.wrappedValue) }, set: { at.wrappedValue = AppSettings.minutes($0) }),
                       displayedComponents: .hourAndMinute) {
                Text("　알림 시간").foregroundStyle(.secondary)
            }
        }
    }

}

/// 데이터 점검: 폰 기록을 먼저 올리고, 맥이 이상한 곳을 찾아 알려 줌. 기록은 고치지 않음 (12/9 후기)
struct CheckView: View {
    @EnvironmentObject var outbox: Outbox
    @ObservedObject private var status = SyncStatus.shared
    @Environment(\.dismiss) private var dismiss
    @State private var result: [String: Any]?
    @State private var failed = false
    @State private var left = 0      // 점검할 때 폰에 남아 있던 기록

    var body: some View {
        NavigationStack {
            List {
                if let r = result {
                    let items = arr(r["items"])
                    let bad = items.reduce(left > 0 ? 1 : 0) { $0 + details($1).count }
                    Section { Text(bad == 0 ? "✅ 이상 없어요" : "⚠️ 확인할 것 \(bad)개").font(.title2.weight(.bold)) }
                    Section {
                        line("폰 기록이 맥에 저장됨", left > 0 ? ["아직 안 올라간 기록이 \(left)건 있어요"] : [])
                        ForEach(items.indices, id: \.self) { i in line(s(items[i]["title"]), details(items[i])) }
                    }
                    Section("실제 통장과 같은지 봐 주세요") {
                        let b = arr(r["balances"])
                        ForEach(b.indices, id: \.self) { i in LabeledContent(s(b[i]["name"])) { Text(Fmt.yen(n(b[i]["balance"]))).monospacedDigit().foregroundStyle(Palette.ink) } }
                    }
                } else if failed {
                    Text("맥에 연결되지 않아 점검하지 못했어요. 맥이 켜져 있는지 보고 다시 눌러 주세요")
                    Button("다시 점검") { Task { await run() } }
                } else {
                    HStack(spacing: 10) { ProgressView(); Text("점검하는 중…").foregroundStyle(.secondary) }
                }
            }
            .navigationTitle("데이터 점검").navigationBarTitleDisplayMode(.inline)
            .toolbar { ToolbarItem(placement: .confirmationAction) { Button("닫기") { dismiss() } } }
            .task { await run() }
        }
    }

    func details(_ x: [String: Any]) -> [String] { x["details"] as? [String] ?? [] }

    func line(_ title: String, _ bad: [String]) -> some View {
        VStack(alignment: .leading, spacing: 4) {
            Text("\(bad.isEmpty ? "✅" : "⚠️") \(title)").font(.body.weight(bad.isEmpty ? .regular : .semibold))
            ForEach(bad, id: \.self) { Text($0).font(.subheadline).foregroundStyle(.secondary).fixedSize(horizontal: false, vertical: true) }
        }
    }

    func run() async {
        failed = false; result = nil
        guard await Api.ping(await Api.ready()) else { failed = true; return }
        NotificationCenter.default.post(name: .alfredFlushWeb, object: nil)
        await outbox.flush()
        guard let (d, r) = try? await URLSession.shared.data(for: Api.request("/api/check", timeout: 30)), (r as? HTTPURLResponse)?.statusCode == 200,
              let o = try? JSONSerialization.jsonObject(with: d) as? [String: Any] else { failed = true; return }
        left = status.total(outbox)
        result = o
    }
}

/// 아직 맥에 못 보낸 기록 자세히
struct PendingView: View {
    @EnvironmentObject var outbox: Outbox
    @ObservedObject private var status = SyncStatus.shared
    static let names = ["habit_day": "오늘 기록", "body_weight": "몸무게", "body_meal": "식단", "study_log": "공부", "bjj_session": "주짓수 수련", "money_tx": "지출",
                        "bjj_week": "이번 주 자세", "life_quote": "나의 문장", "study_word": "단어", "money_fixed_pay": "고정 지출 체크",
                        "money_bill": "카드값", "schedule_dday": "D-day", "study_week": "이번 주 공부", "app_feedback": "후기", "body_goal": "몸무게 목표"]

    var body: some View {
        List {
            if status.total(outbox) == 0 { Text("모두 보냈어요 ✅").foregroundStyle(.secondary) }
            if status.webPending > 0 { LabeledContent("운동·가계부 화면에서 적은 것", value: "\(status.webPending)건") }
            ForEach(outbox.pending, id: \.uid) { c in
                VStack(alignment: .leading, spacing: 3) {
                    HStack {
                        Text(Self.names[c.kind] ?? c.kind).font(.headline)
                        if c.deleted { Text("지우기").font(.caption).foregroundStyle(.red) }
                        Spacer()
                        Text(Date(timeIntervalSince1970: Double(c.updatedAt) / 1000).formatted(date: .abbreviated, time: .shortened)).font(.caption).foregroundStyle(.secondary)
                    }
                    Text(summary(c)).font(.caption).foregroundStyle(.secondary).lineLimit(3)
                }
                .contextMenu { Button("버리기", role: .destructive) { outbox.discard(c) } }   // 길게 눌러 버리기
            }
        }
        .navigationTitle("보낼 기록 \(status.total(outbox))건")
        .toolbar { Button("지금 보내기") { Task { await outbox.flush(); NotificationCenter.default.post(name: .alfredFlushWeb, object: nil) } }.disabled(status.total(outbox) == 0) }
    }

    /// 알아볼 수 있는 것만: 금액 · 무엇 · 어디 · 분류 · 날짜 (통장 번호 같은 안쪽 값은 뺌)
    func summary(_ c: Outbox.Change) -> String {
        ["amount", "kg", "target_kg", "title", "name", "item", "place", "category", "techniques", "text", "memo",
         "tx_date", "record_date", "session_date", "target_date", "paid_date", "day", "week_start"].compactMap { k -> String? in
            switch c.data[k] {
            case .string(let s): return s.isEmpty ? nil : s
            case .number(let n): return k == "amount" ? Fmt.commas(String(format: "%.0f", n)) : "\(n)kg"
            default: return nil
            }
        }.joined(separator: " · ")
    }
}

