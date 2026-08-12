package com.jueyuantech.glasses.scene.translate;

import android.os.SystemClock;

import androidx.annotation.NonNull;

import com.jueyuantech.glasses.util.MmkvUtil;

public final class TranslateDebugGate {
    private static final String MMKV_TRANSLATE_DEBUG_ENABLED_KEY = "translateDebugEnabled";
    private static final boolean DEBUG_DEFAULT = false;
    private static final int REQUIRED_TAP_COUNT = 10;
    private static final long TAP_INTERVAL_MS = 2000L;

    private TranslateDebugGate() {
    }

    public static boolean isEnabled() {
        return (boolean) MmkvUtil.decode(MMKV_TRANSLATE_DEBUG_ENABLED_KEY, DEBUG_DEFAULT);
    }

    public static boolean toggle() {
        boolean enabled = !isEnabled();
        MmkvUtil.encode(MMKV_TRANSLATE_DEBUG_ENABLED_KEY, enabled);
        return enabled;
    }

    public static final class TapCounter {
        private int tapCount;
        private long lastTapTimeMs;

        public boolean onTap() {
            long now = SystemClock.uptimeMillis();
            if (now - lastTapTimeMs <= TAP_INTERVAL_MS) {
                tapCount++;
            } else {
                tapCount = 1;
            }
            lastTapTimeMs = now;
            if (tapCount < REQUIRED_TAP_COUNT) {
                return false;
            }
            reset();
            return true;
        }

        public void reset() {
            tapCount = 0;
            lastTapTimeMs = 0L;
        }
    }
}
