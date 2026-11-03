package com.jueyuantech.glasses.scene.minutes;

import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioTrack;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.view.WindowManager;
import android.widget.ImageView;
import android.widget.ProgressBar;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;

import com.jueyuantech.glasses.R;
import com.jueyuantech.glasses.util.ToastUtil;
import com.jueyuantech.glasses.util.Utils;

import java.io.File;
import java.io.FileInputStream;
import java.util.Locale;

public class MinutesDetailActivity extends AppCompatActivity implements View.OnClickListener {
    public static final String EXTRA_RECORD_ID = "extra_minutes_record_id";

    private static final int SAMPLE_RATE_HZ = 16000;
    private static final int BYTES_PER_SAMPLE = 2;
    private static final int PLAYBACK_PROGRESS_MAX = 1000;
    private static final long PLAYBACK_REFRESH_MS = 100L;
    private static final int TAB_TRANSCRIBE = 0;
    private static final int TAB_SUMMARY = 1;

    // 详情页的播放进度全部回到主线程刷新，避免直接跨线程操作 View。
    private final Handler mainHandler = new Handler(Looper.getMainLooper());

    private ImageView backIv;
    private TextView titleTv;
    private TextView sessionNameTv;
    private TextView sessionInfoTv;
    private TextView transcribeTabTv;
    private TextView summaryTabTv;
    private TextView contentTv;
    private TextView actionTv;
    private ProgressBar playbackProgressBar;
    private TextView playbackCurrentTimeTv;
    private TextView playbackTotalDurationTv;
    private ImageView playPauseBtn;

    private MinutesRepository repository;
    @Nullable
    private MinutesRecord record;
    private int currentTab = TAB_TRANSCRIBE;

