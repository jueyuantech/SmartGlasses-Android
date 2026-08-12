package com.jueyuantech.glasses.scene.speech.session;

import androidx.annotation.NonNull;

public final class SpeechError {
    private final int code;
    private final String message;

    public SpeechError(int code, @NonNull String message) {
        this.code = code;
        this.message = message;
    }

    public int getCode() {
        return code;
    }

    @NonNull
    public String getMessage() {
        return message;
    }
}

