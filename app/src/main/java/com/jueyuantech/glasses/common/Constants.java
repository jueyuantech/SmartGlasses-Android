package com.jueyuantech.glasses.common;

import com.jueyuantech.venussdk.VNTwin;

public class Constants {
    public final static String MMKV_AGREEMENT_ACCEPT_KEY = "agreementAccept";
    public final static int AGREEMENT_UNACCEPTED = 0;
    public final static int AGREEMENT_ACCEPTED = 1;
    public final static int AGREEMENT_ACCEPT_DEFAULT = AGREEMENT_UNACCEPTED;

    public final static String MMKV_SIMPLIFIED_MODE_KEY = "simplifiedMode";
    public final static int SIMPLIFIED_MODE_DISABLED = 0;
    public final static int SIMPLIFIED_MODE_ENABLED = 1;
    public final static int SIMPLIFIED_MODE_DEFAULT = SIMPLIFIED_MODE_ENABLED;

    public final static String MMKV_TEXT_MODE_KEY = "textMode";
    public final static int TEXT_MODE_CURRENT_ONLY = 0;
    public final static int TEXT_MODE_CURRENT_AND_HISTORICAL = 1;
    public final static int TEXT_MODE_DEFAULT = TEXT_MODE_CURRENT_ONLY;

    public final static String MMKV_TRANS_SHOW_MODE_KEY = "transShowMode";
    public final static int TRANS_SHOW_MODE_TRANSLATION_ONLY = 0;
    public final static int TRANS_SHOW_MODE_ORIGINAL_AND_TRANSLATION = 1;
    public final static int TRANS_SHOW_MODE_ORIGINAL_ONLY = 2;
    public final static int TRANS_SHOW_MODE_DEFAULT = TRANS_SHOW_MODE_ORIGINAL_AND_TRANSLATION;

    public final static String MMKV_TRANS_TTS_KEY = "transTts";
    public final static int TRANS_TTS_DISABLED = 0;
    public final static int TRANS_TTS_ENABLED = 1;

    public final static String MMKV_ASSISTANT_TTS_KEY = "assistantTts";
    public final static int ASSISTANT_TTS_DISABLED = 0;
    public final static int ASSISTANT_TTS_ENABLED = 1;
    public final static int ASSISTANT_TTS_DEFAULT = ASSISTANT_TTS_DISABLED;

    public final static String MMKV_ASSISTANT_CONTINUOUS_DIALOG_KEY = "assistantContinuousDialog";
    public final static int ASSISTANT_CONTINUOUS_DIALOG_DISABLED = 0;
    public final static int ASSISTANT_CONTINUOUS_DIALOG_ENABLED = 1;
    public final static int ASSISTANT_CONTINUOUS_DIALOG_DEFAULT = ASSISTANT_CONTINUOUS_DIALOG_DISABLED;

    public final static String MMKV_ASSISTANT_INPUT_MODE = "assistantInputMode";
    public final static int ASSISTANT_INPUT_MODE_VOICE = 0;
    public final static int ASSISTANT_INPUT_MODE_TEXT = 1;
    public final static int ASSISTANT_INPUT_MODE_DEFAULT = ASSISTANT_INPUT_MODE_VOICE;

    public final static String MMKV_AUDIO_RECORD_KEY = "audioRecord";
    public final static int AUDIO_RECORD_DISABLED = 0;
    public final static int AUDIO_RECORD_ENABLED = 1;
    public final static int AUDIO_RECORD_DEFAULT = AUDIO_RECORD_DISABLED;

    public final static String MMKV_HEARTBEAT_KEY = "heartbeat";
    public final static int HEARTBEAT_DISABLED = 0;
    public final static int HEARTBEAT_ENABLED = 1;
    public final static int HEARTBEAT_DEFAULT = HEARTBEAT_ENABLED;

    public final static String MMKV_PROTOCOL_VER_KEY = "protocolVer";
    public final static String PROTOCOL_VER_1 = "V1";
    public final static String PROTOCOL_VER_2 = "V2";
    public final static String PROTOCOL_VER_DEFAULT = PROTOCOL_VER_2;

    public final static String MMKV_BT_UUID_DATA_KEY = "dataUUID";
    public final static String BT_UUID_DATA = "88888888";
    public final static String BT_UUID_COMMON = "00001101";

    public final static String MMKV_AUDIO_INPUT_KEY = "audioInput";
    public final static int AUDIO_INPUT_PHONE = 0;
    public final static int AUDIO_INPUT_SCO = 1;
    public final static int AUDIO_INPUT_DEFAULT = AUDIO_INPUT_PHONE;

