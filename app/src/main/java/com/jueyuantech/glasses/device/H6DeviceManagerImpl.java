package com.jueyuantech.glasses.device;

import android.bluetooth.BluetoothDevice;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.SystemClock;

import com.jueyuantech.glasses.util.LogUtil;
import com.jueyuantech.venussdk.VNCommon;
import com.jueyuantech.venussdk.VNConstant;
import com.jueyuantech.venussdk.bean.AppConfig;
import com.jueyuantech.venussdk.bean.DisplayConfig;
import com.jueyuantech.venussdk.bean.HeadGestureConfig;
import com.jueyuantech.venussdk.bean.TimeConfig;
import com.jueyuantech.venussdk.bean.VNDeviceInfo;
import com.jueyuantech.venussdk.bean.VNFile;
import com.jueyuantech.venussdk.bean.VNHomeMenuConfig;
import com.jueyuantech.venussdk.bean.VNNotificationInfo;
import com.jueyuantech.venussdk.bean.VNRomUsage;
import com.jueyuantech.venussdk.bean.VNSttInfo;
import com.jueyuantech.venussdk.bean.VNSystemConfig;
import com.jueyuantech.venussdk.bean.VNSystemStatus;
import com.jueyuantech.venussdk.cb.VNCommonCallBack;
import com.jueyuantech.venussdk.listener.VNDeviceServiceListener;
import com.jytekai.floatair.device.api.FADeviceApiV3;
import com.jytekai.floatair.device.api.FADeviceApiV3Impl;
import com.jytekai.floatair.device.api.FloatairApp;
import com.jytekai.floatair.device.api.FloatairAppCallback;
import com.jytekai.floatair.device.api.FloatairAppHandle;
import com.jytekai.floatair.device.api.FloatairRequestCallback;
import com.jytekai.floatair.device.core.FASystemIndListener;
import com.jytekai.floatair.device.core.runtime.FAH6RuntimeListener;
import com.jytekai.floatair.device.core.runtime.FARuntimeState;
import com.jytekai.floatair.device.core.runtime.biz.FABizPayload;

import java.io.File;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.TimeZone;

