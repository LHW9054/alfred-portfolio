package com.alfred.bjj;

import org.junit.jupiter.api.Test;

import java.time.LocalDate;

import static org.junit.jupiter.api.Assertions.assertEquals;

class BjjWeekTest {
    @Test
    void 월요일부터_새_주() {
        assertEquals(LocalDate.of(2026, 12, 1), BjjService.weekStart(LocalDate.of(2026, 12, 1)));   // 화
        assertEquals(LocalDate.of(2026, 12, 1), BjjService.weekStart(LocalDate.of(2026, 12, 6)));   // 일
        assertEquals(LocalDate.of(2026, 12, 8), BjjService.weekStart(LocalDate.of(2026, 12, 7)));   // 월 → 새 주
        assertEquals(LocalDate.of(2026, 12, 8), BjjService.weekStart(LocalDate.of(2026, 12, 13)));  // 일
        assertEquals(LocalDate.of(2026, 12, 29), BjjService.weekStart(LocalDate.of(2027, 1, 3)));   // 해가 바뀌는 주
    }
}
