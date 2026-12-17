package com.alfred.insight;

import com.alfred.habit.HabitService;
import com.alfred.money.WalletService;
import com.alfred.sync.Rows;
import java.time.*;
import java.time.temporal.ChronoUnit;
import java.util.*;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;

/** 쌓인 기록을 읽어 그래프·예측·배지로 바꾼다. 아무것도 저장하지 않고 열 때마다 계산한다 */
@Service
public class InsightService {
    static final int HEAT_DAYS = 182;

    private final Rows rows;
    private final HabitService habits;
    private final WalletService wallet;

    public InsightService(Rows rows, HabitService habits, WalletService wallet) {
        this.rows = rows;
        this.habits = habits;
        this.wallet = wallet;
    }

    public Map<String, Object> all(LocalDate today) {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("today", today.toString());
        Map<String, Object> range = habits.range(today.minusDays(HEAT_DAYS - 1), today);
        @SuppressWarnings("unchecked") List<Map<String, Object>> days = (List<Map<String, Object>>) range.get("days");
        List<Map<String, Object>> tx = rows.list("SELECT tx_date, amount, category, essential FROM money_tx WHERE deleted = 0 AND kind = 'EXPENSE' AND planned = 0 "
                + "AND id NOT LIKE 'fxtx-%' AND tx_date >= ? AND tx_date <= ?", today.minusMonths(6).withDayOfMonth(1), today);
        List<Map<String, Object>> study = rows.list("SELECT study_date, subject, minutes FROM study_log WHERE deleted = 0 AND study_date >= ?", today.minusDays(HEAT_DAYS));
        Set<String> trained = rows.list("SELECT DISTINCT session_date d FROM bjj_session WHERE deleted = 0").stream().map(r -> (String) r.get("d")).collect(Collectors.toSet());

        out.put("heat", days.stream().map(d -> Map.of("day", d.get("day"), "score", d.get("score"))).toList());
        out.put("avgScore", range.get("avgScore"));
        out.put("perfectDays", range.get("perfectDays"));
        out.put("items", items(days));
        out.put("spend", spend(tx, today));
        out.put("study", study(study, today));
        out.put("sleep", days.stream().skip(Math.max(0, days.size() - 14)).map(d -> {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("day", d.get("day"));
            m.put("hours", d.get("sleepHours"));
            return m;
        }).toList());
        out.put("sleepGoal", ((Map<?, ?>) range.get("setting")).get("sleep_hours"));
        out.put("weight", weight(today));
        out.put("assets", assets(today));
        out.put("upcoming", upcoming(today));
        out.put("grocery", grocery(today));
        out.put("findings", findings(days, tx, trained, ((Number) ((Map<?, ?>) range.get("setting")).get("sleep_hours")).doubleValue()));
        out.put("level", level(days, trained, study, range));
        return out;
    }

    /** 습관마다 최근 4주 동안 지킨 비율 */
    private static List<Map<String, Object>> items(List<Map<String, Object>> days) {
        List<Map<String, Object>> last = days.subList(Math.max(0, days.size() - 28), days.size());
        return Arrays.stream(HabitService.ITEMS).map(i -> {
            long ok = last.stream().filter(d -> Boolean.TRUE.equals(((Map<?, ?>) d.get("items")).get(i[0]))).count();
            return Map.<String, Object>of("key", i[0], "name", i[1], "icon", i[2], "rate", Math.round(ok * 100.0 / last.size()));
        }).toList();
    }

    private static long amt(Map<String, Object> r) { return ((Number) r.get("amount")).longValue(); }

    private static String cat(Map<String, Object> r) { return r.get("category") == null ? "기타" : (String) r.get("category"); }

