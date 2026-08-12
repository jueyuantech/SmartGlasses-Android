package com.jytekai.floatair.device.api;

import com.jytekai.floatair.device.core.runtime.biz.FABizPayload;

public interface FloatairAppCallback {
    default void onPayload(FloatairApp app, FABizPayload payload) {
    }

    default void onMessage(FloatairApp app, String message) {
    }
}
