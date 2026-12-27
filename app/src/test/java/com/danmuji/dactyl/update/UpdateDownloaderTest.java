package com.danmuji.dactyl.update;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import com.danmuji.dactyl.testutil.TestHttpServer;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * 인앱 업데이트 다운로더({@link UpdateDownloader}) 단위 테스트 — 로컬 HTTP 스텁 서버로 검증.
 */
public class UpdateDownloaderTest {

    private static final int APK_SIZE = 20_000;

    private TestHttpServer server;
    private File tempRoot;

    @Before
    public void setUp() throws Exception {
        tempRoot = Files.createTempDirectory("dactyl-update-downloader-test").toFile();
        server = new TestHttpServer(req -> {
            switch (req.path) {
                case "/apk":
                    return TestHttpServer.Response.bytes(200, fakeApk(APK_SIZE), "application/octet-stream");
                case "/redirect":
                    return TestHttpServer.Response.text(302, "", "text/plain").header("Location", "/apk");
                case "/redirect-abs":
                    return TestHttpServer.Response.text(302, "", "text/plain").header("Location", server.url("/apk"));
                case "/redirect308":
                    return TestHttpServer.Response.text(308, "", "text/plain").header("Location", "/apk");
                case "/redirect-chain":
                    return TestHttpServer.Response.text(301, "", "text/plain").header("Location", "/redirect");
                case "/loop":
                    return TestHttpServer.Response.text(302, "", "text/plain").header("Location", "/loop");
                case "/no-location":
                    return TestHttpServer.Response.text(302, "", "text/plain");
                case "/missing":
                    return TestHttpServer.Response.text(404, "missing", "text/plain");
                case "/forbidden":
                    return TestHttpServer.Response.text(403, "forbidden", "text/plain");
                case "/error500":
                    return TestHttpServer.Response.text(500, "boom", "text/plain");
                case "/small":
                    return TestHttpServer.Response.bytes(200, "tiny".getBytes(StandardCharsets.UTF_8), "application/octet-stream");
                case "/small-chunked":
                    return TestHttpServer.Response.bytes(200, "tiny".getBytes(StandardCharsets.UTF_8), "application/octet-stream").chunked();
                case "/html":
                    return TestHttpServer.Response.bytes(200, htmlPage(APK_SIZE), "text/html");
                case "/nolen":
                    return TestHttpServer.Response.bytes(200, fakeApk(APK_SIZE), "application/octet-stream").chunked();
                default:
                    return TestHttpServer.Response.text(404, "missing", "text/plain");
            }
        });
    }

    @After
    public void tearDown() {
        if (server != null) server.close();
        deleteRecursively(tempRoot);
    }

    // ---------------------------------------------------------------- 성공 경로

    @Test
    public void download_direct200_savesApkAndReportsProgress() throws Exception {
        File dest = new File(tempRoot, "cache/updates/dactyl-latest.apk");
        List<long[]> progress = Collections.synchronizedList(new ArrayList<>());

        UpdateDownloader.Result result = UpdateDownloader.download(
                server.url("/apk"), dest, (downloaded, total) -> progress.add(new long[]{downloaded, total}), false);

        assertTrue(dest.isFile());
        assertArrayEquals(fakeApk(APK_SIZE), Files.readAllBytes(dest.toPath()));
        assertEquals(APK_SIZE, result.bytes);
        assertEquals(server.url("/apk"), result.finalUrl);
        assertEquals(dest, result.file);

        assertTrue("progress callbacks expected", progress.size() >= 3);
        assertEquals(0L, progress.get(0)[0]);
        assertEquals(APK_SIZE, progress.get(0)[1]);
        long[] last = progress.get(progress.size() - 1);
        assertEquals(APK_SIZE, last[0]);
        assertEquals(APK_SIZE, last[1]);

        File[] files = dest.getParentFile().listFiles();
        assertNotNull(files);
        assertEquals(1, files.length);
        assertEquals("dactyl-latest.apk", files[0].getName());
    }

    @Test
    public void download_overwritesExistingFileWithoutCreatingNumberedCopy() throws Exception {
        File dir = new File(tempRoot, "cache/updates");
        assertTrue(dir.mkdirs());
        File dest = new File(dir, "dactyl-latest.apk");
        try (FileOutputStream out = new FileOutputStream(dest)) {
            out.write("old-apk".getBytes(StandardCharsets.UTF_8));
        }

        UpdateDownloader.download(server.url("/apk"), dest, null, false);

        assertArrayEquals(fakeApk(APK_SIZE), Files.readAllBytes(dest.toPath()));
        File[] files = dir.listFiles();
        assertNotNull(files);
        assertEquals(1, files.length);
        for (File f : files) {
            assertFalse("(1) copy must not be created: " + f.getName(), f.getName().contains("(1)"));
        }
    }

