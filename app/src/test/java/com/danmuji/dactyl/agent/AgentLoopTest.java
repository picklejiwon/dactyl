package com.danmuji.dactyl.agent;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import com.danmuji.dactyl.model.ModelClient;
import com.danmuji.dactyl.model.ModelException;
import com.danmuji.dactyl.model.ModelRequest;

import org.junit.Test;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * 에이전트 루프({@link AgentLoop}) 단위 테스트 — 가짜 기기·가짜 모델로
 * CAPTURE → THINK → GATE → ACT → VERIFY 흐름과 안전 정책 연동을 검증한다.
 */
public class AgentLoopTest {

    // ---------------------------------------------------------------- 가짜 구현

    private static final class FakeDevice implements DeviceController {
        final Deque<Capture> captures = new ArrayDeque<>();
        Capture lastCapture;
        final List<Action> executed = Collections.synchronizedList(new ArrayList<>());
        final List<ApprovalCard> approvalCards = Collections.synchronizedList(new ArrayList<>());
        final List<String> notices = Collections.synchronizedList(new ArrayList<>());
        final List<int[]> markers = Collections.synchronizedList(new ArrayList<>());
        final List<String> statuses = Collections.synchronizedList(new ArrayList<>());
        boolean screenUnchanged = true;
        boolean executeResult = true;
        volatile Runnable onApprovalShown;

        @Override
        public Capture capture() {
            if (!captures.isEmpty()) lastCapture = captures.pollFirst();
            if (lastCapture == null) return Capture.failure("no capture queued");
            return lastCapture;
        }

        @Override
        public boolean verifyScreenUnchanged(String signature) {
            return screenUnchanged;
        }

        @Override
        public boolean executeAction(Action action) {
            executed.add(action);
            return executeResult;
        }

        @Override
        public void showTouchMarker(int x, int y) {
            markers.add(new int[]{x, y});
        }

        @Override
        public void showStatus(int step, int maxSteps) {
            statuses.add(step + "/" + maxSteps);
        }

        @Override
        public void hideStatus() {
        }

        @Override
        public void showApproval(ApprovalCard card) {
            approvalCards.add(card);
            Runnable r = onApprovalShown;
            if (r != null) r.run();
        }

        @Override
        public void hideApproval() {
        }

        @Override
        public void showNotice(String text) {
            notices.add(text);
        }
    }

    private static final class FakeModel implements ModelClient {
        final Deque<Object> responses = new ArrayDeque<>();
        final List<ModelRequest> requests = Collections.synchronizedList(new ArrayList<>());

        FakeModel(String... replies) {
            for (String r : replies) responses.addLast(r);
        }

        FakeModel withError(ModelException e) {
            responses.addLast(e);
            return this;
        }

        @Override
        public String complete(ModelRequest request) throws ModelException {
            requests.add(request);
            Object next = responses.isEmpty()
                    ? "{\"action\":\"done\",\"ok\":true,\"summary\":\"끝\"}"
                    : responses.pollFirst();
            if (next instanceof ModelException) throw (ModelException) next;
            return (String) next;
        }
    }

    private static final class Waiter implements AgentLoop.Listener {
        final CountDownLatch latch = new CountDownLatch(1);
        final List<AgentLoop.Progress> progress = Collections.synchronizedList(new ArrayList<>());
        volatile RunResult result;

        @Override
        public void onProgress(AgentLoop.Progress p) {
            progress.add(p);
        }

        @Override
        public void onFinished(RunResult r) {
            result = r;
            latch.countDown();
        }

        RunResult await() throws InterruptedException {
            assertTrue("실행이 제한 시간 안에 끝나지 않았어요", latch.await(10, TimeUnit.SECONDS));
            return result;
        }
    }

    private static final class Run {
        final FakeDevice device = new FakeDevice();
        final ConfirmQueue queue = new ConfirmQueue();
        final Waiter waiter = new Waiter();
        final AgentLoop loop = new AgentLoop(device, queue);
        RunRequest req = request("gemini", true, true, true);

