package com.danmuji.dactyl.util;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import org.junit.Test;

import java.util.List;
import java.util.Map;

/**
 * 의존성 없는 JSON 파서({@link JsonParser}) 단위 테스트.
 */
public class JsonParserTest {

    @Test
    public void parse_simpleObjectValues() {
        Map<String, Object> m = JsonParser.parseObject(
                "{\"s\":\"hello\",\"i\":42,\"d\":1.5,\"b\":true,\"n\":null,\"arr\":[1,2,3]}");
        assertEquals("hello", m.get("s"));
        assertEquals(42L, m.get("i"));
        assertEquals(1.5, (Double) m.get("d"), 0.0001);
        assertEquals(Boolean.TRUE, m.get("b"));
        assertNull(m.get("n"));
        List<?> arr = (List<?>) m.get("arr");
        assertEquals(3, arr.size());
        assertEquals(2L, arr.get(1));
    }

    @Test
    public void parse_nestedObjectsAndArrays() {
        Object root = JsonParser.parse(
                "{\"a\":{\"b\":[{\"c\":\"x\"},{\"c\":\"y\"}]},\"empty\":{},\"emptyArr\":[]}");
        Map<?, ?> m = (Map<?, ?>) root;
        Map<?, ?> a = (Map<?, ?>) m.get("a");
        List<?> b = (List<?>) a.get("b");
        assertEquals("x", ((Map<?, ?>) b.get(0)).get("c"));
        assertEquals("y", ((Map<?, ?>) b.get(1)).get("c"));
        assertTrue(((Map<?, ?>) m.get("empty")).isEmpty());
        assertTrue(((List<?>) m.get("emptyArr")).isEmpty());
    }

    @Test
    public void parse_stringEscapes() {
        String json = "\"line\\nquote\\\"slash\\\\solid\\/tab\\tuni\\u0041\"";
        String s = (String) JsonParser.parse(json);
        assertEquals("line\nquote\"slash\\solid/tab\tuniA", s);
    }

    @Test
    public void parse_surrogatePairUnicodeEscape() {
        String s = (String) JsonParser.parse("\"\\uD83D\\uDE00\"");
        assertEquals("\uD83D\uDE00", s);
    }

    @Test
    public void parse_negativeAndExponentNumbers() {
        List<?> list = (List<?>) JsonParser.parse("[-12, 1e3, 2.5E-1, -0.5]");
        assertEquals(-12L, list.get(0));
        assertEquals(1000.0, (Double) list.get(1), 0.0001);
        assertEquals(0.25, (Double) list.get(2), 0.0001);
        assertEquals(-0.5, (Double) list.get(3), 0.0001);
    }

    @Test
    public void parse_topLevelArrayAndPrimitives() {
        List<?> arr = (List<?>) JsonParser.parse("[true,false,null,\"x\"]");
        assertEquals(4, arr.size());
        assertEquals(Boolean.FALSE, arr.get(1));
        assertEquals(7L, JsonParser.parse("7"));
        assertEquals("q", JsonParser.parse("\"q\""));
    }

    @Test
    public void parse_invalidJson_isRejected() {
        String[] bad = {
                "", "   ", "{", "}", "{\"a\":1,}", "[1,]", "{\"a\":}", "{\"a\":1} extra",
                "{'a':1}", "tru", "\"unterminated", "{\"a\" 1}", "{\"a\":1 \"b\":2}",
                "\"bad \\q escape\"", "\"bad \\u12G4\"", "\"bad \\u12\"", "[1 2]", "{a:1}"
        };
        for (String json : bad) {
            try {
                JsonParser.parse(json);
                fail("should reject: " + json);
            } catch (IllegalArgumentException e) {
                assertNotNull(e.getMessage());
            }
        }
    }

    @Test
    public void parse_rawControlCharInString_isRejected() {
        try {
            JsonParser.parse("\"a\nb\"");
            fail("raw newline inside string must be rejected");
        } catch (IllegalArgumentException e) {
            assertTrue(e.getMessage().contains("제어 문자"));
        }
    }

