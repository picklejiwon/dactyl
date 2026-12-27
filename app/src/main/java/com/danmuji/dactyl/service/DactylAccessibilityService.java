package com.danmuji.dactyl.service;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.GestureDescription;
import android.app.KeyguardManager;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.ColorSpace;
import android.graphics.Path;
import android.hardware.HardwareBuffer;
import android.os.Build;
import android.os.Bundle;
import android.os.SystemClock;
import android.util.DisplayMetrics;
import android.view.Display;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;

import com.danmuji.dactyl.RunBus;
import com.danmuji.dactyl.agent.Action;
import com.danmuji.dactyl.agent.AgentLoop;
import com.danmuji.dactyl.agent.ApprovalCard;
import com.danmuji.dactyl.agent.Capture;
import com.danmuji.dactyl.agent.ConfirmQueue;
import com.danmuji.dactyl.agent.DeviceController;
import com.danmuji.dactyl.agent.Policy;
import com.danmuji.dactyl.agent.RunRequest;
import com.danmuji.dactyl.agent.RunResult;
import com.danmuji.dactyl.agent.TreeCompressor;
import com.danmuji.dactyl.agent.UiNode;
import com.danmuji.dactyl.model.GeminiClient;
import com.danmuji.dactyl.model.ModelClient;
import com.danmuji.dactyl.model.OpenAiClient;
import com.danmuji.dactyl.store.RunStore;

import java.io.ByteArrayOutputStream;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

/**
 * 닥틸 접근성 서비스 — 화면 읽기(takeScreenshot + 노드 트리)와 제스처·입력 실행을 담당한다.
 *
 * <ul>
 *   <li>{@code takeScreenshot()}은 최소 {@link #MIN_SHOT_INTERVAL_MS}(333ms) 간격을 지킨다.
 *       보안 창 오류 코드 6({@code ERROR_TAKE_SCREENSHOT_SECURE_WINDOW})이면 즉시 중단한다.</li>
 *   <li>스크린샷은 긴 변 1280px 이하 JPEG(품질 70)로 메모리에서만 쓰고 저장하지 않는다.</li>
 *   <li>실제 실행: {@code dispatchGesture} 탭·스와이프, {@code ACTION_SET_TEXT}, 전역 뒤로/홈,
 *       런처 인텐트. 텍스트 입력은 비밀번호·민감 뷰를 이중으로 막는다.</li>
 *   <li>{@link AgentLoop}가 순수 자바로 돌고, 이 서비스는 {@link DeviceController} 구현 역할이다.</li>
 * </ul>
 */
public class DactylAccessibilityService extends AccessibilityService implements DeviceController {

    /** 플랫폼 최소 캡처 간격 (AccessibilityService.ACCESSIBILITY_TAKE_SCREENSHOT_REQUEST_INTERVAL_TIMES_MS = 333) */
    public static final long MIN_SHOT_INTERVAL_MS = 333L;

    /** 전송 이미지 긴 변 최대 픽셀 */
    public static final int MAX_IMAGE_DIM = 1280;
    public static final int JPEG_QUALITY = 70;

    private static final long SHOT_TIMEOUT_MS = 6_000L;

    private static volatile DactylAccessibilityService instance;

    private OverlayController overlay;
    private ConfirmQueue confirmQueue;
    private AgentLoop agentLoop;
    private RunStore runStore;
    private ExecutorService shotExecutor;

    private final Object screenshotLock = new Object();
    private long lastScreenshotAt;

    public static DactylAccessibilityService getInstance() {
        return instance;
    }

    // ---------------------------------------------------------------- 생명주기

    @Override
    protected void onServiceConnected() {
        super.onServiceConnected();
        instance = this;
        overlay = new OverlayController(this);
        confirmQueue = new ConfirmQueue();
        runStore = new RunStore(getApplicationContext());
        shotExecutor = Executors.newSingleThreadExecutor();
        agentLoop = new AgentLoop(this, confirmQueue);
        RunBus.postServiceChanged(true);
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
        // 폴링 방식(요청 시 캡처)이라 이벤트는 사용하지 않는다.
    }

    @Override
    public void onInterrupt() {
        stopRun();
    }

