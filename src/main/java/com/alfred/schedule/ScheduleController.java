package com.alfred.schedule;

import com.alfred.common.Today;
import com.alfred.sync.Rows;
import java.nio.charset.StandardCharsets;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.*;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
public class ScheduleController {
    private static final DateTimeFormatter UTC = DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss'Z'");
    private static final DateTimeFormatter DAY = DateTimeFormatter.BASIC_ISO_DATE;

    private final ScheduleService schedule;
    private final Rows rows;

    public ScheduleController(ScheduleService schedule, Rows rows) {
        this.schedule = schedule;
        this.rows = rows;
    }

    @GetMapping("/api/schedule")
    public Map<String, Object> summary(@RequestHeader(value = "Host", required = false) String host) {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("today", Today.date().toString());
        out.put("events", schedule.allEvents());
        out.put("ddays", schedule.allDdays());
        out.put("feed", feed(host));
        return out;
    }

    /** 캘린더 구독 주소 (폰 캘린더에 한 번 등록하면 맥이 꺼져 있어도 폰이 알림을 울림) */
    @GetMapping("/api/schedule/feed")
    public Map<String, Object> feed(@RequestHeader(value = "Host", required = false) String host) {
        String path = "/cal/" + schedule.feedToken() + ".ics";
        String port = host != null && host.contains(":") ? host.substring(host.indexOf(':')) : ":8100";
        List<String> urls = new ArrayList<>();
        for (String ip : ScheduleService.lanAddresses()) urls.add("webcal://" + ip + port + path);
        return Map.of("path", path, "urls", urls, "addresses", ScheduleService.lanAddresses());
    }

    @GetMapping(value = "/cal/{token}.ics")
    public ResponseEntity<byte[]> ics(@PathVariable String token) {
        if (!token.equals(schedule.feedToken())) return ResponseEntity.status(HttpStatus.NOT_FOUND).build();
        StringBuilder s = new StringBuilder();
        line(s, "BEGIN:VCALENDAR");
        line(s, "VERSION:2.0");
        line(s, "PRODID:-//alfred//alfred//KO");
        line(s, "CALSCALE:GREGORIAN");
        line(s, "METHOD:PUBLISH");
        line(s, "X-WR-CALNAME:Alfred 비서");
        line(s, "X-WR-TIMEZONE:Asia/Tokyo");
        line(s, "REFRESH-INTERVAL;VALUE=DURATION:PT1H");
        line(s, "X-PUBLISHED-TTL:PT1H");
        String stamp = UTC.format(Instant.now().atZone(ZoneOffset.UTC));

        for (Map<String, Object> e : schedule.allEvents()) {
            line(s, "BEGIN:VEVENT");
            line(s, "UID:" + e.get("id") + "@alfred");
            line(s, "DTSTAMP:" + stamp);
            LocalDateTime start = LocalDateTime.parse((String) e.get("start_at"));
            if (Boolean.TRUE.equals(bool(e.get("all_day")))) {
                line(s, "DTSTART;VALUE=DATE:" + DAY.format(start.toLocalDate()));
                line(s, "DTEND;VALUE=DATE:" + DAY.format(start.toLocalDate().plusDays(1)));
            } else {
                LocalDateTime end = e.get("end_at") == null ? start.plusMinutes(30) : LocalDateTime.parse((String) e.get("end_at"));
                line(s, "DTSTART:" + utc(start));
                line(s, "DTEND:" + utc(end));
            }
            line(s, "SUMMARY:" + esc((Boolean.TRUE.equals(bool(e.get("done"))) ? "✓ " : "") + e.get("title")));
            if (e.get("memo") != null) line(s, "DESCRIPTION:" + esc((String) e.get("memo")));
            if (e.get("remind_min") != null) alarm(s, "-PT" + ((Number) e.get("remind_min")).intValue() + "M", (String) e.get("title"));
            line(s, "END:VEVENT");
        }
        for (Map<String, Object> d : schedule.ddays()) {
            LocalDate date = LocalDate.parse((String) d.get("target_date"));
            line(s, "BEGIN:VEVENT");
            line(s, "UID:dday-" + d.get("id") + "@alfred");
            line(s, "DTSTAMP:" + stamp);
            line(s, "DTSTART;VALUE=DATE:" + DAY.format(date));
            line(s, "DTEND;VALUE=DATE:" + DAY.format(date.plusDays(1)));
            if ("MONTHLY".equals(d.get("repeat_type"))) line(s, "RRULE:FREQ=MONTHLY");
            if ("YEARLY".equals(d.get("repeat_type"))) line(s, "RRULE:FREQ=YEARLY");
            line(s, "SUMMARY:" + esc("📌 " + d.get("title")));
            alarm(s, "PT9H", (String) d.get("title"));          // 당일 아침 9시
            line(s, "END:VEVENT");
        }
        for (Map<String, Object> c : rows.list("SELECT * FROM bjj_competition WHERE deleted = 0")) {
            LocalDate date = LocalDate.parse((String) c.get("comp_date"));
            line(s, "BEGIN:VEVENT");
            line(s, "UID:bjj-" + c.get("id") + "@alfred");
            line(s, "DTSTAMP:" + stamp);
            line(s, "DTSTART;VALUE=DATE:" + DAY.format(date));
            line(s, "DTEND;VALUE=DATE:" + DAY.format(date.plusDays(1)));
            line(s, "SUMMARY:" + esc("🥋 " + c.get("name")));
            if (c.get("location") != null) line(s, "LOCATION:" + esc((String) c.get("location")));
            alarm(s, "-P7D", c.get("name") + " 일주일 전");
            alarm(s, "-PT4H", c.get("name") + " 내일");        // 전날 저녁 8시
            line(s, "END:VEVENT");
        }
        line(s, "END:VCALENDAR");
        return ResponseEntity.ok().contentType(new MediaType("text", "calendar", StandardCharsets.UTF_8))
                .header("Cache-Control", "no-cache").body(s.toString().getBytes(StandardCharsets.UTF_8));
    }

