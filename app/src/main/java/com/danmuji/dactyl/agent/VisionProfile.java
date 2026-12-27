package com.danmuji.dactyl.agent;

/**
 * 모델별 좌표 규칙 — 순수 자바(단위 테스트 대상).
 *
 * <p>설계 문서(2026-12-27)에 따라 모델군마다 좌표 형식이 다르다:</p>
 * <ul>
 *   <li>Gemini: 이미지 기준 <b>0~1000 정규화</b> 좌표</li>
 *   <li>OpenAI(GPT): 전송한 <b>이미지의 픽셀</b> 좌표</li>
 * </ul>
 *
 * <p>모델이 준 좌표를 실제 화면 픽셀로 바꾸는 곳은 이 클래스 한 곳뿐이다.</p>
 */
public final class VisionProfile {

    public enum CoordMode {
        /** 0~1000 정규화 (Gemini) */
        NORMALIZED_1000,
        /** 전송 이미지 픽셀 (OpenAI) */
        IMAGE_PIXELS
    }

    private VisionProfile() {
    }

    public static CoordMode modeFor(String provider) {
        return "openai".equalsIgnoreCase(provider) ? CoordMode.IMAGE_PIXELS : CoordMode.NORMALIZED_1000;
    }

    /** 프롬프트의 "좌표 규칙" 한 줄. */
    public static String ruleText(String provider, int imgW, int imgH) {
        if (modeFor(provider) == CoordMode.IMAGE_PIXELS) {
            return "전송한 이미지(" + imgW + "x" + imgH + ")의 픽셀 좌표. 왼쪽 위 (0,0), 오른쪽 아래 (" + imgW + "," + imgH + ")";
        }
        return "이미지 기준 0~1000 정규화 좌표. 왼쪽 위 (0,0), 오른쪽 아래 (1000,1000)";
    }

    /** 모델 좌표 (mx,my) → 화면 픽셀 (x,y). 화면 밖은 잘라 낸다. */
    public static int[] toScreen(int mx, int my, CoordMode mode, int imgW, int imgH, int screenW, int screenH) {
        double sx;
        double sy;
        if (mode == CoordMode.NORMALIZED_1000) {
            sx = mx / 1000.0 * screenW;
            sy = my / 1000.0 * screenH;
        } else {
            sx = imgW <= 0 ? mx : mx * (double) screenW / imgW;
            sy = imgH <= 0 ? my : my * (double) screenH / imgH;
        }
        int x = clamp((int) Math.round(sx), 0, Math.max(0, screenW - 1));
        int y = clamp((int) Math.round(sy), 0, Math.max(0, screenH - 1));
        return new int[]{x, y};
    }

    /**
     * 행동의 좌표(tap·swipe)를 모델 좌표에서 화면 픽셀로 바꾼 새 행동을 돌려준다.
     * 좌표가 없는 행동(type/back/home/open_app/wait/done/fail)은 그대로 돌려준다.
     */
    public static Action toScreen(Action a, String provider, int imgW, int imgH, int screenW, int screenH) {
        if (a == null) return null;
        CoordMode mode = modeFor(provider);
        if (Action.TAP.equals(a.type)) {
            int[] p = toScreen(a.x, a.y, mode, imgW, imgH, screenW, screenH);
            return a.withTap(p[0], p[1]);
        }
        if (Action.SWIPE.equals(a.type)) {
            int[] p1 = toScreen(a.x1, a.y1, mode, imgW, imgH, screenW, screenH);
            int[] p2 = toScreen(a.x2, a.y2, mode, imgW, imgH, screenW, screenH);
            return a.withSwipe(p1[0], p1[1], p2[0], p2[1]);
        }
        return a;
    }

    private static int clamp(int v, int min, int max) {
        if (v < min) return min;
        if (v > max) return max;
        return v;
    }
}
