package com.jueyuantech.glasses.scene.speech.config.catalog;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public final class LanguageCatalog {
    private final int version;
    private final Map<String, LanguageInfo> languages;

    public LanguageCatalog(int version, @NonNull List<LanguageInfo> entries) {
        this.version = version;
        Map<String, LanguageInfo> map = new LinkedHashMap<>();
        for (LanguageInfo entry : entries) {
            map.put(entry.getId(), entry);
        }
        this.languages = Collections.unmodifiableMap(map);
    }

    public int getVersion() { return version; }

    @Nullable
    public LanguageInfo find(@NonNull String languageId) { return languages.get(languageId); }

    @NonNull
    public Map<String, LanguageInfo> getLanguages() { return languages; }
}


