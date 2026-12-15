package com.alfred.money;

import static com.alfred.money.ExcelKit.*;

import com.alfred.money.ExcelKit.*;
import com.alfred.money.Ledger.*;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.time.LocalDate;
import java.util.*;
import java.util.function.ToLongFunction;
import org.apache.poi.xssf.usermodel.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * 사용자의 Numbers 가계부와 같은 모양의 엑셀. 2027~ = '가계부 양식(2027)', 2026 = '가계부 양식(2026)'.
 * 글꼴(나눔고딕 굵게)·색·테두리·표 모양은 원본에서 읽은 값, 자리는 보기 편하게 모든 시트가 같은 순서 (12/7 후기):
 * 달 = 제목 → 숫자 카드 여섯 → 왼쪽 들어온·모은 돈 | 가운데 쓴 돈 | 오른쪽 그래프·성장. 종합표 = 카드 → 목표 → 그래프 → 12달 표 → 성장 → 모인돈.
 * 시트: 종합표 + 1~12월 + 지출 내역 + 부채. 값은 계산 결과(숫자)이고 그래프는 표의 칸을 읽는다.
 */
@Component
public class ExcelExporter {
    // 원본에서 읽은 색
    static final String BLUE = "00A2FF", YELLOW = "FFD932", RED = "EE220C", GREEN = "61D836", GOLD = "FFF056", AMBER = "FEAE00",
            ORANGE = "F27200", SKY = "56C1FF", NAVY = "0076BA", DARK_GREEN = "1DB100", MAGENTA = "D41876", PINK = "FF968D", GRAY = "929292",
            DARK = "5E5E5E", DARK_RED = "B51700", TEAL = "32BF8F", SUNSET = "FAE232>FF9300";
    /** 좋아진 달 / 나빠진 달 바탕색 (2026 종합표와 같은 색) */
    static final String UP = "B7E795", DOWN = "FFA18E";
    /** 달 탭 색: 종합표 분기성장률 표와 같은 1~4분기 색 */
    static final String[] QUARTER = {GREEN, SKY, ORANGE, RED};
    /** 파이 조각 색: 원본 순서 */
    static final String[] PIE = {BLUE, GREEN, GRAY, "F8BA00", "FF2600", MAGENTA, "22AEFF", "73DD4E", "A0A0A0", "F9C321", "FF4322", "D93286",
            "44BAFF", "86E265", "AFAFAF", "FACC42", "FF5F43", "FF42A1"};
    static final String[] PIE_EXPENSE = {"F8BA00", "FF9300", "FF5400", "EE220C", "B51700", "890F00", "F9C321"};

    /** 지갑 기록(장소·메모 포함)을 '지출 내역' 시트로 넣을 때 씀. 없으면(테스트 등) 시트를 건너뜀 */
    private final WalletService wallet;
    /** 부채(달을 넘겨 이어짐)를 '부채' 시트로, 지난해 12월을 1월 성장 비교에 쓸 때 씀. 없으면 건너뜀 */
    private final MoneyService money;

    public ExcelExporter() { this.wallet = null; this.money = null; }

    @Autowired
    public ExcelExporter(WalletService wallet, MoneyService money) { this.wallet = wallet; this.money = money; }

    static final String[] MONTH_HEAD = {"1월", "2월", "3월", "4월", "5월", "6월", "7월", "8월", "9월", "10월", "11월", "12월"};

    private static byte[] write(ExcelKit k) {
        k.finish();
        try (XSSFWorkbook wb = k.wb; ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            wb.write(out);
            return out.toByteArray();
        } catch (IOException e) {
            throw new IllegalStateException("엑셀을 만들지 못했어요", e);
        }
    }

    /** 원본 제목 옆 작은 날짜 자리: 이 파일을 만든 날 */
    private static String today() { LocalDate d = LocalDate.now(); return "(" + d.getYear() % 100 + "." + d.getMonthValue() + "." + d.getDayOfMonth() + ")"; }

    // ═════════ 성장 (두 양식 공통) ═════════
    /** 한 달 숫자. spend = 생활비 + 예상외(2026) / 환전·공과금·생활비·장보기·특별지출(2027) */
    record Stat(int month, boolean has, long income, long spend, long save, long allow, long jpy, long krw) {}

    private static Stat stat(Month m) {
        long jpy = m.jpy().stream().filter(SaveRow::firstOfCat).mapToLong(SaveRow::catTotal).sum();
        return new Stat(m.month(), m.hasData(), m.summary().income(), m.summary().spend(), m.summary().saving(), m.summary().allowance(), jpy, m.krwTotal());
    }

    private static Stat stat(Ledger26.Month m) {
        Ledger26.Summary s = m.summary();
        return new Stat(m.month(), m.hasData(), s.income(), s.life() + s.extra(), s.save(), s.allowance(), m.saveTotal(), m.krwSaveTotal());
    }

    /** 1월은 지난해 12월과 비교한다 (기록이 있을 때만) */
    private Stat lastDecember(int year) {
        if (money == null || !money.years().contains(year - 1)) return null;
        Stat s = money.isForm2026(year - 1) ? stat(money.year26(year - 1).months().get(11)) : stat(money.year(year - 1).months().get(11));
        return s.has ? s : null;
    }

    /** 이름 · 값 · 단위 · 늘면 좋은지 */
    private record Metric(String name, ToLongFunction<Stat> get, String fmt, boolean upGood) {}
    private static final List<Metric> METRICS = List.of(new Metric("수입", Stat::income, YEN, true), new Metric("지출", Stat::spend, YEN, false),
            new Metric("저축", Stat::save, YEN, true), new Metric("용돈", Stat::allow, YEN, true),
            new Metric("엔화 모인돈", Stat::jpy, YEN, true), new Metric("원화 모인돈", Stat::krw, WON, true));

    /** 두 달 비교 표. a 가 없으면 비교 칸은 '-' */
    private int compare(ExcelKit k, XSSFSheet sh, int r, int c, int[] spans, String title, Stat a, Stat b, String aName, String bName) {
        k.title(sh, r, r + 1, c, c + Arrays.stream(spans).sum() - 1, title, null, 25, 0, TEAL, false);
        Table t = k.new Table(sh, r + 2, c, METRICS.size() + 1, spans);
        t.head(15, TEAL, "", aName, bName, "차이", "성장률");
        for (int i = 0; i < METRICS.size(); i++) {
            Metric m = METRICS.get(i);
            long now = m.get.applyAsLong(b);
            t.label(i + 1, 0, m.name, 15, TEAL).put(i + 1, 2, now, m.fmt, 14);
            if (a == null) { for (int x : new int[] {1, 3, 4}) t.put(i + 1, x, "-", TEXT, 14); continue; }
            long was = m.get.applyAsLong(a), diff = now - was;
            String bg = diff == 0 ? null : diff > 0 == m.upGood ? UP : DOWN;
            t.put(i + 1, 1, was, m.fmt, 14).put(i + 1, 3, diff, m.fmt, 14, BLACK, bg);
            // 0 이나 마이너스에서 시작하면 % 가 뜻이 없다
            t.put(i + 1, 4, was > 0 ? (Object) ((double) diff / was) : "-", PCT, 14, BLACK, bg);
            if (i < METRICS.size() - 1) t.under(i + 1, 1, 4, HAIR);
        }
        return t.box(THICK).draw();
    }

    // ═════════ 맨 위 카드 ═════════
    private static final String[][] CARD = {{BLUE, "E9F7FF"}, {RED, "FFE8E5"}, {"F8BA00", "FFF6D5"}, {"8E7CFF", "F3F1FF"}, {TEAL, "E3F7F0"}, {DARK_GREEN, "ECF9E6"}};

