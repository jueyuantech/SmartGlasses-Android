package com.jueyuantech.glasses.scene.assistant;

import android.content.Context;
import android.media.AudioAttributes;
import android.media.AudioFocusRequest;
import android.media.AudioManager;
import android.os.Handler;
import android.os.Looper;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import com.jueyuantech.glasses.util.LogUtil;

/**
 * 语音助手录音期间的音频焦点管理。
 * 开始录音前请求暂时性音频焦点（AUDIOFOCUS_GAIN_TRANSIENT），系统会通知后台音乐播放器
 * 暂停播放，避免背景音乐串入录音；录音结束或会话销毁时释放焦点，音乐播放器可恢复播放。
 */
final class AssistantAudioFocusManager {
    private static final String LOG_PREFIX = "assistant focus: ";

    interface FocusLostListener {
        void onAudioFocusLost();
    }

    private final AudioManager audioManager;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    @NonNull
    private final FocusLostListener focusLostListener;

    @Nullable
    private AudioFocusRequest audioFocusRequest;
    private boolean holding = false;

    AssistantAudioFocusManager(@NonNull Context context, @NonNull FocusLostListener focusLostListener) {
        this.audioManager = (AudioManager) context.getApplicationContext()
                .getSystemService(Context.AUDIO_SERVICE);
        this.focusLostListener = focusLostListener;
    }

    /**
     * 请求暂时性音频焦点，使后台音乐暂停。
     * 请求失败时只记日志、不中断录音；
     */
    void acquire() {
        if (holding) {
            return;
        }
        try {
            AudioFocusRequest request = new AudioFocusRequest.Builder(
                    AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
                    .setAudioAttributes(new AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_ASSISTANT)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                            .build())
                    .setOnAudioFocusChangeListener(this::onAudioFocusChange, mainHandler)
                    .build();
            audioFocusRequest = request;
            int result = audioManager.requestAudioFocus(request);
            holding = result == AudioManager.AUDIOFOCUS_REQUEST_GRANTED;
            LogUtil.i(LOG_PREFIX + "acquire result=" + result + " holding=" + holding);
        } catch (Throwable t) {
            LogUtil.e(LOG_PREFIX + "acquire failed: " + t.getMessage());
        }
    }

    /**
     * 释放音频焦点，让后台音乐恢复播放。
     */
    void release() {
        if (!holding) {
            return;
        }
        holding = false;
        try {
            AudioFocusRequest request = audioFocusRequest;
            if (request != null) {
                audioManager.abandonAudioFocusRequest(request);
                LogUtil.i(LOG_PREFIX + "released");
            }
        } catch (Throwable t) {
            LogUtil.e(LOG_PREFIX + "release failed: " + t.getMessage());
        }
    }

    private void onAudioFocusChange(int focusChange) {
        if (focusChange != AudioManager.AUDIOFOCUS_LOSS) {
            // LOSS_TRANSIENT / LOSS_TRANSIENT_CAN_DUCK：只是暂时让出，不中断录音。
            return;
        }
        LogUtil.i(LOG_PREFIX + "audio focus lost, notify listener");
        release();
        focusLostListener.onAudioFocusLost();
    }
}
