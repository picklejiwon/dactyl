package com.danmuji.dactyl.store;

import android.content.Context;
import android.content.SharedPreferences;

import com.danmuji.dactyl.update.UpdateInfo;

/**
 * 앱 설정(SharedPreferences) — 모델 선택, 프리셋 4개, 확인 토글, 버전 JSON URL.
 * API 키는 여기 저장하지 않는다({@link KeyVault}가 암호화해 따로 보관).
 */
public final class AppSettings {

    public static final String PROVIDER_GEMINI = "gemini";
    public static final String PROVIDER_OPENAI = "openai";

    private static final String PREFS = "dactyl_settings";

    private final SharedPreferences prefs;

    public AppSettings(Context context) {
        this.prefs = context.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    // ---------------------------------------------------------------- 모델

    public String getProvider() {
        String p = prefs.getString("provider", PROVIDER_GEMINI);
        return PROVIDER_OPENAI.equals(p) ? PROVIDER_OPENAI : PROVIDER_GEMINI;
    }

    public void setProvider(String provider) {
        prefs.edit().putString("provider", PROVIDER_OPENAI.equals(provider) ? PROVIDER_OPENAI : PROVIDER_GEMINI).apply();
    }

    public String getModel(String provider) {
        String def = defaultModel(provider);
        String saved = prefs.getString("model_" + normalizeProvider(provider), "");
        return saved == null || saved.trim().isEmpty() ? def : saved.trim();
    }

    public void setModel(String provider, String model) {
        String m = model == null ? "" : model.trim();
        if (m.isEmpty()) m = defaultModel(provider);
        prefs.edit().putString("model_" + normalizeProvider(provider), m).apply();
    }

    public static String normalizeProvider(String provider) {
        return PROVIDER_OPENAI.equalsIgnoreCase(provider) ? PROVIDER_OPENAI : PROVIDER_GEMINI;
    }

    public static String defaultModel(String provider) {
        return PROVIDER_OPENAI.equalsIgnoreCase(provider) ? "gpt-4o-mini" : "gemini-2.5-flash";
    }

    /** 모델 입력칸의 자동완성 후보 — 실제 호출 가능한 기본값 + 직접 입력 가능 */
    public static String[] modelSuggestions(String provider) {
        if (PROVIDER_OPENAI.equalsIgnoreCase(provider)) {
            return new String[]{"gpt-4o-mini", "gpt-4o", "gpt-4.1-mini", "gpt-4.1"};
        }
        return new String[]{"gemini-2.5-flash", "gemini-2.5-pro", "gemini-2.0-flash", "gemini-2.5-flash-lite"};
    }

    public static String providerLabel(String provider) {
        return PROVIDER_OPENAI.equalsIgnoreCase(provider) ? "OpenAI" : "Gemini";
    }

    // ---------------------------------------------------------------- 프리셋 4개

    public String getPreset(int index) {
        String def = defaultPresets()[clampIndex(index)];
        String saved = prefs.getString("preset_" + clampIndex(index), "");
        return saved == null ? def : saved;
    }

    public void setPreset(int index, String value) {
        String v = value == null ? "" : value.trim();
        if (v.isEmpty()) v = defaultPresets()[clampIndex(index)];
        prefs.edit().putString("preset_" + clampIndex(index), v).apply();
    }

    public static String[] defaultPresets() {
        return new String[]{
                "알람 6:30 맞춰줘",
                "유튜브에서 '고양이 피아노' 검색해 줘",
                "현재 화면 요약해 줘",
                "설정에서 블루투스 켜 줘"
        };
    }

    private static int clampIndex(int i) {
        if (i < 0) return 0;
        if (i > 3) return 3;
        return i;
    }

    // ---------------------------------------------------------------- 실행 전 확인 토글

    public boolean isConfirmDelete() {
        return prefs.getBoolean("confirm_delete", true);
    }

    public void setConfirmDelete(boolean v) {
        prefs.edit().putBoolean("confirm_delete", v).apply();
    }

    public boolean isConfirmSend() {
        return prefs.getBoolean("confirm_send", true);
    }

    public void setConfirmSend(boolean v) {
        prefs.edit().putBoolean("confirm_send", v).apply();
    }

    public boolean isConfirmChange() {
        return prefs.getBoolean("confirm_change", true);
    }

    public void setConfirmChange(boolean v) {
        prefs.edit().putBoolean("confirm_change", v).apply();
    }

    // ---------------------------------------------------------------- 업데이트

    /** 저장된 값이 없으면 이 주소로 업데이트를 확인한다 — 입력칸에도 이 값이 자동으로 채워진다. */
    public static final String DEFAULT_VERSION_URL = UpdateInfo.DEFAULT_VERSION_JSON_URL;

    public String getVersionUrl() {
        String v = prefs.getString("version_url", "");
        if (v == null || v.trim().isEmpty()) return DEFAULT_VERSION_URL;
        return v.trim();
    }

    /** 빈 문자열(또는 null)로 저장하면 다음부터 기본 주소를 다시 쓴다. */
    public void setVersionUrl(String url) {
        prefs.edit().putString("version_url", url == null ? "" : url.trim()).apply();
    }
}