    /** 달 시트: 세 묶음 위에 두 줄 (이름 · 이번 달 · 지난달보다). blocks = {시작 칸, 칸 수} */
    private static int cards(ExcelKit k, XSSFSheet sh, int r, int[][] blocks, Stat a, Stat b) {
        for (int i = 0; i < 6; i++) {
            Metric m = METRICS.get(i);
            int row = r + i / 3 * 2, n = blocks[i % 3][1];
            height(sh, row, 46);
            height(sh, row + 1, 10);
            Table t = k.new Table(sh, row, blocks[i % 3][0], 1, n == 6 ? new int[] {2, 2, 2} : new int[] {1, 2, 2});
            long now = m.get.applyAsLong(b), diff = a == null ? 0 : now - m.get.applyAsLong(a);
            t.label(0, 0, m.name, 17, CARD[i][0]).put(0, 1, now, m.fmt, 24, now < 0 ? RED : BLACK, CARD[i][1]);
            t.put(0, 2, a == null ? "" : diff == 0 ? "지난달과 같음" : (diff > 0 ? "▲ " : "▼ ") + cash(Math.abs(diff), m.fmt), TEXT, 14,
                    diff == 0 ? GRAY : diff > 0 == m.upGood ? "148A00" : DARK_RED, CARD[i][1]);
            t.box(new Edge(org.apache.poi.ss.usermodel.BorderStyle.MEDIUM, CARD[i][0])).draw();
        }
        return r + 4;
    }

    /** 종합표: 이름 위 · 숫자 아래, 두 칸짜리 카드 일곱 개 */
    private static int yearCards(ExcelKit k, XSSFSheet sh, int r, String[] names, Object[] v, String[] fmt) {
        height(sh, r, 32);
        height(sh, r + 1, 52);
        height(sh, r + 2, 14);
        String[][] c = {CARD[0], CARD[1], CARD[2], {ORANGE, "FFF0E2"}, CARD[3], CARD[4], CARD[5]};
        for (int i = 0; i < 7; i++)
            k.new Table(sh, r, 1 + i * 2, 2, new int[] {2}).label(0, 0, names[i], 17, c[i][0]).put(1, 0, v[i], fmt[i], 22, BLACK, c[i][1])
                    .box(new Edge(org.apache.poi.ss.usermodel.BorderStyle.MEDIUM, WHITE)).draw();
        return r + 3;
    }

    /** 실제로 지나온 달 수 (이번 달 포함). 아직 안 온 해는 0 = 전부 계획 */
    private static int passed(int year) {
        LocalDate d = LocalDate.now();
        return year < d.getYear() ? 12 : year > d.getYear() ? 0 : d.getMonthValue();
    }

    /** 종합표 아래: 성장한 점 · 올해 기록 */
    private int growth(ExcelKit k, XSSFSheet sh, int r, List<Stat> ms, int base, Tops tops) {
        // 지나온 달까지만 '성장'으로 센다. 아직 1월이거나 안 온 해면 계획으로 (계획이라고 적는다)
        boolean plan = base < 2;
        Stat a = ms.get(0), b = ms.get(plan ? 11 : base - 1);
        int end = compare(k, sh, r, 1, new int[] {2, 1, 1, 1, 1}, plan ? "1월 → 12월 계획📈" : "1월 → " + b.month + "월📈", a, b, "1월", b.month + "월" + (plan ? " 계획" : ""));

        List<Stat> done = ms.subList(0, plan ? 12 : base).stream().filter(s -> s.has && s.income > 0).toList();
        k.title(sh, r, r + 1, 8, 14, plan ? "올해 계획🏆" : "올해 기록🏆", null, 25, 0, MAGENTA, false);
        Table t = k.new Table(sh, r + 2, 8, 6, new int[] {2, 2, 3});
        t.head(15, MAGENTA, "", "언제", "얼마");
        Stat save = done.stream().max(Comparator.comparingLong(Stat::save)).orElse(null), inc = done.stream().max(Comparator.comparingLong(Stat::income)).orElse(null),
                low = done.stream().min(Comparator.comparingLong(Stat::spend)).orElse(null), alw = done.stream().max(Comparator.comparingLong(Stat::allow)).orElse(null);
        best(t, 1, "최고 저축", save, Stat::save);
        best(t, 2, "최고 수입", inc, Stat::income);
        best(t, 3, "최소 지출", low, Stat::spend);
        best(t, 4, "최고 용돈", alw, Stat::allow);
        long saved = done.stream().filter(s -> s.save > 0).count();
        t.label(5, 0, "저축한 달", 15, MAGENTA).put(5, 1, done.size() + "달 중", TEXT, 14).put(5, 2, saved + "달", TEXT, 14);
        for (int i = 1; i < 5; i++) t.under(i, 1, 2, HAIR);
        t.box(THICK).draw();

        if (tops != null) end = top(k, sh, end, plan, tops);

        // 글로 적는 성장한 점 · 더 키울 점
        List<String> good = new ArrayList<>(), bad = new ArrayList<>();
        for (int i = METRICS.size() - 1; i >= 0; i--) {   // 모인 돈부터
            Metric m = METRICS.get(i);
            long was = m.get.applyAsLong(a), diff = m.get.applyAsLong(b) - was;
            if (diff == 0 || a == b) continue;
            String rate = was > 0 ? String.format(" (%+.1f%%)", 100.0 * diff / was) : "";
            (diff > 0 == m.upGood ? good : bad).add(subject(m.name) + " 1월보다 " + cash(Math.abs(diff), m.fmt) + (diff > 0 ? " 늘" : " 줄") + (!plan ? "었습니다" : diff > 0 ? "어납니다" : "어듭니다") + rate);
        }
        if (done.size() >= 4) {
            int half = done.size() / 2;
            long x = Math.round(done.subList(0, half).stream().mapToLong(Stat::spend).average().orElse(0)), y = Math.round(done.subList(done.size() - half, done.size()).stream().mapToLong(Stat::spend).average().orElse(0));
            if (x != y) (y < x ? good : bad).add("한 달 평균 지출: 앞 " + half + "달 " + cash(x, YEN) + " → 뒤 " + half + "달 " + cash(y, YEN));
        }
        for (Metric m : METRICS.subList(4, 6)) {
            int run = 0;
            for (int i = b.month - 1; i > 0 && m.get.applyAsLong(ms.get(i)) > m.get.applyAsLong(ms.get(i - 1)); i--) run++;
            if (run >= 2) good.add(0, subject(m.name) + " " + run + "달 연속으로 늘" + (plan ? "어납니다" : "고 있습니다"));
        }
        for (Stat x : ms.subList(0, b.month)) if (x.has && x.allow < 0) bad.add(0, x.month + "월은 용돈이 -" + cash(-x.allow, YEN) + "입니다" + (x.income == 0 ? " (수입이 ¥0)" : ""));
        return Math.max(notes(k, sh, end, 1, 6, plan ? "계획대로면 성장할 점🌱" : "성장한 점🌱", DARK_GREEN, good), notes(k, sh, end, 8, 7, plan ? "미리 볼 점💪" : "더 키울 점💪", ORANGE, bad));
    }

    /** 많이 쓴 곳 · 많이 번 곳. 금액은 원화 + 엔화, 비율은 10원 = 1엔으로 어림 */
    private record Top(String name, long krw, long jpy) { long size() { return krw + jpy * 10; } }
    private record Tops(List<Top> spend, long spendAll, List<Top> earn, long earnAll) {}

    private static int top(ExcelKit k, XSSFSheet sh, int r, boolean plan, Tops x) {
        k.title(sh, r, r + 1, 1, 6, plan ? "많이 쓸 곳 TOP 3💸 (용돈·저축 빼고)" : "많이 쓴 곳 TOP 3💸 (용돈·저축 빼고)", null, 25, 0, TEAL, false);
        k.title(sh, r, r + 1, 8, 14, plan ? "많이 벌 곳 TOP 3💰 (대출·적금 깬 돈 빼고)" : "많이 번 곳 TOP 3💰 (대출·적금 깬 돈 빼고)", null, 25, 0, MAGENTA, false);
        Table a = topTable(k.new Table(sh, r + 2, 1, 4, new int[] {2, 2, 2}), TEAL, x.spend, x.spendAll, "어디에", "얼마", "쓴 돈에서");
        Table b = topTable(k.new Table(sh, r + 2, 8, 4, new int[] {2, 2, 3}), MAGENTA, x.earn, x.earnAll, "어디서", "얼마", "들어온 돈에서");
        return Math.max(a.draw(), b.draw());
    }

