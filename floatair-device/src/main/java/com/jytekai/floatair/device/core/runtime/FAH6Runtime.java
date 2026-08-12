package com.jytekai.floatair.device.core.runtime;

import android.os.Handler;
import android.os.Looper;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.jueyuantech.venussdk.cb.VNRawSendCallback;
import com.jueyuantech.venussdk.listener.VNRawReceiver;
import com.jytekai.floatair.device.api.FloatairApp;
import com.jytekai.floatair.device.api.FloatairAppCallback;
import com.jytekai.floatair.device.core.FAErrorCodes;
import com.jytekai.floatair.device.core.runtime.biz.FABizCodec;
import com.jytekai.floatair.device.core.runtime.biz.FABizConstants;
import com.jytekai.floatair.device.core.runtime.biz.FABizEnvelope;
import com.jytekai.floatair.device.core.runtime.biz.FABizPayload;
import com.jytekai.floatair.device.core.runtime.biz.FABizSessionCallback;
import com.jytekai.floatair.device.core.runtime.biz.FABizSessionManager;
import com.jytekai.floatair.device.log.FALog;

import java.util.Collection;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;

public class FAH6Runtime {
    private static final String TAG = "FAH6Runtime";
    private static final ObjectMapper LOG_MAPPER = new ObjectMapper();
    private static final int BIZ_HANDSHAKE_TIMEOUT_RETRY_DELAY_MS = 200;
    private static final int BIZ_HANDSHAKE_RETRY_DELAY_MS = 3000;
    private static final int DEFAULT_LINK_TIMEOUT_MS = 2000;
    private static final int DEFAULT_BIZ_TIMEOUT_MS = 5000;

    private final FASdkBridge sdkBridge;
    private final FAH6AppRegistry appRegistry;
    private final FABizCodec bizCodec = new FABizCodec();
    private final FABizSessionManager bizSessionManager = new FABizSessionManager();
    private final AtomicInteger bizSeqCounter = new AtomicInteger();
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final List<FAH6RuntimeListener> listeners = new CopyOnWriteArrayList<>();
    private final Object runtimeLock = new Object();

    private volatile FARuntimeState runtimeState =
            new FARuntimeState(FARuntimeState.ConnectionStage.DISCONNECTED, System.currentTimeMillis());

    private int runtimeGeneration = 0;
    private boolean bizHandshakeInFlight = false;
    private boolean started = false;

    private final Runnable bizHandshakeRunnable = new Runnable() {
        @Override
        public void run() {
            attemptBizHandshake();
        }
    };

    private final VNRawReceiver rawReceiver = new VNRawReceiver() {
        @Override
        public void onRawBytes(int linkType, int sid, byte[] payloadBytes) {
            for (FAH6RuntimeListener listener : listeners) {
                listener.onRawPacketReceived(linkType, sid, payloadBytes);
            }
            if (linkType == FABizConstants.MSG_TYPE_DATA_UNRELIABLE
                    || linkType == FABizConstants.MSG_TYPE_DATA_RELIABLE) {
                try {
                    FABizEnvelope envelope = bizCodec.decode(payloadBytes);
                    if (bizSessionManager.dispatch(envelope)) {
                        return;
                    }
                    handleIncomingBizReport(envelope);
                } catch (Exception e) {
                    FALog.w(TAG, "decode biz packet failed: " + e.getMessage());
                }
            }
        }
    };

    public FAH6Runtime() {
        this(new FAVenusSdkBridge());
    }

    public FAH6Runtime(FASdkBridge sdkBridge) {
        this.sdkBridge = sdkBridge;
        this.appRegistry = new FAH6AppRegistry();
    }

    public void start(Collection<FloatairApp> appSpecs) {
        cancelBizHandshake();
        started = true;
        sdkBridge.setRawReceiver(rawReceiver);
        appRegistry.registerAll(appSpecs);
        if (sdkBridge.isConnected()) {
            onLinkConnected();
            beginBizHandshake();
        } else {
            updateState(FARuntimeState.ConnectionStage.DISCONNECTED);
        }
        FALog.i(TAG, "runtime started");
    }

    public void stop() {
        started = false;
        cancelBizHandshake();
        appRegistry.clear();
        bizSessionManager.clear();
        sdkBridge.setRawReceiver(null);
        updateState(FARuntimeState.ConnectionStage.DISCONNECTED);
        FALog.i(TAG, "runtime stopped");
    }

    public void addListener(FAH6RuntimeListener listener) {
        if (listener != null) {
            listeners.add(listener);
            listener.onRuntimeStateChanged(runtimeState);
        }
    }

