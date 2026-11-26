package com.jueyuantech.glasses.common;

import android.app.Activity;
import android.app.Dialog;
import android.content.Intent;
import android.bluetooth.BluetoothAdapter;
import android.content.Context;
import android.provider.Settings;
import android.view.Gravity;
import android.view.WindowManager;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.StringRes;
import androidx.appcompat.app.AlertDialog;

import com.jytekai.floatair.device.core.FAErrorCodes;
import com.jueyuantech.glasses.R;
import com.jueyuantech.glasses.device.DeviceManager;
import com.jueyuantech.glasses.util.LogUtil;
import com.jueyuantech.glasses.util.ToastUtil;

import static com.jueyuantech.glasses.common.Constants.DEVICE_MODEL_H6;

public final class UserPromptHelper {
    private UserPromptHelper() {
    }

    public static boolean ensureBluetoothEnabled(@NonNull Activity activity, @Nullable BluetoothAdapter adapter, @Nullable String logTag) {
        if (adapter == null) {
            logWarn(logTag, -1, "BluetoothAdapter unavailable");
            ToastUtil.toast(activity, R.string.tips_bluetooth_unavailable);
            return false;
        }
        if (!adapter.isEnabled()) {
            logWarn(logTag, -1, "Bluetooth disabled");
            showEnableBluetoothDialog(activity, logTag);
            return false;
        }
        return true;
    }

    public static boolean ensureNetworkAvailable(Context context, @Nullable String logTag) {
        // TODO

        return true;
    }

    public static void showScanRetryTip(Context context) {
        ToastUtil.toast(context, R.string.tips_scan_retry_after_power_on);
    }

    public static void showSetViewFailure(Context context, @Nullable String logTag, int code, @Nullable String rawMsg) {
        logWarn(logTag, code, rawMsg);
        ToastUtil.toast(context, resolveSetViewPromptResId(code));
    }

    @StringRes
    private static int resolveSetViewPromptResId(int code) {
        if (code == FAErrorCodes.BIZ_GUIDE_STEP_MISMATCH) {
            return R.string.tips_device_guide_step_mismatch;
        }
        return R.string.tips_remote_view_switch_failed;
    }

    public static void showGenericFailure(Context context,
                                          @Nullable String logTag,
                                          int code,
                                          @Nullable String rawMsg,
                                          @StringRes int promptResId) {
        logWarn(logTag, code, rawMsg);
        ToastUtil.toast(context, promptResId);
    }

    public static void applyDefaultDialogWidth(@NonNull Activity activity, @Nullable Dialog dialog) {
        if (dialog == null || dialog.getWindow() == null) {
            return;
        }
        WindowManager.LayoutParams lp = dialog.getWindow().getAttributes();
        lp.width = activity.getWindowManager().getDefaultDisplay().getWidth() / 10 * 8;
        lp.gravity = Gravity.CENTER;
        dialog.getWindow().setAttributes(lp);
    }

    private static void showEnableBluetoothDialog(@NonNull Activity activity, @Nullable String logTag) {
        if (activity.isFinishing()) {
            return;
        }
        AlertDialog dialog = new AlertDialog.Builder(activity)
                .setMessage(R.string.dialog_enable_bluetooth_message)
                .setNegativeButton(R.string.btn_cancel, null)
                .setPositiveButton(R.string.dialog_enable_bluetooth_positive, (enableDialog, which) -> requestEnableBluetooth(activity, logTag))
                .create();
        dialog.show();
        applyDefaultDialogWidth(activity, dialog);
    }

    private static void requestEnableBluetooth(@NonNull Activity activity, @Nullable String logTag) {
        try {
            activity.startActivity(new Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE));
            return;
        } catch (Throwable enableError) {
            logWarn(logTag, -1, "requestEnableBluetooth failed: " + enableError.getMessage());
        }
        try {
            activity.startActivity(new Intent(Settings.ACTION_BLUETOOTH_SETTINGS));
        } catch (Throwable settingsError) {
            logWarn(logTag, -1, "openBluetoothSettings failed: " + settingsError.getMessage());
            ToastUtil.toast(activity, R.string.tips_bluetooth_disabled);
        }
    }

    private static void logWarn(@Nullable String logTag, int code, @Nullable String rawMsg) {
        String tag = logTag == null ? "UserPrompt" : logTag;
        LogUtil.w(tag + " code=" + code + " rawMsg=" + rawMsg);
    }

    public static boolean shouldHandleSetViewError() {
        return DeviceManager.getInstance().getBoundDeviceModel() == DEVICE_MODEL_H6;
    }

    @Nullable
    public static com.jueyuantech.venussdk.cb.VNCommonCallBack<Void> createSetViewPromptCallback(
            @NonNull android.app.Activity activity,
            @NonNull String logTag) {
        if (!shouldHandleSetViewError()) {
            return null;
        }
        return new com.jueyuantech.venussdk.cb.VNCommonCallBack<Void>() {
            @Override
            public void onDelivered() {
            }

            @Override
            public void onSuccess(Void unused) {
            }

            @Override
            public void onError(int code, String msg) {
                activity.runOnUiThread(() -> {
                    showSetViewFailure(activity, logTag, code, msg);
                    activity.finish();
                });
            }
        };
    }
}
