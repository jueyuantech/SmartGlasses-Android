package com.jytekai.floatair.device.core.runtime.biz;

public abstract class FABizSessionCallback {
    public void onDelivered() {
    }

    public abstract void onSuccess(FABizEnvelope envelope);

    public abstract void onError(int code, String message);
}