class H6DeviceManagerImpl implements IDeviceManagerImpl {
    private static final String TAG = "H6DeviceMgr";
    private static final SimpleDateFormat H6_TIME_FORMAT = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US);

    private final Context appContext;
    private final Callback callback;
    private final FADeviceApiV3 h6DeviceApi = new FADeviceApiV3Impl();
    private final List<DeviceManager.H6BizPayloadListener> h6BizPayloadListeners = new ArrayList<>();
    private boolean h6RuntimeStarted = false;
    private FARuntimeState.ConnectionStage lastRuntimeStage = FARuntimeState.ConnectionStage.DISCONNECTED;
    private int bizReadyCount = 0;
    private long lastBizReadyAtMs = 0L;

    H6DeviceManagerImpl(Context context, Callback callback) {
        this.appContext = context.getApplicationContext();
        this.callback = callback;
        h6DeviceApi.addRuntimeListener(h6RuntimeListener);
        h6DeviceApi.system().addSystemIndListener(systemIndListener);
        registerSystemTimeReceiver();
    }

    private void registerSystemTimeReceiver() {
        IntentFilter filter = new IntentFilter();
        filter.addAction(Intent.ACTION_TIME_CHANGED);
        filter.addAction(Intent.ACTION_DATE_CHANGED);
        filter.addAction(Intent.ACTION_TIMEZONE_CHANGED);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            appContext.registerReceiver(timeChangedReceiver, filter, Context.RECEIVER_NOT_EXPORTED);
        } else {
            appContext.registerReceiver(timeChangedReceiver, filter);
        }
    }

    private final BroadcastReceiver timeChangedReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            String action = intent == null ? null : intent.getAction();
            LogUtil.i("[" + TAG + "] system time broadcast=" + action
                    + ", bizReady=" + h6DeviceApi.isBizReady());
            maybePushTimeOnSystemChanged();
        }
    };

    private long lastTimePushAtRealtimeMs = 0L;

    private void maybePushTimeOnSystemChanged() {
        if (!h6DeviceApi.isBizReady()) {
            return;
        }

        /*
         *  防抖计时用 elapsedRealtime（单调递增时钟），
         *  不使用System.currentTimeMillis()，因为它会随用户修改系统时间跳变，一旦时间往回拨，差值变负，间隔判断会永远失效。
         */
        long now = SystemClock.elapsedRealtime();
        if (now - lastTimePushAtRealtimeMs < 1500L) {
            return;
        }
        lastTimePushAtRealtimeMs = now;
        syncTime(-1);
    }

    @Override
    public void activate() {
        VNCommon.setDeviceServiceListener(venusDeviceServiceListener);
    }

    @Override
    public void connect(BluetoothDevice device) {
        if (VNCommon.isHandshakeReady()) {
            onLinkConnected();
            return;
        }
        if (VNCommon.isConnected()) {
            return;
        }
        VNCommon.connect(device, VNConstant.DataPath.VER_3);
    }

    @Override
    public void disconnect() {
        onLinkDisconnected();
        VNCommon.disconnect();
    }

    @Override
    public void onLinkDisconnected() {
        if (!h6RuntimeStarted) {
            return;
        }
        h6RuntimeStarted = false;
        H6ClientProvider.getInstance().clearTransport(h6DeviceApi.ext());
        h6DeviceApi.stop();
    }

    @Override
    public int getConnectionStage() {
        if (h6DeviceApi.isBizReady()) {
            return DeviceConnectionStage.BIZ_READY;
        }
        int sdkStage = VNCommon.getConnectionStage();
        if (sdkStage == VNConstant.ConnectionStage.CONNECTING) {
            return DeviceConnectionStage.CONNECTING;
        }
        if (sdkStage == VNConstant.ConnectionStage.CONNECTED) {
            return DeviceConnectionStage.CONNECTED;
        }
        if (sdkStage == VNConstant.ConnectionStage.HANDSHAKE_READY) {
            return DeviceConnectionStage.HANDSHAKE_READY;
        }
        return DeviceConnectionStage.DISCONNECTED;
    }

    @Override
    public boolean isLinkHandshakeReady() {
        return VNCommon.isHandshakeReady();
    }

    void onLinkConnected() {
        LogUtil.i("[" + TAG + "] onLinkConnected runtimeStarted=" + h6RuntimeStarted
                + ", bizReady=" + h6DeviceApi.isBizReady()
                + ", linkHandshakeReady=" + VNCommon.isHandshakeReady());
        if (h6RuntimeStarted) {
            h6DeviceApi.onLinkConnected();
            if (!h6DeviceApi.isBizReady()) {
                LogUtil.i("[" + TAG + "] runtime already started, trigger biz handshake");
                h6DeviceApi.beginBizHandshake();
            }
            return;
        }
        h6RuntimeStarted = true;
        List<FloatairApp> appSpecs = buildH6AppSpecs();
        h6DeviceApi.start(appSpecs);
        H6ClientProvider.getInstance().installTransport(h6DeviceApi.ext());
    }

    @Override
    public void requestSystemStatus(VNCommonCallBack<VNSystemStatus> callback) {
        h6DeviceApi.system().getSystemStatus(callback);
    }

    @Override
    public void requestSystemConfig(VNCommonCallBack<VNSystemConfig> callback) {
        h6DeviceApi.system().getSystemConfig(callback);
    }

    @Override
    public void requestDeviceInfo(VNCommonCallBack<VNDeviceInfo> callback) {
        h6DeviceApi.system().getDeviceInfo(callback);
    }

    @Override
    public void requestCurrentView(VNCommonCallBack<Integer> callback) {
        h6DeviceApi.system().getView(callback);
    }

    @Override
    public void requestSetView(int viewId, VNCommonCallBack<Void> callback) {
        h6DeviceApi.system().setView(viewId, callback);
    }

    @Override
    public void requestClearView(int viewId, VNCommonCallBack<Void> callback) {
        h6DeviceApi.system().clearView(viewId, callback);
    }

    @Override
    public void requestFileList(VNCommonCallBack<List<VNFile>> callback) {
        h6DeviceApi.system().getFileList(callback);
    }

    @Override
    public void requestFileList(int fileType, VNCommonCallBack<List<VNFile>> callback) {
        h6DeviceApi.system().getFileList(fileType, callback);
    }

    @Override
    public void requestFileList(String dir, VNCommonCallBack<List<VNFile>> callback) {
        h6DeviceApi.system().getFileList(dir, callback);
    }

    @Override
    public void getRomUsage(VNCommonCallBack<VNRomUsage> callback) {
        h6DeviceApi.system().getRomUsage(callback);
    }

    @Override
    public void writeFile(VNFile vnFile, VNCommonCallBack<Void> callback) {
        h6DeviceApi.system().writeFile(vnFile, callback);
    }

    @Override
    public void writeFileByBinary(VNFile vnFile, VNCommonCallBack<Void> callback) {
        h6DeviceApi.system().writeFileByBinary(vnFile, callback);
    }

    @Override
    public void isFileExist(File file, int vnFileType, VNCommonCallBack<Void> callback) {
        h6DeviceApi.system().isFileExist(file, vnFileType, callback);
    }

    @Override
    public void isFileExist(File file, String dir, VNCommonCallBack<Void> callback) {
        h6DeviceApi.system().isFileExist(file, dir, callback);
    }

    @Override
    public void removeFile(VNFile vnFile, VNCommonCallBack<Void> callback) {
        h6DeviceApi.system().removeFile(vnFile, callback);
    }

    @Override
    public void clearFolder(int vnFileType, VNCommonCallBack<Void> callback) {
        h6DeviceApi.system().clearFolder(vnFileType, callback);
    }

    @Override
    public void clearFolder(String dir, VNCommonCallBack<Void> callback) {
        h6DeviceApi.system().clearFolder(dir, callback);
    }

    @Override
    public void addNotification(VNNotificationInfo notificationInfo, VNCommonCallBack<Void> callback) {
        h6DeviceApi.system().addNotification(notificationInfo, callback);
    }

    @Override
    public void updateNotification(VNNotificationInfo notificationInfo, VNCommonCallBack<Void> callback) {
        h6DeviceApi.system().updateNotification(notificationInfo, callback);
    }

    @Override
    public void removeNotification(VNNotificationInfo notificationInfo, VNCommonCallBack<Void> callback) {
        h6DeviceApi.system().removeNotification(notificationInfo, callback);
    }

    @Override
    public void setBrightness(int brightness, VNCommonCallBack<Void> callback) {
        h6DeviceApi.system().setBrightness(brightness, callback);
    }

    @Override
    public void getBrightness(VNCommonCallBack<Integer> callback) {
        h6DeviceApi.system().getBrightness(callback);
    }

    @Override
    public void setLanguage(String language, VNCommonCallBack<Void> callback) {
        h6DeviceApi.system().setLanguage(language, callback);
    }

    @Override
    public void setDisplayConfig(DisplayConfig displayConfig, VNCommonCallBack<Void> callback) {
        h6DeviceApi.system().setDisplayConfig(displayConfig, callback);
    }

    @Override
    public void setDisplayDistance(int distance, VNCommonCallBack<Void> callback) {
        h6DeviceApi.system().setDisplayDistance(distance, callback);
    }

    @Override
    public void setDisplayDistanceLevel(int level, VNCommonCallBack<Void> callback) {
        h6DeviceApi.system().setDisplayDistanceLevel(level, callback);
    }

    @Override
    public void setDisplayPopupDepth(int depth, VNCommonCallBack<Void> callback) {
        h6DeviceApi.system().setDisplayPopupDepth(depth, callback);
    }

    @Override
    public void setDisplayPosition(int position, VNCommonCallBack<Void> callback) {
        h6DeviceApi.system().setDisplayPosition(position, callback);
    }

    @Override
    public void getDisplayPosition(VNCommonCallBack<Integer> callback) {
        h6DeviceApi.system().getDisplayPosition(callback);
    }

    @Override
    public void setHeadGestureConfig(HeadGestureConfig config, VNCommonCallBack<Void> callback) {
        h6DeviceApi.system().setHeadGestureConfig(config, callback);
    }

    @Override
    public void setKeywordSpottingEnabled(int enabled, VNCommonCallBack<Void> callback) {
        h6DeviceApi.system().setKeywordSpottingEnabled(enabled, callback);
    }

    @Override
    public void setUploadProgressVisible(int visible, VNCommonCallBack<Void> callback) {
        h6DeviceApi.system().setUploadProgressVisible(visible, callback);
    }

    @Override
    public void showProgress(int opa, String text, VNCommonCallBack<Void> callback) {
        h6DeviceApi.system().showProgress(opa, text, callback);
    }

    @Override
    public void dismissProgress(VNCommonCallBack<Void> callback) {
        h6DeviceApi.system().dismissProgress(callback);
    }

    @Override
    public void showToast(String text, Integer position, Integer duration, VNCommonCallBack<Void> callback) {
        h6DeviceApi.system().showToast(text, position, duration, callback);
    }

    @Override
    public void setSysState(int sysState, VNCommonCallBack<Void> callback) {
        h6DeviceApi.system().setSysState(sysState, callback);
    }

    @Override
    public void openAssistant(VNCommonCallBack<Void> callback) {
        h6DeviceApi.system().openAssistant(callback);
    }

    @Override
    public void closeAssistant(VNCommonCallBack<Void> callback) {
        h6DeviceApi.system().closeAssistant(callback);
    }

    @Override
    public void updateAssistantSttInfo(VNSttInfo sttInfo, VNCommonCallBack<Void> callback) {
        h6DeviceApi.system().updateAssistantSttInfo(sttInfo, callback);
    }

    @Override
    public void setScreenOnScope(int scope, VNCommonCallBack<Void> callback) {
        h6DeviceApi.system().setScreenOnScope(scope, callback);
    }

    @Override
    public void sendKeepAlive() {
        h6DeviceApi.system().sendKeepAlive();
    }

    @Override
    public void sendTouchEvent(int event) {
        h6DeviceApi.system().sendTouchEvent(event);
    }

    @Override
    public void setAutoBrightnessEnabled(int enabled, VNCommonCallBack<Void> callback) {
        h6DeviceApi.system().setAutoBrightnessEnabled(enabled, callback);
    }

    @Override
    public void setInactivityTimeout(int timeout, VNCommonCallBack<Void> callback) {
        h6DeviceApi.system().setInactivityTimeout(timeout, callback);
    }

    @Override
    public void setPoweroffTimeout(int timeout, VNCommonCallBack<Void> callback) {
        h6DeviceApi.system().setPoweroffTimeout(timeout, callback);
    }

    @Override
    public void setWearDetectionEnabled(int enabled, VNCommonCallBack<Void> callback) {
        h6DeviceApi.system().setWearDetectionEnabled(enabled, callback);
    }

    @Override
    public void setTouchpadEnabled(int enabled, VNCommonCallBack<Void> callback) {
        h6DeviceApi.system().setTouchpadEnabled(enabled, callback);
    }

    @Override
    public void setIdleDetectionEnabled(int enabled, VNCommonCallBack<Void> callback) {
        h6DeviceApi.system().setIdleDetectionEnabled(enabled, callback);
    }

    @Override
    public void setNotificationEnabled(int enabled, VNCommonCallBack<Void> callback) {
        h6DeviceApi.system().setNotificationEnabled(enabled, callback);
    }

    @Override
    public void getImuDoubleTapEnabled(VNCommonCallBack<Integer> callback) {
        h6DeviceApi.system().getImuDoubleTapEnabled(callback);
    }

    @Override
    public void setImuDoubleTapEnabled(int enabled, VNCommonCallBack<Void> callback) {
        h6DeviceApi.system().setImuDoubleTapEnabled(enabled, callback);
    }

    @Override
    public void getHomeMenuConfig(VNCommonCallBack<VNHomeMenuConfig> callback) {
        h6DeviceApi.system().getHomeMenuConfig(callback);
    }

    @Override
    public void setHomeMenuConfig(VNHomeMenuConfig config, VNCommonCallBack<Void> callback) {
        h6DeviceApi.system().setHomeMenuConfig(config, callback);
    }

    @Override
    public void reboot(VNCommonCallBack<Void> callback) {
        h6DeviceApi.system().reboot(callback);
    }

    @Override
    public void recovery(VNCommonCallBack<Void> callback) {
        h6DeviceApi.system().recovery(callback);
    }

    @Override
    public void factoryReset(VNCommonCallBack<Void> callback) {
        h6DeviceApi.system().factoryReset(callback);
    }

    @Override
    public void unbind(VNCommonCallBack<Void> callback) {
        h6DeviceApi.system().unbind(callback);
    }

    @Override
    public void addH6BizPayloadListener(DeviceManager.H6BizPayloadListener listener) {
        synchronized (h6BizPayloadListeners) {
            if (listener != null && !h6BizPayloadListeners.contains(listener)) {
                h6BizPayloadListeners.add(listener);
            }
        }
    }

    @Override
    public void removeH6BizPayloadListener(DeviceManager.H6BizPayloadListener listener) {
        synchronized (h6BizPayloadListeners) {
            h6BizPayloadListeners.remove(listener);
        }
    }

    @Override
    public void sendH6BizRequest(int appId, String biz, String cmd, Object data, VNCommonCallBack<FABizPayload> callback) {
        h6DeviceApi.ext().sendBizRequest(appId, biz, cmd, data, toFloatairRequestCallback(callback));
    }

    @Override
    public FloatairAppHandle registerH6App(FloatairApp app, FloatairAppCallback callback) {
        return app == null ? null : h6DeviceApi.registerApp(app, callback);
    }

    private final FAH6RuntimeListener h6RuntimeListener = new FAH6RuntimeListener() {
        @Override
        public void onRuntimeStateChanged(FARuntimeState state) {
            FARuntimeState.ConnectionStage currentStage = state.getConnectionStage();
            long now = System.currentTimeMillis();
            long stateAgeMs = now - state.getUpdatedAtMs();
            LogUtil.i("[" + TAG + "] runtime state " + lastRuntimeStage + " -> " + currentStage
                    + ", stateAgeMs=" + stateAgeMs
                    + ", runtimeStarted=" + h6RuntimeStarted);
            if (currentStage == FARuntimeState.ConnectionStage.BIZ_READY) {
                boolean enteredBizReady = lastRuntimeStage != FARuntimeState.ConnectionStage.BIZ_READY;
                if (!enteredBizReady) {
                    LogUtil.i("[" + TAG + "] ignore repeated BIZ_READY callback"
                            + ", stateAgeMs=" + stateAgeMs);
                    lastRuntimeStage = currentStage;
                    return;
                }
                bizReadyCount++;
                long deltaMs = lastBizReadyAtMs > 0 ? now - lastBizReadyAtMs : -1L;
                lastBizReadyAtMs = now;
                LogUtil.w("[" + TAG + "] bizReady reached count=" + bizReadyCount
                        + ", deltaMs=" + deltaMs);
                handleBizReady(bizReadyCount);
            } else if (currentStage == FARuntimeState.ConnectionStage.DISCONNECTED) {
                h6RuntimeStarted = false;
                H6ClientProvider.getInstance().clearTransport(h6DeviceApi.ext());
            }
            lastRuntimeStage = currentStage;
        }

        @Override
        public void onBizPayloadReceived(FloatairApp appSpec, FABizPayload payload) {
            synchronized (h6BizPayloadListeners) {
                for (DeviceManager.H6BizPayloadListener listener : h6BizPayloadListeners) {
                    if (listener != null) {
                        listener.onPayload(appSpec.getId(), appSpec.getName(), payload);
                    }
                }
            }
        }
    };

    private final FASystemIndListener systemIndListener = new FASystemIndListener() {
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
        public void onBrightnessChanged(int brightness) {
            LogUtil.i("[" + TAG + "] receive onBrightnessChanged brightness=" + brightness);
            if (callback != null) {
                callback.onBrightnessChanged(brightness);
            }
        }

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

        @Override
        public void onGuideOpen() {
            LogUtil.i("[" + TAG + "] receive onGuideOpen SystemInd");
        }

        @Override
        public void onGuideClose() {
            LogUtil.i("[" + TAG + "] receive onGuideClose SystemInd");
        }

        @Override
        public void onViewChanged(int viewId, String viewName) {
            LogUtil.i("[" + TAG + "] receive onViewChanged viewId=" + viewId + ", viewName=" + viewName);
            if (callback != null && viewId != VNConstant.View.UNKNOWN) {
                callback.onViewChanged(viewId);
            }
        }

        @Override
        public void onTouchEvent(int event) {
            if (callback != null) {
                callback.onTouchEvent(event);
            }
        }

        @Override
        public void onAttachmentStateChanged(int attachmentSide, int attachmentType) {
            LogUtil.i("[" + TAG + "] receive onAttachmentTypeChanged side=" + attachmentSide + ", type=" + attachmentType);
            if (callback != null) {
                callback.onAttachmentStateChanged(attachmentSide, attachmentType);
            }
        }
    };

    private void handleBizReady(int readyCount) {
        AppConfig appConfig = new AppConfig();
        appConfig.setAppPlatform(1);
        appConfig.setAppVerCode((int) getAppVersionCode(appContext));
        LogUtil.i("[" + TAG + "] handleBizReady count=" + readyCount
                + ", appPlatform=" + appConfig.getAppPlatform()
                + ", appVerCode=" + appConfig.getAppVerCode());
        h6DeviceApi.system().setAppConfig(appConfig, null);
        syncTime(readyCount);
        if (callback != null) {
            LogUtil.i("[" + TAG + "] handleBizReady notify callback.onReady count=" + readyCount);
            callback.onReady();
        }
    }

    private void syncTime(final int readyCount) {
        long ts = System.currentTimeMillis() / 1000;
        final TimeConfig timeConfig = new TimeConfig();
        //刷新当前系统时区
        H6_TIME_FORMAT.setTimeZone(TimeZone.getDefault());
        timeConfig.setTime(H6_TIME_FORMAT.format(new Date()));
        timeConfig.setTimestamp(ts);
        timeConfig.setUserFormat("HH:mm");
        LogUtil.i("[" + TAG + "] syncTime send count=" + readyCount
                + ", time=" + timeConfig.getTime()
                + ", timestamp=" + timeConfig.getTimestamp()
                + ", userFormat=" + timeConfig.getUserFormat());
        h6DeviceApi.system().setTimeConfig(timeConfig, new VNCommonCallBack<Void>() {
            @Override
            public void onDelivered() {
                LogUtil.i("[" + TAG + "] syncTime delivered count=" + readyCount
                        + ", timestamp=" + timeConfig.getTimestamp());
            }

            @Override
            public void onSuccess(Void unused) {
                LogUtil.i("[" + TAG + "] syncTime success count=" + readyCount
                        + ", timestamp=" + timeConfig.getTimestamp());
            }

            @Override
            public void onError(int code, String msg) {
                LogUtil.w("[" + TAG + "] syncTime error count=" + readyCount
                        + ", code=" + code
                        + ", msg=" + msg
                        + ", timestamp=" + timeConfig.getTimestamp()
                        + ", time=" + timeConfig.getTime());
            }
        });
    }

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

    private List<FloatairApp> buildH6AppSpecs() {
        List<FloatairApp> appSpecs = new ArrayList<>();
        appSpecs.add(new FloatairApp(VNConstant.View.TRANSCRIBE, "transcribe"));
        appSpecs.add(new FloatairApp(VNConstant.View.TRANSLATE, "translate"));
        appSpecs.add(new FloatairApp(VNConstant.View.PROMPTER, "prompter"));
        appSpecs.add(new FloatairApp(VNConstant.View.GALLERY, "gallery"));
        appSpecs.add(new FloatairApp(1001, "imagefusion"));
        appSpecs.add(new FloatairApp(1002, "recorder"));
        return appSpecs;
    }

    private FloatairRequestCallback<FABizPayload> toFloatairRequestCallback(VNCommonCallBack<FABizPayload> callback) {
        return new FloatairRequestCallback<FABizPayload>() {
            @Override
            public void onDelivered() {
                if (callback != null) {
                    callback.onDelivered();
                }
            }

            @Override
            public void onSuccess(FABizPayload data) {
                if (callback != null) {
                    callback.onSuccess(data);
                }
            }

            @Override
            public void onError(int code, String message) {
                if (callback != null) {
                    callback.onError(code, message);
                }
            }
        };
    }

    private final VNDeviceServiceListener venusDeviceServiceListener = new VNDeviceServiceListener() {
        @Override
        public void onStateChanged(int state) {
            if (state == VNConstant.ServiceState.CONNECT_SUCCESS) {
                onLinkConnected();
                return;
            }
            onLinkDisconnected();
            if (callback != null) {
                callback.onDisconnected(state);
            }
        }
    };
}
