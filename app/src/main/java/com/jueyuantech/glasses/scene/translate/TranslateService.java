package com.jueyuantech.glasses.scene.translate;

import static com.jueyuantech.glasses.common.Constants.STT_FUNC_DEFAULT;

import android.app.Service;
import android.content.Intent;
import android.os.IBinder;
import android.os.Handler;
import android.os.Looper;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.jueyuantech.glasses.bean.LanguageTag;
import com.jueyuantech.glasses.common.Constants;
import com.jueyuantech.glasses.device.DeviceManager;
import com.jueyuantech.glasses.device.H6ClientProvider;
import com.jueyuantech.glasses.R;
import com.jueyuantech.glasses.scene.speech.Speech;
import com.jueyuantech.glasses.scene.speech.SpeechSceneErrorHelper;
import com.jueyuantech.glasses.scene.speech.api.SpeechCallback;
import com.jueyuantech.glasses.scene.speech.api.SpeechSession;
import com.jueyuantech.glasses.scene.speech.capture.AudioChannelDescriptor;
import com.jueyuantech.glasses.scene.speech.process.audiototext.AudioToTextResult;
import com.jueyuantech.glasses.scene.speech.process.texttotext.TextToTextResult;
import com.jueyuantech.glasses.scene.speech.session.SpeechError;
import com.jueyuantech.glasses.stt.SttConfigManager;
import com.jueyuantech.glasses.util.LogUtil;
import com.jueyuantech.glasses.util.MmkvUtil;
import com.jueyuantech.glasses.util.Utils;
import com.jueyuantech.venussdk.VNCommon;
import com.jueyuantech.venussdk.VNConstant;
import com.jueyuantech.venussdk.VNTwin;
import com.jueyuantech.venussdk.bean.LanguageHint;
import com.jueyuantech.venussdk.bean.TextDirection;
import com.jueyuantech.venussdk.bean.VNSttInfo;
import com.jueyuantech.venussdk.cb.VNCommonCallBack;
import com.jytekai.floatair.device.core.runtime.biz.FABizPayload;
import com.jytekai.floatair.device.ext.translate.TranscribeExtClient;
import com.jytekai.floatair.device.ext.translate.TranslateExtClient;

import java.util.List;

/*
 * ---------------------------------------------------------------------------
 * TranslateService vs SttSceneService (scene/sttcore/SttSceneService.java)
 * ---------------------------------------------------------------------------
 * 两者在结构上高度对称，都是承载翻译/转写业务的独立 Service，
 * 通过 Speech service 打开 SpeechSession，将结果推送到眼镜端。
 *
 * 主要区别：
 * 1) 入口 / 门面不同：
 *    - 本类（TranslateService）由 TranslateSceneController 驱动，
 *      通过 EXTRA_FUNC (STT_FUNC_TRANSLATE / STT_FUNC_TRANSCRIBE) +
 *      EXTRA_BIZ_MODE 区分业务形态；
 *    - SttSceneService 由 SttSceneController 驱动，使用 EXTRA_OWNER_ID
 *      (OWNER_TRANSLATE / OWNER_TRANSCRIBE) + EXTRA_FUNC + EXTRA_MODE。
 * 2) 状态存储不同：
 *    - 本类 -> TranslateSceneStore / TranslateSceneSnapshot；
 *    - SttSceneService -> SttSceneStore / SttSceneSnapshot。
 * 3) 配置源不同：
 *    - 本类 -> TranslateSceneFeatures（包内可见 final class）；
 *    - SttSceneService -> SttSceneFeatures（public final class）。
 * 4) 启动参数不同：
 *    - 本类：EXTRA_BIZ_MODE（TranslateSceneValues.BIZ_MODE_*）；
 *    - SttSceneService：EXTRA_OWNER_ID + EXTRA_MODE（SttSceneValues.MODE_*）。
 * ---------------------------------------------------------------------------
 */
