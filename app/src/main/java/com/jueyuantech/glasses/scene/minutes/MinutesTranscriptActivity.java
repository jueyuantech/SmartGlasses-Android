package com.jueyuantech.glasses.scene.minutes;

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
import android.widget.BaseAdapter;
import android.widget.ImageView;
import android.widget.ListView;
import android.widget.SeekBar;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;

import com.jueyuantech.glasses.R;
import com.jueyuantech.glasses.util.ToastUtil;
import com.jueyuantech.glasses.util.Utils;

import java.io.File;
import java.io.FileInputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public class MinutesTranscriptActivity extends AppCompatActivity implements View.OnClickListener {
    public static final String EXTRA_RECORD_ID = "extra_minutes_record_id";

    private static final int SAMPLE_RATE_HZ = 16000;
    private static final int PCM_BYTES_PER_SAMPLE = 2;
    private static final int PLAYBACK_PROGRESS_MAX = 1000;
    private static final long PLAYBACK_PROGRESS_REFRESH_INTERVAL_MS = 100L;

    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final List<MinutesTranscriptItem> transcriptItems = new ArrayList<>();

    private ImageView backIv;
    private TextView titleTv;
    private TextView recordingStatusTv;
    private TextView sessionNameTv;
    private TextView sessionInfoTv;
    private ListView transcriptLv;
    private TextView emptyTv;
    private View audioPlayerCard;
    private SeekBar playbackSeekBar;
    private TextView playbackCurrentTimeTv;
    private TextView playbackTotalDurationTv;
    private ImageView playPauseBtn;

    private MinutesRepository repository;
    @Nullable
    private MinutesRecord record;
    private TranscriptAdapter adapter;
    private MinutesSnapshot currentSnapshot = new MinutesSnapshot(MinutesSnapshot.STATE_IDLE, -1L, null);

    private final Object playbackLock = new Object();
    @Nullable
    private File audioFile;
    private long audioFileBytes;
    private volatile long playbackOffsetBytes;
    private volatile boolean playbackPlaying;
    private boolean trackingSeekBar;
    private int playbackSessionToken;
    @Nullable
    private PlaybackSession currentPlaybackSession;

    private final MinutesStore.Listener storeListener = snapshot -> runOnUiThread(() -> {
        currentSnapshot = snapshot;
        reloadRecordAndTranscript();
        if (snapshot.getErrorMessage() != null && !snapshot.getErrorMessage().isEmpty()) {
            ToastUtil.toast(this, snapshot.getErrorMessage());
        }
    });

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_minutes_transcript);

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            getWindow().addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS);
            getWindow().clearFlags(WindowManager.LayoutParams.FLAG_TRANSLUCENT_STATUS);
            getWindow().setStatusBarColor(getColor(R.color.bg_main_gradient_start));
        }

        repository = new MinutesRepository(this);

        backIv = findViewById(R.id.iv_back);
        titleTv = findViewById(R.id.tv_title);
        recordingStatusTv = findViewById(R.id.tv_recording_status);
        sessionNameTv = findViewById(R.id.tv_session_name);
        sessionInfoTv = findViewById(R.id.tv_session_info);
        transcriptLv = findViewById(R.id.lv_transcript);
        emptyTv = findViewById(R.id.tv_empty);
        audioPlayerCard = findViewById(R.id.card_audio_player);
        playbackSeekBar = findViewById(R.id.sb_audio_player_progress);
        playbackCurrentTimeTv = findViewById(R.id.tv_playback_current_time);
        playbackTotalDurationTv = findViewById(R.id.tv_playback_total_duration);
        playPauseBtn = findViewById(R.id.btn_audio_play_pause);

        backIv.setOnClickListener(this);
        playPauseBtn.setOnClickListener(this);
        titleTv.setText(R.string.minutes_transcript_title);

        adapter = new TranscriptAdapter();
        transcriptLv.setAdapter(adapter);
        transcriptLv.setEmptyView(emptyTv);

        playbackSeekBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                if (!fromUser) {
                    return;
                }
                trackingSeekBar = true;
                long targetBytes = progressToBytes(progress);
                playbackCurrentTimeTv.setText(formatDuration(targetBytes));
            }

            @Override
            public void onStartTrackingTouch(SeekBar seekBar) {
                trackingSeekBar = true;
            }

            @Override
            public void onStopTrackingTouch(SeekBar seekBar) {
                trackingSeekBar = false;
                applySeekProgress(seekBar.getProgress());
            }
        });

        reloadRecordAndTranscript();
        updateAudioPlayerUi();
    }

    @Override
    protected void onResume() {
        super.onResume();
        MinutesStore.getInstance().addListener(storeListener);
        reloadRecordAndTranscript();
    }

    @Override
    protected void onPause() {
        MinutesStore.getInstance().removeListener(storeListener);
        super.onPause();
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
        } else if (viewId == R.id.btn_audio_play_pause) {
            togglePlayback();
        }
    }

    private void reloadRecordAndTranscript() {
        long recordId = resolveRecordId();
        if (recordId <= 0L) {
            return;
        }
        record = repository.getRecordById(recordId);
        transcriptItems.clear();
        transcriptItems.addAll(repository.getTranscriptItems(recordId));
        adapter.notifyDataSetChanged();
        bindRecord();
        updateRecordingStatusUi();
        updateAudioPlayerVisibility();
        resolveAudioFileIfNeeded();
        // 录音中的当前会话保持自动滚到底部，其他历史详情不打断用户浏览。
        if (record != null
                && currentSnapshot.getActiveRecordId() == record.getId()
                && !transcriptItems.isEmpty()) {
            transcriptLv.post(() -> transcriptLv.setSelection(transcriptItems.size() - 1));
        }
    }

    private void updateRecordingStatusUi() {
        if (recordingStatusTv == null) {
            return;
        }
        boolean showRecording = record != null
                && currentSnapshot.isRecording()
                && currentSnapshot.getActiveRecordId() == record.getId();
        recordingStatusTv.setVisibility(showRecording ? View.VISIBLE : View.GONE);
    }

    private void updateAudioPlayerVisibility() {
        if (audioPlayerCard == null) {
            return;
        }
        boolean hidePlayer = record != null
                && currentSnapshot.isRecording()
                && currentSnapshot.getActiveRecordId() == record.getId();
        if (hidePlayer) {
            requestStopPlayback(true);
            audioPlayerCard.setVisibility(View.GONE);
            return;
        }
        audioPlayerCard.setVisibility(View.VISIBLE);
    }

    private void bindRecord() {
        if (record == null) {
            sessionNameTv.setText("");
            sessionInfoTv.setText("");
            return;
        }
        sessionNameTv.setText(record.getTitle());
        sessionInfoTv.setText(getString(
                R.string.minutes_info_format,
                Utils.getTimeStr(record.getStartTime()),
                formatElapsedDuration(record.getDuration())
        ));
    }

    private void resolveAudioFileIfNeeded() {
        File nextAudioFile = resolveAudioFile(record);
        String previousPath = audioFile == null ? null : audioFile.getAbsolutePath();
        String nextPath = nextAudioFile == null ? null : nextAudioFile.getAbsolutePath();
        if ((previousPath == null && nextPath != null)
                || (previousPath != null && !previousPath.equals(nextPath))) {
            requestStopPlayback(true);
        }
        audioFile = nextAudioFile;
        audioFileBytes = audioFile != null && audioFile.exists() ? Math.max(audioFile.length(), 0L) : 0L;
        updateAudioPlayerUi();
    }

    @Nullable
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

    private void togglePlayback() {
        if (audioFile == null) {
            ToastUtil.toast(this, R.string.minutes_audio_empty);
            return;
        }
        if (!audioFile.exists()) {
            ToastUtil.toast(this, R.string.remote_audio_toast_file_missing);
            resolveAudioFileIfNeeded();
            return;
        }
        if (playbackPlaying) {
            pausePlayback();
            return;
        }
        if (hasActivePlaybackSession()) {
            return;
        }
        if (playbackOffsetBytes >= audioFileBytes) {
            playbackOffsetBytes = 0L;
        }
        startPlayback(audioFile, playbackOffsetBytes);
    }

    private void pausePlayback() {
        PlaybackSession session;
        synchronized (playbackLock) {
            session = currentPlaybackSession;
            currentPlaybackSession = null;
            playbackSessionToken++;
        }
        if (session != null) {
            session.pauseRequested = true;
            releaseAudioTrack(session.track);
        }
        playbackPlaying = false;
        updateAudioPlayerUi();
    }

    private void applySeekProgress(int progress) {
        long targetBytes = progressToBytes(progress);
        boolean resumeAfterSeek = playbackPlaying;
        requestStopPlayback(false);
        playbackOffsetBytes = targetBytes;
        updateAudioPlayerUi();
        if (resumeAfterSeek && audioFile != null && audioFile.exists()) {
            startPlayback(audioFile, playbackOffsetBytes);
        }
    }

    private long progressToBytes(int progress) {
        if (audioFileBytes <= 0L) {
            return 0L;
        }
        long bytes = (audioFileBytes * Math.max(0, progress)) / PLAYBACK_PROGRESS_MAX;
        return alignPlaybackOffset(clampPlaybackOffset(bytes, audioFileBytes));
    }

    private void requestStopPlayback(boolean resetProgress) {
        PlaybackSession session;
        synchronized (playbackLock) {
            session = currentPlaybackSession;
            currentPlaybackSession = null;
            playbackSessionToken++;
        }
        if (session != null) {
            session.stopRequested = true;
            releaseAudioTrack(session.track);
        }
        playbackPlaying = false;
        if (resetProgress) {
            playbackOffsetBytes = 0L;
        }
        updateAudioPlayerUi();
    }

    private void startPlayback(@NonNull File file, long startBytes) {
        long totalBytes = Math.max(file.length(), 0L);
        if (totalBytes <= 0L) {
            playbackPlaying = false;
            playbackOffsetBytes = 0L;
            audioFileBytes = 0L;
            updateAudioPlayerUi();
            return;
        }
        long safeStartBytes = clampPlaybackOffset(alignPlaybackOffset(startBytes), totalBytes);
        final int sessionToken = ++playbackSessionToken;
        final AudioTrack track = buildAudioTrack();
        if (track == null || track.getState() != AudioTrack.STATE_INITIALIZED) {
            if (track != null) {
                track.release();
            }
            ToastUtil.toast(this, R.string.remote_audio_toast_player_init_failed);
            return;
        }

        audioFile = file;
        audioFileBytes = totalBytes;
        playbackOffsetBytes = safeStartBytes;
        playbackPlaying = true;
        final PlaybackSession session = new PlaybackSession(sessionToken, track);
        synchronized (playbackLock) {
            currentPlaybackSession = session;
        }
        updateAudioPlayerUi();

        Thread playbackThread = new Thread(() -> {
            byte[] buffer = new byte[Math.max(AudioTrack.getMinBufferSize(
                    SAMPLE_RATE_HZ,
                    AudioFormat.CHANNEL_OUT_MONO,
                    AudioFormat.ENCODING_PCM_16BIT), 4096)];
            long playedBytes = safeStartBytes;
            long lastProgressDispatchTimeMs = 0L;
            int lastProgress = -1;
            boolean paused = false;
            boolean completed = safeStartBytes >= totalBytes;
            try (FileInputStream inputStream = new FileInputStream(file)) {
                skipFully(inputStream, safeStartBytes);
                if (!completed) {
                    track.play();
                }
                int len;
                while (!session.stopRequested
                        && !session.pauseRequested
                        && (len = inputStream.read(buffer)) != -1) {
                    int writeOffset = 0;
                    while (writeOffset < len) {
                        if (session.stopRequested || session.pauseRequested) {
                            break;
                        }
                        int written = track.write(buffer, writeOffset, len - writeOffset);
                        if (written <= 0) {
                            throw new IllegalStateException("AudioTrack write failed: " + written);
                        }
                        writeOffset += written;
                        playedBytes += written;
                    }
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
                        dispatchPlaybackProgress(sessionToken, playedBytes, totalBytes);
                    }
                }
                paused = session.pauseRequested && !session.stopRequested;
                completed = !paused && !session.stopRequested && playedBytes >= totalBytes;
            } catch (Exception e) {
                if (!session.pauseRequested && !session.stopRequested) {
                    mainHandler.post(() -> ToastUtil.toast(this, R.string.remote_audio_toast_playback_failed));
                }
            } finally {
                releaseAudioTrack(track);
                final boolean finalCompleted = completed;
                final long finalPlayedBytes = clampPlaybackOffset(playedBytes, totalBytes);
                mainHandler.post(() -> {
                    if (sessionToken != playbackSessionToken) {
                        return;
                    }
                    synchronized (playbackLock) {
                        if (currentPlaybackSession == session) {
                            currentPlaybackSession = null;
                        }
                    }
                    playbackPlaying = false;
                    playbackOffsetBytes = finalPlayedBytes;
                    if (finalCompleted && playbackOffsetBytes > audioFileBytes) {
                        playbackOffsetBytes = audioFileBytes;
                    }
                    updateAudioPlayerUi();
                });
            }
        }, "minutes-transcript-audio");
        session.thread = playbackThread;
        playbackThread.start();
    }

    private void dispatchPlaybackProgress(int sessionToken, long playedBytes, long totalBytes) {
        mainHandler.post(() -> {
            if (sessionToken != playbackSessionToken) {
                return;
            }
            playbackOffsetBytes = clampPlaybackOffset(playedBytes, totalBytes);
            updateAudioPlayerUi();
        });
    }

    private void updateAudioPlayerUi() {
        long clampedPlayedBytes = clampPlaybackOffset(playbackOffsetBytes, audioFileBytes);
        int progress = audioFileBytes <= 0L
                ? 0
                : (int) Math.min(
                PLAYBACK_PROGRESS_MAX,
                (clampedPlayedBytes * PLAYBACK_PROGRESS_MAX) / Math.max(audioFileBytes, 1L)
        );
        if (!trackingSeekBar) {
            playbackSeekBar.setProgress(progress);
        }
        playbackCurrentTimeTv.setText(formatDuration(clampedPlayedBytes));
        playbackTotalDurationTv.setText(formatDuration(audioFileBytes));
        boolean enabled = audioFile != null && audioFile.exists() && audioFileBytes > 0L;
        playbackSeekBar.setEnabled(enabled);
        playPauseBtn.setEnabled(enabled);
        playPauseBtn.setAlpha(enabled ? 1f : 0.4f);
        playPauseBtn.setImageResource(playbackPlaying ? R.drawable.baseline_pause_36 : R.drawable.baseline_play_arrow_36);
    }

    private boolean hasActivePlaybackSession() {
        synchronized (playbackLock) {
            return currentPlaybackSession != null;
        }
    }

    private long alignPlaybackOffset(long bytes) {
        if (bytes <= 0L) {
            return 0L;
        }
        return bytes - (bytes % PCM_BYTES_PER_SAMPLE);
    }

    private long clampPlaybackOffset(long bytes, long totalBytes) {
        if (bytes <= 0L || totalBytes <= 0L) {
            return 0L;
        }
        return Math.min(bytes, totalBytes);
    }

    private void skipFully(@NonNull FileInputStream inputStream, long byteCount) throws Exception {
        long remaining = byteCount;
        while (remaining > 0L) {
            long skipped = inputStream.skip(remaining);
            if (skipped > 0L) {
                remaining -= skipped;
                continue;
            }
            if (inputStream.read() == -1) {
                break;
            }
            remaining--;
        }
    }

    @Nullable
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

    private void releaseAudioTrack(@Nullable AudioTrack track) {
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

    @NonNull
    private String formatDuration(long bytes) {
        long totalSeconds = Math.max(0L, bytes) / (SAMPLE_RATE_HZ * PCM_BYTES_PER_SAMPLE);
        long hours = totalSeconds / 3600L;
        long minutes = (totalSeconds % 3600L) / 60L;
        long seconds = totalSeconds % 60L;
        if (hours > 0L) {
            return String.format(Locale.US, "%02d:%02d:%02d", hours, minutes, seconds);
        }
        return String.format(Locale.US, "%02d:%02d", minutes, seconds);
    }

    @NonNull
    private String formatElapsedDuration(long durationMs) {
        long totalSeconds = Math.max(0L, durationMs / 1000L);
        long hours = totalSeconds / 3600L;
        long minutes = (totalSeconds % 3600L) / 60L;
        long seconds = totalSeconds % 60L;
        if (hours > 0L) {
            return String.format(Locale.US, "%02d:%02d:%02d", hours, minutes, seconds);
        }
        return String.format(Locale.US, "%02d:%02d", minutes, seconds);
    }

    private final class TranscriptAdapter extends BaseAdapter {
        @Override
        public int getCount() {
            return transcriptItems.size();
        }

        @Override
        public Object getItem(int position) {
            return transcriptItems.get(position);
        }

        @Override
        public long getItemId(int position) {
            return transcriptItems.get(position).getId();
        }

        @Override
        public View getView(int position, View convertView, ViewGroup parent) {
            TranscriptViewHolder holder;
            if (convertView == null) {
                convertView = LayoutInflater.from(MinutesTranscriptActivity.this)
                        .inflate(R.layout.item_minutes_transcript_message, parent, false);
                holder = new TranscriptViewHolder();
                holder.textTv = convertView.findViewById(R.id.tv_transcript_text);
                convertView.setTag(holder);
            } else {
                holder = (TranscriptViewHolder) convertView.getTag();
            }
            MinutesTranscriptItem item = transcriptItems.get(position);
            holder.textTv.setText(item.getText());
            holder.textTv.setAlpha(item.isFinal() ? 1f : 0.75f);
            return convertView;
        }
    }

    private static final class TranscriptViewHolder {
        TextView textTv;
    }

    private static final class PlaybackSession {
        final int token;
        final AudioTrack track;
        volatile boolean stopRequested;
        volatile boolean pauseRequested;
        @Nullable
        Thread thread;

        PlaybackSession(int token, @NonNull AudioTrack track) {
            this.token = token;
            this.track = track;
        }
    }
}
