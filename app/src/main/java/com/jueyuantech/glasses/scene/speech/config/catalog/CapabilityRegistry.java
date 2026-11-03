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
import java.util.ArrayList;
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

    @Nullable
    public static LanguageInfo findLanguage(@NonNull Context context, @NonNull String langId) {
        return getInstance(context).getLanguageCatalog().find(langId);
    }

    @Nullable
    public static ProcessorCapability findProcessor(@NonNull Context context, @NonNull String processorId) {
        return getInstance(context).findProcessor(processorId);
    }

    @NonNull
    public static List<ProcessorCapability> listProcessorsByTask(@NonNull Context context, @NonNull String task) {
        return getInstance(context).listProcessorsByTask(task);
    }

    @NonNull
    public List<ProcessorCapability> listAllProcessors() {
        return new ArrayList<>(processorCatalog.getProcessors().values());
    }

    @NonNull
    public List<ProcessorCapability> listProcessorsByTask(@NonNull String task) {
        List<ProcessorCapability> result = new ArrayList<>();
        for (ProcessorCapability p : processorCatalog.getProcessors().values()) {
            if (task.equals(p.getTask())) {
                result.add(p);
            }
        }
        return result;
    }

    @NonNull
    private LanguageCatalog loadLanguageCatalog(@NonNull Context context, @RawRes int resId) {
        LanguageFile file = readJson(context, resId, LanguageFile.class);
        List<LanguageInfo> items = file == null || file.languages == null ? Collections.<LanguageInfo>emptyList() : file.languages;
        return new LanguageCatalog(versionOf(file), items);
    }

    @NonNull
    private ProcessorCapabilityCatalog loadProcessorCatalog(@NonNull Context context, @RawRes int resId) {
        ProcessorFile file = readJson(context, resId, ProcessorFile.class);
        List<ProcessorCapability> items = file == null || file.processors == null ? Collections.<ProcessorCapability>emptyList() : file.processors;
        return new ProcessorCapabilityCatalog(versionOf(file), items);
    }

    private static int versionOf(@Nullable Object file) {
        if (file instanceof LanguageFile) return ((LanguageFile) file).version;
        if (file instanceof ProcessorFile) return ((ProcessorFile) file).version;
        return 1;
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


