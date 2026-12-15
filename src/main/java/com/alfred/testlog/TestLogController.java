package com.alfred.testlog;

import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.*;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.*;

/**
 * 테스트 기간 기록: 앱이 남기는 사용·오류 기록(app_log)과 내가 남긴 후기(app_feedback)를
 * 한 장짜리 리포트(마크다운)로 묶는다 → 읽고 고칠 곳을 찾는다.
 */
@RestController
@RequestMapping("/api/log")
public class TestLogController {
    public record Entry(Long at, String device, String level, String event, String detail) {}
    public record Batch(List<Entry> entries) {}

    static final long KEEP_MS = 60L * 24 * 3600 * 1000;
    static final ZoneId TZ = ZoneId.of("Asia/Tokyo");
    private final JdbcTemplate jdbc;

    public TestLogController(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    static String cut(String s, int n) { return s == null ? null : s.length() > n ? s.substring(0, n) : s; }

    /** 앱이 모아 둔 기록을 한 번에 받기 */
    @PostMapping
    public Map<String, Object> add(@RequestBody Batch b) {
        int n = 0;
        if (b != null && b.entries() != null) for (Entry e : b.entries().subList(0, Math.min(b.entries().size(), 500))) {
            if (e.event() == null) continue;
            jdbc.update("INSERT INTO app_log(at, device, level, event, detail) VALUES (?, ?, ?, ?, ?)",
                    e.at() == null ? System.currentTimeMillis() : e.at(), Objects.requireNonNullElse(cut(e.device(), 10), "phone"),
                    Objects.requireNonNullElse(cut(e.level(), 8), "info"), cut(e.event(), 60), cut(e.detail(), 500));
            n++;
        }
        jdbc.update("DELETE FROM app_log WHERE at < ?", System.currentTimeMillis() - KEEP_MS);
        return Map.of("saved", n);
    }

    /** 리포트: 후기 · 오류 · 많이 쓴 기능 · 날마다 사용량 · 수정 기록 요약 */
    @GetMapping(value = "/report", produces = "text/markdown;charset=UTF-8")
    public String report(@RequestParam(defaultValue = "7") int days) {
        days = Math.max(1, Math.min(days, 60));
        LocalDate today = LocalDate.now(TZ), from = today.minusDays(days - 1);
        long since = from.atStartOfDay(TZ).toInstant().toEpochMilli();
        DateTimeFormatter hm = DateTimeFormatter.ofPattern("M/d HH:mm");
        StringBuilder md = new StringBuilder();
        md.append("# 🧪 Alfred 테스트 리포트 · ").append(from).append(" ~ ").append(today).append(" (").append(days).append("일)\n\n");

        // 1) 후기
        List<Map<String, Object>> fb = jdbc.queryForList("SELECT * FROM app_feedback WHERE deleted = 0 AND day >= ? ORDER BY done, day DESC, updated_at DESC", from);
        Map<String, String> kinds = new LinkedHashMap<>();
        kinds.put("BUG", "🐞 버그"); kinds.put("BAD", "😣 불편해요"); kinds.put("IDEA", "💡 아이디어"); kinds.put("GOOD", "👍 좋아요");
        md.append("## 1. 내가 남긴 후기 (").append(fb.size()).append("건)\n\n");
        if (fb.isEmpty()) md.append("- 아직 없음\n");
        for (var k : kinds.entrySet()) {
            List<Map<String, Object>> list = fb.stream().filter(r -> k.getKey().equals(r.get("kind"))).toList();
            if (list.isEmpty()) continue;
            md.append("### ").append(k.getValue()).append(" ").append(list.size()).append("\n");
            for (var r : list) md.append("- ").append(Boolean.TRUE.equals(r.get("done")) ? "✅ " : "").append(r.get("day")).append(" · ")
                    .append(Objects.requireNonNullElse(r.get("screen"), "기타")).append(" — ").append(String.valueOf(r.get("text")).replace("\n", " / ")).append("\n");
            md.append("\n");
        }

        // 2) 오류·경고
        List<Map<String, Object>> errs = jdbc.queryForList("SELECT * FROM app_log WHERE at >= ? AND level IN ('error','warn') ORDER BY at DESC LIMIT 100", since);
        md.append("\n## 2. 오류·경고 (").append(errs.size()).append("건, 최근 100개까지)\n\n");
        if (errs.isEmpty()) md.append("- 없음 👍\n");
        Map<String, Integer> errCount = new LinkedHashMap<>();
        for (var r : errs) errCount.merge(r.get("level") + " · " + r.get("device") + " · " + r.get("event"), 1, Integer::sum);
        errCount.forEach((k, v) -> md.append("- ").append(k).append(" × ").append(v).append("\n"));
        if (!errs.isEmpty()) {
            md.append("\n<details><summary>자세히</summary>\n\n");
            for (var r : errs.subList(0, Math.min(30, errs.size())))
                md.append("- ").append(Instant.ofEpochMilli(((Number) r.get("at")).longValue()).atZone(TZ).format(hm)).append(" ")
                        .append(r.get("device")).append(" ").append(r.get("event")).append(r.get("detail") == null ? "" : " — " + r.get("detail")).append("\n");
            md.append("\n</details>\n");
        }

        // 3) 많이 쓴 기능
        md.append("\n## 3. 많이 쓴 것 (횟수)\n\n| 기기 | 기록 | 횟수 |\n|---|---|---|\n");
        for (var r : jdbc.queryForList("SELECT device, event, COUNT(*) n FROM app_log WHERE at >= ? AND level = 'info' GROUP BY device, event ORDER BY n DESC LIMIT 40", since))
            md.append("| ").append(r.get("device")).append(" | ").append(r.get("event")).append(" | ").append(r.get("n")).append(" |\n");

        // 4) 날마다
        md.append("\n## 4. 날마다 사용량\n\n| 날짜 | 앱 열기 | 저장 | 오류 |\n|---|---|---|---|\n");
        Map<LocalDate, int[]> byDay = new TreeMap<>();
        for (var r : jdbc.queryForList("SELECT at, level, event FROM app_log WHERE at >= ?", since)) {
            LocalDate d = Instant.ofEpochMilli(((Number) r.get("at")).longValue()).atZone(TZ).toLocalDate();
            int[] c = byDay.computeIfAbsent(d, x -> new int[3]);
            String ev = (String) r.get("event");
            if ("app_open".equals(ev)) c[0]++;
            if (ev.startsWith("save")) c[1]++;
            if ("error".equals(r.get("level"))) c[2]++;
        }
        byDay.forEach((d, c) -> md.append("| ").append(d).append(" | ").append(c[0]).append(" | ").append(c[1]).append(" | ").append(c[2]).append(" |\n"));

        // 5) 수정 기록 (최근 7일만 남음)
        md.append("\n## 5. 데이터 수정 (최근 7일, 표별)\n\n");
        for (var r : jdbc.queryForList("SELECT kind, action, COUNT(*) n FROM change_log GROUP BY kind, action ORDER BY kind"))
            md.append("- ").append(r.get("kind")).append(" ").append(r.get("action")).append(" ").append(r.get("n")).append("\n");
        return md.toString();
    }
}
