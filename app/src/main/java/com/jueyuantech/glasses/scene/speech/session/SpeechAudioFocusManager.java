package com.jueyuantech.glasses.scene.speech.session;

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
 * 语音采集（翻译/转写/会议记录）期间的音频焦点管理。
 * 会话开启、开始采集前请求暂时性音频焦点（AUDIOFOCUS_GAIN_TRANSIENT），
 * 系统会通知后台音乐等播放器暂停播放，避免背景声干扰采集；
 * 会话关闭、停止采集时释放焦点，后台音乐可恢复播放。
 */
final class SpeechAudioFocusManager {
    private static final String LOG_PREFIX = "speech focus: ";

    private final AudioManager audioManager;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());

    @Nullable
    private AudioFocusRequest audioFocusRequest;
    private boolean holding;

    SpeechAudioFocusManager(@NonNull Context context) {
        this.audioManager = (AudioManager) context.getApplicationContext()
                .getSystemService(Context.AUDIO_SERVICE);
    }

    /**
     * 请求暂时性音频焦点，使后台音乐暂停。
     * 请求失败时只记日志、不中断采集；
     */
    void acquire() {
        if (holding) {
            return;
        }
        try {
            AudioFocusRequest request = new AudioFocusRequest.Builder(
                    AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
                    .setAudioAttributes(new AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_MEDIA)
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
            // LOSS_TRANSIENT / LOSS_TRANSIENT_CAN_DUCK：只是暂时让出，不中断采集。
            return;
        }
        LogUtil.i(LOG_PREFIX + "audio focus lost, releasing");
        release();
    }
}
