package com.jueyuantech.glasses;

import android.text.TextUtils;

import com.google.gson.Gson;
import com.jueyuantech.glasses.device.DeviceManager;
import com.jueyuantech.glasses.util.LogUtil;
import com.jueyuantech.glasses.util.MmkvUtil;
import com.jueyuantech.venussdk.bean.VNDeviceInfo;

import java.util.Collections;
import java.util.HashSet;
import java.util.Set;

public final class FirmwareUpdateNoticeManager {

    private static final String KEY_HAS_NEW_PREFIX = "fw_update_has_new_";
    private static final String KEY_LAST_CHECK_PREFIX = "fw_update_last_check_";
    private static final long CHECK_INTERVAL_MS = 12L * 60L * 60L * 1000L;
    private static final Gson GSON = new Gson();
    private static final Set<String> IN_FLIGHT_SN_SET =
            Collections.synchronizedSet(new HashSet<String>());

    private FirmwareUpdateNoticeManager() {
    }

    public static void checkForCurrentDeviceIfNeeded() {
        if (!DeviceManager.getInstance().isBound() || !UserManager.getInstance().hasToken()) {
            return;
        }

        VNDeviceInfo deviceInfo = DeviceManager.getInstance().getDeviceInfo();
        if (deviceInfo == null) {
            return;
        }

        final String sn = getDeviceSn(deviceInfo);
        if (TextUtils.isEmpty(sn)) {
            LogUtil.i("skip fw startup check: sn empty");
            return;
        }

        long lastCheckTime = MmkvUtil.decodeLong(getLastCheckKey(sn));
        if (lastCheckTime > 0L && System.currentTimeMillis() - lastCheckTime < CHECK_INTERVAL_MS) {
            return;
        }

        if (!IN_FLIGHT_SN_SET.add(sn)) {
            return;
        }

        // TODO backend service

    }

    public static boolean hasNewVersionForCurrentDevice() {
        VNDeviceInfo deviceInfo = DeviceManager.getInstance().getDeviceInfo();
        String sn = getDeviceSn(deviceInfo);
        if (TextUtils.isEmpty(sn)) {
            return false;
        }
        return MmkvUtil.decodeBoolean(getHasNewKey(sn));
    }

    public static void updateCurrentDeviceHasNewVersion(boolean hasNewVersion) {
        VNDeviceInfo deviceInfo = DeviceManager.getInstance().getDeviceInfo();
        String sn = getDeviceSn(deviceInfo);
        if (TextUtils.isEmpty(sn)) {
            return;
        }
        MmkvUtil.encode(getHasNewKey(sn), hasNewVersion);
    }

    public static void ignoreCurrentDeviceNewVersion() {
        VNDeviceInfo deviceInfo = DeviceManager.getInstance().getDeviceInfo();
        String sn = getDeviceSn(deviceInfo);
        if (TextUtils.isEmpty(sn)) {
            return;
        }
        MmkvUtil.encode(getHasNewKey(sn), false);
        MmkvUtil.encode(getLastCheckKey(sn), System.currentTimeMillis());
    }

    private static String getDeviceSn(VNDeviceInfo deviceInfo) {
        return deviceInfo == null ? "" : deviceInfo.getSn();
    }

    private static String getHasNewKey(String sn) {
        return KEY_HAS_NEW_PREFIX + sn;
    }

    private static String getLastCheckKey(String sn) {
        return KEY_LAST_CHECK_PREFIX + sn;
    }
}
