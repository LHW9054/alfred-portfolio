package com.alfred.mail;

import com.alfred.body.BodyFile;
import com.alfred.common.ApiException;
import com.alfred.common.Today;
import com.alfred.money.ExcelExporter;
import com.alfred.money.MoneyService;
import jakarta.mail.internet.MimeMessage;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.http.HttpStatus;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.web.bind.annotation.*;

/**
 * 자산(가계부 · 내총자산) / 몸(몸관리 도전표)을 내 메일로 보내기.
 * 받는 주소·Gmail 앱 비밀번호는 저장소에 없는 application-local.properties 에만 둔다.
 */
@RestController
@RequestMapping("/api/mail")
public class MailController {
    private final ObjectProvider<JavaMailSender> sender;
    private final MoneyService money;
    private final ExcelExporter excel;
    private final BodyFile body;
    private final String to, from, password, ledgerDir;

    public MailController(ObjectProvider<JavaMailSender> sender, MoneyService money, ExcelExporter excel, BodyFile body, @Value("${alfred.ledger-dir}") String ledgerDir,
                          @Value("${alfred.mail.to:}") String to, @Value("${spring.mail.username:}") String from,
                          @Value("${spring.mail.password:}") String password) {
        this.sender = sender;
        this.money = money;
        this.excel = excel;
        this.body = body;
        this.ledgerDir = ledgerDir;
        this.to = to;
        this.from = from;
        this.password = password;
    }

    private boolean ready() { return !to.isBlank() && !from.isBlank() && !password.isBlank() && sender.getIfAvailable() != null; }

    @GetMapping("/status")
    public Map<String, Object> status() {
        return Map.of("ready", ready(), "to", mask(to));
    }

    static String mask(String m) {
        int at = m.indexOf('@');
        return at < 2 ? m : m.charAt(0) + "***" + m.substring(at);
    }

    private void send(String subject, String text, Map<String, byte[]> files) {
        if (!ready()) throw new ApiException(HttpStatus.BAD_REQUEST,
                "메일 설정이 아직 없어요. application-local.properties 에 Gmail 앱 비밀번호를 넣어 주세요 (README 참고).");
        try {
            JavaMailSender s = sender.getObject();
            MimeMessage msg = s.createMimeMessage();
            MimeMessageHelper h = new MimeMessageHelper(msg, true, "UTF-8");
            h.setFrom(from);
            h.setTo(to);
            h.setSubject(subject);
            h.setText(text + "\n(Alfred 에서 보낸 메일)");
            for (var f : files.entrySet()) h.addAttachment(f.getKey(), new ByteArrayResource(f.getValue()));
            s.send(msg);
        } catch (ApiException e) {
            throw e;
        } catch (Exception e) {
            throw new ApiException(HttpStatus.BAD_GATEWAY, "메일을 보내지 못했어요: " + e.getMessage());
        }
    }

    /** 자산: 그해 가계부 양식 + 내총자산 (바탕화면 가계부 폴더와 같은 양식) */
    @PostMapping("/money")
    public Map<String, Object> money(@RequestParam(required = false) Integer year) {
        int y = year != null ? year : Today.date().getYear();
        Map<String, byte[]> files = new LinkedHashMap<>();
        files.put(y + "가계부 양식.xlsx", money.isForm2026(y) ? excel.export26(money.year26(y)) : excel.export(money.year(y)));
        String note = "";
        try { files.put("내총자산.xlsx", body.python(Path.of("scripts/total-assets-xlsx.py"), "내총자산", ledgerDir)); }
        catch (ApiException e) { note = "\n\n" + e.getMessage(); }   // 총자산을 못 만들어도 가계부는 보낸다
        send("[Alfred] 자산 " + Today.date(), y + "년 가계부와 내총자산이에요." + note, files);
        return Map.of("ok", true, "to", mask(to), "files", List.copyOf(files.keySet()));
    }

    /** 몸: 몸관리 도전표 (몸무게 · 주짓수 · 술 · 담배) */
    @PostMapping("/body")
    public Map<String, Object> body() {
        Map<String, byte[]> files = Map.of("몸관리 도전표.xlsx", body.xlsx());
        send("[Alfred] 몸 " + Today.date(), "몸관리 도전표예요. 주짓수 기록도 안에 있어요.", files);
        return Map.of("ok", true, "to", mask(to), "files", List.copyOf(files.keySet()));
    }
}
