package com.jytekai.floatair.device.ext.translate;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.jueyuantech.venussdk.VNConstant;
import com.jytekai.floatair.device.api.FloatairApp;
import com.jytekai.floatair.device.api.FloatairAppCallback;
import com.jytekai.floatair.device.api.FloatairRequestCallback;
import com.jytekai.floatair.device.core.runtime.biz.FABizPayload;
import com.jytekai.floatair.device.ext.FAAppTransport;
import com.jytekai.floatair.device.ext.FAExtAppClient;

import java.util.HashMap;
import java.util.Map;

public class TranslateExtClient {
    public static final String CMD_SET_TEXT_MODE = "setTextMode";
    public static final String CMD_SET_TRANS_MODE = "setTransMode";
    public static final String CMD_SET_AUDIO_SOURCE_INDICATOR = "setAudioSourceIndicator";
    public static final String CMD_SET_MIC_DIRECTIONAL = "setMicDirectional";
    public static final String CMD_SET_LANGUAGE_HINT = "setLanguageHint";
    public static final String CMD_SET_TEXT_DIRECTION = "setTextDirection";
    public static final String CMD_SET_STATE = "setState";
    public static final String CMD_UPDATE_STT_INFO = "updateSttInfo";
    public static final String CMD_SET_FONT_CONFIG = "setFontConfig";

    private static final String APP_NAME = "translate";
    private static final FloatairApp TRANSLATE_APP =
            new FloatairApp(VNConstant.View.TRANSLATE, APP_NAME);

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

    public TranslateExtClient(FAAppTransport appTransport) {
        this.appClient = new FAExtAppClient(appTransport, TRANSLATE_APP);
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

    public void sendSetTextMode(int textMode, @Nullable RequestCallback<Object> callback) {
        sendTypedCommand(CMD_SET_TEXT_MODE, wrapConfig("textMode", textMode), callback);
    }

    public void sendSetTransMode(int transMode, @Nullable RequestCallback<Object> callback) {
        sendTypedCommand(CMD_SET_TRANS_MODE, wrapConfig("transMode", transMode), callback);
    }

    public void sendSetAudioSourceIndicator(int audioSourceIndicator, @Nullable RequestCallback<Object> callback) {
        sendTypedCommand(CMD_SET_AUDIO_SOURCE_INDICATOR, wrapConfig("audioSourceIndicator", audioSourceIndicator), callback);
    }

    public void sendSetMicDirectional(int micDirectional, @Nullable RequestCallback<Object> callback) {
        sendTypedCommand(CMD_SET_MIC_DIRECTIONAL, wrapConfig("micDirectional", micDirectional), callback);
    }

    public void sendSetLanguageHint(@Nullable Object languageHint, @Nullable RequestCallback<Object> callback) {
        sendTypedCommand(CMD_SET_LANGUAGE_HINT, wrapConfig("languageHint", languageHint), callback);
    }

    public void sendSetTextDirection(@Nullable Object textDirection, @Nullable RequestCallback<Object> callback) {
        sendTypedCommand(CMD_SET_TEXT_DIRECTION, wrapConfig("textDirection", textDirection), callback);
    }

    public void sendSetState(int state, @Nullable RequestCallback<Object> callback) {
        sendTypedCommand(CMD_SET_STATE, wrapConfig("state", state), callback);
    }

    public boolean sendUpdateSttInfo(@Nullable Object sttInfo) {
        if (sttInfo == null) {
            return false;
        }
        return appClient.sendBizPacketUnreliable(null, CMD_UPDATE_STT_INFO, sttInfo);
    }

    public void sendSetFontConfig(int textSizePx, int rowSpacePx, int wordSpacePx, @Nullable RequestCallback<Object> callback) {
        Map<String, Object> config = new HashMap<>();
        config.put("weight", textSizePx);
        config.put("rowSpace", rowSpacePx);
        config.put("wordSpace", wordSpacePx);
        sendTypedCommand(CMD_SET_FONT_CONFIG, config, callback);
    }

    private void sendTypedCommand(String cmd, @Nullable Object requestData, @Nullable RequestCallback<Object> callback) {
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
