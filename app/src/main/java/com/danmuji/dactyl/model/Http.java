package com.danmuji.dactyl.model;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.Map;

/**
 * 순수 자바 HTTP 도우미 — {@link HttpURLConnection}만 사용한다(외부 라이브러리 0).
 * Android·JVM 모두에서 그대로 동작해 단위 테스트(로컬 HTTP 스텁 서버)로 검증할 수 있다.
 */
final class Http {

    static final int CONNECT_TIMEOUT_MS = 20_000;
    static final int READ_TIMEOUT_MS = 90_000;
    private static final int MAX_BODY_BYTES = 2 * 1024 * 1024;
    private static final String USER_AGENT = "Dactyl/0.1.0 (Android)";

    private Http() {
    }

    static final class Response {
        final int code;
        final String body;

        Response(int code, String body) {
            this.code = code;
            this.body = body == null ? "" : body;
        }
    }

    static Response postJson(String urlString, String jsonBody, Map<String, String> headers) throws IOException {
        HttpURLConnection conn = open(urlString, "POST", "application/json, */*", headers);
        byte[] bytes = jsonBody.getBytes(StandardCharsets.UTF_8);
        conn.setRequestProperty("Content-Type", "application/json; charset=utf-8");
        conn.setDoOutput(true);
        // setFixedLengthStreamingMode는 쓰지 않는다 — JDK HttpURLConnection이 4xx 응답의
        // 오류 본문(getErrorStream)을 비워 돌려줘 서버 오류 메시지를 잃는다.
        try {
            OutputStream out = conn.getOutputStream();
            try {
                out.write(bytes);
                out.flush();
            } finally {
                out.close();
            }
            return readResponse(conn);
        } finally {
            conn.disconnect();
        }
    }

    static Response get(String urlString, String accept, Map<String, String> headers) throws IOException {
        HttpURLConnection conn = open(urlString, "GET", accept == null ? "*/*" : accept, headers);
        try {
            return readResponse(conn);
        } finally {
            conn.disconnect();
        }
    }

    private static HttpURLConnection open(String urlString, String method, String accept,
                                          Map<String, String> headers) throws IOException {
        URL url = new URL(urlString);
        HttpURLConnection conn = (HttpURLConnection) url.openConnection();
        conn.setRequestMethod(method);
        conn.setConnectTimeout(CONNECT_TIMEOUT_MS);
        conn.setReadTimeout(READ_TIMEOUT_MS);
        conn.setUseCaches(false);
        conn.setRequestProperty("Accept", accept);
        conn.setRequestProperty("User-Agent", USER_AGENT);
        if (headers != null) {
            for (Map.Entry<String, String> e : headers.entrySet()) {
                if (e.getKey() != null && e.getValue() != null) {
                    conn.setRequestProperty(e.getKey(), e.getValue());
                }
            }
        }
        return conn;
    }

    private static Response readResponse(HttpURLConnection conn) throws IOException {
        int code = conn.getResponseCode();
        InputStream in = code >= 400 ? conn.getErrorStream() : conn.getInputStream();
        return new Response(code, readAll(in));
    }

    static String readAll(InputStream in) throws IOException {
        if (in == null) return "";
        try {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int total = 0;
            int n;
            while ((n = in.read(buf)) != -1) {
                total += n;
                if (total > MAX_BODY_BYTES) {
                    out.write(buf, 0, n);
                    break;
                }
                out.write(buf, 0, n);
            }
            return out.toString(StandardCharsets.UTF_8.name());
        } finally {
            try {
                in.close();
            } catch (IOException ignored) {
                // 닫기 실패 무시
            }
        }
    }
}
