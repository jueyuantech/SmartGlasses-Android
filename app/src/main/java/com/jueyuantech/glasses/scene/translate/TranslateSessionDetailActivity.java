package com.jueyuantech.glasses.scene.translate;

import static com.jueyuantech.glasses.common.Constants.STT_FUNC_TRANSLATE;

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
import android.widget.BaseAdapter;
import android.widget.ImageView;
import android.widget.ListView;
import android.widget.ProgressBar;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.jueyuantech.glasses.R;
import com.jueyuantech.glasses.adapter.ChatAdapter;
import com.jueyuantech.glasses.bean.ChatMessageBean;
import com.jueyuantech.glasses.bean.SpeechMessage;
import com.jueyuantech.glasses.bean.SpeechSession;
import com.jueyuantech.glasses.common.TestModeGate;
import com.jueyuantech.glasses.db.DBHelper;
import com.jueyuantech.glasses.scene.sttcore.SttSceneValues;
import com.jueyuantech.glasses.util.ToastUtil;
import com.jueyuantech.glasses.util.Utils;

import java.io.File;
import java.io.FileInputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

public class TranslateSessionDetailActivity extends AppCompatActivity implements View.OnClickListener {
    private static final int SAMPLE_RATE_HZ = 16000;
    private static final int PCM_BYTES_PER_SAMPLE = 2;
    private static final int PLAYBACK_PROGRESS_MAX = 1000;
    private static final long PLAYBACK_PROGRESS_REFRESH_INTERVAL_MS = 100L;

    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final List<ChatMessageBean> messageBeen = new ArrayList<>();
    private final List<AudioFileItem> audioFileItems = new ArrayList<>();

    private DBHelper dbHelper;
    private SpeechSession speechSession;

    private ImageView backIv;
    private TextView titleTv;
    private TextView sessionNameTv;
    private TextView sessionInfoTv;
    private View debugPanel;
    private TextView audioPathTv;
    private RecyclerView chatRcv;
    private ListView audioFilesLv;
    private TextView audioEmptyTv;
    private ProgressBar audioPlayerProgressBar;
    private TextView playbackCurrentTimeTv;
    private TextView playbackTotalDurationTv;
    private ImageView playPauseBtn;

    private ChatAdapter chatAdapter;
    private AudioFileAdapter audioFileAdapter;

