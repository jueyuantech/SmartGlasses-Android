package com.jueyuantech.glasses.amap;

import com.jueyuantech.glasses.common.Constants;
import com.jueyuantech.glasses.util.MmkvUtil;

/** H6 设备下向远端更新导航信息的方式。 */
public enum NavInfoMode {
    /** 标准模式：沿用 updateNav + VNNavInfo。 */
    STANDARD(Constants.NAV_INFO_MODE_STANDARD),
    /** 增强模式：Deeplum 语义的 setState 三态快照 + setMap 小地图。 */
    ENHANCED(Constants.NAV_INFO_MODE_ENHANCED);

    private final int storeValue;

    NavInfoMode(int storeValue) {
        this.storeValue = storeValue;
    }

    public int storeValue() {
        return storeValue;
    }

    public static NavInfoMode fromStore() {
        return fromStoreValue((int) MmkvUtil.decode(
                Constants.MMKV_NAV_INFO_MODE_KEY,
                Constants.NAV_INFO_MODE_DEFAULT));
    }

    public static NavInfoMode fromStoreValue(int storeValue) {
        return ENHANCED.storeValue == storeValue ? ENHANCED : STANDARD;
    }
}
