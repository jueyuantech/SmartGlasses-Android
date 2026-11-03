package com.jueyuantech.glasses.scene.assistant;

import android.content.Context;
import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioTrack;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.text.TextUtils;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.alibaba.ty.conv.ConvConstants;
import com.alibaba.ty.conv.ConvEvent;
import com.jueyuantech.glasses.BuildConfig;
import com.jueyuantech.glasses.common.Constants;
import com.jueyuantech.glasses.device.DeviceManager;
import com.jueyuantech.glasses.util.LogUtil;
import com.jueyuantech.glasses.util.MmkvUtil;
import com.tongyi.multimodal_dialog.Constant;
import com.tongyi.multimodal_dialog.MultiModalDialog;
import com.tongyi.multimodal_dialog.data.IDialogCallback;
import com.tongyi.multimodal_dialog.data.TYError;
import com.tongyi.multimodal_dialog.data.request.MultiModalRequestParam;
import com.tongyi.multimodal_dialog.record.IRecorderCallback;
import com.tongyi.multimodal_dialog.record.TYAudioRecorder;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.Arrays;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.LinkedBlockingQueue;

final class BailianAssistantSession {
    private static final String LOG_PREFIX = "assistant session: ";
    private static final long AUTO_PRESS_NO_SPEECH_TIMEOUT_MS = 5000L;
    private static final String BAILIAN_URL = "wss://dashscope.aliyuncs.com/api-ws/v1/inference";
    private static final String BAILIAN_MODEL_ID = "multimodal-dialog";
    private static final String BAILIAN_TTS_VOICE = "longanlang_v3";
    private static final int BAILIAN_TTS_SAMPLE_RATE = 48000;
    private static final long CAPTURE_START_TIMEOUT_MS = 5000L;
    private static final int CAPTURE_BACKEND_PHONE_RECORDER = 0;
    private static final int CAPTURE_BACKEND_GLASSES = 1;
    private static final int ASSISTANT_CAPTURE_BACKEND = CAPTURE_BACKEND_GLASSES;
    // 百炼 SDK 内部 AEC 开关，不是 Android 系统音频 API。
    private static final boolean ASSISTANT_BAILIAN_INTERNAL_AEC_H3_ENABLED = true;
    // H6 走眼镜侧 NR 近讲收声，先关闭 SDK 内部 AEC，避免额外处理干扰。
    private static final boolean ASSISTANT_BAILIAN_INTERNAL_AEC_H6_ENABLED = false;
    static final class IntentInfo {
        @NonNull
        final String domain;
        @NonNull
        final String intent;

        IntentInfo(@NonNull String domain, @NonNull String intent) {
            this.domain = domain;
            this.intent = intent;
        }
    }

    static final class IntentPayload {
        @NonNull
        final List<IntentInfo> intentInfos;
        @Nullable
        final String commandsJson;
        @Nullable
        final String query;
        @Nullable
        final String rawExtraInfoJson;
        @Nullable
        final String dialogId;
        @Nullable
        final String roundId;

