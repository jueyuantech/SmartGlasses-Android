package com.jueyuantech.glasses.scene.translate;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

public final class TranslateSceneMessage {
    private final long stableItemId;
    private final String channelId;
    private final String transcribedText;
    private final String translatedText;
    private final boolean isFinal;

    public TranslateSceneMessage(long stableItemId,
                                 @Nullable String channelId,
                                 @Nullable String transcribedText,
                                 @Nullable String translatedText,
                                 boolean isFinal) {
        this.stableItemId = stableItemId;
        this.channelId = channelId;
        this.transcribedText = transcribedText;
        this.translatedText = translatedText;
        this.isFinal = isFinal;
    }

    public long getStableItemId() { return stableItemId; }

    @Nullable
    public String getChannelId() { return channelId; }

    @Nullable
    public String getTranscribedText() { return transcribedText; }

    @Nullable
    public String getTranslatedText() { return translatedText; }

    public boolean isFinal() { return isFinal; }

    @NonNull
    public String getDisplayText() {
        if (translatedText != null && !translatedText.isEmpty()) {
            return translatedText;
        }
        return transcribedText == null ? "" : transcribedText;
    }
}
