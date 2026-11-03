package com.jueyuantech.glasses.common;

import com.jueyuantech.glasses.util.MmkvUtil;

public final class ScreenCastGate {

    private ScreenCastGate() {
    }

    public static boolean isEnabled() {
        return (boolean) MmkvUtil.decode(
                Constants.MMKV_SCREEN_CAST_ENABLED_KEY,
                Constants.SCREEN_CAST_ENABLED_DEFAULT
        );
    }

    public static boolean toggle() {
        boolean enabled = !isEnabled();
        setEnabled(enabled);
        return enabled;
    }

    public static void setEnabled(boolean enabled) {
        MmkvUtil.encode(Constants.MMKV_SCREEN_CAST_ENABLED_KEY, enabled);
    }
}
