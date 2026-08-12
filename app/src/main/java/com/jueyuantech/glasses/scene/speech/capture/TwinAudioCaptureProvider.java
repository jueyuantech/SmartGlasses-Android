package com.jueyuantech.glasses.scene.speech.capture;

import android.bluetooth.BluetoothDevice;
import android.content.Context;

import androidx.annotation.NonNull;

import com.jueyuantech.glasses.device.DeviceManager;
import com.jueyuantech.glasses.scene.speech.session.SpeechError;
import com.jueyuantech.glasses.util.LogUtil;
import com.jueyuantech.venussdk.VNTwin;
import com.jueyuantech.venussdk.listener.VNTwinAudioListener;

import java.util.Arrays;
import java.util.List;

public final class TwinAudioCaptureProvider implements CaptureProvider {
    private final TwinCaptureSpec spec;
    private final List<AudioChannelDescriptor> channels = Arrays.asList(
            new AudioChannelDescriptor("ch0", "Channel 0", 0),
            new AudioChannelDescriptor("ch1", "Channel 1", 1)
    );

    private CaptureCallback callback;

    private final VNTwinAudioListener listener = new VNTwinAudioListener() {
        @Override
        public void onConnected() {
            LogUtil.i("Speech Twin capture connected");
        }

        @Override
        public void onDisconnected() {
            if (callback != null) {
                callback.onCaptureError(new SpeechError(1102, "Twin audio disconnected"));
            }
        }

        @Override
        public void onPcmFrame(int channel, byte[] pcm) {
            if (callback == null || pcm == null || pcm.length == 0) {
                return;
            }
            callback.onAudioFrame(channel == 0 ? "ch0" : "ch1", Arrays.copyOf(pcm, pcm.length));
        }

        @Override
        public void onError(int code, String message) {
            if (callback != null) {
                callback.onCaptureError(new SpeechError(code, message == null ? "Twin audio error" : message));
            }
        }
    };

    public TwinAudioCaptureProvider(@NonNull Context context, @NonNull TwinCaptureSpec spec) {
        this.spec = spec;
    }

    @Override
    @NonNull
    public List<AudioChannelDescriptor> getChannels() {
        return channels;
    }

    @Override
    public void start(@NonNull CaptureCallback callback) {
        this.callback = callback;
        BluetoothDevice device = DeviceManager.getInstance().getBoundDevice();
        if (device == null) {
            callback.onCaptureError(new SpeechError(1101, "Bound bluetooth device not found"));
            return;
        }
        VNTwin.setAudioListener(listener);
        VNTwin.startAudio(device, spec.getTwinMode(), spec.getRecordSource1(), spec.getRecordSource2(), spec.getCallForwardSource());
        callback.onCaptureStarted(channels);
    }

    @Override
    public void stop() {
        VNTwin.stopAudio();
        VNTwin.setAudioListener(null);
        callback = null;
    }
}


