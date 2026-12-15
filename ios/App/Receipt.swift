import Foundation
import Vision
import CoreGraphics

/// 영수증 사진 → 금액·날짜·가게·품목 (12/9 후기: 구독 없이도 쓰게 폰 안에서만 읽음, 인터넷·AI 안 씀)
/// 애플 글자 인식(Vision)으로 일본어 영수증을 줄 단위로 읽고, 합계·날짜·가게 이름을 규칙으로 찾는다.
/// 못 찾은 칸은 비워 두고 '자세히 기록' 창에서 사람이 확인·고친 뒤 저장한다.
struct Receipt: Equatable {
    var amount: Int = 0
    var date: String? = nil          // yyyy-MM-dd
    var place: String? = nil         // 알프레드 가게 목록 이름 (편의점·교무수퍼 …)
    var item: String? = nil          // 무엇을 (가게 이름)
    var category: String? = nil
    var payment: String? = nil       // "CASH" | "CARD" (영수증에 적힌 결제 방법)
    var items: [String] = []         // "품목 가격"

    var memo: String { items.prefix(8).joined(separator: " · ") }

    // MARK: 글자 읽기

    /// 사진에서 글자를 읽어 위에서 아래로 줄을 만든다 (왼쪽 품목명과 오른쪽 가격이 따로 읽혀도 같은 줄로 합침)
    static func read(_ image: CGImage, orientation: CGImagePropertyOrientation = .up) async -> [String] {
        await withCheckedContinuation { cont in
            let req = VNRecognizeTextRequest { r, _ in
                let obs = (r.results as? [VNRecognizedTextObservation]) ?? []
                cont.resume(returning: lines(obs.compactMap { o in o.topCandidates(1).first.map { ($0.string, o.boundingBox) } }))
            }
            req.recognitionLevel = .accurate
            req.recognitionLanguages = ["ja-JP", "en-US"]
            req.usesLanguageCorrection = true
            do { try VNImageRequestHandler(cgImage: image, orientation: orientation).perform([req]) } catch { cont.resume(returning: []) }
        }
    }

    /// (글자, 위치) → 줄. 세로 가운데가 비슷하면 같은 줄, 줄 안에서는 왼쪽부터
    static func lines(_ boxes: [(String, CGRect)]) -> [String] {
        let sorted = boxes.sorted { $0.1.midY > $1.1.midY }   // Vision 은 아래가 0
        var rows: [[(String, CGRect)]] = []
        for b in sorted {
            if let last = rows.last, let ref = last.first, abs(ref.1.midY - b.1.midY) < max(ref.1.height, b.1.height) * 0.5 {
                rows[rows.count - 1].append(b)
            } else { rows.append([b]) }
        }
        return rows.map { $0.sorted { $0.1.minX < $1.1.minX }.map(\.0).joined(separator: " ") }
    }

    // MARK: 규칙으로 찾기

    static func parse(_ raw: [String], today: Date = Date()) -> Receipt {
        let lines = raw.map(normalize).filter { !$0.isEmpty }
        var r = Receipt()
        r.amount = total(lines)
        r.date = date(lines, today: today)
        (r.place, r.item, r.category) = store(lines)
        r.payment = payment(lines)
        r.items = goods(lines, total: r.amount)
        return r
    }

    /// 전각 숫자·기호를 반각으로, 공백 정리
    static func normalize(_ s: String) -> String {
        // 숫자·영문·기호만 반각으로 (가타카나는 그대로: 반각 가타카나가 되면 가게 이름을 못 찾음)
        var t = String(String.UnicodeScalarView(s.unicodeScalars.map { u in
            (0xFF01...0xFF5E).contains(u.value) ? Unicode.Scalar(u.value - 0xFEE0)! : u.value == 0x3000 ? " " : u }))
        t = t.replacingOccurrences(of: "￥", with: "¥").replacingOccurrences(of: "\\", with: "¥")
        return t.split(whereSeparator: \.isWhitespace).joined(separator: " ")
    }

