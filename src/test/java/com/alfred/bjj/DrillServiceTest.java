package com.alfred.bjj;

import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

class DrillServiceTest {
    private static final LocalDate TODAY = LocalDate.of(2026, 12, 17);

    private static Map<String, Object> session(String day, String techniques) {
        Map<String, Object> s = new HashMap<>();
        s.put("session_date", day);
        s.put("techniques", techniques);
        return s;
    }

    @Test
    void 가장_적게_연습한_주제를_고른다() {
        List<Map<String, Object>> log = List.of(session("2026-12-15", "가드 리텐션"), session("2026-12-12", "니 컷 패스"), session("2026-12-10", "암바"));
        assertEquals("escape", DrillService.recommend(log, TODAY).get("theme"));
    }

    @Test
    void 일본어로_적은_기록도_센다() {
        List<Map<String, Object>> log = List.of(session("2026-12-15", "スイープ"), session("2026-12-12", "エスケープ"), session("2026-12-10", "パス"));
        assertEquals("submission", DrillService.recommend(log, TODAY).get("theme"));
    }

    @Test
    void 사_주가_지난_기록은_안_센다() {
        Map<?, ?> done = (Map<?, ?>) DrillService.recommend(List.of(session("2026-11-01", "가드")), TODAY).get("practiced");
        assertEquals(0, done.get("guard"));
    }

    @Test
    void 기록이_없어도_같은_주에는_같은_추천() {
        assertEquals(DrillService.recommend(List.of(), LocalDate.of(2026, 12, 15)).get("theme"), DrillService.recommend(List.of(), LocalDate.of(2026, 12, 20)).get("theme"));
    }
}
