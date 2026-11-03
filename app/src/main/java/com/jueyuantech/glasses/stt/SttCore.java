package com.jueyuantech.glasses.stt;

import static com.jueyuantech.glasses.common.Constants.AUDIO_INPUT_DEFAULT;
import static com.jueyuantech.glasses.common.Constants.AUDIO_INPUT_PHONE;
import static com.jueyuantech.glasses.common.Constants.AUDIO_INPUT_SCO;
import static com.jueyuantech.glasses.common.Constants.AUDIO_RECORD_DEFAULT;
import static com.jueyuantech.glasses.common.Constants.AUDIO_RECORD_ENABLED;
import static com.jueyuantech.glasses.common.Constants.STT_FUNC_TRANSCRIBE;
import static com.jueyuantech.glasses.common.Constants.STT_FUNC_TRANSLATE;
import static com.jueyuantech.glasses.common.Constants.MMKV_AUDIO_INPUT_KEY;
import static com.jueyuantech.glasses.common.Constants.MMKV_AUDIO_RECORD_KEY;
import static com.jueyuantech.glasses.stt.engin.SttEngine.STT_MSG_TYPE_REC;
import static com.jueyuantech.glasses.stt.woker.WorkerCallback.MSG_TYPE_NEW;
import static com.jueyuantech.glasses.stt.woker.WorkerCallback.MSG_TYPE_UPDATE;

import android.Manifest;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothClass;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothProfile;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioRecord;
import android.media.MediaRecorder;
import android.net.ConnectivityManager;
import android.net.NetworkCapabilities;
import android.net.NetworkInfo;
import android.os.Build;
import android.os.Handler;
import android.os.Message;
import android.text.TextUtils;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.app.ActivityCompat;

import com.google.gson.Gson;
import com.jueyuantech.glasses.R;
import com.jueyuantech.glasses.device.DeviceManager;
import com.jueyuantech.glasses.scene.speech.config.ProcessorRuntimeConfig;
import com.jueyuantech.glasses.scene.speech.config.SpeechConfigFacade;
import com.jueyuantech.glasses.scene.sttcore.SttSceneValues;
import com.jueyuantech.glasses.stt.engin.SttEngine;
import com.jueyuantech.glasses.stt.engin.aispeech.AiSpeechStt;
import com.jueyuantech.glasses.stt.engin.azure.AzureStt;
import com.jueyuantech.glasses.stt.engin.azure.AzureSwedenCentralStt;
import com.jueyuantech.glasses.stt.engin.azure.AzureWestUSStt;
import com.jueyuantech.glasses.stt.engin.iflytek.IFlyTekStt;
import com.jueyuantech.glasses.stt.engin.iflytek.IFlyTekWebAsrNiuStt;
import com.jueyuantech.glasses.stt.engin.iflytek.IFlyTekWebAsrStt;
import com.jueyuantech.glasses.stt.engin.iflytek.IFlyTekWebIatMulStt;
import com.jueyuantech.glasses.stt.engin.mock.MockStt;
import com.jueyuantech.glasses.util.LogUtil;
import com.jueyuantech.glasses.util.MmkvUtil;
import com.jueyuantech.glasses.util.BroadcastUtil;

import java.io.File;
import java.io.FileNotFoundException;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

public class SttCore {
    public interface Listener {
        void onStateChanged(int state);

        void onInitComplete(String funcType, String engineType, String audioSource);

        void onWorkerErr(int code, String cause);

        void onEngineStart();

        void onEngineStop();

        void onEngineErr(int code, String cause);

        void onEngineTick(long time);

        void onRecorderStart(String audioFilePath, String audioFileName);

        void onRecorderStop();

        void onRecorderErr(int code, String cause);

        void onSysMessage(int level, String msg);

        void onSttMessage(int updateType, String transcribeStr, String translateStr, boolean isEnd);

        void onSilenceChanged(boolean silence);
    }

    public static final int STATE_STOPPED = 0;
    public static final int STATE_STOPPING = 1;
    public static final int STATE_STARTING = 2;
    public static final int STATE_STARTED = 3;

    private final Context mContext;
    private final AudioManager mAudioManager;
    private final BluetoothAdapter mBluetoothAdapter;
    private final ConnectivityManager mConnectivityManager;
    private final Gson gson = new Gson();

    private Listener mListener;

    private AudioRecord mAudioRecord;
    private Thread mRecordingThread;
    private boolean isRecording = false;

