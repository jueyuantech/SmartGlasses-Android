package com.jueyuantech.glasses.scene.speech.config;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

public final class ProcessorRuntimeConfig {
    private final String processorId;
    private final String sourceLanguageId;
    private final String sourceVendorTag;
    private final String targetLanguageId;
    private final String targetVendorTag;

    public ProcessorRuntimeConfig(@NonNull String processorId, @Nullable String sourceLanguageId, @Nullable String sourceVendorTag,
                                  @Nullable String targetLanguageId, @Nullable String targetVendorTag) {
        this.processorId = processorId;
        this.sourceLanguageId = sourceLanguageId;
        this.sourceVendorTag = sourceVendorTag;
        this.targetLanguageId = targetLanguageId;
        this.targetVendorTag = targetVendorTag;
    }

    @NonNull
    public String getProcessorId() {
        return processorId;
    }

    @Nullable
    public String getSourceLanguageId() {
        return sourceLanguageId;
    }

    @Nullable
    public String getSourceVendorTag() {
        return sourceVendorTag;
    }

    @Nullable
    public String getTargetLanguageId() {
        return targetLanguageId;
    }

    @Nullable
    public String getTargetVendorTag() {
        return targetVendorTag;
    }
}


