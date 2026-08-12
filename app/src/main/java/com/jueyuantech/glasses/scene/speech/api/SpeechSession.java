package com.jueyuantech.glasses.scene.speech.api;

import androidx.annotation.NonNull;

import com.jueyuantech.glasses.scene.speech.capture.AudioChannelDescriptor;

import java.util.List;

public interface SpeechSession {
    @NonNull
    String getSessionId();

    boolean isRunning();

    @NonNull
    List<AudioChannelDescriptor> getChannels();

    void close();
}


