package com.jueyuantech.glasses.scene.speech.config.catalog;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.Collections;
import java.util.List;

public final class ProcessorCapability {
    private String id;
    private String category;
    private String task;
    private String defaultSourceLanguage;
    private String defaultTargetLanguage;
    private List<VendorLanguageOption> sourceLanguages;

    @NonNull
    public String getId() { return id; }

    @NonNull
    public String getCategory() { return category; }

    @NonNull
    public String getTask() { return task; }

    @Nullable
    public String getDefaultSourceLanguage() { return defaultSourceLanguage; }

    @Nullable
    public String getDefaultTargetLanguage() { return defaultTargetLanguage; }

    @NonNull
    public List<VendorLanguageOption> getSourceLanguages() {
        return sourceLanguages == null ? Collections.<VendorLanguageOption>emptyList() : Collections.unmodifiableList(sourceLanguages);
    }

    @Nullable
    public VendorLanguageOption findSource(@NonNull String langId) {
        for (VendorLanguageOption option : getSourceLanguages()) {
            if (langId.equals(option.getLangId())) {
                return option;
            }
        }
        return null;
    }
}


