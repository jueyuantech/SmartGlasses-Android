package com.jueyuantech.glasses.scene.assistant;

import android.content.Context;
import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioTrack;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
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
    private static final String BAILIAN_URL = "wss://dashscope.aliyuncs.com/api-ws/v1/inference";
    private static final String BAILIAN_MODEL_ID = "multimodal-dialog";
    private static final String BAILIAN_TTS_VOICE = "longanlang_v3";
    private static final int BAILIAN_TTS_SAMPLE_RATE = 48000;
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

        void onIntentMatched(@NonNull IntentPayload payload);

        void onSpeechTimeout(long timeoutMs);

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
    private Pcm16AudioPlayer ttsPlayer;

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
    private long lastAudioLogAtMs = 0L;
    private int audioPacketsSinceLog = 0;

    BailianAssistantSession(@NonNull Context appContext, @NonNull Handler bgHandler) {
        this.appContext = appContext.getApplicationContext();
        this.bgHandler = bgHandler;
    }

    void setListener(@Nullable Listener listener) {
        this.listener = listener;
    }

    boolean isTtsEnabled() {
        int value = (int) MmkvUtil.decode(Constants.MMKV_ASSISTANT_TTS_KEY, Constants.ASSISTANT_TTS_DEFAULT);
        return value == Constants.ASSISTANT_TTS_ENABLED;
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
        LogUtil.d(LOG_PREFIX + "start"
                + " dialogMode=" + dialogMode
                + " autoStartSpeechOnce=" + autoStartSpeechOnce
                + " destroyed=" + destroyed
                + " activeSeq=" + activeSessionSeq);
        mainHandler.post(() -> startInternal(dialogMode));
    }

    void startSpeech() {
        mainHandler.post(() -> {
            LogUtil.d(LOG_PREFIX + "startSpeech"
                    + " destroyed=" + destroyed
                    + " conversationReady=" + conversationReady
                    + " dialogNull=" + (multiModalDialog == null)
                    + " pendingStartSpeech=" + pendingStartSpeech
                    + " activeSeq=" + activeSessionSeq);
            if (destroyed) {
                return;
            }
            if (!conversationReady) {
                pendingStartSpeech = true;
                LogUtil.d(LOG_PREFIX + "startSpeech -> pending (conversation not ready)"
                        + " activeSeq=" + activeSessionSeq);
                return;
            }
            MultiModalDialog dialog = multiModalDialog;
            if (dialog == null) {
                pendingStartSpeech = true;
                LogUtil.d(LOG_PREFIX + "startSpeech -> pending (dialog null)"
                        + " activeSeq=" + activeSessionSeq);
                return;
            }
            startAudioInputIfPossible();
            dialog.startSpeech();
            LogUtil.d(LOG_PREFIX + "dialog.startSpeech invoked"
                    + " activeSeq=" + activeSessionSeq);
        });
    }

    void stopSpeech() {
        mainHandler.post(() -> {
            LogUtil.d(LOG_PREFIX + "stopSpeech"
                    + " destroyed=" + destroyed
                    + " dialogNull=" + (multiModalDialog == null)
                    + " activeSeq=" + activeSessionSeq);
            MultiModalDialog dialog = multiModalDialog;
            if (dialog == null) {
                return;
            }
            dialog.stopSpeech();
            stopAudioInputIfPossible();
        });
    }

    void interrupt() {
        mainHandler.post(() -> {
            LogUtil.d(LOG_PREFIX + "interrupt"
                    + " destroyed=" + destroyed
                    + " dialogNull=" + (multiModalDialog == null)
                    + " activeSeq=" + activeSessionSeq);
            MultiModalDialog dialog = multiModalDialog;
            if (dialog == null) {
                return;
            }
            dialog.interrupt();
        });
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
            LogUtil.d(LOG_PREFIX + "requestToRespond"
                    + " type=" + type
                    + " textLen=" + text.length()
                    + " text=" + shortenText(text, 160)
                    + " paramsNull=" + (parameters == null)
                    + " activeSeq=" + activeSessionSeq);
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
        LogUtil.d(LOG_PREFIX + "stopAndDestroy"
                + " activeSeq=" + activeSessionSeq
                + " taskId=" + taskId);
        destroyed = true;
        conversationReady = false;
        pendingStartSpeech = false;
        autoStartSpeechOnce = false;
        lastIntentRoundId = null;
        sessionContext = null;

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
            LogUtil.d(LOG_PREFIX + "startInternal"
                    + " seq=" + seq
                    + " dialogMode=" + dialogMode
                    + " autoStartSpeechOnce=" + autoStartSpeechOnce);

            taskId = UUID.randomUUID().toString().replace("-", "");
            conversationReady = false;
            pendingStartSpeech = false;
            lastIntentRoundId = null;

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
            ttsPlayer = new Pcm16AudioPlayer(sr);

            if (usesGlassesCaptureBackend()) {
                audioCaptureBridge = new AssistantAudioCaptureBridge(ctx, new AssistantAudioCaptureBridge.Listener() {
                    @Override
                    public void onAudioFrame(@NonNull byte[] pcm) {
                        forwardAudioFrame(pcm, pcm.length, false);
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
                    LogUtil.d(LOG_PREFIX + "dialogStateChanged"
                            + " seq=" + seq
                            + " mode=" + BailianAssistantSession.this.dialogMode
                            + " state=" + state);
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
                LogUtil.i(LOG_PREFIX + "onKeyWordSpotted"
                        + " seq=" + seq
                        + " word=" + word
                        + " type=" + type);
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
                    LogUtil.d(LOG_PREFIX + "onReadyToSpeech"
                            + " seq=" + seq
                            + " dialogId=" + dialogId
                            + " pendingStartSpeech=" + pendingStartSpeech
                            + " autoStartSpeechOnce=" + autoStartSpeechOnce);

                    if (pendingStartSpeech || autoStartSpeechOnce) {
                        pendingStartSpeech = false;
                        autoStartSpeechOnce = false;
                        startAudioInputIfPossible();
                        MultiModalDialog dialog = multiModalDialog;
                        if (dialog != null) {
                            dialog.startSpeech();
                            LogUtil.d(LOG_PREFIX + "onReadyToSpeech -> dialog.startSpeech invoked"
                                    + " seq=" + seq);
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
                LogUtil.d(LOG_PREFIX + "EVENT_CONVERSATION_STARTED"
                        + " seq=" + seq
                        + " pendingStartSpeech=" + pendingStartSpeech
                        + " autoStartSpeechOnce=" + autoStartSpeechOnce);
                return;
            case EVENT_HUMAN_SPEAKING_DETAIL: {
                PairTextDetail detail = parseTextDetail(event.getResponse());
                if (detail == null) {
                    return;
                }
                if (detail.finished) {
                    LogUtil.d(LOG_PREFIX + "ASR final"
                            + " seq=" + seq
                            + " textLen=" + detail.text.length());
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
                    if (detail.finished) {
                        LogUtil.d(LOG_PREFIX + "ANSWER final"
                                + " seq=" + seq
                                + " textLen=" + detail.text.length());
                    }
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
                if (player != null) {
                    player.markFinished();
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
                LogUtil.d(LOG_PREFIX + "intent ignored (duplicate roundId)"
                        + " roundId=" + roundId
                        + " activeSeq=" + activeSessionSeq);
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

    @NonNull
    private static String shortenText(@Nullable String text, int maxLen) {
        if (text == null) {
            return "null";
        }
        if (maxLen <= 0) {
            return "";
        }
        if (text.length() <= maxLen) {
            return text;
        }
        return text.substring(0, maxLen) + "…";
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
            forwardAudioFrame(data, len, firstPack);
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
        if (usesGlassesCaptureBackend()) {
            AssistantAudioCaptureBridge bridge = audioCaptureBridge;
            if (bridge != null) {
                bridge.startCapture();
            }
            return;
        }
        resumeRecorderIfPossible();
    }

    private void stopAudioInputIfPossible() {
        if (usesGlassesCaptureBackend()) {
            AssistantAudioCaptureBridge bridge = audioCaptureBridge;
            if (bridge != null) {
                bridge.stopCapture();
            }
            return;
        }
        pauseRecorderIfPossible();
    }

    private boolean usesGlassesCaptureBackend() {
        return ASSISTANT_CAPTURE_BACKEND == CAPTURE_BACKEND_GLASSES;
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

    private void forwardAudioFrame(@NonNull byte[] data, int len, boolean firstPack) {
        MultiModalDialog dialog = multiModalDialog;
        if (dialog != null) {
            byte[] payload = data;
            if (len > 0 && len < data.length) {
                payload = Arrays.copyOf(data, len);
            }
            dialog.sendAudioData(payload);
        }
        audioPacketsSinceLog++;
        long now = SystemClock.uptimeMillis();
        if (now - lastAudioLogAtMs >= 1000L) {
            LogUtil.d(LOG_PREFIX + "audio"
                    + " backend=" + describeCaptureBackend()
                    + " packets=" + audioPacketsSinceLog
                    + " lastLen=" + len
                    + " firstPack=" + firstPack
                    + " dialogNull=" + (dialog == null)
                    + " destroyed=" + destroyed
                    + " mode=" + dialogMode
                    + " activeSeq=" + activeSessionSeq);
            audioPacketsSinceLog = 0;
            lastAudioLogAtMs = now;
        }
    }

    private static final class Pcm16AudioPlayer {
        private enum State {
            idle,
            playing,
            released
        }

        private final LinkedBlockingQueue<byte[]> queue = new LinkedBlockingQueue<>();
        private final int sampleRate;
        private final int minBufferSize;
        private final Thread playerThread;
        private volatile State state = State.idle;
        private volatile boolean finished = false;
        @Nullable
        private AudioTrack audioTrack;

        Pcm16AudioPlayer(int sampleRate) {
            this.sampleRate = sampleRate;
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
