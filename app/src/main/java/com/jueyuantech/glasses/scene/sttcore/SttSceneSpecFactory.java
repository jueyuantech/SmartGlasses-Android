package com.jueyuantech.glasses.scene.sttcore;

import static com.jueyuantech.glasses.common.Constants.DEVICE_MODEL_H6;
import static com.jueyuantech.glasses.common.Constants.MMKV_SPEECH_CAPTURE_SOURCE_KEY;
import static com.jueyuantech.glasses.common.Constants.MMKV_SPEECH_TWIN_AUDIO_MODE_KEY;
import static com.jueyuantech.glasses.common.Constants.SPEECH_CAPTURE_SOURCE_PHONE;
import static com.jueyuantech.glasses.common.Constants.SPEECH_CAPTURE_SOURCE_SCO;
import static com.jueyuantech.glasses.common.Constants.SPEECH_CAPTURE_SOURCE_TWIN_AUDIO;
import static com.jueyuantech.glasses.common.Constants.SPEECH_TWIN_AUDIO_MODE_DEFAULT;
import static com.jueyuantech.glasses.common.Constants.STT_FUNC_TRANSLATE;

import android.content.Context;
import android.text.TextUtils;

import androidx.annotation.NonNull;
import com.jueyuantech.glasses.device.DeviceManager;
import com.jueyuantech.glasses.scene.speech.api.SpeechSessionSpec;
import com.jueyuantech.glasses.scene.speech.capture.CaptureSourceType;
import com.jueyuantech.glasses.scene.speech.capture.CaptureSpec;
import com.jueyuantech.glasses.scene.speech.capture.PhoneCaptureSpec;
import com.jueyuantech.glasses.scene.speech.capture.ScoCaptureSpec;
import com.jueyuantech.glasses.scene.speech.capture.TwinCaptureSpec;
import com.jueyuantech.glasses.scene.speech.config.ProcessorRuntimeConfig;
import com.jueyuantech.glasses.scene.speech.config.SpeechConfigFacade;
import com.jueyuantech.glasses.scene.speech.config.catalog.ProcessorCapability;
import com.jueyuantech.glasses.scene.speech.config.catalog.VendorLanguageOption;
import com.jueyuantech.glasses.scene.speech.config.store.SpeechSelectionStore;
import com.jueyuantech.glasses.scene.speech.process.audiototext.AudioToTextEngineType;
import com.jueyuantech.glasses.scene.speech.process.audiototext.AudioToTextNodeSpec;
import com.jueyuantech.glasses.scene.speech.process.audiototext.AudioToTextTaskType;
import com.jueyuantech.glasses.util.LogUtil;
import com.jueyuantech.glasses.util.MmkvUtil;
import com.jueyuantech.venussdk.VNTwin;

import java.util.ArrayList;
import java.util.List;

final class SttSceneSpecFactory {
    private static final String TAG = "SttSceneSpec";

    private SttSceneSpecFactory() {
    }

    @NonNull
    static SpeechSessionSpec build(@NonNull Context context, @NonNull String func, @NonNull String mode) {
        String ownerId = STT_FUNC_TRANSLATE.equals(func)
                ? SttSceneValues.OWNER_TRANSLATE
                : SttSceneValues.OWNER_TRANSCRIBE;
        String processorId = SpeechSelectionStore.getCurrentProcessorId(ownerId);
        ProcessorRuntimeConfig config = SpeechConfigFacade.getInstance(context).resolveProcessorConfig(processorId);
        String sourceLanguageId = config.getSourceLanguageId();
        String targetLanguageId = STT_FUNC_TRANSLATE.equals(func) ? config.getTargetLanguageId() : null;
        SpeechConfigFacade.getInstance(context).saveSelection(processorId, sourceLanguageId, targetLanguageId);
        CaptureSpec captureSpec = createCaptureSpec(func, mode);
        List<AudioToTextNodeSpec> processNodes = createProcessNodes(
                context,
                processorId,
                captureSpec,
                func,
                mode,
                sourceLanguageId,
                targetLanguageId
        );
        SpeechSessionSpec.Builder builder = SpeechSessionSpec.builder("stt_scene", captureSpec)
                .enableAudioFrameCallback(true);
        for (AudioToTextNodeSpec nodeSpec : processNodes) {
            builder.addProcessNode(nodeSpec);
        }
        logSpec(func, mode, processorId, sourceLanguageId, targetLanguageId, captureSpec, processNodes);
        return builder.build();
    }

