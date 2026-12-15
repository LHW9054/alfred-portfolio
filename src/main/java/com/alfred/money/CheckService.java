package com.alfred.money;

import com.alfred.common.Today;
import com.alfred.money.WalletService.Acc;
import com.alfred.money.WalletService.Bill;
import com.alfred.money.WalletService.Fixed;
import com.alfred.money.WalletService.Tx;
import com.alfred.sync.Rows;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.util.*;
import org.springframework.stereotype.Service;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 데이터 점검 (12/9 후기: 딸깍 하면 이상 없는지 · 잘 입력됐는지). 알려 주기만 하고 기록은 고치지 않는다.
 * 실제 통장은 볼 수 없으므로 앱 잔고를 같이 보내 눈으로 견주게 한다.
 */
@Service
public class CheckService {
    /** 점검 한 줄: 괜찮으면 details 가 비어 있다 */
    public record Item(String title, List<String> details) {
        public boolean isOk() { return details.isEmpty(); }
    }

    private final Rows rows;
    private final WalletService wallet;
    private final MoneyService money;

    public CheckService(Rows rows, WalletService wallet, MoneyService money) { this.rows = rows; this.wallet = wallet; this.money = money; }

    @RestController
    static class Api {
        private final CheckService check;
        Api(CheckService check) { this.check = check; }
        @GetMapping("/api/check") public Map<String, Object> run() { return check.run(Today.date()); }
    }

    public Map<String, Object> run(LocalDate today) {
        List<Acc> accs = wallet.accounts();
        List<Tx> txs = wallet.txs();
        List<Bill> bills = wallet.bills();
        List<Fixed> fixed = wallet.fixed();
        var pays = wallet.fixedPays();
        // 화면에 나오는 잔고와 같은 계산
        Map<String, Long> shown = new LinkedHashMap<>();
        for (Acc a : accs) if (!a.kind().equals("CARD")) shown.put(a.id(), WalletService.balance(a, txs, today.plusDays(1)));

        List<Item> items = new ArrayList<>();
        items.add(new Item("잔고 합계", balances(accs, shown, summed(today))));
        List<String> twice = doubles(today, accs, txs);
        items.add(new Item(twice.isEmpty() ? "두 번 적은 지출 없음" : "두 번 적은 지출", twice));
        items.add(new Item("고정 수입·지출", fixedPays(today, accs, txs, fixed, pays)));
        items.add(new Item("카드값", cards(today, accs, txs, bills)));
        items.add(new Item("기록 내용", records(today, accs, txs)));
        items.add(new Item("가계부·종합표", ledgers()));
        items.add(new Item("몸무게", weights(rows.list("SELECT record_date, kg FROM body_weight WHERE deleted = 0 ORDER BY record_date"), today)));
        return Map.of("ok", items.stream().allMatch(Item::isOk), "items", items,
                "balances", accs.stream().filter(a -> a.kind().equals("CASH") || a.kind().equals("BANK"))
                        .map(a -> Map.of("name", a.name(), "balance", shown.get(a.id()))).toList());
    }

    static String yen(long v) { return (v < 0 ? "−" : "") + String.format("¥%,d", Math.abs(v)); }
    static String md(LocalDate d) { return d.getMonthValue() + "/" + d.getDayOfMonth(); }
    static String text(String s) { return s == null ? "" : s.trim(); }
    static String name(Tx t) {
        for (String s : new String[] {t.item(), t.place(), t.category()}) if (!text(s).isEmpty()) return text(s);
        return "기록";
    }
    static Map<String, Acc> byId(List<Acc> accs) {
        Map<String, Acc> m = new HashMap<>();
        for (Acc a : accs) m.put(a.id(), a);
        return m;
    }

