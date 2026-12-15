package com.alfred.schedule;

import com.alfred.common.Today;
import com.alfred.sync.Rows;
import java.net.Inet4Address;
import java.net.NetworkInterface;
import java.security.SecureRandom;
import java.time.LocalDate;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

@Service
public class ScheduleService {
    private final Rows rows;
    private final JdbcTemplate jdbc;

    public ScheduleService(Rows rows, JdbcTemplate jdbc) {
        this.rows = rows;
        this.jdbc = jdbc;
    }

    public List<Map<String, Object>> events(LocalDate from, LocalDate to) {
        return rows.list("SELECT * FROM schedule_event WHERE deleted = 0 AND start_at >= ? AND start_at < ? ORDER BY start_at",
                from.atStartOfDay(), to.plusDays(1).atStartOfDay());
    }

    public List<Map<String, Object>> allEvents() {
        return rows.list("SELECT * FROM schedule_event WHERE deleted = 0 ORDER BY start_at");
    }

    /** 반복 D-day(매월/매년)는 다음에 오는 날짜로 계산 */
    /** 월급날: 매월 15일, 토요일이면 14일(금), 일요일이면 16일(월) — 가까운 평일 */
    public static LocalDate payday(int year, int month) {
        LocalDate d = LocalDate.of(year, month, 15);
        return switch (d.getDayOfWeek()) {
            case SATURDAY -> d.minusDays(1);
            case SUNDAY -> d.plusDays(1);
            default -> d;
        };
    }

    public static LocalDate next(LocalDate target, String repeat, LocalDate today) {
        if ("PAY15".equals(repeat)) {
            LocalDate d = payday(today.getYear(), today.getMonthValue());
            if (d.isBefore(today)) { LocalDate n = today.plusMonths(1); d = payday(n.getYear(), n.getMonthValue()); }
            return d;
        }
        if ("MONTHLY".equals(repeat)) {
            LocalDate d = target;
            int day = target.getDayOfMonth();
            d = today.withDayOfMonth(Math.min(day, today.lengthOfMonth()));
            if (d.isBefore(today)) {
                LocalDate n = today.plusMonths(1);
                d = n.withDayOfMonth(Math.min(day, n.lengthOfMonth()));
            }
            return d;
        }
        if ("YEARLY".equals(repeat)) {
            LocalDate d = target.withYear(today.getYear());
            return d.isBefore(today) ? d.plusYears(1) : d;
        }
        return target;
    }

    public List<Map<String, Object>> ddays() {
        LocalDate today = Today.date();
        List<Map<String, Object>> list = rows.list("SELECT * FROM schedule_dday WHERE deleted = 0");
        for (Map<String, Object> d : list) {
            LocalDate n = next(LocalDate.parse((String) d.get("target_date")), (String) d.get("repeat_type"), today);
            long days = Today.daysUntil(n);
            d.put("next_date", n.toString());
            d.put("days_left", days);
            d.put("dday", Today.label(days));
            d.put("source", "dday");
        }
        return list;
    }

    /** 홈·일정 화면용: 내가 만든 D-day + 주짓수 대회 + 몸무게 목표일 */
    public List<Map<String, Object>> allDdays() {
        List<Map<String, Object>> out = new ArrayList<>(ddays());
        for (Map<String, Object> c : rows.list("SELECT id, name, comp_date FROM bjj_competition WHERE deleted = 0")) {
            long days = Today.daysUntil(LocalDate.parse((String) c.get("comp_date")));
            out.add(new LinkedHashMap<>(Map.of("id", c.get("id"), "title", "🥋 " + c.get("name"), "next_date", c.get("comp_date"),
                    "days_left", days, "dday", Today.label(days), "category", "BJJ", "source", "bjj", "pinned", false)));
        }
        rows.one("SELECT target_date, target_kg FROM body_goal WHERE id = 'current' AND deleted = 0").ifPresent(g -> {
            long days = Today.daysUntil(LocalDate.parse((String) g.get("target_date")));
            String kg = new java.math.BigDecimal(g.get("target_kg").toString()).stripTrailingZeros().toPlainString();
            Map<String, Object> m = new LinkedHashMap<>(Map.of("id", "body-goal", "title", kg + "kg 목표", "next_date", g.get("target_date"),
                    "days_left", days, "dday", Today.label(days), "category", "BODY", "source", "body", "pinned", false));
            m.put("target_date", g.get("target_date"));
            m.put("memo", kg);   // 고칠 때 쓰는 목표 kg
            out.add(m);
        });
        out.sort(Comparator.comparing((Map<String, Object> m) -> ((Number) m.get("days_left")).longValue() < 0)
                .thenComparing(m -> Math.abs(((Number) m.get("days_left")).longValue())));
        return out;
    }

    public synchronized String feedToken() {
        List<String> t = jdbc.queryForList("SELECT token FROM schedule_feed WHERE id = 1", String.class);
        if (!t.isEmpty()) return t.get(0);
        byte[] b = new byte[18];
        new SecureRandom().nextBytes(b);
        String token = HexFormat.of().formatHex(b);
        jdbc.update("INSERT INTO schedule_feed (id, token) VALUES (1, ?)", token);
        return token;
    }

    /** 폰에서 접속할 수 있는 이 맥의 주소들 (같은 와이파이 / Tailscale) */
    public static List<String> lanAddresses() {
        List<String> out = new ArrayList<>();
        try {
            for (NetworkInterface ni : Collections.list(NetworkInterface.getNetworkInterfaces())) {
                if (!ni.isUp() || ni.isLoopback()) continue;
                for (var a : Collections.list(ni.getInetAddresses())) {
                    if (a instanceof Inet4Address) {
                        String ip = a.getHostAddress();
                        if (a.isSiteLocalAddress() || ip.startsWith("100.")) out.add(ip);
                    }
                }
            }
        } catch (Exception ignored) {
        }
        return out;
    }
}
