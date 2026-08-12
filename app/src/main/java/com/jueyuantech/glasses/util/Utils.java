package com.jueyuantech.glasses.util;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.TimeZone;

public class Utils {

    private static final SimpleDateFormat sdf_p = new SimpleDateFormat("yyy-MM-dd HH:mm:ss.SSS");
    private static final SimpleDateFormat sdf = new SimpleDateFormat("yyy-MM-dd HH:mm:ss");

    public static String getCurrentTimeStr() {
        return sdf.format(new Date());
    }

    public static String getTimeStr(long timestamp) {
        return sdf.format(new Date(timestamp));
    }

    public static String formatFileSize(long size) {
        if (size < 1024) {
            return size + " B";
        } else if (size < 1024 * 1024) {
            return String.format("%.1f KB", size / 1024.0);
        } else if (size < 1024 * 1024 * 1024) {
            return String.format("%.1f MB", size / (1024.0 * 1024.0));
        } else {
            return String.format("%.1f GB", size / (1024.0 * 1024.0 * 1024.0));
        }
    }

    public static long getTimezoneOffsetTimestampSeconds() {
        long nowMs = System.currentTimeMillis();
        int offsetMs = TimeZone.getDefault().getOffset(nowMs);
        return Math.floorDiv(nowMs + offsetMs, 1000L);
    }
}
