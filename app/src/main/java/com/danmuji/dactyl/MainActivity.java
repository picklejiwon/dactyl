package com.danmuji.dactyl;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Bundle;
import android.provider.Settings;
import android.speech.RecognizerIntent;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.ArrayAdapter;
import android.widget.AutoCompleteTextView;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import com.danmuji.dactyl.agent.AgentLoop;
import com.danmuji.dactyl.agent.RunRequest;
import com.danmuji.dactyl.agent.RunResult;
import com.danmuji.dactyl.model.GeminiClient;
import com.danmuji.dactyl.model.ModelClient;
import com.danmuji.dactyl.model.ModelException;
import com.danmuji.dactyl.model.ModelRequest;
import com.danmuji.dactyl.model.OpenAiClient;
import com.danmuji.dactyl.service.DactylAccessibilityService;
import com.danmuji.dactyl.store.AppSettings;
import com.danmuji.dactyl.store.KeyVault;
import com.danmuji.dactyl.store.RunStore;
import com.danmuji.dactyl.update.UpdateFlow;
import com.danmuji.dactyl.update.UpdateInfo;
import com.danmuji.dactyl.util.RunFormat;

import java.util.ArrayList;
import java.util.List;

/**
 * 닥틸 메인 화면 — 시안(deliverables/mockup_phone_use_app.png) 왼쪽 화면.
 *
 * <p>① 권한 배지(접근성·오버레이) ② AI 모델 & API 키(BYOK) ③ 명령 입력(텍스트·음성·실행)
 * ④ 자주 쓰는 명령 프리셋 4개(편집 가능) ⑤ 최근 실행 로그 ⑥ 설정/업데이트(확인 토글·인앱 업데이트·은행 앱 안내)
 * ⑦ 하단 탭(홈·프리셋·기록·설정 — 해당 섹션으로 이동)</p>
 */
public class MainActivity extends Activity implements RunBus.Listener {

    private static final int REQ_SPEECH = 501;

    private AppSettings settings;
    private KeyVault keyVault;
    private RunStore runStore;
    private UpdateFlow updateFlow;

    // views
    private ScrollView scrollRoot;
    private TextView badgeAccessibility;
    private TextView badgeOverlay;
    private TextView providerGemini;
    private TextView providerOpenai;
    private AutoCompleteTextView editModel;
    private EditText editApiKey;
    private TextView txtKeyStatus;
    private EditText editCommand;
    private TextView btnRun;
    private TextView txtRunStatus;
    private TextView btnEditPresets;
    private TextView btnToggleLogs;
    private final TextView[] presetChips = new TextView[4];
    private final EditText[] presetEdits = new EditText[4];
    private LinearLayout presetsEditor;
    private LinearLayout logsContainer;
    private Switch switchDelete;
    private Switch switchSend;
    private Switch switchChange;
    private EditText editVersionUrl;
    private TextView btnCheckUpdate;
    private TextView txtUpdateStatus;
    private TextView txtVersion;
    private View cardCommand;
    private View sectionPresets;
    private View sectionLogs;
    private View sectionSettings;
    private final TextView[] tabs = new TextView[4];

    // state
    private String provider = AppSettings.PROVIDER_GEMINI;
    private boolean editingPresets;
    private boolean logsExpanded;
    private boolean running;
    private boolean testingKey;

    // ---------------------------------------------------------------- 생명주기

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        settings = new AppSettings(this);
        keyVault = KeyVault.create(this);
        runStore = new RunStore(this);
        updateFlow = new UpdateFlow(this, updateListener);

        bindViews();
        setupBadges();
        setupModelSection();
        setupCommandSection();
        setupPresetSection();
        setupLogsSection();
        setupSettingsSection();
        setupTabs();

