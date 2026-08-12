package com.jueyuantech.glasses.scene.speech.capture;

public final class TwinCaptureSpec extends CaptureSpec {
    private final int twinMode;
    private final int recordSource1;
    private final int recordSource2;
    private final int callForwardSource;

    public TwinCaptureSpec(int twinMode, int recordSource1, int recordSource2, int callForwardSource) {
        super(CaptureSourceType.VN_TWIN_AUDIO);
        this.twinMode = twinMode;
        this.recordSource1 = recordSource1;
        this.recordSource2 = recordSource2;
        this.callForwardSource = callForwardSource;
    }

    public int getTwinMode() {
        return twinMode;
    }

    public int getRecordSource1() {
        return recordSource1;
    }

    public int getRecordSource2() {
        return recordSource2;
    }

    public int getCallForwardSource() {
        return callForwardSource;
    }
}


