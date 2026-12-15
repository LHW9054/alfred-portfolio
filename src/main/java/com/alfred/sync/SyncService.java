package com.alfred.sync;

import com.alfred.common.ApiException;
import com.alfred.sync.SyncRegistry.Table;
import com.alfred.sync.SyncRegistry.Type;
import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.*;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 모든 저장은 여기로 온다 (온라인이든, 폰에 쌓였다가 나중에 오든).
 * 같은 id 가 이미 있으면 updated_at 이 더 큰(= 나중에 고친) 쪽만 반영한다.
 */
@Service
public class SyncService {
    public record Change(String kind, String id, Long updatedAt, Boolean deleted, Map<String, Object> data) {}
    /** rejected: 값이 잘못돼 저장 못 한 기록 (나머지는 저장됨) */
    public record Result(int received, int applied, long serverTime, List<Map<String, String>> rejected) {}

    private final JdbcTemplate jdbc;

    public SyncService(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    static final long KEEP_MS = 7L * 24 * 3600 * 1000;   // 수정 기록은 일주일만 보관

    @Transactional
    public Result push(List<Change> changes) {
        if (changes == null) changes = List.of();
        if (changes.size() > 2000) throw ApiException.badRequest("한 번에 너무 많아요.");
        int applied = 0;
        // 하나가 잘못돼도 나머지는 저장 (12/7 점검: 글자 수가 넘친 기록 하나 때문에 폰의 다른 기록까지 계속 못 올라왔음)
        List<Map<String, String>> rejected = new ArrayList<>();
        for (Change c : changes) {
            String why;
            try { applied += apply(c); continue; }
            catch (ApiException e) { why = e.getMessage(); }
            catch (DataIntegrityViolationException e) { why = "저장할 수 없는 값이에요."; }
            rejected.add(Map.of("kind", String.valueOf(c.kind()), "id", String.valueOf(c.id()), "error", why));
        }
        jdbc.update("DELETE FROM change_log WHERE at < ?", System.currentTimeMillis() - KEEP_MS);
        return new Result(changes.size(), applied, System.currentTimeMillis(), rejected);
    }

    /** 금액 한도: 이보다 크면 잘못 넣은 값 (1조) */
    static final long MAX_AMOUNT = 1_000_000_000_000L;
    private volatile Map<String, Integer> lengths;   // "표.칸" → 글자 수 한도

    /** id 앞에 달을 붙이는 표 (2026-12:고정ID · fxtx-2026-12-고정ID · bill-카드ID-2026-12): 화면에서 새로 만든 항목(36자)은 40자를 넘음 */
    private static final java.util.Set<String> LONG_ID = java.util.Set.of("money_tx", "money_bill", "money_fixed_pay", "money_debt_pay");

    private Integer maxLength(String table, String col) {
        if (lengths == null) {
            Map<String, Integer> m = new HashMap<>();
            jdbc.query("SELECT table_name t, column_name c, character_maximum_length n FROM information_schema.columns "
                    + "WHERE table_schema = DATABASE() AND data_type = 'varchar'", rs -> { m.put(rs.getString("t") + "." + rs.getString("c"), rs.getInt("n")); });
            lengths = m;
        }
        return lengths.get(table + "." + col);
    }

    /** 칸보다 긴 글은 들어가는 만큼만 (이모지가 반으로 잘리지 않게 글자 단위로) */
    static Object fit(Object v, Integer max) {
        if (max == null || !(v instanceof String s) || s.codePointCount(0, s.length()) <= max) return v;
        return s.substring(0, s.offsetByCodePoints(0, max));
    }

    /** 최근 수정 기록 (최신 순) */
    public List<Map<String, Object>> log(int limit) {
        jdbc.update("DELETE FROM change_log WHERE at < ?", System.currentTimeMillis() - KEEP_MS);
        return jdbc.queryForList("SELECT * FROM change_log ORDER BY at DESC, id DESC LIMIT ?", Math.min(Math.max(limit, 1), 1000));
    }

    static String norm(Object v) {
        if (v == null) return null;
        if (v instanceof Boolean b) return b ? "1" : "0";
        if (v instanceof BigDecimal d) return d.stripTrailingZeros().toPlainString();
        if (v instanceof Number num) return num.doubleValue() == Math.rint(num.doubleValue()) ? String.valueOf(num.longValue()) : num.toString();
        String s = v.toString();
        return s;
    }

    /** 어떤 칸이 어떻게 바뀌었는지 남긴다 (나중에 고친 쪽이 이겼을 때만) */
    private void record(Table t, Change c, long ts, Map<String, Object> old, List<String> cols, List<Object> args) {
        if (old != null && ts <= ((Number) old.get("updated_at")).longValue()) return;   // 옛 기록이라 반영 안 됨
        boolean del = Boolean.TRUE.equals(c.deleted());
        boolean wasDel = old != null && Boolean.TRUE.equals(old.get("deleted")) || old != null && "1".equals(norm(old.get("deleted")));
        List<String> diff = new ArrayList<>();
        for (int i = 0; i < cols.size(); i++) {
            String a = old == null ? null : norm(old.get(cols.get(i))), b = norm(args.get(i + 1));
            if (!Objects.equals(a, b)) diff.add(cols.get(i) + ": " + (a == null ? "—" : a) + " → " + (b == null ? "—" : b));
        }
        String action = old == null ? (del ? null : "추가") : del && !wasDel ? "삭제" : !del && wasDel ? "되살림" : diff.isEmpty() ? null : "수정";
        if (action == null) return;
        String detail = action.equals("삭제") ? null : String.join("\n", old == null ? diff.stream().filter(x -> !x.endsWith("→ —")).map(x -> x.replace("— → ", "")).toList() : diff);
        if (detail != null && detail.length() > 2000) detail = detail.substring(0, 2000);
        jdbc.update("INSERT INTO change_log(at, kind, row_id, action, detail) VALUES (?, ?, ?, ?, ?)",
                System.currentTimeMillis(), c.kind(), c.id(), action, detail);
    }

    private int apply(Change c) {
        Table t = SyncRegistry.get(c.kind());
        if (t == null) throw ApiException.badRequest("알 수 없는 종류: " + c.kind());
        if (c.id() == null || c.id().isBlank() || c.id().length() > (LONG_ID.contains(c.kind()) ? 60 : 40)) throw ApiException.badRequest("id 가 올바르지 않아요.");
        long ts = c.updatedAt() == null ? System.currentTimeMillis() : c.updatedAt();
        Map<String, Object> data = c.data() == null ? Map.of() : c.data();

        String n = t.name();
        if (!Boolean.TRUE.equals(c.deleted())) checkMoney(c.kind(), data);
        List<Map<String, Object>> olds = jdbc.queryForList("SELECT * FROM " + n + " WHERE id = ?", c.id());
        // 하루 기록은 보낸 칸만 바꿈: 빠진 칸은 원래 값 유지 (다음 날 아침에 어젯밤 술·담배를 답해도 기상 시간·메모가 안 지워지게)
        // 주짓수도 같음: 맥이 안 닿을 때 폰에서 다시 적으면 빈칸은 안 보내므로, 이미 적은 메모·기술이 남음 (12/7)
        boolean live = !olds.isEmpty() && !"1".equals(norm(olds.get(0).get("deleted")));
        boolean partial = "habit_day".equals(c.kind()) && !olds.isEmpty() || "bjj_session".equals(c.kind()) && live;
        // 알림의 '다녀왔어요'처럼 기록이 없을 때만 넣는 것: 이미 자세히 적어 둔 기록은 안 건드림
        if (live && Boolean.TRUE.equals(data.get("_only_new"))) return 0;

        List<String> cols = new ArrayList<>(t.columns().keySet());
        List<Object> args = new ArrayList<>();
        args.add(c.id());
        for (String col : cols)
            args.add(partial && !data.containsKey(col) ? olds.get(0).get(col) : fit(convert(t.columns().get(col), data.get(col), col), maxLength(n, col)));
        args.add(ts);
        args.add(Boolean.TRUE.equals(c.deleted()));

        record(t, c, ts, olds.isEmpty() ? null : olds.get(0), cols, args);
        StringBuilder sql = new StringBuilder("INSERT INTO ").append(n).append(" (id, ")
                .append(String.join(", ", cols)).append(", updated_at, deleted) VALUES (?")
                .append(", ?".repeat(cols.size() + 2)).append(") AS n ON DUPLICATE KEY UPDATE ");
        for (String col : cols)
            sql.append(col).append(" = IF(n.updated_at > ").append(n).append(".updated_at, n.").append(col)
                    .append(", ").append(n).append('.').append(col).append("), ");
        sql.append("deleted = IF(n.updated_at > ").append(n).append(".updated_at, n.deleted, ").append(n).append(".deleted), ");
        // updated_at 은 반드시 마지막 (위 비교들이 옛 값을 보도록)
        sql.append("updated_at = GREATEST(n.updated_at, ").append(n).append(".updated_at)");
        return jdbc.update(sql.toString(), args.toArray()) > 0 ? 1 : 0;
    }

    /** 돈 금액 한도: 폰과 같은 9자리 */
    static final long MAX_MONEY = 999_999_999L;
    private static final java.util.Set<String> TX_KINDS = java.util.Set.of("EXPENSE", "INCOME", "TRANSFER", "ADJUST");

    /**
     * 돈 기록은 저장 전에 한 번 더 봄 (12/13 종합 시험: 폰은 막지만 서버는 0원·마이너스·10자리·없는 통장도 받아 잔고가 틀어졌음).
     * 잔고 맞추기(ADJUST)만 마이너스 가능, 고정 항목·카드값은 0 가능(이번 달 안 나감)
     */
    private void checkMoney(String kind, Map<String, Object> d) {
        switch (kind) {
            case "money_tx" -> {
                String k = String.valueOf(d.get("kind"));
                if (!TX_KINDS.contains(k)) throw ApiException.badRequest("기록 종류가 올바르지 않아요.");
                long a = amount(d.get("amount"));
                if (k.equals("ADJUST") ? a == 0 || Math.abs(a) > MAX_MONEY : a <= 0 || a > MAX_MONEY)
                    throw ApiException.badRequest("금액은 1 ~ 999,999,999 사이로 적어 주세요.");
                if (!account(d.get("account_id"))) throw ApiException.badRequest("없는 통장이에요.");
                if (k.equals("TRANSFER") && !account(d.get("to_account"))) throw ApiException.badRequest("보낼 통장이 없어요.");
            }
            case "money_fixed", "money_fixed_pay", "money_bill" -> {
                if (d.get("amount") == null) return;
                long a = amount(d.get("amount"));
                if (a < 0 || a > MAX_MONEY) throw ApiException.badRequest("금액은 0 ~ 999,999,999 사이로 적어 주세요.");
            }
            default -> { }
        }
    }

    private static long amount(Object v) {
        try { return v instanceof Number num ? Math.round(num.doubleValue()) : Math.round(Double.parseDouble(String.valueOf(v).replace(",", "").trim())); }
        catch (Exception e) { throw ApiException.badRequest("금액이 숫자가 아니에요."); }
    }

    private boolean account(Object id) {
        if (id == null || String.valueOf(id).isBlank()) return false;
        Integer c = jdbc.queryForObject("SELECT COUNT(*) FROM money_account WHERE id = ?", Integer.class, String.valueOf(id));
        return c != null && c > 0;
    }

    private static Object convert(Type type, Object v, String col) {
        if (v == null || (v instanceof String s && s.isBlank() && type != Type.STR)) return null;
        try {
            return switch (type) {
                case STR -> v.toString();
                case INT -> v instanceof Number num ? num.intValue() : Integer.parseInt(v.toString().trim());
                case LONG -> {
                    long a = v instanceof Number num ? Math.round(num.doubleValue()) : Math.round(Double.parseDouble(v.toString().replace(",", "").trim()));
                    if (Math.abs(a) > MAX_AMOUNT && !"last_quiz".equals(col)) throw new IllegalArgumentException();
                    yield a;
                }
                case DOUBLE -> v instanceof Number num ? num.doubleValue() : Double.parseDouble(v.toString().trim());
                case DECIMAL -> new BigDecimal(v.toString().trim());
                case DATE -> LocalDate.parse(v.toString().substring(0, 10));
                case DATETIME -> Timestamp.valueOf(LocalDateTime.parse(v.toString().length() == 16 ? v + ":00" : v.toString()));
                case BOOL -> v instanceof Boolean b ? b : Boolean.parseBoolean(v.toString()) || "1".equals(v.toString());
            };
        } catch (RuntimeException e) {
            throw ApiException.badRequest(col + " 값이 올바르지 않아요: " + v);
        }
    }
}
