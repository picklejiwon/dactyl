package com.danmuji.dactyl.model;

/**
 * 모델 호출 실패 — 메시지는 그대로 화면·로그에 보여 줄 한국어 안내.
 */
public class ModelException extends Exception {

    /** HTTP 상태 코드 (네트워크 오류·해석 실패는 0) */
    public final int httpCode;

    public ModelException(String message) {
        this(message, 0);
    }

    public ModelException(String message, int httpCode) {
        super(message);
        this.httpCode = httpCode;
    }
}
