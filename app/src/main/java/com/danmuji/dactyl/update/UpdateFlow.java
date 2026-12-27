package com.danmuji.dactyl.update;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.net.Uri;
import android.provider.Settings;
import android.widget.Toast;

import com.danmuji.dactyl.BuildConfig;
import com.danmuji.dactyl.R;

import java.io.File;

/**
 * 인앱 업데이트 공통 흐름 — 버전 확인 → 앱 안 다운로드({@link UpdateDownloader}) →
 * 설치 권한 확인({@code REQUEST_INSTALL_PACKAGES}) → 시스템 설치 화면({@link ApkFileProvider}) →
 * 권한 설정에서 돌아오면 자동 재개.
 *
 * <p>모든 {@link Listener} 콜백은 UI 스레드에서 불린다.</p>
 */
public final class UpdateFlow {

    public interface Listener {
        void onCheckingChanged(boolean checking);

        /** 일반 상태 문구 (예: "최신 버전이에요 (v0.1.0)") */
        void onStatus(String message);

        /** 새 버전 발견 */
        void onUpdateAvailable(UpdateInfo info);

        void onDownloadStarted(UpdateInfo info);

        /** 다운로드 진행률 문구 */
        void onDownloadProgress(UpdateInfo info, String progressText);

        void onDownloadFinished(UpdateInfo info);

        void onUpdateFailed(String message);

        /** '출처를 알 수 없는 앱 설치'가 필요함 — 대화상자로 안내 */
        void onInstallPermissionRequired(UpdateInfo info);

        /** 권한 설정에서 돌아왔는데 아직 꺼져 있음 */
        void onInstallPermissionStillOff();
    }

    private final Activity activity;
    private final Listener listener;

    private boolean checking;
    private boolean downloading;
    /** 다운로드까지 끝났고 '이 출처 허용'을 기다리는 중 — onResume()에서 설치 화면을 이어서 띄운다. */
    private boolean pendingInstall;
    private boolean leftForInstallSettings;

    public UpdateFlow(Activity activity, Listener listener) {
        this.activity = activity;
        this.listener = listener;
    }

    public boolean isChecking() {
        return checking;
    }

    public boolean isDownloading() {
        return downloading;
    }

    // ---------------------------------------------------------------- 버전 확인

    /** version.json을 백그라운드에서 확인한다. manual=true면 최신·실패도 안내한다. */
    public void checkForUpdate(final String versionJsonUrl) {
        if (checking) return;
        checking = true;
        listener.onCheckingChanged(true);

        new Thread(() -> {
            UpdateInfo info = null;
            String error = null;
            try {
                String url = UpdateInfo.versionJsonUrl(versionJsonUrl, System.currentTimeMillis());
                String json = UpdateInfo.fetchJson(url);
                info = UpdateInfo.parse(json, UpdateInfo.DEFAULT_APK_URL);
            } catch (UpdateInfo.UpdateException e) {
                error = e.getMessage();
            } catch (Exception e) {
                error = UpdateInfo.describeNetworkError(e.getMessage());
            }

            final UpdateInfo fInfo = info;
            final String fError = error;
            activity.runOnUiThread(() -> {
                checking = false;
                if (activity.isFinishing() || activity.isDestroyed()) return;
                listener.onCheckingChanged(false);
                if (fError != null) {
                    listener.onUpdateFailed(fError);
                } else if (fInfo != null && fInfo.isNewerThan(BuildConfig.VERSION_CODE)) {
                    listener.onUpdateAvailable(fInfo);
                } else {
                    listener.onStatus("최신 버전이에요 (v" + BuildConfig.VERSION_NAME + ")");
                }
            });
        }, "dactyl-update-check").start();
    }

    // ---------------------------------------------------------------- 앱 안 다운로드 → 설치

