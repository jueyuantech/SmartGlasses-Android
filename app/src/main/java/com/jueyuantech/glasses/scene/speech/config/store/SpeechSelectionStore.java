package com.jueyuantech.glasses.scene.speech.config.store;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.google.gson.Gson;
import com.google.gson.reflect.TypeToken;
import com.jueyuantech.glasses.util.MmkvUtil;

import java.lang.reflect.Type;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

public final class SpeechSelectionStore {
    private static final String MMKV_SPEECH_SELECTIONS_KEY = "sceneSpeechSelections";
    private static final Type STORE_TYPE = new TypeToken<LinkedHashMap<String, LanguageSelection>>() { }.getType();

    private final Gson gson = new Gson();

    @NonNull
    public Map<String, LanguageSelection> getAllSelections() {
        String raw = MmkvUtil.decodeString(MMKV_SPEECH_SELECTIONS_KEY, "");
        if (raw == null || raw.isEmpty()) {
            return Collections.emptyMap();
        }
        Map<String, LanguageSelection> map = gson.fromJson(raw, STORE_TYPE);
        return map == null ? Collections.<String, LanguageSelection>emptyMap() : map;
    }

    @Nullable
    public LanguageSelection getSelection(@NonNull String processorId) {
        return getAllSelections().get(processorId);
    }

    public void saveSelection(@NonNull String processorId, @NonNull LanguageSelection selection) {
        Map<String, LanguageSelection> map = new LinkedHashMap<>(getAllSelections());
        map.put(processorId, selection);
        MmkvUtil.encode(MMKV_SPEECH_SELECTIONS_KEY, gson.toJson(map));
    }
}


