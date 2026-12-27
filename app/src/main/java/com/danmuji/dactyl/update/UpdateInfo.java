package com.danmuji.dactyl.update;

import com.danmuji.dactyl.util.JsonParser;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.Map;

/**
 * 인앱 업데이트용 version.json 해석·버전 비교 — 순수 자바(Android 의존 없음, 단위 테스트 대상).
 *
 * <p>앱의 [업데이트 확인]은 <b>버전 JSON URL</b>(https)에서 아래 모양의 JSON을 읽는다.
 * 주소 입력칸은 {@link #DEFAULT_VERSION_JSON_URL}로 미리 채워지므로, 버튼만 누르면 바로 확인된다.</p>
 * <pre>
 * {
 *   "versionCode": 2,
 *   "versionName": "0.1.1",
 *   "apkUrl": "https://raw.githubusercontent.com/picklejiwon/dactyl/main/updates/dactyl-latest.apk",
 *   "notes": "변경 요약"
 * }
 * </pre>
 *
 * <p>이 클래스가 읽는 필드는 {@code versionCode}, {@code versionName}, {@code apkUrl}, {@code notes} 네 가지다.
 * 버전 파일에 {@code changelog}·{@code sha256} 같은 다른 필드가 더 있어도 무시한다.</p>
 *
 * <p>versionCode가 현재 앱(BuildConfig.VERSION_CODE)보다 높으면 새 버전이 있다.
 * apkUrl이 없으면 두 번째 인자로 준 기본 주소를 쓰고, 기본 주소도 없으면 오류로 안내한다.</p>
 */
public final class UpdateInfo {

    /** 닥틸 기본 버전 JSON 주소 — picklejiwon/dactyl 공개 저장소의 main 브랜치. */
    public static final String DEFAULT_VERSION_JSON_URL =
            "https://raw.githubusercontent.com/picklejiwon/dactyl/main/updates/version.json";

    /** 기본 APK 주소 — version.json의 apkUrl이 비어 있을 때 대신 쓸 주소. */
    public static final String DEFAULT_APK_URL =
            "https://raw.githubusercontent.com/picklejiwon/dactyl/main/updates/dactyl-latest.apk";

    /** 예전 이름(호환용) — {@link #DEFAULT_VERSION_JSON_URL}와 같은 값. */
    @Deprecated
    public static final String EXAMPLE_VERSION_JSON_URL = DEFAULT_VERSION_JSON_URL;

    private static final int MAX_JSON_BYTES = 64 * 1024;
    private static final int CONNECT_TIMEOUT_MS = 15_000;
    private static final int READ_TIMEOUT_MS = 20_000;

    public final int versionCode;
    public final String versionName;
    public final String apkUrl;
    public final String notes;

    private UpdateInfo(int versionCode, String versionName, String apkUrl, String notes) {
        this.versionCode = versionCode;
        this.versionName = versionName;
        this.apkUrl = apkUrl;
        this.notes = notes;
    }

    /** version.json이 없거나(404)·형식이 틀렸을 때 — 메시지는 그대로 사용자에게 보여 줄 한글 문구 */
    public static final class UpdateException extends Exception {
        public UpdateException(String message) {
            super(message);
        }
    }

    // ---------------------------------------------------------------- 주소

    /** 버전 JSON URL로 쓸 수 있는 주소인지 — https만, 호스트가 있어야 한다. */
    public static boolean isValidVersionUrl(String url) {
        if (url == null) return false;
        String trimmed = url.trim();
        if (!trimmed.startsWith("https://")) return false;
        String rest = trimmed.substring("https://".length());
        if (rest.isEmpty()) return false;
        int slash = rest.indexOf('/');
        String host = slash >= 0 ? rest.substring(0, slash) : rest;
        if (host.isEmpty() || host.indexOf('.') < 0) return false;
        for (int i = 0; i < trimmed.length(); i++) {
            char c = trimmed.charAt(i);
            if (Character.isWhitespace(c) || c == '"' || c == '<' || c == '>') return false;
        }
        return true;
    }

    /** 캐시 방지용 {@code ?t=타임스탬프} 쿼리를 붙인 version.json 주소 */
    public static String versionJsonUrl(String baseUrl, long timestampMillis) {
        String base = baseUrl == null ? "" : baseUrl.trim();
        String separator;
        if (base.endsWith("?") || base.endsWith("&")) separator = "";
        else if (base.contains("?")) separator = "&";
        else separator = "?";
        return base + separator + "t=" + Math.max(0L, timestampMillis);
    }

    // ---------------------------------------------------------------- 가져오기

    /** https version.json을 읽어 문자열로 돌려준다. (실패 시 한글 안내가 담긴 UpdateException) */
    public static String fetchJson(String url) throws UpdateException {
        return fetchJson(url, true);
    }