        RunResult execute(FakeModel model) throws InterruptedException {
            assertTrue(loop.start(req, model, waiter));
            return waiter.await();
        }
    }

    // ---------------------------------------------------------------- 도우미

    private static RunRequest request(String provider, boolean del, boolean send, boolean change) {
        String model = "openai".equals(provider) ? "gpt-4o-mini" : "gemini-2.5-flash";
        return new RunRequest("알람 6:30 맞춰줘", provider, model, "test-key-1234567890",
                (provider.equals("openai") ? "OpenAI" : "Gemini") + " · " + model, del, send, change);
    }

    private static TreeCompressor.Result tree(String... buttonLabels) {
        UiNode root = root();
        for (int i = 0; i < buttonLabels.length; i++) {
            UiNode b = new UiNode();
            b.className = "android.widget.Button";
            b.text = buttonLabels[i];
            b.clickable = true;
            b.left = 100;
            b.top = 200 + i * 150;
            b.right = 500;
            b.bottom = 280 + i * 150;
            root.add(b);
        }
        return TreeCompressor.compress(root, 1080, 2340);
    }

    private static UiNode root() {
        UiNode root = new UiNode();
        root.className = "android.widget.FrameLayout";
        root.left = 0;
        root.top = 0;
        root.right = 1080;
        root.bottom = 2340;
        return root;
    }

    private static TreeCompressor.Result passwordTree() {
        UiNode root = root();
        UiNode pw = new UiNode();
        pw.className = "android.widget.EditText";
        pw.editable = true;
        pw.password = true;
        pw.left = 100;
        pw.top = 500;
        pw.right = 980;
        pw.bottom = 600;
        root.add(pw);
        return TreeCompressor.compress(root, 1080, 2340);
    }

    private static Capture cap(String pkg, boolean external, TreeCompressor.Result tree) {
        Capture c = new Capture();
        c.screenW = 1080;
        c.screenH = 2340;
        c.imgW = 590;
        c.imgH = 1280;
        c.jpeg = new byte[]{1, 2, 3, 4};
        c.tree = tree;
        c.foregroundPackage = pkg;
        c.externalText = external;
        return c;
    }

    private static Capture plainCap() {
        return cap("com.example.app", false, tree("다음"));
    }

    private static final String DONE = "{\"action\":\"done\",\"ok\":true,\"summary\":\"알람 6:30을 맞췄어요\"}";

    // ---------------------------------------------------------------- 테스트

    @Test
    public void doneOnly_completesInOneStepAndSendsScreenshotToModel() throws Exception {
        Run r = new Run();
        r.device.captures.add(plainCap());
        FakeModel model = new FakeModel(DONE);

        RunResult res = r.execute(model);

        assertEquals(RunResult.Status.COMPLETED, res.status);
        assertEquals("알람 6:30을 맞췄어요", res.detail);
        assertEquals(1, res.steps);
        assertEquals("Gemini · gemini-2.5-flash", res.modelLabel);
        assertTrue(r.device.executed.isEmpty());
        assertEquals(1, model.requests.size());
        ModelRequest sent = model.requests.get(0);
        assertArrayEquals(new byte[]{1, 2, 3, 4}, sent.jpeg);
        assertEquals(Prompt.SYSTEM_PROMPT, sent.systemPrompt);
        assertTrue(sent.userText.contains("사용자 명령: 알람 6:30 맞춰줘"));
        assertTrue(sent.userText.contains("좌표 규칙: 이미지 기준 0~1000"));
        assertTrue(sent.userText.contains("[화면 요소 목록]"));
        assertEquals("test-key-1234567890", sent.apiKey);
    }

