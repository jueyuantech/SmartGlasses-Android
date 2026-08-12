package com.jueyuantech.glasses.scene.speech.api;

import androidx.annotation.NonNull;

import com.jueyuantech.glasses.scene.speech.capture.CaptureSpec;
import com.jueyuantech.glasses.scene.speech.process.ProcessNodeSpec;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public final class SpeechSessionSpec {
    @NonNull
    private final String sceneId;
    @NonNull
    private final CaptureSpec captureSpec;
    @NonNull
    private final List<ProcessNodeSpec> processNodes;
    private final boolean enableAudioFrameCallback;

    private SpeechSessionSpec(@NonNull Builder builder) {
        this.sceneId = builder.sceneId;
        this.captureSpec = builder.captureSpec;
        this.processNodes = Collections.unmodifiableList(new ArrayList<>(builder.processNodes));
        this.enableAudioFrameCallback = builder.enableAudioFrameCallback;
    }

    @NonNull
    public String getSceneId() {
        return sceneId;
    }

    @NonNull
    public CaptureSpec getCaptureSpec() {
        return captureSpec;
    }

    @NonNull
    public List<ProcessNodeSpec> getProcessNodes() {
        return processNodes;
    }

    public boolean isAudioFrameCallbackEnabled() {
        return enableAudioFrameCallback;
    }

    @NonNull
    public static Builder builder(@NonNull String sceneId, @NonNull CaptureSpec captureSpec) {
        return new Builder(sceneId, captureSpec);
    }

    public static final class Builder {
        private final String sceneId;
        private final CaptureSpec captureSpec;
        private final List<ProcessNodeSpec> processNodes = new ArrayList<>();
        private boolean enableAudioFrameCallback;

        private Builder(@NonNull String sceneId, @NonNull CaptureSpec captureSpec) {
            this.sceneId = sceneId;
            this.captureSpec = captureSpec;
        }

        @NonNull
        public Builder addProcessNode(@NonNull ProcessNodeSpec nodeSpec) {
            processNodes.add(nodeSpec);
            return this;
        }

        @NonNull
        public Builder enableAudioFrameCallback(boolean enabled) {
            this.enableAudioFrameCallback = enabled;
            return this;
        }

        @NonNull
        public SpeechSessionSpec build() {
            return new SpeechSessionSpec(this);
        }
    }
}


