package com.jueyuantech.glasses.scene.speech.capture;

import androidx.annotation.NonNull;

public final class AudioChannelDescriptor {
    private final String channelId;
    private final String label;
    private final int channelIndex;

    public AudioChannelDescriptor(@NonNull String channelId, @NonNull String label, int channelIndex) {
        this.channelId = channelId;
        this.label = label;
        this.channelIndex = channelIndex;
    }

    @NonNull
    public String getChannelId() {
        return channelId;
    }

    @NonNull
    public String getLabel() {
        return label;
    }

    public int getChannelIndex() {
        return channelIndex;
    }
}


