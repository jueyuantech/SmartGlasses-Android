package com.jueyuantech.glasses.scene.speech.process;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

public abstract class ProcessNodeSpec {
    private final String nodeId;
    private final String inputId;
    private final String outputId;
    private final ProcessNodeType nodeType;

    protected ProcessNodeSpec(@NonNull String nodeId, @NonNull String inputId, @Nullable String outputId, @NonNull ProcessNodeType nodeType) {
        this.nodeId = nodeId;
        this.inputId = inputId;
        this.outputId = outputId;
        this.nodeType = nodeType;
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

    @NonNull
    public ProcessNodeType getNodeType() {
        return nodeType;
    }
}


