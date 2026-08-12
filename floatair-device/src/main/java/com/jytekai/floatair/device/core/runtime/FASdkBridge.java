package com.jytekai.floatair.device.core.runtime;

import com.jueyuantech.venussdk.cb.VNRawSendCallback;
import com.jueyuantech.venussdk.listener.VNRawReceiver;

public interface FASdkBridge {
    boolean isConnected();

    void setRawReceiver(VNRawReceiver receiver);

    void sendRaw(int linkType, byte[] payload, int timeoutMs, VNRawSendCallback callback);

    void sendRawDirect(int linkType, byte[] payload);
}
