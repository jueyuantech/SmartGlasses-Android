package com.jueyuantech.glasses.device;

import android.bluetooth.BluetoothDevice;
import android.content.Context;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.os.Build;

import com.jueyuantech.venussdk.bean.AppConfig;
import com.jueyuantech.venussdk.VNCommon;
import com.jueyuantech.venussdk.VNConstant;
import com.jueyuantech.venussdk.bean.DisplayConfig;
import com.jueyuantech.venussdk.bean.HeadGestureConfig;
import com.jueyuantech.venussdk.bean.VNDeviceInfo;
import com.jueyuantech.venussdk.bean.VNFile;
import com.jueyuantech.venussdk.bean.VNHomeMenuConfig;
import com.jueyuantech.venussdk.bean.VNNotificationInfo;
import com.jueyuantech.venussdk.bean.VNRomUsage;
import com.jueyuantech.venussdk.bean.VNSttInfo;
import com.jueyuantech.venussdk.bean.VNSystemConfig;
import com.jueyuantech.venussdk.bean.VNSystemStatus;
import com.jueyuantech.venussdk.cb.VNCommonCallBack;
import com.jueyuantech.venussdk.listener.VNDeviceAssistantListener;
import com.jueyuantech.venussdk.listener.VNDeviceServiceListener;
import com.jueyuantech.venussdk.listener.VNDeviceStatusListener;
import com.jueyuantech.venussdk.listener.VNDeviceUnsolicitedListener;
import com.jueyuantech.glasses.util.LogUtil;
import com.jytekai.floatair.device.api.FloatairApp;
import com.jytekai.floatair.device.api.FloatairAppCallback;
import com.jytekai.floatair.device.api.FloatairAppHandle;
import com.jytekai.floatair.device.core.FAErrorCodes;
import com.jytekai.floatair.device.core.runtime.biz.FABizPayload;

import java.io.File;
import java.util.List;

class H3DeviceManagerImpl implements IDeviceManagerImpl {
    private final Context appContext;
    private final Callback callback;

    H3DeviceManagerImpl(Context context, Callback callback) {
        this.appContext = context.getApplicationContext();
        this.callback = callback;
    }

    @Override
    public void activate() {
        VNCommon.setDeviceServiceListener(venusDeviceServiceListener);
        VNCommon.setDeviceStatusListener(venusDeviceStatusListener);
        VNCommon.setDeviceUnsolicitedListener(venusDeviceUnsolicitedListener);
        VNCommon.setDeviceAssistantListener(venusDeviceAssistantListener);
    }

    @Override
    public void connect(BluetoothDevice device) {
        if (VNCommon.isConnected()) {
            return;
        }
        VNCommon.registerApp(10, "CustomA", 177, 10);
        VNCommon.registerApp(11, "CustomB", 177, 11);
        VNCommon.registerApp(12, "CustomC", 177, 12);
        VNCommon.registerApp(13, "CustomD", 177, 13);
        VNCommon.registerApp(14, "CustomE", 177, 14);
        VNCommon.registerApp(15, "CustomF", 177, 15);
        VNCommon.registerApp(45825, "CustomB301", 179, 1);
        VNCommon.registerApp(45826, "CustomB302", 179, 2);
        VNCommon.registerApp(45827, "CustomB303", 179, 3);
        VNCommon.registerApp(45828, "CustomB304", 179, 4);
        VNCommon.connect(device, VNConstant.DataPath.VER_2);
    }

    @Override
    public void disconnect() {
        VNCommon.disconnect();
    }

    @Override
    public void onLinkDisconnected() {
    }

    @Override
    public int getConnectionStage() {
        if (VNCommon.isHandshakeReady()) {
            return DeviceConnectionStage.BIZ_READY;
        }
        int sdkStage = VNCommon.getConnectionStage();
        if (sdkStage == VNConstant.ConnectionStage.CONNECTING) {
            return DeviceConnectionStage.CONNECTING;
        }
        if (sdkStage == VNConstant.ConnectionStage.CONNECTED) {
            return DeviceConnectionStage.CONNECTED;
        }
        return DeviceConnectionStage.DISCONNECTED;
    }

    @Override
    public boolean isLinkHandshakeReady() {
        return VNCommon.isHandshakeReady();
    }

    @Override
    public void requestSystemStatus(VNCommonCallBack<VNSystemStatus> callback) {
        VNCommon.getSystemStatus(callback);
    }

    @Override
    public void requestSystemConfig(VNCommonCallBack<VNSystemConfig> callback) {
        VNCommon.getSystemConfig(callback);
    }

