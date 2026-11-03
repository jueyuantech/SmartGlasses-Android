package com.jueyuantech.glasses.stt.woker;

import static com.jueyuantech.glasses.common.Constants.AUDIO_INPUT_DEFAULT;
import static com.jueyuantech.glasses.common.Constants.AUDIO_INPUT_PHONE;
import static com.jueyuantech.glasses.common.Constants.AUDIO_INPUT_SCO;
import static com.jueyuantech.glasses.common.Constants.MIC_DIRECTIONAL_DEFAULT;
import static com.jueyuantech.glasses.common.Constants.MIC_DIRECTIONAL_FRONT;
import static com.jueyuantech.glasses.common.Constants.MIC_DIRECTIONAL_OMNI;
import static com.jueyuantech.glasses.common.Constants.MMKV_AUDIO_INPUT_KEY;
import static com.jueyuantech.glasses.common.Constants.MMKV_MIC_DIRECTIONAL_KEY;
import static com.jueyuantech.glasses.common.Constants.MMKV_TEXT_MODE_KEY;
import static com.jueyuantech.glasses.common.Constants.MMKV_TRANS_SHOW_MODE_KEY;
import static com.jueyuantech.glasses.common.Constants.STT_FUNC_TRANSCRIBE;
import static com.jueyuantech.glasses.common.Constants.STT_FUNC_TRANSLATE;
import static com.jueyuantech.glasses.common.Constants.TEXT_MODE_CURRENT_AND_HISTORICAL;
import static com.jueyuantech.glasses.common.Constants.TEXT_MODE_CURRENT_ONLY;
import static com.jueyuantech.glasses.common.Constants.TEXT_MODE_DEFAULT;
import static com.jueyuantech.glasses.common.Constants.TRANS_SHOW_MODE_DEFAULT;
import android.content.Context;
import android.text.TextUtils;

import androidx.annotation.Nullable;

import com.jueyuantech.glasses.R;
import com.jueyuantech.glasses.device.DeviceManager;
import com.jueyuantech.glasses.scene.speech.config.ProcessorRuntimeConfig;
import com.jueyuantech.glasses.scene.speech.config.catalog.CapabilityRegistry;
import com.jueyuantech.glasses.scene.speech.config.catalog.LanguageInfo;
import com.jueyuantech.glasses.stt.SttCore;
import com.jueyuantech.glasses.util.LogUtil;
import com.jueyuantech.glasses.util.MmkvUtil;
import com.jueyuantech.glasses.util.Utils;
import com.jueyuantech.venussdk.VNConstant;
import com.jueyuantech.venussdk.VNCommon;
import com.jueyuantech.venussdk.bean.LanguageHint;
import com.jueyuantech.venussdk.bean.TextDirection;
import com.jueyuantech.venussdk.bean.VNSttInfo;

import java.util.ArrayList;
import java.util.List;


public class SttWorker {

    private static volatile SttWorker singleton;
    private final Context mContext;

    /* Config Start */
    private int mVenusApp;
    private String mSttFunc;
    private int mAudioInput = AUDIO_INPUT_DEFAULT;
    private String STR_LISTENING_TRANSCRIBE = "";
    private String STR_LISTENING_TRANSLATE = "";
    /* Config End */

    private final SttCore mCore;

    public static final int STATE_STOPPED = SttCore.STATE_STOPPED;
    public static final int STATE_STOPPING = SttCore.STATE_STOPPING;
    public static final int STATE_STARTING = SttCore.STATE_STARTING;
    public static final int STATE_STARTED = SttCore.STATE_STARTED;
    private int mCurState = STATE_STOPPED;

    private SttWorker(Context context) {
        mContext = context.getApplicationContext();
        mCore = new SttCore(mContext.getApplicationContext());
        mCore.setListener(mCoreListener);
        initWorker();
    }

    public static SttWorker getInstance() {
        if (singleton == null) {
            throw new IllegalStateException("SttWorker is not initialized. Call init() before getInstance().");
        }
        return singleton;
    }

    /**
     * 初始化方法，应该在Application中调用
     *
     * @param context
     */
    public static void init(Context context) {
        if (singleton == null) {
            synchronized (SttWorker.class) {
                if (singleton == null) {
                    singleton = new SttWorker(context);
                }
            }
        }
    }