    @Nullable
    private Thread playbackThread;
    @Nullable
    private File audioFile;
    private long audioFileBytes;
    private volatile boolean stopPlaybackRequested;
    private volatile boolean pausePlaybackRequested;
    private volatile boolean playbackPlaying;
    private volatile long playbackOffsetBytes;
    private int playbackSessionToken;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_minutes_detail);

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            getWindow().addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS);
            getWindow().clearFlags(WindowManager.LayoutParams.FLAG_TRANSLUCENT_STATUS);
            getWindow().setStatusBarColor(getColor(R.color.bg_main_gradient_start));
        }

        repository = new MinutesRepository(this);

        backIv = findViewById(R.id.iv_back);
        titleTv = findViewById(R.id.tv_title);
        sessionNameTv = findViewById(R.id.tv_session_name);
        sessionInfoTv = findViewById(R.id.tv_session_info);
        transcribeTabTv = findViewById(R.id.tv_tab_transcribe);
        summaryTabTv = findViewById(R.id.tv_tab_summary);
        contentTv = findViewById(R.id.tv_content);
        actionTv = findViewById(R.id.tv_action);
        playbackProgressBar = findViewById(R.id.pb_audio_player_progress);
        playbackCurrentTimeTv = findViewById(R.id.tv_playback_current_time);
        playbackTotalDurationTv = findViewById(R.id.tv_playback_total_duration);
        playPauseBtn = findViewById(R.id.btn_audio_play_pause);

        backIv.setOnClickListener(this);
        transcribeTabTv.setOnClickListener(this);
        summaryTabTv.setOnClickListener(this);
        actionTv.setOnClickListener(this);
        playPauseBtn.setOnClickListener(this);
        titleTv.setText(R.string.minutes_detail_title);

        loadRecord();
        bindRecord();
        updateTabUi();
        updateAudioPlayerUi();
    }

    @Override
    protected void onDestroy() {
        requestStopPlayback(true);
        super.onDestroy();
    }

    @Override
    public void onClick(View v) {
        if (v == null) {
            return;
        }
        int viewId = v.getId();
        if (viewId == R.id.iv_back) {
            onBackPressed();
        } else if (viewId == R.id.tv_tab_transcribe) {
            currentTab = TAB_TRANSCRIBE;
            updateTabUi();
        } else if (viewId == R.id.tv_tab_summary) {
            currentTab = TAB_SUMMARY;
            updateTabUi();
        } else if (viewId == R.id.tv_action) {
            handleTodoAction();
        } else if (viewId == R.id.btn_audio_play_pause) {
            togglePlayback();
        }
    }

    private void loadRecord() {
        long recordId = resolveRecordId();
        if (recordId > 0L) {
            record = repository.getRecordById(recordId);
        }
        audioFile = resolveAudioFile(record);
        audioFileBytes = audioFile != null && audioFile.exists() ? Math.max(audioFile.length(), 0L) : 0L;
    }

    private void bindRecord() {
        if (record == null) {
            sessionNameTv.setText("");
            sessionInfoTv.setText("");
            return;
        }
        sessionNameTv.setText(record.getTitle());
        sessionNameTv.setTextColor(ContextCompat.getColor(this, R.color.title_color_dark));
        sessionInfoTv.setTextColor(ContextCompat.getColor(this, R.color.text_secondary));
        sessionInfoTv.setText(getString(
                R.string.minutes_info_format,
                Utils.getTimeStr(record.getStartTime()),
                formatDuration(record.getDuration())
        ));
    }

    private void updateTabUi() {
        boolean transcribeSelected = currentTab == TAB_TRANSCRIBE;
        transcribeTabTv.setSelected(transcribeSelected);
        summaryTabTv.setSelected(!transcribeSelected);
        transcribeTabTv.setBackgroundResource(transcribeSelected ? R.drawable.bg_home_primary_action : R.drawable.bg_btn_func_switch);
        summaryTabTv.setBackgroundResource(transcribeSelected ? R.drawable.bg_btn_func_switch : R.drawable.bg_home_primary_action);
        transcribeTabTv.setTextColor(ContextCompat.getColor(this, transcribeSelected ? android.R.color.white : R.color.title_color_dark));
        summaryTabTv.setTextColor(ContextCompat.getColor(this, transcribeSelected ? R.color.title_color_dark : android.R.color.white));

        if (record == null) {
            contentTv.setText("");
            actionTv.setVisibility(View.GONE);
            return;
        }

        if (currentTab == TAB_TRANSCRIBE) {
            if (record.getTranscribeText() == null || record.getTranscribeText().isEmpty()) {
                contentTv.setText(R.string.minutes_transcribe_placeholder);
                contentTv.setTextColor(ContextCompat.getColor(this, R.color.title_color_dark));
                actionTv.setText(R.string.minutes_action_transcribe);
                actionTv.setVisibility(View.VISIBLE);
            } else {
                contentTv.setText(record.getTranscribeText());
                contentTv.setTextColor(ContextCompat.getColor(this, R.color.title_color_dark));
                actionTv.setVisibility(View.GONE);
            }
            return;
        }

        if (record.getSummaryText() == null || record.getSummaryText().isEmpty()) {
            contentTv.setText(R.string.minutes_summary_placeholder);
                contentTv.setTextColor(ContextCompat.getColor(this, R.color.title_color_dark));
            actionTv.setText(R.string.minutes_action_summary);
            actionTv.setVisibility(View.VISIBLE);
        } else {
            contentTv.setText(record.getSummaryText());
                contentTv.setTextColor(ContextCompat.getColor(this, R.color.title_color_dark));
            actionTv.setVisibility(View.GONE);
        }
    }

    private void handleTodoAction() {
        if (record == null) {
            return;
        }
        repository.markTodoTexts(record.getId());
        record = repository.getRecordById(record.getId());
        ToastUtil.toast(this, R.string.tips_coming);
        updateTabUi();
    }

    private void togglePlayback() {
        if (audioFile == null) {
            ToastUtil.toast(this, R.string.minutes_audio_empty);
            return;
        }
        if (!audioFile.exists()) {
            ToastUtil.toast(this, R.string.remote_audio_toast_file_missing);
            return;
        }
        if (playbackPlaying) {
            pausePlayback();
            return;
        }
        if (playbackThread != null) {
            return;
        }
        startPlayback();
    }

    private long resolveRecordId() {
        if (getIntent() == null) {
            return -1L;
        }
        long recordId = getIntent().getLongExtra(EXTRA_RECORD_ID, -1L);
        if (recordId > 0L) {
            return recordId;
        }
        int intRecordId = getIntent().getIntExtra(EXTRA_RECORD_ID, -1);
        return intRecordId > 0 ? intRecordId : -1L;
    }

    @Nullable
    // 优先使用落库的绝对路径，兼容老数据时再按目录和文件名回推。
    private File resolveAudioFile(@Nullable MinutesRecord targetRecord) {
        if (targetRecord == null) {
            return null;
        }
        String audioFilePath = targetRecord.getAudioFilePath();
        if (audioFilePath != null && !audioFilePath.isEmpty()) {
            return new File(audioFilePath);
        }
        String audioFileName = targetRecord.getAudioFileName();
        if (audioFileName == null || audioFileName.isEmpty()) {
            return null;
        }
        File audioDir = getExternalFilesDir(MinutesConstants.AUDIO_DIR_NAME);
        if (audioDir != null) {
            return new File(audioDir, audioFileName);
        }
        return new File(getFilesDir(), MinutesConstants.AUDIO_DIR_NAME + File.separator + audioFileName);
    }

    private void startPlayback() {
        if (audioFile == null) {
            return;
        }
        stopPlaybackRequested = false;
        pausePlaybackRequested = false;
        int sessionToken = ++playbackSessionToken;
        playbackThread = new Thread(() -> playPcmFile(audioFile, sessionToken), "minutes-audio-playback");
        playbackThread.start();
        playbackPlaying = true;
        updateAudioPlayerUi();
    }

    private void pausePlayback() {
        pausePlaybackRequested = true;
        playbackPlaying = false;
        updateAudioPlayerUi();
    }

    private void requestStopPlayback(boolean resetPosition) {
        stopPlaybackRequested = true;
        pausePlaybackRequested = false;
        Thread thread = playbackThread;
        playbackThread = null;
        if (thread != null) {
            thread.interrupt();
        }
        playbackPlaying = false;
        if (resetPosition) {
            playbackOffsetBytes = 0L;
        }
        updateAudioPlayerUi();
    }

    private void playPcmFile(@NonNull File targetFile, int sessionToken) {
        int minBufferSize = AudioTrack.getMinBufferSize(
                SAMPLE_RATE_HZ,
                AudioFormat.CHANNEL_OUT_MONO,
                AudioFormat.ENCODING_PCM_16BIT
        );
        int bufferSize = Math.max(minBufferSize, 4096);
        AudioTrack audioTrack = null;
        FileInputStream inputStream = null;
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                audioTrack = new AudioTrack.Builder()
                        .setAudioAttributes(new AudioAttributes.Builder()
                                .setUsage(AudioAttributes.USAGE_MEDIA)
                                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                                .build())
                        .setAudioFormat(new AudioFormat.Builder()
                                .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                                .setSampleRate(SAMPLE_RATE_HZ)
                                .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                                .build())
                        .setTransferMode(AudioTrack.MODE_STREAM)
                        .setBufferSizeInBytes(bufferSize)
                        .build();
            } else {
                audioTrack = new AudioTrack(
                        AudioManager.STREAM_MUSIC,
                        SAMPLE_RATE_HZ,
                        AudioFormat.CHANNEL_OUT_MONO,
                        AudioFormat.ENCODING_PCM_16BIT,
                        bufferSize,
                        AudioTrack.MODE_STREAM
                );
            }
            inputStream = new FileInputStream(targetFile);
            long skipBytes = Math.max(0L, playbackOffsetBytes);
            while (skipBytes > 0L) {
                long skipped = inputStream.skip(skipBytes);
                if (skipped <= 0L) {
                    break;
                }
                skipBytes -= skipped;
            }
            audioTrack.play();
            byte[] buffer = new byte[bufferSize];
            int readCount;
            while (!stopPlaybackRequested && (readCount = inputStream.read(buffer)) > 0) {
                while (pausePlaybackRequested && !stopPlaybackRequested) {
                    audioTrack.pause();
                    sleepQuietly(60L);
                }
                if (stopPlaybackRequested) {
                    break;
                }
                if (audioTrack.getPlayState() != AudioTrack.PLAYSTATE_PLAYING) {
                    audioTrack.play();
                }
                int offset = 0;
                while (offset < readCount && !stopPlaybackRequested && !pausePlaybackRequested) {
                    int written = audioTrack.write(buffer, offset, readCount - offset);
                    if (written <= 0) {
                        break;
                    }
                    offset += written;
                    playbackOffsetBytes += written;
                    postPlaybackProgress(sessionToken);
                }
            }
        } catch (Exception e) {
            mainHandler.post(() -> ToastUtil.toast(this, R.string.minutes_audio_play_failed));
        } finally {
            if (audioTrack != null) {
                try {
                    audioTrack.stop();
                } catch (IllegalStateException ignored) {
                }
                audioTrack.release();
            }
            if (inputStream != null) {
                try {
                    inputStream.close();
                } catch (Exception ignored) {
                }
            }
            mainHandler.post(() -> {
                if (sessionToken != playbackSessionToken) {
                    return;
                }
                playbackThread = null;
                if (!pausePlaybackRequested && !stopPlaybackRequested) {
                    playbackOffsetBytes = 0L;
                }
                playbackPlaying = false;
                updateAudioPlayerUi();
            });
        }
    }

    private void postPlaybackProgress(int sessionToken) {
        mainHandler.postDelayed(() -> {
            if (sessionToken != playbackSessionToken) {
                return;
            }
            updateAudioPlayerUi();
        }, PLAYBACK_REFRESH_MS);
    }

    private void updateAudioPlayerUi() {
        long totalDurationMs = bytesToDurationMs(audioFileBytes);
        long currentDurationMs = bytesToDurationMs(playbackOffsetBytes);
        playbackCurrentTimeTv.setText(formatPlaybackDuration(currentDurationMs));
        playbackCurrentTimeTv.setTextColor(ContextCompat.getColor(this, R.color.text_secondary));
        playbackTotalDurationTv.setText(formatPlaybackDuration(totalDurationMs));
        playbackTotalDurationTv.setTextColor(ContextCompat.getColor(this, R.color.text_secondary));
        if (audioFileBytes <= 0L) {
            playbackProgressBar.setProgress(0);
        } else {
            int progress = (int) Math.min(
                    PLAYBACK_PROGRESS_MAX,
                    (playbackOffsetBytes * PLAYBACK_PROGRESS_MAX) / audioFileBytes
            );
            playbackProgressBar.setProgress(progress);
        }
        playPauseBtn.setImageResource(playbackPlaying ? R.drawable.baseline_pause_36 : R.drawable.baseline_play_arrow_36);
    }

    private long bytesToDurationMs(long bytes) {
        long samples = bytes / BYTES_PER_SAMPLE;
        return samples * 1000L / SAMPLE_RATE_HZ;
    }

    @NonNull
    // 详情页播放区统一用 mm:ss，避免和列表的中文短时长文案混在一起。
    private String formatPlaybackDuration(long durationMs) {
        long totalSeconds = Math.max(0L, durationMs / 1000L);
        return String.format(Locale.US, "%02d:%02d", totalSeconds / 60L, totalSeconds % 60L);
    }

    @NonNull
    // 头部信息沿用列表的短时长格式。
    private String formatDuration(long durationMs) {
        long totalSeconds = Math.max(0L, durationMs / 1000L);
        if (totalSeconds >= 3600L) {
            return String.format(Locale.CHINA, "%d小时%02d分", totalSeconds / 3600L, (totalSeconds % 3600L) / 60L);
        }
        if (totalSeconds >= 60L) {
            return String.format(Locale.CHINA, "%d分钟", totalSeconds / 60L);
        }
        return String.format(Locale.CHINA, "%d秒", totalSeconds);
    }

    private void sleepQuietly(long durationMs) {
        try {
            Thread.sleep(durationMs);
        } catch (InterruptedException ignored) {
            Thread.currentThread().interrupt();
        }
    }
}
