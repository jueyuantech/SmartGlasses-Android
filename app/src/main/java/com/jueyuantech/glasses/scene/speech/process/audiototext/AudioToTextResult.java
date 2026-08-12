package com.jueyuantech.glasses.scene.speech.process.audiototext;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

public final class AudioToTextResult {
    private final String nodeId;
    private final String channelId;
    private final AudioToTextTaskType taskType;
    private final String transcribedText;
    private final String translatedText;
    private final boolean isFinal;

    public AudioToTextResult(@NonNull String nodeId, @NonNull String channelId, @NonNull AudioToTextTaskType taskType,
                           @Nullable String transcribedText, @Nullable String translatedText, boolean isFinal) {
        this.nodeId = nodeId;
        this.channelId = channelId;
        this.taskType = taskType;
        this.transcribedText = transcribedText;
        this.translatedText = translatedText;
        this.isFinal = isFinal;
    }

    @NonNull
    public String getNodeId() {
        return nodeId;
    }

    @NonNull
    public String getChannelId() {
        return channelId;
    }

    @NonNull
    public AudioToTextTaskType getTaskType() {
        return taskType;
    }

    @Nullable
    public String getTranscribedText() {
        return transcribedText;
    }

    @Nullable
    public String getTranslatedText() {
        return translatedText;
    }

    public boolean isFinal() {
        return isFinal;
    }
}


