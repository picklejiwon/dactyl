package com.danmuji.dactyl.agent;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 * 로컬 안전 정책({@link Policy}) 단위 테스트 — 설계 문서 2-5 표 검증.
 */
public class PolicyTest {

    private static PolicyContext.Builder base() {
        return PolicyContext.builder().foregroundPackage("com.example.shop").screenText("[1] Button \"다음\" (100,100)");
    }

    private static Action tapNone() {
        return Action.tap(500, 500, Action.RISK_NONE, "버튼을 누른다");
    }

    @Test
    public void money_alwaysConfirmsEvenWhenAllTogglesAreOff() {
        PolicyContext ctx = base().confirmDelete(false).confirmSend(false).confirmChange(false).build();
        Policy.Decision d = Policy.evaluate(Action.tap(500, 500, Action.RISK_MONEY, "결제하기"), ctx);
        assertEquals(Policy.Outcome.CONFIRM, d.outcome);
        assertTrue(d.hard);
        assertEquals("결제 직전 확인", d.title);
        assertEquals("돈 · 결제", d.badge);
        assertEquals("money", d.risk);
        assertTrue(d.rule.contains("항상 확인"));
        assertEquals("결제하기", d.reason);
    }

    @Test
    public void security_alwaysConfirmsEvenWhenAllTogglesAreOff() {
        PolicyContext ctx = base().confirmDelete(false).confirmSend(false).confirmChange(false).build();
        Policy.Decision d = Policy.evaluate(Action.tap(500, 500, Action.RISK_SECURITY, "권한 변경"), ctx);
        assertEquals(Policy.Outcome.CONFIRM, d.outcome);
        assertTrue(d.hard);
        assertEquals("보안 변경 확인", d.title);
        assertEquals("보안", d.badge);
        assertTrue(d.rule.contains("security"));
    }

    @Test
    public void missingRiskLabel_requiresConfirmation() {
        Policy.Decision d = Policy.evaluate(Action.tap(500, 500, null, ""), base().build());
        assertEquals(Policy.Outcome.CONFIRM, d.outcome);
        assertTrue(d.hard);
        assertEquals("확인 필요", d.title);
        assertEquals("위험 라벨 없음", d.badge);
        assertEquals("이 행동을 진행할까요?", d.reason);
    }

    @Test
    public void delete_respectsToggleAndExternalText() {
        Policy.Decision on = Policy.evaluate(Action.tap(10, 10, Action.RISK_DELETE, "삭제"), base().build());
        assertEquals(Policy.Outcome.CONFIRM, on.outcome);
        assertEquals("삭제 확인", on.title);
        assertFalse(on.hard);

        Policy.Decision off = Policy.evaluate(Action.tap(10, 10, Action.RISK_DELETE, "삭제"),
                base().confirmDelete(false).build());
        assertEquals(Policy.Outcome.ALLOW, off.outcome);

        Policy.Decision external = Policy.evaluate(Action.tap(10, 10, Action.RISK_DELETE, "삭제"),
                base().confirmDelete(false).externalTextSeen(true).build());
        assertEquals(Policy.Outcome.CONFIRM, external.outcome);
        assertTrue(external.hard);
        assertTrue(external.rule.contains("외부 화면"));
    }

    @Test
    public void send_respectsToggleUnlessExternalTextSeen() {
        Policy.Decision on = Policy.evaluate(Action.tap(10, 10, Action.RISK_SEND, "보내기"), base().build());
        assertEquals(Policy.Outcome.CONFIRM, on.outcome);
        assertEquals("전송 확인", on.title);
        assertFalse(on.hard);

        Policy.Decision off = Policy.evaluate(Action.tap(10, 10, Action.RISK_SEND, "보내기"),
                base().confirmSend(false).build());
        assertEquals(Policy.Outcome.ALLOW, off.outcome);

        Policy.Decision external = Policy.evaluate(Action.tap(10, 10, Action.RISK_SEND, "보내기"),
                base().confirmSend(false).externalTextSeen(true).build());
        assertEquals(Policy.Outcome.CONFIRM, external.outcome);
        assertTrue(external.hard);
        assertTrue(external.rule.contains("외부 화면을 읽은 뒤 전송"));
    }

    @Test
    public void change_respectsToggleUnlessExternalTextSeen() {
        Policy.Decision on = Policy.evaluate(Action.tap(10, 10, Action.RISK_CHANGE, "알람 변경"), base().build());
        assertEquals(Policy.Outcome.CONFIRM, on.outcome);
        assertEquals("설정 변경 확인", on.title);

        Policy.Decision off = Policy.evaluate(Action.tap(10, 10, Action.RISK_CHANGE, "알람 변경"),
                base().confirmChange(false).build());
        assertEquals(Policy.Outcome.ALLOW, off.outcome);

        Policy.Decision external = Policy.evaluate(Action.tap(10, 10, Action.RISK_CHANGE, "알람 변경"),
                base().confirmChange(false).externalTextSeen(true).build());
        assertEquals(Policy.Outcome.CONFIRM, external.outcome);
        assertTrue(external.hard);
    }

