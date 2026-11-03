package com.jueyuantech.glasses.scene.speech.session;

import android.content.Context;

import androidx.annotation.NonNull;

import com.jueyuantech.glasses.scene.speech.api.SpeechCallback;
import com.jueyuantech.glasses.scene.speech.api.SpeechService;
import com.jueyuantech.glasses.scene.speech.api.SpeechSession;
import com.jueyuantech.glasses.scene.speech.api.SpeechSessionSpec;
import com.jueyuantech.glasses.scene.speech.capture.AudioChannelDescriptor;
import com.jueyuantech.glasses.scene.speech.capture.CaptureCallback;
import com.jueyuantech.glasses.scene.speech.capture.CaptureProvider;
import com.jueyuantech.glasses.scene.speech.capture.CaptureSourceType;
import com.jueyuantech.glasses.scene.speech.capture.PhoneCaptureProvider;
import com.jueyuantech.glasses.scene.speech.capture.ScoCaptureProvider;
import com.jueyuantech.glasses.scene.speech.capture.TwinAudioCaptureProvider;
import com.jueyuantech.glasses.scene.speech.capture.TwinCaptureSpec;
import com.jueyuantech.glasses.scene.speech.config.ProcessorRuntimeConfig;
import com.jueyuantech.glasses.scene.speech.config.SpeechConfigFacade;
import com.jueyuantech.glasses.scene.speech.process.ProcessNodeSpec;
import com.jueyuantech.glasses.scene.speech.process.ProcessNodeType;
import com.jueyuantech.glasses.scene.speech.process.audiototext.AudioToTextNodeSpec;
import com.jueyuantech.glasses.scene.speech.process.audiototext.AudioToTextProcessor;
import com.jueyuantech.glasses.scene.speech.process.audiototext.AudioToTextProcessorCallback;
import com.jueyuantech.glasses.scene.speech.process.audiototext.AudioToTextProcessorFactory;
import com.jueyuantech.glasses.scene.speech.process.audiototext.AudioToTextResult;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public final class SpeechSessionManager implements SpeechService {
    private static volatile SpeechSessionManager instance;
    private final Context appContext;
    // 采集期间持有音频焦点，暂停后台音乐；会话关闭时释放。
    private final SpeechAudioFocusManager audioFocusManager;

    private SpeechSessionManager(@NonNull Context context) {
        this.appContext = context.getApplicationContext();
        this.audioFocusManager = new SpeechAudioFocusManager(appContext);
    }

    @NonNull
    public static SpeechSessionManager getInstance(@NonNull Context context) {
        if (instance == null) {
            synchronized (SpeechSessionManager.class) {
                if (instance == null) {
                    instance = new SpeechSessionManager(context.getApplicationContext());
                }
            }
        }
        return instance;
    }

    @NonNull
    @Override
    public SpeechSession openSession(@NonNull SpeechSessionSpec spec, @NonNull SpeechCallback callback) {
        String sessionId = UUID.randomUUID().toString();
        CaptureProvider captureProvider = createCaptureProvider(spec);
        List<AudioToTextProcessor> processors = createAudioToTextProcessors(spec, callback, sessionId);
        Map<String, List<AudioToTextProcessor>> processorMap = buildProcessorMap(spec, processors);
        DefaultSpeechSession session = new DefaultSpeechSession(sessionId, captureProvider.getChannels(), () -> {
            captureProvider.stop();
            for (AudioToTextProcessor processor : processors) {
                processor.stop();
            }
            // 停止采集后释放音频焦点，让后台音乐恢复播放。
            audioFocusManager.release();
            callback.onSessionClosed(sessionId);
        });
        callback.onSessionStarted(sessionId);
        for (AudioToTextProcessor processor : processors) {
            processor.start();
        }
        // 开始采集前请求暂时性音频焦点，暂停后台音乐，避免背景声串入录音。
        audioFocusManager.acquire();
        captureProvider.start(new CaptureCallback() {
            @Override
            public void onCaptureStarted(@NonNull List<AudioChannelDescriptor> channels) {
                callback.onCaptureReady(sessionId, channels);
            }

            @Override
            public void onAudioFrame(@NonNull String channelId, @NonNull byte[] pcm) {
                if (spec.isAudioFrameCallbackEnabled()) {
                    callback.onAudioFrame(sessionId, channelId, pcm);
                }
                List<AudioToTextProcessor> targets = processorMap.get(channelId);
                if (targets == null) {
                    return;
                }
                for (AudioToTextProcessor processor : targets) {
                    processor.acceptAudio(pcm);
                }
            }

            @Override
            public void onCaptureError(@NonNull SpeechError error) {
                callback.onError(sessionId, error);
            }
        });
        return session;
    }

    @NonNull
    private CaptureProvider createCaptureProvider(@NonNull SpeechSessionSpec spec) {
        if (spec.getCaptureSpec().getSourceType() == CaptureSourceType.VN_TWIN_AUDIO) {
            return new TwinAudioCaptureProvider(appContext, (TwinCaptureSpec) spec.getCaptureSpec());
        }
        if (spec.getCaptureSpec().getSourceType() == CaptureSourceType.SCO) {
            return new ScoCaptureProvider(appContext);
        }
        return new PhoneCaptureProvider(appContext);
    }

    @NonNull
    private List<AudioToTextProcessor> createAudioToTextProcessors(@NonNull SpeechSessionSpec spec,
                                                               @NonNull SpeechCallback speechCallback,
                                                               @NonNull String sessionId) {
        List<AudioToTextProcessor> processors = new ArrayList<>();
        SpeechConfigFacade configFacade = SpeechConfigFacade.getInstance(appContext);
        for (ProcessNodeSpec processNode : spec.getProcessNodes()) {
            if (processNode.getNodeType() != ProcessNodeType.AUDIO_TO_TEXT) {
                continue;
            }
            AudioToTextNodeSpec nodeSpec = (AudioToTextNodeSpec) processNode;
            String processorId = resolveProcessorId(nodeSpec);
            ProcessorRuntimeConfig runtimeConfig = configFacade.resolveProcessorConfig(
                    processorId,
                    nodeSpec.getSourceLanguageId(),
                    nodeSpec.getTargetLanguageId()
            );
            processors.add(AudioToTextProcessorFactory.create(appContext, nodeSpec, runtimeConfig, new AudioToTextProcessorCallback() {
                @Override
                public void onProcessorReady(@NonNull String nodeId) {
                }

                @Override
                public void onResult(@NonNull AudioToTextResult result) {
                    speechCallback.onAudioToTextResult(sessionId, result);
                }

                @Override
                public void onError(@NonNull String nodeId, @NonNull SpeechError error) {
                    speechCallback.onError(sessionId, error);
                }
            }));
        }
        return processors;
    }

    @NonNull
    private Map<String, List<AudioToTextProcessor>> buildProcessorMap(@NonNull SpeechSessionSpec spec,
                                                                    @NonNull List<AudioToTextProcessor> processors) {
        Map<String, List<AudioToTextProcessor>> processorMap = new HashMap<>();
        int index = 0;
        for (ProcessNodeSpec processNode : spec.getProcessNodes()) {
            if (processNode.getNodeType() != ProcessNodeType.AUDIO_TO_TEXT) {
                continue;
            }
            List<AudioToTextProcessor> boundProcessors = processorMap.get(processNode.getInputId());
            if (boundProcessors == null) {
                boundProcessors = new ArrayList<>();
                processorMap.put(processNode.getInputId(), boundProcessors);
            }
            boundProcessors.add(processors.get(index));
            index++;
        }
        return processorMap;
    }

    @NonNull
    private String resolveProcessorId(@NonNull AudioToTextNodeSpec nodeSpec) {
        switch (nodeSpec.getEngineType()) {
            case AZURE:
                return nodeSpec.getTaskType() == com.jueyuantech.glasses.scene.speech.process.audiototext.AudioToTextTaskType.TRANSLATE
                        ? "azure.audio.translate"
                        : "azure.audio.transcribe";
            case IFLYTEK:
                return "iflytek.audio.transcribe";
            case AISPEECH:
            default:
                return "aispeech.audio.transcribe";
        }
    }
}


