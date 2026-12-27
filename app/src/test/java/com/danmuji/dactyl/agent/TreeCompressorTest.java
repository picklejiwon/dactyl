package com.danmuji.dactyl.agent;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 * 접근성 트리 압축기({@link TreeCompressor}) 단위 테스트.
 */
public class TreeCompressorTest {

    private static UiNode node(String className, int l, int t, int r, int b) {
        UiNode n = new UiNode();
        n.className = className;
        n.left = l;
        n.top = t;
        n.right = r;
        n.bottom = b;
        return n;
    }

    private static UiNode button(String text, int l, int t, int r, int b) {
        UiNode n = node("android.widget.Button", l, t, r, b);
        n.text = text;
        n.clickable = true;
        return n;
    }

    @Test
    public void compress_emitsClickableWithCenterCoordinatesAndLineFormat() {
        UiNode root = node("android.widget.FrameLayout", 0, 0, 1080, 2340);
        root.add(button("검색", 100, 200, 300, 280));
        TreeCompressor.Result r = TreeCompressor.compress(root, 1080, 2340);
        assertEquals(1, r.elements.size());
        assertEquals("[1] Button \"검색\" clickable (200,240)", r.elements.get(0).line);
        assertEquals(200, r.elements.get(0).centerX);
        assertEquals(240, r.elements.get(0).centerY);
        assertEquals("검색", r.elements.get(0).label);
        assertFalse(r.scrollable);
        assertFalse(r.truncated);
    }

    @Test
    public void compress_foldsChildTextIntoClickableParent() {
        UiNode root = node("android.widget.FrameLayout", 0, 0, 1080, 2340);
        UiNode row = node("android.widget.LinearLayout", 40, 400, 1040, 560);
        row.clickable = true;
        UiNode name = node("android.widget.TextView", 120, 420, 700, 470);
        name.text = "무선 이어폰 블랙";
        UiNode price = node("android.widget.TextView", 120, 480, 400, 530);
        price.text = "29,900원";
        row.add(name).add(price);
        root.add(row);

        TreeCompressor.Result r = TreeCompressor.compress(root, 1080, 2340);
        assertEquals(1, r.elements.size());
        assertEquals("LinearLayout \"무선 이어폰 블랙 / 29,900원\" clickable", r.elements.get(0).line.substring(4, r.elements.get(0).line.indexOf(" (")));
    }

    @Test
    public void compress_interactiveChildIsNotFoldedAndGetsOwnElement() {
        UiNode root = node("android.widget.FrameLayout", 0, 0, 1080, 2340);
        UiNode row = node("android.widget.LinearLayout", 40, 400, 1040, 560);
        row.clickable = true;
        UiNode name = node("android.widget.TextView", 120, 420, 700, 470);
        name.text = "상품";
        UiNode addBtn = button("담기", 800, 440, 1000, 520);
        row.add(name).add(addBtn);
        root.add(row);

        TreeCompressor.Result r = TreeCompressor.compress(root, 1080, 2340);
        assertEquals(2, r.elements.size());
        assertTrue(r.elements.get(0).line.contains("\"상품\""));
        assertTrue(r.elements.get(0).clickable);
        assertTrue(r.elements.get(1).line.contains("Button \"담기\""));
        assertEquals("[2] Button \"담기\" clickable (900,480)", r.elements.get(1).line);
    }

    @Test
    public void compress_editableFieldKeptEvenWhenEmpty_usesHintThenText() {
        UiNode root = node("android.widget.FrameLayout", 0, 0, 1080, 2340);
        UiNode empty = node("android.widget.EditText", 40, 200, 900, 280);
        empty.editable = true;
        empty.clickable = true;
        empty.hint = "검색어 입력";
        UiNode filled = node("android.widget.EditText", 40, 300, 900, 380);
        filled.editable = true;
        filled.text = "고양이";
        filled.hint = "검색어 입력";
        root.add(empty).add(filled);

        TreeCompressor.Result r = TreeCompressor.compress(root, 1080, 2340);
        assertEquals(2, r.elements.size());
        assertTrue(r.elements.get(0).line.startsWith("[1] EditText \"검색어 입력\" editable clickable"));
        assertTrue(r.elements.get(1).line.startsWith("[2] EditText \"고양이\" editable"));
    }

