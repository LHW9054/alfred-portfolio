package com.alfred.money;

import java.util.*;

/**
 * 2026 양식 가계부 ('가계부 양식(2026)' 과 같은 표 구성).
 * 표마다 항목이 자유롭게 늘어나고, 아래 칸만 자동 계산한다:
 *  - 수입 총금액 = 항목 합
 *  - ¥지출: 저축 = 저금표 '이달 저축액', 용돈 = 수입 − 생활비 − 저축 − 예상외 지출, 지출률 = 분류 총액 ÷ 수입
 *  - 저금: 모인돈 = 저금액 + 전월 모인돈 (1월은 연초 이월값)
 *  - \지출(원화): 적금 = 적금A + 적금B 저금액, 수입·지출 총액
 *  - 부채: 남은금 = 금액 − 반환액
 *  - 종합표: 지출표 · ￥총합표(수입/저금/원화변동) · 올해자산목표
 * 자산 · 모임비는 입력한 값을 그대로 보여 준다.
 */
public final class Ledger26 {
    public record Row(String id, int month, String tbl, String cat, String label, long amount, Double qty, Long total, int sort) {}

    public record Line(String id, String label, long amount, Double qty, Long total, boolean auto) {}
    public record Cat(String key, String name, List<Line> lines, long total, Double rate, Double change) {}
    public record SaveLine(String id, String slot, String label, long amount, long cumulative) {}
    public record DebtLine(String id, String label, long amount, long repaid, long remain, boolean yen) {}   // yen: cat = DEBT_JPY (엔화로 빌린 돈)
    public record Summary(long income, long life, long save, long extra, long allowance, String status) {}

    public record Month(int month, boolean hasData, Summary summary,
                        List<Cat> income, long incomeTotal,
                        List<Cat> jpyExp,
                        List<SaveLine> save, long monthSave, long saveTotal, long krwSaveTotal,
                        List<Cat> krw, long krwIn, long krwOut,
                        List<Line> assets, List<DebtLine> debts, long debtRemain, long krwChange, long debtRemainJpy) {}

    public record TableRow(String key, String name, long[] months, Long total) {}
    public record GoalRow(String key, String name, long current, long target, Double rate) {}
    public record SocialRow(String id, int month, long krw, long jpy) {}

    public record Year(int year, String form, List<Month> months, List<TableRow> expense, List<TableRow> totals,
                       List<GoalRow> goals, List<SocialRow> social, long socialKrw, long socialJpy,
                       int baseMonth, long tightThreshold, Map<String, Long> goalTargets, Map<String, Long> carryAmount, List<Row> rows) {}

    public static final String[][] INCOME_CATS = {{"고정수입", "고정수입"}, {"변동수입", "변동수입"}, {"기타수입", "기타수입"}};
    public static final String[][] SAVE_SLOTS = {{"S_SAVE1", "저축"}, {"S_SAVE2", "저축"}, {"S_YOUTH", "원화적금"}, {"S_HOUSING", "원화적금"}};

