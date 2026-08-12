package com.jueyuantech.glasses.scene.audio;

import com.jueyuantech.glasses.R;
import com.jueyuantech.venussdk.VNTwin;

final class RemoteAudioRules {
    static final int RECORD_SOURCE_NONE = 0;
    static final int RECORD_SOURCE_RAW_MIC_1_KWS = 1;
    static final int RECORD_SOURCE_RAW_MIC_2_KWS = 2;
    static final int RECORD_SOURCE_RAW_MIC_3_VPU = 3;
    static final int RECORD_SOURCE_RAW_MIC_4 = 4;
    static final int RECORD_SOURCE_RAW_MIC_5 = 5;
    static final int RECORD_SOURCE_WEARER_VOICE = 6;
    static final int RECORD_SOURCE_AMBIENT_VOICE = 7;
    static final int RECORD_SOURCE_HFP = 8;
    static final int RECORD_SOURCE_A2DP = 9;

    private RemoteAudioRules() {
    }

    static boolean isRecordSourceAllowedForMode(int audioMode, int recordSource) {
        if (recordSource == RECORD_SOURCE_NONE) {
            return true;
        }
        if (audioMode == VNTwin.AUDIO_MODE_NOISE_REDUCTION) {
            return recordSource == RECORD_SOURCE_WEARER_VOICE
                    || recordSource == RECORD_SOURCE_HFP
                    || recordSource == RECORD_SOURCE_A2DP;
        }
        if (isConferenceMode(audioMode)) {
            return recordSource == RECORD_SOURCE_WEARER_VOICE
                    || recordSource == RECORD_SOURCE_HFP
                    || recordSource == RECORD_SOURCE_A2DP;
        }
        if (isDualVoiceMode(audioMode)) {
            return recordSource == RECORD_SOURCE_WEARER_VOICE
                    || recordSource == RECORD_SOURCE_AMBIENT_VOICE
                    || recordSource == RECORD_SOURCE_HFP
                    || recordSource == RECORD_SOURCE_A2DP;
        }
        if (isRawMicMode(audioMode)) {
            return isRawMicSource(recordSource)
                    || recordSource == RECORD_SOURCE_HFP
                    || recordSource == RECORD_SOURCE_A2DP;
        }
        return false;
    }

    static boolean isCallForwardSourceAllowedForMode(int audioMode, int callForwardSource) {
        if (audioMode == VNTwin.AUDIO_MODE_NOISE_REDUCTION) {
            return callForwardSource == RECORD_SOURCE_WEARER_VOICE;
        }
        if (isConferenceMode(audioMode)) {
            return callForwardSource == RECORD_SOURCE_WEARER_VOICE;
        }
        if (isDualVoiceMode(audioMode)) {
            return callForwardSource == RECORD_SOURCE_WEARER_VOICE
                    || callForwardSource == RECORD_SOURCE_AMBIENT_VOICE;
        }
        if (isRawMicMode(audioMode)) {
            return isRawMicSource(callForwardSource);
        }
        return false;
    }

    static int getDefaultRecordSource1ForMode(int audioMode) {
        if (isRawMicMode(audioMode)) {
            return RECORD_SOURCE_RAW_MIC_4;
        }
        return RECORD_SOURCE_WEARER_VOICE;
    }

    static int getDefaultRecordSource2ForMode(int audioMode) {
        if (isDualVoiceMode(audioMode)) {
            return RECORD_SOURCE_AMBIENT_VOICE;
        }
        return RECORD_SOURCE_NONE;
    }

    static int getDefaultCallForwardSourceForMode(int audioMode) {
        if (isRawMicMode(audioMode)) {
            return RECORD_SOURCE_RAW_MIC_4;
        }
        if (isDualVoiceMode(audioMode)) {
            return RECORD_SOURCE_WEARER_VOICE;
        }
        return RECORD_SOURCE_WEARER_VOICE;
    }

