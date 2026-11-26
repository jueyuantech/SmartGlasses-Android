package com.jueyuantech.glasses.scene.minutes;

import android.content.Context;

import androidx.annotation.NonNull;

import com.jueyuantech.glasses.common.Constants;
import com.jueyuantech.glasses.device.DeviceManager;
import com.jueyuantech.glasses.scene.speech.api.SpeechSessionSpec;
import com.jueyuantech.glasses.scene.speech.capture.CaptureSpec;
import com.jueyuantech.glasses.scene.speech.capture.TwinCaptureSpec;
import com.jueyuantech.glasses.scene.speech.process.audiototext.AudioToTextEngineType;
import com.jueyuantech.glasses.scene.speech.process.audiototext.AudioToTextNodeSpec;
import com.jueyuantech.glasses.scene.speech.process.audiototext.AudioToTextTaskType;
import com.jueyuantech.venussdk.VNTwin;

public final class MinutesSpeechSpecFactory {
    private static final int FORWARD_CHANNEL_0 = 0;

    private MinutesSpeechSpecFactory() {
    }

    public static boolean isSupported() {
        return DeviceManager.getInstance().getBoundDeviceModel() == Constants.DEVICE_MODEL_H6;
    }

    @NonNull
    public static SpeechSessionSpec build(@NonNull Context context) {
        String sourceLanguageId = MinutesLanguageStore.getSelectedLanguageId(context);
        CaptureSpec captureSpec = new TwinCaptureSpec(
                VNTwin.AUDIO_MODE_CONFERENCE,
                VNTwin.AUDIO_UPLOAD_SOURCE_CUSTOM_A,
                VNTwin.AUDIO_UPLOAD_SOURCE_NONE,
                FORWARD_CHANNEL_0
        );
        return SpeechSessionSpec.builder(MinutesConstants.SPEECH_SCENE_NAME, captureSpec)
                .enableAudioFrameCallback(true)
                .addProcessNode(new AudioToTextNodeSpec(
                        "minutes_ch0",
                        "ch0",
                        null,
                        AudioToTextEngineType.AZURE,
                        AudioToTextTaskType.TRANSCRIBE,
                        sourceLanguageId,
                        null
                ))
                .build();
    }
}