    public void removeListener(FAH6RuntimeListener listener) {
        listeners.remove(listener);
    }

    public FARuntimeState getRuntimeState() {
        return runtimeState;
    }

    public FAH6AppRegistry getAppRegistry() {
        return appRegistry;
    }

    public FABizCodec getBizCodec() {
        return bizCodec;
    }

    public FAH6AppRegistry.RegisteredApp registerApp(FloatairApp appSpec, FloatairAppCallback callback) {
        return appRegistry.register(appSpec, callback);
    }

    public void unregisterApp(int appId) {
        appRegistry.unregister(appId);
    }

    public boolean unregisterApp(int appId, FAH6AppRegistry.RegisteredApp registeredApp) {
        return appRegistry.unregister(appId, registeredApp);
    }

    public boolean isAppActive(int appId, FAH6AppRegistry.RegisteredApp registeredApp) {
        return appRegistry.isActive(appId, registeredApp);
    }

    public void onLinkConnected() {
        updateState(FARuntimeState.ConnectionStage.LINK_CONNECTED);
    }

    public void onBizHandshaking() {
        updateState(FARuntimeState.ConnectionStage.BIZ_HANDSHAKING);
    }

    public void onBizReady() {
        updateState(FARuntimeState.ConnectionStage.BIZ_READY);
    }

    public void onDisconnected() {
        started = false;
        cancelBizHandshake();
        updateState(FARuntimeState.ConnectionStage.DISCONNECTED);
    }

    public void beginBizHandshake() {
        synchronized (runtimeLock) {
            runtimeGeneration++;
            bizHandshakeInFlight = false;
        }
        FALog.i(TAG, "begin biz handshake generation=" + runtimeGeneration
                + " started=" + started
                + " connected=" + sdkBridge.isConnected());
        handler.removeCallbacks(bizHandshakeRunnable);
        handler.post(bizHandshakeRunnable);
    }

    public void sendRaw(int linkType, byte[] payload, int timeoutMs) {
        sdkBridge.sendRaw(linkType, payload, timeoutMs, new VNRawSendCallback() {
            @Override
            public void onDelivered() {
                notifyLinkSendStatus(linkType, FARuntimeState.LinkSendStatus.DELIVERED, 0, null);
            }

            @Override
            public void onTimeout() {
                notifyLinkSendStatus(linkType, FARuntimeState.LinkSendStatus.TIMEOUT, 0, "Link Timeout");
            }

            @Override
            public void onError(int code, String msg) {
                notifyLinkSendStatus(linkType, FARuntimeState.LinkSendStatus.ERROR, code, msg);
            }
        });
    }

    public void sendBizRequest(int appId, String biz, String cmd, Object data, FABizSessionCallback callback) {
        sendBizRequest(appId, biz, cmd, data, DEFAULT_BIZ_TIMEOUT_MS, callback);
    }

    public boolean sendBizPacketUnreliable(int appId, String biz, String cmd, Object data) {
        int seq = nextBizSeq();
        FABizEnvelope.Payload payload = new FABizEnvelope.Payload();
        payload.setSeq(seq);
        payload.setType(FABizConstants.MSG_TYPE_DATA_UNRELIABLE);
        payload.setBiz(biz);
        payload.setCmd(cmd);
        payload.setData(data);

        FABizEnvelope envelope = new FABizEnvelope();
        envelope.setId(appId);
        envelope.setPayload(payload);

        FALog.i(TAG, "send unreliable biz packet " + describeEnvelope(envelope));
        logEnvelopeDump("send unreliable biz packet payload", envelope);
        try {
            byte[] payloadBytes = bizCodec.encode(envelope);
            notifyOutgoingBizData(envelope, payloadBytes);
            sdkBridge.sendRawDirect(FABizConstants.MSG_TYPE_DATA_UNRELIABLE, payloadBytes);
            return true;
        } catch (Exception e) {
            FALog.w(TAG, "send unreliable biz packet failed " + describeEnvelope(envelope) + " error=" + e.getMessage());
            return false;
        }
    }

