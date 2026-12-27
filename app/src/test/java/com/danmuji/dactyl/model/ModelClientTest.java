package com.danmuji.dactyl.model;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import com.danmuji.dactyl.testutil.TestHttpServer;

import org.junit.Test;

import java.util.concurrent.atomic.AtomicReference;

/**
 * Gemini·OpenAI REST 클라이언트({@link GeminiClient}, {@link OpenAiClient}) 단위 테스트 —
 * 로컬 HTTP 스텁 서버로 요청 형식(헤더·경로·본문)과 응답 파싱·오류 안내를 검증한다.
 */
public class ModelClientTest {

    private static final byte[] JPEG = {1, 2, 3, 4};

    private static ModelRequest request(String provider, String model, byte[] jpeg) {
        return new ModelRequest(provider, model, "test-api-key-1234", "SYSTEM", "USER TEXT", jpeg, 590, 1280);
    }

    // ================================================================ Gemini

    @Test
    public void gemini_sendsExpectedRequestAndParsesText() throws Exception {
        AtomicReference<TestHttpServer.Request> captured = new AtomicReference<>();
        try (TestHttpServer server = new TestHttpServer(req -> {
            captured.set(req);
            return TestHttpServer.Response.json(200,
                    "{\"candidates\":[{\"content\":{\"parts\":[{\"text\":\"{\\\"action\\\":\\\"done\\\"}\"}]},\"finishReason\":\"STOP\"}]}");
        })) {
            GeminiClient client = new GeminiClient(server.url(""));
            String out = client.complete(request("gemini", "gemini-2.5-flash", JPEG));

            assertEquals("{\"action\":\"done\"}", out);
            TestHttpServer.Request req = captured.get();
            assertNotNull(req);
            assertEquals("POST", req.method);
            assertEquals("/v1beta/models/gemini-2.5-flash:generateContent", req.path);
            // 키는 주소(쿼리)가 아니라 헤더로만 간다.
            assertEquals("", req.query);
            assertFalse(req.path.contains("key"));
            assertEquals("test-api-key-1234", req.header("x-goog-api-key"));
            assertTrue(req.header("content-type").contains("application/json"));

            assertTrue(req.body.contains("\"system_instruction\""));
            assertTrue(req.body.contains("\"text\":\"SYSTEM\""));
            assertTrue(req.body.contains("\"text\":\"USER TEXT\""));
            assertTrue(req.body.contains("\"inline_data\""));
            assertTrue(req.body.contains("\"mime_type\":\"image/jpeg\""));
            assertTrue(req.body.contains("\"data\":\"AQIDBA==\""));
            assertTrue(req.body.contains("\"responseMimeType\":\"application/json\""));
        }
    }

    @Test
    public void gemini_noImageOmitsInlineData() throws Exception {
        AtomicReference<TestHttpServer.Request> captured = new AtomicReference<>();
        try (TestHttpServer server = new TestHttpServer(req -> {
            captured.set(req);
            return TestHttpServer.Response.json(200,
                    "{\"candidates\":[{\"content\":{\"parts\":[{\"text\":\"{\\\"action\\\":\\\"wait\\\"}\"}]}}]}");
        })) {
            new GeminiClient(server.url("")).complete(request("gemini", "gemini-2.5-flash", null));
            assertFalse(captured.get().body.contains("inline_data"));
            assertTrue(captured.get().body.contains("\"text\":\"USER TEXT\""));
        }
    }

    @Test
    public void gemini_skipsThoughtPartsAndJoinsTextParts() throws Exception {
        String response = "{\"candidates\":[{\"content\":{\"parts\":["
                + "{\"text\":\"생각 중...\",\"thought\":true},"
                + "{\"text\":\"{\\\"action\\\":\"},"
                + "{\"text\":\"\\\"back\\\"}\"}]}}]}";
        assertEquals("{\"action\":\"back\"}", GeminiClient.parseResponse(response));
    }