    private static final int SAMPLE_RATE_HZ = 16000;
    private static final int CHANNEL_CONFIG = AudioFormat.CHANNEL_IN_DEFAULT;
    private static final int AUDIO_FORMAT = AudioFormat.ENCODING_PCM_16BIT;

    @Nullable
    private static ProcessorRuntimeConfig sRunningConfig;

    private String mSttFunc;
    private SttEngine mSttEngine;
    private int mAudioInput = AUDIO_INPUT_DEFAULT;
    private int isAudioRecordEnabled = AUDIO_RECORD_DEFAULT;

    private int mCurState = STATE_STOPPED;
    private static final int MAX_RETRY_COUNT = 5;
    private static final int RETRY_DELAY_MS = 3000;
    private int mRetryCount = 0;

    private long lastSegmentId = 0;
    private boolean isSilence = false;

    @Nullable
    public static ProcessorRuntimeConfig getRunningConfig() {
        return sRunningConfig;
    }

    private static final int SILENCE_TIMEOUT = 1000 * 2;
    private static final int MSG_SILENCE = 1;
    private static final int MSG_START_WORK_NOW = 101;
    private static final int MSG_START_RECORDER = 201;
    private static final int MSG_START_RETRY = 301;
    private static final int MSG_RESET_RETRY_COUNT = 1001;

    private final Handler mHandler = new Handler() {
        @Override
        public void handleMessage(@NonNull Message msg) {
            switch (msg.what) {
                case MSG_SILENCE:
                    switchSilenceState(true);
                    break;
                case MSG_START_WORK_NOW:
                    startWorkNow();
                    break;
                case MSG_START_RECORDER:
                    startRecordAudio();
                    break;
                case MSG_START_RETRY:
                    startWorkInner();
                    break;
                case MSG_RESET_RETRY_COUNT:
                    resetRetryCount();
                    break;
            }
            super.handleMessage(msg);
        }
    };

    public SttCore(Context context) {
        mContext = context.getApplicationContext();
        mAudioManager = (AudioManager) mContext.getSystemService(Context.AUDIO_SERVICE);
        mBluetoothAdapter = BluetoothAdapter.getDefaultAdapter();
        mConnectivityManager = (ConnectivityManager) mContext.getSystemService(Context.CONNECTIVITY_SERVICE);
        initWorker();
    }

    public void setListener(Listener listener) {
        mListener = listener;
    }

    public int getCurState() {
        return mCurState;
    }

    public boolean isBusy() {
        return mCurState != STATE_STOPPED;
    }

    public String getWorkingFunc() {
        return mSttFunc;
    }

    private void initWorker() {
        if (mAudioManager.isBluetoothScoAvailableOffCall()) {
            IntentFilter intentFilter = new IntentFilter();
            intentFilter.addAction(AudioManager.ACTION_SCO_AUDIO_STATE_UPDATED);
            BroadcastUtil.registerExported(mContext, mBroadcastReceiver, intentFilter);
        }
    }

    public void startWork(String func) {
        LogUtil.i("==> startWork mCurState " + mCurState);
        if (mCurState != STATE_STOPPED) {
            LogUtil.i("==> startWork Ignore");
            return;
        }

        mHandler.sendEmptyMessage(MSG_RESET_RETRY_COUNT);
        String ownerId = STT_FUNC_TRANSLATE.equals(func) ? SttSceneValues.OWNER_TRANSLATE : SttSceneValues.OWNER_TRANSCRIBE;
        String processorId = com.jueyuantech.glasses.scene.speech.config.store.SpeechSelectionStore.getCurrentProcessorId(ownerId);
        init(mContext, processorId);
        startWorkInner();
    }

    public void stopWork() {
        LogUtil.i("==> stopWork mCurState " + mCurState);
        mHandler.removeMessages(MSG_START_RETRY);
        mHandler.sendEmptyMessage(MSG_RESET_RETRY_COUNT);
        stopWorkInner();
    }

    private void setWorkingState(int state) {
        LogUtil.i("==> " + state);
        mCurState = state;
        if (mListener != null) {
            mListener.onStateChanged(state);
        }
    }

