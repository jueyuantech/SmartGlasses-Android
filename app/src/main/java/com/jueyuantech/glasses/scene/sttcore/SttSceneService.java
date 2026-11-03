package com.jueyuantech.glasses.scene.sttcore;

import static com.jueyuantech.glasses.common.Constants.STT_FUNC_DEFAULT;

import android.app.Service;
import android.content.Intent;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.jueyuantech.glasses.common.Constants;
import com.jueyuantech.glasses.device.DeviceManager;
import com.jueyuantech.glasses.device.H6ClientProvider;
import com.jueyuantech.glasses.R;
import com.jueyuantech.glasses.scene.speech.Speech;
import com.jueyuantech.glasses.scene.speech.SpeechSceneErrorHelper;
import com.jueyuantech.glasses.scene.speech.api.SpeechCallback;
import com.jueyuantech.glasses.scene.speech.api.SpeechSession;
import com.jueyuantech.glasses.scene.speech.capture.AudioChannelDescriptor;
import com.jueyuantech.glasses.scene.speech.config.Bcp47LanguageFallback;
import com.jueyuantech.glasses.scene.speech.config.ProcessorRuntimeConfig;
import com.jueyuantech.glasses.scene.speech.config.SpeechConfigFacade;
import com.jueyuantech.glasses.scene.speech.config.catalog.CapabilityRegistry;
import com.jueyuantech.glasses.scene.speech.config.catalog.LanguageCatalog;
import com.jueyuantech.glasses.scene.speech.config.catalog.LanguageInfo;
import com.jueyuantech.glasses.scene.speech.config.store.SpeechSelectionStore;
import com.jueyuantech.glasses.scene.speech.process.audiototext.AudioToTextResult;
import com.jueyuantech.glasses.scene.speech.process.texttotext.TextToTextResult;
import com.jueyuantech.glasses.scene.speech.session.SpeechError;
import com.jueyuantech.glasses.util.LogUtil;
import com.jueyuantech.glasses.util.MmkvUtil;
import com.jueyuantech.glasses.util.Utils;
import com.jueyuantech.venussdk.VNCommon;
import com.jueyuantech.venussdk.VNConstant;
import com.jueyuantech.venussdk.VNTwin;
import com.jueyuantech.venussdk.bean.LanguageHint;
import com.jueyuantech.venussdk.bean.TextDirection;
import com.jueyuantech.venussdk.bean.VNSttInfo;
import com.jueyuantech.venussdk.bean.FontConfig;
import com.jueyuantech.venussdk.cb.VNCommonCallBack;
import com.jytekai.floatair.device.core.runtime.biz.FABizPayload;
import com.jytekai.floatair.device.ext.translate.TranscribeExtClient;
import com.jytekai.floatair.device.ext.translate.TranslateExtClient;

import java.util.List;

public class SttSceneService extends Service {
    private static final String TAG = "SttScene";
    public static final String ACTION_START = "com.jueyuantech.glasses.action.STT_SCENE_START";
    public static final String ACTION_PAUSE = "com.jueyuantech.glasses.action.STT_SCENE_PAUSE";
    public static final String ACTION_RESUME = "com.jueyuantech.glasses.action.STT_SCENE_RESUME";
    public static final String ACTION_STOP = "com.jueyuantech.glasses.action.STT_SCENE_STOP";
    public static final String ACTION_REAPPLY_DEVICE_CONFIG = "com.jueyuantech.glasses.action.STT_SCENE_REAPPLY_DEVICE_CONFIG";
    public static final String EXTRA_OWNER_ID = "extra_owner_id";
    public static final String EXTRA_FUNC = "extra_func";
    public static final String EXTRA_MODE = "extra_mode";

    private static final int DEVICE_ENGINE_STATE_STOPPED = 0;
    private static final int DEVICE_ENGINE_STATE_STARTED = 1;
    private static final int STARTUP_PROGRESS_OPA = 80;
    private static final String STARTUP_PROGRESS_TEXT = "启动中";

    @Nullable
    private SpeechSession speechSession;
    @Nullable
    private ProcessorRuntimeConfig mSelfResolvedConfig;
    @Nullable
    private String runningOwnerId;
    @Nullable
    private String runningFunc;
    @Nullable
    private String runningMode;
    @Nullable
    private String activeDeviceMsgId;
    @Nullable
    private SttSessionRecorder sessionRecorder;
    @Nullable
    private TranscribeExtClient transcribeExtClient;
    @Nullable
    private TranslateExtClient translateExtClient;
    private boolean touchListenerRegistered;
    private boolean deviceSilence = true;
    private boolean startupInFlight;
    private boolean loggedMainAudioFrame;
    private boolean loggedCh0AudioFrame;
    private boolean loggedCh1AudioFrame;
    private boolean loggedMainResult;
    private boolean loggedCh0Result;
    private boolean loggedCh1Result;
    private final Handler listeningHintHandler = new Handler(Looper.getMainLooper());
    private final Runnable listeningHintRunnable = new Runnable() {
        @Override
        public void run() {
            handleListeningSilenceTimeout();
        }
    };

    private final TranscribeExtClient.Listener transcribeClientListener = new TranscribeExtClient.Listener() {
        @Override
        public void onPayload(FABizPayload payload) {
        }
    };

    private final TranslateExtClient.Listener translateClientListener = new TranslateExtClient.Listener() {
        @Override
        public void onPayload(FABizPayload payload) {
        }
    };

    private final DeviceManager.DeviceTouchListener deviceTouchListener = new DeviceManager.DeviceTouchListener() {
        @Override
        public void onTouchEvent(int event) {
            if (!isH6BoundDevice() || event != VNConstant.TouchEvent.SINGLE_TAP) {
                return;
            }
            SttSceneSnapshot snapshot = SttSceneStore.getInstance().getSnapshot();
            if (snapshot.isStarted()) {
                pauseEngine();
            } else if (snapshot.isPaused()) {
                resumeEngine();
            }
        }
    };

    @Override
    public void onCreate() {
        super.onCreate();
        sessionRecorder = new SttSessionRecorder(this);
    }

