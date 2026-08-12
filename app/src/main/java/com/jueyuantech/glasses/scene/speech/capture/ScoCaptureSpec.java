package com.jueyuantech.glasses.scene.speech.capture;

public final class ScoCaptureSpec extends CaptureSpec {
    private final int scoMode;

    public ScoCaptureSpec(int scoMode) {
        super(CaptureSourceType.SCO);
        this.scoMode = scoMode;
    }

    public int getScoMode() {
        return scoMode;
    }
}