    private static Table topTable(Table t, String color, List<Top> xs, long all, String... head) {
        t.head(15, color, head);
        for (int i = 0; i < 3; i++) {
            Top x = i < xs.size() ? xs.get(i) : null;
            t.label(i + 1, 0, List.of("🥇", "🥈", "🥉").get(i) + " " + (x == null ? "-" : x.name), 15, color);
            if (x == null) t.put(i + 1, 1, "-", TEXT, 14);
            else if (x.krw != 0 && x.jpy != 0) t.put(i + 1, 1, cash(x.krw, WON) + " + " + cash(x.jpy, YEN), TEXT, 14);
            else t.put(i + 1, 1, x.krw + x.jpy, x.jpy != 0 ? YEN : WON, 14);
            t.put(i + 1, 2, x == null || all <= 0 ? "-" : (Object) ((double) x.size() / all), PCT, 14);
            if (i < 2) t.under(i + 1, 1, 2, HAIR);
        }
        return t.box(THICK);
    }

    private static List<Top> rank(Map<String, Long> yen) {
        return yen.entrySet().stream().filter(e -> e.getValue() > 0).sorted(Map.Entry.<String, Long>comparingByValue().reversed()).limit(3)
                .map(e -> new Top(e.getKey(), 0, e.getValue())).toList();
    }

    /** 2027 양식부터: 지나온 달(안 온 해는 12달 계획)의 항목 이름별 합계에서 저절로. 원화환전은 내 돈을 옮긴 것이라 뺀다 */
    private static Tops tops(Year y, int base) {
        Map<String, Long> out = new LinkedHashMap<>(), in = new LinkedHashMap<>();
        long outAll = 0, inAll = 0;
        for (Month m : y.months().subList(0, base < 2 ? 12 : base)) {
            for (ExpenseCat c : m.expense()) {
                if (c.key().equals("INVEST") || c.key().equals("ALLOW")) continue;
                for (ExpenseRow e : c.rows()) if (e.label() != null && !e.label().contains("환전")) {
                    out.merge(c.key().equals("FX") ? "빚 갚기 (" + e.label().trim() + ")" : e.label().trim(), e.amount(), Long::sum);
                    outAll += e.amount();
                }
            }
            outAll += Math.max(0, m.summary().allowance());
            for (IncomeRow i : m.income()) if (i.label() != null) in.merge(i.label().trim(), i.amount(), Long::sum);
            inAll += m.incomeTotal();
        }
        return new Tops(rank(out), outAll * 10, rank(in), inAll * 10);
    }

    /** 2026 양식은 항목 이름이 달마다 달라 저절로 못 묶는다 → 한 번 정리해 둔 local-data/top3-2026.json (내 맥에만). 없으면 표를 건너뜀 */
    private static Tops tops26(int year) {
        java.nio.file.Path p = java.nio.file.Path.of("local-data", "top3-" + year + ".json");
        if (!java.nio.file.Files.exists(p)) return null;
        try {
            tools.jackson.databind.JsonNode n = new tools.jackson.databind.ObjectMapper().readTree(java.nio.file.Files.readString(p));
            java.util.function.Function<String, List<Top>> list = key -> {
                List<Top> xs = new ArrayList<>();
                for (tools.jackson.databind.JsonNode x : n.get(key)) xs.add(new Top(x.get(0).asString(), x.get(1).asLong(), x.get(2).asLong()));
                return xs;
            };
            return new Tops(list.apply("spend"), n.get("spendAll").asLong(), list.apply("earn"), n.get("earnAll").asLong());
        } catch (IOException | RuntimeException e) {
            return null;   // 파일이 잘못돼도 엑셀은 나와야 한다
        }
    }

    private static int notes(ExcelKit k, XSSFSheet sh, int r, int c, int cols, String title, String color, List<String> lines) {
        k.title(sh, r, r + 1, c, c + cols - 1, title, null, 25, 0, color, false);
        List<String> xs = lines.isEmpty() ? List.of("아직 없습니다") : lines.subList(0, Math.min(6, lines.size()));
        Table t = k.new Table(sh, r + 2, c, xs.size(), cols);
        for (int i = 0; i < xs.size(); i++) {
            t.put(i, 0, "  " + xs.get(i), TEXT, 14).left(i, 0).merge(i, 0, i, cols - 1);
            if (i < xs.size() - 1) t.under(i, 0, cols - 1, HAIR);
        }
        return t.box(new Edge(org.apache.poi.ss.usermodel.BorderStyle.THICK, color)).draw();
    }

    private static String cash(long v, String fmt) { return (fmt.equals(WON) ? "₩" : "¥") + String.format("%,d", v); }

    /** 이/가: 받침이 있으면 '이' */
    private static String subject(String s) { return s + ((s.charAt(s.length() - 1) - 0xAC00) % 28 > 0 ? "이" : "가"); }

    private static void best(Table t, int r, String name, Stat s, ToLongFunction<Stat> get) {
        t.label(r, 0, name, 15, MAGENTA).put(r, 1, s == null ? "-" : s.month + "월", TEXT, 14).put(r, 2, s == null ? "-" : (Object) get.applyAsLong(s), YEN, 14);
    }

    /** 달마다 모인 돈 표 + 엔화·원화 그래프 (통화가 달라 축을 섞지 않고 하나씩) */
    private int stacked(ExcelKit k, XSSFSheet sh, int r, List<Stat> ms, int base) {
        k.title(sh, r, r + 1, 1, 14, "달마다 모인돈🌱", base == 0 ? "(계획)" : base < 12 ? "(" + base + "월 뒤는 계획)" : null, 25, 13, TEAL, false);
        Table t = k.new Table(sh, r + 2, 1, 4, 14);
        double[] jpy = ms.stream().mapToDouble(Stat::jpy).toArray(), krw = ms.stream().mapToDouble(Stat::krw).toArray();
        t.head(15, TEAL, "").label(0, 13, "1월보다", 15, TEAL);
        t.label(1, 0, "엔화", 15, YELLOW).label(2, 0, "원화", 15, GREEN).label(3, 0, "저축률", 15, BLUE);
        long inc = 0, sav = 0;
        for (int i = 0; i < 12; i++) {
            Stat s = ms.get(i);
            t.label(0, i + 1, MONTH_HEAD[i], 15, TEAL);
            t.put(1, i + 1, s.jpy, YEN, 12, BLACK, i == 0 ? null : tone(s.jpy - ms.get(i - 1).jpy, true));
            t.put(2, i + 1, s.krw, WON, 12, BLACK, i == 0 ? null : tone(s.krw - ms.get(i - 1).krw, true));
            t.put(3, i + 1, s.income == 0 ? "-" : (Object) ((double) s.save / s.income), PCT, 12);
            inc += s.income; sav += s.save;
        }
        t.put(1, 13, ms.get(11).jpy - ms.get(0).jpy, YEN, 12).put(2, 13, ms.get(11).krw - ms.get(0).krw, WON, 12);
        t.put(3, 13, inc == 0 ? "-" : String.format("평균 %.1f%%", 100.0 * sav / inc), TEXT, 12);
        t.under(1, 1, 13, HAIR).under(2, 1, 13, HAIR).before(13, 0, 3, THICK).box(THICK);
        int e = t.draw() + 1;
        String cat = t.ref(0, 1, 12);
        k.bars(sh, new int[] {e, 1, e + 9, 8}, "엔화 모인돈", AMBER, cat, List.of(MONTH_HEAD), List.of(new Series(t.ref(1, 0), "엔화", t.ref(1, 1, 12), jpy, YEN, YELLOW, false, BLACK)), 9);
        k.bars(sh, new int[] {e, 8, e + 9, 15}, "원화 모인돈", DARK_GREEN, cat, List.of(MONTH_HEAD), List.of(new Series(t.ref(2, 0), "원화", t.ref(2, 1, 12), krw, WON, DARK_GREEN, true, BLACK)), 9);
        return e + 9;
    }

    /** 늘거나 그대로면 초록, 줄면 빨강 (지출은 반대) — 2026 종합표의 색 규칙 */
    private static String tone(long diff, boolean upGood) { return diff == 0 ? UP : diff > 0 == upGood ? UP : DOWN; }

