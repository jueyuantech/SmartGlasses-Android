package com.jueyuantech.glasses.scene.assistant;

import androidx.annotation.NonNull;

public final class AssistantSceneMessage {
    public static final int TYPE_USER = 1;
    public static final int TYPE_ASSISTANT = 2;
    public static final int TYPE_SYSTEM = 3;
    public static final int TYPE_HINT = 4;

    private final long stableId;
    private final int type;
    private final String text;
    private final boolean isFinal;
    private final long createdAt;

    public AssistantSceneMessage(long stableId, int type, @NonNull String text, boolean isFinal, long createdAt) {
        this.stableId = stableId;
        this.type = type;
        this.text = text;
        this.isFinal = isFinal;
        this.createdAt = createdAt;
    }

    public long getStableId() {
        return stableId;
    }

    public int getType() {
        return type;
    }

    @NonNull
    public String getText() {
        return text;
    }

    public boolean isFinal() {
        return isFinal;
    }

    public long getCreatedAt() {
        return createdAt;
    }

    @NonNull
    public AssistantSceneMessage withText(@NonNull String nextText, boolean nextFinal) {
        return new AssistantSceneMessage(stableId, type, nextText, nextFinal, createdAt);
    }
}
