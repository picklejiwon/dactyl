package com.danmuji.dactyl.model;

/**
 * 모델 한 번 호출에 필요한 입력 — 순수 자바.
 */
public final class ModelRequest {

    public final String provider;
    public final String modelName;
    public final String apiKey;
    public final String systemPrompt;
    public final String userText;
    /** 축소한 스크린샷 JPEG (없으면 텍스트만) */
    public final byte[] jpeg;
    public final int imageWidth;
    public final int imageHeight;

    public ModelRequest(String provider, String modelName, String apiKey, String systemPrompt,
                        String userText, byte[] jpeg, int imageWidth, int imageHeight) {
        this.provider = provider;
        this.modelName = modelName;
        this.apiKey = apiKey;
        this.systemPrompt = systemPrompt;
        this.userText = userText;
        this.jpeg = jpeg;
        this.imageWidth = imageWidth;
        this.imageHeight = imageHeight;
    }
}