    public void init(@NonNull Context context, @NonNull String processorId) {
        ProcessorRuntimeConfig config = SpeechConfigFacade.getInstance(context).resolveProcessorConfig(processorId);
        sRunningConfig = config;
        String pid = config.getProcessorId();
        mSttFunc = pid.contains("translate") ? STT_FUNC_TRANSLATE : STT_FUNC_TRANSCRIBE;
        mSttEngine = createInstance(context, config);
        if (mSttEngine != null) {
            mSttEngine.setOnSttListener(onSttListener);
        }
        mAudioInput = (int) MmkvUtil.decode(MMKV_AUDIO_INPUT_KEY, AUDIO_INPUT_DEFAULT);
        isAudioRecordEnabled = (int) MmkvUtil.decode(MMKV_AUDIO_RECORD_KEY, AUDIO_RECORD_DEFAULT);
        switchSilenceState(true);
        if (mListener != null && mSttEngine != null) {
            mListener.onInitComplete(mSttFunc, mSttEngine.getName(), mAudioInput == AUDIO_INPUT_PHONE ? "phone" : "sco");
        }
    }

    @Nullable
    public static SttEngine createInstance(@NonNull Context context, @NonNull String processorId) {
        ProcessorRuntimeConfig config = buildDefaultConfig(processorId);
        return createInstance(context, config);
    }

    @Nullable
    public static SttEngine createInstance(@NonNull Context context, @NonNull ProcessorRuntimeConfig config) {
        String processorId = config.getProcessorId();
        String processorLower = processorId.toLowerCase();
        if (processorLower.startsWith("azure-westus")) {
            return new AzureWestUSStt(context, config);
        } else if (processorLower.startsWith("azure-swc")) {
            return new AzureSwedenCentralStt(context, config);
        } else if (processorLower.startsWith("azure")) {
            return new AzureStt(context, config);
        } else if ("aispeech".equals(processorLower)) {
            return new AiSpeechStt(context, config);
        } else if (processorLower.startsWith("iflytek")) {
            if (processorLower.startsWith("iflytek-webasr")) {
                return new IFlyTekWebAsrStt(context, config);
            } else if (processorLower.startsWith("iflytek-webniu")) {
                return new IFlyTekWebAsrNiuStt(context, config);
            } else if (processorLower.startsWith("iflytek-webiat")) {
                return new IFlyTekWebIatMulStt(context, config);
            } else {
                return new IFlyTekStt(context, config);
            }
        } else if ("niu.text.translate".equals(processorLower)) {
            return new IFlyTekWebAsrNiuStt(context, config);
        } else if ("mock".equals(processorLower)) {
            return new AzureStt(context, config);
        }
        return null;
    }

    @NonNull
    private static ProcessorRuntimeConfig buildDefaultConfig(@NonNull String processorId) {
        return new ProcessorRuntimeConfig(processorId, null, null, null, null);
    }

    private void startWorkInner() {
        LogUtil.i("==> startWorkInner mCurState " + mCurState);
        if (mCurState != STATE_STOPPED) {
            LogUtil.i("==> startWorkInner Ignore");
            return;
        }

        setWorkingState(STATE_STARTING);

        if (!isNetworkConnected()) {
            notifyOnWorkerErr(STT_ERR_NETWORK_UNAVAILABLE, "");
            setWorkingState(STATE_STOPPED);
            return;
        }

        if (!isSttPermissionGranted()) {
            notifyOnWorkerErr(STT_ERR_PERMISSION_NOT_GRANTED, "");
            setWorkingState(STATE_STOPPED);
            return;
        }

        new Thread(startWorkPreCheckRunnable).start();
    }

    private final Runnable startWorkPreCheckRunnable = new Runnable() {
        @Override
        public void run() {
            LogUtil.i("Pre check");
            if (AUDIO_INPUT_SCO == mAudioInput) {
                LogUtil.i("Pre check HFP");
                int headsetConnectState = mBluetoothAdapter.getProfileConnectionState(BluetoothProfile.HEADSET);
                if (headsetConnectState != BluetoothProfile.STATE_CONNECTED) {
                    notifyOnRecorderErr(STT_ERR_HFP_LOST, "");
                    setWorkingState(STATE_STOPPED);
                    handleRetry();
                    return;
                }

                BluetoothDevice bound = DeviceManager.getInstance().getBoundDevice();
                if (bound != null) {
                    boolean myHfpConnected = isHeadsetProfileConnected(bound);
                    if (!myHfpConnected) {
                        notifyOnRecorderErr(STT_ERR_HFP_MISMATCH, "");
                        setWorkingState(STATE_STOPPED);
                        return;
                    }
                }
            }

            LogUtil.i("Pre check Service Key");
            if (mSttEngine == null) {
                notifyOnWorkerErr(STT_ERR_KEY_PARSER, "");
                setWorkingState(STATE_STOPPED);
                return;
            }

            // TODO backend service
            String serviceParam = "";

            mSttEngine.initParam(serviceParam);
            mHandler.sendEmptyMessage(MSG_START_WORK_NOW);
        }
    };

