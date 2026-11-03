package com.jueyuantech.glasses.scene.sttcore;

import static com.jueyuantech.glasses.common.Constants.MMKV_TRANSLATE_BIZ_MODE_KEY;

import android.content.Context;
import android.content.Intent;

import androidx.annotation.NonNull;

import com.jueyuantech.glasses.common.Constants;
import com.jueyuantech.glasses.scene.speech.config.store.SpeechSelectionStore;
import com.jueyuantech.glasses.util.LogUtil;
import com.jueyuantech.glasses.util.MmkvUtil;

public final class SttSceneController {
    private static final String TAG = "SttSceneController";

    private SttSceneController() {
    }

    public static void startTranscribe(@NonNull Context context) {
        startTranscribe(context, SttSceneValues.MODE_DEFAULT_TRANSCRIBE);
    }

    public static void startTranscribe(@NonNull Context context, @NonNull String mode) {
        enter(context, SttSceneValues.OWNER_TRANSCRIBE, Constants.STT_FUNC_TRANSCRIBE, mode);
    }

    public static void startTranslate(@NonNull Context context) {
        startTranslate(context, readPersistedTranslateMode());
    }

    public static void startTranslate(@NonNull Context context, @NonNull String mode) {
        enter(context, SttSceneValues.OWNER_TRANSLATE, Constants.STT_FUNC_TRANSLATE, mode);
    }

    public static void enter(@NonNull Context context, @NonNull String func, @NonNull String mode) {
        enter(context, resolveOwnerId(func), func, mode);
    }

    public static void enter(@NonNull Context context,
                             @NonNull String ownerId,
                             @NonNull String func,
                             @NonNull String mode) {
        SpeechSelectionStore.ensureProcessorInitialized(context, ownerId);
        Intent intent = new Intent(context, SttSceneService.class);
        intent.setAction(SttSceneService.ACTION_START);
        intent.putExtra(SttSceneService.EXTRA_OWNER_ID, ownerId);
        intent.putExtra(SttSceneService.EXTRA_FUNC, func);
        intent.putExtra(SttSceneService.EXTRA_MODE, mode);
        LogUtil.i(TAG + " enter owner=" + ownerId + ", func=" + func + ", mode=" + mode);
        context.startService(intent);
    }

    public static void pause(@NonNull Context context) {
        Intent intent = new Intent(context, SttSceneService.class);
        intent.setAction(SttSceneService.ACTION_PAUSE);
        context.startService(intent);
    }

    public static void resume(@NonNull Context context) {
        Intent intent = new Intent(context, SttSceneService.class);
        intent.setAction(SttSceneService.ACTION_RESUME);
        context.startService(intent);
    }

    public static void reapplyDeviceConfig(@NonNull Context context) {
        if (!isRunning()) {
            return;
        }
        Intent intent = new Intent(context, SttSceneService.class);
        intent.setAction(SttSceneService.ACTION_REAPPLY_DEVICE_CONFIG);
        context.startService(intent);
    }

    public static void stop(@NonNull Context context) {
        Intent intent = new Intent(context, SttSceneService.class);
        intent.setAction(SttSceneService.ACTION_STOP);
        context.startService(intent);
    }

    @NonNull
    public static SttSceneSnapshot getSnapshot() {
        return SttSceneStore.getInstance().getSnapshot();
    }

    public static boolean isRunning() {
        return getSnapshot().isRunning();
    }

    public static boolean isEntered() {
        return getSnapshot().isEntered();
    }

    @NonNull
    private static String readPersistedTranslateMode() {
        String rawBizMode = MmkvUtil.decodeString(
                MMKV_TRANSLATE_BIZ_MODE_KEY,
                SttSceneValues.MODE_DEFAULT_TRANSLATE
        );
        if (SttSceneValues.MODE_SINGLE.equals(rawBizMode)
                || SttSceneValues.LEGACY_MODE_TRANSLATE.equals(rawBizMode)) {
            return SttSceneValues.MODE_SINGLE;
        }
        return SttSceneValues.MODE_DUAL;
    }

    @NonNull
    private static String resolveOwnerId(@NonNull String func) {
        if (Constants.STT_FUNC_TRANSLATE.equals(func)) {
            return SttSceneValues.OWNER_TRANSLATE;
        }
        return SttSceneValues.OWNER_TRANSCRIBE;
    }
}
