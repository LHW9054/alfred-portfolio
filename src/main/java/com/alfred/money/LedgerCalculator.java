package com.alfred.money;

import com.alfred.money.Ledger.*;
import com.alfred.money.MoneyTemplate.Cat;
import com.alfred.money.MoneyTemplate.Item;
import java.util.*;

/**
 * 가계부 명세(가계부_명세.md) 3장·4장 규칙을 그대로 옮긴 계산기.
 * DB 와 무관한 순수 계산이라 단위 테스트로 검증한다.
 */
public final class LedgerCalculator {
    public static final String NEW = "신규";

    public static Year compute(LedgerInput in) {
        List<Month> months = new ArrayList<>();

        // 전월 상태 (1월은 연초 이월값)
        Map<String, Long> prevCum = new HashMap<>();
        for (Item it : MoneyTemplate.ITEMS)
            if (it.section().equals("JPY") || it.section().equals("KRW"))
                prevCum.put(it.code(), in.carryAmount.getOrDefault(it.code(), 0L));
        Map<String, Long> prevJpyCat = jpyCatTotals(prevCum);
        Map<String, Long> prevExp = new HashMap<>();
        for (Cat c : MoneyTemplate.EXPENSE_CATS) prevExp.put(c.key(), in.carryAmount.getOrDefault("PREV_" + c.key(), 0L));

        for (int m = 1; m <= 12; m++) {
            final int month = m;
            boolean jan = m == 1;

            // 3.1 수입
            long incomeTotal = 0;
            for (Item it : in.items("INCOME")) incomeTotal += in.amount(m, it.code());
            List<IncomeRow> income = new ArrayList<>();
            for (Item it : in.items("INCOME")) {
                long a = in.amount(m, it.code());
                income.add(new IncomeRow(it.catKey(), it.catName(), it.code(), in.label(m, it.code()), a, a,
                        incomeTotal == 0 ? 0 : (double) a / incomeTotal));
            }

            // 3.2 엔화저축
            Map<String, Long> cum = new HashMap<>();
            long invest = 0;
            for (Item it : MoneyTemplate.section("JPY")) {
                long a = in.amount(m, it.code());
                invest += a;
                cum.put(it.code(), a + prevCum.get(it.code()));
            }
            Map<String, Long> jpyCat = jpyCatTotals(cum);
            Map<String, Object> growth = new HashMap<>();
            for (Cat c : MoneyTemplate.JPY_CATS) {
                Double fixed = jan ? in.carryPct.get("GROWTH_" + c.key()) : null;
                growth.put(c.key(), fixed != null ? fixed : growth(jpyCat.get(c.key()), prevJpyCat.get(c.key())));
            }
            List<SaveRow> jpy = saveRows(in, m, "JPY", cum, jpyCat, growth);

            // 3.3 지출
            Map<String, Long> expTotal = new LinkedHashMap<>();
            Map<String, List<ExpenseRow>> expRows = new LinkedHashMap<>();
            for (Cat c : MoneyTemplate.EXPENSE_CATS) { expTotal.put(c.key(), 0L); expRows.put(c.key(), new ArrayList<>()); }
            for (Item it : in.items("EXPENSE")) {
                if (it.auto()) continue;
                long a = in.amount(m, it.code());
                expTotal.merge(it.catKey(), a, Long::sum);
                expRows.get(it.catKey()).add(new ExpenseRow(it.code(), in.label(m, it.code()), a, false));
            }
            expTotal.put("INVEST", invest);
            expRows.get("INVEST").add(new ExpenseRow("EX_INVEST", "투자·저축", invest, true));
            long allowance = incomeTotal - invest - expTotal.get("FX") - expTotal.get("UTIL") - expTotal.get("LIFE")
                    - expTotal.get("GROC") - expTotal.get("SPEC");
            expTotal.put("ALLOW", allowance);
            expRows.get("ALLOW").add(new ExpenseRow("EX_ALLOW", "용돈", allowance, true));

            List<ExpenseCat> expense = new ArrayList<>();
            for (Cat c : MoneyTemplate.EXPENSE_CATS) {
                long now = expTotal.get(c.key());
                Double fixed = jan ? in.carryPct.get("PCT_" + c.key()) : null;
                Double change = fixed != null ? fixed : change(now, prevExp.get(c.key()));
                expense.add(new ExpenseCat(c.key(), c.name(), expRows.get(c.key()), now, change));
            }

            // 3.4 원화저축 (KRW)
            long krwDeposit = 0;
            for (Item it : MoneyTemplate.section("KRW")) {
                long a = in.amount(m, it.code());
                krwDeposit += a;
                cum.put(it.code(), a + prevCum.get(it.code()));
            }
            Map<String, Long> krwCat = Map.of("CASH", cum.get("KS_KAKAO"), "SAVING", cum.get("KS_YOUTH") + cum.get("KS_HOUSING"));
            List<SaveRow> krw = saveRows(in, m, "KRW", cum, krwCat, Map.of());
            long krwTotal = krwCat.get("CASH") + krwCat.get("SAVING");

            // 3.5 요약
            long spend = expTotal.get("FX") + expTotal.get("UTIL") + expTotal.get("LIFE") + expTotal.get("GROC") + expTotal.get("SPEC");
            boolean savingNegative = MoneyTemplate.section("JPY").stream().anyMatch(it -> cum.get(it.code()) < 0);
            String status;
            if (incomeTotal == 0) status = "⚪ 수입 없음";
            else if (allowance < 0) status = "🔴 적자";
            else if (savingNegative) status = "🔴 저축 부족";
            else if (allowance < in.tightThreshold) status = "🟡 빠듯";
            else status = "🟢 여유";

            months.add(new Month(month, in.hasData(month), new Summary(incomeTotal, spend, invest, allowance, status),
                    income, incomeTotal, jpy, expense, krw, krwDeposit, krwTotal));

            prevCum.putAll(cum);
            prevJpyCat = jpyCat;
            prevExp = expTotal;
        }

        return new Year(in.year, months, overview(in, months), in.goals, in.carryAmount, in.carryPct);
    }

