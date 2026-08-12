package com.jueyuantech.glasses.scene.speech.process.audiototext;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.jueyuantech.glasses.scene.speech.process.ProcessNodeSpec;
import com.jueyuantech.glasses.scene.speech.process.ProcessNodeType;

public final class AudioToTextNodeSpec extends ProcessNodeSpec {
    private final AudioToTextEngineType engineType;
    private final AudioToTextTaskType taskType;
    private final String sourceLanguageId;
    private final String targetLanguageId;

    public AudioToTextNodeSpec(@NonNull String nodeId, @NonNull String inputId, @Nullable String outputId,
                             @NonNull AudioToTextEngineType engineType, @NonNull AudioToTextTaskType taskType,
                             @NonNull String sourceLanguageId, @Nullable String targetLanguageId) {
        super(nodeId, inputId, outputId, ProcessNodeType.AUDIO_TO_TEXT);
        this.engineType = engineType;
        this.taskType = taskType;
        this.sourceLanguageId = sourceLanguageId;
        this.targetLanguageId = targetLanguageId;
    }

    @NonNull
    public AudioToTextEngineType getEngineType() {
        return engineType;
    }

    @NonNull
    public AudioToTextTaskType getTaskType() {
        return taskType;
    }

    @NonNull
    public String getSourceLanguageId() {
        return sourceLanguageId;
    }

    @Nullable
    public String getTargetLanguageId() {
        return targetLanguageId;
    }
}


