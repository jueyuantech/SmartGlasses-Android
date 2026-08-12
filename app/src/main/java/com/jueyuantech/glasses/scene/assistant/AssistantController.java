package com.jueyuantech.glasses.scene.assistant;

import android.app.Activity;
import android.app.Application;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.os.SystemClock;
import android.text.TextUtils;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.DialogFragment;
import androidx.fragment.app.Fragment;
import androidx.fragment.app.FragmentManager;

import com.jueyuantech.glasses.GalleryActivity;
import com.jueyuantech.glasses.HomeActivity;
import com.jueyuantech.glasses.PrompterActivity;
import com.jueyuantech.glasses.R;
import com.jueyuantech.glasses.common.Constants;
import com.jueyuantech.glasses.common.UserPromptHelper;
import com.jueyuantech.glasses.device.DeviceManager;
import com.jueyuantech.glasses.scene.prompter.PrompterProService;
import com.jueyuantech.glasses.scene.translate.TranslateSceneController;
import com.jueyuantech.glasses.device.H6ClientProvider;
import com.jueyuantech.glasses.util.Utils;
import com.jueyuantech.venussdk.VNConstant;
import com.jueyuantech.venussdk.VNCommon;
import com.jueyuantech.venussdk.bean.VNSystemConfig;
import com.jueyuantech.venussdk.bean.VNSystemStatus;
import com.jueyuantech.venussdk.bean.VNSttInfo;
import com.jueyuantech.venussdk.cb.VNCommonCallBack;
import com.jueyuantech.glasses.util.LogUtil;
import com.jytekai.floatair.device.ext.assistant.AssistantExtClient;

import org.json.JSONArray;
import org.json.JSONObject;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import com.alibaba.ty.conv.ConvConstants;
import com.tongyi.multimodal_dialog.Constant;

public final class AssistantController {
    private static final String DIALOG_TAG = "VoiceAssistantBottomSheet";
    private static final long NO_INPUT_CLOSE_DELAY_MS = 2000L;
    private static final int BRIGHTNESS_MIN = 3;
    private static final int BRIGHTNESS_MAX = 255;
    private static final int DEFAULT_BRIGHTNESS = 128;
    private static final int DEFAULT_BRIGHTNESS_STEP = 40;
    private static final long COMMAND_REPLY_BEFORE_CLOSE_DELAY_MS = 220L;
    private static final long COMMAND_ACTION_AFTER_CLOSE_DELAY_MS = 220L;

    private static volatile AssistantController instance;

    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final Handler bgHandler;
    private WeakReference<HomeActivity> resumedHomeActivityRef = new WeakReference<>(null);

    private boolean pendingOpen = false;
    private final Application application;
    private long ignoreDeviceOpenUntilMs = 0L;
    private long ignoreDeviceCloseUntilMs = 0L;
    private boolean recordPressDown = false;
    private boolean recordStartTriggered = false;

    private boolean questionMsgInited = false;
    private boolean answerMsgInited = false;
    private boolean answerFinished = false;
    private boolean pendingCommandOnlyAck = false;
    @NonNull
    private volatile ConvConstants.DialogState dialogState = ConvConstants.DialogState.DIALOG_IDLE;
    private boolean autoListenArmed = false;

    private enum StartMode {
        autoTap,
        pushToTalk
    }

    @NonNull
    private StartMode currentStartMode = StartMode.autoTap;

    private final BailianAssistantSession bailianSession;

    public static final class UiState {
        @NonNull
        public final String stageText;
        @NonNull
        public final String questionText;
        @NonNull
        public final String answerText;
        public final boolean showWave;

        public UiState(@NonNull String stageText, @NonNull String questionText, @NonNull String answerText, boolean showWave) {
            this.stageText = stageText;
            this.questionText = questionText;
            this.answerText = answerText;
            this.showWave = showWave;
        }
    }

    public interface UiListener {
        void onUiStateChanged(@NonNull UiState state);
    }

    private final CopyOnWriteArrayList<UiListener> uiListeners = new CopyOnWriteArrayList<>();
    private volatile UiState uiState = new UiState(getStageString(R.string.assistant_stage_default), "", "", false);

    private int openSeq = 0;
    private int showRetryOpenSeq = 0;
    private int showRetryCount = 0;

    private boolean floatingAssistantReady = false;
    private int floatingAssistantOpenToken = 0;
    private final ArrayList<VNSttInfo> pendingFloatingAssistantSttInfos = new ArrayList<>();
    private boolean fullScreenAiActive = false;
    private boolean assistantActivityForeground = false;
    @Nullable
    private String activeQuestionDeviceMsgId = null;
    @Nullable
    private String activeAnswerDeviceMsgId = null;
    @Nullable
    private String greetingDeviceMsgId = null;
    private long greetingStableId = -1L;
    private boolean greetingReplaceable = false;
    @Nullable
    private AssistantExtClient assistantExtClient;
    private final AssistantExtClient.Listener aiClientListener = new AssistantExtClient.Listener() {
    };

    private final Runnable closeAfterNoInputRunnable = new Runnable() {
        @Override
        public void run() {
            onAssistantClose();
        }
    };

    private AssistantController(@NonNull Application application) {
        this.application = application;
        HandlerThread ht = new HandlerThread("VoiceAssistantBg");
        ht.start();
        bgHandler = new Handler(ht.getLooper());

        bailianSession = new BailianAssistantSession(application.getApplicationContext(), bgHandler);
        bailianSession.setListener(bailianListener);

        application.registerActivityLifecycleCallbacks(new Application.ActivityLifecycleCallbacks() {
            @Override
            public void onActivityCreated(@NonNull Activity activity, @Nullable Bundle savedInstanceState) {
            }

            @Override
            public void onActivityStarted(@NonNull Activity activity) {
            }

            @Override
            public void onActivityResumed(@NonNull Activity activity) {
                if (activity instanceof HomeActivity) {
                    resumedHomeActivityRef = new WeakReference<>((HomeActivity) activity);
                } else {
                    resumedHomeActivityRef = new WeakReference<>(null);
                }
                mainHandler.post(() -> {
                    LogUtil.i("assistant onActivityResumed"
                            + " activity=" + activity.getClass().getSimpleName()
                            + " pendingOpen=" + pendingOpen
                            + " fullScreenAiActive=" + fullScreenAiActive
                            + " shouldShowBottomDialog=" + shouldShowBottomDialog());
                    if (pendingOpen && shouldShowBottomDialog()) {
                        showExpandedIfPossible();
                    } else {
                        dismissExpandedIfPossible();
                    }
                });
            }

            @Override
            public void onActivityPaused(@NonNull Activity activity) {
            }

            @Override
            public void onActivityStopped(@NonNull Activity activity) {
            }

            @Override
            public void onActivitySaveInstanceState(@NonNull Activity activity, @NonNull Bundle outState) {
            }

            @Override
            public void onActivityDestroyed(@NonNull Activity activity) {
                mainHandler.post(() -> {
                    HomeActivity resumed = resumedHomeActivityRef.get();
                    if (resumed == activity) {
                        resumedHomeActivityRef = new WeakReference<>(null);
                    }
                });
            }
        });
    }

    public static void init(@NonNull Application application) {
        if (instance != null) {
            return;
        }
        synchronized (AssistantController.class) {
            if (instance == null) {
                instance = new AssistantController(application);
            }
        }
    }

    @NonNull
    public static AssistantController getInstance() {
        AssistantController local = instance;
        if (local == null) {
            throw new IllegalStateException("VoiceAssistantController is not initialized. Call init() in Application.onCreate().");
        }
        return local;
    }

    public int onAssistantOpen() {
        if (!isH6BoundDevice()) {
            LogUtil.i("assistant onFloatingAssistantOpen ignored: not H6");
            return -1;
        }
        if (!UserPromptHelper.ensureNetworkAvailable(application.getApplicationContext(), "assistant.open")) {
            return -1;
        }
        LogUtil.i("assistant onFloatingAssistantOpen"
                + " fullScreenAiActive=" + fullScreenAiActive
                + " presentation=" + presentationModeName(resolveFloatingAssistantPresentationMode())
                + " pendingOpen=" + pendingOpen);
        ignoreDeviceOpenUntilMs = SystemClock.uptimeMillis() + 2000L;
        floatingAssistantReady = false;
        pendingFloatingAssistantSttInfos.clear();
        int token = ++floatingAssistantOpenToken;
        openInternal(resolveFloatingAssistantPresentationMode(), true);
        DeviceManager.getInstance().requestOpenAssistant(new VNCommonCallBack<Void>() {
            @Override
            public void onDelivered() {
            }

            @Override
            public void onSuccess(Void unused) {
                onFloatingAssistantOpened(token);
            }

            @Override
            public void onError(int code, String msg) {
                LogUtil.i("openAssistant onError code=" + code + ", msg=" + msg);
                onFloatingAssistantOpenFailed(token);
            }
        });
        return token;
    }

