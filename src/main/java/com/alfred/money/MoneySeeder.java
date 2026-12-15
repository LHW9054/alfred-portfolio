package com.alfred.money;

import com.alfred.sync.SyncService;
import com.alfred.sync.SyncService.Change;
import java.nio.file.*;
import java.util.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

/**
 * local-data/ledger-YYYY.json (저장소에 올리지 않는 개인 파일)에 있는 초기 데이터를
 * 그 해 가계부가 비어 있을 때 한 번만 넣는다. updated_at = 1 이라 이후에 고친 값이 항상 이긴다.
 */
@Component
public class MoneySeeder {
    private static final Logger log = LoggerFactory.getLogger(MoneySeeder.class);

    private final JdbcTemplate jdbc;
    private final SyncService sync;
    private final ObjectMapper json;
    private final Path dir;

    public MoneySeeder(JdbcTemplate jdbc, SyncService sync, ObjectMapper json, @Value("${alfred.seed-dir:local-data}") String dir) {
        this.jdbc = jdbc;
        this.sync = sync;
        this.json = json;
        this.dir = Path.of(dir);
    }

    @EventListener(ApplicationReadyEvent.class)
    public void seed() {
        if (!Files.isDirectory(dir)) return;
        try (var files = Files.newDirectoryStream(dir, "ledger-*.json")) {
            for (Path f : files) seedFile(f);
        } catch (Exception e) {
            log.warn("가계부 초기 데이터를 읽지 못했어요: {}", e.getMessage());
        }
    }

    @SuppressWarnings("unchecked")
    void seedFile(Path f) throws Exception {
        Map<String, Object> d = json.readValue(Files.readString(f), Map.class);
        int year = ((Number) d.get("year")).intValue();
        boolean form26 = "2026".equals(d.get("form"));
        Integer count = jdbc.queryForObject("SELECT (SELECT COUNT(*) FROM money_entry WHERE year = ?) + (SELECT COUNT(*) FROM money_row WHERE year = ?)",
                Integer.class, year, year);
        if (count != null && count > 0) return;

        List<Change> changes = new ArrayList<>();
        if (form26) {
            int i = 0;
            for (Map<String, Object> r : (List<Map<String, Object>>) d.get("rows")) {
                int m = ((Number) r.get("month")).intValue();
                Map<String, Object> data = new HashMap<>(r);
                data.put("year", year);
                data.put("sort", i);
                changes.add(new Change("money_row", String.format("%d-%02d-%s-%03d", year, m, r.get("tbl"), i++), 1L, false, data));
            }
        }
        for (Map<String, Object> e : (List<Map<String, Object>>) d.getOrDefault("entries", List.of())) {
            int m = ((Number) e.get("month")).intValue();
            String code = (String) e.get("code");
            changes.add(new Change("money_entry", String.format("%d-%02d-%s", year, m, code), 1L, false,
                    Map.of("year", year, "month", m, "code", code, "label", e.get("label"), "amount", e.get("amount"))));
        }
        Map<String, Object> s = (Map<String, Object>) d.get("setting");
        if (s != null) {
            Map<String, Object> data = new HashMap<>(s);
            data.put("year", year);
            changes.add(new Change("money_setting", String.valueOf(year), 1L, false, data));
        }
        Map<String, Object> goals = (Map<String, Object>) d.getOrDefault("goals", Map.of());
        goals.forEach((k, v) -> changes.add(new Change("money_goal", year + "-" + k, 1L, false,
                Map.of("year", year, "gkey", k, "target", v))));
        for (Map<String, Object> c : (List<Map<String, Object>>) d.getOrDefault("carryover", List.of())) {
            Map<String, Object> data = new HashMap<>();
            data.put("year", year);
            data.put("ckey", c.get("key"));
            data.put("amount", c.get("amount"));
            data.put("pct", c.get("pct"));
            changes.add(new Change("money_carryover", year + "-" + c.get("key"), 1L, false, data));
        }
        sync.push(changes);
        log.info("{}년 가계부 초기 데이터 {}건을 넣었어요 ({})", year, changes.size(), f.getFileName());
    }
}