    static let yen = try! NSRegularExpression(pattern: #"¥?\s?(\d{1,3}(?:[,.]\d{3})+|\d+)\s?円?"#)
    /// 줄 안의 금액들 (날짜·전화번호처럼 보이는 것은 뺌)
    static func amounts(_ line: String) -> [Int] {
        if line.range(of: #"\d{2,4}[-/年]\d{1,2}[-/月]\d{1,2}|\d{1,2}月\s?\d{1,2}日|\d{2,4}-\d{2,4}-\d{3,4}|\d{1,2}:\d{2}"#, options: .regularExpression) != nil,
           !line.contains("¥") { return [] }
        let ns = line as NSString
        return yen.matches(in: line, range: NSRange(location: 0, length: ns.length)).compactMap { m in
            let v = Int(ns.substring(with: m.range(at: 1)).replacingOccurrences(of: ",", with: "").replacingOccurrences(of: ".", with: ""))
            return v.flatMap { $0 > 0 && $0 < 1_000_000 ? $0 : nil }
        }
    }

    static func has(_ line: String, _ words: [String]) -> Bool { words.contains { line.replacingOccurrences(of: " ", with: "").contains($0) } }
    static let totalWords = ["合計", "お買上計", "お買上げ計", "お会計", "総計", "ご請求", "お支払", "合 計"]
    static let notTotal = ["小計", "対象", "税", "内訳", "点数", "預", "釣", "ポイント", "値引", "割引"]

    /// 합계: '合計' 줄(또는 바로 다음 줄)의 금액. 없으면 ¥ 붙은 금액 중 가장 큰 것(받은 돈·거스름돈 줄은 뺌)
    static func total(_ lines: [String]) -> Int {
        for (i, l) in lines.enumerated() where has(l, totalWords) && !has(l, notTotal) {
            if let v = amounts(l).last { return v }
            if i + 1 < lines.count, let v = amounts(lines[i + 1]).last { return v }
        }
        let cands = lines.filter { $0.contains("¥") && !has($0, ["預", "釣", "ポイント", "対象", "税"]) }.flatMap(amounts)
        return cands.max() ?? 0
    }

    /// 날짜: 2026年12月9日 · 2026/12/09 · 26/12/09 · 令和8年12月9日. 내일 이후·1년보다 옛날이면 버림
    static func date(_ lines: [String], today: Date) -> String? {
        let cal = Calendar(identifier: .gregorian)
        let pats = [#"(20\d{2})\s?[年/.\-]\s?(\d{1,2})\s?[月/.\-]\s?(\d{1,2})"#, #"令和\s?(\d{1,2})\s?年\s?(\d{1,2})\s?月\s?(\d{1,2})"#, #"(?<!\d)(\d{2})/(\d{1,2})/(\d{1,2})(?!\d)"#]
        for l in lines {
            for (k, p) in pats.enumerated() {
                guard let m = try? NSRegularExpression(pattern: p).firstMatch(in: l, range: NSRange(l.startIndex..., in: l)) else { continue }
                let g = (1...3).compactMap { Range(m.range(at: $0), in: l).flatMap { Int(l[$0]) } }
                guard g.count == 3 else { continue }
                let y = k == 0 ? g[0] : k == 1 ? 2018 + g[0] : 2000 + g[0]
                var dc = DateComponents(); dc.year = y; dc.month = g[1]; dc.day = g[2]
                guard (1...12).contains(g[1]), (1...31).contains(g[2]), let d = cal.date(from: dc),
                      d <= today.addingTimeInterval(86_400), d > today.addingTimeInterval(-366 * 86_400) else { continue }
                return String(format: "%04d-%02d-%02d", y, g[1], g[2])
            }
        }
        return nil
    }

    /// 가게: 알려진 이름이면 알프레드 가게 목록 이름 + 분류, 아니면 맨 위 글자 줄을 '무엇을'로
    static let shops: [(keys: [String], place: String, item: String, cat: String)] = [
        (["セイコーマート", "Seicomart", "SEICOMART"], "편의점", "세이코마트", "식비"),
        (["セブン", "7-ELEVEN", "7-Eleven"], "편의점", "세븐일레븐", "식비"),
        (["ローソン", "LAWSON"], "편의점", "로손", "식비"),
        (["ファミリーマート", "FamilyMart", "ファミマ"], "편의점", "패밀리마트", "식비"),
        (["ミニストップ", "MINISTOP"], "편의점", "미니스톱", "식비"),
        (["業務スーパー"], "교무수퍼", "장보기", "식비"),
        (["ドン・キホーテ", "ドンキホーテ", "ドン.キホーテ", "MEGAドン"], "돈키호테", "돈키호테", "생활"),
        (["ダイソー", "DAISO"], "다이소", "다이소", "생활"),
        (["DCM", "ダイイチ"], "다이치", "장보기", "식비"),
        (["ツルハ", "サツドラ", "マツモトキヨシ", "マツキヨ", "ドラッグ", "コクミン"], "드럭스토어", "드럭스토어", "생활"),
        (["イオン", "AEON", "マックスバリュ", "西友", "ラルズ", "コープ", "スーパー"], "슈퍼", "장보기", "식비"),
    ]
    static func store(_ lines: [String]) -> (String?, String?, String?) {
        for l in lines.prefix(12) { if let s = shops.first(where: { has(l, $0.keys) }) { return (s.place, s.item, s.cat) } }
        let name = lines.prefix(5).first { l in
            l.count >= 2 && amounts(l).isEmpty && l.range(of: #"[\p{Han}\p{Katakana}\p{Hiragana}A-Za-z]{2,}"#, options: .regularExpression) != nil
                && !has(l, ["領収", "レシート", "電話", "TEL", "登録番号", "いらっしゃい", "ありがとう"])
        }
        return (nil, name.map { Limit.cut($0, Limit.item) }, nil)
    }

    static func payment(_ lines: [String]) -> String? {
        if lines.contains(where: { has($0, ["クレジット", "カード", "VISA", "Visa", "Master", "JCB", "カード", "iD", "QUICPay"]) }) { return "CARD" }
        if lines.contains(where: { has($0, ["現金", "お預り", "お預かり", "釣"]) }) { return "CASH" }
        return nil
    }

    /// 품목: 합계 위쪽의 '이름 + 가격' 줄 (소계·세금·포인트 줄은 뺌)
    static func goods(_ lines: [String], total: Int) -> [String] {
        let end = lines.firstIndex { has($0, totalWords + ["小計"]) } ?? lines.count
        return lines[..<end].compactMap { l in
            guard let v = amounts(l).last, v < max(total, 1) || total == 0, !has(l, notTotal + ["TEL", "電話", "No", "レジ", "責"]) else { return nil }
            let name = l.replacingOccurrences(of: #"[¥]?\s?\d{1,3}(?:,\d{3})*\s?円?\s?[*※軽外内]*$"#, with: "", options: .regularExpression)
                .trimmingCharacters(in: CharacterSet(charactersIn: " *※"))
            guard name.range(of: #"[\p{Han}\p{Katakana}\p{Hiragana}A-Za-z]{2,}"#, options: .regularExpression) != nil else { return nil }
            return "\(name) \(v)"
        }
    }
}
