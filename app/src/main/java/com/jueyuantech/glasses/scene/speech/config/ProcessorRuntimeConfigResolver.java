package com.jueyuantech.glasses.scene.speech.config;

import android.text.TextUtils;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.jueyuantech.glasses.scene.speech.config.catalog.CapabilityRegistry;
import com.jueyuantech.glasses.scene.speech.config.catalog.ProcessorCapability;
import com.jueyuantech.glasses.scene.speech.config.catalog.VendorLanguageOption;
import com.jueyuantech.glasses.scene.speech.config.store.LanguageSelection;
import com.jueyuantech.glasses.scene.speech.config.store.SpeechSelectionStore;

public final class ProcessorRuntimeConfigResolver {
    private final CapabilityRegistry capabilityRegistry;
    private final DefaultLanguagePolicy defaultPolicy;

    public ProcessorRuntimeConfigResolver(@NonNull CapabilityRegistry capabilityRegistry,
                                          @NonNull DefaultLanguagePolicy defaultPolicy) {
        this.capabilityRegistry = capabilityRegistry;
        this.defaultPolicy = defaultPolicy;
    }

    @NonNull
    public ProcessorRuntimeConfig resolve(@NonNull String processorId) {
        ProcessorCapability capability = capabilityRegistry.findProcessor(processorId);
        if (capability == null) {
            return new ProcessorRuntimeConfig(processorId, null, null, null, null);
        }
        LanguageSelection selection = SpeechSelectionStore.getSelection(processorId);
        String sourceLanguageId = normalizeSourceLanguage(capability, selection == null ? null : selection.getSourceLanguageId());
        VendorLanguageOption sourceOption = sourceLanguageId == null ? null : capability.findSource(sourceLanguageId);
        String targetLanguageId = normalizeTargetLanguage(capability, sourceOption, selection == null ? null : selection.getTargetLanguageId());
        VendorLanguageOption targetOption = sourceOption == null || targetLanguageId == null ? null : sourceOption.findTarget(targetLanguageId);
        return new ProcessorRuntimeConfig(processorId, sourceLanguageId,
                sourceOption == null ? null : sourceOption.getVendorTag(),
                targetLanguageId,
                targetOption == null ? null : targetOption.getVendorTag());
    }

    @NonNull
    public ProcessorRuntimeConfig resolve(@NonNull String processorId,
                                          @Nullable String sourceLanguageIdOverride,
                                          @Nullable String targetLanguageIdOverride) {
        if (TextUtils.isEmpty(sourceLanguageIdOverride)) {
            return resolve(processorId);
        }
        ProcessorCapability capability = capabilityRegistry.findProcessor(processorId);
        if (capability == null) {
            return new ProcessorRuntimeConfig(
                    processorId,
                    sourceLanguageIdOverride,
                    buildVendorTag(processorId, sourceLanguageIdOverride, true),
                    targetLanguageIdOverride,
                    buildVendorTag(processorId, targetLanguageIdOverride, false)
            );
        }
        String sourceLanguageId = sourceLanguageIdOverride;
        String targetLanguageId = targetLanguageIdOverride;
        VendorLanguageOption sourceOption = capability.findSource(sourceLanguageId);
        VendorLanguageOption targetOption = sourceOption == null || targetLanguageId == null
                ? null
                : sourceOption.findTarget(targetLanguageId);
        String sourceVendorTag = sourceOption == null
                ? buildVendorTag(processorId, sourceLanguageId, true)
                : sourceOption.getVendorTag();
        String targetVendorTag = targetLanguageId == null
                ? null
                : (targetOption == null
                ? buildVendorTag(processorId, targetLanguageId, false)
                : targetOption.getVendorTag());
        return new ProcessorRuntimeConfig(
                processorId,
                sourceLanguageId,
                sourceVendorTag,
                targetLanguageId,
                targetVendorTag
        );
    }

    @Nullable
    private String normalizeSourceLanguage(@NonNull ProcessorCapability capability, @Nullable String selectedSourceLanguage) {
        if (selectedSourceLanguage != null && capability.findSource(selectedSourceLanguage) != null) {
            return selectedSourceLanguage;
        }
        String fallback = Bcp47LanguageFallback.resolveSourceLanguageId(capability, selectedSourceLanguage);
        if (fallback != null) {
            return fallback;
        }
        return defaultPolicy.resolveDefaultSourceLanguage(capability);
    }

    @Nullable
    private String normalizeTargetLanguage(@NonNull ProcessorCapability capability,
                                           @Nullable VendorLanguageOption sourceOption,
                                           @Nullable String selectedTargetLanguage) {
        if (sourceOption == null || sourceOption.getTargets().isEmpty()) {
            return null;
        }
        if (selectedTargetLanguage != null && sourceOption.findTarget(selectedTargetLanguage) != null) {
            return selectedTargetLanguage;
        }
        if (selectedTargetLanguage != null) {
            String fallback = Bcp47LanguageFallback.resolveTargetLanguageId(sourceOption, selectedTargetLanguage);
            if (fallback != null) {
                return fallback;
            }
        }
        return defaultPolicy.resolveDefaultTargetLanguage(capability, sourceOption.getLangId());
    }

    @Nullable
    private String buildVendorTag(@NonNull String processorId,
                                  @Nullable String languageId,
                                  boolean sourceLanguage) {
        if (languageId == null) {
            return null;
        }
        if ("azure.audio.translate".equals(processorId)) {
            return languageId;
        }
        if ("azure.audio.transcribe".equals(processorId)) {
            if ("zh-Hans".equalsIgnoreCase(languageId)) {
                return "zh-CN";
            }
            if ("zh-Hant".equalsIgnoreCase(languageId)) {
                return "zh-TW";
            }
            if ("en".equalsIgnoreCase(languageId)) {
                return "en-US";
            }
            if ("ja".equalsIgnoreCase(languageId)) {
                return "ja-JP";
            }
            if ("ko".equalsIgnoreCase(languageId)) {
                return "ko-KR";
            }
            if ("ar".equalsIgnoreCase(languageId)) {
                return "ar-SA";
            }
            return languageId;
        }
        return sourceLanguage ? languageId : languageId;
    }
}


