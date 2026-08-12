package com.jueyuantech.glasses.scene.minutes;

import android.content.Context;
import android.os.SystemClock;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.jueyuantech.glasses.util.LogUtil;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.text.SimpleDateFormat;
import java.util.Arrays;
import java.util.Date;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

final class MinutesRecorder {
    interface Listener {
        void onTranscriptUpdated(long recordId);
    }

    private static final String TAG = "MinutesRecorder";
    private static final long STARTUP_MUTE_DURATION_MS = 500L;

    private final Context appContext;
    private final MinutesRepository repository;
    private final ExecutorService fileIoExecutor = Executors.newSingleThreadExecutor();
    private final SimpleDateFormat titleFormat = new SimpleDateFormat("M月d日", Locale.CHINA);
    private final SimpleDateFormat fileFormat = new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US);
    @Nullable
    private final Listener listener;

    @Nullable
    private Runtime runtime;

    MinutesRecorder(@NonNull Context context,
                    @NonNull MinutesRepository repository,
                    @Nullable Listener listener) {
        this.appContext = context.getApplicationContext();
        this.repository = repository;
        this.listener = listener;
    }

    synchronized long start() throws IOException {
        finish(false);

        long now = System.currentTimeMillis();
        String uuid = UUID.randomUUID().toString();
        File audioFile = buildAudioFile(uuid, now);
        if (audioFile.getParentFile() != null && !audioFile.getParentFile().exists()
                && !audioFile.getParentFile().mkdirs()) {
            throw new IOException("create audio dir failed");
        }

        MinutesRecord record = new MinutesRecord();
        record.setUuid(uuid);
        record.setTitle(titleFormat.format(new Date(now)));
        record.setStartTime(now);
        record.setState(MinutesRecord.STATE_RECORDING);
        record.setTranscribeStatus(MinutesRecord.RESULT_STATUS_IDLE);
        record.setSummaryStatus(MinutesRecord.RESULT_STATUS_IDLE);
        record.setAudioFilePath(audioFile.getAbsolutePath());
        record.setAudioFileName(audioFile.getName());
        record.setCreateDate(now);
        record.setUpdateDate(now);
        long recordId = repository.createRecord(record);
        if (recordId <= 0L) {
            throw new IOException("create minutes record failed");
        }
        runtime = new Runtime(recordId, now, new FileOutputStream(audioFile));
        return recordId;
    }

    void onAudioFrame(@Nullable String channelId, @NonNull byte[] pcm) {
        Runtime target;
        synchronized (this) {
            target = runtime;
            if (target == null || pcm.length == 0 || !target.acceptingFrames) {
                return;
            }
            if (target.acceptedChannelId == null) {
                target.acceptedChannelId = normalizeChannelId(channelId);
            }
            if (!target.acceptedChannelId.equals(normalizeChannelId(channelId))) {
                return;
            }
        }
        byte[] copy = applyStartupMuteIfNeeded(target, Arrays.copyOf(pcm, pcm.length));
        fileIoExecutor.execute(() -> writeFrame(target, copy));
    }

    void onTranscribeResult(@Nullable String text, boolean isFinal) {
        Runtime target;
        synchronized (this) {
            target = runtime;
        }
        if (target == null) {
            return;
        }
        String safeText = sanitizeText(text);
        if (safeText.isEmpty()) {
            return;
        }
        fileIoExecutor.execute(() -> persistTranscript(target, safeText, isFinal));
    }

    synchronized void finish(boolean success) {
        finish(success, null);
    }

    synchronized void finish(boolean success, @Nullable Runnable onComplete) {
        Runtime target = runtime;
        runtime = null;
        if (target == null) {
            if (onComplete != null) {
                onComplete.run();
            }
            return;
        }
        target.acceptingFrames = false;
        long endTime = System.currentTimeMillis();
        fileIoExecutor.execute(() -> {
            flushPendingTranscript(target);
            closeQuietly(target.outputStream);
            repository.updateTranscribe(
                    target.recordId,
                    target.finalizedText.length() > 0
                            ? MinutesRecord.RESULT_STATUS_COMPLETED
                            : MinutesRecord.RESULT_STATUS_IDLE,
                    target.finalizedText.length() == 0 ? null : target.finalizedText.toString()
            );
            repository.markCompleted(
                    target.recordId,
                    target.startTimeMs,
                    endTime,
                    success ? MinutesRecord.STATE_COMPLETED : MinutesRecord.STATE_ERROR
            );
            notifyTranscriptUpdated(target.recordId);
            if (onComplete != null) {
                onComplete.run();
            }
        });
    }

    synchronized void shutdown() {
        finish(false);
        fileIoExecutor.shutdown();
    }

    @NonNull
    private File buildAudioFile(@NonNull String uuid, long now) {
        File baseDir = appContext.getExternalFilesDir(MinutesConstants.AUDIO_DIR_NAME);
        if (baseDir == null) {
            baseDir = new File(appContext.getFilesDir(), MinutesConstants.AUDIO_DIR_NAME);
        }
        return new File(baseDir, "minutes_" + fileFormat.format(new Date(now)) + "_" + uuid + ".pcm");
    }

    @NonNull
    private String normalizeChannelId(@Nullable String channelId) {
        return channelId == null || channelId.trim().isEmpty() ? "ch0" : channelId.trim().toLowerCase(Locale.US);
    }

    @NonNull
    private String sanitizeText(@Nullable String text) {
        if (text == null) {
            return "";
        }
        return text.replace('\r', '\n').trim();
    }

    private void writeFrame(@NonNull Runtime target, @NonNull byte[] pcm) {
        if (!target.acceptingFrames) {
            return;
        }
        try {
            target.outputStream.write(pcm);
        } catch (IOException e) {
            LogUtil.e(TAG + " writeFrame failed: " + e.getMessage());
        }
    }

    @NonNull
    private byte[] applyStartupMuteIfNeeded(@NonNull Runtime target, @NonNull byte[] pcm) {
        if (pcm.length == 0 || STARTUP_MUTE_DURATION_MS <= 0L) {
            return pcm;
        }
        long now = SystemClock.uptimeMillis();
        if (target.audioFirstFrameAtMs < 0L) {
            target.audioFirstFrameAtMs = now;
            LogUtil.i(TAG + " startup mute begins, durationMs=" + STARTUP_MUTE_DURATION_MS);
        }
        if (now - target.audioFirstFrameAtMs >= STARTUP_MUTE_DURATION_MS) {
            return pcm;
        }
        return new byte[pcm.length];
    }

    private void persistTranscript(@NonNull Runtime target, @NonNull String text, boolean isFinal) {
        if (target.activeTranscriptItemId <= 0L) {
            MinutesTranscriptItem item = new MinutesTranscriptItem();
            item.setMinutesId(target.recordId);
            item.setSeq(++target.nextTranscriptSeq);
            item.setText(text);
            item.setFinal(isFinal);
            item.setCreateDate(System.currentTimeMillis());
            item.setUpdateDate(System.currentTimeMillis());
            target.activeTranscriptItemId = repository.createTranscriptItem(item);
        } else {
            repository.updateTranscriptItem(target.activeTranscriptItemId, text, isFinal);
        }

        if (isFinal) {
            appendFinalizedText(target, text);
            target.activeTranscriptItemId = -1L;
            target.currentPartialText = null;
            repository.updateTranscribe(
                    target.recordId,
                    MinutesRecord.RESULT_STATUS_COMPLETED,
                    target.finalizedText.toString()
            );
        } else {
            target.currentPartialText = text;
            repository.updateTranscribe(
                    target.recordId,
                    MinutesRecord.RESULT_STATUS_PROCESSING,
                    buildAggregateText(target)
            );
        }
        notifyTranscriptUpdated(target.recordId);
    }

    private void flushPendingTranscript(@NonNull Runtime target) {
        if (target.currentPartialText == null || target.currentPartialText.isEmpty()) {
            return;
        }
        if (target.activeTranscriptItemId > 0L) {
            repository.updateTranscriptItem(target.activeTranscriptItemId, target.currentPartialText, true);
        }
        appendFinalizedText(target, target.currentPartialText);
        target.activeTranscriptItemId = -1L;
        target.currentPartialText = null;
    }

    private void appendFinalizedText(@NonNull Runtime target, @NonNull String text) {
        if (text.isEmpty()) {
            return;
        }
        if (target.finalizedText.length() > 0) {
            target.finalizedText.append('\n');
        }
        target.finalizedText.append(text);
    }

    @NonNull
    private String buildAggregateText(@NonNull Runtime target) {
        if (target.currentPartialText == null || target.currentPartialText.isEmpty()) {
            return target.finalizedText.toString();
        }
        if (target.finalizedText.length() == 0) {
            return target.currentPartialText;
        }
        return target.finalizedText.toString() + "\n" + target.currentPartialText;
    }

    private void notifyTranscriptUpdated(long recordId) {
        if (listener != null) {
            listener.onTranscriptUpdated(recordId);
        }
    }

    private void closeQuietly(@Nullable FileOutputStream outputStream) {
        if (outputStream == null) {
            return;
        }
        try {
            outputStream.flush();
        } catch (IOException ignored) {
        }
        try {
            outputStream.close();
        } catch (IOException ignored) {
        }
    }

    private static final class Runtime {
        final long recordId;
        final long startTimeMs;
        final FileOutputStream outputStream;
        final StringBuilder finalizedText = new StringBuilder();
        boolean acceptingFrames = true;
        @Nullable
        String acceptedChannelId;
        @Nullable
        String currentPartialText;
        long activeTranscriptItemId = -1L;
        int nextTranscriptSeq;
        long audioFirstFrameAtMs = -1L;

        Runtime(long recordId, long startTimeMs, @NonNull FileOutputStream outputStream) {
            this.recordId = recordId;
            this.startTimeMs = startTimeMs;
            this.outputStream = outputStream;
        }
    }
}