    private void initWorker() {
        DeviceManager.getInstance().addDeviceServiceListener(serviceListener);
    }

    private void applyDeviceSttConfig(String sttFunc) {
        mSttFunc = sttFunc;
        mVenusApp = VNConstant.View.TRANSCRIBE;
        if (STT_FUNC_TRANSCRIBE.equals(sttFunc)) {
            mVenusApp = VNConstant.View.TRANSCRIBE;
        } else if (STT_FUNC_TRANSLATE.equals(sttFunc)) {
            mVenusApp = VNConstant.View.TRANSLATE;
        }

        int textMode = (int) MmkvUtil.decode(MMKV_TEXT_MODE_KEY, TEXT_MODE_DEFAULT);
        int venusTextMode = VNConstant.SttConfig.TextMode.CURRENT_ONLY;
        if (textMode == TEXT_MODE_CURRENT_ONLY) {
            venusTextMode = VNConstant.SttConfig.TextMode.CURRENT_ONLY;
        } else if (textMode == TEXT_MODE_CURRENT_AND_HISTORICAL) {
            venusTextMode = VNConstant.SttConfig.TextMode.CURRENT_AND_HISTORICAL;
        }
        VNCommon.setTextMode(mVenusApp, venusTextMode, null);

        int transShowMode = (int) MmkvUtil.decode(MMKV_TRANS_SHOW_MODE_KEY, TRANS_SHOW_MODE_DEFAULT);
        if (STT_FUNC_TRANSLATE.equals(sttFunc)) {
            VNCommon.setTransMode(mVenusApp, transShowMode, null);
        }

        mAudioInput = (int) MmkvUtil.decode(MMKV_AUDIO_INPUT_KEY, AUDIO_INPUT_DEFAULT);
        int venusAudioInput = VNConstant.SttConfig.AudioSource.GLASSES;
        if (mAudioInput == AUDIO_INPUT_SCO) {
            venusAudioInput = VNConstant.SttConfig.AudioSource.GLASSES;
        } else if (mAudioInput == AUDIO_INPUT_PHONE) {
            venusAudioInput = VNConstant.SttConfig.AudioSource.PHONE;
        }
        VNCommon.setAudioSourceIndicator(mVenusApp, venusAudioInput, null);

        int micDirectional = (int) MmkvUtil.decode(MMKV_MIC_DIRECTIONAL_KEY, MIC_DIRECTIONAL_DEFAULT);
        int venusMicDirectional = VNConstant.SttConfig.MicDirectional.OMNI;
        if (micDirectional == MIC_DIRECTIONAL_OMNI) {
            venusMicDirectional = VNConstant.SttConfig.MicDirectional.OMNI;
        } else if (micDirectional == MIC_DIRECTIONAL_FRONT) {
            venusMicDirectional = VNConstant.SttConfig.MicDirectional.FRONT;
        }
        VNCommon.setMicDirectional(mVenusApp, venusMicDirectional, null);

        ProcessorRuntimeConfig config = SttCore.getRunningConfig();
        CapabilityRegistry registry = CapabilityRegistry.getInstance(mContext);
        LanguageHint languageHint = new LanguageHint();
        TextDirection textDirection = new TextDirection();
        if (STT_FUNC_TRANSCRIBE.equals(sttFunc)) {
            languageHint.setMode(0);
            String sourceLangId = config != null ? config.getSourceLanguageId() : null;
            if (!TextUtils.isEmpty(sourceLangId)) {
                LanguageInfo sourceInfo = registry.getLanguageCatalog().find(sourceLangId);
                if (sourceInfo != null) {
                    languageHint.setSource(sourceInfo.getTitle());
                    textDirection.setSource(sourceInfo.getTextDirection());
                }
            }
        } else if (STT_FUNC_TRANSLATE.equals(sttFunc)) {
            languageHint.setMode(1);
            String sourceLangId = config != null ? config.getSourceLanguageId() : null;
            if (!TextUtils.isEmpty(sourceLangId)) {
                LanguageInfo sourceInfo = registry.getLanguageCatalog().find(sourceLangId);
                if (sourceInfo != null) {
                    languageHint.setSource(sourceInfo.getTitle());
                    textDirection.setSource(sourceInfo.getTextDirection());
                }
                String targetLangId = config != null ? config.getTargetLanguageId() : null;
                if (!TextUtils.isEmpty(targetLangId)) {
                    LanguageInfo targetInfo = registry.getLanguageCatalog().find(targetLangId);
                    if (targetInfo != null) {
                        languageHint.setTarget(targetInfo.getTitle());
                        textDirection.setTarget(targetInfo.getTextDirection());
                    }
                }
            }
        }
        VNCommon.setLanguageHint(mVenusApp, languageHint, null);
        VNCommon.setTextDirection(mVenusApp, textDirection, null);

        initListeningStr(sttFunc);
        switchSilenceState(true);
    }

