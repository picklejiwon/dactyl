package com.danmuji.dactyl.model;

import com.danmuji.dactyl.util.JsonParser;

import java.io.IOException;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * OpenAI Chat Completions 클라이언트 — {@code POST /v1/chat/completions}.
 *
 * <p>요청: system 메시지 + user 메시지(텍스트 + 스크린샷 1장 data URL, detail:"low").
 * 응답: choices[0].message.content(문자열 또는 파트 배열). 키는 {@code Authorization: Bearer} 헤더.</p>
 */
public final class OpenAiClient implements ModelClient {

    public static final String DEFAULT_BASE_URL = "https://api.openai.com";

    private final String baseUrl;

    public OpenAiClient() {
        this(DEFAULT_BASE_URL);
    }

    public OpenAiClient(String baseUrl) {
        String b = baseUrl == null ? DEFAULT_BASE_URL : baseUrl.trim();
        while (b.endsWith("/")) b = b.substring(0, b.length() - 1);
        this.baseUrl = b;
    }

    public String endpoint() {
        return baseUrl + "/v1/chat/completions";
    }

    @Override
    public String complete(ModelRequest request) throws ModelException {
        if (request == null) throw new ModelException("요청이 비어 있어요.");
        if (request.apiKey == null || request.apiKey.trim().isEmpty()) {
            throw new ModelException("OpenAI API 키가 비어 있어요.");
        }
        if (request.modelName == null || request.modelName.trim().isEmpty()) {
            throw new ModelException("모델 이름을 입력해 주세요.");
        }
        String body = buildRequestBody(request);
        Map<String, String> headers = new HashMap<>();
        headers.put("Authorization", "Bearer " + request.apiKey.trim());

        Http.Response response;
        try {
            response = Http.postJson(endpoint(), body, headers);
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
        sb.append("{\"model\":").append(JsonParser.quote(req.modelName == null ? "" : req.modelName.trim()));
        sb.append(",\"messages\":[{\"role\":\"system\",\"content\":")
                .append(JsonParser.quote(req.systemPrompt == null ? "" : req.systemPrompt)).append("},");
        sb.append("{\"role\":\"user\",\"content\":");
        if (req.jpeg != null && req.jpeg.length > 0) {
            sb.append("[{\"type\":\"text\",\"text\":")
                    .append(JsonParser.quote(req.userText == null ? "" : req.userText)).append("},");
            sb.append("{\"type\":\"image_url\",\"image_url\":{\"url\":\"data:image/jpeg;base64,")
                    .append(Base64.getEncoder().encodeToString(req.jpeg)).append("\",\"detail\":\"low\"}}]");
        } else {
            sb.append(JsonParser.quote(req.userText == null ? "" : req.userText));
        }
        sb.append("}]}");
        return sb.toString();
    }

    public static String parseResponse(String json) throws ModelException {
        if (json == null || json.trim().isEmpty()) {
            throw new ModelException("OpenAI 응답이 비어 있어요.");
        }
        Map<String, Object> root;
        try {
            root = JsonParser.parseObject(json);
        } catch (IllegalArgumentException e) {
            throw new ModelException("OpenAI 응답을 해석하지 못했어요.");
        }
        Map<String, Object> error = JsonParser.optMap(root.get("error"));
        if (error != null) {
            String msg = JsonParser.optString(error, "message", "알 수 없는 오류");
            throw new ModelException("OpenAI 서버 오류: " + msg);
        }
        List<?> choices = JsonParser.optList(root.get("choices"));
        if (choices.isEmpty()) {
            throw new ModelException("모델 응답이 비어 있어요.");
        }
        Map<String, Object> choice = JsonParser.optMap(choices.get(0));
        if (choice == null) throw new ModelException("모델 응답 형식이 올바르지 않아요.");
        Map<String, Object> message = JsonParser.optMap(choice.get("message"));
        if (message == null) throw new ModelException("모델 응답 형식이 올바르지 않아요.");

        Object contentObj = message.get("content");
        StringBuilder text = new StringBuilder();
        if (contentObj instanceof String) {
            text.append((String) contentObj);
        } else if (contentObj instanceof List) {
            for (Object o : (List<?>) contentObj) {
                Map<String, Object> part = JsonParser.optMap(o);
                if (part == null) continue;
                String t = JsonParser.optString(part, "text", null);
                if (t != null) text.append(t);
            }
        }
        String out = text.toString().trim();
        if (out.isEmpty()) {
            String refusal = JsonParser.optString(message, "refusal", "");
            if (!refusal.trim().isEmpty()) {
                throw new ModelException("모델이 응답을 거부했어요: " + refusal.trim());
            }
            String finish = JsonParser.optString(choice, "finish_reason", "");
            if ("length".equals(finish)) {
                throw new ModelException("모델 응답이 길어 잘렸어요. 다시 시도해 주세요.");
            }
            throw new ModelException("모델이 행동을 내지 않았어요" + (finish.isEmpty() ? "" : " (" + finish + ")"));
        }
        return out;
    }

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
