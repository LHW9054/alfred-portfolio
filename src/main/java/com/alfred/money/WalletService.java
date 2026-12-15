package com.alfred.money;

import com.alfred.common.Today;
import com.alfred.schedule.ScheduleService;
import com.alfred.sync.Rows;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.*;
import org.springframework.stereotype.Service;

/**
 * 지갑: 현금·은행 잔액, 카드값, 상세 지출, '하루에 써도 되는 돈'.
 *
 *  잔액        = 시작 잔액(opening_date) + 그 뒤 거래 (수입 +, 지출 −, 이체 출발 −/도착 +). 예정 거래는 빼고.
 *  카드값      = 그 달 명세서 금액(money_bill)이 있으면 그 값, 없으면 그 달(bill_month) 카드 사용 합계
 *  하루 예산   = (예산에 넣는 계좌(현금·생활비) − 다음 월급날 전에 나갈 카드값 − 그 전에 나갈 고정 지출 − 예정 지출) ÷ 이번 달 남은 날
 *               월급 전에는 지금 손에 있는 돈 ÷ 월급날까지 남은 날 이 더 작으면 그걸로 (12/3)
 *               '따로 빼둔 돈(ENVELOPE)' 과 저금 계좌(in_budget=0)는 넣지 않는다. 계산은 그날 아침(그날 거래 전) 기준.
 *  계좌 역할   = SAVE(기준, 가계부 모인 돈만큼 남김) / LIVING(생활비: 구독·카드값이 나감) / POCKET(현금 = 용돈)
 *  절약 등급   = 그날 쓴 돈(꼭 필요한 지출 제외) ÷ 하루 예산: 0 → 🌟, 50% 이하 → 🟢 양호, 100% 이하 → 🟡 아슬, 넘으면 🔴 위험
 */
@Service
public class WalletService {
    private final Rows rows;
    private final MoneyService money;

    public WalletService(Rows rows, MoneyService money) { this.rows = rows; this.money = money; }

    record Acc(String id, String name, String kind, String role, boolean inBudget, long opening, LocalDate openingDate, Integer payDay, String payAccount, int sort, String memo) {}
    record Fixed(String id, String name, String flow, long amount, String currency, Integer payDay, String account, String category, int sort, String memo, String startMonth, String endMonth) {
        /** ym(YYYY-MM) 달에 이 항목이 있는지: 시작 달(start_month) 전이나 끝 달(end_month) 뒤면 없음 */
        boolean on(String ym) {
            return (startMonth == null || startMonth.isBlank() || ym.compareTo(startMonth) >= 0)
                    && (endMonth == null || endMonth.isBlank() || ym.compareTo(endMonth) <= 0);
        }
    }
    record Tx(String id, LocalDate date, String kind, String account, String to, long amount, String place, String item,
              String category, boolean essential, boolean planned, String billMonth, String memo) {}
    record Bill(String id, String account, String month, LocalDate due, long amount, boolean paid, long reserved, String memo) {}

    static boolean b(Object o) { return o instanceof Boolean x ? x : o instanceof Number n && n.intValue() != 0; }
    static long l(Object o) { return o == null ? 0 : ((Number) o).longValue(); }
    static LocalDate d(Object o) { return o == null ? null : LocalDate.parse((String) o); }

    List<Acc> accounts() {
        return rows.list("SELECT * FROM money_account WHERE deleted = 0 ORDER BY sort, name").stream().map(r -> new Acc(
                (String) r.get("id"), (String) r.get("name"), (String) r.get("kind"), (String) r.get("role"), r.get("in_budget") == null || b(r.get("in_budget")),
                l(r.get("opening_balance")), d(r.get("opening_date")),
                r.get("pay_day") == null ? null : ((Number) r.get("pay_day")).intValue(), (String) r.get("pay_account"),
                ((Number) r.get("sort")).intValue(), (String) r.get("memo"))).toList();
    }

    List<Tx> txs() {
        return rows.list("SELECT * FROM money_tx WHERE deleted = 0 ORDER BY tx_date, updated_at").stream().map(r -> new Tx(
                (String) r.get("id"), d(r.get("tx_date")), (String) r.get("kind"), (String) r.get("account_id"), (String) r.get("to_account"),
                l(r.get("amount")), (String) r.get("place"), (String) r.get("item"), (String) r.get("category"), b(r.get("essential")),
                b(r.get("planned")), (String) r.get("bill_month"), (String) r.get("memo"))).toList();
    }

    List<Bill> bills() {
        return rows.list("SELECT * FROM money_bill WHERE deleted = 0 ORDER BY due_date").stream().map(r -> new Bill(
                (String) r.get("id"), (String) r.get("account_id"), (String) r.get("bill_month"), d(r.get("due_date")), l(r.get("amount")),
                b(r.get("paid")), l(r.get("reserved")), (String) r.get("memo"))).toList();
    }

    List<Fixed> fixed() {
        return rows.list("SELECT * FROM money_fixed WHERE deleted = 0 AND active = 1 ORDER BY sort, name").stream().map(r -> new Fixed(
                (String) r.get("id"), (String) r.get("name"), r.get("flow") == null ? "OUT" : (String) r.get("flow"), l(r.get("amount")), (String) r.get("currency"),
                r.get("pay_day") == null ? null : ((Number) r.get("pay_day")).intValue(), (String) r.get("account_id"),
                (String) r.get("category"), ((Number) r.get("sort")).intValue(), (String) r.get("memo"), (String) r.get("start_month"), (String) r.get("end_month"))).toList();
    }

    /** 'YYYY-MM:id' → 그 달 기록 */
    Map<String, Map<String, Object>> fixedPays() {
        Map<String, Map<String, Object>> m = new HashMap<>();
        for (Map<String, Object> r : rows.list("SELECT * FROM money_fixed_pay WHERE deleted = 0")) m.put((String) r.get("id"), r);
        return m;
    }

    static LocalDate fixedDue(String ym, Integer payDay) {
        LocalDate first = LocalDate.parse(ym + "-01");
        return first.withDayOfMonth(Math.min(payDay == null ? 1 : payDay, first.lengthOfMonth()));
    }

    /**
     * 이번 달에 아직 안 나간 고정 지출 (엔화 · 예산 계좌에서 나가는 것만).
     * 다음 달 고정 지출은 다음 월급 때 넣어 두니까 지금 예산에서는 빼지 않는다.
     */
    static List<Map<String, Object>> fixedDue(LocalDate day, LocalDate payday, List<Fixed> fixed, Map<String, Map<String, Object>> pays, Set<String> budgetAccs) {
        List<Map<String, Object>> out = new ArrayList<>();
        for (LocalDate m = day.withDayOfMonth(1); !m.isAfter(day); m = m.plusMonths(1)) {
            String ym = m.toString().substring(0, 7);
            for (Fixed f : fixed) {
                if (!f.on(ym) || !"OUT".equals(f.flow()) || !"JPY".equals(f.currency()) || f.account() == null || !budgetAccs.contains(f.account())) continue;
                LocalDate due = fixedDue(ym, f.payDay());
                if (!due.isBefore(payday)) continue;
                Map<String, Object> p = pays.get(ym + ":" + f.id());
                if (p != null && b(p.get("paid"))) continue;
                long amt = p != null ? l(p.get("amount")) : f.amount();
                if (amt <= 0) continue;
                out.add(new LinkedHashMap<>(Map.of("name", f.name(), "amount", amt, "due", due.toString(), "account", f.account())));
            }
        }
        return out;
    }

