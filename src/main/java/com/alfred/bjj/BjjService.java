package com.alfred.bjj;

import com.alfred.common.Today;
import com.alfred.sync.Rows;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.time.temporal.TemporalAdjusters;
import java.util.*;
import org.springframework.stereotype.Service;

@Service
public class BjjService {
    private final Rows rows;

    public BjjService(Rows rows) { this.rows = rows; }

    public Map<String, Object> profile() {
        return rows.one("SELECT * FROM bjj_profile WHERE id = 'me' AND deleted = 0")
                .orElse(Map.of("id", "me", "belt", "흰띠", "stripes", 0, "started_on", Today.date().toString()));
    }

    public List<Map<String, Object>> sessions() {
        return rows.list("SELECT * FROM bjj_session WHERE deleted = 0 ORDER BY session_date DESC, updated_at DESC LIMIT 300");
    }

    public List<Map<String, Object>> competitions() {
        List<Map<String, Object>> list = rows.list("SELECT * FROM bjj_competition WHERE deleted = 0 ORDER BY comp_date");
        for (Map<String, Object> c : list) {
            long d = Today.daysUntil(LocalDate.parse((String) c.get("comp_date")));
            c.put("days_left", d);
            c.put("dday", Today.label(d));
        }
        return list;
    }

    /** 도장 주간: 화요일 ~ 일요일 (월요일은 도장 휴일). 월요일부터 새 주로 넘어간다 (12/7 후기: 월요일에 지난주 간 날이 보였음) */
    public static LocalDate weekStart(LocalDate day) {
        return day.with(TemporalAdjusters.previousOrSame(java.time.DayOfWeek.MONDAY)).plusDays(1);
    }

