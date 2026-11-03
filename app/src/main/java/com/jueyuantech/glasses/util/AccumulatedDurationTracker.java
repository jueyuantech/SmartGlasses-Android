package com.jueyuantech.glasses.util;

import android.os.SystemClock;

import androidx.annotation.NonNull;

public final class AccumulatedDurationTracker {

    private long accumulatedMs;
    private long lastRunningAtMs;
    private boolean running;

    public synchronized void onStarted() {
        reset();
        running = true;
        lastRunningAtMs = now();
    }

    public synchronized void onPaused() {
        if (!running) {
            return;
        }
        long now = now();
        accumulatedMs += Math.max(0L, now - lastRunningAtMs);
        running = false;
    }

    public synchronized void onResumed() {
        if (running) {
            return;
        }
        running = true;
        lastRunningAtMs = now();
    }

    public synchronized void onStopped() {
        if (running) {
            long now = now();
            accumulatedMs += Math.max(0L, now - lastRunningAtMs);
            running = false;
        }
    }

    public synchronized long getElapsedMs() {
        long result = accumulatedMs;
        if (running) {
            result += Math.max(0L, now() - lastRunningAtMs);
        }
        return result;
    }

    public synchronized void reset() {
        accumulatedMs = 0L;
        lastRunningAtMs = 0L;
        running = false;
    }

    private static long now() {
        return SystemClock.elapsedRealtime();
    }
}
