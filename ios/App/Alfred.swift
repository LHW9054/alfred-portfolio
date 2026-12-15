import SwiftUI
import PhotosUI

/// Alfred 의 공통 모양: AL 로고 · 배경 · 맥에 아직 안 올라간 기록 상태

/// 맥에 안 올라간 기록 수 = 앱이 모아 둔 것(Outbox) + 웹 화면이 모아 둔 것(IndexedDB, 웹이 알려 줌)
@MainActor
final class SyncStatus: ObservableObject {
    static let shared = SyncStatus()
    @Published var webPending = 0
    @Published var reachable = true   // 마지막으로 맥에 닿았는지

    func total(_ outbox: Outbox) -> Int { outbox.pending.count + webPending }

    /// 초록 = 다 올라감 · 노랑 = 올릴 게 남음 · 회색 = 맥에 안 닿음
    func color(_ outbox: Outbox) -> Color {
        if total(outbox) > 0 { return Color(red: 0.90, green: 0.66, blue: 0.20) }
        return reachable && outbox.online ? Color(red: 0.30, green: 0.72, blue: 0.50) : Color.gray.opacity(0.55)
    }
}

/// 동그라미 안의 AL. ring 색으로 연결 상태를 보여 준다 (글 없이)
struct ALMark: View {
    var size: CGFloat = 36
    var dot: Color? = nil

    var body: some View {
        ZStack {
            Circle().fill(Palette.navy)
            Circle().stroke(.white.opacity(0.9), lineWidth: max(1, size * 0.035)).padding(size * 0.12)
            Text("AL")
                .font(.custom("AvenirNext-DemiBold", size: size * 0.30))
                .kerning(size * 0.01)
                .foregroundStyle(.white)
        }
        .frame(width: size, height: size)
        .overlay(alignment: .topTrailing) {
            if let dot {
                Circle().fill(dot).frame(width: size * 0.3, height: size * 0.3)
                    .overlay(Circle().stroke(Palette.bg, lineWidth: 2))
                    .offset(x: size * 0.04, y: -size * 0.04)
            }
        }
        .accessibilityLabel("Alfred")
    }
}

/// 프로필 사진 (폰에만 저장). 테두리 색 = 맥에 올라갔는지 (초록 · 노랑 · 회색)
@MainActor
final class Profile: ObservableObject {
    static let shared = Profile()
    @Published var image: UIImage?
    private let file = PrivateFile.url("profile.jpg")
    init() { image = (try? Data(contentsOf: file)).flatMap(UIImage.init(data:)) }
    func set(_ data: Data) {
        guard let img = UIImage(data: data) else { return }
        let side: CGFloat = 400, scale = side / min(img.size.width, img.size.height)
        let size = CGSize(width: img.size.width * scale, height: img.size.height * scale)
        let small = UIGraphicsImageRenderer(size: CGSize(width: side, height: side)).image { _ in
            img.draw(in: CGRect(x: (side - size.width) / 2, y: (side - size.height) / 2, width: size.width, height: size.height))
        }
        try? small.jpegData(compressionQuality: 0.85)?.write(to: file, options: [.atomic, .completeFileProtectionUntilFirstUserAuthentication])
        image = small
    }
    /// 사진 지우기 (기본 사람 모양으로)
    func remove() {
        try? FileManager.default.removeItem(at: file)
        image = nil
    }
}

struct ProfileMark: View {
    @ObservedObject var profile = Profile.shared
    var size: CGFloat = 46
    var ring: Color
    var body: some View {
        ZStack {
            if let img = profile.image {
                Image(uiImage: img).resizable().scaledToFill()
            } else {
                Palette.card
                Image(systemName: "person.fill").font(.system(size: size * 0.45)).foregroundStyle(.white.opacity(0.9))
            }
        }
        .frame(width: size, height: size)
        .clipShape(Circle())
        .padding(3)
        .overlay(Circle().stroke(ring, lineWidth: 3))
        .accessibilityLabel("프로필")
    }
}

/// 화면 뒤 배경: 한 가지 색
struct AlfredBackground: View {
    var body: some View { Palette.bg.ignoresSafeArea() }
}

/// 상태(🌟/🟢/🟡/🔴 로 시작하는 글)를 색 점으로
func gradeColor(_ g: String?) -> Color {
    guard let g else { return .gray.opacity(0.4) }
    if g.hasPrefix("🌟") || g.hasPrefix("🟢") { return Color(red: 0.30, green: 0.72, blue: 0.50) }
    if g.hasPrefix("🟡") { return Color(red: 0.90, green: 0.66, blue: 0.20) }
    if g.hasPrefix("🔴") { return Color(red: 0.86, green: 0.36, blue: 0.40) }
    return .gray.opacity(0.4)
}

