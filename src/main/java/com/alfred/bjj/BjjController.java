package com.alfred.bjj;

import com.alfred.common.Today;
import java.time.LocalDate;
import java.util.Map;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/bjj")
public class BjjController {
    private final BjjService bjj;
    private final DrillService drills;

    public BjjController(BjjService bjj, DrillService drills) {
        this.bjj = bjj;
        this.drills = drills;
    }

    @GetMapping
    public Map<String, Object> summary() { return bjj.summary(); }

    /** 누적 횟수 (id 를 주면 그 기록이 몇 번째인지) */
    @GetMapping("/counts")
    public Map<String, Object> counts(@RequestParam(required = false) String id) { return bjj.counts(id); }

    /** 이번 주 드릴 추천 (내 기록에서 덜 한 주제) */
    @GetMapping("/drills")
    public Map<String, Object> drills() { return drills.week(); }

    /** 수련 요약 워드 문서. 기간을 비우면 최근 90일, lang=ja 면 일본어로 */
    @GetMapping("/report.docx")
    public ResponseEntity<byte[]> report(@RequestParam(required = false) String from, @RequestParam(required = false) String to,
                                         @RequestParam(defaultValue = "ko") String lang) {
        LocalDate t = to == null ? Today.date() : LocalDate.parse(to);
        LocalDate f = from == null ? t.minusDays(90) : LocalDate.parse(from);
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType("application/vnd.openxmlformats-officedocument.wordprocessingml.document"))
                .header("Content-Disposition", "attachment; filename=\"bjj-" + f + "_" + t + ".docx\"")
                .body(new BjjReport("ja".equals(lang)).docx(bjj.summary(), f, t));
    }
}
