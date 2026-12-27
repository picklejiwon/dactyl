package com.danmuji.dactyl.agent;

/**
 * {@link AgentLoop}가 기기(접근성 서비스·오버레이)를 다루는 통로 — 순수 자바 인터페이스.
 * 실제 구현은 {@code DactylAccessibilityService}, 테스트에서는 가짜 구현을 쓴다.
 */
public interface DeviceController {

    /** 화면 캡처(스크린샷 + 압축 트리 + 상태). 실패·보안 창은 Capture의 플래그로 알린다. */
    Capture capture();

    /** THINK 이후 화면이 그대로인지(같은 트리 signature인지) 다시 읽어 확인한다. */
    boolean verifyScreenUnchanged(String signature);

    /** 정책을 통과한 행동을 실제로 실행한다. */
    boolean executeAction(Action action);

    /** 터치 좌표에 펄스 마커를 잠깐 표시 */
    void showTouchMarker(int x, int y);

    /** 상단 상태 알약 표시/갱신 ("닥틸 작업 중 · N/15단계 · ■ 중지") */
    void showStatus(int step, int maxSteps);

    void hideStatus();

    /** 중앙 하단 승인 카드 표시 (버튼 응답은 ConfirmQueue로 들어온다) */
    void showApproval(ApprovalCard card);

    void hideApproval();

    /** 하드 차단·안내 문구를 잠깐 띄운다 (예: "비밀번호 입력은 대신할 수 없어요") */
    void showNotice(String text);
}
