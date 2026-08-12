package com.jueyuantech.glasses.scene.speech.config;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.jueyuantech.glasses.scene.speech.config.catalog.ProcessorCapability;
import com.jueyuantech.glasses.scene.speech.config.catalog.VendorLanguageOption;

public final class DefaultLanguagePolicy {
    private static final String DEFAULT_SOURCE_LANGUAGE = "zh-Hans";
    private static final String DEFAULT_TARGET_LANGUAGE = "en";

    @Nullable
    public String resolveDefaultSourceLanguage(@NonNull ProcessorCapability capability) {
        if (capability.findSource(DEFAULT_SOURCE_LANGUAGE) != null) {
            return DEFAULT_SOURCE_LANGUAGE;
        }
        if (capability.getDefaultSourceLanguage() != null) {
            return capability.getDefaultSourceLanguage();
        }
        return capability.getSourceLanguages().isEmpty() ? null : capability.getSourceLanguages().get(0).getLangId();
    }

    @Nullable
    public String resolveDefaultTargetLanguage(@NonNull ProcessorCapability capability, @Nullable String sourceLanguageId) {
        if (sourceLanguageId == null) {
            return capability.getDefaultTargetLanguage();
        }
        VendorLanguageOption source = capability.findSource(sourceLanguageId);
        if (source == null || source.getTargets().isEmpty()) {
            return capability.getDefaultTargetLanguage();
        }
        if (source.findTarget(DEFAULT_TARGET_LANGUAGE) != null) {
            return DEFAULT_TARGET_LANGUAGE;
        }
        if (capability.getDefaultTargetLanguage() != null && source.findTarget(capability.getDefaultTargetLanguage()) != null) {
            return capability.getDefaultTargetLanguage();
        }
        return source.getTargets().get(0).getLangId();
    }
}