    @Test
    public void compress_marksPasswordAndSensitiveFields() {
        UiNode root = node("android.widget.FrameLayout", 0, 0, 1080, 2340);
        UiNode pw = node("android.widget.EditText", 40, 200, 900, 280);
        pw.editable = true;
        pw.password = true;
        pw.text = "secret";
        UiNode sensitive = node("android.view.View", 40, 400, 900, 480);
        sensitive.clickable = true;
        sensitive.sensitive = true;
        sensitive.description = "인증 정보";
        root.add(pw).add(sensitive);

        TreeCompressor.Result r = TreeCompressor.compress(root, 1080, 2340);
        assertTrue(r.elements.get(0).line.contains(" password"));
        assertTrue(r.elements.get(1).line.contains(" sensitive"));
        assertTrue(r.hasPasswordField());
        assertTrue(r.hasSensitiveView());
    }

    @Test
    public void compress_scrollableContainerAddsBottomNote() {
        UiNode root = node("android.widget.FrameLayout", 0, 0, 1080, 2340);
        UiNode list = node("androidx.recyclerview.widget.RecyclerView", 0, 100, 1080, 2000);
        list.scrollable = true;
        list.add(button("알람", 100, 200, 500, 300));
        root.add(list);

        TreeCompressor.Result r = TreeCompressor.compress(root, 1080, 2340);
        assertTrue(r.scrollable);
        assertTrue(r.text.contains("[스크롤 가능: 아래에 더 있음]"));
        // 스크롤 컨테이너(RecyclerView)는 목록에 요소로 나오지 않고 끝 안내로만 표시된다.
        assertEquals(1, r.elements.size());
        assertEquals("알람", r.elements.get(0).label);
    }

    @Test
    public void compress_scrollableInteractiveNodeGetsScrollableAttribute() {
        UiNode root = node("android.widget.FrameLayout", 0, 0, 1080, 2340);
        UiNode web = node("android.webkit.WebView", 0, 100, 1080, 2000);
        web.scrollable = true;
        web.clickable = true;
        web.text = "페이지";
        root.add(web);
        TreeCompressor.Result r = TreeCompressor.compress(root, 1080, 2340);
        assertTrue(r.scrollable);
        assertTrue(r.elements.get(0).line.contains(" scrollable"));
    }

    @Test
    public void compress_skipsInvisibleZeroBoundsAndOffscreenNodes() {
        UiNode root = node("android.widget.FrameLayout", 0, 0, 1080, 2340);
        UiNode invisible = button("안 보임", 10, 10, 200, 100);
        invisible.visibleToUser = false;
        UiNode zero = button("크기 0", 10, 10, 10, 10);
        UiNode offscreen = button("화면 밖", 0, 2500, 500, 2600);
        UiNode visible = button("보임", 100, 100, 300, 200);
        root.add(invisible).add(zero).add(offscreen).add(visible);

        TreeCompressor.Result r = TreeCompressor.compress(root, 1080, 2340);
        assertEquals(1, r.elements.size());
        assertEquals("보임", r.elements.get(0).label);
    }

    @Test
    public void compress_childOfFoldedParentIsNotEmittedTwice() {
        UiNode root = node("android.widget.FrameLayout", 0, 0, 1080, 2340);
        UiNode clickable = node("android.widget.LinearLayout", 0, 0, 1080, 300);
        clickable.clickable = true;
        UiNode group = node("android.widget.LinearLayout", 10, 10, 1000, 200);
        UiNode t1 = node("android.widget.TextView", 20, 20, 500, 80);
        t1.text = "제목";
        UiNode t2 = node("android.widget.TextView", 20, 100, 500, 160);
        t2.text = "부제";
        group.add(t1).add(t2);
        clickable.add(group);
        root.add(clickable);

        TreeCompressor.Result r = TreeCompressor.compress(root, 1080, 2340);
        assertEquals(1, r.elements.size());
        assertEquals("제목 / 부제", r.elements.get(0).label);
    }

    @Test
    public void compress_truncatesAtMaxElements() {
        UiNode root = node("android.widget.FrameLayout", 0, 0, 1080, 2340);
        for (int i = 0; i < 130; i++) {
            root.add(button("버튼 " + i, 10, 10 + i, 200, 100 + i));
        }
        TreeCompressor.Result r = TreeCompressor.compress(root, 1080, 2340);
        assertEquals(TreeCompressor.MAX_ELEMENTS, r.elements.size());
        assertTrue(r.truncated);
        assertTrue(r.text.contains("[요소가 많아 120개까지만 표시]"));
        assertEquals(120, r.elements.get(119).index);
    }

    @Test
    public void compress_signatureIsStableAndChangesWithContent() {
        UiNode root = node("android.widget.FrameLayout", 0, 0, 1080, 2340);
        root.add(button("확인", 100, 100, 300, 200));
        TreeCompressor.Result a = TreeCompressor.compress(root, 1080, 2340);
        TreeCompressor.Result b = TreeCompressor.compress(root, 1080, 2340);
        assertEquals(a.signature, b.signature);
        assertEquals(16, a.signature.length());

        root.children.get(0).text = "취소";
        TreeCompressor.Result c = TreeCompressor.compress(root, 1080, 2340);
        assertFalse(a.signature.equals(c.signature));
    }

