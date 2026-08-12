package com.jueyuantech.glasses.scene.translate;

import static com.jueyuantech.glasses.common.Constants.MMKV_SPEECH_TWIN_AUDIO_MODE_KEY;
import static com.jueyuantech.glasses.common.Constants.MMKV_SPEECH_CAPTURE_SOURCE_KEY;
import static com.jueyuantech.glasses.common.Constants.DEVICE_MODEL_H6;
import static com.jueyuantech.glasses.common.Constants.SPEECH_CAPTURE_SOURCE_DEFAULT;
import static com.jueyuantech.glasses.common.Constants.SPEECH_CAPTURE_SOURCE_PHONE;
import static com.jueyuantech.glasses.common.Constants.SPEECH_CAPTURE_SOURCE_SCO;
import static com.jueyuantech.glasses.common.Constants.SPEECH_CAPTURE_SOURCE_TWIN_AUDIO;
import static com.jueyuantech.glasses.common.Constants.SPEECH_TWIN_AUDIO_MODE_DEFAULT;
import static com.jueyuantech.glasses.common.Constants.STT_FUNC_TRANSLATE;

import android.content.Context;
import android.text.TextUtils;

import androidx.annotation.NonNull;

import com.jueyuantech.glasses.bean.LanguageTag;
import com.jueyuantech.glasses.device.DeviceManager;
import com.jueyuantech.glasses.scene.speech.api.SpeechSessionSpec;
import com.jueyuantech.glasses.scene.speech.capture.CaptureSpec;
import com.jueyuantech.glasses.scene.speech.capture.CaptureSourceType;
import com.jueyuantech.glasses.scene.speech.capture.PhoneCaptureSpec;
import com.jueyuantech.glasses.scene.speech.capture.ScoCaptureSpec;
import com.jueyuantech.glasses.scene.speech.capture.TwinCaptureSpec;
import com.jueyuantech.glasses.scene.speech.config.SpeechConfigFacade;
import com.jueyuantech.glasses.scene.speech.process.audiototext.AudioToTextEngineType;
import com.jueyuantech.glasses.scene.speech.process.audiototext.AudioToTextNodeSpec;
import com.jueyuantech.glasses.scene.speech.process.audiototext.AudioToTextTaskType;
import com.jueyuantech.glasses.stt.SttConfigManager;
import com.jueyuantech.glasses.util.MmkvUtil;
import com.jueyuantech.venussdk.VNTwin;

import java.util.ArrayList;
import java.util.List;

final class TranslateSceneSpecFactory {
    private TranslateSceneSpecFactory() {
    }

    @NonNull
    static SpeechSessionSpec build(@NonNull Context context, @NonNull String func, @NonNull String bizMode) {
        String processorId = STT_FUNC_TRANSLATE.equals(func) ? "azure.audio.translate" : "azure.audio.transcribe";
        String sourceLanguageId = getSelectedSourceLanguageId(func);
        String targetLanguageId = STT_FUNC_TRANSLATE.equals(func) ? getSelectedTargetLanguageId(func) : null;
        SpeechConfigFacade.getInstance(context).saveSelection(processorId, sourceLanguageId, targetLanguageId);
        CaptureSpec captureSpec = createCaptureSpec(bizMode);
        SpeechSessionSpec.Builder builder = SpeechSessionSpec.builder("translate_scene", captureSpec)
                .enableAudioFrameCallback(true);
        for (AudioToTextNodeSpec nodeSpec : createProcessNodes(captureSpec, func, bizMode, sourceLanguageId, targetLanguageId)) {
            builder.addProcessNode(nodeSpec);
        }
        return builder.build();
    }

    @NonNull
    private static CaptureSpec createCaptureSpec(@NonNull String bizMode) {
        switch (getResolvedCaptureSource()) {
            case SPEECH_CAPTURE_SOURCE_TWIN_AUDIO:
                return createTwinCaptureSpec(bizMode);
            case SPEECH_CAPTURE_SOURCE_SCO:
                return new ScoCaptureSpec(0);
            case SPEECH_CAPTURE_SOURCE_PHONE:
            default:
                return new PhoneCaptureSpec();
        }
    }