    /** 단위 테스트용 — requireHttps=false면 로컬 http 스텁 서버에서도 읽는다. */
    static String fetchJson(String url, boolean requireHttps) throws UpdateException {
        if (url == null || url.trim().isEmpty()) {
            throw new UpdateException("버전 JSON URL을 입력해 주세요.");
        }
        String trimmed = url.trim();
        if (requireHttps && !isValidVersionUrl(trimmed)) {
            throw new UpdateException("버전 JSON URL은 https:// 주소여야 해요.");
        }
        HttpURLConnection conn = null;
        try {
            URL u = new URL(trimmed);
            if (!"https".equalsIgnoreCase(u.getProtocol()) && !(!requireHttps && "http".equalsIgnoreCase(u.getProtocol()))) {
                throw new UpdateException("버전 JSON URL은 https:// 주소여야 해요.");
            }
            conn = (HttpURLConnection) u.openConnection();
            conn.setRequestMethod("GET");
            conn.setConnectTimeout(CONNECT_TIMEOUT_MS);
            conn.setReadTimeout(READ_TIMEOUT_MS);
            conn.setUseCaches(false);
            conn.setRequestProperty("Accept", "application/json, text/plain, */*");
            conn.setRequestProperty("User-Agent", "Dactyl/0.1.0 (Android)");
            int code = conn.getResponseCode();
            if (code < 200 || code >= 300) {
                throw new UpdateException(describeHttpError(code));
            }
            InputStream in = conn.getInputStream();
            try {
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                byte[] buf = new byte[4096];
                int total = 0;
                int n;
                while ((n = in.read(buf)) != -1) {
                    total += n;
                    if (total > MAX_JSON_BYTES) break;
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
        } catch (UpdateException e) {
            throw e;
        } catch (IOException e) {
            throw new UpdateException(describeNetworkError(e.getMessage()));
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    // ---------------------------------------------------------------- 파싱

    public static UpdateInfo parse(String json) throws UpdateException {
        return parse(json, null);
    }

    public static UpdateInfo parse(String json, String defaultApkUrl) throws UpdateException {
        if (json == null) {
            throw new UpdateException("업데이트 정보가 비어 있어요. 잠시 후 다시 시도해 주세요.");
        }
        String trimmed = json.trim();
        if (trimmed.isEmpty()) {
            throw new UpdateException("업데이트 정보가 비어 있어요. 잠시 후 다시 시도해 주세요.");
        }
        if (trimmed.startsWith("<")) {
            throw new UpdateException("업데이트 정보를 찾지 못했어요. (서버가 웹페이지를 돌려줬어요)");
        }

        Map<String, Object> map;
        try {
            map = JsonParser.parseObject(trimmed);
        } catch (IllegalArgumentException e) {
            throw new UpdateException("업데이트 정보를 해석하지 못했어요. 잠시 후 다시 시도해 주세요.");
        }

        int versionCode = parseVersionCode(map.get("versionCode"));
        if (versionCode <= 0) {
            throw new UpdateException("업데이트 정보에 버전 정보가 없어요.");
        }
        String versionName = asTrimmedString(map.get("versionName"));
        if (versionName.isEmpty()) versionName = String.valueOf(versionCode);

        String apkUrl = asTrimmedString(map.get("apkUrl"));
        if (apkUrl.isEmpty()) apkUrl = defaultApkUrl == null ? "" : defaultApkUrl.trim();
        if (apkUrl.isEmpty()) {
            throw new UpdateException("업데이트 정보에 다운로드 주소(apkUrl)가 없어요.");
        }
        if (!isValidHttpsUrl(apkUrl)) {
            throw new UpdateException("업데이트 정보의 다운로드 주소가 올바르지 않아요.");
        }
        String notes = asTrimmedString(map.get("notes"));
        return new UpdateInfo(versionCode, versionName, apkUrl, notes);
    }

    private static int parseVersionCode(Object value) {
        if (value instanceof Number) {
            double d = ((Number) value).doubleValue();
            if (Double.isNaN(d) || Double.isInfinite(d)) return -1;
            return (int) Math.round(d);
        }
        if (value instanceof String) {
            try {
                return Integer.parseInt(((String) value).trim());
            } catch (NumberFormatException e) {
                return -1;
            }
        }
        return -1;
    }

    private static String asTrimmedString(Object value) {
        if (value == null) return "";
        return String.valueOf(value).trim();
    }

    private static boolean isValidHttpsUrl(String url) {
        if (!url.startsWith("https://")) return false;
        String rest = url.substring("https://".length());
        if (rest.isEmpty()) return false;
        int slash = rest.indexOf('/');
        String host = slash >= 0 ? rest.substring(0, slash) : rest;
        if (host.isEmpty() || host.indexOf('.') < 0) return false;
        for (int i = 0; i < url.length(); i++) {
            char c = url.charAt(i);
            if (Character.isWhitespace(c) || c == '"' || c == '<' || c == '>') return false;
        }
        return true;
    }

    // ---------------------------------------------------------------- 비교

    public boolean isNewerThan(int currentVersionCode) {
        return versionCode > currentVersionCode;
    }

    public static int compareVersionCode(int a, int b) {
        if (a == b) return 0;
        return a > b ? 1 : -1;
    }

    // ---------------------------------------------------------------- 오류 문구

    public static String describeHttpError(int code) {
        if (code == 404) {
            return "업데이트 정보를 찾지 못했어요 (HTTP 404). 버전 JSON URL을 확인해 주세요.";
        }
        if (code == 403) {
            return "업데이트 정보를 확인할 권한이 없어요 (HTTP 403). 저장소가 공개인지 확인해 주세요.";
        }
        return "업데이트 서버가 잠시 응답하지 않았어요 (HTTP " + code + "). 잠시 후 다시 시도해 주세요.";
    }

    public static String describeNetworkError(String detail) {
        String base = "업데이트 정보를 확인하지 못했어요. 인터넷 연결을 확인한 뒤 다시 시도해 주세요.";
        if (detail == null || detail.trim().isEmpty()) return base;
        String d = detail.trim();
        if (d.length() > 120) d = d.substring(0, 120) + "…";
        return base + " (" + d + ")";
    }
}
