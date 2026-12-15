package com.alfred.common;

import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.annotation.Order;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * 이미 있는 표에 칸을 더할 때 (schema.sql 의 CREATE IF NOT EXISTS 는 새 칸을 못 만든다).
 * 칸이 없을 때만 ALTER 하므로 여러 번 실행해도 안전하다. 칸을 지우는 일은 하지 않는다.
 */
@Component
@Order(0)
public class SchemaUpgrade implements ApplicationRunner {
    private final JdbcTemplate jdbc;

    public SchemaUpgrade(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    @Override
    public void run(ApplicationArguments args) {
        // 지갑: 계좌 역할 (SAVE 기준·저금 / LIVING 생활비 / POCKET 용돈) · 하루 예산에 넣는지
        addColumn("money_account", "role", "VARCHAR(10) NULL AFTER kind");
        addColumn("money_account", "in_budget", "BOOLEAN NOT NULL DEFAULT TRUE AFTER role");
        // 수면 목표: 잘 시간
        // 고정 항목: 나가는 돈(OUT) / 들어오는 돈(IN, 월급·수당·이자)
        addColumn("money_fixed", "flow", "VARCHAR(4) NOT NULL DEFAULT 'OUT' AFTER name");
        // 고정 항목 시작 달 (YYYY-MM, 비우면 처음부터) — 예: 생활비는 2027-01 부터
        addColumn("money_fixed", "start_month", "CHAR(7) NULL AFTER pay_day");
        // 고정 항목 끝 달 (YYYY-MM, 비우면 계속) — 예: 2026 관리비는 2026-12 까지, 2027 부터 전기·가스 따로
        addColumn("money_fixed", "end_month", "CHAR(7) NULL AFTER start_month");
        // 부채 분류 (가족·친구·은행·대출·카드·기타)
        addColumn("money_debt", "category", "VARCHAR(20) NULL AFTER name");
        addColumn("body_profile", "birth_date", "DATE NULL AFTER height_cm");
        addColumn("money_bill", "reserved", "BIGINT NULL DEFAULT 0 AFTER paid");
        // 주짓수: 수업 들었는지 (null = 예전 기록, 들은 걸로 봄)
        addColumn("bjj_session", "took_class", "BOOLEAN NULL AFTER class_type");
        addColumn("habit_setting", "bed_target", "VARCHAR(5) NOT NULL DEFAULT '00:00' AFTER wake_target");
        // 번호 칸 40 → 60자 (12/7 점검: 화면에서 추가한 고정 지출·카드·부채는 체크·갚은 돈이 저장 안 됐음)
        widen("money_tx", "id", 60);
        widen("money_bill", "id", 60);
        widen("change_log", "row_id", 60);
        // 12/9 후기: 주짓수 자세 추천 기능을 뺌 → 저장해 두던 추천 표도 지움 (수련 기록·주 테마는 bjj_session · bjj_week 에 그대로)
        jdbc.execute("DROP TABLE IF EXISTS bjj_drill_week");
    }

    /** 글자 칸을 넓히기만 함 (들어 있는 값은 그대로) */
    void widen(String table, String column, int size) {
        Integer n = jdbc.queryForObject("SELECT MAX(character_maximum_length) FROM information_schema.columns WHERE table_schema = DATABASE() AND table_name = ? AND column_name = ?",
                Integer.class, table, column);
        if (n != null && n < size) jdbc.execute("ALTER TABLE `" + table + "` MODIFY `" + column + "` VARCHAR(" + size + ") NOT NULL");
    }

    void addColumn(String table, String column, String ddl) {
        Integer n = jdbc.queryForObject("SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND table_name = ? AND column_name = ?",
                Integer.class, table, column);
        if (n != null && n == 0) jdbc.execute("ALTER TABLE `" + table + "` ADD COLUMN `" + column + "` " + ddl);
    }
}