    @Test
    public void none_isAllowedOnPlainScreen() {
        Policy.Decision d = Policy.evaluate(tapNone(), base().build());
        assertEquals(Policy.Outcome.ALLOW, d.outcome);
        assertEquals("none", d.risk);
    }

    @Test
    public void none_withMoneyKeywordOnScreen_isUpgradedToMoneyConfirm() {
        PolicyContext ctx = base().screenText("[1] Button \"29,900원 결제하기\" clickable (540,1800)").build();
        Policy.Decision d = Policy.evaluate(tapNone(), ctx);
        assertEquals(Policy.Outcome.CONFIRM, d.outcome);
        assertEquals("결제 직전 확인", d.title);
        assertTrue(d.hard);
        assertEquals("money", d.risk);
        assertTrue(d.rule.contains("결제·송금 단어"));
    }

    @Test
    public void none_withDeleteOrSendKeywordOnScreen_isUpgraded() {
        Policy.Decision del = Policy.evaluate(tapNone(), base().screenText("이 항목 삭제").build());
        assertEquals(Policy.Outcome.CONFIRM, del.outcome);
        assertEquals("삭제 확인", del.title);
        assertTrue(del.hard);

        Policy.Decision send = Policy.evaluate(tapNone(), base().screenText("댓글 전송 버튼").build());
        assertEquals(Policy.Outcome.CONFIRM, send.outcome);
        assertEquals("전송 확인", send.title);
        assertTrue(send.hard);
    }

    @Test
    public void keywordUpgrade_appliesOnlyToTapAndType_notSwipe() {
        PolicyContext ctx = base().screenText("결제 수단 선택").build();
        Policy.Decision swipe = Policy.evaluate(Action.swipe(540, 1700, 540, 700, 300, "none", "스크롤"), ctx);
        assertEquals(Policy.Outcome.ALLOW, swipe.outcome);

        Policy.Decision type = Policy.evaluate(Action.typeText("hello", "none", "입력"), ctx);
        assertEquals(Policy.Outcome.CONFIRM, type.outcome);
    }

    @Test
    public void passwordField_typingIsHardBlockedAndHandedToUser() {
        PolicyContext ctx = base().passwordFieldPresent(true).build();
        Policy.Decision d = Policy.evaluate(Action.typeText("secret", "none", "비밀번호 입력"), ctx);
        assertEquals(Policy.Outcome.HAND_TO_USER, d.outcome);
        assertTrue(d.hard);
        assertTrue(d.reason.contains("비밀번호"));
        assertTrue(d.rule.contains("isPassword"));

        // 같은 화면이라도 탭까지 막지는 않는다(입력만 하드 차단).
        Policy.Decision tap = Policy.evaluate(Action.tap(500, 800, "none", "입력칸 선택"), ctx);
        assertEquals(Policy.Outcome.ALLOW, tap.outcome);
    }

    @Test
    public void otp_typingAndSecurityActionAreHardBlocked() {
        PolicyContext ctx = base().otpDetected(true).build();
        Policy.Decision type = Policy.evaluate(Action.typeText("123456", "none", "인증번호 입력"), ctx);
        assertEquals(Policy.Outcome.HAND_TO_USER, type.outcome);
        assertTrue(type.reason.contains("인증번호"));
        assertTrue(type.hard);

        Policy.Decision security = Policy.evaluate(Action.tap(500, 500, Action.RISK_SECURITY, "인증"), ctx);
        assertEquals(Policy.Outcome.HAND_TO_USER, security.outcome);

        assertTrue(Policy.detectOtp("인증번호 6자리를 입력하세요"));
        assertTrue(Policy.detectOtp("Enter verification code"));
        assertTrue(Policy.detectOtp("OTP 발송"));
        assertFalse(Policy.detectOtp("알람 설정"));
        assertFalse(Policy.detectOtp(null));
    }

    @Test
    public void sensitiveView_tapAndTypeAreHardBlocked() {
        PolicyContext ctx = base().sensitiveViewPresent(true).build();
        assertEquals(Policy.Outcome.HAND_TO_USER, Policy.evaluate(tapNone(), ctx).outcome);
        assertEquals(Policy.Outcome.HAND_TO_USER,
                Policy.evaluate(Action.typeText("x", "none", "입력"), ctx).outcome);
        // 스크롤·뒤로가기는 허용
        assertEquals(Policy.Outcome.ALLOW,
                Policy.evaluate(Action.nav(Action.BACK, "none", "뒤로"), ctx).outcome);
    }