    private Thread playbackThread;
    private File selectedAudioFile;
    private long selectedAudioTotalBytes;
    private volatile long playbackOffsetBytes;
    private volatile boolean stopPlaybackRequested;
    private volatile boolean pausePlaybackRequested;
    private volatile boolean playbackPlaying;
    private int playbackSessionToken;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_translate_session_detail);

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            getWindow().addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS);
            getWindow().clearFlags(WindowManager.LayoutParams.FLAG_TRANSLUCENT_STATUS);
            getWindow().setStatusBarColor(getColor(R.color.bg_main_gradient_start));
        }

        speechSession = (SpeechSession) getIntent().getSerializableExtra("speech_session");
        dbHelper = new DBHelper(this);

        backIv = findViewById(R.id.iv_back);
        titleTv = findViewById(R.id.tv_title);
        sessionNameTv = findViewById(R.id.tv_session_name);
        sessionInfoTv = findViewById(R.id.tv_session_info);
        debugPanel = findViewById(R.id.panel_debug);
        audioPathTv = findViewById(R.id.tv_audio_path);
        chatRcv = findViewById(R.id.rv_chat);
        audioFilesLv = findViewById(R.id.lv_audio_files);
        audioEmptyTv = findViewById(R.id.tv_audio_empty);
        audioPlayerProgressBar = findViewById(R.id.pb_audio_player_progress);
        playbackCurrentTimeTv = findViewById(R.id.tv_playback_current_time);
        playbackTotalDurationTv = findViewById(R.id.tv_playback_total_duration);
        playPauseBtn = findViewById(R.id.btn_audio_play_pause);

        backIv.setOnClickListener(this);
        playPauseBtn.setOnClickListener(this);
        titleTv.setText(R.string.title_translate_session_detail);

        chatAdapter = new ChatAdapter(this, messageBeen);
        chatAdapter.setHasStableIds(true);
        chatRcv.setLayoutManager(new LinearLayoutManager(this));
        chatRcv.setAdapter(chatAdapter);

        audioFileAdapter = new AudioFileAdapter();
        audioFilesLv.setAdapter(audioFileAdapter);
        audioFilesLv.setEmptyView(audioEmptyTv);

        bindSessionMeta();
        loadMessages();
        loadAudioFiles();
        updateDebugPanelVisibility();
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
        if (v.getId() == R.id.iv_back) {
            onBackPressed();
        } else if (v.getId() == R.id.btn_audio_play_pause) {
            toggleSelectedAudioPlayback();
        }
    }

    private void bindSessionMeta() {
        if (speechSession == null) {
            sessionNameTv.setText("");
            sessionInfoTv.setText("");
            return;
        }
        sessionNameTv.setText(speechSession.getTitle());
        String timeStr = Utils.getTimeStr(speechSession.getCreateDate());
        String bizModeStr = resolveBizModeTitle(speechSession);
        if (TestModeGate.isEnabled()) {
            sessionInfoTv.setText(getString(
                    R.string.meta_format_translate_testmode,
                    timeStr,
                    bizModeStr,
                    resolveAudioSourceTitle(speechSession.getAudioSource())
            ));
        } else {
            sessionInfoTv.setText(getString(
                    R.string.meta_format_translate_normal,
                    timeStr,
                    bizModeStr
            ));
        }
        audioPathTv.setText(getString(R.string.translate_session_audio_path_format, resolveAudioPath()));
    }

    private void updateDebugPanelVisibility() {
        if (debugPanel != null) {
            debugPanel.setVisibility(TestModeGate.isEnabled() ? View.VISIBLE : View.GONE);
        }
    }

    private void loadMessages() {
        messageBeen.clear();
        if (speechSession == null) {
            chatAdapter.notifyDataSetChanged();
            return;
        }
        List<SpeechMessage> speechMessages = dbHelper.getMessagesBySessionId(speechSession.getId());
        Collections.sort(speechMessages, Comparator.comparingLong(SpeechMessage::getCreateDate));
        for (SpeechMessage speechMessage : speechMessages) {
            if (!shouldDisplayMessage(speechMessage)) {
                continue;
            }
            messageBeen.add(toChatMessage(speechMessage));
        }
        chatAdapter.notifyDataSetChanged();
        if (!messageBeen.isEmpty()) {
            chatRcv.scrollToPosition(messageBeen.size() - 1);
        }
    }

    private void loadAudioFiles() {
        requestStopPlayback(true);
        audioFileItems.clear();
        List<File> files = resolveAudioFiles();
        for (File file : files) {
            audioFileItems.add(new AudioFileItem(file));
        }
        selectedAudioFile = resolveDefaultAudioFile(files);
        selectedAudioTotalBytes = selectedAudioFile == null ? 0L : Math.max(selectedAudioFile.length(), 0L);
        playbackOffsetBytes = 0L;
        audioFileAdapter.notifyDataSetChanged();
        updateAudioPlayerUi();
    }

    @NonNull
    private List<File> resolveAudioFiles() {
        List<File> files = new ArrayList<>();
        if (speechSession == null) {
            return files;
        }

        String audioFilePath = speechSession.getAudioFilePath();
        if (audioFilePath != null && !audioFilePath.isEmpty()) {
            File target = new File(audioFilePath);
            if (target.isDirectory()) {
                File[] children = target.listFiles();
                if (children != null) {
                    for (File child : children) {
                        if (child != null && child.isFile()) {
                            files.add(child);
                        }
                    }
                }
            } else if (target.isFile()) {
                files.add(target);
            }
        }

        if (files.isEmpty()) {
            String audioFileName = speechSession.getAudioFileName();
            if (audioFileName != null && !audioFileName.isEmpty() && !audioFileName.contains(" +")) {
                File legacyFile = new File(getExternalFilesDir("VenusPCM"), audioFileName);
                if (legacyFile.exists() && legacyFile.isFile()) {
                    files.add(legacyFile);
                }
            }
        }

        Collections.sort(files, (left, right) -> Long.compare(right.lastModified(), left.lastModified()));
        return files;
    }

    @Nullable
    private File resolveDefaultAudioFile(@NonNull List<File> files) {
        if (files.isEmpty()) {
            return null;
        }
        for (File file : files) {
            String fileName = file.getName().toLowerCase(Locale.US);
            if (fileName.contains("_" + SttSceneValues.CHANNEL_CH1)
                    || fileName.contains(SttSceneValues.CHANNEL_CH1 + ".")) {
                return file;
            }
        }
        return files.get(0);
    }

    @NonNull
    private ChatMessageBean toChatMessage(@NonNull SpeechMessage speechMessage) {
        if ("sys".equalsIgnoreCase(speechMessage.getType())) {
            ChatMessageBean chatMessageBean = new ChatMessageBean(
                    ChatMessageBean.TYPE_SYSTEM,
                    getString(R.string.translate_session_system_name),
                    "",
                    speechMessage.getOriginalText()
            );
            chatMessageBean.stableId = speechMessage.getId();
            return chatMessageBean;
        }
        ChatMessageBean chatMessageBean = new ChatMessageBean(
                resolveMessageType(speechMessage.getSpeaker()),
                getString(R.string.app_name),
                "",
                buildMessageText(speechMessage)
        );
        chatMessageBean.contentColor = resolveMessageColor(speechMessage.getSpeaker());
        chatMessageBean.stableId = speechMessage.getId();
        return chatMessageBean;
    }

    @NonNull
    private String buildMessageText(@NonNull SpeechMessage speechMessage) {
        String original = speechMessage.getOriginalText() == null ? "" : speechMessage.getOriginalText();
        String translated = speechMessage.getTranslatedText() == null ? "" : speechMessage.getTranslatedText();
        if (translated.isEmpty()) {
            return original;
        }
        if (original.isEmpty()) {
            return translated;
        }
        return original + "\n" + translated;
    }

    private int resolveMessageType(String speaker) {
        return isWearerChannel(speaker)
                ? ChatMessageBean.TYPE_SEND
                : ChatMessageBean.TYPE_RECEIVED;
    }

    private int resolveMessageColor(String speaker) {
        if (!usesDualChannelLayout()) {
            return 0;
        }
        if (SttSceneValues.CHANNEL_CH0.equalsIgnoreCase(speaker)) {
            return R.color.venus_green;
        }
        if (SttSceneValues.CHANNEL_CH1.equalsIgnoreCase(speaker)) {
            return R.color.blue_sky;
        }
        return 0;
    }

    private boolean shouldDisplayMessage(@NonNull SpeechMessage speechMessage) {
        return !isWearerChannel(speechMessage.getSpeaker()) || shouldShowWearerChannel();
    }

    private boolean shouldShowWearerChannel() {
        if (!usesDualChannelLayout()) {
            return true;
        }
        String mode = speechSession.getBizMode();
        return SttSceneValues.MODE_DUAL.equalsIgnoreCase(mode)
                || SttSceneValues.LEGACY_MODE_MUTUAL.equalsIgnoreCase(mode);
    }

    private boolean isWearerChannel(String speaker) {
        return usesDualChannelLayout()
                && SttSceneValues.CHANNEL_CH0.equalsIgnoreCase(speaker);
    }

    private boolean usesDualChannelLayout() {
        if (speechSession == null) {
            return false;
        }
        if (!SttSceneValues.AUDIO_SOURCE_TWIN.equalsIgnoreCase(speechSession.getAudioSource())) {
            return false;
        }
        String sceneMode = speechSession.getSceneMode();
        return SttSceneValues.SCENE_MODE_DIR.equalsIgnoreCase(sceneMode)
                || SttSceneValues.SCENE_MODE_OMNI.equalsIgnoreCase(sceneMode);
    }

    @NonNull
    private String resolveBizModeTitle(@NonNull SpeechSession session) {
        String bizMode = session.getBizMode();
        if (SttSceneValues.MODE_DUAL.equalsIgnoreCase(bizMode)
                || SttSceneValues.LEGACY_MODE_MUTUAL.equalsIgnoreCase(bizMode)) {
            return getString(R.string.func_mutual);
        }
        if (SttSceneValues.MODE_SINGLE.equalsIgnoreCase(bizMode)
                || SttSceneValues.LEGACY_MODE_TRANSLATE.equalsIgnoreCase(bizMode)
                || STT_FUNC_TRANSLATE.equals(session.getFuncType())) {
            return getString(R.string.func_trans);
        }
        return getString(R.string.func_stt);
    }

    @NonNull
    private String resolveAudioSourceTitle(String audioSource) {
        if (SttSceneValues.AUDIO_SOURCE_PHONE.equalsIgnoreCase(audioSource)) {
            return getString(R.string.translate_session_audio_source_phone);
        }
        if (SttSceneValues.AUDIO_SOURCE_TWIN.equalsIgnoreCase(audioSource)) {
            return getString(R.string.translate_session_audio_source_twin);
        }
        return getString(R.string.translate_session_audio_source_glasses);
    }

    @NonNull
    private String resolveAudioPath() {
        if (speechSession == null) {
            return getString(R.string.translate_session_audio_path_unavailable);
        }
        String audioFilePath = speechSession.getAudioFilePath();
        if (audioFilePath != null && !audioFilePath.isEmpty()) {
            return audioFilePath;
        }
        String audioFileName = speechSession.getAudioFileName();
        if (audioFileName != null && !audioFileName.isEmpty() && !audioFileName.contains(" +")) {
            File legacyDir = getExternalFilesDir("VenusPCM");
            if (legacyDir != null) {
                return new File(legacyDir, audioFileName).getAbsolutePath();
            }
        }
        return getString(R.string.translate_session_audio_path_unavailable);
    }

    private void toggleSelectedAudioPlayback() {
        if (selectedAudioFile == null) {
            return;
        }
        if (!selectedAudioFile.exists()) {
            ToastUtil.toast(this, R.string.remote_audio_toast_file_missing);
            loadAudioFiles();
            return;
        }
        if (playbackPlaying) {
            pausePlayback();
            return;
        }
        if (playbackThread != null) {
            return;
        }
        if (playbackOffsetBytes >= selectedAudioTotalBytes) {
            playbackOffsetBytes = 0L;
        }
        startPlayback(selectedAudioFile, playbackOffsetBytes);
    }

    private void pausePlayback() {
        if (!playbackPlaying) {
            return;
        }
        pausePlaybackRequested = true;
        playbackPlaying = false;
        updateAudioPlayerUi();
        audioFileAdapter.notifyDataSetChanged();
    }

    private void requestStopPlayback(boolean resetProgress) {
        stopPlaybackRequested = true;
        pausePlaybackRequested = false;
        playbackPlaying = false;
        playbackSessionToken++;
        playbackThread = null;
        if (resetProgress) {
            playbackOffsetBytes = 0L;
        }
        updateAudioPlayerUi();
        audioFileAdapter.notifyDataSetChanged();
    }

    private void startPlayback(@NonNull File file, long startBytes) {
        long totalBytes = Math.max(file.length(), 0L);
        if (totalBytes <= 0L) {
            playbackPlaying = false;
            playbackOffsetBytes = 0L;
            selectedAudioTotalBytes = 0L;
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

        selectedAudioFile = file;
        selectedAudioTotalBytes = totalBytes;
        playbackOffsetBytes = safeStartBytes;
        playbackPlaying = true;
        pausePlaybackRequested = false;
        stopPlaybackRequested = false;
        updateAudioPlayerUi();
        audioFileAdapter.notifyDataSetChanged();

        playbackThread = new Thread(() -> {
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
                while (!stopPlaybackRequested
                        && !pausePlaybackRequested
                        && (len = inputStream.read(buffer)) != -1) {
                    int writeOffset = 0;
                    while (writeOffset < len) {
                        if (stopPlaybackRequested || pausePlaybackRequested) {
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
                paused = pausePlaybackRequested && !stopPlaybackRequested;
                completed = !paused && !stopPlaybackRequested && playedBytes >= totalBytes;
            } catch (Exception e) {
                if (!pausePlaybackRequested && !stopPlaybackRequested) {
                    mainHandler.post(() -> ToastUtil.toast(
                            TranslateSessionDetailActivity.this,
                            R.string.remote_audio_toast_playback_failed
                    ));
                }
            } finally {
                releaseAudioTrack(track);
                final boolean finalPaused = paused;
                final boolean finalCompleted = completed;
                final long finalPlayedBytes = clampPlaybackOffset(playedBytes, totalBytes);
                mainHandler.post(() -> {
                    if (sessionToken != playbackSessionToken) {
                        return;
                    }
                    playbackThread = null;
                    playbackPlaying = false;
                    pausePlaybackRequested = false;
                    stopPlaybackRequested = false;
                    playbackOffsetBytes = finalPlayedBytes;
                    if (finalCompleted && playbackOffsetBytes > selectedAudioTotalBytes) {
                        playbackOffsetBytes = selectedAudioTotalBytes;
                    }
                    updateAudioPlayerUi();
                    audioFileAdapter.notifyDataSetChanged();
                });
            }
        }, "translate-session-audio");
        playbackThread.start();
    }

    private void dispatchPlaybackProgress(int sessionToken, long playedBytes, long totalBytes) {
        mainHandler.post(() -> {
            if (sessionToken != playbackSessionToken) {
                return;
            }
            playbackOffsetBytes = clampPlaybackOffset(playedBytes, totalBytes);
            updateAudioPlayerUi();
            audioFileAdapter.notifyDataSetChanged();
        });
    }

    private void updateAudioPlayerUi() {
        long clampedPlayedBytes = clampPlaybackOffset(playbackOffsetBytes, selectedAudioTotalBytes);
        int progress = selectedAudioTotalBytes <= 0L
                ? 0
                : (int) Math.min(
                PLAYBACK_PROGRESS_MAX,
                (clampedPlayedBytes * PLAYBACK_PROGRESS_MAX) / Math.max(selectedAudioTotalBytes, 1L)
        );
        audioPlayerProgressBar.setProgress(progress);
        playbackCurrentTimeTv.setText(formatDuration(clampedPlayedBytes));
        playbackTotalDurationTv.setText(formatDuration(selectedAudioTotalBytes));
        boolean enabled = selectedAudioFile != null && selectedAudioFile.exists() && selectedAudioTotalBytes > 0L;
        playPauseBtn.setEnabled(enabled);
        playPauseBtn.setAlpha(enabled ? 1f : 0.4f);
        playPauseBtn.setImageResource(playbackPlaying ? R.drawable.baseline_pause_36 : R.drawable.baseline_play_arrow_36);
        playPauseBtn.setContentDescription(getString(
                playbackPlaying ? R.string.translate_session_audio_pause : R.string.translate_session_audio_play
        ));
    }

    private long alignPlaybackOffset(long bytes) {
        if (bytes <= 0L) {
            return 0L;
        }
        return bytes - (bytes % PCM_BYTES_PER_SAMPLE);
    }

    private long clampPlaybackOffset(long bytes, long totalBytes) {
        if (bytes <= 0L) {
            return 0L;
        }
        if (totalBytes <= 0L) {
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

    @NonNull
    private String formatAudioFileInfo(@NonNull File file) {
        double seconds = file.length() / (double) (SAMPLE_RATE_HZ * PCM_BYTES_PER_SAMPLE);
        return getString(
                R.string.translate_session_audio_file_info_format,
                Utils.formatFileSize(file.length()),
                String.format(Locale.US, "%.1f", seconds),
                Utils.getTimeStr(file.lastModified())
        );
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

    private static final class AudioFileItem {
        final File file;

        AudioFileItem(@NonNull File file) {
            this.file = file;
        }
    }

    private final class AudioFileAdapter extends BaseAdapter {
        @Override
        public int getCount() {
            return audioFileItems.size();
        }

        @Override
        public Object getItem(int position) {
            return audioFileItems.get(position);
        }

        @Override
        public long getItemId(int position) {
            return position;
        }

        @Override
        public View getView(int position, View convertView, ViewGroup parent) {
            AudioViewHolder holder;
            if (convertView == null) {
                convertView = LayoutInflater.from(TranslateSessionDetailActivity.this)
                        .inflate(R.layout.item_remote_audio_file, parent, false);
                holder = new AudioViewHolder();
                holder.progressBar = convertView.findViewById(R.id.pb_playback_progress);
                holder.titleTv = convertView.findViewById(R.id.tv_file_name);
                holder.infoTv = convertView.findViewById(R.id.tv_file_info);
                convertView.setTag(holder);
            } else {
                holder = (AudioViewHolder) convertView.getTag();
            }

            AudioFileItem item = audioFileItems.get(position);
            boolean selected = selectedAudioFile != null
                    && item.file.getAbsolutePath().equals(selectedAudioFile.getAbsolutePath());
            holder.titleTv.setText(item.file.getName());
            holder.infoTv.setText(formatAudioFileInfo(item.file));
            holder.progressBar.setVisibility(selected ? View.VISIBLE : View.GONE);
            holder.progressBar.setProgress(selected
                    ? (int) Math.min(
                    PLAYBACK_PROGRESS_MAX,
                    (clampPlaybackOffset(playbackOffsetBytes, selectedAudioTotalBytes) * PLAYBACK_PROGRESS_MAX)
                            / Math.max(selectedAudioTotalBytes, 1L)
            ) : 0);
            return convertView;
        }
    }

    private static final class AudioViewHolder {
        ProgressBar progressBar;
        TextView titleTv;
        TextView infoTv;
    }
}