    public void onAssistantOpenFromDevice() {
        if (!isH6BoundDevice()) {
            LogUtil.i("assistant onFloatingAssistantOpenFromDevice ignored: not H6");
            return;
        }
        LogUtil.i("assistant onFloatingAssistantOpenFromDevice"
                + " fullScreenAiActive=" + fullScreenAiActive
                + " pendingOpen=" + pendingOpen);
        if (SystemClock.uptimeMillis() <= ignoreDeviceOpenUntilMs) {
            return;
        }
        floatingAssistantReady = true;
        pendingFloatingAssistantSttInfos.clear();
        openInternal(resolveFloatingAssistantPresentationMode(), false);
    }

    public void onKeywordSpotting() {
        if (!isH6BoundDevice()) {
            LogUtil.i("assistant onKeywordSpotting ignored: not H6");
            return;
        }
        LogUtil.i("assistant onKeywordSpotting"
                + " fullScreenAiActive=" + fullScreenAiActive
                + " fullScreenPresentation=" + presentationModeName(resolveFullScreenAiPresentationMode())
                + " floatingPresentation=" + presentationModeName(resolveFloatingAssistantPresentationMode())
                + " pendingOpen=" + pendingOpen
                + " floatingAssistantReady=" + floatingAssistantReady);
        if (fullScreenAiActive) {
            openInternal(resolveFullScreenAiPresentationMode(), false);
            return;
        }
        onAssistantOpen();
    }

    public void onFullScreenAiEntered(boolean openActivity) {
        fullScreenAiActive = true;
        floatingAssistantReady = false;
        pendingFloatingAssistantSttInfos.clear();
        LogUtil.i("assistant onFullScreenAiEntered"
                + " openActivity=" + openActivity
                + " pendingOpen=" + pendingOpen);
        AssistantSceneStore.getInstance().onFullScreenAiEntered();
        if (openActivity) {
            AssistantSceneStore.getInstance().onPresentationModeChanged(AssistantSceneSnapshot.MODE_ACTIVITY);
        } else {
            AssistantSceneStore.getInstance().onPresentationModeChanged(AssistantSceneSnapshot.MODE_HEADLESS);
        }
        openInternal(openActivity
                ? AssistantSceneSnapshot.MODE_ACTIVITY
                : AssistantSceneSnapshot.MODE_HEADLESS, false);
        mainHandler.post(this::dismissExpandedIfPossible);
    }

    public void onFullScreenAiExited() {
        LogUtil.i("assistant onFullScreenAiExited"
                + " pendingOpen=" + pendingOpen
                + " floatingAssistantReady=" + floatingAssistantReady);
        fullScreenAiActive = false;
        assistantActivityForeground = false;
        pendingOpen = false;
        floatingAssistantReady = false;
        pendingFloatingAssistantSttInfos.clear();
        bailianSession.stopAndDestroy();
        releaseAiExtClient();
        AssistantSceneStore.getInstance().onFullScreenAiExited();
        mainHandler.post(this::dismissExpandedIfPossible);
    }

    public void onAssistantActivityForegroundChanged(boolean foreground) {
        assistantActivityForeground = foreground;
        if (foreground) {
            AssistantSceneStore.getInstance().onPresentationModeChanged(AssistantSceneSnapshot.MODE_ACTIVITY);
            if (fullScreenAiActive && !pendingOpen) {
                prepareFullScreenAiReadyState(AssistantSceneSnapshot.MODE_ACTIVITY);
            }
            mainHandler.post(this::dismissExpandedIfPossible);
        } else if (pendingOpen) {
            AssistantSceneStore.getInstance().onPresentationModeChanged(resolveCurrentPresentationMode());
        }
    }

    public void onAssistantTtsSettingChanged() {
        LogUtil.i("assistant onAssistantTtsSettingChanged enabled=" + bailianSession.isTtsEnabled());
        bgHandler.post(bailianSession::stopTtsPlaybackIfNeeded);
    }

    private void openInternal(int presentationMode, boolean requestRemoteAssistantOpen) {
        LogUtil.i("assistant openInternal"
                + " presentation=" + presentationModeName(presentationMode)
                + " requestRemoteAssistantOpen=" + requestRemoteAssistantOpen
                + " fullScreenAiActive=" + fullScreenAiActive
                + " pendingOpenBefore=" + pendingOpen);
        pendingOpen = true;
        openSeq++;
        showRetryOpenSeq = openSeq;
        showRetryCount = 0;
        AssistantSceneStore.getInstance().onAssistantStarted(presentationMode);
        startNewRound(StartMode.autoTap, true);
        if (presentationMode == AssistantSceneSnapshot.MODE_DIALOG) {
            mainHandler.post(this::showExpandedIfPossible);
        } else {
            mainHandler.post(this::dismissExpandedIfPossible);
        }
    }

    private void prepareFullScreenAiReadyState(int presentationMode) {
        pendingOpen = true;
        recordPressDown = false;
        recordStartTriggered = false;
        floatingAssistantReady = false;
        pendingFloatingAssistantSttInfos.clear();
        mainHandler.removeCallbacks(closeAfterNoInputRunnable);
        AssistantSceneStore.getInstance().onAssistantStarted(presentationMode);
        setUiState(new UiState(getStageString(R.string.assistant_stage_ready), "", "", false));
        LogUtil.i("assistant prepareFullScreenAiReadyState"
                + " presentation=" + presentationModeName(presentationMode)
                + " pendingOpen=" + pendingOpen);
    }

    @NonNull
    private Context getAssistantContext() {
        HomeActivity activity = resumedHomeActivityRef.get();
        if (activity != null && !activity.isFinishing()) {
            return activity;
        }
        return application.getApplicationContext();
    }

    @NonNull
    private String getStageString(@androidx.annotation.StringRes int resId) {
        try {
            return application.getString(resId);
        } catch (Throwable t) {
            return "";
        }
    }

    public void onAssistantClose() {
        ignoreDeviceCloseUntilMs = SystemClock.uptimeMillis() + 2000L;
        handleAssistantClose(true);
    }

    public void onAssistantCloseFromDevice() {
        if (SystemClock.uptimeMillis() <= ignoreDeviceCloseUntilMs) {
            return;
        }
        handleAssistantClose(false);
    }

    private void handleAssistantClose(boolean requestDeviceClose) {
        pendingOpen = false;
        recordPressDown = false;
        recordStartTriggered = false;
        floatingAssistantReady = false;
        pendingFloatingAssistantSttInfos.clear();
        mainHandler.removeCallbacks(closeAfterNoInputRunnable);
        String dash = getStageString(R.string.assistant_stage_default);
        setUiState(new UiState(getStageString(R.string.assistant_stage_closed), dash, dash, false));
        if (requestDeviceClose && !fullScreenAiActive) {
            DeviceManager.getInstance().requestCloseAssistant(null);
        }
        bailianSession.stopAndDestroy();
        releaseAiExtClient();
        AssistantSceneStore.getInstance().onAssistantStopped();
        mainHandler.post(this::dismissExpandedIfPossible);
    }

