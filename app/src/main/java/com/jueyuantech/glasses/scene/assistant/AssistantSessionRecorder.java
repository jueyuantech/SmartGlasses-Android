package com.jueyuantech.glasses.scene.assistant;

import android.content.Context;

import androidx.annotation.NonNull;

import com.jueyuantech.glasses.bean.SpeechMessage;
import com.jueyuantech.glasses.bean.SpeechSession;
import com.jueyuantech.glasses.db.DBHelper;

import java.util.UUID;

final class AssistantSessionRecorder {
    private static final int SESSION_STATE_COMPLETED = 1;
    private static final String FUNC_TYPE_ASSISTANT = "assistant";
    private static final String AUDIO_SOURCE_TONGYI = "tongyi";

    private final DBHelper dbHelper;
    private SessionRuntime currentRuntime;

    AssistantSessionRecorder(@NonNull Context context) {
        dbHelper = new DBHelper(context.getApplicationContext());
    }

    synchronized int ensureSessionStarted(@NonNull String sceneMode) {
        if (currentRuntime != null) {
            return (int) currentRuntime.sessionId;
        }

        long now = System.currentTimeMillis();
        SpeechSession session = new SpeechSession();
        session.setUuid(UUID.randomUUID().toString());
        session.setTitle("Assistant");
        session.setFuncType(FUNC_TYPE_ASSISTANT);
        session.setAudioSource(AUDIO_SOURCE_TONGYI);
        session.setSceneMode(sceneMode);
        session.setStartTime(now);
        session.setCreateDate(now);
        session.setUpdateDate(now);

        long sessionId = dbHelper.createSession(session);
        if (sessionId <= 0L) {
            return -1;
        }
        currentRuntime = new SessionRuntime(sessionId, now);
        return (int) sessionId;
    }

    synchronized void recordFinalMessage(int type, @NonNull String text) {
        if (currentRuntime == null || text.trim().isEmpty()) {
            return;
        }

        SpeechMessage message = new SpeechMessage();
        message.setSessionId(currentRuntime.sessionId);
        message.setSpeaker(resolveSpeaker(type));
        message.setType(resolveType(type));
        message.setOriginalText(text);
        message.setTranslatedText("");
        dbHelper.addMessage(message);
    }

    synchronized void finishSession() {
        SessionRuntime runtime = currentRuntime;
        currentRuntime = null;
        if (runtime == null) {
            return;
        }
        dbHelper.completeSession(runtime.sessionId, runtime.startTimeMs, System.currentTimeMillis(), SESSION_STATE_COMPLETED);
    }

    private String resolveSpeaker(int type) {
        switch (type) {
            case AssistantSceneMessage.TYPE_USER:
                return "user";
            case AssistantSceneMessage.TYPE_ASSISTANT:
                return "assistant";
            case AssistantSceneMessage.TYPE_HINT:
                return "hint";
            case AssistantSceneMessage.TYPE_SYSTEM:
            default:
                return "system";
        }
    }

    private String resolveType(int type) {
        switch (type) {
            case AssistantSceneMessage.TYPE_HINT:
                return "hint";
            case AssistantSceneMessage.TYPE_SYSTEM:
                return "sys";
            case AssistantSceneMessage.TYPE_USER:
            case AssistantSceneMessage.TYPE_ASSISTANT:
            default:
                return "stt";
        }
    }

    private static final class SessionRuntime {
        final long sessionId;
        final long startTimeMs;

        SessionRuntime(long sessionId, long startTimeMs) {
            this.sessionId = sessionId;
            this.startTimeMs = startTimeMs;
        }
    }
}