    private static Map<String, Object> spend(List<Map<String, Object>> tx, LocalDate today) {
        YearMonth now = YearMonth.from(today), before = now.minusMonths(1);
        Map<String, Long> cats = new HashMap<>(), prev = new HashMap<>();
        long[] daily = new long[now.lengthOfMonth()], dailyPrev = new long[before.lengthOfMonth()], dow = new long[7];
        for (Map<String, Object> r : tx) {
            LocalDate d = LocalDate.parse((String) r.get("tx_date"));
            YearMonth m = YearMonth.from(d);
            if (m.equals(now)) { cats.merge(cat(r), amt(r), Long::sum); daily[d.getDayOfMonth() - 1] += amt(r); }
            if (m.equals(before)) { prev.merge(cat(r), amt(r), Long::sum); dailyPrev[d.getDayOfMonth() - 1] += amt(r); }
            if (!d.isBefore(today.minusDays(55))) dow[d.getDayOfWeek().getValue() - 1] += amt(r);
        }
        long total = Arrays.stream(daily).sum();
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("total", total);
        out.put("prevTotal", Arrays.stream(dailyPrev).sum());
        out.put("forecast", Math.round(total / (double) today.getDayOfMonth() * now.lengthOfMonth()));
        out.put("categories", cats.entrySet().stream().sorted(Map.Entry.<String, Long>comparingByValue().reversed())
                .map(e -> Map.of("name", e.getKey(), "amount", e.getValue(), "prev", prev.getOrDefault(e.getKey(), 0L))).toList());
        out.put("daily", Arrays.stream(daily).limit(today.getDayOfMonth()).boxed().toList());
        out.put("dailyPrev", Arrays.stream(dailyPrev).boxed().toList());
        out.put("weekday", Arrays.stream(dow).map(x -> x / 8).boxed().toList());   // 최근 8주 요일 평균 (월~일)
        return out;
    }

    private static Map<String, Object> study(List<Map<String, Object>> logs, LocalDate today) {
        LocalDate mon = today.minusDays(today.getDayOfWeek().getValue() - 1);
        long[] weeks = new long[12];
        Map<String, Long> subjects = new HashMap<>();
        for (Map<String, Object> l : logs) {
            LocalDate d = LocalDate.parse((String) l.get("study_date"));
            long min = l.get("minutes") == null ? 0 : ((Number) l.get("minutes")).longValue();
            long ago = Math.floorDiv(ChronoUnit.DAYS.between(d, mon) + 6, 7);
            if (ago >= 0 && ago < 12) weeks[(int) (11 - ago)] += min;
            if (!d.isBefore(today.minusDays(27))) subjects.merge((String) l.get("subject"), min, Long::sum);
        }
        return Map.of("weeks", Arrays.stream(weeks).boxed().toList(),
                "subjects", subjects.entrySet().stream().sorted(Map.Entry.<String, Long>comparingByValue().reversed())
                        .map(e -> Map.of("name", e.getKey(), "minutes", e.getValue())).toList());
    }

    /** 몸무게: 최근 28일 추세선(최소제곱)으로 목표에 닿는 날을 어림 */
    private Map<String, Object> weight(LocalDate today) {
        List<Map<String, Object>> w = rows.list("SELECT record_date, kg FROM body_weight WHERE deleted = 0 AND record_date >= ? ORDER BY record_date", today.minusDays(120));
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("points", w);
        double[][] xy = w.stream().filter(r -> !LocalDate.parse((String) r.get("record_date")).isBefore(today.minusDays(28)))
                .map(r -> new double[]{ChronoUnit.DAYS.between(today, LocalDate.parse((String) r.get("record_date"))), ((Number) r.get("kg")).doubleValue()}).toArray(double[][]::new);
        double[] line = fit(xy);
        if (line != null) {
            out.put("perWeek", Math.round(line[0] * 70) / 10.0);
            out.put("trendNow", Math.round(line[1] * 10) / 10.0);
            rows.one("SELECT target_kg, target_date FROM body_goal WHERE id = 'current' AND deleted = 0").ifPresent(g -> {
                double goal = ((Number) g.get("target_kg")).doubleValue();
                out.put("goal", goal);
                out.put("goalDate", g.get("target_date"));
                Long d = daysToGoal(line, goal);
                out.put("eta", d == null ? null : today.plusDays(d).toString());
            });
        }
        return out;
    }

    /** 직선 y = a·x + b. 점이 5개보다 적으면 null */
    static double[] fit(double[][] p) {
        if (p.length < 5) return null;
        double mx = Arrays.stream(p).mapToDouble(v -> v[0]).average().orElse(0), my = Arrays.stream(p).mapToDouble(v -> v[1]).average().orElse(0);
        double num = 0, den = 0;
        for (double[] v : p) { num += (v[0] - mx) * (v[1] - my); den += (v[0] - mx) * (v[0] - mx); }
        if (den == 0) return null;
        double a = num / den;
        return new double[]{a, my - a * mx};
    }