    /** 앱 계산과 따로, DB 에서 바로 더한 잔고 */
    private Map<String, Long> summed(LocalDate today) {
        Map<String, Long> m = new HashMap<>();
        for (Map<String, Object> r : rows.list("""
                SELECT a.id, a.opening_balance + COALESCE((SELECT SUM(
                         CASE WHEN t.account_id = a.id THEN CASE WHEN t.kind IN ('INCOME', 'ADJUST') THEN t.amount ELSE -t.amount END ELSE 0 END
                       + CASE WHEN t.kind = 'TRANSFER' AND t.to_account = a.id THEN t.amount ELSE 0 END)
                       FROM money_tx t WHERE t.deleted = 0 AND t.planned = 0 AND t.tx_date >= a.opening_date AND t.tx_date <= ?), 0) AS total
                FROM money_account a WHERE a.deleted = 0 AND a.opening_date <= ?""", today.toString(), today.toString()))
            m.put((String) r.get("id"), Math.round(((Number) r.get("total")).doubleValue()));
        return m;
    }

    static List<String> balances(List<Acc> accs, Map<String, Long> shown, Map<String, Long> summed) {
        List<String> out = new ArrayList<>();
        for (Acc a : accs) {
            Long v = shown.get(a.id());
            if (v == null) continue;
            long s = summed.getOrDefault(a.id(), 0L);
            if (v != s) out.add(a.name() + " 잔고 " + yen(v) + " · 기록 합계 " + yen(s) + ": 서로 달라요");
            if (v < 0) out.add(a.name() + " 잔고 " + yen(v) + ": 마이너스예요. 잔고 맞추기를 해 주세요");
        }
        return out;
    }

    /**
     * 같은 날 · 같은 곳에서 나간 같은 금액 · 같은 분류. 무엇을·어디서가 서로 다르게 적혀 있으면 다른 지출로 본다
     * (한쪽이 비어 있으면 폰으로 적고 영수증으로 또 적은 것일 수 있어 알려 줌). 이번 달과 지난 7일만
     */
    static List<String> doubles(LocalDate today, List<Acc> accs, List<Tx> txs) {
        LocalDate week = today.minusDays(7), first = today.withDayOfMonth(1), from = week.isBefore(first) ? week : first;
        Map<String, Acc> acc = byId(accs);
        Map<String, List<Tx>> groups = new LinkedHashMap<>();
        for (Tx t : txs)
            if (t.kind().equals("EXPENSE") && !t.planned() && !t.date().isBefore(from))
                groups.computeIfAbsent(t.date() + "|" + t.account() + "|" + t.amount() + "|" + text(t.category()), k -> new ArrayList<>()).add(t);
        List<String> out = new ArrayList<>();
        for (List<Tx> g : groups.values()) {
            Set<Integer> same = new TreeSet<>();
            for (int i = 0; i < g.size(); i++)
                for (int j = i + 1; j < g.size(); j++)
                    if (alike(g.get(i).item(), g.get(j).item()) && alike(g.get(i).place(), g.get(j).place())) { same.add(i); same.add(j); }
            if (same.isEmpty()) continue;
            Tx t = same.stream().map(g::get).max(Comparator.comparingInt(x -> text(x.item()).length())).orElseThrow();
            Acc a = acc.get(t.account());
            out.add(md(t.date()) + " " + name(t) + " " + yen(t.amount()) + (a == null ? "" : " (" + a.name() + ")") + ": " + same.size() + "번 있어요. 따로 산 게 맞으면 그대로 두세요");
        }
        return out;
    }

    static boolean alike(String a, String b) { return text(a).isEmpty() || text(b).isEmpty() || text(a).equals(text(b)); }

    /** 나가는 날이 주말이면 다음 평일에 나감 */
    static LocalDate weekday(LocalDate d) {
        while (d.getDayOfWeek() == DayOfWeek.SATURDAY || d.getDayOfWeek() == DayOfWeek.SUNDAY) d = d.plusDays(1);
        return d;
    }

