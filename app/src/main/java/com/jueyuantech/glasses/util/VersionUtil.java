package com.jueyuantech.glasses.util;

import android.text.TextUtils;

import androidx.annotation.Nullable;

import com.jueyuantech.glasses.net.bean.v1.LatestFwInfoV1;

public class VersionUtil {

    private VersionUtil() {
    }

    public static String formatVersion(@Nullable String version, boolean showFull) {
        if (TextUtils.isEmpty(version) || showFull) {
            return version;
        }
        String[] parts = version.split("-");
        if (parts.length >= 2) {
            return parts[0] + "-" + parts[1];
        }
        return version;
    }

    public static String formatFwInfoVersion(@Nullable LatestFwInfoV1 fwInfo, boolean showFull) {
        if (fwInfo == null) {
            return "";
        }
        return formatVersion(fwInfo.getVerName(), showFull);
    }
}