    @NonNull
    private static TwinCaptureSpec createTwinCaptureSpec(@NonNull String bizMode) {
        int audioMode = resolveTwinAudioMode(bizMode);
        return new TwinCaptureSpec(
                audioMode,
                resolveTwinUploadSource1(audioMode, bizMode),
                resolveTwinUploadSource2(audioMode, bizMode),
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
            return TranslateSceneValues.AUDIO_SOURCE_PHONE;
        }
        if (captureSource == SPEECH_CAPTURE_SOURCE_TWIN_AUDIO) {
            return TranslateSceneValues.AUDIO_SOURCE_TWIN;
        }
        return TranslateSceneValues.AUDIO_SOURCE_SCO;
    }

    @NonNull
    static String getResolvedSceneModeLabel(@NonNull String bizMode) {
        int captureSource = getResolvedCaptureSource();
        if (captureSource != SPEECH_CAPTURE_SOURCE_TWIN_AUDIO) {
            return TranslateSceneValues.SCENE_MODE_DEF;
        }
        int audioMode = resolveTwinAudioMode(bizMode);
        if (audioMode == VNTwin.AUDIO_MODE_CONFERENCE) {
            return TranslateSceneValues.SCENE_MODE_CONF;
        }
        if (audioMode == VNTwin.AUDIO_MODE_NOISE_REDUCTION) {
            return TranslateSceneValues.SCENE_MODE_NR;
        }
        if (audioMode == VNTwin.AUDIO_MODE_OMNIDIRECTIONAL) {
            return TranslateSceneValues.SCENE_MODE_OMNI;
        }
        return TranslateSceneValues.SCENE_MODE_DIR;
    }

    private static int getDefaultCaptureSource() {
        if (DeviceManager.getInstance().getBoundDeviceModel() == DEVICE_MODEL_H6) {
            return SPEECH_CAPTURE_SOURCE_TWIN_AUDIO;
        }
        return SPEECH_CAPTURE_SOURCE_SCO;
    }