    public void onRecordPressDown() {
        mainHandler.post(() -> {
            if (!pendingOpen) {
                if (fullScreenAiActive && assistantActivityForeground) {
                    LogUtil.i("assistant push2talk DOWN recover: pendingOpen=false, auto restore ready state"
                            + " fullScreenAiActive=" + fullScreenAiActive
                            + " assistantActivityForeground=" + assistantActivityForeground
                            + " stage=" + uiState.stageText);
                    prepareFullScreenAiReadyState(resolveFullScreenAiPresentationMode());
                } else {
                    LogUtil.i("assistant push2talk DOWN ignored: pendingOpen=false"
                            + " fullScreenAiActive=" + fullScreenAiActive
                            + " assistantActivityForeground=" + assistantActivityForeground
                            + " stage=" + uiState.stageText);
                    return;
                }
            }
            if (!UserPromptHelper.ensureNetworkAvailable(application.getApplicationContext(), "assistant.pushToTalk")) {
                setUiState(new UiState(getStageString(R.string.assistant_stage_ready), uiState.questionText, uiState.answerText, false));
                return;
            }
            mainHandler.removeCallbacks(closeAfterNoInputRunnable);
            recordPressDown = true;

            LogUtil.d("assistant push2talk DOWN"
                    + " stage=" + uiState.stageText
                    + " dialogState=" + dialogState
                    + " pendingOpen=" + pendingOpen);
            startNewRound(StartMode.pushToTalk, false);
            bailianSession.startSpeech();
        });
    }

    public void onRecordPressUp() {
        mainHandler.post(() -> {
            recordPressDown = false;
            if (!recordStartTriggered) {
                LogUtil.i("assistant push2talk UP without start"
                        + " pendingOpen=" + pendingOpen
                        + " fullScreenAiActive=" + fullScreenAiActive
                        + " stage=" + uiState.stageText);
                setUiState(new UiState(getStageString(R.string.assistant_stage_ready), uiState.questionText, uiState.answerText, false));
                return;
            }
            LogUtil.d("assistant push2talk UP"
                    + " stage=" + uiState.stageText
                    + " dialogState=" + dialogState
                    + " qLen=" + (uiState.questionText == null ? -1 : uiState.questionText.length())
                    + " aLen=" + (uiState.answerText == null ? -1 : uiState.answerText.length()));
            bailianSession.stopSpeech();
            setUiState(new UiState(getStageString(R.string.assistant_stage_thinking), uiState.questionText, uiState.answerText, false));
        });
    }

    public void onRecordPressCancel() {
        mainHandler.post(() -> {
            recordPressDown = false;
            if (!recordStartTriggered) {
                LogUtil.i("assistant push2talk CANCEL without start"
                        + " pendingOpen=" + pendingOpen
                        + " fullScreenAiActive=" + fullScreenAiActive
                        + " stage=" + uiState.stageText);
                setUiState(new UiState(getStageString(R.string.assistant_stage_ready), uiState.questionText, uiState.answerText, false));
                return;
            }
            bailianSession.stopSpeech();
            setUiState(new UiState(getStageString(R.string.assistant_stage_thinking), uiState.questionText, uiState.answerText, false));
        });
    }

    /**
     * 开始新一轮对话：
     * - 不管上一轮处于什么阶段（听/想/说/空闲），都先释放旧会话，然后用指定模式创建新会话。
     * - autoTap：打开助手时自动开始听（用 VAD 自动检测说话结束）。
     * - pushToTalk：仅由 UI 按住说话触发收音开始/结束。
     */
    private void startNewRound(@NonNull StartMode mode, boolean autoStartListen) {
        mainHandler.removeCallbacks(closeAfterNoInputRunnable);

        currentStartMode = mode;
        autoListenArmed = mode == StartMode.autoTap && autoStartListen;
        if (mode == StartMode.autoTap) {
            recordPressDown = false;
        }
        recordStartTriggered = mode == StartMode.pushToTalk && recordPressDown;
        questionMsgInited = false;
        answerMsgInited = false;
        answerFinished = false;
        pendingCommandOnlyAck = false;
        activeQuestionDeviceMsgId = null;
        activeAnswerDeviceMsgId = null;
        greetingDeviceMsgId = null;
        greetingStableId = -1L;
        greetingReplaceable = false;

        if (mode == StartMode.pushToTalk && recordPressDown) {
            setUiState(new UiState(getStageString(R.string.assistant_stage_listening), "", "", true));
        } else {
            setUiState(new UiState(getStageString(R.string.assistant_stage_preparing), "", "", false));
        }
        if (mode == StartMode.autoTap) {
            sendAutoStartGreeting();
        }

        bailianSession.stopAndDestroy();
        Constant.DialogMode dialogMode = mode == StartMode.pushToTalk
                ? Constant.DialogMode.PUSH2TALK
                : Constant.DialogMode.TAP2TALK;
        bailianSession.start(getAssistantContext(), dialogMode, autoStartListen);
    }

    private void showExpandedIfPossible() {
        if (!pendingOpen) {
            LogUtil.i("assistant showExpandedIfPossible skipped: pendingOpen=false");
            return;
        }
        if (showRetryOpenSeq != openSeq) {
            showRetryOpenSeq = openSeq;
            showRetryCount = 0;
        }
        HomeActivity activity = resumedHomeActivityRef.get();
        if (activity == null || activity.isFinishing()) {
            LogUtil.i("assistant showExpandedIfPossible skipped: home activity invalid");
            return;
        }

        FragmentManager fm = activity.getSupportFragmentManager();
        if (fm.isStateSaved()) {
            LogUtil.i("assistant showExpandedIfPossible postponed: stateSaved"
                    + " retry=" + showRetryCount);
            if (showRetryCount < 10) {
                showRetryCount++;
                mainHandler.postDelayed(this::showExpandedIfPossible, 200);
            }
            return;
        }
        Fragment existing = fm.findFragmentByTag(DIALOG_TAG);
        if (existing != null) {
            if (existing instanceof AssistantBottomDialogFragment) {
                DialogFragment df = (DialogFragment) existing;
                if (df.getDialog() != null && df.getDialog().isShowing()) {
                    LogUtil.i("assistant showExpandedIfPossible skipped: dialog already showing");
                    return;
                }
                LogUtil.i("assistant showExpandedIfPossible removing stale dialog fragment");
                fm.beginTransaction().remove(existing).commitAllowingStateLoss();
                mainHandler.post(this::showExpandedIfPossible);
            }
            return;
        }

        LogUtil.i("assistant showExpandedIfPossible -> show dialog");
        AssistantBottomDialogFragment dialog = AssistantBottomDialogFragment.newInstance();
        dialog.show(fm, DIALOG_TAG);
    }

    private void dismissExpandedIfPossible() {
        HomeActivity activity = resumedHomeActivityRef.get();
        if (activity == null) {
            LogUtil.i("assistant dismissExpandedIfPossible skipped: home activity null");
            return;
        }
        FragmentManager fm = activity.getSupportFragmentManager();
        Fragment existing = fm.findFragmentByTag(DIALOG_TAG);
        if (existing instanceof AssistantBottomDialogFragment) {
            LogUtil.i("assistant dismissExpandedIfPossible -> dismiss dialog");
            ((AssistantBottomDialogFragment) existing).dismissAllowingStateLoss();
        } else {
            LogUtil.i("assistant dismissExpandedIfPossible skipped: dialog not found");
        }
    }

    private void sendAssistantQuestionInfo(int actionType, @NonNull String transcribeStr, boolean isFinal) {
        if (TextUtils.isEmpty(transcribeStr)) {
            return;
        }
        sendAssistantSttInfo(
                VNConstant.SttInfo.Area.RIGHT,
                actionType,
                VNConstant.SttInfo.MsgType.STT,
                transcribeStr,
                "",
                isFinal,
                ensureQuestionDeviceMsgId()
        );
    }

    private void sendAssistantAnswerInfo(int actionType, @NonNull String transcribeStr, boolean isFinal) {
        if (TextUtils.isEmpty(transcribeStr)) {
            return;
        }
        sendAssistantSttInfo(
                VNConstant.SttInfo.Area.LEFT,
                actionType,
                VNConstant.SttInfo.MsgType.STT,
                transcribeStr,
                "",
                isFinal,
                ensureAnswerDeviceMsgId()
        );
    }

    private void sendAutoStartGreeting() {
        String greeting = getStageString(R.string.assistant_greeting_prompt);
        greetingDeviceMsgId = ensureAnswerDeviceMsgId();
        greetingReplaceable = true;
        greetingStableId = AssistantSceneStore.getInstance().onAnswerText(greeting, false);
        sendAssistantSttInfo(
                VNConstant.SttInfo.Area.LEFT,
                VNConstant.SttInfo.ActionType.NEW,
                VNConstant.SttInfo.MsgType.STT,
                greeting,
                "",
                false,
                greetingDeviceMsgId
        );
    }