    @NonNull
    private static CaptureSpec createCaptureSpec(@NonNull String func, @NonNull String mode) {
        switch (getResolvedCaptureSource()) {
            case SPEECH_CAPTURE_SOURCE_TWIN_AUDIO:
                return createTwinCaptureSpec(func, mode);
            case SPEECH_CAPTURE_SOURCE_SCO:
                return new ScoCaptureSpec(0);
            case SPEECH_CAPTURE_SOURCE_PHONE:
            default:
                return new PhoneCaptureSpec();
        }
    }

    @NonNull
    private static TwinCaptureSpec createTwinCaptureSpec(@NonNull String func, @NonNull String mode) {
        int audioMode = resolveTwinAudioMode(func, mode);
        return new TwinCaptureSpec(
                audioMode,
                resolveTwinUploadSource1(audioMode),
                resolveTwinUploadSource2(audioMode),
                resolveTwinForwardChannel(audioMode)
        );
    }

    static int getResolvedCaptureSource() {
        if (DeviceManager.getInstance().getBoundDeviceModel() == DEVICE_MODEL_H6) {
            return SPEECH_CAPTURE_SOURCE_TWIN_AUDIO;
        }
        int captureSource = (int) MmkvUtil.decode(MMKV_SPEECH_CAPTURE_SOURCE_KEY, getDefaultCaptureSource());
        if (captureSource == SPEECH_CAPTURE_SOURCE_TWIN_AUDIO
                && DeviceManager.getInstance().getBoundDeviceModel() != DEVICE_MODEL_H6) {
            return SPEECH_CAPTURE_SOURCE_SCO;
        }
        if (captureSource == SPEECH_CAPTURE_SOURCE_SCO
                && DeviceManager.getInstance().getBoundDeviceModel() == DEVICE_MODEL_H6) {
            return SPEECH_CAPTURE_SOURCE_TWIN_AUDIO;
        }
        return captureSource;
    }

    @NonNull
    static String getResolvedCaptureSourceLabel() {
        int captureSource = getResolvedCaptureSource();
        if (captureSource == SPEECH_CAPTURE_SOURCE_PHONE) {
            return SttSceneValues.AUDIO_SOURCE_PHONE;
        }
        if (captureSource == SPEECH_CAPTURE_SOURCE_TWIN_AUDIO) {
            return SttSceneValues.AUDIO_SOURCE_TWIN;
        }
        return SttSceneValues.AUDIO_SOURCE_SCO;
    }

    @NonNull
    static String getResolvedSceneModeLabel(@NonNull String func, @NonNull String mode) {
        int captureSource = getResolvedCaptureSource();
        if (captureSource != SPEECH_CAPTURE_SOURCE_TWIN_AUDIO) {
            return SttSceneValues.SCENE_MODE_DEF;
        }
        int audioMode = resolveTwinAudioMode(func, mode);
        if (audioMode == VNTwin.AUDIO_MODE_CONFERENCE) {
            return SttSceneValues.SCENE_MODE_CONF;
        }
        if (audioMode == VNTwin.AUDIO_MODE_NOISE_REDUCTION) {
            return SttSceneValues.SCENE_MODE_NR;
        }
        if (audioMode == VNTwin.AUDIO_MODE_OMNIDIRECTIONAL) {
            return SttSceneValues.SCENE_MODE_OMNI;
        }
        return SttSceneValues.SCENE_MODE_DIR;
    }

    private static int getDefaultCaptureSource() {
        if (DeviceManager.getInstance().getBoundDeviceModel() == DEVICE_MODEL_H6) {
            return SPEECH_CAPTURE_SOURCE_TWIN_AUDIO;
        }
        return SPEECH_CAPTURE_SOURCE_SCO;
    }

    private static int resolveTwinAudioMode(@NonNull String func, @NonNull String mode) {
        if (DeviceManager.getInstance().getBoundDeviceModel() == DEVICE_MODEL_H6) {
            return shouldUseDualTwinChannel(func, mode)
                    ? VNTwin.AUDIO_MODE_OMNIDIRECTIONAL
                    : VNTwin.AUDIO_MODE_CONFERENCE;
        }
        int audioMode = (int) MmkvUtil.decode(MMKV_SPEECH_TWIN_AUDIO_MODE_KEY, SPEECH_TWIN_AUDIO_MODE_DEFAULT);
        if (audioMode == VNTwin.AUDIO_MODE_CONFERENCE
                || audioMode == VNTwin.AUDIO_MODE_NOISE_REDUCTION
                || audioMode == VNTwin.AUDIO_MODE_DIRECTIONAL
                || audioMode == VNTwin.AUDIO_MODE_OMNIDIRECTIONAL) {
            return audioMode;
        }
        return VNTwin.AUDIO_MODE_DIRECTIONAL;
    }

