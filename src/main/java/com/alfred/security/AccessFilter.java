package com.alfred.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.net.InetAddress;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * 접근 잠금:
 *  - 이 맥 자신(localhost)에서 온 요청 → 통과 (맥 앱·브라우저)
 *  - 다른 기기(폰) → 비밀 열쇠(X-Alfred-Key 헤더 또는 alfred_key 쿠키)가 맞아야 통과
 *  - 예외: 연결 확인(/api/sync/ping), 캘린더 구독(/cal/비밀토큰)
 *  - 열쇠를 계속 틀리는 기기는 10분 동안 막음 (마구 넣어 보기 방지)
 * 모든 응답에 보안 헤더를 붙이고, /api 응답은 캐시에 남기지 않는다.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class AccessFilter extends OncePerRequestFilter {
    private final AccessKey key;
    private final Map<String, int[]> fails = new ConcurrentHashMap<>();   // ip → {횟수, 막힌 시각(초)}

    public AccessFilter(AccessKey key) { this.key = key; }

    @Override
    protected void doFilterInternal(HttpServletRequest req, HttpServletResponse res, FilterChain chain) throws ServletException, IOException {
        res.setHeader("X-Content-Type-Options", "nosniff");
        res.setHeader("X-Frame-Options", "DENY");
        res.setHeader("Referrer-Policy", "no-referrer");
        String path = req.getRequestURI();
        if (path.startsWith("/api/")) res.setHeader("Cache-Control", "no-store");
        else res.setHeader("Cache-Control", "no-cache");   // 화면 파일은 매번 새 버전인지 확인 (고친 게 바로 보이게)

        if (isLocal(req.getRemoteAddr()) || path.equals("/api/sync/ping") || path.startsWith("/cal/")) {
            chain.doFilter(req, res);
            return;
        }
        String ip = req.getRemoteAddr();
        int now = (int) (System.currentTimeMillis() / 1000);
        int[] f = fails.get(ip);
        if (f != null && f[0] >= 10 && now - f[1] < 600) { deny(res, 429, "잠시 후 다시 시도해 주세요"); return; }

        if (key.matches(req.getHeader("X-Alfred-Key")) || key.matches(cookie(req, "alfred_key"))) {
            fails.remove(ip);
            chain.doFilter(req, res);
            return;
        }
        fails.compute(ip, (k, v) -> v == null || now - v[1] >= 600 ? new int[]{1, now} : new int[]{v[0] + 1, v[0] + 1 >= 10 ? now : v[1]});
        deny(res, 401, "Alfred 앱에서만 열 수 있어요");
    }

    static boolean isLocal(String addr) {
        try { return InetAddress.getByName(addr).isLoopbackAddress(); } catch (Exception e) { return false; }
    }

    static String cookie(HttpServletRequest req, String name) {
        if (req.getCookies() == null) return null;
        for (Cookie c : req.getCookies()) if (name.equals(c.getName())) return c.getValue();
        return null;
    }

    static void deny(HttpServletResponse res, int code, String msg) throws IOException {
        res.setStatus(code);
        res.setContentType("application/json;charset=UTF-8");
        res.getWriter().write("{\"error\":\"" + msg + "\"}");
    }
}