    @Test
    public void result_findAtReturnsSmallestContainingElement() {
        UiNode root = node("android.widget.FrameLayout", 0, 0, 1080, 2340);
        UiNode card = node("android.widget.LinearLayout", 40, 400, 1040, 700);
        card.clickable = true;
        UiNode inner = button("담기", 800, 500, 1000, 600);
        card.add(inner);
        root.add(card);

        TreeCompressor.Result r = TreeCompressor.compress(root, 1080, 2340);
        TreeCompressor.Element hit = r.findAt(900, 550, 0);
        assertNotNull(hit);
        assertEquals("담기", hit.label);
        assertEquals("LinearLayout", r.findAt(100, 420, 0).type);
        assertNull(r.findAt(20, 20, 0));
    }

    @Test
    public void compress_sanitizesLabelsAndTruncatesLongText() {
        UiNode root = node("android.widget.FrameLayout", 0, 0, 1080, 2340);
        UiNode t = node("android.widget.TextView", 10, 10, 500, 100);
        t.text = "  A\n  B   \"quoted\"  ";
        UiNode longText = node("android.widget.TextView", 10, 200, 1000, 300);
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 200; i++) sb.append('가');
        longText.text = sb.toString();
        root.add(t).add(longText);

        TreeCompressor.Result r = TreeCompressor.compress(root, 1080, 2340);
        assertEquals("A B 'quoted'", r.elements.get(0).label);
        assertTrue(r.elements.get(0).line.contains("\"A B 'quoted'\""));
        assertEquals(TreeCompressor.MAX_LABEL_CHARS, r.elements.get(1).label.length());
        assertTrue(r.elements.get(1).label.endsWith("…"));
    }

    @Test
    public void compress_viewIdIsShortenedAndClassSimpleNameUsed() {
        UiNode root = node("android.widget.FrameLayout", 0, 0, 1080, 2340);
        UiNode btn = button("확인", 10, 10, 200, 100);
        btn.viewId = "com.example.app:id/btn_ok";
        UiNode custom = node("com.example.Outer$Inner", 10, 200, 200, 300);
        custom.description = "커스텀";
        root.add(btn).add(custom);

        TreeCompressor.Result r = TreeCompressor.compress(root, 1080, 2340);
        assertTrue(r.elements.get(0).line.startsWith("[1] Button id=btn_ok \"확인\" clickable"));
        assertTrue(r.elements.get(1).line.startsWith("[2] Inner \"커스텀\""));
        assertEquals("Node", TreeCompressor.simpleType("  "));
        assertEquals("Button", TreeCompressor.simpleType("android.widget.Button"));
        assertEquals("btn", TreeCompressor.shortViewId("pkg:id/btn"));
    }

    @Test
    public void compress_disabledAndCheckedAttributes() {
        UiNode root = node("android.widget.FrameLayout", 0, 0, 1080, 2340);
        UiNode sw = node("android.widget.Switch", 10, 10, 300, 100);
        sw.checkable = true;
        sw.checked = true;
        sw.enabled = false;
        sw.clickable = true;
        sw.text = "블루투스";
        root.add(sw);

        TreeCompressor.Result r = TreeCompressor.compress(root, 1080, 2340);
        assertTrue(r.elements.get(0).line.contains(" clickable"));
        assertTrue(r.elements.get(0).line.contains(" checked"));
        assertTrue(r.elements.get(0).line.contains(" disabled"));
    }

    @Test
    public void compress_nullRootReturnsEmptyResult() {
        TreeCompressor.Result r = TreeCompressor.compress(null, 1080, 2340);
        assertTrue(r.elements.isEmpty());
        assertEquals("", r.text);
        assertEquals(TreeCompressor.fnv1a64(""), r.signature);
    }

    @Test
    public void compress_plainTextNodesAreListedForContext() {
        UiNode root = node("android.widget.FrameLayout", 0, 0, 1080, 2340);
        UiNode tv = node("android.widget.TextView", 100, 100, 900, 180);
        tv.text = "총 결제금액 29,900원";
        root.add(tv);
        TreeCompressor.Result r = TreeCompressor.compress(root, 1080, 2340);
        assertEquals(1, r.elements.size());
        assertEquals("TextView \"총 결제금액 29,900원\"", r.elements.get(0).line.substring(4, r.elements.get(0).line.indexOf(" (")));
        assertFalse(r.elements.get(0).clickable);
    }
}