    /** before 날짜 이전(그날 제외)까지의 잔액 */
    static long balance(Acc a, List<Tx> txs, LocalDate before) {
        if (a.openingDate().isAfter(before)) return 0;
        long s = a.opening();
        for (Tx t : txs) {
            if (t.planned() || t.date().isBefore(a.openingDate()) || !t.date().isBefore(before)) continue;
            // ADJUST = 잔액 최신화 (실제 잔액과의 차이, +/−)
            if (a.id().equals(t.account())) s += t.kind().equals("INCOME") || t.kind().equals("ADJUST") ? t.amount() : -t.amount();
            if (t.kind().equals("TRANSFER") && a.id().equals(t.to())) s += t.amount();
        }
        return s;
    }

    /** 카드값 목록: 명세서 + (명세서 없는 달은) 카드 사용 합계 */
    List<Map<String, Object>> cardBills(List<Acc> accs, List<Tx> txs, List<Bill> bills, LocalDate today) {
        List<Map<String, Object>> out = new ArrayList<>();
        for (Acc a : accs) {
            if (!a.kind().equals("CARD")) continue;
            TreeMap<String, Long> usage = new TreeMap<>(), plannedUse = new TreeMap<>();
            for (Tx t : txs)
                if (a.id().equals(t.account()) && !t.kind().equals("INCOME") && !t.kind().equals("ADJUST") && t.billMonth() != null) {
                    usage.merge(t.billMonth(), t.amount(), Long::sum);
                    if (t.planned()) plannedUse.merge(t.billMonth(), t.amount(), Long::sum);
                }
            TreeSet<String> months = new TreeSet<>(usage.keySet());
            for (Bill bl : bills) if (bl.account().equals(a.id())) months.add(bl.month());
            for (String m : months) {
                Bill st = bills.stream().filter(x -> x.account().equals(a.id()) && x.month().equals(m)).findFirst().orElse(null);
                LocalDate due = st != null ? st.due() : dueDate(m, a.payDay());
                Map<String, Object> o = new LinkedHashMap<>();
                o.put("account_id", a.id());
                o.put("account", a.name());
                o.put("bill_month", m);
                o.put("due_date", due.toString());
                // 명세서 금액 + 아직 명세서에 없는 예정 사용(예: 예정된 카드 결제)
                long planned = plannedUse.getOrDefault(m, 0L);
                o.put("amount", st != null ? st.amount() + (st.paid() ? 0 : planned) : usage.getOrDefault(m, 0L));
                o.put("planned", planned);
                o.put("confirmed", st != null ? st.amount() : usage.getOrDefault(m, 0L) - planned);
                o.put("usage", usage.getOrDefault(m, 0L));
                o.put("statement", st != null);
                o.put("bill_id", st == null ? null : st.id());
                o.put("memo", st == null ? null : st.memo());
                o.put("reserved", st == null ? 0L : st.reserved());   // 이 카드값 중 이미 생활비 통장에 넣어 둔(묶인) 돈
                o.put("paid", st != null && st.paid());
                o.put("days_left", ChronoUnit.DAYS.between(today, due));
                o.put("pay_account", a.payAccount());
                out.add(o);
            }
        }
        out.sort(Comparator.comparing(o -> (String) o.get("due_date")));
        return out;
    }

    static LocalDate dueDate(String ym, Integer payDay) {
        LocalDate first = LocalDate.parse(ym + "-01");
        int day = payDay == null ? 27 : Math.min(payDay, first.lengthOfMonth());
        return first.withDayOfMonth(day);
    }

    static LocalDate nextPayday(LocalDate day) {
        LocalDate p = ScheduleService.payday(day.getYear(), day.getMonthValue());
        if (!p.isAfter(day)) { LocalDate n = day.plusMonths(1); p = ScheduleService.payday(n.getYear(), n.getMonthValue()); }
        return p;
    }

    /** 가계부를 못 읽을 때 급여통장 에 남길 돈 */
    static final long MAIN_KEEP = Long.getLong("alfred.mainKeep", 20000L);
    static final long POCKET_UNIT = 1000L;   // 월급날 현금으로 뺄 용돈 단위 (12/14: 만 엔 → 천 엔)
    private final Map<String, long[]> keepCache = new HashMap<>();   // ym → {값, 계산한 시각}

    /**
     * 급여통장 에 남길 돈 = 가계부(돈 계획표)의 그 달 '모인 돈' (저금 누적, 12/1 후기).
     * 2026 양식은 저금 표의 모인돈, 2027 양식은 엔화 현금(생활안전금·비상사태용) 누적 + 빚 갚을 돈(debtReserve). 못 읽으면 MAIN_KEEP.
     */
    /**
     * 빚 갚을 돈 (12/3 후기): 가계부 '환전' 칸에 빚 이름(예: 가족)으로 적은 돈은 바로 보내지 않고 급여통장 에 모아 뒀다가
     * 다 모이면 보냄 → 그때까지 급여통장 에 남길 돈. = 2027 양식 해부터 이 달까지 그 칸 합계 − 그 빚에 갚은 돈(부채 화면 기록)
     */
    long debtReserve(int y, int m) {
        Map<String, String> debts = new HashMap<>();   // 이름 → id (엔화 빚만)
        for (Map<String, Object> r : rows.list("SELECT id, name FROM money_debt WHERE deleted = 0 AND currency = 'JPY' AND COALESCE(category, '') <> '" + MoneyService.THANKS + "'"))
            debts.put(((String) r.get("name")).trim(), (String) r.get("id"));
        if (debts.isEmpty()) return 0;
        long reserve = 0;
        for (int yr = y; yr >= 2000 && !money.isForm2026(yr); yr--) {
            List<Ledger.Month> ms = money.year(yr).months();
            for (int i = 0; i < (yr == y ? m : 12); i++)
                for (Ledger.ExpenseCat c : ms.get(i).expense())
                    if ("FX".equals(c.key())) for (Ledger.ExpenseRow r : c.rows())
                        if (r.label() != null && debts.containsKey(r.label().trim())) reserve += r.amount();
        }
        String ym = String.format("%04d-%02d", y, m);
        for (Map<String, Object> r : rows.list("SELECT debt_id, amount, month FROM money_debt_pay WHERE deleted = 0"))
            if (debts.containsValue((String) r.get("debt_id")) && ((String) r.get("month")).compareTo(ym) <= 0) reserve -= l(r.get("amount"));
        return Math.max(0, reserve);
    }