    public void startWork(String func) {
        LogUtil.i("==> startWork mCurState " + mCurState);
        if (mCore != null && mCore.getCurState() != SttCore.STATE_STOPPED) {
            LogUtil.i("==> startWork Ignore");
            return;
        }
        try {
            PrompterFollowWorker.getInstance().stopWork();
        } catch (Throwable ignored) {
        }
        if (mCore != null) {
            mCore.startWork(func);
        }
    }

    public void stopWork() {
        LogUtil.i("==> stopWork mCurState " + mCurState);
        if (mCore != null) {
            mCore.stopWork();
        }
    }

    public void setWorkingState(int state) {
        LogUtil.i("==> " + state);
        mCurState = state;
        switch (state) {
            case STATE_STOPPED:
                notifyOnWorkerStop();
                break;
            case STATE_STOPPING:
                notifyOnWorkerStopping();
                break;
            case STATE_STARTING:
                notifyOnWorkerStarting();
                break;
            case STATE_STARTED:
                notifyOnWorkerStart();
                break;
            default:
        }
    }

    public boolean isBusy() {
        boolean isBusy = mCurState != STATE_STOPPED;
        LogUtil.i("isBusy " + isBusy);
        return isBusy;
    }

    public int getCurState() {
        return mCurState;
    }

    public String getWorkingFunc() {
        return mSttFunc;
    }

    private boolean isSilence = false;

    private void switchSilenceState(boolean silence) {
        if (isSilence != silence) {
            isSilence = silence;
            notifyOnAudioTrackStateChanged(silence);
        }
    }

    private void sendSttMessageToDevice(int type, String transcribeStr, String translateStr) {
        VNSttInfo sttInfo = new VNSttInfo();
        sttInfo.setTranscribe(transcribeStr);
        sttInfo.setTranslate(translateStr);
        sttInfo.setActionType(type);
        sttInfo.setMsgType(VNConstant.SttInfo.MsgType.STT);
        sttInfo.setCreatedAt(Utils.getTimezoneOffsetTimestampSeconds());

        VNCommon.updateSttInfo(mVenusApp, sttInfo, null);
    }

    private void sendSysMessageToDevice(String msg) {
        VNSttInfo sttInfo = new VNSttInfo();
        sttInfo.setActionType(VNConstant.SttInfo.ActionType.NEW);
        sttInfo.setMsgType(VNConstant.SttInfo.MsgType.SYS);
        sttInfo.setTranscribe(msg);
        sttInfo.setCreatedAt(Utils.getTimezoneOffsetTimestampSeconds());

        VNCommon.updateSttInfo(mVenusApp, sttInfo, null);
    }

    private void sendHintMessageToDevice(String transcribeHintStr, String translateHintStr) {
        VNSttInfo sttInfo = new VNSttInfo();
        sttInfo.setActionType(VNConstant.SttInfo.ActionType.NEW);
        sttInfo.setMsgType(VNConstant.SttInfo.MsgType.HINT);
        sttInfo.setTranscribe(transcribeHintStr);
        sttInfo.setTranslate(translateHintStr);
        sttInfo.setCreatedAt(Utils.getTimezoneOffsetTimestampSeconds());

        VNCommon.updateSttInfo(mVenusApp, sttInfo, null);
    }

