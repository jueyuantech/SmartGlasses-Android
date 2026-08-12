package com.jueyuantech.glasses.scene.speech.capture;

import android.content.Context;
import android.media.MediaRecorder;

import androidx.annotation.NonNull;

public final class PhoneCaptureProvider extends BaseAudioRecordCaptureProvider {
    public PhoneCaptureProvider(@NonNull Context context) {
        super(context, "main", "Main");
    }

    @NonNull
    @Override
    protected String getWorkerName() {
        return "Speech-Phone-Capture";
    }

    @Override
    protected int getAudioSource() {
        return MediaRecorder.AudioSource.MIC;
    }
}


