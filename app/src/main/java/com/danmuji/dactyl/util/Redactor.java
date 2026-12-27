package com.danmuji.dactyl.util;

/**
 * 실행 로그에 저장하기 전에 민감한 숫자 문자열(계좌번호·카드번호·전화번호 등)을 가린다.
 * 순수 자바 — 단위 테스트 대상.
 *
 * <p>하이픈·공백으로 구분된 7자리 이상 연속 숫자 묶음만 가린다. 금액(예: {@code 29,900원})이나
 * 시간(예: {@code 6:30})은 쉼표·콜론 때문에 묶음이 5자리 이하라 그대로 남는다.</p>
 */
public final class Redactor {

    private Redactor() {
    }

    /** 로그에 남기면 안 되는 긴 숫자 묶음을 불릿으로 바꾼다. */
    public static String mask(String text) {
        if (text == null) return "";
        StringBuilder out = new StringBuilder(text.length());
        int i = 0;
        int n = text.length();
        while (i < n) {
            char c = text.charAt(i);
            if (isDigit(c)) {
                int start = i;
                int digitCount = 0;
                int lastDigitPos = i;
                while (i < n && (isDigit(text.charAt(i)) || text.charAt(i) == '-' || text.charAt(i) == ' ')) {
                    if (isDigit(text.charAt(i))) {
                        digitCount++;
                        lastDigitPos = i;
                    }
                    i++;
                }
                // 마지막 숫자 뒤에 붙은 구분자(공백·하이픈)는 원래 자리로 돌려준다.
                int end = lastDigitPos + 1;
                if (digitCount >= 7) {
                    for (int k = start; k < end; k++) {
                        char d = text.charAt(k);
                        out.append(isDigit(d) ? '•' : d);
                    }
                } else {
                    out.append(text, start, end);
                }
                if (end < i) {
                    out.append(text, end, i);
                }
            } else {
                out.append(c);
                i++;
            }
        }
        return out.toString();
    }

    /** 문자열을 max 글자에서 자르고 말줄임표를 붙인다. */
    public static String truncate(String text, int max) {
        if (text == null) return "";
        String t = text.trim();
        if (max <= 0 || t.length() <= max) return t;
        if (max <= 1) return "…";
        return t.substring(0, max - 1) + "…";
    }

    private static boolean isDigit(char c) {
        return c >= '0' && c <= '9';
    }
}
