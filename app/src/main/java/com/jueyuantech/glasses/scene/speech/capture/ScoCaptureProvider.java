package com.jueyuantech.glasses.scene.speech.capture;

import android.content.Context;
import android.media.AudioManager;
import android.media.MediaRecorder;

import androidx.annotation.NonNull;

public final class ScoCaptureProvider extends BaseAudioRecordCaptureProvider {
    private final AudioManager audioManager;

    public ScoCaptureProvider(@NonNull Context context) {
        super(context, "main", "Main");
        audioManager = (AudioManager) context.getApplicationContext().getSystemService(Context.AUDIO_SERVICE);
    }

    @NonNull
    @Override
    protected String getWorkerName() {
        return "Speech-Sco-Capture";
    }

    @Override
    protected int getAudioSource() {
        return MediaRecorder.AudioSource.MIC;
    }

    @Override
    protected void onBeforeStart() {
        if (audioManager != null) {
            audioManager.startBluetoothSco();
            audioManager.setBluetoothScoOn(true);
        }
    }

    @Override
    protected void onAfterStop() {
        if (audioManager != null) {
            audioManager.stopBluetoothSco();
            audioManager.setBluetoothScoOn(false);
        }
    }
}


