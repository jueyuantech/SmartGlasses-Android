package com.jytekai.floatair.device.core;

/**
 * Stable error codes used by floatair-device and app.
 * These mirror VenusSDK public semantics but avoid depending on obfuscated AAR symbols.
 */
public final class FAErrorCodes {
    public static final int LINK_TIMEOUT = 1001;
    public static final int LINK_SEND_FAILED = 1002;

    public static final int BIZ_TIMEOUT = 2001;
    public static final int BIZ_RESPONSE_ERROR = 2002;
    public static final int BIZ_UNKNOWN_ERROR = 2003;
    public static final int BIZ_UNSUPPORTED = 2004;
    public static final int BIZ_NOT_READY = 2005;
    public static final int BIZ_GUIDE_STEP_MISMATCH = 19;

    private FAErrorCodes() {
    }
}
