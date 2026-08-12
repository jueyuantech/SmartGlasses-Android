package com.jueyuantech.glasses.scene.speech.process.audiototext;

import androidx.annotation.NonNull;

import com.jueyuantech.glasses.scene.speech.session.SpeechError;

public interface AudioToTextProcessorCallback {
    void onProcessorReady(@NonNull String nodeId);

    void onResult(@NonNull AudioToTextResult result);

    void onError(@NonNull String nodeId, @NonNull SpeechError error);
}