    @Test
    public void download_followsRelativeAbsoluteAnd308Redirects() throws Exception {
        File dest = new File(tempRoot, "updates/dactyl-latest.apk");

        UpdateDownloader.Result relative = UpdateDownloader.download(server.url("/redirect"), dest, null, false);
        assertEquals(server.url("/apk"), relative.finalUrl);
        assertArrayEquals(fakeApk(APK_SIZE), Files.readAllBytes(dest.toPath()));

        UpdateDownloader.Result absolute = UpdateDownloader.download(server.url("/redirect-abs"), dest, null, false);
        assertEquals(server.url("/apk"), absolute.finalUrl);

        UpdateDownloader.Result permanent = UpdateDownloader.download(server.url("/redirect308"), dest, null, false);
        assertEquals(server.url("/apk"), permanent.finalUrl);

        UpdateDownloader.Result chain = UpdateDownloader.download(server.url("/redirect-chain"), dest, null, false);
        assertEquals(server.url("/apk"), chain.finalUrl);
        assertArrayEquals(fakeApk(APK_SIZE), Files.readAllBytes(dest.toPath()));
    }

    @Test
    public void download_unknownContentLength_reportsByteProgressAndSucceeds() throws Exception {
        File dest = new File(tempRoot, "updates/dactyl-latest.apk");
        List<long[]> progress = Collections.synchronizedList(new ArrayList<>());

        UpdateDownloader.Result result = UpdateDownloader.download(
                server.url("/nolen"), dest, (downloaded, total) -> progress.add(new long[]{downloaded, total}), false);

        assertEquals(APK_SIZE, result.bytes);
        assertArrayEquals(fakeApk(APK_SIZE), Files.readAllBytes(dest.toPath()));
        assertTrue(progress.size() >= 2);
        assertEquals(-1L, progress.get(0)[1]);
        assertEquals(APK_SIZE, progress.get(progress.size() - 1)[0]);
    }

    // ---------------------------------------------------------------- 실패 경로

    @Test
    public void download_tooManyRedirects_failsWithKoreanMessage() {
        File dest = new File(tempRoot, "updates/dactyl-latest.apk");
        String message = expectDownloadFailure(server.url("/loop"), dest);
        assertTrue(message, message.contains("리다이렉트가 너무 많아요"));
        assertFalse(dest.exists());
    }

    @Test
    public void download_redirectWithoutLocation_fails() {
        File dest = new File(tempRoot, "updates/dactyl-latest.apk");
        String message = expectDownloadFailure(server.url("/no-location"), dest);
        assertTrue(message, message.contains("리다이렉트 주소가 비어 있어요"));
    }

    @Test
    public void download_http404And403And500_failWithFriendlyMessages() {
        File dest = new File(tempRoot, "updates/dactyl-latest.apk");

        String notFound = expectDownloadFailure(server.url("/missing"), dest);
        assertTrue(notFound, notFound.contains("404"));
        assertTrue(notFound.contains("찾지 못했어요"));

        String forbidden = expectDownloadFailure(server.url("/forbidden"), dest);
        assertTrue(forbidden, forbidden.contains("403"));
        assertTrue(forbidden.contains("권한"));

        String serverError = expectDownloadFailure(server.url("/error500"), dest);
        assertTrue(serverError, serverError.contains("500"));
        assertTrue(serverError.contains("다시 시도"));
    }

    @Test
    public void download_tooSmallResponse_isRejected() {
        File dest = new File(tempRoot, "updates/dactyl-latest.apk");

        String withLength = expectDownloadFailure(server.url("/small"), dest);
        assertTrue(withLength, withLength.contains("너무 작아요"));
        assertFalse(dest.exists());

        String chunked = expectDownloadFailure(server.url("/small-chunked"), dest);
        assertTrue(chunked, chunked.contains("너무 작아요"));
        assertFalse(dest.exists());
    }

