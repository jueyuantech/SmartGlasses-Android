package com.jueyuantech.glasses.scene.speech.config.store;

import androidx.annotation.Nullable;

public final class LanguageSelection {
    private String sourceLanguageId;
    private String targetLanguageId;

    public LanguageSelection() {
    }

    public LanguageSelection(@Nullable String sourceLanguageId, @Nullable String targetLanguageId) {
        this.sourceLanguageId = sourceLanguageId;
        this.targetLanguageId = targetLanguageId;
    }

    @Nullable
    public String getSourceLanguageId() {
        return sourceLanguageId;
    }

    @Nullable
    public String getTargetLanguageId() {
        return targetLanguageId;
    }
}