    long keepFor(LocalDate day) {
        String ym = day.toString().substring(0, 7);
        long now = System.currentTimeMillis();
        long[] c = keepCache.get(ym);
        if (c != null && now - c[1] < 10_000) return c[0];
        long v = MAIN_KEEP;
        try {
            int y = day.getYear(), m = day.getMonthValue();
            if (money.isForm2026(y)) v = money.year26(y).months().get(m - 1).saveTotal();
            else v = money.year(y).months().get(m - 1).jpy().stream().filter(r -> "CASH".equals(r.catKey())).findFirst()
                    .map(Ledger.SaveRow::catTotal).orElse(MAIN_KEEP) + debtReserve(y, m);
        } catch (RuntimeException e) { v = MAIN_KEEP; }
        keepCache.put(ym, new long[] {Math.max(0, v), now});
        return Math.max(0, v);
    }

    /**
     * 이번 달 월급날에 급여통장 에서 현금으로 옮길 용돈을 '쓸 수 있는 용돈'에 미리 넣기 위한 금액.
     * 이미 MAIN → 현금으로 옮겼으면(월급날 이후 이체) 0 (그땐 현금 잔고에 들어 있음).
     */
    long pocketComing(LocalDate day, List<Acc> accs, List<Tx> txs, List<Map<String, Object>> cb, List<Fixed> fx, Map<String, Map<String, Object>> pays) {
        return Math.max(0, pocketRaw(day, accs, txs, cb, fx, pays));
    }

    /**
     * 월급(+MAIN) − 생활비통장에 넣을 돈 − 급여통장 에 남길 돈. 음수면 이번 월급으로 모자라서 저금에서 그만큼 써야 함 (12/3: 큰 카드값 달)
     * 이미 용돈을 뺀 달은 0
     */
    long pocketRaw(LocalDate day, List<Acc> accs, List<Tx> txs, List<Map<String, Object>> cb, List<Fixed> fx, Map<String, Map<String, Object>> pays) {
        return pocketRaw(day, accs, txs, cb, fx, pays, true);
    }

    /** morning = 하루 예산용(아침 기준). 월급날 실제로 나눌 돈은 지금 기준(false) — 생활비통장에 넣을 돈과 합이 맞게 (12/7) */
    long pocketRaw(LocalDate day, List<Acc> accs, List<Tx> txs, List<Map<String, Object>> cb, List<Fixed> fx, Map<String, Map<String, Object>> pays, boolean morning) {
        Acc liv = accs.stream().filter(a -> "LIVING".equals(a.role())).findFirst().orElse(null);
        Acc save = accs.stream().filter(a -> "SAVE".equals(a.role())).findFirst().orElse(null);
        Acc pocket = accs.stream().filter(a -> "POCKET".equals(a.role())).findFirst().orElse(null);
        if (liv == null || save == null || pocket == null) return 0;
        LocalDate payThis = ScheduleService.payday(day.getYear(), day.getMonthValue());
        for (Tx t : txs)
            if (!t.planned() && "TRANSFER".equals(t.kind()) && save.id().equals(t.account()) && pocket.id().equals(t.to())
                    && !t.date().isBefore(payThis) && !t.date().isAfter(day)) return 0;
        return salaryLeft(day, liv, save, accs, txs, cb, fx, pays, morning);
    }

    /** MAIN + 아직 안 들어온 월급 − 생활비통장에 넣을 돈 − 급여통장 에 남길 돈 (용돈을 뺐는지와 상관없이) */
    long salaryLeft(LocalDate day, Acc liv, Acc save, List<Acc> accs, List<Tx> txs, List<Map<String, Object>> cb, List<Fixed> fx, Map<String, Map<String, Object>> pays, boolean morning) {
        String ym = day.toString().substring(0, 7);
        long salary = 0;
        for (Fixed f : fx) {
            if (!f.on(ym) || !"IN".equals(f.flow()) || !"JPY".equals(f.currency()) || !save.id().equals(f.account()) || f.payDay() == null) continue;
            Map<String, Object> p = pays.get(ym + ":" + f.id());
            if (p != null && b(p.get("paid"))) continue;
            salary += p != null ? l(p.get("amount")) : f.amount();
        }
        Map<String, Object> ln = livingNeed(day, liv, accs, txs, cb, fx, pays);
        long deposit = Math.max(0, (long) ln.get("need") - ((long) ln.get("balance")
                + (morning ? morningFix(day, liv, accs, txs) + cardToday(day, liv, accs, txs) : 0)));
        return balance(save, txs, day.plusDays(1)) + salary - deposit - keepFor(day);
    }

    /**
     * 하루 예산은 아침 잔고 기준인데 생활비통장는 지금 잔고 기준 → 오늘 생활비통장↔현금 이체·생활비통장에서 바로 쓴 돈을 아침 기준으로 되돌릴 금액
     * (12/2 점검: 생활비통장→현금 1,000 옮기면 오늘 쓸 돈이 34 줄었음. 현금은 내일 아침에야 잡혀서)
     */
    static long morningFix(LocalDate day, Acc liv, List<Acc> accs, List<Tx> txs) {
        Set<String> budgetAccs = new HashSet<>();
        for (Acc a : accs) if ((a.kind().equals("CASH") || a.kind().equals("BANK")) && a.inBudget()) budgetAccs.add(a.id());
        long fix = 0;
        for (Tx t : txs) {
            if (!t.date().equals(day) || t.planned()) continue;
            boolean auto = t.id() != null && (t.id().startsWith("fxtx-") || t.id().startsWith("billtx-"));   // 고정 지출·카드값은 나갈 돈에서 같이 빠짐
            if (liv.id().equals(t.account()) && !auto
                    && ("EXPENSE".equals(t.kind()) || ("TRANSFER".equals(t.kind()) && budgetAccs.contains(t.to())))) fix += t.amount();
            if ("TRANSFER".equals(t.kind()) && liv.id().equals(t.to()) && budgetAccs.contains(t.account())) fix -= t.amount();
        }
        return fix;
    }

    /** 카드로 쓴 돈을 쓴 달에 생활비통장에 넣기 시작한 달 (그 전 달 기록·점수는 그대로 두기) */
    static final String CARD_SAME_MONTH_FROM = "2026-12";

