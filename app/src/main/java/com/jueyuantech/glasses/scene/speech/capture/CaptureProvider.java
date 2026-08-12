package com.jueyuantech.glasses.scene.speech.capture;

import androidx.annotation.NonNull;

import java.util.List;

public interface CaptureProvider {
    @NonNull
    List<AudioChannelDescriptor> getChannels();

    void start(@NonNull CaptureCallback callback);

    void stop();
}


