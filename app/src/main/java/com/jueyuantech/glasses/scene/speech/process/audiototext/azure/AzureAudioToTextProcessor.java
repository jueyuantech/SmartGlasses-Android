package com.jueyuantech.glasses.scene.speech.process.audiototext.azure;

import android.content.Context;
import android.text.TextUtils;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.google.gson.Gson;
import com.jueyuantech.glasses.scene.speech.config.ProcessorRuntimeConfig;
import com.jueyuantech.glasses.scene.speech.process.audiototext.AudioToTextNodeSpec;
import com.jueyuantech.glasses.scene.speech.process.audiototext.AudioToTextProcessor;
import com.jueyuantech.glasses.scene.speech.process.audiototext.AudioToTextProcessorCallback;
import com.jueyuantech.glasses.scene.speech.process.audiototext.AudioToTextResult;
import com.jueyuantech.glasses.scene.speech.process.audiototext.AudioToTextTaskType;
import com.jueyuantech.glasses.scene.speech.session.SpeechError;
import com.jueyuantech.glasses.util.LogUtil;
import com.microsoft.cognitiveservices.speech.CancellationReason;
import com.microsoft.cognitiveservices.speech.ResultReason;
import com.microsoft.cognitiveservices.speech.SpeechConfig;
import com.microsoft.cognitiveservices.speech.SpeechRecognizer;
import com.microsoft.cognitiveservices.speech.audio.AudioConfig;
import com.microsoft.cognitiveservices.speech.audio.AudioInputStream;
import com.microsoft.cognitiveservices.speech.audio.PushAudioInputStream;
import com.microsoft.cognitiveservices.speech.translation.SpeechTranslationConfig;
import com.microsoft.cognitiveservices.speech.translation.TranslationRecognizer;

import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.concurrent.TimeoutException;

public final class AzureAudioToTextProcessor implements AudioToTextProcessor {
    private static final String AZURE_SERVICE_ID = "";
    private static final boolean USE_LOCAL_PARAM = false;

    private final Context appContext;
    private final AudioToTextNodeSpec nodeSpec;
    private final ProcessorRuntimeConfig runtimeConfig;
    private final AudioToTextProcessorCallback callback;
    private final Gson gson = new Gson();
    private final Object stateLock = new Object();
    private final ArrayDeque<byte[]> pendingAudioQueue = new ArrayDeque<>();
    private static final int MAX_PENDING_AUDIO_CHUNKS = 128;

    private PushAudioInputStream pushStream;
    private AudioConfig audioConfig;
    private SpeechConfig speechConfig;
    private SpeechTranslationConfig speechTranslationConfig;
    private SpeechRecognizer recognizer;
    private TranslationRecognizer translationRecognizer;

    private long segmentId;
    private boolean segmentEnd = true;
    private String transcribedText;
    private String translatedText;
    private volatile boolean stopped;
    private volatile boolean processorReady;

    public AzureAudioToTextProcessor(@NonNull Context context,
                                   @NonNull AudioToTextNodeSpec nodeSpec,
                                   @NonNull ProcessorRuntimeConfig runtimeConfig,
                                   @NonNull AudioToTextProcessorCallback callback) {
        this.appContext = context.getApplicationContext();
        this.nodeSpec = nodeSpec;
        this.runtimeConfig = runtimeConfig;
        this.callback = callback;
    }

    @Override
    public void start() {
        stopped = false;
        processorReady = false;
        segmentId = 0L;
        segmentEnd = true;
        transcribedText = null;
        translatedText = null;
        synchronized (stateLock) {
            pendingAudioQueue.clear();
        }
        Thread startThread = new Thread(this::startOnWorker,
                "azure-processor-" + nodeSpec.getNodeId());
        startThread.start();
    }

    @Override
    public void acceptAudio(@NonNull byte[] pcm) {
        if (stopped || pcm.length == 0) {
            return;
        }
        if (!processorReady || pushStream == null) {
            enqueuePendingAudio(pcm);
            return;
        }
        pushStream.write(pcm);
    }