    private static int resolveTwinUploadSource1(int audioMode) {
        if (audioMode == VNTwin.AUDIO_MODE_CONFERENCE
                || audioMode == VNTwin.AUDIO_MODE_NOISE_REDUCTION) {
            return VNTwin.AUDIO_UPLOAD_SOURCE_CUSTOM_A;
        }
        return VNTwin.AUDIO_UPLOAD_SOURCE_CUSTOM_A;
    }

    private static int resolveTwinUploadSource2(int audioMode) {
        if (audioMode == VNTwin.AUDIO_MODE_CONFERENCE
                || audioMode == VNTwin.AUDIO_MODE_NOISE_REDUCTION) {
            return VNTwin.AUDIO_UPLOAD_SOURCE_NONE;
        }
        return VNTwin.AUDIO_UPLOAD_SOURCE_CUSTOM_B;
    }

    private static int resolveTwinForwardChannel(int audioMode) {
        if (audioMode == VNTwin.AUDIO_MODE_CONFERENCE
                || audioMode == VNTwin.AUDIO_MODE_NOISE_REDUCTION) {
            return 0;
        }
        return 0;
    }

    @NonNull
    private static List<AudioToTextNodeSpec> createProcessNodes(@NonNull Context context,
                                                                @NonNull String processorId,
                                                                @NonNull CaptureSpec captureSpec,
                                                                @NonNull String func,
                                                                @NonNull String mode,
                                                                @NonNull String sourceLanguageId,
                                                                String targetLanguageId) {
        List<AudioToTextNodeSpec> nodes = new ArrayList<>();
        if (captureSpec.getSourceType() == CaptureSourceType.VN_TWIN_AUDIO) {
            if (!shouldUseDualTwinChannel(func, mode)) {
                nodes.add(createAudioToTextNode("stt_ch0", SttSceneValues.CHANNEL_CH0, func, sourceLanguageId, targetLanguageId));
                return nodes;
            }
            String ch0SourceLanguageId = sourceLanguageId;
            String ch0TargetLanguageId = targetLanguageId;
            if (STT_FUNC_TRANSLATE.equals(func) && !TextUtils.isEmpty(targetLanguageId)) {
                ch0SourceLanguageId = resolveReverseTranslateSourceLanguageId(
                        context,
                        processorId,
                        sourceLanguageId,
                        targetLanguageId
                );
                ch0TargetLanguageId = sourceLanguageId;
            }
            nodes.add(createAudioToTextNode("stt_ch0", SttSceneValues.CHANNEL_CH0, func, ch0SourceLanguageId, ch0TargetLanguageId));
            nodes.add(createAudioToTextNode("stt_ch1", SttSceneValues.CHANNEL_CH1, func, sourceLanguageId, targetLanguageId));
            return nodes;
        }
        nodes.add(createAudioToTextNode("stt_main", SttSceneValues.CHANNEL_MAIN, func, sourceLanguageId, targetLanguageId));
        return nodes;
    }

    private static boolean shouldUseDualTwinChannel(@NonNull String func, @NonNull String mode) {
        return STT_FUNC_TRANSLATE.equals(func) && SttSceneValues.MODE_DUAL.equals(mode);
    }

    @NonNull
    private static String resolveReverseTranslateSourceLanguageId(@NonNull Context context,
                                                                  @NonNull String processorId,
                                                                  @NonNull String sourceLanguageId,
                                                                  @NonNull String targetLanguageId) {
        ProcessorCapability capability = SpeechConfigFacade.getInstance(context)
                .getCapabilityRegistry()
                .findProcessor(processorId);
        if (capability == null) {
            return targetLanguageId;
        }
        VendorLanguageOption sourceOption = capability.findSource(sourceLanguageId);
        if (sourceOption == null) {
            return targetLanguageId;
        }
        VendorLanguageOption targetOption = sourceOption.findTarget(targetLanguageId);
        if (targetOption == null) {
            return targetLanguageId;
        }
        String reverseSourceLanguageId = targetOption.getReverseSourceLangId();
        if (TextUtils.isEmpty(reverseSourceLanguageId)) {
            return targetLanguageId;
        }
        if (capability.findSource(reverseSourceLanguageId) != null) {
            return reverseSourceLanguageId;
        }
        LogUtil.w(TAG + " reverse source language is not declared, processor=" + processorId
                + ", sourceLang=" + sourceLanguageId
                + ", targetLang=" + targetLanguageId
                + ", reverseSourceLang=" + reverseSourceLanguageId);
        return targetLanguageId;
    }

