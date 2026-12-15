package com.alfred.money;

import java.time.LocalDate;
import java.time.YearMonth;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

/** DB 의 입력값을 읽어 계산기에 넘긴다. 계산 결과는 저장하지 않는다. */
@Service
public class MoneyService {
    private final JdbcTemplate jdbc;

    public MoneyService(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    public LedgerInput input(int year) {
        LedgerInput in = new LedgerInput();
        in.year = year;
        jdbc.query("SELECT month, code, label, amount FROM money_entry WHERE year = ? AND deleted = 0 ORDER BY month", rs -> {
            in.put(rs.getInt("month"), rs.getString("code"), rs.getString("label"), rs.getLong("amount"));
        }, year);
        // 사용자가 더한 항목 (2027 양식부터 · 수입/지출 분류 안)
        // 항목은 만든 해부터 계속 이어짐 (end_year 가 있으면 그 해까지)
        jdbc.query("SELECT id, section, cat_key, label FROM money_item WHERE year <= ? AND (end_year IS NULL OR end_year >= ?) AND deleted = 0 ORDER BY sort, label", rs -> {
            String sec = rs.getString("section"), ck = rs.getString("cat_key");
            var cats = "INCOME".equals(sec) ? MoneyTemplate.INCOME_CATS : MoneyTemplate.EXPENSE_CATS;
            String cn = cats.stream().filter(c -> c.key().equals(ck)).map(MoneyTemplate.Cat::name).findFirst().orElse(null);
            if (cn == null || "INVEST".equals(ck) || "ALLOW".equals(ck)) return;   // 자동 칸에는 못 붙임
            in.extra.add(new MoneyTemplate.Item(rs.getString("id"), sec, ck, cn, rs.getString("label"), false));
        }, year, year);
        jdbc.query("SELECT tight_threshold FROM money_setting WHERE year = ? AND deleted = 0", rs -> {
            in.tightThreshold = rs.getLong("tight_threshold");
        }, year);
        in.baseMonth = baseMonth(year, LocalDate.now());
        jdbc.query("SELECT gkey, target FROM money_goal WHERE year = ? AND deleted = 0",
                rs -> { in.goals.put(rs.getString("gkey"), rs.getLong("target")); }, year);
        jdbc.query("SELECT ckey, amount, pct FROM money_carryover WHERE year = ? AND deleted = 0", rs -> {
            long a = rs.getLong("amount");
            if (!rs.wasNull()) in.carryAmount.put(rs.getString("ckey"), a);
            double p = rs.getDouble("pct");
            if (!rs.wasNull()) in.carryPct.put(rs.getString("ckey"), p);
        }, year);
        // 해마다 이어 쓰기 (12/1): 연초 이월값을 따로 안 넣었으면 작년 12월 결과를 그대로 이어받고, 항목 이름도 작년 12월 이름부터
        if (year > 2027 && !isForm2026(year - 1)) carryFromLastYear(in, year);
        // 2026 양식 → 2027 양식으로 넘어가는 해: 2026년 12월까지 모인 엔화 저금을 이어받음 (12/3: 급여통장 에 남길 돈이 30,000 → 20,000 으로 끊겼음)
        else if (!isForm2026(year) && isForm2026(year - 1)) carryFrom2026(in, year);
        // 2027 양식: 지갑 기록이 있는 생활비·공과금 칸은 지갑 합계로
        if (!isForm2026(year))
            for (Map<String, Object> a : walletAuto(year))
                in.put(((Number) a.get("month")).intValue(), (String) a.get("code"), null, ((Number) a.get("amount")).longValue());
        return in;
    }

    /** 기준 월은 날짜로 저절로 (12/7: 매달 손으로 바꾸던 것). 지난 해 = 12월, 올해 = 이번 달, 아직 안 온 해 = 1월 */
    static int baseMonth(int year, LocalDate today) {
        return year < today.getYear() ? 12 : year > today.getYear() ? 1 : today.getMonthValue();
    }

    /** 그 해에 보이는 사용자 항목 (화면에서 지울 때 원래 값 그대로 끝 해만 바꾸려고) */
    public List<Map<String, Object>> userItems(int year) {
        return jdbc.queryForList("SELECT id, year, section, cat_key, label, end_year, sort FROM money_item WHERE year <= ? AND (end_year IS NULL OR end_year >= ?) AND deleted = 0", year, year);
    }

    /** 2026 양식 12월 저금 누적 → 다음 해 엔화 현금 저금(생활안전금·비상사태용) 이월. 연초 이월값을 직접 넣었으면 그대로 */
    void carryFrom2026(LedgerInput in, int year) {
        if (in.carryAmount.containsKey("JS_CASH_LIFE") || in.carryAmount.containsKey("JS_CASH_EMERG")) return;
        try {
            Ledger26.Month dec = year26(year - 1).months().get(11);
            for (Ledger26.SaveLine l : dec.save()) {
                if ("S_SAVE1".equals(l.slot())) in.carryAmount.put("JS_CASH_LIFE", l.cumulative());
                if ("S_SAVE2".equals(l.slot())) in.carryAmount.put("JS_CASH_EMERG", l.cumulative());
            }
        } catch (RuntimeException ignored) { }
    }

    /** 작년(2027 양식 이후) 12월 → 올해 1월 이월: 저축 모인돈 · 지출 분류 총액 · 항목 이름 */
    void carryFromLastYear(LedgerInput in, int year) {
        Ledger.Year prev = year(year - 1);
        Ledger.Month dec = prev.months().get(11);
        boolean hasCarry = in.carryAmount.keySet().stream().anyMatch(k -> k.startsWith("JS_") || k.startsWith("KS_"));
        if (!hasCarry) {
            for (Ledger.SaveRow r : dec.jpy()) in.carryAmount.put(r.code(), r.cumulative());
            for (Ledger.SaveRow r : dec.krw()) in.carryAmount.put(r.code(), r.cumulative());
        }
        for (Ledger.ExpenseCat c : dec.expense()) in.carryAmount.putIfAbsent("PREV_" + c.key(), c.total());
        // 항목 이름: 올해 아직 안 바꾼 칸은 작년 12월 이름으로 (month 0 = 작년에서 넘어온 이름)
        for (Ledger.IncomeRow r : dec.income()) in.labels.computeIfAbsent(0, k -> new HashMap<>()).put(r.code(), r.label());
        for (Ledger.SaveRow r : dec.jpy()) in.labels.computeIfAbsent(0, k -> new HashMap<>()).put(r.code(), r.label());
        for (Ledger.SaveRow r : dec.krw()) in.labels.computeIfAbsent(0, k -> new HashMap<>()).put(r.code(), r.label());
        for (Ledger.ExpenseCat c : dec.expense()) for (Ledger.ExpenseRow r : c.rows())
            if (!r.auto()) in.labels.computeIfAbsent(0, k -> new HashMap<>()).put(r.code(), r.label());
    }

    // ───── 지갑 → 가계부 자동 ─────
    /** 이 달부터 지갑 기록을 가계부에 자동으로 넣는다 (그 전 달은 Numbers 에서 옮긴 값 그대로) */
    static final YearMonth AUTO_FROM = YearMonth.parse(System.getProperty("alfred.autoFrom", "2026-12"));   // 확인용으로 -Dalfred.autoFrom=YYYY-MM
    /** 2026 양식 생활비 항목 이름 → 지갑 종류 */
    static final Map<String, List<String>> LABEL_MAP = Map.of(
            "관리비", List.of("ELEC", "GAS"), "통신비", List.of("PHONE"), "교통비", List.of("TRANS"),
            "구독비", List.of("SUB"), "운동", List.of("GYM"), "미용", List.of("BEAUTY"));
    /** 2027 양식 칸 → 지갑 종류 */
    static final Map<String, List<String>> CODE_MAP = Map.of(
            "EX_UTIL_ELEC", List.of("ELEC"), "EX_UTIL_GAS", List.of("GAS"), "EX_LIFE_TRANS", List.of("TRANS"),
            "EX_LIFE_SUB", List.of("SUB"), "EX_LIFE_GYM", List.of("GYM"), "EX_LIFE_BEAUTY", List.of("BEAUTY"),
            "EX_LIFE_BASE", List.of("LIVING"));
    static final Map<String, String> FIXED_KIND = Map.of(
            "fx-elec", "ELEC", "fx-gas", "GAS", "fx-phone", "PHONE", "fx-bus", "TRANS", "fx-yt", "SUB", "fx-bjj", "GYM", "fx-hair", "BEAUTY",
            "fx-living", "LIVING", "fx-mgmt", "ELEC", "fx-ai", "SUB");   // fx-mgmt = 2026 관리비(전기+가스 한 줄) → 2026 양식 '관리비' 칸

    /** 지갑 지출 한 건이 가계부의 어느 생활비 칸인지 (해당 없으면 null → 용돈에서 쓴 돈) */
    static String kindOf(String id, String category, String item) {
        if (id != null && id.startsWith("fxtx-")) {   // 이번달 고정 지출 체크로 생긴 기록: fxtx-YYYY-MM-고정ID
            String fid = id.length() > 13 ? id.substring(13) : "";
            if (FIXED_KIND.containsKey(fid)) return FIXED_KIND.get(fid);
        }
        String c = category == null ? "" : category, it = item == null ? "" : item;
        return switch (c) {
            case "공과금" -> it.contains("가스") ? "GAS" : "ELEC";
            case "통신" -> "PHONE";
            case "교통" -> "TRANS";
            case "구독" -> "SUB";
            case "주짓수", "운동" -> "GYM";
            case "미용" -> "BEAUTY";
            default -> null;
        };
    }

    /** month → 종류 → 합계 (AUTO_FROM ~ 이번 달만) */
    public Map<Integer, Map<String, Long>> walletSums(int year) {
        Map<Integer, Map<String, Long>> out = new TreeMap<>();
        YearMonth now = YearMonth.from(com.alfred.common.Today.date());
        for (Map<String, Object> r : jdbc.queryForList(
                "SELECT id, tx_date, amount, category, item FROM money_tx WHERE deleted = 0 AND planned = 0 AND kind = 'EXPENSE' AND YEAR(tx_date) = ?", year)) {
            YearMonth ym = YearMonth.from(LocalDate.parse(r.get("tx_date").toString().substring(0, 10)));
            if (ym.isBefore(AUTO_FROM) || ym.isAfter(now)) continue;
            if (((String) r.get("id")).startsWith("fxtx-")) continue;   // 고정 지출은 아래 fixedSums 에서 (두 번 세지 않게)
            String k = kindOf((String) r.get("id"), (String) r.get("category"), (String) r.get("item"));
            if (k == null) continue;
            out.computeIfAbsent(ym.getMonthValue(), x -> new HashMap<>()).merge(k, ((Number) r.get("amount")).longValue(), Long::sum);
        }
        return out;
    }

    /** month → 종류 → 그 달 고정 지출 금액 (이번달 체크리스트의 실제 금액, 없으면 예정 금액) */
    public Map<Integer, Map<String, Long>> fixedSums(int year) {
        Map<Integer, Map<String, Long>> out = new TreeMap<>();
        YearMonth now = YearMonth.from(com.alfred.common.Today.date());
        List<Map<String, Object>> fixed = jdbc.queryForList("SELECT id, amount, start_month, end_month FROM money_fixed WHERE deleted = 0 AND active = 1 AND flow = 'OUT' AND currency = 'JPY'");
        Map<String, Map<String, Object>> pays = new HashMap<>();
        for (Map<String, Object> r : jdbc.queryForList("SELECT id, amount, paid FROM money_fixed_pay WHERE deleted = 0")) pays.put((String) r.get("id"), r);
        for (int m = 1; m <= 12; m++) {
            YearMonth ym = YearMonth.of(year, m);
            if (ym.isBefore(AUTO_FROM) || ym.isAfter(now)) continue;
            for (Map<String, Object> f : fixed) {
                String kind = FIXED_KIND.get((String) f.get("id"));
                String sm = (String) f.get("start_month"), em = (String) f.get("end_month");
                if (kind == null || (sm != null && !sm.isBlank() && ym.toString().compareTo(sm) < 0)
                        || (em != null && !em.isBlank() && ym.toString().compareTo(em) > 0)) continue;
                Map<String, Object> p = pays.get(ym + ":" + f.get("id"));
                long a = p != null && p.get("amount") != null ? ((Number) p.get("amount")).longValue() : ((Number) f.get("amount")).longValue();
                if (a > 0) out.computeIfAbsent(m, x -> new HashMap<>()).merge(kind, a, Long::sum);
            }
        }
        return out;
    }

    /**
     * 화면에 '지갑' 표시를 할 칸: [{month, row(2026 양식 행 id) 또는 code(2027 양식), amount}]
     * 칸 값 = 그 달 고정 지출(체크리스트 금액) + 고정이 아닌 지갑 지출(교통·카드 구독 등)
     */
    public List<Map<String, Object>> walletAuto(int year) {
        List<Map<String, Object>> out = new ArrayList<>();
        Map<Integer, Map<String, Long>> sums = new TreeMap<>();
        for (var src : List.of(fixedSums(year), walletSums(year)))
            for (var e : src.entrySet())
                e.getValue().forEach((k, v) -> sums.computeIfAbsent(e.getKey(), x -> new HashMap<>()).merge(k, v, Long::sum));
        if (isForm2026(year)) {
            for (Map<String, Object> r : jdbc.queryForList("SELECT id, month, label FROM money_row WHERE year = ? AND deleted = 0 AND tbl = 'JPY_EXP' AND cat = 'LIFE'", year)) {
                int m = ((Number) r.get("month")).intValue();
                List<String> ks = LABEL_MAP.get((String) r.get("label"));
                if (ks == null || !sums.containsKey(m)) continue;
                long v = ks.stream().mapToLong(k -> sums.get(m).getOrDefault(k, 0L)).sum();
                if (v > 0) out.add(withFixed(new HashMap<>(Map.of("month", m, "row", r.get("id"), "amount", v)), year, m, ks));
            }
        } else {
            for (var e : sums.entrySet())
                for (var c : CODE_MAP.entrySet()) {
                    long v = c.getValue().stream().mapToLong(k -> e.getValue().getOrDefault(k, 0L)).sum();
                    if (v > 0) out.add(withFixed(new HashMap<>(Map.of("month", e.getKey(), "code", c.getKey(), "amount", v)), year, e.getKey(), c.getValue()));
                }
        }
        return out;
    }

    /**
     * 공과금 칸(관리비·전기료·가스비)은 가계부에서 고칠 수 있게: 그 칸을 채우는 고정 항목이 하나뿐이면 fixedId 를 붙임
     * (12/1 후기: 관리비는 가계부에서 고친 금액으로, 이번달 화면에서는 체크만)
     */
    Map<String, Object> withFixed(Map<String, Object> o, int year, int m, List<String> kinds) {
        if (!kinds.contains("ELEC") && !kinds.contains("GAS")) return o;
        String ym = YearMonth.of(year, m).toString();
        List<String> ids = new ArrayList<>();
        for (Map<String, Object> f : jdbc.queryForList("SELECT id, start_month, end_month FROM money_fixed WHERE deleted = 0 AND active = 1 AND flow = 'OUT' AND currency = 'JPY'")) {
            String k = FIXED_KIND.get((String) f.get("id"));
            String sm = (String) f.get("start_month"), em = (String) f.get("end_month");
            if (k == null || !kinds.contains(k)) continue;
            if ((sm != null && !sm.isBlank() && ym.compareTo(sm) < 0) || (em != null && !em.isBlank() && ym.compareTo(em) > 0)) continue;
            ids.add((String) f.get("id"));
        }
        if (ids.size() == 1) { o.put("fixedId", ids.get(0)); o.put("ym", ym); }
        return o;
    }

    /** 가계부에서 공과금 칸을 고치면: 그 달 고정 지출 금액 + (이미 체크했으면) 지갑 거래 금액도 같이 */
    public void setFixedAmount(String ym, String fixedId, long amount) {
        long now = System.currentTimeMillis();
        String id = ym + ":" + fixedId;
        jdbc.update("INSERT INTO money_fixed_pay (id, month, fixed_id, amount, paid, paid_date, memo, updated_at, deleted) VALUES (?, ?, ?, ?, 0, NULL, NULL, ?, 0) "
                + "ON DUPLICATE KEY UPDATE amount = VALUES(amount), updated_at = VALUES(updated_at), deleted = 0", id, ym, fixedId, amount, now);
        jdbc.update("UPDATE money_tx SET amount = ?, updated_at = ? WHERE id = ? AND deleted = 0", amount, now, "fxtx-" + ym + "-" + fixedId);
    }

    public Ledger.Year year(int year) {
        return LedgerCalculator.compute(input(year));
    }

    /** 이 해가 2026 양식(자유 항목 표)인지 */
    public boolean isForm2026(int year) {
        Integer c = jdbc.queryForObject("SELECT COUNT(*) FROM money_row WHERE year = ? AND deleted = 0", Integer.class, year);
        return c != null && c > 0;
    }

    /**
     * 부채: 달을 넘겨도 이어짐. month(1~12) → [{id, name, currency, total, before(그 달 전 남은 돈), pay(그 달 갚은 돈), remain}]
     * 시작 달부터 보이고, 그 달 전에 다 갚았으면 안 보임. 2026·2027 양식 모두 같은 표(money_debt / money_debt_pay)를 씀.
     */
    /** 안 갚아도 되지만 드리고 싶은 돈·받은 고마운 돈 (12/7). 기록만 하고 갚을 돈·총자산에는 안 넣는다 */
    public static final String THANKS = "마음의 빚";

    public Map<Integer, List<Map<String, Object>>> debts(int year) {
        List<Map<String, Object>> ds = jdbc.queryForList("SELECT id, name, category, currency, total, start_month, memo FROM money_debt WHERE deleted = 0 ORDER BY sort, start_month, name");
        Map<String, Map<String, Long>> pays = new HashMap<>();   // debt → month → amount
        for (Map<String, Object> r : jdbc.queryForList("SELECT debt_id, month, amount FROM money_debt_pay WHERE deleted = 0"))
            pays.computeIfAbsent((String) r.get("debt_id"), k -> new HashMap<>()).merge((String) r.get("month"), ((Number) r.get("amount")).longValue(), Long::sum);
        Map<Integer, List<Map<String, Object>>> out = new TreeMap<>();
        for (int m = 1; m <= 12; m++) {
            String ym = YearMonth.of(year, m).toString();
            List<Map<String, Object>> list = new ArrayList<>();
            for (Map<String, Object> d : ds) {
                String id = (String) d.get("id"), start = (String) d.get("start_month");
                if (ym.compareTo(start) < 0) continue;
                Map<String, Long> p = pays.getOrDefault(id, Map.of());
                long paidBefore = p.entrySet().stream().filter(e -> e.getKey().compareTo(ym) < 0).mapToLong(Map.Entry::getValue).sum();
                long total = ((Number) d.get("total")).longValue();
                long before = total - paidBefore, pay = p.getOrDefault(ym, 0L);
                if (before <= 0 && pay == 0 && !THANKS.equals(d.get("category"))) continue;   // 이미 다 갚음
                Map<String, Object> o = new LinkedHashMap<>();
                o.put("id", id); o.put("name", d.get("name")); o.put("category", d.get("category")); o.put("currency", d.get("currency")); o.put("memo", d.get("memo"));
                o.put("total", total); o.put("before", before); o.put("pay", pay); o.put("remain", before - pay);
                o.put("payId", ym + ":" + id); o.put("month", ym);
                list.add(o);
            }
            out.put(m, list);
        }
        return out;
    }

    public Ledger26.Year year26(int year) {
        LedgerInput in = input(year); // 설정·목표·이월값 재사용
        List<Ledger26.Row> rows = jdbc.query("SELECT * FROM money_row WHERE year = ? AND deleted = 0 ORDER BY month, sort, id",
                (rs, i) -> {
                    double q = rs.getDouble("qty");
                    Double qty = rs.wasNull() ? null : q;
                    long t = rs.getLong("total");
                    Long total = rs.wasNull() ? null : t;
                    return new Ledger26.Row(rs.getString("id"), rs.getInt("month"), rs.getString("tbl"), rs.getString("cat"),
                            rs.getString("label"), rs.getLong("amount"), qty, total, rs.getInt("sort"));
                }, year);
        // 지갑 기록이 있는 생활비 칸은 지갑 합계로 (저장된 값은 그대로 두고 보여 줄 때만)
        Map<String, Long> auto = new HashMap<>();
        for (Map<String, Object> a : walletAuto(year)) if (a.get("row") != null) auto.put((String) a.get("row"), ((Number) a.get("amount")).longValue());
        if (!auto.isEmpty())
            rows = rows.stream().map(r -> auto.containsKey(r.id())
                    ? new Ledger26.Row(r.id(), r.month(), r.tbl(), r.cat(), r.label(), auto.get(r.id()), r.qty(), r.total(), r.sort()) : r).toList();
        return Ledger26.compute(year, rows, in.carryAmount, in.goals, in.baseMonth, in.tightThreshold);
    }

    /** 화면용: 양식에 맞는 계산 결과 */
    public Object anyYear(int year) {
        return isForm2026(year) ? year26(year) : year(year);
    }

    /** 데이터가 있는 연도들 + 올해 */
    public List<Integer> years() {
        TreeSet<Integer> s = new TreeSet<>(jdbc.queryForList(
                "SELECT DISTINCT year FROM money_entry WHERE deleted = 0 UNION SELECT DISTINCT year FROM money_row WHERE deleted = 0", Integer.class));
        s.add(LocalDate.now().getYear());
        s.add(LocalDate.now().getYear() + 1);   // 다음 해도 미리 열어 계획할 수 있게 (해마다 쓰는 가계부 · 12/1)
        return new ArrayList<>(s);
    }

    /** 기본으로 보여 줄 연도: 올해 데이터가 있으면 올해, 없으면 데이터가 있는 가장 최근 연도 */
    public int defaultYear(LocalDate today) {
        List<Integer> withData = jdbc.queryForList(
                "SELECT year FROM (SELECT DISTINCT year FROM money_entry WHERE deleted = 0 UNION SELECT DISTINCT year FROM money_row WHERE deleted = 0) y ORDER BY year DESC", Integer.class);
        if (withData.contains(today.getYear()) || withData.isEmpty()) return today.getYear();
        return withData.stream().filter(y -> y > today.getYear()).reduce((a, b) -> b).orElse(withData.get(0));
    }

    /** 홈 화면용: 이번 달(없으면 그 해 기준 월) 상태 + 지난달 대비 */
    public Map<String, Object> homeStatus(LocalDate today) {
        int year = defaultYear(today);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("year", year);
        out.put("isCurrentMonth", year == today.getYear());
        if (isForm2026(year)) {
            Ledger26.Year y = year26(year);
            int month = year == today.getYear() ? today.getMonthValue() : y.baseMonth();
            Ledger26.Month m = y.months().get(month - 1);
            Ledger26.Summary s = m.summary();
            out.put("form", "2026");
            out.put("month", month);
            out.put("hasData", m.hasData());
            out.put("summary", Map.of("income", s.income(), "spend", s.life() + s.extra(), "saving", s.save(),
                    "allowance", s.allowance(), "status", s.status()));
            if (month > 1) {
                Ledger26.Summary p = y.months().get(month - 2).summary();
                out.put("prev", Map.of("income", p.income(), "spend", p.life() + p.extra(), "saving", p.save(), "allowance", p.allowance()));
            }
            out.put("goals", y.goals());
            out.put("krwSave", m.krwSaveTotal());
            return out;
        }
        Ledger.Year y = year(year);
        int month = year == today.getYear() ? today.getMonthValue() : y.overview().baseMonth();
        Ledger.Month m = y.months().get(month - 1);
        out.put("form", "2027");
        out.put("month", month);
        out.put("hasData", m.hasData());
        out.put("summary", m.summary());
        if (month > 1) out.put("prev", y.months().get(month - 2).summary());
        out.put("assets", y.overview().assets());
        return out;
    }
}
