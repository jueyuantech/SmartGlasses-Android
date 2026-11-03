package com.jueyuantech.glasses.scene.sttcore;

import android.content.Context;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.jueyuantech.glasses.R;
import com.jueyuantech.glasses.bean.SpeechMessage;
import com.jueyuantech.glasses.bean.SpeechSession;
import com.jueyuantech.glasses.db.DBHelper;
import com.jueyuantech.glasses.scene.speech.process.audiototext.AudioToTextResult;
import com.jueyuantech.glasses.util.AccumulatedDurationTracker;
import com.jueyuantech.glasses.util.LogUtil;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.Arrays;
import java.util.Calendar;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

final class SttSessionRecorder {
    private static final String TAG = "SttSessionRecorder";
    private static final String DIR_NAME = "SttSessions";
    private static final int SESSION_STATE_COMPLETED = 1;
    private static final int SESSION_STATE_ERROR = -1;
    private static final int SUMMARY_MAX_LENGTH = 20;

    private final Context appContext;
    private final DBHelper dbHelper;
    private final ExecutorService fileIoExecutor = Executors.newSingleThreadExecutor();
    private final AccumulatedDurationTracker durationTracker = new AccumulatedDurationTracker();

    private SessionRuntime currentRuntime;

    SttSessionRecorder(@NonNull Context context) {
        appContext = context.getApplicationContext();
        dbHelper = new DBHelper(appContext);
    }

    synchronized void onSessionStarted(@NonNull String func, @NonNull String mode) {
        finishCurrentSessionLocked(false);

        long startTimeMs = System.currentTimeMillis();
        String sessionUuid = UUID.randomUUID().toString();
        SpeechSession speechSession = new SpeechSession();
        speechSession.setUuid(sessionUuid);
        speechSession.setTitle(buildSessionTitle(startTimeMs));
        speechSession.setFuncType(func);
        speechSession.setBizMode(mode);
        speechSession.setAudioSource(SttSceneSpecFactory.getResolvedCaptureSourceLabel());
        speechSession.setSceneMode(SttSceneSpecFactory.getResolvedSceneModeLabel(func, mode));
        speechSession.setStartTime(startTimeMs);
        speechSession.setCreateDate(startTimeMs);
        speechSession.setUpdateDate(startTimeMs);

        long sessionId = dbHelper.createSession(speechSession);
        if (sessionId <= 0L) {
            LogUtil.e(TAG + " createSession failed");
            return;
        }

        File sessionDir = buildSessionDirectory(sessionUuid);
        currentRuntime = new SessionRuntime(
                sessionId,
                startTimeMs,
                sessionDir,
                buildAudioFilePrefix(
                        sessionUuid,
                        func,
                        speechSession.getAudioSource(),
                        speechSession.getSceneMode()
                )
        );
        dbHelper.updateSessionAudioInfo(
                sessionId,
                sessionDir == null ? null : sessionDir.getAbsolutePath(),
                null
        );
        durationTracker.onStarted();
    }

    void onSessionPaused() {
        durationTracker.onPaused();
    }

    void onSessionResumed() {
        durationTracker.onResumed();
    }

    void onAudioFrame(@Nullable String channelId, @NonNull byte[] pcm) {
        SessionRuntime runtime;
        synchronized (this) {
            runtime = currentRuntime;
            if (runtime == null || !runtime.acceptingFrames || pcm.length == 0) {
                return;
            }
        }
        byte[] copy = Arrays.copyOf(pcm, pcm.length);
        final String normalizedChannelId = normalizeChannelId(channelId);
        fileIoExecutor.execute(() -> writeAudioFrame(runtime, normalizedChannelId, copy));
    }

    void onResult(@NonNull AudioToTextResult result) {
        if (!result.isFinal()) {
            return;
        }
        SessionRuntime runtime;
        synchronized (this) {
            runtime = currentRuntime;
        }
        if (runtime == null) {
            return;
        }
        String original = safeText(result.getTranscribedText());
        String translated = safeText(result.getTranslatedText());
        if (original.isEmpty() && translated.isEmpty()) {
            return;
        }

        SpeechMessage message = new SpeechMessage();
        message.setSessionId(runtime.sessionId);
        message.setSpeaker(normalizeChannelId(result.getChannelId()));
        message.setType("stt");
        message.setOriginalText(original);
        message.setTranslatedText(translated);
        dbHelper.addMessage(message);
        updateSessionSummary(runtime, original);
    }