    @Test
    public void download_htmlPageInsteadOfApk_isRejected() {
        File dest = new File(tempRoot, "updates/dactyl-latest.apk");
        String message = expectDownloadFailure(server.url("/html"), dest);
        assertTrue(message, message.contains("올바른 APK가 아니에요"));
        assertFalse(dest.exists());
    }

    @Test
    public void download_failureKeepsPreviousApkAndRemovesPartFile() throws Exception {
        File dir = new File(tempRoot, "cache/updates");
        assertTrue(dir.mkdirs());
        File dest = new File(dir, "dactyl-latest.apk");
        byte[] previous = fakeApk(APK_SIZE);
        try (FileOutputStream out = new FileOutputStream(dest)) {
            out.write(previous);
        }

        expectDownloadFailure(server.url("/missing"), dest);
        expectDownloadFailure(server.url("/html"), dest);

        assertArrayEquals(previous, Files.readAllBytes(dest.toPath()));
        File[] files = dir.listFiles();
        assertNotNull(files);
        assertEquals(1, files.length);
    }

    // ---------------------------------------------------------------- https 필수

    @Test
    public void download_requiresHttpsForUrlAndRedirects() throws Exception {
        File dest = new File(tempRoot, "updates/dactyl-latest.apk");
        try {
            UpdateDownloader.download(server.url("/apk"), dest, null, true);
            fail("http URL must be rejected when https is required");
        } catch (UpdateDownloader.DownloadException e) {
            assertTrue(e.getMessage(), e.getMessage().contains("https"));
        }
        assertFalse(dest.exists());
    }

    @Test
    public void parseAllowedUrl_checksSchemeAndHost() throws Exception {
        assertEquals("https", UpdateDownloader.parseAllowedUrl("https://example.com/app.apk", true).getProtocol());
        assertEquals("http", UpdateDownloader.parseAllowedUrl("http://127.0.0.1/app.apk", false).getProtocol());

        String[] rejectedHttps = {"http://example.com/app.apk", "ftp://example.com/app.apk", "not a url", "https:///no-host.apk"};
        for (String url : rejectedHttps) {
            try {
                UpdateDownloader.parseAllowedUrl(url, true);
                fail("should reject: " + url);
            } catch (UpdateDownloader.DownloadException e) {
                assertNotNull(e.getMessage());
                assertFalse(e.getMessage().trim().isEmpty());
            }
        }
        try {
            UpdateDownloader.parseAllowedUrl("file:///sdcard/app.apk", false);
            fail("file scheme must be rejected");
        } catch (UpdateDownloader.DownloadException e) {
            assertTrue(e.getMessage().contains("지원하지 않는"));
        }
    }

    // ---------------------------------------------------------------- APK 검증 · 문구

    @Test
    public void validateApkFile_acceptsZipWithEnoughBytesAndRejectsEverythingElse() throws Exception {
        File dir = new File(tempRoot, "validate");
        assertTrue(dir.mkdirs());

        File valid = new File(dir, "valid.apk");
        writeBytes(valid, fakeApk(APK_SIZE));
        UpdateDownloader.validateApkFile(valid);

        File tiny = new File(dir, "tiny.apk");
        writeBytes(tiny, fakeApk(100));
        assertValidateRejects(tiny, "너무 작아요");

        File notZip = new File(dir, "notzip.apk");
        writeBytes(notZip, htmlPage(APK_SIZE));
        assertValidateRejects(notZip, "올바른 APK가 아니에요");

        assertValidateRejects(new File(dir, "missing.apk"), "찾지 못했어요");
        assertValidateRejects(null, "찾지 못했어요");
    }

    @Test
    public void formatProgress_andBytes_handleUnitsAndBounds() {
        assertEquals("내려받는 중… 0% (0B / 1000B)", UpdateDownloader.formatProgress(0L, 1000L));
        assertEquals("내려받는 중… 45% (450B / 1000B)", UpdateDownloader.formatProgress(450L, 1000L));
        assertEquals("내려받는 중… 100% (112KB / 112KB)",
                UpdateDownloader.formatProgress(112L * 1024L, 112L * 1024L));
        assertEquals("내려받는 중… 51KB", UpdateDownloader.formatProgress(51L * 1024L, -1L));
        assertEquals("내려받는 중… 51KB", UpdateDownloader.formatProgress(51L * 1024L, 0L));
        assertEquals("내려받는 중… 100% (2KB / 1KB)", UpdateDownloader.formatProgress(2048L, 1024L));

        assertEquals("0B", UpdateDownloader.formatBytes(-5L));
        assertEquals("512B", UpdateDownloader.formatBytes(512L));
        assertEquals("1023B", UpdateDownloader.formatBytes(1023L));
        assertEquals("1KB", UpdateDownloader.formatBytes(1024L));
        assertEquals("112KB", UpdateDownloader.formatBytes(112L * 1024L));
        assertEquals("1.5MB", UpdateDownloader.formatBytes(1536L * 1024L));

        assertEquals(0, UpdateDownloader.percentOf(10L, 0L));
        assertEquals(0, UpdateDownloader.percentOf(-1L, 100L));
        assertEquals(45, UpdateDownloader.percentOf(450L, 1000L));
        assertEquals(100, UpdateDownloader.percentOf(2000L, 1000L));
    }

