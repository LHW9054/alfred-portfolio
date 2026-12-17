package com.alfred.habit;

import com.alfred.common.Today;
import com.alfred.money.WalletService;
import com.alfred.sync.Rows;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.temporal.ChronoUnit;
import java.util.*;
import org.springframework.stereotype.Service;

/**
 * 하루 6가지: 수면 · 금연 · 금주 · 절약 · 주짓수 · 공부. 3개 이상이면 '잘했어요', 6개면 '퍼펙트'.
 *  수면  : 일어난 시간이 목표 기상 시간 + 30분 이내 (잔 시간도 적었으면 목표 수면 시간 이상)
 *  금연·금주 : 기본은 성공(켜짐). 그날 '했어요(실패)'라고 적으면 꺼진다
 *  절약  : 그날 쓴 돈이 하루 예산 이하 (WalletService)
 *  주짓수·공부 : 그날 기록이 있으면
 */
@Service
public class HabitService {
    public static final String[][] ITEMS = {{"sleep", "수면", "😴"}, {"smoke", "금연", "🚭"}, {"drink", "금주", "🍺"},
            {"saving", "절약", "💰"}, {"bjj", "주짓수", "🥋"}, {"study", "공부", "📚"}};

    private final Rows rows;
    private final WalletService wallet;

    public HabitService(Rows rows, WalletService wallet) {
        this.rows = rows;
        this.wallet = wallet;
    }

    public Map<String, Object> setting() {
        return rows.one("SELECT * FROM habit_setting WHERE id = 'me' AND deleted = 0")
                .orElse(new LinkedHashMap<>(Map.of("id", "me", "wake_target", "07:00", "bed_target", "00:00", "sleep_hours", 7.0)));
    }

    static Boolean bool(Object o) {
        if (o == null) return null;
        return o instanceof Boolean b ? b : ((Number) o).intValue() != 0;
    }

    static Boolean sleepOk(Map<String, Object> day, LocalTime target, double hours) {
        if (day == null || day.get("wake_time") == null) return null;
        boolean onTime = !LocalTime.parse((String) day.get("wake_time")).isAfter(target.plusMinutes(30));
        Double slept = sleepHours(day);
        return slept != null && slept < hours ? Boolean.FALSE : Boolean.valueOf(onTime);
    }

    /** 잔 시간 (자정을 넘겨도 맞게) */
    static Double sleepHours(Map<String, Object> day) {
        if (day == null || day.get("wake_time") == null || day.get("bed_time") == null) return null;
        long min = ChronoUnit.MINUTES.between(LocalTime.parse((String) day.get("bed_time")), LocalTime.parse((String) day.get("wake_time")));
        if (min <= 0) min += 24 * 60;
        return Math.round(min / 6.0) / 10.0;
    }

    /** 금주: 사회생활로 마실 수밖에 없는 날이 있어서 한 주(월~일)에 이만큼은 '지켰음'으로 본다 (테스트 후기 11/28) */
    public static final int DRINK_PER_WEEK = 1;

    /** 그 주 월요일부터 d 까지 술 마신 날 수 */
    static int drinkCount(LocalDate d, Map<String, Map<String, Object>> days) {
        LocalDate mon = d.minusDays(d.getDayOfWeek().getValue() - 1);
        int n = 0;
        for (LocalDate x = mon; !x.isAfter(d); x = x.plusDays(1)) {
            Map<String, Object> r = days.get(x.toString());
            if (r != null && Boolean.FALSE.equals(bool(r.get("no_drink")))) n++;
        }
        return n;
    }

    /** 마지막으로 술 마신 날 (오늘까지) */
    static String lastDrink(Map<String, Map<String, Object>> days, LocalDate today) {
        String last = null;
        for (var e : days.entrySet())
            if (!LocalDate.parse(e.getKey()).isAfter(today) && Boolean.FALSE.equals(bool(e.getValue().get("no_drink")))) last = e.getKey();
        return last;
    }

    /** 금연/금주 며칠째: 시작일 이후 마지막으로 '했다'고 적은 다음 날부터 오늘까지 */
    static Long streak(Object startObj, String field, Map<String, Map<String, Object>> days, LocalDate today) {
        if (startObj == null) return null;
        LocalDate start = LocalDate.parse((String) startObj);
        LocalDate from = start;
        for (var e : days.entrySet()) {
            LocalDate d = LocalDate.parse(e.getKey());
            if (!d.isBefore(start) && !d.isAfter(today) && Boolean.FALSE.equals(bool(e.getValue().get(field)))) from = d.plusDays(1);
        }
        return from.isAfter(today) ? 0 : ChronoUnit.DAYS.between(from, today) + 1;
    }