    synchronized void onSessionCompleted() {
        finishCurrentSessionLocked(true);
    }

    synchronized void onSessionError() {
        finishCurrentSessionLocked(false);
    }

    synchronized void shutdown() {
        finishCurrentSessionLocked(true);
        fileIoExecutor.shutdown();
    }

    private synchronized void finishCurrentSessionLocked(boolean success) {
        SessionRuntime runtime = currentRuntime;
        currentRuntime = null;
        if (runtime == null) {
            return;
        }
        runtime.acceptingFrames = false;
        durationTracker.onStopped();
        final long finalDurationMs = durationTracker.getElapsedMs();
        long endTimeMs = System.currentTimeMillis();
        fileIoExecutor.execute(() -> {
            closeOutputs(runtime);
            dbHelper.updateSessionAudioInfo(
                    runtime.sessionId,
                    runtime.sessionDir == null ? null : runtime.sessionDir.getAbsolutePath(),
                    buildAudioSummary(runtime)
            );
            dbHelper.completeSession(
                    runtime.sessionId,
                    runtime.startTimeMs,
                    endTimeMs,
                    finalDurationMs,
                    success ? SESSION_STATE_COMPLETED : SESSION_STATE_ERROR
            );
        });
    }

    private void writeAudioFrame(@NonNull SessionRuntime runtime,
                                 @NonNull String channelId,
                                 @NonNull byte[] pcm) {
        if (!runtime.acceptingFrames) {
            return;
        }
        FileOutputStream outputStream = runtime.outputStreamByChannel.get(channelId);
        if (outputStream == null) {
            File audioFile = buildAudioFile(runtime, channelId);
            if (audioFile == null) {
                return;
            }
            try {
                outputStream = new FileOutputStream(audioFile);
            } catch (IOException e) {
                LogUtil.e(TAG + " create audio file failed: " + e.getMessage());
                return;
            }
            runtime.outputStreamByChannel.put(channelId, outputStream);
            runtime.audioFileByChannel.put(channelId, audioFile);
            dbHelper.updateSessionAudioInfo(
                    runtime.sessionId,
                    runtime.sessionDir == null ? null : runtime.sessionDir.getAbsolutePath(),
                    buildAudioSummary(runtime)
            );
        }
        try {
            outputStream.write(pcm);
        } catch (IOException e) {
            LogUtil.e(TAG + " writeAudioFrame failed: " + e.getMessage());
        }
    }

    @Nullable
    private File buildSessionDirectory(@NonNull String sessionUuid) {
        File baseDir = appContext.getExternalFilesDir(DIR_NAME);
        if (baseDir == null) {
            baseDir = new File(appContext.getFilesDir(), DIR_NAME);
        }
        if (!baseDir.exists() && !baseDir.mkdirs()) {
            LogUtil.e(TAG + " create base dir failed: " + baseDir.getAbsolutePath());
            return null;
        }
        File sessionDir = new File(baseDir, sessionUuid);
        if (!sessionDir.exists() && !sessionDir.mkdirs()) {
            LogUtil.e(TAG + " create session dir failed: " + sessionDir.getAbsolutePath());
            return null;
        }
        return sessionDir;
    }

    @Nullable
    private File buildAudioFile(@NonNull SessionRuntime runtime, @NonNull String channelId) {
        if (runtime.sessionDir == null) {
            return null;
        }
        String fileName = runtime.audioFilePrefix + "_" + channelId + ".pcm";
        return new File(runtime.sessionDir, fileName);
    }

    @Nullable
    private String buildAudioSummary(@NonNull SessionRuntime runtime) {
        if (runtime.audioFileByChannel.isEmpty()) {
            return null;
        }
        if (runtime.audioFileByChannel.size() == 1) {
            return runtime.audioFileByChannel.values().iterator().next().getName();
        }
        File firstFile = runtime.audioFileByChannel.values().iterator().next();
        return firstFile.getName() + " +" + (runtime.audioFileByChannel.size() - 1);
    }

