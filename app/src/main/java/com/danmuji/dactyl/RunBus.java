package com.danmuji.dactyl;

import android.os.Handler;
import android.os.Looper;

import com.danmuji.dactyl.agent.RunResult;

/**
 * 에이전트 루프(백그라운드 스레드) → 메인 화면(UI 스레드) 상태 전달용 정적 버스.
 * 콜백은 항상 메인 스레드에서 불린다.
 */
public final class RunBus {

    public interface Listener {
        void onProgress(int step, int maxSteps, String phase, String note);

        void onFinished(RunResult result);

        void onServiceChanged(boolean connected);
    }

    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static volatile Listener listener;

    private RunBus() {
    }

    public static void setListener(Listener l) {
        listener = l;
    }

    public static void postProgress(final int step, final int maxSteps, final String phase, final String note) {
        MAIN.post(new Runnable() {
            @Override
            public void run() {
                Listener l = listener;
                if (l != null) l.onProgress(step, maxSteps, phase, note);
            }
        });
    }

    public static void postFinished(final RunResult result) {
        MAIN.post(new Runnable() {
            @Override
            public void run() {
                Listener l = listener;
                if (l != null) l.onFinished(result);
            }
        });
    }

    public static void postServiceChanged(final boolean connected) {
        MAIN.post(new Runnable() {
            @Override
            public void run() {
                Listener l = listener;
                if (l != null) l.onServiceChanged(connected);
            }
        });
    }
}