    // ═════════ 2027 양식 ═════════
    public byte[] export(Year y) {
        ExcelKit k = new ExcelKit();
        overview(k, y);
        Stat dec = lastDecember(y.year());
        for (int i = 0; i < 12; i++) month(k, y.months().get(i), i == 0 ? null : y.months().get(i - 1), i == 0 ? dec : stat(y.months().get(i - 1)));
        if (wallet != null) walletSheet(k, y.year());
        if (money != null) debtSheet(k, y.year());
        return write(k);
    }

    /** 달 시트 공통: 큰 제목 + 카드. 본문이 시작하는 줄을 돌려준다 */
    private static int top(ExcelKit k, XSSFSheet sh, int month, int[][] blocks, Stat before, Stat now, String status) {
        height(sh, 0, 70);
        k.title(sh, 0, 0, 1, 5, month + "월", today(), 50, 18, BLUE, false);
        if (status != null) k.title(sh, 0, 0, blocks[2][0], blocks[2][0] + blocks[2][1] - 1, status, null, 30, 0, DARK, false);
        sh.setTabColor(rgb(QUARTER[(now.month - 1) / 3]));
        return cards(k, sh, 1, blocks, before, now);
    }

    private void month(ExcelKit k, Month m, Month prev, Stat before) {
        XSSFSheet sh = k.sheet(m.month() + "월", 14, 100, 100, 100, 100, 100, 100, 28, 100, 110, 100, 100, 110, 28, 108, 108, 108, 108, 108);
        int top = top(k, sh, m.month(), new int[][] {{1, 6}, {8, 5}, {14, 5}}, before, stat(m), m.summary().status());

        // 수입
        height(sh, top, 45);
        k.title(sh, top, top, 1, 6, "수입", null, 25, 0, SKY, false);
        int n = m.income().size();
        Table t = k.new Table(sh, top + 1, 1, n + 1, 6);
        t.head(15, BLUE, "", "수입항목", "수입액", "총액", "퍼센트", "총액");
        for (int i = 0; i < n; i++) {
            IncomeRow x = m.income().get(i);
            t.label(i + 1, 0, x.catName(), 15, BLUE).put(i + 1, 1, x.label(), TEXT, 15).put(i + 1, 2, x.amount(), YEN, 15)
                    .put(i + 1, 3, x.catTotal(), YEN, 15).put(i + 1, 4, x.pct(), PCT, 15);
        }
        t.put(1, 5, m.incomeTotal(), YEN, 15).merge(1, 5, n, 5).under(0, 1, 5, THIN).before(1, 1, n, THIN).before(5, 0, n, THICK).box(THICK);
        int r = t.draw();

        // 엔화저축 · 원화저축
        k.title(sh, r, r + 1, 1, 6, "엔화저축💴", null, 25, 0, AMBER, false);
        List<Slice> yen = new ArrayList<>(), won = new ArrayList<>();
        Table j = saving(k, sh, r + 2, m.jpy(), YELLOW, YEN, "이달성장률", m.jpy().size() + 1, new String[] {SKY, BLUE, NAVY}, yen);
        for (int i = 0; i < m.jpy().size(); i++) { Object g = m.jpy().get(i).growth(); j.put(i + 1, 5, g == null ? "" : g, PCT, 15); }
        r = j.box(THICK).before(5, 0, j.rows - 1, THICK).box(0, 2, j.rows - 1, 2, RED_LINE).draw();
        k.title(sh, r, r + 1, 1, 6, "원화저축🇰🇷", null, 25, 0, DARK_GREEN, false);
        Table w = saving(k, sh, r + 2, m.krw(), GREEN, WON, "이달입금", Math.max(4, m.krw().size() + 1), new String[] {"CB297B", "EF5FA7", "834190"}, won);
        w.label(0, 5, "이달입금", 15, RED).put(1, 5, m.krwDeposit(), WON, 15).put(2, 5, "총금액", TEXT, 15, GOLD, NAVY).put(3, 5, m.krwTotal(), WON, 15).merge(3, 5, w.rows - 1, 5);
        r = w.box(THICK).before(5, 0, w.rows - 1, THICK).box(0, 2, w.rows - 1, 2, RED_LINE).draw() + 1;

        k.pie(sh, new int[] {r, 1, r + 8, 4}, "엔화 저축 총퍼센트", 14, AMBER, yen, false, 12, WHITE);
        k.pie(sh, new int[] {r, 4, r + 8, 7}, "원화 저축 총퍼센트", 14, DARK_GREEN, won, false, 12, WHITE);

        // 지출
        k.title(sh, top, top, 8, 12, "지출", null, 25, 0, RED, false);
        int rows = m.expense().stream().mapToInt(c -> c.rows().size()).sum();
        Map<String, Long> was = new HashMap<>();
        if (prev != null) prev.expense().forEach(c -> c.rows().forEach(x -> was.put(x.code(), x.amount())));
        Table e = k.new Table(sh, top + 1, 8, rows + 1, 5);
        e.head(15, RED, "", "지출항목", "지출액", "총액", "전달대비퍼센트");
        List<Slice> slices = new ArrayList<>();
        int i = 1;
        for (ExpenseCat c : m.expense()) {
            if (c.rows().isEmpty()) continue;
            int from = i;
            String bg = switch (c.key()) { case "INVEST" -> "86B56A"; case "FX" -> PINK; case "ALLOW" -> GRAY; default -> null; };
            for (ExpenseRow x : c.rows()) {
                Long p = was.get(x.code());
                // 1월은 설정에 적힌 분류 변화율, 그 뒤는 항목마다 전달과 비교
                Object ch = prev == null ? (i == from ? c.change() : null) : p == null || p == 0 ? (x.amount() == 0 ? (Object) 0.0 : "신규") : (Object) ((double) (x.amount() - p) / Math.abs(p));
                e.label(i, 0, "", 15, RED).put(i, 1, x.label(), TEXT, 15, BLACK, bg).put(i, 2, x.amount(), YEN, 15, BLACK, bg)
                        .put(i, 3, null, YEN, 15, BLACK, bg).put(i, 4, ch, PCT, 15, BLACK, bg);
                i++;
            }
            e.label(from, 0, c.name(), 15, RED).put(from, 3, c.total(), YEN, 15, BLACK, bg).merge(from, 0, i - 1, 0).merge(from, 3, i - 1, 3);
            if (i <= rows) e.under(i - 1, 1, 4, HAIR);
            slices.add(new Slice(e.ref(from, 0), c.name(), e.ref(from, 3), c.total(), PIE_EXPENSE[slices.size() % PIE_EXPENSE.length]));
        }
        e.under(0, 1, 4, THIN).before(1, 1, rows, THIN).box(THICK).box(0, 2, rows, 2, RED_LINE).draw();

        // 오른쪽: 어디에 썼나 · 이달 성장
        k.title(sh, top, top, 14, 18, "어디에 썼나📊", null, 25, 0, ORANGE, false);
        k.pie(sh, new int[] {top + 1, 14, top + 12, 19}, null, 0, null, slices, true, 12, BLACK);
        compare(k, sh, top + 12, 14, new int[] {1, 1, 1, 1, 1}, "이달 성장📈", before, stat(m), m.month() == 1 ? "작년 12월" : m.month() - 1 + "월", m.month() + "월");
    }

    /** 2027 저축 표의 앞 다섯 칸 (마지막 칸은 표마다 다름) */
    private static Table saving(ExcelKit k, XSSFSheet sh, int r0, List<SaveRow> rows, String color, String fmt, String last, int size, String[] pie, List<Slice> slices) {
        Table t = k.new Table(sh, r0, 1, size, 6);
        t.head(15, color, "", "저축항목", "이번달투자액", "모인돈", "총저축액", last);
        for (int i = 0; i < rows.size(); i++) {
            SaveRow x = rows.get(i);
            t.label(i + 1, 0, "", 15, color).put(i + 1, 1, x.label(), TEXT, 15).put(i + 1, 2, x.invest(), fmt, 15).put(i + 1, 3, x.cumulative(), fmt, 15);
            if (!x.firstOfCat()) continue;
            int to = i;
            while (to + 1 < rows.size() && !rows.get(to + 1).firstOfCat()) to++;
            t.label(i + 1, 0, x.catName(), 15, color).put(i + 1, 4, x.catTotal(), fmt, 15).merge(i + 1, 0, to + 1, 0).merge(i + 1, 4, to + 1, 4);
            if (to + 1 < rows.size()) t.under(to + 1, 1, 4, HAIR);
            slices.add(new Slice(t.ref(i + 1, 0), x.catName(), t.ref(i + 1, 4), x.catTotal(), pie[slices.size() % pie.length]));
        }
        return t;
    }

