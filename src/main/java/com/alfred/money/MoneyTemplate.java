package com.alfred.money;

import java.util.List;

/**
 * Numbers '가계부 양식(2027)' 과 같은 양식 (같은 순서·이름·이모지).
 * 항목 코드는 고정, 항목 이름(label)은 달마다 바꿀 수 있다 (예: 변동수입 '賞与金' ↔ '-').
 */
public final class MoneyTemplate {
    /** section: INCOME / JPY / EXPENSE / KRW, auto: 입력하지 않고 계산되는 줄 */
    public record Item(String code, String section, String catKey, String catName, String defaultLabel, boolean auto) {}
    public record Cat(String key, String name) {}

    public static final List<Cat> INCOME_CATS = List.of(
            new Cat("FIXED", "고정수입"), new Cat("VAR", "변동수입"), new Cat("ETC", "기타수입"));
    public static final List<Cat> JPY_CATS = List.of(
            new Cat("CASH", "현금💴"), new Cat("STOCK", "주식💹"), new Cat("GOLD", "금🪎"));
    public static final List<Cat> EXPENSE_CATS = List.of(
            new Cat("INVEST", "투자·저축💹"), new Cat("FX", "환전💸"), new Cat("UTIL", "공과금🏠"),
            new Cat("LIFE", "생활비☀️"), new Cat("GROC", "장보기🛒"), new Cat("SPEC", "특별지출🎁"), new Cat("ALLOW", "용돈🎮"));
    public static final List<Cat> KRW_CATS = List.of(new Cat("CASH", "현금💴"), new Cat("SAVING", "적금🪎"));

    public static final List<Item> ITEMS = List.of(
            new Item("INC_FIXED", "INCOME", "FIXED", "고정수입", "給与", false),
            new Item("INC_VAR", "INCOME", "VAR", "변동수입", "-", false),
            new Item("INC_ETC", "INCOME", "ETC", "기타수입", "-", false),

            new Item("JS_CASH_LIFE", "JPY", "CASH", "현금💴", "생활안전금", false),
            new Item("JS_CASH_EMERG", "JPY", "CASH", "현금💴", "비상사태용", false),
            new Item("JS_STOCK", "JPY", "STOCK", "주식💹", "投資信託", false),
            new Item("JS_GOLD", "JPY", "GOLD", "금🪎", "証券口座", false),

            new Item("EX_INVEST", "EXPENSE", "INVEST", "투자·저축💹", "투자·저축", true),
            new Item("EX_FX", "EXPENSE", "FX", "환전💸", "원화환전", false),
            new Item("EX_UTIL_ELEC", "EXPENSE", "UTIL", "공과금🏠", "전기료", false),
            new Item("EX_UTIL_GAS", "EXPENSE", "UTIL", "공과금🏠", "가스비", false),
            new Item("EX_LIFE_BASE", "EXPENSE", "LIFE", "생활비☀️", "생활비", false),   // 2027-01 부터 매달 따로 빼 두는 돈 (고정 지출 fx-living)
            new Item("EX_LIFE_TRANS", "EXPENSE", "LIFE", "생활비☀️", "교통비", false),
            new Item("EX_LIFE_SUB", "EXPENSE", "LIFE", "생활비☀️", "구독비", false),
            new Item("EX_LIFE_GYM", "EXPENSE", "LIFE", "생활비☀️", "운동", false),
            new Item("EX_LIFE_BEAUTY", "EXPENSE", "LIFE", "생활비☀️", "미용", false),
            new Item("EX_GROC", "EXPENSE", "GROC", "장보기🛒", "식재료", false),
            new Item("EX_SPEC_LOTTO", "EXPENSE", "SPEC", "특별지출🎁", "宝くじ", false),
            new Item("EX_SPEC_CLOTHES", "EXPENSE", "SPEC", "특별지출🎁", "옷", false),
            new Item("EX_ALLOW", "EXPENSE", "ALLOW", "용돈🎮", "용돈", true),

            new Item("KS_KAKAO", "KRW", "CASH", "현금💴", "입출금통장", false),
            new Item("KS_YOUTH", "KRW", "SAVING", "적금🪎", "적금A", false),
            new Item("KS_HOUSING", "KRW", "SAVING", "적금🪎", "적금B", false));

    public static List<Item> section(String s) { return ITEMS.stream().filter(i -> i.section().equals(s)).toList(); }

    public static Item item(String code) {
        return ITEMS.stream().filter(i -> i.code().equals(code)).findFirst().orElse(null);
    }

    public static boolean isInputCode(String code) {
        Item i = item(code);
        return i != null && !i.auto();
    }

    private MoneyTemplate() {}
}
