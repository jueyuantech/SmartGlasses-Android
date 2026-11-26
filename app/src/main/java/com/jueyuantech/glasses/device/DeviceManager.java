package com.jueyuantech.glasses.device;

import static com.jueyuantech.glasses.common.Constants.DEVICE_MODEL_H3;
import static com.jueyuantech.glasses.common.Constants.DEVICE_MODEL_H6;
import static com.jueyuantech.glasses.common.Constants.DEVICE_MODEL_UNKNOWN;
import static com.jueyuantech.venussdk.VNConstant.ServiceState.CONNECT_ERROR;
import static com.jueyuantech.venussdk.VNConstant.ServiceState.CONNECT_SUCCESS;

import android.Manifest;
import android.app.Activity;
import android.bluetooth.BluetoothDevice;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.Message;
import android.os.PowerManager;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.app.ActivityCompat;

import java.lang.ref.WeakReference;

import com.amap.api.maps.MapsInitializer;
import com.amap.api.navi.AmapNaviPage;
import com.amap.api.navi.AmapNaviParams;
import com.amap.api.navi.AmapNaviType;
import com.amap.api.navi.AmapPageType;
import com.jueyuantech.glasses.R;
import com.jueyuantech.glasses.scene.prompter.PrompterProActivity;
import com.jueyuantech.glasses.common.Constants;
import com.jueyuantech.glasses.scene.minutes.MinutesService;
import com.jueyuantech.glasses.GalleryActivity;
import com.jueyuantech.glasses.PrompterActivity;
import com.jueyuantech.glasses.PrompterLegacyActivity;
import com.jueyuantech.glasses.amap.NaviActivity;
import com.jueyuantech.glasses.scene.assistant.AssistantActivity;
import com.jueyuantech.glasses.scene.assistant.AssistantController;
import com.jueyuantech.glasses.scene.prompter.PrompterProService;
import com.jueyuantech.glasses.scene.sttcore.SttSceneController;
import com.jueyuantech.glasses.stt.woker.PrompterFollowWorker;
import com.jueyuantech.glasses.util.LogUtil;
import com.jueyuantech.glasses.util.MmkvUtil;
import com.jueyuantech.glasses.util.ToastUtil;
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
import com.jytekai.floatair.device.api.FloatairApp;
import com.jytekai.floatair.device.api.FloatairAppCallback;
import com.jytekai.floatair.device.api.FloatairAppHandle;
import com.jytekai.floatair.device.core.runtime.biz.FABizPayload;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

public class DeviceManager {
    private static volatile DeviceManager singleton;
    public static final int LOCAL_ERR_DEVICE_SCREEN_OFF = -10001;
    private Context mContext;

    private static final String MMKV_KEY_BOUNDED_DEVICE = "boundedDevice";
    private static final String MMKV_KEY_BOUNDED_DEVICE_INFO = "boundedDeviceInfo";
    private static final String MMKV_KEY_BOUNDED_DEVICE_MODEL = "boundedDeviceModel";
    private static final String MMKV_KEY_USER_AUTO_CONNECT_ENABLED = "userAutoConnectEnabled";
    private static final String MMKV_KEY_BOUND_CASE_NAME = "boundCaseName";
    private static final String MMKV_KEY_BOUND_CASE_ADDRESS = "boundCaseAddress";

    private int mCurVenusDeviceConnectState = CONNECT_ERROR;
    private int mCurSysState = -1;
    private int mCurChargeState = 0;
    private int mCurBattery = -1;
    private Integer mCurBrightness = null;
    private volatile int mCurRemoteViewId = VNConstant.View.UNKNOWN;

    private volatile VNSystemConfig cachedSystemConfig;
    // 是否正在向设备请求 SystemConfig（用于避免并发请求）
    private boolean systemConfigRequestInFlight = false;
    // 请求进行中又触发了刷新：标记为待刷新，等当前请求结束后再补拉一次
    private boolean systemConfigRefreshPending = false;

    // 用户在设置页配置的全局自动连接开关。
    private boolean userAutoConnectEnabled = true;
    // 仅运行期生效：给 OTA 等流程临时压住自动重连。
    private boolean temporaryReconnectSuppressed = false;
    // 自动重连周期中的前台展示态，覆盖重试等待窗口。
    private boolean autoReconnectInProgress = false;
    // 手动模式下，首页主动发起的一次连接尝试。
    private boolean manualConnectInProgress = false;
    // 手动连接已超时，用于把 UI 拉回初始未连接态。
    private boolean manualConnectTimedOut = false;
    private H3DeviceManagerImpl h3DeviceManagerImpl;
    private H6DeviceManagerImpl h6DeviceManagerImpl;
    private IDeviceManagerImpl activeDeviceManagerImpl;
    /** 存活的导航页弱引用，用于眼镜切回首页时直接关闭它，避免依赖广播送达。 */
    private WeakReference<NaviActivity> mNaviActivityRef = new WeakReference<>(null);
    private final IDeviceManagerImpl.Callback deviceManagerImplCallback = new IDeviceManagerImpl.Callback() {
        @Override
        public void onReady() {
            acquireKeepAliveWakeLock();
            handleActiveImplReady();
        }

        @Override
        public void onDisconnected(int state) {
            handleDisconnectedState(state);
        }

        @Override
        public void onSysStateChanged(int sysState) {
            mCurSysState = sysState;
            handler.sendEmptyMessage(MSG_NOTIFY_SYS_STATE_CHANGED);
        }

        @Override
        public void onChargeStateChanged(int chargeState) {
            mCurChargeState = chargeState;
            handler.sendEmptyMessage(MSG_NOTIFY_CHARGE_STATE_CHANGED);
        }

        @Override
        public void onBatteryChanged(int battery) {
            mCurBattery = clampBatteryLevel(battery);
            handler.sendEmptyMessage(MSG_NOTIFY_BATTERY_STATE_CHANGED);
        }

        @Override
        public void onBrightnessChanged(int brightness) {
            mCurBrightness = brightness;
            handler.sendEmptyMessage(MSG_NOTIFY_BRIGHTNESS_CHANGED);
        }

        @Override
        public void onViewChanged(int venusView) {
            dispatchViewChanged(venusView);
        }

        @Override
        public void onTouchEvent(int event) {
            dispatchTouchEvent(event);
        }

        @Override
        public void onResourceErr() {
            dispatchResourceErr();
        }

        @Override
        public void onTTMReceived(byte[] data) {
            dispatchTTMReceived(data);
        }

        @Override
        public void onAssistantOpen() {
            dispatchAssistantOpen();
        }

        @Override
        public void onAssistantClose() {
            dispatchAssistantClose();
        }

        @Override
        public void onKeywordSpotting() {
            dispatchKeywordSpotting();
        }

        @Override
        public void onSttRequest() {
            dispatchSttRequest();
        }

        @Override
        public void onAttachmentStateChanged(int attachmentSide, int attachmentType) {
            dispatchAttachmentStateChanged(attachmentSide, attachmentType);
        }
    };

    private PowerManager.WakeLock keepAliveWakeLock;

    private static final int MSG_NOTIFY_SYS_STATE_CHANGED = 1;
    private static final int MSG_NOTIFY_CHARGE_STATE_CHANGED = 2;
    private static final int MSG_NOTIFY_BATTERY_STATE_CHANGED = 3;
    private static final int MSG_NOTIFY_SERVICE_STATE_CHANGED = 4;
    private static final int MSG_NOTIFY_BRIGHTNESS_CHANGED = 5;
    private static final int MSG_CONNECT = 100;
    private static final int MSG_FETCH_SYSTEM_STATUS = 101;
    private static final int MSG_FETCH_DEVICE_INFO = 102;
    private static final int MSG_FETCH_SYSTEM_CONFIG = 103;
    private static final int MSG_MANUAL_CONNECT_TIMEOUT = 104;
    private static final long MANUAL_CONNECT_TIMEOUT_MS = 15_000L;