    private void overview(ExcelKit k, Year y) {
        Overview o = y.overview();
        List<Stat> ms = y.months().stream().map(ExcelExporter::stat).toList();
        int base = passed(y.year());
        XSSFSheet sh = k.sheet("종합표", 14, 108, 108, 108, 108, 108, 108, 108, 108, 108, 108, 108, 108, 108, 108);
        sh.setTabColor(rgb(AMBER));
        height(sh, 0, 80);
        k.title(sh, 0, 0, 1, 14, y.year() + " 돈 종합표", base == 0 ? "(계획)" : null, 50, 20, AMBER, false);
        Glance g = o.glance();
        int r = yearCards(k, sh, 1, new String[] {"총수입", "생활지출", "엔화저축", "저축률", "용돈 합계", "12월 엔화 모인돈", "12월 원화 모인돈"},
                new Object[] {g.totalIncome(), g.livingSpend(), g.jpySaving(), g.savingRate(), g.allowanceTotal(), ms.get(11).jpy, ms.get(11).krw},
                new String[] {YEN, YEN, YEN, PCT, YEN, YEN, WON});

        // 목표: 자산 | 분기성장률
        k.title(sh, r, r + 1, 1, 6, "자산", null, 25, 0, AMBER, false);
        int n = o.assets().size();
        Table t = k.new Table(sh, r + 2, 1, n + 1, 6);
        String[] ah = {"", "목표", "현상황", "부족한거", "달성율", "월필요액"};
        for (int c = 0; c < 6; c++) t.put(0, c, ah[c], TEXT, 17, BLACK, GOLD);   // 노란 바탕에는 검은 글씨가 잘 보임
        for (int i = 0; i < n; i++) {
            AssetRow a = o.assets().get(i);
            String f = a.key().equals("KRW") ? WON : YEN;
            t.put(i + 1, 0, a.name(), TEXT, 17, BLACK, GOLD).put(i + 1, 1, a.target(), f, 15).put(i + 1, 2, a.current(), f, 15).put(i + 1, 3, a.shortfall(), f, 15)
                    .put(i + 1, 4, a.rate(), PCT, 15).put(i + 1, 5, a.monthlyNeed(), f, 15);
            if (i < n - 1) t.under(i + 1, 1, 5, HAIR);
        }
        int end = t.before(5, 0, n, THICK).box(THICK).draw();
        k.title(sh, r, r + 1, 8, 14, "분기성장률", null, 25, 0, AMBER, false);
        t = k.new Table(sh, r + 2, 8, 5, new int[] {2, 2, 1, 1, 1});
        String[] h = {"", "모은돈", "성장률", "달성율", "목표"}, qc = QUARTER;
        for (int c = 0; c < 5; c++) t.put(0, c, h[c], TEXT, 17, BLACK, GOLD);
        for (int i = 0; i < 4; i++) {
            QuarterRow q = o.quarters().get(i);
            int p = q.name().indexOf('(');
            t.label(i + 1, 0, p < 0 ? q.name() : q.name().substring(0, p), 17, qc[i]).small(i + 1, 0, p < 0 ? "" : q.name().substring(p));
            t.put(i + 1, 1, q.saved(), YEN, 15).put(i + 1, 2, q.growth(), PCT, 15).put(i + 1, 3, q.rate(), PCT, 15).put(i + 1, 4, q.target(), YEN, 15);
            if (i < 3) t.under(i + 1, 1, 4, HAIR);
        }
        r = Math.max(end, t.box(THICK).draw()) + 1;

        // 그래프 자리(13줄)를 비워 두고 12달 표를 먼저 그린다 (그래프가 표의 칸을 읽음)
        int chart = r;
        r += 13;
        k.title(sh, r, r + 1, 1, 14, "수입", null, 25, 0, SKY, false);
        Table in = year(k, sh, r + 2, o.income(), BLUE);
        r += 2 + in.rows;
        k.title(sh, r, r + 1, 1, 14, "지출", null, 25, 0, RED, false);
        Table ex = year(k, sh, r + 2, o.expense(), RED);
        r += 2 + ex.rows;
        k.title(sh, chart, chart + 1, 1, 6, "수입은 어디서📊", null, 25, 0, NAVY, false);
        k.title(sh, chart, chart + 1, 8, 14, "돈은 어디로📊", null, 25, 0, ORANGE, false);
        k.pie(sh, new int[] {chart + 2, 1, chart + 13, 7}, null, 0, null, slices(in, o.income()), true, 13, BLACK);
        k.pie(sh, new int[] {chart + 2, 8, chart + 13, 15}, null, 0, null, slices(ex, o.expense()), true, 13, BLACK);

        r = growth(k, sh, r, ms, base, tops(y, base));
        r = stacked(k, sh, r, ms, base) + 1;

        // 원화저축 · 설정
        k.title(sh, r, r + 1, 1, 6, "원화저축🇰🇷", null, 25, 0, DARK_GREEN, false);
        t = k.new Table(sh, r + 2, 1, 4, new int[] {1, 2, 1, 2});
        t.head(15, GREEN, "", "저축항목", "모인돈", "총저축액");
        t.label(1, 0, "현금💴", 15, GREEN).put(1, 1, "입출금통장", TEXT, 15).put(1, 2, o.krw().kakao(), WON, 15).put(1, 3, o.krw().kakao(), WON, 15);
        t.label(2, 0, "적금🪎", 15, GREEN).put(2, 1, "적금A", TEXT, 15).put(2, 2, o.krw().youth(), WON, 15).put(2, 3, o.krw().savingsTotal(), WON, 15);
        t.put(3, 1, "적금B", TEXT, 15).put(3, 2, o.krw().housing(), WON, 15);
        t.merge(2, 0, 3, 0).merge(2, 3, 3, 3).under(1, 1, 3, THIN).box(THICK).draw();
        k.title(sh, r, r + 1, 8, 14, "설정", null, 25, 0, MAGENTA, false);
        t = k.new Table(sh, r + 2, 8, 3, new int[] {1, 1, 5});
        t.head(15, "FFAE53", "", "값", "설명");
        t.label(1, 0, "기준 월", 15, "3DCFF3").put(1, 1, o.baseMonth(), "0", 15, BLACK, "FFFBEE").put(1, 2, "오늘 날짜에 따라 자동으로 바뀝니다", TEXT, 13, BLACK, "FFFBEE");
        t.label(2, 0, "빠듯 기준", 15, TEAL).put(2, 1, o.tightThreshold(), YEN, 15, BLACK, "FFFBEE").put(2, 2, "용돈이 이 금액보다 적으면 🟡 빠듯", TEXT, 13, BLACK, "FFFBEE");
        t.cells(SOFT).draw();
    }

    private static Table year(ExcelKit k, XSSFSheet sh, int r0, List<TableRow> rows, String color) {
        int n = rows.size();
        Table t = k.new Table(sh, r0, 1, n + 1, 14);
        t.label(0, 0, "", 15, color).label(0, 13, "총합", 15, color);
        for (int i = 0; i < 12; i++) t.label(0, i + 1, MONTH_HEAD[i], 15, color);
        for (int j = 0; j < n; j++) {
            TableRow r = rows.get(j);
            String bg = color.equals(BLUE) && j % 2 == 1 ? "F7F7F6" : null;
            t.label(j + 1, 0, r.name(), 15, color);
            for (int i = 0; i < 12; i++) t.put(j + 1, i + 1, r.months()[i], YEN, 15, BLACK, bg);
            t.put(j + 1, 13, r.total(), YEN, 15, BLACK, bg);
        }
        if (color.equals(BLUE)) for (int c : new int[] {4, 7, 10}) t.before(c, 0, n, HAIR);
        t.before(13, 0, n, THICK).box(THICK).draw();
        return t;
    }