        IntentPayload(@NonNull List<IntentInfo> intentInfos,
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

    interface Listener {
        void onStartResult(boolean isSuccess, @Nullable String errorMessage);

        void onDialogStateChanged(@NonNull ConvConstants.DialogState state);

        void onAsrText(@NonNull String text, boolean finished);

        void onAnswerText(@NonNull String text, boolean finished);

        void onAnswerOutputCompleted();

        void onIntentMatched(@NonNull IntentPayload payload);

        void onSpeechTimeout(long timeoutMs);

        void onCaptureFirstAudioFrame();

        void onCaptureStartTimeout();

        void onAutoPressSpeechStarted();

        void onAutoPressNoSpeechTimeout();

        void onAutoPressReleaseTriggered();

        void onError(@NonNull String errorMessage);
    }

    private final Context appContext;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final Handler bgHandler;
    @Nullable
    private Context sessionContext;

    @Nullable
    private Listener listener;

    @Nullable
    private MultiModalDialog multiModalDialog;
    @Nullable
    private TYAudioRecorder audioRecorder;
    @Nullable
    private AssistantAudioCaptureBridge audioCaptureBridge;
    @Nullable
    private AssistantAudioFocusManager audioFocusManager;
    @Nullable
    private Pcm16AudioPlayer ttsPlayer;
    @NonNull
    private final AssistantOfflineVadEndpointDetector autoPressVadDetector = new AssistantOfflineVadEndpointDetector();
    private boolean autoPressSpeechDetected = false;
    private boolean autoPressNoSpeechTimeoutActive = false;
    @NonNull
    private final Runnable autoPressNoSpeechTimeoutRunnable = new Runnable() {
        @Override
        public void run() {
            if (!autoPressNoSpeechTimeoutActive || autoPressSpeechDetected) {
                return;
            }
            autoPressNoSpeechTimeoutActive = false;
            Listener l = listener;
            if (l != null) {
                l.onAutoPressNoSpeechTimeout();
            }
        }
    };

    private boolean destroyed = false;
    private boolean conversationReady = false;
    private boolean pendingStartSpeech = false;
    private boolean autoStartSpeechOnce = false;
    @NonNull
    private Constant.DialogMode dialogMode = Constant.DialogMode.TAP2TALK;
    // 用 sessionSeq 过滤旧会话的异步回调，避免 stop->start 太快时 UI/状态被旧事件污染。
    private int sessionSeq = 0;
    private volatile int activeSessionSeq = 0;
    @Nullable
    private String taskId;
    @Nullable
    private String lastIntentRoundId;
    private boolean captureFirstAudioFrameDelivered = false;
    private boolean waitingCaptureFirstAudioFrame = false;
    private final Runnable captureStartTimeoutRunnable = new Runnable() {
        @Override
        public void run() {
            if (destroyed || !waitingCaptureFirstAudioFrame) {
                return;
            }
            waitingCaptureFirstAudioFrame = false;
            Listener l = listener;
            if (l != null) {
                l.onCaptureStartTimeout();
            }
        }
    };

    BailianAssistantSession(@NonNull Context appContext, @NonNull Handler bgHandler) {
        this.appContext = appContext.getApplicationContext();
        this.bgHandler = bgHandler;
    }

    void setListener(@Nullable Listener listener) {
        this.listener = listener;
    }

    void updateSessionContext(@NonNull Context context) {
        this.sessionContext = context;
    }

    boolean isTtsEnabled() {
        int value = (int) MmkvUtil.decode(Constants.MMKV_ASSISTANT_TTS_KEY, Constants.ASSISTANT_TTS_DEFAULT);
        return value == Constants.ASSISTANT_TTS_ENABLED;
    }

    boolean canReuse(@NonNull Constant.DialogMode dialogMode) {
        return !destroyed
                && multiModalDialog != null
                && this.dialogMode == dialogMode;
    }

    void stopTtsPlaybackIfNeeded() {
        if (!isTtsEnabled()) {
            Pcm16AudioPlayer player = ttsPlayer;
            if (player != null) {
                try {
                    player.stop(true);
                } catch (Throwable ignored) {
                }
            }
        }
    }

    void start(@NonNull Context context, @NonNull Constant.DialogMode dialogMode, boolean autoStartSpeechOnce) {
        this.sessionContext = context;
        this.autoStartSpeechOnce = autoStartSpeechOnce;
        this.dialogMode = dialogMode;
        mainHandler.post(() -> startInternal(dialogMode));
    }

    void startSpeech() {
        mainHandler.post(() -> {
            if (destroyed) {
                return;
            }
            if (!conversationReady) {
                pendingStartSpeech = true;
                return;
            }
            MultiModalDialog dialog = multiModalDialog;
            if (dialog == null) {
                pendingStartSpeech = true;
                return;
            }
            startAudioInputIfPossible();
            dialog.startSpeech();
        });
    }

    void stopSpeech() {
        mainHandler.post(() -> {
            MultiModalDialog dialog = multiModalDialog;
            if (dialog == null) {
                return;
            }
            stopAutoPressReleaseDetection();
            dialog.stopSpeech();
            stopAudioInputIfPossible();
        });
    }

    void interrupt() {
        mainHandler.post(() -> {
            MultiModalDialog dialog = multiModalDialog;
            if (dialog == null) {
                return;
            }
            // Treat interrupt as ending the current speech-input round so the
            // next startSpeech can deliver a fresh first-audio-frame callback.
            stopAutoPressReleaseDetection();
            stopAudioInputIfPossible();
            dialog.interrupt();
        });
    }

    void startAutoPressReleaseDetection() {
        runOnMainThread(() -> {
            if (autoPressVadDetector.isStarted()) {
                return;
            }
            cancelAutoPressNoSpeechTimeout();
            autoPressSpeechDetected = false;
            autoPressNoSpeechTimeoutActive = false;
            boolean started = autoPressVadDetector.start(createAutoPressVadListener(), false);
            if (started) {
                autoPressNoSpeechTimeoutActive = true;
                scheduleAutoPressNoSpeechTimeout();
            }
        });
    }

    void confirmAutoPressSpeechDetected() {
        runOnMainThread(() -> {
            if (autoPressSpeechDetected) {
                return;
            }
            autoPressSpeechDetected = true;
            autoPressNoSpeechTimeoutActive = false;
            cancelAutoPressNoSpeechTimeout();
        });
    }

    void restartAutoPressReleaseDetectionAfterSpeechConfirmed() {
        runOnMainThread(() -> {
            cancelAutoPressNoSpeechTimeout();
            autoPressNoSpeechTimeoutActive = false;
            if (autoPressVadDetector.isStarted()) {
                autoPressVadDetector.stop();
            }
            autoPressVadDetector.start(createAutoPressVadListener(), true);
        });
    }

    void stopAutoPressReleaseDetection() {
        runOnMainThread(() -> {
            cancelAutoPressNoSpeechTimeout();
            autoPressSpeechDetected = false;
            autoPressNoSpeechTimeoutActive = false;
            if (!autoPressVadDetector.isStarted()) {
                return;
            }
            autoPressVadDetector.stop();
        });
    }

    private void scheduleAutoPressNoSpeechTimeout() {
        mainHandler.removeCallbacks(autoPressNoSpeechTimeoutRunnable);
        mainHandler.postDelayed(autoPressNoSpeechTimeoutRunnable, AUTO_PRESS_NO_SPEECH_TIMEOUT_MS);
    }

    private void cancelAutoPressNoSpeechTimeout() {
        mainHandler.removeCallbacks(autoPressNoSpeechTimeoutRunnable);
    }

    private void runOnMainThread(@NonNull Runnable action) {
        if (Looper.myLooper() == mainHandler.getLooper()) {
            action.run();
            return;
        }
        mainHandler.post(action);
    }

    @NonNull
    private AssistantOfflineVadEndpointDetector.Listener createAutoPressVadListener() {
        return new AssistantOfflineVadEndpointDetector.Listener() {
            @Override
            public void onSpeechStarted() {
                Listener l = listener;
                if (l != null) {
                    mainHandler.post(l::onAutoPressSpeechStarted);
                }
            }

            @Override
            public void onSpeechEnded() {
                Listener l = listener;
                if (l != null) {
                    mainHandler.post(l::onAutoPressReleaseTriggered);
                }
            }
        };
    }

    void requestToRespond(@NonNull String type, @NonNull String text) {
        requestToRespond(type, text, null);
    }

    void requestToRespond(@NonNull String type, @NonNull String text, @Nullable JSONObject parameters) {
        mainHandler.post(() -> {
            if (destroyed) {
                return;
            }
            MultiModalDialog dialog = multiModalDialog;
            if (dialog == null) {
                return;
            }
            try {
                dialog.requestToRespond(type, text, parameters);
            } catch (Throwable t) {
                LogUtil.e(LOG_PREFIX + "requestToRespond failed: " + t.getMessage());
            }
        });
    }

    void stopAndDestroy() {
        mainHandler.post(this::stopAndDestroyInternal);
    }

    private void stopAndDestroyInternal() {
        destroyed = true;
        conversationReady = false;
        pendingStartSpeech = false;
        autoStartSpeechOnce = false;
        lastIntentRoundId = null;
        sessionContext = null;
        resetCaptureStartState();
        stopAutoPressReleaseDetection();

        if (audioRecorder != null) {
            try {
                audioRecorder.pause();
            } catch (Throwable ignored) {
            }
        }
        audioRecorder = null;

        if (audioCaptureBridge != null) {
            try {
                audioCaptureBridge.release();
            } catch (Throwable ignored) {
            }
        }
        audioCaptureBridge = null;

        if (audioFocusManager != null) {
            try {
                audioFocusManager.release();
            } catch (Throwable ignored) {
            }
            audioFocusManager = null;
        }

        if (ttsPlayer != null) {
            try {
                ttsPlayer.stop(true);
                ttsPlayer.release();
            } catch (Throwable ignored) {
            }
        }
        ttsPlayer = null;

        if (multiModalDialog != null) {
            try {
                multiModalDialog.stop();
            } catch (Throwable ignored) {
            }
            try {
                multiModalDialog.destroy();
            } catch (Throwable ignored) {
            }
        }
        multiModalDialog = null;
        taskId = null;
    }

    private void startInternal(@NonNull Constant.DialogMode dialogMode) {
        try {
            destroyed = false;

            if (TextUtils.isEmpty(BuildConfig.PROP_BAILIAN_API_KEY)
                    || TextUtils.isEmpty(BuildConfig.PROP_BAILIAN_WORKSPACE_ID)
                    || TextUtils.isEmpty(BuildConfig.PROP_BAILIAN_APP_ID)) {
                Listener l = listener;
                if (l != null) {
                    l.onStartResult(false, "Bailian credentials missing in local.properties");
                }
                return;
            }

            stopAndDestroyInternal();
            destroyed = false;
            int seq = ++sessionSeq;
            activeSessionSeq = seq;

            taskId = UUID.randomUUID().toString().replace("-", "");
            conversationReady = false;
            pendingStartSpeech = false;
            lastIntentRoundId = null;
            resetCaptureStartState();

            MultiModalDialog.wsUseInternalAEC = shouldEnableBailianInternalAec();

            Context ctx = sessionContext != null ? sessionContext : appContext;
            LogUtil.i(LOG_PREFIX + "capture backend"
                    + " backend=" + describeCaptureBackend()
                    + " deviceModel=" + DeviceManager.getInstance().getBoundDeviceModel()
                    + " bailianAec=" + MultiModalDialog.wsUseInternalAEC);
            MultiModalDialog dialog = new MultiModalDialog(
                    ctx,
                    BAILIAN_URL,
                    Constant.ChainMode.WEBSOCKET,
                    BuildConfig.PROP_BAILIAN_WORKSPACE_ID,
                    BuildConfig.PROP_BAILIAN_APP_ID,
                    dialogMode
            );
            if (!TextUtils.isEmpty(BAILIAN_MODEL_ID)) {
                dialog.setModel(BAILIAN_MODEL_ID);
            }
            dialog.setDialogTimeout(10 * 1000);

            multiModalDialog = dialog;

            int sr = BAILIAN_TTS_SAMPLE_RATE;
            if (sr <= 0) {
                sr = 48000;
            }
            ttsPlayer = new Pcm16AudioPlayer(sr, () -> mainHandler.post(() -> {
                if (!isSessionActive(seq)) {
                    return;
                }
                Listener l = listener;
                if (l != null) {
                    l.onAnswerOutputCompleted();
                }
            }));

            if (usesGlassesCaptureBackend()) {
                audioCaptureBridge = new AssistantAudioCaptureBridge(ctx, new AssistantAudioCaptureBridge.Listener() {
                    @Override
                    public void onCaptureFirstAudioFrame() {
                        notifyCaptureFirstAudioFrame();
                    }

                    @Override
                    public void onAudioFrame(@NonNull byte[] pcm) {
                        forwardAudioFrame(pcm, pcm.length);
                    }

                    @Override
                    public void onCaptureError(@NonNull String message) {
                        mainHandler.post(() -> {
                            if (destroyed) {
                                return;
                            }
                            Listener l = listener;
                            if (l != null) {
                                l.onError(message);
                            }
                        });
                    }
                });
            } else {
                audioRecorder = new TYAudioRecorder("", ctx, audioRecorderCallback, 7);
                try {
                    audioRecorder.pause();
                } catch (Throwable t) {
                    LogUtil.e("bailian audioRecorder pause failed: " + t.getMessage());
                }
                // 手机录音机采集路径同样需要暂停后台音乐。
                audioFocusManager = new AssistantAudioFocusManager(
                        ctx, this::stopAudioInputIfPossible);
            }

            dialog.createConversation(buildRequestParams(), createDialogCallback(seq));
            dialog.start(BuildConfig.PROP_BAILIAN_API_KEY, "", taskId);
        } catch (Throwable t) {
            LogUtil.e("bailian startInternal crashed: " + t.getMessage());
            Listener l = listener;
            if (l != null) {
                l.onStartResult(false, t.getMessage());
            }
        }
    }

    private MultiModalRequestParam buildRequestParams() {
        String deviceName = Settings.Secure.getString(appContext.getContentResolver(), Settings.Secure.ANDROID_ID);
        if (TextUtils.isEmpty(deviceName)) {
            deviceName = "unknown";
        }

        MultiModalRequestParam.UpStream upStream = MultiModalRequestParam.UpStream.builder()
                .type("AudioAndVideo")
                .build();

        MultiModalRequestParam.DownStream downStream = MultiModalRequestParam.DownStream.builder()
                .voice(BAILIAN_TTS_VOICE)
                .sampleRate(BAILIAN_TTS_SAMPLE_RATE)
                .build();

        MultiModalRequestParam.ClientInfo clientInfo = MultiModalRequestParam.ClientInfo.builder()
                .device(MultiModalRequestParam.ClientInfo.Device.builder().uuid(deviceName).build())
                .userId("default")
                .build();

        return MultiModalRequestParam.builder()
                .clientInfo(clientInfo)
                .upStream(upStream)
                .downStream(downStream)
                .build();
    }

    private IDialogCallback createDialogCallback(int seq) {
        return new IDialogCallback() {
            @Override
            public void onStartResult(boolean isSuccess, TYError errorInfo) {
                mainHandler.post(() -> {
                    if (!isSessionActive(seq)) {
                        return;
                    }
                    Listener l = listener;
                    if (l == null) {
                        return;
                    }
                    String msg = errorInfo != null ? errorInfo.getMessage() : null;
                    l.onStartResult(isSuccess, msg);
                });
            }

            @Override
            public void onConvStateChangedCallback(@NonNull ConvConstants.DialogState state) {
                mainHandler.post(() -> {
                    if (!isSessionActive(seq)) {
                        return;
                    }
                    if (BailianAssistantSession.this.dialogMode != Constant.DialogMode.PUSH2TALK) {
                        if (state == ConvConstants.DialogState.DIALOG_LISTENING) {
                            startAudioInputIfPossible();
                        } else {
                            stopAudioInputIfPossible();
                        }
                    }
                    Listener l = listener;
                    if (l != null) {
                        l.onDialogStateChanged(state);
                    }
                });
            }

            @Override
            public void onConvEventCallback(@Nullable ConvEvent event) {
                if (event == null) {
                    return;
                }
                bgHandler.post(() -> handleConvEvent(seq, event));
            }

            @Override
            public void onSynthesizedSpeech(@NonNull byte[] bytes) {
                bgHandler.post(() -> {
                    if (!isSessionActive(seq)) {
                        return;
                    }
                    if (!isTtsEnabled()) {
                        Pcm16AudioPlayer player = ttsPlayer;
                        if (player != null) {
                            try {
                                player.stop(true);
                            } catch (Throwable ignored) {
                            }
                        }
                        return;
                    }
                    Pcm16AudioPlayer player = ttsPlayer;
                    if (player == null) {
                        return;
                    }
                    player.tryPlay();
                    player.enqueue(bytes);
                });
            }

            @Override
            public void onErrorReceived(@NonNull TYError errorInfo) {
                String msg = errorInfo.getMessage();
                if (msg == null) {
                    msg = "unknown";
                }
                String finalMsg = msg;
                mainHandler.post(() -> {
                    if (!isSessionActive(seq)) {
                        return;
                    }
                    Listener l = listener;
                    if (l != null) {
                        l.onError(finalMsg);
                    }
                });
            }

            @Override
            public void onKeyWordSpotted(@NonNull String word, @NonNull Constant.KeyWordsType type) {
            }

            @Override
            public void onSpeechTimeout(long timeout) {
                mainHandler.post(() -> {
                    if (!isSessionActive(seq)) {
                        return;
                    }
                    Listener l = listener;
                    if (l != null) {
                        l.onSpeechTimeout(timeout);
                    }
                });
            }

            @Override
            public void onInterruptResult(boolean isSuccess, @Nullable TYError errorInfo) {
                if (!isSuccess) {
                    return;
                }
                bgHandler.post(() -> {
                    if (!isSessionActive(seq)) {
                        return;
                    }
                    Pcm16AudioPlayer player = ttsPlayer;
                    if (player != null) {
                        player.stop(true);
                    }
                });
            }

            @Override
            public void onReadyToSpeech(@NonNull String dialogId) {
                mainHandler.post(() -> {
                    if (!isSessionActive(seq)) {
                        return;
                    }
                    conversationReady = true;

                    if (pendingStartSpeech || autoStartSpeechOnce) {
                        pendingStartSpeech = false;
                        autoStartSpeechOnce = false;
                        startAudioInputIfPossible();
                        MultiModalDialog dialog = multiModalDialog;
                        if (dialog != null) {
                            dialog.startSpeech();
                        }
                    }
                });
            }

            @Override
            public void onConvSoundLevelCallback(float audioLevel, @NonNull Constant.TYVolumeSourceType audioType) {
            }

            @Override
            public void onGotRenderView(@NonNull android.view.SurfaceView renderView) {
            }

            @Override
            public void onDebugInfoTrack(int level, @NonNull Constant.TYDebugInfoType debugInfoType, @NonNull String debugInfo) {
            }

            @Override
            public void onPlaybackAudioData(@NonNull byte[] bytes) {
            }
        };
    }

    private void handleConvEvent(int seq, @NonNull ConvEvent event) {
        if (!isSessionActive(seq)) {
            return;
        }
        switch (event.getEventType()) {
            case EVENT_CONVERSATION_STARTED:
                return;
            case EVENT_HUMAN_SPEAKING_DETAIL: {
                PairTextDetail detail = parseTextDetail(event.getResponse());
                if (detail == null) {
                    return;
                }
                String text = detail.text;
                boolean finished = detail.finished;
                mainHandler.post(() -> {
                    Listener l = listener;
                    if (l != null) {
                        l.onAsrText(text, finished);
                    }
                });
                return;
            }
            case EVENT_RESPONDING_DETAIL: {
                PairTextDetail detail = parseTextDetail(event.getResponse());
                if (detail != null) {
                    String text = detail.text;
                    boolean finished = detail.finished;
                    mainHandler.post(() -> {
                        Listener l = listener;
                        if (l != null) {
                            l.onAnswerText(text, finished);
                        }
                    });
                }
                maybeParseIntent(event.getResponse());
                return;
            }
            case EVENT_DATA_OUTPUT_STARTED: {
                Pcm16AudioPlayer player = ttsPlayer;
                if (player != null) {
                    player.play();
                }
                return;
            }
            case EVENT_DATA_OUTPUT_COMPLETED: {
                Pcm16AudioPlayer player = ttsPlayer;
                if (isTtsEnabled() && player != null) {
                    player.markFinished();
                } else {
                    mainHandler.post(() -> {
                        if (!isSessionActive(seq)) {
                            return;
                        }
                        Listener l = listener;
                        if (l != null) {
                            l.onAnswerOutputCompleted();
                        }
                    });
                }
                return;
            }
            default:
        }
    }

    private boolean isSessionActive(int seq) {
        return !destroyed && seq == activeSessionSeq;
    }

    private static final class PairTextDetail {
        @NonNull
        final String text;
        final boolean finished;

        PairTextDetail(@NonNull String text, boolean finished) {
            this.text = text;
            this.finished = finished;
        }
    }

    @Nullable
    private PairTextDetail parseTextDetail(@Nullable String response) {
        if (TextUtils.isEmpty(response)) {
            return null;
        }
        try {
            JSONObject payload = new JSONObject(response).optJSONObject("payload");
            if (payload == null) {
                return null;
            }
            JSONObject output = payload.optJSONObject("output");
            if (output == null) {
                return null;
            }
            String text = output.optString("text", "");
            boolean finished = output.optBoolean("finished", false);
            return new PairTextDetail(text, finished);
        } catch (Throwable t) {
            LogUtil.e("parseTextDetail failed: " + t.getMessage());
            return null;
        }
    }

    private void maybeParseIntent(@Nullable String response) {
        if (TextUtils.isEmpty(response)) {
            return;
        }
        try {
            JSONObject root = new JSONObject(response);
            JSONObject payload = root.optJSONObject("payload");
            if (payload == null) {
                return;
            }
            JSONObject output = payload.optJSONObject("output");
            if (output == null) {
                return;
            }
            String roundId = output.optString("round_id", null);
            if (!TextUtils.isEmpty(roundId) && TextUtils.equals(roundId, lastIntentRoundId)) {
                return;
            }

            Object extraInfoObj = output.opt("extra_info");
            JSONObject extraInfo;
            if (extraInfoObj instanceof JSONObject) {
                extraInfo = (JSONObject) extraInfoObj;
            } else if (extraInfoObj instanceof String) {
                String s = (String) extraInfoObj;
                if (TextUtils.isEmpty(s)) {
                    return;
                }
                extraInfo = new JSONObject(s);
            } else {
                return;
            }

            List<IntentInfo> intentInfos = new ArrayList<>();
            JSONObject agentInfo = extraInfo.optJSONObject("agent_info");
            if (agentInfo != null) {
                JSONArray intentArr = agentInfo.optJSONArray("intent_infos");
                if (intentArr != null) {
                    for (int i = 0; i < intentArr.length(); i++) {
                        JSONObject it = intentArr.optJSONObject(i);
                        if (it == null) {
                            continue;
                        }
                        String domain = it.optString("domain", "");
                        String intent = it.optString("intent", "");
                        if (!TextUtils.isEmpty(domain) || !TextUtils.isEmpty(intent)) {
                            intentInfos.add(new IntentInfo(domain, intent));
                        }
                    }
                }
            }

            String commands = extraInfo.optString("commands", null);
            String query = extraInfo.optString("query", null);
            if (intentInfos.isEmpty() && TextUtils.isEmpty(commands)) {
                return;
            }

            lastIntentRoundId = roundId;
            String dialogId = output.optString("dialog_id", null);
            LogUtil.i(LOG_PREFIX + "intent parsed"
                    + " dialogId=" + dialogId
                    + " roundId=" + roundId
                    + " intents=" + intentInfos.size()
                    + " commandsLen=" + (commands == null ? -1 : commands.length())
                    + " query=" + query
                    + " activeSeq=" + activeSessionSeq);
            String rawExtraInfo = extraInfo.toString();
            IntentPayload payloadResult = new IntentPayload(intentInfos, commands, query, rawExtraInfo, dialogId, roundId);
            mainHandler.post(() -> {
                Listener l = listener;
                if (l != null) {
                    l.onIntentMatched(payloadResult);
                }
            });
        } catch (JSONException e) {
            LogUtil.e("parse intent json failed: " + e.getMessage());
        }
    }

    private final IRecorderCallback audioRecorderCallback = new IRecorderCallback() {
        @Override
        public void onRecorderStart() {
        }

        @Override
        public void onRecorderStop() {
        }

        @Override
        public int onRecorderData(byte[] data, int len, boolean firstPack) {
            if (len > 0 && (firstPack || !captureFirstAudioFrameDelivered)) {
                notifyCaptureFirstAudioFrame();
            }
            forwardAudioFrame(data, len);
            return 0;
        }

        @Override
        public void onRecordStateChanged(TYAudioRecorder.RecordState state) {
        }
    };

    private void resumeRecorderIfPossible() {
        TYAudioRecorder recorder = audioRecorder;
        if (recorder == null) {
            return;
        }
        try {
            recorder.resume();
        } catch (Throwable ignored) {
        }
    }

    private void pauseRecorderIfPossible() {
        TYAudioRecorder recorder = audioRecorder;
        if (recorder == null) {
            return;
        }
        try {
            recorder.pause();
        } catch (Throwable ignored) {
        }
    }

    private void startAudioInputIfPossible() {
        beginCaptureStartWatchIfNeeded();
        if (usesGlassesCaptureBackend()) {
            AssistantAudioCaptureBridge bridge = audioCaptureBridge;
            if (bridge != null) {
                bridge.startCapture();
            }
            return;
        }
        AssistantAudioFocusManager focusManager = audioFocusManager;
        if (focusManager != null) {
            focusManager.acquire();
        }
        resumeRecorderIfPossible();
    }

    private void stopAudioInputIfPossible() {
        resetCaptureStartState();
        if (usesGlassesCaptureBackend()) {
            AssistantAudioCaptureBridge bridge = audioCaptureBridge;
            if (bridge != null) {
                bridge.stopCapture();
            }
            return;
        }
        pauseRecorderIfPossible();
        AssistantAudioFocusManager focusManager = audioFocusManager;
        if (focusManager != null) {
            focusManager.release();
        }
    }

    private boolean usesGlassesCaptureBackend() {
        return ASSISTANT_CAPTURE_BACKEND == CAPTURE_BACKEND_GLASSES;
    }

    private void beginCaptureStartWatchIfNeeded() {
        if (captureFirstAudioFrameDelivered || waitingCaptureFirstAudioFrame) {
            return;
        }
        waitingCaptureFirstAudioFrame = true;
        mainHandler.removeCallbacks(captureStartTimeoutRunnable);
        mainHandler.postDelayed(captureStartTimeoutRunnable, CAPTURE_START_TIMEOUT_MS);
    }

    private void cancelCaptureStartWatch() {
        waitingCaptureFirstAudioFrame = false;
        mainHandler.removeCallbacks(captureStartTimeoutRunnable);
    }

    private void resetCaptureStartState() {
        captureFirstAudioFrameDelivered = false;
        cancelCaptureStartWatch();
    }

    private void notifyCaptureFirstAudioFrame() {
        if (captureFirstAudioFrameDelivered) {
            return;
        }
        captureFirstAudioFrameDelivered = true;
        cancelCaptureStartWatch();
        Listener l = listener;
        if (l != null) {
            mainHandler.post(l::onCaptureFirstAudioFrame);
        }
    }

    private boolean shouldEnableBailianInternalAec() {
        int deviceModel = DeviceManager.getInstance().getBoundDeviceModel();
        if (deviceModel == Constants.DEVICE_MODEL_H6) {
            return ASSISTANT_BAILIAN_INTERNAL_AEC_H6_ENABLED;
        }
        return ASSISTANT_BAILIAN_INTERNAL_AEC_H3_ENABLED;
    }

    @NonNull
    private String describeCaptureBackend() {
        return usesGlassesCaptureBackend() ? "glasses_capture" : "phone_recorder";
    }

    private void forwardAudioFrame(@NonNull byte[] data, int len) {
        autoPressVadDetector.acceptAudio(data, len);
        MultiModalDialog dialog = multiModalDialog;
        if (dialog != null) {
            byte[] payload = data;
            if (len > 0 && len < data.length) {
                payload = Arrays.copyOf(data, len);
            }
            dialog.sendAudioData(payload);
        }
    }

    private static final class Pcm16AudioPlayer {
        private enum State {
            idle,
            playing,
            released
        }

        private final LinkedBlockingQueue<byte[]> queue = new LinkedBlockingQueue<>();
        @Nullable
        private final Runnable onPlaybackCompleted;
        private final int sampleRate;
        private final int minBufferSize;
        private final Thread playerThread;
        private volatile State state = State.idle;
        private volatile boolean finished = false;
        @Nullable
        private AudioTrack audioTrack;

        Pcm16AudioPlayer(int sampleRate, @Nullable Runnable onPlaybackCompleted) {
            this.sampleRate = sampleRate;
            this.onPlaybackCompleted = onPlaybackCompleted;
            this.minBufferSize = AudioTrack.getMinBufferSize(
                    sampleRate,
                    AudioFormat.CHANNEL_OUT_MONO,
                    AudioFormat.ENCODING_PCM_16BIT
            ) * 2;

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                AudioAttributes attrs = new AudioAttributes.Builder()
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .build();
                AudioFormat fmt = new AudioFormat.Builder()
                        .setSampleRate(sampleRate)
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                        .build();
                audioTrack = new AudioTrack.Builder()
                        .setAudioAttributes(attrs)
                        .setAudioFormat(fmt)
                        .setBufferSizeInBytes(minBufferSize)
                        .build();
            } else {
                audioTrack = new AudioTrack(
                        AudioManager.STREAM_MUSIC,
                        sampleRate,
                        AudioFormat.CHANNEL_OUT_MONO,
                        AudioFormat.ENCODING_PCM_16BIT,
                        minBufferSize,
                        AudioTrack.MODE_STREAM
                );
            }

            playerThread = new Thread(this::loop, "BailianTtsPlayer");
            playerThread.setDaemon(true);
            playerThread.start();
        }

        void play() {
            if (state == State.released) {
                return;
            }
            finished = false;
            state = State.playing;
            AudioTrack at = audioTrack;
            if (at != null) {
                try {
                    at.play();
                } catch (Throwable ignored) {
                }
            }
        }

        void tryPlay() {
            if (state != State.playing) {
                play();
            }
        }

        void enqueue(@NonNull byte[] pcm16) {
            if (state != State.playing) {
                return;
            }
            queue.offer(pcm16);
        }

        void markFinished() {
            finished = true;
        }

        void stop(boolean clear) {
            if (state == State.released) {
                return;
            }
            state = State.idle;
            finished = false;
            if (clear) {
                queue.clear();
            }
            AudioTrack at = audioTrack;
            if (at != null) {
                try {
                    at.pause();
                    at.flush();
                } catch (Throwable ignored) {
                }
            }
        }

        void release() {
            state = State.released;
            finished = false;
            queue.clear();
            AudioTrack at = audioTrack;
            audioTrack = null;
            if (at != null) {
                try {
                    at.stop();
                } catch (Throwable ignored) {
                }
                try {
                    at.release();
                } catch (Throwable ignored) {
                }
            }
        }

        private void loop() {
            android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_URGENT_AUDIO);
            while (state != State.released) {
                if (state != State.playing) {
                    sleepQuietly(20);
                    continue;
                }
                byte[] data = queue.poll();
                if (data == null) {
                    if (finished) {
                        stop(true);
                        Runnable callback = onPlaybackCompleted;
                        if (callback != null && state != State.released) {
                            try {
                                callback.run();
                            } catch (Throwable ignored) {
                            }
                        }
                    } else {
                        sleepQuietly(10);
                    }
                    continue;
                }
                AudioTrack at = audioTrack;
                if (at == null) {
                    continue;
                }
                try {
                    int written = at.write(data, 0, data.length);
                    if (written < 0) {
                        LogUtil.e("AudioTrack write failed: " + written);
                    }
                } catch (Throwable t) {
                    LogUtil.e("AudioTrack write exception: " + t.getMessage());
                }
            }
        }

        private static void sleepQuietly(long ms) {
            try {
                Thread.sleep(ms);
            } catch (InterruptedException ignored) {
            }
        }
    }
}
