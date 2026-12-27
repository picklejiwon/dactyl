package com.danmuji.dactyl.model;

import com.danmuji.dactyl.util.JsonParser;

import java.io.IOException;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Gemini REST 클라이언트 — {@code POST /v1beta/models/{model}:generateContent}.
 *
 * <p>API 키는 URL 쿼리(?)가 아니라 {@code x-goog-api-key} 헤더로 보낸다(주소·로그에 키가 남지 않게).
 * 요청: 시스템 지시 + 이번 턴 텍스트 + 스크린샷 1장(inline_data, image/jpeg), 응답은 JSON 모드.</p>
 *
 * <p>순수 자바라 JVM 단위 테스트에서 로컬 HTTP 스텁 서버로 요청 형식·응답 파싱·오류를 그대로 검증한다.</p>
 */
public final class GeminiClient implements ModelClient {

    public static final String DEFAULT_BASE_URL = "https://generativelanguage.googleapis.com";

    private final String baseUrl;

    public GeminiClient() {
        this(DEFAULT_BASE_URL);
    }

    /** baseUrl은 테스트용으로 로컬 HTTP 주소를 넣을 수 있다. */
    public GeminiClient(String baseUrl) {
        String b = baseUrl == null ? DEFAULT_BASE_URL : baseUrl.trim();
        while (b.endsWith("/")) b = b.substring(0, b.length() - 1);
        this.baseUrl = b;
    }

    /** "models/gemini-2.5-flash" 같은 입력에서 앞의 models/ 를 떼고 공백을 정리한다. */
    public static String normalizeModelName(String model) {
        String m = model == null ? "" : model.trim();
        if (m.startsWith("models/")) m = m.substring("models/".length());
        return m.trim();
    }

    public String endpoint(String modelName) {
        return baseUrl + "/v1beta/models/" + normalizeModelName(modelName) + ":generateContent";
    }

    @Override
    public String complete(ModelRequest request) throws ModelException {
        if (request == null) throw new ModelException("요청이 비어 있어요.");
        if (request.apiKey == null || request.apiKey.trim().isEmpty()) {
            throw new ModelException("Gemini API 키가 비어 있어요.");
        }
        if (normalizeModelName(request.modelName).isEmpty()) {
            throw new ModelException("모델 이름을 입력해 주세요.");
        }
        String body = buildRequestBody(request);
        Map<String, String> headers = new HashMap<>();
        headers.put("x-goog-api-key", request.apiKey.trim());

        Http.Response response;
        try {
            response = Http.postJson(endpoint(request.modelName), body, headers);
        } catch (IOException e) {
            throw new ModelException(ModelErrors.describeNetworkError(e));
        }
        if (response.code < 200 || response.code >= 300) {
            throw new ModelException(ModelErrors.describeHttpError(response.code, extractErrorMessage(response.body)),
                    response.code);
        }
        return parseResponse(response.body);
    }

    public static String buildRequestBody(ModelRequest req) {
        StringBuilder sb = new StringBuilder();
        sb.append("{\"system_instruction\":{\"parts\":[{\"text\":")
                .append(JsonParser.quote(req.systemPrompt == null ? "" : req.systemPrompt))
                .append("}]},\"contents\":[{\"role\":\"user\",\"parts\":[{\"text\":")
                .append(JsonParser.quote(req.userText == null ? "" : req.userText)).append('}');
        if (req.jpeg != null && req.jpeg.length > 0) {
            sb.append(",{\"inline_data\":{\"mime_type\":\"image/jpeg\",\"data\":\"")
                    .append(Base64.getEncoder().encodeToString(req.jpeg)).append("\"}}");
        }
        sb.append("]}],\"generationConfig\":{\"temperature\":0.1,\"maxOutputTokens\":1024,")
                .append("\"responseMimeType\":\"application/json\"}}");
        return sb.toString();
    }

    public static String parseResponse(String json) throws ModelException {
        if (json == null || json.trim().isEmpty()) {
            throw new ModelException("Gemini 응답이 비어 있어요.");
        }
        Map<String, Object> root;
        try {
            root = JsonParser.parseObject(json);
        } catch (IllegalArgumentException e) {
            throw new ModelException("Gemini 응답을 해석하지 못했어요.");
        }
        Map<String, Object> error = JsonParser.optMap(root.get("error"));
        if (error != null) {
            String msg = JsonParser.optString(error, "message", "알 수 없는 오류");
            throw new ModelException("Gemini 서버 오류: " + msg);
        }
        List<?> candidates = JsonParser.optList(root.get("candidates"));
        if (candidates.isEmpty()) {
            Map<String, Object> feedback = JsonParser.optMap(root.get("promptFeedback"));
            String blockReason = feedback == null ? "" : JsonParser.optString(feedback, "blockReason", "");
            if (!blockReason.isEmpty()) {
                throw new ModelException("모델이 응답을 거부했어요 (사유: " + blockReason + ")");
            }
            throw new ModelException("모델 응답이 비어 있어요.");
        }
        Map<String, Object> first = JsonParser.optMap(candidates.get(0));
        if (first == null) throw new ModelException("모델 응답 형식이 올바르지 않아요.");

        Map<String, Object> content = JsonParser.optMap(first.get("content"));
        List<?> parts = content == null ? null : JsonParser.optList(content.get("parts"));
        StringBuilder text = new StringBuilder();
        if (parts != null) {
            for (Object o : parts) {
                Map<String, Object> part = JsonParser.optMap(o);
                if (part == null) continue;
                // thinking 모델의 사고 과정 파트(thought=true)는 건너뛴다.
                if (Boolean.TRUE.equals(part.get("thought"))) continue;
                String t = JsonParser.optString(part, "text", null);
                if (t != null) text.append(t);
            }
        }
        String out = text.toString().trim();
        if (out.isEmpty()) {
            String finish = JsonParser.optString(first, "finishReason", "");
            if ("MAX_TOKENS".equals(finish)) {
                throw new ModelException("모델 응답이 길어 잘렸어요. 다시 시도해 주세요.");
            }
            if ("SAFETY".equals(finish) || "PROHIBITED_CONTENT".equals(finish)
                    || "BLOCKLIST".equals(finish) || "SPII".equals(finish)) {
                throw new ModelException("모델이 안전 정책상 응답을 거부했어요 (" + finish + ").");
            }
            throw new ModelException("모델이 행동을 내지 않았어요" + (finish.isEmpty() ? "" : " (" + finish + ")"));
        }
        return out;
    }

    /** 오류 응답 JSON에서 error.message를 꺼낸다. 없으면 빈 문자열. */
    static String extractErrorMessage(String body) {
        if (body == null) return "";
        try {
            Map<String, Object> root = JsonParser.parseObject(body);
            Map<String, Object> error = JsonParser.optMap(root.get("error"));
            if (error != null) return JsonParser.optString(error, "message", "");
        } catch (IllegalArgumentException ignored) {
            // JSON이 아니면 본문을 잘라 쓴다.
        }
        return body.length() > 200 ? body.substring(0, 200) : body;
    }
}
