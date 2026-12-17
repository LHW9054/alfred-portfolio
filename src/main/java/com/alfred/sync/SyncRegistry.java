package com.alfred.sync;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 폰/브라우저에서 저장할 수 있는 표 목록 (화이트리스트).
 * 여기 없는 표나 칸은 동기화 요청으로 절대 건드릴 수 없다.
 */
public final class SyncRegistry {
    public enum Type { STR, INT, LONG, DOUBLE, DECIMAL, DATE, DATETIME, BOOL }

    public record Table(String name, Map<String, Type> columns) {}

    private static final Map<String, Table> TABLES = new LinkedHashMap<>();

    private static void add(String kind, String table, Object... cols) {
        Map<String, Type> m = new LinkedHashMap<>();
        for (int i = 0; i < cols.length; i += 2) m.put((String) cols[i], (Type) cols[i + 1]);
        TABLES.put(kind, new Table(table, m));
    }

    static {
        add("money_entry", "money_entry", "year", Type.INT, "month", Type.INT, "code", Type.STR,
                "label", Type.STR, "amount", Type.LONG);
        add("money_setting", "money_setting", "year", Type.INT, "base_month", Type.INT, "tight_threshold", Type.LONG);
        add("money_goal", "money_goal", "year", Type.INT, "gkey", Type.STR, "target", Type.LONG);
        add("money_carryover", "money_carryover", "year", Type.INT, "ckey", Type.STR, "amount", Type.LONG, "pct", Type.DOUBLE);

        add("money_row", "money_row", "year", Type.INT, "month", Type.INT, "tbl", Type.STR, "cat", Type.STR,
                "label", Type.STR, "amount", Type.LONG, "qty", Type.DOUBLE, "total", Type.LONG, "sort", Type.INT);
        add("money_account", "money_account", "name", Type.STR, "kind", Type.STR, "role", Type.STR, "in_budget", Type.BOOL, "opening_balance", Type.LONG,
                "opening_date", Type.DATE, "pay_day", Type.INT, "pay_account", Type.STR, "sort", Type.INT, "memo", Type.STR);
        add("money_tx", "money_tx", "tx_date", Type.DATE, "kind", Type.STR, "account_id", Type.STR, "to_account", Type.STR,
                "amount", Type.LONG, "place", Type.STR, "item", Type.STR, "category", Type.STR, "essential", Type.BOOL,
                "planned", Type.BOOL, "bill_month", Type.STR, "memo", Type.STR);
        add("money_debt", "money_debt", "name", Type.STR, "category", Type.STR, "currency", Type.STR, "total", Type.LONG, "start_month", Type.STR, "sort", Type.INT, "memo", Type.STR);
        add("money_debt_pay", "money_debt_pay", "month", Type.STR, "debt_id", Type.STR, "amount", Type.LONG);
        add("money_item", "money_item", "year", Type.INT, "section", Type.STR, "cat_key", Type.STR, "label", Type.STR, "end_year", Type.INT, "sort", Type.INT);
        add("money_bill", "money_bill", "account_id", Type.STR, "bill_month", Type.STR, "due_date", Type.DATE, "amount", Type.LONG,
                "paid", Type.BOOL, "reserved", Type.LONG, "memo", Type.STR);
        add("habit_day", "habit_day", "day", Type.DATE, "bed_time", Type.STR, "wake_time", Type.STR, "no_smoke", Type.BOOL,
                "no_drink", Type.BOOL, "memo", Type.STR);
        add("money_fixed", "money_fixed", "name", Type.STR, "flow", Type.STR, "amount", Type.LONG, "currency", Type.STR, "pay_day", Type.INT,
                "start_month", Type.STR, "end_month", Type.STR, "account_id", Type.STR, "category", Type.STR, "sort", Type.INT, "active", Type.BOOL, "memo", Type.STR);
        add("money_fixed_pay", "money_fixed_pay", "month", Type.STR, "fixed_id", Type.STR, "amount", Type.LONG, "paid", Type.BOOL,
                "paid_date", Type.DATE, "memo", Type.STR);
        add("bjj_week", "bjj_week", "week_start", Type.DATE, "title", Type.STR, "memo", Type.STR, "done", Type.BOOL);
        add("study_week", "study_week", "week_start", Type.DATE, "title", Type.STR, "memo", Type.STR, "done", Type.BOOL);
        add("study_subject", "study_subject", "name", Type.STR, "color", Type.STR, "goal_min", Type.INT, "sort", Type.INT,
                "active", Type.BOOL, "memo", Type.STR);
        add("app_feedback", "app_feedback", "day", Type.DATE, "kind", Type.STR, "screen", Type.STR, "text", Type.STR, "done", Type.BOOL);
        add("study_word", "study_word", "subject", Type.STR, "word", Type.STR, "reading", Type.STR, "meaning", Type.STR,
                "example", Type.STR, "right_cnt", Type.INT, "wrong_cnt", Type.INT, "last_quiz", Type.LONG);
        add("life_quote", "life_quote", "quote_date", Type.DATE, "text", Type.STR, "tag", Type.STR);
        add("habit_setting", "habit_setting", "wake_target", Type.STR, "bed_target", Type.STR, "sleep_hours", Type.DOUBLE, "smoke_start", Type.DATE,
                "drink_start", Type.DATE);
        add("body_profile", "body_profile", "height_cm", Type.DECIMAL, "birth_date", Type.DATE);

        add("bjj_profile", "bjj_profile", "belt", Type.STR, "stripes", Type.INT, "started_on", Type.DATE,
                "last_stripe_on", Type.DATE);
        add("bjj_session", "bjj_session", "session_date", Type.DATE, "class_type", Type.STR, "took_class", Type.BOOL, "duration_min", Type.INT,
                "techniques", Type.STR, "sparring_rounds", Type.INT, "sparring_note", Type.STR, "memo", Type.STR);
        add("bjj_competition", "bjj_competition", "name", Type.STR, "comp_date", Type.DATE, "location", Type.STR,
                "division", Type.STR, "result", Type.STR, "memo", Type.STR);

        add("body_weight", "body_weight", "record_date", Type.DATE, "kg", Type.DECIMAL, "memo", Type.STR);
        add("body_meal", "body_meal", "meal_date", Type.DATE, "kcal", Type.INT, "protein", Type.INT, "memo", Type.STR);
        add("body_goal", "body_goal", "target_kg", Type.DECIMAL, "target_date", Type.DATE, "memo", Type.STR);

        add("study_log", "study_log", "study_date", Type.DATE, "subject", Type.STR, "minutes", Type.INT, "content", Type.STR);

        add("schedule_event", "schedule_event", "title", Type.STR, "start_at", Type.DATETIME, "end_at", Type.DATETIME,
                "all_day", Type.BOOL, "remind_min", Type.INT, "memo", Type.STR, "done", Type.BOOL);
        add("schedule_dday", "schedule_dday", "title", Type.STR, "target_date", Type.DATE, "category", Type.STR,
                "repeat_type", Type.STR, "pinned", Type.BOOL, "memo", Type.STR);
    }

    /** DB 보기 · 검색에서 쓸 수 있는 표 이름들 */
    public static java.util.Set<String> kinds() { return java.util.Collections.unmodifiableSet(TABLES.keySet()); }

    public static Table get(String kind) { return TABLES.get(kind); }

    private SyncRegistry() {}
}
