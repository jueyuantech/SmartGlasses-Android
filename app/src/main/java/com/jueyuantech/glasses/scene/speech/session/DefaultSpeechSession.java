package com.jueyuantech.glasses.scene.speech.session;

import androidx.annotation.NonNull;

import com.jueyuantech.glasses.scene.speech.api.SpeechSession;
import com.jueyuantech.glasses.scene.speech.capture.AudioChannelDescriptor;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

final class DefaultSpeechSession implements SpeechSession {
    private final String sessionId;
    private final List<AudioChannelDescriptor> channels;
    private final Runnable onClose;
    private boolean running = true;

    DefaultSpeechSession(@NonNull String sessionId,
                         @NonNull List<AudioChannelDescriptor> channels,
                         @NonNull Runnable onClose) {
        this.sessionId = sessionId;
        this.channels = Collections.unmodifiableList(new ArrayList<>(channels));
        this.onClose = onClose;
    }

    @NonNull
    @Override
    public String getSessionId() {
        return sessionId;
    }

    @Override
    public boolean isRunning() {
        return running;
    }

    @NonNull
    @Override
    public List<AudioChannelDescriptor> getChannels() {
        return channels;
    }

    @Override
    public void close() {
        if (!running) {
            return;
        }
        running = false;
        onClose.run();
    }
}


