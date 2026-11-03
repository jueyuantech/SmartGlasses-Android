package com.jueyuantech.glasses.scene.sttcore;

import android.text.TextUtils;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.jueyuantech.glasses.scene.speech.process.audiototext.AudioToTextResult;
import com.jueyuantech.glasses.util.AccumulatedDurationTracker;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;

public final class SttSceneStore {
    public interface Listener {
        void onSceneSnapshotChanged(@NonNull SttSceneSnapshot snapshot);
    }

    public interface UpdateListener {
        void onSceneUpdate(@NonNull SttSceneUpdate update);
    }

    private static final SttSceneStore INSTANCE = new SttSceneStore();

    private final CopyOnWriteArrayList<Listener> listeners = new CopyOnWriteArrayList<>();
    private final CopyOnWriteArrayList<UpdateListener> updateListeners = new CopyOnWriteArrayList<>();
    private final List<SttSceneMessage> messages = new ArrayList<>();
    private final Map<String, Integer> activeMessageIndexByChannel = new HashMap<>();

    private int state = SttSceneSnapshot.STATE_STOPPED;
    private long nextStableMessageId = 1L;
    private String ownerId;
    private String func;
    private String mode;
    private String previewText;
    private final AccumulatedDurationTracker durationTracker = new AccumulatedDurationTracker();

    private SttSceneStore() {
    }

    @NonNull
    public static SttSceneStore getInstance() {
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
        listener.onSceneUpdate(SttSceneUpdate.initial(buildSnapshot()));
    }

    public synchronized void removeUpdateListener(@NonNull UpdateListener listener) {
        updateListeners.remove(listener);
    }

    public synchronized void onStarting(@NonNull String ownerId, @NonNull String func, @NonNull String mode) {
        this.ownerId = ownerId;
        this.func = func;
        this.mode = mode;
        this.state = SttSceneSnapshot.STATE_STARTING;
        this.previewText = null;
        this.messages.clear();
        this.activeMessageIndexByChannel.clear();
        this.nextStableMessageId = 1L;
        durationTracker.onStarted();
        notifyStateAndReset(SttSceneUpdate.TYPE_RESET);
    }

    public synchronized void onResuming() {
        state = SttSceneSnapshot.STATE_STARTING;
        previewText = null;
        activeMessageIndexByChannel.clear();
        durationTracker.onResumed();
        notifyStateAndReset(SttSceneUpdate.TYPE_STATE_CHANGED);
    }

    public synchronized void onStarted() {
        state = SttSceneSnapshot.STATE_STARTED;
        notifyStateAndReset(SttSceneUpdate.TYPE_STATE_CHANGED);
    }

    public synchronized void onPaused() {
        state = SttSceneSnapshot.STATE_PAUSED;
        previewText = null;
        activeMessageIndexByChannel.clear();
        durationTracker.onPaused();
        notifyStateAndReset(SttSceneUpdate.TYPE_STATE_CHANGED);
    }

    public synchronized void onStopped() {
        state = SttSceneSnapshot.STATE_STOPPED;
        ownerId = null;
        func = null;
        mode = null;
        previewText = null;
        messages.clear();
        activeMessageIndexByChannel.clear();
        nextStableMessageId = 1L;
        durationTracker.onStopped();
        notifyStateAndReset(SttSceneUpdate.TYPE_RESET);
    }

    public synchronized void onError(@Nullable String errorMessage) {
        this.state = SttSceneSnapshot.STATE_STOPPED;
        this.ownerId = null;
        this.func = null;
        this.mode = null;
        this.previewText = null;
        this.messages.clear();
        this.activeMessageIndexByChannel.clear();
        this.nextStableMessageId = 1L;
        durationTracker.reset();
        notifyStateAndReset(SttSceneUpdate.TYPE_RESET);
    }

    public synchronized void onResult(@NonNull AudioToTextResult result) {
        String channelId = result.getChannelId();
        if (channelId == null || channelId.isEmpty()) {
            channelId = SttSceneValues.CHANNEL_MAIN;
        }
        Integer activeIndex = activeMessageIndexByChannel.get(channelId);
        boolean inserted = false;
        long stableItemId;
        if (activeIndex == null || activeIndex < 0 || activeIndex >= messages.size()) {
            stableItemId = nextStableMessageId++;
        } else {
            stableItemId = messages.get(activeIndex).getStableItemId();
        }
        SttSceneMessage message = new SttSceneMessage(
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
            notifyUpdateListeners(SttSceneUpdate.messageInserted(activeIndex, message));
        } else {
            notifyUpdateListeners(SttSceneUpdate.messageUpdated(activeIndex, message));
        }
        notifySnapshotListenersIfNeeded();
    }

    public synchronized void onPreviewResult(@NonNull AudioToTextResult result) {
        SttSceneMessage message = new SttSceneMessage(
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
    public synchronized SttSceneSnapshot getSnapshot() {
        return buildSnapshot();
    }

    /**
     * 当前场景会话已累计的运行时长（毫秒）。时长由本单例持有，
     * 与场景状态同生命周期，Activity 重建后仍可恢复，避免"后台运行后重新进入页面计时从 0 开始"的问题。
     */
    public synchronized long getElapsedMs() {
        return durationTracker.getElapsedMs();
    }

    @NonNull
    private SttSceneSnapshot buildSnapshot() {
        return new SttSceneSnapshot(state, ownerId, func, mode, previewText, messages);
    }

    private void notifyStateAndReset(int updateType) {
        SttSceneSnapshot snapshot = buildSnapshot();
        if (updateType == SttSceneUpdate.TYPE_RESET) {
            notifyUpdateListeners(SttSceneUpdate.reset(snapshot));
        } else {
            notifyUpdateListeners(SttSceneUpdate.stateChanged(snapshot));
        }
        notifySnapshotListeners(snapshot);
    }

    private void notifySnapshotListenersIfNeeded() {
        if (listeners.isEmpty()) {
            return;
        }
        notifySnapshotListeners(buildSnapshot());
    }

    private void notifySnapshotListeners(@NonNull SttSceneSnapshot snapshot) {
        for (Listener listener : listeners) {
            listener.onSceneSnapshotChanged(snapshot);
        }
    }

    private void notifyUpdateListeners(@NonNull SttSceneUpdate update) {
        for (UpdateListener listener : updateListeners) {
            listener.onSceneUpdate(update);
        }
    }
}