    public static Year compute(int year, List<Row> rows, Map<String, Long> carry, Map<String, Long> goals, int baseMonth, long tight) {
        List<Month> months = new ArrayList<>();
        Map<String, Long> prevCum = new HashMap<>();
        for (String[] s : SAVE_SLOTS) prevCum.put(s[0], carry.getOrDefault(s[0], 0L));
        Map<String, Long> prevCat = new HashMap<>();

        for (int m = 1; m <= 12; m++) {
            final int mm = m;
            List<Row> mr = rows.stream().filter(r -> r.month() == mm)
                    .sorted(Comparator.comparingInt(Row::sort).thenComparing(Row::id)).toList();

            // 수입
            List<Cat> income = new ArrayList<>();
            long incomeTotal = 0;
            Set<String> incCats = new LinkedHashSet<>();
            for (String[] c : INCOME_CATS) incCats.add(c[0]);
            mr.stream().filter(r -> r.tbl().equals("INCOME")).forEach(r -> incCats.add(r.cat() == null ? "기타수입" : r.cat()));
            for (String c : incCats) {
                List<Line> lines = mr.stream().filter(r -> r.tbl().equals("INCOME") && c.equals(r.cat() == null ? "기타수입" : r.cat()))
                        .map(r -> new Line(r.id(), r.label(), r.amount(), null, null, false)).toList();
                long t = lines.stream().mapToLong(Line::amount).sum();
                incomeTotal += t;
                income.add(new Cat(c, c, lines, t, null, null));
            }

            // 저금
            List<SaveLine> save = new ArrayList<>();
            Map<String, Long> cum = new HashMap<>();
            Map<String, Long> amt = new HashMap<>();
            for (String[] s : SAVE_SLOTS) {
                Row r = mr.stream().filter(x -> x.tbl().equals("SAVE") && s[0].equals(x.cat())).findFirst().orElse(null);
                long a = r == null ? 0 : r.amount();
                long c = a + prevCum.get(s[0]);
                amt.put(s[0], a);
                cum.put(s[0], c);
                save.add(new SaveLine(r == null ? null : r.id(), s[0], r == null ? defaultSaveLabel(s[0]) : r.label(), a, c));
            }
            long monthSave = amt.get("S_SAVE1") + amt.get("S_SAVE2");
            long saveTotal = cum.get("S_SAVE1") + cum.get("S_SAVE2");
            long krwSaveTotal = cum.get("S_YOUTH") + cum.get("S_HOUSING");

            // ¥지출
            List<Line> life = lines(mr, "JPY_EXP", "LIFE");
            List<Line> extra = lines(mr, "JPY_EXP", "EXTRA");
            long lifeT = life.stream().mapToLong(Line::amount).sum();
            long extraT = extra.stream().mapToLong(Line::amount).sum();
            long allowance = incomeTotal - lifeT - monthSave - extraT;
            final long inc = incomeTotal;
            Map<String, Long> catTotals = Map.of("LIFE", lifeT, "SAVE", monthSave, "EXTRA", extraT, "ALLOW", allowance);
            List<Cat> jpyExp = new ArrayList<>();
            jpyExp.add(cat("LIFE", "생활비", life, lifeT, inc, prevCat));
            jpyExp.add(cat("SAVE", "저축", List.of(new Line(null, "저금", monthSave, null, null, true)), monthSave, inc, prevCat));
            jpyExp.add(cat("EXTRA", "예상외 지출", extra, extraT, inc, prevCat));
            jpyExp.add(cat("ALLOW", "용돈", List.of(new Line(null, "용돈", allowance, null, null, true)), allowance, inc, prevCat));

            // \지출 (원화)
            List<Line> kin = lines(mr, "KRW", "IN");
            List<Line> kout = new ArrayList<>();
            long savingKrw = amt.get("S_YOUTH") + amt.get("S_HOUSING");
            kout.add(new Line(null, "적금", savingKrw, null, null, true));
            kout.addAll(lines(mr, "KRW", "OUT"));
            long krwIn = kin.stream().mapToLong(Line::amount).sum();
            long krwOut = kout.stream().mapToLong(Line::amount).sum();
            List<Cat> krw = List.of(new Cat("IN", "수입", kin, krwIn, null, null), new Cat("OUT", "지출", kout, krwOut, null, null));

            // 자산 · 부채
            List<Line> assets = mr.stream().filter(r -> r.tbl().equals("ASSET"))
                    .map(r -> new Line(r.id(), (r.cat() == null ? "" : r.cat() + "|") + r.label(), r.amount(), r.qty(), r.total(), false)).toList();
            List<DebtLine> debts = mr.stream().filter(r -> r.tbl().equals("DEBT"))
                    .map(r -> {
                        long repaid = r.qty() == null ? 0 : Math.round(r.qty());
                        return new DebtLine(r.id(), r.label(), r.amount(), repaid, r.amount() - repaid, "DEBT_JPY".equals(r.cat()));
                    }).toList();
            long debtRemain = debts.stream().filter(x -> !x.yen()).mapToLong(DebtLine::remain).sum();
            long debtRemainJpy = debts.stream().filter(DebtLine::yen).mapToLong(DebtLine::remain).sum();
            long cash = mr.stream().filter(r -> r.tbl().equals("ASSET") && "현금".equals(r.label()) && r.total() != null)
                    .mapToLong(Row::total).sum();

            String status;
            if (incomeTotal == 0) status = "⚪ 수입 없음";
            else if (allowance < 0) status = "🔴 적자";
            else if (saveTotal < 0) status = "🔴 저축 부족";
            else if (allowance < tight) status = "🟡 빠듯";
            else status = "🟢 여유";

            boolean has = mr.stream().anyMatch(r -> !r.tbl().equals("SOCIAL"));
            months.add(new Month(m, has, new Summary(incomeTotal, lifeT, monthSave, extraT, allowance, status),
                    income, incomeTotal, jpyExp, save, monthSave, saveTotal, krwSaveTotal, krw, krwIn, krwOut,
                    assets, debts, debtRemain, krwSaveTotal + cash, debtRemainJpy));
            prevCum.putAll(cum);
            prevCat = new HashMap<>(catTotals);
        }

        // 종합표
        String[][] expDefs = {{"LIFE", "생활금"}, {"SAVE", "저금"}, {"EXTRA", "예상외지출"}, {"ALLOW", "용돈"}};
        List<TableRow> expense = new ArrayList<>();
        for (String[] d : expDefs) {
            long[] v = new long[12];
            for (int i = 0; i < 12; i++) {
                Summary s = months.get(i).summary();
                v[i] = switch (d[0]) { case "LIFE" -> s.life(); case "SAVE" -> s.save(); case "EXTRA" -> s.extra(); default -> s.allowance(); };
            }
            expense.add(new TableRow(d[0], d[1], v, Arrays.stream(v).sum()));
        }
        long[] inc = new long[12], sav = new long[12], kc = new long[12];
        for (int i = 0; i < 12; i++) {
            inc[i] = months.get(i).incomeTotal();
            sav[i] = months.get(i).monthSave();
            kc[i] = months.get(i).krwChange();
        }
        List<TableRow> totals = List.of(new TableRow("INCOME", "수입", inc, Arrays.stream(inc).sum()),
                new TableRow("SAVE", "저금", sav, Arrays.stream(sav).sum()),
                new TableRow("KRW", "원화변동", kc, null));
        long incSum = Arrays.stream(inc).sum(), savSum = Arrays.stream(sav).sum();
        List<GoalRow> goalRows = List.of(
                goal("INCOME", "수입", incSum, goals.getOrDefault("INCOME", 0L)),
                goal("SAVE", "저금", savSum, goals.getOrDefault("SAVE", 0L)),
                goal("KRW", "원화", months.get(11).krwSaveTotal(), goals.getOrDefault("KRW", 0L)),
                goal("JPY", "엔화", months.get(11).saveTotal(), goals.getOrDefault("JPY", 0L)));

        List<SocialRow> social = rows.stream().filter(r -> r.tbl().equals("SOCIAL")).sorted(Comparator.comparingInt(Row::month))
                .map(r -> new SocialRow(r.id(), r.month(), r.amount(), r.qty() == null ? 0 : Math.round(r.qty()))).toList();
        return new Year(year, "2026", months, expense, totals, goalRows, social,
                social.stream().mapToLong(SocialRow::krw).sum(), social.stream().mapToLong(SocialRow::jpy).sum(),
                baseMonth, tight, goals, carry, rows);
    }

    static String defaultSaveLabel(String slot) {
        return switch (slot) { case "S_SAVE1" -> "생활안전금"; case "S_SAVE2" -> "현금"; case "S_YOUTH" -> "적금A"; default -> "적금B"; };
    }

    private static List<Line> lines(List<Row> mr, String tbl, String cat) {
        return mr.stream().filter(r -> r.tbl().equals(tbl) && cat.equals(r.cat()))
                .map(r -> new Line(r.id(), r.label(), r.amount(), null, null, false)).toList();
    }

    private static Cat cat(String key, String name, List<Line> lines, long total, long income, Map<String, Long> prev) {
        Long p = prev.get(key);
        Double change = p == null || p <= 0 ? null : (double) (total - p) / p;
        return new Cat(key, name, lines, total, income == 0 ? null : (double) total / income, change);
    }

    private static GoalRow goal(String key, String name, long current, long target) {
        return new GoalRow(key, name, current, target, target == 0 ? null : (double) current / target);
    }

    private Ledger26() {}
}
