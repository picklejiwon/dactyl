package com.danmuji.dactyl.agent;

/**
 * 승인 카드 응답을 에이전트 루프 스레드로 넘기는 손잡이 — 순수 자바(단위 테스트 대상).
 *
 * <p>순서: 루프 스레드가 {@link #begin(ApprovalCard)} → 오버레이 표시 → {@link #await(long)}로 대기.
 * 사용자가 [계속 진행]/[중단]을 누르면 UI 스레드가 {@link #answer(boolean)}을,
 * 상단 알약의 [■ 중지]가 눌리면 {@link #cancel()}을 부른다. await는 승인 여부를 돌려준다.</p>
 */
public final class ConfirmQueue {

    /** 승인 카드 응답 */
    public static final class Response {
        /** [계속 진행] = true, [중단]·취소·시간초과 = false */
        public final boolean approved;
        /** 상단 중지 버튼 등 바깥에서 취소됨 */
        public final boolean cancelled;
        /** 120초 안에 응답이 없어 중단됨 */
        public final boolean timedOut;

        Response(boolean approved, boolean cancelled, boolean timedOut) {
            this.approved = approved;
            this.cancelled = cancelled;
            this.timedOut = timedOut;
        }
    }

    private static final class Pending {
        final ApprovalCard card;
        Boolean answer;
        boolean cancelled;

        Pending(ApprovalCard card) {
            this.card = card;
        }
    }

    private final Object lock = new Object();
    private Pending pending;

    /** 대기 시작 전에 호출 — 이 시점부터 버튼 응답을 받는다. 이전 pending은 덮어쓴다. */
    public void begin(ApprovalCard card) {
        synchronized (lock) {
            pending = new Pending(card);
        }
    }

    /** 사용자가 [계속 진행]=true / [중단]=false를 눌렀을 때. */
    public void answer(boolean approved) {
        synchronized (lock) {
            if (pending == null || pending.answer != null || pending.cancelled) return;
            pending.answer = approved;
            lock.notifyAll();
        }
    }

    /** 상단 [■ 중지] 등으로 대기를 깨운다. */
    public void cancel() {
        synchronized (lock) {
            if (pending == null || pending.answer != null) return;
            pending.cancelled = true;
            lock.notifyAll();
        }
    }

    /** 지금 표시 중인 승인 카드 (없으면 null) */
    public ApprovalCard pendingCard() {
        synchronized (lock) {
            return pending == null ? null : pending.card;
        }
    }

    public boolean hasPending() {
        synchronized (lock) {
            return pending != null && pending.answer == null && !pending.cancelled;
        }
    }

    /** 응답이 올 때까지 최대 timeoutMs 대기한다. 응답이 없으면 timedOut=true로 중단 처리. */
    public Response await(long timeoutMs) {
        synchronized (lock) {
            Pending p = pending;
            if (p == null) {
                // begin 없이 호출된 경우 — 안전하게 중단.
                return new Response(false, true, false);
            }
            long deadlineNanos = System.nanoTime() + Math.max(0L, timeoutMs) * 1_000_000L;
            while (p.answer == null && !p.cancelled) {
                long remainMs = (deadlineNanos - System.nanoTime()) / 1_000_000L;
                if (remainMs <= 0L) break;
                try {
                    lock.wait(Math.min(remainMs, 250L));
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    pending = null;
                    return new Response(false, true, false);
                }
            }
            pending = null;
            if (p.cancelled) return new Response(false, true, false);
            if (p.answer == null) return new Response(false, false, true);
            return new Response(p.answer, false, false);
        }
    }
}
