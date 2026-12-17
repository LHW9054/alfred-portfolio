package com.alfred.insight;

import com.alfred.common.Today;
import com.alfred.sync.Rows;
import com.alfred.sync.SyncRegistry;
import java.util.*;
import org.springframework.web.bind.annotation.*;

/** 분석 화면 · 통합 검색 · DB 보기 (모두 읽기 전용) */
@RestController
public class InsightController {
    /** 검색할 칸. 표 이름·칸 이름은 여기 적힌 것만 SQL 에 들어가고, 검색어는 항상 ? 로 넘긴다 */
    record Field(String kind, String table, String page, String date, String title, String sub) {}

    private static final List<Field> FIELDS = List.of(
            new Field("지출", "money_tx", "/wallet.html", "tx_date", "COALESCE(item, place, category)", "CONCAT_WS(' · ', place, category, amount)"),
            new Field("주짓수", "bjj_session", "/bjj.html", "session_date", "COALESCE(techniques, class_type)", "COALESCE(memo, sparring_note)"),
            new Field("공부", "study_log", "/study.html", "study_date", "subject", "content"),
            new Field("단어", "study_word", "/study.html", null, "word", "CONCAT_WS(' · ', reading, meaning)"),
            new Field("일정", "schedule_event", "/schedule.html", "start_at", "title", "memo"),
            new Field("D-day", "schedule_dday", "/schedule.html", "target_date", "title", "memo"),
            new Field("식단", "body_meal", "/body.html", "meal_date", "memo", "CONCAT(kcal, 'kcal')"),
            new Field("문장", "life_quote", "/quotes.html", "quote_date", "text", "tag"));

    private final InsightService insights;
    private final Rows rows;

    public InsightController(InsightService insights, Rows rows) {
        this.insights = insights;
        this.rows = rows;
    }

    @GetMapping("/api/insights")
    public Map<String, Object> insights() { return insights.all(Today.date()); }

    /** ⌘K 통합 검색: 기록 전체에서 글자 찾기 */
    @GetMapping("/api/search")
    public List<Map<String, Object>> search(@RequestParam String q) {
        String word = q.trim();
        if (word.isEmpty() || word.length() > 50) return List.of();
        String like = "%" + word.replace("!", "!!").replace("%", "!%").replace("_", "!_") + "%";
        List<Map<String, Object>> out = new ArrayList<>();
        for (Field f : FIELDS) {
            String day = f.date() == null ? "NULL" : f.date();
            for (Map<String, Object> r : rows.list("SELECT " + day + " AS day, " + f.title() + " AS title, " + f.sub() + " AS sub FROM " + f.table()
                    + " WHERE deleted = 0 AND (" + f.title() + " LIKE ? ESCAPE '!' OR " + f.sub() + " LIKE ? ESCAPE '!') ORDER BY updated_at DESC LIMIT 6", like, like)) {
                r.put("kind", f.kind());
                r.put("page", f.page());
                out.add(r);
            }
        }
        return out;
    }

    /** DB 보기: 표 이름과 줄 수 */
    @GetMapping("/api/db")
    public List<Map<String, Object>> tables() {
        return SyncRegistry.kinds().stream().map(k -> {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("name", k);
            m.putAll(rows.one("SELECT COUNT(*) AS cnt, MAX(updated_at) AS updated_at FROM " + SyncRegistry.get(k).name() + " WHERE deleted = 0").orElseThrow());
            return m;
        }).toList();
    }

    /** DB 보기: 표 하나 (동기화 화이트리스트에 있는 표만, 최근 500줄) */
    @GetMapping("/api/db/{kind}")
    public List<Map<String, Object>> table(@PathVariable String kind) {
        SyncRegistry.Table t = SyncRegistry.get(kind);
        return t == null ? List.of() : rows.list("SELECT * FROM " + t.name() + " ORDER BY updated_at DESC, id DESC LIMIT 500");
    }
}
