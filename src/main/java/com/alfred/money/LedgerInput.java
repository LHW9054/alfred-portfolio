package com.alfred.money;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 계산에 필요한 '입력값'만 모은 것. DB 에 저장되는 것도 이것뿐이다.
 *
 * carryAmount 키 (연초 이월값, 명세 4.7):
 *   - 저축 항목 코드 (JS_*, KS_*)  → 전년 말 모인돈
 *   - PREV_분류키 (PREV_FX ...)    → 전년 12월 지출 분류 총액 (1월 전달대비 기준)
 * carryPct 키:
 *   - PCT_분류키 (PCT_INVEST ...)  → 1월 전달대비퍼센트를 고정값으로 (Numbers 에 고정 입력된 칸)
 *   - GROWTH_분류키 (GROWTH_CASH)  → 1월 엔화 이달성장률 고정값
 */
public class LedgerInput {
    public int year;
    public int baseMonth = 1;
    public long tightThreshold = 20000;
    /** month(1~12) → code → amount */
    public final Map<Integer, Map<String, Long>> amounts = new HashMap<>();
    public final Map<Integer, Map<String, String>> labels = new HashMap<>();
    public final Map<String, Long> carryAmount = new HashMap<>();
    public final Map<String, Double> carryPct = new HashMap<>();
    /** CASH, STOCK, GOLD, Q1..Q4 */
    public final Map<String, Long> goals = new HashMap<>();
    /** 사용자가 더한 항목 (수입·지출, money_item) — 양식 항목 뒤 같은 분류 안에 붙음 (12/1: 2027 양식도 줄 추가) */
    public final List<MoneyTemplate.Item> extra = new ArrayList<>();

    /** 양식 항목 + 사용자 항목 (같은 분류끼리 모아서, 양식 순서대로) */
    public List<MoneyTemplate.Item> items(String section) {
        List<MoneyTemplate.Item> base = MoneyTemplate.section(section), out = new ArrayList<>();
        List<MoneyTemplate.Item> mine = extra.stream().filter(i -> i.section().equals(section)).toList();
        for (int i = 0; i < base.size(); i++) {
            MoneyTemplate.Item it = base.get(i);
            out.add(it);
            boolean lastOfCat = i == base.size() - 1 || !base.get(i + 1).catKey().equals(it.catKey());
            if (lastOfCat && !it.auto()) for (MoneyTemplate.Item x : mine) if (x.catKey().equals(it.catKey())) out.add(x);
        }
        for (MoneyTemplate.Item x : mine) if (!out.contains(x)) out.add(x);   // 양식에 없는 분류
        return out;
    }

    public long amount(int month, String code) {
        var m = amounts.get(month);
        return m == null ? 0 : m.getOrDefault(code, 0L);
    }

    public void put(int month, String code, String label, long amount) {
        amounts.computeIfAbsent(month, k -> new HashMap<>()).put(code, amount);
        if (label != null) labels.computeIfAbsent(month, k -> new HashMap<>()).put(code, label);
    }

    public boolean hasData(int month) {
        var m = amounts.get(month);
        return m != null && !m.isEmpty();
    }

    /** 그 달 이름이 없으면 이전 달 이름을 이어 쓰고, 그것도 없으면 기본 이름 */
    public String label(int month, String code) {
        for (int m = month; m >= 0; m--) {   // 0 = 작년 12월에서 넘어온 이름
            var l = labels.get(m);
            if (l != null && l.get(code) != null) return l.get(code);
        }
        var it = MoneyTemplate.item(code);
        if (it == null) it = extra.stream().filter(x -> x.code().equals(code)).findFirst().orElse(null);
        return it == null ? code : it.defaultLabel();
    }
}
