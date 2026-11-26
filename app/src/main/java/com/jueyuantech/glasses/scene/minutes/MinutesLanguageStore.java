package com.jueyuantech.glasses.scene.minutes;

import android.content.Context;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.jueyuantech.glasses.scene.speech.config.catalog.CapabilityRegistry;
import com.jueyuantech.glasses.scene.speech.config.catalog.LanguageInfo;
import com.jueyuantech.glasses.scene.speech.config.catalog.ProcessorCapability;
import com.jueyuantech.glasses.scene.speech.config.catalog.VendorLanguageOption;
import com.jueyuantech.glasses.util.MmkvUtil;

/**
 * 会议记录的源语言偏好。独立于转写/翻译保存，默认中文简体；
 * 可选语言集合与转写保持一致（复用 azure.audio.transcribe ）。
 */
public final class MinutesLanguageStore {
    private static final String MMKV_KEY_SOURCE_LANGUAGE = "minutes_source_language";
    private static final String CAPABILITY_PROCESSOR_ID = "azure.audio.transcribe";
    public static final String DEFAULT_LANGUAGE_ID = "zh-Hans";

    private MinutesLanguageStore() {
    }

    @NonNull
    public static String getSelectedLanguageId(@NonNull Context context) {
        String saved = MmkvUtil.decodeString(MMKV_KEY_SOURCE_LANGUAGE, DEFAULT_LANGUAGE_ID);
        if (isSupported(context, saved)) {
            return saved;
        }
        return DEFAULT_LANGUAGE_ID;
    }

    public static void setSelectedLanguageId(@NonNull String languageId) {
        if (languageId == null || languageId.isEmpty()) {
            return;
        }
        MmkvUtil.encode(MMKV_KEY_SOURCE_LANGUAGE, languageId);
    }

    @Nullable
    public static String getDisplayTitle(@NonNull Context context, @Nullable String languageId) {
        String langId = languageId == null ? getSelectedLanguageId(context) : languageId;
        LanguageInfo info = CapabilityRegistry.findLanguage(context, langId);
        return info != null ? info.getTitle() : langId;
    }

    private static boolean isSupported(@NonNull Context context, @Nullable String languageId) {
        if (languageId == null || languageId.isEmpty()) {
            return false;
        }
        CapabilityRegistry registry = CapabilityRegistry.getInstance(context.getApplicationContext());
        ProcessorCapability capability = registry.findProcessor(CAPABILITY_PROCESSOR_ID);
        if (capability == null) {
            return false;
        }
        VendorLanguageOption option = capability.findSource(languageId);
        return option != null;
    }

}