    private static void logSpec(@NonNull String func,
                                @NonNull String mode,
                                @NonNull String processorId,
                                @NonNull String sourceLanguageId,
                                String targetLanguageId,
                                @NonNull CaptureSpec captureSpec,
                                @NonNull List<AudioToTextNodeSpec> processNodes) {
        StringBuilder builder = new StringBuilder();
        builder.append(TAG)
                .append(" build func=").append(func)
                .append(", mode=").append(mode)
                .append(", processor=").append(processorId)
                .append(", sourceLang=").append(sourceLanguageId)
                .append(", targetLang=").append(targetLanguageId)
                .append(", captureSource=").append(getResolvedCaptureSourceLabel())
                .append(", sceneMode=").append(getResolvedSceneModeLabel(func, mode))
                .append(", captureType=").append(captureSpec.getSourceType());
        if (captureSpec instanceof TwinCaptureSpec) {
            TwinCaptureSpec twinCaptureSpec = (TwinCaptureSpec) captureSpec;
            builder.append(", twinMode=").append(describeTwinMode(twinCaptureSpec.getTwinMode()))
                    .append(", upload1=").append(describeTwinUploadSource(twinCaptureSpec.getRecordSource1()))
                    .append(", upload2=").append(describeTwinUploadSource(twinCaptureSpec.getRecordSource2()))
                    .append(", forward=").append(twinCaptureSpec.getCallForwardSource());
        }
        builder.append(", nodes=").append(describeProcessNodes(processNodes));
        LogUtil.i(builder.toString());
    }

    @NonNull
    private static String describeProcessNodes(@NonNull List<AudioToTextNodeSpec> processNodes) {
        StringBuilder builder = new StringBuilder("[");
        for (int i = 0; i < processNodes.size(); i++) {
            AudioToTextNodeSpec nodeSpec = processNodes.get(i);
            if (i > 0) {
                builder.append(", ");
            }
            builder.append(nodeSpec.getNodeId())
                    .append(":")
                    .append(nodeSpec.getInputId())
                    .append("/")
                    .append(nodeSpec.getTaskType());
        }
        builder.append("]");
        return builder.toString();
    }

    @NonNull
    private static String describeTwinMode(int twinMode) {
        if (twinMode == VNTwin.AUDIO_MODE_CONFERENCE) {
            return "conference";
        }
        if (twinMode == VNTwin.AUDIO_MODE_NOISE_REDUCTION) {
            return "noise_reduction";
        }
        if (twinMode == VNTwin.AUDIO_MODE_OMNIDIRECTIONAL) {
            return "omnidirectional";
        }
        if (twinMode == VNTwin.AUDIO_MODE_DIRECTIONAL) {
            return "directional";
        }
        return String.valueOf(twinMode);
    }

    @NonNull
    private static String describeTwinUploadSource(int uploadSource) {
        if (uploadSource == VNTwin.AUDIO_UPLOAD_SOURCE_NONE) {
            return "none";
        }
        if (uploadSource == VNTwin.AUDIO_UPLOAD_SOURCE_CUSTOM_A) {
            return "custom_a";
        }
        if (uploadSource == VNTwin.AUDIO_UPLOAD_SOURCE_CUSTOM_B) {
            return "custom_b";
        }
        return String.valueOf(uploadSource);
    }

    @NonNull
    private static AudioToTextNodeSpec createAudioToTextNode(@NonNull String nodeId,
                                                             @NonNull String inputId,
                                                             @NonNull String func,
                                                             @NonNull String sourceLanguageId,
                                                             String targetLanguageId) {
        return new AudioToTextNodeSpec(
                nodeId,
                inputId,
                null,
                AudioToTextEngineType.AZURE,
                STT_FUNC_TRANSLATE.equals(func) ? AudioToTextTaskType.TRANSLATE : AudioToTextTaskType.TRANSCRIBE,
                sourceLanguageId,
                targetLanguageId
        );
    }
}
