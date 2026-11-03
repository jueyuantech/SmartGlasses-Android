package com.jueyuantech.glasses.scene.transcribe;

import android.Manifest;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.view.WindowManager;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import androidx.recyclerview.widget.SimpleItemAnimator;

import com.jueyuantech.glasses.R;
import com.jueyuantech.glasses.adapter.ChatAdapter;
import com.jueyuantech.glasses.bean.ChatMessageBean;
import com.jueyuantech.glasses.common.Constants;
import com.jueyuantech.glasses.common.UserPromptHelper;
import com.jueyuantech.glasses.device.DeviceManager;
import com.jueyuantech.glasses.scene.RemoteViewCoordinator;
import com.jueyuantech.glasses.scene.speech.config.ProcessorRuntimeConfig;
import com.jueyuantech.glasses.scene.speech.config.SpeechConfigFacade;
import com.jueyuantech.glasses.scene.speech.config.catalog.CapabilityRegistry;
import com.jueyuantech.glasses.scene.speech.config.catalog.LanguageInfo;
import com.jueyuantech.glasses.scene.speech.config.store.SpeechSelectionStore;
import com.jueyuantech.glasses.scene.sttcore.SttSceneController;
import com.jueyuantech.glasses.scene.sttcore.SttSceneFeatures;
import com.jueyuantech.glasses.scene.sttcore.SttSceneMessage;
import com.jueyuantech.glasses.scene.sttcore.SttSceneSnapshot;
import com.jueyuantech.glasses.scene.sttcore.SttSceneStore;
import com.jueyuantech.glasses.scene.sttcore.SttSceneUpdate;
import com.jueyuantech.glasses.scene.sttcore.SttSceneValues;
import com.jueyuantech.glasses.scene.speech.config.ui.SpeechLanguageConfigFragment;
import com.jueyuantech.glasses.scene.sttcore.SttSettingsFragment;
import com.jueyuantech.glasses.util.AccumulatedDurationTracker;
import com.jueyuantech.glasses.util.DurationFormatter;
import com.jueyuantech.glasses.util.ToastUtil;
import com.jueyuantech.venussdk.VNConstant;
import com.jueyuantech.venussdk.VNTwin;
import com.jueyuantech.venussdk.cb.VNCommonCallBack;

import java.util.ArrayList;
import java.util.List;

public class TranscribeActivity extends AppCompatActivity implements View.OnClickListener {
    private static final int PERMISSION_REQUEST_CODE_STT = 301;
    private static final int ACTION_PENDING_NONE = 0;
    private static final int ACTION_PENDING_START = 1;
    private static final int ACTION_PENDING_STOP = 2;

    private ImageView backIv;
    private ImageView viewListIv;
    private ImageView settingsIv;
    private TextView titleTv;
    private TextView currentLanguageTv;
    private View currentConfigRow;
    private View funcSwitchRow;
    private View languageSelectRow;
    private TextView toggleBtn;
    private TextView stopBtn;
    private TextView durationTv;
    private RecyclerView chatRcv;
    private LinearLayoutManager chatLayoutManager;

    private final List<ChatMessageBean> messageBeans = new ArrayList<>();
    private ChatAdapter chatAdapter;
    private String sceneMode = SttSceneValues.MODE_DEFAULT_TRANSCRIBE;
    private int actionPendingState = ACTION_PENDING_NONE;

    private final Handler durationTickHandler = new Handler(Looper.getMainLooper());
    private static final long DURATION_TICK_MS = 1000L;
    private static final long DURATION_HIDE_AFTER_STOP_MS = 3000L;

    private final Runnable durationTickRunnable = new Runnable() {
        @Override
        public void run() {
            if (durationTv != null) {
                durationTv.setText(DurationFormatter.formatAuto(SttSceneStore.getInstance().getElapsedMs()));
            }
            durationTickHandler.postDelayed(this, DURATION_TICK_MS);
        }
    };

    private final Runnable hideDurationRunnable = new Runnable() {
        @Override
        public void run() {
            if (durationTv != null) {
                durationTv.setVisibility(View.GONE);
            }
        }
    };