    @Test
    public void gemini_normalizesModelNameAndStripsModelsPrefix() throws Exception {
        assertEquals("gemini-2.5-pro", GeminiClient.normalizeModelName(" models/gemini-2.5-pro "));
        assertEquals("", GeminiClient.normalizeModelName(null));
        assertEquals("gemini-2.5-flash", GeminiClient.normalizeModelName("gemini-2.5-flash"));
        GeminiClient client = new GeminiClient("https://example.com///");
        assertEquals("https://example.com/v1beta/models/gemini-2.5-flash:generateContent",
                client.endpoint("models/gemini-2.5-flash"));
    }

    @Test
    public void gemini_httpErrorsBecomeFriendlyKoreanMessages() throws Exception {
        try (TestHttpServer server = new TestHttpServer(req -> {
            if (req.path.contains("unauth")) {
                return TestHttpServer.Response.json(401, "{\"error\":{\"message\":\"API key not valid.\"}}");
            }
            if (req.path.contains("quota")) {
                return TestHttpServer.Response.json(429, "{\"error\":{\"message\":\"Quota exceeded\"}}");
            }
            return TestHttpServer.Response.json(404, "{\"error\":{\"message\":\"models/foo is not found\"}}");
        })) {
            GeminiClient client = new GeminiClient(server.url(""));
            try {
                client.complete(request("gemini", "unauth", null));
                fail("401 must throw");
            } catch (ModelException e) {
                assertEquals(401, e.httpCode);
                assertTrue(e.getMessage(), e.getMessage().contains("API 키"));
                assertTrue(e.getMessage().contains("API key not valid."));
            }
            try {
                client.complete(request("gemini", "quota", null));
                fail("429 must throw");
            } catch (ModelException e) {
                assertEquals(429, e.httpCode);
                assertTrue(e.getMessage().contains("429"));
            }
            try {
                client.complete(request("gemini", "missing-model", null));
                fail("404 must throw");
            } catch (ModelException e) {
                assertEquals(404, e.httpCode);
                assertTrue(e.getMessage().contains("모델 이름"));
            }
        }
    }

    @Test
    public void gemini_emptyCandidatesAndTruncatedTextThrow() {
        try {
            GeminiClient.parseResponse("{\"promptFeedback\":{\"blockReason\":\"SAFETY\"}}");
            fail("blocked prompt must throw");
        } catch (ModelException e) {
            assertTrue(e.getMessage().contains("거부"));
            assertTrue(e.getMessage().contains("SAFETY"));
        }
        try {
            GeminiClient.parseResponse("{\"candidates\":[{\"finishReason\":\"MAX_TOKENS\",\"content\":{\"parts\":[]}}]}");
            fail("MAX_TOKENS must throw");
        } catch (ModelException e) {
            assertTrue(e.getMessage().contains("길어 잘렸어요"));
        }
        try {
            GeminiClient.parseResponse("{\"candidates\":[{\"finishReason\":\"STOP\"}]}");
            fail("empty response must throw");
        } catch (ModelException e) {
            assertTrue(e.getMessage().contains("행동을 내지 않았어요"));
        }
        try {
            GeminiClient.parseResponse("[1,2,3]");
            fail("array root must throw");
        } catch (ModelException e) {
            assertTrue(e.getMessage().contains("해석"));
        }
        try {
            GeminiClient.parseResponse("");
            fail("blank must throw");
        } catch (ModelException e) {
            assertTrue(e.getMessage().contains("비어"));
        }
        try {
            GeminiClient.parseResponse("{\"error\":{\"message\":\"server exploded\"}}");
            fail("error object must throw");
        } catch (ModelException e) {
            assertTrue(e.getMessage().contains("server exploded"));
        }
    }

