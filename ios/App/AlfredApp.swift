import SwiftUI
import WidgetKit
import UserNotifications

/// 잠금 화면에서 알림 버튼을 누르면 앱이 화면 없이 뒤에서만 깨어난다.
/// 그때도 답을 받을 수 있게 알림 처리기를 앱 시작 순간에 연결한다 (화면이 뜬 뒤 연결하면 답이 버려짐)
final class AppDelegate: NSObject, UIApplicationDelegate {
    func application(_ application: UIApplication, didFinishLaunchingWithOptions launchOptions: [UIApplication.LaunchOptionsKey: Any]? = nil) -> Bool {
        UNUserNotificationCenter.current().delegate = NotificationHandler.shared
        Reminders.registerCategories()
        AutoSync.start()
        Outbox.shared.onUnsent = { AutoSync.scheduleIfNeeded() }
        Outbox.shared.onSent = { Task { await Reminders.pendingNotice(SyncStatus.shared.webPending) } }
        return true
    }
}

@main
struct AlfredApp: App {
    @UIApplicationDelegateAdaptor(AppDelegate.self) private var appDelegate
    @StateObject private var outbox = Outbox.shared
    @StateObject private var settings = AppSettings.shared
    @Environment(\.scenePhase) private var phase

    var body: some Scene {
        WindowGroup {
            RootView()
                .scrollIndicators(.hidden)   // 스크롤할 때 옆에 막대 안 보이게
                .onAppear {
                    settings.dropOldSettings()
                    settings.migrateSpendNotiOff()
                    // 개발 확인용: 실행 인자 -startTab money 처럼 첫 탭 지정 (저장되지 않음)
                    if let t = UserDefaults.standard.string(forKey: "startTab").flatMap(Detail.init(rawValue:)) { AppRouter.shared.go(t) }
                }
                .onOpenURL { AppRouter.shared.open($0) }
                .environmentObject(outbox)
                .environmentObject(settings)
                .tint(Palette.tint)
                .preferredColorScheme(.dark)   // 알프레드 색 하나뿐 (12/8)
                .fontDesign(.rounded)                                  // 딱딱하지 않은 둥근 글꼴
                .toggleStyle(GreenSwitch())   // 켜짐을 초록으로 (iOS 26 은 SwitchToggleStyle 의 tint 를 무시해서 직접 칠함)
                .lockGate()
        }
        .onChange(of: phase) { _, p in
            if p == .active { AppLog.info("app_open"); Task { await outbox.flush(); await Reminders.pendingNotice(0); await Backup.shared.refresh() } }
            if p == .background {
                WidgetCenter.shared.reloadAllTimelines()
                AutoSync.scheduleIfNeeded()
                let n = SyncStatus.shared.total(outbox)
                Task { await Reminders.pendingNotice(n) }
            }
        }
    }
}

/// 아래 메뉴: 홈 · 돈 · 운동 · 더보기 · 설정. 눌러도 되고 화면을 옆으로 밀어도 넘어감 (12/8 후기)
struct RootView: View {
    @EnvironmentObject var settings: AppSettings
    @ObservedObject var router = AppRouter.shared
    @ObservedObject var lock = AppLock.shared

    @State private var moving = 0       // 메뉴로 넘어가는 중: 이때 화면을 건드리면 한 칸 더 넘어가거나 앞 화면의 창이 떴음 (12/8 점검)
    @State private var typing = false   // 글자를 넣는 동안은 메뉴를 숨김 (키보드 위에 떠서 자리를 차지하지 않게)

