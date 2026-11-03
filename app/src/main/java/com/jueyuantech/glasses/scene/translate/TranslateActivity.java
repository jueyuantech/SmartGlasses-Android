package com.jueyuantech.glasses.scene.translate;

import static com.jueyuantech.glasses.common.Constants.MMKV_TRANSLATE_BIZ_MODE_KEY;
import static com.jueyuantech.glasses.common.Constants.MMKV_TRANSLATE_MUTUAL_TIP_SUPPRESSED_KEY;
import static com.jueyuantech.glasses.common.Constants.MMKV_TRANS_SHOW_WEARER_KEY;

import android.Manifest;
import android.content.Intent;
import android.content.pm.PackageManager;
import androidx.annotation.NonNull;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.widget.AppCompatCheckBox;
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import androidx.recyclerview.widget.SimpleItemAnimator;

import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.LayoutInflater;
import android.view.View;
import android.view.WindowManager;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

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
import com.jueyuantech.glasses.util.MmkvUtil;
import com.jueyuantech.glasses.util.ToastUtil;
import com.jueyuantech.venussdk.VNCommon;
import com.jueyuantech.venussdk.VNConstant;
import com.jueyuantech.venussdk.VNTwin;
import com.jueyuantech.venussdk.cb.VNCommonCallBack;

import java.util.ArrayList;
import java.util.List;

public class TranslateActivity extends AppCompatActivity implements View.OnClickListener {
    private static final int PERMISSION_REQUEST_CODE_STT = 201;
    private static final int ACTION_PENDING_NONE = 0;
    private static final int ACTION_PENDING_START = 1;
    private static final int ACTION_PENDING_STOP = 2;

    private ImageView mBackIv;
    private ImageView mViewListIv;
    private ImageView mSettingsIv;
    private TextView mTitleTv;
    private TextView mCurrentLanguageTv;
    private View mCurrentConfigRow;
    private View mFuncSwitchRow;
    private TextView mFuncTranslateTv;
    private TextView mFuncMutualTv;
    private View mLanguageSelectRow;
    private TextView mToggleBtn;
    private TextView mStopBtn;
    private TextView mDurationTv;
    private RecyclerView mChatRcv;
    private LinearLayoutManager mChatLayoutManager;

    private final List<ChatMessageBean> messageBeen = new ArrayList<>();
    private ChatAdapter mChatAdapter;
    private String func = Constants.STT_FUNC_TRANSLATE;
    private String bizMode = SttSceneValues.MODE_DEFAULT_TRANSLATE;
    private int venusApp = VNConstant.View.TRANSLATE;
    private int actionPendingState = ACTION_PENDING_NONE;

    private final Handler durationTickHandler = new Handler(Looper.getMainLooper());
    private static final long DURATION_TICK_MS = 1000L;
    private static final long DURATION_HIDE_AFTER_STOP_MS = 3000L;

    private final Runnable durationTickRunnable = new Runnable() {
        @Override
        public void run() {
            if (mDurationTv != null) {
                mDurationTv.setText(DurationFormatter.formatAuto(SttSceneStore.getInstance().getElapsedMs()));
            }
            durationTickHandler.postDelayed(this, DURATION_TICK_MS);
        }
    };

