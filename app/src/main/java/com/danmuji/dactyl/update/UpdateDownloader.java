package com.danmuji.dactyl.update;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.MalformedURLException;
import java.net.URL;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.Locale;

/**
 * 인앱 자동 설치 — 새 APK를 브라우저 없이 앱 안에서 HTTPS로 스트리밍 내려받는 순수 자바 다운로더.
 *
 * <p>Android 의존이 없어(표준 {@code java.net.HttpURLConnection}·{@code java.nio.file}만 사용)
 * JVM 단위 테스트에서 로컬 HTTP 서버로 리다이렉트·상태 코드·최소 크기·덮어쓰기를 그대로 검증한다.
 * 실사용 진입점 {@link #download(String, File, ProgressListener)}은 https 주소만 허용한다.</p>
 *
 * <ul>
 *   <li><b>고정 목적지 덮어쓰기</b>: {@code getCacheDir()/updates/dactyl-latest.apk}에 바로 쓰고,
 *       "{이름} (1).apk" 같은 새 파일을 만들지 않는다. 다운로드 중에는 같은 폴더의 {@code .part} 임시 파일에
 *       받아 검증을 통과한 뒤에만 원자적으로 덮어쓴다(실패 시 기존 파일 유지).</li>
 *   <li><b>리다이렉트</b>: 301/302/303/307/308을 직접 따라가며 최대 {@link #MAX_REDIRECTS}번 따라간다.
 *       매 홉마다 주소 형식(https 필수)을 다시 검사한다.</li>
 *   <li><b>상태 코드</b>: 2xx가 아니면 한글 안내가 담긴 {@link DownloadException}.</li>
 *   <li><b>최소 크기·APK 검증</b>: {@link #MIN_APK_BYTES}(10KB) 이상이고 ZIP 매직(PK + 0x03 0x04)으로
 *       시작해야 완료 처리한다.</li>
 *   <li><b>진행률</b>: {@link ProgressListener#onProgress(long, long)} + {@link #formatProgress(long, long)}.</li>
 * </ul>
 */
public final class UpdateDownloader {

    public static final int MAX_REDIRECTS = 5;
    public static final long MIN_APK_BYTES = 10_000L;

    private static final long PROGRESS_BYTES_STEP = 32L * 1024L;
    private static final int BUFFER_SIZE = 16 * 1024;
    private static final int CONNECT_TIMEOUT_MS = 15_000;
    private static final int READ_TIMEOUT_MS = 20_000;
    private static final String USER_AGENT = "Mozilla/5.0 (Linux; Android 14) Dactyl-Updater";

    private static final byte[] ZIP_MAGIC = {'P', 'K', 3, 4};

    public interface ProgressListener {
        void onProgress(long downloadedBytes, long totalBytes);
    }

    /** 다운로드 실패 — 메시지는 그대로 사용자에게 보여 줄 한글 안내. */
    public static final class DownloadException extends IOException {
        public DownloadException(String message) {
            super(message);
        }
    }

    public static final class Result {
        public final File file;
        public final long bytes;
        public final String finalUrl;

        Result(File file, long bytes, String finalUrl) {
            this.file = file;
            this.bytes = bytes;
            this.finalUrl = finalUrl;
        }
    }

    private UpdateDownloader() {
    }

    /** 실사용 진입점 — https 주소만 허용한다. 반드시 백그라운드 스레드에서 호출할 것. */
    public static Result download(String urlString, File destFile, ProgressListener listener) throws IOException {
        return download(urlString, destFile, listener, true);
    }