/// AL 을 누르면 나오는 작은 창: 맥에 안 올라간 기록 · 지금 보내기
struct SyncSheet: View {
    @EnvironmentObject var outbox: Outbox
    @ObservedObject var status = SyncStatus.shared
    @Environment(\.dismiss) private var dismiss
    @State private var sending = false
    @State private var photo: PhotosPickerItem?
    @State private var askRemovePhoto = false
    @State private var showFeedback = false
    @ObservedObject private var profile = Profile.shared

    var body: some View {
        NavigationStack {
            VStack(spacing: 18) {
                ProfileMark(size: 72, ring: status.color(outbox))
                HStack(spacing: 10) {
                    PhotosPicker(selection: $photo, matching: .images) {
                        Text(L("사진 바꾸기")).font(.subheadline.weight(.semibold)).padding(.horizontal, 14).padding(.vertical, 8)
                            .background(Palette.card, in: Capsule()).foregroundStyle(Palette.ink)
                    }
                        .onChange(of: photo) { _, item in
                            Task { if let d = try? await item?.loadTransferable(type: Data.self) { Profile.shared.set(d) } }
                        }
                    if profile.image != nil {
                        Button(role: .destructive) { askRemovePhoto = true } label: {
                            Text(L("사진 지우기")).font(.subheadline.weight(.semibold)).padding(.horizontal, 14).padding(.vertical, 8)
                                .background(Color.red.opacity(0.15), in: Capsule()).foregroundStyle(Color(red: 1, green: 0.5, blue: 0.5))
                        }
                    }
                }
                .alert(L("프로필 사진을 지울까요?"), isPresented: $askRemovePhoto) {
                    Button(L("지우기"), role: .destructive) { Profile.shared.remove(); photo = nil }
                    Button(L("취소"), role: .cancel) {}
                }
                let n = status.total(outbox)
                Text(n == 0 ? (status.reachable ? L("모두 맥에 올라갔어요") : L("맥에 연결되지 않았어요")) : "맥에 아직 안 올라간 기록 \(n)건")
                    .font(.headline)
                if n > 0 {
                    Text("맥과 같은 와이파이에 연결되면 자동으로 올라가요").font(.footnote).foregroundStyle(.secondary)
                }
                Button {
                    Task {
                        sending = true
                        _ = await Api.ready()
                        let ok = await outbox.flush()
                        let alive = await Api.ping(Api.server)
                        status.reachable = ok && alive
                        NotificationCenter.default.post(name: .alfredFlushWeb, object: nil)
                        sending = false
                    }
                } label: {
                    Label(sending ? L("보내는 중…") : L("지금 보내기"), systemImage: "arrow.up.circle.fill").frame(maxWidth: .infinity)
                }
                .buttonStyle(.borderedProminent).tint(Color(red: 0.36, green: 0.45, blue: 0.62)).disabled(sending)
                // 12/15: 테스트 끝 — 후기 칸은 데모 앱(local.alfred.demo)에만 (본 앱 후기는 별도 문서 로 옮김)
                if Bundle.main.bundleIdentifier == "local.alfred.demo" {
                    Button { showFeedback = true } label: { Label(L("📝 후기 남기기"), systemImage: "text.bubble").frame(maxWidth: .infinity) }
                        .buttonStyle(.bordered).tint(.orange)
                }
                Spacer()
            }
            .padding(24)
            .toolbar { ToolbarItem(placement: .confirmationAction) { Button(L("닫기")) { dismiss() } } }
        }
        .presentationDetents([.height(440)])
        .sheet(isPresented: $showFeedback) { QuickEntry(kind: .feedback, latestKg: nil) {} }
    }
}

extension Notification.Name {
    /// 웹 화면들에게 "지금 쌓인 것 보내" 라고 알림
    static let alfredFlushWeb = Notification.Name("alfredFlushWeb")
    static let alfredReloadWeb = Notification.Name("alfredReloadWeb")
}

/// 누르면 살짝 눌리는 반응
struct PressStyle: ButtonStyle {
    func makeBody(configuration: Configuration) -> some View {
        configuration.label
            .scaleEffect(configuration.isPressed ? 0.94 : 1)
            .animation(.spring(response: 0.25, dampingFraction: 0.6), value: configuration.isPressed)
    }
}
