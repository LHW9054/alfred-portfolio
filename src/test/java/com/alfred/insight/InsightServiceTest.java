package com.alfred.insight;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class InsightServiceTest {
    @Test
    void 직선을_찾는다() {
        double[] line = InsightService.fit(new double[][]{{0, 70}, {1, 69.9}, {2, 69.8}, {3, 69.7}, {4, 69.6}});
        assertEquals(-0.1, line[0], 1e-9);
        assertEquals(70, line[1], 1e-9);
    }

    @Test
    void 점이_적거나_같은_날뿐이면_예측하지_않는다() {
        assertNull(InsightService.fit(new double[][]{{0, 70}, {1, 69}, {2, 68}, {3, 67}}));
        assertNull(InsightService.fit(new double[][]{{1, 70}, {1, 69}, {1, 68}, {1, 67}, {1, 66}}));
    }

    @Test
    void 목표까지_며칠() {
        assertEquals(20L, InsightService.daysToGoal(new double[]{-0.1, 70}, 68));
        assertEquals(0L, InsightService.daysToGoal(new double[]{-0.1, 67}, 68));    // 이미 닿음
        assertNull(InsightService.daysToGoal(new double[]{0.1, 70}, 68));           // 반대로 가는 중
        assertNull(InsightService.daysToGoal(new double[]{-0.001, 70}, 68));        // 2년 넘게 걸림
    }

    @Test
    void 레벨은_경험치_경계에서_오른다() {
        assertEquals(1, InsightService.levelOf(0));
        assertEquals(1, InsightService.levelOf(499));
        assertEquals(2, InsightService.levelOf(500));
        assertEquals(3, InsightService.levelOf(1500));
    }
}
