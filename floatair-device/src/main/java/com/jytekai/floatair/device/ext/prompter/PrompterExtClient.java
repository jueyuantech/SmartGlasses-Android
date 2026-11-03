package com.jytekai.floatair.device.ext.prompter;

import androidx.annotation.Nullable;

import com.google.gson.Gson;
import com.jueyuantech.venussdk.VNConstant;
import com.jytekai.floatair.device.api.FloatairApp;
import com.jytekai.floatair.device.api.FloatairAppCallback;
import com.jytekai.floatair.device.api.FloatairRequestCallback;
import com.jytekai.floatair.device.core.runtime.biz.FABizPayload;
import com.jytekai.floatair.device.ext.FAAppTransport;
import com.jytekai.floatair.device.ext.FAExtAppClient;

import java.util.List;

public class PrompterExtClient {
    private static final Gson GSON = new Gson();
    public static final String CMD_SET_FONT_CONFIG = "setFontConfig";
    public static final String CMD_SET_PROMPTER_FILE = "setPrompterFile";
    public static final String CMD_SEEK_TO = "seekTo";
    public static final String CMD_SET_STATE = "setState";
    public static final String CMD_SET_TICK = "setTick";
    public static final String CMD_SET_FILE_LIST_MENU = "setFileListMenu";
    public static final String CMD_GET_TEXT_LAYOUT = "getTextLayout";
    public static final String CMD_ON_MENU_SELECTED = "onMenuSelected";
    public static final String CMD_ON_FILE_LIST_MENU_SELECT = "onFileListMenuSelect";
    public static final String CMD_ON_PROMPTER_RUNNING_DOC = "onPrompterRunningDoc";

    private static final String APP_NAME = "prompter";
    private static final FloatairApp PROMPTER_APP =
            new FloatairApp(VNConstant.View.PROMPTER, APP_NAME);

    public interface Listener {
        default void onTextLayoutAck(GetTextLayoutAckParam ack) {
        }

        default void onMenuSelected(OnMenuSelectedPayload selection) {
        }

        default void onRunningDocChanged(@Nullable String path) {
        }
    }

    public interface RequestCallback<T> {
        default void onDelivered() {
        }

        void onSuccess(@Nullable T data);

        void onError(int code, String message);
    }

    public static class MenuItemPayload {
        public int id;
        public String label;

        public MenuItemPayload(int id, String label) {
            this.id = id;
            this.label = label;
        }
    }

    public static class ShowFileListMenuPayload {
        public int menuId;
        public String title;
        public int itemCount;
        public int defaultItemId;
        public List<MenuItemPayload> items;
    }

    public static class SeekToPayload {
        public int offset;
        public int length;
        public int topMaskHeight;
        public int bottomMaskHeight;
        public int duration;

        public SeekToPayload(int offset, int length, int topMaskHeight, int bottomMaskHeight, int duration) {
            this.offset = offset;
            this.length = length;
            this.topMaskHeight = topMaskHeight;
            this.bottomMaskHeight = bottomMaskHeight;
            this.duration = duration;
        }
    }

    public static class OnMenuSelectedPayload {
        public int menuId;
        public int selectedItemId;
    }

    public static class GetTextLayoutAckParam {
        public int textSizePx;
        public int totalWidthPx;
        public int totalHeightPx;
        public int paddingHorizontalPx;
        public int paddingVerticalPx;
        public int letterSpacePx;
        public int lineSpacePx;
        public boolean breakAll;
    }

    public static class SetStatePayload {
        public int state;

        public SetStatePayload(int state) {
            this.state = state;
        }
    }

    public static class SetTickPayload {
        public int tick;

        public SetTickPayload(int tick) {
            this.tick = tick;
        }
    }

    private final FAExtAppClient appClient;

    public PrompterExtClient(FAAppTransport appTransport) {
        this.appClient = new FAExtAppClient(appTransport, PROMPTER_APP);
    }

