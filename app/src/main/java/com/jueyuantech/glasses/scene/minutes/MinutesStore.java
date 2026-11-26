package com.jueyuantech.glasses.scene.minutes;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.concurrent.CopyOnWriteArrayList;

public final class MinutesStore {
    public interface Listener {
        void onSnapshotChanged(@NonNull MinutesSnapshot snapshot);
    }

    private static final MinutesStore INSTANCE = new MinutesStore();

    // 页面通过订阅这个列表拿到录音状态更新。
    private final CopyOnWriteArrayList<Listener> listeners = new CopyOnWriteArrayList<>();
    private int state = MinutesSnapshot.STATE_IDLE;
    private long activeRecordId = -1L;
    @Nullable
    private String errorMessage;
    private int elapsedSeconds;

    private MinutesStore() {
    }

    @NonNull
    public static MinutesStore getInstance() {
        return INSTANCE;
    }

    public synchronized void addListener(@NonNull Listener listener) {
        listeners.addIfAbsent(listener);
        listener.onSnapshotChanged(buildSnapshot());
    }

    public synchronized void removeListener(@NonNull Listener listener) {
        listeners.remove(listener);
    }

    public synchronized void onStarting(long recordId) {
        state = MinutesSnapshot.STATE_STARTING;
        activeRecordId = recordId;
        errorMessage = null;
        elapsedSeconds = 0;
        notifyListeners();
    }

    public synchronized void onRecording(long recordId) {
        state = MinutesSnapshot.STATE_RECORDING;
        activeRecordId = recordId;
        errorMessage = null;
        notifyListeners();
    }

    public synchronized void onStopping(long recordId) {
        state = MinutesSnapshot.STATE_STOPPING;
        activeRecordId = recordId;
        notifyListeners();
    }

    public synchronized void onTick(long recordId, int seconds) {
        if (recordId > 0L) {
            activeRecordId = recordId;
        }
        elapsedSeconds = Math.max(0, seconds);
        notifyListeners();
    }

    public synchronized void onTranscriptUpdated(long recordId) {
        if (recordId > 0L) {
            activeRecordId = recordId;
        }
        notifyListeners();
    }

    public synchronized void onIdle() {
        state = MinutesSnapshot.STATE_IDLE;
        activeRecordId = -1L;
        errorMessage = null;
        elapsedSeconds = 0;
        notifyListeners();
    }

    public synchronized void onError(@Nullable String message) {
        state = MinutesSnapshot.STATE_IDLE;
        activeRecordId = -1L;
        errorMessage = message;
        elapsedSeconds = 0;
        notifyListeners();
    }

    @NonNull
    public synchronized MinutesSnapshot getSnapshot() {
        return buildSnapshot();
    }

    @NonNull
    private MinutesSnapshot buildSnapshot() {
        return new MinutesSnapshot(state, activeRecordId, errorMessage, elapsedSeconds);
    }

    private void notifyListeners() {
        MinutesSnapshot snapshot = buildSnapshot();
        for (Listener listener : listeners) {
            listener.onSnapshotChanged(snapshot);
        }
    }
}
