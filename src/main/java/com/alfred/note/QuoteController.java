package com.alfred.note;

import com.alfred.common.Today;
import com.alfred.sync.Rows;
import java.util.*;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/** 나의 문장 (문득 떠오른 생각 · 좌우명). 쓰기는 다른 기록과 같이 /api/sync/push 의 life_quote 로 */
@RestController
public class QuoteController {
    private final Rows rows;

    public QuoteController(Rows rows) { this.rows = rows; }

    @GetMapping("/api/quotes")
    public List<Map<String, Object>> list() {
        return rows.list("SELECT id, quote_date, text, tag, updated_at FROM life_quote WHERE deleted = 0 ORDER BY quote_date DESC, updated_at DESC");
    }

    /** 오늘의 문장: 날짜로 하나를 골라 하루 동안 같은 문장을 보여 준다 (없으면 null) */
    public Map<String, Object> today() {
        List<Map<String, Object>> all = list();
        return all.isEmpty() ? null : all.get(Math.floorMod(Today.date().toEpochDay(), all.size()));
    }
}