    /** 단위 테스트용 — requireHttps=false면 로컬 http 서버(127.0.0.1)로 검증할 수 있다. */
    static Result download(String urlString, File destFile, ProgressListener listener, boolean requireHttps)
            throws IOException {
        if (destFile == null) {
            throw new DownloadException("저장할 파일 경로가 없어요.");
        }
        if (urlString == null || urlString.trim().isEmpty()) {
            throw new DownloadException("업데이트 다운로드 주소가 비어 있어요.");
        }
        File dir = destFile.getParentFile();
        if (dir != null && !dir.isDirectory() && !dir.mkdirs() && !dir.isDirectory()) {
            throw new DownloadException("업데이트 폴더를 만들지 못했어요.");
        }
        if (destFile.isDirectory()) {
            throw new DownloadException("업데이트 파일 자리에 폴더가 있어 덮어쓸 수 없어요.");
        }

        File partFile = new File(dir, destFile.getName() + ".part");
        FileOutputStream out = null;
        HttpURLConnection conn = null;
        try {
            String current = urlString.trim();
            URL url;
            int code;
            int hop = 0;
            while (true) {
                url = parseAllowedUrl(current, requireHttps);
                conn = (HttpURLConnection) url.openConnection();
                conn.setConnectTimeout(CONNECT_TIMEOUT_MS);
                conn.setReadTimeout(READ_TIMEOUT_MS);
                conn.setInstanceFollowRedirects(false);
                conn.setUseCaches(false);
                conn.setRequestProperty("User-Agent", USER_AGENT);
                conn.setRequestProperty("Accept", "application/vnd.android.package-archive, application/octet-stream, */*");

                code = conn.getResponseCode();
                if (isRedirect(code)) {
                    String location = conn.getHeaderField("Location");
                    conn.disconnect();
                    conn = null;
                    if (location == null || location.trim().isEmpty()) {
                        throw new DownloadException("리다이렉트 주소가 비어 있어요. (HTTP " + code + ")");
                    }
                    if (hop >= MAX_REDIRECTS) {
                        throw new DownloadException("리다이렉트가 너무 많아요.");
                    }
                    hop++;
                    current = new URL(url, location.trim()).toString();
                    continue;
                }
                break;
            }

            if (code < 200 || code >= 300) {
                throw new DownloadException(describeHttpError(code));
            }

            long total = conn.getContentLengthLong();
            if (total >= 0L && total < MIN_APK_BYTES) {
                throw new DownloadException("내려받은 파일이 너무 작아요. (" + total + "바이트) 잠시 후 다시 시도해 주세요.");
            }
            if (listener != null) listener.onProgress(0L, total);

            InputStream in = conn.getInputStream();
            try {
                out = new FileOutputStream(partFile, false);
                byte[] buffer = new byte[BUFFER_SIZE];
                long downloaded = 0L;
                long lastReportedBytes = -1L;
                int lastPercent = -1;
                int read;
                while ((read = in.read(buffer)) != -1) {
                    out.write(buffer, 0, read);
                    downloaded += read;
                    if (listener == null) continue;
                    if (total > 0L) {
                        int percent = percentOf(downloaded, total);
                        if (percent != lastPercent) {
                            listener.onProgress(downloaded, total);
                            lastPercent = percent;
                        }
                    } else if (lastReportedBytes < 0L || downloaded - lastReportedBytes >= PROGRESS_BYTES_STEP) {
                        listener.onProgress(downloaded, total);
                        lastReportedBytes = downloaded;
                    }
                }
                out.flush();
                out.close();
                out = null;
                if (listener != null) listener.onProgress(downloaded, total);
                validateApkFile(partFile);
                moveReplacing(partFile, destFile);
                return new Result(destFile, destFile.length(), url.toString());
            } finally {
                try {
                    in.close();
                } catch (IOException ignored) {
                    // 닫기 실패는 무시
                }
            }
        } catch (IOException | RuntimeException e) {
            deleteQuietly(partFile);
            throw e;
        } finally {
            if (out != null) {
                try {
                    out.close();
                } catch (IOException ignored) {
                    // 닫기 실패는 무시
                }
            }
            if (conn != null) conn.disconnect();
        }
    }

    // ---------------------------------------------------------------- 주소 · 리다이렉트 검증

    static URL parseAllowedUrl(String urlString, boolean requireHttps) throws DownloadException {
        URL url;
        try {
            url = new URL(urlString);
        } catch (MalformedURLException e) {
            throw new DownloadException("업데이트 다운로드 주소가 올바르지 않아요.");
        }
        String protocol = url.getProtocol();
        if (requireHttps) {
            if (!"https".equalsIgnoreCase(protocol)) {
                throw new DownloadException("업데이트 파일은 https 주소에서만 내려받을 수 있어요.");
            }
        } else if (!"https".equalsIgnoreCase(protocol) && !"http".equalsIgnoreCase(protocol)) {
            throw new DownloadException("지원하지 않는 주소 형식이에요.");
        }
        String host = url.getHost();
        if (host == null || host.isEmpty()) {
            throw new DownloadException("업데이트 다운로드 주소가 올바르지 않아요.");
        }
        return url;
    }

