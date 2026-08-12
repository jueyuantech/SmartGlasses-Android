package com.jueyuantech.glasses.scene.speech.config.catalog;

import android.content.Context;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.RawRes;

import com.google.gson.Gson;
import com.jueyuantech.glasses.R;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.List;

public final class CapabilityRegistry {
    private static volatile CapabilityRegistry instance;

    private final LanguageCatalog languageCatalog;
    private final ProcessorCapabilityCatalog processorCatalog;

    private CapabilityRegistry(@NonNull Context context) {
        Context appContext = context.getApplicationContext();
        languageCatalog = loadLanguageCatalog(appContext, R.raw.speech_languages);
        processorCatalog = loadProcessorCatalog(appContext, R.raw.speech_processor_capabilities);
    }

    @NonNull
    public static CapabilityRegistry getInstance(@NonNull Context context) {
        if (instance == null) {
            synchronized (CapabilityRegistry.class) {
                if (instance == null) {
                    instance = new CapabilityRegistry(context);
                }
            }
        }
        return instance;
    }

    @NonNull
    public LanguageCatalog getLanguageCatalog() { return languageCatalog; }

    @NonNull
    public ProcessorCapabilityCatalog getProcessorCatalog() { return processorCatalog; }

    @Nullable
    public ProcessorCapability findProcessor(@NonNull String processorId) { return processorCatalog.find(processorId); }

    @NonNull
    private LanguageCatalog loadLanguageCatalog(@NonNull Context context, @RawRes int resId) {
        LanguageFile file = readJson(context, resId, LanguageFile.class);
        List<LanguageInfo> items = file == null || file.languages == null ? Collections.<LanguageInfo>emptyList() : file.languages;
        return new LanguageCatalog(file == null ? 1 : file.version, items);
    }

    @NonNull
    private ProcessorCapabilityCatalog loadProcessorCatalog(@NonNull Context context, @RawRes int resId) {
        ProcessorFile file = readJson(context, resId, ProcessorFile.class);
        List<ProcessorCapability> items = file == null || file.processors == null ? Collections.<ProcessorCapability>emptyList() : file.processors;
        return new ProcessorCapabilityCatalog(file == null ? 1 : file.version, items);
    }

    @Nullable
    private <T> T readJson(@NonNull Context context, @RawRes int resId, @NonNull Class<T> clazz) {
        try (InputStream inputStream = context.getResources().openRawResource(resId);
             InputStreamReader isr = new InputStreamReader(inputStream, StandardCharsets.UTF_8);
             BufferedReader reader = new BufferedReader(isr)) {
            return new Gson().fromJson(reader, clazz);
        } catch (IOException e) {
            return null;
        }
    }

    private static final class LanguageFile {
        int version;
        List<LanguageInfo> languages;
    }

    private static final class ProcessorFile {
        int version;
        List<ProcessorCapability> processors;
    }
}


