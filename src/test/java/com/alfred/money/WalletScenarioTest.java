package com.alfred.money;

import static org.junit.jupiter.api.Assertions.*;

import com.alfred.money.WalletService.Acc;
import com.alfred.money.WalletService.Fixed;
import com.alfred.money.WalletService.Tx;
import java.time.LocalDate;
import java.util.*;
import org.junit.jupiter.api.Test;

/**
 * 오늘 쓸 돈 계산을 여러 상황으로 확인 (DB 없이, 예시 숫자로).
 * 규칙 (12/3 후기):
 *  - 한 달 용돈 = 이번 달 기준, 오늘 쓸 돈 = 남은 용돈 ÷ 이번 달 남은 날
 *  - 월급 전에는 '손에 있는 돈(현금 + MAIN − 월급 전 생활비통장 모자란 돈) ÷ 월급날까지 남은 날'이 더 작으면 그걸로
 *  - 월급 전 생활비통장가 모자라면 급여통장 에서 그만큼만 빌려 넣고, 월급날 급여통장 를 남길 돈까지 다시 채움
 *  - 월급으로 다 못 채우면 저금에서 써야 하는 돈(saveShort)
 */
class WalletScenarioTest {
    static final LocalDate OPEN = LocalDate.of(2026, 11, 1);
    static final String CASH = "cash", MAIN = "main", LIV = "liv", CARD = "card";

    /** 급여통장 에 남길 돈(가계부 모인 돈)은 시험마다 정함 */
    static WalletService svc(long keep) {
        return new WalletService(null, null) {
            @Override long keepFor(LocalDate day) { return keep; }
        };
    }

    static List<Acc> accs(long cash, long main, long liv) {
        return List.of(
                new Acc(CASH, "현금", "CASH", "POCKET", true, cash, OPEN, null, null, 1, null),
                new Acc(MAIN, "MAIN", "BANK", "SAVE", false, main, OPEN, null, null, 2, null),
                new Acc(LIV, "생활비통장", "BANK", "LIVING", false, liv, OPEN, null, null, 3, null),
                new Acc(CARD, "카드", "CARD", null, false, 0, OPEN, 27, LIV, 4, null));
    }

    /** 월급 180,000(15일·MAIN) + 생활비통장에서 나가는 고정 지출 9·12·13일 (합 24,000) */
    static List<Fixed> fixed() {
        return List.of(
                new Fixed("in-salary", "월급", "IN", 180000, "JPY", 15, MAIN, "월급", 1, null, null, null),
                new Fixed("fx-yt", "구독", "OUT", 1000, "JPY", 9, LIV, "구독", 2, null, null, null),
                new Fixed("fx-phone", "통신비", "OUT", 3000, "JPY", 12, LIV, "통신", 3, null, null, null),
                new Fixed("fx-gym", "운동", "OUT", 12000, "JPY", 12, LIV, "운동", 4, null, null, null),
                new Fixed("fx-util", "공과금", "OUT", 8000, "JPY", 13, LIV, "공과금", 5, null, null, null));
    }

    static Map<String, Object> bill(String month, String due, long amount, boolean paid) {
        Map<String, Object> b = new HashMap<>();
        b.put("account_id", CARD); b.put("pay_account", LIV); b.put("bill_month", month); b.put("due_date", due);
        b.put("amount", amount); b.put("paid", paid); b.put("reserved", 0L);
        return b;
    }

    static Map<String, Map<String, Object>> paid(String ym, String... ids) {
        Map<String, Map<String, Object>> m = new HashMap<>();
        for (String id : ids) m.put(ym + ":" + id, new HashMap<>(Map.of("amount", amountOf(id), "paid", true)));
        return m;
    }

    static long amountOf(String id) { return fixed().stream().filter(f -> f.id().equals(id)).findFirst().orElseThrow().amount(); }

    static Tx tx(String id, String date, String kind, String from, String to, long amount) {
        return new Tx(id, LocalDate.parse(date), kind, from, to, amount, null, null, null, kind.equals("EXPENSE") && id.startsWith("fxtx"), false, null, null);
    }

    static Map<String, Object> run(WalletService w, String day, List<Acc> a, List<Tx> t, List<Map<String, Object>> cb, Map<String, Map<String, Object>> pays) {
        Map<String, Object> b = w.budgetOn(LocalDate.parse(day), a, t, cb, fixed(), pays);
        System.out.printf("%s 하루 %,d (이번 달 %,d ÷ %d일)%s%n", day, (long) b.get("daily"), (long) b.get("available"), (long) b.get("days"),
                Boolean.TRUE.equals(b.get("capped")) ? String.format(" · 월급 전 한도 %,d ÷ %d일", (long) b.get("onHand"), (long) b.get("capDays")) : "");
        return b;
    }

    static long daily(Map<String, Object> b) { return (long) b.get("daily"); }