    private static List<Slice> slices(Table t, List<TableRow> rows) {
        List<Slice> s = new ArrayList<>();
        for (int i = 0; i < rows.size(); i++) s.add(new Slice(t.ref(i + 1, 0), rows.get(i).name(), t.ref(i + 1, 13), rows.get(i).total(), PIE[i % PIE.length]));
        return s;
    }

    // ═════════ 2026 양식 ═════════
    public byte[] export26(Ledger26.Year y) {
        ExcelKit k = new ExcelKit();
        overview26(k, y);
        Stat dec = lastDecember(y.year());
        for (int i = 0; i < 12; i++) month26(k, y, y.months().get(i), i == 0 ? dec : stat(y.months().get(i - 1)));
        if (wallet != null) walletSheet(k, y.year());
        if (money != null) debtSheet(k, y.year());
        return write(k);
    }

    private static List<Ledger26.Line> lines(Ledger26.Cat c) {
        return c.lines().isEmpty() ? List.of(new Ledger26.Line(null, "-", 0, null, null, false)) : c.lines();
    }

    /** 글씨 크기·칸 너비는 2027 양식과 같게 (본문 15, 긴 이름만 칸에 맞춰 작게) */
    private void month26(ExcelKit k, Ledger26.Year y, Ledger26.Month m, Stat before) {
        XSSFSheet sh = k.sheet(m.month() + "월", 14, 100, 100, 100, 100, 100, 28, 100, 110, 100, 100, 110, 28, 108, 108, 108, 108, 108);
        int top = top(k, sh, m.month(), new int[][] {{1, 5}, {7, 5}, {13, 5}}, before, stat(m), null);
        height(sh, top, 49);

        // 왼쪽: 수입 · 저금 · 자산 · 모임비
        k.title(sh, top, top, 1, 5, "수입", null, 25, 0, NAVY, false);
        int n = m.income().stream().mapToInt(c -> lines(c).size()).sum();
        Table t = k.new Table(sh, top + 1, 1, n + 1, 5);
        t.head(15, BLUE, "", "수입항목", "수입금", "항목총액", "총금액");
        int i = 1;
        for (Ledger26.Cat c : m.income()) {
            int from = i;
            for (Ledger26.Line l : lines(c)) t.label(i, 0, "", 15, BLUE).put(i, 1, l.label(), TEXT, 15).put(i++, 2, l.amount(), YEN, 15);
            t.label(from, 0, c.name(), 15, BLUE).put(from, 3, c.total(), YEN, 15).merge(from, 0, i - 1, 0).merge(from, 3, i - 1, 3);
        }
        int r = t.put(1, 4, m.incomeTotal(), YEN, 15).merge(1, 4, n, 4).box(THICK).draw();

        // 저금
        k.title(sh, r, r + 1, 1, 5, "저금", null, 25, 0, AMBER, false);
        t = k.new Table(sh, r + 2, 1, 6, 5);
        t.head(15, AMBER, "", "저금항목", "저금액", "모인돈", "총금액");
        for (i = 0; i < 4; i++) {
            Ledger26.SaveLine l = m.save().get(i);
            String f = i < 2 ? YEN : WON;
            t.put(i < 2 ? i + 1 : i + 2, 1, l.label(), TEXT, 15).put(i < 2 ? i + 1 : i + 2, 2, l.amount(), f, 15).put(i < 2 ? i + 1 : i + 2, 3, l.cumulative(), f, 15);
        }
        t.label(1, 0, "저축", 15, AMBER).merge(1, 0, 2, 0).put(1, 4, m.saveTotal(), YEN, 15).merge(1, 4, 2, 4);
        t.label(3, 0, "이달 저축액", 15, AMBER).put(3, 1, m.monthSave(), YEN, 15).merge(3, 1, 3, 2).label(3, 3, "총금액", 15, AMBER).put(3, 4, m.saveTotal(), YEN, 15);
        t.label(4, 0, "원화적금", 15, NAVY + ">" + RED).merge(4, 0, 5, 0).put(4, 4, m.krwSaveTotal(), WON, 15).merge(4, 4, 5, 4);
        r = t.under(3, 0, 4, THIN).box(THICK).draw();

        // 자산
        if (!m.assets().isEmpty()) {
            k.title(sh, r, r + 1, 1, 5, "자산", null, 25, 0, ORANGE, false);
            n = m.assets().size();
            t = k.new Table(sh, r + 2, 1, n + 1, 5);
            t.head(15, ORANGE, "", "항목", "이달 입금액", "보유량", "총합");
            int from = 1;
            for (i = 1; i <= n; i++) {
                Ledger26.Line l = m.assets().get(i - 1);
                String cat = assetCat(l), bg = cat.startsWith("미획득") ? BLACK : cat.isEmpty() ? GRAY : DARK_GREEN;
                t.label(i, 0, "", 15, bg).put(i, 1, l.label().substring(l.label().indexOf('|') + 1), TEXT, 15).put(i, 2, l.amount(), WON, 15)
                        .put(i, 3, l.qty() == null ? (Object) 0 : l.qty(), l.qty() == null || l.qty() % 1 == 0 ? INT : NUM, 15).put(i, 4, l.total() == null ? "-" : (Object) l.total(), WON, 15);
                if (i == n || !assetCat(m.assets().get(i)).equals(cat)) {
                    t.label(from, 0, cat, 15, bg).merge(from, 0, i, 0);
                    if (i < n) t.under(i, 1, 4, HAIR);
                    from = i + 1;
                }
            }
            r = t.box(THICK).draw();
        }
        List<Ledger26.SocialRow> social = y.social().stream().filter(x -> x.month() <= m.month()).toList();
        if (!social.isEmpty()) {
            k.title(sh, r, r + 1, 1, 5, "모임비", null, 25, 0, MAGENTA, false);
            n = social.size();
            t = k.new Table(sh, r + 2, 1, n + 2, new int[] {1, 2, 2});
            t.put(0, 1, "원화", TEXT, 15).put(0, 2, "엔화", TEXT, 15).put(n + 1, 0, "총합", TEXT, 15);
            for (i = 0; i < n; i++) t.put(i + 1, 0, social.get(i).month() + "월", TEXT, 15).put(i + 1, 1, social.get(i).krw(), WON, 15).put(i + 1, 2, social.get(i).jpy(), YEN, 15);
            t.put(n + 1, 1, social.stream().mapToLong(Ledger26.SocialRow::krw).sum(), WON, 15).put(n + 1, 2, social.stream().mapToLong(Ledger26.SocialRow::jpy).sum(), YEN, 15);
            t.under(0, 0, 2, THIN).before(1, 1, n + 1, THIN).box(THICK).draw();
        }

        // 가운데: ¥지출 · \\지출
        k.title(sh, top, top, 7, 11, "¥지출", null, 25, 0, RED, false);
        n = m.jpyExp().stream().mapToInt(c -> lines(c).size()).sum();
        t = k.new Table(sh, top + 1, 7, n + 1, 5);
        t.head(15, RED, "", "지출항목", "지출금액", "총금액", "지출률");
        List<Slice> slices = new ArrayList<>();
        i = 1;
        for (Ledger26.Cat c : m.jpyExp()) {
            int from = i;
            for (Ledger26.Line l : lines(c)) {
                t.put(i, 1, l.label(), TEXT, 15).put(i, 2, l.amount(), YEN, 15);
                slices.add(new Slice(t.ref(i, 1), l.label(), t.ref(i, 2), l.amount(), PIE[slices.size() % PIE.length]));
                i++;
            }
            t.label(from, 0, c.name(), 15, RED).merge(from, 0, i - 1, 0).put(from, 3, c.total(), YEN, 15).merge(from, 3, i - 1, 3)
                    .put(from, 4, c.rate(), PCT, 15).merge(from, 4, i - 1, 4);
        }
        r = t.box(THICK).draw();
        // \\지출 (원화): 원본처럼 한 표 안에서 수입(파랑)과 지출(빨강)을 나눈다
        k.title(sh, r, r + 1, 7, 11, "\\지출", null, 25, 0, RED, false);
        n = m.krw().stream().mapToInt(c -> lines(c).size()).sum();
        t = k.new Table(sh, r + 2, 7, n + 1, 5);
        t.label(0, 0, "수입/지출", 15, RED + ">" + NAVY).merge(0, 0, 0, 4);
        i = 1;
        for (Ledger26.Cat c : m.krw()) {
            int from = i;
            for (Ledger26.Line l : lines(c))
                t.put(i, 1, l.label(), TEXT, 15).put(i, 2, l.amount(), WON, 15).put(i++, 3, c.total() == 0 ? 0.0 : (double) l.amount() / c.total(), PCT2, 15);
            t.label(from, 0, c.name(), 15, c.key().equals("IN") ? SKY + ">" + NAVY : "FF644E>" + DARK_RED).merge(from, 0, i - 1, 0)
                    .put(from, 4, c.total(), WON, 15).merge(from, 4, i - 1, 4);
            if (i <= n) t.under(i - 1, 1, 4, HAIR);
        }
        t.box(THICK).draw();

        // 오른쪽: 어디에 썼나 · 이달 성장 · 부채
        k.title(sh, top, top, 13, 17, "어디에 썼나📊", null, 25, 0, ORANGE, false);
        k.pie(sh, new int[] {top + 1, 13, top + 14, 18}, null, 0, null, slices, true, 12, BLACK);
        r = compare(k, sh, top + 14, 13, new int[] {1, 1, 1, 1, 1}, "이달 성장📈", before, stat(m), m.month() == 1 ? "작년 12월" : m.month() - 1 + "월", m.month() + "월");
        if (!m.debts().isEmpty()) {
            k.title(sh, r, r + 1, 13, 17, "부채", null, 25, 0, DARK, false);
            // 원화 부채 먼저, 그다음 엔화 부채 (총액은 통화별로)
            List<Ledger26.DebtLine> ds = m.debts().stream().sorted(Comparator.comparing(Ledger26.DebtLine::yen)).toList();
            n = ds.size();
            t = k.new Table(sh, r + 2, 13, n + 1, 5);
            String[] h = {"", "금액", "반환액", "남은금", "총액"};
            for (i = 0; i < 5; i++) t.put(0, i, h[i], TEXT, 18, RED, DARK);
            int won = (int) ds.stream().filter(d -> !d.yen()).count();
            for (i = 1; i <= n; i++) {
                Ledger26.DebtLine d = ds.get(i - 1);
                String f = d.yen() ? YEN : WON;
                t.put(i, 0, d.label(), TEXT, 15, RED, DARK).put(i, 1, d.amount(), f, 15).put(i, 2, d.repaid(), f, 15).put(i, 3, d.remain(), f, 15);
            }
            if (won > 0) t.put(1, 4, m.debtRemain(), WON, 15).merge(1, 4, won, 4);
            if (won < n) t.put(won + 1, 4, m.debtRemainJpy(), YEN, 15).merge(won + 1, 4, n, 4);
            if (won > 0 && won < n) t.under(won, 1, 4, HAIR);
            t.box(THICK).draw();
        }
    }

