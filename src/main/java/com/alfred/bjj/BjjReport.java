package com.alfred.bjj;

import java.io.ByteArrayOutputStream;
import java.time.LocalDate;
import java.util.*;
import java.util.stream.Collectors;
import org.apache.poi.xwpf.usermodel.*;

/** 주짓수 기록 요약을 워드(.docx)로: 띠·통계·자주 연습한 기술·대회·수련 기록 표 */
public class BjjReport {
    private static final Map<String, String> CLASS = Map.of("GI", "기", "NOGI", "노기", "OPEN_MAT", "오픈매트", "PRIVATE", "개인레슨");
    private static final Map<String, String> JA = new HashMap<>();
    static {
        String[] w = {
            "🥋 주짓수 수련 요약", "🥋 柔術トレーニングまとめ",
            "내 띠", "帯",
            "이 기간 통계", "この期間の統計",
            "주별 자세 · 출석", "週ごとの技・出席",
            "주 (화~일)", "週（火〜日）",
            "이번 주 자세", "今週の技",
            "했나요", "実施",
            "간 날", "行った日",
            "자주 연습한 기술", "よく練習した技",
            "다가오는 대회", "今後の大会",
            "수련 기록", "練習記録",
            "이 기간에는 기록이 없어요.", "この期間の記録はありません。",
            "날짜", "日付",
            "수업", "クラス",
            "연습한 기술", "練習した技",
            "스파링", "スパーリング",
            "메모", "メモ",
            "그랄 · 시작 ", "ストライプ・開始 ",
            "개월째) · 마지막 그랄 ", "か月目）・最後の昇級 ",
            "수련 ", "練習 ",
            "회 · 총 ", "回・合計 ",
            "시간 ", "時間 ",
            "분 · 스파링 ", "分・スパーリング ",
            "라운드", "ラウンド",
            "일월화수목금토", "日月火水木金土",
            "회 (", "回（",
            "분", "分",
            "기", "道着", "노기", "ノーギ", "오픈매트", "オープンマット", "개인레슨", "個人レッスン",
            "흰띠", "白帯", "파란띠", "青帯", "보라띠", "紫帯", "갈색띠", "茶帯", "검은띠", "黒帯"};
        for (int i = 0; i < w.length; i += 2) JA.put(w[i], w[i + 1]);
    }
    private final boolean ja;

    public BjjReport(boolean ja) { this.ja = ja; }

    private String t(String s) { return ja ? JA.getOrDefault(s, s) : s; }