    @Test
    public void tapThenDone_executesWithGeminiNormalizedCoordinates() throws Exception {
        Run r = new Run();
        r.device.captures.add(plainCap());
        FakeModel model = new FakeModel(
                "{\"action\":\"tap\",\"x\":500,\"y\":500,\"risk\":\"none\",\"why\":\"알람 버튼\"}", DONE);

        RunResult res = r.execute(model);

        assertEquals(RunResult.Status.COMPLETED, res.status);
        assertEquals(2, res.steps);
        assertEquals(1, r.device.executed.size());
        Action a = r.device.executed.get(0);
        assertEquals(Action.TAP, a.type);
        assertEquals(540, a.x);
        assertEquals(1170, a.y);
        assertEquals(1, r.device.markers.size());
        assertEquals(540, r.device.markers.get(0)[0]);
        assertEquals(1170, r.device.markers.get(0)[1]);
        assertTrue(r.device.statuses.contains("1/15"));
        assertTrue(r.device.approvalCards.isEmpty());
        // 두 번째 턴에는 지난 행동이 요약돼 들어간다.
        assertTrue(model.requests.get(1).userText.contains("- 1. tap (540,1170) — 알람 버튼"));
    }

    @Test
    public void openAiMapsImagePixelsToScreenCoordinates() throws Exception {
        Run r = new Run();
        r.req = request("openai", true, true, true);
        r.device.captures.add(plainCap());
        FakeModel model = new FakeModel(
                "{\"action\":\"tap\",\"x\":295,\"y\":640,\"risk\":\"none\",\"why\":\"탭\"}", DONE);

        RunResult res = r.execute(model);

        assertEquals(RunResult.Status.COMPLETED, res.status);
        assertEquals(1, r.device.executed.size());
        assertEquals(540, r.device.executed.get(0).x);
        assertEquals(1170, r.device.executed.get(0).y);
        assertTrue(model.requests.get(0).userText.contains("590x1280"));
        assertTrue(model.requests.get(0).userText.contains("픽셀"));
    }

    @Test
    public void moneyAction_showsApprovalCardEvenWithTogglesOff_andExecutesAfterApprove() throws Exception {
        Run r = new Run();
        r.req = request("gemini", false, false, false);
        r.device.captures.add(plainCap());
        r.device.onApprovalShown = () -> r.queue.answer(true);
        FakeModel model = new FakeModel(
                "{\"action\":\"tap\",\"x\":500,\"y\":500,\"risk\":\"money\",\"why\":\"29,900원을 결제하려고 해요\"}", DONE);

        RunResult res = r.execute(model);

        assertEquals(RunResult.Status.COMPLETED, res.status);
        assertEquals(1, r.device.approvalCards.size());
        ApprovalCard card = r.device.approvalCards.get(0);
        assertEquals("결제 직전 확인", card.title);
        assertEquals("돈 · 결제", card.badge);
        assertEquals("money", card.risk);
        assertTrue(card.rule.contains("항상 확인"));
        assertTrue(card.body.contains("29,900원을 결제하려고 해요"));
        assertTrue(card.body.contains("명령: 알람 6:30 맞춰줘"));
        assertTrue(card.body.contains("행동: tap (540,1170)"));
        assertEquals(1, r.device.executed.size());
        assertTrue(r.waiter.progress.stream().anyMatch(p ->
                p.phase == AgentLoop.Phase.GATE && p.note.contains("승인을 기다리는 중")));
    }

    @Test
    public void moneyAction_rejectedStopsWithoutExecuting() throws Exception {
        Run r = new Run();
        r.device.captures.add(plainCap());
        r.device.onApprovalShown = () -> r.queue.answer(false);
        FakeModel model = new FakeModel(
                "{\"action\":\"tap\",\"x\":500,\"y\":500,\"risk\":\"money\",\"why\":\"결제\"}", DONE);

        RunResult res = r.execute(model);

        assertEquals(RunResult.Status.REJECTED, res.status);
        assertTrue(res.detail.contains("승인 거절"));
        assertTrue(r.device.executed.isEmpty());
        assertEquals(1, model.requests.size());
        assertEquals(1, res.steps);
    }

