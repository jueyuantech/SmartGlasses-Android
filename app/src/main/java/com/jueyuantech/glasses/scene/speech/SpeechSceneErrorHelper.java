package com.jueyuantech.glasses.scene.speech;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.jueyuantech.glasses.R;
import com.jueyuantech.glasses.common.Constants;
import com.jueyuantech.glasses.device.DeviceManager;
import com.jueyuantech.glasses.scene.speech.session.SpeechError;
import com.jueyuantech.glasses.util.LogUtil;
import com.jueyuantech.glasses.util.ToastUtil;
import com.jueyuantech.venussdk.VNConstant;
import com.jueyuantech.venussdk.bean.VNNotificationInfo;
import com.jueyuantech.venussdk.cb.VNCommonCallBack;

public final class SpeechSceneErrorHelper {

    private static final String TAG = "SpeechSceneErrorHelper";

    private static final VNCommonCallBack<Void> NO_OP_CALLBACK = new VNCommonCallBack<Void>() {
        @Override
        public void onDelivered() {
        }

        @Override
        public void onSuccess(Void unused) {
        }

        @Override
        public void onError(int code, String msg) {
            LogUtil.w(TAG + " no-op callback onError code=" + code + ", msg=" + msg);
        }
    };

    private SpeechSceneErrorHelper() {
    }

    public static void handleSpeechServiceError(
            @NonNull Context context,
            @NonNull String sceneDisplayName,
            @NonNull SpeechError error,
            boolean withAppToast,
            int h3NotifId,
            @Nullable Integer h6ToastPosition,
            int h6ToastDurationMs,
            @Nullable Integer homeTargetViewId
    ) {
        String tip = buildErrorMessage(context, sceneDisplayName, error);
        LogUtil.e(TAG + " " + sceneDisplayName + " error code=" + error.getCode()
                + ", message=" + error.getMessage() + ", tip=" + tip);

        if (withAppToast) {
            ToastUtil.toast(context.getApplicationContext(), tip);
        }

        if (!DeviceManager.isInitialized()) {
            LogUtil.w(TAG + " DeviceManager not initialized; skip remote side effects");
            return;
        }
        DeviceManager deviceManager;
        try {
            deviceManager = DeviceManager.getInstance();
        } catch (IllegalStateException e) {
            LogUtil.w(TAG + " DeviceManager.getInstance() failed; skip remote side effects");
            return;
        }
        if (!deviceManager.isDeviceConnected()) {
            LogUtil.w(TAG + " DeviceManager device not connected; skip remote side effects");
            return;
        }

        int deviceModel;
        try {
            deviceModel = deviceManager.getBoundDeviceModel();
        } catch (Throwable t) {
            deviceModel = Constants.DEVICE_MODEL_DEFAULT;
        }
        if (Constants.DEVICE_MODEL_H3 == deviceModel) {
            pushH3Notification(deviceManager, h3NotifId, context.getString(R.string.notification_title_prompt), tip);
        } else if (Constants.DEVICE_MODEL_H6 == deviceModel) {
            deviceManager.requestShowToast(tip, h6ToastPosition, h6ToastDurationMs, NO_OP_CALLBACK);
        }

        if (homeTargetViewId != null) {
            deviceManager.requestSetView(homeTargetViewId, new VNCommonCallBack<Void>() {
                @Override
                public void onDelivered() {
                }

                @Override
                public void onSuccess(Void unused) {
                }

                @Override
                public void onError(int code, String msg) {
                    LogUtil.e(TAG + " requestSetView(" + homeTargetViewId + ") onError code=" + code + ", msg=" + msg);
                }
            });
        }
    }

    @NonNull
    private static String buildErrorMessage(
            @NonNull Context context,
            @NonNull String sceneName,
            @NonNull SpeechError error
    ) {
        int code = error.getCode();
        String message = error.getMessage();
        String errTip;

        if (code == 401) {
            errTip = context.getString(R.string.tips_stt_err_service_auth_failed);
        } else if (code == 408
                || (message != null && (
                message.contains("timeout")
                        || message.contains("Timeout")
                        || message.contains("timed out")
                        || message.contains("SocketTimeoutException")
        ))) {
            errTip = context.getString(R.string.tips_stt_err_service_req_timeout);
        } else if (code == 1202 || code == 4002 || code == 4003 || code == 4004) {
            switch (code) {
                case 4002:
                    errTip = context.getString(R.string.tips_stt_err_key_not_found);
                    break;
                case 4003:
                    errTip = context.getString(R.string.tips_stt_err_key_empty);
                    break;
                case 4004:
                    errTip = context.getString(R.string.tips_stt_err_key_parser);
                    break;
                default:
                    errTip = context.getString(R.string.tips_stt_err_service_req_failed);
                    break;
            }
        } else if (message != null && (
                message.contains("network")
                        || message.contains("Network")
                        || message.contains("UnknownHostException")
                        || message.contains("ConnectException")
        )) {
            errTip = context.getString(R.string.tips_stt_err_no_network_connection);
        } else {
            errTip = (message == null || message.isEmpty())
                    ? context.getString(R.string.tips_stt_err_unknown)
                    : message;
        }

        return context.getString(R.string.tips_speech_service_failed_format, sceneName, errTip);
    }

    private static final int H3_NOTIF_DURATION_AUTO_DISMISS = 3;

    private static void pushH3Notification(
            @NonNull DeviceManager deviceManager,
            int notifId,
            @NonNull String title,
            @NonNull String msg
    ) {
        VNNotificationInfo info = new VNNotificationInfo();
        info.setId(notifId);
        info.setType(1);
        info.setAction(2);
        info.setDuration(H3_NOTIF_DURATION_AUTO_DISMISS);
        info.setTitle(title);
        info.setMsg(msg);
        info.setPostTime(System.currentTimeMillis() / 1000L);
        deviceManager.requestUpdateNotification(info, NO_OP_CALLBACK);
        new Handler(Looper.getMainLooper()).postDelayed(new Runnable() {
            @Override
            public void run() {
                if (!DeviceManager.isInitialized()) {
                    return;
                }
                DeviceManager dm;
                try {
                    dm = DeviceManager.getInstance();
                } catch (IllegalStateException e) {
                    return;
                }
                if (!dm.isDeviceConnected()) {
                    return;
                }
                VNNotificationInfo removeInfo = new VNNotificationInfo();
                removeInfo.setId(notifId);
                removeInfo.setAction(0);
                dm.requestRemoveNotification(removeInfo, NO_OP_CALLBACK);
            }
        }, 2500L);
    }
}
