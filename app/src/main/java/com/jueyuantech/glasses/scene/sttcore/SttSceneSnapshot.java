package com.jueyuantech.glasses.scene.sttcore;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public final class SttSceneSnapshot {
    public static final int STATE_STOPPED = 0;
    public static final int STATE_STARTING = 1;
    public static final int STATE_STARTED = 2;
    public static final int STATE_PAUSED = 3;

    private final int state;
    private final String ownerId;
    private final String func;
    private final String mode;
    private final String previewText;
    private final List<SttSceneMessage> messages;

    public SttSceneSnapshot(int state,
                            @Nullable String ownerId,
                            @Nullable String func,
                            @Nullable String mode,
                            @Nullable String previewText,
                            @NonNull List<SttSceneMessage> messages) {
        this.state = state;
        this.ownerId = ownerId;
        this.func = func;
        this.mode = mode;
        this.previewText = previewText;
        this.messages = Collections.unmodifiableList(new ArrayList<>(messages));
    }

    public int getState() { return state; }
    @Nullable public String getOwnerId() { return ownerId; }
    @Nullable public String getFunc() { return func; }
    @Nullable public String getMode() { return mode; }
    @Nullable public String getPreviewText() { return previewText; }
    @NonNull public List<SttSceneMessage> getMessages() { return messages; }
    public boolean isEntered() { return state != STATE_STOPPED; }
    public boolean isStarting() { return state == STATE_STARTING; }
    public boolean isRunning() { return state == STATE_STARTING || state == STATE_STARTED; }
    public boolean isStarted() { return state == STATE_STARTED; }
    public boolean isPaused() { return state == STATE_PAUSED; }
}
