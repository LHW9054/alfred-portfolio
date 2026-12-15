package com.alfred.common;

import java.io.IOException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.text.Normalizer;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 맥을 잃어버리거나 바꿀 때를 위한 백업 묶음 (zip). 폰이 하루에 한 번 받아서 폰 안에 보관한다 (12/8 후기).
 *  db.sql = DB 전체 · 가계부/ · 몸관리/ = 바탕화면의 그 폴더 · 자료/ = 원본·명세 (백업 폴더 빼고) · local-data/ = 예전 해 숫자
 * 비밀번호와 접근 열쇠는 넣지 않는다. 되살리기: scripts/restore.sh 백업.zip
 */
@RestController
public class BackupController {
    private static final long FILE_MAX = 30L << 20, TOTAL_MAX = 150L << 20;
    private final String url, user, password;
    private final Path ledgerDir, bodyDir;

    public BackupController(@Value("${spring.datasource.url}") String url, @Value("${spring.datasource.username}") String user,
                            @Value("${spring.datasource.password}") String password, @Value("${alfred.ledger-dir}") String ledgerDir,
                            @Value("${alfred.body-dir}") String bodyDir) {
        this.url = url; this.user = user; this.password = password; this.ledgerDir = Path.of(ledgerDir); this.bodyDir = Path.of(bodyDir);
    }

    @GetMapping("/api/backup.zip")
    public synchronized ResponseEntity<byte[]> backup() throws Exception {
        Path tmp = Files.createTempDirectory("alfred-backup");   // 나만 읽을 수 있는 임시 폴더
        try {
            Path sql = tmp.resolve("db.sql"), zip = tmp.resolve("out.zip");
            dump(sql);
            long[] total = {0};
            try (ZipOutputStream z = new ZipOutputStream(Files.newOutputStream(zip))) {
                put(z, "db.sql", sql);
                folder(z, ledgerDir, "가계부", total);
                folder(z, bodyDir, "몸관리", total);
                folder(z, Path.of("자료"), "자료", total);
                for (String f : List.of("past-years.json", "top3-2026.json", "ledger-2026.json", "ledger-2027.json")) {
                    Path p = Path.of("local-data", f);
                    if (Files.isRegularFile(p)) put(z, "local-data/" + f, p);
                }
            }
            String name = "Alfred 백업 " + LocalDate.now(ZoneId.of("Asia/Tokyo")) + ".zip";
            return ResponseEntity.ok()
                    .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename*=UTF-8''" + URLEncoder.encode(name, StandardCharsets.UTF_8).replace("+", "%20"))
                    .header(HttpHeaders.CONTENT_TYPE, "application/zip").body(Files.readAllBytes(zip));
        } finally {
            try (Stream<Path> s = Files.list(tmp)) { for (Path p : s.toList()) Files.deleteIfExists(p); }
            Files.deleteIfExists(tmp);
        }
    }

    private void dump(Path out) throws Exception {
        String db = url.replaceFirst("\\?.*", "").replaceFirst(".*/", "");
        String bin = Stream.of("/opt/homebrew/bin/mysqldump", "/usr/local/bin/mysqldump", "/usr/local/mysql/bin/mysqldump")
                .filter(p -> Files.isExecutable(Path.of(p))).findFirst().orElse("mysqldump");
        ProcessBuilder b = new ProcessBuilder(bin, "-u" + user, "--single-transaction", "--routines", "--no-tablespaces", "--default-character-set=utf8mb4", db)
                .redirectOutput(out.toFile()).redirectError(ProcessBuilder.Redirect.DISCARD);
        b.environment().put("MYSQL_PWD", password);   // 명령 줄에 비밀번호가 보이지 않게
        Process p = b.start();
        if (!p.waitFor(2, TimeUnit.MINUTES)) { p.destroyForcibly(); throw new IOException("DB 백업 시간 초과"); }
        if (p.exitValue() != 0 || Files.size(out) == 0) throw new IOException("DB 백업 실패");   // 빈 백업을 좋은 백업 위에 덮지 않게
    }

    /** 폴더를 통째로. 숨은 파일·예전 백업·너무 큰 파일은 빼고, 전체가 너무 커지면 멈춤 */
    private static void folder(ZipOutputStream z, Path dir, String as, long[] total) throws IOException {
        if (!Files.isDirectory(dir)) return;
        try (Stream<Path> s = Files.walk(dir)) {
            for (Path p : s.filter(Files::isRegularFile).sorted().toList()) {
                String rel = Normalizer.normalize(dir.relativize(p).toString(), Normalizer.Form.NFC);
                long size = Files.size(p);
                if (rel.startsWith("백업/") || Stream.of(rel.split("/")).anyMatch(x -> x.startsWith("."))) continue;
                if (size > FILE_MAX || total[0] + size > TOTAL_MAX) continue;
                total[0] += size;
                put(z, as + "/" + rel, p);
            }
        }
    }

    private static void put(ZipOutputStream z, String name, Path p) throws IOException {
        z.putNextEntry(new ZipEntry(name));
        Files.copy(p, z);
        z.closeEntry();
    }
}
