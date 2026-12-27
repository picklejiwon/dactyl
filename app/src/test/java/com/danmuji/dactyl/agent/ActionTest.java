package com.danmuji.dactyl.agent;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import org.junit.Test;

/**
 * 모델 행동 파싱({@link Action}) 단위 테스트.
 */
public class ActionTest {

    @Test
    public void parse_tapWithRiskAndWhy() throws Exception {
        Action a = Action.parse("{\"action\":\"tap\",\"x\":246,\"y\":577,\"risk\":\"none\",\"why\":\"결제하기 버튼을 누른다\"}");
        assertEquals(Action.TAP, a.type);
        assertEquals(246, a.x);
        assertEquals(577, a.y);
        assertEquals(Action.RISK_NONE, a.risk);
        assertEquals("결제하기 버튼을 누른다", a.why);
    }

    @Test
    public void parse_missingOrUnknownRisk_becomesNull() throws Exception {
        assertNull(Action.parse("{\"action\":\"tap\",\"x\":1,\"y\":2}").risk);
        assertNull(Action.parse("{\"action\":\"tap\",\"x\":1,\"y\":2,\"risk\":\"danger\"}").risk);
        assertEquals(Action.RISK_MONEY, Action.normalizeRisk(" MONEY "));
        assertNull(Action.normalizeRisk(null));
    }

    @Test
    public void parse_tapAcceptsNumericStringsAndFloats() throws Exception {
        Action a = Action.parse("{\"action\":\"tap\",\"x\":\"120\",\"y\":88.6}");
        assertEquals(120, a.x);
        assertEquals(89, a.y);
    }

    @Test
    public void parse_tapMissingOrNegativeCoords_isRejected() {
        try {
            Action.parse("{\"action\":\"tap\",\"x\":100}");
            fail("y is required");
        } catch (Action.ActionException e) {
            assertTrue(e.getMessage().contains("좌표"));
        }
        try {
            Action.parse("{\"action\":\"tap\",\"x\":-1,\"y\":10}");
            fail("negative x must be rejected");
        } catch (Action.ActionException e) {
            assertTrue(e.getMessage().contains("좌표"));
        }
    }

    @Test
    public void parse_swipeAppliesDefaultAndClampedDuration() throws Exception {
        Action def = Action.parse("{\"action\":\"swipe\",\"x1\":540,\"y1\":1700,\"x2\":540,\"y2\":700,\"risk\":\"none\"}");
        assertEquals(Action.SWIPE, def.type);
        assertEquals(540, def.x1);
        assertEquals(1700, def.y1);
        assertEquals(540, def.x2);
        assertEquals(700, def.y2);
        assertEquals(300, def.durationMs);

        assertEquals(60, Action.parse("{\"action\":\"swipe\",\"x1\":0,\"y1\":0,\"x2\":1,\"y2\":1,\"duration_ms\":5}").durationMs);
        assertEquals(3000, Action.parse("{\"action\":\"swipe\",\"x1\":0,\"y1\":0,\"x2\":1,\"y2\":1,\"duration_ms\":99999}").durationMs);
        assertEquals(450, Action.parse("{\"action\":\"swipe\",\"x1\":0,\"y1\":0,\"x2\":1,\"y2\":1,\"duration\":450}").durationMs);
    }

    @Test
    public void parse_swipeMissingCoords_isRejected() {
        try {
            Action.parse("{\"action\":\"swipe\",\"x1\":0,\"y1\":0,\"x2\":1}");
            fail("y2 is required");
        } catch (Action.ActionException e) {
            assertTrue(e.getMessage().contains("swipe"));
        }
    }

    @Test
    public void parse_typeTextAndRejectsEmptyText() throws Exception {
        Action a = Action.parse("{\"action\":\"type\",\"text\":\"고양이 피아노\",\"risk\":\"none\",\"why\":\"검색어 입력\"}");
        assertEquals(Action.TYPE, a.type);
        assertEquals("고양이 피아노", a.text);

        try {
            Action.parse("{\"action\":\"type\",\"text\":\"   \"}");
            fail("blank text must be rejected");
        } catch (Action.ActionException e) {
            assertTrue(e.getMessage().contains("text"));
        }
        try {
            Action.parse("{\"action\":\"type\"}");
            fail("missing text must be rejected");
        } catch (Action.ActionException e) {
            assertTrue(e.getMessage().contains("text"));
        }
    }

