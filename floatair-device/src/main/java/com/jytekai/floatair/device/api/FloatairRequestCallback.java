package com.jytekai.floatair.device.api;

public interface FloatairRequestCallback<T> {
    default void onDelivered() {
    }

    void onSuccess(T data);

    void onError(int code, String message);
}
