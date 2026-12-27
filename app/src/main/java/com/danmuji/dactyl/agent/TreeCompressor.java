package com.danmuji.dactyl.agent;

import java.util.ArrayList;
import java.util.List;

/**
 * 접근성 노드 트리 압축기 — 순수 자바(단위 테스트 대상).
 *
 * <p>보이는 화면 요소 중 "텍스트가 있거나 조작할 수 있는 것(클릭·편집·체크)"만 남겨 모델이 읽기 쉬운
 * 한 줄 목록으로 바꾼다.</p>
 *
 * <ul>
 *   <li>형식: {@code [번호] 유형 id=리소스ID "라벨" 속성... (중심x,중심y)}</li>
 *   <li>자식 텍스트 접기: 클릭 가능한 부모(예: 상품 행)에 속한 비(非)클릭 자식 텍스트는
 *       부모 라벨에 {@code " / "}로 합치고 따로 내보내지 않는다.</li>
 *   <li>편집칸은 빈 값이어도(hint만 있어도) 남기고 {@code editable} 속성을 붙인다.
 *       비밀번호 칸은 {@code password}, 민감 뷰는 {@code sensitive}를 붙인다.</li>
 *   <li>스크롤 가능한 컨테이너가 있으면 목록 끝에 {@code [스크롤 가능: 아래에 더 있음]}를 붙인다.</li>
 *   <li>요소가 {@link #MAX_ELEMENTS}개를 넘으면 자르고 {@code [요소가 많아 …]}를 붙인다.</li>
 *   <li>같은 화면인지 비교하기 위한 {@code signature}(FNV-1a 64비트 16진수)를 만든다.</li>
 * </ul>
 */
public final class TreeCompressor {

    public static final int MAX_ELEMENTS = 120;
    public static final int MAX_LABEL_CHARS = 80;
    public static final int MAX_FOLD_DEPTH = 4;
    public static final int MAX_ID_CHARS = 48;

    private TreeCompressor() {
    }

    /** 목록의 요소 하나 */
    public static final class Element {
        public final int index;
        public final String type;
        public final String label;
        public final String viewId;
        public final boolean clickable;
        public final boolean editable;
        public final boolean password;
        public final boolean sensitive;
        public final boolean checked;
        public final boolean scrollable;
        public final int left;
        public final int top;
        public final int right;
        public final int bottom;
        public final int centerX;
        public final int centerY;
        public final String line;

        Element(int index, String type, String label, String viewId, boolean clickable, boolean editable,
                boolean password, boolean sensitive, boolean checked, boolean scrollable,
                int left, int top, int right, int bottom, int centerX, int centerY, String line) {
            this.index = index;
            this.type = type;
            this.label = label;
            this.viewId = viewId;
            this.clickable = clickable;
            this.editable = editable;
            this.password = password;
            this.sensitive = sensitive;
            this.checked = checked;
            this.scrollable = scrollable;
            this.left = left;
            this.top = top;
            this.right = right;
            this.bottom = bottom;
            this.centerX = centerX;
            this.centerY = centerY;
            this.line = line;
        }

        public boolean contains(int x, int y, int tolerance) {
            return x >= left - tolerance && x <= right + tolerance
                    && y >= top - tolerance && y <= bottom + tolerance;
        }
    }

    /** 압축 결과 */
    public static final class Result {
        public final List<Element> elements;
        public final String text;
        public final String signature;
        public final boolean scrollable;
        public final boolean truncated;

        Result(List<Element> elements, String text, String signature, boolean scrollable, boolean truncated) {
            this.elements = elements;
            this.text = text;
            this.signature = signature;
            this.scrollable = scrollable;
            this.truncated = truncated;
        }

        public boolean hasPasswordField() {
            for (Element e : elements) {
                if (e.password) return true;
            }
            return false;
        }

        public boolean hasSensitiveView() {
            for (Element e : elements) {
                if (e.sensitive) return true;
            }
            return false;
        }

