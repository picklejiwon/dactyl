package com.danmuji.dactyl.update;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import com.danmuji.dactyl.BuildConfig;
import com.danmuji.dactyl.util.JsonParser;

import org.junit.Test;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.MessageDigest;
import java.util.Locale;
import java.util.Map;

/**
 * 저장소에 함께 커밋하는 인앱 업데이트 배포 파일(updates/version.json, updates/dactyl-latest.apk)이
 * 지금 앱 빌드와 서로 맞는지 확인한다.
 *
 * <ul>
 *   <li>version.json의 versionCode·versionName이 BuildConfig(현재 빌드)와 같은지</li>
 *   <li>apkUrl이 기본 주소(공개 GitHub raw)와 같은지 — 앱의 기본 versionUrl과 같은 저장소여야 한다</li>
 *   <li>version.json의 sha256·sizeBytes가 실제 커밋하는 APK 파일과 일치하는지</li>
 * </ul>
 *
 * <p>버전을 올릴 때 version.json·APK를 함께 갱신하지 않으면 이 테스트가 먼저 실패한다.</p>
 */
public class UpdateManifestTest {

    private static final String EXPECTED_RAW_BASE =
            "https://raw.githubusercontent.com/picklejiwon/dactyl/main/";

    /** 단위 테스트 작업 폴더가 app/ 이므로 프로젝트 루트의 updates/ 를 찾는다. */
    private static File updatesDir() {
        File[] candidates = {
                new File("../updates"),
                new File("updates"),
                new File("projects/dactyl/updates")
        };
        for (File dir : candidates) {
            if (new File(dir, "version.json").isFile()) return dir;
        }
        throw new AssertionError("updates/version.json을 찾지 못했어요 (작업 폴더: " + new File(".").getAbsolutePath() + ")");
    }

    private static String sha256Hex(File file) throws Exception {
        MessageDigest md = MessageDigest.getInstance("SHA-256");
        byte[] digest = md.digest(Files.readAllBytes(file.toPath()));
        StringBuilder sb = new StringBuilder(digest.length * 2);
        for (byte b : digest) sb.append(String.format(Locale.ROOT, "%02x", b & 0xff));
        return sb.toString();
    }

    @Test
    public void defaultUrls_pointToPicklejiwonDactylRawMain() {
        assertEquals(EXPECTED_RAW_BASE + "updates/version.json", UpdateInfo.DEFAULT_VERSION_JSON_URL);
        assertEquals(EXPECTED_RAW_BASE + "updates/dactyl-latest.apk", UpdateInfo.DEFAULT_APK_URL);
        assertTrue(UpdateInfo.isValidVersionUrl(UpdateInfo.DEFAULT_VERSION_JSON_URL));
    }

    @Test
    public void versionJson_matchesCurrentBuildAndApkFile() throws Exception {
        File dir = updatesDir();
        File jsonFile = new File(dir, "version.json");
        File apkFile = new File(dir, "dactyl-latest.apk");

        String json = new String(Files.readAllBytes(jsonFile.toPath()), StandardCharsets.UTF_8);
        UpdateInfo info = UpdateInfo.parse(json, UpdateInfo.DEFAULT_APK_URL);

        // 지금 빌드(versionCode 2 / 0.1.1)와 배포 파일이 같은 버전인지
        assertEquals(BuildConfig.VERSION_CODE, info.versionCode);
        assertEquals(BuildConfig.VERSION_NAME, info.versionName);
        assertEquals(UpdateInfo.DEFAULT_APK_URL, info.apkUrl);
        assertTrue(info.notes.length() > 0);

        // 배포 APK가 실제로 있고, version.json의 해시·크기와 같은지
        assertTrue("updates/dactyl-latest.apk가 없어요", apkFile.isFile());
        long length = apkFile.length();
        assertTrue("APK가 최소 크기보다 작아요: " + length, length >= UpdateDownloader.MIN_APK_BYTES);
        UpdateDownloader.validateApkFile(apkFile);

        Map<String, Object> raw = JsonParser.parseObject(json);
        String declaredSha = String.valueOf(raw.get("sha256")).trim().toLowerCase(Locale.ROOT);
        assertEquals(sha256Hex(apkFile), declaredSha);
        assertEquals(length, ((Number) raw.get("sizeBytes")).longValue());
        assertNotNull(raw.get("changelog"));
        assertTrue(String.valueOf(raw.get("changelog")).trim().length() > 0);
    }
}
