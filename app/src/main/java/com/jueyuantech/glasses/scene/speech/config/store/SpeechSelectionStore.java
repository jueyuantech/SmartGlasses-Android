package com.jueyuantech.glasses.scene.speech.config.store;

import android.content.Context;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.google.gson.Gson;
import com.google.gson.reflect.TypeToken;
import com.jueyuantech.glasses.scene.speech.config.catalog.CapabilityRegistry;
import com.jueyuantech.glasses.scene.speech.config.catalog.ProcessorCapability;
import com.jueyuantech.glasses.scene.sttcore.SttSceneValues;
import com.jueyuantech.glasses.util.MmkvUtil;

import java.lang.reflect.Type;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

public final class SpeechSelectionStore {
    private static final String MMKV_SPEECH_SELECTIONS_KEY = "sceneSpeechSelections";
    private static final Type STORE_TYPE = new TypeToken<LinkedHashMap<String, LanguageSelection>>() { }.getType();

    private static final String KEY_PROCESSOR_TRANSCRIBE = "sceneSpeechProcTranscribe";
    private static final String KEY_PROCESSOR_TRANSLATE = "sceneSpeechProcTranslate";
    private static final String KEY_PROCESSOR_MINUTES = "sceneSpeechProcMinutes";

    private static final String DEFAULT_PROCESSOR_TRANSCRIBE = "azure.audio.transcribe";
    private static final String DEFAULT_PROCESSOR_TRANSLATE = "azure.audio.translate";
    // 会议记录复用转写处理器的语言目录（列表一致），语言偏好由 MinutesLanguageStore 独立保存。
    private static final String DEFAULT_PROCESSOR_MINUTES = "azure.audio.transcribe";

    private static final Gson sGson = new Gson();

    private SpeechSelectionStore() {}

    @NonNull
    public static Map<String, LanguageSelection> getAllSelections() {
        String raw = MmkvUtil.decodeString(MMKV_SPEECH_SELECTIONS_KEY, "");
        if (raw == null || raw.isEmpty()) {
            return Collections.emptyMap();
        }
        Map<String, LanguageSelection> map = sGson.fromJson(raw, STORE_TYPE);
        return map == null ? Collections.<String, LanguageSelection>emptyMap() : map;
    }

    @Nullable
    public static LanguageSelection getSelection(@NonNull String processorId) {
        return getAllSelections().get(processorId);
    }

    public static void saveSelection(@NonNull String processorId, @NonNull LanguageSelection selection) {
        Map<String, LanguageSelection> map = new LinkedHashMap<>(getAllSelections());
        map.put(processorId, selection);
        MmkvUtil.encode(MMKV_SPEECH_SELECTIONS_KEY, sGson.toJson(map));
    }

    @NonNull
    public static String getCurrentProcessorId(@NonNull String ownerId) {
        if (SttSceneValues.OWNER_TRANSCRIBE.equals(ownerId)) {
            return MmkvUtil.decodeString(KEY_PROCESSOR_TRANSCRIBE, DEFAULT_PROCESSOR_TRANSCRIBE);
        } else if (SttSceneValues.OWNER_TRANSLATE.equals(ownerId)) {
            return MmkvUtil.decodeString(KEY_PROCESSOR_TRANSLATE, DEFAULT_PROCESSOR_TRANSLATE);
        } else if (SttSceneValues.OWNER_MINUTES.equals(ownerId)) {
            return MmkvUtil.decodeString(KEY_PROCESSOR_MINUTES, DEFAULT_PROCESSOR_MINUTES);
        }
        return "";
    }

    public static void setCurrentProcessorId(@NonNull String ownerId, @NonNull String processorId) {
        if (SttSceneValues.OWNER_TRANSCRIBE.equals(ownerId)) {
            MmkvUtil.encode(KEY_PROCESSOR_TRANSCRIBE, processorId);
        } else if (SttSceneValues.OWNER_TRANSLATE.equals(ownerId)) {
            MmkvUtil.encode(KEY_PROCESSOR_TRANSLATE, processorId);
        } else if (SttSceneValues.OWNER_MINUTES.equals(ownerId)) {
            MmkvUtil.encode(KEY_PROCESSOR_MINUTES, processorId);
        }
    }

    public static void ensureProcessorInitialized(@NonNull Context context, @NonNull String ownerId) {
        String defaultId = SttSceneValues.OWNER_TRANSLATE.equals(ownerId)
                ? DEFAULT_PROCESSOR_TRANSLATE
                : DEFAULT_PROCESSOR_TRANSCRIBE;
        String currentId = getCurrentProcessorId(ownerId);
        CapabilityRegistry registry = CapabilityRegistry.getInstance(context.getApplicationContext());
        ProcessorCapability capability = null;
        if (currentId != null && !currentId.isEmpty()) {
            capability = registry.findProcessor(currentId);
        }
        if (capability == null) {
            setCurrentProcessorId(ownerId, defaultId);
        }
    }
}
