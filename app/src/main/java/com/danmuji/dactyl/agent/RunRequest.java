package com.danmuji.dactyl.agent;

/**
 * 한 번의 명령 실행 요청 — 순수 자바.
 */
public final class RunRequest {

    public final String command;
    /** "gemini" 또는 "openai" */
    public final String provider;
    public final String modelName;
    /** 메모리에만 있는 API 키 (저장·로그하지 않음) */
    public final String apiKey;
    /** 로그에 남길 짧은 모델 표시 (예: "Gemini · gemini-2.5-flash") */
    public final String modelLabel;
    public final boolean confirmDelete;
    public final boolean confirmSend;
    public final boolean confirmChange;

    public RunRequest(String command, String provider, String modelName, String apiKey,
                      String modelLabel, boolean confirmDelete, boolean confirmSend, boolean confirmChange) {
        this.command = command;
        this.provider = provider;
        this.modelName = modelName;
        this.apiKey = apiKey;
        this.modelLabel = modelLabel;
        this.confirmDelete = confirmDelete;
        this.confirmSend = confirmSend;
        this.confirmChange = confirmChange;
    }
}