    private void startWorkNow() {
        if (mSttEngine != null) {
            mSttEngine.connect();
        }
    }

    private void stopWorkInner() {
        mHandler.removeMessages(MSG_START_RECORDER);

        LogUtil.i("==> stopWorkInner mCurState " + mCurState);
        if (mCurState == STATE_STOPPED) {
            LogUtil.i("==> stopWorkInner already stopped");
            return;
        }

        setWorkingState(STATE_STOPPING);
        stopRecordAudio();

        if (mSttEngine != null) {
            mSttEngine.disconnect();
        }

        setWorkingState(STATE_STOPPED);
    }

    private void handleRetry() {
        mHandler.removeMessages(MSG_RESET_RETRY_COUNT);

        if (mRetryCount < MAX_RETRY_COUNT) {
            mRetryCount++;
            LogUtil.i("Retry attempt " + mRetryCount + " of " + MAX_RETRY_COUNT);
            mHandler.sendEmptyMessageDelayed(MSG_START_RETRY, RETRY_DELAY_MS);
            if (mListener != null) {
                String loadingStr = mContext.getString(R.string.tips_stt_err_loading, mRetryCount, MAX_RETRY_COUNT);
                mListener.onSysMessage(0, loadingStr);
            }
        } else {
            mHandler.sendEmptyMessage(MSG_RESET_RETRY_COUNT);
            LogUtil.i("Max retry attempts reached");
        }
    }

    private void resetRetryCount() {
        LogUtil.mark();
        mRetryCount = 0;
    }

    private void switchSilenceState(boolean silence) {
        if (isSilence != silence) {
            isSilence = silence;
            if (mListener != null) {
                mListener.onSilenceChanged(silence);
            }
        }
    }

    private final SttEngine.OnSttListener onSttListener = new SttEngine.OnSttListener() {
        @Override
        public void onConnect(String sid) {
            LogUtil.mark();
            if (mListener != null) {
                mListener.onEngineStart();
            }
            initAudioInput();
            mHandler.sendEmptyMessageDelayed(MSG_START_RECORDER, 800);
        }

        @Override
        public void onError(int code, String msg) {
            if (mListener != null) {
                mListener.onEngineErr(code, msg);
            }
            stopWorkInner();
            if (mSttEngine != null && mSttEngine.shouldRetry(code)) {
                handleRetry();
            }
        }

        @Override
        public void onMessage(long segmentId, String speakerId, int type, String transcribeStr, String translateStr) {
            LogUtil.i("==> segmentId:" + segmentId + " transcribeStr:" + transcribeStr + " translateStr:" + translateStr);

            int updateUiType = MSG_TYPE_NEW;
            if (segmentId > lastSegmentId) {
                updateUiType = MSG_TYPE_NEW;
                lastSegmentId = segmentId;
            } else if (segmentId == lastSegmentId) {
                updateUiType = MSG_TYPE_UPDATE;
            } else {
                return;
            }
            LogUtil.i("==> updateUiType:" + (updateUiType == MSG_TYPE_NEW ? "NEW" : "UPDATE"));

            switchSilenceState(false);
            mHandler.removeMessages(MSG_SILENCE);
            mHandler.sendEmptyMessageDelayed(MSG_SILENCE, SILENCE_TIMEOUT);

            if (mListener != null) {
                mListener.onSttMessage(updateUiType, transcribeStr, translateStr, STT_MSG_TYPE_REC == type);
            }
        }
    };

    private boolean isAudioRecordEnabled() {
        return isAudioRecordEnabled == AUDIO_RECORD_ENABLED;
    }

