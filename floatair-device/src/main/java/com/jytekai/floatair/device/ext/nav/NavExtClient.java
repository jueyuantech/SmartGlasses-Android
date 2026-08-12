package com.jytekai.floatair.device.ext.nav;

import androidx.annotation.Nullable;

import com.jueyuantech.venussdk.VNConstant;
import com.jueyuantech.venussdk.bean.VNNavInfo;
import com.jytekai.floatair.device.api.FloatairApp;
import com.jytekai.floatair.device.api.FloatairAppCallback;
import com.jytekai.floatair.device.core.runtime.biz.FABizPayload;
import com.jytekai.floatair.device.ext.FAAppTransport;
import com.jytekai.floatair.device.ext.FAExtAppClient;

public class NavExtClient {
    public static final String CMD_UPDATE_NAV = "updateNav";

    private static final String APP_NAME = "nav";
    private static final FloatairApp NAV_APP = new FloatairApp(VNConstant.View.MAP, APP_NAME);

    public interface Listener {
        default void onPayload(FABizPayload payload) {
        }
    }

    public interface RequestCallback<T> {
        default void onDelivered() {
        }

        void onSuccess(@Nullable T data);

        void onError(int code, String message);
    }

    private final FAExtAppClient appClient;

    public NavExtClient(FAAppTransport appTransport) {
        this.appClient = new FAExtAppClient(appTransport, NAV_APP);
    }

    public boolean register(@Nullable Listener listener) {
        if (listener == null) {
            return false;
        }
        return appClient.register(new FloatairAppCallback() {
            @Override
            public void onPayload(FloatairApp app, FABizPayload payload) {
                listener.onPayload(payload);
            }
        });
    }

    public void unregister() {
        appClient.unregister();
    }

    public boolean isRegistered() {
        return appClient.isRegistered();
    }

    public void sendUpdateNav(@Nullable VNNavInfo navInfo, @Nullable RequestCallback<Object> callback) {
        if (navInfo == null) {
            if (callback != null) {
                callback.onError(-1, "navInfo is null");
            }
            return;
        }
        boolean sent = appClient.sendBizPacketUnreliable(null, CMD_UPDATE_NAV, navInfo);
        if (callback == null) {
            return;
        }
        if (sent) {
            callback.onDelivered();
            callback.onSuccess(null);
        } else {
            callback.onError(-1, "send updateNav failed");
        }
    }
}