    private Handler handler = new Handler(Looper.getMainLooper()) {
        @Override
        public void handleMessage(@NonNull Message msg) {
            super.handleMessage(msg);
            switch (msg.what) {
                case MSG_NOTIFY_SYS_STATE_CHANGED:
                    for (DeviceStatusListener listener : deviceStatusListeners) {
                        listener.onSysStateChanged(mCurSysState);
                    }
                    break;
                case MSG_NOTIFY_CHARGE_STATE_CHANGED:
                    for (DeviceStatusListener listener : deviceStatusListeners) {
                        listener.onChargeStateChanged(mCurChargeState);
                    }
                    break;
                case MSG_NOTIFY_BATTERY_STATE_CHANGED:
                    for (DeviceStatusListener listener : deviceStatusListeners) {
                        listener.onBatteryChanged(mCurBattery);
                    }
                    break;
                case MSG_NOTIFY_BRIGHTNESS_CHANGED:
                    if (mCurBrightness != null) {
                        for (DeviceStatusListener listener : deviceStatusListeners) {
                            listener.onBrightnessChanged(mCurBrightness);
                        }
                    }
                    break;
                case MSG_NOTIFY_SERVICE_STATE_CHANGED:
                    for (DeviceServiceListener listener : deviceServiceListeners) {
                        listener.onStateChanged(mCurVenusDeviceConnectState);
                    }
                    break;
                case MSG_CONNECT:
                    connect();
                    break;
                case MSG_FETCH_SYSTEM_STATUS:
                    fetchSystemStatus();
                    break;
                case MSG_FETCH_DEVICE_INFO:
                    fetchDeviceInfoIfNull();
                    break;
                case MSG_FETCH_SYSTEM_CONFIG:
                    fetchSystemConfig();
                    break;
                case MSG_MANUAL_CONNECT_TIMEOUT:
                    handleManualConnectTimeout();
                    break;
                default:
            }
        }
    };

    private DeviceManager(Context context) {
        mContext = context.getApplicationContext();
        userAutoConnectEnabled = (boolean) MmkvUtil.getInstance().decode(MMKV_KEY_USER_AUTO_CONNECT_ENABLED, true);
        registerActivityLifecycleCallbacks();
        initDevice();
        initKeepAliveWakeLock();
        if (isBound()) {
            getActiveDeviceManagerImpl().activate();
        }
        addDeviceAssistantListener(defaultDeviceAssistantListener);
    }

    /** 记录存活的导航页，供远程回首页时直接关闭；Activity 销毁时自动清理弱引用。 */
    private void registerActivityLifecycleCallbacks() {
        if (!(mContext instanceof android.app.Application)) {
            return;
        }
        ((android.app.Application) mContext).registerActivityLifecycleCallbacks(
                new android.app.Application.ActivityLifecycleCallbacks() {
                    @Override
                    public void onActivityCreated(@NonNull Activity activity, @Nullable Bundle savedInstanceState) {
                    }

                    @Override
                    public void onActivityStarted(@NonNull Activity activity) {
                    }

                    @Override
                    public void onActivityResumed(@NonNull Activity activity) {
                        if (activity instanceof NaviActivity) {
                            mNaviActivityRef = new WeakReference<>((NaviActivity) activity);
                        }
                    }

                    @Override
                    public void onActivityPaused(@NonNull Activity activity) {
                    }

                    @Override
                    public void onActivityStopped(@NonNull Activity activity) {
                    }

                    @Override
                    public void onActivitySaveInstanceState(@NonNull Activity activity, @NonNull Bundle outState) {
                    }

                    @Override
                    public void onActivityDestroyed(@NonNull Activity activity) {
                        NaviActivity naviActivity = mNaviActivityRef.get();
                        if (naviActivity != null && naviActivity == activity) {
                            mNaviActivityRef.clear();
                        }
                    }
                });
    }