    @Test
    void 돈이_없는_달_월급_전에는_손에_있는_현금만() {
        // 현금 5,000 · MAIN 0 · 생활비통장 30,000 (9~13일 고정 24,000 낼 돈은 있음) · 큰 카드값 130,000 은 29일
        var b = run(svc(30000), "2026-12-03", accs(5000, 0, 30000), List.of(), List.of(bill("2026-12", "2026-12-29", 130000, false)), Map.of());
        assertEquals(true, b.get("capped"));
        assertEquals(5000 / 12, daily(b));   // 5,000 ÷ 12일
    }

    @Test
    void 돈이_넉넉하면_월급_전에도_한도_없이_이번_달_기준() {
        var b = run(svc(30000), "2026-12-03", accs(5000, 500000, 30000), List.of(), List.of(bill("2026-12", "2026-12-29", 130000, false)), Map.of());
        assertNotEquals(true, b.get("capped"));
        assertEquals((long) b.get("available") / (long) b.get("days"), daily(b));
    }

    @Test
    void 월급날부터는_한도_없이_이번_달_남은_날() {
        var t = List.of(tx("fxtx-yt", "2026-12-09", "EXPENSE", LIV, null, 1000), tx("fxtx-ph", "2026-12-12", "EXPENSE", LIV, null, 3000),
                tx("fxtx-gym", "2026-12-12", "EXPENSE", LIV, null, 12000), tx("fxtx-ut", "2026-12-13", "EXPENSE", LIV, null, 8000));
        var pays = paid("2026-12", "fx-yt", "fx-phone", "fx-gym", "fx-util");
        var b = run(svc(30000), "2026-12-15", accs(5000, 0, 30000), t, List.of(bill("2026-12", "2026-12-29", 130000, false)), pays);
        assertNotEquals(true, b.get("capped"));
        assertEquals(17, (long) b.get("days"));   // 15일 ~ 31일
        // 이번 달 쓸 돈 = 현금 5,000 + 용돈(월급 180,000 − 생활비통장에 넣을 돈 124,000 − 남길 돈 30,000 = 26,000)
        assertEquals(5000 + 26000, (long) b.get("available"));
    }

    @Test
    void 월급_전_한도에서_아낀_돈은_월급_뒤에_돌아옴() {
        // 같은 달: 월급 전 하루 한도 < 이번 달 기준, 월급 뒤 하루 금액은 이번 달 기준으로 커짐
        var before = run(svc(30000), "2026-12-03", accs(5000, 0, 30000), List.of(), List.of(bill("2026-12", "2026-12-29", 130000, false)), Map.of());
        long monthDaily = (long) before.get("available") / (long) before.get("days");
        assertTrue(daily(before) < monthDaily);
    }

    @Test
    void 카드값이_월급보다_크면_용돈_0_저금에서_써야_하는_돈() {
        var w = svc(30000);
        var a = accs(5000, 0, 30000);
        List<Map<String, Object>> cb = List.of(bill("2026-12", "2026-12-29", 250000, false));
        long raw = w.pocketRaw(LocalDate.parse("2026-12-15"), a, List.of(), cb, fixed(), Map.of());
        // 9~13일 고정 지출(24,000)은 체크 안 했으니 아직 낼 돈 → 180,000 − (250,000 + 24,000 − 생활비통장 30,000) − 남길 돈 30,000 = −94,000 → 저금에서 94,000
        assertEquals(-94000, raw);
        assertEquals(0, w.pocketComing(LocalDate.parse("2026-12-15"), a, List.of(), cb, fixed(), Map.of()));
        var b = run(w, "2026-12-15", a, List.of(), cb, Map.of());
        assertTrue(daily(b) >= 0);
    }

    @Test
    void 다음_달_월급_전_생활비통장가_모자라면_급여통장_에서_빌려도_한도는_그대로() {
        // 1월 1일: 현금 15,000 · MAIN 30,000 · 생활비통장 10,000 (9~13일 24,000 나감 → 14,000 모자람)
        var w = svc(30000);
        var b1 = run(w, "2027-01-01", accs(15000, 30000, 10000), List.of(), List.of(), Map.of());
        assertEquals((15000 + 30000 - 14000) / 14, daily(b1));
        var need = w.livingNeed(LocalDate.parse("2027-01-01"), accs(15000, 30000, 10000).get(2), accs(15000, 30000, 10000), List.of(), List.of(), fixed(), Map.of());
        assertEquals(14000L, need.get("beforePayday"));
        // MAIN → 생활비통장 14,000 빌려 넣은 뒤에도 같은 한도
        var t = List.of(tx("borrow", "2027-01-01", "TRANSFER", MAIN, LIV, 14000));
        var b2 = run(w, "2027-01-02", accs(15000, 30000, 10000), t, List.of(), Map.of());
        assertEquals((15000 + 30000 - 14000) / 13, daily(b2));
        // 월급날: MAIN(16,000) + 월급 180,000 − 남길 돈 30,000 → 빌린 14,000 은 다시 채워지고 나머지가 용돈
        var t2 = new ArrayList<>(t);
        t2.addAll(List.of(tx("fxtx-yt", "2027-01-09", "EXPENSE", LIV, null, 1000), tx("fxtx-ph", "2027-01-12", "EXPENSE", LIV, null, 3000),
                tx("fxtx-gym", "2027-01-12", "EXPENSE", LIV, null, 12000), tx("fxtx-ut", "2027-01-13", "EXPENSE", LIV, null, 8000)));
        long pocket = w.pocketComing(LocalDate.parse("2027-01-15"), accs(15000, 30000, 10000), t2, List.of(), fixed(), paid("2027-01", "fx-yt", "fx-phone", "fx-gym", "fx-util"));
        assertEquals(16000 + 180000 - 30000, pocket);
    }

