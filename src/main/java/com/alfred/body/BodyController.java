package com.alfred.body;

import com.alfred.common.Today;
import com.alfred.sync.Rows;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.time.temporal.TemporalAdjusters;
import java.util.*;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/body")
public class BodyController {
    private final Rows rows;

    public BodyController(Rows rows) { this.rows = rows; }

    /** 대한비만학회 기준 */
    public static String bmiLabel(double bmi) {
        if (bmi < 18.5) return "저체중";
        if (bmi < 23) return "정상";
        if (bmi < 25) return "비만 전단계";
        if (bmi < 30) return "1단계 비만";
        if (bmi < 35) return "2단계 비만";
        return "3단계 비만";
    }

    static double r1(double v) { return Math.round(v * 10) / 10.0; }

    static double kg(Map<String, Object> w) { return ((Number) w.get("kg")).doubleValue(); }

    static LocalDate day(Map<String, Object> w) { return LocalDate.parse((String) w.get("record_date")); }

    /** 기준일 이전의 마지막 기록 (없으면 null) */
    static Map<String, Object> lastBefore(List<Map<String, Object>> asc, LocalDate d) {
        Map<String, Object> out = null;
        for (Map<String, Object> w : asc) if (day(w).isBefore(d)) out = w;
        return out;
    }

    @GetMapping
    public Map<String, Object> summary() {
        LocalDate today = Today.date();
        List<Map<String, Object>> desc = rows.list(
                "SELECT * FROM body_weight WHERE deleted = 0 ORDER BY record_date DESC, updated_at DESC LIMIT 800");
        // 같은 날 여러 번 적었으면 마지막 것만
        LinkedHashMap<String, Map<String, Object>> byDay = new LinkedHashMap<>();
        for (Map<String, Object> w : desc) byDay.putIfAbsent((String) w.get("record_date"), w);
        List<Map<String, Object>> weights = new ArrayList<>(byDay.values());
        List<Map<String, Object>> asc = new ArrayList<>(weights);
        Collections.reverse(asc);
        Optional<Map<String, Object>> goal = rows.one("SELECT * FROM body_goal WHERE id = 'current' AND deleted = 0");
        Double height = rows.one("SELECT height_cm FROM body_profile WHERE id = 'me' AND deleted = 0")
                .map(p -> ((Number) p.get("height_cm")).doubleValue()).orElse(null);

        // 기록마다 전일(직전 기록) 대비
        for (int i = 0; i < asc.size(); i++) {
            Map<String, Object> w = asc.get(i);
            w.put("diff", i == 0 ? null : r1(kg(w) - kg(asc.get(i - 1))));
            if (height != null) w.put("bmi", r1(kg(w) / Math.pow(height / 100, 2)));
        }

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("today", today.toString());
        out.put("weights", weights);
        out.put("meals", rows.list("SELECT * FROM body_meal WHERE deleted = 0 ORDER BY meal_date DESC LIMIT 400"));
        out.put("goal", goal.orElse(null));
        out.put("height", height);
        out.put("birth", rows.one("SELECT birth_date FROM body_profile WHERE id = 'me' AND deleted = 0").map(p -> p.get("birth_date")).orElse(null));
        out.put("yearDaysLeft", ChronoUnit.DAYS.between(today, LocalDate.of(today.getYear(), 12, 31)));
        out.put("yearProgress", Math.round(today.getDayOfYear() * 1000.0 / today.lengthOfYear()) / 10.0);

        if (!asc.isEmpty()) {
            Map<String, Object> latest = asc.get(asc.size() - 1);
            double now = kg(latest);
            out.put("latest", now);
            out.put("latestDate", latest.get("record_date"));
            out.put("dayDiff", latest.get("diff"));
            LocalDate monday = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
            Map<String, Object> wk = lastBefore(asc, monday);
            Map<String, Object> mo = lastBefore(asc, today.withDayOfMonth(1));
            out.put("weekDiff", wk == null ? null : r1(now - kg(wk)));
            out.put("weekBase", wk == null ? null : wk.get("record_date"));
            out.put("monthDiff", mo == null ? null : r1(now - kg(mo)));
            out.put("monthBase", mo == null ? null : mo.get("record_date"));
            Map<String, Object> ago = lastBefore(asc, today.minusDays(29));
            out.put("change30", ago == null ? null : r1(now - kg(ago)));
            out.put("min", asc.stream().mapToDouble(BodyController::kg).min().orElse(now));
            out.put("max", asc.stream().mapToDouble(BodyController::kg).max().orElse(now));
            if (height != null) {
                double m2 = Math.pow(height / 100, 2);
                double bmi = r1(now / m2);
                out.put("bmi", bmi);
                out.put("bmiLabel", bmiLabel(bmi));
                out.put("normalMax", r1(22.9 * m2));   // 정상 BMI 상한 몸무게
                out.put("obeseLine", r1(25 * m2));     // 비만 시작 몸무게
            }
            goal.ifPresent(g -> {
                LocalDate target = LocalDate.parse((String) g.get("target_date"));
                long days = ChronoUnit.DAYS.between(today, target);
                out.put("goalDaysLeft", days);
                double remain = r1(now - ((Number) g.get("target_kg")).doubleValue());
                out.put("goalKgLeft", remain);
                out.put("perWeek", days > 0 ? Math.round(remain / (days / 7.0) * 100) / 100.0 : null);
                if (height != null) out.put("goalBmi", r1(((Number) g.get("target_kg")).doubleValue() / Math.pow(height / 100, 2)));
            });
        } else goal.ifPresent(g -> out.put("goalDaysLeft", ChronoUnit.DAYS.between(today, LocalDate.parse((String) g.get("target_date")))));

        // 주별 / 월별 요약 (그 기간 마지막 기록 − 직전 기간 마지막 기록)
        out.put("weekly", periods(asc, true));
        out.put("monthly", periods(asc, false));
        return out;
    }

    private List<Map<String, Object>> periods(List<Map<String, Object>> asc, boolean week) {
        LinkedHashMap<LocalDate, Map<String, Object>> last = new LinkedHashMap<>();
        for (Map<String, Object> w : asc) {
            LocalDate d = day(w);
            LocalDate key = week ? d.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)) : d.withDayOfMonth(1);
            last.put(key, w);
        }
        List<Map<String, Object>> out = new ArrayList<>();
        Double prev = null;
        for (var e : last.entrySet()) {
            double k = kg(e.getValue());
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("start", e.getKey().toString());
            m.put("kg", k);
            m.put("diff", prev == null ? null : r1(k - prev));
            out.add(m);
            prev = k;
        }
        Collections.reverse(out);
        return out.size() > 12 ? out.subList(0, 12) : out;
    }
}
