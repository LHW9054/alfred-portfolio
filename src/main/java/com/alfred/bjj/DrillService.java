package com.alfred.bjj;

import com.alfred.common.Today;
import java.time.LocalDate;
import java.util.*;
import org.springframework.stereotype.Service;

/**
 * 이번 주 드릴 추천. 외부 서비스 없이 내 수련 기록만으로 고른다.
 *  1) 최근 4주 기록에서 주제(가드·탈출·패스·서브미션)별로 몇 번 연습했는지 센다
 *  2) 가장 적게 한 주제를 고른다. 같으면 주차 순서대로 (매주 같은 것만 나오지 않게)
 */
@Service
public class DrillService {
    record Theme(String key, String focus, List<String> words, List<Map<String, String>> drills) {}

    private static final String NOTE = "드릴은 천천히·정확하게. 스파링에서 써 본 뒤 메모에 남기면 다음 추천에 반영돼요.";
    static final int DAYS = 28;

    static final List<Theme> THEMES = List.of(
            new Theme("guard", "가드 지키기와 스윕", List.of("가드", "스윕", "리커버리", "힙범프", "ガード", "スイープ"), List.of(
                    d("가드 리텐션 라이브", "아는 리커버리를 저항 속에서 쓰기", "파트너가 50% 힘으로 패스 → 프레임·각도로 지키기", "1분 × 6"),
                    d("시저 스윕", "클로즈드 가드에서 가장 쉬운 스윕", "깃·소매 그립 → 무릎 방패 → 다리 가위질", "좌우 각 15회"),
                    d("시저 → 힙범프 연결", "하나가 막히면 다음 스윕으로", "상대가 앞으로 오면 바로 힙범프", "좌우 각 10회"))),
            new Theme("escape", "탈출 — 사이드·마운트에서 빠져나오기", List.of("탈출", "브릿지", "엘보", "터틀", "エスケープ"), List.of(
                    d("마운트 브릿지 탈출", "가장 많이 깔리는 자세 탈출", "팔과 같은 쪽 발을 가두고 브릿지로 뒤집기", "좌우 각 10회"),
                    d("엘보-니 탈출", "마운트에서 하프가드로 돌아오기", "팔꿈치로 무릎을 밀며 다리를 빼기", "좌우 각 10회"),
                    d("사이드 프레임 + 새우빼기", "깔렸을 때 공간 만들기", "목·엉덩이에 프레임 → 새우빼기 → 가드 복귀", "좌우 각 10회"))),
            new Theme("pass", "패스 기본 — 무릎 자르기와 자세", List.of("패스", "토레안도", "니 컷", "니 슬라이스", "パス"), List.of(
                    d("니 컷 패스", "가장 기본적인 패스", "무릎을 대각선으로 넣고 언더훅·크로스페이스", "좌우 각 10회"),
                    d("토레안도 패스", "다리를 옆으로 치우고 돌아 들어가기", "바지 무릎을 잡고 밀며 측면으로 이동", "좌우 각 10회"),
                    d("베이스 드릴", "패스 중 스윕 당하지 않기", "파트너가 밀고 당기는 동안 균형 유지", "1분 × 3"))),
            new Theme("submission", "서브미션 연결 — 막히면 다음 기술로", List.of("암바", "트라이앵글", "초크", "기무라", "아메리카나", "腕十字", "三角絞め", "チョーク"), List.of(
                    d("암바 ↔ 트라이앵글 연결", "막히면 다음 기술로", "암바를 방어하면 바로 트라이앵글로 전환", "좌우 각 8회"),
                    d("크로스 칼라 초크", "깃 그립 감각 익히기", "깊은 깃 그립 → 반대 손 → 팔꿈치 당기기", "좌우 각 10회"),
                    d("아메리카나", "위에서 쉬운 마무리", "손목 고정 → L자 → 팔꿈치 들어 올리기", "좌우 각 10회"))));

    private static Map<String, String> d(String name, String why, String how, String reps) {
        return Map.of("name", name, "why", why, "how", how, "reps", reps);
    }

    private final BjjService bjj;

    public DrillService(BjjService bjj) { this.bjj = bjj; }

    public Map<String, Object> week() { return recommend(bjj.sessions(), Today.date()); }

    /** 기록과 날짜만 보고 고르는 순수 함수 (테스트용으로 나눠 둠) */
    static Map<String, Object> recommend(List<Map<String, Object>> sessions, LocalDate today) {
        LocalDate ws = BjjService.weekStart(today), from = today.minusDays(DAYS);
        Map<String, Integer> done = new LinkedHashMap<>();
        for (Theme t : THEMES) {
            int n = 0;
            for (Map<String, Object> s : sessions) {
                if (LocalDate.parse((String) s.get("session_date")).isBefore(from)) continue;
                String text = s.get("techniques") + " " + s.get("memo") + " " + s.get("sparring_note");
                if (t.words().stream().anyMatch(text::contains)) n++;
            }
            done.put(t.key(), n);
        }
        int start = Math.floorMod(ws.toEpochDay() / 7, THEMES.size());
        Theme pick = THEMES.get(start);
        for (int i = 1; i < THEMES.size(); i++) {
            Theme t = THEMES.get((start + i) % THEMES.size());
            if (done.get(t.key()) < done.get(pick.key())) pick = t;
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("weekStart", ws.toString());
        out.put("theme", pick.key());
        out.put("focus", pick.focus());
        out.put("drills", pick.drills());
        out.put("note", NOTE);
        out.put("practiced", done);
        out.put("days", DAYS);
        return out;
    }
}
