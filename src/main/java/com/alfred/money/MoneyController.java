package com.alfred.money;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/money")
public class MoneyController {
    private final MoneyService money;
    private final ExcelExporter excel;
    private final tools.jackson.databind.ObjectMapper mapper;
    private final String ledgerDir;
    private final org.springframework.jdbc.core.JdbcTemplate jdbc;

    public MoneyController(MoneyService money, ExcelExporter excel, tools.jackson.databind.ObjectMapper mapper,
                           @org.springframework.beans.factory.annotation.Value("${alfred.ledger-dir}") String ledgerDir,
                           org.springframework.jdbc.core.JdbcTemplate jdbc) {
        this.jdbc = jdbc;
        this.ledgerDir = ledgerDir;
        this.money = money;
        this.excel = excel;
        this.mapper = mapper;
    }

    @GetMapping("/years")
    public Map<String, Object> years() {
        return Map.of("years", money.years(), "defaultYear", money.defaultYear(LocalDate.now()));
    }

    /** 12개월 월 화면 + 종합표를 한 번에 (입력값으로부터 계산) */
    @GetMapping("/{year}")
    public Object year(@PathVariable int year) {
        // 12/13 종합 시험: 9999 같은 해를 넣으면 500 이 났음
        if (year < 2000 || year > 2100) throw new com.alfred.common.ApiException(org.springframework.http.HttpStatus.BAD_REQUEST, "2000 ~ 2100 년만 볼 수 있어요");
        // 계산 결과 + 지갑에서 자동으로 채운 칸 목록 (화면에 '지갑' 표시)
        @SuppressWarnings("unchecked")
        Map<String, Object> out = new java.util.LinkedHashMap<>(mapper.convertValue(money.anyYear(year), Map.class));
        out.put("walletAuto", money.walletAuto(year));
        out.put("debts", money.debts(year));   // 부채 (달을 넘겨 이어짐)
        out.put("userItems", money.userItems(year));   // 사용자가 더한 항목 (2027 양식부터)
        return out;
    }

    @GetMapping("/template")
    public Map<String, Object> template() {
        return Map.of("items", MoneyTemplate.ITEMS);
    }

    /** 엑셀 내보내기: YYYY-MM_가계부 양식.xlsx (1~12월 + 종합표) */
    @GetMapping("/{year}/export.xlsx")
    public ResponseEntity<byte[]> export(@PathVariable int year, @RequestParam(required = false) Integer month) {
        byte[] body;
        int m;
        if (money.isForm2026(year)) {
            Ledger26.Year y = money.year26(year);
            m = month != null ? month : y.baseMonth();
            body = excel.export26(y);
        } else {
            Ledger.Year y = money.year(year);
            m = month != null ? month : y.overview().baseMonth();
            body = excel.export(y);
        }
        String name = String.format("%d-%02d_가계부 양식.xlsx", year, m);
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename*=UTF-8''" + URLEncoder.encode(name, StandardCharsets.UTF_8).replace("+", "%20"))
                .contentType(MediaType.parseMediaType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"))
                .body(body);
    }

    /**
     * 맥에서만: 바탕화면 가계부 폴더를 지금 값으로 (12/8 후기: 저장되는 곳은 맥의 가계부 폴더).
     * 폴더의 '총자산 새로고침' 을 대신 눌러 Numbers 파일을 다시 만들고, 그게 없으면 엑셀을 폴더에 넣는다.
     */
    @PostMapping("/{year}/save-folder")
    public ResponseEntity<Map<String, Object>> saveFolder(@PathVariable int year, jakarta.servlet.http.HttpServletRequest req) throws java.io.IOException {
        if (!java.net.InetAddress.getByName(req.getRemoteAddr()).isLoopbackAddress()) return ResponseEntity.status(403).body(Map.of("error", "맥에서만 할 수 있어요"));
        java.nio.file.Path dir = java.nio.file.Path.of(ledgerDir), run = dir.resolve("총자산 새로고침.command");
        if (java.nio.file.Files.isExecutable(run)) {
            new ProcessBuilder("/usr/bin/open", run.toString()).start();
            return ResponseEntity.ok(Map.of("message", "가계부 폴더의 Numbers 파일을 새로 만들고 있어요"));
        }
        java.nio.file.Files.createDirectories(dir);
        String name = year + "가계부 양식.xlsx";
        java.nio.file.Files.write(dir.resolve(name), export(year, null).getBody());
        return ResponseEntity.ok(Map.of("message", "가계부 폴더에 " + name + " 를 저장했어요"));
    }

    /** 가계부의 공과금 칸 고치기 → 그 달 고정 지출 금액 (체크했으면 지갑 거래도) */
    @PostMapping("/fixed-amount")
    public Map<String, Object> fixedAmount(@RequestParam String ym, @RequestParam String fixedId, @RequestParam long amount) {
        money.setFixedAmount(ym, fixedId, amount);
        return Map.of("ok", true);
    }

    /**
     * 고정 수입·지출을 그 달부터 끝내기 (12/9: 구독 해지 같은 일을 폰·웹에서 직접). 그 달 전까지는 그대로 남고,
     * 그 달 이후의 아직 안 낸 기록은 지운다. 시작 달부터 끝내면(한 번도 안 나감) 항목을 지운다.
     */
    @PostMapping("/fixed-stop")
    public Map<String, Object> fixedStop(@RequestParam String fixedId, @RequestParam String ym) {
        if (!ym.matches("\\d{4}-\\d{2}")) throw new com.alfred.common.ApiException(org.springframework.http.HttpStatus.BAD_REQUEST, "달은 YYYY-MM 으로");
        List<Map<String, Object>> f = jdbc.queryForList("SELECT start_month FROM money_fixed WHERE id = ? AND deleted = 0", fixedId);
        if (f.isEmpty()) throw new com.alfred.common.ApiException(org.springframework.http.HttpStatus.NOT_FOUND, "없는 항목이에요");
        long now = System.currentTimeMillis();
        String start = (String) f.get(0).get("start_month");
        boolean gone = start == null || start.compareTo(ym) >= 0;
        if (gone) jdbc.update("UPDATE money_fixed SET deleted = 1, updated_at = ? WHERE id = ?", now, fixedId);
        else {
            java.time.YearMonth prev = java.time.YearMonth.parse(ym).minusMonths(1);
            jdbc.update("UPDATE money_fixed SET end_month = ?, updated_at = ? WHERE id = ?", prev.toString(), now, fixedId);
        }
        jdbc.update("UPDATE money_fixed_pay SET deleted = 1, updated_at = ? WHERE fixed_id = ? AND month >= ? AND paid = 0 AND deleted = 0", now, fixedId, ym);
        return Map.of("ok", true, "deleted", gone);
    }

    @GetMapping("/items")
    public List<MoneyTemplate.Item> items() { return MoneyTemplate.ITEMS; }
}
