package com.jueyuantech.glasses.scene;

import android.content.Context;
import android.content.Intent;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.jueyuantech.glasses.R;
import com.jueyuantech.glasses.device.DeviceManager;
import com.jueyuantech.glasses.scene.minutes.MinutesConstants;
import com.jueyuantech.glasses.scene.minutes.MinutesService;
import com.jueyuantech.glasses.scene.prompter.PrompterProService;
import com.jueyuantech.glasses.scene.sttcore.SttSceneController;
import com.jueyuantech.venussdk.VNConstant;
import com.jueyuantech.venussdk.cb.VNCommonCallBack;

public final class RemoteViewCoordinator {
    public interface FailureHandler {
        void onFailure(int code, @Nullable String msg);
    }

    private RemoteViewCoordinator() {
    }

    public static int getActiveRemoteViewId() {
        return DeviceManager.getInstance().getCurrentRemoteViewId();
    }

    public static boolean isBlockingView(int targetViewId) {
        return isBlockingView(getActiveRemoteViewId(), targetViewId);
    }

    public static boolean isBlockingView(int activeViewId, int targetViewId) {
        return activeViewId != VNConstant.View.UNKNOWN
                && activeViewId != VNConstant.View.HOME
                && activeViewId != targetViewId;
    }

    @NonNull
    public static String getViewTitle(@NonNull Context context, int viewId) {
        switch (viewId) {
            case VNConstant.View.TRANSCRIBE:
                return context.getString(R.string.func_stt);
            case VNConstant.View.TRANSLATE:
                return context.getString(R.string.func_trans);
            case VNConstant.View.AI:
                return context.getString(R.string.func_ai);
            case VNConstant.View.MAP:
                return context.getString(R.string.func_nav);
            case VNConstant.View.PROMPTER:
                return context.getString(R.string.func_prompter);
            case VNConstant.View.GALLERY:
                return context.getString(R.string.title_gallery);
            case MinutesConstants.REMOTE_VIEW_ID:
                return context.getString(R.string.minutes_title);
            default:
                return context.getString(R.string.app_name);
        }
    }

    public static void stopActiveViewAndGoHome(@NonNull Context context,
                                               @NonNull Runnable onSuccess,
                                               @NonNull FailureHandler onFailure) {
        stopViewAndGoHome(context, getActiveRemoteViewId(), onSuccess, onFailure);
    }

    public static void stopViewAndGoHome(@NonNull Context context,
                                         int activeViewId,
                                         @NonNull Runnable onSuccess,
                                         @NonNull FailureHandler onFailure) {
        if (activeViewId == VNConstant.View.HOME || activeViewId == VNConstant.View.UNKNOWN) {
            onSuccess.run();
            return;
        }
        stopLocalFeature(context, activeViewId);
        if (!DeviceManager.getInstance().isDeviceConnected()) {
            onSuccess.run();
            return;
        }
        DeviceManager.getInstance().requestSetView(VNConstant.View.HOME, new VNCommonCallBack<Void>() {
            @Override
            public void onDelivered() {
            }

            @Override
            public void onSuccess(Void unused) {
                onSuccess.run();
            }

            @Override
            public void onError(int code, String msg) {
                onFailure.onFailure(code, msg);
            }
        });
    }

    private static void stopLocalFeature(@NonNull Context context, int activeViewId) {
        switch (activeViewId) {
            case VNConstant.View.TRANSCRIBE:
            case VNConstant.View.TRANSLATE:
                SttSceneController.stop(context);
                break;
            case MinutesConstants.REMOTE_VIEW_ID:
                context.startService(MinutesService.createStopIntent(context));
                break;
            case VNConstant.View.PROMPTER:
                Intent prompterIntent = new Intent(context, PrompterProService.class);
                prompterIntent.setAction(PrompterProService.ACTION_REMOTE_VIEW_HOME);
                context.startService(prompterIntent);
                break;
            default:
                break;
        }
    }
}
