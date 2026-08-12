package com.jueyuantech.glasses.scene.translate;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

public final class TranslateSceneUpdate {
    public static final int TYPE_INITIAL = 0;
    public static final int TYPE_RESET = 1;
    public static final int TYPE_STATE_CHANGED = 2;
    public static final int TYPE_MESSAGE_INSERTED = 3;
    public static final int TYPE_MESSAGE_UPDATED = 4;

    private final int type;
    private final TranslateSceneSnapshot snapshot;
    private final int messageIndex;
    private final TranslateSceneMessage message;

    private TranslateSceneUpdate(int type,
                                 @Nullable TranslateSceneSnapshot snapshot,
                                 int messageIndex,
                                 @Nullable TranslateSceneMessage message) {
        this.type = type;
        this.snapshot = snapshot;
        this.messageIndex = messageIndex;
        this.message = message;
    }

    @NonNull
    public static TranslateSceneUpdate initial(@NonNull TranslateSceneSnapshot snapshot) {
        return new TranslateSceneUpdate(TYPE_INITIAL, snapshot, -1, null);
    }

    @NonNull
    public static TranslateSceneUpdate reset(@NonNull TranslateSceneSnapshot snapshot) {
        return new TranslateSceneUpdate(TYPE_RESET, snapshot, -1, null);
    }

    @NonNull
    public static TranslateSceneUpdate stateChanged(@NonNull TranslateSceneSnapshot snapshot) {
        return new TranslateSceneUpdate(TYPE_STATE_CHANGED, snapshot, -1, null);
    }

    @NonNull
    public static TranslateSceneUpdate messageInserted(int messageIndex, @NonNull TranslateSceneMessage message) {
        return new TranslateSceneUpdate(TYPE_MESSAGE_INSERTED, null, messageIndex, message);
    }

    @NonNull
    public static TranslateSceneUpdate messageUpdated(int messageIndex, @NonNull TranslateSceneMessage message) {
        return new TranslateSceneUpdate(TYPE_MESSAGE_UPDATED, null, messageIndex, message);
    }

    public int getType() {
        return type;
    }

    @Nullable
    public TranslateSceneSnapshot getSnapshot() {
        return snapshot;
    }

    public int getMessageIndex() {
        return messageIndex;
    }

    @Nullable
    public TranslateSceneMessage getMessage() {
        return message;
    }

}