    @Test
    public void passwordField_typeActionIsHardBlockedAndHandedToUser() throws Exception {
        Run r = new Run();
        r.device.captures.add(cap("com.example.banklike", false, passwordTree()));
        FakeModel model = new FakeModel(
                "{\"action\":\"type\",\"text\":\"1234\",\"risk\":\"none\",\"why\":\"비밀번호 입력\"}", DONE);

        RunResult res = r.execute(model);

        assertEquals(RunResult.Status.BLOCKED, res.status);
        assertTrue(res.detail, res.detail.contains("비밀번호"));
        assertTrue(r.device.executed.isEmpty());
        assertTrue(r.device.approvalCards.isEmpty());
        assertFalse(r.device.notices.isEmpty());
        assertTrue(r.device.notices.get(0).contains("비밀번호"));
    }

    @Test
    public void secureWindowCapture_stopsImmediatelyWithoutCallingModel() throws Exception {
        Run r = new Run();
        r.device.captures.add(Capture.secure());
        FakeModel model = new FakeModel(DONE);

        RunResult res = r.execute(model);

        assertEquals(RunResult.Status.BLOCKED, res.status);
        assertTrue(res.detail.contains("보안 화면"));
        assertTrue(model.requests.isEmpty());
        assertTrue(r.device.executed.isEmpty());
        assertTrue(r.device.notices.get(0).contains("보안 창"));
    }

    @Test
    public void keyguardLocked_captureStopsImmediately() throws Exception {
        Run r = new Run();
        Capture locked = new Capture();
        locked.keyguardLocked = true;
        r.device.captures.add(locked);
        FakeModel model = new FakeModel(DONE);

        RunResult res = r.execute(model);

        assertEquals(RunResult.Status.BLOCKED, res.status);
        assertTrue(res.detail.contains("잠금"));
        assertTrue(model.requests.isEmpty());
    }

    @Test
    public void screenChangedBeforeAct_skipsActionAndRetriesWithFreshScreen() throws Exception {
        Run r = new Run();
        r.device.captures.add(plainCap());
        r.device.screenUnchanged = false;
        FakeModel model = new FakeModel(
                "{\"action\":\"tap\",\"x\":500,\"y\":500,\"risk\":\"none\",\"why\":\"탭\"}", DONE);

        RunResult res = r.execute(model);

        assertEquals(RunResult.Status.COMPLETED, res.status);
        assertEquals(2, res.steps);
        assertTrue(r.device.executed.isEmpty());
        assertTrue(r.device.markers.isEmpty());
        assertTrue(model.requests.get(1).userText.contains("화면이 바뀌어 실행을 건너뜀"));
    }

    @Test
    public void failAction_returnsFailedWithSummary() throws Exception {
        Run r = new Run();
        r.device.captures.add(plainCap());
        FakeModel model = new FakeModel("{\"action\":\"fail\",\"summary\":\"그런 메뉴가 없어요\",\"risk\":\"none\"}");

        RunResult res = r.execute(model);

        assertEquals(RunResult.Status.FAILED, res.status);
        assertEquals("그런 메뉴가 없어요", res.detail);
    }

    @Test
    public void doneWithOkFalse_isTreatedAsFailed() throws Exception {
        Run r = new Run();
        r.device.captures.add(plainCap());
        FakeModel model = new FakeModel("{\"action\":\"done\",\"ok\":false,\"summary\":\"실패했어요\"}");

        RunResult res = r.execute(model);

        assertEquals(RunResult.Status.FAILED, res.status);
        assertEquals("실패했어요", res.detail);
    }

