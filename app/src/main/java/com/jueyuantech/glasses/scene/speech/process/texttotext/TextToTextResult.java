package com.jueyuantech.glasses.scene.speech.process.texttotext;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

public final class TextToTextResult {
    private final String nodeId;
    private final String inputId;
    private final String outputId;
    private final String sourceText;
    private final String targetText;
    private final boolean isFinal;

    public TextToTextResult(@NonNull String nodeId, @NonNull String inputId, @Nullable String outputId,
                          @Nullable String sourceText, @Nullable String targetText, boolean isFinal) {
        this.nodeId = nodeId;
        this.inputId = inputId;
        this.outputId = outputId;
        this.sourceText = sourceText;
        this.targetText = targetText;
        this.isFinal = isFinal;
    }

    @NonNull
    public String getNodeId() {
        return nodeId;
    }

    @NonNull
    public String getInputId() {
        return inputId;
    }

    @Nullable
    public String getOutputId() {
        return outputId;
    }

    @Nullable
    public String getSourceText() {
        return sourceText;
    }

    @Nullable
    public String getTargetText() {
        return targetText;
    }

    public boolean isFinal() {
        return isFinal;
    }
}


