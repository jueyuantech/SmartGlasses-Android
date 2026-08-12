package com.jueyuantech.glasses.scene.assistant;

import android.content.Context;

import androidx.annotation.NonNull;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

public final class AssistantSceneStore {
    public interface Listener {
        void onSceneSnapshotChanged(@NonNull AssistantSceneSnapshot snapshot);
    }

    public interface UpdateListener {
        void onSceneUpdate(@NonNull AssistantSceneUpdate update);
    }

    private static volatile AssistantSceneStore instance;

    private final CopyOnWriteArrayList<Listener> listeners = new CopyOnWriteArrayList<>();
    private final CopyOnWriteArrayList<UpdateListener> updateListeners = new CopyOnWriteArrayList<>();
    private final List<AssistantSceneMessage> messages = new ArrayList<>();
    private final AssistantSessionRecorder recorder;

    private boolean active = false;
    private boolean fullScreenAiActive = false;
    private int presentationMode = AssistantSceneSnapshot.MODE_HEADLESS;
    private AssistantController.UiState uiState;
    private long nextStableMessageId = 1L;
    private int currentSessionId = -1;
    private int activeUserMessageIndex = -1;
    private int activeAssistantMessageIndex = -1;

    private AssistantSceneStore(@NonNull Context context) {
        recorder = new AssistantSessionRecorder(context.getApplicationContext());
    }

    public static void init(@NonNull Context context) {
        if (instance != null) {
            return;
        }
        synchronized (AssistantSceneStore.class) {
            if (instance == null) {
                instance = new AssistantSceneStore(context);
            }
        }
    }

    @NonNull
    public static AssistantSceneStore getInstance() {
        AssistantSceneStore local = instance;
        if (local == null) {
            throw new IllegalStateException("AssistantSceneStore is not initialized.");
        }
        return local;
    }

    public synchronized void addListener(@NonNull Listener listener) {
        listeners.addIfAbsent(listener);
        listener.onSceneSnapshotChanged(buildSnapshot());
    }

    public synchronized void removeListener(@NonNull Listener listener) {
        listeners.remove(listener);
    }

    public synchronized void addUpdateListener(@NonNull UpdateListener listener) {
        updateListeners.addIfAbsent(listener);
        listener.onSceneUpdate(AssistantSceneUpdate.initial(buildSnapshot()));
    }

    public synchronized void removeUpdateListener(@NonNull UpdateListener listener) {
        updateListeners.remove(listener);
    }

    public synchronized void onFullScreenAiEntered() {
        fullScreenAiActive = true;
        notifyStateChanged();
    }

    public synchronized void onFullScreenAiExited() {
        fullScreenAiActive = false;
        active = false;
        activeUserMessageIndex = -1;
        activeAssistantMessageIndex = -1;
        recorder.finishSession();
        currentSessionId = -1;
        notifyStateChanged();
    }

    public synchronized void onAssistantStarted(int nextPresentationMode) {
        boolean resetMessages = !active;
        active = true;
        presentationMode = nextPresentationMode;
        if (resetMessages) {
            messages.clear();
            nextStableMessageId = 1L;
            activeUserMessageIndex = -1;
            activeAssistantMessageIndex = -1;
            currentSessionId = recorder.ensureSessionStarted(fullScreenAiActive ? "full_screen_ai" : "floating_assistant");
            notifyReset();
        } else {
            notifyStateChanged();
        }
    }

    public synchronized void onAssistantStopped() {
        if (!active) {
            return;
        }
        active = false;
        activeUserMessageIndex = -1;
        activeAssistantMessageIndex = -1;
        recorder.finishSession();
        currentSessionId = -1;
        notifyStateChanged();
    }

    public synchronized void onPresentationModeChanged(int nextPresentationMode) {
        presentationMode = nextPresentationMode;
        notifyStateChanged();
    }

    public synchronized void onUiStateChanged(@NonNull AssistantController.UiState nextUiState) {
        uiState = nextUiState;
        notifyStateChanged();
    }

    public synchronized long onQuestionText(@NonNull String text, boolean isFinal) {
        return upsertStreamMessage(AssistantSceneMessage.TYPE_USER, text, isFinal);
    }

    public synchronized long onAnswerText(@NonNull String text, boolean isFinal) {
        return upsertStreamMessage(AssistantSceneMessage.TYPE_ASSISTANT, text, isFinal);
    }

    public synchronized void onSystemMessage(@NonNull String text) {
        appendOneShotMessage(AssistantSceneMessage.TYPE_SYSTEM, text, true);
    }

    public synchronized void onHintMessage(@NonNull String text) {
        appendOneShotMessage(AssistantSceneMessage.TYPE_HINT, text, false);
    }

    @NonNull
    public synchronized AssistantSceneSnapshot getSnapshot() {
        return buildSnapshot();
    }

