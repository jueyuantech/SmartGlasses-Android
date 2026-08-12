package com.jytekai.floatair.device.ext;

import androidx.annotation.Nullable;

import com.jytekai.floatair.device.api.FloatairApp;
import com.jytekai.floatair.device.api.FloatairAppCallback;
import com.jytekai.floatair.device.api.FloatairAppHandle;
import com.jytekai.floatair.device.api.FloatairRequestCallback;
import com.jytekai.floatair.device.core.runtime.biz.FABizPayload;

public class FAExtAppClient {
    private final FAAppTransport appTransport;
    private final FloatairApp appSpec;

    @Nullable
    private volatile FloatairAppHandle appHandle;
    @Nullable
    private volatile FloatairAppCallback appCallback;

    public FAExtAppClient(FAAppTransport appTransport, FloatairApp appSpec) {
        this.appTransport = appTransport;
        this.appSpec = appSpec;
    }

    public FloatairApp getAppSpec() {
        return appSpec;
    }

    public synchronized boolean register(FloatairAppCallback callback) {
        if (callback == null) {
            return false;
        }
        FloatairAppHandle currentHandle = appHandle;
        if (currentHandle != null && currentHandle.isActive()) {
            return appCallback == callback;
        }
        FloatairAppHandle handle = appTransport.registerApp(appSpec, callback);
        if (handle == null) {
            return false;
        }
        appHandle = handle;
        appCallback = callback;
        return true;
    }

    public synchronized void unregister() {
        FloatairAppHandle handle = appHandle;
        appHandle = null;
        appCallback = null;
        if (handle != null) {
            handle.unregister();
        }
    }

    public boolean isRegistered() {
        FloatairAppHandle handle = appHandle;
        return handle != null && handle.isActive();
    }

    public void sendBizRequest(@Nullable String biz,
                               String cmd,
                               @Nullable Object data,
                               @Nullable FloatairRequestCallback<FABizPayload> callback) {
        appTransport.sendBizRequest(appSpec.getId(), biz, cmd, data, callback);
    }

    public boolean sendBizPacketUnreliable(@Nullable String biz,
                                          String cmd,
                                          @Nullable Object data) {
        return appTransport.sendBizPacketUnreliable(appSpec.getId(), biz, cmd, data);
    }
}
