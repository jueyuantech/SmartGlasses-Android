package com.jueyuantech.glasses.amap.sync;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.jueyuantech.glasses.device.DeviceManager;
import com.jueyuantech.venussdk.bean.VNDeviceInfo;

/** 统一解析导航实际生效模式，收口白名单能力与用户设置。 */
public final class NavModeResolver {

    private static final DeviceSignature[] ENHANCED_ONLY_DEVICES = new DeviceSignature[]{
            new DeviceSignature("JYTek", "H6", "jytek")
    };

    private NavModeResolver() {
    }

    @NonNull
    public static NavInfoMode resolveEffectiveMode() {
        return resolveEffectiveMode(DeviceManager.getInstance().getDeviceInfo());
    }

    @NonNull
    public static NavInfoMode resolveEffectiveMode(@Nullable VNDeviceInfo deviceInfo) {
        if (isEnhancedOnlyDevice(deviceInfo)) {
            return NavInfoMode.ENHANCED;
        }
        return NavInfoMode.fromStore();
    }

    public static boolean isEnhancedOnlyDevice() {
        return isEnhancedOnlyDevice(DeviceManager.getInstance().getDeviceInfo());
    }

    public static boolean isEnhancedOnlyDevice(@Nullable VNDeviceInfo deviceInfo) {
        if (deviceInfo == null) {
            return false;
        }
        for (DeviceSignature candidate : ENHANCED_ONLY_DEVICES) {
            if (candidate.matches(deviceInfo.getManufacturer(), deviceInfo.getModel(), deviceInfo.getEdition())) {
                return true;
            }
        }
        return false;
    }

    private static final class DeviceSignature {
        private final String manufacturer;
        private final String model;
        private final String edition;

        private DeviceSignature(String manufacturer, String model, String edition) {
            this.manufacturer = manufacturer;
            this.model = model;
            this.edition = edition;
        }

        private boolean matches(@Nullable String manufacturer, @Nullable String model, @Nullable String edition) {
            return this.manufacturer.equals(manufacturer)
                    && this.model.equals(model)
                    && this.edition.equals(edition);
        }
    }
}
