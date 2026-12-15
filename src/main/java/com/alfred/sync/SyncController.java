package com.alfred.sync;

import java.util.List;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/sync")
public class SyncController {
    public record PushRequest(List<SyncService.Change> changes) {}

    private final SyncService sync;

    public SyncController(SyncService sync) { this.sync = sync; }

    /** 폰/브라우저가 모아 둔 변경을 한 번에 보낸다. 나중에 고친 쪽이 이긴다. */
    @PostMapping("/push")
    public SyncService.Result push(@RequestBody PushRequest req) {
        return sync.push(req.changes());
    }

    /** 최근 일주일 수정 기록 */
    @GetMapping("/log")
    public java.util.List<java.util.Map<String, Object>> log(@RequestParam(defaultValue = "300") int limit) {
        return sync.log(limit);
    }

    /** 연결 확인용 (폰이 맥에 닿는지) */
    @GetMapping("/ping")
    public java.util.Map<String, Object> ping() {
        // 폰이 다음에 찾아올 수 있도록 이 맥의 현재 주소들도 알려 줌
        return java.util.Map.of("ok", true, "serverTime", System.currentTimeMillis(),
                "addresses", com.alfred.schedule.ScheduleService.lanAddresses());
    }
}