    private void initKeepAliveWakeLock() {
        try {
            PowerManager pm = (PowerManager) mContext.getSystemService(Context.POWER_SERVICE);
            if (pm == null) {
                return;
            }
            keepAliveWakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "Glasses:VNKeepAlive");
            keepAliveWakeLock.setReferenceCounted(false);
        } catch (Exception e) {
            LogUtil.w("initKeepAliveWakeLock failed: " + String.valueOf(e));
        }
    }

    private void acquireKeepAliveWakeLock() {
        try {
            if (keepAliveWakeLock != null && !keepAliveWakeLock.isHeld()) {
                keepAliveWakeLock.acquire();
            }
        } catch (Exception e) {
            LogUtil.w("acquireKeepAliveWakeLock failed: " + String.valueOf(e));
        }
    }

    private void releaseKeepAliveWakeLock() {
        try {
            if (keepAliveWakeLock != null && keepAliveWakeLock.isHeld()) {
                keepAliveWakeLock.release();
            }
        } catch (Exception e) {
            LogUtil.w("releaseKeepAliveWakeLock failed: " + String.valueOf(e));
        }
    }

    public static DeviceManager getInstance() {
        if (singleton == null) {
            throw new IllegalStateException("DeviceManager is not initialized. Call init() before getInstance().");
        }
        return singleton;
    }

    public static boolean isInitialized() {
        return singleton != null;
    }

    @Nullable
    public static DeviceManager peekInstance() {
        return singleton;
    }

    /**
     * 初始化方法，应该在Application中调用
     *
     * @param context
     */
    public static void init(Context context) {
        if (singleton == null) {
            synchronized (DeviceManager.class) {
                if (singleton == null) {
                    singleton = new DeviceManager(context);
                }
            }
        }
    }

    private boolean isInitAlready = false;

    public void initDevice() {
        if (!isBound()) {
            return;
        }

        if (!isPermissionGranted()) {
            return;
        }

        if (isInitAlready) {
            return;
        }

        if (shouldAutoConnect()) {
            scheduleReconnect(0);
        }
        isInitAlready = true;
    }

    private boolean isPermissionGranted() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            return ActivityCompat.checkSelfPermission(mContext, Manifest.permission.BLUETOOTH_SCAN) == PackageManager.PERMISSION_GRANTED &&
                    ActivityCompat.checkSelfPermission(mContext, Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED;
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            return ActivityCompat.checkSelfPermission(mContext, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED;
        } else {
            return true;
        }
    }

    public boolean isBound() {
        return MmkvUtil.getInstance().have(MMKV_KEY_BOUNDED_DEVICE);
    }

    public void setBoundDevice(BluetoothDevice device, int model) {
        boolean keepCurrentConnection = activeDeviceManagerImpl != null
                && activeDeviceManagerImpl.isLinkHandshakeReady();
        MmkvUtil.getInstance().encodeParcelable(MMKV_KEY_BOUNDED_DEVICE, device);
        MmkvUtil.getInstance().encode(MMKV_KEY_BOUNDED_DEVICE_MODEL, model);
        temporaryReconnectSuppressed = false;
        if (keepCurrentConnection) {
            handler.removeMessages(MSG_CONNECT);
            mCurVenusDeviceConnectState = CONNECT_SUCCESS;
            handler.sendEmptyMessage(MSG_FETCH_DEVICE_INFO);
            return;
        }
        activeDeviceManagerImpl = null;
        initDevice();
        handler.sendEmptyMessage(MSG_FETCH_DEVICE_INFO);
    }

    public BluetoothDevice getBoundDevice() {
        return (BluetoothDevice) MmkvUtil.getInstance().decodeParcelable(MMKV_KEY_BOUNDED_DEVICE, BluetoothDevice.class);
    }

    public int getBoundDeviceModel() {
        return (int) MmkvUtil.getInstance().decode(MMKV_KEY_BOUNDED_DEVICE_MODEL, Constants.DEVICE_MODEL_UNKNOWN);
    }

    public void removeBoundDevice() {
        handler.removeMessages(MSG_CONNECT);
        handler.removeMessages(MSG_MANUAL_CONNECT_TIMEOUT);
        MmkvUtil.getInstance().removeKey(MMKV_KEY_BOUNDED_DEVICE);
        MmkvUtil.getInstance().removeKey(MMKV_KEY_BOUNDED_DEVICE_MODEL);
        removeDeviceInfo();
        activeDeviceManagerImpl = null;
        isInitAlready = false;
        temporaryReconnectSuppressed = false;
        updateAutoReconnectInProgress(false, true);
        updateManualConnectInProgress(false, false, false);
        mCurRemoteViewId = VNConstant.View.UNKNOWN;
        releaseKeepAliveWakeLock();
    }

    public boolean isCaseBound() {
        return MmkvUtil.getInstance().have(MMKV_KEY_BOUND_CASE_ADDRESS);
    }

    public void setBoundCase(String name, String address) {
        if (name == null) {
            name = "";
        }
        if (address == null) {
            address = "";
        }
        MmkvUtil.getInstance().encode(MMKV_KEY_BOUND_CASE_NAME, name);
        MmkvUtil.getInstance().encode(MMKV_KEY_BOUND_CASE_ADDRESS, address);
    }

    public String getBoundCaseName() {
        String name = (String) MmkvUtil.getInstance().decode(MMKV_KEY_BOUND_CASE_NAME, "");
        String address = getBoundCaseAddress();
        if (name == null || name.isEmpty()) {
            return address == null ? "" : address;
        }
        return name;
    }

    public String getBoundCaseAddress() {
        Object raw = MmkvUtil.getInstance().decode(MMKV_KEY_BOUND_CASE_ADDRESS, "");
        String casted;
        try {
            casted = (String) raw;
        } catch (ClassCastException e) {
            casted = null;
        }
        if (casted != null && casted.isEmpty()) {
            casted = null;
        }
        return casted;
    }

    public void removeBoundCase() {
        MmkvUtil.getInstance().removeKey(MMKV_KEY_BOUND_CASE_NAME);
        MmkvUtil.getInstance().removeKey(MMKV_KEY_BOUND_CASE_ADDRESS);
    }

    public boolean isAutoConnect() {
        return shouldAutoConnect();
    }

    public void setAutoConnect(boolean autoConnect) {
        setTemporaryReconnectSuppressed(!autoConnect);
    }

    public boolean isUserAutoConnectEnabled() {
        return userAutoConnectEnabled;
    }

    public void setUserAutoConnectEnabled(boolean enabled) {
        userAutoConnectEnabled = enabled;
        MmkvUtil.getInstance().encode(MMKV_KEY_USER_AUTO_CONNECT_ENABLED, enabled);
        if (!enabled) {
            handler.removeMessages(MSG_CONNECT);
            updateAutoReconnectInProgress(false, true);
            return;
        }
        if (temporaryReconnectSuppressed || !isBound() || isDeviceConnected()) {
            return;
        }
        connectBoundDevice();
    }

    public void setTemporaryReconnectSuppressed(boolean suppressed) {
        temporaryReconnectSuppressed = suppressed;
        if (suppressed) {
            handler.removeMessages(MSG_CONNECT);
            updateAutoReconnectInProgress(false, true);
            return;
        }
        if (shouldAutoConnect() && isBound() && !isDeviceConnected()) {
            scheduleReconnect(0);
        }
    }

    public boolean isAutoReconnectInProgress() {
        return autoReconnectInProgress;
    }

    public boolean isManualConnectInProgress() {
        return manualConnectInProgress;
    }

    public boolean isConnectionAttemptInProgress() {
        return autoReconnectInProgress || manualConnectInProgress;
    }

    // 自动连接链路使用：按当前全局配置决定是否发起连接。
    public void connectBoundDevice() {
        if (!isBound()) {
            LogUtil.i("connectBoundDevice ignored: no bound device");
            return;
        }
        if (!isPermissionGranted()) {
            LogUtil.i("connectBoundDevice ignored: permission not granted");
            updateAutoReconnectInProgress(false, true);
            return;
        }
        if (shouldAutoConnect()) {
            updateAutoReconnectInProgress(true, true);
        }
        handler.removeMessages(MSG_CONNECT);
        BluetoothDevice device = getBoundDevice();
        connect(device, getBoundDeviceModel());
    }

    // 手动连接链路使用：带前台“搜索连接中”态和超时回退。
    public void connectBoundDeviceManually() {
        if (!isBound()) {
            LogUtil.i("connectBoundDeviceManually ignored: no bound device");
            return;
        }
        if (!isPermissionGranted()) {
            LogUtil.i("connectBoundDeviceManually ignored: permission not granted");
            updateManualConnectInProgress(false, false, true);
            return;
        }
        updateManualConnectInProgress(true, false, true);
        manualConnectTimedOut = false;
        handler.removeMessages(MSG_CONNECT);
        handler.removeMessages(MSG_MANUAL_CONNECT_TIMEOUT);
        handler.sendEmptyMessageDelayed(MSG_MANUAL_CONNECT_TIMEOUT, MANUAL_CONNECT_TIMEOUT_MS);
        BluetoothDevice device = getBoundDevice();
        connect(device, getBoundDeviceModel());
    }

    // 统一主动断开入口：会同时清理自动/手动连接中的 UI 状态。
    public void disconnectCurrentDevice() {
        handler.removeMessages(MSG_CONNECT);
        handler.removeMessages(MSG_MANUAL_CONNECT_TIMEOUT);
        updateAutoReconnectInProgress(false, true);
        updateManualConnectInProgress(false, false, false);
        manualConnectTimedOut = false;
        if (activeDeviceManagerImpl != null) {
            activeDeviceManagerImpl.disconnect();
            return;
        }
        if (!isBound()) {
            return;
        }
        IDeviceManagerImpl impl = ensureDeviceManagerImplByModel(getBoundDeviceModel());
        activeDeviceManagerImpl = impl;
        impl.disconnect();
    }

    private void connect() {
        LogUtil.mark();
        if (!shouldAutoConnect()) {
            LogUtil.i("Skip by shouldAutoConnect == false");
            return;
        }
        if (!isBound()) {
            LogUtil.i("Skip by isBound == false");
            return;
        }
        BluetoothDevice device = getBoundDevice();
        connect(device, getBoundDeviceModel());
    }

    private boolean shouldAutoConnect() {
        return userAutoConnectEnabled && !temporaryReconnectSuppressed;
    }

    // 安排下一轮自动重连，同时保持首页“搜索连接中”展示。
    private void scheduleReconnect(long delayMs) {
        handler.removeMessages(MSG_CONNECT);
        updateAutoReconnectInProgress(true, true);
        if (delayMs <= 0) {
            handler.sendEmptyMessage(MSG_CONNECT);
        } else {
            handler.sendEmptyMessageDelayed(MSG_CONNECT, delayMs);
        }
    }

    private void updateAutoReconnectInProgress(boolean inProgress, boolean notify) {
        boolean changed = autoReconnectInProgress != inProgress;
        autoReconnectInProgress = inProgress;
        if (notify && changed) {
            notifyServiceStateChanged();
        }
    }

    private void updateManualConnectInProgress(boolean inProgress, boolean timedOut, boolean notify) {
        boolean changed = manualConnectInProgress != inProgress || manualConnectTimedOut != timedOut;
        manualConnectInProgress = inProgress;
        manualConnectTimedOut = timedOut;
        if (!inProgress) {
            handler.removeMessages(MSG_MANUAL_CONNECT_TIMEOUT);
        }
        if (notify && changed) {
            notifyServiceStateChanged();
        }
    }

    private void notifyServiceStateChanged() {
        handler.sendEmptyMessage(MSG_NOTIFY_SERVICE_STATE_CHANGED);
    }

    // 手动连接超时后主动收口，避免首页一直卡在“搜索连接中”。
    private void handleManualConnectTimeout() {
        if (!manualConnectInProgress || isDeviceConnected()) {
            return;
        }
        updateManualConnectInProgress(false, true, true);
        if (activeDeviceManagerImpl != null) {
            activeDeviceManagerImpl.disconnect();
        }
    }

    private void resetStatus() {
        mCurVenusDeviceConnectState = CONNECT_ERROR;
        mCurSysState = 0;
        mCurChargeState = 0;
        mCurBattery = -1;
    }

    public int getSysState() {
        return mCurSysState;
    }

    public int getChargeState() {
        return mCurChargeState;
    }

    public int getBattery() {
        return mCurBattery;
    }

    /** 防止固件上报电量超过100导致界面显示超出100%的情况 */
    private static int clampBatteryLevel(int battery) {
        return battery < 0 ? battery : Math.min(battery, 100);
    }

    public VNSystemConfig getCachedSystemConfig() {
        return cachedSystemConfig;
    }

    public void requestSystemConfigRefresh() {
        handler.sendEmptyMessage(MSG_FETCH_SYSTEM_CONFIG);
    }

    public void requestSystemStatus(VNCommonCallBack<VNSystemStatus> callback) {
        getActiveDeviceManagerImpl().requestSystemStatus(callback);
    }

    public void requestSystemConfig(VNCommonCallBack<VNSystemConfig> callback) {
        getActiveDeviceManagerImpl().requestSystemConfig(callback);
    }

    public void requestDeviceInfo(VNCommonCallBack<VNDeviceInfo> callback) {
        getActiveDeviceManagerImpl().requestDeviceInfo(callback);
    }

    public void requestCurrentView(VNCommonCallBack<Integer> callback) {
        getActiveDeviceManagerImpl().requestCurrentView(callback);
    }

    public void requestSetView(int viewId, VNCommonCallBack<Void> callback) {
        getActiveDeviceManagerImpl().requestSetView(viewId, new VNCommonCallBack<Void>() {
            @Override
            public void onDelivered() {
                if (callback != null) {
                    callback.onDelivered();
                }
            }

            @Override
            public void onSuccess(Void unused) {
                mCurRemoteViewId = viewId;
                dispatchRemoteViewIdUpdated(viewId);
                if (callback != null) {
                    callback.onSuccess(unused);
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

    public void requestClearView(int viewId, VNCommonCallBack<Void> callback) {
        if (interceptForH6ScreenOff("requestClearView", callback)) {
            return;
        }
        getActiveDeviceManagerImpl().requestClearView(viewId, callback);
    }

    public void requestFileList(VNCommonCallBack<List<VNFile>> callback) {
        getActiveDeviceManagerImpl().requestFileList(callback);
    }

    public void requestFileList(int fileType, VNCommonCallBack<List<VNFile>> callback) {
        getActiveDeviceManagerImpl().requestFileList(fileType, callback);
    }

    public void requestFileList(String dir, VNCommonCallBack<List<VNFile>> callback) {
        getActiveDeviceManagerImpl().requestFileList(dir, callback);
    }

    public void requestRomUsage(VNCommonCallBack<VNRomUsage> callback) {
        getActiveDeviceManagerImpl().getRomUsage(callback);
    }

    public void requestWriteFile(VNFile vnFile, VNCommonCallBack<Void> callback) {
        if (interceptForH6ScreenOff("requestWriteFile", callback)) {
            return;
        }
        getActiveDeviceManagerImpl().writeFile(vnFile, callback);
    }

    public void requestWriteFileByBinary(VNFile vnFile, VNCommonCallBack<Void> callback) {
        if (interceptForH6ScreenOff("requestWriteFileByBinary", callback)) {
            return;
        }
        getActiveDeviceManagerImpl().writeFileByBinary(vnFile, callback);
    }

    public void requestIsFileExist(File file, int vnFileType, VNCommonCallBack<Void> callback) {
        getActiveDeviceManagerImpl().isFileExist(file, vnFileType, callback);
    }

    public void requestIsFileExist(File file, String dir, VNCommonCallBack<Void> callback) {
        getActiveDeviceManagerImpl().isFileExist(file, dir, callback);
    }

    public void requestRemoveFile(VNFile vnFile, VNCommonCallBack<Void> callback) {
        if (interceptForH6ScreenOff("requestRemoveFile", callback)) {
            return;
        }
        getActiveDeviceManagerImpl().removeFile(vnFile, callback);
    }

    public void requestClearFolder(int vnFileType, VNCommonCallBack<Void> callback) {
        if (interceptForH6ScreenOff("requestClearFolderByType", callback)) {
            return;
        }
        getActiveDeviceManagerImpl().clearFolder(vnFileType, callback);
    }

    public void requestClearFolder(String dir, VNCommonCallBack<Void> callback) {
        if (interceptForH6ScreenOff("requestClearFolderByDir", callback)) {
            return;
        }
        getActiveDeviceManagerImpl().clearFolder(dir, callback);
    }

    public void requestAddNotification(VNNotificationInfo notificationInfo, VNCommonCallBack<Void> callback) {
        if (interceptForH6ScreenOff("requestAddNotification", callback)) {
            return;
        }
        getActiveDeviceManagerImpl().addNotification(notificationInfo, callback);
    }

    public void requestUpdateNotification(VNNotificationInfo notificationInfo, VNCommonCallBack<Void> callback) {
        if (interceptForH6ScreenOff("requestUpdateNotification", callback)) {
            return;
        }
        getActiveDeviceManagerImpl().updateNotification(notificationInfo, callback);
    }

    public void requestRemoveNotification(VNNotificationInfo notificationInfo, VNCommonCallBack<Void> callback) {
        if (interceptForH6ScreenOff("requestRemoveNotification", callback)) {
            return;
        }
        getActiveDeviceManagerImpl().removeNotification(notificationInfo, callback);
    }

    public void requestSetBrightness(int brightness, VNCommonCallBack<Void> callback) {
        if (interceptForH6ScreenOff("requestSetBrightness", callback)) {
            return;
        }
        getActiveDeviceManagerImpl().setBrightness(brightness, callback);
    }

    public void requestGetBrightness(VNCommonCallBack<Integer> callback) {
        getActiveDeviceManagerImpl().getBrightness(callback);
    }

    public void requestSetLanguage(String language, VNCommonCallBack<Void> callback) {
        if (interceptForH6ScreenOff("requestSetLanguage", callback)) {
            return;
        }
        getActiveDeviceManagerImpl().setLanguage(language, callback);
    }

    public void requestSetDisplayConfig(DisplayConfig displayConfig, VNCommonCallBack<Void> callback) {
        if (interceptForH6ScreenOff("requestSetDisplayConfig", callback)) {
            return;
        }
        getActiveDeviceManagerImpl().setDisplayConfig(displayConfig, callback);
    }

    public void requestSetDisplayDistance(int distance, VNCommonCallBack<Void> callback) {
        if (interceptForH6ScreenOff("requestSetDisplayDistance", callback)) {
            return;
        }
        getActiveDeviceManagerImpl().setDisplayDistance(distance, callback);
    }

    public void requestSetDisplayDistanceLevel(int level, VNCommonCallBack<Void> callback) {
        if (interceptForH6ScreenOff("requestSetDisplayDistanceLevel", callback)) {
            return;
        }
        getActiveDeviceManagerImpl().setDisplayDistanceLevel(level, callback);
    }

    public void requestSetDisplayPopupDepth(int depth, VNCommonCallBack<Void> callback) {
        if (interceptForH6ScreenOff("requestSetDisplayPopupDepth", callback)) {
            return;
        }
        getActiveDeviceManagerImpl().setDisplayPopupDepth(depth, callback);
    }

    public void requestSetDisplayPosition(int position, VNCommonCallBack<Void> callback) {
        if (interceptForH6ScreenOff("requestSetDisplayPosition", callback)) {
            return;
        }
        getActiveDeviceManagerImpl().setDisplayPosition(position, callback);
    }

    public void requestGetDisplayPosition(VNCommonCallBack<Integer> callback) {
        getActiveDeviceManagerImpl().getDisplayPosition(callback);
    }

    public void requestSetHeadGestureConfig(HeadGestureConfig config, VNCommonCallBack<Void> callback) {
        if (interceptForH6ScreenOff("requestSetHeadGestureConfig", callback)) {
            return;
        }
        getActiveDeviceManagerImpl().setHeadGestureConfig(config, callback);
    }

    public void requestSetKeywordSpottingEnabled(int enabled, VNCommonCallBack<Void> callback) {
        if (interceptForH6ScreenOff("requestSetKeywordSpottingEnabled", callback)) {
            return;
        }
        getActiveDeviceManagerImpl().setKeywordSpottingEnabled(enabled, callback);
    }

    public void requestSetUploadProgressVisible(int visible, VNCommonCallBack<Void> callback) {
        if (interceptForH6ScreenOff("requestSetUploadProgressVisible", callback)) {
            return;
        }
        getActiveDeviceManagerImpl().setUploadProgressVisible(visible, callback);
    }

    public void requestShowProgress(int opa, @Nullable String text, VNCommonCallBack<Void> callback) {
        if (interceptForH6ScreenOff("requestShowProgress", callback)) {
            return;
        }
        getActiveDeviceManagerImpl().showProgress(opa, text, callback);
    }

    public void requestDismissProgress(VNCommonCallBack<Void> callback) {
        if (interceptForH6ScreenOff("requestDismissProgress", callback)) {
            return;
        }
        getActiveDeviceManagerImpl().dismissProgress(callback);
    }

    public void requestShowToast(@NonNull String text,
                                 @Nullable Integer position,
                                 @Nullable Integer duration,
                                 VNCommonCallBack<Void> callback) {
        if (interceptForH6ScreenOff("requestShowToast", callback)) {
            return;
        }
        getActiveDeviceManagerImpl().showToast(text, position, duration, callback);
    }

    public void requestSetSysState(int sysState, VNCommonCallBack<Void> callback) {
        getActiveDeviceManagerImpl().setSysState(sysState, callback);
    }

    public void requestOpenAssistant(VNCommonCallBack<Void> callback) {
        if (interceptForH6ScreenOff("requestOpenAssistant", callback)) {
            return;
        }
        getActiveDeviceManagerImpl().openAssistant(callback);
    }

    public void requestCloseAssistant(VNCommonCallBack<Void> callback) {
        if (interceptForH6ScreenOff("requestCloseAssistant", callback)) {
            return;
        }
        getActiveDeviceManagerImpl().closeAssistant(callback);
    }

    public void requestUpdateAssistantSttInfo(VNSttInfo sttInfo, VNCommonCallBack<Void> callback) {
        if (interceptForH6ScreenOff("requestUpdateAssistantSttInfo", callback)) {
            return;
        }
        getActiveDeviceManagerImpl().updateAssistantSttInfo(sttInfo, callback);
    }

    public void requestSetScreenOnScope(int scope, VNCommonCallBack<Void> callback) {
        getActiveDeviceManagerImpl().setScreenOnScope(scope, callback);
    }

    public void requestSendKeepAlive() {
        if (interceptForH6ScreenOff("requestSendKeepAlive")) {
            return;
        }
        getActiveDeviceManagerImpl().sendKeepAlive();
    }

    public void requestSendTouchEvent(int event) {
        if (interceptForH6ScreenOff("requestSendTouchEvent")) {
            return;
        }
        getActiveDeviceManagerImpl().sendTouchEvent(event);
    }

    public void requestSetAutoBrightnessEnabled(int enabled, VNCommonCallBack<Void> callback) {
        if (interceptForH6ScreenOff("requestSetAutoBrightnessEnabled", callback)) {
            return;
        }
        getActiveDeviceManagerImpl().setAutoBrightnessEnabled(enabled, callback);
    }

    public void requestSetInactivityTimeout(int timeout, VNCommonCallBack<Void> callback) {
        if (interceptForH6ScreenOff("requestSetInactivityTimeout", callback)) {
            return;
        }
        getActiveDeviceManagerImpl().setInactivityTimeout(timeout, callback);
    }

    public void requestSetPoweroffTimeout(int timeout, VNCommonCallBack<Void> callback) {
        if (interceptForH6ScreenOff("requestSetPoweroffTimeout", callback)) {
            return;
        }
        getActiveDeviceManagerImpl().setPoweroffTimeout(timeout, callback);
    }

    public void requestSetWearDetectionEnabled(int enabled, VNCommonCallBack<Void> callback) {
        if (interceptForH6ScreenOff("requestSetWearDetectionEnabled", callback)) {
            return;
        }
        getActiveDeviceManagerImpl().setWearDetectionEnabled(enabled, callback);
    }

    public void requestSetTouchpadEnabled(int enabled, VNCommonCallBack<Void> callback) {
        if (interceptForH6ScreenOff("requestSetTouchpadEnabled", callback)) {
            return;
        }
        getActiveDeviceManagerImpl().setTouchpadEnabled(enabled, callback);
    }

    public void requestSetIdleDetectionEnabled(int enabled, VNCommonCallBack<Void> callback) {
        if (interceptForH6ScreenOff("requestSetIdleDetectionEnabled", callback)) {
            return;
        }
        getActiveDeviceManagerImpl().setIdleDetectionEnabled(enabled, callback);
    }

    public void requestSetNotificationEnabled(int enabled, VNCommonCallBack<Void> callback) {
        if (interceptForH6ScreenOff("requestSetNotificationEnabled", callback)) {
            return;
        }
        getActiveDeviceManagerImpl().setNotificationEnabled(enabled, callback);
    }

    public void requestGetImuDoubleTapEnabled(VNCommonCallBack<Integer> callback) {
        getActiveDeviceManagerImpl().getImuDoubleTapEnabled(callback);
    }

    public void requestSetImuDoubleTapEnabled(int enabled, VNCommonCallBack<Void> callback) {
        if (interceptForH6ScreenOff("requestSetImuDoubleTapEnabled", callback)) {
            return;
        }
        getActiveDeviceManagerImpl().setImuDoubleTapEnabled(enabled, callback);
    }

    public void requestGetHomeMenuConfig(VNCommonCallBack<VNHomeMenuConfig> callback) {
        getActiveDeviceManagerImpl().getHomeMenuConfig(callback);
    }

    public void requestSetHomeMenuConfig(VNHomeMenuConfig config, VNCommonCallBack<Void> callback) {
        if (interceptForH6ScreenOff("requestSetHomeMenuConfig", callback)) {
            return;
        }
        getActiveDeviceManagerImpl().setHomeMenuConfig(config, callback);
    }

    public void requestReboot(VNCommonCallBack<Void> callback) {
        if (interceptForH6ScreenOff("requestReboot", callback)) {
            return;
        }
        getActiveDeviceManagerImpl().reboot(callback);
    }

    public void requestRecovery(VNCommonCallBack<Void> callback) {
        if (interceptForH6ScreenOff("requestRecovery", callback)) {
            return;
        }
        getActiveDeviceManagerImpl().recovery(callback);
    }

    public void requestFactoryReset(VNCommonCallBack<Void> callback) {
        if (interceptForH6ScreenOff("requestFactoryReset", callback)) {
            return;
        }
        getActiveDeviceManagerImpl().factoryReset(callback);
    }

    public void requestUnbind(VNCommonCallBack<Void> callback) {
        if (interceptForH6ScreenOff("requestUnbind", callback)) {
            return;
        }
        getActiveDeviceManagerImpl().unbind(callback);
    }

    public void addH6BizPayloadListener(H6BizPayloadListener listener) {
        getActiveDeviceManagerImpl().addH6BizPayloadListener(listener);
    }

    public void removeH6BizPayloadListener(H6BizPayloadListener listener) {
        getActiveDeviceManagerImpl().removeH6BizPayloadListener(listener);
    }

    public void sendH6BizRequest(int appId, String biz, String cmd, Object data, VNCommonCallBack<FABizPayload> callback) {
        if (interceptForH6ScreenOff("sendH6BizRequest", callback)) {
            return;
        }
        getActiveDeviceManagerImpl().sendH6BizRequest(appId, biz, cmd, data, callback);
    }

    public FloatairAppHandle registerH6App(FloatairApp app, FloatairAppCallback callback) {
        return getActiveDeviceManagerImpl().registerH6App(app, callback);
    }

    /**
     * 每当设备连接成功，都重新获取一次系统状态，直至获取成功。
     * 后续的系统状态通过眼镜上报获取。
     */
    private void fetchSystemStatus() {
        VNCommonCallBack<VNSystemStatus> callback = new VNCommonCallBack<VNSystemStatus>() {
            @Override
            public void onDelivered() {
                LogUtil.i("getSystemStatus onDelivered");
            }

            @Override
            public void onSuccess(VNSystemStatus systemStatus) {
                LogUtil.i("getSystemStatus onSuccess");
                mCurSysState = systemStatus.getSysState();
                handler.sendEmptyMessage(MSG_NOTIFY_SYS_STATE_CHANGED);
                if (null != systemStatus.getChargeState()) {
                    mCurChargeState = systemStatus.getChargeState();
                    handler.sendEmptyMessage(MSG_NOTIFY_CHARGE_STATE_CHANGED);
                }
                mCurBattery = clampBatteryLevel(systemStatus.getBattery());
                handler.sendEmptyMessage(MSG_NOTIFY_BATTERY_STATE_CHANGED);
            }

            @Override
            public void onError(int code, String msg) {
                LogUtil.i("getSystemStatus onError code=" + code + ", msg=" + msg);
                handler.sendEmptyMessageDelayed(MSG_FETCH_SYSTEM_STATUS, 2000);
            }
        };
        requestSystemStatus(callback);
    }

    private void fetchSystemConfig() {
        if (!isDeviceConnected()) {
            return;
        }
        if (systemConfigRequestInFlight) {
            systemConfigRefreshPending = true;
            return;
        }
        systemConfigRequestInFlight = true;
        VNCommonCallBack<VNSystemConfig> callback = new VNCommonCallBack<VNSystemConfig>() {
            @Override
            public void onDelivered() {
            }

            @Override
            public void onSuccess(VNSystemConfig systemConfig) {
                systemConfigRequestInFlight = false;
                cachedSystemConfig = systemConfig;
                if (systemConfigRefreshPending) {
                    systemConfigRefreshPending = false;
                    handler.sendEmptyMessage(MSG_FETCH_SYSTEM_CONFIG);
                }
            }

            @Override
            public void onError(int code, String msg) {
                systemConfigRequestInFlight = false;
                systemConfigRefreshPending = false;
            }
        };
        requestSystemConfig(callback);
    }

    public VNDeviceInfo getDeviceInfo() {
        try {
            return (VNDeviceInfo) MmkvUtil.getInstance().decodeParcelable(MMKV_KEY_BOUNDED_DEVICE_INFO, VNDeviceInfo.class);
        } catch (RuntimeException e) {
            LogUtil.w("getDeviceInfo decodeParcelable failed, clear cache. err=" + String.valueOf(e));
            removeDeviceInfo();
            return null;
        }
    }

    public void removeDeviceInfo() {
        MmkvUtil.getInstance().removeKey(MMKV_KEY_BOUNDED_DEVICE_INFO);
    }

    /**
     * 当首次bind，及每次connected时需要调用。
     */
    private void fetchDeviceInfoIfNull() {
        VNCommonCallBack<VNDeviceInfo> callback = new VNCommonCallBack<VNDeviceInfo>() {
            @Override
            public void onDelivered() {
                LogUtil.i("getDeviceInfo onDelivered");
            }

            @Override
            public void onSuccess(VNDeviceInfo deviceInfo) {
                LogUtil.i("getDeviceInfo succeed");
                MmkvUtil.getInstance().encodeParcelable(MMKV_KEY_BOUNDED_DEVICE_INFO, deviceInfo);
            }

            @Override
            public void onError(int code, String msg) {
                LogUtil.i("getDeviceInfo onError code=" + code + ", msg=" + msg);
                handler.sendEmptyMessageDelayed(MSG_FETCH_DEVICE_INFO, 1000);
            }
        };
        requestDeviceInfo(callback);
    }

    /* SERVICE LISTENER START */
    public List<DeviceServiceListener> deviceServiceListeners = new ArrayList<>();

    public void addDeviceServiceListener(DeviceServiceListener listener) {
        synchronized (deviceServiceListeners) {
            if (!deviceServiceListeners.contains(listener)) {
                deviceServiceListeners.add(listener);

                //listener.onStateChanged(mCurVenusDeviceConnectState);
            }
        }
    }

    public void removeDeviceServiceListener(DeviceServiceListener listener) {
        synchronized (deviceServiceListeners) {
            deviceServiceListeners.remove(listener);
        }
    }

    public interface DeviceServiceListener {
        void onStateChanged(int sysState);
    }
    /* SERVICE LISTENER END */

    public boolean isDeviceConnected() {
        return mCurVenusDeviceConnectState == CONNECT_SUCCESS;
    }

    private boolean isH6ScreenOffBlocked() {
        return getBoundDeviceModel() == DEVICE_MODEL_H6
                && isDeviceConnected()
                && mCurSysState == VNConstant.SysState.SCREEN_OFF;
    }

    private boolean interceptForH6ScreenOff(@NonNull String action) {
        return interceptForH6ScreenOff(action, null);
    }

    private <T> boolean interceptForH6ScreenOff(@NonNull String action, @Nullable VNCommonCallBack<T> callback) {
        if (!isH6ScreenOffBlocked()) {
            return false;
        }
        String message = mContext.getString(R.string.tips_device_screen_off_blocked);
        LogUtil.w(action + " ignored (h6 screen off)"
                + " sysState=" + mCurSysState
                + " connected=" + isDeviceConnected());
        ToastUtil.toast(mContext, message);
        if (callback != null) {
            callback.onError(LOCAL_ERR_DEVICE_SCREEN_OFF, message);
        }
        return true;
    }

    public int getDeviceConnectionStage() {
        if (manualConnectTimedOut && !isDeviceConnected()) {
            return DeviceConnectionStage.DISCONNECTED;
        }
        return getActiveDeviceManagerImpl().getConnectionStage();
    }

    public boolean isLinkHandshakeReady() {
        return getActiveDeviceManagerImpl().isLinkHandshakeReady();
    }

    public void connect(@Nullable BluetoothDevice device, int model) {
        if (device == null) {
            LogUtil.w("connect ignored: device == null, model=" + model);
            updateAutoReconnectInProgress(false, true);
            updateManualConnectInProgress(false, false, true);
            return;
        }
        manualConnectTimedOut = false;
        IDeviceManagerImpl impl = ensureDeviceManagerImplByModel(model);
        activeDeviceManagerImpl = impl;
        impl.activate();
        impl.connect(device);
    }

    private void handleActiveImplReady() {
        handler.removeMessages(MSG_CONNECT);
        updateAutoReconnectInProgress(false, false);
        updateManualConnectInProgress(false, false, false);
        handler.removeMessages(MSG_FETCH_SYSTEM_STATUS);
        handler.removeMessages(MSG_FETCH_DEVICE_INFO);
        handler.removeMessages(MSG_FETCH_SYSTEM_CONFIG);
        handler.sendEmptyMessage(MSG_FETCH_SYSTEM_STATUS);
        handler.sendEmptyMessageDelayed(MSG_FETCH_DEVICE_INFO, 500);
        handler.sendEmptyMessageDelayed(MSG_FETCH_SYSTEM_CONFIG, 800);

        if (mCurVenusDeviceConnectState != CONNECT_SUCCESS) {
            mCurVenusDeviceConnectState = CONNECT_SUCCESS;
            notifyServiceStateChanged();
            return;
        }
        notifyServiceStateChanged();
    }

    private void handleDisconnectedState(int state) {
        updateManualConnectInProgress(false, manualConnectTimedOut, false);
        mCurRemoteViewId = VNConstant.View.UNKNOWN;
        if (mCurVenusDeviceConnectState != state) {
            mCurVenusDeviceConnectState = state;
            notifyServiceStateChanged();
        }

        handler.removeMessages(MSG_FETCH_SYSTEM_STATUS);
        handler.removeMessages(MSG_FETCH_DEVICE_INFO);
        handler.removeMessages(MSG_FETCH_SYSTEM_CONFIG);

        releaseKeepAliveWakeLock();
        resetStatus();
        cachedSystemConfig = null;
        systemConfigRequestInFlight = false;
        systemConfigRefreshPending = false;
        if (shouldAutoConnect()) {
            scheduleReconnect(1000 * 5L);
        } else {
            updateAutoReconnectInProgress(false, true);
        }

        // 如果没有绑定设备，代表首次搜索连接。补发连接失败
        if (!isBound()) {
            notifyServiceStateChanged();
        }
    }

    /* STATUS LISTENER START */
    public List<DeviceStatusListener> deviceStatusListeners = new ArrayList<>();

    public void addDeviceStatusListener(DeviceStatusListener listener) {
        synchronized (deviceStatusListeners) {
            if (!deviceStatusListeners.contains(listener)) {
                deviceStatusListeners.add(listener);

                listener.onSysStateChanged(mCurSysState);
                listener.onChargeStateChanged(mCurChargeState);
                listener.onBatteryChanged(mCurBattery);
                if (mCurBrightness != null) {
                    listener.onBrightnessChanged(mCurBrightness);
                }
            }
        }
    }

    public void removeDeviceStatusListener(DeviceStatusListener listener) {
        synchronized (deviceStatusListeners) {
            if (deviceStatusListeners.contains(listener)) {
                deviceStatusListeners.remove(listener);
            }
        }
    }

    public interface DeviceStatusListener {
        void onSysStateChanged(int sysState);

        void onChargeStateChanged(int chargeState);

        void onBatteryChanged(int battery);

        void onViewChanged(int venusView);

        void onResourceErr();

        /**
         * 眼镜亮度变化被动上报（自动亮度触发）。默认空实现以兼容旧实现。
         */
        default void onBrightnessChanged(int brightness) {
        }
    }
    /* STATUS LISTENER END */

    /* REMOTE VIEW ID LISTENER START */
    public List<RemoteViewIdListener> remoteViewIdListeners = new ArrayList<>();

    public void addRemoteViewIdListener(RemoteViewIdListener listener) {
        synchronized (remoteViewIdListeners) {
            if (!remoteViewIdListeners.contains(listener)) {
                remoteViewIdListeners.add(listener);
                listener.onRemoteViewIdUpdated(mCurRemoteViewId);
            }
        }
    }

    public void removeRemoteViewIdListener(RemoteViewIdListener listener) {
        synchronized (remoteViewIdListeners) {
            remoteViewIdListeners.remove(listener);
        }
    }

    public interface RemoteViewIdListener {
        void onRemoteViewIdUpdated(int viewId);
    }
    /* REMOTE VIEW ID LISTENER END */

    public List<DeviceTouchListener> deviceTouchListeners = new ArrayList<>();

    public void addDeviceTouchListener(DeviceTouchListener listener) {
        synchronized (deviceTouchListeners) {
            if (!deviceTouchListeners.contains(listener)) {
                deviceTouchListeners.add(listener);
            }
        }
    }

    public void removeDeviceTouchListener(DeviceTouchListener listener) {
        synchronized (deviceTouchListeners) {
            deviceTouchListeners.remove(listener);
        }
    }

    public interface DeviceTouchListener {
        void onTouchEvent(int event);
    }

    public List<DeviceAssistantListener> deviceAssistantListeners = new ArrayList<>();

    public void addDeviceAssistantListener(DeviceAssistantListener listener) {
        synchronized (deviceAssistantListeners) {
            if (!deviceAssistantListeners.contains(listener)) {
                deviceAssistantListeners.add(listener);
            }
        }
    }

    public void removeDeviceAssistantListener(DeviceAssistantListener listener) {
        synchronized (deviceAssistantListeners) {
            deviceAssistantListeners.remove(listener);
        }
    }

    public interface DeviceAssistantListener {
        void onAssistantOpen();

        void onAssistantClose();

        void onKeywordSpotting();
    }

    public List<DeviceUnsolicitedListener> deviceUnsolicitedListeners = new ArrayList<>();

    public void addDeviceUnsolicitedListener(DeviceUnsolicitedListener listener) {
        synchronized (deviceUnsolicitedListeners) {
            if (!deviceUnsolicitedListeners.contains(listener)) {
                deviceUnsolicitedListeners.add(listener);
            }
        }
    }

    public void removeDeviceUnsolicitedListener(DeviceUnsolicitedListener listener) {
        synchronized (deviceUnsolicitedListeners) {
            deviceUnsolicitedListeners.remove(listener);
        }
    }

    public interface DeviceUnsolicitedListener {
        void onSttRequest();
    }

    private void dispatchViewChanged(int venusView) {
        mCurRemoteViewId = venusView;
        dispatchRemoteViewIdUpdated(venusView);
        for (DeviceStatusListener listener : deviceStatusListeners) {
            if (listener != null) {
                listener.onViewChanged(venusView);
            }
        }
        handleRemoteViewChanged(venusView);
    }

    private void dispatchRemoteViewIdUpdated(int viewId) {
        for (RemoteViewIdListener listener : remoteViewIdListeners) {
            if (listener != null) {
                listener.onRemoteViewIdUpdated(viewId);
            }
        }
    }

    private void dispatchTouchEvent(int event) {
        LogUtil.i("TouchEvent " + event);
        for (DeviceTouchListener listener : deviceTouchListeners) {
            if (listener != null) {
                listener.onTouchEvent(event);
            }
        }
    }

    private void dispatchResourceErr() {
        LogUtil.i("onResourceErr");
        for (DeviceStatusListener listener : deviceStatusListeners) {
            if (listener != null) {
                listener.onResourceErr();
            }
        }
    }

    private void dispatchTTMReceived(byte[] data) {
        if (ttmListener != null) {
            ttmListener.onTTMReceived(data);
        }
    }

    private void dispatchAssistantOpen() {
        for (DeviceAssistantListener listener : deviceAssistantListeners) {
            if (listener != null) {
                listener.onAssistantOpen();
            }
        }
    }

    private void dispatchAssistantClose() {
        for (DeviceAssistantListener listener : deviceAssistantListeners) {
            if (listener != null) {
                listener.onAssistantClose();
            }
        }
    }

    private void dispatchKeywordSpotting() {
        for (DeviceAssistantListener listener : deviceAssistantListeners) {
            if (listener != null) {
                listener.onKeywordSpotting();
            }
        }
    }

    private void dispatchSttRequest() {
        for (DeviceUnsolicitedListener listener : deviceUnsolicitedListeners) {
            if (listener != null) {
                listener.onSttRequest();
            }
        }
    }

    /* ATTACHMENT (磁吸配件) LISTENER START */
    public List<AttachmentStateListener> attachmentStateListeners = new ArrayList<>();

    public void addAttachmentStateListener(AttachmentStateListener listener) {
        synchronized (attachmentStateListeners) {
            if (listener != null && !attachmentStateListeners.contains(listener)) {
                attachmentStateListeners.add(listener);
            }
        }
    }

    public void removeAttachmentStateListener(AttachmentStateListener listener) {
        synchronized (attachmentStateListeners) {
            attachmentStateListeners.remove(listener);
        }
    }

    public interface AttachmentStateListener {
        /**
         * @param attachmentSide 0=主侧(右) 1=从侧(左)
         * @param attachmentType 0=无附件 1=眼镜盒 2=外接电源 3=扬声器(耳机)
         */
        void onAttachmentStateChanged(int attachmentSide, int attachmentType);
    }

    private void dispatchAttachmentStateChanged(int attachmentSide, int attachmentType) {
        LogUtil.i("dispatchAttachmentStateChanged side=" + attachmentSide + ", type=" + attachmentType);
        for (AttachmentStateListener listener : attachmentStateListeners) {
            if (listener != null) {
                listener.onAttachmentStateChanged(attachmentSide, attachmentType);
            }
        }
    }
    /* ATTACHMENT (磁吸配件) LISTENER END */

    public interface H6BizPayloadListener {
        void onPayload(int appId, String appName, FABizPayload payload);
    }

    public int getCurrentRemoteViewId() {
        return mCurRemoteViewId;
    }

    private final DeviceAssistantListener defaultDeviceAssistantListener = new DeviceAssistantListener() {
        @Override
        public void onAssistantOpen() {
            LogUtil.i("onAssistantOpen");
            AssistantController.getInstance().onAssistantOpenFromDevice();
        }

        @Override
        public void onAssistantClose() {
            LogUtil.i("onAssistantClose");
            AssistantController.getInstance().onAssistantCloseFromDevice();
        }

        @Override
        public void onKeywordSpotting() {
            LogUtil.i("onKeywordSpotting");
            AssistantController.getInstance().onKeywordSpotting();
        }
    };

    private void toMapAct() {
        MapsInitializer.updatePrivacyShow(mContext, true, true);
        MapsInitializer.updatePrivacyAgree(mContext, true);

        AmapNaviPage.getInstance().showRouteActivity(
                mContext.getApplicationContext(),
                new AmapNaviParams(null, null, null, AmapNaviType.DRIVER, AmapPageType.ROUTE),
                NaviActivity.iNaviInfoCallback,
                NaviActivity.class);
    }

    private void toGalleryAct() {
        Intent galleryIntent = new Intent(mContext, GalleryActivity.class);
        galleryIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        galleryIntent.addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT);
        galleryIntent.putExtra("ENTER_FROM_VENUS", true);
        mContext.startActivity(galleryIntent);
    }

    private void toAIAct() {
        Intent aiIntent = new Intent(mContext, AssistantActivity.class);
        aiIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        aiIntent.addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT);
        aiIntent.putExtra("ENTER_FROM_VENUS", true);
        mContext.startActivity(aiIntent);
    }

    private void toPrompterLegacyAct() {
        Intent prompterLegacyIntent = new Intent(mContext, PrompterLegacyActivity.class);
        prompterLegacyIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        prompterLegacyIntent.addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT);
        prompterLegacyIntent.putExtra("ENTER_FROM_VENUS", true);
        mContext.startActivity(prompterLegacyIntent);
    }

    private void toPrompterAct() {
        Class<?> cls = PrompterActivity.class;
        if (DeviceManager.getInstance().getBoundDeviceModel() == Constants.DEVICE_MODEL_H6) {
            cls = PrompterProActivity.class;
        }
        Intent prompterIntent = new Intent(mContext, cls);
        prompterIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        prompterIntent.addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT);
        prompterIntent.putExtra("ENTER_FROM_VENUS", true);
        mContext.startActivity(prompterIntent);
    }

    private void exitAllVenusApp() {
        Intent intent = new Intent("com.jueyuantech.glasses.ACTION_EXIT_FROM_VENUS");
        mContext.sendBroadcast(intent);
    }

    /**
     * 眼镜端回首页时，App 需要同步退出导航页。
     * 部分机型上（比如红米）的本地广播无法送达导航页，
     * 这里通过生命周期缓存的实例直接 finish，保证导航页被关闭、高德监听被释放。
     * 退出后依靠应用自身的任务栈自然回退，不强制拉起首页。
     */
    private void closeNaviActivityIfAlive() {
        NaviActivity naviActivity = mNaviActivityRef.get();
        if (naviActivity != null && !naviActivity.isFinishing() && !naviActivity.isDestroyed()) {
            LogUtil.i("closeNaviActivityIfAlive: finish alive NaviActivity");
            naviActivity.finish();
            mNaviActivityRef.clear();
        }
    }

    private void handleRemoteViewChanged(int venusView) {
        LogUtil.i("handleRemoteViewChanged view=" + venusView);

        switch (venusView) {
            case VNConstant.View.HOME:
                LogUtil.i("HOME");
                AssistantController.getInstance().onFullScreenAiExited();
                closeNaviActivityIfAlive();
                if (DeviceManager.getInstance().getBoundDeviceModel() == Constants.DEVICE_MODEL_H6) {
                    Intent i = new Intent(mContext, PrompterProService.class);
                    i.setAction(PrompterProService.ACTION_REMOTE_VIEW_HOME);
                    mContext.startService(i);
                }
                try {
                    mContext.startService(MinutesService.createStopIntent(mContext));
                } catch (Throwable ignored) {
                    ignored.printStackTrace();
                }
                exitAllVenusApp();
                try {
                    // Stop both generations of STT scene service for compatibility with in-flight sessions.
                    SttSceneController.stop(mContext);
                    PrompterFollowWorker.getInstance().stopWork();
                } catch (Throwable ignored) {
                    ignored.printStackTrace();
                }
                break;
            case VNConstant.View.TRANSCRIBE:
                LogUtil.i("TRANSCRIBE -> start remote STT scene");
                SttSceneController.startTranscribe(mContext);
                break;
            case VNConstant.View.TRANSLATE:
                LogUtil.i("TRANSLATE -> start remote STT scene");
                SttSceneController.startTranslate(mContext);
                break;
            case VNConstant.View.GALLERY:
                LogUtil.i("GALLERY");
                toGalleryAct();
                break;
            case VNConstant.View.MAP:
                LogUtil.i("MAP");
                toMapAct();
                break;
            case VNConstant.View.AI:
                LogUtil.i("AI");
                AssistantController.getInstance().onFullScreenAiEntered(false);
                break;
            case VNConstant.View.PROMPTER:
                LogUtil.i("PROMPTER");
                if (DeviceManager.getInstance().getBoundDeviceModel() == Constants.DEVICE_MODEL_H6) {
                    Intent i = new Intent(mContext, PrompterProService.class);
                    i.setAction(PrompterProService.ACTION_REMOTE_VIEW_PROMPTER);
                    mContext.startService(i);
                } else {
                    toPrompterAct();
                }
                break;
            default:
                LogUtil.i("VIEW UNKNOWN");
        }
    }

    /* -----------[START]----------- */
    private TTMListener ttmListener;

    public TTMListener getTtmListener() {
        return ttmListener;
    }

    public void setTtmListener(TTMListener listener) {
        ttmListener = listener;
    }

    public interface TTMListener {
        void onTTMReceived(byte[] data);
    }
    /* -----------[End]----------- */

    private IDeviceManagerImpl getActiveDeviceManagerImpl() {
        int model = getBoundDeviceModel();
        if (model == DEVICE_MODEL_UNKNOWN) {
            return activeDeviceManagerImpl != null ? activeDeviceManagerImpl : ensureDeviceManagerImplByModel(DEVICE_MODEL_H3);
        }
        IDeviceManagerImpl targetImpl = ensureDeviceManagerImplByModel(model);
        if (activeDeviceManagerImpl == targetImpl) {
            return activeDeviceManagerImpl;
        }
        activeDeviceManagerImpl = targetImpl;
        activeDeviceManagerImpl.activate();
        return activeDeviceManagerImpl;
    }

    private IDeviceManagerImpl ensureDeviceManagerImplByModel(int model) {
        if (model == DEVICE_MODEL_H6) {
            if (h6DeviceManagerImpl == null) {
                h6DeviceManagerImpl = new H6DeviceManagerImpl(mContext, deviceManagerImplCallback);
            }
            return h6DeviceManagerImpl;
        }
        if (h3DeviceManagerImpl == null) {
            h3DeviceManagerImpl = new H3DeviceManagerImpl(mContext, deviceManagerImplCallback);
        }
        return h3DeviceManagerImpl;
    }
}

