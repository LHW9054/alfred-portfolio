package com.alfred.money;

import static org.junit.jupiter.api.Assertions.*;

import com.alfred.money.Ledger.*;
import org.junit.jupiter.api.Test;

/** 명세 규칙 단위 테스트 (가상의 숫자 — 개인 데이터 없음) */
class LedgerCalculatorTest {

    private LedgerInput base() {
        LedgerInput in = new LedgerInput();
        in.year = 2030;
        in.baseMonth = 2;
        in.tightThreshold = 20000;
        in.goals.put("CASH", 100000L);
        in.goals.put("STOCK", 0L);
        in.goals.put("Q1", 50000L);
        for (int m = 1; m <= 2; m++) {
            in.put(m, "INC_FIXED", null, 200000);
            in.put(m, "JS_CASH_LIFE", null, 10000);
            in.put(m, "JS_STOCK", null, m == 1 ? 0 : 5000);
            in.put(m, "EX_FX", null, 50000);
            in.put(m, "EX_UTIL_ELEC", null, 6000);
            in.put(m, "EX_UTIL_GAS", null, 2000);
            in.put(m, "EX_GROC", null, 20000);
            in.put(m, "KS_YOUTH", null, 100000);
        }
        in.carryAmount.put("KS_YOUTH", 1000000L);
        return in;
    }

    @Test
    void 월계산_용돈_요약_누적() {
        Year y = LedgerCalculator.compute(base());
        Month feb = y.months().get(1);
        // 용돈 = 200000 - 저축(15000) - 50000 - 8000 - 20000
        assertEquals(107000, feb.summary().allowance());
        assertEquals(78000, feb.summary().spend());          // 투자·저축·용돈 제외
        assertEquals(15000, feb.summary().saving());
        assertEquals("🟢 여유", feb.summary().status());
        SaveRow cash = feb.jpy().get(0);
        assertEquals(20000, cash.cumulative());
        assertEquals(20000, cash.catTotal());
        assertEquals(1.0, (Double) cash.growth(), 1e-9);      // 10000 → 20000
        assertEquals(LedgerCalculator.NEW, feb.jpy().get(2).growth()); // 주식 0 → 5000
        assertEquals(1200000, feb.krw().get(1).cumulative()); // 이월 100만 + 10만 + 10만
        assertEquals(1.0, feb.income().get(0).pct(), 1e-9);
    }

    @Test
    void 전달대비_전월0이면_빈칸() {
        Year y = LedgerCalculator.compute(base());
        ExpenseCat lifeJan = y.months().get(0).expense().stream().filter(c -> c.key().equals("LIFE")).findFirst().orElseThrow();
        assertNull(lifeJan.change());
        ExpenseCat inv = y.months().get(1).expense().get(0);
        assertEquals(0.5, inv.change(), 1e-9); // 10000 → 15000
    }

    @Test
    void 상태판정_순서() {
        LedgerInput in = base();
        in.put(3, "INC_FIXED", null, 0);
        in.amounts.get(3).put("EX_FX", 1000L);
        assertEquals("⚪ 수입 없음", LedgerCalculator.compute(in).months().get(2).summary().status());

        in.put(3, "INC_FIXED", null, 100);
        assertEquals("🔴 적자", LedgerCalculator.compute(in).months().get(2).summary().status());

        in.amounts.get(3).clear();
        in.put(3, "INC_FIXED", null, 100000);
        in.put(3, "JS_GOLD", null, -1);
        assertEquals("🔴 저축 부족", LedgerCalculator.compute(in).months().get(2).summary().status());

        in.put(3, "JS_GOLD", null, 0);
        in.put(3, "EX_FX", null, 90000);
        assertEquals("🟡 빠듯", LedgerCalculator.compute(in).months().get(2).summary().status());
    }

    @Test
    void 종합표_자산_분기_한눈에() {
        Overview o = LedgerCalculator.compute(base()).overview();
        AssetRow cash = o.assets().get(0);
        assertEquals(20000, cash.current());
        assertEquals(80000, cash.shortfall());
        assertEquals(0.2, cash.rate(), 1e-9);
        assertEquals(8000, cash.monthlyNeed(), 1e-9);         // 80000 / (12-2)
        assertNull(o.assets().get(1).rate());                  // 목표 0 → 빈칸
        LedgerInput won = base();
        won.goals.put("KRW", 10_000_000L);
        LedgerCalculator.compute(won).overview().assets().stream().filter(a -> a.key().equals("KRW")).forEach(a -> {
            assertEquals(LedgerCalculator.compute(won).months().get(1).krwTotal(), a.current());   // 기준월 2월 원화 모인돈
            assertEquals(10_000_000L - a.current(), a.shortfall());
        });
        assertEquals("KRW", o.assets().get(3).key());
        assertEquals(25000, o.quarters().get(0).saved());
        assertNull(o.quarters().get(0).growth());
        assertNull(o.quarters().get(1).growth());              // 기준월 < 4
        assertEquals(0.5, o.quarters().get(0).rate(), 1e-9);
        assertEquals(400000, o.glance().totalIncome());
        assertEquals(1200000, o.glance().krwSaving());
    }

    @Test
    void 연초_고정퍼센트() {
        LedgerInput in = base();
        in.carryAmount.put("PREV_FX", 40000L);
        in.carryPct.put("PCT_GROC", 1.0);
        in.carryPct.put("GROWTH_CASH", 1.0);
        Month jan = LedgerCalculator.compute(in).months().get(0);
        assertEquals(0.25, jan.expense().get(1).change(), 1e-9);
        assertEquals(1.0, jan.expense().get(4).change(), 1e-9);
        assertEquals(1.0, (Double) jan.jpy().get(0).growth(), 1e-9);
    }

    @Test
    void 사용자_항목_추가하면_분류합계와_용돈에_들어감() {
        LedgerInput in = base();
        in.extra.add(new MoneyTemplate.Item("U_t1", "EXPENSE", "GROC", "장보기🛒", "간식", false));
        in.extra.add(new MoneyTemplate.Item("U_t2", "INCOME", "ETC", "기타수입", "중고판매", false));
        in.put(2, "U_t1", null, 3000);
        in.put(2, "U_t2", null, 1000);
        Month feb = LedgerCalculator.compute(in).months().get(1);
        ExpenseCat groc = feb.expense().stream().filter(c -> c.key().equals("GROC")).findFirst().orElseThrow();
        assertEquals(23000, groc.total());                     // 식재료 20000 + 간식 3000
        assertEquals("간식", groc.rows().get(1).label());       // 같은 분류 안, 양식 항목 뒤
        assertEquals(201000, feb.incomeTotal());
        assertEquals(107000 - 3000 + 1000, feb.summary().allowance());
    }

    @Test
    void 기준_월은_날짜로_저절로() {
        java.time.LocalDate d = java.time.LocalDate.of(2028, 3, 10);
        assertEquals(12, MoneyService.baseMonth(2027, d));
        assertEquals(3, MoneyService.baseMonth(2028, d));
        assertEquals(1, MoneyService.baseMonth(2029, d));
    }
}