    @Override
    public void onDestroy() {
        if (agentLoop != null) agentLoop.requestStop("접근성 서비스가 꺼졌어요");
        if (overlay != null) overlay.destroy();
        if (shotExecutor != null) shotExecutor.shutdownNow();
        if (runStore != null) runStore.close();
        instance = null;
        RunBus.postServiceChanged(false);
        super.onDestroy();
    }

    // ---------------------------------------------------------------- 화면 쪽 진입점

    /** 메인 화면에서 명령 실행을 시작한다. 이미 실행 중이거나 서비스가 없으면 false. */
    public boolean startRun(RunRequest request) {
        if (agentLoop == null || request == null) return false;
        if (agentLoop.isRunning()) return false;
        ModelClient client = "openai".equalsIgnoreCase(request.provider)
                ? new OpenAiClient() : new GeminiClient();
        return agentLoop.start(request, client, new LoopListener());
    }

    /** 상단 알약의 [■ 중지] 등 — 실행 중인 작업을 멈춘다. */
    public void stopRun() {
        if (agentLoop != null) agentLoop.requestStop("사용자 중지");
    }

    public boolean isRunning() {
        return agentLoop != null && agentLoop.isRunning();
    }

    private final class LoopListener implements AgentLoop.Listener {
        @Override
        public void onProgress(AgentLoop.Progress p) {
            RunBus.postProgress(p.step, p.maxSteps, p.phase.name(), p.note);
        }

        @Override
        public void onFinished(RunResult result) {
            try {
                if (runStore != null) runStore.insert(result);
            } catch (RuntimeException ignored) {
                // 로그 저장 실패가 결과 보고를 막지 않는다.
            }
            RunBus.postFinished(result);
        }
    }

    // ---------------------------------------------------------------- DeviceController

    @Override
    public void showStatus(int step, int maxSteps) {
        if (overlay != null) overlay.showStatus(step, maxSteps);
    }

    @Override
    public void hideStatus() {
        if (overlay != null) overlay.hideStatus();
    }

    @Override
    public void showTouchMarker(int x, int y) {
        if (overlay != null) overlay.showTouchMarker(x, y);
    }

    @Override
    public void showApproval(ApprovalCard card) {
        if (overlay != null && confirmQueue != null) {
            overlay.showApproval(card, new Runnable() {
                @Override
                public void run() {
                    confirmQueue.answer(true);
                }
            }, new Runnable() {
                @Override
                public void run() {
                    confirmQueue.answer(false);
                }
            });
        }
    }

    @Override
    public void hideApproval() {
        if (overlay != null) overlay.hideApproval();
    }

    @Override
    public void showNotice(String text) {
        if (overlay != null) overlay.showNotice(text);
    }

    // ---------------------------------------------------------------- CAPTURE