    private static Map<String, Long> jpyCatTotals(Map<String, Long> cum) {
        return Map.of("CASH", cum.get("JS_CASH_LIFE") + cum.get("JS_CASH_EMERG"),
                "STOCK", cum.get("JS_STOCK"), "GOLD", cum.get("JS_GOLD"));
    }

    private static List<SaveRow> saveRows(LedgerInput in, int m, String section, Map<String, Long> cum,
                                          Map<String, Long> catTotal, Map<String, Object> growth) {
        List<SaveRow> rows = new ArrayList<>();
        String lastCat = null;
        for (Item it : MoneyTemplate.section(section)) {
            boolean first = !it.catKey().equals(lastCat);
            lastCat = it.catKey();
            rows.add(new SaveRow(it.catKey(), it.catName(), it.code(), in.label(m, it.code()), in.amount(m, it.code()),
                    cum.get(it.code()), catTotal.get(it.catKey()), first, growth.get(it.catKey())));
        }
        return rows;
    }

    /** 3.2 이달성장률: 전월 ≤ 0 이면 (이번 달 > 0 → "신규", 아니면 빈칸), 그 밖에는 증감률 */
    static Object growth(long now, long prev) {
        if (prev <= 0) return now > 0 ? NEW : null;
        return (double) (now - prev) / prev;
    }

    /** 3.3 전달대비퍼센트: 전월 ≤ 0 이면 빈칸 */
    static Double change(long now, long prev) {
        return prev <= 0 ? null : (double) (now - prev) / prev;
    }

    static double round3(double v) { return Math.round(v * 1000) / 1000.0; }

