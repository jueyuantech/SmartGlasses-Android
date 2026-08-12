package com.jueyuantech.glasses.device;

public final class DeviceConnectionStage {
    public static final int DISCONNECTED = 0;
    public static final int CONNECTING = 1;
    public static final int CONNECTED = 2;
    public static final int HANDSHAKE_READY = 3;
    public static final int BIZ_READY = 4;

    private DeviceConnectionStage() {
    }
}