    private long upsertStreamMessage(int type, @NonNull String text, boolean isFinal) {
        if (text.trim().isEmpty()) {
            return -1L;
        }
        int targetIndex = type == AssistantSceneMessage.TYPE_USER ? activeUserMessageIndex : activeAssistantMessageIndex;
        AssistantSceneMessage message;
        if (targetIndex < 0 || targetIndex >= messages.size()) {
            message = new AssistantSceneMessage(nextStableMessageId++, type, text, isFinal, System.currentTimeMillis());
            messages.add(message);
            int insertedIndex = messages.size() - 1;
            if (type == AssistantSceneMessage.TYPE_USER) {
                activeUserMessageIndex = isFinal ? -1 : insertedIndex;
            } else {
                activeAssistantMessageIndex = isFinal ? -1 : insertedIndex;
            }
            if (isFinal) {
                recorder.recordFinalMessage(type, text);
            }
            notifyMessageInserted(insertedIndex, message);
            return message.getStableId();
        }

        message = messages.get(targetIndex).withText(text, isFinal);
        messages.set(targetIndex, message);
        if (type == AssistantSceneMessage.TYPE_USER) {
            activeUserMessageIndex = isFinal ? -1 : targetIndex;
        } else {
            activeAssistantMessageIndex = isFinal ? -1 : targetIndex;
        }
        if (isFinal) {
            recorder.recordFinalMessage(type, text);
        }
        notifyMessageUpdated(targetIndex, message);
        return message.getStableId();
    }

    private void appendOneShotMessage(int type, @NonNull String text, boolean isFinal) {
        if (text.trim().isEmpty()) {
            return;
        }
        AssistantSceneMessage message = new AssistantSceneMessage(nextStableMessageId++, type, text, isFinal, System.currentTimeMillis());
        messages.add(message);
        if (isFinal) {
            recorder.recordFinalMessage(type, text);
        }
        notifyMessageInserted(messages.size() - 1, message);
    }

    @NonNull
    private AssistantSceneSnapshot buildSnapshot() {
        return new AssistantSceneSnapshot(active, fullScreenAiActive, presentationMode, uiState, messages, currentSessionId);
    }

    private void notifyReset() {
        AssistantSceneSnapshot snapshot = buildSnapshot();
        for (Listener listener : listeners) {
            listener.onSceneSnapshotChanged(snapshot);
        }
        for (UpdateListener listener : updateListeners) {
            listener.onSceneUpdate(AssistantSceneUpdate.reset(snapshot));
        }
    }

    private void notifyStateChanged() {
        AssistantSceneSnapshot snapshot = buildSnapshot();
        for (Listener listener : listeners) {
            listener.onSceneSnapshotChanged(snapshot);
        }
        for (UpdateListener listener : updateListeners) {
            listener.onSceneUpdate(AssistantSceneUpdate.stateChanged(snapshot));
        }
    }

    private void notifyMessageInserted(int index, @NonNull AssistantSceneMessage message) {
        for (Listener listener : listeners) {
            listener.onSceneSnapshotChanged(buildSnapshot());
        }
        for (UpdateListener listener : updateListeners) {
            listener.onSceneUpdate(AssistantSceneUpdate.messageInserted(index, message));
        }
    }

    private void notifyMessageUpdated(int index, @NonNull AssistantSceneMessage message) {
        for (Listener listener : listeners) {
            listener.onSceneSnapshotChanged(buildSnapshot());
        }
        for (UpdateListener listener : updateListeners) {
            listener.onSceneUpdate(AssistantSceneUpdate.messageUpdated(index, message));
        }
    }

    private void notifyMessageRemoved(int index) {
        for (Listener listener : listeners) {
            listener.onSceneSnapshotChanged(buildSnapshot());
        }
        for (UpdateListener listener : updateListeners) {
            listener.onSceneUpdate(AssistantSceneUpdate.messageRemoved(index));
        }
    }

    public synchronized boolean removeActiveGreetingIfMatches(@NonNull String expectedText, long expectedStableId) {
        int index = activeAssistantMessageIndex;
        if (index < 0 || index >= messages.size()) {
            return false;
        }
        AssistantSceneMessage target = messages.get(index);
        if (target.getStableId() != expectedStableId) {
            return false;
        }
        if (target.getType() != AssistantSceneMessage.TYPE_ASSISTANT) {
            return false;
        }
        if (target.getText() == null || !target.getText().equals(expectedText)) {
            return false;
        }
        messages.remove(index);
        if (activeUserMessageIndex > index) {
            activeUserMessageIndex--;
        } else if (activeUserMessageIndex == index) {
            activeUserMessageIndex = -1;
        }
        activeAssistantMessageIndex = -1;
        notifyMessageRemoved(index);
        return true;
    }
}
