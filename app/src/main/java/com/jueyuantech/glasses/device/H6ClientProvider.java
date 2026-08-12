package com.jueyuantech.glasses.device;

import androidx.annotation.Nullable;

import com.jytekai.floatair.device.ext.FAAppTransport;
import com.jytekai.floatair.device.ext.assistant.AssistantExtClient;
import com.jytekai.floatair.device.ext.gallery.GalleryExtClient;
import com.jytekai.floatair.device.ext.minutes.MinutesExtClient;
import com.jytekai.floatair.device.ext.nav.NavExtClient;
import com.jytekai.floatair.device.ext.prompter.PrompterExtClient;
import com.jytekai.floatair.device.ext.translate.TranscribeExtClient;
import com.jytekai.floatair.device.ext.translate.TranslateExtClient;

public final class H6ClientProvider {
    private static final H6ClientProvider INSTANCE = new H6ClientProvider();

    @Nullable
    private FAAppTransport transport;
    @Nullable
    private PrompterExtClient prompterClient;
    @Nullable
    private PrompterExtClient.Listener prompterListener;
    @Nullable
    private FAAppTransport prompterTransport;
    @Nullable
    private TranscribeExtClient transcribeClient;
    @Nullable
    private TranscribeExtClient.Listener transcribeListener;
    @Nullable
    private FAAppTransport transcribeTransport;
    @Nullable
    private TranslateExtClient translateClient;
    @Nullable
    private TranslateExtClient.Listener translateListener;
    @Nullable
    private FAAppTransport translateTransport;
    @Nullable
    private GalleryExtClient galleryClient;
    @Nullable
    private GalleryExtClient.Listener galleryListener;
    @Nullable
    private FAAppTransport galleryTransport;
    @Nullable
    private NavExtClient navClient;
    @Nullable
    private NavExtClient.Listener navListener;
    @Nullable
    private FAAppTransport navTransport;
    @Nullable
    private AssistantExtClient aiClient;
    @Nullable
    private AssistantExtClient.Listener aiListener;
    @Nullable
    private FAAppTransport aiTransport;
    @Nullable
    private MinutesExtClient minutesClient;
    @Nullable
    private MinutesExtClient.Listener minutesListener;
    @Nullable
    private FAAppTransport minutesTransport;

    private H6ClientProvider() {
    }

    public static H6ClientProvider getInstance() {
        return INSTANCE;
    }

    public synchronized void installTransport(@Nullable FAAppTransport transport) {
        if (this.transport == transport) {
            return;
        }
        clearPrompterClientLocked();
        clearTranscribeClientLocked();
        clearTranslateClientLocked();
        clearGalleryClientLocked();
        clearNavClientLocked();
        clearAiClientLocked();
        clearMinutesClientLocked();
        this.transport = transport;
    }

    public synchronized void clearTransport(@Nullable FAAppTransport transport) {
        if (transport == null || this.transport != transport) {
            return;
        }
        clearPrompterClientLocked();
        clearTranscribeClientLocked();
        clearTranslateClientLocked();
        clearGalleryClientLocked();
        clearNavClientLocked();
        clearAiClientLocked();
        clearMinutesClientLocked();
        this.transport = null;
    }

    @Nullable
    public synchronized PrompterExtClient getPrompterClient(@Nullable PrompterExtClient.Listener listener) {
        if (listener == null || transport == null) {
            return null;
        }
        if (prompterClient != null
                && prompterTransport == transport
                && prompterListener == listener
                && prompterClient.isRegistered()) {
            return prompterClient;
        }
        clearPrompterClientLocked();
        PrompterExtClient client = new PrompterExtClient(transport);
        if (!client.register(listener)) {
            client.unregister();
            return null;
        }
        prompterClient = client;
        prompterListener = listener;
        prompterTransport = transport;
        return client;
    }

    @Nullable
    public synchronized TranscribeExtClient getTranscribeClient(@Nullable TranscribeExtClient.Listener listener) {
        if (listener == null || transport == null) {
            return null;
        }
        if (transcribeClient != null
                && transcribeTransport == transport
                && transcribeListener == listener
                && transcribeClient.isRegistered()) {
            return transcribeClient;
        }
        clearTranscribeClientLocked();
        TranscribeExtClient client = new TranscribeExtClient(transport);
        if (!client.register(listener)) {
            client.unregister();
            return null;
        }
        transcribeClient = client;
        transcribeListener = listener;
        transcribeTransport = transport;
        return client;
    }

    @Nullable
    public synchronized TranslateExtClient getTranslateClient(@Nullable TranslateExtClient.Listener listener) {
        if (listener == null || transport == null) {
            return null;
        }
        if (translateClient != null
                && translateTransport == transport
                && translateListener == listener
                && translateClient.isRegistered()) {
            return translateClient;
        }
        clearTranslateClientLocked();
        TranslateExtClient client = new TranslateExtClient(transport);
        if (!client.register(listener)) {
            client.unregister();
            return null;
        }
        translateClient = client;
        translateListener = listener;
        translateTransport = transport;
        return client;
    }