        /** 점 (x,y)를 포함(또는 tolerance 안)하는 요소 중 면적이 가장 작은 것 — 없으면 null. */
        public Element findAt(int x, int y, int tolerance) {
            Element best = null;
            long bestArea = Long.MAX_VALUE;
            for (Element e : elements) {
                if (!e.contains(x, y, tolerance)) continue;
                long area = (long) (e.right - e.left) * (long) (e.bottom - e.top);
                if (area < bestArea) {
                    bestArea = area;
                    best = e;
                }
            }
            return best;
        }
    }

    // ---------------------------------------------------------------- 압축

    public static Result compress(UiNode root, int screenWidth, int screenHeight) {
        List<Element> out = new ArrayList<>();
        boolean[] scrollable = {false};
        boolean[] truncated = {false};
        if (root != null) {
            walk(root, 0, false, out, scrollable, truncated, screenWidth, screenHeight);
        }

        StringBuilder sb = new StringBuilder();
        for (Element e : out) {
            sb.append(e.line).append('\n');
        }
        if (scrollable[0]) {
            sb.append("[스크롤 가능: 아래에 더 있음]\n");
        }
        if (truncated[0]) {
            sb.append("[요소가 많아 ").append(MAX_ELEMENTS).append("개까지만 표시]\n");
        }
        String text = sb.toString().trim();
        String signature = fnv1a64(text);
        return new Result(out, text, signature, scrollable[0], truncated[0]);
    }

    private static void walk(UiNode node, int depth, boolean textSuppressed, List<Element> out,
                             boolean[] scrollable, boolean[] truncated, int screenW, int screenH) {
        if (node == null || depth > 40) return;
        if (!node.visibleToUser || !node.hasBounds()) return;
        // 화면 밖이거나 화면과 전혀 겹치지 않는 요소는 버린다.
        if (node.right <= 0 || node.bottom <= 0 || node.left >= screenW || node.top >= screenH) return;

        if (node.scrollable) scrollable[0] = true;

        boolean interactive = node.clickable || node.editable || node.checkable;
        String ownLabel = ownLabel(node);

        if (interactive) {
            if (out.size() >= MAX_ELEMENTS) {
                truncated[0] = true;
                return;
            }
            String label = ownLabel;
            boolean foldedChildText = false;
            if (node.clickable && !node.editable && !node.password) {
                List<String> childTexts = new ArrayList<>();
                collectChildTexts(node, 0, childTexts);
                if (!childTexts.isEmpty()) {
                    StringBuilder lb = new StringBuilder(ownLabel);
                    for (String t : childTexts) {
                        if (!lb.toString().isEmpty()) lb.append(" / ");
                        lb.append(t);
                    }
                    label = lb.toString();
                    foldedChildText = true;
                }
            }
            out.add(buildElement(node, out.size() + 1, label, screenW, screenH));
            // 자식 순회: 접어 넣은 비(非)인터랙티브 텍스트는 다시 내보내지 않는다.
            for (UiNode child : node.children) {
                walk(child, depth + 1, foldedChildText, out, scrollable, truncated, screenW, screenH);
            }
            return;
        }

        // 비(非)인터랙티브: 텍스트가 있으면 화면 내용 파악용으로 남긴다(부모에 접히지 않은 경우만).
        if (!ownLabel.isEmpty() && !textSuppressed) {
            if (out.size() >= MAX_ELEMENTS) {
                truncated[0] = true;
                return;
            }
            out.add(buildElement(node, out.size() + 1, ownLabel, screenW, screenH));
        }
        for (UiNode child : node.children) {
            walk(child, depth + 1, textSuppressed, out, scrollable, truncated, screenW, screenH);
        }
    }

    /** 클릭 가능한 부모에 접어 넣을 비(非)인터랙티브 자손 텍스트를 순서대로 모은다. */
    private static void collectChildTexts(UiNode node, int depth, List<String> out) {
        if (depth > MAX_FOLD_DEPTH) return;
        for (UiNode child : node.children) {
            if (child == null || !child.visibleToUser || !child.hasBounds()) continue;
            boolean childInteractive = child.clickable || child.editable || child.checkable;
            if (childInteractive) continue; // 인터랙티브 자식은 자기 요소로 따로 나온다.
            String t = compact(child.text);
            if (t.isEmpty()) t = compact(child.description);
            if (!t.isEmpty()) {
                if (t.length() > 60) t = t.substring(0, 60) + "…";
                out.add(t);
            }
            collectChildTexts(child, depth + 1, out);
        }
    }

