package com.alfred.sync;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/** DB 행을 JSON 으로 보내기 좋은 모양(날짜는 문자열, 숫자는 숫자)으로 바꿔 주는 도우미 */
@Component
public class Rows {
    private final JdbcTemplate jdbc;

    public Rows(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    public List<Map<String, Object>> list(String sql, Object... args) {
        List<Map<String, Object>> out = new ArrayList<>();
        for (Map<String, Object> r : jdbc.queryForList(sql, args)) out.add(clean(r));
        return out;
    }

    public Optional<Map<String, Object>> one(String sql, Object... args) {
        var l = list(sql, args);
        return l.isEmpty() ? Optional.empty() : Optional.of(l.get(0));
    }

    public static Map<String, Object> clean(Map<String, Object> r) {
        Map<String, Object> m = new LinkedHashMap<>();
        r.forEach((k, v) -> m.put(k.toLowerCase(), value(v)));
        return m;
    }

    private static Object value(Object v) {
        if (v instanceof java.sql.Date d) return d.toLocalDate().toString();
        if (v instanceof LocalDate d) return d.toString();
        if (v instanceof Timestamp t) return fmt(t.toLocalDateTime());
        if (v instanceof LocalDateTime t) return fmt(t);
        if (v instanceof BigDecimal b) return b.doubleValue();
        return v;
    }

    private static String fmt(LocalDateTime t) { return t.toString().length() > 16 ? t.toString().substring(0, 16) : t.toString(); }
}
