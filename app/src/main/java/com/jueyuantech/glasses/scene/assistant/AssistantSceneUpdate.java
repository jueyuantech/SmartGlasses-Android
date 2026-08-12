package com.jueyuantech.glasses.scene.assistant;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

public final class AssistantSceneUpdate {
    public static final int TYPE_INITIAL = 0;
    public static final int TYPE_RESET = 1;
    public static final int TYPE_STATE_CHANGED = 2;
    public static final int TYPE_MESSAGE_INSERTED = 3;
    public static final int TYPE_MESSAGE_UPDATED = 4;
    public static final int TYPE_MESSAGE_REMOVED = 5;

    private final int type;
    private final AssistantSceneSnapshot snapshot;
    private final int messageIndex;
    private final AssistantSceneMessage message;

    private AssistantSceneUpdate(int type,
                                 @Nullable AssistantSceneSnapshot snapshot,
                                 int messageIndex,
                                 @Nullable AssistantSceneMessage message) {
        this.type = type;
        this.snapshot = snapshot;
        this.messageIndex = messageIndex;
        this.message = message;
    }

    @NonNull
    public static AssistantSceneUpdate initial(@NonNull AssistantSceneSnapshot snapshot) {
        return new AssistantSceneUpdate(TYPE_INITIAL, snapshot, -1, null);
    }

    @NonNull
    public static AssistantSceneUpdate reset(@NonNull AssistantSceneSnapshot snapshot) {
        return new AssistantSceneUpdate(TYPE_RESET, snapshot, -1, null);
    }

    @NonNull
    public static AssistantSceneUpdate stateChanged(@NonNull AssistantSceneSnapshot snapshot) {
        return new AssistantSceneUpdate(TYPE_STATE_CHANGED, snapshot, -1, null);
    }

    @NonNull
    public static AssistantSceneUpdate messageInserted(int messageIndex, @NonNull AssistantSceneMessage message) {
        return new AssistantSceneUpdate(TYPE_MESSAGE_INSERTED, null, messageIndex, message);
    }

    @NonNull
    public static AssistantSceneUpdate messageUpdated(int messageIndex, @NonNull AssistantSceneMessage message) {
        return new AssistantSceneUpdate(TYPE_MESSAGE_UPDATED, null, messageIndex, message);
    }

    @NonNull
    public static AssistantSceneUpdate messageRemoved(int messageIndex) {
        return new AssistantSceneUpdate(TYPE_MESSAGE_REMOVED, null, messageIndex, null);
    }

    public int getType() {
        return type;
    }

    @Nullable
    public AssistantSceneSnapshot getSnapshot() {
        return snapshot;
    }

    public int getMessageIndex() {
        return messageIndex;
    }

    @Nullable
    public AssistantSceneMessage getMessage() {
        return message;
    }
}
