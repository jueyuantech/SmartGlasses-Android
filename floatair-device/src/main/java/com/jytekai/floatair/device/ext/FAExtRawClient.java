package com.jytekai.floatair.device.ext;

import com.jytekai.floatair.device.api.FloatairApp;
import com.jytekai.floatair.device.api.FloatairAppCallback;
import com.jytekai.floatair.device.api.FloatairAppHandle;
import com.jytekai.floatair.device.api.FloatairRequestCallback;
import com.jytekai.floatair.device.core.FAErrorCodes;
import com.jytekai.floatair.device.core.runtime.FAH6Runtime;
import com.jytekai.floatair.device.core.runtime.FAH6AppRegistry;
import com.jytekai.floatair.device.core.runtime.biz.FABizEnvelope;
import com.jytekai.floatair.device.core.runtime.biz.FABizPayload;
import com.jytekai.floatair.device.core.runtime.biz.FABizSessionCallback;
import com.jytekai.floatair.device.ext.prompter.PrompterExtClient;

public class FAExtRawClient implements FAAppTransport {
    private final FAH6Runtime runtime;

    public FAExtRawClient(FAH6Runtime runtime) {
        this.runtime = runtime;
    }

    public void sendBizRequest(int appId, String biz, String cmd, Object data, FABizSessionCallback callback) {
        runtime.sendBizRequest(appId, biz, cmd, data, callback);
    }

    @Override
    public void sendBizRequest(int appId, String biz, String cmd, Object data, FloatairRequestCallback<FABizPayload> callback) {
        runtime.sendBizRequest(appId, biz, cmd, data, new FABizSessionCallback() {
            @Override
            public void onDelivered() {
                if (callback != null) {
                    callback.onDelivered();
                }
            }

            @Override
            public void onSuccess(FABizEnvelope envelope) {
                if (callback == null) {
                    return;
                }
                FABizPayload payload = envelopeToPayload(envelope);
                if (payload != null) {
                    callback.onSuccess(payload);
                } else {
                    callback.onError(FAErrorCodes.BIZ_RESPONSE_ERROR, "H6 biz payload is empty");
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

    @Override
    public boolean sendBizPacketUnreliable(int appId, String biz, String cmd, Object data) {
        return runtime.sendBizPacketUnreliable(appId, biz, cmd, data);
    }

    @Override
    public FloatairAppHandle registerApp(FloatairApp appSpec, FloatairAppCallback callback) {
        if (appSpec == null) {
            return null;
        }
        FAH6AppRegistry.RegisteredApp registeredApp = runtime.registerApp(appSpec, callback);
        if (registeredApp == null) {
            return null;
        }
        return new RuntimeFloatairAppHandle(runtime, registeredApp);
    }

    public FAExtAppClient app(FloatairApp appSpec) {
        return new FAExtAppClient(this, appSpec);
    }

    public PrompterExtClient prompter() {
        return new PrompterExtClient(this);
    }

    public void unregisterApp(int appId) {
        runtime.unregisterApp(appId);
    }

    public void sendBizPacketDirect(int linkType, FABizEnvelope envelope) {
        runtime.sendBizPacketDirect(linkType, envelope);
    }

    private static FABizPayload envelopeToPayload(FABizEnvelope envelope) {
        if (envelope == null || envelope.getPayload() == null) {
            return null;
        }
        FABizEnvelope.Payload source = envelope.getPayload();
        FABizPayload payload = new FABizPayload();
        payload.setSeq(source.getSeq());
        payload.setType(source.getType());
        payload.setBiz(source.getBiz());
        payload.setCmd(source.getCmd());
        payload.setData(source.getData());
        return payload;
    }

    private static final class RuntimeFloatairAppHandle implements FloatairAppHandle {
        private final FAH6Runtime runtime;
        private final FAH6AppRegistry.RegisteredApp registeredApp;

        private RuntimeFloatairAppHandle(FAH6Runtime runtime, FAH6AppRegistry.RegisteredApp registeredApp) {
            this.runtime = runtime;
            this.registeredApp = registeredApp;
        }

        @Override
        public FloatairApp getApp() {
            return registeredApp.getAppSpec();
        }

        @Override
        public boolean isActive() {
            FloatairApp app = getApp();
            return app != null && runtime.isAppActive(app.getId(), registeredApp);
        }

        @Override
        public void unregister() {
            FloatairApp app = getApp();
            if (app != null) {
                runtime.unregisterApp(app.getId(), registeredApp);
            }
        }

        @Override
        public void sendBizRequest(String biz, String cmd, Object data, FloatairRequestCallback<FABizPayload> callback) {
            FloatairApp app = getApp();
            if (app == null || !isActive()) {
                if (callback != null) {
                    callback.onError(FAErrorCodes.BIZ_UNKNOWN_ERROR, "Floatair app handle is inactive");
                }
                return;
            }
            runtime.sendBizRequest(app.getId(), biz, cmd, data, new FABizSessionCallback() {
                @Override
                public void onDelivered() {
                    if (callback != null) {
                        callback.onDelivered();
                    }
                }

                @Override
                public void onSuccess(FABizEnvelope envelope) {
                    if (callback == null) {
                        return;
                    }
                    FABizPayload payload = envelopeToPayload(envelope);
                    if (payload != null) {
                        callback.onSuccess(payload);
                    } else {
                        callback.onError(FAErrorCodes.BIZ_RESPONSE_ERROR, "H6 biz payload is empty");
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
}
