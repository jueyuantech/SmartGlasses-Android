package com.jytekai.floatair.device.core;

import com.jytekai.floatair.device.core.runtime.biz.FABizPayload;

public interface FASystemIndListener {
    default void onSystemPayload(FABizPayload payload) {
    }

    default void onSysStateChanged(int sysState) {
    }

    default void onChargeStateChanged(int chargeState) {
    }

    default void onBatteryChanged(int battery) {
    }

    default void onAssistantOpen() {
    }

    default void onAssistantClose() {
    }

    default void onKeywordSpotting() {
    }

    default void onGuideOpen() {
    }

    default void onGuideClose() {
    }

    default void onViewChanged(int viewId, String viewName) {
    }

    default void onTouchEvent(int event) {
    }
}