    @Test
    public void parse_deepNesting_isRejected() {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 80; i++) sb.append('[');
        for (int i = 0; i < 80; i++) sb.append(']');
        try {
            JsonParser.parse(sb.toString());
            fail("deep nesting must be rejected");
        } catch (IllegalArgumentException e) {
            assertTrue(e.getMessage().contains("깊어요"));
        }
    }

    @Test
    public void parseObject_requiresTopLevelObject() {
        try {
            JsonParser.parseObject("[1,2]");
            fail("top-level array must be rejected");
        } catch (IllegalArgumentException e) {
            assertTrue(e.getMessage().contains("객체"));
        }
    }

    @Test
    public void findFirstObject_extractsFromCodeFencesAndProse() {
        String fenced = "```json\n{\"action\":\"tap\",\"x\":1,\"y\":2}\n```";
        assertEquals("{\"action\":\"tap\",\"x\":1,\"y\":2}", JsonParser.findFirstObject(fenced));

        String prose = "결과는 다음과 같아요: {\"a\":{\"b\":1}} 입니다.";
        assertEquals("{\"a\":{\"b\":1}}", JsonParser.findFirstObject(prose));

        // 문자열 안의 중괄호·이스케이프는 세지 않는다.
        String tricky = "설명 {\"text\":\"close } and \\\" }\"} 끝";
        assertEquals("{\"text\":\"close } and \\\" }\"}", JsonParser.findFirstObject(tricky));
    }

    @Test
    public void findFirstObject_returnsNullWhenAbsent() {
        assertNull(JsonParser.findFirstObject(null));
        assertNull(JsonParser.findFirstObject("no json here"));
        assertNull(JsonParser.findFirstObject("{\"unclosed\":1"));
        assertNull(JsonParser.findFirstObject("}"));
    }

    @Test
    public void quote_escapesSpecialCharacters() {
        assertEquals("\"a\\\"b\\\\c\\nd\\te\"", JsonParser.quote("a\"b\\c\nd\te"));
        assertEquals("null", JsonParser.quote(null));
        assertEquals("\"한글\"", JsonParser.quote("한글"));
        assertEquals("\"\\u0001\"", JsonParser.quote("\u0001"));
    }

    @Test
    public void optHelpers_handleMissingAndWrongTypes() {
        Map<String, Object> m = JsonParser.parseObject(
                "{\"s\":\"x\",\"i\":\"12\",\"f\":3.7,\"b\":\"true\",\"obj\":{\"k\":1},\"arr\":[1]}");
        assertEquals("x", JsonParser.optString(m, "s", "def"));
        assertEquals("def", JsonParser.optString(m, "missing", "def"));
        assertEquals("def", JsonParser.optString(m, "obj", "def"));
        assertEquals(12, JsonParser.optInt(m, "i", -1));
        assertEquals(4, JsonParser.optInt(m, "f", -1));
        assertEquals(-1, JsonParser.optInt(m, "missing", -1));
        assertEquals(-1, JsonParser.optInt(m, "s", -1));
        assertEquals(12L, JsonParser.optLong(m, "i", 5L));
        assertEquals(5L, JsonParser.optLong(m, "missing", 5L));
        assertTrue(JsonParser.optBoolean(m, "b", false));
        assertFalse(JsonParser.optBoolean(m, "missing", false));
        assertNotNull(JsonParser.optMap(m.get("obj")));
        assertNull(JsonParser.optMap(m.get("s")));
        assertEquals(1, JsonParser.optList(m.get("arr")).size());
        assertTrue(JsonParser.optList(null).isEmpty());
        assertEquals(Integer.MIN_VALUE, JsonParser.asInt("not a number", Integer.MIN_VALUE));
        assertEquals(7, JsonParser.asInt("7", -1));
        assertEquals(-1, JsonParser.asInt(null, -1));
    }
}