    private void replaceGreetingMessage(@NonNull String newText) {
        if (!greetingReplaceable || TextUtils.isEmpty(greetingDeviceMsgId)) {
            sendAssistantHintMessage(newText);
            return;
        }
        greetingReplaceable = false;
        AssistantSceneStore.getInstance().onAnswerText(newText, true);
        sendAssistantSttInfo(
                VNConstant.SttInfo.Area.LEFT,
                VNConstant.SttInfo.ActionType.UPDATE,
                VNConstant.SttInfo.MsgType.STT,
                newText,
                "",
                true,
                greetingDeviceMsgId
        );
    }

    private void sendAssistantSysMessage(@NonNull String msg) {
        AssistantSceneStore.getInstance().onSystemMessage(msg);
        sendAssistantSttInfo(VNConstant.SttInfo.Area.CENTER, VNConstant.SttInfo.ActionType.NEW, VNConstant.SttInfo.MsgType.SYS, msg, "", true);
    }

    private void sendAssistantHintMessage(@NonNull String msg) {
        AssistantSceneStore.getInstance().onHintMessage(msg);
        sendAssistantSttInfo(VNConstant.SttInfo.Area.CENTER, VNConstant.SttInfo.ActionType.NEW, VNConstant.SttInfo.MsgType.HINT, msg, "", false);
    }

    private void handleNoInput() {
        mainHandler.removeCallbacks(closeAfterNoInputRunnable);
        if (fullScreenAiActive) {
            replaceGreetingMessage(getStageString(R.string.assistant_no_input_retry_hint));
            startNewRound(StartMode.pushToTalk, false);
            setUiState(new UiState(getStageString(R.string.assistant_stage_ready), "", "", false));
        } else {
            replaceGreetingMessage(getStageString(R.string.assistant_no_input_dismiss_hint));
            setUiState(new UiState(getStageString(R.string.assistant_stage_no_input_close), uiState.questionText, getStageString(R.string.assistant_no_input_dismiss_hint), false));
            mainHandler.postDelayed(closeAfterNoInputRunnable, NO_INPUT_CLOSE_DELAY_MS);
        }
    }

    private void setUiState(@NonNull UiState state) {
        uiState = state;
        AssistantSceneStore.getInstance().onUiStateChanged(state);
        mainHandler.post(() -> {
            for (UiListener l : uiListeners) {
                l.onUiStateChanged(state);
            }
        });
    }

    @NonNull
    public UiState getUiState() {
        return uiState;
    }

    public void addUiListener(@NonNull UiListener listener) {
        uiListeners.addIfAbsent(listener);
    }

    public void removeUiListener(@NonNull UiListener listener) {
        uiListeners.remove(listener);
    }

    public static final class IntentResult {
        @NonNull
        public final List<BailianAssistantSession.IntentInfo> intentInfos;
        @Nullable
        public final String commandsJson;
        @Nullable
        public final String query;
        @Nullable
        public final String rawExtraInfoJson;
        @Nullable
        public final String dialogId;
        @Nullable
        public final String roundId;

        IntentResult(@NonNull List<BailianAssistantSession.IntentInfo> intentInfos,
                     @Nullable String commandsJson,
                     @Nullable String query,
                     @Nullable String rawExtraInfoJson,
                     @Nullable String dialogId,
                     @Nullable String roundId) {
            this.intentInfos = intentInfos;
            this.commandsJson = commandsJson;
            this.query = query;
            this.rawExtraInfoJson = rawExtraInfoJson;
            this.dialogId = dialogId;
            this.roundId = roundId;
        }
    }

    public interface IntentListener {
        void onIntentMatched(@NonNull IntentResult result);
    }

    private final CopyOnWriteArrayList<IntentListener> intentListeners = new CopyOnWriteArrayList<>();

    public void addIntentListener(@NonNull IntentListener listener) {
        intentListeners.addIfAbsent(listener);
    }

    public void removeIntentListener(@NonNull IntentListener listener) {
        intentListeners.remove(listener);
    }

