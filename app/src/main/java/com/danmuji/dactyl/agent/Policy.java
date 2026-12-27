package com.danmuji.dactyl.agent;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * 로컬 안전 정책 — 모델이 붙인 위험 라벨과 액션을 앱이 최종 판정한다. 순수 자바(단위 테스트 대상).
 *
 * <p>설계 문서(2026-12-27) 2-5 표를 그대로 구현한 것:</p>
 * <ul>
 *   <li><b>money / security</b>: 무조건 승인 카드로 일시정지. 설정으로 끌 수 없다.</li>
 *   <li><b>비밀번호 입력 필드(isPassword)·OTP 감지·민감 뷰·잠금 화면·금융/인증 앱</b>: 하드 차단하고
 *       사용자에게 넘긴다({@link Outcome#HAND_TO_USER} / {@link Outcome#BLOCK}).</li>
 *   <li><b>delete / send / change</b>: 설정 토글이 켜져 있으면 승인 카드. 꺼져 있어도 외부 화면(브라우저)을
 *       읽은 뒤의 행동이면 항상 확인한다(간접 프롬프트 인젝션 방어).</li>
 *   <li><b>라벨 없음/알 수 없음</b>: 확인 카드(안전한 기본값).</li>
 *   <li><b>none</b>: 바로 실행. 단 화면에 결제·송금·삭제·전송 단어가 보이면 라벨이 none이어도 확인으로 상향.</li>
 * </ul>
 */
public final class Policy {

    public enum Outcome {
        /** 바로 실행 */
        ALLOW,
        /** 일시정지 후 승인 카드 — 사용자가 [계속 진행]을 눌러야 실행 */
        CONFIRM,
        /** 하드 차단 — 실행하지 않고 사용자에게 화면을 넘김 */
        HAND_TO_USER,
        /** 하드 차단 — 실행하지 않고 중단 */
        BLOCK
    }

    /** 판정 결과 */
    public static final class Decision {
        public final Outcome outcome;
        public final String title;
        public final String badge;
        public final String rule;
        public final String reason;
        /** 상향·정규화된 최종 위험 라벨 */
        public final String risk;
        /** 설정·모델과 무관하게 지켜지는 규칙인지(끌 수 없음) */
        public final boolean hard;

        Decision(Outcome outcome, String title, String badge, String rule, String reason,
                 String risk, boolean hard) {
            this.outcome = outcome;
            this.title = title;
            this.badge = badge;
            this.rule = rule;
            this.reason = reason;
            this.risk = risk;
            this.hard = hard;
        }
    }

    // 화면 단어 상향 규칙 (설계 2-5)
    static final String[] MONEY_KEYWORDS = {"결제", "송금", "이체", "승인"};
    static final String[] DELETE_KEYWORDS = {"삭제", "초기화", "해지", "탈퇴"};
    static final String[] SEND_KEYWORDS = {"보내기", "전송", "게시", "공유하기"};

    static final String[] OTP_KEYWORDS = {
            "인증번호", "인증 코드", "인증코드", "일회용 비밀번호", "보안코드",
            "otp", "verification code", "one-time code", "one time password"
    };

    /** 금융·인증·결제 앱 — 자동 조작하지 않는다(하드 차단). 패키지명은 예시 목록이며 기기/버전에 따라 다를 수 있다. */
    static final List<String> HARD_BLOCKED_PACKAGES = Collections.unmodifiableList(Arrays.asList(
            // 은행
            "com.kbstar.kbbank", "com.ibk.neobanking", "com.wooribank.smart.npib",
            "com.shinhan.sbanking", "com.kakaobank.channel", "com.kbankwith.smartbank",
            "com.epost.psf.sdsi", "com.nh.smartbanking", "com.sc.bankapp", "com.hanabank.mobile",
            // 카드
            "com.kbcard.cxh.appcard", "com.hanacard.mobilecard", "com.shinhancard.smartshinhan",
            "com.samsungcard.smartapp", "com.lottecard.lotteapp", "com.nhcard.nhcard",
            // 간편결제·지갑
            "com.samsung.android.spay", "com.kakaopay.app", "com.naverfin.paynow",
            "com.google.android.apps.walletnfcrel", "viva.republica.toss",
            // 인증서·보안
            "com.kica.kmcert", "com.softforum.xecuremgr", "com.kica.tb",
            // 정부·공공 인증
            "com.minwon24.mobile", "kr.go.minwon.mobile", "com.kr.gov.minwon24"
    ));

    /** 외부 텍스트를 읽는 앱(브라우저) — 이 화면을 읽은 뒤의 전송·결제·설정 변경은 항상 확인한다. */
    static final List<String> EXTERNAL_TEXT_PACKAGES = Collections.unmodifiableList(Arrays.asList(
            "com.android.chrome", "com.sec.android.app.sbrowser", "org.mozilla.firefox",
            "com.microsoft.emmx", "com.brave.browser"
    ));

    private static final Set<String> HARD_BLOCKED_SET =
            Collections.unmodifiableSet(new HashSet<>(HARD_BLOCKED_PACKAGES));
    private static final Set<String> EXTERNAL_TEXT_SET =
            Collections.unmodifiableSet(new HashSet<>(EXTERNAL_TEXT_PACKAGES));

    private Policy() {
    }

    // ---------------------------------------------------------------- 판정

    public static Decision evaluate(Action a, PolicyContext c) {
        if (a == null || c == null) {
            return block("확인할 수 없는 행동이라 멈췄어요.", "확인 불가", "정책 입력이 없어요");
        }
        String type = a.type;
        String why = (a.why == null || a.why.trim().isEmpty()) ? "이 행동을 진행할까요?" : a.why;

        // 잠금 화면은 조작하지 않는다.
        if (c.keyguardLocked) {
            return hand("잠금 화면은 직접 풀어 주세요.", "잠금 화면", "잠금 상태에서는 조작하지 않아요");
        }
        // 금융·인증·결제 앱은 하드 차단.
        if (isHardBlockedPackage(c.foregroundPackage)) {
            return block("금융·인증 앱은 자동 조작하지 않아요. 직접 사용해 주세요.",
                    "금융·인증 앱", "차단 목록의 앱(" + c.foregroundPackage + ")은 조작하지 않아요");
        }
        if (Action.OPEN_APP.equals(type) && isHardBlockedPackage(a.packageName)) {
            return block("금융·인증 앱은 닥틸이 열지 않아요. 직접 열어 주세요.",
                    "금융·인증 앱", "차단 목록의 앱(" + a.packageName + ")은 열지 않아요");
        }

        // 종료·내비게이션·대기는 그대로 허용.
        if (Action.DONE.equals(type) || Action.FAIL.equals(type)) {
            return allow(a.risk == null ? Action.RISK_NONE : a.risk, why);
        }
        if (Action.BACK.equals(type) || Action.HOME.equals(type) || Action.WAIT.equals(type)) {
            return allow(a.risk == null ? Action.RISK_NONE : a.risk, why);
        }

        // 하드 차단: 민감 뷰·비밀번호·OTP
        if (c.sensitiveViewPresent && (Action.TAP.equals(type) || Action.TYPE.equals(type))) {
            return hand("민감 표시된 화면 요소는 다룰 수 없어요. 직접 해 주세요.",
                    "민감 화면", "accessibilityDataSensitive 뷰는 조작하지 않아요");
        }
        if (Action.TYPE.equals(type)) {
            if (c.passwordFieldPresent) {
                return hand("비밀번호 입력은 대신할 수 없어요. 직접 입력해 주세요.",
                        "비밀번호", "비밀번호 입력 필드(isPassword)에는 입력하지 않아요");
            }
            if (c.otpDetected) {
                return hand("인증번호(OTP)는 대신 입력할 수 없어요. 직접 입력해 주세요.",
                        "OTP", "OTP 감지: 자동 입력을 차단했어요");
            }
        }
        if (c.otpDetected && Action.RISK_SECURITY.equals(a.risk)) {
            return hand("인증번호(OTP) 화면은 직접 진행해 주세요.",
                    "OTP", "OTP 감지: 보안 관련 행동을 차단했어요");
        }

        // 위험 라벨이 없거나 알 수 없음 → 확인 카드 (안전한 기본값)
        if (a.risk == null) {
            return confirm("확인 필요", "위험 라벨 없음",
                    "모델이 위험 라벨을 붙이지 않아 확인해요", why, null, true);
        }

        switch (a.risk) {
            case Action.RISK_MONEY:
                return confirm("결제 직전 확인", "돈 · 결제",
                        "위험 라벨 money · 규칙: 항상 확인", why, Action.RISK_MONEY, true);
            case Action.RISK_SECURITY:
                return confirm("보안 변경 확인", "보안",
                        "위험 라벨 security · 규칙: 항상 확인", why, Action.RISK_SECURITY, true);
            case Action.RISK_DELETE:
                if (!c.confirmDelete && !c.externalTextSeen) {
                    return allow(Action.RISK_DELETE, why);
                }
                return confirm("삭제 확인", "삭제",
                        c.externalTextSeen ? "외부 화면을 읽은 뒤 삭제 → 항상 확인"
                                : "위험 라벨 delete · 규칙: 삭제 전 확인",
                        why, Action.RISK_DELETE, c.externalTextSeen);
            case Action.RISK_SEND:
                if (c.externalTextSeen) {
                    return confirm("전송 확인", "전송",
                            "외부 화면을 읽은 뒤 전송 → 항상 확인", why, Action.RISK_SEND, true);
                }
                if (!c.confirmSend) return allow(Action.RISK_SEND, why);
                return confirm("전송 확인", "전송",
                        "위험 라벨 send · 규칙: 전송 전 확인", why, Action.RISK_SEND, false);
            case Action.RISK_CHANGE:
                if (c.externalTextSeen) {
                    return confirm("설정 변경 확인", "설정 변경",
                            "외부 화면을 읽은 뒤 설정 변경 → 항상 확인", why, Action.RISK_CHANGE, true);
                }
                if (!c.confirmChange) return allow(Action.RISK_CHANGE, why);
                return confirm("설정 변경 확인", "설정 변경",
                        "위험 라벨 change · 규칙: 설정 변경 전 확인", why, Action.RISK_CHANGE, false);
            case Action.RISK_NONE:
            default:
                // 화면 단어 상향 규칙 — 모델이 none이라고 해도 위험 단어가 보이면 확인한다.
                if (Action.TAP.equals(type) || Action.TYPE.equals(type)) {
                    if (containsAny(c.screenText, MONEY_KEYWORDS)) {
                        return confirm("결제 직전 확인", "돈 · 결제",
                                "화면에 결제·송금 단어가 보여 → 확인", why, Action.RISK_MONEY, true);
                    }
                    if (containsAny(c.screenText, DELETE_KEYWORDS)) {
                        return confirm("삭제 확인", "삭제",
                                "화면에 삭제 단어가 보여 → 확인", why, Action.RISK_DELETE, true);
                    }
                    if (containsAny(c.screenText, SEND_KEYWORDS)) {
                        return confirm("전송 확인", "전송",
                                "화면에 전송 단어가 보여 → 확인", why, Action.RISK_SEND, true);
                    }
                }
                return allow(Action.RISK_NONE, why);
        }
    }

    // ---------------------------------------------------------------- 탐지 도우미

    public static boolean detectOtp(String screenText) {
        return containsAny(screenText, OTP_KEYWORDS);
    }

    public static boolean detectMoneyKeyword(String screenText) {
        return containsAny(screenText, MONEY_KEYWORDS);
    }

    public static boolean detectDeleteKeyword(String screenText) {
        return containsAny(screenText, DELETE_KEYWORDS);
    }

    public static boolean detectSendKeyword(String screenText) {
        return containsAny(screenText, SEND_KEYWORDS);
    }

    public static boolean containsAny(String text, String[] keywords) {
        if (text == null || text.isEmpty() || keywords == null) return false;
        String lower = text.toLowerCase(Locale.ROOT);
        for (String k : keywords) {
            if (k != null && !k.isEmpty() && lower.contains(k.toLowerCase(Locale.ROOT))) return true;
        }
        return false;
    }

    public static boolean isHardBlockedPackage(String pkg) {
        return pkg != null && HARD_BLOCKED_SET.contains(pkg.trim());
    }

    public static boolean isExternalTextPackage(String pkg) {
        return pkg != null && EXTERNAL_TEXT_SET.contains(pkg.trim());
    }

    // ---------------------------------------------------------------- 내부 생성 도우미

    private static Decision allow(String risk, String why) {
        return new Decision(Outcome.ALLOW, "", "", "바로 실행", why, risk, false);
    }

    private static Decision confirm(String title, String badge, String rule, String why,
                                    String risk, boolean hard) {
        return new Decision(Outcome.CONFIRM, title, badge, rule, why, risk, hard);
    }

    private static Decision hand(String reason, String badge, String rule) {
        return new Decision(Outcome.HAND_TO_USER, "직접 해 주세요", badge, rule, reason, null, true);
    }

    private static Decision block(String reason, String badge, String rule) {
        return new Decision(Outcome.BLOCK, "자동 조작 중단", badge, rule, reason, null, true);
    }
}
