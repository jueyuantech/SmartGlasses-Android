package com.jueyuantech.glasses.device;

import android.bluetooth.BluetoothDevice;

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
import com.jytekai.floatair.device.api.FloatairApp;
import com.jytekai.floatair.device.api.FloatairAppCallback;
import com.jytekai.floatair.device.api.FloatairAppHandle;
import com.jytekai.floatair.device.core.runtime.biz.FABizPayload;

import java.io.File;
import java.util.List;

interface IDeviceManagerImpl {
    interface Callback {
        void onReady();

        void onDisconnected(int state);

        void onSysStateChanged(int sysState);

        void onChargeStateChanged(int chargeState);

        void onBatteryChanged(int battery);

        /**
         * 眼镜亮度变化被动上报（自动亮度触发）。默认空实现以兼容旧实现。
         */
        default void onBrightnessChanged(int brightness) {
        }

        void onViewChanged(int venusView);

        void onTouchEvent(int event);

        void onResourceErr();

        void onTTMReceived(byte[] data);

        void onAssistantOpen();

        void onAssistantClose();

        void onKeywordSpotting();

        void onSttRequest();

        /**
         * H6 磁吸配件（耳机等）插拔被动上报。默认空实现以兼容 H3。
         */
        default void onAttachmentStateChanged(int attachmentSide, int attachmentType) {
        }
    }

    void activate();

    void connect(BluetoothDevice device);

    void disconnect();

    void onLinkDisconnected();

    int getConnectionStage();

    boolean isLinkHandshakeReady();

    void requestSystemStatus(VNCommonCallBack<VNSystemStatus> callback);

    void requestSystemConfig(VNCommonCallBack<VNSystemConfig> callback);

    void requestDeviceInfo(VNCommonCallBack<VNDeviceInfo> callback);

    void requestCurrentView(VNCommonCallBack<Integer> callback);

    void requestSetView(int viewId, VNCommonCallBack<Void> callback);

    void requestClearView(int viewId, VNCommonCallBack<Void> callback);

    void requestFileList(VNCommonCallBack<List<VNFile>> callback);

    void requestFileList(int fileType, VNCommonCallBack<List<VNFile>> callback);

    void requestFileList(String dir, VNCommonCallBack<List<VNFile>> callback);

    void getRomUsage(VNCommonCallBack<VNRomUsage> callback);

    void writeFile(VNFile vnFile, VNCommonCallBack<Void> callback);

    void writeFileByBinary(VNFile vnFile, VNCommonCallBack<Void> callback);

    void isFileExist(File file, int vnFileType, VNCommonCallBack<Void> callback);

    void isFileExist(File file, String dir, VNCommonCallBack<Void> callback);

    void removeFile(VNFile vnFile, VNCommonCallBack<Void> callback);

    void clearFolder(int vnFileType, VNCommonCallBack<Void> callback);

    void clearFolder(String dir, VNCommonCallBack<Void> callback);

    void addNotification(VNNotificationInfo notificationInfo, VNCommonCallBack<Void> callback);

    void updateNotification(VNNotificationInfo notificationInfo, VNCommonCallBack<Void> callback);

    void removeNotification(VNNotificationInfo notificationInfo, VNCommonCallBack<Void> callback);

    void setBrightness(int brightness, VNCommonCallBack<Void> callback);

    void getBrightness(VNCommonCallBack<Integer> callback);

    void setLanguage(String language, VNCommonCallBack<Void> callback);

    void setDisplayConfig(DisplayConfig displayConfig, VNCommonCallBack<Void> callback);

    void setDisplayDistance(int distance, VNCommonCallBack<Void> callback);

    void setDisplayDistanceLevel(int level, VNCommonCallBack<Void> callback);

    void setDisplayPopupDepth(int depth, VNCommonCallBack<Void> callback);

    void setDisplayPosition(int position, VNCommonCallBack<Void> callback);

    void getDisplayPosition(VNCommonCallBack<Integer> callback);

    void setHeadGestureConfig(HeadGestureConfig config, VNCommonCallBack<Void> callback);

    void setKeywordSpottingEnabled(int enabled, VNCommonCallBack<Void> callback);

    void setUploadProgressVisible(int visible, VNCommonCallBack<Void> callback);

    void showProgress(int opa, String text, VNCommonCallBack<Void> callback);

    void dismissProgress(VNCommonCallBack<Void> callback);

    void showToast(String text, Integer position, Integer duration, VNCommonCallBack<Void> callback);

    void setSysState(int sysState, VNCommonCallBack<Void> callback);

    void openAssistant(VNCommonCallBack<Void> callback);

    void closeAssistant(VNCommonCallBack<Void> callback);

    void updateAssistantSttInfo(VNSttInfo sttInfo, VNCommonCallBack<Void> callback);

    void setScreenOnScope(int scope, VNCommonCallBack<Void> callback);

    void sendKeepAlive();

    void sendTouchEvent(int event);

    void setAutoBrightnessEnabled(int enabled, VNCommonCallBack<Void> callback);

    void setInactivityTimeout(int timeout, VNCommonCallBack<Void> callback);

    void setPoweroffTimeout(int timeout, VNCommonCallBack<Void> callback);

    void setWearDetectionEnabled(int enabled, VNCommonCallBack<Void> callback);

    void setTouchpadEnabled(int enabled, VNCommonCallBack<Void> callback);

    void setIdleDetectionEnabled(int enabled, VNCommonCallBack<Void> callback);

    void setNotificationEnabled(int enabled, VNCommonCallBack<Void> callback);

    void getImuDoubleTapEnabled(VNCommonCallBack<Integer> callback);

    void setImuDoubleTapEnabled(int enabled, VNCommonCallBack<Void> callback);

    void getHomeMenuConfig(VNCommonCallBack<VNHomeMenuConfig> callback);

    void setHomeMenuConfig(VNHomeMenuConfig config, VNCommonCallBack<Void> callback);

    void reboot(VNCommonCallBack<Void> callback);

    void recovery(VNCommonCallBack<Void> callback);

    void factoryReset(VNCommonCallBack<Void> callback);

    void unbind(VNCommonCallBack<Void> callback);

    void addH6BizPayloadListener(DeviceManager.H6BizPayloadListener listener);

    void removeH6BizPayloadListener(DeviceManager.H6BizPayloadListener listener);

    void sendH6BizRequest(int appId, String biz, String cmd, Object data, VNCommonCallBack<FABizPayload> callback);

    FloatairAppHandle registerH6App(FloatairApp app, FloatairAppCallback callback);
}
