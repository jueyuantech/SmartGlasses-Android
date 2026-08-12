package com.jytekai.floatair.device.ext.minutes;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.jytekai.floatair.device.api.FloatairApp;
import com.jytekai.floatair.device.api.FloatairAppCallback;
import com.jytekai.floatair.device.api.FloatairRequestCallback;
import com.jytekai.floatair.device.core.runtime.biz.FABizPayload;
import com.jytekai.floatair.device.ext.FAAppTransport;
import com.jytekai.floatair.device.ext.FAExtAppClient;

import java.util.HashMap;
import java.util.Map;

public class MinutesExtClient {
    public static final int APP_ID = 1002;
    public static final String APP_NAME = "recorder";
    public static final String CMD_SET_STATE = "setState";
    public static final String CMD_SET_TICK = "setTick";

    private static final FloatairApp MINUTES_APP = new FloatairApp(APP_ID, APP_NAME);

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

    public MinutesExtClient(@NonNull FAAppTransport appTransport) {
        this.appClient = new FAExtAppClient(appTransport, MINUTES_APP);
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

    public void sendSetState(int state, @Nullable RequestCallback<Object> callback) {
        sendTypedCommand(CMD_SET_STATE, wrapConfig("state", state), callback);
    }

    public void sendSetTick(int tick, @Nullable RequestCallback<Object> callback) {
        sendTypedCommand(CMD_SET_TICK, wrapConfig("tick", tick), callback);
    }

    private void sendTypedCommand(@NonNull String cmd,
                                  @Nullable Object requestData,
                                  @Nullable RequestCallback<Object> callback) {
        appClient.sendBizRequest(null, cmd, requestData, new FloatairRequestCallback<FABizPayload>() {
            @Override
            public void onDelivered() {
                if (callback != null) {
                    callback.onDelivered();
                }
            }

            @Override
            public void onSuccess(FABizPayload payload) {
                if (callback != null) {
                    callback.onSuccess(payload != null ? payload.getData() : null);
                }
            }

            @Override
            public void onError(int code, String message) {
                if (callback != null) {
                    callback.onError(code, message);
                }
            }
        });
    }

    @NonNull
    private static Map<String, Object> wrapConfig(@NonNull String key, @Nullable Object value) {
        Map<String, Object> config = new HashMap<>();
        config.put(key, value);
        return config;
    }
}
