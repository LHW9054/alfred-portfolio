package com.alfred.money;

import java.util.List;
import java.util.Map;

/** 계산 결과 (화면·엑셀에 그대로 쓰는 모양). 저장하지 않는다. */
public final class Ledger {
    /** 수입 줄: pct = 분류 총액 ÷ 월 수입 합계 */
    public record IncomeRow(String catKey, String catName, String code, String label, long amount, long catTotal, double pct) {}

    /** 저축 줄 (엔화/원화). catTotal·growth 는 분류의 첫 줄에만 의미가 있지만 현금 두 줄은 같은 값을 보여 준다 */
    public record SaveRow(String catKey, String catName, String code, String label, long invest, long cumulative,
                          long catTotal, boolean firstOfCat, Object growth) {}

    public record ExpenseRow(String code, String label, long amount, boolean auto) {}

    public record ExpenseCat(String key, String name, List<ExpenseRow> rows, long total, Double change) {}

    public record Summary(long income, long spend, long saving, long allowance, String status) {}

    public record Month(int month, boolean hasData, Summary summary,
                        List<IncomeRow> income, long incomeTotal,
                        List<SaveRow> jpy, List<ExpenseCat> expense,
                        List<SaveRow> krw, long krwDeposit, long krwTotal) {}

    public record AssetRow(String key, String name, long target, long current, long shortfall, Double rate, double monthlyNeed) {}

    public record TableRow(String key, String name, long[] months, long total) {}

    public record QuarterRow(int quarter, String name, long saved, Double growth, Double rate, long target) {}

    public record KrwOverview(long kakao, long youth, long housing, long savingsTotal) {}

    public record Glance(long totalIncome, long livingSpend, long jpySaving, Double savingRate, long allowanceTotal, long krwSaving) {}

    public record Overview(int baseMonth, long tightThreshold, List<AssetRow> assets, List<TableRow> expense,
                           List<TableRow> income, List<QuarterRow> quarters, KrwOverview krw, Glance glance) {}

    public record Year(int year, List<Month> months, Overview overview,
                       Map<String, Long> goals, Map<String, Long> carryAmount, Map<String, Double> carryPct) {}

    private Ledger() {}
}
