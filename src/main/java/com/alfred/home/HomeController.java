package com.alfred.home;

import com.alfred.bjj.BjjService;
import com.alfred.common.Today;
import com.alfred.money.MoneyService;
import com.alfred.schedule.ScheduleService;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.*;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/** 홈: 오늘 일정 · D-day · 이번 달 가계부 상태 + 영역별 한 줄 요약 */
@RestController
public class HomeController {
    private final ScheduleService schedule;
    private final MoneyService money;
    private final BjjService bjj;
    private final com.alfred.body.BodyController body;
    private final com.alfred.habit.HabitService habits;
    private final com.alfred.money.WalletService wallet;

    public HomeController(ScheduleService schedule, MoneyService money, BjjService bjj, com.alfred.body.BodyController body,
                          com.alfred.habit.HabitService habits, com.alfred.money.WalletService wallet) {
        this.habits = habits;
        this.wallet = wallet;
        this.schedule = schedule;
        this.money = money;
        this.bjj = bjj;
        this.body = body;
    }

    @GetMapping("/api/home")
    public Map<String, Object> home() {
        LocalDate today = Today.date();
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("today", today.toString());
        // D-day: 월급날 → 시험(공부) → 나머지 순, 같은 종류 안에서는 가까운 날부터
        out.put("ddays", schedule.allDdays().stream().filter(d -> ((Number) d.get("days_left")).longValue() >= 0)
                .sorted(Comparator.comparingInt((Map<String, Object> d) -> "PAY15".equals(d.get("repeat_type")) ? 0 : "STUDY".equals(d.get("category")) ? 1 : 2)
                        .thenComparingLong(d -> ((Number) d.get("days_left")).longValue())).toList());
        out.put("money", money.homeStatus(today));

        Map<String, Object> b = bjj.summary();
        out.put("bjj", Map.of("profile", b.get("profile"), "stats", b.get("stats"), "week", b.get("week")));

        Map<String, Object> bs = new LinkedHashMap<>(body.summary());
        bs.remove("weights");
        bs.remove("weekly");
        bs.remove("monthly");
        out.put("body", bs);

        // 공부는 12/8 에 뺌. 예전 폰·워치 앱은 이 칸이 없으면 홈을 못 읽어서 빈 값만 보냄
        out.put("study", Map.of("streak", 0, "bestStreak", 0, "todayDone", false));
        out.put("habits", habits.today());
        Map<String, Object> w = wallet.summary();
        Map<String, Object> ws = new LinkedHashMap<>();
        ws.put("cash", w.get("cash"));
        ws.put("bank", w.get("bank"));
        ws.put("envelope", w.get("envelope"));
        ws.put("budget", w.get("budget"));
        ws.put("week", w.get("week"));
        ws.put("living", w.get("living"));
        ws.put("save", w.get("save"));
        ws.put("bills", ((List<?>) w.get("bills")).stream().filter(x -> !((Boolean) ((Map<?, ?>) x).get("paid"))).limit(2).toList());
        out.put("wallet", ws);
        return out;
    }
}