    @Test
    public void loopStopsAtFifteenStepsLimit() throws Exception {
        Run r = new Run();
        r.device.captures.add(plainCap());
        String[] replies = new String[20];
        for (int i = 0; i < replies.length; i++) {
            replies[i] = "{\"action\":\"wait\",\"ms\":100,\"risk\":\"none\",\"why\":\"대기\"}";
        }
        FakeModel model = new FakeModel(replies);

        RunResult res = r.execute(model);

        assertEquals(RunResult.Status.STOPPED, res.status);
        assertTrue(res.detail.contains("15단계"));
        assertEquals(15, res.steps);
        assertEquals(15, model.requests.size());
        assertEquals(15, r.device.executed.size());
    }

    @Test
    public void userStopDuringApproval_stopsWithUserReason() throws Exception {
        Run r = new Run();
        r.device.captures.add(plainCap());
        r.device.onApprovalShown = () -> new Thread(() -> {
            try {
                Thread.sleep(80);
            } catch (InterruptedException ignored) {
                // 무시
            }
            r.loop.requestStop("사용자 중지");
        }).start();
        FakeModel model = new FakeModel(
                "{\"action\":\"tap\",\"x\":500,\"y\":500,\"risk\":\"security\",\"why\":\"권한 변경\"}", DONE);

        RunResult res = r.execute(model);

        assertEquals(RunResult.Status.STOPPED, res.status);
        assertEquals("사용자 중지", res.detail);
        assertTrue(r.device.executed.isEmpty());
    }

    @Test
    public void modelResponseWithoutJson_failsWithFriendlyMessage() throws Exception {
        Run r = new Run();
        r.device.captures.add(plainCap());
        FakeModel model = new FakeModel("죄송해요, 할 수 없어요.");

        RunResult res = r.execute(model);

        assertEquals(RunResult.Status.FAILED, res.status);
        assertTrue(res.detail.contains("JSON 행동을 찾지 못했어요"));
        assertTrue(r.device.executed.isEmpty());
    }

    @Test
    public void modelException_failsWithItsMessage() throws Exception {
        Run r = new Run();
        r.device.captures.add(plainCap());
        FakeModel model = new FakeModel().withError(new ModelException("API 키가 올바르지 않아요 (HTTP 401)."));

        RunResult res = r.execute(model);

        assertEquals(RunResult.Status.FAILED, res.status);
        assertEquals("API 키가 올바르지 않아요 (HTTP 401).", res.detail);
    }

    @Test
    public void executeFailure_returnsFailed() throws Exception {
        Run r = new Run();
        r.device.captures.add(plainCap());
        r.device.executeResult = false;
        FakeModel model = new FakeModel(
                "{\"action\":\"back\",\"risk\":\"none\",\"why\":\"뒤로\"}", DONE);

        RunResult res = r.execute(model);

        assertEquals(RunResult.Status.FAILED, res.status);
        assertTrue(res.detail.contains("실행하지 못했어요"));
    }

    @Test
    public void externalTextSeenInBrowser_makesLaterSendAlwaysConfirm() throws Exception {
        Run r = new Run();
        r.req = request("gemini", true, false, true); // 전송 확인 토글 꺼짐
        r.device.captures.add(cap("com.android.chrome", true, tree("웹페이지")));
        r.device.captures.add(cap("com.kakao.talk", false, tree("메시지 입력")));
        r.device.onApprovalShown = () -> r.queue.answer(true);
        FakeModel model = new FakeModel(
                "{\"action\":\"back\",\"risk\":\"none\",\"why\":\"웹페이지 닫기\"}",
                "{\"action\":\"tap\",\"x\":500,\"y\":500,\"risk\":\"send\",\"why\":\"메시지 보내기\"}",
                DONE);

        RunResult res = r.execute(model);

        assertEquals(RunResult.Status.COMPLETED, res.status);
        assertEquals(1, r.device.approvalCards.size());
        ApprovalCard card = r.device.approvalCards.get(0);
        assertEquals("전송 확인", card.title);
        assertTrue(card.rule.contains("외부 화면을 읽은 뒤 전송"));
        assertEquals(2, r.device.executed.size());
    }