    /** 이 추세면 며칠 뒤 목표인지. 이미 닿았으면 0, 반대로 가고 있거나 2년 넘게 걸리면 null */
    static Long daysToGoal(double[] line, double goal) {
        double left = goal - line[1];
        if (left >= 0) return 0L;
        if (line[0] >= 0) return null;
        long d = (long) Math.ceil(left / line[0]);
        return d > 730 ? null : d;
    }

    /** 자산: 엔화 통장(지갑 잔액)과 원화 항목(가계부 자산표의 마지막 달) */
    private Map<String, Object> assets(LocalDate today) {
        @SuppressWarnings("unchecked") List<Map<String, Object>> acc = (List<Map<String, Object>>) wallet.summary().get("accounts");
        List<Map<String, Object>> jpy = acc.stream().filter(a -> a.get("balance") != null).map(a -> Map.of("name", a.get("name"), "amount", a.get("balance"))).toList();
        List<Map<String, Object>> krw = rows.list("SELECT label AS name, COALESCE(total, amount) AS amount FROM money_row WHERE deleted = 0 AND tbl = 'ASSET' AND cat LIKE '%원%' "
                + "AND year = ? AND month = ? AND COALESCE(total, amount) > 0 ORDER BY amount DESC", today.getYear(), today.getMonthValue());
        if (krw.isEmpty()) krw = rows.list("SELECT label AS name, COALESCE(total, amount) AS amount FROM money_row WHERE deleted = 0 AND tbl = 'ASSET' "
                + "AND year = ? AND month = ? AND COALESCE(total, amount) > 0 ORDER BY amount DESC", today.getYear(), today.getMonthValue());
        return Map.of("jpy", jpy, "krw", krw);
    }

    /** 다가올 석 달: 정해진 수입·지출만으로 본 남는 돈 */
    private List<Map<String, Object>> upcoming(LocalDate today) {
        List<Map<String, Object>> fixed = rows.list("SELECT name, flow, amount, currency, start_month, end_month FROM money_fixed WHERE deleted = 0 AND active = 1");
        List<Map<String, Object>> out = new ArrayList<>();
        for (int i = 1; i <= 3; i++) {
            String ym = YearMonth.from(today).plusMonths(i).toString();
            long in = 0, ex = 0, won = 0;
            for (Map<String, Object> f : fixed) {
                if (f.get("start_month") != null && ((String) f.get("start_month")).compareTo(ym) > 0) continue;
                if (f.get("end_month") != null && ((String) f.get("end_month")).compareTo(ym) < 0) continue;
                if ("KRW".equals(f.get("currency"))) { if ("OUT".equals(f.get("flow"))) won += amt(f); }
                else if ("IN".equals(f.get("flow"))) in += amt(f);
                else ex += amt(f);
            }
            out.add(Map.of("month", ym, "income", in, "spend", ex, "left", in - ex, "krwOut", won));
        }
        return out;
    }

    /** 장보기: 가계부의 식재료 예산에서 이번 달 식비를 뺀 돈 */
    private Map<String, Object> grocery(LocalDate today) {
        long budget = rows.one("SELECT SUM(amount) AS s FROM money_row WHERE deleted = 0 AND tbl = 'JPY_EXP' AND label = '식재료' AND year = ? AND month = ?",
                today.getYear(), today.getMonthValue()).map(r -> r.get("s")).map(v -> ((Number) v).longValue()).orElse(0L);
        long used = rows.one("SELECT SUM(amount) AS s FROM money_tx WHERE deleted = 0 AND planned = 0 AND kind = 'EXPENSE' AND category = '식비' AND tx_date BETWEEN ? AND ?",
                today.withDayOfMonth(1), today).map(r -> r.get("s")).map(v -> ((Number) v).longValue()).orElse(0L);
        return Map.of("budget", budget, "used", used, "left", budget - used);
    }