    @SuppressWarnings("unchecked")
    public byte[] docx(Map<String, Object> summary, LocalDate from, LocalDate to) {
        Map<String, Object> p = (Map<String, Object>) summary.get("profile");
        Map<String, Object> st = (Map<String, Object>) summary.get("stats");
        List<Map<String, Object>> sessions = ((List<Map<String, Object>>) summary.get("sessions")).stream()
                .filter(s -> { LocalDate d = LocalDate.parse((String) s.get("session_date")); return !d.isBefore(from) && !d.isAfter(to); })
                .sorted(Comparator.comparing(s -> (String) s.get("session_date"))).toList();
        List<Map<String, Object>> comps = (List<Map<String, Object>>) summary.get("competitions");

        try (XWPFDocument doc = new XWPFDocument(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            text(doc, t("🥋 주짓수 수련 요약"), 22, true, "1F2328");
            text(doc, from + " ~ " + to, 12, false, "6E7480");
            text(doc, "", 6, false, null);

            text(doc, t("내 띠"), 15, true, "E8890C");
            text(doc, t((String) p.get("belt")) + " " + p.get("stripes") + t("그랄 · 시작 ") + p.get("started_on") + " (" + st.get("trainingMonths")
                    + t("개월째) · 마지막 그랄 ") + Objects.toString(p.get("last_stripe_on"), "-"), 12, false, null);

            int minutes = sessions.stream().mapToInt(s -> s.get("duration_min") == null ? 0 : ((Number) s.get("duration_min")).intValue()).sum();
            int rounds = sessions.stream().mapToInt(s -> s.get("sparring_rounds") == null ? 0 : ((Number) s.get("sparring_rounds")).intValue()).sum();
            text(doc, "", 6, false, null);
            text(doc, t("이 기간 통계"), 15, true, "E8890C");
            text(doc, t("수련 ") + sessions.size() + t("회 · 총 ") + (minutes / 60) + t("시간 ") + (minutes % 60) + t("분 · 스파링 ") + rounds + t("라운드"), 12, false, null);

            // 주별: 이번 주 자세 하나 + 간 날 (화~일)
            List<Map<String, Object>> weeks = ((List<Map<String, Object>>) summary.getOrDefault("weeks", List.of())).stream()
                    .filter(w -> { LocalDate d = LocalDate.parse((String) w.get("week_start")); return !d.plusDays(5).isBefore(from) && !d.isAfter(to); })
                    .sorted(Comparator.comparing(w -> (String) w.get("week_start"))).toList();
            Map<LocalDate, List<String>> wentByWeek = new TreeMap<>();
            for (Map<String, Object> s0 : sessions) {
                LocalDate d = LocalDate.parse((String) s0.get("session_date"));
                wentByWeek.computeIfAbsent(BjjService.weekStart(d), k -> new ArrayList<>()).add(t("일월화수목금토").substring(d.getDayOfWeek().getValue() % 7, d.getDayOfWeek().getValue() % 7 + 1));
            }
            Set<LocalDate> allWeeks = new TreeSet<>(wentByWeek.keySet());
            for (Map<String, Object> w : weeks) allWeeks.add(LocalDate.parse((String) w.get("week_start")));
            if (!allWeeks.isEmpty()) {
                text(doc, "", 6, false, null);
                text(doc, t("주별 자세 · 출석"), 15, true, "E8890C");
                XWPFTable tb = doc.createTable(allWeeks.size() + 1, 4);
                tb.setWidth("100%");
                String[] head = {t("주 (화~일)"), t("이번 주 자세"), t("했나요"), t("간 날")};
                for (int i = 0; i < 4; i++) cell(tb.getRow(0).getCell(i), head[i], true, "FFF1DC");
                int r = 1;
                for (LocalDate ws : allWeeks) {
                    Map<String, Object> w = weeks.stream().filter(x -> ws.toString().equals(x.get("week_start"))).findFirst().orElse(null);
                    List<String> went = wentByWeek.getOrDefault(ws, List.of());
                    XWPFTableRow row = tb.getRow(r++);
                    cell(row.getCell(0), ws.getMonthValue() + "/" + ws.getDayOfMonth() + " ~ " + ws.plusDays(5).getMonthValue() + "/" + ws.plusDays(5).getDayOfMonth(), false, null);
                    cell(row.getCell(1), w == null ? "-" : w.get("title") + (w.get("memo") == null ? "" : "\n" + w.get("memo")), false, null);
                    cell(row.getCell(2), w == null ? "" : Boolean.TRUE.equals(w.get("done")) || Objects.equals(w.get("done"), 1) ? "✅" : "⬜", false, null);
                    cell(row.getCell(3), went.isEmpty() ? "-" : went.size() + t("회 (") + String.join("·", new LinkedHashSet<>(went)) + ")", false, null);
                }
            }

            // 자주 연습한 기술 (쉼표로 나눠 세기)
            Map<String, Long> tech = sessions.stream().map(s -> (String) s.get("techniques")).filter(Objects::nonNull)
                    .flatMap(x -> Arrays.stream(x.split("[,、/]"))).map(String::trim).filter(x -> !x.isEmpty())
                    .collect(Collectors.groupingBy(x -> x, LinkedHashMap::new, Collectors.counting()));
            if (!tech.isEmpty()) {
                text(doc, "", 6, false, null);
                text(doc, t("자주 연습한 기술"), 15, true, "E8890C");
                text(doc, tech.entrySet().stream().sorted(Map.Entry.<String, Long>comparingByValue().reversed()).limit(10)
                        .map(e -> e.getKey() + " ×" + e.getValue()).collect(Collectors.joining(" · ")), 12, false, null);
            }

            List<Map<String, Object>> upcoming = comps.stream().filter(c -> ((Number) c.get("days_left")).longValue() >= 0).toList();
            if (!upcoming.isEmpty()) {
                text(doc, "", 6, false, null);
                text(doc, t("다가오는 대회"), 15, true, "E8890C");
                for (Map<String, Object> c : upcoming)
                    text(doc, c.get("dday") + "  " + c.get("name") + " (" + c.get("comp_date") + ")", 12, false, null);
            }

            text(doc, "", 6, false, null);
            text(doc, t("수련 기록"), 15, true, "E8890C");
            if (sessions.isEmpty()) text(doc, t("이 기간에는 기록이 없어요."), 12, false, "6E7480");
            else {
                XWPFTable tb = doc.createTable(sessions.size() + 1, 5);
                tb.setWidth("100%");
                String[] head = {t("날짜"), t("수업"), t("연습한 기술"), t("스파링"), t("메모")};
                for (int i = 0; i < 5; i++) cell(tb.getRow(0).getCell(i), head[i], true, "FFF1DC");
                for (int r = 0; r < sessions.size(); r++) {
                    Map<String, Object> s = sessions.get(r);
                    XWPFTableRow row = tb.getRow(r + 1);
                    cell(row.getCell(0), (String) s.get("session_date"), false, null);
                    cell(row.getCell(1), t(CLASS.getOrDefault((String) s.get("class_type"), Objects.toString(s.get("class_type"), "")))
                            + (s.get("duration_min") == null ? "" : " " + s.get("duration_min") + t("분")), false, null);
                    cell(row.getCell(2), Objects.toString(s.get("techniques"), ""), false, null);
                    cell(row.getCell(3), (s.get("sparring_rounds") == null ? "" : s.get("sparring_rounds") + "R ")
                            + Objects.toString(s.get("sparring_note"), ""), false, null);
                    cell(row.getCell(4), Objects.toString(s.get("memo"), ""), false, null);
                }
            }
            doc.write(out);
            return out.toByteArray();
        } catch (Exception e) {
            throw new IllegalStateException("문서를 만들지 못했어요", e);
        }
    }

    private void text(XWPFDocument doc, String s, int size, boolean bold, String color) {
        XWPFParagraph p = doc.createParagraph();
        p.setSpacingAfter(60);
        XWPFRun r = p.createRun();
        r.setText(s);
        r.setFontSize(size);
        r.setBold(bold);
        r.setFontFamily(ja ? "Hiragino Sans" : "Apple SD Gothic Neo");
        if (color != null) r.setColor(color);
    }

    private void cell(XWPFTableCell c, String s, boolean bold, String bg) {
        c.removeParagraph(0);
        XWPFRun r = c.addParagraph().createRun();
        r.setText(s);
        r.setBold(bold);
        r.setFontSize(10);
        r.setFontFamily(ja ? "Hiragino Sans" : "Apple SD Gothic Neo");
        if (bg != null) c.setColor(bg);
    }
}