    private final SttSceneStore.UpdateListener sceneUpdateListener = new SttSceneStore.UpdateListener() {
        @Override
        public void onSceneUpdate(@NonNull SttSceneUpdate update) {
            runOnUiThread(() -> handleSceneUpdate(update));
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_translate);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            getWindow().addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS);
            getWindow().clearFlags(WindowManager.LayoutParams.FLAG_TRANSLUCENT_STATUS);
            getWindow().setStatusBarColor(getColor(R.color.bg_main_gradient_start));
        }
        initSceneMode();
        backIv = findViewById(R.id.iv_back);
        backIv.setOnClickListener(this);
        viewListIv = findViewById(R.id.iv_view_list);
        viewListIv.setOnClickListener(this);
        settingsIv = findViewById(R.id.iv_help);
        settingsIv.setOnClickListener(this);
        titleTv = findViewById(R.id.tv_title);
        currentConfigRow = findViewById(R.id.rl_current_config);
        funcSwitchRow = findViewById(R.id.ll_func_switch);
        if (funcSwitchRow != null) {
            funcSwitchRow.setVisibility(View.GONE);
        }
        languageSelectRow = findViewById(R.id.ll_language_select);
        languageSelectRow.setOnClickListener(this);
        currentLanguageTv = findViewById(R.id.tv_current_language);
        alignLanguageTagToCenter();
        chatAdapter = new ChatAdapter(this, messageBeans);
        chatAdapter.setHasStableIds(true);
        chatRcv = findViewById(R.id.rv_chat);
        if (chatRcv.getItemAnimator() instanceof SimpleItemAnimator) {
            ((SimpleItemAnimator) chatRcv.getItemAnimator()).setSupportsChangeAnimations(false);
        }
        chatLayoutManager = new LinearLayoutManager(this);
        chatRcv.setLayoutManager(chatLayoutManager);
        chatRcv.setAdapter(chatAdapter);
        durationTv = findViewById(R.id.tv_duration);
        toggleBtn = findViewById(R.id.tv_action_toggle);
        toggleBtn.setOnClickListener(this);
        stopBtn = findViewById(R.id.tv_action_stop);
        stopBtn.setOnClickListener(this);
        renderScreen(SttSceneController.getSnapshot());
    }

    private void alignLanguageTagToCenter() {
        if (!(currentConfigRow instanceof LinearLayout) || languageSelectRow == null) {
            return;
        }
        LinearLayout container = (LinearLayout) currentConfigRow;
        container.setGravity(android.view.Gravity.CENTER_HORIZONTAL | android.view.Gravity.CENTER_VERTICAL);
        if (container.getChildCount() >= 3) {
            View spacer = container.getChildAt(1);
            if (spacer != null) {
                spacer.setVisibility(View.GONE);
            }
        }
        LinearLayout.LayoutParams params = (LinearLayout.LayoutParams) languageSelectRow.getLayoutParams();
        params.width = LinearLayout.LayoutParams.WRAP_CONTENT;
        params.weight = 0f;
        languageSelectRow.setLayoutParams(params);
    }

    @Override
    protected void onResume() {
        super.onResume();
        SttSceneStore.getInstance().addUpdateListener(sceneUpdateListener);
    }

    @Override
    protected void onPause() {
        SttSceneStore.getInstance().removeUpdateListener(sceneUpdateListener);
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        durationTickHandler.removeCallbacks(durationTickRunnable);
        durationTickHandler.removeCallbacks(hideDurationRunnable);
        super.onDestroy();
    }

    @Override
    public void onClick(View v) {
        if (v == null) {
            return;
        }
        int id = v.getId();
        if (id == R.id.iv_back) {
            onBackPressed();
        } else if (id == R.id.iv_view_list) {
            toSessionListAct();
        } else if (id == R.id.iv_help) {
            if (isOwnSceneEntered(SttSceneController.getSnapshot())) {
                ToastUtil.toast(this, R.string.tips_stt_running);
                return;
            }
            showSettingsDialog();
        } else if (id == R.id.ll_language_select) {
            if (isOwnSceneEntered(SttSceneController.getSnapshot())) {
                ToastUtil.toast(this, R.string.tips_stt_running);
                return;
            }
            showLanguageConfigDialog();
        } else if (id == R.id.tv_action_toggle) {
            toggleScene();
        } else if (id == R.id.tv_action_stop) {
            stopSceneAndExitRemotePage();
        }
    }

    private void initSceneMode() {
        sceneMode = DeviceManager.getInstance().getBoundDeviceModel() == Constants.DEVICE_MODEL_H6
                ? SttSceneValues.MODE_SINGLE
                : SttSceneValues.MODE_SINGLE;
        if (DeviceManager.getInstance().getBoundDeviceModel() == Constants.DEVICE_MODEL_H6) {
            syncH6CaptureSettings();
        }
    }

    private void renderScreen(@NonNull SttSceneSnapshot snapshot) {
        boolean ownSceneEntered = isOwnSceneEntered(snapshot);
        String snapshotFunc = snapshot.getFunc();
        if (ownSceneEntered && Constants.STT_FUNC_TRANSCRIBE.equals(snapshotFunc)) {
            sceneMode = snapshot.getMode() == null ? sceneMode : snapshot.getMode();
        } else {
            initSceneMode();
        }
        titleTv.setText(R.string.func_stt);
        updateConfigSummary();
        syncDurationUiForSnapshot(snapshot);
        updateActionState(snapshot);
        syncMessagesFromSnapshot(snapshot, true);
    }

    private void syncMessagesFromSnapshot(@NonNull SttSceneSnapshot snapshot, boolean forceScrollToBottom) {
        messageBeans.clear();
        if (!isOwnSceneEntered(snapshot)) {
            chatAdapter.notifyDataSetChanged();
            return;
        }
        for (SttSceneMessage message : snapshot.getMessages()) {
            messageBeans.add(toChatMessage(message));
        }
        chatAdapter.notifyDataSetChanged();
        if (forceScrollToBottom && !messageBeans.isEmpty()) {
            chatRcv.scrollToPosition(messageBeans.size() - 1);
        }
    }

    private void handleSceneUpdate(@NonNull SttSceneUpdate update) {
        switch (update.getType()) {
            case SttSceneUpdate.TYPE_INITIAL:
            case SttSceneUpdate.TYPE_RESET:
                if (update.getSnapshot() != null) {
                    renderScreen(update.getSnapshot());
                }
                break;
            case SttSceneUpdate.TYPE_STATE_CHANGED:
                if (update.getSnapshot() != null) {
                    applySceneStateTransitionForDuration(update.getSnapshot());
                    updateActionState(update.getSnapshot());
                }
                break;
            case SttSceneUpdate.TYPE_MESSAGE_INSERTED:
                applyMessageInsert(update);
                break;
            case SttSceneUpdate.TYPE_MESSAGE_UPDATED:
                applyMessageUpdate(update);
                break;
            default:
                break;
        }
    }

    private void syncDurationUiForSnapshot(@NonNull SttSceneSnapshot snapshot) {
        boolean ownScene = isOwnSceneEntered(snapshot);
        stopDurationTick();
        durationTickHandler.removeCallbacks(hideDurationRunnable);
        if (durationTv == null) {
            return;
        }
        if (!ownScene) {
            durationTv.setVisibility(View.GONE);
            return;
        }
        int state = snapshot.getState();
        if (state == SttSceneSnapshot.STATE_STARTED) {
            refreshDurationTextOnce();
            durationTv.setVisibility(View.VISIBLE);
            scheduleDurationTick();
        } else if (state == SttSceneSnapshot.STATE_PAUSED) {
            refreshDurationTextOnce();
            durationTv.setVisibility(View.VISIBLE);
        } else {
            durationTv.setVisibility(View.GONE);
        }
    }

    private void applySceneStateTransitionForDuration(@NonNull SttSceneSnapshot snapshot) {
        int state = snapshot.getState();
        boolean ownScene = isOwnSceneEntered(snapshot);
        if (!ownScene) {
            stopDurationTick();
            durationTickHandler.removeCallbacks(hideDurationRunnable);
            if (durationTv != null) {
                durationTv.setVisibility(View.GONE);
            }
            return;
        }
        switch (state) {
            case SttSceneSnapshot.STATE_STARTED:
                refreshDurationTextOnce();
                showDurationVisible();
                scheduleDurationTick();
                break;
            case SttSceneSnapshot.STATE_PAUSED:
                stopDurationTick();
                refreshDurationTextOnce();
                break;
            case SttSceneSnapshot.STATE_STOPPED:
                stopDurationTick();
                refreshDurationTextOnce();
                scheduleHideDurationAfterStop();
                break;
            default:
                break;
        }
    }

    private void showDurationVisible() {
        if (durationTv == null) {
            return;
        }
        durationTickHandler.removeCallbacks(hideDurationRunnable);
        durationTv.setVisibility(View.VISIBLE);
    }

    private void stopDurationTick() {
        durationTickHandler.removeCallbacks(durationTickRunnable);
    }

    private void scheduleDurationTick() {
        stopDurationTick();
        durationTickHandler.postDelayed(durationTickRunnable, DURATION_TICK_MS);
    }

    private void refreshDurationTextOnce() {
        if (durationTv == null) {
            return;
        }
        durationTv.setText(DurationFormatter.formatAuto(SttSceneStore.getInstance().getElapsedMs()));
    }

    private void scheduleHideDurationAfterStop() {
        durationTickHandler.removeCallbacks(hideDurationRunnable);
        durationTickHandler.postDelayed(hideDurationRunnable, DURATION_HIDE_AFTER_STOP_MS);
    }

    private void applyMessageInsert(@NonNull SttSceneUpdate update) {
        if (!isOwnSceneEntered(SttSceneController.getSnapshot())) {
            syncMessagesFromSnapshot(SttSceneController.getSnapshot(), false);
            return;
        }
        SttSceneMessage message = update.getMessage();
        int index = update.getMessageIndex();
        if (message == null || index < 0 || index > messageBeans.size()) {
            syncMessagesFromSnapshot(SttSceneController.getSnapshot(), false);
            return;
        }
        if (index < messageBeans.size() && messageBeans.get(index).stableId == message.getStableItemId()) {
            bindChatMessage(messageBeans.get(index), message);
            chatAdapter.notifyItemChanged(index);
            return;
        }
        boolean shouldAutoScroll = shouldAutoScroll();
        messageBeans.add(index, toChatMessage(message));
        chatAdapter.notifyItemInserted(index);
        if (shouldAutoScroll || index == messageBeans.size() - 1) {
            chatRcv.scrollToPosition(messageBeans.size() - 1);
        }
    }

    private void applyMessageUpdate(@NonNull SttSceneUpdate update) {
        if (!isOwnSceneEntered(SttSceneController.getSnapshot())) {
            syncMessagesFromSnapshot(SttSceneController.getSnapshot(), false);
            return;
        }
        SttSceneMessage message = update.getMessage();
        int index = update.getMessageIndex();
        if (message == null || index < 0 || index >= messageBeans.size()) {
            syncMessagesFromSnapshot(SttSceneController.getSnapshot(), false);
            return;
        }
        if (messageBeans.get(index).stableId != message.getStableItemId()) {
            syncMessagesFromSnapshot(SttSceneController.getSnapshot(), false);
            return;
        }
        boolean shouldAutoScroll = shouldAutoScroll();
        bindChatMessage(messageBeans.get(index), message);
        chatAdapter.notifyItemChanged(index);
        if (shouldAutoScroll && index >= Math.max(0, messageBeans.size() - 2)) {
            chatRcv.scrollToPosition(messageBeans.size() - 1);
        }
    }

    private boolean shouldAutoScroll() {
        if (chatLayoutManager == null || messageBeans.isEmpty()) {
            return true;
        }
        int lastVisible = chatLayoutManager.findLastVisibleItemPosition();
        return lastVisible >= messageBeans.size() - 2;
    }

    private boolean isOwnSceneEntered(@NonNull SttSceneSnapshot snapshot) {
        return snapshot.isEntered() && matchesOwnScene(snapshot);
    }

    private boolean isOtherSceneEntered(@NonNull SttSceneSnapshot snapshot) {
        return snapshot.isEntered() && !isOwnSceneEntered(snapshot);
    }

    @NonNull
    private String getCurrentSceneTitle() {
        return getString(R.string.func_stt);
    }

    private void updateActionState(@NonNull SttSceneSnapshot snapshot) {
        boolean ownSceneEntered = isOwnSceneEntered(snapshot);
        boolean ownSceneStarting = ownSceneEntered && snapshot.isStarting();
        boolean ownSceneStarted = ownSceneEntered && snapshot.isStarted();
        boolean ownScenePaused = ownSceneEntered && snapshot.isPaused();
        if (!SttSceneFeatures.ENABLE_PAUSE_RESUME_CONTROL) {
            updateActionStateWithoutPauseResume(snapshot, ownSceneEntered, ownSceneStarting);
            return;
        }
        if (ownSceneStarting) {
            toggleBtn.setText(R.string.translate_action_starting);
            toggleBtn.setBackgroundResource(R.drawable.bg_btn_bind_alert);
            toggleBtn.setTextColor(ContextCompat.getColor(this, android.R.color.white));
            toggleBtn.setEnabled(false);
        } else if (ownSceneStarted) {
            toggleBtn.setText(R.string.translate_action_pause);
            toggleBtn.setBackgroundResource(R.drawable.bg_btn_bind);
            toggleBtn.setTextColor(ContextCompat.getColor(this, R.color.venus_green));
            toggleBtn.setEnabled(true);
        } else if (ownScenePaused) {
            toggleBtn.setText(R.string.translate_action_resume);
            toggleBtn.setBackgroundResource(R.drawable.bg_btn_bind);
            toggleBtn.setTextColor(ContextCompat.getColor(this, R.color.venus_green));
            toggleBtn.setEnabled(true);
        } else {
            toggleBtn.setText(R.string.translate_action_start);
            toggleBtn.setBackgroundResource(R.drawable.bg_btn_bind);
            toggleBtn.setTextColor(ContextCompat.getColor(this, R.color.venus_green));
            toggleBtn.setEnabled(true);
        }
        toggleBtn.setAlpha(toggleBtn.isEnabled() ? 1f : 0.6f);
        stopBtn.setEnabled(ownSceneEntered);
        stopBtn.setAlpha(ownSceneEntered ? 1f : 0.6f);
        boolean allowConfig = !ownSceneEntered;
        settingsIv.setEnabled(allowConfig);
        settingsIv.setAlpha(allowConfig ? 1f : 0.5f);
        currentConfigRow.setEnabled(allowConfig);
        currentConfigRow.setAlpha(allowConfig ? 1f : 0.5f);
        languageSelectRow.setEnabled(allowConfig);
    }

    private void updateActionStateWithoutPauseResume(@NonNull SttSceneSnapshot snapshot,
                                                     boolean ownSceneEntered,
                                                     boolean ownSceneStarting) {
        syncActionPendingState(snapshot, ownSceneEntered);
        if (actionPendingState == ACTION_PENDING_START || ownSceneStarting) {
            toggleBtn.setText(R.string.translate_action_starting);
            toggleBtn.setBackgroundResource(R.drawable.bg_home_primary_action);
            toggleBtn.setTextColor(ContextCompat.getColor(this, android.R.color.white));
            toggleBtn.setEnabled(false);
        } else if (actionPendingState == ACTION_PENDING_STOP) {
            toggleBtn.setText(R.string.translate_action_stopping);
            toggleBtn.setBackgroundResource(R.drawable.bg_btn_bind_alert);
            toggleBtn.setTextColor(ContextCompat.getColor(this, android.R.color.white));
            toggleBtn.setEnabled(false);
        } else if (ownSceneEntered) {
            toggleBtn.setText(R.string.translate_action_stop);
            toggleBtn.setBackgroundResource(R.drawable.bg_btn_bind_alert);
            toggleBtn.setTextColor(ContextCompat.getColor(this, android.R.color.white));
            toggleBtn.setEnabled(true);
        } else {
            toggleBtn.setText(R.string.translate_action_start);
            toggleBtn.setBackgroundResource(R.drawable.bg_home_primary_action);
            toggleBtn.setTextColor(ContextCompat.getColor(this, android.R.color.white));
            toggleBtn.setEnabled(true);
        }
        boolean actionPending = actionPendingState != ACTION_PENDING_NONE || ownSceneStarting;
        toggleBtn.setAlpha(actionPending ? 1f : (toggleBtn.isEnabled() ? 1f : 0.6f));
        stopBtn.setVisibility(View.GONE);
        boolean allowConfig = !ownSceneEntered;
        settingsIv.setEnabled(allowConfig);
        settingsIv.setAlpha(allowConfig ? 1f : 0.5f);
        currentConfigRow.setEnabled(allowConfig);
        currentConfigRow.setAlpha(allowConfig ? 1f : 0.5f);
        languageSelectRow.setEnabled(allowConfig);
    }

    private void syncActionPendingState(@NonNull SttSceneSnapshot snapshot, boolean ownSceneEntered) {
        if (actionPendingState == ACTION_PENDING_START && ownSceneEntered && snapshot.isStarted()) {
            actionPendingState = ACTION_PENDING_NONE;
        } else if (actionPendingState == ACTION_PENDING_STOP && !ownSceneEntered) {
            actionPendingState = ACTION_PENDING_NONE;
        }
    }

    private void updateConfigSummary() {
        titleTv.setText(R.string.func_stt);
        String processorId = SpeechSelectionStore.getCurrentProcessorId(SttSceneValues.OWNER_TRANSCRIBE);
        ProcessorRuntimeConfig config = SpeechConfigFacade.getInstance(this).resolveProcessorConfig(processorId);
        String displayText = getString(R.string.tips_coming);
        if (config.getSourceLanguageId() != null) {
            LanguageInfo langInfo = CapabilityRegistry.findLanguage(this, config.getSourceLanguageId());
            if (langInfo != null) {
                displayText = langInfo.getTitle();
            }
        }
        currentLanguageTv.setTextDirection(View.TEXT_DIRECTION_LTR);
        currentLanguageTv.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        if (displayText != null) {
            final char LRI = '\u2066';
            final char PDI = '\u2069';
            displayText = LRI + displayText + PDI;
        }
        currentLanguageTv.setText(displayText);
    }

    private void toggleScene() {
        SttSceneSnapshot snapshot = SttSceneController.getSnapshot();
        int blockingViewId = resolveBlockingViewId(snapshot);
        if (blockingViewId != VNConstant.View.HOME && blockingViewId != VNConstant.View.UNKNOWN) {
            showSwitchViewDialog(blockingViewId);
            return;
        }
        if (snapshot.isStarting()) {
            return;
        }
        if (!SttSceneFeatures.ENABLE_PAUSE_RESUME_CONTROL) {
            if (actionPendingState != ACTION_PENDING_NONE) {
                return;
            }
            if (snapshot.isEntered()) {
                actionPendingState = ACTION_PENDING_STOP;
                updateActionStateWithoutPauseResume(snapshot, true, snapshot.isStarting());
                stopSceneAndExitRemotePage();
                return;
            }
            actionPendingState = ACTION_PENDING_START;
            updateActionStateWithoutPauseResume(snapshot, false, false);
            startSceneEntry();
            return;
        }
        if (snapshot.isStarted()) {
            SttSceneController.pause(this);
            return;
        }
        if (snapshot.isPaused()) {
            SttSceneController.resume(this);
            return;
        }
        startSceneEntry();
    }

    private void showSwitchViewDialog(int blockingViewId) {
        AlertDialog alertDialog = new AlertDialog.Builder(this)
                .setTitle(R.string.stt_switch_scene_title)
                .setMessage(getString(
                        R.string.stt_switch_scene_message,
                        RemoteViewCoordinator.getViewTitle(this, blockingViewId),
                        getCurrentSceneTitle()
                ))
                .setPositiveButton(R.string.stt_switch_scene_confirm,
                        (dialog, which) -> stopOtherSceneAndStartCurrent(blockingViewId))
                .setNegativeButton(R.string.btn_cancel, null)
                .create();
        alertDialog.show();
        UserPromptHelper.applyDefaultDialogWidth(this, alertDialog);
    }

    private void stopOtherSceneAndStartCurrent(int blockingViewId) {
        actionPendingState = ACTION_PENDING_START;
        updateActionStateWithoutPauseResume(SttSceneController.getSnapshot(), false, false);
        RemoteViewCoordinator.stopViewAndGoHome(
                this,
                blockingViewId,
                this::startSceneEntry,
                (code, msg) -> runOnUiThread(() -> {
                    actionPendingState = ACTION_PENDING_NONE;
                    updateActionStateWithoutPauseResume(SttSceneController.getSnapshot(), false, false);
                    UserPromptHelper.showSetViewFailure(TranscribeActivity.this, "transcribe.setView", code, msg);
                })
        );
    }

    private void startSceneEntry() {
        if (!DeviceManager.getInstance().isDeviceConnected()) {
            actionPendingState = ACTION_PENDING_NONE;
            updateActionStateWithoutPauseResume(SttSceneController.getSnapshot(), false, false);
            ToastUtil.toast(this, R.string.tips_no_device_connected);
            return;
        }
        if (!UserPromptHelper.ensureNetworkAvailable(this, "transcribe.startSceneEntry")) {
            actionPendingState = ACTION_PENDING_NONE;
            updateActionStateWithoutPauseResume(SttSceneController.getSnapshot(), false, false);
            return;
        }
        if (!isSttPermissionGranted()) {
            requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, PERMISSION_REQUEST_CODE_STT);
            return;
        }
        syncH6CaptureSettings();
        DeviceManager.getInstance().requestSetView(VNConstant.View.TRANSCRIBE, new VNCommonCallBack<Void>() {
            @Override
            public void onDelivered() {
            }

            @Override
            public void onSuccess(Void unused) {
                runOnUiThread(() -> SttSceneController.startTranscribe(TranscribeActivity.this, sceneMode));
            }

            @Override
            public void onError(int code, String msg) {
                runOnUiThread(() -> {
                    actionPendingState = ACTION_PENDING_NONE;
                    updateActionStateWithoutPauseResume(SttSceneController.getSnapshot(), false, false);
                    UserPromptHelper.showSetViewFailure(TranscribeActivity.this, "transcribe.setView", code, msg);
                });
            }
        });
    }

    private void stopSceneAndExitRemotePage() {
        SttSceneSnapshot snapshot = SttSceneController.getSnapshot();
        if (!isOwnSceneEntered(snapshot)) {
            return;
        }
        if (DeviceManager.getInstance().isDeviceConnected()) {
            DeviceManager.getInstance().requestSetView(VNConstant.View.HOME, new VNCommonCallBack<Void>() {
                @Override
                public void onDelivered() {
                }

                @Override
                public void onSuccess(Void unused) {
                    runOnUiThread(() -> SttSceneController.stop(TranscribeActivity.this));
                }

                @Override
                public void onError(int code, String msg) {
                    runOnUiThread(() -> {
                        actionPendingState = ACTION_PENDING_NONE;
                        updateActionStateWithoutPauseResume(
                                SttSceneController.getSnapshot(),
                                isOwnSceneEntered(SttSceneController.getSnapshot()),
                                false
                        );
                        UserPromptHelper.showSetViewFailure(TranscribeActivity.this, "transcribe.setView", code, msg);
                    });
                }
            });
        } else {
            SttSceneController.stop(this);
        }
    }

    private boolean isSttPermissionGranted() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) {
            return true;
        }
        return ActivityCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO)
                == PackageManager.PERMISSION_GRANTED;
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, @NonNull String[] permissions, @NonNull int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode != PERMISSION_REQUEST_CODE_STT) {
            return;
        }
        boolean granted = true;
        for (int result : grantResults) {
            if (result != PackageManager.PERMISSION_GRANTED) {
                granted = false;
                break;
            }
        }
        if (granted) {
            actionPendingState = ACTION_PENDING_START;
            updateActionStateWithoutPauseResume(SttSceneController.getSnapshot(), false, false);
            startSceneEntry();
        } else {
            actionPendingState = ACTION_PENDING_NONE;
            updateActionStateWithoutPauseResume(SttSceneController.getSnapshot(), false, false);
        }
    }

    @Override
    public void onBackPressed() {
        SttSceneSnapshot snapshot = SttSceneController.getSnapshot();
        if (isOwnSceneEntered(snapshot)) {
            AlertDialog alertDialog = new AlertDialog.Builder(this)
                    .setTitle(R.string.stt_exit_scene_title)
                    .setMessage(getString(R.string.stt_exit_scene_message, getCurrentSceneTitle()))
                    .setPositiveButton(R.string.stt_exit_scene_stop_and_exit, (dialog, which) -> {
                        stopSceneAndExitRemotePage();
                        finish();
                    })
                    .setNegativeButton(R.string.stt_exit_scene_leave_background, (dialog, which) -> {
                        ToastUtil.toast(
                                TranscribeActivity.this,
                                getString(R.string.stt_scene_running_in_background, getCurrentSceneTitle())
                        );
                        finish();
                    })
                    .setNeutralButton(R.string.btn_cancel, null)
                    .create();
            alertDialog.show();
            UserPromptHelper.applyDefaultDialogWidth(this, alertDialog);
            return;
        }
        finish();
    }

    private boolean matchesOwnScene(@NonNull SttSceneSnapshot snapshot) {
        String ownerId = snapshot.getOwnerId();
        if (ownerId != null && !ownerId.isEmpty()) {
            return SttSceneValues.OWNER_TRANSCRIBE.equals(ownerId);
        }
        return Constants.STT_FUNC_TRANSCRIBE.equals(snapshot.getFunc());
    }

    private int resolveBlockingViewId(@NonNull SttSceneSnapshot snapshot) {
        int activeViewId = RemoteViewCoordinator.getActiveRemoteViewId();
        if (RemoteViewCoordinator.isBlockingView(activeViewId, VNConstant.View.TRANSCRIBE)) {
            return activeViewId;
        }
        if (isOtherSceneEntered(snapshot)) {
            if (Constants.STT_FUNC_TRANSLATE.equals(snapshot.getFunc())) {
                return VNConstant.View.TRANSLATE;
            }
            if (Constants.STT_FUNC_TRANSCRIBE.equals(snapshot.getFunc())) {
                return VNConstant.View.TRANSCRIBE;
            }
        }
        return VNConstant.View.HOME;
    }

    private void showLanguageConfigDialog() {
        SpeechLanguageConfigFragment fragment =
                SpeechLanguageConfigFragment.newInstance(SttSceneValues.OWNER_TRANSCRIBE);
        fragment.setListener(new SpeechLanguageConfigFragment.Listener() {
            @Override
            public void onDestroyView() {
                renderScreen(SttSceneController.getSnapshot());
            }
        });
        fragment.show(getSupportFragmentManager(), "transcribeLanguageConfig");
    }

    private void showSettingsDialog() {
        SttSettingsFragment fragment = SttSettingsFragment.newInstance(SttSceneValues.OWNER_TRANSCRIBE);
        fragment.setListener(new SttSettingsFragment.Listener() {
            @Override
            public void onSettingsChanged() {
                renderScreen(SttSceneController.getSnapshot());
                SttSceneController.reapplyDeviceConfig(TranscribeActivity.this);
            }
        });
        fragment.show(getSupportFragmentManager(), "transcribeSettings");
    }

    private void toSessionListAct() {
        startActivity(new Intent(this, TranscribeSessionListActivity.class));
    }

    @NonNull
    private ChatMessageBean toChatMessage(@NonNull SttSceneMessage message) {
        ChatMessageBean chatMessage = new ChatMessageBean(
                resolveMessageType(message),
                getString(R.string.app_name),
                "",
                message.getTranscribedText() == null ? "" : message.getTranscribedText()
        );
        bindChatMessage(chatMessage, message);
        return chatMessage;
    }

    private void bindChatMessage(@NonNull ChatMessageBean chatMessage, @NonNull SttSceneMessage message) {
        chatMessage.nick = getString(R.string.app_name);
        chatMessage.type = resolveMessageType(message);
        chatMessage.content = message.getTranscribedText() == null ? "" : message.getTranscribedText();
        chatMessage.contentColor = resolveChannelColorRes(message);
        chatMessage.stableId = message.getStableItemId();
    }

    private int resolveMessageType(@NonNull SttSceneMessage message) {
        return isWearerChannel(message) ? ChatMessageBean.TYPE_SEND : ChatMessageBean.TYPE_RECEIVED;
    }

    private boolean isWearerChannel(@NonNull SttSceneMessage message) {
        return usesDualChannelLayout() && SttSceneValues.CHANNEL_CH0.equalsIgnoreCase(message.getChannelId());
    }

    private boolean usesDualChannelLayout() {
        return DeviceManager.getInstance().getBoundDeviceModel() == Constants.DEVICE_MODEL_H6
                && SttSceneValues.MODE_DUAL.equals(sceneMode);
    }

    private int resolveChannelColorRes(@NonNull SttSceneMessage message) {
        if (!usesDualChannelLayout()) {
            return 0;
        }
        if (SttSceneValues.CHANNEL_CH0.equalsIgnoreCase(message.getChannelId())) {
            return R.color.venus_green;
        }
        if (SttSceneValues.CHANNEL_CH1.equalsIgnoreCase(message.getChannelId())) {
            return R.color.blue_sky;
        }
        return 0;
    }

    private void syncH6CaptureSettings() {
        if (DeviceManager.getInstance().getBoundDeviceModel() != Constants.DEVICE_MODEL_H6) {
            return;
        }
        sceneMode = SttSceneValues.MODE_SINGLE;
        com.jueyuantech.glasses.util.MmkvUtil.encode(
                Constants.MMKV_SPEECH_CAPTURE_SOURCE_KEY,
                Constants.SPEECH_CAPTURE_SOURCE_TWIN_AUDIO
        );
        com.jueyuantech.glasses.util.MmkvUtil.encode(
                Constants.MMKV_SPEECH_TWIN_AUDIO_MODE_KEY,
                VNTwin.AUDIO_MODE_CONFERENCE
        );
    }
}
