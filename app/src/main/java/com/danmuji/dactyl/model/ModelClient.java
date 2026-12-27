package com.danmuji.dactyl.model;

/**
 * AI 모델 클라이언트 (Gemini / OpenAI) — 순수 자바 인터페이스.
 */
public interface ModelClient {

    /** 모델에게 한 턴을 물어 텍스트 응답(JSON 행동)을 돌려준다. */
    String complete(ModelRequest request) throws ModelException;
}
