import Foundation

/// 화면 글은 한국어로 쓰고, 일본어는 번역표(ja.lproj)로 바꾼다.
/// 데모 앱에는 ja.lproj 와 ko.lproj 가 둘 다 들어 있어서 아이폰 언어(또는 설정 → 앱 → 언어)를 따라간다.
/// 한국어도 일본어도 아니면 일본어로 보인다.
enum Lang {
    static let isJa = Bundle.main.preferredLocalizations.first == "ja"
    static let locale = Locale(identifier: isJa ? "ja_JP" : "ko_KR")
}

func L(_ ko: String) -> String { Lang.isJa ? NSLocalizedString(ko, comment: "") : ko }
