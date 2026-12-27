package com.danmuji.dactyl.update;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import com.danmuji.dactyl.testutil.TestHttpServer;

import org.junit.Test;

/**
 * 인앱 업데이트 version.json 해석({@link UpdateInfo}) 단위 테스트.
 */
public class UpdateInfoTest {

    private static final String VALID =
            "{\"versionCode\":2,\"versionName\":\"0.1.1\",\"apkUrl\":\"https://example.com/updates/dactyl-latest.apk\",\"notes\":\"버그 수정\"}";

    @Test
    public void parse_validJson() throws Exception {
        UpdateInfo info = UpdateInfo.parse(VALID);
        assertEquals(2, info.versionCode);
        assertEquals("0.1.1", info.versionName);
        assertEquals("https://example.com/updates/dactyl-latest.apk", info.apkUrl);
        assertEquals("버그 수정", info.notes);
        assertTrue(info.isNewerThan(1));
        assertFalse(info.isNewerThan(2));
        assertFalse(info.isNewerThan(3));
    }

    @Test
    public void parse_missingApkUrlFallsBackToDefault() throws Exception {
        UpdateInfo info = UpdateInfo.parse("{\"versionCode\":3,\"versionName\":\"0.2.0\"}",
                "https://example.com/default.apk");
        assertEquals("https://example.com/default.apk", info.apkUrl);

        try {
            UpdateInfo.parse("{\"versionCode\":3,\"versionName\":\"0.2.0\"}");
            fail("apkUrl missing must fail");
        } catch (UpdateInfo.UpdateException e) {
            assertTrue(e.getMessage().contains("apkUrl"));
        }
    }

    @Test
    public void parse_rejectsNonHttpsApkUrlAndHtmlAndMissingVersion() {
        try {
            UpdateInfo.parse("{\"versionCode\":2,\"apkUrl\":\"http://example.com/app.apk\"}");
            fail("http apkUrl must fail");
        } catch (UpdateInfo.UpdateException e) {
            assertTrue(e.getMessage().contains("다운로드 주소"));
        }
        try {
            UpdateInfo.parse("<html>404</html>");
            fail("html must fail");
        } catch (UpdateInfo.UpdateException e) {
            assertTrue(e.getMessage().contains("웹페이지"));
        }
        try {
            UpdateInfo.parse("{\"versionName\":\"0.1.1\",\"apkUrl\":\"https://example.com/a.apk\"}");
            fail("versionCode missing must fail");
        } catch (UpdateInfo.UpdateException e) {
            assertTrue(e.getMessage().contains("버전 정보"));
        }
        try {
            UpdateInfo.parse("{\"versionCode\":2,\"apkUrl\":\"https://example.com/a.apk\"");
            fail("broken json must fail");
        } catch (UpdateInfo.UpdateException e) {
            assertTrue(e.getMessage().contains("해석"));
        }
        try {
            UpdateInfo.parse("   ");
            fail("blank json must fail");
        } catch (UpdateInfo.UpdateException e) {
            assertTrue(e.getMessage().contains("비어"));
        }
        try {
            UpdateInfo.parse(null);
            fail("null json must fail");
        } catch (UpdateInfo.UpdateException e) {
            assertTrue(e.getMessage().contains("비어"));
        }
    }

    @Test
    public void parse_versionNameFallsBackToVersionCodeString() throws Exception {
        UpdateInfo info = UpdateInfo.parse("{\"versionCode\":\"4\",\"apkUrl\":\"https://example.com/a.apk\"}");
        assertEquals(4, info.versionCode);
        assertEquals("4", info.versionName);
        assertEquals("", info.notes);
    }

    @Test
    public void compareVersionCode_behavesLikeComparator() {
        assertEquals(0, UpdateInfo.compareVersionCode(3, 3));
        assertTrue(UpdateInfo.compareVersionCode(4, 3) > 0);
        assertTrue(UpdateInfo.compareVersionCode(2, 3) < 0);
    }

    @Test
    public void versionJsonUrl_appendsCacheBusterWithCorrectSeparator() {
        assertEquals("https://example.com/v.json?t=123",
                UpdateInfo.versionJsonUrl("https://example.com/v.json", 123L));
        assertEquals("https://example.com/v.json?raw=1&t=123",
                UpdateInfo.versionJsonUrl("https://example.com/v.json?raw=1", 123L));
        assertEquals("https://example.com/v.json?t=123",
                UpdateInfo.versionJsonUrl("https://example.com/v.json?", 123L));
        assertEquals("https://example.com/v.json?t=0",
                UpdateInfo.versionJsonUrl("  https://example.com/v.json  ", -5L));
    }

    @Test
    public void isValidVersionUrl_requiresHttpsHostAndNoSpaces() {
        assertTrue(UpdateInfo.isValidVersionUrl("https://raw.githubusercontent.com/u/r/main/updates/version.json"));
        assertFalse(UpdateInfo.isValidVersionUrl("http://example.com/v.json"));
        assertFalse(UpdateInfo.isValidVersionUrl("https://localhost/v.json"));
        assertFalse(UpdateInfo.isValidVersionUrl("https:///v.json"));
        assertFalse(UpdateInfo.isValidVersionUrl("https://example.com/v.json with space"));
        assertFalse(UpdateInfo.isValidVersionUrl("https://example.com/<script>"));
        assertFalse(UpdateInfo.isValidVersionUrl(null));
        assertFalse(UpdateInfo.isValidVersionUrl("   "));
    }

    @Test
    public void describeErrors_areFriendlyKorean() {
        assertTrue(UpdateInfo.describeHttpError(404).contains("404"));
        assertTrue(UpdateInfo.describeHttpError(403).contains("403"));
        assertTrue(UpdateInfo.describeHttpError(500).contains("500"));
        assertTrue(UpdateInfo.describeHttpError(500).contains("다시 시도"));
        assertTrue(UpdateInfo.describeNetworkError(null).contains("인터넷 연결"));
        assertTrue(UpdateInfo.describeNetworkError("timeout").contains("(timeout)"));
    }

    @Test
    public void fetchJson_readsBodyAndReportsHttpErrors() throws Exception {
        try (TestHttpServer server = new TestHttpServer(req -> {
            if ("/version.json".equals(req.path)) {
                return TestHttpServer.Response.json(200, VALID);
            }
            if ("/forbidden".equals(req.path)) {
                return TestHttpServer.Response.text(403, "no", "text/plain");
            }
            return TestHttpServer.Response.text(404, "missing", "text/plain");
        })) {
            String json = UpdateInfo.fetchJson(server.url("/version.json"), false);
            UpdateInfo info = UpdateInfo.parse(json);
            assertEquals(2, info.versionCode);

            try {
                UpdateInfo.fetchJson(server.url("/missing"), false);
                fail("404 must throw");
            } catch (UpdateInfo.UpdateException e) {
                assertTrue(e.getMessage().contains("404"));
            }
            try {
                UpdateInfo.fetchJson(server.url("/forbidden"), false);
                fail("403 must throw");
            } catch (UpdateInfo.UpdateException e) {
                assertTrue(e.getMessage().contains("403"));
            }
        }
    }

    @Test
    public void fetchJson_requiresHttpsWhenEnabledAndValidUrl() {
        try {
            UpdateInfo.fetchJson("");
            fail("blank must fail");
        } catch (UpdateInfo.UpdateException e) {
            assertTrue(e.getMessage().contains("URL"));
        }
        try {
            UpdateInfo.fetchJson("http://example.com/version.json");
            fail("http must fail when https required");
        } catch (UpdateInfo.UpdateException e) {
            assertTrue(e.getMessage().contains("https"));
        }
    }
}
