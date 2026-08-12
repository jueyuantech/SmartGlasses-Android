package com.jueyuantech.glasses.scene.translate;

final class TranslateSceneFeatures {
    // Controls pause/resume handling for the current translate/transcribe scene.
    static final boolean ENABLE_PAUSE_RESUME_CONTROL = false;

    // Whether to push a "Listening..." HINT to the eyewear after a period of silence
    // following a speech result (i.e. in-progress timeout). false means the device
    // UI stays on the last transcribed/translated sentence instead of resetting to
    // the listening hint.
    static final boolean ENABLE_IN_PROGRESS_LISTENING_HINT = false;

    // Silence timeout (ms) used by the in-progress listening hint timer.
    static final long LISTENING_HINT_SILENCE_TIMEOUT_MS = 2000L;

    private TranslateSceneFeatures() {
    }
}