    private static Boolean bool(Object o) {
        if (o instanceof Boolean b) return b;
        if (o instanceof Number n) return n.intValue() != 0;
        return false;
    }

    private static String utc(LocalDateTime t) { return UTC.format(t.atZone(Today.ZONE).withZoneSameInstant(ZoneOffset.UTC)); }

    private static void alarm(StringBuilder s, String trigger, String text) {
        line(s, "BEGIN:VALARM");
        line(s, "ACTION:DISPLAY");
        line(s, "DESCRIPTION:" + esc(text));
        line(s, "TRIGGER:" + trigger);
        line(s, "END:VALARM");
    }

    private static String esc(String v) {
        return v.replace("\\", "\\\\").replace(";", "\\;").replace(",", "\\,").replace("\n", "\\n");
    }

    /** RFC 5545: 한 줄 75바이트 넘으면 접기 */
    private static void line(StringBuilder s, String l) {
        byte[] b = l.getBytes(StandardCharsets.UTF_8);
        if (b.length <= 75) { s.append(l).append("\r\n"); return; }
        StringBuilder cur = new StringBuilder();
        int len = 0;
        boolean first = true;
        for (int i = 0; i < l.length(); ) {
            int cp = l.codePointAt(i);
            String ch = new String(Character.toChars(cp));
            int cl = ch.getBytes(StandardCharsets.UTF_8).length;
            if (len + cl > (first ? 75 : 74)) {
                s.append(first ? "" : " ").append(cur).append("\r\n");
                cur.setLength(0);
                len = 0;
                first = false;
            }
            cur.append(ch);
            len += cl;
            i += Character.charCount(cp);
        }
        s.append(first ? "" : " ").append(cur).append("\r\n");
    }
}