    @Test
    public void gemini_validatesInputsBeforeNetworkCall() {
        GeminiClient client = new GeminiClient("http://127.0.0.1:1");
        try {
            client.complete(new ModelRequest("gemini", "gemini-2.5-flash", "  ", "s", "u", null, 0, 0));
            fail("blank key must throw");
        } catch (ModelException e) {
            assertTrue(e.getMessage().contains("API 키"));
        }
        try {
            client.complete(new ModelRequest("gemini", " ", "key-1234567890", "s", "u", null, 0, 0));
            fail("blank model must throw");
        } catch (ModelException e) {
            assertTrue(e.getMessage().contains("모델 이름"));
        }
        try {
            client.complete(null);
            fail("null request must throw");
        } catch (ModelException e) {
            assertTrue(e.getMessage().contains("비어"));
        }
    }

    @Test
    public void gemini_connectionFailureBecomesFriendlyMessage() {
        GeminiClient client = new GeminiClient("http://127.0.0.1:1");
        try {
            client.complete(request("gemini", "gemini-2.5-flash", null));
            fail("connection must fail");
        } catch (ModelException e) {
            assertEquals(0, e.httpCode);
            assertTrue(e.getMessage(), e.getMessage().contains("연결하지 못했어요"));
        }
    }

    // ================================================================ OpenAI

    @Test
    public void openAi_sendsExpectedRequestAndParsesContent() throws Exception {
        AtomicReference<TestHttpServer.Request> captured = new AtomicReference<>();
        try (TestHttpServer server = new TestHttpServer(req -> {
            captured.set(req);
            return TestHttpServer.Response.json(200,
                    "{\"choices\":[{\"message\":{\"role\":\"assistant\",\"content\":\"{\\\"action\\\":\\\"done\\\"}\"},\"finish_reason\":\"stop\"}]}");
        })) {
            OpenAiClient client = new OpenAiClient(server.url(""));
            String out = client.complete(request("openai", "gpt-4o-mini", JPEG));

            assertEquals("{\"action\":\"done\"}", out);
            TestHttpServer.Request req = captured.get();
            assertNotNull(req);
            assertEquals("POST", req.method);
            assertEquals("/v1/chat/completions", req.path);
            assertEquals("Bearer test-api-key-1234", req.header("authorization"));
            assertTrue(req.body.contains("\"model\":\"gpt-4o-mini\""));
            assertTrue(req.body.contains("\"role\":\"system\""));
            assertTrue(req.body.contains("\"role\":\"user\""));
            assertTrue(req.body.contains("\"type\":\"image_url\""));
            assertTrue(req.body.contains("\"url\":\"data:image/jpeg;base64,AQIDBA==\""));
            assertTrue(req.body.contains("\"detail\":\"low\""));
        }
    }

    @Test
    public void openAi_noImageUsesPlainStringContent() throws Exception {
        AtomicReference<TestHttpServer.Request> captured = new AtomicReference<>();
        try (TestHttpServer server = new TestHttpServer(req -> {
            captured.set(req);
            return TestHttpServer.Response.json(200,
                    "{\"choices\":[{\"message\":{\"content\":\"{\\\"action\\\":\\\"back\\\"}\"}}]}");
        })) {
            new OpenAiClient(server.url("")).complete(request("openai", "gpt-4o-mini", null));
            assertFalse(captured.get().body.contains("image_url"));
            assertTrue(captured.get().body.contains("\"content\":\"USER TEXT\""));
        }
    }

