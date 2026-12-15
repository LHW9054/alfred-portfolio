package com.alfred.body;

import com.alfred.common.ApiException;
import java.io.IOException;
import java.net.InetAddress;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

/**
 * 바탕화면 몸관리 폴더의 도전표 (몸무게 · 주짓수 · 술 · 담배, 12/14 식단 뺌). 표는 폴더의 build.py 가 그린다 (12/8 후기: 주짓수 기록을 운동표에 모으기).
 * build.py 가 알프레드의 기록을 직접 읽어 가므로 여기서는 실행만 한다.
 */
@RestController
public class BodyFile {
    private final Path dir;
    private final String port;

    public BodyFile(@Value("${alfred.body-dir}") String dir, @Value("${server.port:8100}") String port) { this.dir = Path.of(dir); this.port = port; }

    /** 맥에서만: 폴더의 '몸관리 새로고침' 을 대신 눌러 Numbers 파일을 다시 만든다 */
    @PostMapping("/api/body/save-folder")
    public Map<String, Object> saveFolder(HttpServletRequest req) throws IOException {
        if (!InetAddress.getByName(req.getRemoteAddr()).isLoopbackAddress()) throw new ApiException(HttpStatus.FORBIDDEN, "맥에서만 할 수 있어요");
        Path run = dir.resolve("몸관리 새로고침.command");
        if (!Files.isExecutable(run)) throw new ApiException(HttpStatus.NOT_FOUND, "몸관리 폴더에 '몸관리 새로고침' 이 없어요");
        new ProcessBuilder("/usr/bin/open", run.toString()).start();
        return Map.of("message", "몸관리 폴더의 Numbers 파일을 새로 만들고 있어요");
    }

    /** 지금 기록으로 만든 도전표 엑셀 */
    public byte[] xlsx() {
        return python(dir.resolve("build.py"), "몸관리 표", "--xlsx");
    }

    /** 파이썬 스크립트로 엑셀 하나 만들기: 마지막 인자로 저장할 경로를 준다 */
    public byte[] python(Path script, String what, String... args) {
        Path tmp = null;
        try {
            String py = Stream.of(dir.resolve(".venv/bin/python"), Path.of("local-data/venv/bin/python")).filter(Files::isExecutable).findFirst()
                    .map(p -> p.toAbsolutePath().toString()).orElse("");
            if (py.isEmpty() || !Files.isRegularFile(script)) throw new IOException("준비된 파이썬이나 " + script.getFileName() + " 가 없음");
            tmp = Files.createTempDirectory("alfred-xlsx");
            Path out = tmp.resolve("a.xlsx"), log = tmp.resolve("log");
            java.util.List<String> cmd = new java.util.ArrayList<>(java.util.List.of(py, script.toAbsolutePath().toString()));
            cmd.addAll(java.util.List.of(args));
            cmd.add(out.toString());
            ProcessBuilder b = new ProcessBuilder(cmd).redirectErrorStream(true).redirectOutput(log.toFile());
            b.environment().put("PYTHONUTF8", "1");
            if (!"8100".equals(port)) b.environment().put("ALFRED_URL", "http://localhost:" + port);   // 시험 서버는 시험 기록으로
            Process p = b.start();
            if (!p.waitFor(90, TimeUnit.SECONDS)) { p.destroyForcibly(); throw new IOException("시간 초과"); }
            if (p.exitValue() != 0 || !Files.isRegularFile(out)) throw new IOException(Files.readString(log).strip().replaceFirst("(?s).*\n", ""));
            return Files.readAllBytes(out);
        } catch (IOException e) {
            throw new ApiException(HttpStatus.INTERNAL_SERVER_ERROR, what + "를 만들지 못했어요: " + e.getMessage());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new ApiException(HttpStatus.INTERNAL_SERVER_ERROR, what + "를 만들다 멈췄어요");
        } finally {
            if (tmp != null) try (Stream<Path> s = Files.list(tmp)) { for (Path p : s.toList()) Files.deleteIfExists(p); Files.deleteIfExists(tmp); } catch (IOException ignored) { }
        }
    }
}
