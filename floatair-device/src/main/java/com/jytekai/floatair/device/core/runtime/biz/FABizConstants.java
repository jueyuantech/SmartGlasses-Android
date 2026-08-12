package com.jytekai.floatair.device.core.runtime.biz;

public final class FABizConstants {
    public static final int MSG_TYPE_DATA_UNRELIABLE = 0x00;
    public static final int MSG_TYPE_ACK = 0x01;
    public static final int MSG_TYPE_NAK = 0x02;
    public static final int MSG_TYPE_HANDSHAKE = 0x03;
    public static final int MSG_TYPE_HEARTBEAT = 0x04;
    public static final int MSG_TYPE_SYSMAN = 0x05;
    public static final int MSG_TYPE_DATA_UPLOAD_CONFIG = 0x06;
    public static final int MSG_TYPE_DATA_RELIABLE = 0x80;
    public static final int MSG_TYPE_DATA_UPLOAD_CONFIG_RELIABLE = 0x86;

    private FABizConstants() {
    }
}