    /** 새 APK를 getCacheDir()/updates/dactyl-latest.apk에 내려받는다(브라우저를 열지 않음). */
    public void startDownload(final UpdateInfo info) {
        if (downloading || pendingInstall || info == null) return;
        downloading = true;
        listener.onDownloadStarted(info);

        final File dest = ApkProviderPaths.apkFile(activity.getCacheDir());
        new Thread(() -> {
            String error = null;
            try {
                UpdateDownloader.download(info.apkUrl, dest, (downloaded, total) -> {
                    final String progress = UpdateDownloader.formatProgress(downloaded, total);
                    activity.runOnUiThread(() -> {
                        if (activity.isFinishing() || activity.isDestroyed()) return;
                        if (downloading) listener.onDownloadProgress(info, progress);
                    });
                });
            } catch (Exception e) {
                error = UpdateDownloader.describeError(e);
            }

            final String finalError = error;
            activity.runOnUiThread(() -> {
                downloading = false;
                if (activity.isFinishing() || activity.isDestroyed()) return;
                listener.onDownloadFinished(info);
                if (finalError != null) {
                    listener.onUpdateFailed(finalError);
                    return;
                }
                onApkReady(info, dest);
            });
        }, "dactyl-update-download").start();
    }

    private void onApkReady(UpdateInfo info, File apkFile) {
        if (canInstallPackages()) {
            launchInstaller(apkFile);
            return;
        }
        pendingInstall = true;
        listener.onInstallPermissionRequired(info);
    }

    public void cancelPendingInstall() {
        pendingInstall = false;
    }

    /** '이 출처의 앱 설치' 허용 화면(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES)으로 이동. */
    public void openInstallPermissionSettings() {
        Intent intent = new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:" + activity.getPackageName()));
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try {
            leftForInstallSettings = true;
            activity.startActivity(intent);
            return;
        } catch (Exception e) {
            leftForInstallSettings = false;
        }
        try {
            Intent detail = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.parse("package:" + activity.getPackageName()));
            detail.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            leftForInstallSettings = true;
            activity.startActivity(detail);
        } catch (Exception e) {
            Toast.makeText(activity, "설정 화면을 열지 못했어요. 설정에서 '출처를 알 수 없는 앱'을 직접 허용해 주세요.",
                    Toast.LENGTH_LONG).show();
        }
    }

    /** 액티비티 onResume()에서 호출 — 설정에서 돌아오면 대기 중인 APK 설치를 이어서 띄운다. */
    public void onResume() {
        if (!pendingInstall) return;
        if (canInstallPackages()) {
            pendingInstall = false;
            leftForInstallSettings = false;
            launchInstaller(ApkProviderPaths.apkFile(activity.getCacheDir()));
            return;
        }
        if (leftForInstallSettings) {
            leftForInstallSettings = false;
            listener.onInstallPermissionStillOff();
        }
    }

    /** 이 앱에 '출처를 알 수 없는 앱 설치'가 허용돼 있는지. (minSdk 30) */
    public boolean canInstallPackages() {
        return activity.getPackageManager().canRequestPackageInstalls();
    }

    /** 시스템 설치/업데이트 팝업(ACTION_VIEW)을 띄운다 — content:// URI + 읽기 허용 플래그. */
    public void launchInstaller(File apkFile) {
        if (apkFile == null || !apkFile.isFile()) {
            Toast.makeText(activity, "내려받은 설치 파일을 찾지 못했어요. 업데이트를 다시 확인해 주세요.",
                    Toast.LENGTH_LONG).show();
            return;
        }
        Uri apkUri = ApkFileProvider.uriFor(activity, apkFile);
        Intent intent = new Intent(Intent.ACTION_VIEW);
        intent.setDataAndType(apkUri, ApkProviderPaths.MIME_TYPE);
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
        try {
            activity.startActivity(intent);
        } catch (ActivityNotFoundException e) {
            Toast.makeText(activity, R.string.update_installer_unavailable, Toast.LENGTH_LONG).show();
        } catch (Exception e) {
            Toast.makeText(activity, "설치 화면을 열지 못했어요: " + describeError(e), Toast.LENGTH_LONG).show();
        }
    }

    private static String describeError(Throwable error) {
        if (error == null) return "알 수 없는 오류";
        String message = error.getMessage();
        if (message == null || message.trim().isEmpty()) {
            return error.getClass().getSimpleName();
        }
        return message;
    }
}
