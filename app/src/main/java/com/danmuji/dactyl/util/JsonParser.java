package com.danmuji.dactyl.util;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 의존성 없는 순수 자바 JSON 파서 — 모델 응답(gemini/openai)·version.json 해석에 쓴다.
 *
 * <p>Android SDK의 {@code org.json}은 JVM 단위 테스트에서 쓸 수 없어(스텁만 존재) 직접 구현했다.
 * 지원 범위: 객체/배열/문자열(이스케이프·유니코드(백슬래시 u + 4자리 16진수))/숫자(Long 또는 Double)/true·false/null.
 * 잘못된 JSON이면 {@link IllegalArgumentException}을 던진다(메시지는 개발용 영문).</p>
 *
 * <p>{@link #findFirstObject(String)}는 코드 펜스(```json)나 앞뒤 설명 문장이 섞인 모델 응답에서
 * 첫 번째 균형 잡힌 JSON 객체만 잘라 낸다. 문자열 안의 중괄호와 이스케이프는 무시한다.</p>
 */
public final class JsonParser {

    private static final int MAX_DEPTH = 64;

    private final String src;
    private int pos;

    private JsonParser(String src) {
        this.src = src;
        this.pos = 0;
    }

    // ---------------------------------------------------------------- 공개 API

    /** JSON 문자열 전체를 해석해 Map / List / String / Long / Double / Boolean / null 중 하나로 돌려준다. */
    public static Object parse(String json) {
        if (json == null) {
            throw new IllegalArgumentException("JSON이 비어 있어요.");
        }
        JsonParser p = new JsonParser(json);
        p.skipWhitespace();
        if (p.pos >= json.length()) {
            throw new IllegalArgumentException("JSON이 비어 있어요.");
        }
        Object value = p.parseValue(0);
        p.skipWhitespace();
        if (p.pos != json.length()) {
            throw p.error("뒤에 남는 글자가 있어요.");
        }
        return value;
    }

    /** 최상위가 객체([])인 JSON만 해석한다. */
    @SuppressWarnings("unchecked")
    public static Map<String, Object> parseObject(String json) {
        Object root = parse(json);
        if (!(root instanceof Map)) {
            throw new IllegalArgumentException("최상위가 JSON 객체가 아니에요.");
        }
        return (Map<String, Object>) root;
    }

    /**
     * 텍스트에서 첫 번째 완전한 JSON 객체({...})만 잘라 돌려준다.
     * 코드 펜스나 앞뒤 설명 문장이 섞여 있어도 동작하며, 없으면 null.
     */
    public static String findFirstObject(String text) {
        if (text == null) return null;
        int start = -1;
        int depth = 0;
        boolean inString = false;
        boolean escaped = false;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (inString) {
                if (escaped) {
                    escaped = false;
                } else if (c == '\\') {
                    escaped = true;
                } else if (c == '"') {
                    inString = false;
                }
                continue;
            }
            if (c == '"') {
                if (depth > 0) inString = true;
                continue;
            }
            if (c == '{') {
                if (depth == 0) start = i;
                depth++;
            } else if (c == '}') {
                if (depth > 0) {
                    depth--;
                    if (depth == 0 && start >= 0) {
                        return text.substring(start, i + 1);
                    }
                }
            }
        }
        return null;
    }

    /** 문자열을 JSON 문자열 리터럴(따옴표 포함)로 바꾼다. */
    public static String quote(String value) {
        if (value == null) return "null";
        StringBuilder sb = new StringBuilder(value.length() + 16);
        sb.append('"');
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            switch (c) {
                case '"': sb.append("\\\""); break;
                case '\\': sb.append("\\\\"); break;
                case '\n': sb.append("\\n"); break;
                case '\r': sb.append("\\r"); break;
                case '\t': sb.append("\\t"); break;
                case '\b': sb.append("\\b"); break;
                case '\f': sb.append("\\f"); break;
                default:
                    if (c < 0x20) {
                        sb.append(String.format(java.util.Locale.ROOT, "\\u%04x", (int) c));
                    } else {
                        sb.append(c);
                    }
            }
        }
        sb.append('"');
        return sb.toString();
    }

    // ---------------------------------------------------------------- Map 도우미 (관대한 읽기)

    public static String optString(Map<?, ?> map, String key, String fallback) {
        if (map == null) return fallback;
        Object v = map.get(key);
        if (v == null) return fallback;
        if (v instanceof String) return (String) v;
        if (v instanceof Number || v instanceof Boolean) return String.valueOf(v);
        return fallback;
    }

    public static int optInt(Map<?, ?> map, String key, int fallback) {
        if (map == null) return fallback;
        Object v = map.get(key);
        if (v instanceof Number) {
            double d = ((Number) v).doubleValue();
            if (Double.isNaN(d) || Double.isInfinite(d)) return fallback;
            return (int) Math.round(d);
        }
        if (v instanceof String) {
            String s = ((String) v).trim();
            if (s.isEmpty()) return fallback;
            try {
                return (int) Math.round(Double.parseDouble(s));
            } catch (NumberFormatException e) {
                return fallback;
            }
        }
        return fallback;
    }

    public static long optLong(Map<?, ?> map, String key, long fallback) {
        if (map == null) return fallback;
        Object v = map.get(key);
        if (v instanceof Number) return ((Number) v).longValue();
        if (v instanceof String) {
            try {
                return Long.parseLong(((String) v).trim());
            } catch (NumberFormatException e) {
                return fallback;
            }
        }
        return fallback;
    }

    public static boolean optBoolean(Map<?, ?> map, String key, boolean fallback) {
        if (map == null) return fallback;
        Object v = map.get(key);
        if (v instanceof Boolean) return (Boolean) v;
        if (v instanceof String) {
            String s = ((String) v).trim();
            if ("true".equalsIgnoreCase(s)) return true;
            if ("false".equalsIgnoreCase(s)) return false;
        }
        return fallback;
    }

    /** 값이 Map이면 그대로, 아니면 null. */
    @SuppressWarnings("unchecked")
    public static Map<String, Object> optMap(Object value) {
        return value instanceof Map ? (Map<String, Object>) value : null;
    }

    /** 값이 List면 그대로, 아니면 빈 목록. */
    public static List<?> optList(Object value) {
        return value instanceof List ? (List<?>) value : new ArrayList<>();
    }

    /** 값이 숫자·문자열이면 정수로, 아니면 fallback. (null → fallback) */
    public static int asInt(Object value, int fallback) {
        if (value instanceof Number) {
            double d = ((Number) value).doubleValue();
            if (Double.isNaN(d) || Double.isInfinite(d)) return fallback;
            return (int) Math.round(d);
        }
        if (value instanceof String) {
            String s = ((String) value).trim();
            if (s.isEmpty()) return fallback;
            try {
                return (int) Math.round(Double.parseDouble(s));
            } catch (NumberFormatException e) {
                return fallback;
            }
        }
        return fallback;
    }

    // ---------------------------------------------------------------- 내부 파서

    private Object parseValue(int depth) {
        if (depth > MAX_DEPTH) throw error("JSON 중첩이 너무 깊어요.");
        skipWhitespace();
        if (pos >= src.length()) throw error("JSON이 갑자기 끝났어요.");
        char c = src.charAt(pos);
        switch (c) {
            case '{': return parseObjectValue(depth);
            case '[': return parseArrayValue(depth);
            case '"': return parseString();
            case 't': expectLiteral("true"); return Boolean.TRUE;
            case 'f': expectLiteral("false"); return Boolean.FALSE;
            case 'n': expectLiteral("null"); return null;
            default:
                if (c == '-' || (c >= '0' && c <= '9')) return parseNumber();
                throw error("예상치 못한 글자: '" + c + "'");
        }
    }

    private Map<String, Object> parseObjectValue(int depth) {
        Map<String, Object> map = new LinkedHashMap<>();
        pos++; // '{'
        skipWhitespace();
        if (peek() == '}') {
            pos++;
            return map;
        }
        while (true) {
            skipWhitespace();
            if (peek() != '"') throw error("객체 키는 문자열이어야 해요.");
            String key = parseString();
            skipWhitespace();
            if (peek() != ':') throw error("':'가 빠졌어요.");
            pos++;
            Object value = parseValue(depth + 1);
            map.put(key, value);
            skipWhitespace();
            char c = peek();
            if (c == ',') {
                pos++;
                skipWhitespace();
                if (peek() == '}') throw error("객체 끝에 쉼표가 남아 있어요.");
                continue;
            }
            if (c == '}') {
                pos++;
                return map;
            }
            throw error("객체를 닫는 '}'가 필요해요.");
        }
    }

    private List<Object> parseArrayValue(int depth) {
        List<Object> list = new ArrayList<>();
        pos++; // '['
        skipWhitespace();
        if (peek() == ']') {
            pos++;
            return list;
        }
        while (true) {
            Object value = parseValue(depth + 1);
            list.add(value);
            skipWhitespace();
            char c = peek();
            if (c == ',') {
                pos++;
                skipWhitespace();
                if (peek() == ']') throw error("배열 끝에 쉼표가 남아 있어요.");
                continue;
            }
            if (c == ']') {
                pos++;
                return list;
            }
            throw error("배열을 닫는 ']'가 필요해요.");
        }
    }

    private String parseString() {
        pos++; // '"'
        StringBuilder sb = new StringBuilder();
        while (pos < src.length()) {
            char c = src.charAt(pos++);
            if (c == '"') return sb.toString();
            if (c == '\\') {
                if (pos >= src.length()) throw error("이스케이프가 갑자기 끝났어요.");
                char e = src.charAt(pos++);
                switch (e) {
                    case '"': sb.append('"'); break;
                    case '\\': sb.append('\\'); break;
                    case '/': sb.append('/'); break;
                    case 'b': sb.append('\b'); break;
                    case 'f': sb.append('\f'); break;
                    case 'n': sb.append('\n'); break;
                    case 'r': sb.append('\r'); break;
                    case 't': sb.append('\t'); break;
                    case 'u': {
                        if (pos + 4 > src.length()) throw error("\\u 이스케이프가 짧아요.");
                        String hex = src.substring(pos, pos + 4);
                        try {
                            sb.append((char) Integer.parseInt(hex, 16));
                        } catch (NumberFormatException ex) {
                            throw error("\\u 이스케이프가 올바르지 않아요.");
                        }
                        pos += 4;
                        break;
                    }
                    default:
                        throw error("알 수 없는 이스케이프: \\" + e);
                }
            } else if (c < 0x20) {
                throw error("문자열 안에 제어 문자가 있어요.");
            } else {
                sb.append(c);
            }
        }
        throw error("문자열이 닫히지 않았어요.");
    }

    private Object parseNumber() {
        int start = pos;
        if (peek() == '-') pos++;
        int digitsStart = pos;
        while (pos < src.length() && isDigit(src.charAt(pos))) pos++;
        if (pos == digitsStart) throw error("숫자가 올바르지 않아요.");
        boolean isFloat = false;
        if (pos < src.length() && src.charAt(pos) == '.') {
            isFloat = true;
            pos++;
            int fracStart = pos;
            while (pos < src.length() && isDigit(src.charAt(pos))) pos++;
            if (pos == fracStart) throw error("소수부가 없어요.");
        }
        if (pos < src.length() && (src.charAt(pos) == 'e' || src.charAt(pos) == 'E')) {
            isFloat = true;
            pos++;
            if (pos < src.length() && (src.charAt(pos) == '+' || src.charAt(pos) == '-')) pos++;
            int expStart = pos;
            while (pos < src.length() && isDigit(src.charAt(pos))) pos++;
            if (pos == expStart) throw error("지수부가 없어요.");
        }
        String num = src.substring(start, pos);
        try {
            if (isFloat) return Double.parseDouble(num);
            return Long.parseLong(num);
        } catch (NumberFormatException e) {
            try {
                return Double.parseDouble(num);
            } catch (NumberFormatException ex) {
                throw error("숫자를 해석하지 못했어요: " + num);
            }
        }
    }

    private void expectLiteral(String literal) {
        if (!src.startsWith(literal, pos)) throw error("'" + literal + "'이(가) 필요해요.");
        pos += literal.length();
    }

    private void skipWhitespace() {
        while (pos < src.length()) {
            char c = src.charAt(pos);
            if (c == ' ' || c == '\n' || c == '\r' || c == '\t') pos++;
            else break;
        }
    }

    private char peek() {
        if (pos >= src.length()) throw error("JSON이 갑자기 끝났어요.");
        return src.charAt(pos);
    }

    private static boolean isDigit(char c) {
        return c >= '0' && c <= '9';
    }

    private IllegalArgumentException error(String message) {
        return new IllegalArgumentException(message + " (위치 " + pos + ")");
    }
}