    @Override
    public Capture capture() {
        DisplayMetrics dm = getResources().getDisplayMetrics();
        int displayW = dm.widthPixels;
        int displayH = dm.heightPixels;

        KeyguardManager keyguard = (KeyguardManager) getSystemService(Context.KEYGUARD_SERVICE);
        if (keyguard != null && keyguard.isKeyguardLocked()) {
            // 잠금 화면은 캡처·조작하지 않는다.
            Capture locked = new Capture();
            locked.keyguardLocked = true;
            locked.screenW = displayW;
            locked.screenH = displayH;
            return locked;
        }

        Shot shot = takeScreenshotThrottled();
        if (shot.secure) return Capture.secure();
        if (shot.bitmap == null) {
            return Capture.failure(shot.error == null || shot.error.isEmpty()
                    ? "화면을 캡처하지 못했어요." : shot.error);
        }

        Bitmap bmp = shot.bitmap;
        try {
            Capture cap = new Capture();
            cap.screenW = bmp.getWidth();
            cap.screenH = bmp.getHeight();

            AccessibilityNodeInfo rootInfo = getRootInActiveWindow();
            if (rootInfo != null) {
                CharSequence pkg = rootInfo.getPackageName();
                cap.foregroundPackage = pkg == null ? "" : pkg.toString();
                UiNode root = TreeReader.read(rootInfo);
                cap.tree = TreeCompressor.compress(root, cap.screenW, cap.screenH);
            } else {
                cap.tree = TreeCompressor.compress(null, cap.screenW, cap.screenH);
            }
            cap.externalText = Policy.isExternalTextPackage(cap.foregroundPackage);

            int maxSide = Math.max(bmp.getWidth(), bmp.getHeight());
            if (maxSide > MAX_IMAGE_DIM) {
                float scale = (float) MAX_IMAGE_DIM / (float) maxSide;
                int nw = Math.max(1, Math.round(bmp.getWidth() * scale));
                int nh = Math.max(1, Math.round(bmp.getHeight() * scale));
                Bitmap scaled = Bitmap.createScaledBitmap(bmp, nw, nh, true);
                bmp.recycle();
                bmp = scaled;
            }
            cap.imgW = bmp.getWidth();
            cap.imgH = bmp.getHeight();
            ByteArrayOutputStream out = new ByteArrayOutputStream(128 * 1024);
            bmp.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, out);
            cap.jpeg = out.toByteArray();
            return cap;
        } finally {
            if (!bmp.isRecycled()) bmp.recycle();
        }
    }

    @Override
    public boolean verifyScreenUnchanged(String signature) {
        try {
            AccessibilityNodeInfo rootInfo = getRootInActiveWindow();
            if (rootInfo == null) return false;
            DisplayMetrics dm = getResources().getDisplayMetrics();
            UiNode root = TreeReader.read(rootInfo);
            TreeCompressor.Result now = TreeCompressor.compress(root, dm.widthPixels, dm.heightPixels);
            return signature != null && now.signature.equals(signature);
        } catch (RuntimeException e) {
            return false;
        }
    }

    // ---------------------------------------------------------------- 스크린샷 (333ms 간격 · FLAG_SECURE 감지)

    private static final class Shot {
        Bitmap bitmap;
        boolean secure;
        boolean retryInterval;
        String error;

        static Shot failure(String message) {
            Shot s = new Shot();
            s.error = message;
            return s;
        }
    }

    private Shot takeScreenshotThrottled() {
        synchronized (screenshotLock) {
            long now = SystemClock.elapsedRealtime();
            long wait = MIN_SHOT_INTERVAL_MS + 30L - (now - lastScreenshotAt);
            if (wait > 0) SystemClock.sleep(wait);
            for (int attempt = 0; attempt < 2; attempt++) {
                lastScreenshotAt = SystemClock.elapsedRealtime();
                Shot s = captureOne();
                if (s.retryInterval) {
                    SystemClock.sleep(380);
                    continue;
                }
                return s;
            }
            return Shot.failure("화면 캡처 간격이 너무 짧아 실패했어요.");
        }
    }

    private Shot captureOne() {
        if (shotExecutor == null || shotExecutor.isShutdown()) {
            return Shot.failure("화면 캡처를 준비하지 못했어요.");
        }
        final CountDownLatch latch = new CountDownLatch(1);
        final Shot out = new Shot();
        try {
            takeScreenshot(Display.DEFAULT_DISPLAY, shotExecutor, new TakeScreenshotCallback() {
                @Override
                public void onSuccess(ScreenshotResult screenshotResult) {
                    HardwareBuffer buffer = null;
                    Bitmap hw = null;
                    try {
                        buffer = screenshotResult.getHardwareBuffer();
                        ColorSpace colorSpace = screenshotResult.getColorSpace();
                        hw = Bitmap.wrapHardwareBuffer(buffer, colorSpace);
                        if (hw != null) {
                            out.bitmap = hw.copy(Bitmap.Config.ARGB_8888, false);
                        } else {
                            out.error = "화면 이미지를 읽지 못했어요.";
                        }
                    } catch (RuntimeException e) {
                        out.error = "화면 이미지를 변환하지 못했어요.";
                    } finally {
                        if (hw != null) {
                            try {
                                hw.recycle();
                            } catch (RuntimeException ignored) {
                                // 무시
                            }
                        }
                        if (buffer != null) {
                            try {
                                buffer.close();
                            } catch (RuntimeException ignored) {
                                // 무시
                            }
                        }
                        latch.countDown();
                    }
                }

                @Override
                public void onFailure(int errorCode) {
                    if (errorCode == ERROR_TAKE_SCREENSHOT_SECURE_WINDOW) {
                        out.secure = true; // FLAG_SECURE 창 — 즉시 중단
                    } else if (errorCode == ERROR_TAKE_SCREENSHOT_INTERVAL_TIME_SHORT) {
                        out.retryInterval = true;
                    } else {
                        out.error = describeScreenshotError(errorCode);
                    }
                    latch.countDown();
                }
            });
            if (!latch.await(SHOT_TIMEOUT_MS, TimeUnit.MILLISECONDS)) {
                out.bitmap = null;
                out.error = "화면 캡처 응답이 없어요.";
            }
        } catch (RuntimeException e) {
            out.error = "화면 캡처를 시작하지 못했어요.";
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            out.error = "화면 캡처가 취소됐어요.";
        }
        return out;
    }

    private static String describeScreenshotError(int code) {
        if (code == ERROR_TAKE_SCREENSHOT_NO_ACCESSIBILITY_ACCESS) {
            return "접근성 권한이 없어 화면을 캡처하지 못했어요.";
        }
        if (code == ERROR_TAKE_SCREENSHOT_INVALID_DISPLAY) {
            return "화면 정보를 읽지 못했어요.";
        }
        if (code == ERROR_TAKE_SCREENSHOT_INVALID_WINDOW) {
            return "현재 창을 읽지 못했어요.";
        }
        if (code == ERROR_TAKE_SCREENSHOT_INTERNAL_ERROR) {
            return "화면 캡처 중 내부 오류가 났어요.";
        }
        return "화면을 캡처하지 못했어요 (오류 " + code + ").";
    }

    // ---------------------------------------------------------------- ACT (실행)

    @Override
    public boolean executeAction(Action action) {
        if (action == null) return false;
        try {
            switch (action.type) {
                case Action.TAP:
                    return gestureTap(action.x, action.y);
                case Action.SWIPE:
                    return gestureSwipe(action.x1, action.y1, action.x2, action.y2, action.durationMs);
                case Action.TYPE:
                    return typeText(action.text);
                case Action.BACK:
                    return performGlobalAction(GLOBAL_ACTION_BACK);
                case Action.HOME:
                    return performGlobalAction(GLOBAL_ACTION_HOME);
                case Action.OPEN_APP:
                    return openApp(action.packageName);
                case Action.WAIT:
                    SystemClock.sleep(Math.max(100, action.durationMs));
                    return true;
                default:
                    return false;
            }
        } catch (RuntimeException e) {
            return false;
        }
    }

    private boolean gestureTap(int x, int y) {
        Path path = new Path();
        path.moveTo(x, y);
        GestureDescription.StrokeDescription stroke =
                new GestureDescription.StrokeDescription(path, 0L, 60L);
        GestureDescription gesture = new GestureDescription.Builder().addStroke(stroke).build();
        return dispatchGesture(gesture, null, null);
    }

    private boolean gestureSwipe(int x1, int y1, int x2, int y2, int durationMs) {
        Path path = new Path();
        path.moveTo(x1, y1);
        path.lineTo(x2, y2);
        long duration = Math.max(60L, Math.min(3000L, durationMs));
        GestureDescription.StrokeDescription stroke =
                new GestureDescription.StrokeDescription(path, 0L, duration);
        GestureDescription gesture = new GestureDescription.Builder().addStroke(stroke).build();
        return dispatchGesture(gesture, null, null);
    }

    /** 현재 편집칸에 ACTION_SET_TEXT로 텍스트를 넣는다. 비밀번호·민감 뷰는 이중으로 막는다. */
    private boolean typeText(String text) {
        if (text == null) return false;
        AccessibilityNodeInfo root = getRootInActiveWindow();
        AccessibilityNodeInfo target = TreeReader.findEditable(root);
        if (target == null) return false;
        try {
            if (target.isPassword()) return false;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                try {
                    if (target.isAccessibilityDataSensitive()) return false;
                } catch (RuntimeException ignored) {
                    // API가 막으면 아래를 그대로 진행
                }
            }
            Bundle args = new Bundle();
            args.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text);
            return target.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args);
        } catch (RuntimeException e) {
            return false;
        }
    }

    private boolean openApp(String packageName) {
        if (packageName == null || packageName.trim().isEmpty()) return false;
        try {
            Intent intent = getPackageManager().getLaunchIntentForPackage(packageName.trim());
            if (intent == null) return false;
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED);
            startActivity(intent);
            return true;
        } catch (RuntimeException e) {
            return false;
        }
    }
}
