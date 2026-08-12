package com.jueyuantech.glasses.scene.speech.process.texttotext;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.jueyuantech.glasses.scene.speech.process.ProcessNodeSpec;
import com.jueyuantech.glasses.scene.speech.process.ProcessNodeType;

public final class TextToTextNodeSpec extends ProcessNodeSpec {
    private final TextToTextEngineType engineType;
    private final TextToTextTaskType taskType;
    private final String sourceLanguageId;
    private final String targetLanguageId;

    public TextToTextNodeSpec(@NonNull String nodeId, @NonNull String inputId, @Nullable String outputId,
                            @NonNull TextToTextEngineType engineType, @NonNull TextToTextTaskType taskType,
                            @NonNull String sourceLanguageId, @NonNull String targetLanguageId) {
        super(nodeId, inputId, outputId, ProcessNodeType.TEXT_TO_TEXT);
        this.engineType = engineType;
        this.taskType = taskType;
        this.sourceLanguageId = sourceLanguageId;
        this.targetLanguageId = targetLanguageId;
    }

    @NonNull
    public TextToTextEngineType getEngineType() {
        return engineType;
    }

    @NonNull
    public TextToTextTaskType getTaskType() {
        return taskType;
    }

    @NonNull
    public String getSourceLanguageId() {
        return sourceLanguageId;
    }

    @NonNull
    public String getTargetLanguageId() {
        return targetLanguageId;
    }
}