    @Test
    void 돈이_하나도_없으면_0엔_음수_없음() {
        var b = run(svc(0), "2026-12-03", accs(0, 0, 0), List.of(), List.of(), Map.of());
        assertEquals(0, daily(b));
    }

    @Test
    void 이번_달_용돈을_넘게_쓰면_0엔() {
        var t = List.of(tx("x", "2026-12-02", "EXPENSE", CASH, null, 900000));
        var b = run(svc(30000), "2026-12-20", accs(5000, 0, 30000), t, List.of(), Map.of());
        assertEquals(0, daily(b));
    }

    @Test
    void 월급날이_토요일이면_금요일부터_월급날() {
        // 2027-05-15 는 토요일 → 월급날 5/14 (금)
        assertEquals(LocalDate.of(2027, 5, 14), com.alfred.schedule.ScheduleService.payday(2027, 5));
        var b13 = run(svc(30000), "2027-05-13", accs(1300, 0, 30000), List.of(), List.of(), Map.of());
        assertEquals(1300, daily(b13));   // 하루 남음
        var b14 = run(svc(30000), "2027-05-14", accs(1300, 0, 30000), List.of(), List.of(), Map.of());
        assertNotEquals(true, b14.get("capped"));
        assertEquals(18, (long) b14.get("days"));
    }

    @Test
    void 이월_월에도_달_길이대로() {
        var b = run(svc(30000), "2027-02-20", accs(90000, 500000, 30000), List.of(), List.of(), Map.of());
        assertEquals(9, (long) b.get("days"));   // 2/20 ~ 2/28
    }

    @Test
    void 날짜가_지났어도_체크_안_한_고정_지출은_계속_셈() {
        // 15일 월급날: 9~13일 고정 지출(24,000)을 체크 안 했으면 아직 생활비통장에서 안 나간 것 → 용돈에서 빼야 함
        var w = svc(30000);
        var a = accs(5000, 0, 30000);
        List<Map<String, Object>> cb = List.of(bill("2026-12", "2026-12-29", 130000, false));
        var need = w.livingNeed(LocalDate.parse("2026-12-15"), a.get(2), a, List.of(), cb, fixed(), Map.of());
        assertEquals(130000L + 24000, need.get("need"));
        // 용돈 = 월급 180,000 − 생활비통장에 넣을 돈(154,000 − 30,000) − 남길 돈 30,000 = 26,000 (체크했을 때와 같음)
        assertEquals(26000, w.pocketRaw(LocalDate.parse("2026-12-15"), a, List.of(), cb, fixed(), Map.of()));
    }

    @Test
    void 날짜가_지났어도_안_낸_카드값은_계속_셈() {
        // 31일: 29일 카드값 130,000 을 '냈어요' 안 했으면 아직 생활비통장에서 나갈 돈
        var w = svc(30000);
        var a = accs(5000, 0, 200000);
        List<Map<String, Object>> cb = List.of(bill("2026-12", "2026-12-29", 130000, false));
        var need = w.livingNeed(LocalDate.parse("2026-12-31"), a.get(2), a, List.of(), cb, fixed(), paid("2026-12", "fx-yt", "fx-phone", "fx-gym", "fx-util"));
        assertEquals(130000L, need.get("need"));
    }

    /** 하루 쓸 돈이 0 인 날 지출이 있어도 계산이 멈추지 않음 (12/7 점검: 오류로 홈·지갑이 안 열렸음) */
    @Test void spendOnZeroBudgetDay() {
        WalletService w = svc(20000);
        List<Tx> t = List.of(tx("t1", "2026-12-07", "EXPENSE", CASH, null, 500));
        Map<String, Object> s = w.savingOn(LocalDate.parse("2026-12-07"), accs(0, 0, 0), t, List.of(), fixed(), Map.of());
        assertEquals(0L, s.get("daily"));
        assertEquals(500L, s.get("spend"));
        assertNull(s.get("ratio"));
        assertEquals(false, s.get("ok"));
    }