    private void closeOutputs(@NonNull SessionRuntime runtime) {
        for (FileOutputStream outputStream : runtime.outputStreamByChannel.values()) {
            if (outputStream == null) {
                continue;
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
        runtime.outputStreamByChannel.clear();
    }

    @NonNull
    private String normalizeChannelId(@Nullable String channelId) {
        if (channelId == null || channelId.trim().isEmpty()) {
            return SttSceneValues.CHANNEL_MAIN;
        }
        String normalized = channelId.trim().toLowerCase(Locale.US);
        if (SttSceneValues.CHANNEL_CH0.equals(normalized)) {
            return SttSceneValues.CHANNEL_CH0;
        }
        if (SttSceneValues.CHANNEL_CH1.equals(normalized)) {
            return SttSceneValues.CHANNEL_CH1;
        }
        return SttSceneValues.CHANNEL_MAIN;
    }

    @NonNull
    private String safeText(@Nullable String text) {
        return text == null ? "" : text;
    }

    private void updateSessionSummary(@NonNull SessionRuntime runtime, @Nullable String text) {
        String normalized = normalizeSummaryText(text);
        if (normalized.isEmpty()) {
            return;
        }
        String summaryText;
        synchronized (runtime) {
            if (runtime.summaryText.length() >= SUMMARY_MAX_LENGTH) {
                return;
            }
            if (runtime.summaryText.length() > 0) {
                runtime.summaryText.append(' ');
            }
            runtime.summaryText.append(normalized);
            if (runtime.summaryText.length() > SUMMARY_MAX_LENGTH) {
                runtime.summaryText.setLength(SUMMARY_MAX_LENGTH);
            }
            summaryText = runtime.summaryText.toString();
        }
        dbHelper.updateSessionSummary(runtime.sessionId, summaryText);
    }

    @NonNull
    private String normalizeSummaryText(@Nullable String text) {
        if (text == null || text.trim().isEmpty()) {
            return "";
        }
        return text.replace('\n', ' ').trim().replaceAll("\\s+", " ");
    }

    @NonNull
    private String buildSessionTitle(long timeMs) {
        Calendar calendar = Calendar.getInstance();
        calendar.setTimeInMillis(timeMs);
        return appContext.getString(
                R.string.translate_session_title_format,
                calendar.get(Calendar.MONTH) + 1,
                calendar.get(Calendar.DAY_OF_MONTH)
        );
    }

    @NonNull
    private String buildAudioFilePrefix(@NonNull String sessionUuid,
                                        @NonNull String func,
                                        @Nullable String audioSource,
                                        @Nullable String sceneMode) {
        return getUuidPrefix(sessionUuid)
                + "_"
                + func
                + "_"
                + audioSource
                + "_"
                + sceneMode;
    }

    @NonNull
    private String getUuidPrefix(@NonNull String sessionUuid) {
        int hyphenIndex = sessionUuid.indexOf('-');
        if (hyphenIndex > 0) {
            return sessionUuid.substring(0, hyphenIndex).toLowerCase(Locale.US);
        }
        return sessionUuid.toLowerCase(Locale.US);
    }

    private static final class SessionRuntime {
        final long sessionId;
        final long startTimeMs;
        final File sessionDir;
        final String audioFilePrefix;
        final Map<String, FileOutputStream> outputStreamByChannel = new LinkedHashMap<>();
        final Map<String, File> audioFileByChannel = new LinkedHashMap<>();
        final StringBuilder summaryText = new StringBuilder();
        volatile boolean acceptingFrames = true;

        SessionRuntime(long sessionId,
                       long startTimeMs,
                       @Nullable File sessionDir,
                       @NonNull String audioFilePrefix) {
            this.sessionId = sessionId;
            this.startTimeMs = startTimeMs;
            this.sessionDir = sessionDir;
            this.audioFilePrefix = audioFilePrefix;
        }
    }
}
