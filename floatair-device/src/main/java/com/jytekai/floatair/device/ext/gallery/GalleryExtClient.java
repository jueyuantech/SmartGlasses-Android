package com.jytekai.floatair.device.ext.gallery;

import androidx.annotation.Nullable;

import com.jueyuantech.venussdk.VNConstant;
import com.jueyuantech.venussdk.bean.VNFile;
import com.jytekai.floatair.device.api.FloatairApp;
import com.jytekai.floatair.device.api.FloatairAppCallback;
import com.jytekai.floatair.device.api.FloatairRequestCallback;
import com.jytekai.floatair.device.core.runtime.biz.FABizPayload;
import com.jytekai.floatair.device.ext.FAAppTransport;
import com.jytekai.floatair.device.ext.FAExtAppClient;

public class GalleryExtClient {
    public static final String CMD_SET_GALLERY_FILE = "setGalleryFile";

    private static final String APP_NAME = "gallery";
    private static final FloatairApp GALLERY_APP =
            new FloatairApp(VNConstant.View.GALLERY, APP_NAME);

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

    public GalleryExtClient(FAAppTransport appTransport) {
        this.appClient = new FAExtAppClient(appTransport, GALLERY_APP);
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

    public void sendSetGalleryFile(@Nullable VNFile vnFile, @Nullable RequestCallback<Object> callback) {
        appClient.sendBizRequest(null, CMD_SET_GALLERY_FILE, vnFile, new FloatairRequestCallback<FABizPayload>() {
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
}
