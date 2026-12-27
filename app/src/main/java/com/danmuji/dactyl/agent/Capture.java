package com.danmuji.dactyl.agent;

/**
 * 한 번의 화면 캡처 결과 — 스크린샷(JPEG, 메모리만) + 압축된 접근성 트리 + 화면 상태.
 * 순수 자바 데이터 객체(서비스가 채우고 {@link AgentLoop}가 읽는다).
 *
 * <p>스크린샷 원본은 저장하지 않는다. 이 객체는 한 스텝이 끝나면 버려진다.</p>
 */
public final class Capture {

    /** 축소·JPEG 인코딩한 스크린샷 (메모리에서만 사용) */
    public byte[] jpeg;
    public int imgW;
    public int imgH;
    public int screenW;
    public int screenH;
    /** 압축된 접근성 트리 */
    public TreeCompressor.Result tree;
    public String foregroundPackage = "";
    /** FLAG_SECURE 등 보안 창이라 캡처가 거부됨(오류 코드 6) */
    public boolean secureWindow;
    /** 캡처 자체가 실패 */
    public boolean failed;
    public String error = "";
    public boolean keyguardLocked;
    /** 브라우저처럼 외부 텍스트를 읽는 앱이 현재 화면인지 */
    public boolean externalText;

    public String signature() {
        return tree == null ? "" : tree.signature;
    }

    public static Capture secure() {
        Capture c = new Capture();
        c.secureWindow = true;
        c.error = "이 화면은 보안 창(FLAG_SECURE)이라 볼 수 없어요.";
        return c;
    }

    public static Capture failure(String message) {
        Capture c = new Capture();
        c.failed = true;
        c.error = message == null ? "화면을 캡처하지 못했어요." : message;
        return c;
    }
}
