package com.danmuji.dactyl.agent;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;

/**
 * 프롬프트({@link Prompt}) 단위 테스트.
 */
public class PromptTest {

    @Test
    public void systemPrompt_includesAllActionsAndRiskLabels() {
        String p = Prompt.SYSTEM_PROMPT;
        String[] actions = {"tap", "swipe", "type", "back", "home", "open_app", "wait", "done", "fail"};
        for (String a : actions) {
            assertTrue("action missing: " + a, p.contains("\"action\":\"" + a + "\""));
        }
        String[] risks = {"none", "money", "security", "delete", "send", "change"};
        for (String r : risks) {
            assertTrue("risk missing: " + r, p.contains("risk") && p.contains("- " + r + ":"));
        }
        assertTrue(p.contains("데이터"));
        assertTrue(p.contains("비밀번호"));
        assertTrue(p.contains("인증번호"));
    }

    @Test
    public void buildTurnText_containsRequestScreenHistoryAndTree() {
        String text = Prompt.buildTurnText("알람 6:30 맞춰줘", 3, 15, 120_000L,
                1080, 2340, 591, 1280, "com.sec.android.app.clockpackage",
                "이미지 기준 0~1000 정규화 좌표", Arrays.asList("1. tap (540,1170) — 알람 탭", "2. wait 800ms"),
                "[1] Button \"추가\" clickable (540,1800)");
        assertTrue(text.contains("사용자 명령: 알람 6:30 맞춰줘"));
        assertTrue(text.contains("단계: 3/15 · 남은 시간: 120초"));
        assertTrue(text.contains("화면 크기: 1080x2340 · 전송 이미지: 591x1280"));
        assertTrue(text.contains("현재 앱: com.sec.android.app.clockpackage"));
        assertTrue(text.contains("좌표 규칙: 이미지 기준 0~1000 정규화 좌표"));
        assertTrue(text.contains("- 1. tap (540,1170) — 알람 탭"));
        assertTrue(text.contains("[화면 요소 목록]\n[1] Button \"추가\" clickable (540,1800)"));
    }

    @Test
    public void buildTurnText_showsNoneHistoryAndEmptyTreePlaceholders() {
        String text = Prompt.buildTurnText("현재 화면 요약해 줘", 1, 15, 179_500L,
                1080, 2340, 591, 1280, "", "rule", Collections.<String>emptyList(), "");
        assertTrue(text.contains("[지난 행동]\n(없음)"));
        assertTrue(text.contains("(요소 없음)"));
        assertTrue(text.contains("남은 시간: 179초"));
        assertTrue(text.contains("현재 앱: (알 수 없음)"));
    }

    @Test
    public void buildTurnText_truncatesVeryLongCommand() {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 600; i++) sb.append('가');
        String text = Prompt.buildTurnText(sb.toString(), 1, 15, 0L,
                100, 200, 100, 200, "pkg", "rule", null, null);
        assertTrue(text.contains("…\n단계:"));
        assertFalse(text.contains(sb.toString()));
        assertTrue(text.contains("남은 시간: 0초"));
    }
}
