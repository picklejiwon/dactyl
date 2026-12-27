package com.danmuji.dactyl.service;

import android.animation.ObjectAnimator;
import android.graphics.PixelFormat;
import android.graphics.Typeface;
import android.os.Handler;
import android.os.Looper;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.view.animation.AccelerateDecelerateInterpolator;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.danmuji.dactyl.R;
import com.danmuji.dactyl.agent.ApprovalCard;

/**
 * 다른 앱 위에 뜨는 오버레이 — 접근성 서비스가 그리는 {@code TYPE_ACCESSIBILITY_OVERLAY}를 쓴다.
 * ({@code SYSTEM_ALERT_WINDOW} 권한은 필요 없다.)
 *
 * <ul>
 *   <li>상단 상태 알약: {@code ● 닥틸 작업 중 · N/15단계  [■ 중지]}</li>
 *   <li>터치 좌표 마커: (x,y)에 펄스 원형 + "탭 (x, y)" 라벨을 잠깐 표시</li>
 *   <li>승인 카드: 중앙 하단 카드 — 위험 배지 · 사유 · 규칙 · [중단] / [계속 진행]</li>
 *   <li>안내 토스트: 하드 차단 사유를 잠깐 표시</li>
 * </ul>
 *
 * <p>모든 공개 메서드는 어느 스레드에서 불려도 내부에서 메인 스레드로 넘겨 실행한다.</p>
 */
public final class OverlayController {

    private final DactylAccessibilityService service;
    private final WindowManager windowManager;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final float density;

    private View pillView;
    private TextView pillText;

    private View approvalView;
    private Runnable approveAction;
    private Runnable rejectAction;

    private View markerView;
    private View noticeView;

    private final Runnable hideMarkerTask = new Runnable() {
        @Override
        public void run() {
            View v = markerView;
            markerView = null;
            removeFromWindow(v);
        }
    };

    private final Runnable hideNoticeTask = new Runnable() {
        @Override
        public void run() {
            View v = noticeView;
            noticeView = null;
            removeFromWindow(v);
        }
    };

    public OverlayController(DactylAccessibilityService service) {
        this.service = service;
        this.windowManager = (WindowManager) service.getSystemService(DactylAccessibilityService.WINDOW_SERVICE);
        this.density = service.getResources().getDisplayMetrics().density;
    }

    private int dp(int value) {
        return (int) (value * density + 0.5f);
    }

    // ---------------------------------------------------------------- 상태 알약

    /** 상단 상태 알약을 표시하거나 갱신한다. step<=0이면 "시작…" 문구. */
    public void showStatus(final int step, final int maxSteps) {
        main.post(new Runnable() {
            @Override
            public void run() {
                if (pillView == null) addPill();
                if (pillText != null) {
                    pillText.setText(step <= 0
                            ? "● 닥틸 작업 시작…"
                            : "● 닥틸 작업 중 · " + step + "/" + maxSteps + "단계");
                }
            }
        });
    }

    public void hideStatus() {
        main.post(new Runnable() {
            @Override
            public void run() {
                View v = pillView;
                pillView = null;
                pillText = null;
                removeFromWindow(v);
            }
        });
    }

