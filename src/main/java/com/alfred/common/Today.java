package com.alfred.common;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;

/** 일본에서 생활하므로 '오늘'은 일본 시간 기준 */
public final class Today {
    public static final ZoneId ZONE = ZoneId.of("Asia/Tokyo");

    /** 시험용: -Dalfred.today=2026-12-15 로 띄우면 그날로 계산 (평소에는 비어 있음) */
    private static final String FAKE = System.getProperty("alfred.today");

    public static LocalDate date() { return FAKE != null && !FAKE.isBlank() ? LocalDate.parse(FAKE) : LocalDate.now(ZONE); }

    public static LocalDateTime now() { return LocalDateTime.now(ZONE); }

    /** D-day 숫자: 오늘이면 0, 내일이면 1, 어제면 -1 */
    public static long daysUntil(LocalDate target) { return ChronoUnit.DAYS.between(date(), target); }

    public static String label(long days) {
        return days == 0 ? "D-Day" : days > 0 ? "D-" + days : "D+" + (-days);
    }

    private Today() {}
}