    /**
     * 이미 카드로 썼지만 다음 달 이후에 나갈 돈: 카드값 달 → 금액 (12/7 후기).
     * 카드사가 다음 달에 가져가도 쓴 달의 용돈에서 빼서 생활비통장에 넣어 둠 → 다음 달에는 이미 낸 돈.
     * from 부터 day 까지 쓴 것만 (예정은 그달 말일까지)
     */
    static TreeMap<String, Long> cardAhead(LocalDate from, LocalDate day, Acc liv, List<Acc> accs, List<Tx> txs) {
        TreeMap<String, Long> out = new TreeMap<>();
        String ym = day.toString().substring(0, 7);
        if (ym.compareTo(CARD_SAME_MONTH_FROM) < 0) return out;
        LocalDate end = day.withDayOfMonth(1).plusMonths(1);
        Set<String> cards = new HashSet<>();
        for (Acc a : accs) if ("CARD".equals(a.kind()) && liv.id().equals(a.payAccount())) cards.add(a.id());
        for (Tx t : txs) {
            if (!cards.contains(t.account()) || t.kind().equals("INCOME") || t.kind().equals("ADJUST")) continue;
            if (t.billMonth() == null || t.billMonth().compareTo(ym) <= 0 || (from != null && t.date().isBefore(from))) continue;
            if (t.planned() ? !t.date().isBefore(end) : t.date().isAfter(day)) continue;
            // 그 카드값을 벌써 냈으면 생활비통장 잔고에서 이미 빠졌음
            String payId = "billtx-" + t.billMonth() + "-" + t.account();
            if (txs.stream().anyMatch(p -> payId.equals(p.id()) && !p.date().isAfter(day))) continue;
            out.merge(t.billMonth(), t.amount(), Long::sum);
        }
        return out;
    }

    static long sum(Map<String, Long> m) { return m.values().stream().mapToLong(Long::longValue).sum(); }

    /** 하루 예산은 아침 기준이라 오늘 카드로 쓴 돈은 내일부터 반영 (현금·생활비통장로 쓴 것과 같게) */
    static long cardToday(LocalDate day, Acc liv, List<Acc> accs, List<Tx> txs) {
        return sum(cardAhead(day, day, liv, accs, txs.stream().filter(t -> !t.planned()).toList()));
    }

    /** 그날 아침 기준 하루 예산. 지갑을 시작하기 전 날이면 null */
    Map<String, Object> budgetOn(LocalDate day, List<Acc> accs, List<Tx> txs, List<Map<String, Object>> cardBills) {
        return budgetOn(day, accs, txs, cardBills, fixed(), fixedPays());
    }

    Map<String, Object> budgetOn(LocalDate day, List<Acc> accs, List<Tx> txs, List<Map<String, Object>> cardBills, List<Fixed> fixed, Map<String, Map<String, Object>> pays) {
        LocalDate start = accs.stream().filter(a -> !a.kind().equals("CARD")).map(Acc::openingDate).min(Comparator.naturalOrder()).orElse(null);
        if (start == null || day.isBefore(start)) return null;
        LocalDate payday = nextPayday(day);
        long money = 0;
        Set<String> budgetAccs = new HashSet<>();
        for (Acc a : accs)
            if ((a.kind().equals("CASH") || a.kind().equals("BANK")) && a.inBudget()) { money += balance(a, txs, day); budgetAccs.add(a.id()); }
        List<Map<String, Object>> fixedDue = fixedDue(day, payday, fixed, pays, budgetAccs);
        long fixedSum = fixedDue.stream().mapToLong(x -> (long) x.get("amount")).sum();
        long billsDue = 0;
        for (Map<String, Object> bl : cardBills) {
            if (bl.get("pay_account") != null && !budgetAccs.contains(bl.get("pay_account"))) continue;   // 예산 밖 통장(생활비통장)에서 나가는 카드값
            LocalDate due = LocalDate.parse((String) bl.get("due_date"));
            boolean paidBefore = (boolean) bl.get("paid") && day.isAfter(due);
            if (!overdueGone(due, day) && due.isBefore(payday) && !paidBefore) billsDue += (long) bl.get("amount");
        }
        Set<String> cards = new HashSet<>();
        for (Acc a : accs) if (a.kind().equals("CARD")) cards.add(a.id());
        long planned = 0;
        for (Tx t : txs)
            if (t.planned() && t.kind().equals("EXPENSE") && !cards.contains(t.account()) && !t.date().isBefore(day) && t.date().isBefore(payday))
                planned += t.amount();
        // 용돈(현금)은 달 단위: 이번 달 말일까지 나눠 쓴다 (가계부의 그 달 용돈이 기준 · 12/3 후기)
        long days = Math.max(1, ChronoUnit.DAYS.between(day, day.withDayOfMonth(1).plusMonths(1)));
        // 월급날 받을 용돈(③)도 이번 달 쓸 수 있는 돈 (12/1: 급여통장 에 남길 돈까지 생각해서 쓸 수 있는 용돈)
        long pocketIn = pocketComing(day, accs, txs, cardBills, fixed, pays);
        // 생활비통장에 이번 달 다 내고 남는 돈(월급날 넣은 용돈 자투리 등)도 쓸 수 있는 돈 (12/1: 자투리 381 이 생활비통장로 가면서 용돈에서 빠졌음)
        Acc livAcc = accs.stream().filter(a -> "LIVING".equals(a.role())).findFirst().orElse(null);
        long livSpare = 0, cardShort = 0;
        if (livAcc != null) {
            long left = (long) livingNeed(day, livAcc, accs, txs, cardBills, fixed, pays).get("left") + morningFix(day, livAcc, accs, txs)
                    + cardToday(day, livAcc, accs, txs);
            livSpare = Math.max(0, left);
            // 월급(+급여통장 여유)으로 못 채우는 이번 달 카드 지출은 손에 있는 용돈에서 뺌 (용돈을 이미 뺀 뒤에 카드로 쓴 것 등)
            Acc saveAcc = accs.stream().filter(a -> "SAVE".equals(a.role())).findFirst().orElse(null);
            long used = sum(cardAhead(day.withDayOfMonth(1), day, livAcc, accs, txs)) - cardToday(day, livAcc, accs, txs);
            if (saveAcc != null && used > 0)
                cardShort = Math.min(used, Math.max(0, -salaryLeft(day, livAcc, saveAcc, accs, txs, cardBills, fixed, pays, true)));
        }
        long avail = money + pocketIn + livSpare - cardShort - billsDue - fixedSum - planned;
        Map<String, Object> o = new LinkedHashMap<>();
        o.put("day", day.toString());
        o.put("money", money);
        o.put("billsDue", billsDue);
        o.put("fixedDue", fixedSum);
        o.put("fixedList", fixedDue);
        o.put("planned", planned);
        o.put("pocketComing", pocketIn);
        o.put("livingSpare", livSpare);   // 생활비통장에 남는 돈 (쓸 수 있는 돈에 포함)
        o.put("cardShort", cardShort);    // 용돈에서 생활비통장로 채워야 하는 이번 달 카드 지출
        o.put("mainKeep", keepFor(day));   // 급여통장 에 남길 돈 (가계부 모인 돈)
        o.put("available", avail);
        o.put("nextPayday", payday.toString());
        o.put("days", days);
        long daily = Math.max(0, avail / days);
        // 월급 전 한도 (12/3 후기): 이번 달 용돈은 그대로지만, 월급이 들어오기 전에는 지금 손에 있는 돈만 쓸 수 있음.
        //  손에 있는 돈 = 현금 등 + MAIN(모자라면 빌려 쓰고 월급날 다시 채움) − 월급 전에 생활비통장에서 나갈 돈 중 생활비통장에 없는 만큼
        //  → 그 돈 ÷ 월급날까지 남은 날 이 더 작으면 그걸로. 월급날부터는 이번 달 남은 날 기준
        LocalDate payThis = ScheduleService.payday(day.getYear(), day.getMonthValue());
        Acc save = accs.stream().filter(a -> "SAVE".equals(a.role())).findFirst().orElse(null);
        if (day.isBefore(payThis) && save != null && livAcc != null) {
            long main = balance(save, txs, day);
            long livBal = balance(livAcc, txs, day.plusDays(1)) + morningFix(day, livAcc, accs, txs);
            long livOut = sumAmt(fixedOut(livAcc.id(), day, payThis, fixed, pays)) + sumAmt(billsOut(livAcc.id(), day, payThis, cardBills));
            long onHand = money + main - Math.max(0, livOut - livBal) - billsDue - fixedSum - planned;
            long capDays = Math.max(1, ChronoUnit.DAYS.between(day, payThis));
            long cap = Math.max(0, onHand / capDays);
            o.put("onHand", onHand);           // 월급날까지 손에 있는 돈
            o.put("capDays", capDays);
            if (cap < daily) { daily = cap; o.put("capped", true); }
        }
        o.put("daily", daily);
        return o;
    }