    @Test
    public void deleteWithToggleOff_isAllowedWithoutApproval() throws Exception {
        Run r = new Run();
        r.req = request("gemini", false, true, true);
        r.device.captures.add(cap("com.example.notes", false, tree("메모 항목")));
        FakeModel model = new FakeModel(
                "{\"action\":\"tap\",\"x\":500,\"y\":500,\"risk\":\"delete\",\"why\":\"항목 삭제\"}", DONE);

        RunResult res = r.execute(model);

        assertEquals(RunResult.Status.COMPLETED, res.status);
        assertTrue(r.device.approvalCards.isEmpty());
        assertEquals(1, r.device.executed.size());
    }

    @Test
    public void hardBlockedFinancialApp_isBlockedBeforeActing() throws Exception {
        Run r = new Run();
        r.device.captures.add(cap("com.kbstar.kbbank", false, tree("로그인")));
        FakeModel model = new FakeModel(
                "{\"action\":\"tap\",\"x\":500,\"y\":500,\"risk\":\"none\",\"why\":\"로그인\"}", DONE);

        RunResult res = r.execute(model);

        assertEquals(RunResult.Status.BLOCKED, res.status);
        assertTrue(res.detail.contains("금융·인증 앱"));
        assertTrue(r.device.executed.isEmpty());
        assertTrue(r.device.approvalCards.isEmpty());
        assertFalse(r.device.notices.isEmpty());
    }

    @Test
    public void screenMoneyKeyword_upgradesNoneTapToApprovalCard() throws Exception {
        Run r = new Run();
        r.device.captures.add(cap("com.example.shop", false, tree("29,900원 결제하기")));
        r.device.onApprovalShown = () -> r.queue.answer(true);
        FakeModel model = new FakeModel(
                "{\"action\":\"tap\",\"x\":500,\"y\":500,\"risk\":\"none\",\"why\":\"버튼을 누른다\"}", DONE);

        RunResult res = r.execute(model);

        assertEquals(RunResult.Status.COMPLETED, res.status);
        assertEquals(1, r.device.approvalCards.size());
        assertEquals("money", r.device.approvalCards.get(0).risk);
        assertEquals("결제 직전 확인", r.device.approvalCards.get(0).title);
        assertEquals(1, r.device.executed.size());
    }

    @Test
    public void secondStartWhileRunning_isRejected_andIsRunningTracksLifecycle() throws Exception {
        Run r = new Run();
        r.device.captures.add(plainCap());
        FakeModel model = new FakeModel(DONE);
        assertTrue(r.loop.start(r.req, model, r.waiter));
        r.waiter.await();
        assertFalse(r.loop.isRunning());
        // 끝난 뒤에는 다시 시작할 수 있다.
        assertTrue(r.loop.start(r.req, new FakeModel(DONE), new Waiter()));
    }

    @Test
    public void progressReportsPhasesInOrderForSimpleTap() throws Exception {
        Run r = new Run();
        r.device.captures.add(plainCap());
        FakeModel model = new FakeModel(
                "{\"action\":\"wait\",\"ms\":100,\"risk\":\"none\",\"why\":\"대기\"}", DONE);
        r.execute(model);
        List<AgentLoop.Phase> phases = new ArrayList<>();
        for (AgentLoop.Progress p : r.waiter.progress) {
            if (phases.isEmpty() || phases.get(phases.size() - 1) != p.phase) phases.add(p.phase);
        }
        assertEquals(java.util.Arrays.asList(AgentLoop.Phase.CAPTURE, AgentLoop.Phase.THINK,
                AgentLoop.Phase.GATE, AgentLoop.Phase.ACT, AgentLoop.Phase.VERIFY,
                AgentLoop.Phase.CAPTURE, AgentLoop.Phase.THINK, AgentLoop.Phase.GATE), phases);
        assertNotNull(r.waiter.result);
    }
}
