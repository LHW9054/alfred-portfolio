package com.alfred.common;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;

/**
 * 월말 자동 백업: 서버가 한 시간마다 확인해서 scripts/monthly-backup.sh --now 를 실행한다 (DB .sql + 가계부 엑셀 → 자료/백업/).
 *  - 그달 마지막 날 23:30 이 지났는데 오늘 백업이 없으면
 *  - 맥이 잠들어 있어서 놓쳤으면: 마지막 백업이 32일보다 오래됐을 때 바로
 * (12/2: launchd 로 돌리면 macOS 가 바탕화면 폴더를 막아서 실행이 안 됨 → 터미널에서 켠 서버가 대신 실행)
 */
@Configuration
@EnableScheduling
public class BackupScheduler {
    private static final Logger log = LoggerFactory.getLogger(BackupScheduler.class);
    private static final Path DIR = Path.of("자료", "백업");
    private static final Path SCRIPT = Path.of("scripts", "monthly-backup.sh");

    @Scheduled(initialDelay = 1, fixedDelay = 60, timeUnit = TimeUnit.MINUTES)
    public void check() {
        if (!Files.exists(SCRIPT)) return;
        LocalDate today = LocalDate.now(ZoneId.of("Asia/Tokyo"));
        boolean monthEnd = today.plusDays(1).getDayOfMonth() == 1
                && !LocalTime.now(ZoneId.of("Asia/Tokyo")).isBefore(LocalTime.of(23, 30));
        LocalDate last = lastBackup();
        boolean due = (monthEnd && (last == null || last.isBefore(today))) || last == null || last.isBefore(today.minusDays(32));
        if (due) run();
    }

    /** 자료/백업 에서 가장 최근 'YYYY-MM-DD_alfred_db.sql' 날짜 */
    static LocalDate lastBackup() {
        if (!Files.isDirectory(DIR)) return null;
        try (Stream<Path> s = Files.list(DIR)) {
            return s.map(p -> p.getFileName().toString()).filter(n -> n.matches("\\d{4}-\\d{2}-\\d{2}_alfred_db\\.sql"))
                    .map(n -> LocalDate.parse(n.substring(0, 10))).max(LocalDate::compareTo).orElse(null);
        } catch (Exception e) { return null; }
    }

    void run() {
        try {
            Process p = new ProcessBuilder("/bin/zsh", SCRIPT.toString(), "--now")
                    .redirectErrorStream(true).redirectOutput(new File("logs/backup.log")).start();
            if (!p.waitFor(5, TimeUnit.MINUTES)) { p.destroy(); log.warn("자동 백업 시간 초과"); return; }
            log.info("자동 백업 끝 (exit {})", p.exitValue());
        } catch (Exception e) {
            log.warn("자동 백업 실패: {}", e.getMessage());
        }
    }
}
