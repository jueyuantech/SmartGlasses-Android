package com.jueyuantech.glasses.scene.translate;

import android.content.Context;
import android.content.Intent;

import androidx.annotation.NonNull;

import com.jueyuantech.glasses.common.Constants;

public final class TranslateSceneController {
    private TranslateSceneController() {
    }

    public static void startTranscribe(@NonNull Context context) {
        enter(context, Constants.STT_FUNC_TRANSCRIBE, TranslateSceneValues.BIZ_MODE_TRANSLATE);
    }

    public static void startTranslate(@NonNull Context context) {
        startTranslate(context, TranslateSceneValues.BIZ_MODE_DEFAULT);
    }

    public static void startTranslate(@NonNull Context context, @NonNull String bizMode) {
        enter(context, Constants.STT_FUNC_TRANSLATE, bizMode);
    }

    public static void enter(@NonNull Context context, @NonNull String func) {
        enter(context, func, TranslateSceneValues.BIZ_MODE_TRANSLATE);
    }

    public static void enter(@NonNull Context context, @NonNull String func, @NonNull String bizMode) {
        Intent intent = new Intent(context, TranslateService.class);
        intent.setAction(TranslateService.ACTION_START);
        intent.putExtra(TranslateService.EXTRA_FUNC, func);
        intent.putExtra(TranslateService.EXTRA_BIZ_MODE, bizMode);
        context.startService(intent);
    }

    public static void pause(@NonNull Context context) {
        Intent intent = new Intent(context, TranslateService.class);
        intent.setAction(TranslateService.ACTION_PAUSE);
        context.startService(intent);
    }

    public static void resume(@NonNull Context context) {
        Intent intent = new Intent(context, TranslateService.class);
        intent.setAction(TranslateService.ACTION_RESUME);
        context.startService(intent);
    }

    public static void stop(@NonNull Context context) {
        Intent intent = new Intent(context, TranslateService.class);
        intent.setAction(TranslateService.ACTION_STOP);
        context.startService(intent);
    }

    @NonNull
    public static TranslateSceneSnapshot getSnapshot() {
        return TranslateSceneStore.getInstance().getSnapshot();
    }

    public static boolean isRunning() {
        return getSnapshot().isRunning();
    }

    public static boolean isEntered() {
        return getSnapshot().isEntered();
    }
}
