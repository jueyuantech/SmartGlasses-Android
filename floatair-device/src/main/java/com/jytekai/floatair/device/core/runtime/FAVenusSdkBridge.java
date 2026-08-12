package com.jytekai.floatair.device.core.runtime;

import com.jueyuantech.venussdk.VNCommon;
import com.jueyuantech.venussdk.cb.VNRawSendCallback;
import com.jueyuantech.venussdk.listener.VNRawReceiver;

public class FAVenusSdkBridge implements FASdkBridge {
    @Override
    public boolean isConnected() {
        return VNCommon.isConnected();
    }

    @Override
    public void setRawReceiver(VNRawReceiver receiver) {
        VNCommon.setRawReceiver(receiver);
    }

    @Override
    public void sendRaw(int linkType, byte[] payload, int timeoutMs, VNRawSendCallback callback) {
        VNCommon.sendRaw(linkType, payload, timeoutMs, callback);
    }

    @Override
    public void sendRawDirect(int linkType, byte[] payload) {
        VNCommon.sendRawDirect(linkType, payload);
    }
}
