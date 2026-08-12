package com.jueyuantech.glasses.scene.speech.process.audiototext;

import androidx.annotation.NonNull;

public interface AudioToTextProcessor {
    void start();

    void acceptAudio(@NonNull byte[] pcm);

    void stop();
}


