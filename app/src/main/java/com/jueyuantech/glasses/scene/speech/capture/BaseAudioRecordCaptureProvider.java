package com.jueyuantech.glasses.scene.speech.capture;

import android.Manifest;
import android.content.Context;
import android.content.pm.PackageManager;
import android.media.AudioFormat;
import android.media.AudioRecord;
import android.os.Build;

import androidx.annotation.NonNull;
import androidx.core.app.ActivityCompat;

import com.jueyuantech.glasses.scene.speech.session.SpeechError;

import java.util.Collections;
import java.util.List;

abstract class BaseAudioRecordCaptureProvider implements CaptureProvider {
    private static final int SAMPLE_RATE_HZ = 16000;
    private static final int CHANNEL_CONFIG = AudioFormat.CHANNEL_IN_MONO;
    private static final int AUDIO_FORMAT = AudioFormat.ENCODING_PCM_16BIT;

    private final Context appContext;
    private final AudioChannelDescriptor channel;

    private AudioRecord audioRecord;
    private Thread workerThread;
    private volatile boolean running;

    BaseAudioRecordCaptureProvider(@NonNull Context context, @NonNull String channelId, @NonNull String label) {
        this.appContext = context.getApplicationContext();
        this.channel = new AudioChannelDescriptor(channelId, label, 0);
    }

    @NonNull
    protected Context getContext() {
        return appContext;
    }

    @Override
    @NonNull
    public List<AudioChannelDescriptor> getChannels() {
        return Collections.singletonList(channel);
    }

    @Override
    public void start(@NonNull CaptureCallback callback) {
        if (running) {
            return;
        }
        if (!hasRecordPermission()) {
            callback.onCaptureError(new SpeechError(1001, "RECORD_AUDIO permission not granted"));
            return;
        }
        int minBufferSize = AudioRecord.getMinBufferSize(SAMPLE_RATE_HZ, CHANNEL_CONFIG, AUDIO_FORMAT);
        if (minBufferSize <= 0) {
            callback.onCaptureError(new SpeechError(1002, "AudioRecord buffer init failed"));
            return;
        }
        onBeforeStart();
        audioRecord = new AudioRecord(getAudioSource(), SAMPLE_RATE_HZ, CHANNEL_CONFIG, AUDIO_FORMAT, minBufferSize);
        running = true;
        audioRecord.startRecording();
        callback.onCaptureStarted(getChannels());
        workerThread = new Thread(() -> {
            byte[] buffer = new byte[minBufferSize];
            while (running && !Thread.currentThread().isInterrupted()) {
                int read = audioRecord.read(buffer, 0, buffer.length);
                if (read > 0) {
                    byte[] frame = new byte[read];
                    System.arraycopy(buffer, 0, frame, 0, read);
                    callback.onAudioFrame(channel.getChannelId(), frame);
                }
            }
        }, getWorkerName());
        workerThread.start();
    }

    @Override
    public void stop() {
        running = false;
        if (workerThread != null) {
            workerThread.interrupt();
            workerThread = null;
        }
        if (audioRecord != null) {
            try {
                audioRecord.stop();
            } catch (Exception ignored) {
            }
            audioRecord.release();
            audioRecord = null;
        }
        onAfterStop();
    }

    protected void onBeforeStart() {
    }

    protected void onAfterStop() {
    }

    @NonNull
    protected abstract String getWorkerName();

    protected abstract int getAudioSource();

    private boolean hasRecordPermission() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) {
            return true;
        }
        return ActivityCompat.checkSelfPermission(appContext, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED;
    }
}