    /** 날짜가 지났는데 체크 안 한 것 · 체크와 기록이 어긋난 것 (이번 달 · 지난달) */
    static List<String> fixedPays(LocalDate today, List<Acc> accs, List<Tx> txs, List<Fixed> fixed, Map<String, Map<String, Object>> pays) {
        List<String> out = new ArrayList<>();
        Map<String, Acc> acc = byId(accs);
        Map<String, Tx> tx = new HashMap<>();
        for (Tx t : txs) tx.put(t.id(), t);
        for (int back = 1; back >= 0; back--) {
            LocalDate first = today.withDayOfMonth(1).minusMonths(back);
            String ym = first.toString().substring(0, 7), m = first.getMonthValue() + "월 ";
            for (Fixed f : fixed) {
                Map<String, Object> p = pays.get(ym + ":" + f.id());
                boolean paid = p != null && WalletService.b(p.get("paid"));
                long amount = p != null ? WalletService.l(p.get("amount")) : f.amount();
                // 지난달은 그 달 줄이 있을 때만 (항목을 나중에 만들었거나 나눈 경우)
                if (!paid && f.payDay() != null && amount > 0 && f.on(ym) && (back == 0 || p != null)) {
                    LocalDate due = weekday(WalletService.fixedDue(ym, f.payDay()));
                    if (due.isBefore(today)) out.add(m + f.name() + " " + (f.currency().equals("KRW") ? String.format("₩%,d", amount) : yen(amount))
                            + " (" + md(due) + "): 아직 체크되지 않았어요");
                }
                Acc a = f.account() == null ? null : acc.get(f.account());
                Tx t = tx.get("fxtx-" + ym + "-" + f.id());
                if (!paid && t != null) out.add(m + f.name() + ": 체크가 안 됐는데 " + yen(t.amount()) + " 기록이 있어요");
                if (!paid || a == null || a.kind().equals("CARD") || !f.currency().equals("JPY") || amount <= 0) continue;
                LocalDate on = WalletService.d(p.get("paid_date"));
                if (t != null && t.amount() != amount) out.add(m + f.name() + ": 체크한 금액 " + yen(amount) + " · 기록 " + yen(t.amount()) + ", 서로 달라요");
                // 지갑을 시작하기 전에 낸 것은 시작 잔고에 이미 들어 있음
                if (t == null && on != null && !on.isBefore(a.openingDate())) out.add(m + f.name() + ": 체크했는데 " + a.name() + " 기록이 없어요. 체크를 풀었다 다시 눌러 주세요");
            }
        }
        return out;
    }

    static List<String> cards(LocalDate today, List<Acc> accs, List<Tx> txs, List<Bill> bills) {
        List<String> out = new ArrayList<>();
        for (Acc a : accs) {
            if (!a.kind().equals("CARD")) continue;
            Map<String, Long> used = new TreeMap<>();
            for (Tx t : txs) {
                if (!a.id().equals(t.account()) || t.planned() || t.kind().equals("INCOME") || t.kind().equals("ADJUST")) continue;
                if (text(t.billMonth()).isEmpty()) out.add(md(t.date()) + " " + name(t) + " " + yen(t.amount()) + ": 몇 월 카드값인지 없어서 카드값에 안 들어가요");
                else used.merge(t.billMonth(), t.amount(), Long::sum);
            }
            Set<String> months = new TreeSet<>(used.keySet());
            for (Bill b : bills) if (b.account().equals(a.id())) months.add(b.month());
            for (String ym : months) {
                Bill b = bills.stream().filter(x -> x.account().equals(a.id()) && x.month().equals(ym)).findFirst().orElse(null);
                String m = Integer.parseInt(ym.substring(5)) + "월 카드값 ";
                long sum = used.getOrDefault(ym, 0L), amount = b == null ? sum : b.amount();
                LocalDate due = weekday(b == null ? WalletService.dueDate(ym, a.payDay()) : b.due());
                if (b != null && b.paid()) {
                    if (b.due().isBefore(today.minusMonths(2))) continue;   // 오래된 것은 다시 안 봄
                    boolean moved = txs.stream().anyMatch(t -> t.kind().equals("TRANSFER") && !t.planned() && a.id().equals(t.to()) && t.amount() == b.amount()
                            && !t.date().isBefore(b.due().withDayOfMonth(1).minusMonths(1)));
                    if (!moved && b.amount() > 0) out.add(m + yen(amount) + ": 냈다고 체크했는데 통장에서 나간 기록이 없어요");
                    continue;
                }
                if (due.isBefore(today) && amount > 0) out.add(m + yen(amount) + " (" + md(due) + "): 아직 체크되지 않았어요");
                if (b != null && b.amount() != sum) out.add(m + "명세서 " + yen(b.amount()) + " · 적은 카드 지출 " + yen(sum) + ": " + yen(Math.abs(b.amount() - sum)) + " 달라요");
            }
        }
        return out;
    }

