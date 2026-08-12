package com.jueyuantech.glasses.scene.assistant;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public final class AssistantSceneSnapshot {
    public static final int MODE_HEADLESS = 0;
    public static final int MODE_DIALOG = 1;
    public static final int MODE_ACTIVITY = 2;

    private final boolean active;
    private final boolean fullScreenAiActive;
    private final int presentationMode;
    private final AssistantController.UiState uiState;
    private final List<AssistantSceneMessage> messages;
    private final int currentSessionId;

    public AssistantSceneSnapshot(boolean active,
                                  boolean fullScreenAiActive,
                                  int presentationMode,
                                  @Nullable AssistantController.UiState uiState,
                                  @NonNull List<AssistantSceneMessage> messages,
                                  int currentSessionId) {
        this.active = active;
        this.fullScreenAiActive = fullScreenAiActive;
        this.presentationMode = presentationMode;
        this.uiState = uiState;
        this.messages = Collections.unmodifiableList(new ArrayList<>(messages));
        this.currentSessionId = currentSessionId;
    }

    public boolean isActive() {
        return active;
    }

    public boolean isFullScreenAiActive() {
        return fullScreenAiActive;
    }

    public int getPresentationMode() {
        return presentationMode;
    }

    @Nullable
    public AssistantController.UiState getUiState() {
        return uiState;
    }

    @NonNull
    public List<AssistantSceneMessage> getMessages() {
        return messages;
    }

    public int getCurrentSessionId() {
        return currentSessionId;
    }
}
