package com.alfred.bjj;

import java.util.Map;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/bjj")
public class BjjController {
    private final BjjService bjj;

    public BjjController(BjjService bjj) { this.bjj = bjj; }

    @GetMapping
    public Map<String, Object> summary() { return bjj.summary(); }

    /** 누적 횟수 (id 를 주면 그 기록이 몇 번째인지) */
    @GetMapping("/counts")
    public Map<String, Object> counts(@RequestParam(required = false) String id) { return bjj.counts(id); }
}