    private void initListeningStr(String func) {
        ProcessorRuntimeConfig config = SttCore.getRunningConfig();
        CapabilityRegistry registry = CapabilityRegistry.getInstance(mContext);
        if (STT_FUNC_TRANSCRIBE.equals(func)) {
            String sourceLangId = config != null ? config.getSourceLanguageId() : null;
            if (!TextUtils.isEmpty(sourceLangId)) {
                LanguageInfo sourceInfo = registry.getLanguageCatalog().find(sourceLangId);
                if (sourceInfo != null) {
                    STR_LISTENING_TRANSCRIBE = sourceInfo.getListeningText();
                }
            }
            STR_LISTENING_TRANSLATE = "";

        } else if (STT_FUNC_TRANSLATE.equals(func)) {
            String sourceLangId = config != null ? config.getSourceLanguageId() : null;
            if (!TextUtils.isEmpty(sourceLangId)) {
                LanguageInfo sourceInfo = registry.getLanguageCatalog().find(sourceLangId);
                if (sourceInfo != null) {
                    STR_LISTENING_TRANSCRIBE = sourceInfo.getListeningText();
                }
                String targetLangId = config != null ? config.getTargetLanguageId() : null;
                if (!TextUtils.isEmpty(targetLangId)) {
                    LanguageInfo targetInfo = registry.getLanguageCatalog().find(targetLangId);
                    if (targetInfo != null) {
                        STR_LISTENING_TRANSLATE = targetInfo.getListeningText();
                    }
                }
            }
        }
    }

    private final SttCore.Listener mCoreListener = new SttCore.Listener() {
        @Override
        public void onStateChanged(int state) {
            setWorkingState(state);
        }

        @Override
        public void onInitComplete(String funcType, String engineType, String audioSource) {
            applyDeviceSttConfig(funcType);
            notifyOnWorkerInitComplete(funcType, engineType, audioSource);
        }

        @Override
        public void onWorkerErr(int code, String cause) {
            notifyOnWorkerErr(code, cause);
        }

        @Override
        public void onEngineStart() {
            notifyOnEngineStart();
        }

        @Override
        public void onEngineStop() {
            notifyOnEngineStop();
        }

        @Override
        public void onEngineErr(int code, String cause) {
            notifyOnEngineErr(code, cause);
        }

        @Override
        public void onEngineTick(long time) {
            notifyOnEngineTick(time);
        }

        @Override
        public void onRecorderStart(String audioFilePath, String audioFileName) {
            notifyOnRecorderStart(audioFilePath, audioFileName);
        }

        @Override
        public void onRecorderStop() {
            notifyOnRecorderStop();
        }

        @Override
        public void onRecorderErr(int code, String cause) {
            notifyOnRecorderErr(code, cause);
        }

        @Override
        public void onSysMessage(int level, String msg) {
            notifyOnSysMessage(level, msg);
            sendSysMessageToDevice(msg);
        }

        @Override
        public void onSttMessage(int updateType, String transcribeStr, String translateStr, boolean isEnd) {
            notifyOnSttMessage(updateType, transcribeStr, translateStr, isEnd);
        }

        @Override
        public void onSilenceChanged(boolean silence) {
            switchSilenceState(silence);
        }
    };

    List<WorkerCallback> workerCallbacks = new ArrayList<>();

    public void addSttWorkerCallback(WorkerCallback callback) {
        synchronized (workerCallbacks) {
            if (!workerCallbacks.contains(callback)) {
                workerCallbacks.add(callback);
            }
        }
    }

    public void removeSttWorkerCallback(WorkerCallback callback) {
        synchronized (workerCallbacks) {
            if (workerCallbacks.contains(callback)) {
                workerCallbacks.remove(callback);
            }
        }
    }

    private void notifyOnWorkerInitComplete(String funcType, String engineType, String audioSource) {
        LogUtil.mark();
        for (WorkerCallback listener : workerCallbacks) {
            if (null != listener) {
                listener.onWorkerInitComplete(funcType, engineType, audioSource);
            }
        }
    }

    private void notifyOnWorkerStarting() {
        LogUtil.mark();
        for (WorkerCallback listener : workerCallbacks) {
            if (null != listener) {
                listener.onWorkerStarting();
            }
        }
    }

    private void notifyOnWorkerStart() {
        LogUtil.mark();
        for (WorkerCallback listener : workerCallbacks) {
            if (null != listener) {
                listener.onWorkerStart();
            }
        }
    }

