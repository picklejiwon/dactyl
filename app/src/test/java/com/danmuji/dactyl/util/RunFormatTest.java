package com.danmuji.dactyl.util;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 * 실행 로그 표시 서식({@link RunFormat}) 단위 테스트.
 */
public class RunFormatTest {

    @Test
    public void statusLabel_mapsAllStatusKeys() {
        assertEquals("완료", RunFormat.statusLabel("COMPLETED"));
        assertEquals("실패", RunFormat.statusLabel("FAILED"));
        assertEquals("중단", RunFormat.statusLabel("STOPPED"));
        assertEquals("중단 · 승인 거절", RunFormat.statusLabel("REJECTED"));
        assertEquals("차단 · 직접 확인", RunFormat.statusLabel("BLOCKED"));
        assertEquals("UNKNOWN", RunFormat.statusLabel("UNKNOWN"));
        assertEquals("", RunFormat.statusLabel(null));
    }

    @Test
    public void statusColorKind_groupsByOutcome() {
        assertEquals("green", RunFormat.statusColorKind("COMPLETED"));
        assertEquals("red", RunFormat.statusColorKind("FAILED"));
        assertEquals("red", RunFormat.statusColorKind("BLOCKED"));
        assertEquals("amber", RunFormat.statusColorKind("STOPPED"));
        assertEquals("amber", RunFormat.statusColorKind("REJECTED"));
        assertEquals("amber", RunFormat.statusColorKind(null));
    }

    @Test
    public void durationText_roundsSecondsWithMinimumOne() {
        assertEquals("11초", RunFormat.durationText(11_200L));
        assertEquals("1초", RunFormat.durationText(400L));
        assertEquals("1초", RunFormat.durationText(0L));
        assertEquals("1초", RunFormat.durationText(-50L));
        assertEquals("180초", RunFormat.durationText(180_000L));
    }

    @Test
    public void metaLine_joinsStatusStepsDurationAndModel() {
        assertEquals("완료 · 4단계 · 11초 · Gemini · gemini-2.5-flash",
                RunFormat.metaLine("COMPLETED", 4, 11_200L, "Gemini · gemini-2.5-flash"));
        assertEquals("중단 · 승인 거절 · 3단계 · 8초",
                RunFormat.metaLine("REJECTED", 3, 8_000L, "  "));
    }

    @Test
    public void timeText_formatsHoursAndMinutes() {
        long now = System.currentTimeMillis();
        assertTrue(RunFormat.timeText(now).matches("\\d{2}:\\d{2}"));
        assertTrue(RunFormat.dateTimeText(now).matches("\\d{2}/\\d{2} \\d{2}:\\d{2}"));
    }
}
