package com.danmuji.dactyl.agent;

/**
 * 명령 실행 한 건의 결과 — 순수 자바.
 */
public final class RunResult {

    public enum Status {
        /** done(ok=true) */
        COMPLETED,
        /** fail 또는 실행 오류 */
        FAILED,
        /** 사용자 중지, 시간/단계 제한, 승인 시간초과 */
        STOPPED,
        /** 승인 카드에서 [중단]을 누름 (승인 거절) */
        REJECTED,
        /** 하드 차단(보안 화면·비밀번호·OTP·금융 앱·민감 뷰·잠금 화면) */
        BLOCKED
    }

    public final String command;
    public final String detail;
    public final String modelLabel;
    public final int steps;
    public final long durationMs;
    public final Status status;

    public RunResult(String command, String detail, String modelLabel, int steps, long durationMs, Status status) {
        this.command = command == null ? "" : command;
        this.detail = detail == null ? "" : detail;
        this.modelLabel = modelLabel == null ? "" : modelLabel;
        this.steps = steps;
        this.durationMs = durationMs;
        this.status = status;
    }

    public String statusKey() {
        return status.name();
    }
}