    /** 기록끼리 견줘 본 것. 함께 나타난 차이일 뿐 원인이라고 말하지 않는다 (날이 5일보다 적으면 뺌) */
    private static List<Map<String, Object>> findings(List<Map<String, Object>> days, List<Map<String, Object>> tx, Set<String> trained, double sleepGoal) {
        Map<String, Long> byDay = new HashMap<>();
        for (Map<String, Object> r : tx) byDay.merge((String) r.get("tx_date"), amt(r), Long::sum);
        List<Map<String, Object>> out = new ArrayList<>();
        List<Map<String, Object>> slept = days.stream().filter(d -> d.get("sleepHours") != null).toList();
        compare(out, "sleep_score", slept.stream().filter(d -> (double) d.get("sleepHours") >= sleepGoal).mapToDouble(InsightService::others).toArray(),
                slept.stream().filter(d -> (double) d.get("sleepHours") < sleepGoal).mapToDouble(InsightService::others).toArray());
        String first = byDay.keySet().stream().min(Comparator.naturalOrder()).orElse("9999");
        List<String> from = days.stream().map(d -> (String) d.get("day")).filter(d -> d.compareTo(first) >= 0).toList();
        compare(out, "train_spend", from.stream().filter(trained::contains).mapToDouble(d -> byDay.getOrDefault(d, 0L)).toArray(),
                from.stream().filter(d -> !trained.contains(d)).mapToDouble(d -> byDay.getOrDefault(d, 0L)).toArray());
        return out;
    }

    /** 수면을 뺀 나머지 다섯 가지 중 지킨 개수 (수면끼리 견주지 않게) */
    private static double others(Map<String, Object> d) {
        return ((Map<?, ?>) d.get("items")).entrySet().stream().filter(e -> !"sleep".equals(e.getKey()) && Boolean.TRUE.equals(e.getValue())).count();
    }

    private static void compare(List<Map<String, Object>> out, String key, double[] a, double[] b) {
        if (a.length < 5 || b.length < 5) return;
        out.add(Map.of("key", key, "a", Math.round(Arrays.stream(a).average().orElse(0) * 10) / 10.0, "b", Math.round(Arrays.stream(b).average().orElse(0) * 10) / 10.0,
                "na", a.length, "nb", b.length));
    }

    /** 레벨: 습관 1개 = 10점, 수련 1번 = 30점, 공부 1분 = 1점. 다음 레벨까지 필요한 점수는 조금씩 늘어난다 */
    private static Map<String, Object> level(List<Map<String, Object>> days, Set<String> trained, List<Map<String, Object>> study, Map<String, Object> range) {
        long studyMin = study.stream().mapToLong(l -> l.get("minutes") == null ? 0 : ((Number) l.get("minutes")).longValue()).sum();
        long xp = days.stream().mapToLong(d -> (int) d.get("score") * 10L).sum() + trained.size() * 30L + studyMin;
        int lv = levelOf(xp);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("xp", xp);
        out.put("level", lv);
        out.put("from", xpFor(lv));
        out.put("to", xpFor(lv + 1));
        List<Map<String, Object>> badges = new ArrayList<>();
        badge(badges, "🚭", "금연 100일", num(range.get("smokeDays")), 100);
        badge(badges, "🥋", "수련 50번", trained.size(), 50);
        badge(badges, "📚", "공부 100시간", studyMin / 60, 100);
        badge(badges, "🏆", "퍼펙트 10일", num(range.get("perfectDays")), 10);
        badge(badges, "🌱", "꾸준히 90일", days.stream().filter(d -> (int) d.get("score") >= 3).count(), 90);
        badge(badges, "💰", "절약 60일", days.stream().filter(d -> Boolean.TRUE.equals(((Map<?, ?>) d.get("items")).get("saving"))).count(), 60);
        out.put("badges", badges);
        return out;
    }

    static long xpFor(int level) { return 250L * level * (level - 1); }

    static int levelOf(long xp) { int l = 1; while (xpFor(l + 1) <= xp) l++; return l; }

    private static long num(Object o) { return o == null ? 0 : ((Number) o).longValue(); }

    private static void badge(List<Map<String, Object>> out, String icon, String name, long now, long goal) {
        out.add(Map.of("icon", icon, "name", name, "now", now, "goal", goal, "done", now >= goal));
    }
}
