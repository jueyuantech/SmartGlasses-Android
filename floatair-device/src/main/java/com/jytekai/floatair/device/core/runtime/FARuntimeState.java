package com.jytekai.floatair.device.core.runtime;

public final class FARuntimeState {
    public enum ConnectionStage {
        DISCONNECTED,
        LINK_CONNECTED,
        BIZ_HANDSHAKING,
        BIZ_READY
    }

    public enum LinkSendStatus {
        DELIVERED,
        TIMEOUT,
        ERROR
    }

    public enum BizResultStatus {
        BIZ_ACK,
        BIZ_NCK,
        BIZ_TIMEOUT
    }

    private final ConnectionStage connectionStage;
    private final long updatedAtMs;

    public FARuntimeState(ConnectionStage connectionStage, long updatedAtMs) {
        this.connectionStage = connectionStage;
        this.updatedAtMs = updatedAtMs;
    }

    public ConnectionStage getConnectionStage() {
        return connectionStage;
    }

    public boolean isBizReady() {
        return connectionStage == ConnectionStage.BIZ_READY;
    }

    public long getUpdatedAtMs() {
        return updatedAtMs;
    }
}
