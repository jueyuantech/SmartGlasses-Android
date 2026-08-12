package com.jueyuantech.glasses.scene.speech.api;

import androidx.annotation.NonNull;

public interface SpeechService {
    @NonNull
    SpeechSession openSession(@NonNull SpeechSessionSpec spec, @NonNull SpeechCallback callback);
}


