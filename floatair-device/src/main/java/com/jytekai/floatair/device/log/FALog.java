package com.jytekai.floatair.device.log;

import android.util.Log;

public final class FALog {
    private static final String TAG = "FALog";
    private static volatile boolean enabled = true;

    private FALog() {
    }

    public static void setEnabled(boolean enabled) {
        FALog.enabled = enabled;
    }

    public static boolean isEnabled() {
        return enabled;
    }

    public static void d(String tag, String message) {
        if (enabled) {
            Log.d(TAG, prefix(tag, message));
        }
    }

    public static void i(String tag, String message) {
        if (enabled) {
            Log.i(TAG, prefix(tag, message));
        }
    }

    public static void w(String tag, String message) {
        if (enabled) {
            Log.w(TAG, prefix(tag, message));
        }
    }

    public static void e(String tag, String message) {
        if (enabled) {
            Log.e(TAG, prefix(tag, message));
        }
    }

    private static String prefix(String tag, String message) {
        return "[" + tag + "] " + String.valueOf(message);
    }
}
