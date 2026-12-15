package com.alfred.habit;

import com.alfred.common.Today;
import com.alfred.money.WalletService;
import java.time.LocalDate;
import java.util.Map;
import org.springframework.web.bind.annotation.*;

@RestController
public class HabitController {
    private final HabitService habits;
    private final WalletService wallet;

    public HabitController(HabitService habits, WalletService wallet) {
        this.habits = habits;
        this.wallet = wallet;
    }

    /** 하루 6가지 기록 (기본: 최근 5주) */
    @GetMapping("/api/habits")
    public Map<String, Object> range(@RequestParam(required = false) String from, @RequestParam(required = false) String to) {
        LocalDate t = to == null ? Today.date() : LocalDate.parse(to);
        LocalDate f = from == null ? t.minusDays(34) : LocalDate.parse(from);
        return habits.range(f, t);
    }

    @GetMapping("/api/habits/today")
    public Map<String, Object> today() { return habits.today(); }

    /** 지갑: 잔액·카드값·하루 예산·상세 지출 */
    @GetMapping("/api/wallet")
    public Map<String, Object> wallet() { return wallet.summary(); }
}