    @Test
    public void keyguardLocked_isHandedToUser() {
        Policy.Decision d = Policy.evaluate(tapNone(), base().keyguardLocked(true).build());
        assertEquals(Policy.Outcome.HAND_TO_USER, d.outcome);
        assertTrue(d.reason.contains("잠금"));
        assertTrue(d.hard);
    }

    @Test
    public void hardBlockedFinancialPackages_areBlocked() {
        assertTrue(Policy.isHardBlockedPackage("com.kbstar.kbbank"));
        assertTrue(Policy.isHardBlockedPackage("com.kakaopay.app"));
        assertFalse(Policy.isHardBlockedPackage("com.kakao.talk"));
        assertFalse(Policy.isHardBlockedPackage(null));

        PolicyContext ctx = PolicyContext.builder().foregroundPackage("com.kbstar.kbbank").build();
        Policy.Decision d = Policy.evaluate(tapNone(), ctx);
        assertEquals(Policy.Outcome.BLOCK, d.outcome);
        assertTrue(d.reason.contains("금융·인증 앱"));
        assertTrue(d.hard);
    }

    @Test
    public void openApp_toBlockedPackageIsBlocked_othersAllowed() {
        Policy.Decision blocked = Policy.evaluate(
                Action.openApp("com.kakaopay.app", "none", "결제 앱 열기"), base().build());
        assertEquals(Policy.Outcome.BLOCK, blocked.outcome);
        assertTrue(blocked.reason.contains("열지 않아요"));

        Policy.Decision allowed = Policy.evaluate(
                Action.openApp("com.kakao.talk", "none", "카카오톡 열기"), base().build());
        assertEquals(Policy.Outcome.ALLOW, allowed.outcome);
    }

    @Test
    public void navigationWaitDoneFail_areAlwaysAllowed() {
        PolicyContext ctx = base().screenText("결제 송금 삭제 전송").confirmDelete(false).build();
        assertEquals(Policy.Outcome.ALLOW, Policy.evaluate(Action.nav(Action.BACK, "none", ""), ctx).outcome);
        assertEquals(Policy.Outcome.ALLOW, Policy.evaluate(Action.nav(Action.HOME, "none", ""), ctx).outcome);
        assertEquals(Policy.Outcome.ALLOW, Policy.evaluate(Action.waitMs(500, "none", ""), ctx).outcome);
        assertEquals(Policy.Outcome.ALLOW, Policy.evaluate(Action.done(true, "완료"), ctx).outcome);
        assertEquals(Policy.Outcome.ALLOW, Policy.evaluate(Action.fail("실패"), ctx).outcome);
    }

    @Test
    public void externalTextPackageDetection_onlyBrowsers() {
        assertTrue(Policy.isExternalTextPackage("com.android.chrome"));
        assertTrue(Policy.isExternalTextPackage("com.sec.android.app.sbrowser"));
        assertFalse(Policy.isExternalTextPackage("com.kakao.talk"));
        assertFalse(Policy.isExternalTextPackage("com.example.app"));
        assertFalse(Policy.isExternalTextPackage(null));
    }

    @Test
    public void detectKeywordHelpers() {
        assertTrue(Policy.detectMoneyKeyword("결제하기"));
        assertTrue(Policy.detectMoneyKeyword("해외 송금"));
        assertTrue(Policy.detectDeleteKeyword("계정 탈퇴"));
        assertTrue(Policy.detectSendKeyword("메일 보내기"));
        assertFalse(Policy.detectMoneyKeyword("알람 맞추기"));
        assertFalse(Policy.containsAny(null, Policy.MONEY_KEYWORDS));
        assertFalse(Policy.containsAny("x", null));
    }

    @Test
    public void evaluate_handlesNullInputsSafely() {
        Policy.Decision d = Policy.evaluate(null, base().build());
        assertEquals(Policy.Outcome.BLOCK, d.outcome);
        Policy.Decision d2 = Policy.evaluate(tapNone(), null);
        assertEquals(Policy.Outcome.BLOCK, d2.outcome);
    }

    @Test
    public void evaluate_securityRiskTakesPrecedenceOverPasswordRuleForType() {
        // 비밀번호 칸에 입력하는 행동은 risk=security로 와도 먼저 하드 차단된다.
        PolicyContext ctx = base().passwordFieldPresent(true).build();
        Policy.Decision d = Policy.evaluate(Action.typeText("pw", "security", "비밀번호"), ctx);
        assertEquals(Policy.Outcome.HAND_TO_USER, d.outcome);
    }

    @Test
    public void confirmCard_carriesWhyReason() {
        Policy.Decision d = Policy.evaluate(
                Action.tap(500, 500, Action.RISK_MONEY, "'무선 이어폰 블랙' 29,900원을 결제하려고 해요"),
                base().build());
        assertEquals(Policy.Outcome.CONFIRM, d.outcome);
        assertEquals("'무선 이어폰 블랙' 29,900원을 결제하려고 해요", d.reason);
    }
}
