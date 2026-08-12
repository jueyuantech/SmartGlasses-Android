package com.jueyuantech.glasses.scene.speech.config;

import android.content.Context;

import androidx.annotation.NonNull;

import com.jueyuantech.glasses.scene.speech.config.catalog.CapabilityRegistry;
import com.jueyuantech.glasses.scene.speech.config.store.LanguageSelection;
import com.jueyuantech.glasses.scene.speech.config.store.SpeechSelectionStore;

public final class SpeechConfigFacade {
    private static volatile SpeechConfigFacade instance;

    private final CapabilityRegistry capabilityRegistry;
    private final SpeechSelectionStore selectionStore;
    private final ProcessorRuntimeConfigResolver runtimeConfigResolver;

    private SpeechConfigFacade(@NonNull Context context) {
        capabilityRegistry = CapabilityRegistry.getInstance(context.getApplicationContext());
        selectionStore = new SpeechSelectionStore();
        runtimeConfigResolver = new ProcessorRuntimeConfigResolver(capabilityRegistry, selectionStore, new DefaultLanguagePolicy());
    }

    @NonNull
    public static SpeechConfigFacade getInstance(@NonNull Context context) {
        if (instance == null) {
            synchronized (SpeechConfigFacade.class) {
                if (instance == null) {
                    instance = new SpeechConfigFacade(context);
                }
            }
        }
        return instance;
    }

    @NonNull
    public CapabilityRegistry getCapabilityRegistry() {
        return capabilityRegistry;
    }

    @NonNull
    public ProcessorRuntimeConfig resolveProcessorConfig(@NonNull String processorId) {
        return runtimeConfigResolver.resolve(processorId);
    }

    @NonNull
    public ProcessorRuntimeConfig resolveProcessorConfig(@NonNull String processorId,
                                                         String sourceLanguageId,
                                                         String targetLanguageId) {
        return runtimeConfigResolver.resolve(processorId, sourceLanguageId, targetLanguageId);
    }

    public void saveSelection(@NonNull String processorId, @NonNull String sourceLanguageId, String targetLanguageId) {
        selectionStore.saveSelection(processorId, new LanguageSelection(sourceLanguageId, targetLanguageId));
    }
}