    public boolean register(Listener listener) {
        if (listener == null) {
            return false;
        }
        return appClient.register(new FloatairAppCallback() {
            @Override
            public void onPayload(FloatairApp app, FABizPayload payload) {
                if (payload == null) {
                    return;
                }
                if (CMD_GET_TEXT_LAYOUT.equals(payload.getCmd())) {
                    GetTextLayoutAckParam ack = castOrConvert(payload.getData(), GetTextLayoutAckParam.class);
                    if (ack != null) {
                        listener.onTextLayoutAck(ack);
                    }
                    return;
                }
                if (CMD_ON_MENU_SELECTED.equals(payload.getCmd())
                        || CMD_ON_FILE_LIST_MENU_SELECT.equals(payload.getCmd())) {
                    OnMenuSelectedPayload selection = castOrConvert(payload.getData(), OnMenuSelectedPayload.class);
                    if (selection != null) {
                        listener.onMenuSelected(selection);
                    }
                    return;
                }
                if (CMD_ON_PROMPTER_RUNNING_DOC.equals(payload.getCmd())) {
                    listener.onRunningDocChanged(castOrConvert(payload.getData(), String.class));
                }
            }
        });
    }

    public void unregister() {
        appClient.unregister();
    }

    public boolean isRegistered() {
        return appClient.isRegistered();
    }

    public void sendSetFontConfig(Object data, @Nullable RequestCallback<Object> callback) {
        sendTypedCommand(CMD_SET_FONT_CONFIG, data, Object.class, callback);
    }

    public void sendSetPrompterFile(Object data, @Nullable RequestCallback<Object> callback) {
        sendTypedCommand(CMD_SET_PROMPTER_FILE, data, Object.class, callback);
    }

    public void sendSeekTo(Object data, @Nullable RequestCallback<Object> callback) {
        sendTypedCommand(CMD_SEEK_TO, data, Object.class, callback);
    }

    public void sendSetState(Object data, @Nullable RequestCallback<Object> callback) {
        sendTypedCommand(CMD_SET_STATE, data, Object.class, callback);
    }

    public void sendSetTick(Object data, @Nullable RequestCallback<Object> callback) {
        sendTypedCommand(CMD_SET_TICK, data, Object.class, callback);
    }

    public boolean sendSetTickUnreliable(@Nullable SetTickPayload payload) {
        if (payload == null) {
            return false;
        }
        return appClient.sendBizPacketUnreliable(null, CMD_SET_TICK, payload);
    }

    public void sendSetFileListMenu(Object data, @Nullable RequestCallback<Object> callback) {
        sendTypedCommand(CMD_SET_FILE_LIST_MENU, data, Object.class, callback);
    }

    public void requestGetTextLayout(@Nullable RequestCallback<GetTextLayoutAckParam> callback) {
        sendTypedCommand(CMD_GET_TEXT_LAYOUT, null, GetTextLayoutAckParam.class, callback);
    }

    @Nullable
    public static GetTextLayoutAckParam toGetTextLayoutAckParam(@Nullable Object data) {
        return castOrConvert(data, GetTextLayoutAckParam.class);
    }

    @Nullable
    public static OnMenuSelectedPayload toOnMenuSelectedPayload(@Nullable Object data) {
        return castOrConvert(data, OnMenuSelectedPayload.class);
    }

    @Nullable
    public static String toRunningDocPath(@Nullable Object data) {
        return castOrConvert(data, String.class);
    }

    @Nullable
    public static <T> T castOrConvert(@Nullable Object data, Class<T> clazz) {
        if (data == null || clazz == null) {
            return null;
        }
        if (clazz.isInstance(data)) {
            return clazz.cast(data);
        }
        try {
            return GSON.fromJson(GSON.toJsonTree(data), clazz);
        } catch (Exception ignored) {
            return null;
        }
    }

    private <T> void sendTypedCommand(String cmd,
                                      @Nullable Object requestData,
                                      @Nullable Class<T> responseClass,
                                      @Nullable RequestCallback<T> callback) {
        appClient.sendBizRequest(null, cmd, requestData, new FloatairRequestCallback<FABizPayload>() {
            @Override
            public void onDelivered() {
                if (callback != null) {
                    callback.onDelivered();
                }
            }

            @Override
            public void onSuccess(FABizPayload payload) {
                if (callback == null) {
                    return;
                }
                T data = null;
                if (responseClass != null) {
                    data = castOrConvert(payload != null ? payload.getData() : null, responseClass);
                }
                callback.onSuccess(data);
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
