package com.danmuji.dactyl.testutil;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketException;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/**
 * 테스트용 아주 작은 HTTP/1.1 스텁 서버 — JDK {@code com.sun.net.httpserver}가 Android 단위 테스트
 * 컴파일 경로에 없어서 {@link ServerSocket}으로 직접 띄운다(127.0.0.1 임의 포트).
 *
 * <p>요청 메서드·경로·쿼리·헤더(소문자 키)·본문을 핸들러에 넘기고, 핸들러가 돌려준 상태·헤더·본문을
 * {@code Connection: close}로 응답한다. 요청은 순서대로 하나씩 처리한다.</p>
 */
public final class TestHttpServer implements AutoCloseable {

    public static final class Request {
        public final String method;
        public final String path;
        public final String query;
        public final Map<String, String> headers;
        public final String body;

        Request(String method, String path, String query, Map<String, String> headers, String body) {
            this.method = method;
            this.path = path;
            this.query = query;
            this.headers = headers;
            this.body = body;
        }

        public String header(String name) {
            return headers.get(name == null ? null : name.toLowerCase(Locale.ROOT));
        }
    }

    public static final class Response {
        public int status = 200;
        public final Map<String, String> headers = new LinkedHashMap<>();
        public byte[] body = new byte[0];
        public boolean chunked;

        public static Response text(int status, String body, String contentType) {
            Response r = new Response();
            r.status = status;
            r.headers.put("Content-Type", contentType);
            r.body = body == null ? new byte[0] : body.getBytes(StandardCharsets.UTF_8);
            return r;
        }

        public static Response json(int status, String json) {
            return text(status, json, "application/json; charset=utf-8");
        }

        public static Response bytes(int status, byte[] body, String contentType) {
            Response r = new Response();
            r.status = status;
            r.headers.put("Content-Type", contentType);
            r.body = body == null ? new byte[0] : body;
            return r;
        }

        public Response header(String name, String value) {
            headers.put(name, value);
            return this;
        }

        public Response chunked() {
            this.chunked = true;
            return this;
        }
    }

    public interface Handler {
        Response handle(Request request);
    }

    private final ServerSocket serverSocket;
    private final Handler handler;
    private final Thread thread;
    private volatile boolean running = true;
    private final int port;

    public TestHttpServer(Handler handler) throws IOException {
        this.handler = handler;
        this.serverSocket = new ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"));
        this.port = serverSocket.getLocalPort();
        this.thread = new Thread(this::serveLoop, "test-http-stub");
        this.thread.setDaemon(true);
        this.thread.start();
    }

    public String url(String path) {
        return String.format(Locale.ROOT, "http://127.0.0.1:%d%s", port, path);
    }

    public int port() {
        return port;
    }

    @Override
    public void close() {
        running = false;
        try {
            serverSocket.close();
        } catch (IOException ignored) {
            // 무시
        }
        try {
            thread.join(2000);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private void serveLoop() {
        while (running) {
            try (Socket socket = serverSocket.accept()) {
                handleConnection(socket);
            } catch (SocketException e) {
                return;
            } catch (IOException e) {
                if (!running) return;
            }
        }
    }

    private void handleConnection(Socket socket) throws IOException {
        socket.setSoTimeout(5000);
        InputStream in = socket.getInputStream();

        String requestLine = readLine(in);
        if (requestLine == null || requestLine.isEmpty()) return;
        String[] parts = requestLine.split(" ");
        if (parts.length < 2) return;
        String method = parts[0];
        String target = parts[1];
        String query = "";
        int q = target.indexOf('?');
        if (q >= 0) {
            query = target.substring(q + 1);
            target = target.substring(0, q);
        }

        Map<String, String> headers = new LinkedHashMap<>();
        String line;
        while ((line = readLine(in)) != null && !line.isEmpty()) {
            int colon = line.indexOf(':');
            if (colon > 0) {
                headers.put(line.substring(0, colon).trim().toLowerCase(Locale.ROOT),
                        line.substring(colon + 1).trim());
            }
        }
        int contentLength = 0;
        String cl = headers.get("content-length");
        if (cl != null) {
            try {
                contentLength = Integer.parseInt(cl.trim());
            } catch (NumberFormatException ignored) {
                contentLength = 0;
            }
        }
        byte[] bodyBytes = readN(in, contentLength);
        String body = new String(bodyBytes, StandardCharsets.UTF_8);

        Response response;
        try {
            response = handler.handle(new Request(method, target, query, headers, body));
            if (response == null) response = Response.text(500, "no response", "text/plain");
        } catch (RuntimeException e) {
            response = Response.text(500, "handler error: " + e.getMessage(), "text/plain");
        }

        OutputStream out = socket.getOutputStream();
        StringBuilder head = new StringBuilder();
        head.append("HTTP/1.1 ").append(response.status).append(' ').append(reasonPhrase(response.status)).append("\r\n");
        head.append("Connection: close\r\n");
        boolean hasType = false;
        for (Map.Entry<String, String> e : response.headers.entrySet()) {
            if ("Content-Type".equalsIgnoreCase(e.getKey())) hasType = true;
            head.append(e.getKey()).append(": ").append(e.getValue()).append("\r\n");
        }
        if (!hasType) head.append("Content-Type: application/octet-stream\r\n");
        if (response.chunked) {
            head.append("Transfer-Encoding: chunked\r\n\r\n");
            out.write(head.toString().getBytes(StandardCharsets.US_ASCII));
            if (response.body.length > 0) {
                out.write((Integer.toHexString(response.body.length) + "\r\n").getBytes(StandardCharsets.US_ASCII));
                out.write(response.body);
                out.write("\r\n".getBytes(StandardCharsets.US_ASCII));
            }
            out.write("0\r\n\r\n".getBytes(StandardCharsets.US_ASCII));
        } else {
            head.append("Content-Length: ").append(response.body.length).append("\r\n\r\n");
            out.write(head.toString().getBytes(StandardCharsets.US_ASCII));
            out.write(response.body);
        }
        out.flush();
    }

    private static String readLine(InputStream in) throws IOException {
        ByteArrayOutputStream buf = new ByteArrayOutputStream();
        int prev = -1;
        int c;
        while ((c = in.read()) != -1) {
            if (c == '\n') {
                byte[] bytes = buf.toByteArray();
                int len = bytes.length;
                if (len > 0 && bytes[len - 1] == '\r') len--;
                return new String(bytes, 0, len, StandardCharsets.US_ASCII);
            }
            buf.write(c);
            prev = c;
        }
        if (buf.size() == 0 && prev == -1) return null;
        return new String(buf.toByteArray(), StandardCharsets.US_ASCII);
    }

    private static byte[] readN(InputStream in, int n) throws IOException {
        if (n <= 0) return new byte[0];
        byte[] data = new byte[n];
        int read = 0;
        while (read < n) {
            int r = in.read(data, read, n - read);
            if (r < 0) break;
            read += r;
        }
        if (read == n) return data;
        byte[] shorter = new byte[read];
        System.arraycopy(data, 0, shorter, 0, read);
        return shorter;
    }

    private static String reasonPhrase(int status) {
        switch (status) {
            case 200: return "OK";
            case 301: return "Moved Permanently";
            case 302: return "Found";
            case 303: return "See Other";
            case 307: return "Temporary Redirect";
            case 308: return "Permanent Redirect";
            case 400: return "Bad Request";
            case 401: return "Unauthorized";
            case 403: return "Forbidden";
            case 404: return "Not Found";
            case 429: return "Too Many Requests";
            case 500: return "Internal Server Error";
            case 503: return "Service Unavailable";
            default: return "Error";
        }
    }
}