    static long spendOn(LocalDate day, List<Tx> txs) {
        long s = 0;
        for (Tx t : txs) if (!t.planned() && !t.essential() && t.kind().equals("EXPENSE") && t.date().equals(day)) s += t.amount();
        return s;
    }

    public static String grade(long spend, long daily) {
        if (spend == 0) return "🌟 안 씀";
        if (daily <= 0) return "🔴 위험";
        double r = (double) spend / daily;
        return r <= 0.5 ? "🟢 양호" : r <= 1 ? "🟡 아슬" : "🔴 위험";
    }

    /** 절약 결과 (점수용): null = 기록 전 */
    public Map<String, Object> savingOn(LocalDate day) {
        List<Acc> accs = accounts();
        List<Tx> txs = txs();
        return savingOn(day, accs, txs, cardBills(accs, txs, bills(), Today.date()));
    }

    Map<String, Object> savingOn(LocalDate day, List<Acc> accs, List<Tx> txs, List<Map<String, Object>> cb) {
        return savingOn(day, accs, txs, cb, fixed(), fixedPays());
    }

    Map<String, Object> savingOn(LocalDate day, List<Acc> accs, List<Tx> txs, List<Map<String, Object>> cb, List<Fixed> fx, Map<String, Map<String, Object>> pays) {
        Map<String, Object> bud = budgetOn(day, accs, txs, cb, fx, pays);
        if (bud == null) return null;
        long spend = spendOn(day, txs);
        long daily = (long) bud.get("daily");
        Map<String, Object> o = new LinkedHashMap<>(bud);
        o.put("spend", spend);
        // if 로 나눔: 한 줄 ?: 로 쓰면 null 이 숫자로 바뀌다 오류 → 하루 0엔인 날 쓰면 홈·지갑이 안 열렸음 (12/7 점검)
        Double ratio = null;
        if (daily > 0) ratio = (double) spend / daily;
        else if (spend == 0) ratio = 0.0;
        o.put("ratio", ratio);
        o.put("grade", grade(spend, daily));
        o.put("ok", spend == 0 || (daily > 0 && spend <= daily));
        return o;
    }

    /** 여러 날짜의 절약 결과를 한 번에 (기록 화면용) */
    public Map<LocalDate, Map<String, Object>> savingRange(LocalDate from, LocalDate to) {
        List<Acc> accs = accounts();
        List<Tx> txs = txs();
        List<Map<String, Object>> cb = cardBills(accs, txs, bills(), Today.date());
        List<Fixed> fx = fixed();
        Map<String, Map<String, Object>> pays = fixedPays();
        Map<LocalDate, Map<String, Object>> out = new LinkedHashMap<>();
        for (LocalDate d = from; !d.isAfter(to); d = d.plusDays(1)) out.put(d, savingOn(d, accs, txs, cb, fx, pays));
        return out;
    }

    /** account 에서 [from, to) 사이에 나갈 고정 지출 (엔화, 아직 안 나간 것) */
    static List<Map<String, Object>> fixedOut(String account, LocalDate from, LocalDate to, List<Fixed> fx, Map<String, Map<String, Object>> pays) {
        List<Map<String, Object>> out = new ArrayList<>();
        for (LocalDate m = from.withDayOfMonth(1); m.isBefore(to); m = m.plusMonths(1)) {
            String ym = m.toString().substring(0, 7);
            for (Fixed f : fx) {
                if (!f.on(ym) || !"OUT".equals(f.flow()) || !"JPY".equals(f.currency()) || !account.equals(f.account())) continue;
                LocalDate due = fixedDue(ym, f.payDay());
                // 날짜가 지났어도 이번 달에 아직 체크 안 했으면 계속 셈 (체크해야 기록이 생겨 잔고가 줄어듦 · 12/3 점검: 안 세면 용돈이 그만큼 크게 잡힘)
                boolean overdue = due.isBefore(from) && m.equals(from.withDayOfMonth(1));
                if ((due.isBefore(from) && !overdue) || !due.isBefore(to)) continue;
                Map<String, Object> p = pays.get(ym + ":" + f.id());
                if (p != null && b(p.get("paid"))) continue;
                long amt = p != null ? l(p.get("amount")) : f.amount();
                if (amt > 0) out.add(Map.of("name", f.name(), "amount", amt, "due", due.toString()));
            }
        }
        return out;
    }

    /** account 에서 [from, to) 사이에 나갈 카드값 (아직 안 낸 것) */
    static List<Map<String, Object>> billsOut(String account, LocalDate from, LocalDate to, List<Map<String, Object>> cb) {
        List<Map<String, Object>> out = new ArrayList<>();
        for (Map<String, Object> bl : cb) {
            LocalDate due = LocalDate.parse((String) bl.get("due_date"));
            // 날짜가 지났어도 이번 달 것인데 아직 '냈어요' 안 했으면 계속 셈 (12/3 점검: 12/31 에 29일 카드값이 빠져 하루 금액이 크게 튐)
            if ((boolean) bl.get("paid") || !account.equals(bl.get("pay_account")) || overdueGone(due, from) || !due.isBefore(to)) continue;
            out.add(Map.of("name", "💳 " + bl.get("bill_month").toString().substring(5) + "월 카드값", "amount", bl.get("amount"), "due", bl.get("due_date"),
                    "reserved", bl.get("reserved")));
        }
        return out;
    }

