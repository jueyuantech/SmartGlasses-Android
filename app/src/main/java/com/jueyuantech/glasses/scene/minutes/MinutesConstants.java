package com.jueyuantech.glasses.scene.minutes;

public final class MinutesConstants {
    // 会议纪要音频统一落在同一个目录，便于录音、播放和删除共用。
    static final String AUDIO_DIR_NAME = "MinutesSessions";

    // 会议纪要只订阅音频帧，不挂实时处理节点。
    static final String SPEECH_SCENE_NAME = "minutes_scene";

    public static final int REMOTE_VIEW_ID = 1002;
    static final int REMOTE_STATE_IDLE = 0;
    static final int REMOTE_STATE_RECORDING = 1;
    static final int REMOTE_TICK_START_SECONDS = 1;

    private MinutesConstants() {
    }
}