    @Override
    public void stop() {
        stopped = true;
        processorReady = false;
        synchronized (stateLock) {
            pendingAudioQueue.clear();
        }
        try {
            if (recognizer != null) {
                recognizer.stopContinuousRecognitionAsync().get();
            }
            if (translationRecognizer != null) {
                translationRecognizer.stopContinuousRecognitionAsync().get();
            }
        } catch (Exception e) {
            LogUtil.w("Azure processor stop failed, nodeId=" + nodeSpec.getNodeId()
                    + ", type=" + e.getClass().getSimpleName()
                    + ", message=" + e.getMessage());
        } finally {
            closeQuietly();
        }
    }

    private void bindTranscribeEvents() {
        recognizer.sessionStarted.addEventListener((s, e) -> {
            processorReady = true;
            flushPendingAudio();
            callback.onProcessorReady(nodeSpec.getNodeId());
        });
        recognizer.recognizing.addEventListener((s, e) -> {
            if (segmentEnd) {
                segmentEnd = false;
                segmentId = System.currentTimeMillis();
            }
            transcribedText = e.getResult().getText();
            if (!TextUtils.isEmpty(transcribedText)) {
                dispatchResult(false);
            }
        });
        recognizer.recognized.addEventListener((s, e) -> {
            segmentEnd = true;
            if (e.getResult().getReason() == ResultReason.RecognizedSpeech) {
                transcribedText = e.getResult().getText();
                if (!TextUtils.isEmpty(transcribedText)) {
                    dispatchResult(true);
                }
            }
        });
        recognizer.canceled.addEventListener((s, e) -> {
            if (e.getReason() == CancellationReason.Error) {
                LogUtil.e("Azure transcribe canceled: nodeId=" + nodeSpec.getNodeId()
                        + ", code=" + e.getErrorCode().getValue()
                        + ", details=" + e.getErrorDetails());
                callback.onError(nodeSpec.getNodeId(), new SpeechError(e.getErrorCode().getValue(), e.getErrorDetails()));
            }
        });
    }

    private void bindTranslateEvents() {
        translationRecognizer.sessionStarted.addEventListener((s, e) -> {
            processorReady = true;
            flushPendingAudio();
            callback.onProcessorReady(nodeSpec.getNodeId());
        });
        translationRecognizer.recognizing.addEventListener((s, e) -> {
            if (segmentEnd) {
                segmentEnd = false;
                segmentId = System.currentTimeMillis();
            }
            transcribedText = e.getResult().getText();
            translatedText = getTranslationResult(e.getResult().getTranslations().get(runtimeConfig.getTargetVendorTag()));
            if (!TextUtils.isEmpty(transcribedText)) {
                dispatchResult(false);
            }
        });
        translationRecognizer.recognized.addEventListener((s, e) -> {
            segmentEnd = true;
            if (e.getResult().getReason() == ResultReason.TranslatedSpeech) {
                transcribedText = e.getResult().getText();
                translatedText = getTranslationResult(e.getResult().getTranslations().get(runtimeConfig.getTargetVendorTag()));
                if (!TextUtils.isEmpty(transcribedText)) {
                    dispatchResult(true);
                }
            }
        });
        translationRecognizer.canceled.addEventListener((s, e) -> {
            if (e.getReason() == CancellationReason.Error) {
                LogUtil.e("Azure translate canceled: nodeId=" + nodeSpec.getNodeId()
                        + ", code=" + e.getErrorCode().getValue()
                        + ", details=" + e.getErrorDetails());
                callback.onError(nodeSpec.getNodeId(), new SpeechError(e.getErrorCode().getValue(), e.getErrorDetails()));
            }
        });
    }

    private void dispatchResult(boolean isFinal) {
        callback.onResult(new AudioToTextResult(
                nodeSpec.getNodeId(),
                nodeSpec.getInputId(),
                nodeSpec.getTaskType(),
                transcribedText,
                translatedText,
                isFinal
        ));
    }

    @NonNull
    private String resolveSpeechRecognitionLanguage() {
        String sourceVendorTag = runtimeConfig.getSourceVendorTag();
        if (TextUtils.isEmpty(sourceVendorTag)) {
            return "";
        }
        if (nodeSpec.getTaskType() == AudioToTextTaskType.TRANSLATE) {
            if ("zh-Hans".equalsIgnoreCase(sourceVendorTag)) {
                return "zh-CN";
            }
            if ("zh-Hant".equalsIgnoreCase(sourceVendorTag)) {
                return "zh-TW";
            }
            if ("en".equalsIgnoreCase(sourceVendorTag)) {
                return "en-US";
            }
            if ("ja".equalsIgnoreCase(sourceVendorTag)) {
                return "ja-JP";
            }
            if ("ko".equalsIgnoreCase(sourceVendorTag)) {
                return "ko-KR";
            }
        }
        return sourceVendorTag;
    }