    /** 날짜가 지나서 셀 필요 없는 것: from 보다 이전이고 지난달 이전 것 (이번 달 것은 체크 전까지 계속 셈) */
    static boolean overdueGone(LocalDate due, LocalDate from) { return due.isBefore(from) && due.isBefore(from.withDayOfMonth(1)); }

    static long sumAmt(List<Map<String, Object>> l) { return l.stream().mapToLong(x -> ((Number) x.get("amount")).longValue()).sum(); }

    /**
     * 생활비통장(생활비 통장)에 있어야 하는 돈 = 이번 달 남은 카드값 + 고정 지출 (아직 안 나간 것) + 이미 카드로 쓴 다음 카드값.
     * 넣을 돈 = 있어야 하는 돈 − 지금 잔고 (모자랄 때만). 예전 '돈 계획 ①②③'은 12/1 에 없앰 (계산이 복잡해서)
     */
    Map<String, Object> livingNeed(LocalDate day, Acc liv, List<Acc> accs, List<Tx> txs, List<Map<String, Object>> cb, List<Fixed> fx, Map<String, Map<String, Object>> pays) {
        LocalDate end = day.withDayOfMonth(1).plusMonths(1);
        List<Map<String, Object>> items = new ArrayList<>(billsOut(liv.id(), day, end, cb));
        items.addAll(fixedOut(liv.id(), day, end, fx, pays));
        // 카드로 나가는 고정 지출(AI 구독 등): 이번 달 것은 다음 달 카드값으로 나가니 이번 달에 생활비통장에 미리 넣어 둠
        //  (11월에 카드값용으로 묶어 둔 것과 같은 방식 · 12/1 후기). 체크와 상관없이 그 달 내내 넣어 둠
        Set<String> cards = new HashSet<>();
        for (Acc a : accs) if ("CARD".equals(a.kind()) && liv.id().equals(a.payAccount())) cards.add(a.id());
        String ym = day.toString().substring(0, 7);
        for (Fixed f : fx) {
            if (!f.on(ym) || !"OUT".equals(f.flow()) || !"JPY".equals(f.currency()) || !cards.contains(f.account())) continue;
            Map<String, Object> p = pays.get(ym + ":" + f.id());
            long amt = p != null && p.get("amount") != null ? l(p.get("amount")) : f.amount();
            if (amt > 0) items.add(Map.of("name", "💳 " + f.name() + " (다음 카드값용)", "amount", amt, "due", fixedDue(ym, f.payDay()).toString()));
        }
        // 카드로 이미 쓴 돈은 다음 달에 나가도 쓴 달에 넣어 둠 (12/7 후기)
        cardAhead(null, day, liv, accs, txs).forEach((m, amt) -> {
            Integer pd = accs.stream().filter(a -> "CARD".equals(a.kind()) && liv.id().equals(a.payAccount())).findFirst().map(Acc::payDay).orElse(null);
            items.add(Map.of("name", "💳 " + Integer.parseInt(m.substring(5)) + "월 카드값 (미리 넣기)", "amount", amt, "due", dueDate(m, pd).toString()));
        });
        items.sort(Comparator.comparing(x -> (String) x.get("due")));
        long need = sumAmt(items), bal = balance(liv, txs, day.plusDays(1));
        Map<String, Object> o = new LinkedHashMap<>();
        o.put("id", liv.id());
        o.put("name", liv.name());
        o.put("month", day.toString().substring(0, 7));
        o.put("balance", bal);
        o.put("items", items);
        o.put("need", need);
        o.put("left", bal - need);
        o.put("deposit", Math.max(0, need - bal));
        // 월급 전에 생활비통장에서 나갈 돈이 모자라면: 그만큼만 급여통장 에서 빌려 넣고 월급날 다시 채움 (12/3 후기 · 1월 9~13일 고정 지출)
        LocalDate payThis = ScheduleService.payday(day.getYear(), day.getMonthValue());
        if (day.isBefore(payThis)) {
            long pre = items.stream().filter(x -> ((String) x.get("due")).compareTo(payThis.toString()) < 0).mapToLong(x -> ((Number) x.get("amount")).longValue()).sum();
            o.put("beforePayday", Math.max(0, pre - bal));
            // 월급 전까지 생활비통장에서 써도 되는 돈 (글로만 보여 줌 — 하루 용돈엔 안 넣음 · 쓰면 월급날 넣을 돈이 늘어 용돈이 그만큼 줄어듦 · 12/4 후기)
            o.put("spareBeforePayday", Math.max(0, bal - pre));
        }
        return o;
    }

