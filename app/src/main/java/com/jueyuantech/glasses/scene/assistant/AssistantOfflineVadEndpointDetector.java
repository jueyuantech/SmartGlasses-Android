package com.jueyuantech.glasses.scene.assistant;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.jueyuantech.glasses.util.LogUtil;
import com.konovalov.vad.webrtc.Vad;
import com.konovalov.vad.webrtc.VadWebRTC;
import com.konovalov.vad.webrtc.config.FrameSize;
import com.konovalov.vad.webrtc.config.Mode;
import com.konovalov.vad.webrtc.config.SampleRate;

import java.util.Arrays;

final class AssistantOfflineVadEndpointDetector {
    private static final String LOG_PREFIX = "assistant vad: ";
    private static final int FRAME_SAMPLES = 320;
    private static final int FRAME_BYTES = FRAME_SAMPLES * 2;
    private static final int FRAME_DURATION_MS = 20;
    private static final int ENDPOINT_SILENCE_MS = 2000;

    interface Listener {
        void onSpeechStarted();

        void onSpeechEnded();
    }

    @Nullable
    private VadWebRTC vad;
    @Nullable
    private Listener listener;
    private boolean started = false;
    private boolean speechDetected = false;
    private boolean speechEnded = false;
    private int trailingSilenceMs = 0;
    private byte[] pendingBytes = new byte[0];

    boolean start(@NonNull Listener listener) {
        return start(listener, false);
    }

    boolean start(@NonNull Listener listener, boolean assumeSpeechDetected) {
        stop();
        try {
            vad = Vad.builder()
                    .setSampleRate(SampleRate.SAMPLE_RATE_16K)
                    .setFrameSize(FrameSize.FRAME_SIZE_320)
                    .setMode(Mode.VERY_AGGRESSIVE)
                    .setSpeechDurationMs(50)
                    .setSilenceDurationMs(100)
                    .build();
            this.listener = listener;
            started = true;
            speechDetected = assumeSpeechDetected;
            speechEnded = false;
            trailingSilenceMs = 0;
            pendingBytes = new byte[0];
            return true;
        } catch (Throwable t) {
            LogUtil.e(LOG_PREFIX + "start failed: " + t.getMessage());
            stop();
            return false;
        }
    }

    void stop() {
        started = false;
        speechDetected = false;
        speechEnded = false;
        trailingSilenceMs = 0;
        pendingBytes = new byte[0];
        listener = null;
        VadWebRTC activeVad = vad;
        vad = null;
        if (activeVad != null) {
            try {
                activeVad.close();
            } catch (Throwable ignored) {
            }
        }
    }

    boolean isStarted() {
        return started;
    }

    void acceptAudio(@NonNull byte[] pcm, int len) {
        if (!started || speechEnded || len <= 0) {
            return;
        }
        VadWebRTC activeVad = vad;
        if (activeVad == null) {
            return;
        }
        int safeLen = Math.min(len, pcm.length);
        if (safeLen <= 0) {
            return;
        }
        byte[] merged = new byte[pendingBytes.length + safeLen];
        System.arraycopy(pendingBytes, 0, merged, 0, pendingBytes.length);
        System.arraycopy(pcm, 0, merged, pendingBytes.length, safeLen);

        int offset = 0;
        while (offset + FRAME_BYTES <= merged.length && started && !speechEnded) {
            byte[] frame = Arrays.copyOfRange(merged, offset, offset + FRAME_BYTES);
            offset += FRAME_BYTES;
            boolean isSpeech;
            try {
                isSpeech = activeVad.isSpeech(frame);
            } catch (Throwable t) {
                LogUtil.e(LOG_PREFIX + "isSpeech failed: " + t.getMessage());
                stop();
                return;
            }
            if (isSpeech) {
                trailingSilenceMs = 0;
                if (!speechDetected) {
                    speechDetected = true;
                    Listener currentListener = listener;
                    if (currentListener != null) {
                        currentListener.onSpeechStarted();
                    }
                }
            } else if (speechDetected) {
                trailingSilenceMs += FRAME_DURATION_MS;
                if (trailingSilenceMs >= ENDPOINT_SILENCE_MS) {
                    speechEnded = true;
                    started = false;
                    Listener currentListener = listener;
                    if (currentListener != null) {
                        currentListener.onSpeechEnded();
                    }
                    break;
                }
            }
        }
        pendingBytes = offset >= merged.length
                ? new byte[0]
                : Arrays.copyOfRange(merged, offset, merged.length);
    }
}
