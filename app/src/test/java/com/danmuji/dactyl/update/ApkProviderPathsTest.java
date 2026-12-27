package com.danmuji.dactyl.update;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.io.File;
import java.nio.file.Files;

/**
 * APK 프로바이더 경로 검증({@link ApkProviderPaths}) 단위 테스트.
 */
public class ApkProviderPathsTest {

    private File cacheDir;

    @Before
    public void setUp() throws Exception {
        cacheDir = Files.createTempDirectory("dactyl-apk-paths").toFile();
    }

    @After
    public void tearDown() {
        deleteRecursively(cacheDir);
    }

    @Test
    public void authorityAndUri_useApplicationIdAndFixedFileName() {
        assertEquals("com.danmuji.dactyl.apkprovider", ApkProviderPaths.authority("com.danmuji.dactyl"));
        assertEquals("content://com.danmuji.dactyl.apkprovider/updates/dactyl-latest.apk",
                ApkProviderPaths.buildUriString("com.danmuji.dactyl", "dactyl-latest.apk"));
        // 안전하지 않은 이름은 고정 이름으로 대체한다.
        assertEquals("content://com.danmuji.dactyl.apkprovider/updates/dactyl-latest.apk",
                ApkProviderPaths.buildUriString("com.danmuji.dactyl", "../escape.apk"));
        assertEquals("content://com.danmuji.dactyl.apkprovider/updates/dactyl-latest.apk",
                ApkProviderPaths.buildUriString("com.danmuji.dactyl", null));
    }

    @Test
    public void apkFile_isUnderCacheUpdatesWithFixedName() {
        File f = ApkProviderPaths.apkFile(cacheDir);
        assertEquals("dactyl-latest.apk", f.getName());
        assertEquals("updates", f.getParentFile().getName());
        assertEquals(cacheDir.getAbsolutePath(), f.getParentFile().getParentFile().getAbsolutePath());
    }

    @Test
    public void isSafeApkFileName_acceptsOnlySimpleApkNames() {
        assertTrue(ApkProviderPaths.isSafeApkFileName("dactyl-latest.apk"));
        assertTrue(ApkProviderPaths.isSafeApkFileName("A1.b_c-d.apk"));
        assertFalse(ApkProviderPaths.isSafeApkFileName(null));
        assertFalse(ApkProviderPaths.isSafeApkFileName(".apk"));
        assertTrue(ApkProviderPaths.isSafeApkFileName("a.apk"));
        assertFalse(ApkProviderPaths.isSafeApkFileName("../x.apk"));
        assertFalse(ApkProviderPaths.isSafeApkFileName("sub/x.apk"));
        assertFalse(ApkProviderPaths.isSafeApkFileName("x.zip"));
        assertFalse(ApkProviderPaths.isSafeApkFileName("x apk.apk"));
        assertFalse(ApkProviderPaths.isSafeApkFileName("x%2F.apk"));
        assertTrue(ApkProviderPaths.isSafeApkFileName("1x.apk"));
        assertFalse(ApkProviderPaths.isSafeApkFileName("-x.apk"));
        assertFalse(ApkProviderPaths.isSafeApkFileName("x..apk"));
    }

    @Test
    public void fileNameFromPath_requiresUpdatesPrefixAndSafeName() {
        assertEquals("dactyl-latest.apk", ApkProviderPaths.fileNameFromPath("/updates/dactyl-latest.apk"));
        assertNull(ApkProviderPaths.fileNameFromPath("/other/dactyl-latest.apk"));
        assertNull(ApkProviderPaths.fileNameFromPath("/updates/../secret.apk"));
        assertNull(ApkProviderPaths.fileNameFromPath("/updates/sub/x.apk"));
        assertNull(ApkProviderPaths.fileNameFromPath("/updates/x.txt"));
        assertNull(ApkProviderPaths.fileNameFromPath(null));
    }

    @Test
    public void resolveApkFile_returnsExistingFileInsideUpdatesOnly() throws Exception {
        File apk = ApkProviderPaths.apkFile(cacheDir);
        assertTrue(apk.getParentFile().mkdirs());
        assertTrue(apk.createNewFile());

        File resolved = ApkProviderPaths.resolveApkFile(cacheDir, "/updates/dactyl-latest.apk");
        assertNotNull(resolved);
        assertEquals(apk.getCanonicalPath(), resolved.getCanonicalPath());

        assertNull(ApkProviderPaths.resolveApkFile(cacheDir, "/updates/missing.apk"));
        assertNull(ApkProviderPaths.resolveApkFile(cacheDir, "/updates/../dactyl-latest.apk"));
        assertNull(ApkProviderPaths.resolveApkFile(null, "/updates/dactyl-latest.apk"));
        assertNull(ApkProviderPaths.resolveApkFile(cacheDir, null));
    }

    @Test
    public void resolveApkFile_rejectsDirectoryNamedLikeApk() throws Exception {
        File fake = ApkProviderPaths.apkFile(cacheDir);
        assertTrue(fake.mkdirs()); // 폴더인 경우
        assertNull(ApkProviderPaths.resolveApkFile(cacheDir, "/updates/dactyl-latest.apk"));
    }

    @Test
    public void resolveApkFile_rejectsSymlinkPointingOutsideCache() throws Exception {
        File outside = new File(cacheDir.getParentFile(), "outside-" + System.nanoTime() + ".apk");
        assertTrue(outside.createNewFile());
        File updates = ApkProviderPaths.updatesDir(cacheDir);
        assertTrue(updates.mkdirs());
        File link = new File(updates, "link.apk");
        try {
            Files.createSymbolicLink(link.toPath(), outside.toPath());
        } catch (UnsupportedOperationException | SecurityException e) {
            return; // 심볼릭 링크를 못 만드는 환경이면 건너뜀
        }
        try {
            File resolved = ApkProviderPaths.resolveApkFile(cacheDir, "/updates/link.apk");
            // canonical 경로가 updates 밖이면 null이어야 한다.
            if (resolved != null) {
                assertTrue(resolved.getCanonicalPath().startsWith(updates.getCanonicalPath() + File.separator));
            }
        } finally {
            //noinspection ResultOfMethodCallIgnored
            outside.delete();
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
