package com.jueyuantech.glasses.scene.assistant;

import android.content.Context;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.jueyuantech.glasses.common.Constants;
import com.jueyuantech.glasses.device.DeviceManager;
import com.jueyuantech.glasses.scene.speech.capture.CaptureCallback;
import com.jueyuantech.glasses.scene.speech.capture.CaptureProvider;
import com.jueyuantech.glasses.scene.speech.capture.ScoCaptureProvider;
import com.jueyuantech.glasses.scene.speech.capture.TwinAudioCaptureProvider;
import com.jueyuantech.glasses.scene.speech.capture.TwinCaptureSpec;
import com.jueyuantech.glasses.scene.speech.session.SpeechError;
import com.jueyuantech.glasses.util.LogUtil;
import com.jueyuantech.venussdk.VNTwin;

import java.util.List;

final class AssistantAudioCaptureBridge {
    private static final String LOG_PREFIX = "assistant capture: ";
    private static final String H6_PRIMARY_CHANNEL_ID = "ch0";
    private static final int H6_FORWARD_SOURCE = 0;

    interface Listener {
        void onAudioFrame(@NonNull byte[] pcm);

        void onCaptureError(@NonNull String message);
    }

    private final Context appContext;
    private final Listener listener;

    @Nullable
    private CaptureProvider captureProvider;
    private boolean started = false;
    private int activeDeviceModel = Constants.DEVICE_MODEL_DEFAULT;

    AssistantAudioCaptureBridge(@NonNull Context context, @NonNull Listener listener) {
        this.appContext = context.getApplicationContext();
        this.listener = listener;
    }

    void startCapture() {
        if (started) {
            return;
        }
        activeDeviceModel = DeviceManager.getInstance().getBoundDeviceModel();
        CaptureProvider provider = createCaptureProvider(activeDeviceModel);
        captureProvider = provider;
        started = true;
        LogUtil.i(LOG_PREFIX + "startCapture model=" + activeDeviceModel);
        try {
            provider.start(new CaptureCallback() {
                @Override
                public void onCaptureStarted(@NonNull List<com.jueyuantech.glasses.scene.speech.capture.AudioChannelDescriptor> channels) {
                    LogUtil.i(LOG_PREFIX + "capture started"
                            + " model=" + activeDeviceModel
                            + " channels=" + channels.size());
                }

                @Override
                public void onAudioFrame(@NonNull String channelId, @NonNull byte[] pcm) {
                    if (!started) {
                        return;
                    }
                    if (activeDeviceModel == Constants.DEVICE_MODEL_H6
                            && !H6_PRIMARY_CHANNEL_ID.equalsIgnoreCase(channelId)) {
                        LogUtil.d(LOG_PREFIX + "ignore channel"
                                + " model=" + activeDeviceModel
                                + " channelId=" + channelId
                                + " len=" + pcm.length);
                        return;
                    }
                    listener.onAudioFrame(pcm);
                }

                @Override
                public void onCaptureError(@NonNull SpeechError error) {
                    LogUtil.e(LOG_PREFIX + "capture error"
                            + " model=" + activeDeviceModel
                            + " code=" + error.getCode()
                            + " msg=" + error.getMessage());
                    stopCapture();
                    listener.onCaptureError("assistant capture error: " + error.getMessage());
                }
            });
        } catch (Throwable t) {
            stopCapture();
            listener.onCaptureError("assistant capture start failed: " + t.getMessage());
        }
    }

    void stopCapture() {
        CaptureProvider provider = captureProvider;
        captureProvider = null;
        boolean wasStarted = started;
        started = false;
        if (!wasStarted && provider == null) {
            return;
        }
        LogUtil.i(LOG_PREFIX + "stopCapture model=" + activeDeviceModel);
        if (provider == null) {
            return;
        }
        try {
            provider.stop();
        } catch (Throwable t) {
            LogUtil.e(LOG_PREFIX + "stopCapture failed: " + t.getMessage());
        }
    }

    void release() {
        stopCapture();
    }

    @NonNull
    private CaptureProvider createCaptureProvider(int deviceModel) {
        if (deviceModel == Constants.DEVICE_MODEL_H6) {
            return new TwinAudioCaptureProvider(
                    appContext,
                    new TwinCaptureSpec(
                            VNTwin.AUDIO_MODE_CONFERENCE,
                            VNTwin.AUDIO_UPLOAD_SOURCE_CUSTOM_A,
                            VNTwin.AUDIO_UPLOAD_SOURCE_NONE,
                            H6_FORWARD_SOURCE
                    )
            );
        }
        return new ScoCaptureProvider(appContext);
    }
}