    private static String assetCat(Ledger26.Line l) { int p = l.label().indexOf('|'); return p < 0 ? "" : l.label().substring(0, p); }

    private void overview26(ExcelKit k, Ledger26.Year y) {
        List<Stat> ms = y.months().stream().map(ExcelExporter::stat).toList();
        int base = passed(y.year());
        XSSFSheet sh = k.sheet("올해종합표", 14, 108, 108, 108, 108, 108, 108, 108, 108, 108, 108, 108, 108, 108, 108);
        sh.setTabColor(rgb(AMBER));
        height(sh, 0, 80);
        k.title(sh, 0, 0, 1, 14, y.year() + " 돈 종합표", null, 50, 0, AMBER, false);
        long inc = ms.stream().mapToLong(Stat::income).sum(), sav = ms.stream().mapToLong(Stat::save).sum();
        int r = yearCards(k, sh, 1, new String[] {"총수입", "생활·예상외 지출", "저금", "저축률", "용돈 합계", "12월 엔화 모인돈", "12월 원화 모인돈"},
                new Object[] {inc, ms.stream().mapToLong(Stat::spend).sum(), sav, inc == 0 ? "-" : (Object) ((double) sav / inc), ms.stream().mapToLong(Stat::allow).sum(), ms.get(11).jpy, ms.get(11).krw},
                new String[] {YEN, YEN, YEN, PCT, YEN, YEN, WON});

        k.title(sh, r, r + 1, 1, 14, "올해자산목표", null, 25, 0, AMBER, false);
        int n = y.goals().size();
        Table t = k.new Table(sh, r + 2, 1, n + 1, new int[] {2, 4, 4, 4});
        t.head(15, SUNSET, "", "총금액", "목표", "달성률");
        for (int i = 0; i < n; i++) {
            Ledger26.GoalRow g = y.goals().get(i);
            String f = g.key().equals("KRW") ? WON : YEN, c = g.key().equals("INCOME") ? BLUE : g.key().equals("SAVE") ? YELLOW : GREEN;
            double p = g.rate() == null ? 0 : g.rate();
            // 원본의 달성률 색: 100 이상 파랑 · 81 하늘 · 51 초록 · 41 주황 · 그 아래 빨강 · 마이너스 진빨강
            String bg = g.rate() == null ? null : p >= 1 ? "A0D1FF" : p > 0.8 ? "A2F1EC" : p > 0.5 ? UP : p > 0.4 ? "FFD796" : p >= 0 ? DOWN : DARK_RED;
            t.label(i + 1, 0, g.name(), 15, c).put(i + 1, 1, g.current(), f, 17).put(i + 1, 2, g.target(), f, 17)
                    .put(i + 1, 3, g.rate() == null ? "-" : (Object) p, PCT, 17, p < 0 ? WHITE : BLACK, bg);
            if (i < n - 1) t.under(i + 1, 1, 3, HAIR);
        }
        r = t.under(0, 1, 3, THIN).before(1, 1, n, THIN).box(THICK).draw() + 1;

        // 그래프 자리(13줄)를 비워 두고 12달 표를 먼저 그린다 (그래프가 표의 칸을 읽음)
        int chart = r;
        r += 13;
        k.title(sh, r, r + 1, 1, 14, "￥총합표", null, 25, 0, AMBER, false);
        Table tot = year26(k, sh, r + 2, y, y.totals(), true);
        r += 2 + tot.rows;
        k.title(sh, r, r + 1, 1, 14, "지출표", null, 25, 0, RED, false);
        Table ex = year26(k, sh, r + 2, y, y.expense(), false);
        r += 2 + ex.rows;
        Ledger26.TableRow in = y.totals().get(0), sv = y.totals().get(1);
        k.title(sh, chart, chart + 1, 1, 9, "달마다 수입과 저금📊", null, 25, 0, NAVY, false);
        k.title(sh, chart, chart + 1, 11, 14, "돈은 어디로📊", null, 25, 0, ORANGE, false);
        k.bars(sh, new int[] {chart + 2, 1, chart + 13, 10}, null, null, tot.ref(0, 1, 12), List.of(MONTH_HEAD), List.of(
                new Series(tot.ref(1, 0), in.name(), tot.ref(1, 1, 12), Arrays.stream(in.months()).asDoubleStream().toArray(), YEN, BLUE, false, "004D80"),
                new Series(tot.ref(2, 0), sv.name(), tot.ref(2, 1, 12), Arrays.stream(sv.months()).asDoubleStream().toArray(), YEN, "FFB300", true, BLACK)), 11);
        List<Slice> s = new ArrayList<>();
        for (int i = 0; i < y.expense().size(); i++) s.add(new Slice(ex.ref(i + 1, 0), y.expense().get(i).name(), ex.ref(i + 1, 13), y.expense().get(i).total(), PIE[i]));
        k.pie(sh, new int[] {chart + 2, 11, chart + 13, 15}, null, 0, null, s, false, 13, WHITE);

        r = growth(k, sh, r, ms, base, tops26(y.year()));
        stacked(k, sh, r, ms, base);
    }

