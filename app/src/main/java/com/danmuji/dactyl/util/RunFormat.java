package com.danmuji.dactyl.util;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * 실행 로그 표시용 문구 서식 — 순수 자바(단위 테스트 대상).
 */
public final class RunFormat {

    private RunFormat() {
    }

    /** RunResult.Status 이름(또는 DB status 키)을 화면에 보여 줄 한국어 라벨로 바꾼다. */
    public static String statusLabel(String statusKey) {
        if (statusKey == null) return "";
        switch (statusKey) {
            case "COMPLETED": return "완료";
            case "FAILED": return "실패";
            case "STOPPED": return "중단";
            case "REJECTED": return "중단 · 승인 거절";
            case "BLOCKED": return "차단 · 직접 확인";
            default: return statusKey;
        }
    }

    /** 로그 점 색 종류: completed → green, failed/blocked → red, stopped/rejected → amber */
    public static String statusColorKind(String statusKey) {
        if (statusKey == null) return "amber";
        switch (statusKey) {
            case "COMPLETED": return "green";
            case "FAILED":
            case "BLOCKED": return "red";
            default: return "amber";
        }
    }

    /** 소요 시간 — 11.2초 → "11초", 0.4초 → "1초" (최소 1초). */
    public static String durationText(long durationMs) {
        long seconds = Math.max(1L, Math.round(Math.max(0L, durationMs) / 1000.0));
        return seconds + "초";
    }

    /** 로그 한 줄 보조 문구: "완료 · 4단계 · 11초 · Gemini · gemini-2.5-flash" */
    public static String metaLine(String statusKey, int steps, long durationMs, String modelLabel) {
        StringBuilder sb = new StringBuilder();
        sb.append(statusLabel(statusKey));
        sb.append(" · ").append(Math.max(0, steps)).append("단계");
        sb.append(" · ").append(durationText(durationMs));
        if (modelLabel != null && !modelLabel.trim().isEmpty()) {
            sb.append(" · ").append(modelLabel.trim());
        }
        return sb.toString();
    }

    /** 시간 표시 — "08:42" */
    public static String timeText(long createdAt) {
        return new SimpleDateFormat("HH:mm", Locale.KOREA).format(new Date(createdAt));
    }

    /** 날짜+시간 표시 — "12/27 08:42" */
    public static String dateTimeText(long createdAt) {
        return new SimpleDateFormat("MM/dd HH:mm", Locale.KOREA).format(new Date(createdAt));
    }
}
