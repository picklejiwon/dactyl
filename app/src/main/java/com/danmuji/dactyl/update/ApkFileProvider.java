package com.danmuji.dactyl.update;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;

import java.io.File;
import java.io.FileNotFoundException;

/**
 * 인앱 자동 설치용 경량 {@link ContentProvider} — AndroidX {@code FileProvider} 대체.
 *
 * <p>표준 {@code android.content.ContentProvider}만 상속해 {@code getCacheDir()/updates/} 안의
 * APK 파일을 읽기 전용으로만 내어 준다.</p>
 *
 * <ul>
 *   <li>authority: {@code ${applicationId}.apkprovider} (매니페스트 {@code exported="false"}, {@code grantUriPermissions="true"})</li>
 *   <li>URI: {@code content://com.danmuji.dactyl.apkprovider/updates/dactyl-latest.apk}</li>
 *   <li>{@link #getType(Uri)} → {@code application/vnd.android.package-archive}</li>
 *   <li>{@link #openFile(Uri, String)} → {@code "r"}만 허용, {@code ParcelFileDescriptor.MODE_READ_ONLY}</li>
 * </ul>
 */
public class ApkFileProvider extends ContentProvider {

    private static final String MODE_READ = "r";

    @Override
    public boolean onCreate() {
        return true;
    }

    @Override
    public String getType(Uri uri) {
        return resolveUri(uri) == null ? null : ApkProviderPaths.MIME_TYPE;
    }

    @Override
    public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
        if (mode != null && !MODE_READ.equals(mode)) {
            throw new SecurityException("APK 프로바이더는 읽기 전용이에요.");
        }
        File file = resolveUri(uri);
        if (file == null) {
            throw new FileNotFoundException("허용되지 않은 APK 경로예요.");
        }
        return ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY);
    }

    @Override
    public Cursor query(Uri uri, String[] projection, String selection, String[] selectionArgs, String sortOrder) {
        return null;
    }

    @Override
    public Uri insert(Uri uri, ContentValues values) {
        throw new UnsupportedOperationException("읽기 전용 APK 프로바이더예요.");
    }

    @Override
    public int update(Uri uri, ContentValues values, String selection, String[] selectionArgs) {
        throw new UnsupportedOperationException("읽기 전용 APK 프로바이더예요.");
    }

    @Override
    public int delete(Uri uri, String selection, String[] selectionArgs) {
        throw new UnsupportedOperationException("읽기 전용 APK 프로바이더예요.");
    }

    private File resolveUri(Uri uri) {
        Context context = getContext();
        if (context == null || uri == null) return null;
        String expectedAuthority = ApkProviderPaths.authority(context.getPackageName());
        if (!expectedAuthority.equals(uri.getAuthority())) return null;
        return ApkProviderPaths.resolveApkFile(context.getCacheDir(), uri.getPath());
    }

    /** 이 앱의 apkprovider가 제공하는 content:// URI를 만든다. */
    public static Uri uriFor(Context context, File apkFile) {
        String name = apkFile == null ? ApkProviderPaths.APK_FILE_NAME : apkFile.getName();
        return Uri.parse(ApkProviderPaths.buildUriString(context.getPackageName(), name));
    }
}
