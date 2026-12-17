package com.alfred.study;

import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.*;

import static org.junit.jupiter.api.Assertions.assertEquals;

class StudyStreakTest {
    private static TreeSet<LocalDate> days(int... d) {
        TreeSet<LocalDate> s = new TreeSet<>();
        for (int x : d) s.add(LocalDate.of(2026, 12, x));
        return s;
    }

    @Test
    void 오늘_아직_안_했어도_어제까지의_연속을_보여_준다() {
        assertEquals(Map.of("streak", 2, "bestStreak", 4), StudyController.streaks(days(1, 2, 3, 4, 15, 16), LocalDate.of(2026, 12, 17)));
    }

    @Test
    void 하루를_빼먹으면_끊긴다() {
        assertEquals(Map.of("streak", 0, "bestStreak", 2), StudyController.streaks(days(14, 15), LocalDate.of(2026, 12, 17)));
    }
}
