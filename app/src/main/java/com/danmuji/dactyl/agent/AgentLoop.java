package com.danmuji.dactyl.agent;

import com.danmuji.dactyl.model.ModelClient;
import com.danmuji.dactyl.model.ModelException;
import com.danmuji.dactyl.model.ModelRequest;

import java.util.ArrayList;
import java.util.List;

/**
 * 닥틸의 한 명령 실행 루프 — 순수 자바 상태기계(단위 테스트 대상).
 *
 * <pre>
 * IDLE → CAPTURE → THINK → GATE → ACT → VERIFY → (반복 ≤ 15스텝) → DONE / STOP
 * </pre>
 *
 * <ul>
 *   <li><b>CAPTURE</b>: {@link DeviceController#capture()} — 스크린샷 + 압축 트리. FLAG_SECURE(오류 6)면 즉시 중단.</li>
 *   <li><b>THINK</b>: 시스템 프롬프트 + 이번 턴 텍스트 + 스크린샷 1장 → JSON 행동 1개.</li>
 *   <li><b>GATE</b>: {@link Policy}가 최종 판정. CONFIRM이면 승인 카드를 띄우고 {@link ConfirmQueue}로 대기.
 *       HAND_TO_USER/BLOCK이면 하드 차단 후 종료.</li>
 *   <li><b>ACT</b>: 실행 직전 화면 트리 signature가 그대로인지 확인한 뒤 실행.</li>
 *   <li><b>VERIFY</b>: 잠시 기다렸다가 다음 스텝에서 다시 캡처.</li>
 * </ul>
 *
 * <p>제한: 최대 15스텝 / 180초 / 승인 대기 120초. 스크린샷 원본은 어디에도 저장하지 않고
 * 이 루프의 메모리에서만 쓰고 버린다.</p>
 */
public final class AgentLoop {

    public static final int MAX_STEPS = 15;
    public static final long MAX_DURATION_MS = 180_000L;
    public static final long CONFIRM_TIMEOUT_MS = 120_000L;
    public static final long VERIFY_DELAY_MS = 500L;
    public static final int MAX_HISTORY = 6;

    public enum Phase {
        CAPTURE, THINK, GATE, ACT, VERIFY
    }

    /** 진행 상황 (전부 루프 스레드에서 콜백됨) */
    public static final class Progress {
        public final int step;
        public final int maxSteps;
        public final Phase phase;
        public final String note;

        Progress(int step, int maxSteps, Phase phase, String note) {
            this.step = step;
            this.maxSteps = maxSteps;
            this.phase = phase;
            this.note = note == null ? "" : note;
        }
    }

    public interface Listener {
        void onProgress(Progress progress);

        void onFinished(RunResult result);
    }

    private final DeviceController device;
    private final ConfirmQueue confirmQueue;

    private volatile boolean running;
    private volatile boolean stopRequested;
    private volatile String stopReason = "";
    private volatile Listener listener;
    private Thread worker;

    public AgentLoop(DeviceController device, ConfirmQueue confirmQueue) {
        this.device = device;
        this.confirmQueue = confirmQueue;
    }

    public boolean isRunning() {
        return running;
    }

    /** 새 명령 실행을 시작한다. 이미 실행 중이면 false. (실제 작업은 백그라운드 스레드) */
    public synchronized boolean start(RunRequest request, ModelClient client, Listener newListener) {
        if (running) return false;
        if (request == null || client == null) return false;
        running = true;
        stopRequested = false;
        stopReason = "";
        listener = newListener;
        worker = new Thread(() -> runLoop(request, client), "dactyl-agent");
        worker.start();
        return true;
    }

    /** 상단 [■ 중지]·설정 해제 등 — 어디서 불려도 즉시 멈추도록 신호만 세운다. */
    public void requestStop(String reason) {
        stopRequested = true;
        stopReason = (reason == null || reason.trim().isEmpty()) ? "사용자 중지" : reason.trim();
        confirmQueue.cancel();
    }

    // ---------------------------------------------------------------- 루프 본체

