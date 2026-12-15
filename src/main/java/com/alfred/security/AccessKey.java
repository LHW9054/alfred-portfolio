package com.alfred.security;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.nio.file.attribute.PosixFilePermissions;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Base64;
import org.springframework.stereotype.Component;

/**
 * 폰이 맥에 접속할 때 쓰는 비밀 열쇠. 처음 켤 때 local-data/access-key 에 무작위로 만들고 (저장소 제외, 나만 읽기 권한)
 * 아이폰 앱을 빌드할 때 이 값을 앱 안에 넣는다. 화면이나 로그에는 절대 찍지 않는다.
 */
@Component
public class AccessKey {
    private final byte[] key;

    public AccessKey() throws IOException {
        Path p = Path.of("local-data", "access-key");
        if (!Files.exists(p)) {
            Files.createDirectories(p.getParent());
            byte[] b = new byte[32];
            new SecureRandom().nextBytes(b);
            Files.writeString(p, Base64.getUrlEncoder().withoutPadding().encodeToString(b));
            try { Files.setPosixFilePermissions(p, PosixFilePermissions.fromString("rw-------")); } catch (UnsupportedOperationException ignored) {}
        }
        key = Files.readString(p).trim().getBytes(StandardCharsets.UTF_8);
    }

    /** 시간 차이로 열쇠를 알아낼 수 없도록 항상 같은 시간에 비교 */
    public boolean matches(String given) {
        return given != null && MessageDigest.isEqual(key, given.trim().getBytes(StandardCharsets.UTF_8));
    }
}