    static Tx card(String id, String date, long amount, String billMonth) {
        return new Tx(id, LocalDate.parse(date), "EXPENSE", CARD, null, amount, null, null, null, false, false, billMonth, null);
    }

    static final Map<String, Map<String, Object>> DEC_PAID = paid("2026-12", "fx-yt", "fx-phone", "fx-gym", "fx-util");

    /** 카드로 쓴 돈은 쓴 달의 용돈에서 빠지고, 다음 달에는 다시 안 빠짐 (12/7 후기) */
    @Test void 카드로_쓰면_쓴_달_용돈에서_빠지고_생활비통장에_넣음() {
        var w = svc(30000);
        var a = accs(5000, 0, 24000);
        var t = List.of(card("c1", "2026-12-07", 840, "2027-01"));
        List<Map<String, Object>> cb = List.of(bill("2027-01", "2027-01-27", 840, false));
        var need = w.livingNeed(LocalDate.parse("2026-12-07"), a.get(2), a, t, cb, fixed(), Map.of());
        assertEquals(24000L + 840, need.get("need"));
        assertEquals(840L, need.get("deposit"));
        // 쓴 날은 아침 기준 그대로, 다음 날부터 840 줄어듦
        long none = (long) run(w, "2026-12-07", a, List.of(), List.of(), Map.of()).get("available");
        assertEquals(none, (long) run(w, "2026-12-07", a, t, cb, Map.of()).get("available"));
        assertEquals(none - 840, (long) run(w, "2026-12-08", a, t, cb, Map.of()).get("available"));
        // 월급 전 손에 있는 돈은 카드로 써도 그대로
        assertEquals(5000L, run(w, "2026-12-08", a, t, cb, Map.of()).get("onHand"));
        // 1월: 생활비통장에 840 이 있으면 새로 넣을 돈은 고정 지출뿐
        var jan = w.livingNeed(LocalDate.parse("2027-01-02"), accs(0, 0, 840).get(2), accs(0, 0, 840), t, cb, fixed(), Map.of());
        assertEquals(24000L, jan.get("deposit"));
    }

    @Test void 용돈을_뺀_뒤에_카드로_써도_이번_달_용돈에서_빠짐() {
        var w = svc(30000);
        var a = accs(0, 50000, 0);   // 남길 돈 30,000 + 용돈 20,000
        var pays = new HashMap<>(DEC_PAID); pays.putAll(paid("2026-12", "in-salary"));
        var out = tx("p", "2026-12-15", "TRANSFER", MAIN, CASH, 20000);
        var c = card("c1", "2026-12-18", 3000, "2027-01");
        assertEquals(20000L, run(w, "2026-12-20", a, List.of(out), List.of(), pays).get("available"));
        assertEquals(17000L, run(w, "2026-12-20", a, List.of(out, c), List.of(), pays).get("available"));
        assertEquals(20000L, run(w, "2026-12-18", a, List.of(out, c), List.of(), pays).get("available"));
        // 급여통장 에서 채워 넣어도, 현금으로 채워 넣어도 이번 달 쓸 돈은 같음
        for (String from : List.of(MAIN, CASH))
            assertEquals(17000L, run(w, "2026-12-20", a, List.of(out, c, tx("d", "2026-12-19", "TRANSFER", from, LIV, 3000)), List.of(), pays).get("available"));
    }

    @Test void 규칙을_바꾸기_전_11월은_그대로() {
        var a = accs(5000, 0, 24000);
        var need = svc(30000).livingNeed(LocalDate.parse("2026-11-28"), a.get(2), a, List.of(card("c", "2026-11-27", 33500, "2027-01")), List.of(), List.of(), Map.of());
        assertEquals(0L, need.get("need"));
        // 12월에는 11월에 쓴 1월 카드값도 넣어 둘 돈
        var dec = svc(30000).livingNeed(LocalDate.parse("2026-12-01"), a.get(2), a, List.of(card("c", "2026-11-27", 33500, "2027-01")), List.of(), List.of(), Map.of());
        assertEquals(33500L, dec.get("need"));
    }

    @Test void 월급날_카드로_써도_넣을_돈과_용돈의_합은_월급() {
        var w = svc(30000);
        var a = accs(0, 0, 0);
        var t = List.of(card("c1", "2026-12-15", 840, "2027-01"));
        LocalDate d = LocalDate.parse("2026-12-15");
        long deposit = (long) w.livingNeed(d, a.get(2), a, t, List.of(), fixed(), DEC_PAID).get("deposit");
        assertEquals(840, deposit);
        assertEquals(180000, deposit + w.pocketRaw(d, a, t, List.of(), fixed(), DEC_PAID, false) + 30000);
    }
}
