package com.danmuji.dactyl.model;

/**
 * 모델 API HTTP 오류를 사용자에게 보여 줄 한국어 안내로 바꾼다 — 순수 자바(단위 테스트 대상).
 */
public final class ModelErrors {

    private ModelErrors() {
    }

    public static String describeHttpError(int code, String serverMessage) {
        String detail = serverMessage == null ? "" : serverMessage.trim().replace('\n', ' ');
        if (detail.length() > 200) detail = detail.substring(0, 200) + "…";
        String base;
        switch (code) {
            case 400:
                base = "요청이 올바르지 않아요 (HTTP 400). 모델 이름과 입력을 확인해 주세요.";
                break;
            case 401:
                base = "API 키가 올바르지 않아요 (HTTP 401). 키를 다시 확인해 주세요.";
                break;
            case 403:
                base = "API 키에 권한이 없거나 이 모델을 쓸 수 없어요 (HTTP 403).";
                break;
            case 404:
                base = "모델 이름을 찾지 못했어요 (HTTP 404). 모델명을 확인해 주세요.";
                break;
            case 429:
                base = "사용량 한도나 요청 제한에 걸렸어요 (HTTP 429). 잠시 후 다시 시도해 주세요.";
                break;
            case 500:
            case 502:
            case 503:
            case 504:
                base = "모델 서버가 잠시 응답하지 않아요 (HTTP " + code + "). 잠시 후 다시 시도해 주세요.";
                break;
            default:
                base = "모델 서버가 응답하지 않았어요 (HTTP " + code + "). 잠시 후 다시 시도해 주세요.";
        }
        return detail.isEmpty() ? base : base + " [" + detail + "]";
    }

    /** 연결 실패·시간 초과 같은 IOException을 안내 문구로 바꾼다. */
    public static String describeNetworkError(Throwable error) {
        String detail = error == null || error.getMessage() == null ? "" : error.getMessage().trim();
        String base = "모델 서버에 연결하지 못했어요. 인터넷 연결을 확인한 뒤 다시 시도해 주세요.";
        if (detail.isEmpty()) return base;
        if (detail.length() > 120) detail = detail.substring(0, 120) + "…";
        return base + " (" + detail + ")";
    }
}
