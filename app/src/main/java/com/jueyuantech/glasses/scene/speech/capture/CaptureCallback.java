package com.jueyuantech.glasses.scene.speech.capture;

import androidx.annotation.NonNull;

import com.jueyuantech.glasses.scene.speech.session.SpeechError;

import java.util.List;

public interface CaptureCallback {
    void onCaptureStarted(@NonNull List<AudioChannelDescriptor> channels);

    void onAudioFrame(@NonNull String channelId, @NonNull byte[] pcm);

    void onCaptureError(@NonNull SpeechError error);
}


