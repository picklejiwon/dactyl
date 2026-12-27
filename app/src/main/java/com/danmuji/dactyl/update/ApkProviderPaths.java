package com.danmuji.dactyl.update;

import java.io.File;

/**
 * 인앱 자동 설치 — {@link ApkFileProvider}가 제공할 APK 파일 경로·URI 규칙을 담은 순수 자바 헬퍼.
 *
 * <p>AndroidX {@code FileProvider}를 쓸 수 없어(외부 라이브러리 0개) 직접 만든 경량 프로바이더의
 * 경로 검증을 여기에 모았다. Android 의존이 없어 JVM 단위 테스트로 경로 이탈({@code ..}, 인코딩된 슬래시,
 * 심볼릭 링크 등) 방어를 그대로 검증할 수 있다.</p>
 *
 * <ul>
 *   <li>authority: {@code {applicationId}.apkprovider}</li>
 *   <li>URI: {@code content://{applicationId}.apkprovider/updates/dactyl-latest.apk}</li>
 *   <li>실제 파일: {@code getCacheDir()/updates/dactyl-latest.apk} (고정 이름, 덮어쓰기)</li>
 * </ul>
 */
public final class ApkProviderPaths {

    public static final String AUTHORITY_SUFFIX = ".apkprovider";
    public static final String UPDATES_DIR = "updates";
    public static final String APK_FILE_NAME = "dactyl-latest.apk";
    public static final String MIME_TYPE = "application/vnd.android.package-archive";
    public static final String URI_PATH_PREFIX = "/" + UPDATES_DIR + "/";

    private static final int MAX_FILE_NAME_LENGTH = 100;

    private ApkProviderPaths() {
    }

    /** applicationId → 프로바이더 authority ({@code com.danmuji.dactyl.apkprovider}) */
    public static String authority(String applicationId) {
        String id = applicationId == null ? "" : applicationId.trim();
        return id + AUTHORITY_SUFFIX;
    }

    public static File updatesDir(File cacheDir) {
        return new File(cacheDir, UPDATES_DIR);
    }

    /** 인앱 다운로드·설치가 함께 쓰는 고정 APK 경로: getCacheDir()/updates/dactyl-latest.apk */
    public static File apkFile(File cacheDir) {
        return new File(updatesDir(cacheDir), APK_FILE_NAME);
    }

    /** {@code content://{applicationId}.apkprovider/updates/{fileName}} (안전하지 않으면 고정 이름) */
    public static String buildUriString(String applicationId, String fileName) {
        String safeName = isSafeApkFileName(fileName) ? fileName : APK_FILE_NAME;
        return "content://" + authority(applicationId) + URI_PATH_PREFIX + safeName;
    }

    /** URI path({@code "/updates/dactyl-latest.apk"})에서 안전한 파일 이름을 꺼낸다. 아니면 null. */
    public static String fileNameFromPath(String path) {
        if (path == null || !path.startsWith(URI_PATH_PREFIX)) return null;
        String name = path.substring(URI_PATH_PREFIX.length());
        return isSafeApkFileName(name) ? name : null;
    }

    /** 영문/숫자로 시작, 영문·숫자·{@code .}·{@code _}·{@code -}만, {@code .apk}로 끝, {@code ..} 없음. */
    public static boolean isSafeApkFileName(String fileName) {
        if (fileName == null) return false;
        if (fileName.length() <= ".apk".length() || fileName.length() > MAX_FILE_NAME_LENGTH) return false;
        if (!fileName.endsWith(".apk")) return false;
        if (fileName.contains("..")) return false;
        if (!isAsciiAlphanumeric(fileName.charAt(0))) return false;
        for (int i = 0; i < fileName.length(); i++) {
            char c = fileName.charAt(i);
            if (!isAsciiAlphanumeric(c) && c != '.' && c != '_' && c != '-') return false;
        }
        return true;
    }

    /**
     * URI path를 {@code cacheDir/updates} 안의 실제 파일로 안전하게 해석한다.
     * canonical 경로가 updates 바로 아래인지 확인하므로 심볼릭 링크로 폴더 밖을 가리키는 파일도 거부한다.
     */
    public static File resolveApkFile(File cacheDir, String path) {
        if (cacheDir == null) return null;
        String fileName = fileNameFromPath(path);
        if (fileName == null) return null;
        try {
            File canonicalCache = cacheDir.getCanonicalFile();
            File dir = updatesDir(canonicalCache).getCanonicalFile();
            if (!dir.getPath().startsWith(canonicalCache.getPath() + File.separator)) return null;
            File candidate = new File(dir, fileName).getCanonicalFile();
            if (!dir.equals(candidate.getParentFile())) return null;
            if (!candidate.getPath().startsWith(dir.getPath() + File.separator)) return null;
            if (!candidate.isFile()) return null;
            return candidate;
        } catch (Exception e) {
            return null;
        }
    }

    private static boolean isAsciiAlphanumeric(char c) {
        return (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') || (c >= '0' && c <= '9');
    }
}
