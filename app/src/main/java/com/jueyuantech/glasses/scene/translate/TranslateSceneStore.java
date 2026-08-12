package com.jueyuantech.glasses.scene.translate;

import android.text.TextUtils;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.jueyuantech.glasses.scene.speech.process.audiototext.AudioToTextResult;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;

public final class TranslateSceneStore {
    public interface Listener {
        void onSceneSnapshotChanged(@NonNull TranslateSceneSnapshot snapshot);
    }

    public interface UpdateListener {
        void onSceneUpdate(@NonNull TranslateSceneUpdate update);
    }

    private static final TranslateSceneStore INSTANCE = new TranslateSceneStore();

    private final CopyOnWriteArrayList<Listener> listeners = new CopyOnWriteArrayList<>();
    private final CopyOnWriteArrayList<UpdateListener> updateListeners = new CopyOnWriteArrayList<>();
    private final List<TranslateSceneMessage> messages = new ArrayList<>();
    private final Map<String, Integer> activeMessageIndexByChannel = new HashMap<>();

    private int state = TranslateSceneSnapshot.STATE_STOPPED;
    private long nextStableMessageId = 1L;
    private String func;
    private String bizMode;
    private String previewText;

    private TranslateSceneStore() {
    }

    @NonNull
    public static TranslateSceneStore getInstance() {
        return INSTANCE;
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
        listener.onSceneUpdate(TranslateSceneUpdate.initial(buildSnapshot()));
    }

    public synchronized void removeUpdateListener(@NonNull UpdateListener listener) {
        updateListeners.remove(listener);
    }

    public synchronized void onStarting(@NonNull String func, @NonNull String bizMode) {
        this.func = func;
        this.bizMode = bizMode;
        this.state = TranslateSceneSnapshot.STATE_STARTING;
        this.previewText = null;
        this.messages.clear();
        this.activeMessageIndexByChannel.clear();
        this.nextStableMessageId = 1L;
        notifyStateAndReset(TranslateSceneUpdate.TYPE_RESET);
    }

    public synchronized void onResuming() {
        state = TranslateSceneSnapshot.STATE_STARTING;
        previewText = null;
        activeMessageIndexByChannel.clear();
        notifyStateAndReset(TranslateSceneUpdate.TYPE_STATE_CHANGED);
    }

    public synchronized void onStarted() {
        state = TranslateSceneSnapshot.STATE_STARTED;
        notifyStateAndReset(TranslateSceneUpdate.TYPE_STATE_CHANGED);
    }

    public synchronized void onPaused() {
        state = TranslateSceneSnapshot.STATE_PAUSED;
        previewText = null;
        activeMessageIndexByChannel.clear();
        notifyStateAndReset(TranslateSceneUpdate.TYPE_STATE_CHANGED);
    }

    public synchronized void onStopped() {
        state = TranslateSceneSnapshot.STATE_STOPPED;
        func = null;
        bizMode = null;
        previewText = null;
        activeMessageIndexByChannel.clear();
        notifyStateAndReset(TranslateSceneUpdate.TYPE_STATE_CHANGED);
    }

    public synchronized void onError(@Nullable String errorMessage) {
        this.state = TranslateSceneSnapshot.STATE_STOPPED;
        this.func = null;
        this.bizMode = null;
        this.previewText = null;
        this.activeMessageIndexByChannel.clear();
        notifyStateAndReset(TranslateSceneUpdate.TYPE_STATE_CHANGED);
    }

    public synchronized void onResult(@NonNull AudioToTextResult result) {
        String channelId = result.getChannelId();
        if (channelId == null || channelId.isEmpty()) {
            channelId = TranslateSceneValues.CHANNEL_MAIN;
        }
        Integer activeIndex = activeMessageIndexByChannel.get(channelId);
        boolean inserted = false;
        long stableItemId;
        if (activeIndex == null || activeIndex < 0 || activeIndex >= messages.size()) {
            stableItemId = nextStableMessageId++;
        } else {
            stableItemId = messages.get(activeIndex).getStableItemId();
        }
        TranslateSceneMessage message = new TranslateSceneMessage(
                stableItemId,
                channelId,
                result.getTranscribedText(),
                result.getTranslatedText(),
                result.isFinal()
        );
        if (activeIndex == null || activeIndex < 0 || activeIndex >= messages.size()) {
            messages.add(message);
            activeIndex = messages.size() - 1;
            inserted = true;
        } else {
            messages.set(activeIndex, message);
        }
        if (result.isFinal()) {
            activeMessageIndexByChannel.remove(channelId);
        } else {
            activeMessageIndexByChannel.put(channelId, activeIndex);
        }
        if (inserted) {
            notifyUpdateListeners(TranslateSceneUpdate.messageInserted(activeIndex, message));
        } else {
            notifyUpdateListeners(TranslateSceneUpdate.messageUpdated(activeIndex, message));
        }
        notifySnapshotListenersIfNeeded();
    }

    public synchronized void onPreviewResult(@NonNull AudioToTextResult result) {
        TranslateSceneMessage message = new TranslateSceneMessage(
                -1L,
                result.getChannelId(),
                result.getTranscribedText(),
                result.getTranslatedText(),
                result.isFinal()
        );
        String nextPreviewText = message.getDisplayText();
        if (TextUtils.equals(previewText, nextPreviewText)) {
            return;
        }
        previewText = nextPreviewText;
        notifySnapshotListenersIfNeeded();
    }

    @NonNull
    public synchronized TranslateSceneSnapshot getSnapshot() {
        return buildSnapshot();
    }

    @NonNull
    private TranslateSceneSnapshot buildSnapshot() {
        return new TranslateSceneSnapshot(state, func, bizMode, previewText, messages);
    }

    private void notifyStateAndReset(int updateType) {
        TranslateSceneSnapshot snapshot = buildSnapshot();
        if (updateType == TranslateSceneUpdate.TYPE_RESET) {
            notifyUpdateListeners(TranslateSceneUpdate.reset(snapshot));
        } else {
            notifyUpdateListeners(TranslateSceneUpdate.stateChanged(snapshot));
        }
        notifySnapshotListeners(snapshot);
    }

    private void notifySnapshotListenersIfNeeded() {
        if (listeners.isEmpty()) {
            return;
        }
        notifySnapshotListeners(buildSnapshot());
    }

    private void notifySnapshotListeners(@NonNull TranslateSceneSnapshot snapshot) {
        for (Listener listener : listeners) {
            listener.onSceneSnapshotChanged(snapshot);
        }
    }

    private void notifyUpdateListeners(@NonNull TranslateSceneUpdate update) {
        for (UpdateListener listener : updateListeners) {
            listener.onSceneUpdate(update);
        }
    }
}
