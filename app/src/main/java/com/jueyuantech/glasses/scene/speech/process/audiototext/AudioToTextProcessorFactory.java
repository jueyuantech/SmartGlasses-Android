package com.jueyuantech.glasses.scene.speech.process.audiototext;

import android.content.Context;

import androidx.annotation.NonNull;

import com.jueyuantech.glasses.scene.speech.config.ProcessorRuntimeConfig;
import com.jueyuantech.glasses.scene.speech.process.audiototext.azure.AzureAudioToTextProcessor;

public final class AudioToTextProcessorFactory {
    private AudioToTextProcessorFactory() {
    }

    @NonNull
    public static AudioToTextProcessor create(@NonNull Context context,
                                            @NonNull AudioToTextNodeSpec nodeSpec,
                                            @NonNull ProcessorRuntimeConfig runtimeConfig,
                                            @NonNull AudioToTextProcessorCallback callback) {
        switch (nodeSpec.getEngineType()) {
            case AZURE:
                return new AzureAudioToTextProcessor(context, nodeSpec, runtimeConfig, callback);
            case IFLYTEK:
            case AISPEECH:
            default:
                throw new UnsupportedOperationException("Processor not implemented yet: " + nodeSpec.getEngineType());
        }
    }
}