    public final static String MMKV_NAV_INFO_MODE_KEY = "navInfoMode";
    public final static int NAV_INFO_MODE_STANDARD = 0;
    public final static int NAV_INFO_MODE_ENHANCED = 1;
    public final static int NAV_INFO_MODE_DEFAULT = NAV_INFO_MODE_STANDARD;

    public final static String MMKV_SPEECH_CAPTURE_SOURCE_KEY = "speechCaptureSource";
    public final static int SPEECH_CAPTURE_SOURCE_UNSPECIFIED = -1;
    public final static int SPEECH_CAPTURE_SOURCE_PHONE = 0;
    public final static int SPEECH_CAPTURE_SOURCE_SCO = 1;
    public final static int SPEECH_CAPTURE_SOURCE_TWIN_AUDIO = 2;
    public final static int SPEECH_CAPTURE_SOURCE_DEFAULT = SPEECH_CAPTURE_SOURCE_PHONE;

    public final static String MMKV_SPEECH_TWIN_AUDIO_MODE_KEY = "speechTwinAudioMode";
    public final static int SPEECH_TWIN_AUDIO_MODE_DEFAULT = VNTwin.AUDIO_MODE_OMNIDIRECTIONAL;

    public final static String MMKV_TRANS_SHOW_WEARER_KEY = "transShowWearer";
    public final static int TRANS_SHOW_WEARER_DISABLED = 0;
    public final static int TRANS_SHOW_WEARER_ENABLED = 1;
    public final static int TRANS_SHOW_WEARER_DEFAULT = TRANS_SHOW_WEARER_DISABLED;

    public final static String MMKV_TRANSLATE_BIZ_MODE_KEY = "translateBizMode";
    public final static String MMKV_TRANSLATE_MUTUAL_TIP_SUPPRESSED_KEY = "translateMutualTipSuppressed";

    public final static String MMKV_MIC_DIRECTIONAL_KEY = "micDirectional";
    public final static int MIC_DIRECTIONAL_OMNI = 0;
    public final static int MIC_DIRECTIONAL_FRONT = 1;
    public final static int MIC_DIRECTIONAL_DEFAULT = MIC_DIRECTIONAL_OMNI;

    public final static String MMKV_STT_FUNC_KEY = "sttFunc";
    public final static String STT_FUNC_TRANSCRIBE = "transcribe";
    public final static String STT_FUNC_TRANSLATE = "translate";
    public final static String STT_FUNC_DEFAULT = STT_FUNC_TRANSCRIBE;

    public final static String MMKV_NOTIFICATION_PUSH_KEY = "notificationPush";
    public final static int NOTIFICATION_PUSH_DISABLED = 0;
    public final static int NOTIFICATION_PUSH_ENABLED = 1;

    public final static String MMKV_NOTIFICATION_PUSH_PKG_SET_KEY = "notificationPushPkgSet";
    public final static String MMKV_NOTIFICATION_FAVORITE_PKG_SET_KEY = "notificationFavoritePkgSet";

    public final static String MMKV_APP_IMPROVEMENT_KEY = "appImprovement";
    public final static int APP_IMPROVEMENT_DISABLED = 0;
    public final static int APP_IMPROVEMENT_ENABLED = 1;
    public final static int APP_IMPROVEMENT_DEFAULT = APP_IMPROVEMENT_DISABLED;

    public final static String MMKV_TOUCHPAD_FLOATING_KEY = "touchpadFloating";
    public final static int TOUCHPAD_FLOATING_DISABLED = 0;
    public final static int TOUCHPAD_FLOATING_ENABLED = 1;
    public final static int TOUCHPAD_FLOATING_DEFAULT = TOUCHPAD_FLOATING_DISABLED;

    public final static String MMKV_MIRROR_SOURCE_KEY = "deviceImageAction";
    public final static int MIRROR_SOURCE_REMOTE = 0;
    public final static int MIRROR_SOURCE_LOCAL = 1;
    public final static int MIRROR_SOURCE_DEFAULT = MIRROR_SOURCE_REMOTE;

    public final static String ACTION_TOUCHPAD_FLOATING_STATE_CHANGED = "com.jueyuantech.glasses.ACTION_TOUCHPAD_FLOATING_STATE_CHANGED";
    public final static String EXTRA_TOUCHPAD_FLOATING_ENABLED = "enabled";

    public final static String MMKV_APP_VERSION_KEY = "appVersion";
    public final static int APP_VERSION_DEFAULT = 0;