    private void addPill() {
        LinearLayout pill = new LinearLayout(service);
        pill.setOrientation(LinearLayout.HORIZONTAL);
        pill.setGravity(Gravity.CENTER_VERTICAL);
        pill.setBackgroundResource(R.drawable.bg_overlay_pill);
        pill.setPadding(dp(14), dp(7), dp(7), dp(7));

        pillText = new TextView(service);
        pillText.setTextColor(0xFFFFFFFF);
        pillText.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        pillText.setTypeface(Typeface.DEFAULT_BOLD);
        pillText.setText("● 닥틸 작업 시작…");
        pill.addView(pillText, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        TextView stop = new TextView(service);
        stop.setText("■ 중지");
        stop.setTextColor(0xFFFFFFFF);
        stop.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        stop.setTypeface(Typeface.DEFAULT_BOLD);
        stop.setBackgroundResource(R.drawable.bg_overlay_stop);
        stop.setPadding(dp(10), dp(4), dp(10), dp(4));
        stop.setClickable(true);
        stop.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                service.stopRun();
            }
        });
        LinearLayout.LayoutParams stopLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        stopLp.leftMargin = dp(10);
        pill.addView(stop, stopLp);

        WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT);
        lp.gravity = Gravity.TOP | Gravity.CENTER_HORIZONTAL;
        lp.y = dp(28);
        lp.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
        if (addToWindow(pill, lp)) {
            pillView = pill;
        }
    }

    // ---------------------------------------------------------------- 터치 좌표 마커

    /** 터치 좌표 (x,y)에 펄스 원형 마커를 잠깐 표시한다. 좌표는 화면 픽셀 기준. */
    public void showTouchMarker(final int x, final int y) {
        main.post(new Runnable() {
            @Override
            public void run() {
                main.removeCallbacks(hideMarkerTask);
                View old = markerView;
                markerView = null;
                removeFromWindow(old);

                FrameLayout container = new FrameLayout(service);
                int width = dp(150);
                int height = dp(96);

                FrameLayout circle = new FrameLayout(service);
                View outer = new View(service);
                outer.setBackgroundResource(R.drawable.bg_marker_outer);
                FrameLayout.LayoutParams outerLp = new FrameLayout.LayoutParams(dp(60), dp(60), Gravity.CENTER);
                circle.addView(outer, outerLp);

                View ring = new View(service);
                ring.setBackgroundResource(R.drawable.bg_marker_ring);
                FrameLayout.LayoutParams ringLp = new FrameLayout.LayoutParams(dp(44), dp(44), Gravity.CENTER);
                circle.addView(ring, ringLp);

                View core = new View(service);
                core.setBackgroundResource(R.drawable.bg_marker_core);
                FrameLayout.LayoutParams coreLp = new FrameLayout.LayoutParams(dp(14), dp(14), Gravity.CENTER);
                circle.addView(core, coreLp);

                FrameLayout.LayoutParams circleLp = new FrameLayout.LayoutParams(dp(64), dp(64), Gravity.TOP | Gravity.CENTER_HORIZONTAL);
                circleLp.topMargin = dp(2);
                container.addView(circle, circleLp);

                TextView label = new TextView(service);
                label.setText("탭 (" + x + ", " + y + ")");
                label.setTextColor(0xFF0369A1);
                label.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
                label.setTypeface(Typeface.DEFAULT_BOLD);
                label.setBackgroundResource(R.drawable.bg_marker_label);
                label.setPadding(dp(8), dp(3), dp(8), dp(3));
                FrameLayout.LayoutParams labelLp = new FrameLayout.LayoutParams(
                        FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT,
                        Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
                container.addView(label, labelLp);

                WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                        width, height,
                        WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                                | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                                | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                                | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                        PixelFormat.TRANSLUCENT);
                lp.gravity = Gravity.TOP | Gravity.START;
                lp.x = x - width / 2;
                lp.y = y - dp(42);
                if (!addToWindow(container, lp)) return;
                markerView = container;

                // 펄스 애니메이션 — 바깥 링이 커지며 사라진다.
                ObjectAnimator pulse = ObjectAnimator.ofPropertyValuesHolder(ring,
                        android.animation.PropertyValuesHolder.ofFloat(View.SCALE_X, 0.5f, 1.5f),
                        android.animation.PropertyValuesHolder.ofFloat(View.SCALE_Y, 0.5f, 1.5f),
                        android.animation.PropertyValuesHolder.ofFloat(View.ALPHA, 1f, 0f));
                pulse.setDuration(650);
                pulse.setRepeatCount(1);
                pulse.setInterpolator(new AccelerateDecelerateInterpolator());
                pulse.start();

                main.postDelayed(hideMarkerTask, 900);
            }
        });
    }

    // ---------------------------------------------------------------- 승인 카드

    /** 중앙 하단 승인 카드 표시. [계속 진행] → onApprove, [중단] → onReject (UI 스레드). */
    public void showApproval(final ApprovalCard card, final Runnable onApprove, final Runnable onReject) {
        main.post(new Runnable() {
            @Override
            public void run() {
                hideApprovalInternal();
                if (card == null) return;

                LinearLayout root = new LinearLayout(service);
                root.setOrientation(LinearLayout.VERTICAL);
                root.setPadding(dp(12), dp(12), dp(12), dp(20));

                LinearLayout box = new LinearLayout(service);
                box.setOrientation(LinearLayout.VERTICAL);
                box.setBackgroundResource(R.drawable.bg_approval_card);
                box.setPadding(dp(18), dp(16), dp(18), dp(14));
                box.setElevation(dp(8));

                // 제목 + 위험 배지
                LinearLayout header = new LinearLayout(service);
                header.setOrientation(LinearLayout.HORIZONTAL);
                header.setGravity(Gravity.CENTER_VERTICAL);

                TextView title = new TextView(service);
                title.setText(card.title);
                title.setTextColor(0xFF0F172A);
                title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18);
                title.setTypeface(Typeface.DEFAULT_BOLD);
                header.addView(title, new LinearLayout.LayoutParams(
                        0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

                boolean red = "money".equals(card.risk) || "security".equals(card.risk);
                TextView badge = new TextView(service);
                badge.setText(card.badge);
                badge.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
                badge.setTypeface(Typeface.DEFAULT_BOLD);
                badge.setTextColor(red ? 0xFFDC2626 : 0xFFB45309);
                badge.setBackgroundResource(red ? R.drawable.bg_badge_red : R.drawable.bg_badge_amber);
                badge.setPadding(dp(10), dp(4), dp(10), dp(4));
                header.addView(badge, new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT));
                box.addView(header);

                // 사유 + 명령 + 행동
                TextView body = new TextView(service);
                body.setText(card.body);
                body.setTextColor(0xFF0F172A);
                body.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
                body.setLineSpacing(dp(3), 1f);
                LinearLayout.LayoutParams bodyLp = new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
                bodyLp.topMargin = dp(10);
                box.addView(body, bodyLp);

                // 위험 라벨 · 규칙
                TextView rule = new TextView(service);
                rule.setText(card.rule);
                rule.setTextColor(0xFF64748B);
                rule.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
                rule.setBackgroundResource(R.drawable.bg_rule_box);
                rule.setPadding(dp(10), dp(8), dp(10), dp(8));
                LinearLayout.LayoutParams ruleLp = new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
                ruleLp.topMargin = dp(12);
                box.addView(rule, ruleLp);

                // 버튼: [중단] [계속 진행]
                LinearLayout buttons = new LinearLayout(service);
                buttons.setOrientation(LinearLayout.HORIZONTAL);
                LinearLayout.LayoutParams buttonsLp = new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
                buttonsLp.topMargin = dp(14);

                TextView reject = new TextView(service);
                reject.setText("중단");
                reject.setTextColor(0xFF0F172A);
                reject.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
                reject.setTypeface(Typeface.DEFAULT_BOLD);
                reject.setBackgroundResource(R.drawable.bg_btn_outline);
                reject.setGravity(Gravity.CENTER);
                reject.setPadding(dp(8), dp(14), dp(8), dp(14));
                reject.setClickable(true);
                reject.setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        Runnable r = rejectAction;
                        approveAction = null;
                        rejectAction = null;
                        hideApprovalInternal();
                        if (r != null) r.run();
                    }
                });
                buttons.addView(reject, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

                TextView approve = new TextView(service);
                approve.setText("계속 진행");
                approve.setTextColor(0xFFFFFFFF);
                approve.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
                approve.setTypeface(Typeface.DEFAULT_BOLD);
                approve.setBackgroundResource(R.drawable.bg_btn_danger);
                approve.setGravity(Gravity.CENTER);
                approve.setPadding(dp(8), dp(14), dp(8), dp(14));
                approve.setClickable(true);
                approve.setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        Runnable r = approveAction;
                        approveAction = null;
                        rejectAction = null;
                        hideApprovalInternal();
                        if (r != null) r.run();
                    }
                });
                LinearLayout.LayoutParams approveLp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
                approveLp.leftMargin = dp(10);
                buttons.addView(approve, approveLp);
                box.addView(buttons, buttonsLp);

                TextView footer = new TextView(service);
                footer.setText("확인하는 동안 닥틸은 멈춰 있어요");
                footer.setTextColor(0xFF94A3B8);
                footer.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
                footer.setGravity(Gravity.CENTER);
                LinearLayout.LayoutParams footerLp = new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
                footerLp.topMargin = dp(8);
                box.addView(footer, footerLp);

                root.addView(box, new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

                WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                        WindowManager.LayoutParams.MATCH_PARENT,
                        WindowManager.LayoutParams.WRAP_CONTENT,
                        WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                                | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                        PixelFormat.TRANSLUCENT);
                lp.gravity = Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL;

                approveAction = onApprove;
                rejectAction = onReject;
                if (addToWindow(root, lp)) {
                    approvalView = root;
                } else {
                    approveAction = null;
                    rejectAction = null;
                }
            }
        });
    }

    public void hideApproval() {
        main.post(new Runnable() {
            @Override
            public void run() {
                hideApprovalInternal();
            }
        });
    }

    private void hideApprovalInternal() {
        View v = approvalView;
        approvalView = null;
        approveAction = null;
        rejectAction = null;
        removeFromWindow(v);
    }

    // ---------------------------------------------------------------- 안내 문구

    /** 하드 차단·안내 문구를 화면 아래쪽에 5초간 띄운다. */
    public void showNotice(final String text) {
        main.post(new Runnable() {
            @Override
            public void run() {
                main.removeCallbacks(hideNoticeTask);
                View old = noticeView;
                noticeView = null;
                removeFromWindow(old);

                TextView tv = new TextView(service);
                tv.setText(text == null ? "" : text);
                tv.setTextColor(0xFFFFFFFF);
                tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
                tv.setBackgroundResource(R.drawable.bg_notice);
                tv.setPadding(dp(16), dp(11), dp(16), dp(11));
                tv.setGravity(Gravity.CENTER);

                WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                        WindowManager.LayoutParams.WRAP_CONTENT,
                        WindowManager.LayoutParams.WRAP_CONTENT,
                        WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                                | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                                | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                        PixelFormat.TRANSLUCENT);
                lp.gravity = Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL;
                lp.y = dp(150);
                if (addToWindow(tv, lp)) {
                    noticeView = tv;
                    main.postDelayed(hideNoticeTask, 5000);
                }
            }
        });
    }

    // ---------------------------------------------------------------- 정리

    public void destroy() {
        main.post(new Runnable() {
            @Override
            public void run() {
                main.removeCallbacks(hideMarkerTask);
                main.removeCallbacks(hideNoticeTask);
                View a = approvalView;
                View p = pillView;
                View m = markerView;
                View n = noticeView;
                approvalView = null;
                pillView = null;
                pillText = null;
                markerView = null;
                noticeView = null;
                approveAction = null;
                rejectAction = null;
                removeFromWindow(a);
                removeFromWindow(p);
                removeFromWindow(m);
                removeFromWindow(n);
            }
        });
    }

    private boolean addToWindow(View view, WindowManager.LayoutParams lp) {
        try {
            windowManager.addView(view, lp);
            return true;
        } catch (RuntimeException e) {
            return false;
        }
    }

    private void removeFromWindow(View view) {
        if (view == null) return;
        try {
            windowManager.removeView(view);
        } catch (RuntimeException ignored) {
            // 이미 제거됐거나 창이 없어진 경우
        }
    }
}
