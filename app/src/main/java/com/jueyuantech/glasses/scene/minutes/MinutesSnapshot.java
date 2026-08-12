package com.jueyuantech.glasses.scene.minutes;

import androidx.annotation.Nullable;

// Activity 订阅到的只读状态快照。
public final class MinutesSnapshot {
    public static final int STATE_IDLE = 0;
    public static final int STATE_STARTING = 1;
    public static final int STATE_RECORDING = 2;
    public static final int STATE_STOPPING = 3;

    private final int state;
    private final long activeRecordId;
    @Nullable
    private final String errorMessage;

    public MinutesSnapshot(int state, long activeRecordId, @Nullable String errorMessage) {
        this.state = state;
        this.activeRecordId = activeRecordId;
        this.errorMessage = errorMessage;
    }

    public int getState() {
        return state;
    }

    public long getActiveRecordId() {
        return activeRecordId;
    }

    @Nullable
    public String getErrorMessage() {
        return errorMessage;
    }

    public boolean isIdle() {
        return state == STATE_IDLE;
    }

    public boolean isStarting() {
        return state == STATE_STARTING;
    }

    public boolean isRecording() {
        return state == STATE_RECORDING;
    }

    public boolean isStopping() {
        return state == STATE_STOPPING;
    }
}
