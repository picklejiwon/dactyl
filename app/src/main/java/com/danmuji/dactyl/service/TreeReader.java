package com.danmuji.dactyl.service;

import android.accessibilityservice.AccessibilityService;
import android.graphics.Rect;
import android.os.Build;
import android.view.accessibility.AccessibilityNodeInfo;

import com.danmuji.dactyl.agent.UiNode;

/**
 * {@link AccessibilityNodeInfo} 트리를 순수 자바 {@link UiNode} 트리로 옮긴다.
 * 압축·판정 로직({@code TreeCompressor}·{@code Policy})은 JVM 단위 테스트로 검증한다.
 */
public final class TreeReader {

    private static final int MAX_NODES = 600;
    private static final int MAX_DEPTH = 30;

    private TreeReader() {
    }

    public static UiNode read(AccessibilityNodeInfo root) {
        if (root == null) return null;
        int[] counter = {0};
        return readNode(root, 0, counter);
    }

    private static UiNode readNode(AccessibilityNodeInfo node, int depth, int[] counter) {
        if (node == null || depth > MAX_DEPTH || counter[0] >= MAX_NODES) return null;
        counter[0]++;

        UiNode u = new UiNode();
        try {
            u.className = asString(node.getClassName());
            u.text = asString(node.getText());
            u.description = asString(node.getContentDescription());
            u.hint = asString(node.getHintText());
            u.viewId = asString(node.getViewIdResourceName());

            u.clickable = node.isClickable();
            u.longClickable = node.isLongClickable();
            u.editable = node.isEditable();
            u.checkable = node.isCheckable();
            u.checked = node.isChecked();
            u.enabled = node.isEnabled();
            u.visibleToUser = node.isVisibleToUser();
            u.password = node.isPassword();
            u.scrollable = node.isScrollable();
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                // Android 14+ accessibilityDataSensitive 뷰 — 조작·입력하지 않는다(정책에서 하드 차단).
                try {
                    u.sensitive = node.isAccessibilityDataSensitive();
                } catch (RuntimeException ignored) {
                    u.sensitive = false;
                }
            }
            Rect bounds = new Rect();
            node.getBoundsInScreen(bounds);
            u.left = bounds.left;
            u.top = bounds.top;
            u.right = bounds.right;
            u.bottom = bounds.bottom;
        } catch (RuntimeException e) {
            // 오래된(stale) 노드 등 — 이 노드만 건너뛴다.
            return null;
        }

        int childCount;
        try {
            childCount = node.getChildCount();
        } catch (RuntimeException e) {
            childCount = 0;
        }
        for (int i = 0; i < childCount; i++) {
            AccessibilityNodeInfo child;
            try {
                child = node.getChild(i);
            } catch (RuntimeException e) {
                child = null;
            }
            if (child == null) continue;
            UiNode cu = readNode(child, depth + 1, counter);
            if (cu != null) u.children.add(cu);
        }
        return u;
    }

    private static String asString(CharSequence cs) {
        return cs == null ? "" : cs.toString();
    }

    /**
     * 텍스트 입력 대상이 될 수 있는 편집 가능 노드를 찾는다.
     * 우선 포커스된 편집칸 → 없으면 첫 번째 보이는 편집칸. 없으면 null.
     */
    public static AccessibilityNodeInfo findEditable(AccessibilityNodeInfo root) {
        if (root == null) return null;
        AccessibilityNodeInfo fallback = null;
        java.util.ArrayDeque<AccessibilityNodeInfo> queue = new java.util.ArrayDeque<>();
        queue.add(root);
        int visited = 0;
        while (!queue.isEmpty() && visited < MAX_NODES) {
            AccessibilityNodeInfo n = queue.poll();
            if (n == null) continue;
            visited++;
            try {
                if (n.isEditable() && n.isVisibleToUser()) {
                    if (n.isFocused()) return n;
                    if (fallback == null) fallback = n;
                }
            } catch (RuntimeException ignored) {
                // 건너뜀
            }
            int cc;
            try {
                cc = n.getChildCount();
            } catch (RuntimeException e) {
                cc = 0;
            }
            for (int i = 0; i < cc; i++) {
                try {
                    AccessibilityNodeInfo c = n.getChild(i);
                    if (c != null) queue.add(c);
                } catch (RuntimeException ignored) {
                    // 건너뜀
                }
            }
        }
        return fallback;
    }

    /** (테스트·참고용) AccessibilityService 관련 상수 노출 방지용 더미 참조 */
    static Class<?> serviceClass() {
        return AccessibilityService.class;
    }
}
