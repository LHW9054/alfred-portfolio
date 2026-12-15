package com.alfred.money;

import static org.junit.jupiter.api.Assertions.*;

import com.alfred.money.WalletService.Acc;
import com.alfred.money.WalletService.Bill;
import com.alfred.money.WalletService.Fixed;
import com.alfred.money.WalletService.Tx;
import java.time.LocalDate;
import java.util.*;
import org.junit.jupiter.api.Test;

/** 데이터 점검: 틀린 것은 찾고, 멀쩡한 것에는 경고하지 않기 (DB 없이, 예시 숫자로) */
class CheckServiceTest {
    static final LocalDate TODAY = LocalDate.of(2026, 12, 16);
    static final List<Acc> ACCS = WalletScenarioTest.accs(1000, 2000, 3000);

    static Tx spend(String id, String day, String acc, long amount, String place, String item) {
        return new Tx(id, LocalDate.parse(day), "EXPENSE", acc, null, amount, place, item, "식비", false, false, acc.equals("card") ? "2027-01" : null, null);
    }
    static Map<String, Object> pay(long amount, boolean paid, String on) {
        Map<String, Object> m = new HashMap<>();
        m.put("amount", amount); m.put("paid", paid); m.put("paid_date", on);
        return m;
    }

    @Test void 두번_적은_지출() {
        assertEquals(1, CheckService.doubles(TODAY, ACCS, List.of(spend("a", "2026-12-15", "cash", 500, null, null), spend("b", "2026-12-15", "cash", 500, "편의점", "빵"))).size());
        // 다른 물건 · 다른 날 · 다른 통장 · 지난달 오래된 것은 괜찮음
        assertEquals(List.of(), CheckService.doubles(TODAY, ACCS, List.of(
                spend("a", "2026-12-15", "cash", 500, "편의점", "빵"), spend("b", "2026-12-15", "cash", 500, "편의점", "우유"),
                spend("c", "2026-12-14", "cash", 500, "편의점", "빵"), spend("d", "2026-12-15", "liv", 500, "편의점", "빵"),
                spend("e", "2026-11-20", "cash", 300, null, null), spend("f", "2026-11-20", "cash", 300, null, null))));
    }

    @Test void 고정지출_체크() {
        List<Fixed> f = List.of(new Fixed("fx-a", "통신비", "OUT", 3000, "JPY", 12, "liv", "통신", 1, null, null, null));
        // 12/12 는 토요일 → 14일(월)에 나감
        assertEquals(List.of(), CheckService.fixedPays(LocalDate.of(2026, 12, 14), ACCS, List.of(), f, Map.of()));
        assertEquals(1, CheckService.fixedPays(TODAY, ACCS, List.of(), f, Map.of()).size());
        Tx ok = spend("fxtx-2026-12-fx-a", "2026-12-14", "liv", 3000, null, "통신비");
        var paid = Map.of("2026-12:fx-a", pay(3000, true, "2026-12-14"));
        assertEquals(List.of(), CheckService.fixedPays(TODAY, ACCS, List.of(ok), f, paid));
        assertTrue(CheckService.fixedPays(TODAY, ACCS, List.of(), f, paid).get(0).contains("기록이 없어요"));
        assertTrue(CheckService.fixedPays(TODAY, ACCS, List.of(spend(ok.id(), "2026-12-14", "liv", 2000, null, null)), f, paid).get(0).contains("달라요"));
    }

    @Test void 카드값() {
        Tx use = spend("a", "2026-12-10", "card", 700, null, "점심");
        assertEquals(List.of(), CheckService.cards(TODAY, ACCS, List.of(use), List.of()));
        LocalDate due = LocalDate.of(2027, 1, 27);
        assertEquals(List.of(), CheckService.cards(TODAY, ACCS, List.of(use), List.of(new Bill("b", "card", "2027-01", due, 700, false, 0, null))));
        assertTrue(CheckService.cards(TODAY, ACCS, List.of(use), List.of(new Bill("b", "card", "2027-01", due, 900, false, 0, null))).get(0).contains("¥200 달라요"));
        assertEquals(1, CheckService.cards(LocalDate.of(2027, 1, 28), ACCS, List.of(use), List.of()).size());
        assertTrue(CheckService.cards(LocalDate.of(2027, 1, 28), ACCS, List.of(use), List.of(new Bill("b", "card", "2027-01", due, 700, true, 0, null))).get(0).contains("나간 기록이 없어요"));
    }

    @Test void 기록_내용과_잔고와_몸무게() {
        assertEquals(List.of(), CheckService.records(TODAY, ACCS, List.of(spend("a", "2026-12-16", "cash", 700, null, "점심"))));
        assertEquals(3, CheckService.records(TODAY, ACCS, List.of(spend("a", "2026-12-17", "cash", 700, null, "점심"),
                spend("b", "2026-12-01", "없는통장", 700, null, "점심"), spend("c", "2026-12-01", "cash", 0, null, "점심"))).size());
        assertEquals(List.of(), CheckService.balances(ACCS, Map.of("cash", 10L), Map.of("cash", 10L)));
        assertEquals(1, CheckService.balances(ACCS, Map.of("cash", 10L), Map.of("cash", 11L)).size());
        assertEquals(1, CheckService.balances(ACCS, Map.of("cash", -10L), Map.of("cash", -10L)).size());
        assertEquals(1, CheckService.weights(List.of(Map.of("record_date", "2026-12-14", "kg", 79.0), Map.of("record_date", "2026-12-15", "kg", 89.0)), TODAY).size());
        assertEquals(List.of(), CheckService.weights(List.of(Map.of("record_date", "2026-12-14", "kg", 79.0), Map.of("record_date", "2026-12-15", "kg", 79.5)), TODAY));
    }
}