    static int syncCallForwardSourceForRawMicMode(int audioMode,
                                                  int recordSource1,
                                                  int recordSource2,
                                                  int currentCallForwardSource) {
        if (!isRawMicMode(audioMode)) {
            return currentCallForwardSource;
        }
        int linkedRawMicSource = getSelectedRawMicSource(recordSource1, recordSource2);
        return linkedRawMicSource == RECORD_SOURCE_NONE ? currentCallForwardSource : linkedRawMicSource;
    }

    static boolean isCallForwardSourceLocked(int audioMode, int recordSource1, int recordSource2) {
        return isRawMicMode(audioMode) && getSelectedRawMicSource(recordSource1, recordSource2) != RECORD_SOURCE_NONE;
    }

    static int getSelectedRawMicSource(int recordSource1, int recordSource2) {
        if (isRawMicSource(recordSource1)) {
            return recordSource1;
        }
        if (isRawMicSource(recordSource2)) {
            return recordSource2;
        }
        return RECORD_SOURCE_NONE;
    }

    static boolean isRawMicSource(int source) {
        return source >= RECORD_SOURCE_RAW_MIC_1_KWS && source <= RECORD_SOURCE_RAW_MIC_5;
    }

    static boolean hasHfpA2dpConflict(int firstSource, int secondSource) {
        return (firstSource == RECORD_SOURCE_HFP && secondSource == RECORD_SOURCE_A2DP)
                || (firstSource == RECORD_SOURCE_A2DP && secondSource == RECORD_SOURCE_HFP);
    }

    static boolean isDualVoiceMode(int audioMode) {
        return audioMode == VNTwin.AUDIO_MODE_DIRECTIONAL
                || audioMode == VNTwin.AUDIO_MODE_OMNIDIRECTIONAL;
    }

    static boolean isConferenceMode(int audioMode) {
        return audioMode == VNTwin.AUDIO_MODE_CONFERENCE;
    }

    static boolean isRawMicMode(int audioMode) {
        return audioMode == VNTwin.AUDIO_MODE_BYPASS;
    }

    static int validateSelectionsResId(int audioMode,
                                       int recordSource1,
                                       int recordSource2,
                                       int callForwardSource,
                                       boolean requireRecordSource) {
        if (!isRecordSourceAllowedForMode(audioMode, recordSource1)
                || !isRecordSourceAllowedForMode(audioMode, recordSource2)) {
            return R.string.remote_audio_error_mode_record_source_not_supported;
        }
        if (!isCallForwardSourceAllowedForMode(audioMode, callForwardSource)) {
            return R.string.remote_audio_error_mode_call_forward_source_not_supported;
        }
        if (requireRecordSource
                && recordSource1 == RECORD_SOURCE_NONE
                && recordSource2 == RECORD_SOURCE_NONE) {
            return R.string.remote_audio_error_both_record_sources_none;
        }
        if (recordSource1 != RECORD_SOURCE_NONE && recordSource1 == recordSource2) {
            return R.string.remote_audio_error_duplicate_record_sources;
        }
        if (hasHfpA2dpConflict(recordSource1, recordSource2)) {
            return R.string.remote_audio_error_hfp_a2dp_conflict;
        }
        if (isRawMicMode(audioMode)) {
            if (isRawMicSource(recordSource1) && isRawMicSource(recordSource2)) {
                return R.string.remote_audio_error_raw_mic_single_limit;
            }
            int linkedRawMicSource = getSelectedRawMicSource(recordSource1, recordSource2);
            if (linkedRawMicSource != RECORD_SOURCE_NONE && callForwardSource != linkedRawMicSource) {
                return R.string.remote_audio_error_raw_mic_call_forward_mismatch;
            }
        }
        return 0;
    }

    static int resolveForwardChannel(int audioMode, int callForwardSource) {
        if (audioMode == VNTwin.AUDIO_MODE_NOISE_REDUCTION) {
            return 0;
        }
        if (isConferenceMode(audioMode)) {
            return 0;
        }
        if (isDualVoiceMode(audioMode)) {
            return callForwardSource == RECORD_SOURCE_AMBIENT_VOICE ? 1 : 0;
        }
        if (isRawMicMode(audioMode)) {
            return callForwardSource - RECORD_SOURCE_RAW_MIC_1_KWS;
        }
        throw new IllegalArgumentException("Unknown audio mode");
    }
}