    @Override
    public void requestDeviceInfo(VNCommonCallBack<VNDeviceInfo> callback) {
        VNCommon.getDeviceInfo(callback);
    }

    @Override
    public void requestCurrentView(VNCommonCallBack<Integer> callback) {
        VNCommon.getView(callback);
    }

    @Override
    public void requestSetView(int viewId, VNCommonCallBack<Void> callback) {
        VNCommon.setView(viewId, callback);
    }

    @Override
    public void requestClearView(int viewId, VNCommonCallBack<Void> callback) {
        VNCommon.clearView(viewId, callback);
    }

    @Override
    public void requestFileList(VNCommonCallBack<List<VNFile>> callback) {
        VNCommon.getFileList(callback);
    }

    @Override
    public void requestFileList(int fileType, VNCommonCallBack<List<VNFile>> callback) {
        VNCommon.getFileList(fileType, callback);
    }

    @Override
    public void requestFileList(String dir, VNCommonCallBack<List<VNFile>> callback) {
        VNCommon.getFileList(dir, callback);
    }

    @Override
    public void getRomUsage(VNCommonCallBack<VNRomUsage> callback) {
        VNCommon.getRomUsage(callback);
    }

    @Override
    public void writeFile(VNFile vnFile, VNCommonCallBack<Void> callback) {
        VNCommon.writeFile(vnFile, callback);
    }

    @Override
    public void writeFileByBinary(VNFile vnFile, VNCommonCallBack<Void> callback) {
        VNCommon.writeFileByBinary(vnFile, callback);
    }

    @Override
    public void isFileExist(File file, int vnFileType, VNCommonCallBack<Void> callback) {
        VNCommon.isFileExist(file, vnFileType, callback);
    }

    @Override
    public void isFileExist(File file, String dir, VNCommonCallBack<Void> callback) {
        VNCommon.isFileExist(file, dir, callback);
    }

    @Override
    public void removeFile(VNFile vnFile, VNCommonCallBack<Void> callback) {
        VNCommon.removeFile(vnFile, callback);
    }

    @Override
    public void clearFolder(int vnFileType, VNCommonCallBack<Void> callback) {
        VNCommon.clearFolder(vnFileType, callback);
    }

    @Override
    public void clearFolder(String dir, VNCommonCallBack<Void> callback) {
        VNCommon.clearFolder(dir, callback);
    }

    @Override
    public void addNotification(VNNotificationInfo notificationInfo, VNCommonCallBack<Void> callback) {
        VNCommon.addNotification(notificationInfo, callback);
    }

    @Override
    public void updateNotification(VNNotificationInfo notificationInfo, VNCommonCallBack<Void> callback) {
        VNCommon.updateNotification(notificationInfo, callback);
    }

    @Override
    public void removeNotification(VNNotificationInfo notificationInfo, VNCommonCallBack<Void> callback) {
        VNCommon.removeNotification(notificationInfo, callback);
    }

    @Override
    public void setBrightness(int brightness, VNCommonCallBack<Void> callback) {
        VNCommon.setBrightness(brightness, callback);
    }

    @Override
    public void getBrightness(VNCommonCallBack<Integer> callback) {
        VNCommon.getBrightness(new VNCommonCallBack<VNSystemConfig>() {
            @Override
            public void onSuccess(VNSystemConfig systemConfig) {
                if (callback != null) {
                    callback.onSuccess(systemConfig != null ? systemConfig.getBrightness() : null);
                }
            }

            @Override
            public void onError(int code, String msg) {
                if (callback != null) {
                    callback.onError(code, msg);
                }
            }
        });
    }

    @Override
    public void setLanguage(String language, VNCommonCallBack<Void> callback) {
        VNCommon.setLanguage(language, callback);
    }

    @Override
    public void setDisplayConfig(DisplayConfig displayConfig, VNCommonCallBack<Void> callback) {
        VNCommon.setDisplayConfig(displayConfig, callback);
    }

    @Override
    public void setDisplayDistance(int distance, VNCommonCallBack<Void> callback) {
        VNCommon.setDisplayDistance(distance, callback);
    }

    @Override
    public void setDisplayDistanceLevel(int level, VNCommonCallBack<Void> callback) {
        VNCommon.setDisplayDistance(level, callback);
    }

    @Override
    public void setDisplayPopupDepth(int depth, VNCommonCallBack<Void> callback) {
        VNCommon.setDisplayPopupDepth(depth, callback);
    }

