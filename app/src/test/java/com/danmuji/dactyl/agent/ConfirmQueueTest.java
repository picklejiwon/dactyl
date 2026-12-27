package com.danmuji.dactyl.agent;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 * 승인 응답 전달({@link ConfirmQueue}) 단위 테스트.
 */
public class ConfirmQueueTest {

    private static ApprovalCard card() {
        return new ApprovalCard("결제 직전 확인", "돈 · 결제", "사유", "위험 라벨 money · 규칙: 항상 확인", "money");
    }

    @Test
    public void answer_approveAndRejectReturnExpectedResponse() {
        ConfirmQueue q = new ConfirmQueue();
        q.begin(card());
        q.answer(true);
        ConfirmQueue.Response approve = q.await(1000);
        assertTrue(approve.approved);
        assertFalse(approve.cancelled);
        assertFalse(approve.timedOut);

        q.begin(card());
        q.answer(false);
        ConfirmQueue.Response reject = q.await(1000);
        assertFalse(reject.approved);
        assertFalse(reject.cancelled);
        assertFalse(reject.timedOut);
    }

    @Test
    public void answerFromAnotherThreadWakesAwait() throws Exception {
        final ConfirmQueue q = new ConfirmQueue();
        q.begin(card());
        Thread t = new Thread(() -> {
            try {
                Thread.sleep(60);
            } catch (InterruptedException ignored) {
                // 무시
            }
            q.answer(true);
        });
        t.start();
        ConfirmQueue.Response r = q.await(2000);
        t.join(1000);
        assertTrue(r.approved);
    }

    @Test
    public void cancel_makesAwaitReturnCancelled() {
        ConfirmQueue q = new ConfirmQueue();
        q.begin(card());
        q.cancel();
        ConfirmQueue.Response r = q.await(1000);
        assertFalse(r.approved);
        assertTrue(r.cancelled);
        assertFalse(r.timedOut);
    }

    @Test
    public void await_timesOutWhenNobodyAnswers() {
        ConfirmQueue q = new ConfirmQueue();
        q.begin(card());
        long start = System.currentTimeMillis();
        ConfirmQueue.Response r = q.await(80);
        long took = System.currentTimeMillis() - start;
        assertFalse(r.approved);
        assertFalse(r.cancelled);
        assertTrue(r.timedOut);
        assertTrue("should wait close to timeout", took >= 60);
    }

    @Test
    public void answerBeforeBegin_isIgnoredAndPendingStateTracked() {
        ConfirmQueue q = new ConfirmQueue();
        assertNull(q.pendingCard());
        assertFalse(q.hasPending());
        q.answer(true); // 대기 전 응답은 버린다.
        q.begin(card());
        assertEquals("결제 직전 확인", q.pendingCard().title);
        assertTrue(q.hasPending());
        q.cancel();
        assertFalse(q.hasPending());
        ConfirmQueue.Response r = q.await(500);
        assertTrue(r.cancelled);
    }

    @Test
    public void awaitWithoutBegin_isTreatedAsCancelled() {
        ConfirmQueue q = new ConfirmQueue();
        ConfirmQueue.Response r = q.await(100);
        assertFalse(r.approved);
        assertTrue(r.cancelled);
    }

    @Test
    public void secondAnswerAfterDecision_isIgnored() {
        ConfirmQueue q = new ConfirmQueue();
        q.begin(card());
        q.answer(false);
        q.answer(true);
        assertFalse(q.await(500).approved);
    }
}