    @Nullable
    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent == null) {
            return START_NOT_STICKY;
        }
        String action = intent.getAction();
        LogUtil.i("SttScene onStartCommand action=" + action
                + ", owner=" + intent.getStringExtra(EXTRA_OWNER_ID)
                + ", func=" + intent.getStringExtra(EXTRA_FUNC)
                + ", mode=" + intent.getStringExtra(EXTRA_MODE)
                + ", startId=" + startId);
        if (ACTION_STOP.equals(action)) {
            stopScene();
        } else if (ACTION_PAUSE.equals(action)) {
            if (!SttSceneFeatures.ENABLE_PAUSE_RESUME_CONTROL) {
                return START_STICKY;
            }
            pauseEngine();
        } else if (ACTION_RESUME.equals(action)) {
            if (!SttSceneFeatures.ENABLE_PAUSE_RESUME_CONTROL) {
                return START_STICKY;
            }
            resumeEngine();
        } else if (ACTION_START.equals(action)) {
            enterScene(
                    intent.getStringExtra(EXTRA_OWNER_ID),
                    intent.getStringExtra(EXTRA_FUNC),
                    intent.getStringExtra(EXTRA_MODE)
            );
            DeviceManager.getInstance().requestSetScreenOnScope(1, null);
        } else if (ACTION_REAPPLY_DEVICE_CONFIG.equals(action)) {
            if (runningFunc != null && !runningFunc.isEmpty()) {
                applyDeviceSttConfig(normalizeFunc(runningFunc));
            }
        }
        return START_STICKY;
    }

    @Override
    public void onDestroy() {
        hideStartupProgress();
        startupInFlight = false;
        resetListeningHintState();
        unregisterTouchListenerIfNeeded();
        stopCurrentSessionOnly();
        releaseH6Clients();
        if (sessionRecorder != null) {
            sessionRecorder.shutdown();
            sessionRecorder = null;
        }
        super.onDestroy();
    }

    private void enterScene(@Nullable String ownerId, @Nullable String func, @Nullable String mode) {
        String nextOwnerId = normalizeOwnerId(ownerId, func);
        String nextFunc = normalizeFunc(func);
        String nextMode = normalizeMode(nextFunc, mode);
        SttSceneSnapshot snapshot = SttSceneStore.getInstance().getSnapshot();
        String snapshotOwnerId = normalizeOwnerId(snapshot.getOwnerId(), snapshot.getFunc());
        LogUtil.i("SttScene enterScene nextFunc=" + nextFunc
                + ", nextOwnerId=" + nextOwnerId
                + ", nextMode=" + nextMode
                + ", snapshotState=" + snapshot.getState()
                + ", snapshotOwnerId=" + snapshotOwnerId
                + ", snapshotFunc=" + snapshot.getFunc()
                + ", snapshotMode=" + snapshot.getMode());
        if (snapshot.isEntered()
                && nextOwnerId.equals(snapshotOwnerId)
                && nextFunc.equals(snapshot.getFunc())
                && nextMode.equals(snapshot.getMode())) {
            return;
        }

        stopCurrentSessionOnly();
        registerTouchListenerIfNeeded();
        mSelfResolvedConfig = null;
        runningOwnerId = nextOwnerId;
        runningFunc = nextFunc;
        runningMode = nextMode;
        startEngine(true);
    }

    private void pauseEngine() {
        SttSceneSnapshot snapshot = SttSceneStore.getInstance().getSnapshot();
        LogUtil.i("SttScene pauseEngine snapshotState=" + snapshot.getState()
                + ", func=" + snapshot.getFunc());
        if (!snapshot.isStarted()) {
            return;
        }
        hideStartupProgress();
        resetListeningHintState();
        stopCurrentSessionOnly();
        syncDeviceEngineState(DEVICE_ENGINE_STATE_STOPPED);
        if (sessionRecorder != null) {
            sessionRecorder.onSessionPaused();
        }
        SttSceneStore.getInstance().onPaused();
    }

    private void resumeEngine() {
        SttSceneSnapshot snapshot = SttSceneStore.getInstance().getSnapshot();
        LogUtil.i("SttScene resumeEngine snapshotState=" + snapshot.getState()
                + ", runningFunc=" + runningFunc);
        if (!snapshot.isPaused() || runningFunc == null || runningFunc.isEmpty()) {
            return;
        }
        if (sessionRecorder != null) {
            sessionRecorder.onSessionResumed();
        }
        startEngine(false);
    }

    private void stopScene() {
        LogUtil.i("SttScene stopScene runningFunc=" + runningFunc);
        hideStartupProgress();
        startupInFlight = false;
        resetListeningHintState();
        syncDeviceEngineState(DEVICE_ENGINE_STATE_STOPPED);
        unregisterTouchListenerIfNeeded();
        stopCurrentSessionOnly();
        mSelfResolvedConfig = null;
        runningOwnerId = null;
        runningFunc = null;
        runningMode = null;
        activeDeviceMsgId = null;
        SttSceneStore.getInstance().onStopped();
        stopSelf();
    }

    private void startEngine(boolean resetMessages) {
        String ownerId = normalizeOwnerId(runningOwnerId, runningFunc);
        runningOwnerId = ownerId;
        String func = normalizeFunc(runningFunc);
        runningFunc = func;
        String mode = normalizeMode(func, runningMode);
        runningMode = mode;
        resetSessionDebugMarkers();
        String processorId = SpeechSelectionStore.getCurrentProcessorId(ownerId);
        ProcessorRuntimeConfig selfResolvedConfig = null;
        try {
            selfResolvedConfig = SpeechConfigFacade.getInstance(SttSceneService.this)
                    .resolveProcessorConfig(processorId);
        } catch (Throwable t) {
            LogUtil.w(TAG + " startEngine resolveProcessorConfig failed processorId=" + processorId
                    + " err=" + t.getClass().getSimpleName() + ":" + t.getMessage());
        }
        mSelfResolvedConfig = selfResolvedConfig;
        LogUtil.i(TAG + " startEngine resetMessages=" + resetMessages
                + ", owner=" + ownerId
                + ", func=" + func
                + ", mode=" + mode
                + ", boundModel=" + DeviceManager.getInstance().getBoundDeviceModel()
                + ", deviceConnected=" + DeviceManager.getInstance().isDeviceConnected()
                + ", processorId=" + processorId
                + ", src=" + (mSelfResolvedConfig == null ? "null" : mSelfResolvedConfig.getSourceLanguageId())
                + ", tgt=" + (mSelfResolvedConfig == null ? "null" : mSelfResolvedConfig.getTargetLanguageId()));
        activeDeviceMsgId = null;
        startupInFlight = true;
        applyDeviceSttConfig(func);
        if (resetMessages) {
            SttSceneStore.getInstance().onStarting(ownerId, func, mode);
        } else {
            SttSceneStore.getInstance().onResuming();
        }
        syncDeviceEngineState(DEVICE_ENGINE_STATE_STARTED);
        showStartupProgress();
        speechSession = Speech.service(this).openSession(
                SttSceneSpecFactory.build(this, func, mode),
                speechCallback
        );
    }

    private void stopCurrentSessionOnly() {
        if (speechSession != null) {
            speechSession.close();
            speechSession = null;
        }
        activeDeviceMsgId = null;
    }

    private void registerTouchListenerIfNeeded() {
        if (!SttSceneFeatures.ENABLE_PAUSE_RESUME_CONTROL || !isH6BoundDevice() || touchListenerRegistered) {
            return;
        }
        DeviceManager.getInstance().addDeviceTouchListener(deviceTouchListener);
        touchListenerRegistered = true;
    }

    private void unregisterTouchListenerIfNeeded() {
        if (!touchListenerRegistered) {
            return;
        }
        DeviceManager.getInstance().removeDeviceTouchListener(deviceTouchListener);
        touchListenerRegistered = false;
    }

    private void showStartupProgress() {
        if (!isH6BoundDevice() || !DeviceManager.getInstance().isDeviceConnected()) {
            if (false) {
                LogUtil.i("noop");
            }
            return;
        }
        DeviceManager.getInstance().requestShowProgress(
                STARTUP_PROGRESS_OPA,
                STARTUP_PROGRESS_TEXT,
                new VNCommonCallBack<Void>() {
                    @Override
                    public void onDelivered() {
                    }

                    @Override
                    public void onSuccess(Void unused) {
                    }

                    @Override
                    public void onError(int code, String msg) {
                        LogUtil.w("SttScene showProgress error code=" + code + " msg=" + msg);
                    }
                }
        );
    }

    private void hideStartupProgress() {
        hideStartupProgress(null);
    }

    private void hideStartupProgress(@Nullable Runnable afterDismissed) {
        if (!isH6BoundDevice() || !DeviceManager.getInstance().isDeviceConnected()) {
            if (afterDismissed != null) {
                afterDismissed.run();
            }
            return;
        }
        final boolean[] completed = {false};
        DeviceManager.getInstance().requestDismissProgress(new VNCommonCallBack<Void>() {
            private void completeIfNeeded() {
                if (completed[0]) {
                    return;
                }
                completed[0] = true;
                if (afterDismissed != null) {
                    afterDismissed.run();
                }
            }

            @Override
            public void onDelivered() {
            }

            @Override
            public void onSuccess(Void unused) {
                completeIfNeeded();
            }

            @Override
            public void onError(int code, String msg) {
                completeIfNeeded();
            }
        });
    }

    @NonNull
    private String normalizeOwnerId(@Nullable String ownerId, @Nullable String func) {
        if (ownerId != null && !ownerId.isEmpty()) {
            return ownerId;
        }
        if (Constants.STT_FUNC_TRANSLATE.equals(func)) {
            return SttSceneValues.OWNER_TRANSLATE;
        }
        return SttSceneValues.OWNER_TRANSCRIBE;
    }

    private void syncDeviceEngineState(int state) {
        if (!SttSceneFeatures.ENABLE_PAUSE_RESUME_CONTROL
                || !isH6BoundDevice()
                || !DeviceManager.getInstance().isDeviceConnected()) {
            return;
        }
        if (Constants.STT_FUNC_TRANSLATE.equals(runningFunc)) {
            TranslateExtClient client = getTranslateExtClient();
            if (client != null) {
                client.sendSetState(state, null);
            }
            return;
        }
        TranscribeExtClient client = getTranscribeExtClient();
        if (client != null) {
            client.sendSetState(state, null);
        }
    }

    private void applyDeviceSttConfig(@NonNull String sttFunc) {
        if (!DeviceManager.getInstance().isDeviceConnected()) {
            LogUtil.w(TAG + " applyDeviceSttConfig skipped because device disconnected");
            return;
        }
        DeviceSttConfig config = buildDeviceSttConfig(sttFunc);
        LogUtil.i(TAG + " applyDeviceSttConfig func=" + sttFunc
                + ", view=" + config.venusView
                + ", textMode=" + config.venusTextMode
                + ", transShowMode=" + config.transShowMode
                + ", audioSourceIndicator=" + config.audioSourceIndicator
                + ", micDirectional=" + config.venusMicDirectional
                + ", languageHintSource=" + config.languageHint.getSource()
                + ", languageHintTarget=" + config.languageHint.getTarget()
                + ", textDirectionSource=" + config.textDirection.getSource()
                + ", textDirectionTarget=" + config.textDirection.getTarget());
        if (isH6BoundDevice()) {
            applyH6DeviceSttConfig(config);
            return;
        }
        applyH3DeviceSttConfig(config);
    }

    @NonNull
    private String resolveForwardResultChannelId() {
        int captureSource = (int) MmkvUtil.decode(
                Constants.MMKV_SPEECH_CAPTURE_SOURCE_KEY,
                DeviceManager.getInstance().getBoundDeviceModel() == Constants.DEVICE_MODEL_H6
                        ? Constants.SPEECH_CAPTURE_SOURCE_TWIN_AUDIO
                        : Constants.SPEECH_CAPTURE_SOURCE_SCO
        );
        if (captureSource == Constants.SPEECH_CAPTURE_SOURCE_TWIN_AUDIO
                && DeviceManager.getInstance().getBoundDeviceModel() != Constants.DEVICE_MODEL_H6) {
            captureSource = Constants.SPEECH_CAPTURE_SOURCE_SCO;
        } else if (captureSource == Constants.SPEECH_CAPTURE_SOURCE_SCO
                && DeviceManager.getInstance().getBoundDeviceModel() == Constants.DEVICE_MODEL_H6) {
            captureSource = Constants.SPEECH_CAPTURE_SOURCE_TWIN_AUDIO;
        }
        if (captureSource != Constants.SPEECH_CAPTURE_SOURCE_TWIN_AUDIO) {
            return SttSceneValues.CHANNEL_MAIN;
        }
        int twinMode = VNTwin.AUDIO_MODE_DIRECTIONAL;
        if (isH6BoundDevice()) {
            boolean dualTranslate = Constants.STT_FUNC_TRANSLATE.equals(normalizeFunc(runningFunc))
                    && SttSceneValues.MODE_DUAL.equals(normalizeMode(normalizeFunc(runningFunc), runningMode));
            twinMode = dualTranslate
                    ? VNTwin.AUDIO_MODE_OMNIDIRECTIONAL
                    : VNTwin.AUDIO_MODE_CONFERENCE;
        } else {
            twinMode = (int) MmkvUtil.decode(
                    Constants.MMKV_SPEECH_TWIN_AUDIO_MODE_KEY,
                    Constants.SPEECH_TWIN_AUDIO_MODE_DEFAULT
            );
        }
        return twinMode == VNTwin.AUDIO_MODE_CONFERENCE
                || twinMode == VNTwin.AUDIO_MODE_NOISE_REDUCTION
                ? SttSceneValues.CHANNEL_CH0
                : SttSceneValues.CHANNEL_CH1;
    }

    private boolean maybePushResultToDevice(@NonNull AudioToTextResult result) {
        if (!DeviceManager.getInstance().isDeviceConnected()) {
            return false;
        }
        String forwardChannelId = resolveForwardResultChannelId();
        if (!forwardChannelId.equalsIgnoreCase(result.getChannelId())) {
            return false;
        }
        DeviceSttPayload payload = buildDeviceSttPayload(result);
        if (payload == null) {
            return false;
        }
        boolean pushed = isH6BoundDevice()
                ? pushH6ResultToDevice(payload)
                : pushH3ResultToDevice(payload);
        if (pushed && payload.isFinalChunk) {
            activeDeviceMsgId = null;
        }
        return pushed;
    }

    private boolean isH6BoundDevice() {
        return DeviceManager.getInstance().getBoundDeviceModel() == Constants.DEVICE_MODEL_H6;
    }

    @NonNull
    private String normalizeFunc(@Nullable String func) {
        return func == null || func.isEmpty() ? STT_FUNC_DEFAULT : func;
    }

    @NonNull
    private String normalizeMode(@NonNull String func, @Nullable String mode) {
        if (SttSceneValues.MODE_SINGLE.equals(mode) || SttSceneValues.LEGACY_MODE_TRANSLATE.equals(mode)) {
            return SttSceneValues.MODE_SINGLE;
        }
        if (SttSceneValues.MODE_DUAL.equals(mode) || SttSceneValues.LEGACY_MODE_MUTUAL.equals(mode)) {
            return SttSceneValues.MODE_DUAL;
        }
        if (Constants.STT_FUNC_TRANSLATE.equals(func)) {
            return SttSceneValues.MODE_DEFAULT_TRANSLATE;
        }
        return SttSceneValues.MODE_DEFAULT_TRANSCRIBE;
    }

    @NonNull
    private DeviceSttConfig buildDeviceSttConfig(@NonNull String sttFunc) {
        int venusView = Constants.STT_FUNC_TRANSLATE.equals(sttFunc)
                ? VNConstant.View.TRANSLATE
                : VNConstant.View.TRANSCRIBE;

        int textMode = (int) MmkvUtil.decode(Constants.MMKV_TEXT_MODE_KEY, Constants.TEXT_MODE_DEFAULT);
        int venusTextMode = VNConstant.SttConfig.TextMode.CURRENT_ONLY;
        if (textMode == Constants.TEXT_MODE_CURRENT_ONLY) {
            venusTextMode = VNConstant.SttConfig.TextMode.CURRENT_ONLY;
        } else if (textMode == Constants.TEXT_MODE_CURRENT_AND_HISTORICAL) {
            venusTextMode = VNConstant.SttConfig.TextMode.CURRENT_AND_HISTORICAL;
        }

        Integer transShowMode = null;
        if (Constants.STT_FUNC_TRANSLATE.equals(sttFunc)) {
            transShowMode = (int) MmkvUtil.decode(Constants.MMKV_TRANS_SHOW_MODE_KEY, Constants.TRANS_SHOW_MODE_DEFAULT);
        }

        int captureSource = (int) MmkvUtil.decode(Constants.MMKV_SPEECH_CAPTURE_SOURCE_KEY, Constants.SPEECH_CAPTURE_SOURCE_DEFAULT);
        if (isH6BoundDevice()) {
            captureSource = Constants.SPEECH_CAPTURE_SOURCE_TWIN_AUDIO;
        } else if (captureSource == Constants.SPEECH_CAPTURE_SOURCE_TWIN_AUDIO) {
            captureSource = Constants.SPEECH_CAPTURE_SOURCE_SCO;
        }
        int audioSourceIndicator = captureSource == Constants.SPEECH_CAPTURE_SOURCE_PHONE
                ? VNConstant.SttConfig.AudioSource.PHONE
                : VNConstant.SttConfig.AudioSource.GLASSES;

        int micDirectional = (int) MmkvUtil.decode(Constants.MMKV_MIC_DIRECTIONAL_KEY, Constants.MIC_DIRECTIONAL_DEFAULT);
        int venusMicDirectional = VNConstant.SttConfig.MicDirectional.OMNI;
        if (isH6BoundDevice() && captureSource == Constants.SPEECH_CAPTURE_SOURCE_TWIN_AUDIO) {
            boolean dualTranslate = Constants.STT_FUNC_TRANSLATE.equals(normalizeFunc(runningFunc))
                    && SttSceneValues.MODE_DUAL.equals(normalizeMode(normalizeFunc(runningFunc), runningMode));
            int twinMode = dualTranslate
                    ? VNTwin.AUDIO_MODE_OMNIDIRECTIONAL
                    : VNTwin.AUDIO_MODE_CONFERENCE;
            venusMicDirectional = twinMode == VNTwin.AUDIO_MODE_OMNIDIRECTIONAL
                    ? VNConstant.SttConfig.MicDirectional.OMNI
                    : VNConstant.SttConfig.MicDirectional.FRONT;
        } else if (micDirectional == Constants.MIC_DIRECTIONAL_OMNI) {
            venusMicDirectional = VNConstant.SttConfig.MicDirectional.OMNI;
        } else if (micDirectional == Constants.MIC_DIRECTIONAL_FRONT) {
            venusMicDirectional = VNConstant.SttConfig.MicDirectional.FRONT;
        }

        LanguageHint languageHint = new LanguageHint();
        TextDirection textDirection = new TextDirection();
        ProcessorRuntimeConfig runningConfig = mSelfResolvedConfig;
        CapabilityRegistry registry = CapabilityRegistry.getInstance(SttSceneService.this);
        if (Constants.STT_FUNC_TRANSCRIBE.equals(sttFunc)) {
            languageHint.setMode(0);
            if (runningConfig != null) {
                LanguageInfo sourceInfo = Bcp47LanguageFallback.findLanguageInfo(
                        registry.getLanguageCatalog(), runningConfig.getSourceLanguageId());
                if (sourceInfo != null) {
                    languageHint.setSource(sourceInfo.getTitle());
                    textDirection.setSource(sourceInfo.getTextDirection());
                }
            }
        } else if (Constants.STT_FUNC_TRANSLATE.equals(sttFunc)) {
            languageHint.setMode(1);
            if (runningConfig != null) {
                LanguageInfo sourceInfo = Bcp47LanguageFallback.findLanguageInfo(
                        registry.getLanguageCatalog(), runningConfig.getSourceLanguageId());
                if (sourceInfo != null) {
                    languageHint.setSource(sourceInfo.getTitle());
                    textDirection.setSource(sourceInfo.getTextDirection());
                }
                LanguageInfo targetInfo = Bcp47LanguageFallback.findLanguageInfo(
                        registry.getLanguageCatalog(), runningConfig.getTargetLanguageId());
                if (targetInfo != null) {
                    languageHint.setTarget(targetInfo.getTitle());
                    textDirection.setTarget(targetInfo.getTextDirection());
                }
            }
        }
        int fontLevel = Constants.clampSttGlassesFontLevel(
                (int) MmkvUtil.decode(Constants.MMKV_STT_GLASSES_FONT_LEVEL_KEY, Constants.STT_GLASSES_FONT_LEVEL_DEFAULT));
        int fontSizePx = Constants.sttGlassesFontSizePxForLevel(fontLevel);
        int rowSpacePx = Constants.STT_GLASSES_ROW_SPACE_PX;
        int wordSpacePx = Constants.STT_GLASSES_WORD_SPACE_PX;
        return new DeviceSttConfig(
                venusView,
                venusTextMode,
                transShowMode,
                audioSourceIndicator,
                venusMicDirectional,
                languageHint,
                textDirection,
                fontSizePx,
                rowSpacePx,
                wordSpacePx
        );
    }

    private void applyH3DeviceSttConfig(@NonNull DeviceSttConfig config) {
        VNCommon.setTextMode(config.venusView, config.venusTextMode, null);
        if (config.transShowMode != null) {
            VNCommon.setTransMode(config.venusView, config.transShowMode, null);
        }
        VNCommon.setAudioSourceIndicator(config.venusView, config.audioSourceIndicator, null);
        VNCommon.setMicDirectional(config.venusView, config.venusMicDirectional, null);
        VNCommon.setTextDirection(config.venusView, config.textDirection, null);
        FontConfig fontConfig = new FontConfig();
        fontConfig.setWeight(config.fontSizePx);
        fontConfig.setRowSpace(config.rowSpacePx);
        fontConfig.setWordSpace(config.wordSpacePx);
        VNCommon.setFontConfig(config.venusView, fontConfig, null);
    }

    private void applyH6DeviceSttConfig(@NonNull DeviceSttConfig config) {
        if (config.venusView == VNConstant.View.TRANSLATE) {
            TranslateExtClient client = getTranslateExtClient();
            if (client == null) {
                LogUtil.w("SttScene applyH6DeviceSttConfig translate client unavailable");
                return;
            }
            client.sendSetTextMode(config.venusTextMode, null);
            if (config.transShowMode != null) {
                client.sendSetTransMode(config.transShowMode, null);
            }
            client.sendSetAudioSourceIndicator(config.audioSourceIndicator, null);
            // client.sendSetMicDirectional(config.venusMicDirectional, null);
            client.sendSetTextDirection(config.textDirection, null);
            client.sendSetFontConfig(config.fontSizePx, config.rowSpacePx, config.wordSpacePx, null);
            return;
        }

        TranscribeExtClient client = getTranscribeExtClient();
        if (client == null) {
            LogUtil.w("SttScene applyH6DeviceSttConfig transcribe client unavailable");
            return;
        }
        client.sendSetTextMode(config.venusTextMode, null);
        client.sendSetAudioSourceIndicator(config.audioSourceIndicator, null);
        // client.sendSetMicDirectional(config.venusMicDirectional, null);
        client.sendSetTextDirection(config.textDirection, null);
        client.sendSetFontConfig(config.fontSizePx, config.rowSpacePx, config.wordSpacePx, null);
    }

    private void resetListeningHintState() {
        listeningHintHandler.removeCallbacks(listeningHintRunnable);
        deviceSilence = true;
    }

    private void onDeviceSpeechActivity() {
        listeningHintHandler.removeCallbacks(listeningHintRunnable);
        deviceSilence = false;
        listeningHintHandler.postDelayed(listeningHintRunnable,
                SttSceneFeatures.LISTENING_HINT_SILENCE_TIMEOUT_MS);
    }

    private void handleListeningSilenceTimeout() {
        if (deviceSilence || runningFunc == null || runningFunc.isEmpty() || speechSession == null) {
            return;
        }
        deviceSilence = true;
        if (SttSceneFeatures.ENABLE_IN_PROGRESS_LISTENING_HINT) {
            pushListeningHintToDevice();
        }
    }

    private void pushInitialListeningHintToDevice() {
        resetListeningHintState();
        pushListeningHintToDevice();
    }

    private void pushStartupFailureToDevice() {
        if (!DeviceManager.getInstance().isDeviceConnected()) {
            return;
        }
        String func = normalizeFunc(runningFunc);
        int venusView = Constants.STT_FUNC_TRANSLATE.equals(func)
                ? VNConstant.View.TRANSLATE
                : VNConstant.View.TRANSCRIBE;
        VNSttInfo sttInfo = new VNSttInfo();
        sttInfo.setActionType(VNConstant.SttInfo.ActionType.NEW);
        sttInfo.setMsgType(VNConstant.SttInfo.MsgType.SYS);
        sttInfo.setTranscribe("失败");
        sttInfo.setCreatedAt(Utils.getTimezoneOffsetTimestampSeconds());
        if (isH6BoundDevice()) {
            pushH6HintToDevice(venusView, sttInfo);
            return;
        }
        VNCommon.updateSttInfo(venusView, sttInfo, null);
    }

    private void pushListeningHintToDevice() {
        if (!DeviceManager.getInstance().isDeviceConnected()) {
            return;
        }
        String func = normalizeFunc(runningFunc);
        int venusView = Constants.STT_FUNC_TRANSLATE.equals(func)
                ? VNConstant.View.TRANSLATE
                : VNConstant.View.TRANSCRIBE;
        String transcribeHint = resolveListeningHintText(func);
        String translateHint = Constants.STT_FUNC_TRANSLATE.equals(func)
                ? resolveListeningHintTextForTarget(func)
                : "";
        ProcessorRuntimeConfig runningConfig = mSelfResolvedConfig;
        LogUtil.d(TAG + " pushListeningHint"
                + " func=" + func
                + " venusView=" + venusView
                + " isH6=" + isH6BoundDevice()
                + " src=" + (runningConfig == null ? "null" : runningConfig.getSourceLanguageId())
                + " tgt=" + (runningConfig == null ? "null" : runningConfig.getTargetLanguageId()));
        VNSttInfo sttInfo = new VNSttInfo();
        sttInfo.setActionType(VNConstant.SttInfo.ActionType.NEW);
        sttInfo.setMsgType(VNConstant.SttInfo.MsgType.HINT);
        sttInfo.setTranscribe(transcribeHint);
        sttInfo.setTranslate(translateHint);
        sttInfo.setCreatedAt(Utils.getTimezoneOffsetTimestampSeconds());
        if (isH6BoundDevice()) {
            pushH6HintToDevice(venusView, sttInfo);
            return;
        }
        VNCommon.updateSttInfo(venusView, sttInfo, null);
    }

    private void pushH6HintToDevice(int venusView, @NonNull VNSttInfo sttInfo) {
        if (venusView == VNConstant.View.TRANSLATE) {
            TranslateExtClient client = getTranslateExtClient();
            if (client == null) {
                LogUtil.w("SttScene pushH6HintToDevice translate client unavailable");
                return;
            }
            client.sendUpdateSttInfo(sttInfo);
            return;
        }
        TranscribeExtClient client = getTranscribeExtClient();
        if (client == null) {
            LogUtil.w("SttScene pushH6HintToDevice transcribe client unavailable");
            return;
        }
        client.sendUpdateSttInfo(sttInfo);
    }

    @NonNull
    private String resolveListeningHintText(@NonNull String sttFunc) {
        CapabilityRegistry registry = CapabilityRegistry.getInstance(SttSceneService.this);
        LanguageCatalog catalog = registry.getLanguageCatalog();
        ProcessorRuntimeConfig runningConfig = mSelfResolvedConfig;
        String sourceLanguageId = runningConfig == null ? null : runningConfig.getSourceLanguageId();
        LanguageInfo info = Bcp47LanguageFallback.findLanguageInfo(catalog, sourceLanguageId);
        String preferredFallbackId = sourceLanguageId;
        if (preferredFallbackId == null && runningConfig != null) {
            preferredFallbackId = runningConfig.getTargetLanguageId();
        }
        return info == null
                ? Bcp47LanguageFallback.resolveFallbackListeningHint(catalog, preferredFallbackId)
                : sanitizeListeningHint(info.getListeningText(), catalog, preferredFallbackId);
    }

    @NonNull
    private String resolveListeningHintTextForTarget(@NonNull String sttFunc) {
        if (Constants.STT_FUNC_TRANSCRIBE.equals(sttFunc)) {
            return "";
        }
        CapabilityRegistry registry = CapabilityRegistry.getInstance(SttSceneService.this);
        LanguageCatalog catalog = registry.getLanguageCatalog();
        ProcessorRuntimeConfig runningConfig = mSelfResolvedConfig;
        String targetLanguageId = runningConfig == null ? null : runningConfig.getTargetLanguageId();
        String sourceLanguageId = runningConfig == null ? null : runningConfig.getSourceLanguageId();
        LanguageInfo info = Bcp47LanguageFallback.findLanguageInfo(catalog, targetLanguageId);
        String preferredFallbackId = targetLanguageId != null ? targetLanguageId : sourceLanguageId;
        return info == null
                ? Bcp47LanguageFallback.resolveFallbackListeningHint(catalog, preferredFallbackId)
                : sanitizeListeningHint(info.getListeningText(), catalog, preferredFallbackId);
    }

    @NonNull
    private String sanitizeListeningHint(@Nullable String text,
                                         @NonNull LanguageCatalog catalog,
                                         @Nullable String preferredFallbackLanguageId) {
        return text == null || text.trim().isEmpty()
                ? Bcp47LanguageFallback.resolveFallbackListeningHint(catalog, preferredFallbackLanguageId)
                : text;
    }

    @Nullable
    private DeviceSttPayload buildDeviceSttPayload(@NonNull AudioToTextResult result) {
        String transcribe = result.getTranscribedText();
        String translate = result.getTranslatedText();
        if ((transcribe == null || transcribe.isEmpty()) && (translate == null || translate.isEmpty())) {
            return null;
        }

        int venusView = Constants.STT_FUNC_TRANSLATE.equals(runningFunc)
                ? VNConstant.View.TRANSLATE
                : VNConstant.View.TRANSCRIBE;
        boolean firstChunk = activeDeviceMsgId == null || activeDeviceMsgId.isEmpty();
        if (firstChunk) {
            activeDeviceMsgId = "stt_" + result.getChannelId() + "_" + System.currentTimeMillis();
        }

        VNSttInfo sttInfo = new VNSttInfo();
        sttInfo.setMsgId(activeDeviceMsgId);
        sttInfo.setArea(VNConstant.SttInfo.Area.RIGHT);
        sttInfo.setMsgType(VNConstant.SttInfo.MsgType.STT);
        sttInfo.setActionType(firstChunk ? VNConstant.SttInfo.ActionType.NEW : VNConstant.SttInfo.ActionType.UPDATE);
        sttInfo.setIsFinal(result.isFinal() ? 1 : 0);
        sttInfo.setTranscribe(transcribe == null ? "" : transcribe);
        sttInfo.setTranslate(translate == null ? "" : translate);
        sttInfo.setCreatedAt(Utils.getTimezoneOffsetTimestampSeconds());
        return new DeviceSttPayload(venusView, sttInfo, result.isFinal());
    }

    private boolean pushH3ResultToDevice(@NonNull DeviceSttPayload payload) {
        VNCommon.updateSttInfo(payload.venusView, payload.sttInfo, null);
        return true;
    }

    private boolean pushH6ResultToDevice(@NonNull DeviceSttPayload payload) {
        if (payload.venusView == VNConstant.View.TRANSLATE) {
            TranslateExtClient client = getTranslateExtClient();
            if (client == null) {
                LogUtil.w("SttScene pushH6ResultToDevice translate client unavailable");
                return false;
            }
            return client.sendUpdateSttInfo(payload.sttInfo);
        }
        TranscribeExtClient client = getTranscribeExtClient();
        if (client == null) {
            LogUtil.w("SttScene pushH6ResultToDevice transcribe client unavailable");
            return false;
        }
        return client.sendUpdateSttInfo(payload.sttInfo);
    }

    @Nullable
    private TranscribeExtClient getTranscribeExtClient() {
        if (transcribeExtClient != null && transcribeExtClient.isRegistered()) {
            return transcribeExtClient;
        }
        transcribeExtClient = H6ClientProvider.getInstance().getTranscribeClient(transcribeClientListener);
        return transcribeExtClient;
    }

    @Nullable
    private TranslateExtClient getTranslateExtClient() {
        if (translateExtClient != null && translateExtClient.isRegistered()) {
            return translateExtClient;
        }
        translateExtClient = H6ClientProvider.getInstance().getTranslateClient(translateClientListener);
        return translateExtClient;
    }

    private void releaseH6Clients() {
        H6ClientProvider provider = H6ClientProvider.getInstance();
        if (transcribeExtClient != null) {
            provider.releaseTranscribeClient(transcribeExtClient);
        }
        if (translateExtClient != null) {
            provider.releaseTranslateClient(translateExtClient);
        }
        transcribeExtClient = null;
        translateExtClient = null;
    }

    private static final class DeviceSttConfig {
        private final int venusView;
        private final int venusTextMode;
        @Nullable
        private final Integer transShowMode;
        private final int audioSourceIndicator;
        private final int venusMicDirectional;
        @NonNull
        private final LanguageHint languageHint;
        @NonNull
        private final TextDirection textDirection;
        private final int fontSizePx;
        private final int rowSpacePx;
        private final int wordSpacePx;

        private DeviceSttConfig(int venusView,
                                int venusTextMode,
                                @Nullable Integer transShowMode,
                                int audioSourceIndicator,
                                int venusMicDirectional,
                                @NonNull LanguageHint languageHint,
                                @NonNull TextDirection textDirection,
                                int fontSizePx,
                                int rowSpacePx,
                                int wordSpacePx) {
            this.venusView = venusView;
            this.venusTextMode = venusTextMode;
            this.transShowMode = transShowMode;
            this.audioSourceIndicator = audioSourceIndicator;
            this.venusMicDirectional = venusMicDirectional;
            this.languageHint = languageHint;
            this.textDirection = textDirection;
            this.fontSizePx = fontSizePx;
            this.rowSpacePx = rowSpacePx;
            this.wordSpacePx = wordSpacePx;
        }
    }

    private static final class DeviceSttPayload {
        private final int venusView;
        @NonNull
        private final VNSttInfo sttInfo;
        private final boolean isFinalChunk;

        private DeviceSttPayload(int venusView, @NonNull VNSttInfo sttInfo, boolean isFinalChunk) {
            this.venusView = venusView;
            this.sttInfo = sttInfo;
            this.isFinalChunk = isFinalChunk;
        }
    }

    private final SpeechCallback speechCallback = new SpeechCallback() {
        @Override
        public void onSessionStarted(@NonNull String sessionId) {
            LogUtil.i("SttScene onSessionStarted sessionId=" + sessionId
                    + ", func=" + runningFunc
                    + ", mode=" + runningMode);
            startupInFlight = false;
            hideStartupProgress(SttSceneService.this::dispatchStartupSuccessHint);
            if (sessionRecorder != null) {
                sessionRecorder.onSessionStarted(
                        normalizeFunc(runningFunc),
                        normalizeMode(normalizeFunc(runningFunc), runningMode)
                );
            }
            SttSceneStore.getInstance().onStarted();
        }

        @Override
        public void onCaptureReady(@NonNull String sessionId, @NonNull List<AudioChannelDescriptor> channels) {
            LogUtil.i(TAG + " onCaptureReady sessionId=" + sessionId
                    + ", channels=" + describeChannels(channels));
        }

        @Override
        public void onAudioFrame(@NonNull String sessionId, @NonNull String channelId, @NonNull byte[] pcm) {
            if (shouldLogFirstAudioFrame(channelId)) {
                LogUtil.i(TAG + " onAudioFrame firstFrame sessionId=" + sessionId
                        + ", channel=" + channelId
                        + ", bytes=" + pcm.length);
            }
            if (sessionRecorder != null) {
                sessionRecorder.onAudioFrame(channelId, pcm);
            }
        }

        @Override
        public void onAudioToTextResult(@NonNull String sessionId, @NonNull AudioToTextResult result) {
            String forwardChannelId = resolveForwardResultChannelId();
            if (sessionRecorder != null) {
                sessionRecorder.onResult(result);
            }
            SttSceneStore.getInstance().onResult(result);
            boolean pushed = maybePushResultToDevice(result);
            if (shouldLogResult(result)) {
                LogUtil.i(TAG + " onAudioToTextResult sessionId=" + sessionId
                        + ", node=" + result.getNodeId()
                        + ", channel=" + result.getChannelId()
                        + ", task=" + result.getTaskType()
                        + ", final=" + result.isFinal()
                        + ", forwardChannel=" + forwardChannelId
                        + ", pushedToDevice=" + pushed
                        + ", transcribed=" + abbreviate(result.getTranscribedText())
                        + ", translated=" + abbreviate(result.getTranslatedText()));
            }
            if (pushed) {
                onDeviceSpeechActivity();
                SttSceneStore.getInstance().onPreviewResult(result);
            }
        }

        @Override
        public void onTextToTextResult(@NonNull String sessionId, @NonNull TextToTextResult result) {
        }

        @Override
        public void onError(@NonNull String sessionId, @NonNull SpeechError error) {
            LogUtil.e("SttScene onError sessionId=" + sessionId
                    + ", code=" + error.getCode()
                    + ", message=" + error.getMessage());
            boolean shouldNotifyStartupFailure = startupInFlight;
            startupInFlight = false;
            if (shouldNotifyStartupFailure) {
                hideStartupProgress();
            } else {
                hideStartupProgress();
            }
            resetListeningHintState();
            if (sessionRecorder != null) {
                sessionRecorder.onSessionError();
            }
            syncDeviceEngineState(DEVICE_ENGINE_STATE_STOPPED);
            unregisterTouchListenerIfNeeded();

            String sceneName = Constants.STT_FUNC_TRANSLATE.equals(runningFunc)
                    ? getString(R.string.speech_error_scene_translate)
                    : getString(R.string.speech_error_scene_transcribe);
            int h3NotifId = ("stt_scene_" + sessionId).hashCode();
            SpeechSceneErrorHelper.handleSpeechServiceError(
                    SttSceneService.this,
                    sceneName,
                    error,
                    true,
                    h3NotifId,
                    null,
                    2000,
                    VNConstant.View.HOME
            );

            stopCurrentSessionOnly();
            runningFunc = null;
            runningMode = null;
            SttSceneStore.getInstance().onError(error.getMessage());
            stopSelf();
        }

        @Override
        public void onSessionClosed(@NonNull String sessionId) {
            LogUtil.i(TAG + " onSessionClosed sessionId=" + sessionId);
            if (sessionRecorder != null) {
                sessionRecorder.onSessionCompleted();
            }
        }
    };

    private void resetSessionDebugMarkers() {
        loggedMainAudioFrame = false;
        loggedCh0AudioFrame = false;
        loggedCh1AudioFrame = false;
        loggedMainResult = false;
        loggedCh0Result = false;
        loggedCh1Result = false;
    }

    private boolean shouldLogFirstAudioFrame(@NonNull String channelId) {
        if (SttSceneValues.CHANNEL_CH0.equalsIgnoreCase(channelId)) {
            if (loggedCh0AudioFrame) {
                return false;
            }
            loggedCh0AudioFrame = true;
            return true;
        }
        if (SttSceneValues.CHANNEL_CH1.equalsIgnoreCase(channelId)) {
            if (loggedCh1AudioFrame) {
                return false;
            }
            loggedCh1AudioFrame = true;
            return true;
        }
        if (loggedMainAudioFrame) {
            return false;
        }
        loggedMainAudioFrame = true;
        return true;
    }

    private boolean shouldLogResult(@NonNull AudioToTextResult result) {
        if (result.isFinal()) {
            return true;
        }
        String channelId = result.getChannelId();
        if (SttSceneValues.CHANNEL_CH0.equalsIgnoreCase(channelId)) {
            if (loggedCh0Result) {
                return false;
            }
            loggedCh0Result = true;
            return true;
        }
        if (SttSceneValues.CHANNEL_CH1.equalsIgnoreCase(channelId)) {
            if (loggedCh1Result) {
                return false;
            }
            loggedCh1Result = true;
            return true;
        }
        if (loggedMainResult) {
            return false;
        }
        loggedMainResult = true;
        return true;
    }

    @NonNull
    private String describeChannels(@NonNull List<AudioChannelDescriptor> channels) {
        StringBuilder builder = new StringBuilder("[");
        for (int i = 0; i < channels.size(); i++) {
            AudioChannelDescriptor channel = channels.get(i);
            if (i > 0) {
                builder.append(", ");
            }
            builder.append(channel.getChannelId())
                    .append(":")
                    .append(channel.getLabel())
                    .append("#")
                    .append(channel.getChannelIndex());
        }
        builder.append("]");
        return builder.toString();
    }

    @NonNull
    private String abbreviate(@Nullable String text) {
        if (text == null) {
            return "null";
        }
        if (text.length() <= 48) {
            return text;
        }
        return text.substring(0, 48) + "...";
    }

    private void dispatchStartupSuccessHint() {
        if (speechSession == null || runningFunc == null || runningFunc.isEmpty()) {
            return;
        }
        pushInitialListeningHintToDevice();
    }
}