    private void notifyOnWorkerStopping() {
        LogUtil.mark();
        for (WorkerCallback listener : workerCallbacks) {
            if (null != listener) {
                listener.onWorkerStopping();
            }
        }
    }

    private void notifyOnWorkerStop() {
        LogUtil.mark();
        for (WorkerCallback listener : workerCallbacks) {
            if (null != listener) {
                listener.onWorkerStop();
            }
        }
    }

    private void notifyOnWorkerErr(int code, String cause) {
        LogUtil.i("[" + code + "]" + cause);
        for (WorkerCallback listener : workerCallbacks) {
            if (null != listener) {
                listener.onWorkerErr(code, getErrPrompt(code), cause);
            }
        }
        sendSysMessageToDevice("[" + code + "]" + getErrPrompt(code));
    }

    private void notifyOnEngineStart() {
        LogUtil.mark();
        for (WorkerCallback listener : workerCallbacks) {
            if (null != listener) {
                listener.onEngineStart();
            }
        }
    }

    private void notifyOnEngineStop() {
        LogUtil.mark();
        for (WorkerCallback listener : workerCallbacks) {
            if (null != listener) {
                listener.onEngineStop();
            }
        }
    }

    private void notifyOnEngineErr(int code, String cause) {
        LogUtil.i("[" + code + "]" + cause);
        for (WorkerCallback listener : workerCallbacks) {
            if (null != listener) {
                listener.onEngineErr(code, mContext.getString(R.string.tips_stt_engine_err, code), cause);
            }
        }
        sendSysMessageToDevice(mContext.getString(R.string.tips_stt_engine_err, code));
    }

    private void notifyOnEngineTick(long time) {
        LogUtil.mark();
        for (WorkerCallback listener : workerCallbacks) {
            if (null != listener) {
                listener.onEngineTick(time);
            }
        }
    }

    private void notifyOnRecorderStart(String audioFilePath, String audioFileName) {
        LogUtil.mark();
        for (WorkerCallback listener : workerCallbacks) {
            if (null != listener) {
                listener.onRecorderStart(audioFilePath, audioFileName);
            }
        }
    }

    private void notifyOnRecorderStop() {
        LogUtil.mark();
        for (WorkerCallback listener : workerCallbacks) {
            if (null != listener) {
                listener.onRecorderStop();
            }
        }
    }

    private void notifyOnRecorderErr(int code, String cause) {
        LogUtil.i("[" + code + "]" + cause);
        for (WorkerCallback listener : workerCallbacks) {
            if (null != listener) {
                listener.onRecorderErr(code, getErrPrompt(code), cause);
            }
        }
        sendSysMessageToDevice("[" + code + "]" + getErrPrompt(code));
    }

    private void notifyOnSttMessage(int type, String transcribeStr, String translateStr, boolean isEnd) {
        LogUtil.mark();

        // UI and DB
        for (WorkerCallback listener : workerCallbacks) {
            if (null != listener) {
                listener.onSttMessage(type, transcribeStr, translateStr, isEnd);
            }
        }

        // Bt Device
        sendSttMessageToDevice(type, transcribeStr, translateStr);
    }

    private void notifyOnSysMessage(int level, String msg) {
        LogUtil.mark();
        for (WorkerCallback listener : workerCallbacks) {
            if (null != listener) {
                listener.onSysMessage(level, msg);
            }
        }
    }

    private void notifyOnHintMessage() {
        LogUtil.mark();
        if (STATE_STARTED != mCurState) {
            return;
        }

        for (WorkerCallback listener : workerCallbacks) {
            if (null != listener) {
                if (VNConstant.View.TRANSCRIBE == mVenusApp) {
                    listener.onHintMessage(STR_LISTENING_TRANSCRIBE, "");
                } else if (VNConstant.View.TRANSLATE == mVenusApp) {
                    listener.onHintMessage(STR_LISTENING_TRANSCRIBE, STR_LISTENING_TRANSLATE);
                }
            }
        }

        sendHintMessageToDevice(STR_LISTENING_TRANSCRIBE, STR_LISTENING_TRANSLATE);
    }

