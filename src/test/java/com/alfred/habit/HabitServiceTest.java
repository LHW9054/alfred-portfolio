package com.alfred.habit;

import org.junit.jupiter.api.Test;

import java.time.*;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

class HabitServiceTest {
    private static Map<String, Object> night(String bed, String wake) {
        Map<String, Object> d = new HashMap<>();
        d.put("bed_time", bed);
        d.put("wake_time", wake);
        return d;
    }

    @Test
    void 자정을_넘겨도_잔_시간이_맞다() {
        assertEquals(7.5, HabitService.sleepHours(night("23:30", "07:00")));
        assertEquals(6.0, HabitService.sleepHours(night("01:00", "07:00")));
        assertNull(HabitService.sleepHours(night(null, "07:00")));
    }

    @Test
    void 제때_일어나고_충분히_자야_수면_성공() {
        LocalTime target = LocalTime.of(7, 0);
        assertEquals(true, HabitService.sleepOk(night("23:30", "07:30"), target, 7));    // 30분까지는 괜찮음
        assertEquals(false, HabitService.sleepOk(night("23:30", "07:31"), target, 7));
        assertEquals(false, HabitService.sleepOk(night("01:00", "07:00"), target, 7));   // 6시간뿐
        assertNull(HabitService.sleepOk(null, target, 7));
    }

    @Test
    void 금연은_마지막으로_피운_다음_날부터_센다() {
        Map<String, Map<String, Object>> days = new TreeMap<>(Map.of("2026-12-10", Map.of("no_smoke", false), "2026-12-11", Map.of("no_smoke", true)));
        assertEquals(7L, HabitService.streak("2026-12-01", "no_smoke", days, LocalDate.of(2026, 12, 17)));
        assertEquals(0L, HabitService.streak("2026-12-01", "no_smoke", days, LocalDate.of(2026, 12, 10)));
    }
}