    @Override
    public void setDisplayPosition(int position, VNCommonCallBack<Void> callback) {
        if (callback != null) {
            callback.onError(FAErrorCodes.BIZ_UNSUPPORTED, "setDisplayPosition is not supported on H3");
        }
    }

    @Override
    public void getDisplayPosition(VNCommonCallBack<Integer> callback) {
        if (callback != null) {
            callback.onError(FAErrorCodes.BIZ_UNSUPPORTED, "getDisplayPosition is not supported on H3");
        }
    }

    @Override
    public void setHeadGestureConfig(HeadGestureConfig config, VNCommonCallBack<Void> callback) {
        VNCommon.setHeadGestureConfig(config, callback);
    }

    @Override
    public void setKeywordSpottingEnabled(int enabled, VNCommonCallBack<Void> callback) {
        VNCommon.setKeywordSpottingEnabled(enabled, callback);
    }

    @Override
    public void setUploadProgressVisible(int visible, VNCommonCallBack<Void> callback) {
        VNCommon.setUploadProgressVisible(visible, callback);
    }

    @Override
    public void showProgress(int opa, String text, VNCommonCallBack<Void> callback) {
        VNCommon.setUploadProgressVisible(1, callback);
    }

    @Override
    public void dismissProgress(VNCommonCallBack<Void> callback) {
        VNCommon.setUploadProgressVisible(0, callback);
    }

    @Override
    public void showToast(String text, Integer position, Integer duration, VNCommonCallBack<Void> callback) {
        if (callback != null) {
            callback.onError(FAErrorCodes.BIZ_UNSUPPORTED, "showToast is not supported on H3");
        }
    }

    @Override
    public void setSysState(int sysState, VNCommonCallBack<Void> callback) {
        VNCommon.setSysState(sysState, callback);
    }

    @Override
    public void openAssistant(VNCommonCallBack<Void> callback) {
        VNCommon.openAssistant(callback);
    }

    @Override
    public void closeAssistant(VNCommonCallBack<Void> callback) {
        VNCommon.closeAssistant(callback);
    }

    @Override
    public void updateAssistantSttInfo(VNSttInfo sttInfo, VNCommonCallBack<Void> callback) {
        VNCommon.updateAssistantSttInfo(sttInfo, callback);
    }

    @Override
    public void setScreenOnScope(int scope, VNCommonCallBack<Void> callback) {
        if (callback != null) {
            callback.onError(FAErrorCodes.BIZ_UNSUPPORTED, "setScreenOnScope is not supported on H3");
        }
    }

    @Override
    public void sendKeepAlive() {
        VNCommon.sendKeepAlive();
    }

    @Override
    public void sendTouchEvent(int event) {
        VNCommon.sendTouchEvent(event);
    }

    @Override
    public void setAutoBrightnessEnabled(int enabled, VNCommonCallBack<Void> callback) {
        VNCommon.setAutoBrightnessEnabled(enabled, callback);
    }

    @Override
    public void setInactivityTimeout(int timeout, VNCommonCallBack<Void> callback) {
        VNCommon.setInactivityTimeout(timeout, callback);
    }

    @Override
    public void setPoweroffTimeout(int timeout, VNCommonCallBack<Void> callback) {
        VNCommon.setPoweroffTimeout(timeout, callback);
    }

    @Override
    public void setWearDetectionEnabled(int enabled, VNCommonCallBack<Void> callback) {
        VNCommon.setWearDetectionEnabled(enabled, callback);
    }

    @Override
    public void setTouchpadEnabled(int enabled, VNCommonCallBack<Void> callback) {
        VNCommon.setTouchpadEnabled(enabled, callback);
    }

    @Override
    public void setIdleDetectionEnabled(int enabled, VNCommonCallBack<Void> callback) {
        VNCommon.setIdleDetectionEnabled(enabled, callback);
    }

    @Override
    public void setNotificationEnabled(int enabled, VNCommonCallBack<Void> callback) {
        VNCommon.setNotificationEnabled(enabled, callback);
    }

    @Override
    public void getImuDoubleTapEnabled(VNCommonCallBack<Integer> callback) {
        if (callback != null) {
            callback.onError(FAErrorCodes.BIZ_UNSUPPORTED, "imuDoubleTapEnabled is not supported on H3");
        }
    }

    @Override
    public void setImuDoubleTapEnabled(int enabled, VNCommonCallBack<Void> callback) {
        if (callback != null) {
            callback.onError(FAErrorCodes.BIZ_UNSUPPORTED, "imuDoubleTapEnabled is not supported on H3");
        }
    }