    private void notifyOnAudioTrackStateChanged(boolean silence) {
        LogUtil.mark();
        for (WorkerCallback listener : workerCallbacks) {
            if (null != listener) {
                listener.onAudioTrackStateChanged(silence);
            }
        }

        if (silence) {
            VNCommon.setAudioTrackState(mVenusApp, VNConstant.AudioTracker.SILENCE, null);
            notifyOnHintMessage();
        } else {
            VNCommon.setAudioTrackState(mVenusApp, VNConstant.AudioTracker.SPEAKING, null);
        }
    }

    private DeviceManager.DeviceServiceListener serviceListener = new DeviceManager.DeviceServiceListener() {
        @Override
        public void onStateChanged(int sysState) {
            if (!DeviceManager.getInstance().isDeviceConnected()) {
                // FIXME and STATE_STARTING also?
                if (STATE_STARTED == mCurState) {
                    notifyOnWorkerErr(STT_ERR_DEVICE_CONNECTION_LOST, "");
                    stopWork();
                }
            }
        }
    };

    private final int STT_ERR_DEVICE_CONNECTION_LOST = 1001001;
    private final int STT_ERR_NETWORK_UNAVAILABLE = 1001002;
    private final int STT_ERR_SERVER_REQ_TIMEOUT = 1001003;
    private final int STT_ERR_SERVER_AUTH_FAILED = 1001401;
    private final int STT_ERR_SERVER_REQ_FAILED = 1001005;

    private final int STT_ERR_PERMISSION_NOT_GRANTED = 1002001;

    private final int STT_ERR_HFP_LOST = 1003001;
    private final int STT_ERR_HFP_MISMATCH = 1003002;

    private final int STT_ERR_KEY_NOT_FOUND = 1004002;
    private final int STT_ERR_KEY_EMPTY = 1004003;
    private final int STT_ERR_KEY_PARSER = 1004004;

    private final int STT_ERR_RECORDER_ILLEGAL_ARGUMENT = 1005001;
    private final int STT_ERR_RECORDER_ILLEGAL_STATE = 1005002;
    private final int STT_ERR_RECORDER_PERMISSION_NOT_GRANTED = 1005003;

    private String getErrPrompt(int code) {
        String msg;
        switch (code) {
            case STT_ERR_DEVICE_CONNECTION_LOST:
                msg = mContext.getString(R.string.tips_stt_err_device_connection_lost);
                break;
            case STT_ERR_NETWORK_UNAVAILABLE:
                msg = mContext.getString(R.string.tips_stt_err_no_network_connection);
                break;
            case STT_ERR_SERVER_REQ_TIMEOUT:
                msg = mContext.getString(R.string.tips_stt_err_service_req_timeout);
                break;
            case STT_ERR_SERVER_AUTH_FAILED:
                msg = mContext.getString(R.string.tips_stt_err_service_auth_failed);
                break;
            case STT_ERR_SERVER_REQ_FAILED:
                msg = mContext.getString(R.string.tips_stt_err_service_req_failed);
                break;
            case STT_ERR_PERMISSION_NOT_GRANTED:
                msg = mContext.getString(R.string.tips_stt_err_permission_not_granted);
                break;
            case STT_ERR_HFP_LOST:
                msg = mContext.getString(R.string.tips_stt_err_hfp_lost);
                break;
            case STT_ERR_HFP_MISMATCH:
                msg = mContext.getString(R.string.tips_stt_err_hfp_mismatch);
                break;
            case STT_ERR_KEY_NOT_FOUND:
                msg = mContext.getString(R.string.tips_stt_err_key_not_found);
                break;
            case STT_ERR_KEY_EMPTY:
                msg = mContext.getString(R.string.tips_stt_err_key_empty);
                break;
            case STT_ERR_KEY_PARSER:
                msg = mContext.getString(R.string.tips_stt_err_key_parser);
                break;
            case STT_ERR_RECORDER_ILLEGAL_ARGUMENT:
                msg = mContext.getString(R.string.tips_stt_err_recorder_illegal_arg);
                break;
            case STT_ERR_RECORDER_ILLEGAL_STATE:
                msg = mContext.getString(R.string.tips_stt_err_recorder_illegal_state);
                break;
            case STT_ERR_RECORDER_PERMISSION_NOT_GRANTED:
                msg = mContext.getString(R.string.tips_stt_err_permission_not_granted);
                break;
            default:
                msg = mContext.getString(R.string.tips_stt_err_unknown);
        }
        return msg;
    }
}