    @Nullable
    public synchronized GalleryExtClient getGalleryClient(@Nullable GalleryExtClient.Listener listener) {
        if (listener == null || transport == null) {
            return null;
        }
        if (galleryClient != null
                && galleryTransport == transport
                && galleryListener == listener
                && galleryClient.isRegistered()) {
            return galleryClient;
        }
        clearGalleryClientLocked();
        GalleryExtClient client = new GalleryExtClient(transport);
        if (!client.register(listener)) {
            client.unregister();
            return null;
        }
        galleryClient = client;
        galleryListener = listener;
        galleryTransport = transport;
        return client;
    }

    @Nullable
    public synchronized NavExtClient getNavClient(@Nullable NavExtClient.Listener listener) {
        if (listener == null || transport == null) {
            return null;
        }
        if (navClient != null
                && navTransport == transport
                && navListener == listener
                && navClient.isRegistered()) {
            return navClient;
        }
        clearNavClientLocked();
        NavExtClient client = new NavExtClient(transport);
        if (!client.register(listener)) {
            client.unregister();
            return null;
        }
        navClient = client;
        navListener = listener;
        navTransport = transport;
        return client;
    }

    @Nullable
    public synchronized AssistantExtClient getAiClient(@Nullable AssistantExtClient.Listener listener) {
        if (listener == null || transport == null) {
            return null;
        }
        if (aiClient != null
                && aiTransport == transport
                && aiListener == listener
                && aiClient.isRegistered()) {
            return aiClient;
        }
        clearAiClientLocked();
        AssistantExtClient client = new AssistantExtClient(transport);
        if (!client.register(listener)) {
            client.unregister();
            return null;
        }
        aiClient = client;
        aiListener = listener;
        aiTransport = transport;
        return client;
    }

    @Nullable
    public synchronized MinutesExtClient getMinutesClient(@Nullable MinutesExtClient.Listener listener) {
        if (listener == null || transport == null) {
            return null;
        }
        if (minutesClient != null
                && minutesTransport == transport
                && minutesListener == listener
                && minutesClient.isRegistered()) {
            return minutesClient;
        }
        clearMinutesClientLocked();
        MinutesExtClient client = new MinutesExtClient(transport);
        if (!client.register(listener)) {
            client.unregister();
            return null;
        }
        minutesClient = client;
        minutesListener = listener;
        minutesTransport = transport;
        return client;
    }

    public synchronized void releasePrompterClient(@Nullable PrompterExtClient client) {
        if (client == null || client != prompterClient) {
            return;
        }
        clearPrompterClientLocked();
    }

    public synchronized void releaseTranscribeClient(@Nullable TranscribeExtClient client) {
        if (client == null || client != transcribeClient) {
            return;
        }
        clearTranscribeClientLocked();
    }

    public synchronized void releaseTranslateClient(@Nullable TranslateExtClient client) {
        if (client == null || client != translateClient) {
            return;
        }
        clearTranslateClientLocked();
    }

    public synchronized void releaseGalleryClient(@Nullable GalleryExtClient client) {
        if (client == null || client != galleryClient) {
            return;
        }
        clearGalleryClientLocked();
    }

    public synchronized void releaseNavClient(@Nullable NavExtClient client) {
        if (client == null || client != navClient) {
            return;
        }
        clearNavClientLocked();
    }

    public synchronized void releaseAiClient(@Nullable AssistantExtClient client) {
        if (client == null || client != aiClient) {
            return;
        }
        clearAiClientLocked();
    }

    public synchronized void releaseMinutesClient(@Nullable MinutesExtClient client) {
        if (client == null || client != minutesClient) {
            return;
        }
        clearMinutesClientLocked();
    }

    private void clearPrompterClientLocked() {
        if (prompterClient != null) {
            prompterClient.unregister();
        }
        prompterClient = null;
        prompterListener = null;
        prompterTransport = null;
    }

    private void clearTranscribeClientLocked() {
        if (transcribeClient != null) {
            transcribeClient.unregister();
        }
        transcribeClient = null;
        transcribeListener = null;
        transcribeTransport = null;
    }

    private void clearTranslateClientLocked() {
        if (translateClient != null) {
            translateClient.unregister();
        }
        translateClient = null;
        translateListener = null;
        translateTransport = null;
    }

    private void clearGalleryClientLocked() {
        if (galleryClient != null) {
            galleryClient.unregister();
        }
        galleryClient = null;
        galleryListener = null;
        galleryTransport = null;
    }

    private void clearNavClientLocked() {
        if (navClient != null) {
            navClient.unregister();
        }
        navClient = null;
        navListener = null;
        navTransport = null;
    }

    private void clearAiClientLocked() {
        if (aiClient != null) {
            aiClient.unregister();
        }
        aiClient = null;
        aiListener = null;
        aiTransport = null;
    }

    private void clearMinutesClientLocked() {
        if (minutesClient != null) {
            minutesClient.unregister();
        }
        minutesClient = null;
        minutesListener = null;
        minutesTransport = null;
    }
}
