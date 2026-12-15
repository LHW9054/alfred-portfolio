import Foundation

/// 앱만 쓰는 파일 자리. 백업 사본 때문에 '문서' 폴더가 아이폰 '파일' 앱에 보이게 되어(12/8) 안쪽 폴더로 옮김.
/// 예전 자리에 있던 파일은 처음 쓸 때 한 번 옮기고, 못 옮기면 예전 자리를 그대로 쓴다 (안 올라간 기록을 잃지 않게)
enum PrivateFile {
    static func url(_ name: String) -> URL {
        let fm = FileManager.default
        let old = fm.urls(for: .documentDirectory, in: .userDomainMask)[0].appendingPathComponent(name)
        let dir = fm.urls(for: .applicationSupportDirectory, in: .userDomainMask)[0]
        let new = dir.appendingPathComponent(name)
        try? fm.createDirectory(at: dir, withIntermediateDirectories: true)
        if fm.fileExists(atPath: old.path), !fm.fileExists(atPath: new.path) {
            do { try fm.moveItem(at: old, to: new) } catch { return old }
        }
        return new
    }
}
