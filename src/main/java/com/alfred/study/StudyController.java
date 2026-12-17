package com.alfred.study;

import com.alfred.common.Today;
import com.alfred.sync.Rows;
import java.time.LocalDate;
import java.util.*;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/study")
public class StudyController {
    private final Rows rows;

    public StudyController(Rows rows) { this.rows = rows; }

    @GetMapping
    public Map<String, Object> summary() {
        LocalDate today = Today.date();
        List<Map<String, Object>> logs = rows.list(
                "SELECT * FROM study_log WHERE deleted = 0 ORDER BY study_date DESC, updated_at DESC LIMIT 500");
        TreeSet<LocalDate> days = new TreeSet<>();
        for (Map<String, Object> l : logs) days.add(LocalDate.parse((String) l.get("study_date")));

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("today", today.toString());
        out.put("logs", logs);
        out.put("todayDone", days.contains(today));
        out.putAll(streaks(days, today));
        String ym = today.toString().substring(0, 7);
        out.put("monthDays", days.stream().filter(d -> d.toString().startsWith(ym)).count());
        out.put("monthMinutes", logs.stream().filter(l -> ((String) l.get("study_date")).startsWith(ym))
                .mapToInt(l -> l.get("minutes") == null ? 0 : ((Number) l.get("minutes")).intValue()).sum());
        out.put("todayMinutes", logs.stream().filter(l -> today.toString().equals(l.get("study_date")))
                .mapToInt(l -> l.get("minutes") == null ? 0 : ((Number) l.get("minutes")).intValue()).sum());
        // 최근 35일 달력 (했는지)
        List<Map<String, Object>> cal = new ArrayList<>();
        for (int i = 34; i >= 0; i--) {
            LocalDate d = today.minusDays(i);
            cal.add(Map.of("date", d.toString(), "done", days.contains(d)));
        }
        out.put("calendar", cal);

        // 과목 설정 (없으면 일본어 하나)
        List<Map<String, Object>> subjects = rows.list("SELECT * FROM study_subject WHERE deleted = 0 ORDER BY sort, name");
        out.put("subjects", subjects);
        // 날짜별 공부한 과목 (최근 1년) → 달력에 과목 색 동그라미
        Map<String, Set<String>> byDay = new TreeMap<>();
        for (Map<String, Object> l : rows.list("SELECT study_date, subject FROM study_log WHERE deleted = 0 AND study_date >= ?", today.minusYears(1)))
            byDay.computeIfAbsent((String) l.get("study_date"), k -> new TreeSet<>()).add((String) l.get("subject"));
        out.put("byDay", byDay);
        // 시험·접수 D-day (공부 화면에서만 보임)
        List<Map<String, Object>> exams = rows.list("SELECT * FROM schedule_dday WHERE deleted = 0 AND category = 'STUDY' ORDER BY target_date");
        for (Map<String, Object> e : exams) {
            long d = Today.daysUntil(LocalDate.parse((String) e.get("target_date")));
            e.put("days_left", d);
            e.put("dday", Today.label(d));
        }
        out.put("exams", exams);
        out.put("words", rows.list("SELECT * FROM study_word WHERE deleted = 0 ORDER BY updated_at DESC"));
        return out;
    }

    /** 연속 기록: 오늘 안 했어도 어제까지 이어졌으면 그 연속을 보여 준다 */
    public static Map<String, Object> streaks(TreeSet<LocalDate> days, LocalDate today) {
        int current = 0;
        LocalDate d = days.contains(today) ? today : today.minusDays(1);
        while (days.contains(d)) { current++; d = d.minusDays(1); }
        int best = 0, run = 0;
        LocalDate prev = null;
        for (LocalDate x : days) {
            run = prev != null && prev.plusDays(1).equals(x) ? run + 1 : 1;
            best = Math.max(best, run);
            prev = x;
        }
        return Map.of("streak", current, "bestStreak", best);
    }
}