    @Test
    public void openAi_parsesContentArrayPartsAndRejectsEmptyOrRefusal() throws Exception {
        assertEquals("{\"action\":\"wait\"}", OpenAiClient.parseResponse(
                "{\"choices\":[{\"message\":{\"content\":[{\"type\":\"text\",\"text\":\"{\\\"action\\\":\"},{\"type\":\"text\",\"text\":\"\\\"wait\\\"}\"}]}}]}"));

        try {
            OpenAiClient.parseResponse("{\"choices\":[{\"message\":{\"content\":\"\",\"refusal\":\"I can't help\"}}]}");
            fail("refusal must throw");
        } catch (ModelException e) {
            assertTrue(e.getMessage().contains("거부"));
            assertTrue(e.getMessage().contains("I can't help"));
        }
        try {
            OpenAiClient.parseResponse("{\"choices\":[{\"message\":{\"content\":null},\"finish_reason\":\"length\"}]}");
            fail("length must throw");
        } catch (ModelException e) {
            assertTrue(e.getMessage().contains("길어 잘렸어요"));
        }
        try {
            OpenAiClient.parseResponse("{\"choices\":[]}");
            fail("empty choices must throw");
        } catch (ModelException e) {
            assertTrue(e.getMessage().contains("비어"));
        }
        try {
            OpenAiClient.parseResponse("not json");
            fail("invalid json must throw");
        } catch (ModelException e) {
            assertTrue(e.getMessage().contains("해석"));
        }
    }

    @Test
    public void openAi_httpErrorsBecomeFriendlyKoreanMessages() throws Exception {
        try (TestHttpServer server = new TestHttpServer(req -> {
            if ("/v1/chat/completions".equals(req.path) && req.body.contains("forbidden")) {
                return TestHttpServer.Response.json(403, "{\"error\":{\"message\":\"model not allowed\"}}");
            }
            if (req.body.contains("bad-request")) {
                return TestHttpServer.Response.json(400, "{\"error\":{\"message\":\"invalid model\"}}");
            }
            return TestHttpServer.Response.json(401, "{\"error\":{\"message\":\"Incorrect API key\"}}");
        })) {
            OpenAiClient client = new OpenAiClient(server.url(""));

            try {
                client.complete(new ModelRequest("openai", "forbidden", "key-1234567890", "s", "u", null, 0, 0));
                fail("403 must throw");
            } catch (ModelException e) {
                assertEquals(403, e.httpCode);
                assertTrue(e.getMessage().contains("권한"));
                assertTrue(e.getMessage().contains("model not allowed"));
            }
            try {
                client.complete(new ModelRequest("openai", "bad-request", "key-1234567890", "s", "u", null, 0, 0));
                fail("400 must throw");
            } catch (ModelException e) {
                assertEquals(400, e.httpCode);
                assertTrue(e.getMessage().contains("HTTP 400"));
            }
            try {
                client.complete(new ModelRequest("openai", "gpt-4o-mini", "key-1234567890", "s", "u", null, 0, 0));
                fail("401 must throw");
            } catch (ModelException e) {
                assertEquals(401, e.httpCode);
                assertTrue(e.getMessage().contains("API 키"));
            }
        }
    }

    @Test
    public void openAi_validatesInputsAndConnectionFailure() {
        OpenAiClient client = new OpenAiClient("http://127.0.0.1:1");
        try {
            client.complete(new ModelRequest("openai", "gpt-4o-mini", "", "s", "u", null, 0, 0));
            fail("blank key must throw");
        } catch (ModelException e) {
            assertTrue(e.getMessage().contains("API 키"));
        }
        try {
            client.complete(new ModelRequest("openai", "", "key-1234567890", "s", "u", null, 0, 0));
            fail("blank model must throw");
        } catch (ModelException e) {
            assertTrue(e.getMessage().contains("모델 이름"));
        }
        try {
            client.complete(new ModelRequest("openai", "gpt-4o-mini", "key-1234567890", "s", "u", null, 0, 0));
            fail("connection must fail");
        } catch (ModelException e) {
            assertEquals(0, e.httpCode);
            assertTrue(e.getMessage().contains("연결하지 못했어요"));
        }
    }

    @Test
    public void modelErrors_describeHttpErrorIncludesServerDetail() {
        String msg = ModelErrors.describeHttpError(500, "internal boom");
        assertTrue(msg.contains("HTTP 500"));
        assertTrue(msg.contains("[internal boom]"));
        assertFalse(ModelErrors.describeHttpError(502, null).contains("["));
    }
}