    public final static String MMKV_STT_TEST_VENUS_APP_KEY = "venusApp";

    public final static String MMKV_TEST_MODE_ENABLED_KEY = "testModeEnabled";
    public final static boolean TEST_MODE_ENABLED_DEFAULT = false;
    public final static String MMKV_SCREEN_CAST_ENABLED_KEY = "screenCastEnabled";
    public final static boolean SCREEN_CAST_ENABLED_DEFAULT = false;

    public final static String ACTION_SCREEN_CAST_FLOATING_STATE_CHANGED = "com.jueyuantech.glasses.ACTION_SCREEN_CAST_FLOATING_STATE_CHANGED";
    public final static String EXTRA_SCREEN_CAST_FLOATING_ENABLED = "enabled";

    public final static int DEVICE_MODEL_UNKNOWN = -1;
    public final static int DEVICE_MODEL_H3 = 0;
    public final static int DEVICE_MODEL_H6 = 1;
    public final static int DEVICE_MODEL_DEFAULT = DEVICE_MODEL_H6;

    public final static String MMKV_STT_GLASSES_FONT_LEVEL_KEY = "sttGlassesFontLevel";
    public final static int STT_GLASSES_FONT_LEVEL_EXTRA_SMALL = 0;
    public final static int STT_GLASSES_FONT_LEVEL_SMALL = 1;
    public final static int STT_GLASSES_FONT_LEVEL_MEDIUM = 2;
    public final static int STT_GLASSES_FONT_LEVEL_LARGE = 3;
    public final static int STT_GLASSES_FONT_LEVEL_EXTRA_LARGE = 4;
    public final static int STT_GLASSES_FONT_LEVEL_MIN = STT_GLASSES_FONT_LEVEL_EXTRA_SMALL;
    public final static int STT_GLASSES_FONT_LEVEL_MAX = STT_GLASSES_FONT_LEVEL_EXTRA_LARGE;
    public final static int STT_GLASSES_FONT_LEVEL_DEFAULT = STT_GLASSES_FONT_LEVEL_SMALL;

    public final static int STT_GLASSES_FONT_SIZE_EXTRA_SMALL_PX = 20;
    public final static int STT_GLASSES_FONT_SIZE_SMALL_PX = 26;
    public final static int STT_GLASSES_FONT_SIZE_MEDIUM_PX = 32;
    public final static int STT_GLASSES_FONT_SIZE_LARGE_PX = 38;
    public final static int STT_GLASSES_FONT_SIZE_EXTRA_LARGE_PX = 44;
    public final static int STT_GLASSES_ROW_SPACE_PX = 8;
    public final static int STT_GLASSES_WORD_SPACE_PX = 0;

    public static int sttGlassesFontSizePxForLevel(int level) {
        switch (clampSttGlassesFontLevel(level)) {
            case STT_GLASSES_FONT_LEVEL_EXTRA_SMALL:
                return STT_GLASSES_FONT_SIZE_EXTRA_SMALL_PX;
            case STT_GLASSES_FONT_LEVEL_SMALL:
                return STT_GLASSES_FONT_SIZE_SMALL_PX;
            case STT_GLASSES_FONT_LEVEL_LARGE:
                return STT_GLASSES_FONT_SIZE_LARGE_PX;
            case STT_GLASSES_FONT_LEVEL_EXTRA_LARGE:
                return STT_GLASSES_FONT_SIZE_EXTRA_LARGE_PX;
            case STT_GLASSES_FONT_LEVEL_MEDIUM:
            default:
                return STT_GLASSES_FONT_SIZE_MEDIUM_PX;
        }
    }

    public static int clampSttGlassesFontLevel(int level) {
        if (level < STT_GLASSES_FONT_LEVEL_MIN) {
            return STT_GLASSES_FONT_LEVEL_MIN;
        } else if (level > STT_GLASSES_FONT_LEVEL_MAX) {
            return STT_GLASSES_FONT_LEVEL_MAX;
        }
        return level;
    }

    // ===== 深色/夜间模式=====
    // 0=跟随系统, 1=强制浅色, 2=强制深色
    public final static String MMKV_NIGHT_MODE_KEY = "nightMode";
    public final static int NIGHT_MODE_FOLLOW_SYSTEM = 0;
    public final static int NIGHT_MODE_NO = 1;
    public final static int NIGHT_MODE_YES = 2;
    public final static int NIGHT_MODE_DEFAULT = NIGHT_MODE_FOLLOW_SYSTEM;
}