    private void startRecordAudio() {
        LogUtil.mark();

        File pcmFile;
        if (isAudioRecordEnabled()) {
            pcmFile = new File(mContext.getExternalFilesDir("VenusPCM"), UUID.randomUUID() + ".pcm");
        } else {
            pcmFile = new File(mContext.getExternalFilesDir("VenusTemp"), "temp.pcm");
        }

        try {
            int minBufferSize = AudioRecord.getMinBufferSize(SAMPLE_RATE_HZ, CHANNEL_CONFIG, AUDIO_FORMAT);
            mAudioRecord = new AudioRecord(MediaRecorder.AudioSource.MIC, SAMPLE_RATE_HZ, CHANNEL_CONFIG, AUDIO_FORMAT, minBufferSize);
            isRecording = true;
            mAudioRecord.startRecording();

            mRecordingThread = new Thread(new Runnable() {
                @Override
                public void run() {
                    try {
                        pcmFile.deleteOnExit();
                        pcmFile.createNewFile();
                    } catch (IOException e) {
                        e.printStackTrace();
                    }

                    FileOutputStream fos = null;
                    try {
                        fos = new FileOutputStream(pcmFile);
                    } catch (FileNotFoundException e) {
                        LogUtil.e("临时缓存文件未找到");
                        e.printStackTrace();
                    }
                    if (fos == null) {
                        return;
                    }

                    byte[] data = new byte[minBufferSize];
                    int read;
                    while (isRecording && mRecordingThread != null && !mRecordingThread.isInterrupted()) {
                        read = mAudioRecord.read(data, 0, minBufferSize);
                        if (AudioRecord.ERROR_INVALID_OPERATION != read) {
                            try {
                                fos.write(data);
                                if (mSttEngine != null) {
                                    mSttEngine.send(data);
                                }
                            } catch (IOException e) {
                                e.printStackTrace();
                            }
                        }
                    }

                    try {
                        fos.close();
                    } catch (IOException e) {
                        e.printStackTrace();
                    }
                }
            });

            mRecordingThread.start();
            if (isAudioRecordEnabled() && mListener != null) {
                mListener.onRecorderStart(pcmFile.getPath(), pcmFile.getName());
            }

            setWorkingState(STATE_STARTED);

            mHandler.sendEmptyMessageDelayed(MSG_RESET_RETRY_COUNT, 1000 * 15);

        } catch (IllegalArgumentException e) {
            LogUtil.w("构造参数异常");
            e.printStackTrace();
            notifyOnRecorderErr(STT_ERR_RECORDER_ILLEGAL_ARGUMENT, e.getMessage());
            stopWorkInner();
        } catch (IllegalStateException e) {
            LogUtil.w("录音状态机异常");
            e.printStackTrace();
            notifyOnRecorderErr(STT_ERR_RECORDER_ILLEGAL_STATE, e.getMessage());
            stopWorkInner();
        } catch (SecurityException e) {
            LogUtil.w("录音权限异常");
            e.printStackTrace();
            notifyOnRecorderErr(STT_ERR_RECORDER_PERMISSION_NOT_GRANTED, e.getMessage());
            stopWorkInner();
        }
    }

    private void stopRecordAudio() {
        LogUtil.mark();
        try {
            isRecording = false;
            if (mAudioRecord != null) {
                mAudioRecord.stop();
                mAudioRecord.release();
                mAudioRecord = null;
            }

            if (mRecordingThread != null) {
                mRecordingThread.interrupt();
                mRecordingThread = null;
            }
        } catch (Exception e) {
            LogUtil.mark();
            LogUtil.w(e.getLocalizedMessage());
        }

        disableSco();
        if (mListener != null) {
            mListener.onRecorderStop();
        }
        if (mListener != null) {
            mListener.onEngineStop();
        }
    }

    private void initAudioInput() {
        LogUtil.i("initAudioInput SCO = " + (AUDIO_INPUT_SCO == mAudioInput));
        if (AUDIO_INPUT_SCO == mAudioInput) {
            enableSco();
        }
    }

    private void enableSco() {
        if (mAudioManager.isWiredHeadsetOn() || mAudioManager.isBluetoothA2dpOn() || mAudioManager.isBluetoothScoOn()) {
            mAudioManager.startBluetoothSco();
            mAudioManager.setBluetoothScoOn(true);
        }
    }

    private void disableSco() {
        mAudioManager.stopBluetoothSco();
        mAudioManager.setBluetoothScoOn(false);
    }

