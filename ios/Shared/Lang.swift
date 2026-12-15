import Foundation

/// 화면 글은 한국어로 쓴다 (12/7 후기: 개인용 앱의 일본어 전환은 뺌).
/// 포트폴리오 데모 앱(~/Desktop/DEV/アルフレッド)만 ja.lproj 번역표를 넣어 빌드해서 일본어로 보임 (12/15).
/// 개인용 앱에는 번역표가 없어서 L 은 한국어를 그대로 돌려준다.
enum Lang {
    static let isJa = Bundle.main.preferredLocalizations.first == "ja"
    static let locale = Locale(identifier: isJa ? "ja_JP" : "ko_KR")
}

func L(_ ko: String) -> String { Lang.isJa ? NSLocalizedString(ko, comment: "") : ko }