    private void runLoop(RunRequest req, ModelClient client) {
        long startAt = System.currentTimeMillis();
        int lastStep = 0;
        RunResult.Status endStatus = null;
        String detail = "";
        List<String> history = new ArrayList<>();
        boolean externalTextSeen = false;

        try {
            device.showStatus(0, MAX_STEPS);

            for (int step = 1; step <= MAX_STEPS; step++) {
                lastStep = step;
                if (stopRequested) {
                    endStatus = RunResult.Status.STOPPED;
                    detail = stopReason;
                    break;
                }
                long elapsed = System.currentTimeMillis() - startAt;
                if (elapsed >= MAX_DURATION_MS) {
                    endStatus = RunResult.Status.STOPPED;
                    detail = "시간 제한(180초)에 걸려 멈췄어요.";
                    break;
                }

                // 1) CAPTURE
                progress(step, Phase.CAPTURE, "화면을 읽는 중");
                Capture cap = device.capture();
                if (stopRequested) {
                    endStatus = RunResult.Status.STOPPED;
                    detail = stopReason;
                    break;
                }
                if (cap == null) {
                    endStatus = RunResult.Status.FAILED;
                    detail = "화면을 캡처하지 못했어요.";
                    break;
                }
                if (cap.secureWindow) {
                    device.showNotice("이 화면은 보안 창이라 볼 수 없어요. 직접 해 주세요.");
                    endStatus = RunResult.Status.BLOCKED;
                    detail = "보안 화면(FLAG_SECURE)이라 볼 수 없어요. 직접 해 주세요.";
                    break;
                }
                if (cap.failed) {
                    endStatus = RunResult.Status.FAILED;
                    detail = cap.error == null || cap.error.isEmpty() ? "화면을 캡처하지 못했어요." : cap.error;
                    break;
                }
                if (cap.keyguardLocked) {
                    device.showNotice("잠금 화면은 직접 풀어 주세요.");
                    endStatus = RunResult.Status.BLOCKED;
                    detail = "잠금 화면은 직접 풀어 주세요.";
                    break;
                }
                externalTextSeen = externalTextSeen || cap.externalText;
                String treeText = cap.tree == null ? "" : cap.tree.text;
                String signature = cap.signature();

                // 2) THINK
                progress(step, Phase.THINK, "모델이 판단하는 중");
                String turnText = Prompt.buildTurnText(
                        req.command, step, MAX_STEPS, MAX_DURATION_MS - elapsed,
                        cap.screenW, cap.screenH, cap.imgW, cap.imgH,
                        cap.foregroundPackage, VisionProfile.ruleText(req.provider, cap.imgW, cap.imgH),
                        history, treeText);
                ModelRequest mreq = new ModelRequest(req.provider, req.modelName, req.apiKey,
                        Prompt.SYSTEM_PROMPT, turnText, cap.jpeg, cap.imgW, cap.imgH);
                String raw;
                try {
                    raw = client.complete(mreq);
                } catch (ModelException e) {
                    endStatus = RunResult.Status.FAILED;
                    detail = e.getMessage();
                    break;
                }
                if (stopRequested) {
                    endStatus = RunResult.Status.STOPPED;
                    detail = stopReason;
                    break;
                }
                if (raw == null || raw.trim().isEmpty()) {
                    endStatus = RunResult.Status.FAILED;
                    detail = "모델이 빈 응답을 보냈어요.";
                    break;
                }
                Action modelAction;
                try {
                    modelAction = Action.parse(raw);
                } catch (Action.ActionException e) {
                    endStatus = RunResult.Status.FAILED;
                    detail = e.getMessage();
                    break;
                }
                Action action = VisionProfile.toScreen(modelAction, req.provider,
                        cap.imgW, cap.imgH, cap.screenW, cap.screenH);

                // 3) GATE (로컬 정책)
                progress(step, Phase.GATE, "안전 규칙 확인 중");
                PolicyContext ctx = PolicyContext.builder()
                        .foregroundPackage(cap.foregroundPackage)
                        .screenText(treeText)
                        .passwordFieldPresent(cap.tree != null && cap.tree.hasPasswordField())
                        .sensitiveViewPresent(cap.tree != null && cap.tree.hasSensitiveView())
                        .otpDetected(Policy.detectOtp(treeText))
                        .keyguardLocked(cap.keyguardLocked)
                        .externalTextSeen(externalTextSeen)
                        .confirmDelete(req.confirmDelete)
                        .confirmSend(req.confirmSend)
                        .confirmChange(req.confirmChange)
                        .build();
                Policy.Decision decision = Policy.evaluate(action, ctx);

                if (decision.outcome == Policy.Outcome.HAND_TO_USER || decision.outcome == Policy.Outcome.BLOCK) {
                    device.showNotice(decision.reason);
                    endStatus = RunResult.Status.BLOCKED;
                    detail = decision.reason;
                    break;
                }
                if (decision.outcome == Policy.Outcome.CONFIRM) {
                    progress(step, Phase.GATE, "승인을 기다리는 중");
                    ApprovalCard card = new ApprovalCard(decision.title, decision.badge,
                            buildApprovalBody(action, decision, req.command), decision.rule, decision.risk);
                    confirmQueue.begin(card);
                    device.showApproval(card);
                    ConfirmQueue.Response resp = confirmQueue.await(CONFIRM_TIMEOUT_MS);
                    device.hideApproval();
                    if (resp.cancelled) {
                        endStatus = RunResult.Status.STOPPED;
                        detail = stopReason.isEmpty() ? "사용자 중지" : stopReason;
                        break;
                    }
                    if (resp.timedOut) {
                        endStatus = RunResult.Status.STOPPED;
                        detail = "승인 대기 시간(120초)이 지나 멈췄어요.";
                        break;
                    }
                    if (!resp.approved) {
                        endStatus = RunResult.Status.REJECTED;
                        detail = "승인 거절 · " + decision.title;
                        break;
                    }
                    addHistory(history, step + ". [" + decision.title + " 승인] " + action.shortLabel());
                }

                // 종료 행동
                if (Action.DONE.equals(action.type)) {
                    endStatus = action.ok ? RunResult.Status.COMPLETED : RunResult.Status.FAILED;
                    detail = (action.summary == null || action.summary.trim().isEmpty())
                            ? (action.ok ? "완료했어요." : "할 수 없어요.") : action.summary;
                    break;
                }
                if (Action.FAIL.equals(action.type)) {
                    endStatus = RunResult.Status.FAILED;
                    detail = (action.summary == null || action.summary.trim().isEmpty())
                            ? "할 수 없어요." : action.summary;
                    break;
                }

                // 4) ACT — 실행 직전 화면 변화 확인
                progress(step, Phase.ACT, "실행: " + action.shortLabel());
                if (!Action.WAIT.equals(action.type)) {
                    boolean same = device.verifyScreenUnchanged(signature);
                    if (stopRequested) {
                        endStatus = RunResult.Status.STOPPED;
                        detail = stopReason;
                        break;
                    }
                    if (!same) {
                        addHistory(history, step + ". 화면이 바뀌어 실행을 건너뜀 (" + action.shortLabel() + ")");
                        sleepQuietly(VERIFY_DELAY_MS);
                        continue;
                    }
                }
                if (Action.TAP.equals(action.type)) {
                    device.showTouchMarker(action.x, action.y);
                } else if (Action.SWIPE.equals(action.type)) {
                    device.showTouchMarker(action.x1, action.y1);
                }
                boolean executed = device.executeAction(action);
                if (!executed) {
                    endStatus = RunResult.Status.FAILED;
                    detail = "화면 조작을 실행하지 못했어요 (" + action.shortLabel() + ")";
                    break;
                }
                addHistory(history, step + ". " + action.shortLabel()
                        + (action.why == null || action.why.isEmpty() ? "" : " — " + action.why));

                // 5) VERIFY
                progress(step, Phase.VERIFY, "결과를 확인하는 중");
                long waitMs = Action.WAIT.equals(action.type) ? action.durationMs : VERIFY_DELAY_MS;
                sleepQuietly(waitMs);
            }

            if (endStatus == null) {
                endStatus = RunResult.Status.STOPPED;
                detail = "15단계 제한에 걸려 멈췄어요.";
            }
        } catch (RuntimeException e) {
            endStatus = RunResult.Status.FAILED;
            String msg = e.getMessage();
            detail = "예기치 못한 오류가 났어요" + (msg == null || msg.isEmpty() ? "" : ": " + msg);
        } finally {
            long duration = System.currentTimeMillis() - startAt;
            try {
                device.hideApproval();
            } catch (RuntimeException ignored) {
                // 정리 실패는 무시
            }
            try {
                device.hideStatus();
            } catch (RuntimeException ignored) {
                // 정리 실패는 무시
            }
            running = false;
            RunResult result = new RunResult(req.command, detail, req.modelLabel,
                    Math.max(1, lastStep), duration, endStatus == null ? RunResult.Status.FAILED : endStatus);
            Listener l = listener;
            if (l != null) {
                l.onFinished(result);
            }
        }
    }

    // ---------------------------------------------------------------- 도우미

    private void progress(int step, Phase phase, String note) {
        device.showStatus(step, MAX_STEPS);
        Listener l = listener;
        if (l != null) {
            l.onProgress(new Progress(step, MAX_STEPS, phase, note));
        }
    }

    private static void addHistory(List<String> history, String entry) {
        history.add(entry);
        while (history.size() > MAX_HISTORY) {
            history.remove(0);
        }
    }

    private static String buildApprovalBody(Action action, Policy.Decision decision, String command) {
        StringBuilder sb = new StringBuilder();
        sb.append(decision.reason);
        sb.append("\n명령: ").append(shorten(command, 120));
        sb.append("\n행동: ").append(shorten(action.shortLabel(), 120));
        return sb.toString();
    }

    private static String shorten(String text, int max) {
        if (text == null) return "";
        String t = text.trim();
        if (t.length() <= max) return t;
        return t.substring(0, max) + "…";
    }

    private static void sleepQuietly(long ms) {
        if (ms <= 0) return;
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
