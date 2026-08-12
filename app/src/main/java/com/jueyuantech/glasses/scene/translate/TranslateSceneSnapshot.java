package com.jueyuantech.glasses.scene.translate;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public final class TranslateSceneSnapshot {
    public static final int STATE_STOPPED = 0;
    public static final int STATE_STARTING = 1;
    public static final int STATE_STARTED = 2;
    public static final int STATE_PAUSED = 3;

    private final int state;
    private final String func;
    private final String bizMode;
    private final String previewText;
    private final List<TranslateSceneMessage> messages;

    public TranslateSceneSnapshot(int state, @Nullable String func, @Nullable String bizMode, @Nullable String previewText,
                                  @NonNull List<TranslateSceneMessage> messages) {
        this.state = state;
        this.func = func;
        this.bizMode = bizMode;
        this.previewText = previewText;
        this.messages = Collections.unmodifiableList(new ArrayList<>(messages));
    }

    public int getState() { return state; }
    @Nullable public String getFunc() { return func; }
    @Nullable public String getBizMode() { return bizMode; }
    @Nullable public String getPreviewText() { return previewText; }
    @NonNull public List<TranslateSceneMessage> getMessages() { return messages; }
    public boolean isEntered() { return state != STATE_STOPPED; }
    public boolean isStarting() { return state == STATE_STARTING; }
    public boolean isRunning() { return state == STATE_STARTING || state == STATE_STARTED; }
    public boolean isStarted() { return state == STATE_STARTED; }
    public boolean isPaused() { return state == STATE_PAUSED; }
}
