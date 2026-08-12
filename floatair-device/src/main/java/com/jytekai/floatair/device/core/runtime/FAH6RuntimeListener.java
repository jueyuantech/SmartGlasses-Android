package com.jytekai.floatair.device.core.runtime;

import com.jytekai.floatair.device.api.FloatairApp;
import com.jytekai.floatair.device.core.runtime.biz.FABizEnvelope;
import com.jytekai.floatair.device.core.runtime.biz.FABizPayload;

public interface FAH6RuntimeListener {
    default void onRuntimeStateChanged(FARuntimeState state) {
    }

    default void onRawPacketReceived(int linkType, int sid, byte[] payloadBytes) {
    }

    default void onOutgoingBizData(FABizEnvelope envelope, byte[] msgPackBytes) {
    }

    default void onLinkSendStatus(int linkType, FARuntimeState.LinkSendStatus status, int code, String message) {
    }

    default void onBizEnvelopeReceived(FloatairApp appSpec, FABizEnvelope envelope) {
    }

    default void onBizPayloadReceived(FloatairApp appSpec, FABizPayload payload) {
    }

    default void onBizMessageReceived(FloatairApp appSpec, String message) {
    }

    default void onSystemBizPayloadReceived(FABizPayload payload) {
    }
}