    @Test
    public void describeHttpError_andDescribeError_areFriendlyKorean() {
        assertTrue(UpdateDownloader.describeHttpError(404).contains("404"));
        assertTrue(UpdateDownloader.describeHttpError(403).contains("403"));
        assertTrue(UpdateDownloader.describeHttpError(500).contains("다시 시도"));

        assertEquals("업데이트 파일을 찾지 못했어요 (HTTP 404). 잠시 후 다시 시도해 주세요.",
                UpdateDownloader.describeError(new UpdateDownloader.DownloadException(
                        "업데이트 파일을 찾지 못했어요 (HTTP 404). 잠시 후 다시 시도해 주세요.")));
        assertEquals("업데이트 파일을 내려받지 못했어요.",
                UpdateDownloader.describeError(new UpdateDownloader.DownloadException("  ")));

        String wrapped = UpdateDownloader.describeError(new IOException("Unable to resolve host"));
        assertTrue(wrapped.contains("인터넷 연결"));
        assertTrue(wrapped.contains("Unable to resolve host"));
        String noDetail = UpdateDownloader.describeError(new IOException());
        assertTrue(noDetail.contains("인터넷 연결"));
        assertFalse(noDetail.contains("("));
    }

    @Test
    public void download_rejectsNullArguments() {
        try {
            UpdateDownloader.download("https://example.com/app.apk", null, null, false);
            fail("null dest must be rejected");
        } catch (Exception e) {
            assertTrue(e instanceof UpdateDownloader.DownloadException);
        }
        try {
            UpdateDownloader.download("   ", new File(tempRoot, "x.apk"), null, false);
            fail("blank url must be rejected");
        } catch (Exception e) {
            assertTrue(e instanceof UpdateDownloader.DownloadException);
        }
    }

    // ---------------------------------------------------------------- 도우미

    private String expectDownloadFailure(String url, File dest) {
        try {
            UpdateDownloader.download(url, dest, null, false);
            fail("DownloadException expected for " + url);
            return "";
        } catch (UpdateDownloader.DownloadException e) {
            assertNotNull(e.getMessage());
            assertFalse(e.getMessage().trim().isEmpty());
            return e.getMessage();
        } catch (IOException e) {
            fail("unexpected IOException: " + e);
            return "";
        }
    }

    private void assertValidateRejects(File file, String expectedFragment) {
        try {
            UpdateDownloader.validateApkFile(file);
            fail("DownloadException expected for " + (file == null ? "null" : file.getName()));
        } catch (UpdateDownloader.DownloadException e) {
            assertTrue(e.getMessage(), e.getMessage().contains(expectedFragment));
        }
    }

    private static byte[] fakeApk(int size) {
        byte[] data = new byte[size];
        byte[] magic = {'P', 'K', 3, 4};
        System.arraycopy(magic, 0, data, 0, magic.length);
        for (int i = magic.length; i < size; i++) {
            data[i] = (byte) (i % 251);
        }
        return data;
    }

    private static byte[] htmlPage(int size) {
        StringBuilder sb = new StringBuilder("<html><body>not an apk</body></html>");
        while (sb.length() < size) sb.append(" padding");
        return sb.substring(0, size).getBytes(StandardCharsets.UTF_8);
    }

    private static void writeBytes(File file, byte[] data) throws IOException {
        try (FileOutputStream out = new FileOutputStream(file)) {
            out.write(data);
        }
    }

    private static void deleteRecursively(File f) {
        if (f == null || !f.exists()) return;
        File[] children = f.listFiles();
        if (children != null) {
            for (File c : children) deleteRecursively(c);
        }
        //noinspection ResultOfMethodCallIgnored
        f.delete();
    }
}