    static List<String> records(LocalDate today, List<Acc> accs, List<Tx> txs) {
        List<String> out = new ArrayList<>();
        Map<String, Acc> acc = byId(accs);
        for (Tx t : txs) {
            String who = md(t.date()) + " " + name(t) + " " + yen(t.amount());
            if (!acc.containsKey(t.account()) || (t.kind().equals("TRANSFER") && !acc.containsKey(text(t.to())))) out.add(who + ": 어느 통장인지 찾을 수 없어요");
            if (t.amount() <= 0 && !t.kind().equals("ADJUST")) out.add(who + ": 금액이 이상해요");
            if (!t.planned() && t.date().isAfter(today)) out.add(who + ": 아직 안 온 날짜예요");
            if (t.planned() && t.date().isBefore(today)) out.add(who + ": 예정 날짜가 지났어요. 썼으면 기록으로 바꿔 주세요");
        }
        return out;
    }

    /** 모든 해의 가계부가 열리는지, 달마다 더한 수입이 종합표와 같은지 */
    private List<String> ledgers() {
        List<String> out = new ArrayList<>();
        for (int y : money.years()) {
            try {
                long months, total;
                if (money.isForm2026(y)) {
                    Ledger26.Year l = money.year26(y);
                    months = l.rows().stream().filter(r -> r.tbl().equals("INCOME")).mapToLong(Ledger26.Row::amount).sum();
                    total = l.totals().stream().filter(r -> r.key().equals("INCOME")).mapToLong(Ledger26.TableRow::total).sum();
                } else {
                    Ledger.Year l = money.year(y);
                    months = l.months().stream().flatMap(m -> m.income().stream()).mapToLong(Ledger.IncomeRow::amount).sum();
                    total = l.overview().glance().totalIncome();
                }
                if (months != total) out.add(y + "년 수입: 달마다 더하면 " + yen(months) + ", 종합표는 " + yen(total) + " 이에요");
            } catch (RuntimeException e) {
                out.add(y + "년 가계부를 열지 못했어요");
            }
        }
        return out;
    }

    /** 최근 30일에 3일 안에 5kg 이상 바뀌었으면 잘못 누른 것일 수 있음 */
    static List<String> weights(List<Map<String, Object>> w, LocalDate today) {
        List<String> out = new ArrayList<>();
        for (int i = 1; i < w.size(); i++) {
            LocalDate a = WalletService.d(w.get(i - 1).get("record_date")), b = WalletService.d(w.get(i).get("record_date"));
            double x = ((Number) w.get(i - 1).get("kg")).doubleValue(), y = ((Number) w.get(i).get("kg")).doubleValue();
            if (!b.isBefore(today.minusDays(30)) && !b.isAfter(a.plusDays(3)) && Math.abs(y - x) >= 5)
                out.add(md(a) + " " + x + "kg → " + md(b) + " " + y + "kg: 많이 달라요");
        }
        return out;
    }
}