    private static int resolveTwinAudioMode(@NonNull String bizMode) {
        if (DeviceManager.getInstance().getBoundDeviceModel() == DEVICE_MODEL_H6) {
            return TranslateSceneValues.BIZ_MODE_TRANSLATE.equals(bizMode)
                    ? VNTwin.AUDIO_MODE_CONFERENCE
                    : VNTwin.AUDIO_MODE_OMNIDIRECTIONAL;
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

    private static int resolveTwinUploadSource1(int audioMode, @NonNull String bizMode) {
        if (TranslateSceneValues.BIZ_MODE_TRANSLATE.equals(bizMode)) {
            return VNTwin.AUDIO_UPLOAD_SOURCE_CUSTOM_A;
        }
        if (audioMode == VNTwin.AUDIO_MODE_NOISE_REDUCTION) {
            return VNTwin.AUDIO_UPLOAD_SOURCE_CUSTOM_A;
        }
        return VNTwin.AUDIO_UPLOAD_SOURCE_CUSTOM_A;
    }

    private static int resolveTwinUploadSource2(int audioMode, @NonNull String bizMode) {
        if (TranslateSceneValues.BIZ_MODE_TRANSLATE.equals(bizMode)) {
            return VNTwin.AUDIO_UPLOAD_SOURCE_NONE;
        }
        if (audioMode == VNTwin.AUDIO_MODE_NOISE_REDUCTION) {
            return VNTwin.AUDIO_UPLOAD_SOURCE_NONE;
        }
        return VNTwin.AUDIO_UPLOAD_SOURCE_CUSTOM_B;
    }

    private static int resolveTwinForwardChannel(int audioMode) {
        if (audioMode == VNTwin.AUDIO_MODE_NOISE_REDUCTION) {
            return 0;
        }
        return 0;
    }

    @NonNull
    private static List<AudioToTextNodeSpec> createProcessNodes(@NonNull CaptureSpec captureSpec,
                                                                @NonNull String func,
                                                                @NonNull String bizMode,
                                                                @NonNull String sourceLanguageId,
                                                                String targetLanguageId) {
        List<AudioToTextNodeSpec> nodes = new ArrayList<>();
        if (captureSpec.getSourceType() == CaptureSourceType.VN_TWIN_AUDIO) {
            if (TranslateSceneValues.BIZ_MODE_TRANSLATE.equals(bizMode)) {
                nodes.add(createAudioToTextNode("translate_ch0", TranslateSceneValues.CHANNEL_CH0, func, sourceLanguageId, targetLanguageId));
                return nodes;
            }
            String ch0SourceLanguageId = sourceLanguageId;
            String ch0TargetLanguageId = targetLanguageId;
            if (STT_FUNC_TRANSLATE.equals(func) && !TextUtils.isEmpty(targetLanguageId)) {
                ch0SourceLanguageId = targetLanguageId;
                ch0TargetLanguageId = sourceLanguageId;
            }
            nodes.add(createAudioToTextNode("translate_ch0", TranslateSceneValues.CHANNEL_CH0, func, ch0SourceLanguageId, ch0TargetLanguageId));
            nodes.add(createAudioToTextNode("translate_ch1", TranslateSceneValues.CHANNEL_CH1, func, sourceLanguageId, targetLanguageId));
            return nodes;
        }
        nodes.add(createAudioToTextNode("translate_main", TranslateSceneValues.CHANNEL_MAIN, func, sourceLanguageId, targetLanguageId));
        return nodes;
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

    @NonNull
    private static String getSelectedSourceLanguageId(@NonNull String func) {
        String engine = SttConfigManager.getInstance().getEngine();
        LanguageTag sourceTag = SttConfigManager.getInstance().getSourceLanTag(engine, func);
        return normalizeLegacyLanguageTag(sourceTag == null ? null : sourceTag.getTag());
    }

    @NonNull
    private static String getSelectedTargetLanguageId(@NonNull String func) {
        String engine = SttConfigManager.getInstance().getEngine();
        LanguageTag sourceTag = SttConfigManager.getInstance().getSourceLanTag(engine, func);
        if (sourceTag == null) {
            return "en";
        }
        LanguageTag targetTag = SttConfigManager.getInstance().getTargetLanTag(engine, func, sourceTag.getTag());
        return normalizeLegacyLanguageTag(targetTag == null ? null : targetTag.getTag());
    }

    @NonNull
    private static String normalizeLegacyLanguageTag(String legacyTag) {
        if (TextUtils.isEmpty(legacyTag)) {
            return "zh-Hans";
        }
        if ("zh-CN".equalsIgnoreCase(legacyTag)
                || "zh_cn".equalsIgnoreCase(legacyTag)
                || "zh-Hans".equalsIgnoreCase(legacyTag)
                || "cn".equalsIgnoreCase(legacyTag)) {
            return "zh-Hans";
        }
        if ("zh-TW".equalsIgnoreCase(legacyTag)
                || "zh_tw".equalsIgnoreCase(legacyTag)
                || "zh-Hant".equalsIgnoreCase(legacyTag)
                || "cht".equalsIgnoreCase(legacyTag)) {
            return "zh-Hant";
        }
        if ("en-US".equalsIgnoreCase(legacyTag) || "en_us".equalsIgnoreCase(legacyTag)) {
            return "en";
        }
        if ("ja-JP".equalsIgnoreCase(legacyTag) || "ja_jp".equalsIgnoreCase(legacyTag)) {
            return "ja";
        }
        if ("ko-KR".equalsIgnoreCase(legacyTag) || "ko_kr".equalsIgnoreCase(legacyTag)) {
            return "ko";
        }
        return legacyTag;
    }
}