    public void sendBizRequest(int appId, String biz, String cmd, Object data, int bizTimeoutMs, FABizSessionCallback callback) {
        int seq = nextBizSeq();
        FABizEnvelope envelope = FABizEnvelope.createReliableRequest(appId, seq, biz, cmd, data);
        FALog.i(TAG, "send biz request " + describeEnvelope(envelope));
        logEnvelopeDump("send biz request payload", envelope);
        final byte[] payloadBytes;
        try {
            payloadBytes = bizCodec.encode(envelope);
        } catch (Exception e) {
            FALog.w(TAG, "encode biz request failed " + describeEnvelope(envelope) + " error=" + e.getMessage());
            if (callback != null) {
                callback.onError(FAErrorCodes.BIZ_UNKNOWN_ERROR, "Encode biz envelope failed: " + e.getMessage());
            }
            return;
        }
        notifyOutgoingBizData(envelope, payloadBytes);

        if (callback != null) {
            bizSessionManager.startTransaction(envelope, callback, bizTimeoutMs);
        }
        sdkBridge.sendRaw(FABizConstants.MSG_TYPE_DATA_RELIABLE, payloadBytes, DEFAULT_LINK_TIMEOUT_MS, new VNRawSendCallback() {
            @Override
            public void onDelivered() {
                notifyLinkSendStatus(FABizConstants.MSG_TYPE_DATA_RELIABLE, FARuntimeState.LinkSendStatus.DELIVERED, 0, null);
                if (callback != null) {
                    bizSessionManager.notifyDelivered(seq);
                }
            }

            @Override
            public void onTimeout() {
                notifyLinkSendStatus(FABizConstants.MSG_TYPE_DATA_RELIABLE, FARuntimeState.LinkSendStatus.TIMEOUT, 0, "Link Timeout");
                if (callback != null) {
                    bizSessionManager.notifyError(seq, FAErrorCodes.LINK_TIMEOUT, "Link Timeout");
                }
            }

            @Override
            public void onError(int code, String msg) {
                notifyLinkSendStatus(FABizConstants.MSG_TYPE_DATA_RELIABLE, FARuntimeState.LinkSendStatus.ERROR, code, msg);
                if (callback != null) {
                    bizSessionManager.notifyError(seq, code, msg);
                }
            }
        });
    }

    public void sendBizPacketDirect(int linkType, FABizEnvelope envelope) {
        if (envelope == null) {
            return;
        }
        try {
            byte[] payloadBytes = bizCodec.encode(envelope);
            FALog.i(TAG, "send direct biz packet linkType=" + payloadTypeToName(linkType) + " " + describeEnvelope(envelope));
            logEnvelopeDump("send direct biz packet payload", envelope);
            notifyOutgoingBizData(envelope, payloadBytes);
            sdkBridge.sendRawDirect(linkType, payloadBytes);
        } catch (Exception e) {
            FALog.w(TAG, "send direct biz packet failed " + describeEnvelope(envelope) + " error=" + e.getMessage());
        }
    }

    private void attemptBizHandshake() {
        if (!started || !sdkBridge.isConnected()) {
            FALog.d(TAG, "skip biz handshake started=" + started + " connected=" + sdkBridge.isConnected());
            return;
        }

        final int generation;
        synchronized (runtimeLock) {
            if (runtimeState.getConnectionStage() == FARuntimeState.ConnectionStage.BIZ_READY || bizHandshakeInFlight) {
                FALog.d(TAG, "skip biz handshake stage=" + runtimeState.getConnectionStage()
                        + " inFlight=" + bizHandshakeInFlight);
                return;
            }
            bizHandshakeInFlight = true;
            generation = runtimeGeneration;
        }

        onBizHandshaking();
        FALog.i(TAG, "send biz handshake");
        sendBizRequest(0, "SystemControl", "sendHandshake", null, DEFAULT_BIZ_TIMEOUT_MS, new FABizSessionCallback() {
            @Override
            public void onSuccess(FABizEnvelope envelope) {
                synchronized (runtimeLock) {
                    if (generation != runtimeGeneration) {
                        return;
                    }
                    bizHandshakeInFlight = false;
                }
                FALog.i(TAG, "biz handshake succeed");
                onBizReady();
            }

            @Override
            public void onError(int code, String msg) {
                synchronized (runtimeLock) {
                    if (generation != runtimeGeneration) {
                        return;
                    }
                    bizHandshakeInFlight = false;
                }
                long delayMs = (code == FAErrorCodes.LINK_TIMEOUT || code == FAErrorCodes.BIZ_TIMEOUT)
                        ? BIZ_HANDSHAKE_TIMEOUT_RETRY_DELAY_MS
                        : BIZ_HANDSHAKE_RETRY_DELAY_MS;
                FALog.w(TAG, "biz handshake failed code=" + code + " msg=" + msg + " retry=" + delayMs);
                scheduleBizHandshakeRetry(generation, delayMs);
            }
        });
    }