    public Map<String, Object> summary() {
        LocalDate today = Today.date();
        List<Acc> accs = accounts();
        List<Tx> txs = txs();
        List<Map<String, Object>> cb = cardBills(accs, txs, bills(), today);
        Map<String, String> names = new HashMap<>();
        for (Acc a : accs) names.put(a.id(), a.name());

        List<Map<String, Object>> accounts = new ArrayList<>();
        long cash = 0, bank = 0, env = 0;
        String thisMonth = today.toString().substring(0, 7);
        for (Acc a : accs) {
            long bal = balance(a, txs, today.plusDays(1));
            // 따로 빼 둔 돈(여행용 등)은 다 쓰고 이번 달에 움직임이 없으면 안 보여 줌 (11월 여행용 → 12월엔 없음)
            if (a.kind().equals("ENVELOPE") && bal == 0 && txs.stream().noneMatch(t ->
                    (a.id().equals(t.account()) || a.id().equals(t.to())) && t.date().toString().startsWith(thisMonth))) continue;
            Map<String, Object> o = new LinkedHashMap<>();
            o.put("id", a.id());
            o.put("name", a.name());
            o.put("kind", a.kind());
            o.put("role", a.role());
            o.put("in_budget", a.inBudget());
            o.put("balance", a.kind().equals("CARD") ? null : bal);
            o.put("opening_balance", a.opening());
            o.put("opening_date", a.openingDate().toString());
            o.put("pay_day", a.payDay());
            o.put("pay_account", a.payAccount());
            o.put("sort", a.sort());
            o.put("memo", a.memo());
            accounts.add(o);
            switch (a.kind()) { case "CASH" -> cash += bal; case "BANK" -> bank += bal; case "ENVELOPE" -> env += bal; default -> {} }
        }
        List<Map<String, Object>> list = new ArrayList<>();
        // 최근 13달은 전부 (12/7 점검: 300건까지만 보내면 몇 달 뒤 지난달 지출·합계가 말없이 잘림)
        LocalDate since = today.withDayOfMonth(1).minusMonths(12);
        for (int i = txs.size() - 1; i >= 0; i--) {
            Tx t = txs.get(i);
            if (t.date().isBefore(since) && list.size() >= 300) break;
            Map<String, Object> o = new LinkedHashMap<>();
            o.put("id", t.id());
            o.put("tx_date", t.date().toString());
            o.put("kind", t.kind());
            o.put("account_id", t.account());
            o.put("account", names.getOrDefault(t.account(), t.account()));
            o.put("to_account", t.to());
            o.put("to", t.to() == null ? null : names.getOrDefault(t.to(), t.to()));
            o.put("amount", t.amount());
            o.put("place", t.place());
            o.put("item", t.item());
            o.put("category", t.category());
            o.put("essential", t.essential());
            o.put("planned", t.planned());
            o.put("bill_month", t.billMonth());
            o.put("memo", t.memo());
            list.add(o);
        }
        // 이번 달 분류별 지출
        String ym = today.toString().substring(0, 7);
        Map<String, Long> byCat = new TreeMap<>();
        long monthSpend = 0;
        for (Tx t : txs)
            if (!t.planned() && t.kind().equals("EXPENSE") && t.date().toString().startsWith(ym)) {
                byCat.merge(t.category() == null || t.category().isBlank() ? "기타" : t.category(), t.amount(), Long::sum);
                monthSpend += t.amount();
            }

        List<Fixed> fx = fixed();
        Map<String, Map<String, Object>> pays = fixedPays();
        Map<String, Object> budget = savingOn(today, accs, txs, cb, fx, pays);
        // '이번 달 남은 돈'은 지금 잔고 기준 (하루 예산은 아침 기준이라 오늘 뽑은 현금·꼭 필요한 지출이 빠져 있었음 · 12/1 후기)
        if (budget != null) {
            LocalDate tm = today.plusDays(1);
            Map<String, Object> nb = tm.getMonthValue() == today.getMonthValue() ? budgetOn(tm, accs, txs, cb, fx, pays) : null;
            budget.put("monthLeft", nb != null ? (long) nb.get("available") : (long) budget.get("available") - (long) budget.get("spend"));
            // 지난달에 남은 용돈(현금): 따로 할 것 없이 현금 잔고로 이번 달에 그대로 넘어옴 → 얼마 넘어왔는지만 보여 줌
            long carry = 0;
            for (Acc a : accs) if ("POCKET".equals(a.role())) carry += balance(a, txs, today.withDayOfMonth(1));
            budget.put("carryIn", carry);
            // 월급날 나누기 (12/1 후기: 급여통장 는 딱 남길 돈만): 용돈은 천 엔 단위로 현금으로 빼고 (12/14 후기: 만 엔 → 천 엔,
            // 생활비통장 자투리는 천 엔 아래만), 자투리는 생활비통장에 같이 넣어 용돈으로 씀 → 급여통장 에는 남길 돈(모인 돈)만 남음
            long raw = pocketRaw(today, accs, txs, cb, fx, pays, false);
            long pc = Math.max(0, raw);
            budget.put("pocketCash", Math.floorDiv(pc, POCKET_UNIT) * POCKET_UNIT);
            budget.put("pocketToLiving", pc - Math.floorDiv(pc, POCKET_UNIT) * POCKET_UNIT);
            // 이번 월급으로 생활비통장·급여통장 를 다 못 채우면: 저금에서 써야 하는 돈 (카드값이 큰 달 등)
            budget.put("saveShort", Math.max(0, -raw));
        }

        // 이번 달 고정 지출: 나갔나 안 나갔나
        List<Map<String, Object>> fixedList = new ArrayList<>();
        for (Fixed f : fx) {
            if (!f.on(ym)) continue;   // 아직 시작 안 한 항목 (예: 내년 1월부터)
            Map<String, Object> p = pays.get(ym + ":" + f.id());
            Map<String, Object> o = new LinkedHashMap<>();
            o.put("id", f.id());
            o.put("name", f.name());
            o.put("flow", f.flow());
            o.put("currency", f.currency());
            o.put("pay_day", f.payDay());
            o.put("account_id", f.account());
            o.put("account", f.account() == null ? null : names.get(f.account()));
            o.put("category", f.category());
            o.put("sort", f.sort());
            o.put("memo", f.memo());
            o.put("base_amount", f.amount());
            o.put("amount", p != null ? l(p.get("amount")) : f.amount());
            o.put("estimated", p == null);   // 이번 달 아직 체크·입력 안 함 → 금액은 기본(예상) 금액
            o.put("paid", p != null && b(p.get("paid")));
            o.put("paid_date", p == null ? null : p.get("paid_date"));
            o.put("pay_id", ym + ":" + f.id());
            fixedList.add(o);
        }

        // 계좌 역할별 보기
        List<Map<String, Object>> save = new ArrayList<>(), living = new ArrayList<>();
        Map<String, Object> need = null, nextNeed = null;
        for (Map<String, Object> a : accounts) {
            if ("SAVE".equals(a.get("role"))) {
                long bal = (long) a.get("balance");
                save.add(Map.of("id", a.get("id"), "name", a.get("name"), "balance", bal, "rounded", bal % 10000 == 0, "remainder", Math.floorMod(bal, 10000L)));
            }
            if ("LIVING".equals(a.get("role")) && budget != null) {
                String id = (String) a.get("id");
                long bal = (long) a.get("balance");
                // 이번 주·다음 월급날 전에 이 통장에서 나갈 돈 (목록용)
                LocalDate payday = LocalDate.parse((String) budget.get("nextPayday"));
                List<Map<String, Object>> up = new ArrayList<>();
                for (Map<String, Object> bl : cb) {
                    LocalDate due = LocalDate.parse((String) bl.get("due_date"));
                    if (!(boolean) bl.get("paid") && id.equals(bl.get("pay_account")) && !overdueGone(due, today) && due.isBefore(payday))
                        up.add(Map.of("name", "💳 " + bl.get("bill_month").toString().substring(5) + "월 카드값", "amount", bl.get("amount"), "due", bl.get("due_date")));
                }
                for (Map<String, Object> x : fixedOut(id, today, payday, fx, pays)) up.add(x);
                up.sort(Comparator.comparing(x -> (String) x.get("due")));
                long sum = up.stream().mapToLong(x -> ((Number) x.get("amount")).longValue()).sum();
                Acc livAcc = accs.stream().filter(x -> x.id().equals(id)).findFirst().orElseThrow();
                need = livingNeed(today, livAcc, accs, txs, cb, fx, pays);
                nextNeed = livingNeed(today.withDayOfMonth(1).plusMonths(1), livAcc, accs, txs, cb, fx, pays);
                Map<String, Object> lv = new LinkedHashMap<>();
                lv.put("id", id); lv.put("name", a.get("name")); lv.put("balance", bal); lv.put("upcoming", up); lv.put("upcomingSum", sum);
                // 이번 달 남은 카드값·고정 지출을 다 내고 남는 돈 (모자라면 −)
                lv.put("free", need.get("left"));
                lv.put("nextPayday", budget.get("nextPayday"));
                living.add(lv);
            }
        }

        // 이번 주 (월~일)
        Map<String, Object> week = null;
        if (budget != null) {
            LocalDate mon = today.with(java.time.temporal.TemporalAdjusters.previousOrSame(java.time.DayOfWeek.MONDAY));
            List<Map<String, Object>> wd = new ArrayList<>();
            long wsum = 0;
            for (int i = 0; i < 7; i++) {
                LocalDate d = mon.plusDays(i);
                long sp = d.isAfter(today) ? 0 : spendOn(d, txs);
                wsum += sp;
                wd.add(Map.of("date", d.toString(), "dow", "월화수목금토일".substring(i, i + 1), "spend", sp, "future", d.isAfter(today), "today", d.equals(today)));
            }
            // 이번 주 쓸 돈 = 이번 주 지난날 쓴 돈 + 오늘부터 일요일까지 하루 금액 (12/3: 하루 × 7 − 쓴 돈 이면
            //  지난날 쓴 돈이 하루 금액(아침 잔고로 다시 나눔)에도 이미 빠져 있어서 두 번 빠지고 − 가 됐음)
            //  월급 전 한도 중이면 월급날부터는 이번 달 기준 하루 금액으로 (15일에 이번 주가 갑자기 늘지 않게)
            long daily = (long) budget.get("daily");
            long monthDaily = Math.max(0, (long) budget.get("available") / Math.max(1, (long) budget.get("days")));
            LocalDate payThis = ScheduleService.payday(today.getYear(), today.getMonthValue());
            boolean capped = Boolean.TRUE.equals(budget.get("capped"));
            // 다음 달로 넘어가는 날은 다음 달 1일 기준 하루 금액으로 (12/31 에 이번 달 남은 돈이 다음 달 날까지 곱해지던 것)
            LocalDate nextFirst = today.withDayOfMonth(1).plusMonths(1);
            Long nextDaily = null;
            long wbudget = 0;
            for (int i = 0; i < 7; i++) {
                LocalDate d = mon.plusDays(i);
                if (d.isBefore(today)) wbudget += spendOn(d, txs);
                else if (!d.isBefore(nextFirst)) {
                    if (nextDaily == null) { Map<String, Object> nb = budgetOn(nextFirst, accs, txs, cb, fx, pays); nextDaily = nb == null ? daily : (long) nb.get("daily"); }
                    wbudget += nextDaily;
                }
                else wbudget += capped && !d.isBefore(payThis) ? monthDaily : daily;
            }
            week = new LinkedHashMap<>();
            week.put("start", mon.toString());
            week.put("spend", wsum);
            week.put("budget", wbudget);
            week.put("days", wd);
        }

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("today", today.toString());
        out.put("accounts", accounts);
        out.put("fixed", fixedList);
        out.put("save", save);
        out.put("living", living);
        out.put("livingNeed", need);   // 생활비통장에 있어야 하는 돈 (이번 달 카드값 + 고정 지출)
        out.put("nextNeed", nextNeed);   // 다음 달 미리 보기: 나갈 돈 목록 (12/1: 이번달 화면에서 다음 달로 넘기기)
        // 다음 달 고정 수입 (월급·수당 — 시작/끝 달 반영, 금액은 기본 금액)
        String nym = today.withDayOfMonth(1).plusMonths(1).toString().substring(0, 7);
        List<Map<String, Object>> nextIn = new ArrayList<>();
        for (Fixed f : fx)
            if (f.on(nym) && "IN".equals(f.flow()) && f.amount() > 0)
                nextIn.add(Map.of("name", f.name(), "amount", f.amount(), "currency", f.currency()));
        out.put("nextIncome", nextIn);
        out.put("week", week);
        out.put("cash", cash);
        out.put("bank", bank);
        out.put("envelope", env);
        out.put("bills", cb);
        out.put("budget", budget);
        out.put("txs", list);
        out.put("monthSpend", monthSpend);
        out.put("byCategory", byCat);
        // 지출 분류·장소 버튼 순서: 최근 60일 많이 쓴 것부터 (같으면 기본 순서)
        out.put("catOrder", byUse(CATS, txs, today, Tx::category));
        out.put("placeOrder", byUse(PLACES, txs, today, Tx::place));
        return out;
    }