    /** 이번 주: 간 날 · 이번 주 자세 하나 */
    public Map<String, Object> week() {
        LocalDate today = Today.date();
        LocalDate start = weekStart(today);
        Set<String> went = new HashSet<>();
        for (Map<String, Object> r : rows.list("SELECT DISTINCT session_date d FROM bjj_session WHERE deleted = 0 AND session_date BETWEEN ? AND ?",
                start.minusDays(1), start.plusDays(5))) went.add((String) r.get("d"));
        List<Map<String, Object>> days = new ArrayList<>();
        String[] names = {"화", "수", "목", "금", "토", "일"};
        for (int i = 0; i < 6; i++) {
            LocalDate d = start.plusDays(i);
            days.add(Map.of("date", d.toString(), "dow", names[i], "went", went.contains(d.toString()), "today", d.equals(today), "future", d.isAfter(today)));
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("start", start.toString());
        out.put("days", days);
        out.put("count", went.size());
        out.put("focus", rows.one("SELECT * FROM bjj_week WHERE id = ? AND deleted = 0", start.toString()).orElse(null));
        return out;
    }

    /** 지난 주 자세들 (이번 주 전까지) */
    public List<Map<String, Object>> weekHistory() {
        return rows.list("SELECT * FROM bjj_week WHERE deleted = 0 AND week_start < ? ORDER BY week_start DESC LIMIT 52", weekStart(Today.date()).toString());
    }

    /** 커리큘럼: 이번 주부터 앞으로의 주별 자세 */
    public List<Map<String, Object>> plan() {
        return rows.list("SELECT * FROM bjj_week WHERE deleted = 0 AND week_start >= ? ORDER BY week_start", weekStart(Today.date()).toString());
    }

    public Map<String, Object> summary() {
        LocalDate today = Today.date();
        Map<String, Object> p = profile();
        List<Map<String, Object>> sessions = sessions();
        LocalDate weekStart = weekStart(today);
        long thisWeek = sessions.stream().filter(s -> !LocalDate.parse((String) s.get("session_date")).isBefore(weekStart.minusDays(1))).count();
        long thisMonth = sessions.stream().filter(s -> ((String) s.get("session_date")).startsWith(today.toString().substring(0, 7))).count();
        LocalDate started = LocalDate.parse((String) p.get("started_on"));
        Object lastStripe = p.get("last_stripe_on");

        Map<String, Object> stats = new LinkedHashMap<>();
        stats.put("trainingDays", ChronoUnit.DAYS.between(started, today));
        stats.put("trainingMonths", ChronoUnit.MONTHS.between(started, today));
        stats.put("sinceStripeDays", lastStripe == null ? null : ChronoUnit.DAYS.between(LocalDate.parse((String) lastStripe), today));
        stats.put("totalSessions", sessions.size());
        stats.put("classes", sessions.stream().filter(s -> !Boolean.FALSE.equals(bool(s.get("took_class")))).count());
        stats.put("thisWeek", thisWeek);
        stats.put("thisMonth", thisMonth);
        stats.put("sparringRounds", sessions.stream().mapToInt(s -> s.get("sparring_rounds") == null ? 0 : ((Number) s.get("sparring_rounds")).intValue()).sum());

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("profile", p);
        out.put("stats", stats);
        out.put("sessions", sessions);
        out.put("competitions", competitions());
        out.put("week", week());
        out.put("weeks", weekHistory());
        out.put("plan", plan());
        return out;
    }

    static Boolean bool(Object v) {
        if (v == null) return null;
        if (v instanceof Boolean b) return b;
        if (v instanceof Number n) return n.intValue() != 0;
        return Boolean.parseBoolean(v.toString());
    }

    /** 반복 자세 이름 (웹 bjj.js 의 MOVES 와 같게) */
    static final List<String> MOVES = List.of("새우빼기", "브릿지", "업아", "엘보-니", "프레임", "터틀", "클로즈드 가드", "하프가드", "니실드", "언더훅", "크로스페이스",
            "사이드", "마운트", "니온벨리", "백테이크", "시트벨트", "암바", "트라이앵글", "기무라", "아메리카나", "오모플라타", "에제키엘", "크로스 칼라 초크",
            "보우앤애로우", "베이스볼 초크", "클락 초크", "힙범프", "시저 스윕", "플라워", "버터플라이", "스파이더", "라쏘", "데라히바", "싱글 X", "베림보",
            "토레안도", "니 슬라이스", "오버-언더", "스택", "더블 렉", "싱글 렉", "오소토가리", "가드 풀", "히치하이커", "풋락", "라이브", "스파링");

    static List<String> movesIn(String text) {
        String t = text == null ? "" : text.replaceAll("\\s", "");
        List<String> out = new ArrayList<>();
        for (String m : MOVES) if (t.contains(m.replaceAll("\\s", ""))) out.add(m);
        return out;
    }

    /** 전체 누적: 수련 몇 번째 · 수업 몇 번 · 스파링 누적 · 자세별 몇 번 (기록 저장 직후 '몇 번째' 알림용) */
    public Map<String, Object> counts(String id) {
        List<Map<String, Object>> all = rows.list("SELECT * FROM bjj_session WHERE deleted = 0 ORDER BY session_date, updated_at");
        Map<String, Integer> moves = new LinkedHashMap<>();
        int rounds = 0, sparDays = 0, classes = 0;
        for (Map<String, Object> s : all) {
            int r = s.get("sparring_rounds") == null ? 0 : ((Number) s.get("sparring_rounds")).intValue();
            rounds += r; if (r > 0) sparDays++;
            if (!Boolean.FALSE.equals(bool(s.get("took_class")))) classes++;
            for (String m : movesIn(s.get("techniques") + " " + s.get("memo"))) moves.merge(m, 1, Integer::sum);
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("sessions", all.size());
        out.put("classes", classes);
        out.put("sparringRounds", rounds);
        out.put("sparringDays", sparDays);
        out.put("moves", moves);
        if (id != null) all.stream().filter(s -> id.equals(s.get("id"))).findFirst().ifPresent(s -> {
            out.put("nth", all.indexOf(s) + 1);
            out.put("tookClass", !Boolean.FALSE.equals(bool(s.get("took_class"))));
            out.put("rounds", s.get("sparring_rounds"));
            out.put("memo", s.get("memo"));
            out.put("detail", s.get("memo") != null || s.get("techniques") != null || s.get("sparring_note") != null
                    || (s.get("sparring_rounds") != null && ((Number) s.get("sparring_rounds")).intValue() > 0));
            Map<String, Integer> mine = new LinkedHashMap<>();
            for (String m : movesIn(s.get("techniques") + " " + s.get("memo"))) mine.put(m, moves.get(m));
            out.put("mine", mine);
        });
        return out;
    }
}
