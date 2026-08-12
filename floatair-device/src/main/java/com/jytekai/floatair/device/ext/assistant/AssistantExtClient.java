package com.jytekai.floatair.device.ext.assistant;

import androidx.annotation.Nullable;

import com.jueyuantech.venussdk.VNConstant;
import com.jytekai.floatair.device.api.FloatairApp;
import com.jytekai.floatair.device.api.FloatairAppCallback;
import com.jytekai.floatair.device.core.runtime.biz.FABizPayload;
import com.jytekai.floatair.device.ext.FAAppTransport;
import com.jytekai.floatair.device.ext.FAExtAppClient;

public class AssistantExtClient {
    public static final String CMD_UPDATE_STT_INFO = "updateSttInfo";

    private static final String APP_NAME = "ai";
    private static final FloatairApp AI_APP =
            new FloatairApp(VNConstant.View.AI, APP_NAME);

    public interface Listener {
        default void onPayload(FABizPayload payload) {
        }
    }

    private final FAExtAppClient appClient;

    public AssistantExtClient(FAAppTransport appTransport) {
        this.appClient = new FAExtAppClient(appTransport, AI_APP);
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

    public boolean sendUpdateSttInfo(@Nullable Object sttInfo) {
        if (sttInfo == null) {
            return false;
        }
        return appClient.sendBizPacketUnreliable(null, CMD_UPDATE_STT_INFO, sttInfo);
    }
}