    var body: some View {
        VStack(spacing: 0) {
            TabView(selection: $router.page) {
                ForEach(MainTab.allCases) { t in page(t).tag(t) }
            }
            .tabViewStyle(.page(indexDisplayMode: .never))
            .allowsHitTesting(moving == 0)
            if !typing {
                MenuBar(page: $router.page) {
                    moving += 1
                    Task { try? await Task.sleep(for: .milliseconds(500)); moving -= 1 }
                }
            }
        }
        .background(AlfredBackground().ignoresSafeArea())
        // 숫자판을 연 채 옆으로 넘기면 다음 화면에 숫자판이 남고 메뉴가 안 보였음 (12/8 점검)
        // 다 넘어간 뒤에 닫음: 넘어가는 중에 화면 크기가 바뀌면 한 칸 더 넘어감
        .onChange(of: router.page) { _, _ in
            guard typing else { return }
            Task { try? await Task.sleep(for: .milliseconds(450)); UIApplication.shared.sendAction(#selector(UIResponder.resignFirstResponder), to: nil, from: nil, for: nil) }
        }
        .onReceive(NotificationCenter.default.publisher(for: UIResponder.keyboardWillShowNotification)) { _ in typing = true }
        .onReceive(NotificationCenter.default.publisher(for: UIResponder.keyboardWillHideNotification)) { _ in typing = false }
        .dynamicTypeSize(...DynamicTypeSize.xLarge)   // 칸이 정해진 화면이라 더 키우면 글자가 겹침
        // 알림 허용 질문은 잠금을 푼 뒤에
        .task(id: lock.locked) { if !lock.locked && !UserDefaults.standard.bool(forKey: "skipNoti") { await Reminders.schedule() } }   // skipNoti: 개발 확인용 실행 인자
    }

    @ViewBuilder func page(_ t: MainTab) -> some View {
        switch t {
        case .home: HomeView()
        case .money: MoneyView(start: router.moneyStart).id(router.moneyToken)
        case .sport: SportView(index: router.sportStart).id(router.sportToken)
        case .more: WebTab(path: router.morePath, title: MainTab.more.title).id(router.moreToken)
        case .settings: SettingsView()
        }
    }

}

/// 화면 위 제목. 다섯 화면은 옆으로 넘기는 페이지라 NavigationStack 을 넣지 않음:
/// 넘어가는 중에 다시 그려지면 제목줄끼리 부딪쳐 앱이 꺼졌음 (12/8 점검)
struct PageTitle<T: View>: View {
    let title: String
    @ViewBuilder var trailing: T
    var body: some View {
        Text(title).font(.headline).foregroundStyle(Palette.ink).accessibilityAddTraits(.isHeader)
            .frame(maxWidth: .infinity).frame(height: 54)
            .overlay(alignment: .trailing) { trailing.padding(.trailing, 16) }
            .padding(.vertical, 5)
    }
}
extension PageTitle where T == EmptyView { init(title: String) { self.init(title: title) { EmptyView() } } }

/// 아래 메뉴: 한 가지 색 (아이폰 기본 메뉴는 유리처럼 비쳐서 직접 그림)
struct MenuBar: View {
    @Binding var page: MainTab
    var onMove: () -> Void = {}
    @Namespace private var ns
    var body: some View {
        HStack(spacing: 0) {
            ForEach(MainTab.allCases) { t in
                let on = page == t
                Button { if page != t { onMove() }; withAnimation(.snappy(duration: 0.3)) { page = t } } label: {
                    VStack(spacing: 3) {
                        Image(systemName: t.icon).symbolVariant(on ? .fill : .none).font(.system(size: 20, weight: .medium)).frame(width: 60, height: 30)
                            .background { if on { Capsule().fill(Palette.ink.opacity(0.1)).matchedGeometryEffect(id: "on", in: ns) } }   // 고른 표시가 옆으로 미끄러짐
                        Text(t.title).font(.system(size: 11, weight: .semibold, design: .rounded))
                    }
                    .foregroundStyle(on ? Palette.lit : Palette.ink.opacity(0.5))
                    .frame(maxWidth: .infinity).padding(.top, 8).padding(.bottom, 4).contentShape(Rectangle())
                }
                .buttonStyle(.plain)
                .accessibilityAddTraits(on ? .isSelected : [])
            }
        }
        .animation(.snappy(duration: 0.3), value: page)
        .background(Palette.card)
        .sensoryFeedback(.selection, trigger: page)
    }
}

/// 운동: 주짓수 | 몸무게
struct SportView: View {
    @State var index: Int
    @ObservedObject private var router = AppRouter.shared
    @Environment(\.scenePhase) private var phase
    static let pages = [("주짓수", "/bjj.html"), ("몸무게", "/body.html")]

    var body: some View {
        VStack(spacing: 0) {
            PageTitle(title: MainTab.sport.title)
            Picker("", selection: $index) {
                ForEach(Self.pages.indices, id: \.self) { i in Text(L(Self.pages[i].0)).tag(i) }
            }
            .pickerStyle(.segmented)
            .padding(.horizontal, 16).padding(.vertical, 8)
            ZStack {
                ForEach(Self.pages.indices, id: \.self) { i in
                    WebTab(path: Self.pages[i].1, title: Self.pages[i].0, ignoreTop: false).opacity(index == i ? 1 : 0).allowsHitTesting(index == i)
                }
            }
        }
        .background(AlfredBackground())
        // 홈에서 방금 적은 기록·바뀐 날짜가 바로 보이게
        .onChange(of: router.page) { _, p in if p == .sport { reload() } }
        .onChange(of: phase) { _, p in if p == .active && router.page == .sport { reload() } }
    }

    func reload() { NotificationCenter.default.post(name: .alfredReloadWeb, object: nil) }
}

/// 켜짐 = 초록 스위치 (앱 전체 기본 색이 연보라라서 스위치만 따로)
struct GreenSwitch: ToggleStyle {
    func makeBody(configuration: Configuration) -> some View {
        Toggle(configuration).toggleStyle(.switch).tint(Color(red: 0.30, green: 0.75, blue: 0.52))
    }
}
