package com.jueyuantech.glasses.scene.speech.capture;

import androidx.annotation.NonNull;

public abstract class CaptureSpec {
    private final CaptureSourceType sourceType;

    protected CaptureSpec(@NonNull CaptureSourceType sourceType) {
        this.sourceType = sourceType;
    }

    @NonNull
    public CaptureSourceType getSourceType() {
        return sourceType;
    }
}