    private void scheduleBizHandshakeRetry(int generation, long delayMs) {
        synchronized (runtimeLock) {
            if (generation != runtimeGeneration || !started) {
                FALog.d(TAG, "skip biz handshake retry generation=" + generation
                        + " runtimeGeneration=" + runtimeGeneration
                        + " started=" + started);
                return;
            }
        }
        FALog.i(TAG, "schedule biz handshake retry generation=" + generation + " delayMs=" + delayMs);
        handler.removeCallbacks(bizHandshakeRunnable);
        handler.postDelayed(bizHandshakeRunnable, Math.max(0, delayMs));
    }

    private void cancelBizHandshake() {
        synchronized (runtimeLock) {
            runtimeGeneration++;
            bizHandshakeInFlight = false;
        }
        handler.removeCallbacks(bizHandshakeRunnable);
    }

    private void notifyLinkSendStatus(int linkType, FARuntimeState.LinkSendStatus status, int code, String message) {
        for (FAH6RuntimeListener listener : listeners) {
            listener.onLinkSendStatus(linkType, status, code, message);
        }
    }

    private void notifyOutgoingBizData(FABizEnvelope envelope, byte[] msgPackBytes) {
        for (FAH6RuntimeListener listener : listeners) {
            listener.onOutgoingBizData(envelope, msgPackBytes);
        }
    }

    private boolean handleIncomingBizReport(FABizEnvelope envelope) {
        if (envelope == null || envelope.getPayload() == null) {
            return false;
        }
        FALog.i(TAG, "recv biz packet " + describeEnvelope(envelope));
        logEnvelopeDump("recv biz packet payload", envelope);
        Integer appId = envelope.getId();
        if (appId == null) {
            FALog.w(TAG, "drop biz packet because appId is null");
            return false;
        }

        FABizEnvelope.Payload payload = envelope.getPayload();
        Integer payloadType = payload.getType();
        if (payloadType == null) {
            FALog.w(TAG, "drop biz packet because payload type is null appId=" + appId);
            return false;
        }
        if (payloadType != FABizConstants.MSG_TYPE_DATA_RELIABLE
                && payloadType != FABizConstants.MSG_TYPE_DATA_UNRELIABLE) {
            FALog.d(TAG, "ignore non-report biz packet " + describeEnvelope(envelope));
            return false;
        }

        if (payloadType == FABizConstants.MSG_TYPE_DATA_RELIABLE) {
            sendBusinessAck(appId, payload);
        }

        if (appId == 0) {
            if ("SystemInd".equals(payload.getBiz())) {
                dispatchSystemPayload(toBizPayload(envelope));
            } else {
                FALog.d(TAG, "ignore non-SystemInd system biz packet " + describeEnvelope(envelope));
            }
            return true;
        }

        FAH6AppRegistry.RegisteredApp registeredApp = appRegistry.get(appId);
        if (registeredApp == null) {
            FALog.w(TAG, "drop biz packet because app not registered appId=" + appId
                    + " biz=" + safeString(payload.getBiz())
                    + " cmd=" + safeString(payload.getCmd()));
            return false;
        }

        dispatchAppEnvelope(registeredApp, envelope);
        return true;
    }

    private void dispatchAppEnvelope(FAH6AppRegistry.RegisteredApp registeredApp, FABizEnvelope envelope) {
        FloatairApp appSpec = registeredApp.getAppSpec();
        FALog.i(TAG, "dispatch incoming app=" + describeApp(appSpec) + " " + describeEnvelope(envelope));
        for (FAH6RuntimeListener listener : listeners) {
            listener.onBizEnvelopeReceived(appSpec, envelope);
        }

        FABizPayload payload = toBizPayload(envelope);
        if (payload != null) {
            registeredApp.dispatchPayload(payload);
            for (FAH6RuntimeListener listener : listeners) {
                listener.onBizPayloadReceived(appSpec, payload);
            }

            String message = toMessage(payload);
            if (message != null) {
                FALog.i(TAG, "dispatch message app=" + describeApp(appSpec)
                        + " seq=" + payload.getSeq()
                        + " biz=" + safeString(payload.getBiz())
                        + " cmd=" + safeString(payload.getCmd())
                        + " message=" + abbreviate(message));
                registeredApp.dispatchMessage(message);
                for (FAH6RuntimeListener listener : listeners) {
                    listener.onBizMessageReceived(appSpec, message);
                }
            }
        }
    }

    private void sendBusinessAck(int appId, FABizEnvelope.Payload payload) {
        Integer seq = payload.getSeq();
        if (seq == null) {
            return;
        }
        FABizEnvelope ackEnvelope = FABizEnvelope.createBusinessAck(appId, seq, payload.getBiz(), payload.getCmd());
        FALog.i(TAG, "send business ack " + describeEnvelope(ackEnvelope));
        sendBizPacketDirect(FABizConstants.MSG_TYPE_DATA_UNRELIABLE, ackEnvelope);
    }