    /** 2026 종합표의 12달 표. 전달보다 좋아지면 초록, 나빠지면 빨강 */
    private static Table year26(ExcelKit k, XSSFSheet sh, int r0, Ledger26.Year y, List<Ledger26.TableRow> rows, boolean totals) {
        int n = rows.size();
        String head = totals ? SUNSET : RED;
        long income = y.totals().get(0).total();
        Table t = k.new Table(sh, r0, 1, n + 1, 14);
        t.label(0, 0, "", 15, head).label(0, 13, totals ? "총합" : "퍼센트", 15, head);
        for (int i = 0; i < 12; i++) t.label(0, i + 1, MONTH_HEAD[i], 15, head);
        for (int j = 0; j < n; j++) {
            Ledger26.TableRow x = rows.get(j);
            boolean krw = x.key().equals("KRW"), upGood = totals || x.key().equals("SAVE");
            t.label(j + 1, 0, x.name(), 15, !totals ? RED : krw ? DARK_GREEN : x.key().equals("SAVE") ? YELLOW : BLUE);
            for (int i = 0; i < 12; i++)
                t.put(j + 1, i + 1, x.months()[i], krw ? WON : YEN, 15, BLACK, i == 0 || !y.months().get(i).hasData() ? null : tone(x.months()[i] - x.months()[i - 1], upGood));
            // 총합 칸: 원화변동은 1월 → 12월 성장률, 지출표는 수입에서 차지하는 비율
            if (krw) {
                long a = x.months()[0], b = x.months()[11];
                t.put(j + 1, 13, a <= 0 ? "-" : (Object) ((double) (b - a) / a), PCT, 15, BLACK, a <= 0 ? null : tone(b - a, true));
            } else if (totals) t.put(j + 1, 13, x.total(), YEN, 15);
            else t.put(j + 1, 13, income == 0 ? "-" : (Object) ((double) x.total() / income), "0.00%_);\\(0.00%\\)", 15);
            if (totals && j < n - 1) t.under(j + 1, 0, 13, HAIR);
        }
        t.under(0, 0, 13, THIN).box(totals ? MEDIUM : THICK).draw();
        return t;
    }

    // ═════════ 지출 내역 · 부채 (원본에 없는 시트, 같은 모양으로) ═════════
    /** 지갑에 적은 한 해 기록: 날짜 · 구분 · 계좌 · 장소 · 내용 · 금액 · 분류 · 메모 (앱 지갑의 '최근 지출'과 같은 자료) */
    private void walletSheet(ExcelKit k, int year) {
        XSSFSheet sh = k.sheet("지출 내역", 14, 90, 85, 130, 100, 190, 100, 90, 400);
        sh.getPrintSetup().setFitHeight((short) 0);   // 줄이 많으면 여러 장으로
        Map<String, String> acc = new HashMap<>();
        for (WalletService.Acc a : wallet.accounts()) acc.put(a.id(), a.name());
        Map<String, String> kindName = Map.of("EXPENSE", "지출", "INCOME", "수입", "TRANSFER", "이체", "ADJUST", "잔고 맞추기");
        List<WalletService.Tx> xs = wallet.txs().stream().filter(x -> x.date() != null && x.date().getYear() == year && !x.planned()).toList();
        height(sh, 0, 49);
        k.title(sh, 0, 0, 1, 8, "지출 내역", "(" + year + "년)", 30, 15, RED, false);
        Table t = k.new Table(sh, 1, 1, xs.size() + 2, 8);
        t.head(15, RED, "날짜", "구분", "계좌", "장소", "내용", "금액", "분류", "메모");
        long spend = 0;
        for (int i = 0; i < xs.size(); i++) {
            WalletService.Tx x = xs.get(i);
            String bg = i % 2 == 1 ? "F7F7F6" : null;
            Object[] v = {x.date().toString(), kindName.getOrDefault(x.kind(), x.kind()), acc.getOrDefault(x.account(), ""), x.place(), x.item(), x.amount(), x.category(), x.memo()};
            if ("TRANSFER".equals(x.kind()))   // 폰의 '넣었어요·뺐어요' 버튼이 남긴 말은 엑셀에서 설명체로
                for (int c : new int[] {4, 7}) if (v[c] instanceof String w) v[c] = w.replace("넣었어요", "넣음").replace("뺐어요", "뺌");
            for (int c = 0; c < 8; c++) t.put(i + 1, c, v[c], YEN, 12, BLACK, bg);
            t.wrap(i + 1, 7);
            if (x.kind().equals("EXPENSE")) spend += x.amount();
        }
        int end = xs.size() + 1;
        for (int c = 0; c < 8; c++) t.label(end, c, "", 15, RED);
        if (xs.isEmpty()) t.label(end, 0, "아직 기록이 없습니다", 15, RED).merge(end, 0, end, 7);
        else t.label(end, 0, "지출 합계", 15, RED).merge(end, 0, end, 4).put(end, 5, spend, YEN, 15, WHITE, RED);
        t.box(THICK).draw();
        sh.createFreezePane(0, 2);
        sh.setTabColor(rgb("8E7CFF"));
    }

    /** 부채: 달마다 이달 전 남은 돈 · 이달 갚은 돈 · 남은 돈 (달을 넘겨 이어짐) */
    private void debtSheet(ExcelKit k, int year) {
        XSSFSheet sh = k.sheet("부채", 14, 80, 180, 150, 150, 150, 28, 260, 190, 150, 150, 150);
        sh.setTabColor(rgb(DARK));
        List<Object[]> rows = new ArrayList<>();
        for (var e : money.debts(year).entrySet())
            for (Map<String, Object> d : e.getValue())
                if (!MoneyService.THANKS.equals(d.get("category"))) rows.add(new Object[] {e.getKey() + "월", d.get("name"), d.get("before"), d.get("pay"), d.get("remain"), "KRW".equals(d.get("currency")) ? WON : YEN});
        height(sh, 0, 49);
        k.title(sh, 0, 0, 1, 5, "부채", "(" + year + "년)", 30, 15, DARK, false);
        Table t = k.new Table(sh, 1, 1, Math.max(1, rows.size()) + 1, 5);
        String[] h = {"달", "항목", "이달 전 남은 돈", "이달 갚은 돈", "남은 돈"};
        for (int i = 0; i < 5; i++) t.put(0, i, h[i], TEXT, 15, RED, DARK);
        for (int i = 0; i < rows.size(); i++)
            for (int c = 0; c < 5; c++) t.put(i + 1, c, rows.get(i)[c], (String) rows.get(i)[5], 14, c == 0 ? RED : BLACK, c == 0 ? DARK : null);
        if (rows.isEmpty()) t.put(1, 0, "부채 없음", TEXT, 14).merge(1, 0, 1, 4);
        t.box(THICK).draw();

        // 마음의 빚: 달마다 되풀이하지 않고 12월 기준으로 한 번만
        List<Map<String, Object>> ds = money.debts(year).get(12).stream().filter(d -> MoneyService.THANKS.equals(d.get("category"))).toList();
        if (ds.isEmpty()) return;
        k.title(sh, 0, 0, 7, 11, "마음의 빚💝", "(갚을 돈·총자산에 안 넣음)", 30, 15, "CB297B", false);
        int n = ds.size();
        t = k.new Table(sh, 1, 7, n + 1, 5);
        t.head(15, "CB297B", "누가 · 무엇", "메모", "받은 돈", "드린 돈", "남은 마음");
        for (int i = 0; i < n; i++) {
            Map<String, Object> d = ds.get(i);
            long total = ((Number) d.get("total")).longValue(), remain = ((Number) d.get("remain")).longValue();
            String f = "KRW".equals(d.get("currency")) ? WON : YEN;
            t.put(i + 1, 0, d.get("name"), TEXT, 14).put(i + 1, 1, d.get("memo") == null ? "" : d.get("memo"), TEXT, 14)
                    .put(i + 1, 2, total, f, 14).put(i + 1, 3, total - remain, f, 14).put(i + 1, 4, remain, f, 14);
            if (i < n - 1) t.under(i + 1, 0, 4, HAIR);
        }
        t.box(THICK).draw();
    }
}