public class TranslateService extends Service {
    public static final String ACTION_START = "com.jueyuantech.glasses.action.TRANSLATE_SCENE_START";
    public static final String ACTION_PAUSE = "com.jueyuantech.glasses.action.TRANSLATE_SCENE_PAUSE";
    public static final String ACTION_RESUME = "com.jueyuantech.glasses.action.TRANSLATE_SCENE_RESUME";
    public static final String ACTION_STOP = "com.jueyuantech.glasses.action.TRANSLATE_SCENE_STOP";
    public static final String EXTRA_FUNC = "extra_func";
    public static final String EXTRA_BIZ_MODE = "extra_biz_mode";

    private static final int DEVICE_ENGINE_STATE_STOPPED = 0;
    private static final int DEVICE_ENGINE_STATE_STARTED = 1;
    private static final int STARTUP_PROGRESS_OPA = 80;
    private static final String STARTUP_PROGRESS_TEXT = "启动中";
    private static final String DEFAULT_LISTENING_HINT_TEXT = "Listening...";

    @Nullable
    private SpeechSession speechSession;
    @Nullable
    private String runningFunc;
    @Nullable
    private String runningBizMode;
    @Nullable
    private String activeDeviceMsgId;
    @Nullable
    private TranslateSessionRecorder sessionRecorder;
    @Nullable
    private TranscribeExtClient transcribeExtClient;
    @Nullable
    private TranslateExtClient translateExtClient;
    private boolean touchListenerRegistered;
    private boolean deviceSilence = true;
    private boolean startupInFlight;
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
            TranslateSceneSnapshot snapshot = TranslateSceneStore.getInstance().getSnapshot();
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
        sessionRecorder = new TranslateSessionRecorder(this);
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
        if (ACTION_STOP.equals(action)) {
            stopScene();
        } else if (ACTION_PAUSE.equals(action)) {
            if (!TranslateSceneFeatures.ENABLE_PAUSE_RESUME_CONTROL) {
                return START_STICKY;
            }
            pauseEngine();
        } else if (ACTION_RESUME.equals(action)) {
            if (!TranslateSceneFeatures.ENABLE_PAUSE_RESUME_CONTROL) {
                return START_STICKY;
            }
            resumeEngine();
        } else if (ACTION_START.equals(action)) {
            enterScene(intent.getStringExtra(EXTRA_FUNC), intent.getStringExtra(EXTRA_BIZ_MODE));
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

    private void enterScene(@Nullable String func, @Nullable String bizMode) {
        String nextFunc = normalizeFunc(func);
        String nextBizMode = normalizeBizMode(bizMode);
        TranslateSceneSnapshot snapshot = TranslateSceneStore.getInstance().getSnapshot();
        LogUtil.i("TranslateDbg enterScene nextFunc=" + nextFunc
                + ", nextBizMode=" + nextBizMode
                + ", snapshotState=" + snapshot.getState()
                + ", snapshotFunc=" + snapshot.getFunc()
                + ", snapshotBizMode=" + snapshot.getBizMode());
        if (snapshot.isEntered()
                && nextFunc.equals(snapshot.getFunc())
                && nextBizMode.equals(snapshot.getBizMode())) {
            return;
        }

        stopCurrentSessionOnly();
        registerTouchListenerIfNeeded();
        runningFunc = nextFunc;
        runningBizMode = nextBizMode;
        startEngine(true);
    }

    private void pauseEngine() {
        TranslateSceneSnapshot snapshot = TranslateSceneStore.getInstance().getSnapshot();
        LogUtil.i("TranslateDbg pauseEngine snapshotState=" + snapshot.getState()
                + ", func=" + snapshot.getFunc());
        if (!snapshot.isStarted()) {
            return;
        }
        hideStartupProgress();
        resetListeningHintState();
        stopCurrentSessionOnly();
        syncDeviceEngineState(DEVICE_ENGINE_STATE_STOPPED);
        TranslateSceneStore.getInstance().onPaused();
    }

    private void resumeEngine() {
        TranslateSceneSnapshot snapshot = TranslateSceneStore.getInstance().getSnapshot();
        LogUtil.i("TranslateDbg resumeEngine snapshotState=" + snapshot.getState()
                + ", runningFunc=" + runningFunc);
        if (!snapshot.isPaused() || runningFunc == null || runningFunc.isEmpty()) {
            return;
        }
        startEngine(false);
    }

    private void stopScene() {
        LogUtil.i("TranslateDbg stopScene runningFunc=" + runningFunc);
        hideStartupProgress();
        startupInFlight = false;
        resetListeningHintState();
        syncDeviceEngineState(DEVICE_ENGINE_STATE_STOPPED);
        unregisterTouchListenerIfNeeded();
        stopCurrentSessionOnly();
        runningFunc = null;
        runningBizMode = null;
        activeDeviceMsgId = null;
        TranslateSceneStore.getInstance().onStopped();
        stopSelf();
    }

    private void startEngine(boolean resetMessages) {
        String func = normalizeFunc(runningFunc);
        runningFunc = func;
        String bizMode = normalizeBizMode(runningBizMode);
        runningBizMode = bizMode;
        LogUtil.i("TranslateDbg startEngine resetMessages=" + resetMessages + ", func=" + func);
        activeDeviceMsgId = null;
        startupInFlight = true;
        applyDeviceSttConfig(func);
        if (resetMessages) {
            TranslateSceneStore.getInstance().onStarting(func, bizMode);
        } else {
            TranslateSceneStore.getInstance().onResuming();
        }
        syncDeviceEngineState(DEVICE_ENGINE_STATE_STARTED);
        showStartupProgress();
        speechSession = Speech.service(this).openSession(
                TranslateSceneSpecFactory.build(this, func, bizMode),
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
        if (!TranslateSceneFeatures.ENABLE_PAUSE_RESUME_CONTROL || !isH6BoundDevice() || touchListenerRegistered) {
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
            LogUtil.i("TranslateDbg showProgress skipped"
                    + " isH6=" + isH6BoundDevice()
                    + " connected=" + DeviceManager.getInstance().isDeviceConnected());
            return;
        }
        LogUtil.i("TranslateDbg showProgress visible=1 opa=" + STARTUP_PROGRESS_OPA + " text=" + STARTUP_PROGRESS_TEXT);
        DeviceManager.getInstance().requestShowProgress(
                STARTUP_PROGRESS_OPA,
                STARTUP_PROGRESS_TEXT,
                new VNCommonCallBack<Void>() {
                    @Override
                    public void onDelivered() {
                        LogUtil.i("TranslateDbg showProgress delivered");
                    }

                    @Override
                    public void onSuccess(Void unused) {
                        LogUtil.i("TranslateDbg showProgress success");
                    }

                    @Override
                    public void onError(int code, String msg) {
                        LogUtil.w("TranslateDbg showProgress error code=" + code + " msg=" + msg);
                    }
                }
        );
    }

    private void hideStartupProgress() {
        hideStartupProgress(null);
    }

    private void hideStartupProgress(@Nullable Runnable afterDismissed) {
        if (!isH6BoundDevice() || !DeviceManager.getInstance().isDeviceConnected()) {
            LogUtil.i("TranslateDbg hideProgress skipped"
                    + " isH6=" + isH6BoundDevice()
                    + " connected=" + DeviceManager.getInstance().isDeviceConnected());
            if (afterDismissed != null) {
                afterDismissed.run();
            }
            return;
        }
        LogUtil.i("TranslateDbg hideProgress visible=0 (progress api)");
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
                LogUtil.i("TranslateDbg hideProgress delivered");
            }

            @Override
            public void onSuccess(Void unused) {
                LogUtil.i("TranslateDbg hideProgress success");
                completeIfNeeded();
            }

            @Override
            public void onError(int code, String msg) {
                LogUtil.w("TranslateDbg hideProgress error code=" + code + " msg=" + msg);
                completeIfNeeded();
            }
        });
    }

    private void syncDeviceEngineState(int state) {
        if (!TranslateSceneFeatures.ENABLE_PAUSE_RESUME_CONTROL
                || !isH6BoundDevice()
                || !DeviceManager.getInstance().isDeviceConnected()) {
            return;
        }
        LogUtil.i("TranslateDbg setState state=" + state + " func=" + runningFunc);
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
            return;
        }
        DeviceSttConfig config = buildDeviceSttConfig(sttFunc);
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
            return TranslateSceneValues.CHANNEL_MAIN;
        }
        int twinMode = (int) MmkvUtil.decode(
                Constants.MMKV_SPEECH_TWIN_AUDIO_MODE_KEY,
                Constants.SPEECH_TWIN_AUDIO_MODE_DEFAULT
        );
        return twinMode == VNTwin.AUDIO_MODE_NOISE_REDUCTION
                ? TranslateSceneValues.CHANNEL_CH0
                : TranslateSceneValues.CHANNEL_CH1;
    }

    private boolean maybePushResultToDevice(@NonNull AudioToTextResult result) {
        if (!DeviceManager.getInstance().isDeviceConnected()) {
            return false;
        }
        if (!resolveForwardResultChannelId().equalsIgnoreCase(result.getChannelId())) {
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
    private String normalizeBizMode(@Nullable String bizMode) {
        return TranslateSceneValues.BIZ_MODE_TRANSLATE.equals(bizMode)
                ? TranslateSceneValues.BIZ_MODE_TRANSLATE
                : TranslateSceneValues.BIZ_MODE_MUTUAL;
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
        int audioSourceIndicator = captureSource == Constants.SPEECH_CAPTURE_SOURCE_PHONE
                ? VNConstant.SttConfig.AudioSource.PHONE
                : VNConstant.SttConfig.AudioSource.GLASSES;

        int micDirectional = (int) MmkvUtil.decode(Constants.MMKV_MIC_DIRECTIONAL_KEY, Constants.MIC_DIRECTIONAL_DEFAULT);
        int venusMicDirectional = VNConstant.SttConfig.MicDirectional.OMNI;
        if (isH6BoundDevice() && captureSource == Constants.SPEECH_CAPTURE_SOURCE_TWIN_AUDIO) {
            int twinMode = (int) MmkvUtil.decode(Constants.MMKV_SPEECH_TWIN_AUDIO_MODE_KEY, Constants.SPEECH_TWIN_AUDIO_MODE_DEFAULT);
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
        if (Constants.STT_FUNC_TRANSCRIBE.equals(sttFunc)) {
            languageHint.setMode(0);
            LanguageTag source = SttConfigManager.getInstance().getSourceLanTag(
                    SttConfigManager.getInstance().getEngine(),
                    sttFunc
            );
            if (source != null) {
                languageHint.setSource(source.getTitle());
                textDirection.setSource(source.getTextDirection());
            }
        } else if (Constants.STT_FUNC_TRANSLATE.equals(sttFunc)) {
            languageHint.setMode(1);
            LanguageTag source = SttConfigManager.getInstance().getSourceLanTag(
                    SttConfigManager.getInstance().getEngine(),
                    sttFunc
            );
            if (source != null) {
                languageHint.setSource(source.getTitle());
                textDirection.setSource(source.getTextDirection());
                LanguageTag target = SttConfigManager.getInstance().getTargetLanTag(
                        SttConfigManager.getInstance().getEngine(),
                        sttFunc,
                        source.getTag()
                );
                if (target != null) {
                    languageHint.setTarget(target.getTitle());
                    textDirection.setTarget(target.getTextDirection());
                }
            }
        }
        return new DeviceSttConfig(
                venusView,
                venusTextMode,
                transShowMode,
                audioSourceIndicator,
                venusMicDirectional,
                languageHint,
                textDirection
        );
    }

    private void applyH3DeviceSttConfig(@NonNull DeviceSttConfig config) {
        VNCommon.setTextMode(config.venusView, config.venusTextMode, null);
        if (config.transShowMode != null) {
            VNCommon.setTransMode(config.venusView, config.transShowMode, null);
        }
        VNCommon.setAudioSourceIndicator(config.venusView, config.audioSourceIndicator, null);
        VNCommon.setMicDirectional(config.venusView, config.venusMicDirectional, null);
        // VNCommon.setLanguageHint(config.venusView, config.languageHint, null);
        VNCommon.setTextDirection(config.venusView, config.textDirection, null);
    }

    private void applyH6DeviceSttConfig(@NonNull DeviceSttConfig config) {
        if (config.venusView == VNConstant.View.TRANSLATE) {
            TranslateExtClient client = getTranslateExtClient();
            if (client == null) {
                LogUtil.w("TranslateService applyH6DeviceSttConfig translate client unavailable");
                return;
            }
            client.sendSetTextMode(config.venusTextMode, null);
            if (config.transShowMode != null) {
                client.sendSetTransMode(config.transShowMode, null);
            }
            client.sendSetAudioSourceIndicator(config.audioSourceIndicator, null);
            // client.sendSetMicDirectional(config.venusMicDirectional, null);
            // client.sendSetLanguageHint(config.languageHint, null);
            client.sendSetTextDirection(config.textDirection, null);
            return;
        }

        TranscribeExtClient client = getTranscribeExtClient();
        if (client == null) {
            LogUtil.w("TranslateService applyH6DeviceSttConfig transcribe client unavailable");
            return;
        }
        client.sendSetTextMode(config.venusTextMode, null);
        client.sendSetAudioSourceIndicator(config.audioSourceIndicator, null);
        // client.sendSetMicDirectional(config.venusMicDirectional, null);
        // client.sendSetLanguageHint(config.languageHint, null);
        client.sendSetTextDirection(config.textDirection, null);
    }

    private void resetListeningHintState() {
        listeningHintHandler.removeCallbacks(listeningHintRunnable);
        deviceSilence = true;
    }

    private void onDeviceSpeechActivity() {
        listeningHintHandler.removeCallbacks(listeningHintRunnable);
        deviceSilence = false;
        listeningHintHandler.postDelayed(listeningHintRunnable,
                TranslateSceneFeatures.LISTENING_HINT_SILENCE_TIMEOUT_MS);
    }

    private void handleListeningSilenceTimeout() {
        if (deviceSilence || runningFunc == null || runningFunc.isEmpty() || speechSession == null) {
            return;
        }
        deviceSilence = true;
        if (TranslateSceneFeatures.ENABLE_IN_PROGRESS_LISTENING_HINT) {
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
                LogUtil.w("TranslateService pushH6HintToDevice translate client unavailable");
                return;
            }
            client.sendUpdateSttInfo(sttInfo);
            return;
        }
        TranscribeExtClient client = getTranscribeExtClient();
        if (client == null) {
            LogUtil.w("TranslateService pushH6HintToDevice transcribe client unavailable");
            return;
        }
        client.sendUpdateSttInfo(sttInfo);
    }

    @NonNull
    private String resolveListeningHintText(@NonNull String sttFunc) {
        LanguageTag source = SttConfigManager.getInstance().getSourceLanTag(
                SttConfigManager.getInstance().getEngine(),
                sttFunc
        );
        return source == null ? DEFAULT_LISTENING_HINT_TEXT : sanitizeListeningHint(source.getListeningStr());
    }

    @NonNull
    private String resolveListeningHintTextForTarget(@NonNull String sttFunc) {
        LanguageTag source = SttConfigManager.getInstance().getSourceLanTag(
                SttConfigManager.getInstance().getEngine(),
                sttFunc
        );
        if (source == null) {
            return DEFAULT_LISTENING_HINT_TEXT;
        }
        LanguageTag target = SttConfigManager.getInstance().getTargetLanTag(
                SttConfigManager.getInstance().getEngine(),
                sttFunc,
                source.getTag()
        );
        return target == null ? DEFAULT_LISTENING_HINT_TEXT : sanitizeListeningHint(target.getListeningStr());
    }

    @NonNull
    private String sanitizeListeningHint(@Nullable String text) {
        return text == null || text.trim().isEmpty() ? DEFAULT_LISTENING_HINT_TEXT : text;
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
            activeDeviceMsgId = "translate_" + result.getChannelId() + "_" + System.currentTimeMillis();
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
                LogUtil.w("TranslateService pushH6ResultToDevice translate client unavailable");
                return false;
            }
            return client.sendUpdateSttInfo(payload.sttInfo);
        }
        TranscribeExtClient client = getTranscribeExtClient();
        if (client == null) {
            LogUtil.w("TranslateService pushH6ResultToDevice transcribe client unavailable");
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

        private DeviceSttConfig(int venusView,
                                int venusTextMode,
                                @Nullable Integer transShowMode,
                                int audioSourceIndicator,
                                int venusMicDirectional,
                                @NonNull LanguageHint languageHint,
                                @NonNull TextDirection textDirection) {
            this.venusView = venusView;
            this.venusTextMode = venusTextMode;
            this.transShowMode = transShowMode;
            this.audioSourceIndicator = audioSourceIndicator;
            this.venusMicDirectional = venusMicDirectional;
            this.languageHint = languageHint;
            this.textDirection = textDirection;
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
            LogUtil.i("TranslateDbg onSessionStarted sessionId=" + sessionId + " func=" + runningFunc);
            startupInFlight = false;
            hideStartupProgress(TranslateService.this::dispatchStartupSuccessHint);
            if (sessionRecorder != null) {
                sessionRecorder.onSessionStarted(
                        normalizeFunc(runningFunc),
                        normalizeBizMode(runningBizMode)
                );
            }
            TranslateSceneStore.getInstance().onStarted();
        }

        @Override
        public void onCaptureReady(@NonNull String sessionId, @NonNull List<AudioChannelDescriptor> channels) {
        }

        @Override
        public void onAudioFrame(@NonNull String sessionId, @NonNull String channelId, @NonNull byte[] pcm) {
            if (sessionRecorder != null) {
                sessionRecorder.onAudioFrame(channelId, pcm);
            }
        }

        @Override
        public void onAudioToTextResult(@NonNull String sessionId, @NonNull AudioToTextResult result) {
            if (sessionRecorder != null) {
                sessionRecorder.onResult(result);
            }
            TranslateSceneStore.getInstance().onResult(result);
            if (maybePushResultToDevice(result)) {
                onDeviceSpeechActivity();
                TranslateSceneStore.getInstance().onPreviewResult(result);
            }
        }

        @Override
        public void onTextToTextResult(@NonNull String sessionId, @NonNull TextToTextResult result) {
        }

        @Override
        public void onError(@NonNull String sessionId, @NonNull SpeechError error) {
            LogUtil.e("Translate session error: func=" + runningFunc
                    + ", code=" + error.getCode()
                    + ", message=" + error.getMessage());
            LogUtil.e("TranslateDbg onError sessionId=" + sessionId
                    + " code=" + error.getCode()
                    + " message=" + error.getMessage());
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
            int h3NotifId = ("translate_scene_" + sessionId).hashCode();
            SpeechSceneErrorHelper.handleSpeechServiceError(
                    TranslateService.this,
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
            runningBizMode = null;
            TranslateSceneStore.getInstance().onError(error.getMessage());
            stopSelf();
        }

        @Override
        public void onSessionClosed(@NonNull String sessionId) {
            if (sessionRecorder != null) {
                sessionRecorder.onSessionCompleted();
            }
        }
    };

    private void dispatchStartupSuccessHint() {
        if (speechSession == null || runningFunc == null || runningFunc.isEmpty()) {
            return;
        }
        pushInitialListeningHintToDevice();
    }
}