    private final Runnable hideDurationRunnable = new Runnable() {
        @Override
        public void run() {
            if (mDurationTv != null) {
                mDurationTv.setVisibility(View.GONE);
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
        initFunc(getIntent());
        mBackIv = findViewById(R.id.iv_back);
        mBackIv.setOnClickListener(this);
        mViewListIv = findViewById(R.id.iv_view_list);
        mViewListIv.setOnClickListener(this);
        mSettingsIv = findViewById(R.id.iv_help);
        mSettingsIv.setOnClickListener(this);
        mTitleTv = findViewById(R.id.tv_title);
        mCurrentConfigRow = findViewById(R.id.rl_current_config);
        mFuncSwitchRow = findViewById(R.id.ll_func_switch);
        mFuncTranslateTv = findViewById(R.id.tv_func_translate);
        mFuncTranslateTv.setOnClickListener(this);
        mFuncMutualTv = findViewById(R.id.tv_func_mutual);
        mFuncMutualTv.setOnClickListener(this);
        mLanguageSelectRow = findViewById(R.id.ll_language_select);
        mLanguageSelectRow.setOnClickListener(this);
        mCurrentLanguageTv = findViewById(R.id.tv_current_language);
        applyDeviceModelVisibility();
        mChatAdapter = new ChatAdapter(this, messageBeen);
        mChatAdapter.setHasStableIds(true);
        mChatRcv = findViewById(R.id.rv_chat);
        if (mChatRcv.getItemAnimator() instanceof SimpleItemAnimator) {
            ((SimpleItemAnimator) mChatRcv.getItemAnimator()).setSupportsChangeAnimations(false);
        }
        mChatLayoutManager = new LinearLayoutManager(this);
        mChatRcv.setLayoutManager(mChatLayoutManager);
        mChatRcv.setAdapter(mChatAdapter);
        mDurationTv = findViewById(R.id.tv_duration);
        mToggleBtn = findViewById(R.id.tv_action_toggle);
        mToggleBtn.setOnClickListener(this);
        mStopBtn = findViewById(R.id.tv_action_stop);
        mStopBtn.setOnClickListener(this);
        renderScreen(SttSceneController.getSnapshot());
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
        } else if (id == R.id.tv_func_translate) {
            if (isOwnSceneEntered(SttSceneController.getSnapshot())) {
                ToastUtil.toast(this, R.string.tips_stt_running);
                return;
            }
            applySingleModeSelection();
        } else if (id == R.id.tv_func_mutual) {
            if (isOwnSceneEntered(SttSceneController.getSnapshot())) {
                ToastUtil.toast(this, R.string.tips_stt_running);
                return;
            }
            handleMutualModeSelection();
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

    private void initFunc(Intent intent) {
        func = Constants.STT_FUNC_TRANSLATE;
        venusApp = VNConstant.View.TRANSLATE;
        bizMode = isH6Model() ? readPersistedBizMode() : SttSceneValues.MODE_SINGLE;
        syncBizModeSettings();
    }

    private void updateTitle(@NonNull String currentFunc) {
        mTitleTv.setText(R.string.func_trans);
    }

    private void renderScreen(@NonNull SttSceneSnapshot snapshot) {
        String configFunc = Constants.STT_FUNC_TRANSLATE;
        boolean ownSceneEntered = isOwnSceneEntered(snapshot);

        String snapshotFunc = snapshot.getFunc();
        if (ownSceneEntered && snapshotFunc != null && !snapshotFunc.isEmpty()) {
            func = snapshotFunc;
        } else {
            func = configFunc;
        }
        if (!Constants.STT_FUNC_TRANSLATE.equals(func)) {
            func = Constants.STT_FUNC_TRANSLATE;
        }
        String snapshotBizMode = snapshot.getMode();
        if (!isH6Model()) {
            bizMode = SttSceneValues.MODE_SINGLE;
        } else if (ownSceneEntered && snapshotBizMode != null && !snapshotBizMode.isEmpty()) {
            bizMode = normalizeBizMode(snapshotBizMode);
        } else {
            bizMode = readPersistedBizMode();
        }
        syncBizModeSettings();
        venusApp = VNConstant.View.TRANSLATE;
        updateConfigSummary();
        syncDurationUiForSnapshot(snapshot);
        updateActionState(snapshot);
        syncMessagesFromSnapshot(snapshot, true);
    }

    private void syncDurationUiForSnapshot(@NonNull SttSceneSnapshot snapshot) {
        boolean ownScene = isOwnSceneEntered(snapshot);
        stopDurationTick();
        durationTickHandler.removeCallbacks(hideDurationRunnable);
        if (mDurationTv == null) {
            return;
        }
        if (!ownScene) {
            mDurationTv.setVisibility(View.GONE);
            return;
        }
        int state = snapshot.getState();
        if (state == SttSceneSnapshot.STATE_STARTED) {
            refreshDurationTextOnce();
            mDurationTv.setVisibility(View.VISIBLE);
            scheduleDurationTick();
        } else if (state == SttSceneSnapshot.STATE_PAUSED) {
            refreshDurationTextOnce();
            mDurationTv.setVisibility(View.VISIBLE);
        } else {
            mDurationTv.setVisibility(View.GONE);
        }
    }

    private void syncMessagesFromSnapshot(@NonNull SttSceneSnapshot snapshot, boolean forceScrollToBottom) {
        messageBeen.clear();
        if (!isOwnSceneEntered(snapshot)) {
            mChatAdapter.notifyDataSetChanged();
            return;
        }
        for (SttSceneMessage message : snapshot.getMessages()) {
            if (!shouldDisplayMessage(message)) {
                continue;
            }
            messageBeen.add(toChatMessage(message));
        }
        mChatAdapter.notifyDataSetChanged();
        if (forceScrollToBottom && !messageBeen.isEmpty()) {
            mChatRcv.scrollToPosition(messageBeen.size() - 1);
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

    private void applySceneStateTransitionForDuration(@NonNull SttSceneSnapshot snapshot) {
        int state = snapshot.getState();
        boolean ownScene = isOwnSceneEntered(snapshot);
        if (!ownScene) {
            stopDurationTick();
            durationTickHandler.removeCallbacks(hideDurationRunnable);
            if (mDurationTv != null) {
                mDurationTv.setVisibility(View.GONE);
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
        if (mDurationTv == null) {
            return;
        }
        durationTickHandler.removeCallbacks(hideDurationRunnable);
        mDurationTv.setVisibility(View.VISIBLE);
    }

    private void stopDurationTick() {
        durationTickHandler.removeCallbacks(durationTickRunnable);
    }

    private void scheduleDurationTick() {
        stopDurationTick();
        durationTickHandler.postDelayed(durationTickRunnable, DURATION_TICK_MS);
    }

    private void refreshDurationTextOnce() {
        if (mDurationTv == null) {
            return;
        }
        mDurationTv.setText(DurationFormatter.formatAuto(SttSceneStore.getInstance().getElapsedMs()));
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
        if (message != null && !shouldDisplayMessage(message)) {
            syncMessagesFromSnapshot(SttSceneController.getSnapshot(), false);
            return;
        }
        if (message == null || index < 0 || index > messageBeen.size()) {
            syncMessagesFromSnapshot(SttSceneController.getSnapshot(), false);
            return;
        }
        if (index < messageBeen.size() && messageBeen.get(index).stableId == message.getStableItemId()) {
            bindChatMessage(messageBeen.get(index), message);
            mChatAdapter.notifyItemChanged(index);
            return;
        }
        boolean shouldAutoScroll = shouldAutoScroll();
        messageBeen.add(index, toChatMessage(message));
        mChatAdapter.notifyItemInserted(index);
        if (shouldAutoScroll || index == messageBeen.size() - 1) {
            mChatRcv.scrollToPosition(messageBeen.size() - 1);
        }
    }

    private void applyMessageUpdate(@NonNull SttSceneUpdate update) {
        if (!isOwnSceneEntered(SttSceneController.getSnapshot())) {
            syncMessagesFromSnapshot(SttSceneController.getSnapshot(), false);
            return;
        }
        SttSceneMessage message = update.getMessage();
        int index = update.getMessageIndex();
        if (message != null && !shouldDisplayMessage(message)) {
            syncMessagesFromSnapshot(SttSceneController.getSnapshot(), false);
            return;
        }
        if (message == null || index < 0 || index >= messageBeen.size()) {
            syncMessagesFromSnapshot(SttSceneController.getSnapshot(), false);
            return;
        }
        if (messageBeen.get(index).stableId != message.getStableItemId()) {
            syncMessagesFromSnapshot(SttSceneController.getSnapshot(), false);
            return;
        }
        boolean shouldAutoScroll = shouldAutoScroll();
        bindChatMessage(messageBeen.get(index), message);
        mChatAdapter.notifyItemChanged(index);
        if (shouldAutoScroll && index >= Math.max(0, messageBeen.size() - 2)) {
            mChatRcv.scrollToPosition(messageBeen.size() - 1);
        }
    }

    private boolean shouldAutoScroll() {
        if (mChatLayoutManager == null || messageBeen.isEmpty()) {
            return true;
        }
        int lastVisible = mChatLayoutManager.findLastVisibleItemPosition();
        return lastVisible >= messageBeen.size() - 2;
    }

    @NonNull
    private ChatMessageBean toChatMessage(@NonNull SttSceneMessage message) {
        ChatMessageBean chatMessage = new ChatMessageBean(
                resolveMessageType(message),
                getString(R.string.app_name),
                "",
                buildMessage(message)
        );
        bindChatMessage(chatMessage, message);
        return chatMessage;
    }

    private void bindChatMessage(@NonNull ChatMessageBean chatMessage, @NonNull SttSceneMessage message) {
        chatMessage.nick = getString(R.string.app_name);
        chatMessage.type = resolveMessageType(message);
        chatMessage.content = buildMessage(message);
        chatMessage.contentColor = resolveChannelColorRes(message);
        chatMessage.stableId = message.getStableItemId();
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
            mToggleBtn.setText(R.string.translate_action_starting);
            mToggleBtn.setBackgroundResource(R.drawable.bg_btn_bind_alert);
            mToggleBtn.setTextColor(ContextCompat.getColor(this, android.R.color.white));
            mToggleBtn.setEnabled(false);
        } else if (ownSceneStarted) {
            if (SttSceneFeatures.ENABLE_PAUSE_RESUME_CONTROL) {
                mToggleBtn.setText(R.string.translate_action_pause);
            } else {
                mToggleBtn.setText(R.string.translate_action_running);
            }
            mToggleBtn.setBackgroundResource(R.drawable.bg_btn_bind);
            mToggleBtn.setTextColor(ContextCompat.getColor(this, R.color.venus_green));
            mToggleBtn.setEnabled(SttSceneFeatures.ENABLE_PAUSE_RESUME_CONTROL);
        } else if (ownScenePaused) {
            mToggleBtn.setText(R.string.translate_action_resume);
            mToggleBtn.setBackgroundResource(R.drawable.bg_btn_bind);
            mToggleBtn.setTextColor(ContextCompat.getColor(this, R.color.venus_green));
            mToggleBtn.setEnabled(true);
        } else {
            mToggleBtn.setText(R.string.translate_action_start);
            mToggleBtn.setBackgroundResource(R.drawable.bg_btn_bind);
            mToggleBtn.setTextColor(ContextCompat.getColor(this, R.color.venus_green));
            mToggleBtn.setEnabled(true);
        }
        mToggleBtn.setAlpha(mToggleBtn.isEnabled() ? 1f : 0.6f);
        if (mStopBtn != null) {
            boolean allowStop = ownSceneEntered;
            mStopBtn.setEnabled(allowStop);
            mStopBtn.setAlpha(allowStop ? 1f : 0.6f);
        }
        boolean allowConfig = !ownSceneEntered;
        if (mSettingsIv != null) {
            mSettingsIv.setEnabled(allowConfig);
            mSettingsIv.setAlpha(allowConfig ? 1f : 0.5f);
        }
        if (mCurrentConfigRow != null) {
            mCurrentConfigRow.setEnabled(allowConfig);
            mCurrentConfigRow.setAlpha(allowConfig ? 1f : 0.5f);
        }
        if (mFuncTranslateTv != null) {
            mFuncTranslateTv.setEnabled(allowConfig);
        }
        if (mFuncMutualTv != null) {
            mFuncMutualTv.setEnabled(allowConfig);
        }
        if (mLanguageSelectRow != null) {
            mLanguageSelectRow.setEnabled(allowConfig);
        }
    }

    private void updateActionStateWithoutPauseResume(@NonNull SttSceneSnapshot snapshot,
                                                     boolean ownSceneEntered,
                                                     boolean ownSceneStarting) {
        syncActionPendingState(snapshot, ownSceneEntered);
        if (actionPendingState == ACTION_PENDING_START || ownSceneStarting) {
            mToggleBtn.setText(R.string.translate_action_starting);
            mToggleBtn.setBackgroundResource(R.drawable.bg_home_primary_action);
            mToggleBtn.setTextColor(ContextCompat.getColor(this, android.R.color.white));
            mToggleBtn.setEnabled(false);
        } else if (actionPendingState == ACTION_PENDING_STOP) {
            mToggleBtn.setText(R.string.translate_action_stopping);
            mToggleBtn.setBackgroundResource(R.drawable.bg_btn_bind_alert);
            mToggleBtn.setTextColor(ContextCompat.getColor(this, android.R.color.white));
            mToggleBtn.setEnabled(false);
        } else if (ownSceneEntered) {
            mToggleBtn.setText(R.string.translate_action_stop);
            mToggleBtn.setBackgroundResource(R.drawable.bg_btn_bind_alert);
            mToggleBtn.setTextColor(ContextCompat.getColor(this, android.R.color.white));
            mToggleBtn.setEnabled(true);
        } else {
            mToggleBtn.setText(R.string.translate_action_start);
            mToggleBtn.setBackgroundResource(R.drawable.bg_home_primary_action);
            mToggleBtn.setTextColor(ContextCompat.getColor(this, android.R.color.white));
            mToggleBtn.setEnabled(true);
        }
        boolean actionPending = actionPendingState != ACTION_PENDING_NONE || ownSceneStarting;
        mToggleBtn.setAlpha(actionPending ? 1f : (mToggleBtn.isEnabled() ? 1f : 0.6f));
        if (mStopBtn != null) {
            mStopBtn.setVisibility(View.GONE);
        }
        boolean allowConfig = !ownSceneEntered;
        if (mSettingsIv != null) {
            mSettingsIv.setEnabled(allowConfig);
            mSettingsIv.setAlpha(allowConfig ? 1f : 0.5f);
        }
        if (mCurrentConfigRow != null) {
            mCurrentConfigRow.setEnabled(allowConfig);
            mCurrentConfigRow.setAlpha(allowConfig ? 1f : 0.5f);
        }
        if (mFuncTranslateTv != null) {
            mFuncTranslateTv.setEnabled(allowConfig);
        }
        if (mFuncMutualTv != null) {
            mFuncMutualTv.setEnabled(allowConfig);
        }
        if (mLanguageSelectRow != null) {
            mLanguageSelectRow.setEnabled(allowConfig);
        }
    }

    private void syncActionPendingState(@NonNull SttSceneSnapshot snapshot, boolean ownSceneEntered) {
        if (actionPendingState == ACTION_PENDING_START && ownSceneEntered && snapshot.isStarted()) {
            actionPendingState = ACTION_PENDING_NONE;
        } else if (actionPendingState == ACTION_PENDING_STOP && !ownSceneEntered) {
            actionPendingState = ACTION_PENDING_NONE;
        }
    }

    private void updateConfigSummary() {
        String currentFunc = Constants.STT_FUNC_TRANSLATE;
        venusApp = VNConstant.View.TRANSLATE;
        updateTitle(currentFunc);
        if (mFuncTranslateTv != null && mFuncMutualTv != null) {
            if (SttSceneValues.MODE_SINGLE.equals(bizMode)) {
                mFuncTranslateTv.setBackgroundResource(R.drawable.bg_segmented_control_selected);
                mFuncMutualTv.setBackground(null);
            } else {
                mFuncMutualTv.setBackgroundResource(R.drawable.bg_segmented_control_selected);
                mFuncTranslateTv.setBackground(null);
            }
        }

        String processorId = SpeechSelectionStore.getCurrentProcessorId(SttSceneValues.OWNER_TRANSLATE);
        ProcessorRuntimeConfig config = SpeechConfigFacade.getInstance(this).resolveProcessorConfig(processorId);
        String sourceTitle = null;
        String targetTitle = null;
        if (config.getSourceLanguageId() != null) {
            LanguageInfo srcInfo = CapabilityRegistry.findLanguage(this, config.getSourceLanguageId());
            if (srcInfo != null) {
                sourceTitle = srcInfo.getTitle();
            }
        }
        if (config.getTargetLanguageId() != null) {
            LanguageInfo tgtInfo = CapabilityRegistry.findLanguage(this, config.getTargetLanguageId());
            if (tgtInfo != null) {
                targetTitle = tgtInfo.getTitle();
            }
        }
        mCurrentLanguageTv.setTextDirection(View.TEXT_DIRECTION_LTR);
        mCurrentLanguageTv.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        if (sourceTitle == null || targetTitle == null) {
            mCurrentLanguageTv.setText(R.string.tips_coming);
        } else {
            final char LRI = '\u2066';
            final char PDI = '\u2069';
            mCurrentLanguageTv.setText(
                    LRI + sourceTitle + PDI + " -> " + LRI + targetTitle + PDI
            );
        }
    }

    private boolean isOwnSceneEntered(@NonNull SttSceneSnapshot snapshot) {
        return snapshot.isEntered() && matchesOwnScene(snapshot);
    }

    private boolean isOtherSceneEntered(@NonNull SttSceneSnapshot snapshot) {
        return snapshot.isEntered() && !isOwnSceneEntered(snapshot);
    }

    @NonNull
    private String getCurrentSceneTitle() {
        return getString(R.string.func_trans);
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
                    showSetViewFailure(code, msg);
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
        if (!UserPromptHelper.ensureNetworkAvailable(this, "translate.startSceneEntry")) {
            actionPendingState = ACTION_PENDING_NONE;
            updateActionStateWithoutPauseResume(SttSceneController.getSnapshot(), false, false);
            return;
        }
        if (!isSttPermissionGranted()) {
            requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, PERMISSION_REQUEST_CODE_STT);
            return;
        }
        func = Constants.STT_FUNC_TRANSLATE;
        syncBizModeSettings();
        updateConfigSummary();
        final int targetView = venusApp;
        DeviceManager.getInstance().requestSetView(targetView, new VNCommonCallBack<Void>() {
            @Override
            public void onDelivered() {
            }

            @Override
            public void onSuccess(Void unused) {
                runOnUiThread(() -> SttSceneController.startTranslate(TranslateActivity.this, bizMode));
            }

            @Override
            public void onError(int code, String msg) {
                runOnUiThread(() -> {
                    actionPendingState = ACTION_PENDING_NONE;
                    updateActionStateWithoutPauseResume(SttSceneController.getSnapshot(), false, false);
                    showSetViewFailure(code, msg);
                });
            }
        });
    }

    private void stopSceneAndExitRemotePage() {
        SttSceneSnapshot snapshot = SttSceneController.getSnapshot();
        if (isOwnSceneEntered(snapshot)) {
            if (DeviceManager.getInstance().isDeviceConnected()) {
                DeviceManager.getInstance().requestSetView(VNConstant.View.HOME, new VNCommonCallBack<Void>() {
                    @Override
                    public void onDelivered() {
                    }

                    @Override
                    public void onSuccess(Void unused) {
                        runOnUiThread(() -> SttSceneController.stop(TranslateActivity.this));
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
                            showSetViewFailure(code, msg);
                        });
                    }
                });
            } else {
                SttSceneController.stop(this);
            }
        }
    }

    private void showSetViewFailure(int code, String msg) {
        UserPromptHelper.showSetViewFailure(this, "translate.setView", code, msg);
    }

    private void exitLocalOnly() {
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
                                TranslateActivity.this,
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
        exitLocalOnly();
    }

    private boolean matchesOwnScene(@NonNull SttSceneSnapshot snapshot) {
        String ownerId = snapshot.getOwnerId();
        if (ownerId != null && !ownerId.isEmpty()) {
            return SttSceneValues.OWNER_TRANSLATE.equals(ownerId);
        }
        return Constants.STT_FUNC_TRANSLATE.equals(snapshot.getFunc());
    }

    private int resolveBlockingViewId(@NonNull SttSceneSnapshot snapshot) {
        int activeViewId = RemoteViewCoordinator.getActiveRemoteViewId();
        if (RemoteViewCoordinator.isBlockingView(activeViewId, venusApp)) {
            return activeViewId;
        }
        if (isOtherSceneEntered(snapshot)) {
            if (Constants.STT_FUNC_TRANSCRIBE.equals(snapshot.getFunc())) {
                return VNConstant.View.TRANSCRIBE;
            }
            if (Constants.STT_FUNC_TRANSLATE.equals(snapshot.getFunc())) {
                return VNConstant.View.TRANSLATE;
            }
        }
        return VNConstant.View.HOME;
    }

    private void showLanguageConfigDialog() {
        SpeechLanguageConfigFragment fragment =
                SpeechLanguageConfigFragment.newInstance(SttSceneValues.OWNER_TRANSLATE);
        fragment.setListener(new SpeechLanguageConfigFragment.Listener() {
            @Override
            public void onDestroyView() {
                renderScreen(SttSceneController.getSnapshot());
            }
        });
        fragment.show(getSupportFragmentManager(), "translateLanguageConfig");
    }

    private void applySingleModeSelection() {
        if (SttSceneValues.MODE_SINGLE.equals(bizMode)) {
            return;
        }
        bizMode = SttSceneValues.MODE_SINGLE;
        syncBizModeSettings();
        updateConfigSummary();
    }

    private void handleMutualModeSelection() {
        if (SttSceneValues.MODE_DUAL.equals(bizMode)) {
            return;
        }
        boolean shouldShowIntro = shouldShowMutualModeIntro();
        applyMutualModeSelection();
        if (shouldShowIntro) {
            showMutualModeIntroDialog();
        }
    }

    private void applyMutualModeSelection() {
        bizMode = SttSceneValues.MODE_DUAL;
        syncBizModeSettings();
        updateConfigSummary();
    }

    private boolean shouldShowMutualModeIntro() {
        return isH6Model() && !MmkvUtil.decodeBoolean(MMKV_TRANSLATE_MUTUAL_TIP_SUPPRESSED_KEY);
    }

    private void showMutualModeIntroDialog() {
        View dialogView = LayoutInflater.from(this)
                .inflate(R.layout.dialog_translate_mutual_mode_intro, null, false);
        AppCompatCheckBox dontShowAgainView = dialogView.findViewById(R.id.cb_dont_show_again);
        AlertDialog alertDialog = new AlertDialog.Builder(this)
                .setTitle(R.string.translate_mutual_tip_title)
                .setMessage(R.string.translate_mutual_tip_message)
                .setView(dialogView)
                .setPositiveButton(R.string.translate_mutual_tip_confirm, (dialog, which) -> {
                    if (dontShowAgainView.isChecked()) {
                        MmkvUtil.encode(MMKV_TRANSLATE_MUTUAL_TIP_SUPPRESSED_KEY, true);
                    }
                })
                .create();
        alertDialog.setCancelable(false);
        alertDialog.setCanceledOnTouchOutside(false);
        alertDialog.show();
        UserPromptHelper.applyDefaultDialogWidth(this, alertDialog);
    }

    private void showSettingsDialog() {
        SttSettingsFragment fragment = SttSettingsFragment.newInstance(SttSceneValues.OWNER_TRANSLATE);
        fragment.setListener(new SttSettingsFragment.Listener() {
            @Override
            public void onSettingsChanged() {
                renderScreen(SttSceneController.getSnapshot());
                SttSceneController.reapplyDeviceConfig(TranslateActivity.this);
            }
        });
        fragment.show(getSupportFragmentManager(), "translateSettings");
    }

    private void toSessionListAct() {
        Intent intent = new Intent(this, TranslateSessionListActivity.class);
        startActivity(intent);
    }

    @NonNull
    private String buildMessage(@NonNull SttSceneMessage message) {
        if (message.getTranslatedText() != null && !message.getTranslatedText().isEmpty()) {
            String source = message.getTranscribedText() == null ? "" : message.getTranscribedText();
            return source.isEmpty() ? message.getTranslatedText() : source + "\n" + message.getTranslatedText();
        }
        return message.getTranscribedText() == null ? "" : message.getTranscribedText();
    }

    private int resolveMessageType(@NonNull SttSceneMessage message) {
        return isWearerChannel(message) ? ChatMessageBean.TYPE_SEND : ChatMessageBean.TYPE_RECEIVED;
    }

    private boolean shouldDisplayMessage(@NonNull SttSceneMessage message) {
        return !isWearerChannel(message) || shouldShowWearerChannel();
    }

    private boolean shouldShowWearerChannel() {
        if (!usesDualChannelLayout()) {
            return true;
        }
        return SttSceneValues.MODE_DUAL.equals(bizMode);
    }

    @NonNull
    private String normalizeBizMode(String rawBizMode) {
        if (SttSceneValues.MODE_SINGLE.equals(rawBizMode)
                || SttSceneValues.LEGACY_MODE_TRANSLATE.equals(rawBizMode)) {
            return SttSceneValues.MODE_SINGLE;
        }
        return SttSceneValues.MODE_DUAL;
    }

    @NonNull
    private String readPersistedBizMode() {
        String rawBizMode = MmkvUtil.decodeString(
                MMKV_TRANSLATE_BIZ_MODE_KEY,
                SttSceneValues.MODE_DEFAULT_TRANSLATE
        );
        return normalizeBizMode(rawBizMode);
    }

    private void syncBizModeSettings() {
        bizMode = normalizeBizMode(bizMode);
        MmkvUtil.encode(MMKV_TRANSLATE_BIZ_MODE_KEY, bizMode);
        MmkvUtil.encode(
                MMKV_TRANS_SHOW_WEARER_KEY,
                SttSceneValues.MODE_DUAL.equals(bizMode)
                        ? Constants.TRANS_SHOW_WEARER_ENABLED
                        : Constants.TRANS_SHOW_WEARER_DISABLED
        );
        if (usesDualChannelLayout()) {
            MmkvUtil.encode(
                    Constants.MMKV_SPEECH_CAPTURE_SOURCE_KEY,
                    Constants.SPEECH_CAPTURE_SOURCE_TWIN_AUDIO
            );
            MmkvUtil.encode(
                    Constants.MMKV_SPEECH_TWIN_AUDIO_MODE_KEY,
                    VNTwin.AUDIO_MODE_OMNIDIRECTIONAL
            );
        } else if (DeviceManager.getInstance().getBoundDeviceModel() == Constants.DEVICE_MODEL_H6) {
            MmkvUtil.encode(
                    Constants.MMKV_SPEECH_CAPTURE_SOURCE_KEY,
                    Constants.SPEECH_CAPTURE_SOURCE_TWIN_AUDIO
            );
            MmkvUtil.encode(
                    Constants.MMKV_SPEECH_TWIN_AUDIO_MODE_KEY,
                    VNTwin.AUDIO_MODE_CONFERENCE
            );
        }
    }

    private boolean isWearerChannel(@NonNull SttSceneMessage message) {
        return usesDualChannelLayout()
                && SttSceneValues.CHANNEL_CH0.equalsIgnoreCase(message.getChannelId());
    }

    private int resolveChannelColorRes(@NonNull SttSceneMessage message) {
        if (!usesDualChannelLayout()) {
            return 0;
        }
        String channelId = message.getChannelId();
        if (SttSceneValues.CHANNEL_CH0.equalsIgnoreCase(channelId)) {
            return R.color.venus_green;
        }
        if (SttSceneValues.CHANNEL_CH1.equalsIgnoreCase(channelId)) {
            return R.color.blue_sky;
        }
        return 0;
    }

    private boolean usesDualChannelLayout() {
        return DeviceManager.getInstance().getBoundDeviceModel() == Constants.DEVICE_MODEL_H6
                && SttSceneValues.MODE_DUAL.equals(bizMode);
    }

    private boolean isH6Model() {
        return DeviceManager.getInstance().getBoundDeviceModel() == Constants.DEVICE_MODEL_H6;
    }

    private void applyDeviceModelVisibility() {
        if (isH6Model()) {
            if (mFuncSwitchRow != null) {
                mFuncSwitchRow.setVisibility(View.VISIBLE);
            }
        } else {
            if (mFuncSwitchRow != null) {
                mFuncSwitchRow.setVisibility(View.GONE);
            }
            bizMode = SttSceneValues.MODE_SINGLE;
            alignLanguageTagToCenter();
        }
    }

    private void alignLanguageTagToCenter() {
        if (!(mCurrentConfigRow instanceof LinearLayout) || mLanguageSelectRow == null) {
            return;
        }
        LinearLayout container = (LinearLayout) mCurrentConfigRow;
        container.setGravity(android.view.Gravity.CENTER_HORIZONTAL | android.view.Gravity.CENTER_VERTICAL);
        if (container.getChildCount() >= 3) {
            View spacer = container.getChildAt(1);
            if (spacer != null) {
                spacer.setVisibility(View.GONE);
            }
        }
        LinearLayout.LayoutParams params = (LinearLayout.LayoutParams) mLanguageSelectRow.getLayoutParams();
        params.width = LinearLayout.LayoutParams.WRAP_CONTENT;
        params.weight = 0f;
        mLanguageSelectRow.setLayoutParams(params);
    }
}