    /** 기본 분류·자주 가는 곳 (폰·웹 버튼). 순서는 byUse 로 바뀜 */
    public static final List<String> CATS = List.of("식비", "카페·간식", "생활", "교통", "쇼핑", "술·담배", "데이트·선물", "취미", "병원", "기타");
    public static final List<String> PLACES = List.of("편의점", "돈키호테", "드럭스토어", "교무수퍼", "다이소", "슈퍼", "온라인");

    /** 최근 60일 지출에서 많이 쓴 순서. 기본 목록은 다 남기고(안 쓴 건 기본 순서대로 뒤에), 기본에 없는 건 붙이지 않음 */
    static List<String> byUse(List<String> base, List<Tx> txs, LocalDate today, java.util.function.Function<Tx, String> key) {
        Map<String, Integer> n = new HashMap<>();
        LocalDate from = today.minusDays(60);
        for (Tx t : txs)
            if (!t.planned() && "EXPENSE".equals(t.kind()) && !t.date().isBefore(from) && !t.date().isAfter(today) && key.apply(t) != null)
                n.merge(key.apply(t), 1, Integer::sum);
        // 기본 목록에 없는 가게·분류도 1년 안에 쓴 적 있으면 붙임 (폰·웹에서 '＋'로 직접 넣은 것 · 12/2)
        Map<String, Integer> extra = new HashMap<>();
        for (Tx t : txs) {
            String k = key.apply(t);
            // 자동 기록(고정 지출 fxtx-·카드값 billtx-·옛 가져오기 tx-)의 분류는 빼고, 직접 적은 지출만
            if (t.id() != null && (t.id().startsWith("fxtx-") || t.id().startsWith("billtx-") || t.id().startsWith("tx-"))) continue;
            if (k != null && !k.isBlank() && !base.contains(k) && !t.planned() && "EXPENSE".equals(t.kind())
                    && !t.date().isBefore(today.minusDays(365)) && !t.date().isAfter(today)) extra.merge(k, 1, Integer::sum);
        }
        List<String> out = new ArrayList<>(base);
        extra.keySet().stream().sorted().forEach(out::add);
        out.sort(Comparator.comparingInt((String c) -> -n.getOrDefault(c, 0)).thenComparingInt(c -> base.contains(c) ? base.indexOf(c) : base.size()));
        return out;
    }
}