    @Override
    public void getHomeMenuConfig(VNCommonCallBack<VNHomeMenuConfig> callback) {
        VNCommon.getHomeMenuConfig(callback);
    }

    @Override
    public void setHomeMenuConfig(VNHomeMenuConfig config, VNCommonCallBack<Void> callback) {
        VNCommon.setHomeMenuConfig(config, callback);
    }

    @Override
    public void reboot(VNCommonCallBack<Void> callback) {
        VNCommon.reboot(callback);
    }

    @Override
    public void recovery(VNCommonCallBack<Void> callback) {
        if (callback != null) {
            callback.onError(FAErrorCodes.BIZ_UNSUPPORTED, "Recovery is not supported on H3");
        }
    }

    @Override
    public void factoryReset(VNCommonCallBack<Void> callback) {
        VNCommon.factoryReset(callback);
    }

    @Override
    public void unbind(VNCommonCallBack<Void> callback) {
        VNCommon.unbind(callback);
    }

    @Override
    public void addH6BizPayloadListener(DeviceManager.H6BizPayloadListener listener) {
    }

    @Override
    public void removeH6BizPayloadListener(DeviceManager.H6BizPayloadListener listener) {
    }

    @Override
    public void sendH6BizRequest(int appId, String biz, String cmd, Object data, VNCommonCallBack<FABizPayload> callback) {
        if (callback != null) {
            callback.onError(FAErrorCodes.BIZ_UNKNOWN_ERROR, "H6 biz request is not supported on H3");
        }
    }

    @Override
    public FloatairAppHandle registerH6App(FloatairApp app, FloatairAppCallback callback) {
        return null;
    }

    private final VNDeviceServiceListener venusDeviceServiceListener = new VNDeviceServiceListener() {
        @Override
        public void onStateChanged(int state) {
            if (state == VNConstant.ServiceState.CONNECT_SUCCESS) {
                AppConfig appConfig = new AppConfig();
                appConfig.setAppPlatform(1);
                appConfig.setAppVerCode((int) getAppVersionCode(appContext));
                VNCommon.setAppConfig(appConfig, null);
                if (callback != null) {
                    callback.onReady();
                }
                return;
            }
            if (callback != null) {
                callback.onDisconnected(state);
            }
        }
    };

    private final VNDeviceStatusListener venusDeviceStatusListener = new VNDeviceStatusListener() {
        @Override
        public void onSysStateChanged(int sysState) {
            if (callback != null) {
                callback.onSysStateChanged(sysState);
            }
        }

        @Override
        public void onChargeStateChanged(int chargeState) {
            if (callback != null) {
                callback.onChargeStateChanged(chargeState);
            }
        }

        @Override
        public void onBatteryChanged(int battery) {
            if (callback != null) {
                callback.onBatteryChanged(battery);
            }
        }

        @Override
        public void onViewChanged(int venusView) {
            if (callback != null) {
                callback.onViewChanged(venusView);
            }
        }

        @Override
        public void onTouchEvent(int event) {
            if (callback != null) {
                callback.onTouchEvent(event);
            }
        }

        @Override
        public void onResourceErr(int errCode) {
            if (callback != null) {
                callback.onResourceErr();
            }
        }

        @Override
        public void onTTMReceived(byte[] data) {
            if (callback != null) {
                callback.onTTMReceived(data);
            }
        }
    };

    private final VNDeviceUnsolicitedListener venusDeviceUnsolicitedListener = new VNDeviceUnsolicitedListener() {
        @Override
        public void onSttRequest() {
            if (callback != null) {
                callback.onSttRequest();
            }
        }
    };

    private final VNDeviceAssistantListener venusDeviceAssistantListener = new VNDeviceAssistantListener() {
        @Override
        public void onAssistantOpen() {
            if (callback != null) {
                callback.onAssistantOpen();
            }
        }

        @Override
        public void onAssistantClose() {
            if (callback != null) {
                callback.onAssistantClose();
            }
        }

        @Override
        public void onKeywordSpotting() {
            if (callback != null) {
                callback.onKeywordSpotting();
            }
        }
    };

    private long getAppVersionCode(Context context) {
        long appVersionCode = 0;
        try {
            PackageInfo packageInfo = context.getApplicationContext()
                    .getPackageManager()
                    .getPackageInfo(context.getPackageName(), 0);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                appVersionCode = packageInfo.getLongVersionCode();
            } else {
                appVersionCode = packageInfo.versionCode;
            }
        } catch (PackageManager.NameNotFoundException e) {
            LogUtil.w("getAppVersionCode failed: " + String.valueOf(e));
        }
        return appVersionCode;
    }
}
