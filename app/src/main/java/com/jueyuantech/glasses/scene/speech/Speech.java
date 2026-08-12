package com.jueyuantech.glasses.scene.speech;

import android.content.Context;

import androidx.annotation.NonNull;

import com.jueyuantech.glasses.scene.speech.api.SpeechService;
import com.jueyuantech.glasses.scene.speech.session.SpeechSessionManager;

public final class Speech {
    private Speech() {
    }

    @NonNull
    public static SpeechService service(@NonNull Context context) {
        return SpeechSessionManager.getInstance(context);
    }
}


