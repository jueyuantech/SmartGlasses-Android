package com.jueyuantech.glasses.scene.audio;

import static com.jueyuantech.glasses.scene.audio.RemoteAudioRules.*;

import android.bluetooth.BluetoothDevice;
import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioTrack;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.ListView;
import android.widget.ProgressBar;
import android.widget.Spinner;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;

import com.jueyuantech.glasses.R;
import com.jueyuantech.glasses.device.DeviceManager;
import com.jueyuantech.glasses.util.LogUtil;
import com.jueyuantech.glasses.util.ToastUtil;
import com.jueyuantech.venussdk.VNCommon;
import com.jueyuantech.venussdk.VNTwin;
import com.jueyuantech.venussdk.listener.VNTwinAudioListener;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.text.DecimalFormat;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class RemoteAudioTestActivity extends AppCompatActivity implements View.OnClickListener {
    private static final String TAG = "RemoteAudioTest";
    private static final String DIR_NAME = "RemoteAudioTest";
    private static final int SAMPLE_RATE_HZ = 16000;
    private static final int PCM_BYTES_PER_SAMPLE = 2;
    private static final long STATUS_REFRESH_INTERVAL_MS = 300L;
    private static final long PLAYBACK_PROGRESS_REFRESH_INTERVAL_MS = 100L;
    private static final int PLAYBACK_PROGRESS_MAX = 1000;
    private static final int RECORD_CHANNEL_1 = 0;
    private static final int RECORD_CHANNEL_2 = 1;

    private static final AudioOption[] AUDIO_MODE_OPTIONS = new AudioOption[]{
            new AudioOption(R.string.remote_audio_mode_noise_reduction, VNTwin.AUDIO_MODE_NOISE_REDUCTION),
            new AudioOption(R.string.remote_audio_mode_directional, VNTwin.AUDIO_MODE_DIRECTIONAL),
            new AudioOption(R.string.remote_audio_mode_omnidirectional, VNTwin.AUDIO_MODE_OMNIDIRECTIONAL),
            new AudioOption(R.string.remote_audio_mode_conference, VNTwin.AUDIO_MODE_CONFERENCE),
            new AudioOption(R.string.remote_audio_mode_bypass, VNTwin.AUDIO_MODE_BYPASS)
    };

    private static final AudioOption[] ALL_RECORD_SOURCE_OPTIONS = new AudioOption[]{
            new AudioOption(R.string.remote_audio_record_source_none, RECORD_SOURCE_NONE),
            new AudioOption(R.string.remote_audio_record_source_raw_mic_1_kws, RECORD_SOURCE_RAW_MIC_1_KWS),
            new AudioOption(R.string.remote_audio_record_source_raw_mic_2_kws, RECORD_SOURCE_RAW_MIC_2_KWS),
            new AudioOption(R.string.remote_audio_record_source_raw_mic_3_vpu, RECORD_SOURCE_RAW_MIC_3_VPU),
            new AudioOption(R.string.remote_audio_record_source_raw_mic_4, RECORD_SOURCE_RAW_MIC_4),
            new AudioOption(R.string.remote_audio_record_source_raw_mic_5, RECORD_SOURCE_RAW_MIC_5),
            new AudioOption(R.string.remote_audio_record_source_wearer_voice, RECORD_SOURCE_WEARER_VOICE),
            new AudioOption(R.string.remote_audio_record_source_ambient_voice, RECORD_SOURCE_AMBIENT_VOICE),
            new AudioOption(R.string.remote_audio_record_source_hfp, RECORD_SOURCE_HFP),
            new AudioOption(R.string.remote_audio_record_source_a2dp, RECORD_SOURCE_A2DP)
    };

    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final ExecutorService fileIoExecutor = Executors.newSingleThreadExecutor();
    private final SimpleDateFormat fileNameTimeFormat =
            new SimpleDateFormat("MMddHHmmssSSS", Locale.US);
    private final SimpleDateFormat fileInfoTimeFormat =
            new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US);
    private final DecimalFormat fileSizeFormat = new DecimalFormat("0.00");

    private ImageView backIv;
    private TextView directoryTv;
    private Spinner modeSpinner;
    private Spinner recordSource1Spinner;
    private Spinner recordSource2Spinner;
    private Spinner callForwardSourceSpinner;
    private View advancedOptionsHeader;
    private View advancedOptionsContainer;
    private Button startBtn;
    private Button stopBtn;
    private Button clearBtn;
    private ImageView advancedOptionsArrowIv;
    private TextView statusTv;
    private ListView filesLv;
    private TextView emptyTv;

    private final List<PcmFileItem> pcmFileItems = new ArrayList<>();
    private FileListAdapter fileListAdapter;

    private File remoteAudioDir;
    private SessionFileState activeSessionState;
    private boolean recording;
    private long recordSource1BytesWritten;
    private long recordSource2BytesWritten;
    private long pcmCallbackCount;
    private long lastStatusRefreshTimeMs;
    private String lastEvent;
    private String currentPlayingPath;
    private volatile int currentPlayingProgress;
    private boolean spinnerSelectionInternalChange;
    private int selectedAudioMode = VNTwin.AUDIO_MODE_DIRECTIONAL;
    private int selectedRecordSource1 = RECORD_SOURCE_WEARER_VOICE;
    private int selectedRecordSource2 = RECORD_SOURCE_AMBIENT_VOICE;
    private int selectedCallForwardSource = RECORD_SOURCE_AMBIENT_VOICE;
    private boolean advancedOptionsVisible;

    private final List<AudioOption> currentRecordSource1Options = new ArrayList<>();
    private final List<AudioOption> currentRecordSource2Options = new ArrayList<>();
    private final List<AudioOption> currentCallForwardSourceOptions = new ArrayList<>();

    private AudioTrack audioTrack;
    private Thread playbackThread;
    private volatile boolean stopPlaybackRequested;

    private final VNTwinAudioListener twinAudioListener = new VNTwinAudioListener() {
        @Override
        public void onConnected() {
            LogUtil.i("[TwinAudioDbg] app listener onConnected recording=" + recording
                    + ", activeSession=" + (activeSessionState == null ? "null" : activeSessionState.sessionPrefix));
            lastEvent = getString(R.string.remote_audio_event_channel_connected);
            updateStatusText(true);
        }

        @Override
        public void onDisconnected() {
            LogUtil.i("[TwinAudioDbg] app listener onDisconnected recording=" + recording
                    + ", recordSource1BytesWritten=" + recordSource1BytesWritten
                    + ", recordSource2BytesWritten=" + recordSource2BytesWritten
                    + ", pcmCallbackCount=" + pcmCallbackCount);
            lastEvent = getString(R.string.remote_audio_event_channel_disconnected);
            if (recording) {
                stopRecordingInternal(false, getString(R.string.remote_audio_event_channel_disconnected));
            } else {
                updateStatusText(true);
            }
        }

        @Override
        public void onPcmFrame(int channel, byte[] pcm) {
            SessionFileState sessionState = activeSessionState;
            if (!recording || sessionState == null || pcm == null || pcm.length == 0) {
                LogUtil.w("[TwinAudioDbg] app listener onPcmFrame ignored recording=" + recording
                        + ", sessionState=" + (sessionState == null)
                        + ", pcmBytes=" + (pcm == null ? -1 : pcm.length));
                return;
            }
            pcmCallbackCount++;
            byte[] copy = Arrays.copyOf(pcm, pcm.length);
            if (channel == RECORD_CHANNEL_1) {
                recordSource1BytesWritten += copy.length;
            } else if (channel == RECORD_CHANNEL_2) {
                recordSource2BytesWritten += copy.length;
            }
            if (pcmCallbackCount <= 5 || (pcmCallbackCount % 50 == 0)) {
                LogUtil.i("[TwinAudioDbg] app listener onPcmFrame#" + pcmCallbackCount
                        + ", channel=" + channel
                        + ", pcmBytes=" + copy.length
                        + ", recordSource1BytesWritten=" + recordSource1BytesWritten
                        + ", recordSource2BytesWritten=" + recordSource2BytesWritten);
            }
            final SessionFileState capturedState = sessionState;
            fileIoExecutor.execute(new Runnable() {
                @Override
                public void run() {
                    writePcmToFile(capturedState, channel, copy);
                }
            });
            updateStatusText(false);
        }

        @Override
        public void onError(int code, String message) {
            LogUtil.e("[TwinAudioDbg] app listener onError code=" + code + ", msg=" + safeMessage(message));
            lastEvent = getString(R.string.remote_audio_event_error, code, safeMessage(message));
            updateStatusText(true);
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_remote_audio_test);
        lastEvent = getString(R.string.remote_audio_status_not_started);

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            getWindow().addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS);
            getWindow().clearFlags(WindowManager.LayoutParams.FLAG_TRANSLUCENT_STATUS);
            getWindow().setStatusBarColor(getColor(R.color.bg_main_gradient_start));
        }

        bindViews();
        initDirectory();
        initSpinners();
        initFileList();
        updateAdvancedOptionsVisibility();
        VNTwin.setAudioListener(twinAudioListener);
        refreshFileList();
        updateControlState();
        updateStatusText(true);
    }

    @Override
    protected void onResume() {
        super.onResume();
        refreshFileList();
        updateStatusText(true);
    }

    @Override
    protected void onDestroy() {
        stopRecordingInternal(true, getString(R.string.remote_audio_event_page_closed));
        stopPlayback(true);
        VNTwin.setAudioListener(null);
        fileIoExecutor.shutdown();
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
            return;
        }
        if (id == R.id.btn_start) {
            startRecording();
            return;
        }
        if (id == R.id.btn_stop) {
            stopRecordingInternal(true, getString(R.string.remote_audio_event_manual_stop));
            return;
        }
        if (id == R.id.btn_clear) {
            clearAllFiles();
            return;
        }
        if (id == R.id.layout_advanced_header) {
            advancedOptionsVisible = !advancedOptionsVisible;
            updateAdvancedOptionsVisibility();
        }
    }

    private void bindViews() {
        backIv = findViewById(R.id.iv_back);
        directoryTv = findViewById(R.id.tv_directory);
        modeSpinner = findViewById(R.id.sp_mode);
        recordSource1Spinner = findViewById(R.id.sp_record_source_1);
        recordSource2Spinner = findViewById(R.id.sp_record_source_2);
        callForwardSourceSpinner = findViewById(R.id.sp_call_forward_source);
        advancedOptionsHeader = findViewById(R.id.layout_advanced_header);
        advancedOptionsContainer = findViewById(R.id.layout_advanced_options);
        startBtn = findViewById(R.id.btn_start);
        stopBtn = findViewById(R.id.btn_stop);
        clearBtn = findViewById(R.id.btn_clear);
        advancedOptionsArrowIv = findViewById(R.id.iv_advanced_arrow);
        statusTv = findViewById(R.id.tv_status);
        filesLv = findViewById(R.id.lv_files);
        emptyTv = findViewById(R.id.tv_empty);

        backIv.setOnClickListener(this);
        startBtn.setOnClickListener(this);
        stopBtn.setOnClickListener(this);
        clearBtn.setOnClickListener(this);
        advancedOptionsHeader.setOnClickListener(this);
    }

    private void initDirectory() {
        remoteAudioDir = getExternalFilesDir(DIR_NAME);
        if (remoteAudioDir != null && !remoteAudioDir.exists() && !remoteAudioDir.mkdirs()) {
            LogUtil.w(TAG + " create dir failed: " + remoteAudioDir.getAbsolutePath());
        }
        directoryTv.setText(remoteAudioDir == null
                ? getString(R.string.remote_audio_dir_unavailable)
                : remoteAudioDir.getAbsolutePath());
    }

    private void initSpinners() {
        modeSpinner.setAdapter(buildSpinnerAdapter(AUDIO_MODE_OPTIONS));
        setSpinnerSelectionSilently(modeSpinner, findOptionPosition(AUDIO_MODE_OPTIONS, selectedAudioMode));

        modeSpinner.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                if (spinnerSelectionInternalChange) {
                    return;
                }
                handleModeSelected(position);
            }

            @Override
            public void onNothingSelected(AdapterView<?> parent) {
            }
        });

        recordSource1Spinner.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                if (spinnerSelectionInternalChange) {
                    return;
                }
                handleRecordSourceSelected(1, position);
            }

            @Override
            public void onNothingSelected(AdapterView<?> parent) {
            }
        });

        recordSource2Spinner.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                if (spinnerSelectionInternalChange) {
                    return;
                }
                handleRecordSourceSelected(2, position);
            }

            @Override
            public void onNothingSelected(AdapterView<?> parent) {
            }
        });

        callForwardSourceSpinner.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                if (spinnerSelectionInternalChange) {
                    return;
                }
                handleCallForwardSourceSelected(position);
            }

            @Override
            public void onNothingSelected(AdapterView<?> parent) {
            }
        });

        resetSelectionsToModeDefaults();
        refreshSourceSpinners();
    }

    private void initFileList() {
        fileListAdapter = new FileListAdapter();
        filesLv.setAdapter(fileListAdapter);
        filesLv.setEmptyView(emptyTv);
        filesLv.setOnItemClickListener(new AdapterView.OnItemClickListener() {
            @Override
            public void onItemClick(AdapterView<?> parent, View view, int position, long id) {
                if (position < 0 || position >= pcmFileItems.size()) {
                    return;
                }
                togglePlayback(pcmFileItems.get(position));
            }
        });
    }

    private ArrayAdapter<String> buildSpinnerAdapter(AudioOption[] options) {
        return buildSpinnerAdapter(Arrays.asList(options));
    }

    private ArrayAdapter<String> buildSpinnerAdapter(List<AudioOption> options) {
        ArrayAdapter<String> adapter = new ArrayAdapter<>(this, android.R.layout.simple_spinner_item, extractLabels(options));
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        return adapter;
    }

    private void handleModeSelected(int position) {
        if (position < 0 || position >= AUDIO_MODE_OPTIONS.length) {
            return;
        }
        selectedAudioMode = AUDIO_MODE_OPTIONS[position].value;
        resetSelectionsToModeDefaults();
        refreshSourceSpinners();
        lastEvent = getString(R.string.remote_audio_event_mode_selected,
                getAudioOptionLabel(getSelectedModeOption()));
        updateStatusText(true);
    }

    private void handleRecordSourceSelected(int recordIndex, int position) {
        List<AudioOption> options = recordIndex == 1 ? currentRecordSource1Options : currentRecordSource2Options;
        if (position < 0 || position >= options.size()) {
            return;
        }

        int previousRecordSource1 = selectedRecordSource1;
        int previousRecordSource2 = selectedRecordSource2;
        int previousCallForwardSource = selectedCallForwardSource;
        int selectedRecordSource = options.get(position).value;
        int currentRecordSource = recordIndex == 1 ? selectedRecordSource1 : selectedRecordSource2;
        if (selectedRecordSource == currentRecordSource) {
            return;
        }

        if (recordIndex == 1) {
            selectedRecordSource1 = selectedRecordSource;
        } else {
            selectedRecordSource2 = selectedRecordSource;
        }
        selectedCallForwardSource = syncCallForwardSourceForRawMicMode(
                selectedAudioMode,
                selectedRecordSource1,
                selectedRecordSource2,
                selectedCallForwardSource
        );
        int validationErrorResId = validateSelectionsResId(
                selectedAudioMode,
                selectedRecordSource1,
                selectedRecordSource2,
                selectedCallForwardSource,
                false
        );
        if (validationErrorResId != 0) {
            selectedRecordSource1 = previousRecordSource1;
            selectedRecordSource2 = previousRecordSource2;
            selectedCallForwardSource = previousCallForwardSource;
            restoreRecordSourceSelection(recordIndex, currentRecordSource);
            refreshCallForwardSpinner();
            ToastUtil.toast(this, getString(validationErrorResId));
            return;
        }
        refreshCallForwardSpinner();
        updateControlState();
        lastEvent = getString(R.string.remote_audio_event_record_source_selected,
                recordIndex,
                getAudioOptionLabel(findSourceOptionByValue(selectedRecordSource)));
        updateStatusText(true);
    }

    private void handleCallForwardSourceSelected(int position) {
        if (position < 0 || position >= currentCallForwardSourceOptions.size()) {
            return;
        }

        int previousCallForwardSource = selectedCallForwardSource;
        selectedCallForwardSource = currentCallForwardSourceOptions.get(position).value;
        int validationErrorResId = validateSelectionsResId(
                selectedAudioMode,
                selectedRecordSource1,
                selectedRecordSource2,
                selectedCallForwardSource,
                false
        );
        if (validationErrorResId != 0) {
            selectedCallForwardSource = previousCallForwardSource;
            restoreCallForwardSelection(previousCallForwardSource);
            ToastUtil.toast(this, getString(validationErrorResId));
            return;
        }
        refreshCallForwardSpinner();
        updateControlState();
        lastEvent = getString(R.string.remote_audio_event_call_forward_source_selected,
                getAudioOptionLabel(findSourceOptionByValue(selectedCallForwardSource)));
        updateStatusText(true);
    }

    private void startRecording() {
        if (recording) {
            ToastUtil.toast(this, R.string.remote_audio_toast_recording_in_progress);
            return;
        }
        if (remoteAudioDir == null) {
            ToastUtil.toast(this, R.string.remote_audio_toast_save_dir_unavailable);
            return;
        }
        if (!DeviceManager.getInstance().isBound()) {
            ToastUtil.toast(this, R.string.tips_no_device_bound);
            return;
        }
        if (!DeviceManager.getInstance().isDeviceConnected()) {
            ToastUtil.toast(this, R.string.tips_no_device_connected);
            return;
        }

        BluetoothDevice device = DeviceManager.getInstance().getBoundDevice();
        if (device == null) {
            ToastUtil.toast(this, R.string.remote_audio_toast_bound_device_unavailable);
            return;
        }

        ResolvedAudioRequest resolvedRequest;
        try {
            resolvedRequest = resolveAudioRequest();
        } catch (IllegalArgumentException e) {
            ToastUtil.toast(this, safeMessage(e.getMessage()));
            return;
        }

        AudioOption modeOption = getSelectedModeOption();
        AudioOption recordSource1Option = getSelectedRecordSourceOption(1);
        AudioOption recordSource2Option = getSelectedRecordSourceOption(2);
        AudioOption callForwardSourceOption = getSelectedCallForwardSourceOption();
        LogUtil.i("[TwinAudioDbg] startRecording request mode=" + getAudioOptionLabel(modeOption)
                + "(" + resolvedRequest.audioMode + ")"
                + ", recordSource1=" + getAudioOptionLabel(recordSource1Option) + "(" + resolvedRequest.recordSource1 + ")"
                + ", recordSource2=" + getAudioOptionLabel(recordSource2Option) + "(" + resolvedRequest.recordSource2 + ")"
                + ", callForwardSource=" + getAudioOptionLabel(callForwardSourceOption) + "(" + resolvedRequest.callForwardSource + ")"
                + ", fwdChannel=" + resolvedRequest.forwardChannel
                + ", uploadSource1=" + resolvedRequest.recordChannel1UploadSource
                + ", uploadSource2=" + resolvedRequest.recordChannel2UploadSource
                + ", device=" + device.getAddress()
                + ", vnConnected=" + DeviceManager.getInstance().isDeviceConnected());

        SessionFileState sessionState;
        try {
            sessionState = createSessionFileState(modeOption, recordSource1Option, recordSource2Option);
        } catch (IOException e) {
            LogUtil.e(TAG + " createSessionFileState failed: " + e.getMessage());
            ToastUtil.toast(this,
                    getString(R.string.remote_audio_toast_create_pcm_failed, safeMessage(e.getMessage())));
            return;
        }

        stopPlayback(true);

        activeSessionState = sessionState;
        recording = true;
        recordSource1BytesWritten = 0L;
        recordSource2BytesWritten = 0L;
        pcmCallbackCount = 0L;
        lastStatusRefreshTimeMs = 0L;
        lastEvent = getString(R.string.remote_audio_event_recording_started);
        refreshFileList();
        updateControlState();
        updateStatusText(true);

        VNTwin.startAudio(device,
                resolvedRequest.audioMode,
                resolvedRequest.recordChannel1UploadSource,
                resolvedRequest.recordChannel2UploadSource,
                resolvedRequest.forwardChannel);
    }

    private SessionFileState createSessionFileState(AudioOption modeOption,
                                                    AudioOption recordSource1Option,
                                                    AudioOption recordSource2Option)
            throws IOException {
        String timePrefix = fileNameTimeFormat.format(new Date());
        File recordSource1File = recordSource1Option.value == RECORD_SOURCE_NONE
                ? null : new File(remoteAudioDir, getString(
                R.string.remote_audio_file_name_pattern,
                timePrefix,
                getAudioOptionLabel(modeOption),
                getString(R.string.remote_audio_label_record_source_1),
                getAudioOptionLabel(recordSource1Option)));
        File recordSource2File = recordSource2Option.value == RECORD_SOURCE_NONE
                ? null : new File(remoteAudioDir, getString(
                R.string.remote_audio_file_name_pattern,
                timePrefix,
                getAudioOptionLabel(modeOption),
                getString(R.string.remote_audio_label_record_source_2),
                getAudioOptionLabel(recordSource2Option)));

        FileOutputStream recordSource1Output = recordSource1File == null ? null : new FileOutputStream(recordSource1File);
        FileOutputStream recordSource2Output = null;
        try {
            if (recordSource2File != null) {
                recordSource2Output = new FileOutputStream(recordSource2File);
            }
        } catch (IOException e) {
            closeStreamQuietly(recordSource1Output);
            throw e;
        }
        LogUtil.i("[TwinAudioDbg] createSessionFileState session=" + timePrefix
                + ", recordSource1File=" + (recordSource1File == null ? "null" : recordSource1File.getAbsolutePath())
                + ", recordSource2File=" + (recordSource2File == null ? "null" : recordSource2File.getAbsolutePath()));
        return new SessionFileState(timePrefix,
                modeOption,
                recordSource1Option,
                recordSource2Option,
                recordSource1File,
                recordSource2File,
                recordSource1Output,
                recordSource2Output);
    }

    private void stopRecordingInternal(boolean requestSdkStop, String reason) {
        SessionFileState sessionState = activeSessionState;
        boolean wasRecording = recording;
        recording = false;
        activeSessionState = null;
        LogUtil.i("[TwinAudioDbg] stopRecordingInternal requestSdkStop=" + requestSdkStop
                + ", reason=" + reason
                + ", wasRecording=" + wasRecording
                + ", session=" + (sessionState == null ? "null" : sessionState.sessionPrefix)
                + ", recordSource1BytesWritten=" + recordSource1BytesWritten
                + ", recordSource2BytesWritten=" + recordSource2BytesWritten
                + ", pcmCallbackCount=" + pcmCallbackCount
                + ", sdkAudioRunning=" + VNTwin.isAudioRunning());

        if (requestSdkStop && VNTwin.isAudioRunning()) {
            VNTwin.stopAudio();
        }

        if (sessionState != null) {
            final SessionFileState closedState = sessionState;
            fileIoExecutor.execute(new Runnable() {
                @Override
                public void run() {
                    closeSessionState(closedState);
                    mainHandler.post(new Runnable() {
                        @Override
                        public void run() {
                            refreshFileList();
                        }
                    });
                }
            });
        }

        if (wasRecording || sessionState != null) {
            lastEvent = reason;
        }
        updateControlState();
        updateStatusText(true);
    }

    private void clearAllFiles() {
        if (recording) {
            ToastUtil.toast(this, R.string.remote_audio_toast_stop_recording_first);
            return;
        }
        stopPlayback(true);
        if (remoteAudioDir == null || !remoteAudioDir.exists()) {
            refreshFileList();
            return;
        }
        File[] files = remoteAudioDir.listFiles();
        if (files == null || files.length == 0) {
            ToastUtil.toast(this, R.string.remote_audio_toast_no_files_to_clear);
            return;
        }
        int deletedCount = 0;
        for (File file : files) {
            if (file != null && file.isFile() && file.delete()) {
                deletedCount++;
            }
        }
        currentPlayingPath = null;
        lastEvent = getString(R.string.remote_audio_event_files_cleared, deletedCount);
        refreshFileList();
        updateStatusText(true);
        ToastUtil.toast(this, R.string.remote_audio_toast_files_cleared);
    }

    private void refreshFileList() {
        pcmFileItems.clear();
        if (remoteAudioDir != null && remoteAudioDir.exists()) {
            File[] files = remoteAudioDir.listFiles();
            if (files != null) {
                List<File> fileList = new ArrayList<>();
                for (File file : files) {
                    if (file != null && file.isFile()) {
                        fileList.add(file);
                    }
                }
                Collections.sort(fileList, new Comparator<File>() {
                    @Override
                    public int compare(File left, File right) {
                        return Long.compare(right.lastModified(), left.lastModified());
                    }
                });
                for (File file : fileList) {
                    pcmFileItems.add(new PcmFileItem(file));
                }
            }
        }
        fileListAdapter.notifyDataSetChanged();
    }

    private void togglePlayback(PcmFileItem item) {
        if (item == null || item.file == null || !item.file.exists()) {
            ToastUtil.toast(this, R.string.remote_audio_toast_file_missing);
            refreshFileList();
            return;
        }
        if (item.file.getAbsolutePath().equals(currentPlayingPath)) {
            stopPlayback(true);
            lastEvent = getString(R.string.remote_audio_event_playback_stopped);
            updateStatusText(true);
            return;
        }
        stopPlayback(true);
        startPlayback(item.file);
    }

    private void startPlayback(final File file) {
        final AudioTrack track = buildAudioTrack();
        if (track == null || track.getState() != AudioTrack.STATE_INITIALIZED) {
            if (track != null) {
                track.release();
            }
            ToastUtil.toast(this, R.string.remote_audio_toast_player_init_failed);
            return;
        }

        audioTrack = track;
        currentPlayingPath = file.getAbsolutePath();
        currentPlayingProgress = 0;
        stopPlaybackRequested = false;
        lastEvent = getString(R.string.remote_audio_event_playback_started, file.getName());
        fileListAdapter.notifyDataSetChanged();
        updateStatusText(true);

        playbackThread = new Thread(new Runnable() {
            @Override
            public void run() {
                byte[] buffer = new byte[Math.max(track.getBufferSizeInFrames() * PCM_BYTES_PER_SAMPLE, 4096)];
                final long totalBytes = Math.max(file.length(), 1L);
                long playedBytes = 0L;
                long lastProgressDispatchTimeMs = 0L;
                int lastProgress = -1;
                try (FileInputStream inputStream = new FileInputStream(file)) {
                    track.play();
                    int len;
                    while (!stopPlaybackRequested && (len = inputStream.read(buffer)) != -1) {
                        track.write(buffer, 0, len);
                        playedBytes += len;
                        int progress = (int) Math.min(
                                PLAYBACK_PROGRESS_MAX,
                                (playedBytes * PLAYBACK_PROGRESS_MAX) / totalBytes
                        );
                        long now = System.currentTimeMillis();
                        if (progress != lastProgress
                                && (now - lastProgressDispatchTimeMs >= PLAYBACK_PROGRESS_REFRESH_INTERVAL_MS
                                || progress == PLAYBACK_PROGRESS_MAX)) {
                            lastProgress = progress;
                            lastProgressDispatchTimeMs = now;
                            dispatchPlaybackProgress(file, progress);
                        }
                    }
                } catch (Exception e) {
                    LogUtil.e(TAG + " play failed: " + e.getMessage());
                    mainHandler.post(new Runnable() {
                        @Override
                        public void run() {
                            ToastUtil.toast(RemoteAudioTestActivity.this, R.string.remote_audio_toast_playback_failed);
                        }
                    });
                } finally {
                    releaseAudioTrack(track);
                    mainHandler.post(new Runnable() {
                        @Override
                        public void run() {
                            if (file.getAbsolutePath().equals(currentPlayingPath)) {
                                currentPlayingPath = null;
                            }
                            currentPlayingProgress = 0;
                            if (!stopPlaybackRequested) {
                                lastEvent = getString(R.string.remote_audio_event_playback_completed, file.getName());
                            }
                            fileListAdapter.notifyDataSetChanged();
                            updateStatusText(true);
                        }
                    });
                }
            }
        }, "remote-audio-play");
        playbackThread.start();
    }

    private void stopPlayback(boolean clearSelection) {
        stopPlaybackRequested = true;
        releaseAudioTrack(audioTrack);
        audioTrack = null;
        currentPlayingProgress = 0;
        if (clearSelection) {
            currentPlayingPath = null;
        }
        fileListAdapter.notifyDataSetChanged();
    }

    private void dispatchPlaybackProgress(final File file, final int progress) {
        mainHandler.post(new Runnable() {
            @Override
            public void run() {
                if (!file.getAbsolutePath().equals(currentPlayingPath)) {
                    return;
                }
                currentPlayingProgress = progress;
                fileListAdapter.notifyDataSetChanged();
            }
        });
    }

    private AudioTrack buildAudioTrack() {
        int bufferSize = AudioTrack.getMinBufferSize(
                SAMPLE_RATE_HZ,
                AudioFormat.CHANNEL_OUT_MONO,
                AudioFormat.ENCODING_PCM_16BIT
        );
        if (bufferSize <= 0) {
            bufferSize = 4096;
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            return new AudioTrack.Builder()
                    .setAudioAttributes(new AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_MEDIA)
                            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                            .setLegacyStreamType(AudioManager.STREAM_MUSIC)
                            .build())
                    .setAudioFormat(new AudioFormat.Builder()
                            .setSampleRate(SAMPLE_RATE_HZ)
                            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .build())
                    .setTransferMode(AudioTrack.MODE_STREAM)
                    .setBufferSizeInBytes(bufferSize)
                    .build();
        }
        return new AudioTrack(
                AudioManager.STREAM_MUSIC,
                SAMPLE_RATE_HZ,
                AudioFormat.CHANNEL_OUT_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                bufferSize,
                AudioTrack.MODE_STREAM
        );
    }

    private void writePcmToFile(SessionFileState sessionState, int channel, byte[] pcm) {
        if (sessionState == null || pcm == null) {
            return;
        }
        try {
            if (channel == RECORD_CHANNEL_1 && sessionState.recordSource1Output != null) {
                sessionState.recordSource1Output.write(pcm);
                if (pcmCallbackCount <= 5 || (pcmCallbackCount % 50 == 0)) {
                    LogUtil.i("[TwinAudioDbg] writePcmToFile recordSource1 bytes=" + pcm.length
                            + ", file=" + sessionState.recordSource1File.getName());
                }
            } else if (channel == RECORD_CHANNEL_2 && sessionState.recordSource2Output != null) {
                sessionState.recordSource2Output.write(pcm);
                if (pcmCallbackCount <= 5 || (pcmCallbackCount % 50 == 0)) {
                    LogUtil.i("[TwinAudioDbg] writePcmToFile recordSource2 bytes=" + pcm.length
                            + ", file=" + sessionState.recordSource2File.getName());
                }
            }
        } catch (IOException e) {
            LogUtil.e(TAG + " writePcmToFile failed: " + e.getMessage());
            mainHandler.post(new Runnable() {
                @Override
                public void run() {
                    lastEvent = getString(R.string.remote_audio_event_write_failed, safeMessage(e.getMessage()));
                    updateStatusText(true);
                }
            });
        }
    }

    private void closeSessionState(SessionFileState sessionState) {
        closeStreamQuietly(sessionState.recordSource1Output);
        closeStreamQuietly(sessionState.recordSource2Output);
    }

    private void closeStreamQuietly(FileOutputStream stream) {
        if (stream == null) {
            return;
        }
        try {
            stream.flush();
        } catch (IOException ignored) {
        }
        try {
            stream.close();
        } catch (IOException ignored) {
        }
    }

    private void releaseAudioTrack(AudioTrack track) {
        if (track == null) {
            return;
        }
        try {
            if (track.getPlayState() == AudioTrack.PLAYSTATE_PLAYING) {
                track.stop();
            }
        } catch (IllegalStateException ignored) {
        }
        try {
            track.flush();
        } catch (IllegalStateException ignored) {
        }
        track.release();
    }

    private void updateControlState() {
        boolean idle = !recording;
        modeSpinner.setEnabled(idle);
        recordSource1Spinner.setEnabled(idle);
        recordSource2Spinner.setEnabled(idle);
        callForwardSourceSpinner.setEnabled(idle
                && !isCallForwardSourceLocked(selectedAudioMode, selectedRecordSource1, selectedRecordSource2));
        startBtn.setEnabled(idle);
        stopBtn.setEnabled(!idle);
        clearBtn.setEnabled(idle);
    }

    private void updateAdvancedOptionsVisibility() {
        if (advancedOptionsContainer == null || advancedOptionsArrowIv == null) {
            return;
        }
        advancedOptionsContainer.setVisibility(advancedOptionsVisible ? View.VISIBLE : View.GONE);
        advancedOptionsArrowIv.setRotation(advancedOptionsVisible ? 90f : 0f);
    }

    private void updateStatusText(boolean force) {
        long now = System.currentTimeMillis();
        if (!force && now - lastStatusRefreshTimeMs < STATUS_REFRESH_INTERVAL_MS) {
            return;
        }
        lastStatusRefreshTimeMs = now;

        SessionFileState sessionState = activeSessionState;
        StringBuilder builder = new StringBuilder();
        builder.append(getString(R.string.remote_audio_status_line_device_connection,
                getString(DeviceManager.getInstance().isDeviceConnected()
                        ? R.string.bt_state_connected
                        : R.string.bt_state_disconnected)))
                .append('\n');
        builder.append(getString(R.string.remote_audio_status_line_recording_state,
                getString(recording
                        ? R.string.remote_audio_state_recording
                        : R.string.remote_audio_state_idle)))
                .append('\n');
        if (sessionState != null) {
            builder.append(getString(R.string.remote_audio_status_line_current_file, sessionState.sessionPrefix))
                    .append('\n');
            builder.append(getString(R.string.remote_audio_status_line_record_source_1_bytes, recordSource1BytesWritten))
                    .append('\n');
            builder.append(getString(R.string.remote_audio_status_line_record_source_2_bytes, recordSource2BytesWritten))
                    .append('\n');
        }
        builder.append(getString(R.string.remote_audio_status_line_playback_state,
                currentPlayingPath == null
                        ? getString(R.string.remote_audio_state_not_playing)
                        : new File(currentPlayingPath).getName()));
        statusTv.setText(builder.toString());
    }

    private String[] extractLabels(AudioOption[] options) {
        String[] labels = new String[options.length];
        for (int i = 0; i < options.length; i++) {
            labels[i] = getAudioOptionLabel(options[i]);
        }
        return labels;
    }

    private String[] extractLabels(List<AudioOption> options) {
        String[] labels = new String[options.size()];
        for (int i = 0; i < options.size(); i++) {
            labels[i] = getAudioOptionLabel(options.get(i));
        }
        return labels;
    }

    private AudioOption getSelectedModeOption() {
        return findModeOptionByValue(selectedAudioMode);
    }

    private AudioOption getSelectedRecordSourceOption(int recordIndex) {
        return findSourceOptionByValue(recordIndex == 1 ? selectedRecordSource1 : selectedRecordSource2);
    }

    private AudioOption getSelectedCallForwardSourceOption() {
        return findSourceOptionByValue(selectedCallForwardSource);
    }

    private AudioOption findModeOptionByValue(int value) {
        for (AudioOption option : AUDIO_MODE_OPTIONS) {
            if (option.value == value) {
                return option;
            }
        }
        return AUDIO_MODE_OPTIONS[0];
    }

    private AudioOption findSourceOptionByValue(int value) {
        for (AudioOption option : ALL_RECORD_SOURCE_OPTIONS) {
            if (option.value == value) {
                return option;
            }
        }
        return ALL_RECORD_SOURCE_OPTIONS[0];
    }

    private int findOptionPosition(AudioOption[] options, int value) {
        for (int i = 0; i < options.length; i++) {
            if (options[i].value == value) {
                return i;
            }
        }
        return 0;
    }

    private int findOptionPosition(List<AudioOption> options, int value) {
        for (int i = 0; i < options.size(); i++) {
            if (options.get(i).value == value) {
                return i;
            }
        }
        return 0;
    }

    private void setSpinnerSelectionSilently(Spinner spinner, int position) {
        spinnerSelectionInternalChange = true;
        spinner.setSelection(position);
        spinnerSelectionInternalChange = false;
    }

    private void refreshSourceSpinners() {
        replaceOptions(currentRecordSource1Options, getAvailableRecordSourcesForMode(selectedAudioMode));
        replaceOptions(currentRecordSource2Options, getAvailableRecordSourcesForMode(selectedAudioMode));
        replaceOptions(currentCallForwardSourceOptions, getAvailableCallForwardSourcesForMode(selectedAudioMode));

        spinnerSelectionInternalChange = true;
        updateSpinnerOptions(recordSource1Spinner, currentRecordSource1Options, selectedRecordSource1);
        updateSpinnerOptions(recordSource2Spinner, currentRecordSource2Options, selectedRecordSource2);
        updateSpinnerOptions(callForwardSourceSpinner, currentCallForwardSourceOptions, selectedCallForwardSource);
        spinnerSelectionInternalChange = false;
        updateCallForwardSpinnerState();
    }

    private void refreshCallForwardSpinner() {
        replaceOptions(currentCallForwardSourceOptions, getAvailableCallForwardSourcesForMode(selectedAudioMode));
        spinnerSelectionInternalChange = true;
        updateSpinnerOptions(callForwardSourceSpinner, currentCallForwardSourceOptions, selectedCallForwardSource);
        spinnerSelectionInternalChange = false;
        updateCallForwardSpinnerState();
    }

    private void restoreRecordSourceSelection(int recordIndex, int recordSource) {
        Spinner spinner = recordIndex == 1 ? recordSource1Spinner : recordSource2Spinner;
        List<AudioOption> options = recordIndex == 1 ? currentRecordSource1Options : currentRecordSource2Options;
        setSpinnerSelectionSilently(spinner, findOptionPosition(options, recordSource));
    }

    private void restoreCallForwardSelection(int callForwardSource) {
        setSpinnerSelectionSilently(callForwardSourceSpinner, findOptionPosition(currentCallForwardSourceOptions, callForwardSource));
    }

    private void resetSelectionsToModeDefaults() {
        selectedRecordSource1 = getDefaultRecordSource1ForMode(selectedAudioMode);
        selectedRecordSource2 = getDefaultRecordSource2ForMode(selectedAudioMode);
        selectedCallForwardSource = getDefaultCallForwardSourceForMode(selectedAudioMode);
        selectedCallForwardSource = syncCallForwardSourceForRawMicMode(
                selectedAudioMode,
                selectedRecordSource1,
                selectedRecordSource2,
                selectedCallForwardSource
        );
    }

    private List<AudioOption> getAvailableRecordSourcesForMode(int audioMode) {
        List<AudioOption> options = new ArrayList<>();
        for (AudioOption option : ALL_RECORD_SOURCE_OPTIONS) {
            if (isRecordSourceAllowedForMode(audioMode, option.value)) {
                options.add(option);
            }
        }
        return options;
    }

    private List<AudioOption> getAvailableCallForwardSourcesForMode(int audioMode) {
        List<AudioOption> options = new ArrayList<>();
        for (AudioOption option : ALL_RECORD_SOURCE_OPTIONS) {
            if (isCallForwardSourceAllowedForMode(audioMode, option.value)) {
                options.add(option);
            }
        }
        return options;
    }

    private ResolvedAudioRequest resolveAudioRequest() {
        int validationErrorResId = validateSelectionsResId(
                selectedAudioMode,
                selectedRecordSource1,
                selectedRecordSource2,
                selectedCallForwardSource,
                true
        );
        if (validationErrorResId != 0) {
            throw new IllegalArgumentException(getString(validationErrorResId));
        }
        int forwardChannel;
        try {
            forwardChannel = resolveForwardChannel(selectedAudioMode, selectedCallForwardSource);
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException(getString(R.string.remote_audio_error_unknown_audio_mode));
        }
        return new ResolvedAudioRequest(
                selectedAudioMode,
                selectedRecordSource1,
                selectedRecordSource2,
                selectedCallForwardSource,
                forwardChannel,
                mapRecordSourceToUploadSource(selectedRecordSource1),
                mapRecordSourceToUploadSource(selectedRecordSource2)
        );
    }

    private void replaceOptions(List<AudioOption> target, List<AudioOption> source) {
        target.clear();
        target.addAll(source);
    }

    private void updateSpinnerOptions(Spinner spinner, List<AudioOption> options, int selectedValue) {
        spinner.setAdapter(buildSpinnerAdapter(options));
        spinner.setSelection(findOptionPosition(options, selectedValue));
    }

    private void updateCallForwardSpinnerState() {
        callForwardSourceSpinner.setEnabled(!recording
                && !isCallForwardSourceLocked(selectedAudioMode, selectedRecordSource1, selectedRecordSource2));
    }

    private int mapRecordSourceToUploadSource(int recordSource) {
        if (recordSource == RECORD_SOURCE_NONE) {
            return VNTwin.AUDIO_UPLOAD_SOURCE_NONE;
        }
        if (recordSource == RECORD_SOURCE_WEARER_VOICE || isRawMicSource(recordSource)) {
            return VNTwin.AUDIO_UPLOAD_SOURCE_CUSTOM_A;
        }
        if (recordSource == RECORD_SOURCE_AMBIENT_VOICE) {
            return VNTwin.AUDIO_UPLOAD_SOURCE_CUSTOM_B;
        }
        if (recordSource == RECORD_SOURCE_HFP) {
            return VNTwin.AUDIO_UPLOAD_SOURCE_HFP;
        }
        if (recordSource == RECORD_SOURCE_A2DP) {
            return VNTwin.AUDIO_UPLOAD_SOURCE_A2DP;
        }
        throw new IllegalArgumentException(getString(R.string.remote_audio_error_unknown_record_source));
    }

    private String safeMessage(String message) {
        return message == null ? "" : message;
    }

    private String getAudioOptionLabel(AudioOption option) {
        return option == null ? "" : getString(option.labelResId);
    }

    private String formatFileInfo(File file) {
        long byteCount = file.length();
        double seconds = byteCount / (double) (SAMPLE_RATE_HZ * PCM_BYTES_PER_SAMPLE);
        return getString(R.string.remote_audio_file_info_format,
                fileSizeFormat.format(byteCount / 1024.0d),
                fileSizeFormat.format(seconds),
                fileInfoTimeFormat.format(new Date(file.lastModified())));
    }

    private static class AudioOption {
        final int labelResId;
        final int value;

        AudioOption(int labelResId, int value) {
            this.labelResId = labelResId;
            this.value = value;
        }
    }

    private static class ResolvedAudioRequest {
        final int audioMode;
        final int recordSource1;
        final int recordSource2;
        final int callForwardSource;
        final int forwardChannel;
        final int recordChannel1UploadSource;
        final int recordChannel2UploadSource;

        ResolvedAudioRequest(int audioMode,
                             int recordSource1,
                             int recordSource2,
                             int callForwardSource,
                             int forwardChannel,
                             int recordChannel1UploadSource,
                             int recordChannel2UploadSource) {
            this.audioMode = audioMode;
            this.recordSource1 = recordSource1;
            this.recordSource2 = recordSource2;
            this.callForwardSource = callForwardSource;
            this.forwardChannel = forwardChannel;
            this.recordChannel1UploadSource = recordChannel1UploadSource;
            this.recordChannel2UploadSource = recordChannel2UploadSource;
        }
    }

    private static class SessionFileState {
        final String sessionPrefix;
        final AudioOption modeOption;
        final AudioOption recordSource1Option;
        final AudioOption recordSource2Option;
        final File recordSource1File;
        final File recordSource2File;
        final FileOutputStream recordSource1Output;
        final FileOutputStream recordSource2Output;

        SessionFileState(String sessionPrefix,
                         AudioOption modeOption,
                         AudioOption recordSource1Option,
                         AudioOption recordSource2Option,
                         File recordSource1File,
                         File recordSource2File,
                         FileOutputStream recordSource1Output,
                         FileOutputStream recordSource2Output) {
            this.sessionPrefix = sessionPrefix;
            this.modeOption = modeOption;
            this.recordSource1Option = recordSource1Option;
            this.recordSource2Option = recordSource2Option;
            this.recordSource1File = recordSource1File;
            this.recordSource2File = recordSource2File;
            this.recordSource1Output = recordSource1Output;
            this.recordSource2Output = recordSource2Output;
        }
    }

    private static class PcmFileItem {
        final File file;

        PcmFileItem(File file) {
            this.file = file;
        }
    }

    private class FileListAdapter extends BaseAdapter {
        @Override
        public int getCount() {
            return pcmFileItems.size();
        }

        @Override
        public Object getItem(int position) {
            return pcmFileItems.get(position);
        }

        @Override
        public long getItemId(int position) {
            return position;
        }

        @Override
        public View getView(int position, View convertView, ViewGroup parent) {
            ViewHolder holder;
            if (convertView == null) {
                convertView = LayoutInflater.from(RemoteAudioTestActivity.this)
                        .inflate(R.layout.item_remote_audio_file, parent, false);
                holder = new ViewHolder();
                holder.progressBar = convertView.findViewById(R.id.pb_playback_progress);
                holder.titleTv = convertView.findViewById(R.id.tv_file_name);
                holder.subTitleTv = convertView.findViewById(R.id.tv_file_info);
                convertView.setTag(holder);
            } else {
                holder = (ViewHolder) convertView.getTag();
            }

            PcmFileItem item = pcmFileItems.get(position);
            boolean playing = item.file.getAbsolutePath().equals(currentPlayingPath);
            holder.titleTv.setText(item.file.getName());
            holder.subTitleTv.setText(formatFileInfo(item.file));
            holder.progressBar.setVisibility(playing ? View.VISIBLE : View.GONE);
            holder.progressBar.setProgress(playing ? currentPlayingProgress : 0);
            return convertView;
        }
    }

    private static class ViewHolder {
        ProgressBar progressBar;
        TextView titleTv;
        TextView subTitleTv;
    }
}
