package com.danmuji.dactyl.agent;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 * 모델별 좌표 변환({@link VisionProfile}) 단위 테스트.
 */
public class VisionProfileTest {

    @Test
    public void modeFor_selectsByProvider() {
        assertEquals(VisionProfile.CoordMode.NORMALIZED_1000, VisionProfile.modeFor("gemini"));
        assertEquals(VisionProfile.CoordMode.NORMALIZED_1000, VisionProfile.modeFor("GEMINI"));
        assertEquals(VisionProfile.CoordMode.IMAGE_PIXELS, VisionProfile.modeFor("openai"));
        assertEquals(VisionProfile.CoordMode.NORMALIZED_1000, VisionProfile.modeFor(null));
        assertEquals(VisionProfile.CoordMode.NORMALIZED_1000, VisionProfile.modeFor("other"));
    }

    @Test
    public void ruleText_mentionsCoordinateSpace() {
        String gemini = VisionProfile.ruleText("gemini", 591, 1280);
        assertTrue(gemini.contains("0~1000"));
        String openai = VisionProfile.ruleText("openai", 591, 1280);
        assertTrue(openai.contains("591x1280"));
        assertTrue(openai.contains("픽셀"));
    }

    @Test
    public void toScreen_normalized1000_mapsAndClamps() {
        assertArrayEquals(new int[]{540, 1170},
                VisionProfile.toScreen(500, 500, VisionProfile.CoordMode.NORMALIZED_1000, 591, 1280, 1080, 2340));
        assertArrayEquals(new int[]{0, 0},
                VisionProfile.toScreen(0, 0, VisionProfile.CoordMode.NORMALIZED_1000, 591, 1280, 1080, 2340));
        assertArrayEquals(new int[]{1079, 2339},
                VisionProfile.toScreen(1000, 1000, VisionProfile.CoordMode.NORMALIZED_1000, 591, 1280, 1080, 2340));
        assertArrayEquals(new int[]{0, 0},
                VisionProfile.toScreen(-50, -10, VisionProfile.CoordMode.NORMALIZED_1000, 591, 1280, 1080, 2340));
        assertArrayEquals(new int[]{1079, 2339},
                VisionProfile.toScreen(1500, 1500, VisionProfile.CoordMode.NORMALIZED_1000, 591, 1280, 1080, 2340));
    }

    @Test
    public void toScreen_imagePixels_scalesToScreen() {
        assertArrayEquals(new int[]{540, 1170},
                VisionProfile.toScreen(295, 640, VisionProfile.CoordMode.IMAGE_PIXELS, 590, 1280, 1080, 2340));
        // 이미지 크기를 모르면 원본 값을 그대로 쓴다(최소한 막히지는 않게).
        assertArrayEquals(new int[]{500, 600},
                VisionProfile.toScreen(500, 600, VisionProfile.CoordMode.IMAGE_PIXELS, 0, 0, 1080, 2340));
    }

    @Test
    public void toScreen_mapsTapAndSwipeActionsOnly() {
        Action tap = Action.tap(500, 500, "none", "탭");
        Action mapped = VisionProfile.toScreen(tap, "gemini", 591, 1280, 1080, 2340);
        assertEquals(540, mapped.x);
        assertEquals(1170, mapped.y);
        assertEquals("none", mapped.risk);
        assertEquals("탭", mapped.why);

        Action swipe = Action.swipe(295, 700, 295, 300, 250, "none", "스크롤");
        Action mappedSwipe = VisionProfile.toScreen(swipe, "openai", 590, 1280, 1080, 2340);
        assertEquals(540, mappedSwipe.x1);
        assertEquals(1280, mappedSwipe.y1);
        assertEquals(540, mappedSwipe.x2);
        assertEquals(548, mappedSwipe.y2);
        assertEquals(250, mappedSwipe.durationMs);

        Action type = Action.typeText("abc", "none", "입력");
        assertSame(type, VisionProfile.toScreen(type, "gemini", 591, 1280, 1080, 2340));
        assertEquals(null, VisionProfile.toScreen(null, "gemini", 1, 1, 1, 1));
    }
}