    public Map<String, Object> range(LocalDate from, LocalDate to) {
        LocalDate today = Today.date();
        Map<String, Object> st = setting();
        LocalTime target = LocalTime.parse((String) st.get("wake_target"));
        double hours = ((Number) st.get("sleep_hours")).doubleValue();

        Map<String, Map<String, Object>> all = new TreeMap<>();
        for (Map<String, Object> r : rows.list("SELECT * FROM habit_day WHERE deleted = 0 ORDER BY day")) all.put((String) r.get("day"), r);
        Set<String> bjjDays = new HashSet<>(), studyDays = new HashSet<>();
        for (Map<String, Object> r : rows.list("SELECT DISTINCT session_date d FROM bjj_session WHERE deleted = 0")) bjjDays.add((String) r.get("d"));
        for (Map<String, Object> r : rows.list("SELECT DISTINCT study_date d FROM study_log WHERE deleted = 0")) studyDays.add((String) r.get("d"));
        Map<LocalDate, Map<String, Object>> saving = wallet.savingRange(from, to);

        List<Map<String, Object>> days = new ArrayList<>();
        for (LocalDate d = from; !d.isAfter(to); d = d.plusDays(1)) {
            String k = d.toString();
            Map<String, Object> rec = all.get(k);
            Map<String, Object> sv = saving.get(d);
            Map<String, Object> items = new LinkedHashMap<>();
            items.put("sleep", sleepOk(rec, target, hours));
            // 금연·금주: 실패라고 적지 않았으면 성공 (오늘까지만)
            boolean past = !d.isAfter(today);
            Boolean ns = rec == null ? null : bool(rec.get("no_smoke")), nd = rec == null ? null : bool(rec.get("no_drink"));
            items.put("smoke", ns != null ? ns : past ? Boolean.TRUE : null);
            // 금주: 마셨어도 그 주 DRINK_PER_WEEK 번까지는 지킨 것으로
            items.put("drink", nd != null ? Boolean.valueOf(nd || drinkCount(d, all) <= DRINK_PER_WEEK) : past ? Boolean.TRUE : null);
            items.put("saving", sv == null ? null : (Boolean) sv.get("ok"));
            items.put("bjj", bjjDays.contains(k));
            items.put("study", studyDays.contains(k));
            int score = (int) items.values().stream().filter(Boolean.TRUE::equals).count();
            Map<String, Object> o = new LinkedHashMap<>();
            o.put("day", k);
            o.put("items", items);
            o.put("score", score);
            o.put("label", score == ITEMS.length ? "🏆 퍼펙트" : score >= 3 ? "👍 잘했어요" : score > 0 ? "🌱 조금 더" : "");
            o.put("record", rec);
            o.put("sleepHours", sleepHours(rec));
            o.put("saving", sv);
            days.add(o);
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("today", today.toString());
        out.put("setting", st);
        out.put("items", Arrays.stream(ITEMS).map(i -> Map.of("key", i[0], "name", i[1], "icon", i[2])).toList());
        out.put("days", days);
        out.put("smokeDays", streak(st.get("smoke_start"), "no_smoke", all, today));
        out.put("drinkDays", streak(st.get("drink_start"), "no_drink", all, today));
        out.put("drinkWeek", drinkCount(today, all));
        out.put("drinkLimit", DRINK_PER_WEEK);
        out.put("lastDrink", lastDrink(all, today));
        List<Integer> scores = days.stream().filter(x -> !LocalDate.parse((String) x.get("day")).isAfter(today)).map(x -> (Integer) x.get("score")).toList();
        out.put("countedDays", scores.size());
        out.put("goodDays", scores.stream().filter(x -> x >= 3).count());
        out.put("perfectDays", scores.stream().filter(x -> x == ITEMS.length).count());
        out.put("avgScore", Math.round(scores.stream().mapToInt(x -> x).average().orElse(0) * 10) / 10.0);
        return out;
    }

    /** 홈·앱·위젯용 오늘 요약 */
    public Map<String, Object> today() {
        LocalDate t = Today.date();
        Map<String, Object> r = range(t, t);
        Map<String, Object> day = ((List<Map<String, Object>>) r.get("days")).get(0);
        Map<String, Object> out = new LinkedHashMap<>(day);
        out.put("smokeDays", r.get("smokeDays"));
        out.put("drinkDays", r.get("drinkDays"));
        out.put("drinkWeek", r.get("drinkWeek"));
        out.put("drinkLimit", r.get("drinkLimit"));
        out.put("lastDrink", r.get("lastDrink"));
        out.put("drank", day.get("record") != null && Boolean.FALSE.equals(bool(((Map<String, Object>) day.get("record")).get("no_drink"))));
        Map<String, Object> st = (Map<String, Object>) r.get("setting");
        out.put("wakeTarget", st.get("wake_target"));
        out.put("bedTarget", st.get("bed_target"));
        out.put("sleepGoal", st.get("sleep_hours"));
        out.put("smokeStart", st.get("smoke_start"));
        out.put("drinkStart", st.get("drink_start"));
        return out;
    }
}
