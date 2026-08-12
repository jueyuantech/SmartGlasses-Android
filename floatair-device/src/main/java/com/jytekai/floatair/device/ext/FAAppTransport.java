package com.jytekai.floatair.device.ext;

import androidx.annotation.Nullable;

import com.jytekai.floatair.device.api.FloatairApp;
import com.jytekai.floatair.device.api.FloatairAppCallback;
import com.jytekai.floatair.device.api.FloatairAppHandle;
import com.jytekai.floatair.device.api.FloatairRequestCallback;
import com.jytekai.floatair.device.core.runtime.biz.FABizPayload;

public interface FAAppTransport {
    void sendBizRequest(int appId,
                        @Nullable String biz,
                        String cmd,
                        @Nullable Object data,
                        @Nullable FloatairRequestCallback<FABizPayload> callback);

    boolean sendBizPacketUnreliable(int appId,
                                    @Nullable String biz,
                                    String cmd,
                                    @Nullable Object data);

    @Nullable
    FloatairAppHandle registerApp(FloatairApp appSpec, @Nullable FloatairAppCallback callback);
}