    private void dispatchSystemPayload(FABizPayload payload) {
        if (payload == null) {
            return;
        }
        FALog.i(TAG, "dispatch system payload seq=" + payload.getSeq()
                + " biz=" + safeString(payload.getBiz())
                + " cmd=" + safeString(payload.getCmd())
                + " data=" + abbreviate(payload.getData()));
        for (FAH6RuntimeListener listener : listeners) {
            listener.onSystemBizPayloadReceived(payload);
        }
    }

    private FABizPayload toBizPayload(FABizEnvelope envelope) {
        if (envelope == null || envelope.getPayload() == null) {
            return null;
        }
        FABizEnvelope.Payload payload = envelope.getPayload();
        FABizPayload bizPayload = new FABizPayload();
        bizPayload.setSeq(payload.getSeq());
        bizPayload.setType(payload.getType());
        bizPayload.setBiz(payload.getBiz());
        bizPayload.setCmd(payload.getCmd());
        bizPayload.setData(payload.getData());
        return bizPayload;
    }

    private String toMessage(FABizPayload payload) {
        if (payload == null) {
            return null;
        }
        Object data = payload.getData();
        return data instanceof String ? (String) data : null;
    }

    private int nextBizSeq() {
        int seq = bizSeqCounter.incrementAndGet();
        if (seq > 0xFFFF) {
            bizSeqCounter.compareAndSet(seq, 1);
            return 1;
        }
        return seq;
    }

    private void updateState(FARuntimeState.ConnectionStage stage) {
        FARuntimeState previousState = runtimeState;
        runtimeState = new FARuntimeState(stage, System.currentTimeMillis());
        if (previousState == null || previousState.getConnectionStage() != stage) {
            FALog.i(TAG, "state change "
                    + (previousState == null ? "null" : previousState.getConnectionStage())
                    + " -> "
                    + stage);
        } else {
            FALog.d(TAG, "state unchanged " + stage);
        }
        for (FAH6RuntimeListener listener : listeners) {
            listener.onRuntimeStateChanged(runtimeState);
        }
    }

    private String describeEnvelope(FABizEnvelope envelope) {
        if (envelope == null) {
            return "envelope=null";
        }
        FABizEnvelope.Payload payload = envelope.getPayload();
        if (payload == null) {
            return "appId=" + envelope.getId() + " payload=null";
        }
        return "appId=" + envelope.getId()
                + " seq=" + payload.getSeq()
                + " type=" + payloadTypeToName(payload.getType())
                + " biz=" + safeString(payload.getBiz())
                + " cmd=" + safeString(payload.getCmd())
                + " data=" + abbreviate(payload.getData());
    }

    private String describeApp(FloatairApp appSpec) {
        if (appSpec == null) {
            return "null";
        }
        return appSpec.getName() + "(" + appSpec.getId() + ")";
    }

    private String payloadTypeToName(Integer payloadType) {
        if (payloadType == null) {
            return "null";
        }
        switch (payloadType) {
            case FABizConstants.MSG_TYPE_DATA_RELIABLE:
                return "DATA_RELIABLE";
            case FABizConstants.MSG_TYPE_DATA_UNRELIABLE:
                return "DATA_UNRELIABLE";
            case FABizConstants.MSG_TYPE_ACK:
                return "ACK";
            case FABizConstants.MSG_TYPE_NAK:
                return "NAK";
            default:
                return String.valueOf(payloadType);
        }
    }

    private String safeString(String value) {
        return value == null ? "null" : value;
    }

    private String abbreviate(Object value) {
        if (value == null) {
            return "null";
        }
        String text = stringify(value);
        if (text.length() <= 200) {
            return text;
        }
        return text.substring(0, 200) + "...";
    }

    private String stringify(Object value) {
        if (value == null) {
            return "null";
        }
        if (value instanceof Number || value instanceof Boolean || value instanceof CharSequence) {
            return String.valueOf(value);
        }
        try {
            return LOG_MAPPER.writeValueAsString(value);
        } catch (Exception ignored) {
            return String.valueOf(value);
        }
    }

    private void logEnvelopeDump(String prefix, FABizEnvelope envelope) {
        if (envelope == null) {
            return;
        }
        try {
            String pretty = LOG_MAPPER.writerWithDefaultPrettyPrinter().writeValueAsString(envelope);
            FALog.d(TAG, prefix + "\n" + pretty);
        } catch (Exception ignored) {
            FALog.d(TAG, prefix + " " + describeEnvelope(envelope));
        }
    }
}
