package com.danmuji.dactyl.agent;

import java.util.ArrayList;
import java.util.List;

/**
 * 화면 접근성 트리의 순수 자바 표현 — {@link TreeCompressor}가 압축하기 전의 입력.
 *
 * <p>Android의 {@code AccessibilityNodeInfo}는 JVM 단위 테스트에서 만들 수 없어서, 서비스의
 * {@code TreeReader}가 트리를 이 클래스로 옮겨 담는다. 덕분에 압축 로직은 순수 자바로 테스트한다.</p>
 */
public final class UiNode {

    public String className = "";
    public String text = "";
    public String description = "";
    public String hint = "";
    public String viewId = "";

    public boolean clickable;
    public boolean longClickable;
    public boolean editable;
    public boolean checkable;
    public boolean checked;
    public boolean enabled = true;
    public boolean visibleToUser = true;
    public boolean password;
    /** Android 14+ accessibilityDataSensitive 뷰 (API 34) */
    public boolean sensitive;
    public boolean scrollable;

    public int left;
    public int top;
    public int right;
    public int bottom;

    public final List<UiNode> children = new ArrayList<>();

    public UiNode add(UiNode child) {
        children.add(child);
        return this;
    }

    public int centerX() {
        return (left + right) / 2;
    }

    public int centerY() {
        return (top + bottom) / 2;
    }

    public boolean hasBounds() {
        return right > left && bottom > top;
    }
}