    @Nullable
    private String getTranslationResult(@Nullable String value) {
        return TextUtils.isEmpty(value) ? null : value;
    }

    private void startOnWorker() {
        try {
            String speechRecognitionLanguage = resolveSpeechRecognitionLanguage();
            // TODO init serviceParam
            String serviceParam = "";
            if (stopped) {
                return;
            }
            initConfigs(serviceParam, speechRecognitionLanguage);
            createAudioPipeline();
            if (nodeSpec.getTaskType() == AudioToTextTaskType.TRANSLATE) {
                translationRecognizer.startContinuousRecognitionAsync().get();
            } else {
                recognizer.startContinuousRecognitionAsync().get();
            }
        } catch (Exception e) {
            LogUtil.e("Azure processor start failed: nodeId=" + nodeSpec.getNodeId()
                    + ", type=" + e.getClass().getSimpleName()
                    + ", message=" + e.getMessage());
            callback.onError(nodeSpec.getNodeId(), new SpeechError(1202, e.getMessage() == null ? "Azure processor start failed" : e.getMessage()));
        }
    }

    private void initConfigs(@NonNull String serviceParam, @NonNull String speechRecognitionLanguage) {
        Param param = gson.fromJson(serviceParam, Param.class);
        speechConfig = null;
        speechTranslationConfig = null;
        if (nodeSpec.getTaskType() == AudioToTextTaskType.TRANSLATE) {
            speechTranslationConfig = SpeechTranslationConfig.fromSubscription(param.key, param.region);
            speechTranslationConfig.setSpeechRecognitionLanguage(speechRecognitionLanguage);
            if (!TextUtils.isEmpty(runtimeConfig.getTargetVendorTag())) {
                speechTranslationConfig.addTargetLanguage(runtimeConfig.getTargetVendorTag());
            }
        } else {
            speechConfig = SpeechConfig.fromSubscription(param.key, param.region);
            speechConfig.setSpeechRecognitionLanguage(speechRecognitionLanguage);
        }
    }

    private void createAudioPipeline() {
        closeQuietly();
        pushStream = AudioInputStream.createPushStream();
        audioConfig = AudioConfig.fromStreamInput(pushStream);
        if (nodeSpec.getTaskType() == AudioToTextTaskType.TRANSLATE) {
            if (speechTranslationConfig == null) {
                throw new IllegalStateException("Azure translation config is not initialized.");
            }
            translationRecognizer = new TranslationRecognizer(speechTranslationConfig, audioConfig);
            bindTranslateEvents();
        } else {
            if (speechConfig == null) {
                throw new IllegalStateException("Azure speech config is not initialized.");
            }
            recognizer = new SpeechRecognizer(speechConfig, audioConfig);
            bindTranscribeEvents();
        }
    }

    private void enqueuePendingAudio(@NonNull byte[] pcm) {
        synchronized (stateLock) {
            if (pendingAudioQueue.size() >= MAX_PENDING_AUDIO_CHUNKS) {
                pendingAudioQueue.pollFirst();
            }
            pendingAudioQueue.offerLast(Arrays.copyOf(pcm, pcm.length));
        }
    }

    private void flushPendingAudio() {
        while (!stopped) {
            byte[] pcm;
            synchronized (stateLock) {
                pcm = pendingAudioQueue.pollFirst();
            }
            if (pcm == null) {
                return;
            }
            if (pushStream != null) {
                pushStream.write(pcm);
            }
        }
    }

    private void closeQuietly() {
        if (recognizer != null) {
            recognizer.close();
            recognizer = null;
        }
        if (translationRecognizer != null) {
            translationRecognizer.close();
            translationRecognizer = null;
        }
        if (audioConfig != null) {
            audioConfig.close();
            audioConfig = null;
        }
        if (pushStream != null) {
            pushStream.close();
            pushStream = null;
        }
    }

    @NonNull
    private String getLocalParam() {
        return "";
    }

    private static final class Param {
        String key;
        String region;
    }
}
