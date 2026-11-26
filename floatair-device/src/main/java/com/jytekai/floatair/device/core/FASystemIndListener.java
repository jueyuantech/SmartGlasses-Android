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

    /**
     * 眼镜亮度变化被动上报（自动亮度开启时光感触发）。
     * 对应 SystemInd cmd = "onBrightnessChanged"，data = {"brightness":uint8}。
     */
    default void onBrightnessChanged(int brightness) {
    }

    /**
     * H6 磁吸配件（耳机等）插拔被动上报。
     * 对应 SystemInd cmd = "onAttachmentTypeChanged"，data = {"attachmentSide":uint8,"attachmentType":uint8}。
     * attachmentSide: 0=主侧(右) 1=从侧(左)；attachmentType: 0=无附件 1=眼镜盒 2=外接电源 3=扬声器(耳机)。
     */
    default void onAttachmentStateChanged(int attachmentSide, int attachmentType) {
    }
}
