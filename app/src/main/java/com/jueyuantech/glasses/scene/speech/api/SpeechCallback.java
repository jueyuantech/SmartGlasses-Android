package com.jueyuantech.glasses.scene.speech.api;

import androidx.annotation.NonNull;

import com.jueyuantech.glasses.scene.speech.capture.AudioChannelDescriptor;
import com.jueyuantech.glasses.scene.speech.process.audiototext.AudioToTextResult;
import com.jueyuantech.glasses.scene.speech.process.texttotext.TextToTextResult;
import com.jueyuantech.glasses.scene.speech.session.SpeechError;

import java.util.List;

public interface SpeechCallback {
    void onSessionStarted(@NonNull String sessionId);

    void onCaptureReady(@NonNull String sessionId, @NonNull List<AudioChannelDescriptor> channels);

    void onAudioFrame(@NonNull String sessionId, @NonNull String channelId, @NonNull byte[] pcm);

    void onAudioToTextResult(@NonNull String sessionId, @NonNull AudioToTextResult result);

    void onTextToTextResult(@NonNull String sessionId, @NonNull TextToTextResult result);

    void onError(@NonNull String sessionId, @NonNull SpeechError error);

    void onSessionClosed(@NonNull String sessionId);
}