    @Test
    public void parse_typeTruncatesVeryLongText() throws Exception {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 2500; i++) sb.append('a');
        Action a = Action.parse("{\"action\":\"type\",\"text\":\"" + sb + "\"}");
        assertEquals(2000, a.text.length());
    }

    @Test
    public void parse_backAndHome() throws Exception {
        assertEquals(Action.BACK, Action.parse("{\"action\":\"back\",\"risk\":\"none\"}").type);
        assertEquals(Action.HOME, Action.parse("{\"action\":\"home\"}").type);
    }

    @Test
    public void parse_openAppValidatesPackageName() throws Exception {
        Action a = Action.parse("{\"action\":\"open_app\",\"package\":\"com.kakao.talk\",\"risk\":\"none\",\"why\":\"카카오톡 열기\"}");
        assertEquals(Action.OPEN_APP, a.type);
        assertEquals("com.kakao.talk", a.packageName);

        Action alias = Action.parse("{\"action\":\"open_app\",\"package_name\":\"com.google.android.youtube\"}");
        assertEquals("com.google.android.youtube", alias.packageName);

        String[] bad = {"nodot", "com..app", "1com.app", "com.app name", "", "com/app"};
        for (String pkg : bad) {
            try {
                Action.parse("{\"action\":\"open_app\",\"package\":\"" + pkg + "\"}");
                fail("should reject package: " + pkg);
            } catch (Action.ActionException e) {
                assertTrue(e.getMessage().contains("package"));
            }
        }
        assertFalse(Action.isValidPackageName(null));
        assertTrue(Action.isValidPackageName("com.sec.android.app.clockpackage"));
    }

    @Test
    public void parse_waitDefaultsAndClamps() throws Exception {
        assertEquals(800, Action.parse("{\"action\":\"wait\"}").durationMs);
        assertEquals(100, Action.parse("{\"action\":\"wait\",\"ms\":1}").durationMs);
        assertEquals(10000, Action.parse("{\"action\":\"wait\",\"ms\":60000}").durationMs);
        assertEquals(1500, Action.parse("{\"action\":\"wait\",\"ms\":1500}").durationMs);
    }

    @Test
    public void parse_doneAndFailVariants() throws Exception {
        Action done = Action.parse("{\"action\":\"done\",\"ok\":true,\"summary\":\"알람 6:30을 맞췄어요\",\"risk\":\"none\"}");
        assertEquals(Action.DONE, done.type);
        assertTrue(done.ok);
        assertEquals("알람 6:30을 맞췄어요", done.summary);

        Action doneDefault = Action.parse("{\"action\":\"done\",\"message\":\"끝났어요\"}");
        assertTrue(doneDefault.ok);
        assertEquals("끝났어요", doneDefault.summary);

        Action notOk = Action.parse("{\"action\":\"done\",\"ok\":false,\"summary\":\"실패\"}");
        assertFalse(notOk.ok);

        Action fail = Action.parse("{\"action\":\"fail\",\"reason\":\"메뉴가 없어요\"}");
        assertEquals(Action.FAIL, fail.type);
        assertEquals("메뉴가 없어요", fail.summary);
        assertTrue(fail.isTerminal());
        assertTrue(done.isTerminal());
    }

    @Test
    public void parse_extractsFromCodeFenceAndAcceptsTypeAlias() throws Exception {
        Action a = Action.parse("```json\n{\"type\":\"back\",\"risk\":\"none\"}\n```");
        assertEquals(Action.BACK, a.type);
        Action b = Action.parse("결과: {\"action\":\"wait\",\"ms\":300} 입니다");
        assertEquals(Action.WAIT, b.type);
    }

    @Test
    public void parse_errorsForMissingJsonUnknownActionAndBadJson() {
        try {
            Action.parse("아무 텍스트");
            fail("no json");
        } catch (Action.ActionException e) {
            assertTrue(e.getMessage().contains("JSON"));
        }
        try {
            Action.parse("{\"action\":\"fly\"}");
            fail("unknown action");
        } catch (Action.ActionException e) {
            assertTrue(e.getMessage().contains("알 수 없는 행동"));
        }
        try {
            Action.parse("{\"x\":1}");
            fail("missing action");
        } catch (Action.ActionException e) {
            assertTrue(e.getMessage().contains("action"));
        }
        try {
            Action.parse("{\"action\":");
            fail("broken json");
        } catch (Action.ActionException e) {
            assertTrue(e.getMessage().contains("JSON"));
        }
        try {
            Action.parse("   ");
            fail("empty response");
        } catch (Action.ActionException e) {
            assertTrue(e.getMessage().contains("비어"));
        }
    }

    @Test
    public void shortLabel_describesEachAction() {
        assertEquals("tap (246,577)", Action.tap(246, 577, "none", "").shortLabel());
        assertEquals("swipe (540,1700→540,700)", Action.swipe(540, 1700, 540, 700, 300, "none", "").shortLabel());
        assertEquals("type \"고양이\"", Action.typeText("고양이", "none", "").shortLabel());
        assertEquals("back", Action.nav(Action.BACK, "none", "").shortLabel());
        assertEquals("open_app com.kakao.talk", Action.openApp("com.kakao.talk", "none", "").shortLabel());
        assertEquals("wait 800ms", Action.waitMs(800, "none", "").shortLabel());
        assertEquals("done: 끝", Action.done(true, "끝").shortLabel());
        assertEquals("fail: 안 돼요", Action.fail("안 돼요").shortLabel());
        assertEquals("type \"123456789012345678901234…\"",
                Action.typeText("123456789012345678901234567890", "none", "").shortLabel());
    }

    @Test
    public void withTapAndSwipe_replaceCoordinatesOnly() {
        Action tap = Action.tap(10, 20, "money", "결제");
        Action moved = tap.withTap(540, 1170);
        assertEquals(540, moved.x);
        assertEquals(1170, moved.y);
        assertEquals("money", moved.risk);
        assertEquals("결제", moved.why);

        Action swipe = Action.swipe(1, 2, 3, 4, 300, "none", "스크롤");
        Action movedSwipe = swipe.withSwipe(5, 6, 7, 8);
        assertEquals(5, movedSwipe.x1);
        assertEquals(8, movedSwipe.y2);
        assertEquals(300, movedSwipe.durationMs);
        assertEquals("스크롤", movedSwipe.why);
    }
}
