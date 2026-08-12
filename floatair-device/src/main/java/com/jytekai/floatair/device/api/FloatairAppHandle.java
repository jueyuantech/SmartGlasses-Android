package com.jytekai.floatair.device.api;

import com.jytekai.floatair.device.core.runtime.biz.FABizPayload;

public interface FloatairAppHandle {
    FloatairApp getApp();

    boolean isActive();

    void unregister();

    void sendBizRequest(String biz, String cmd, Object data, FloatairRequestCallback<FABizPayload> callback);
}
