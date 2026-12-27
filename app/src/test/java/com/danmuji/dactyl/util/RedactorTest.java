package com.danmuji.dactyl.util;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

/**
 * 로그 마스킹({@link Redactor}) 단위 테스트.
 */
public class RedactorTest {

    @Test
    public void mask_hidesAccountNumberButKeepsAmountAndTime() {
        assertEquals("계좌 •••-•••-••••••로 50,000원 이체",
                Redactor.mask("계좌 110-123-456789로 50,000원 이체"));
        assertEquals("알람 6:30 · 29,900원 · 2026",
                Redactor.mask("알람 6:30 · 29,900원 · 2026"));
    }

    @Test
    public void mask_hidesPhoneNumberAndCardNumber() {
        assertEquals("전화 •••-••••-••••", Redactor.mask("전화 010-1234-5678"));
        assertEquals("카드 ••••-••••-••••-••••", Redactor.mask("카드 1234-5678-1234-5678"));
    }

    @Test
    public void mask_hidesLongUnseparatedDigits() {
        assertEquals("번호 •••••••••••••", Redactor.mask("번호 1234567890123"));
        assertEquals("123456", Redactor.mask("123456")); // 6자리는 그대로
    }

    @Test
    public void mask_handlesNullAndEmpty() {
        assertEquals("", Redactor.mask(null));
        assertEquals("", Redactor.mask(""));
        assertEquals("숫자 없음", Redactor.mask("숫자 없음"));
    }

    @Test
    public void truncate_appendsEllipsisAndKeepsShortText() {
        assertEquals("짧은 글", Redactor.truncate("  짧은 글  ", 10));
        assertEquals("abcdef…", Redactor.truncate("abcdefghij", 7));
        assertEquals("…", Redactor.truncate("abcdef", 1));
        assertEquals("", Redactor.truncate(null, 5));
        assertEquals("abc", Redactor.truncate("abc", 0));
    }
}
