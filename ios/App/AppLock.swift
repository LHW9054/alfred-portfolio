import LocalAuthentication
import SwiftUI

/// 앱 잠금: 얼굴 인식(Face ID) → 안 되면 아이폰 암호. 앱 전환 화면에서도 내용이 안 보이게 가린다.
@MainActor
final class AppLock: ObservableObject {
    static let shared = AppLock()
    @Published var locked = AppSettings.shared.lockEnabled
    @Published var covered = false
    @Published var message = ""
    private var leftAt: Date?
    private var busy = false

    func didEnterBackground() {
        leftAt = Date()
        if AppSettings.shared.lockEnabled && AppSettings.shared.lockDelay == 0 { locked = true }
    }

    func didBecomeActive() {
        covered = false
        guard AppSettings.shared.lockEnabled else { locked = false; return }
        // 백그라운드에서 돌아왔을 때만 자동으로 물어본다 (Face ID 창을 취소했을 때 계속 뜨지 않게)
        guard let t = leftAt else { return }
        leftAt = nil
        if Date().timeIntervalSince(t) >= Double(AppSettings.shared.lockDelay) { locked = true }
        if locked { Task { await unlock() } }
    }

    func unlock() async {
        guard locked, !busy else { return }
        busy = true
        defer { busy = false }
        let ctx = LAContext()
        ctx.localizedCancelTitle = "취소"
        var err: NSError?
        // deviceOwnerAuthentication = Face ID 가 안 되면 아이폰 암호로
        guard ctx.canEvaluatePolicy(.deviceOwnerAuthentication, error: &err) else {
            // 아이폰 자체에 암호가 없으면 잠글 방법이 없으니 열어 주고 알려 준다 (안 그러면 영영 못 염)
            if (err as? LAError)?.code == .passcodeNotSet { locked = false }
            message = L("아이폰에 암호를 설정해야 잠금이 동작해요")
            return
        }
        do {
            if try await ctx.evaluatePolicy(.deviceOwnerAuthentication, localizedReason: L("Alfred를 열려면 본인 확인이 필요해요")) {
                locked = false
                message = ""
            }
        } catch {
            message = L("다시 시도해 주세요")
        }
    }
}

/// 열려 있는 창(지갑·기록창) 위까지 덮는 가림막. 화면 안에만 깔면 창이 그 위에 떠서,
/// 알림으로 열 때 Face ID 전에 잔고가 보였음 (12/7 점검)
@MainActor
enum LockCover {
    private static var window: UIWindow?

    static func update() {
        guard AppLock.shared.locked || AppLock.shared.covered else { window?.isHidden = true; window = nil; return }
        guard window == nil, let scene = UIApplication.shared.connectedScenes.compactMap({ $0 as? UIWindowScene }).first else { return }
        let w = UIWindow(windowScene: scene)
        w.windowLevel = .alert + 1
        w.overrideUserInterfaceStyle = .dark
        w.rootViewController = UIHostingController(rootView: CoverView().fontDesign(.rounded)
            .tint(Palette.tint))
        w.isHidden = false
        window = w
        // 아래 창의 키보드가 가림막 위로 올라오지 않게
        scene.windows.forEach { $0.endEditing(true) }
    }

    private struct CoverView: View {
        @ObservedObject var lock = AppLock.shared
        var body: some View {
            if lock.locked { LockScreen(auto: false) }   // Face ID 는 아래 화면에서 이미 물어봄 (두 번 묻지 않게)
            else { ZStack { Palette.bg.ignoresSafeArea(); Text("Alfred").font(.title.bold()) } }
        }
    }
}

struct LockScreen: View {
    var auto = true
    @ObservedObject var lock = AppLock.shared

    var body: some View {
        ZStack {
            Palette.bg.ignoresSafeArea()
            VStack(spacing: 18) {
                Text("☀️").font(.system(size: 64))
                Text("Alfred").font(.largeTitle.bold())
                Text("나만 보는 공간이에요").foregroundStyle(.secondary)
                Button { Task { await lock.unlock() } } label: {
                    Label("잠금 풀기", systemImage: "faceid").font(.headline).padding(.horizontal, 28).padding(.vertical, 12)
                }
                .buttonStyle(.borderedProminent)
                if !lock.message.isEmpty { Text(lock.message).font(.footnote).foregroundStyle(.secondary) }
            }
        }
        .task { if auto { await lock.unlock() } }
    }
}

/// 잠겨 있으면 잠금 화면, 앱 전환 화면에서는 흐리게
struct LockGate: ViewModifier {
    @ObservedObject var lock = AppLock.shared
    @Environment(\.scenePhase) private var phase

    func body(content: Content) -> some View {
        ZStack {
            content
                .blur(radius: lock.covered ? 24 : 0)
            if lock.locked { LockScreen().transition(.opacity) }
            else if lock.covered {
                Palette.bg.opacity(0.6).ignoresSafeArea()
                Text("Alfred").font(.title.bold())
            }
        }
        .onAppear { LockCover.update() }
        .onChange(of: lock.locked) { _, _ in LockCover.update() }
        .onChange(of: lock.covered) { _, _ in LockCover.update() }
        .onChange(of: phase) { _, p in
            switch p {
            case .inactive: lock.covered = true
            case .background: lock.covered = true; lock.didEnterBackground()
            case .active: lock.didBecomeActive()
            @unknown default: break
            }
        }
    }
}

extension View {
    func lockGate() -> some View { modifier(LockGate()) }
}
