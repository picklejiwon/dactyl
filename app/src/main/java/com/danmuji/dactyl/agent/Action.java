package com.danmuji.dactyl.agent;

import com.danmuji.dactyl.util.JsonParser;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * 모델이 한 턴에 내는 행동 하나 — 순수 자바(Android 의존 없음, 단위 테스트 대상).
 *
 * <p>모델 응답 JSON 예:</p>
 * <pre>
 * {"action":"tap","x":246,"y":577,"risk":"none","why":"결제하기 버튼을 누른다"}
 * {"action":"swipe","x1":540,"y1":1700,"x2":540,"y2":700,"duration_ms":300,"risk":"none","why":"스크롤"}
 * {"action":"type","text":"고양이 피아노","risk":"none","why":"검색어 입력"}
 * {"action":"back","risk":"none","why":"이전 화면"}
 * {"action":"home","risk":"none","why":"홈으로"}
 * {"action":"open_app","package":"com.kakao.talk","risk":"none","why":"카카오톡 열기"}
 * {"action":"wait","ms":800,"risk":"none","why":"로딩 대기"}
 * {"action":"done","ok":true,"summary":"알람 6:30을 맞췄어요","risk":"none","why":"완료"}
 * {"action":"fail","summary":"할 수 없어요: …","risk":"none","why":"실패"}
 * </pre>
 *
 * <p>좌표는 모델이 준 값 그대로 담는다(정규화 0~1000 또는 이미지 픽셀). 실제 화면 픽셀 변환은
 * {@link VisionProfile#toScreen(Action, String, int, int, int, int)}가 맡는다.</p>
 *
 * <p>{@code risk}가 없거나 알려진 라벨(none/money/security/delete/send/change)이 아니면 {@code null}로
 * 두는데, {@link Policy}는 라벨 없는 행동을 '확인 필요'로 판정한다(안전한 기본값).</p>
 */
public final class Action {

    public static final String TAP = "tap";
    public static final String SWIPE = "swipe";
    public static final String TYPE = "type";
    public static final String BACK = "back";
    public static final String HOME = "home";
    public static final String OPEN_APP = "open_app";
    public static final String WAIT = "wait";
    public static final String DONE = "done";
    public static final String FAIL = "fail";

    public static final String RISK_NONE = "none";
    public static final String RISK_MONEY = "money";
    public static final String RISK_SECURITY = "security";
    public static final String RISK_DELETE = "delete";
    public static final String RISK_SEND = "send";
    public static final String RISK_CHANGE = "change";

    public static final Set<String> TYPES = Collections.unmodifiableSet(new HashSet<>(Arrays.asList(
            TAP, SWIPE, TYPE, BACK, HOME, OPEN_APP, WAIT, DONE, FAIL)));

    public static final Set<String> RISKS = Collections.unmodifiableSet(new HashSet<>(Arrays.asList(
            RISK_NONE, RISK_MONEY, RISK_SECURITY, RISK_DELETE, RISK_SEND, RISK_CHANGE)));

    /** 모델 응답을 행동으로 해석하지 못했을 때 — 메시지는 그대로 로그에 남길 한국어 안내. */
    public static final class ActionException extends Exception {
        public ActionException(String message) {
            super(message);
        }
    }

    public final String type;
    public final int x;
    public final int y;
    public final int x1;
    public final int y1;
    public final int x2;
    public final int y2;
    /** swipe 지속 시간 또는 wait 대기 시간(ms) */
    public final int durationMs;
    public final String text;
    public final String packageName;
    public final String summary;
    public final boolean ok;
    /** none/money/security/delete/send/change 또는 null(라벨 없음·알 수 없음) */
    public final String risk;
    public final String why;

    private Action(String type, int x, int y, int x1, int y1, int x2, int y2, int durationMs,
                   String text, String packageName, String summary, boolean ok, String risk, String why) {
        this.type = type;
        this.x = x;
        this.y = y;
        this.x1 = x1;
        this.y1 = y1;
        this.x2 = x2;
        this.y2 = y2;
        this.durationMs = durationMs;
        this.text = text;
        this.packageName = packageName;
        this.summary = summary;
        this.ok = ok;
        this.risk = risk;
        this.why = why;
    }

    // ---------------------------------------------------------------- 테스트·내부용 생성 도우미

    public static Action tap(int x, int y, String risk, String why) {
        return new Action(TAP, x, y, 0, 0, 0, 0, 0, null, null, null, true, normalizeRisk(risk), clean(why, 240));
    }

    public static Action swipe(int x1, int y1, int x2, int y2, int durationMs, String risk, String why) {
        return new Action(SWIPE, 0, 0, x1, y1, x2, y2, durationMs, null, null, null, true,
                normalizeRisk(risk), clean(why, 240));
    }

    public static Action typeText(String text, String risk, String why) {
        return new Action(TYPE, 0, 0, 0, 0, 0, 0, 0, text, null, null, true, normalizeRisk(risk), clean(why, 240));
    }

    public static Action nav(String type, String risk, String why) {
        return new Action(type, 0, 0, 0, 0, 0, 0, 0, null, null, null, true, normalizeRisk(risk), clean(why, 240));
    }

    public static Action openApp(String packageName, String risk, String why) {
        return new Action(OPEN_APP, 0, 0, 0, 0, 0, 0, 0, null, packageName, null, true,
                normalizeRisk(risk), clean(why, 240));
    }

    public static Action waitMs(int ms, String risk, String why) {
        return new Action(WAIT, 0, 0, 0, 0, 0, 0, ms, null, null, null, true,
                normalizeRisk(risk), clean(why, 240));
    }

    public static Action done(boolean ok, String summary) {
        return new Action(DONE, 0, 0, 0, 0, 0, 0, 0, null, null, clean(summary, 500), ok,
                RISK_NONE, "완료");
    }

    public static Action fail(String summary) {
        return new Action(FAIL, 0, 0, 0, 0, 0, 0, 0, null, null, clean(summary, 500), false,
                RISK_NONE, "실패");
    }

    /** tap 좌표를 바꾼 새 행동 (좌표 변환 결과) */
    public Action withTap(int newX, int newY) {
        return new Action(type, newX, newY, 0, 0, 0, 0, 0, null, null, null, true, risk, why);
    }

    /** swipe 좌표를 바꾼 새 행동 (좌표 변환 결과) */
    public Action withSwipe(int nx1, int ny1, int nx2, int ny2) {
        return new Action(type, 0, 0, nx1, ny1, nx2, ny2, durationMs, null, null, null, true, risk, why);
    }

    // ---------------------------------------------------------------- 파싱

    /** 모델 응답 텍스트(설명·코드 펜스가 섞여도 됨)에서 행동 하나를 해석한다. */
    public static Action parse(String modelText) throws ActionException {
        if (modelText == null || modelText.trim().isEmpty()) {
            throw new ActionException("모델 응답이 비어 있어요.");
        }
        String json = JsonParser.findFirstObject(modelText);
        if (json == null) {
            throw new ActionException("모델 응답에서 JSON 행동을 찾지 못했어요.");
        }
        Map<String, Object> m;
        try {
            m = JsonParser.parseObject(json);
        } catch (IllegalArgumentException e) {
            throw new ActionException("모델 응답 JSON을 해석하지 못했어요.");
        }

        String type = JsonParser.optString(m, "action", null);
        if (type == null || type.trim().isEmpty()) {
            type = JsonParser.optString(m, "type", null);
        }
        if (type == null || type.trim().isEmpty()) {
            throw new ActionException("모델 응답에 action이 없어요.");
        }
        type = type.trim().toLowerCase(Locale.ROOT);
        String risk = normalizeRisk(JsonParser.optString(m, "risk", null));
        String why = clean(JsonParser.optString(m, "why", ""), 240);

        switch (type) {
            case TAP: {
                Integer x = intArg(m, "x");
                Integer y = intArg(m, "y");
                if (x == null || y == null || x < 0 || y < 0) {
                    throw new ActionException("tap에는 x, y 좌표가 필요해요.");
                }
                return new Action(TAP, x, y, 0, 0, 0, 0, 0, null, null, null, true, risk, why);
            }
            case SWIPE: {
                Integer x1 = intArg(m, "x1");
                Integer y1 = intArg(m, "y1");
                Integer x2 = intArg(m, "x2");
                Integer y2 = intArg(m, "y2");
                if (x1 == null || y1 == null || x2 == null || y2 == null
                        || x1 < 0 || y1 < 0 || x2 < 0 || y2 < 0) {
                    throw new ActionException("swipe에는 x1, y1, x2, y2 좌표가 필요해요.");
                }
                int rawDuration = JsonParser.optInt(m, "duration_ms", JsonParser.optInt(m, "duration", 300));
                int duration = clamp(rawDuration, 60, 3000);
                return new Action(SWIPE, 0, 0, x1, y1, x2, y2, duration, null, null, null, true, risk, why);
            }
            case TYPE: {
                String text = JsonParser.optString(m, "text", null);
                if (text == null) {
                    throw new ActionException("type에는 text가 필요해요.");
                }
                if (text.trim().isEmpty()) {
                    throw new ActionException("type의 text가 비어 있어요.");
                }
                if (text.length() > 2000) {
                    text = text.substring(0, 2000);
                }
                return new Action(TYPE, 0, 0, 0, 0, 0, 0, 0, text, null, null, true, risk, why);
            }
            case BACK:
            case HOME: {
                return new Action(type, 0, 0, 0, 0, 0, 0, 0, null, null, null, true, risk, why);
            }
            case OPEN_APP: {
                String pkg = JsonParser.optString(m, "package", null);
                if (pkg == null || pkg.trim().isEmpty()) {
                    pkg = JsonParser.optString(m, "package_name", null);
                }
                if (pkg == null || !isValidPackageName(pkg.trim())) {
                    throw new ActionException("open_app에는 올바른 package 이름이 필요해요.");
                }
                return new Action(OPEN_APP, 0, 0, 0, 0, 0, 0, 0, null, pkg.trim(), null, true, risk, why);
            }
            case WAIT: {
                int ms = clamp(JsonParser.optInt(m, "ms", 800), 100, 10000);
                return new Action(WAIT, 0, 0, 0, 0, 0, 0, ms, null, null, null, true, risk, why);
            }
            case DONE: {
                boolean ok = JsonParser.optBoolean(m, "ok", true);
                String summary = JsonParser.optString(m, "summary", "");
                if (summary.trim().isEmpty()) summary = JsonParser.optString(m, "message", "");
                return new Action(DONE, 0, 0, 0, 0, 0, 0, 0, null, null, clean(summary, 500), ok, risk, why);
            }
            case FAIL: {
                String summary = JsonParser.optString(m, "summary", "");
                if (summary.trim().isEmpty()) summary = JsonParser.optString(m, "reason", "");
                return new Action(FAIL, 0, 0, 0, 0, 0, 0, 0, null, null, clean(summary, 500), false, risk, why);
            }
            default:
                throw new ActionException("알 수 없는 행동이에요: " + type);
        }
    }

    /** 위험 라벨을 아는 값으로 정규화한다. 알 수 없거나 비었으면 null. */
    public static String normalizeRisk(String raw) {
        if (raw == null) return null;
        String r = raw.trim().toLowerCase(Locale.ROOT);
        return RISKS.contains(r) ? r : null;
    }

    /** 패키지명 형식(com.example.app) — 영문/숫자/밑줄 세그먼트 2개 이상. */
    public static boolean isValidPackageName(String pkg) {
        if (pkg == null || pkg.isEmpty() || pkg.length() > 150) return false;
        String[] parts = pkg.split("\\.", -1);
        if (parts.length < 2) return false;
        for (String part : parts) {
            if (part.isEmpty()) return false;
            char first = part.charAt(0);
            if (!((first >= 'a' && first <= 'z') || (first >= 'A' && first <= 'Z'))) return false;
            for (int i = 1; i < part.length(); i++) {
                char c = part.charAt(i);
                boolean okChar = (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z')
                        || (c >= '0' && c <= '9') || c == '_';
                if (!okChar) return false;
            }
        }
        return true;
    }

    /** 로그·승인 카드에 보여 줄 한 줄 요약. */
    public String shortLabel() {
        switch (type) {
            case TAP: return "tap (" + x + "," + y + ")";
            case SWIPE: return "swipe (" + x1 + "," + y1 + "→" + x2 + "," + y2 + ")";
            case TYPE: {
                String t = text == null ? "" : text;
                if (t.length() > 24) t = t.substring(0, 24) + "…";
                return "type \"" + t + "\"";
            }
            case OPEN_APP: return "open_app " + packageName;
            case WAIT: return "wait " + durationMs + "ms";
            case DONE: return summary == null || summary.isEmpty() ? "done" : "done: " + summary;
            case FAIL: return summary == null || summary.isEmpty() ? "fail" : "fail: " + summary;
            default: return type;
        }
    }

    public boolean isTerminal() {
        return DONE.equals(type) || FAIL.equals(type);
    }

    // ---------------------------------------------------------------- 내부 도우미

    private static Integer intArg(Map<String, Object> m, String key) {
        Object v = m.get(key);
        if (v == null) return null;
        int value = JsonParser.asInt(v, Integer.MIN_VALUE);
        if (value == Integer.MIN_VALUE) return null;
        return value;
    }

    private static int clamp(int value, int min, int max) {
        if (value < min) return min;
        if (value > max) return max;
        return value;
    }

    private static String clean(String s, int max) {
        if (s == null) return "";
        String t = s.replace('\n', ' ').replace('\r', ' ').trim();
        while (t.contains("  ")) t = t.replace("  ", " ");
        if (t.length() > max) t = t.substring(0, max);
        return t;
    }
}