    static boolean isRedirect(int code) {
        return code == 301 || code == 302 || code == 303 || code == 307 || code == 308;
    }

    // ---------------------------------------------------------------- 검증 · 저장

    public static void validateApkFile(File file) throws DownloadException {
        if (file == null || !file.isFile()) {
            throw new DownloadException("내려받은 파일을 찾지 못했어요.");
        }
        long length = file.length();
        if (length < MIN_APK_BYTES) {
            throw new DownloadException("내려받은 파일이 너무 작아요. (" + length + "바이트) 잠시 후 다시 시도해 주세요.");
        }
        if (!hasZipMagic(file)) {
            throw new DownloadException("내려받은 파일이 올바른 APK가 아니에요. 잠시 후 다시 시도해 주세요.");
        }
    }

    private static boolean hasZipMagic(File file) {
        try (InputStream in = new FileInputStream(file)) {
            byte[] head = new byte[ZIP_MAGIC.length];
            int read = 0;
            while (read < head.length) {
                int n = in.read(head, read, head.length - read);
                if (n < 0) return false;
                read += n;
            }
            for (int i = 0; i < ZIP_MAGIC.length; i++) {
                if (head[i] != ZIP_MAGIC[i]) return false;
            }
            return true;
        } catch (IOException e) {
            return false;
        }
    }

    private static void moveReplacing(File partFile, File destFile) throws IOException {
        try {
            Files.move(partFile.toPath(), destFile.toPath(),
                    StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (AtomicMoveNotSupportedException e) {
            Files.move(partFile.toPath(), destFile.toPath(), StandardCopyOption.REPLACE_EXISTING);
        }
    }

    private static void deleteQuietly(File file) {
        if (file != null && file.exists()) {
            //noinspection ResultOfMethodCallIgnored
            file.delete();
        }
    }

    // ---------------------------------------------------------------- 진행률 · 오류 문구

    public static int percentOf(long downloaded, long total) {
        if (total <= 0L) return 0;
        long percent = Math.round(downloaded * 100.0 / (double) total);
        if (percent < 0L) return 0;
        if (percent > 100L) return 100;
        return (int) percent;
    }

    public static String formatProgress(long downloaded, long total) {
        long safe = Math.max(0L, downloaded);
        if (total > 0L) {
            return "내려받는 중… " + percentOf(safe, total) + "% ("
                    + formatBytes(safe) + " / " + formatBytes(total) + ")";
        }
        return "내려받는 중… " + formatBytes(safe);
    }

    public static String formatBytes(long bytes) {
        long safe = Math.max(0L, bytes);
        if (safe < 1024L) return safe + "B";
        if (safe < 1024L * 1024L) return (safe / 1024L) + "KB";
        return String.format(Locale.KOREA, "%.1fMB", safe / (1024.0 * 1024.0));
    }

    public static String describeError(Throwable error) {
        if (error instanceof DownloadException) {
            String message = error.getMessage();
            return (message == null || message.trim().isEmpty()) ? "업데이트 파일을 내려받지 못했어요." : message;
        }
        String detail = error == null || error.getMessage() == null ? "" : error.getMessage().trim();
        String base = "업데이트 파일을 내려받지 못했어요. 인터넷 연결을 확인한 뒤 다시 시도해 주세요.";
        return detail.isEmpty() ? base : base + " (" + detail + ")";
    }

    public static String describeHttpError(int code) {
        if (code == 404) {
            return "업데이트 파일을 찾지 못했어요 (HTTP 404). 잠시 후 다시 시도해 주세요.";
        }
        if (code == 403) {
            return "업데이트 파일을 내려받을 권한이 없어요 (HTTP 403). 잠시 후 다시 시도해 주세요.";
        }
        return "업데이트 서버가 응답하지 않았어요 (HTTP " + code + "). 잠시 후 다시 시도해 주세요.";
    }
}