    // ───────── 4. 종합표 ─────────
    private static Overview overview(LedgerInput in, List<Month> months) {
        int base = Math.max(1, Math.min(12, in.baseMonth));
        Month b = months.get(base - 1);
        int remain = 12 - base;

        // 4.1 자산
        List<AssetRow> assets = new ArrayList<>();
        String[][] defs = {{"CASH", "🇯🇵엔화현금"}, {"STOCK", "🇯🇵주식💹"}, {"GOLD", "🇯🇵금🪎"}};
        for (String[] d : defs) {
            long current = b.jpy().stream().filter(r -> r.catKey().equals(d[0])).findFirst().map(SaveRow::catTotal).orElse(0L);
            long target = in.goals.getOrDefault(d[0], 0L);
            long shortfall = Math.max(0, target - current);
            assets.add(new AssetRow(d[0], d[1], target, current, shortfall,
                    target == 0 ? null : round3((double) current / target),
                    remain <= 0 ? 0 : (double) shortfall / remain));
        }

        // 원화 목표 (₩): 원화 모인돈 전체 (12/7: 총자산표에서도 봄)
        long won = b.krwTotal(), wonGoal = in.goals.getOrDefault("KRW", 0L), wonShort = Math.max(0, wonGoal - won);
        assets.add(new AssetRow("KRW", "🇰🇷원화", wonGoal, won, wonShort, wonGoal == 0 ? null : round3((double) won / wonGoal),
                remain <= 0 ? 0 : (double) wonShort / remain));

        // 4.2 지출 / 4.3 수입
        List<TableRow> expense = new ArrayList<>();
        for (Cat c : MoneyTemplate.EXPENSE_CATS) {
            long[] v = new long[12];
            for (int i = 0; i < 12; i++) {
                final int idx = i;
                v[i] = months.get(i).expense().stream().filter(e -> e.key().equals(c.key())).findFirst().map(ExpenseCat::total).orElse(0L);
            }
            expense.add(new TableRow(c.key(), c.key().equals("FX") ? "원화💸" : c.name(), v, Arrays.stream(v).sum()));
        }
        List<TableRow> income = new ArrayList<>();
        for (Cat c : MoneyTemplate.INCOME_CATS) {
            long[] v = new long[12];
            for (int i = 0; i < 12; i++)
                v[i] = months.get(i).income().stream().filter(r -> r.catKey().equals(c.key())).mapToLong(IncomeRow::catTotal).sum();
            income.add(new TableRow(c.key(), c.name(), v, Arrays.stream(v).sum()));
        }

        // 4.4 분기성장률
        List<QuarterRow> quarters = new ArrayList<>();
        long prevSaved = 0;
        String[] qNames = {"1분기(1 ~ 3월)", "2분기(4 ~6월)", "3분기(7 ~9월)", "4분기(10 ~12월)"};
        for (int q = 1; q <= 4; q++) {
            long saved = 0;
            for (int i = (q - 1) * 3; i < q * 3; i++) saved += months.get(i).summary().saving();
            int startMonth = (q - 1) * 3 + 1;
            Double growth = q == 1 || base < startMonth || prevSaved == 0 ? null : (double) (saved - prevSaved) / prevSaved;
            long target = in.goals.getOrDefault("Q" + q, 0L);
            quarters.add(new QuarterRow(q, qNames[q - 1], saved, growth, target == 0 ? null : (double) saved / target, target));
            prevSaved = saved;
        }

        // 4.5 원화저축
        Map<String, Long> kc = new HashMap<>();
        for (SaveRow r : b.krw()) kc.put(r.code(), r.cumulative());
        KrwOverview krw = new KrwOverview(kc.get("KS_KAKAO"), kc.get("KS_YOUTH"), kc.get("KS_HOUSING"),
                kc.get("KS_YOUTH") + kc.get("KS_HOUSING"));

        // 4.6 올해 한눈에
        long totalIncome = income.stream().mapToLong(TableRow::total).sum();
        long living = expense.stream().filter(r -> List.of("FX", "UTIL", "LIFE", "GROC", "SPEC").contains(r.key()))
                .mapToLong(TableRow::total).sum();
        long jpySaving = expense.stream().filter(r -> r.key().equals("INVEST")).mapToLong(TableRow::total).sum();
        long allowance = expense.stream().filter(r -> r.key().equals("ALLOW")).mapToLong(TableRow::total).sum();
        Glance glance = new Glance(totalIncome, living, jpySaving,
                totalIncome == 0 ? null : round3((double) jpySaving / totalIncome), allowance,
                krw.savingsTotal() + krw.kakao());

        return new Overview(base, in.tightThreshold, assets, expense, income, quarters, krw, glance);
    }

    private LedgerCalculator() {}
}