    private boolean isSttPermissionGranted() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            return ActivityCompat.checkSelfPermission(mContext, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED;
        } else {
            return true;
        }
    }

    private void notifyOnWorkerErr(int code, String cause) {
        if (mListener != null) {
            mListener.onWorkerErr(code, cause);
        }
    }

    private void notifyOnRecorderErr(int code, String cause) {
        if (mListener != null) {
            mListener.onRecorderErr(code, cause);
        }
    }

    private boolean isNetworkConnected() {
        boolean connected = false;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            NetworkCapabilities networkCapabilities = mConnectivityManager.getNetworkCapabilities(mConnectivityManager.getActiveNetwork());
            if (networkCapabilities != null) {
                connected = networkCapabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED);
            }
        } else {
            NetworkInfo networkInfo = mConnectivityManager.getActiveNetworkInfo();
            if (networkInfo != null && networkInfo.isConnected()) {
                connected = networkInfo.getState() == NetworkInfo.State.CONNECTED;
            }
        }
        return connected;
    }

    private final BroadcastReceiver mBroadcastReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            String action = intent.getAction();
            if (action == null) return;
            if (action.equals(android.bluetooth.BluetoothDevice.ACTION_ACL_CONNECTED)) {
                BluetoothDevice mConnectedHeadset = intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE);
                if (mConnectedHeadset != null) {
                    BluetoothClass bluetoothClass = mConnectedHeadset.getBluetoothClass();
                    if (bluetoothClass != null) {
                        int deviceClass = bluetoothClass.getDeviceClass();
                        if (deviceClass == BluetoothClass.Device.AUDIO_VIDEO_HANDSFREE
                                || deviceClass == BluetoothClass.Device.AUDIO_VIDEO_WEARABLE_HEADSET) {
                        }
                    }
                }
            } else if (action.equals(AudioManager.ACTION_SCO_AUDIO_STATE_UPDATED)) {
                int state = intent.getIntExtra(AudioManager.EXTRA_SCO_AUDIO_STATE, AudioManager.SCO_AUDIO_STATE_ERROR);
                switch (state) {
                    case AudioManager.SCO_AUDIO_STATE_ERROR:
                        LogUtil.i("SCO_AUDIO_STATE_ERROR");
                        break;
                    case AudioManager.SCO_AUDIO_STATE_DISCONNECTED:
                        LogUtil.i("SCO_AUDIO_STATE_DISCONNECTED");
                        break;
                    case AudioManager.SCO_AUDIO_STATE_CONNECTED:
                        LogUtil.i("SCO_AUDIO_STATE_CONNECTED");
                        break;
                    case AudioManager.SCO_AUDIO_STATE_CONNECTING:
                        LogUtil.i("SCO_AUDIO_STATE_CONNECTING");
                        break;
                }
            }
        }
    };

    public boolean isHeadsetProfileConnected(BluetoothDevice device) {
        final boolean[] connected = {false};
        CountDownLatch latch = new CountDownLatch(1);
        BluetoothProfile.ServiceListener serviceListener = new BluetoothProfile.ServiceListener() {
            @Override
            public void onServiceConnected(int profile, BluetoothProfile proxy) {
                if (profile == BluetoothProfile.HEADSET) {
                    List<BluetoothDevice> connectedDevices = proxy.getConnectedDevices();
                    for (BluetoothDevice dev : connectedDevices) {
                        if (dev.getAddress().equals(device.getAddress())) {
                            connected[0] = true;
                            break;
                        }
                    }
                }
                mBluetoothAdapter.closeProfileProxy(profile, proxy);
                latch.countDown();
            }

            @Override
            public void onServiceDisconnected(int profile) {
            }
        };

        boolean success = mBluetoothAdapter.getProfileProxy(mContext, serviceListener, BluetoothProfile.HEADSET);
        if (!success) {
            return connected[0];
        }

        try {
            latch.await(3, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            e.printStackTrace();
            Thread.currentThread().interrupt();
        }
        return connected[0];
    }

    public static final int STT_ERR_NETWORK_UNAVAILABLE = 1001002;
    public static final int STT_ERR_SERVER_REQ_TIMEOUT = 1001003;
    public static final int STT_ERR_SERVER_AUTH_FAILED = 1001401;
    public static final int STT_ERR_SERVER_REQ_FAILED = 1001005;
    public static final int STT_ERR_PERMISSION_NOT_GRANTED = 1002001;
    public static final int STT_ERR_HFP_LOST = 1003001;
    public static final int STT_ERR_HFP_MISMATCH = 1003002;
    public static final int STT_ERR_KEY_NOT_FOUND = 1004002;
    public static final int STT_ERR_KEY_EMPTY = 1004003;
    public static final int STT_ERR_KEY_PARSER = 1004004;
    public static final int STT_ERR_RECORDER_ILLEGAL_ARGUMENT = 1005001;
    public static final int STT_ERR_RECORDER_ILLEGAL_STATE = 1005002;
    public static final int STT_ERR_RECORDER_PERMISSION_NOT_GRANTED = 1005003;
}