        provider = settings.getProvider();
        applyProviderUi();
        refreshKeyStatus();
        refreshPresets();
        refreshLogs();
        txtVersion.setText("닥틸 v" + BuildConfig.VERSION_NAME + " (" + BuildConfig.VERSION_CODE + ") · " + getPackageName());
    }

    @Override
    protected void onStart() {
        super.onStart();
        RunBus.setListener(this);
    }

    @Override
    protected void onResume() {
        super.onResume();
        refreshBadges();
        refreshKeyStatus();
        // 화면이 백그라운드에 있는 동안 끝난 실행이 있을 수 있어 로그를 다시 읽는다.
        refreshLogs();
        if (updateFlow != null) updateFlow.onResume();
        DactylAccessibilityService svc = DactylAccessibilityService.getInstance();
        if (svc != null && svc.isRunning()) {
            setRunningUi(true, 0, "실행 중…");
        } else {
            setRunningUi(false, 0, null);
        }
    }

    @Override
    protected void onPause() {
        super.onPause();
        // 입력 중이던 모델명·버전 URL도 화면을 벗어날 때 저장해 둔다.
        if (settings != null && editModel != null) {
            String model = editModel.getText().toString().trim();
            if (!model.isEmpty()) settings.setModel(provider, model);
        }
        if (settings != null && editVersionUrl != null) {
            settings.setVersionUrl(editVersionUrl.getText().toString());
        }
    }

    @Override
    protected void onStop() {
        RunBus.setListener(null);
        super.onStop();
    }

    @Override
    protected void onDestroy() {
        if (runStore != null) runStore.close();
        super.onDestroy();
    }

    @Override
    public void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ_SPEECH && resultCode == RESULT_OK && data != null) {
            ArrayList<String> results = data.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS);
            if (results != null && !results.isEmpty()) {
                String text = results.get(0);
                if (text != null && !text.trim().isEmpty()) {
                    editCommand.setText(text.trim());
                    editCommand.setSelection(editCommand.getText().length());
                }
            }
        }
    }

    @Override
    public boolean onKeyDown(int keyCode, KeyEvent event) {
        if (keyCode == KeyEvent.KEYCODE_BACK && editingPresets) {
            setPresetEditorVisible(false);
            return true;
        }
        return super.onKeyDown(keyCode, event);
    }

    // ---------------------------------------------------------------- 뷰 연결

    private void bindViews() {
        scrollRoot = findViewById(R.id.scroll_root);
        badgeAccessibility = findViewById(R.id.badge_accessibility);
        badgeOverlay = findViewById(R.id.badge_overlay);
        providerGemini = findViewById(R.id.provider_gemini);
        providerOpenai = findViewById(R.id.provider_openai);
        editModel = findViewById(R.id.edit_model);
        editApiKey = findViewById(R.id.edit_api_key);
        txtKeyStatus = findViewById(R.id.txt_key_status);
        editCommand = findViewById(R.id.edit_command);
        btnRun = findViewById(R.id.btn_run);
        txtRunStatus = findViewById(R.id.txt_run_status);
        btnEditPresets = findViewById(R.id.btn_edit_presets);
        btnToggleLogs = findViewById(R.id.btn_toggle_logs);
        presetChips[0] = findViewById(R.id.preset_0);
        presetChips[1] = findViewById(R.id.preset_1);
        presetChips[2] = findViewById(R.id.preset_2);
        presetChips[3] = findViewById(R.id.preset_3);
        presetEdits[0] = findViewById(R.id.preset_edit_0);
        presetEdits[1] = findViewById(R.id.preset_edit_1);
        presetEdits[2] = findViewById(R.id.preset_edit_2);
        presetEdits[3] = findViewById(R.id.preset_edit_3);
        presetsEditor = findViewById(R.id.presets_editor);
        logsContainer = findViewById(R.id.logs_container);
        switchDelete = findViewById(R.id.switch_confirm_delete);
        switchSend = findViewById(R.id.switch_confirm_send);
        switchChange = findViewById(R.id.switch_confirm_change);
        editVersionUrl = findViewById(R.id.edit_version_url);
        btnCheckUpdate = findViewById(R.id.btn_check_update);
        txtUpdateStatus = findViewById(R.id.txt_update_status);
        txtVersion = findViewById(R.id.txt_version);
        cardCommand = findViewById(R.id.card_command);
        sectionPresets = findViewById(R.id.section_presets);
        sectionLogs = findViewById(R.id.section_logs);
        sectionSettings = findViewById(R.id.section_settings);
        tabs[0] = findViewById(R.id.tab_home);
        tabs[1] = findViewById(R.id.tab_presets);
        tabs[2] = findViewById(R.id.tab_logs);
        tabs[3] = findViewById(R.id.tab_settings);
    }

    // ---------------------------------------------------------------- ① 권한 배지

    private void setupBadges() {
        View.OnClickListener openGuide = new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showAccessibilityGuideDialog();
            }
        };
        badgeAccessibility.setOnClickListener(openGuide);
        badgeOverlay.setOnClickListener(openGuide);
    }

    private void refreshBadges() {
        boolean connected = DactylAccessibilityService.getInstance() != null;
        boolean enabled = isAccessibilityServiceEnabled(this);
        if (connected) {
            setBadge(badgeAccessibility, getString(R.string.badge_accessibility_on), 0);
            setBadge(badgeOverlay, getString(R.string.badge_overlay_on), 0);
        } else if (enabled) {
            setBadge(badgeAccessibility, getString(R.string.badge_accessibility_connecting), 1);
            setBadge(badgeOverlay, getString(R.string.badge_overlay_connecting), 1);
        } else {
            setBadge(badgeAccessibility, getString(R.string.badge_accessibility_off), 2);
            setBadge(badgeOverlay, getString(R.string.badge_overlay_off), 2);
        }
    }

    /** kind: 0 = 초록(켜짐), 1 = 노랑(연결 중), 2 = 회색(꺼짐) */
    private void setBadge(TextView view, String text, int kind) {
        view.setText(text);
        if (kind == 0) {
            view.setBackgroundResource(R.drawable.bg_pill_green);
            view.setTextColor(getColor(R.color.green));
        } else if (kind == 1) {
            view.setBackgroundResource(R.drawable.bg_pill_amber);
            view.setTextColor(getColor(R.color.amber));
        } else {
            view.setBackgroundResource(R.drawable.bg_pill_gray);
            view.setTextColor(getColor(R.color.text_quiet));
        }
    }

    /** 설정의 '사용 가능한 접근성 서비스' 목록에 닥틸 서비스가 들어 있는지. */
    static boolean isAccessibilityServiceEnabled(Context context) {
        String enabled = Settings.Secure.getString(context.getContentResolver(),
                Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
        if (enabled == null || enabled.isEmpty()) return false;
        String targetPkg = context.getPackageName();
        String targetClass = DactylAccessibilityService.class.getName();
        for (String entry : enabled.split(":")) {
            ComponentName cn = ComponentName.unflattenFromString(entry.trim());
            if (cn != null && targetPkg.equals(cn.getPackageName()) && targetClass.equals(cn.getClassName())) {
                return true;
            }
        }
        return false;
    }

    private void showAccessibilityGuideDialog() {
        new AlertDialog.Builder(this)
                .setTitle(R.string.guide_dialog_title)
                .setMessage(R.string.guide_dialog_message)
                .setPositiveButton(R.string.guide_open_accessibility, (dialog, which) -> openAccessibilitySettings())
                .setNeutralButton(R.string.guide_open_app_info, (dialog, which) -> openAppDetailsSettings())
                .setNegativeButton(R.string.update_close, null)
                .show();
    }

    private void openAccessibilitySettings() {
        try {
            startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS));
        } catch (Exception e) {
            toast("접근성 설정 화면을 열지 못했어요. 설정 → 접근성에서 직접 찾아 주세요.");
        }
    }

    private void openAppDetailsSettings() {
        try {
            Intent intent = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.parse("package:" + getPackageName()));
            startActivity(intent);
        } catch (Exception e) {
            toast("앱 정보 화면을 열지 못했어요. 설정 → 앱 → 닥틸에서 직접 찾아 주세요.");
        }
    }

    // ---------------------------------------------------------------- ② 모델 · API 키

    private void setupModelSection() {
        providerGemini.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                switchProvider(AppSettings.PROVIDER_GEMINI);
            }
        });
        providerOpenai.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                switchProvider(AppSettings.PROVIDER_OPENAI);
            }
        });
        editModel.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                editModel.showDropDown();
            }
        });
        editModel.setOnFocusChangeListener((v, hasFocus) -> {
            if (hasFocus && editModel.getText().length() == 0) editModel.showDropDown();
        });
        editApiKey.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId == EditorInfo.IME_ACTION_DONE || actionId == EditorInfo.IME_ACTION_GO) {
                saveApiKey();
                return true;
            }
            return false;
        });
        findViewById(R.id.btn_save_key).setOnClickListener(v -> saveApiKey());
        findViewById(R.id.btn_test_key).setOnClickListener(v -> testApiKey());
        findViewById(R.id.btn_clear_key).setOnClickListener(v -> clearApiKey());
    }

    private void switchProvider(String newProvider) {
        if (running) {
            toast("실행 중에는 모델을 바꿀 수 없어요");
            return;
        }
        if (!newProvider.equals(provider)) {
            settings.setModel(provider, editModel.getText().toString());
            provider = newProvider;
            settings.setProvider(provider);
            applyProviderUi();
            refreshKeyStatus();
        }
    }

    private void applyProviderUi() {
        boolean gemini = AppSettings.PROVIDER_GEMINI.equals(provider);
        providerGemini.setBackgroundResource(gemini ? R.drawable.bg_btn_provider_on : R.drawable.bg_btn_outline);
        providerGemini.setTextColor(getColor(gemini ? R.color.white : R.color.text_quiet));
        providerGemini.setTypeface(gemini ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
        providerOpenai.setBackgroundResource(gemini ? R.drawable.bg_btn_outline : R.drawable.bg_btn_provider_on);
        providerOpenai.setTextColor(getColor(gemini ? R.color.text_quiet : R.color.white));
        providerOpenai.setTypeface(gemini ? Typeface.DEFAULT : Typeface.DEFAULT_BOLD);

        ArrayAdapter<String> adapter = new ArrayAdapter<>(this,
                android.R.layout.simple_dropdown_item_1line, AppSettings.modelSuggestions(provider));
        editModel.setAdapter(adapter);
        editModel.setText(settings.getModel(provider), false);
        editModel.setSelection(editModel.getText().length());
        editApiKey.setText("");
    }

    private void refreshKeyStatus() {
        String key = keyVault.load(KeyVault.keyNameFor(provider));
        if (key == null) {
            txtKeyStatus.setText("저장된 API 키 없음 · 키를 붙여넣고 [저장]");
        } else {
            txtKeyStatus.setText("저장됨: " + KeyVault.mask(key) + " · 기기 암호화 저장");
        }
    }

    private void saveApiKey() {
        String raw = editApiKey.getText().toString().trim();
        if (raw.isEmpty()) {
            toast("API 키를 입력해 주세요");
            editApiKey.requestFocus();
            return;
        }
        if (raw.length() < 10 || raw.contains(" ")) {
            toast("API 키 형식이 올바르지 않아요");
            return;
        }
        boolean ok = keyVault.save(KeyVault.keyNameFor(provider), raw);
        if (ok) {
            editApiKey.setText("");
            refreshKeyStatus();
            hideKeyboard(editApiKey);
            toast("API 키를 암호화해서 저장했어요");
        } else {
            toast("API 키를 저장하지 못했어요. 다시 시도해 주세요");
        }
    }

    private void clearApiKey() {
        final String name = KeyVault.keyNameFor(provider);
        if (!keyVault.has(name)) {
            toast("저장된 API 키가 없어요");
            return;
        }
        new AlertDialog.Builder(this)
                .setTitle("API 키 지우기")
                .setMessage("저장된 " + AppSettings.providerLabel(provider) + " API 키를 지울까요?")
                .setPositiveButton("지우기", (dialog, which) -> {
                    keyVault.remove(name);
                    refreshKeyStatus();
                    toast("API 키를 지웠어요");
                })
                .setNegativeButton(R.string.update_install_cancel, null)
                .show();
    }

    private void testApiKey() {
        if (testingKey) return;
        String typed = editApiKey.getText().toString().trim();
        final String key = !typed.isEmpty() ? typed : keyVault.load(KeyVault.keyNameFor(provider));
        if (key == null) {
            toast("API 키를 먼저 입력하거나 저장해 주세요");
            return;
        }
        if (!typed.isEmpty() && typed.length() >= 10 && !typed.contains(" ")) {
            if (keyVault.save(KeyVault.keyNameFor(provider), typed)) {
                editApiKey.setText("");
                refreshKeyStatus();
            }
        }
        String typedModel = editModel.getText().toString().trim();
        final String modelName = typedModel.isEmpty() ? AppSettings.defaultModel(provider) : typedModel;
        settings.setModel(provider, modelName);
        final String fProvider = provider;
        final String fKey = key;
        testingKey = true;
        txtKeyStatus.setText("키 검증 중…");
        new Thread(() -> {
            String error = null;
            String reply = null;
            try {
                ModelClient client = AppSettings.PROVIDER_OPENAI.equals(fProvider)
                        ? new OpenAiClient() : new GeminiClient();
                ModelRequest req = new ModelRequest(fProvider, modelName, fKey,
                        "You are a connection test. Reply with the JSON object {\"ok\":true} only.",
                        "ping", null, 0, 0);
                reply = client.complete(req);
            } catch (ModelException e) {
                error = e.getMessage();
            } catch (RuntimeException e) {
                error = "오류: " + e.getMessage();
            }
            final String fError = error;
            final String fReply = reply;
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) return;
                testingKey = false;
                refreshKeyStatus();
                if (fError != null) {
                    toastLong("키 검증 실패: " + fError);
                } else if (fReply == null || fReply.trim().isEmpty()) {
                    toastLong("모델이 빈 응답을 보냈어요. 모델명을 확인해 주세요.");
                } else {
                    toastLong("키가 정상 동작해요 (" + AppSettings.providerLabel(fProvider) + " · " + modelName + ")");
                }
            });
        }, "dactyl-key-test").start();
    }

    // ---------------------------------------------------------------- ③ 명령 입력

    private void setupCommandSection() {
        findViewById(R.id.btn_mic).setOnClickListener(v -> startVoiceInput());
        btnRun.setOnClickListener(v -> onRunClicked());
        editCommand.setOnEditorActionListener((v, actionId, event) -> {
            hideKeyboard(editCommand);
            return true;
        });
    }

    private void startVoiceInput() {
        if (running) {
            toast("실행 중에는 새 명령을 받을 수 없어요");
            return;
        }
        Intent intent = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
        intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
        intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE, "ko-KR");
        intent.putExtra(RecognizerIntent.EXTRA_PROMPT, "닥틸에게 할 명령을 말하세요");
        try {
            startActivityForResult(intent, REQ_SPEECH);
        } catch (ActivityNotFoundException e) {
            toast("이 기기에는 음성 인식 앱이 없어요. 직접 입력해 주세요.");
        } catch (Exception e) {
            toast("음성 입력을 열지 못했어요. 직접 입력해 주세요.");
        }
    }

    private void onRunClicked() {
        if (running) {
            toast("지금 작업이 실행 중이에요. 상단 알약의 [■ 중지]로 멈출 수 있어요.");
            return;
        }
        String command = editCommand.getText().toString().trim();
        if (command.isEmpty()) {
            toast("실행할 명령을 입력해 주세요");
            editCommand.requestFocus();
            return;
        }
        String modelName = editModel.getText().toString().trim();
        if (modelName.isEmpty()) {
            modelName = AppSettings.defaultModel(provider);
            editModel.setText(modelName, false);
        }
        settings.setModel(provider, modelName);
        settings.setProvider(provider);

        String key = keyVault.load(KeyVault.keyNameFor(provider));
        if (key == null) {
            toast(AppSettings.providerLabel(provider) + " API 키를 먼저 저장해 주세요");
            editApiKey.requestFocus();
            return;
        }
        DactylAccessibilityService svc = DactylAccessibilityService.getInstance();
        if (svc == null) {
            showAccessibilityGuideDialog();
            return;
        }
        if (svc.isRunning()) {
            toast("지금 작업이 실행 중이에요");
            return;
        }
        hideKeyboard(editCommand);
        RunRequest req = new RunRequest(command, provider, modelName, key,
                AppSettings.providerLabel(provider) + " · " + modelName,
                settings.isConfirmDelete(), settings.isConfirmSend(), settings.isConfirmChange());
        if (svc.startRun(req)) {
            setRunningUi(true, 0, "명령을 준비하는 중…");
        } else {
            toast("실행을 시작하지 못했어요. 접근성 서비스를 다시 켜 주세요.");
        }
    }

    private void setRunningUi(boolean isRunning, int step, String note) {
        running = isRunning;
        btnRun.setEnabled(!isRunning);
        btnRun.setClickable(!isRunning);
        btnRun.setText(isRunning ? "실행 중… (상단 알약 ■ 중지)" : "명령 실행");
        if (isRunning) {
            String text = step <= 0
                    ? (note == null || note.isEmpty() ? "실행 중…" : note)
                    : "● 진행 중 · " + step + "/" + AgentLoop.MAX_STEPS + "단계"
                    + (note == null || note.isEmpty() ? "" : " · " + note);
            txtRunStatus.setText(text);
        } else if (note != null && !note.isEmpty()) {
            txtRunStatus.setText(note);
        } else {
            txtRunStatus.setText("마이크를 누르고 말하거나, 입력창에 직접 적어요");
        }
    }

    // ---------------------------------------------------------------- RunBus.Listener

    @Override
    public void onProgress(int step, int maxSteps, String phase, String note) {
        setRunningUi(true, step, note);
    }

    @Override
    public void onFinished(RunResult result) {
        String summary = RunFormat.statusLabel(result.statusKey()) + " · " + result.steps + "단계 · "
                + RunFormat.durationText(result.durationMs)
                + (result.detail == null || result.detail.isEmpty() ? "" : " · " + result.detail);
        setRunningUi(false, 0, summary);
        refreshLogs();
    }

    @Override
    public void onServiceChanged(boolean connected) {
        refreshBadges();
        if (!connected && running && DactylAccessibilityService.getInstance() == null) {
            setRunningUi(false, 0, "접근성 서비스가 꺼졌어요");
        }
    }

    // ---------------------------------------------------------------- ④ 프리셋

    private void setupPresetSection() {
        for (int i = 0; i < 4; i++) {
            final int index = i;
            presetChips[i].setOnClickListener(v -> usePreset(index));
        }
        btnEditPresets.setOnClickListener(v -> {
            if (editingPresets) {
                setPresetEditorVisible(false);
            } else {
                for (int i = 0; i < 4; i++) {
                    presetEdits[i].setText(settings.getPreset(i));
                }
                setPresetEditorVisible(true);
            }
        });
        findViewById(R.id.btn_save_presets).setOnClickListener(v -> {
            for (int i = 0; i < 4; i++) {
                settings.setPreset(i, presetEdits[i].getText().toString());
            }
            refreshPresets();
            setPresetEditorVisible(false);
            toast("프리셋을 저장했어요");
        });
    }

    private void refreshPresets() {
        for (int i = 0; i < 4; i++) {
            presetChips[i].setText(settings.getPreset(i));
        }
    }

    private void usePreset(int index) {
        if (running) {
            toast("실행 중에는 프리셋을 넣을 수 없어요");
            return;
        }
        String preset = settings.getPreset(index);
        editCommand.setText(preset);
        editCommand.setSelection(editCommand.getText().length());
        scrollToSection(cardCommand, 0);
        toast("명령 입력창에 넣었어요. [명령 실행]을 눌러 주세요.");
    }

    private void setPresetEditorVisible(boolean visible) {
        editingPresets = visible;
        presetsEditor.setVisibility(visible ? View.VISIBLE : View.GONE);
        btnEditPresets.setText(visible ? "닫기" : "편집");
    }

    // ---------------------------------------------------------------- ⑤ 최근 실행 로그

    private void setupLogsSection() {
        btnToggleLogs.setOnClickListener(v -> {
            logsExpanded = !logsExpanded;
            refreshLogs();
        });
    }

    private void refreshLogs() {
        logsContainer.removeAllViews();
        List<RunStore.RunRecord> list = runStore.recent(logsExpanded ? 20 : 3);
        if (list.isEmpty()) {
            TextView empty = new TextView(this);
            empty.setText("아직 실행 기록이 없어요");
            empty.setTextColor(getColor(R.color.text_faint));
            empty.setTextSize(12);
            empty.setGravity(Gravity.CENTER);
            empty.setPadding(0, dp(18), 0, dp(18));
            logsContainer.addView(empty);
            btnToggleLogs.setVisibility(View.GONE);
            return;
        }
        btnToggleLogs.setVisibility(View.VISIBLE);
        btnToggleLogs.setText(logsExpanded ? "접기" : "모두 보기");
        LayoutInflater inflater = LayoutInflater.from(this);
        for (int i = 0; i < list.size(); i++) {
            RunStore.RunRecord r = list.get(i);
            View row = inflater.inflate(R.layout.item_run, logsContainer, false);
            ((TextView) row.findViewById(R.id.run_command)).setText(r.command);
            String kind = RunFormat.statusColorKind(r.statusKey);
            TextView meta = row.findViewById(R.id.run_meta);
            meta.setText(RunFormat.metaLine(r.statusKey, r.steps, r.durationMs, r.model));
            meta.setTextColor(getColor("green".equals(kind) ? R.color.green
                    : ("red".equals(kind) ? R.color.red : R.color.amber)));
            TextView detail = row.findViewById(R.id.run_detail);
            if (r.detail == null || r.detail.isEmpty()) {
                detail.setVisibility(View.GONE);
            } else {
                detail.setText(r.detail);
            }
            ((TextView) row.findViewById(R.id.run_time)).setText(RunFormat.timeText(r.createdAt));
            View dot = row.findViewById(R.id.run_dot);
            dot.setBackgroundResource("red".equals(kind) ? R.drawable.bg_dot_red
                    : ("green".equals(kind) ? R.drawable.bg_dot_green : R.drawable.bg_dot_amber));
            logsContainer.addView(row);
            if (i < list.size() - 1) {
                View divider = new View(this);
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, dp(1));
                divider.setLayoutParams(lp);
                divider.setBackgroundColor(getColor(R.color.stroke));
                logsContainer.addView(divider);
            }
        }
    }

    // ---------------------------------------------------------------- ⑥ 설정 · 업데이트

    private void setupSettingsSection() {
        switchDelete.setChecked(settings.isConfirmDelete());
        switchSend.setChecked(settings.isConfirmSend());
        switchChange.setChecked(settings.isConfirmChange());
        switchDelete.setOnCheckedChangeListener((buttonView, isChecked) -> settings.setConfirmDelete(isChecked));
        switchSend.setOnCheckedChangeListener((buttonView, isChecked) -> settings.setConfirmSend(isChecked));
        switchChange.setOnCheckedChangeListener((buttonView, isChecked) -> settings.setConfirmChange(isChecked));

        editVersionUrl.setText(settings.getVersionUrl());
        btnCheckUpdate.setOnClickListener(v -> onCheckUpdateClicked());
        findViewById(R.id.btn_open_accessibility_settings).setOnClickListener(v -> openAccessibilitySettings());
        findViewById(R.id.btn_clear_runs).setOnClickListener(v -> confirmClearRuns());
    }

    private void confirmClearRuns() {
        new AlertDialog.Builder(this)
                .setTitle("기록 지우기")
                .setMessage("기기에 저장된 최근 실행 로그를 모두 지울까요?")
                .setPositiveButton("지우기", (dialog, which) -> {
                    runStore.clear();
                    refreshLogs();
                    toast("기록을 지웠어요");
                })
                .setNegativeButton(R.string.update_install_cancel, null)
                .show();
    }

    private void onCheckUpdateClicked() {
        if (updateFlow.isChecking() || updateFlow.isDownloading()) return;
        String url = editVersionUrl.getText().toString().trim();
        if (url.isEmpty()) {
            toast("버전 JSON URL을 입력해 주세요");
            editVersionUrl.requestFocus();
            return;
        }
        if (!UpdateInfo.isValidVersionUrl(url)) {
            toast("https:// 로 시작하는 올바른 주소를 입력해 주세요");
            editVersionUrl.requestFocus();
            return;
        }
        settings.setVersionUrl(url);
        hideKeyboard(editVersionUrl);
        txtUpdateStatus.setText("업데이트 확인 중…");
        updateFlow.checkForUpdate(url);
    }

    private final UpdateFlow.Listener updateListener = new UpdateFlow.Listener() {
        @Override
        public void onCheckingChanged(boolean checking) {
            btnCheckUpdate.setEnabled(!checking);
            btnCheckUpdate.setClickable(!checking);
            btnCheckUpdate.setText(checking ? "확인 중…" : "업데이트 확인");
        }

        @Override
        public void onStatus(String message) {
            txtUpdateStatus.setText(message);
        }

        @Override
        public void onUpdateAvailable(UpdateInfo info) {
            txtUpdateStatus.setText("새 버전 v" + info.versionName + " (" + info.versionCode + ")이 있어요");
            StringBuilder msg = new StringBuilder();
            msg.append("지금 버전: v").append(BuildConfig.VERSION_NAME).append(" (").append(BuildConfig.VERSION_CODE).append(")\n");
            msg.append("새 버전: v").append(info.versionName).append(" (").append(info.versionCode).append(")\n");
            if (!info.notes.isEmpty()) msg.append("\n").append(info.notes).append("\n");
            msg.append("\n[다운로드 및 설치]를 누르면 브라우저 대신 앱 안에서 새 APK를 내려받아 설치 화면을 띄워요. 기존 앱 위에 그대로 설치하면 돼요. 처음 한 번은 '이 출처 허용'이 필요할 수 있어요.");
            new AlertDialog.Builder(MainActivity.this)
                    .setTitle("새 버전이 있어요")
                    .setMessage(msg.toString())
                    .setPositiveButton("다운로드 및 설치", (dialog, which) -> updateFlow.startDownload(info))
                    .setNegativeButton(R.string.update_close, null)
                    .show();
        }

        @Override
        public void onDownloadStarted(UpdateInfo info) {
            txtUpdateStatus.setText("내려받기 준비 중…");
            btnCheckUpdate.setEnabled(false);
            btnCheckUpdate.setClickable(false);
        }

        @Override
        public void onDownloadProgress(UpdateInfo info, String progressText) {
            txtUpdateStatus.setText(progressText);
        }

        @Override
        public void onDownloadFinished(UpdateInfo info) {
            btnCheckUpdate.setEnabled(true);
            btnCheckUpdate.setClickable(true);
            btnCheckUpdate.setText("업데이트 확인");
        }

        @Override
        public void onUpdateFailed(String message) {
            txtUpdateStatus.setText(message);
            btnCheckUpdate.setEnabled(true);
            btnCheckUpdate.setClickable(true);
            btnCheckUpdate.setText("업데이트 확인");
            new AlertDialog.Builder(MainActivity.this)
                    .setTitle("업데이트를 확인하지 못했어요")
                    .setMessage(message)
                    .setPositiveButton(R.string.update_close, null)
                    .show();
        }

        @Override
        public void onInstallPermissionRequired(UpdateInfo info) {
            txtUpdateStatus.setText("설치 권한('이 출처 허용')이 필요해요");
            new AlertDialog.Builder(MainActivity.this)
                    .setTitle("설치 권한이 필요해요")
                    .setMessage("최초 1회 '출처를 알 수 없는 앱 설치'를 허용하면 바로 설치 화면이 떠요.\n\n[설정 열기]를 눌러 '이 출처의 앱 설치'를 허용해 주세요. 설정에서 돌아오면 설치 화면이 자동으로 열려요.")
                    .setPositiveButton("설정 열기", (dialog, which) -> updateFlow.openInstallPermissionSettings())
                    .setNegativeButton(R.string.update_install_cancel, (dialog, which) -> updateFlow.cancelPendingInstall())
                    .show();
        }

        @Override
        public void onInstallPermissionStillOff() {
            txtUpdateStatus.setText("이 출처 허용이 아직 꺼져 있어요. 허용하신 뒤 앱으로 돌아오면 설치 화면이 자동으로 열려요.");
        }
    };

    // ---------------------------------------------------------------- ⑦ 하단 탭

    private void setupTabs() {
        for (int i = 0; i < tabs.length; i++) {
            final int index = i;
            tabs[i].setOnClickListener(v -> selectTab(index));
        }
    }

    private void selectTab(int index) {
        for (int i = 0; i < tabs.length; i++) {
            boolean selected = i == index;
            tabs[i].setTextColor(getColor(selected ? R.color.brand : R.color.text_quiet));
            tabs[i].setTypeface(selected ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
        }
        if (index == 0) {
            scrollToSection(null, 0);
        } else if (index == 1) {
            scrollToSection(sectionPresets, 8);
        } else if (index == 2) {
            scrollToSection(sectionLogs, 8);
        } else {
            scrollToSection(sectionSettings, 8);
        }
    }

    private void scrollToSection(final View target, final int topDp) {
        scrollRoot.post(new Runnable() {
            @Override
            public void run() {
                if (target == null) {
                    scrollRoot.smoothScrollTo(0, 0);
                } else {
                    scrollRoot.smoothScrollTo(0, Math.max(0, target.getTop() - dp(topDp)));
                }
            }
        });
    }

    // ---------------------------------------------------------------- 도우미

    private int dp(int value) {
        return (int) (value * getResources().getDisplayMetrics().density + 0.5f);
    }

    private void hideKeyboard(View view) {
        if (view == null) return;
        InputMethodManager imm = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
        if (imm != null) imm.hideSoftInputFromWindow(view.getWindowToken(), 0);
    }

    private void toast(String message) {
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show();
    }

    private void toastLong(String message) {
        Toast.makeText(this, message, Toast.LENGTH_LONG).show();
    }
}