    private final BailianAssistantSession.Listener bailianListener = new BailianAssistantSession.Listener() {
        @Override
        public void onStartResult(boolean isSuccess, @Nullable String errorMessage) {
            if (!pendingOpen) {
                return;
            }
            if (!isSuccess) {
                String prompt = application.getString(R.string.tips_ai_service_failed);
                LogUtil.w("assistant start failed rawMsg=" + errorMessage);
                sendAssistantSysMessage(prompt);
                setUiState(new UiState(getStageString(R.string.assistant_stage_connect_failed), uiState.questionText, uiState.answerText, false));
            } else {
                if (currentStartMode == StartMode.pushToTalk && recordPressDown) {
                    setUiState(new UiState(getStageString(R.string.assistant_stage_listening), uiState.questionText, uiState.answerText, true));
                    return;
                }
                if (autoListenArmed && currentStartMode == StartMode.autoTap) {
                    setUiState(new UiState(getStageString(R.string.assistant_stage_listening), uiState.questionText, uiState.answerText, true));
                } else {
                    setUiState(new UiState(getStageString(R.string.assistant_stage_ready), uiState.questionText, uiState.answerText, false));
                }
            }
        }

        @Override
        public void onDialogStateChanged(@NonNull ConvConstants.DialogState state) {
            if (!pendingOpen) {
                return;
            }
            dialogState = state;
            String stage;
            boolean showWave = false;
            switch (state) {
                case DIALOG_LISTENING:
                    if (!recordPressDown && !autoListenArmed) {
                        bailianSession.stopSpeech();
                        stage = answerFinished ? uiState.stageText : getStageString(R.string.assistant_stage_ready);
                        showWave = false;
                        break;
                    }
                    autoListenArmed = false;
                    stage = getStageString(R.string.assistant_stage_listening);
                    showWave = true;
                    break;
                case DIALOG_THINKING:
                    if (currentStartMode == StartMode.pushToTalk && recordPressDown) {
                        bailianSession.startSpeech();
                        stage = getStageString(R.string.assistant_stage_listening);
                        showWave = true;
                        break;
                    }
                    stage = getStageString(R.string.assistant_stage_thinking);
                    showWave = false;
                    break;
                case DIALOG_RESPONDING:
                    if (currentStartMode == StartMode.pushToTalk && recordPressDown) {
                        bailianSession.startSpeech();
                        stage = getStageString(R.string.assistant_stage_listening);
                        showWave = true;
                        break;
                    }
                    if (answerFinished) {
                        return;
                    }
                    stage = getStageString(R.string.assistant_stage_thinking);
                    showWave = false;
                    break;
                case DIALOG_IDLE:
                default:
                    if (currentStartMode == StartMode.pushToTalk && recordPressDown) {
                        stage = getStageString(R.string.assistant_stage_listening);
                        showWave = true;
                    } else {
                        stage = answerFinished ? uiState.stageText : getStageString(R.string.assistant_stage_ready);
                        showWave = false;
                    }
                    break;
            }
            UiState cur = uiState;
            setUiState(new UiState(stage, cur.questionText, cur.answerText, showWave));
        }

        @Override
        public void onAsrText(@NonNull String text, boolean finished) {
            if (!pendingOpen) {
                LogUtil.i("assistant onAsrText ignored: pendingOpen=false"
                        + " fullScreenAiActive=" + fullScreenAiActive
                        + " finished=" + finished
                        + " text=" + summarizeText(text));
                return;
            }
            if (TextUtils.isEmpty(text)) {
                LogUtil.i("assistant onAsrText ignored: empty text"
                        + " fullScreenAiActive=" + fullScreenAiActive
                        + " finished=" + finished);
                return;
            }
            if (greetingReplaceable) {
                greetingReplaceable = false;
                String greetingText = getStageString(R.string.assistant_greeting_prompt);
                boolean removed = AssistantSceneStore.getInstance().removeActiveGreetingIfMatches(greetingText, greetingStableId);
                activeAnswerDeviceMsgId = null;
                LogUtil.i("assistant onAsrText migrate greeting slot"
                        + " removedFromStore=" + removed
                        + " stableId=" + greetingStableId
                        + " resetAnswerDeviceMsgId=true");
                greetingStableId = -1L;
                greetingDeviceMsgId = null;
            }
            int action;
            if (!questionMsgInited) {
                questionMsgInited = true;
                action = VNConstant.SttInfo.ActionType.NEW;
            } else {
                action = VNConstant.SttInfo.ActionType.UPDATE;
            }
            LogUtil.i("assistant onAsrText"
                    + " fullScreenAiActive=" + fullScreenAiActive
                    + " action=" + action
                    + " finished=" + finished
                    + " text=" + summarizeText(text));
            sendAssistantQuestionInfo(action, text, finished);
            AssistantSceneStore.getInstance().onQuestionText(text, finished);
            setUiState(new UiState(uiState.stageText, text, uiState.answerText, uiState.showWave));
        }

        @Override
        public void onAnswerText(@NonNull String text, boolean finished) {
            if (!pendingOpen) {
                LogUtil.i("assistant onAnswerText ignored: pendingOpen=false"
                        + " fullScreenAiActive=" + fullScreenAiActive
                        + " finished=" + finished
                        + " text=" + summarizeText(text));
                return;
            }
            if (currentStartMode == StartMode.pushToTalk && recordPressDown) {
                LogUtil.i("assistant onAnswerText ignored: press still down"
                        + " finished=" + finished
                        + " text=" + summarizeText(text));
                return;
            }
            if (!TextUtils.isEmpty(text)) {
                int action;
                if (!answerMsgInited) {
                    answerMsgInited = true;
                    action = VNConstant.SttInfo.ActionType.NEW;
                } else {
                    action = VNConstant.SttInfo.ActionType.UPDATE;
                }
                LogUtil.i("assistant onAnswerText"
                        + " fullScreenAiActive=" + fullScreenAiActive
                        + " action=" + action
                        + " finished=" + finished
                        + " text=" + summarizeText(text));
                sendAssistantAnswerInfo(action, text, finished);
                AssistantSceneStore.getInstance().onAnswerText(text, finished);
                setUiState(new UiState(uiState.stageText, uiState.questionText, text, false));
            }
            if (finished) {
                if (!answerMsgInited && TextUtils.isEmpty(text)) {
                    pendingCommandOnlyAck = true;
                    LogUtil.i("assistant answer finished without text -> pendingCommandOnlyAck=true"
                            + " dialogState=" + dialogState
                            + " startMode=" + currentStartMode
                            + " pressDown=" + recordPressDown);
                } else {
                    LogUtil.i("assistant answer finished"
                            + " hasText=" + (!TextUtils.isEmpty(text))
                            + " textLen=" + (text == null ? -1 : text.length())
                            + " dialogState=" + dialogState
                            + " startMode=" + currentStartMode);
                }
                answerFinished = true;
                setUiState(new UiState(getStageString(R.string.assistant_stage_finished), uiState.questionText, uiState.answerText, false));
            }
        }

        @Override
        public void onIntentMatched(@NonNull BailianAssistantSession.IntentPayload payload) {
            if (!pendingOpen) {
                return;
            }
            List<BailianAssistantSession.IntentInfo> infos = payload.intentInfos == null ? new ArrayList<>() : payload.intentInfos;
            IntentResult result = new IntentResult(
                    infos,
                    payload.commandsJson,
                    payload.query,
                    payload.rawExtraInfoJson,
                    payload.dialogId,
                    payload.roundId
            );
            for (IntentListener l : intentListeners) {
                l.onIntentMatched(result);
            }

            autoListenArmed = false;
            if (!recordPressDown && dialogState == ConvConstants.DialogState.DIALOG_LISTENING) {
                bailianSession.stopSpeech();
            }
            if (pendingCommandOnlyAck && !TextUtils.isEmpty(payload.commandsJson)) {
                pendingCommandOnlyAck = false;
                LogUtil.i("assistant command-only reply mode: will requestToRespond"
                        + " dialogId=" + payload.dialogId
                        + " roundId=" + payload.roundId
                        + " commandsLen=" + (payload.commandsJson == null ? -1 : payload.commandsJson.length())
                        + " query=" + payload.query);
                bgHandler.post(() -> handleCommandOnlyPayload(payload));
            }
            StringBuilder intentSb = new StringBuilder();
            for (int i = 0; i < infos.size(); i++) {
                BailianAssistantSession.IntentInfo it = infos.get(i);
                if (it == null) {
                    continue;
                }
                if (intentSb.length() > 0) {
                    intentSb.append(", ");
                }
                intentSb.append(it.domain).append("/").append(it.intent);
            }
            LogUtil.i("assistant intent matched"
                    + " dialogId=" + payload.dialogId
                    + " roundId=" + payload.roundId
                    + " query=" + payload.query
                    + " intents=[" + intentSb + "]"
                    + " commandsJson=" + payload.commandsJson
                    + " rawExtraInfo=" + payload.rawExtraInfoJson);
        }

        @Override
        public void onSpeechTimeout(long timeoutMs) {
            if (!pendingOpen) {
                return;
            }
            handleNoInput();
        }

        @Override
        public void onError(@NonNull String errorMessage) {
            if (!pendingOpen) {
                return;
            }
            LogUtil.w("assistant dialog error rawMsg=" + errorMessage);
            sendAssistantHintMessage(getStageString(R.string.assistant_speech_short_hint));
            setUiState(new UiState(getStageString(R.string.assistant_stage_ready), uiState.questionText, uiState.answerText, false));
        }
    };

    private void handleCommandOnlyPayload(@NonNull BailianAssistantSession.IntentPayload payload) {
        if (TextUtils.isEmpty(payload.commandsJson)) {
            bailianSession.requestToRespond("transcript", getStageString(R.string.assistant_no_command_text));
            return;
        }
        JSONArray commands;
        try {
            commands = new JSONArray(payload.commandsJson);
        } catch (Throwable t) {
            LogUtil.e("assistant parse commandsJson failed: " + t.getMessage());
            bailianSession.requestToRespond("transcript", getStageString(R.string.assistant_no_command_text));
            return;
        }
        if (commands.length() <= 0) {
            bailianSession.requestToRespond("transcript", getStageString(R.string.assistant_no_command_text));
            return;
        }

        CommandExecutionContext ctx = new CommandExecutionContext(payload.dialogId, payload.roundId, payload.query);
        for (int i = 0; i < commands.length(); i++) {
            ctx.incPending();
            JSONObject cmdObj = commands.optJSONObject(i);
            if (cmdObj == null) {
                ctx.addImmediateResult(buildRejectedResult(null, null, "指令为空"));
                continue;
            }
            String name = cmdObj.optString("name", null);
            String requestId = cmdObj.optString("command_request_id", null);
            JSONArray params = cmdObj.optJSONArray("params");
            handleSingleCommand(ctx, name, requestId, params);
        }
    }

    private void handleSingleCommand(@NonNull CommandExecutionContext ctx,
                                     @Nullable String name,
                                     @Nullable String requestId,
                                     @Nullable JSONArray params) {
        if (TextUtils.isEmpty(name)) {
            ctx.addImmediateResult(buildRejectedResult(null, requestId, "缺少指令名"));
            return;
        }
        if ("shutdown".equals(name)) {
            ctx.addImmediateResult(buildRejectedResult(name, requestId, "我还没有权限这么做。"));
            return;
        }
        if (!DeviceManager.getInstance().isDeviceConnected()) {
            ctx.addImmediateResult(buildRejectedResult(name, requestId, "设备未连接"));
            return;
        }

        switch (name) {
            case "quit":
            case "back":
                ctx.markReplyHandled();
                replyCloseThenRun(name, "即将为您退出。", () -> DeviceManager.getInstance().requestSendTouchEvent(VNConstant.TouchEvent.DOUBLE_TAP));
                ctx.addImmediateResult(buildDispatchedResult(name, requestId, "已发送退出指令"));
                return;
            case "open_photos":
                ctx.markReplyHandled();
                replyCloseThenRun(name, "即将为您打开相册。", this::requestOpenGalleryFromAssistant);
                ctx.addImmediateResult(buildDispatchedResult(name, requestId, "已发送打开相册指令"));
                return;
            case "open_prompter":
                ctx.markReplyHandled();
                replyCloseThenRun(name, "即将为您打开提词器。", this::requestOpenPrompterFromAssistant);
                ctx.addImmediateResult(buildDispatchedResult(name, requestId, "已发送打开提词器指令"));
                return;
            case "enable_realtime_translation":
                ctx.markReplyHandled();
                replyCloseThenRun(name, "即将为您打开实时翻译。", this::requestOpenTranslateFromAssistant);
                ctx.addImmediateResult(buildDispatchedResult(name, requestId, "已发送打开实时翻译指令"));
                return;
            case "check_battery":
                handleCheckBattery(ctx, name, requestId);
                return;
            case "set_brightness":
                handleSetBrightness(ctx, name, requestId, params);
                return;
            case "increase_brightness_default":
                handleAdjustBrightnessByStep(ctx, name, requestId, DEFAULT_BRIGHTNESS_STEP);
                return;
            case "decrease_brightness_default":
                handleAdjustBrightnessByStep(ctx, name, requestId, -DEFAULT_BRIGHTNESS_STEP);
                return;
            case "increase_brightness":
                handleAdjustBrightnessByParam(ctx, name, requestId, params, true);
                return;
            case "decrease_brightness":
                handleAdjustBrightnessByParam(ctx, name, requestId, params, false);
                return;
            default:
                ctx.addImmediateResult(buildRejectedResult(name, requestId, "暂不支持该指令"));
        }
    }