    private static String ownLabel(UiNode node) {
        String t = compact(node.text);
        String d = compact(node.description);
        String h = compact(node.hint);
        if (node.editable) {
            if (!t.isEmpty()) return t;
            if (!h.isEmpty()) return h;
            return d;
        }
        if (!t.isEmpty()) return t;
        if (!d.isEmpty()) return d;
        return h;
    }

    private static Element buildElement(UiNode node, int index, String rawLabel, int screenW, int screenH) {
        String type = simpleType(node.className);
        String label = sanitizeLabel(rawLabel);
        String viewId = shortViewId(node.viewId);

        StringBuilder attrs = new StringBuilder();
        if (node.password) attrs.append(" password");
        if (node.sensitive) attrs.append(" sensitive");
        if (node.editable) attrs.append(" editable");
        if (node.clickable) attrs.append(" clickable");
        if (node.checkable && node.checked) attrs.append(" checked");
        if (node.scrollable) attrs.append(" scrollable");
        if (!node.enabled) attrs.append(" disabled");

        int cx = clamp((node.left + node.right) / 2, 0, Math.max(0, screenW - 1));
        int cy = clamp((node.top + node.bottom) / 2, 0, Math.max(0, screenH - 1));

        StringBuilder line = new StringBuilder();
        line.append('[').append(index).append("] ").append(type);
        if (!viewId.isEmpty()) line.append(" id=").append(viewId);
        line.append(" \"").append(label).append('"');
        line.append(attrs);
        line.append(" (").append(cx).append(',').append(cy).append(')');

        return new Element(index, type, label, viewId, node.clickable, node.editable, node.password,
                node.sensitive, node.checked, node.scrollable,
                node.left, node.top, node.right, node.bottom, cx, cy, line.toString());
    }

    static String simpleType(String className) {
        if (className == null || className.trim().isEmpty()) return "Node";
        String c = className.trim();
        int dot = c.lastIndexOf('.');
        if (dot >= 0 && dot + 1 < c.length()) c = c.substring(dot + 1);
        int dollar = c.lastIndexOf('$');
        if (dollar >= 0 && dollar + 1 < c.length()) c = c.substring(dollar + 1);
        return c.isEmpty() ? "Node" : c;
    }

    static String shortViewId(String viewId) {
        if (viewId == null) return "";
        String v = viewId.trim();
        if (v.isEmpty()) return "";
        int slash = v.lastIndexOf('/');
        if (slash >= 0 && slash + 1 < v.length()) v = v.substring(slash + 1);
        if (v.length() > MAX_ID_CHARS) v = v.substring(0, MAX_ID_CHARS);
        // 공백·따옴표는 속성 표기를 깨뜨리므로 허용 문자만 남긴다.
        StringBuilder sb = new StringBuilder(v.length());
        for (int i = 0; i < v.length(); i++) {
            char c = v.charAt(i);
            if ((c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') || (c >= '0' && c <= '9')
                    || c == '_' || c == '.' || c == '-') {
                sb.append(c);
            }
        }
        return sb.toString();
    }

    private static String compact(String s) {
        if (s == null) return "";
        String t = s.replace('\n', ' ').replace('\r', ' ').replace('\t', ' ');
        return t.trim().replaceAll(" {2,}", " ");
    }

    private static String sanitizeLabel(String raw) {
        String t = compact(raw).replace('"', '\'');
        if (t.length() > MAX_LABEL_CHARS) t = t.substring(0, MAX_LABEL_CHARS - 1) + "…";
        return t;
    }

    private static int clamp(int v, int min, int max) {
        if (v < min) return min;
        if (v > max) return max;
        return v;
    }

    /** FNV-1a 64비트 해시 → 16자리 16진수 */
    static String fnv1a64(String text) {
        long hash = 0xcbf29ce484222325L;
        for (int i = 0; i < text.length(); i++) {
            hash ^= (text.charAt(i) & 0xff);
            hash *= 0x100000001b3L;
        }
        return String.format(java.util.Locale.ROOT, "%016x", hash);
    }
}
