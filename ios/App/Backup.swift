import Foundation

/// 맥 백업 사본을 폰에 보관 (12/8 후기: 맥을 못 쓰게 되거나 바꿀 때).
/// 집 와이파이에서 앱을 열면 하루에 한 번 맥에서 묶음(zip)을 받아 최근 3개만 남긴다.
/// 앱 사용 기간이 끝나 앱이 안 열려도 아이폰 '파일' 앱 → 나의 iPhone → Alfred 에서 꺼낼 수 있다. iCloud 백업에는 안 넣음
@MainActor
final class Backup: ObservableObject {
    static let shared = Backup()
    @Published private(set) var latest: URL?
    @Published private(set) var working = false

    private static var dir: URL { FileManager.default.urls(for: .documentDirectory, in: .userDomainMask)[0] }

    private init() { latest = Self.files().first }

    /// 새것부터 (이름에 날짜가 들어 있음)
    private static func files() -> [URL] {
        ((try? FileManager.default.contentsOfDirectory(at: dir, includingPropertiesForKeys: nil)) ?? [])
            .filter { $0.pathExtension == "zip" && $0.lastPathComponent.hasPrefix("Alfred-") }
            .sorted { $0.lastPathComponent > $1.lastPathComponent }
    }

    /// "12/8" — 아직 없으면 nil
    var day: String? { latest.map { Fmt.shortDate(String($0.deletingPathExtension().lastPathComponent.dropFirst(7))) } }

    func refresh() async {
        let file = Self.dir.appendingPathComponent("Alfred-\(todayString()).zip")
        guard !working, !FileManager.default.fileExists(atPath: file.path) else { return }
        working = true
        defer { working = false }
        guard await Api.ping(Api.server),
              let (tmp, r) = try? await URLSession.shared.download(for: Api.request("/api/backup.zip", timeout: 120)),
              (r as? HTTPURLResponse)?.statusCode == 200 else { return }
        do {
            // 받다 만 파일이 좋은 사본을 밀어내지 않게: zip 이 맞는지 보고 옮김
            let head = try FileHandle(forReadingFrom: tmp).read(upToCount: 2)
            guard head == Data("PK".utf8) else { return }
            try FileManager.default.moveItem(at: tmp, to: file)
            try FileManager.default.setAttributes([.protectionKey: FileProtectionType.complete], ofItemAtPath: file.path)   // 폰이 잠겨 있으면 못 읽음
            var u = file, v = URLResourceValues()
            v.isExcludedFromBackup = true
            try u.setResourceValues(v)
        } catch { AppLog.warn("backup_fail", String(String(describing: error).prefix(200))) }
        let all = Self.files()
        all.dropFirst(3).forEach { try? FileManager.default.removeItem(at: $0) }
        latest = all.first
    }
}