    private void replyCloseThenRun(@NonNull String cmdName, @NonNull String replyText, @NonNull Runnable deviceAction) {
        mainHandler.post(() -> {
            if (!pendingOpen) {
                LogUtil.w("assistant cmd ignored (assistant not open)"
                        + " cmd=" + cmdName
                        + " reply=" + replyText);
                return;
            }
            LogUtil.i("assistant cmd will reply+close+action"
                    + " cmd=" + cmdName
                    + " reply=" + replyText);
            bailianSession.requestToRespond("transcript", replyText);
            mainHandler.postDelayed(() -> {
                if (!pendingOpen) {
                    return;
                }
                onAssistantClose();
                mainHandler.postDelayed(() -> {
                    try {
                        deviceAction.run();
                    } catch (Throwable t) {
                        LogUtil.e("assistant cmd action failed cmd=" + cmdName + " err=" + t.getMessage());
                    }
                }, COMMAND_ACTION_AFTER_CLOSE_DELAY_MS);
            }, COMMAND_REPLY_BEFORE_CLOSE_DELAY_MS);
        });
    }

    private void requestOpenGalleryFromAssistant() {
        requestSetViewThenRun(VNConstant.View.GALLERY, () -> {
            Intent galleryIntent = new Intent(application, GalleryActivity.class);
            galleryIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            galleryIntent.addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT);
            galleryIntent.putExtra("ENTER_FROM_VENUS", true);
            application.startActivity(galleryIntent);
        });
    }

    private void requestOpenPrompterFromAssistant() {
        requestSetViewThenRun(VNConstant.View.PROMPTER, () -> {
            if (DeviceManager.getInstance().getBoundDeviceModel() == Constants.DEVICE_MODEL_H6) {
                Intent intent = new Intent(application, PrompterProService.class);
                intent.setAction(PrompterProService.ACTION_REMOTE_VIEW_PROMPTER);
                application.startService(intent);
                return;
            }
            Intent prompterIntent = new Intent(application, PrompterActivity.class);
            prompterIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            prompterIntent.addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT);
            prompterIntent.putExtra("ENTER_FROM_VENUS", true);
            application.startActivity(prompterIntent);
        });
    }

    private void requestOpenTranslateFromAssistant() {
        requestSetViewThenRun(VNConstant.View.TRANSLATE,
                () -> TranslateSceneController.startTranslate(application.getApplicationContext()));
    }

    private void requestSetViewThenRun(int view, @NonNull Runnable onSuccessAction) {
        DeviceManager.getInstance().requestSetView(view, new VNCommonCallBack<Void>() {
            @Override
            public void onDelivered() {
            }

            @Override
            public void onSuccess(Void unused) {
                mainHandler.post(onSuccessAction);
            }

            @Override
            public void onError(int code, String msg) {
                mainHandler.post(() -> handleSceneEnterFailure(view, code, msg));
            }
        });
    }

    private void handleSceneEnterFailure(int view, int code, @Nullable String msg) {
        LogUtil.w("assistant requestSetView failed"
                + " view=" + view
                + " code=" + code
                + " msg=" + msg);
        UserPromptHelper.showSetViewFailure(application.getApplicationContext(), "assistant.controller.setView", code, msg);
    }

    private void handleCheckBattery(@NonNull CommandExecutionContext ctx, @NonNull String name, @Nullable String requestId) {
        int battery = -1;
        try {
            battery = DeviceManager.getInstance().getBattery();
        } catch (Throwable ignored) {
        }
        if (battery >= 0) {
            ctx.addImmediateResult(buildSuccessResult(name, requestId, "当前电量 " + battery + "%"));
            return;
        }
        DeviceManager.getInstance().requestSystemStatus(new VNCommonCallBack<VNSystemStatus>() {
            @Override
            public void onDelivered() {
                LogUtil.d("assistant check_battery onDelivered");
            }

            @Override
            public void onSuccess(VNSystemStatus systemStatus) {
                int b = systemStatus == null ? -1 : systemStatus.getBattery();
                ctx.addAsyncResult(buildSuccessResult(name, requestId, b >= 0 ? ("当前电量 " + b + "%") : "当前电量未知"));
            }

            @Override
            public void onError(int code, String msg) {
                ctx.addAsyncResult(buildRejectedResult(name, requestId, "获取电量失败: " + code + " " + msg));
            }
        });
    }

    private void handleSetBrightness(@NonNull CommandExecutionContext ctx,
                                     @NonNull String name,
                                     @Nullable String requestId,
                                     @Nullable JSONArray params) {
        String raw = findParamValue(params, "number");
        if (TextUtils.isEmpty(raw)) {
            ctx.addImmediateResult(buildRejectedResult(name, requestId, "缺少亮度参数"));
            return;
        }
        Integer brightness = parseBrightnessValue(raw);
        if (brightness == null) {
            ctx.addImmediateResult(buildRejectedResult(name, requestId, "亮度参数不合法: " + raw));
            return;
        }
        int target = clampBrightness(brightness);
        ctx.markReplyHandled();
        replyCloseThenRun(name, "即将为您将亮度设置为 " + target + "。", () -> setBrightnessInternal(name, target));
        ctx.addImmediateResult(buildDispatchedResult(name, requestId, "已发送设置亮度指令"));
    }

    private void handleAdjustBrightnessByStep(@NonNull CommandExecutionContext ctx,
                                             @NonNull String name,
                                             @Nullable String requestId,
                                             int delta) {
        VNSystemConfig cached = null;
        try {
            cached = DeviceManager.getInstance().getCachedSystemConfig();
        } catch (Throwable ignored) {
        }
        Integer cachedBrightness = cached == null ? null : cached.getBrightness();
        if (cachedBrightness != null) {
            int current = clampBrightness(cachedBrightness);
            int target = clampBrightness(current + delta);
            ctx.markReplyHandled();
            String reply = delta >= 0 ? "即将为您调高亮度。" : "即将为您调低亮度。";
            replyCloseThenRun(name, reply, () -> setBrightnessInternal(name, target));
            ctx.addImmediateResult(buildDispatchedResult(name, requestId, "已发送调整亮度指令"));
            return;
        }

        DeviceManager.getInstance().requestSystemConfig(new VNCommonCallBack<VNSystemConfig>() {
            @Override
            public void onDelivered() {
                LogUtil.d("assistant getSystemConfig(brightness) onDelivered");
            }

            @Override
            public void onSuccess(VNSystemConfig systemConfig) {
                Integer currentObj = systemConfig == null ? null : systemConfig.getBrightness();
                int current = currentObj == null ? DEFAULT_BRIGHTNESS : clampBrightness(currentObj);
                int target = clampBrightness(current + delta);
                ctx.markReplyHandled();
                String reply = delta >= 0 ? "即将为您调高亮度。" : "即将为您调低亮度。";
                replyCloseThenRun(name, reply, () -> setBrightnessInternal(name, target));
                ctx.addAsyncResult(buildDispatchedResult(name, requestId, "已发送调整亮度指令"));
            }

            @Override
            public void onError(int code, String msg) {
                ctx.markReplyHandled();
                bailianSession.requestToRespond("transcript", "获取当前亮度失败。");
                ctx.addAsyncResult(buildRejectedResult(name, requestId, "获取当前亮度失败: " + code + " " + msg));
            }
        });
    }

    private void setBrightnessInternal(@NonNull String cmdName, int target) {
        DeviceManager.getInstance().requestSetBrightness(target, new VNCommonCallBack<Void>() {
            @Override
            public void onDelivered() {
                LogUtil.d("assistant setBrightness onDelivered"
                        + " cmd=" + cmdName
                        + " target=" + target);
            }

            @Override
            public void onSuccess(Void unused) {
                LogUtil.i("assistant setBrightness onSuccess"
                        + " cmd=" + cmdName
                        + " target=" + target);
                try {
                    DeviceManager.getInstance().requestSystemConfigRefresh();
                } catch (Throwable ignored) {
                }
            }

            @Override
            public void onError(int code, String msg) {
                LogUtil.i("assistant setBrightness onError"
                        + " cmd=" + cmdName
                        + " target=" + target
                        + " code=" + code
                        + " msg=" + msg);
            }
        });
    }

    private void handleAdjustBrightnessByParam(@NonNull CommandExecutionContext ctx,
                                              @NonNull String name,
                                              @Nullable String requestId,
                                              @Nullable JSONArray params,
                                              boolean increase) {
        String raw = findParamValue(params, "number");
        if (TextUtils.isEmpty(raw)) {
            handleAdjustBrightnessByStep(ctx, name, requestId, increase ? DEFAULT_BRIGHTNESS_STEP : -DEFAULT_BRIGHTNESS_STEP);
            return;
        }
        Integer delta = parseIntFromMixed(raw);
        if (delta == null) {
            ctx.addImmediateResult(buildRejectedResult(name, requestId, "亮度参数不合法: " + raw));
            return;
        }
        handleAdjustBrightnessByStep(ctx, name, requestId, increase ? delta : -delta);
    }

    @Nullable
    private static String findParamValue(@Nullable JSONArray params, @NonNull String paramName) {
        if (params == null || params.length() <= 0) {
            return null;
        }
        for (int i = 0; i < params.length(); i++) {
            JSONObject p = params.optJSONObject(i);
            if (p == null) {
                continue;
            }
            String n = p.optString("name", "");
            if (!paramName.equals(n)) {
                continue;
            }
            String norm = p.optString("normValue", null);
            if (!TextUtils.isEmpty(norm)) {
                return norm;
            }
            String v = p.optString("value", null);
            if (!TextUtils.isEmpty(v)) {
                return v;
            }
        }
        return null;
    }

    @Nullable
    private static Integer parseBrightnessValue(@NonNull String raw) {
        String s = raw.trim();
        if ("默认值".equals(s) || "默认".equals(s)) {
            return DEFAULT_BRIGHTNESS;
        }
        if (s.endsWith("%")) {
            Integer pct = parseIntFromMixed(s);
            if (pct == null) {
                return null;
            }
            int p = pct;
            if (p < 0) {
                p = 0;
            }
            if (p > 100) {
                p = 100;
            }
            int span = BRIGHTNESS_MAX - BRIGHTNESS_MIN;
            return BRIGHTNESS_MIN + Math.round(span * (p / 100f));
        }
        return parseIntFromMixed(s);
    }

    @Nullable
    private static Integer parseIntFromMixed(@Nullable String raw) {
        if (raw == null) {
            return null;
        }
        String s = raw.trim();
        if (s.isEmpty()) {
            return null;
        }
        StringBuilder sb = new StringBuilder();
        boolean seenSign = false;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (!seenSign && (c == '+' || c == '-')) {
                sb.append(c);
                seenSign = true;
                continue;
            }
            if (c >= '0' && c <= '9') {
                sb.append(c);
                seenSign = true;
            } else if (sb.length() > 0) {
                break;
            }
        }
        if (sb.length() == 0 || "+".contentEquals(sb) || "-".contentEquals(sb)) {
            return null;
        }
        try {
            return Integer.parseInt(sb.toString());
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static int clampBrightness(int brightness) {
        if (brightness < BRIGHTNESS_MIN) {
            return BRIGHTNESS_MIN;
        }
        if (brightness > BRIGHTNESS_MAX) {
            return BRIGHTNESS_MAX;
        }
        return brightness;
    }

    @NonNull
    private static JSONObject buildRejectedResult(@Nullable String name, @Nullable String requestId, @NonNull String reason) {
        JSONObject o = new JSONObject();
        try {
            o.put("name", name == null ? JSONObject.NULL : name);
            o.put("requestId", requestId == null ? JSONObject.NULL : requestId);
            o.put("decision", "REJECT");
            o.put("success", false);
            o.put("message", reason);
        } catch (Throwable ignored) {
        }
        return o;
    }

    @NonNull
    private static JSONObject buildDispatchedResult(@NonNull String name, @Nullable String requestId, @NonNull String message) {
        JSONObject o = new JSONObject();
        try {
            o.put("name", name);
            o.put("requestId", requestId == null ? JSONObject.NULL : requestId);
            o.put("decision", "EXECUTE");
            o.put("success", true);
            o.put("message", message);
        } catch (Throwable ignored) {
        }
        return o;
    }

    @NonNull
    private static JSONObject buildSuccessResult(@NonNull String name, @Nullable String requestId, @NonNull String message) {
        JSONObject o = new JSONObject();
        try {
            o.put("name", name);
            o.put("requestId", requestId == null ? JSONObject.NULL : requestId);
            o.put("decision", "EXECUTE");
            o.put("success", true);
            o.put("message", message);
        } catch (Throwable ignored) {
        }
        return o;
    }

    private final class CommandExecutionContext {
        @Nullable
        final String dialogId;
        @Nullable
        final String roundId;
        @Nullable
        final String query;
        final JSONArray results = new JSONArray();
        private int pending;
        private boolean finished = false;
        private boolean replyHandled = false;

        CommandExecutionContext(@Nullable String dialogId, @Nullable String roundId, @Nullable String query) {
            this.dialogId = dialogId;
            this.roundId = roundId;
            this.query = query;
            this.pending = 0;
        }

        synchronized void incPending() {
            pending++;
        }

        synchronized void markReplyHandled() {
            replyHandled = true;
        }

        void addImmediateResult(@NonNull JSONObject result) {
            addResult(result, false);
        }

        void addAsyncResult(@NonNull JSONObject result) {
            addResult(result, true);
        }

        private void addResult(@NonNull JSONObject result, boolean fromAsync) {
            synchronized (this) {
                if (finished) {
                    return;
                }
                results.put(result);
                pending--;
                LogUtil.i("assistant cmd result"
                        + " async=" + fromAsync
                        + " pending=" + pending
                        + " result=" + result);
                if (pending > 0) {
                    return;
                }
                finished = true;
            }

            String replyText = buildAssistantReply(results);
            if (TextUtils.isEmpty(replyText)) {
                replyText = "执行完成。";
            }
            LogUtil.i("assistant cmd report ready"
                    + " dialogId=" + dialogId
                    + " roundId=" + roundId
                    + " replyLen=" + replyText.length()
                    + " reply=" + replyText);
            synchronized (this) {
                if (replyHandled) {
                    LogUtil.i("assistant cmd report skipped (reply already handled)"
                            + " dialogId=" + dialogId
                            + " roundId=" + roundId);
                    return;
                }
            }
            bailianSession.requestToRespond("transcript", replyText);
        }
    }

    @NonNull
    private static String buildAssistantReply(@NonNull JSONArray results) {
        if (results.length() <= 0) {
            return "";
        }
        if (results.length() == 1) {
            JSONObject one = results.optJSONObject(0);
            if (one != null) {
                String msg = one.optString("message", "");
                if (!TextUtils.isEmpty(msg)) {
                    return msg;
                }
            }
        }
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < results.length(); i++) {
            JSONObject r = results.optJSONObject(i);
            if (r == null) {
                continue;
            }
            String name = r.optString("name", "");
            String msg = r.optString("message", "");
            if (TextUtils.isEmpty(name) && TextUtils.isEmpty(msg)) {
                continue;
            }
            if (sb.length() > 0) {
                sb.append("；");
            }
            if (!TextUtils.isEmpty(name)) {
                sb.append(name).append(": ");
            }
            sb.append(msg);
        }
        return sb.toString();
    }

    private void sendAssistantSttInfo(int area, int actionType, int msgType, @NonNull String transcribeStr, @NonNull String translateStr, boolean isFinal) {
        sendAssistantSttInfo(area, actionType, msgType, transcribeStr, translateStr, isFinal, null);
    }

    private void sendAssistantSttInfo(int area, int actionType, int msgType, @NonNull String transcribeStr, @NonNull String translateStr, boolean isFinal, @Nullable String msgId) {
        VNSttInfo sttInfo = new VNSttInfo();
        if (!TextUtils.isEmpty(msgId)) {
            sttInfo.setMsgId(msgId);
        }
        sttInfo.setArea(area);
        sttInfo.setActionType(actionType);
        sttInfo.setMsgType(msgType);
        sttInfo.setTranscribe(transcribeStr);
        sttInfo.setTranslate(translateStr);
        sttInfo.setIsFinal(isFinal ? 1 : 0);
        sttInfo.setCreatedAt(Utils.getTimezoneOffsetTimestampSeconds());
        mainHandler.post(() -> {
            if (fullScreenAiActive) {
                LogUtil.i("assistant remote sync -> updateSttInfo(AI)"
                        + " msgId=" + msgId
                        + " area=" + area
                        + " actionType=" + actionType
                        + " msgType=" + msgType
                        + " isFinal=" + isFinal
                        + " transcribe=" + summarizeText(transcribeStr)
                        + " translate=" + summarizeText(translateStr));
                if (isH6BoundDevice()) {
                    AssistantExtClient client = getAiExtClient();
                    boolean pushed = client != null && client.sendUpdateSttInfo(sttInfo);
                    LogUtil.i("assistant remote sync H6 aiExtClient pushed=" + pushed);
                    if (!pushed) {
                        LogUtil.w("assistant remote sync H6 aiExtClient unavailable");
                    }
                } else {
                    VNCommon.updateSttInfo(VNConstant.View.AI, sttInfo, null);
                }
                return;
            }
            if (!pendingOpen) {
                LogUtil.i("assistant remote sync skipped: pendingOpen=false"
                        + " msgId=" + msgId
                        + " area=" + area
                        + " actionType=" + actionType
                        + " msgType=" + msgType
                        + " isFinal=" + isFinal
                        + " transcribe=" + summarizeText(transcribeStr));
                return;
            }
            if (!floatingAssistantReady) {
                LogUtil.i("assistant remote sync queued for assistant"
                        + " msgId=" + msgId
                        + " queuedSize=" + pendingFloatingAssistantSttInfos.size()
                        + " area=" + area
                        + " actionType=" + actionType
                        + " msgType=" + msgType
                        + " isFinal=" + isFinal
                        + " transcribe=" + summarizeText(transcribeStr));
                if (pendingFloatingAssistantSttInfos.size() >= 50) {
                    pendingFloatingAssistantSttInfos.remove(0);
                }
                pendingFloatingAssistantSttInfos.add(sttInfo);
                return;
            }
            LogUtil.i("assistant remote sync -> updateAssistantSttInfo"
                    + " msgId=" + msgId
                    + " area=" + area
                    + " actionType=" + actionType
                    + " msgType=" + msgType
                    + " isFinal=" + isFinal
                    + " transcribe=" + summarizeText(transcribeStr));
            DeviceManager.getInstance().requestUpdateAssistantSttInfo(sttInfo, null);
        });
    }

    @NonNull
    private String ensureQuestionDeviceMsgId() {
        if (TextUtils.isEmpty(activeQuestionDeviceMsgId)) {
            activeQuestionDeviceMsgId = "assistant_q_" + System.currentTimeMillis();
        }
        return activeQuestionDeviceMsgId;
    }

    @NonNull
    private String ensureAnswerDeviceMsgId() {
        if (TextUtils.isEmpty(activeAnswerDeviceMsgId)) {
            activeAnswerDeviceMsgId = "assistant_a_" + System.currentTimeMillis();
        }
        return activeAnswerDeviceMsgId;
    }

    private void flushPendingRemoteSttInfos() {
        if (!pendingOpen) {
            return;
        }
        if (!floatingAssistantReady) {
            return;
        }
        if (pendingFloatingAssistantSttInfos.isEmpty()) {
            return;
        }
        ArrayList<VNSttInfo> toSend = new ArrayList<>(pendingFloatingAssistantSttInfos);
        pendingFloatingAssistantSttInfos.clear();
        mainHandler.postDelayed(() -> {
            if (!pendingOpen || !floatingAssistantReady) {
                return;
            }
            for (VNSttInfo info : toSend) {
                DeviceManager.getInstance().requestUpdateAssistantSttInfo(info, null);
            }
        }, 200);
    }

    private void onFloatingAssistantOpened(int token) {
        mainHandler.post(() -> {
            if (token != floatingAssistantOpenToken) {
                return;
            }
            LogUtil.i("assistant onFloatingAssistantOpened token=" + token);
            floatingAssistantReady = true;
            flushPendingRemoteSttInfos();
        });
    }

    private void onFloatingAssistantOpenFailed(int token) {
        mainHandler.post(() -> {
            if (token != floatingAssistantOpenToken) {
                return;
            }
            LogUtil.i("assistant onFloatingAssistantOpenFailed token=" + token);
            floatingAssistantReady = false;
            pendingFloatingAssistantSttInfos.clear();
        });
    }

    @NonNull
    private static String presentationModeName(int presentationMode) {
        switch (presentationMode) {
            case AssistantSceneSnapshot.MODE_DIALOG:
                return "dialog";
            case AssistantSceneSnapshot.MODE_ACTIVITY:
                return "activity";
            case AssistantSceneSnapshot.MODE_HEADLESS:
            default:
                return "headless";
        }
    }

    @NonNull
    private static String summarizeText(@Nullable String text) {
        if (TextUtils.isEmpty(text)) {
            return "\"\"";
        }
        String trimmed = text.replace('\n', ' ').replace('\r', ' ').trim();
        if (trimmed.length() > 80) {
            trimmed = trimmed.substring(0, 80) + "...";
        }
        return "\"" + trimmed + "\"(" + text.length() + ")";
    }

    private boolean isH6BoundDevice() {
        DeviceManager deviceManager = DeviceManager.peekInstance();
        if (deviceManager == null) {
            return false;
        }
        return deviceManager.getBoundDeviceModel() == Constants.DEVICE_MODEL_H6;
    }

    @Nullable
    private AssistantExtClient getAiExtClient() {
        if (!isH6BoundDevice()) {
            return null;
        }
        if (assistantExtClient != null && assistantExtClient.isRegistered()) {
            return assistantExtClient;
        }
        assistantExtClient = H6ClientProvider.getInstance().getAiClient(aiClientListener);
        return assistantExtClient;
    }

    private void releaseAiExtClient() {
        if (assistantExtClient == null) {
            return;
        }
        H6ClientProvider.getInstance().releaseAiClient(assistantExtClient);
        assistantExtClient = null;
    }

    private int resolveCurrentPresentationMode() {
        return fullScreenAiActive
                ? resolveFullScreenAiPresentationMode()
                : resolveFloatingAssistantPresentationMode();
    }

    private int resolveFullScreenAiPresentationMode() {
        if (assistantActivityForeground) {
            return AssistantSceneSnapshot.MODE_ACTIVITY;
        }
        return AssistantSceneSnapshot.MODE_HEADLESS;
    }

    private int resolveFloatingAssistantPresentationMode() {
        if (assistantActivityForeground) {
            return AssistantSceneSnapshot.MODE_ACTIVITY;
        }
        if (!isH6BoundDevice()) {
            return AssistantSceneSnapshot.MODE_HEADLESS;
        }
        HomeActivity activity = resumedHomeActivityRef.get();
        if (activity != null && !activity.isFinishing()) {
            return AssistantSceneSnapshot.MODE_DIALOG;
        }
        return AssistantSceneSnapshot.MODE_HEADLESS;
    }

    private boolean shouldShowBottomDialog() {
        return isH6BoundDevice()
                && !fullScreenAiActive
                && resolveFloatingAssistantPresentationMode() == AssistantSceneSnapshot.MODE_DIALOG;
    }
}
