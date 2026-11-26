package com.jueyuantech.glasses.amap;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.Bitmap;
import android.graphics.drawable.BitmapDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;

import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.google.gson.Gson;
import com.amap.api.maps.AMapException;
import com.amap.api.navi.AMapNavi;
import com.amap.api.navi.AMapNaviListener;
import com.amap.api.navi.AmapRouteActivity;
import com.amap.api.navi.INaviInfoCallback;
import com.amap.api.navi.model.AMapCalcRouteResult;
import com.amap.api.navi.model.AMapLaneInfo;
import com.amap.api.navi.model.AMapModelCross;
import com.amap.api.navi.model.AMapNaviCameraInfo;
import com.amap.api.navi.model.AMapNaviCross;
import com.amap.api.navi.model.AMapNaviLocation;
import com.amap.api.navi.model.AMapNaviRouteNotifyData;
import com.amap.api.navi.model.AMapNaviTrafficFacilityInfo;
import com.amap.api.navi.model.AMapServiceAreaInfo;
import com.amap.api.navi.model.AimLessModeCongestionInfo;
import com.amap.api.navi.model.AimLessModeStat;
import com.amap.api.navi.model.NaviInfo;
import com.amap.api.navi.view.NextTurnTipView;
import com.jueyuantech.glasses.HomeActivity;
import com.jueyuantech.glasses.R;
import com.jueyuantech.glasses.amap.roadnet.RoadDataPackageManager;
import com.jueyuantech.glasses.amap.sync.NavInfoMode;
import com.jueyuantech.glasses.amap.sync.NavModeResolver;
import com.jueyuantech.glasses.amap.sync.NavRemoteSink;
import com.jueyuantech.glasses.amap.sync.NavSyncAgent;
import com.jueyuantech.glasses.common.Constants;
import com.jueyuantech.glasses.common.UserPromptHelper;
import com.jueyuantech.glasses.device.DeviceManager;
import com.jueyuantech.glasses.device.H6ClientProvider;
import com.jueyuantech.glasses.util.BroadcastUtil;
import com.jueyuantech.glasses.util.LogUtil;
import com.jueyuantech.glasses.util.MmkvUtil;
import com.jueyuantech.venussdk.VNConstant;
import com.jueyuantech.venussdk.VNCommon;
import com.jueyuantech.venussdk.bean.VNNavInfo;
import com.jueyuantech.venussdk.cb.VNCommonCallBack;
import com.jytekai.floatair.device.ext.nav.NavExtClient;

import java.util.Map;

public class NaviActivity extends AmapRouteActivity {
    private static final long KEEP_ALIVE_INTERVAL_MS = 15_000L;
    /** 到达目的地后到达页的保留时长，超时后退回 App 与眼镜的主页面。 */
    private static final long ARRIVAL_EXIT_DELAY_MS = 3_000L;
    private static final String TAG = "NaviActivity";
    private static final String MMKV_ROADNET_SKIP_UPDATE_VERSION_KEY = "roadnet_skip_update_version";

    private int mLastIconType = -1;
    private NextTurnTipView mIconNttvLocal;
    protected AMapNavi mAMapNavi;
    private static float mCurSpeed = 0;
    private final Gson mGson = new Gson();

    /* VenusAppBaseActivity START */
    private boolean ENTER_FROM_VENUS = false;
    private boolean EXIT_FROM_VENUS = false;
    /* VenusAppBaseActivity END */

    @Nullable
    private NavExtClient navExtClient;
    /** 仅作为获取 NavExtClient 的非空占位：provider 收到 null 时会直接返回 null。 */
    private final NavExtClient.Listener navClientListener = new NavExtClient.Listener() {
    };

    /** 按设置创建的同步代理；标准与增强是并列同级的两个实现。 */
    private NavSyncAgent mSyncAgent;
    private NavInfoMode mNavInfoMode;
    private RoadDataPackageManager mRoadDataPackageManager;
    private boolean mNavInitialized = false;
    private boolean mExitReceiverRegistered = false;
    private boolean mRoadPreparationRunning = false;
    @Nullable
    private BottomSheetDialog mRoadDataPromptDialog;
    @Nullable
    private AlertDialog mRoadDataPreparingDialog;
    @Nullable
    private AlertDialog mRoadDataResultDialog;
    @Nullable
    private ProgressBar mRoadDataPreparingProgressBar;
    @Nullable
    private TextView mRoadDataPreparingMessageView;

    /** 导航信息出站通道：H6 走私有链路，其余机型走 VNCommon。 */
    private final NavRemoteSink mRemoteSink = new NavRemoteSink() {
        @Override
        public void updateNav(@NonNull VNNavInfo navInfo) {
            if (DeviceManager.getInstance().getBoundDeviceModel() == Constants.DEVICE_MODEL_H6) {
                NavExtClient client = getNavExtClient();
                if (client == null) {
                    LogUtil.w("nav sync push H6 skipped: client unavailable");
                    return;
                }
                client.sendUpdateNav(navInfo, null);
                return;
            }
            VNCommon.updateNav(navInfo, null);
        }

        @Override
        public boolean setState(@NonNull Map<String, Object> data) {
            NavExtClient client = getNavExtClient();
            return client != null && client.sendSetState(data);
        }

        @Override
        public boolean setMap(@NonNull Map<String, Object> data) {
            NavExtClient client = getNavExtClient();
            return client != null && client.sendSetMap(data);
        }
    };

    private Handler mKeepAliveHandler;
    private Runnable mKeepAliveRunnable;
    private boolean mKeepAliveScheduled = false;
    /** 到达后退主页面的定时器*/
    private Handler mArrivalExitHandler;
    private boolean mArrivalExitScheduled;
    /** 眼镜端主视图切换是否已下发过，避免销毁流程重复下发 HOME。 */
    private boolean mGlassesHomeRequested;
    private final Runnable mArrivalExitTask = this::exitToHomeAfterArrival;
    private final DeviceManager.RemoteViewIdListener mRemoteViewIdListener = new DeviceManager.RemoteViewIdListener() {
        @Override
        public void onRemoteViewIdUpdated(int viewId) {
            if (viewId == VNConstant.View.MAP) {
                startKeepAliveTimer();
                DeviceManager.getInstance().requestSetScreenOnScope(1, null);
                if (mSyncAgent != null) {
                    mSyncAgent.onViewOpened();
                }
            } else {
                stopKeepAliveTimer();
            }
        }
    };

    private void initKeepAliveTimer() {
        mKeepAliveHandler = new Handler(Looper.getMainLooper());
        mKeepAliveRunnable = new Runnable() {
            @Override
            public void run() {
                DeviceManager.getInstance().requestSendKeepAlive();
                if (mKeepAliveHandler != null) {
                    mKeepAliveHandler.postDelayed(this, KEEP_ALIVE_INTERVAL_MS);
                }
            }
        };
    }

    private void startKeepAliveTimer() {
        if (mKeepAliveHandler == null || mKeepAliveRunnable == null) {
            return;
        }
        if (mKeepAliveScheduled) {
            return;
        }
        mKeepAliveScheduled = true;
        mKeepAliveHandler.removeCallbacks(mKeepAliveRunnable);
        DeviceManager.getInstance().requestSendKeepAlive();
        mKeepAliveHandler.postDelayed(mKeepAliveRunnable, KEEP_ALIVE_INTERVAL_MS);
        LogUtil.i("NaviActivity keep-alive timer started");
    }

    private void stopKeepAliveTimer() {
        if (mKeepAliveHandler == null || mKeepAliveRunnable == null) {
            return;
        }
        if (!mKeepAliveScheduled) {
            return;
        }
        mKeepAliveScheduled = false;
        mKeepAliveHandler.removeCallbacks(mKeepAliveRunnable);
        LogUtil.i("NaviActivity keep-alive timer stopped");
    }

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        LogUtil.mark();
        mNavInfoMode = NavModeResolver.resolveEffectiveMode();
        mRoadDataPackageManager = new RoadDataPackageManager(getApplicationContext());

        /* VenusAppBaseActivity START */
        try {
            ENTER_FROM_VENUS = getIntent().getBooleanExtra("ENTER_FROM_VENUS", false);
        } catch (Exception e) {
            e.printStackTrace();
        }

        IntentFilter exitFromVenusIntent = new IntentFilter();
        exitFromVenusIntent.addAction("com.jueyuantech.glasses.ACTION_EXIT_FROM_VENUS");
        BroadcastUtil.registerNotExported(this, exitFromVenusReceiver, exitFromVenusIntent);
        mExitReceiverRegistered = true;
        /* VenusAppBaseActivity END */

        try {
            mAMapNavi = AMapNavi.getInstance(getApplicationContext());
        } catch (AMapException e) {
            e.printStackTrace();
        }
        if (requiresRoadDataGate()) {
            maybeEnterEnhancedNavigation();
        } else {
            continueEnterNavigation(true);
        }
    }

    @Override
    protected void onStart() {
        super.onStart();

        LogUtil.mark();
    }

    @Override
    protected void onResume() {
        super.onResume();

        LogUtil.mark();
    }

    @Override
    protected void onPostResume() {
        super.onPostResume();

        LogUtil.mark();
    }

    @Override
    protected void onPause() {
        LogUtil.mark();

        super.onPause();
    }

    @Override
    protected void onStop() {
        LogUtil.mark();

        super.onStop();
    }

    @Override
    protected void onDestroy() {
        LogUtil.mark();

        /* VenusAppBaseActivity START */
        if (EXIT_FROM_VENUS) {
            notifyExitFromVenus();
        } else {
            notifyVenusExit();
        }
        if (mExitReceiverRegistered) {
            unregisterReceiver(exitFromVenusReceiver);
            mExitReceiverRegistered = false;
        }
        /* VenusAppBaseActivity END */

        dismissRoadDataDialogs();
        DeviceManager.getInstance().removeRemoteViewIdListener(mRemoteViewIdListener);
        cancelArrivalExit();
        if (mArrivalExitHandler != null) {
            mArrivalExitHandler.removeCallbacksAndMessages(null);
            mArrivalExitHandler = null;
        }
        stopKeepAliveTimer();
        if (mKeepAliveHandler != null) {
            mKeepAliveHandler.removeCallbacksAndMessages(null);
            mKeepAliveHandler = null;
        }
        mKeepAliveRunnable = null;
        if (mSyncAgent != null) {
            mSyncAgent.onRelease();
        }

        removeAMapNaviListener();
        releaseH6NavClient();

        super.onDestroy();
    }

    /* VenusAppBaseActivity START */
    private void notifyVenusEnter() {
        DeviceManager.getInstance().requestSetView(VNConstant.View.MAP,
                createSetViewNavCallback("navi.notifyVenusEnter"));
    }

    private void notifyVenusExit() {
        if (mGlassesHomeRequested) {
            return;
        }
        mGlassesHomeRequested = true;
        DeviceManager.getInstance().requestSetView(VNConstant.View.HOME, null);
    }

    private void notifyExitFromVenus() {
        mAMapNavi.stopNavi();
    }

    /* ==================== 到达后退回主页面 ==================== */

    /** 到达目的地：到达页只保留 ARRIVAL_EXIT_DELAY_MS，之后眼镜与 App 一起退回主页；重复回调只生效一次。 */
    private void scheduleArrivalExitToHome() {
        if (mArrivalExitScheduled) {
            return;
        }
        mArrivalExitScheduled = true;
        if (mArrivalExitHandler == null) {
            mArrivalExitHandler = new Handler(Looper.getMainLooper());
        }
        mArrivalExitHandler.removeCallbacks(mArrivalExitTask);
        mArrivalExitHandler.postDelayed(mArrivalExitTask, ARRIVAL_EXIT_DELAY_MS);
        LogUtil.i("nav arrival detected, exit to home in " + ARRIVAL_EXIT_DELAY_MS + "ms");
    }

    private void cancelArrivalExit() {
        mArrivalExitScheduled = false;
        if (mArrivalExitHandler == null) {
            return;
        }
        mArrivalExitHandler.removeCallbacks(mArrivalExitTask);
    }

    /**
     * 到达页展示超时：先让眼镜切回主视图，再清掉导航页与其底下的 AMap 路线页，使 App 回到主页面。
     * App 与眼镜（固件）使用同一套行为：到达后延迟 3 秒回主页面。
     */
    private void exitToHomeAfterArrival() {
        mArrivalExitScheduled = false;
        if (isFinishing() || isDestroyed()) {
            return;
        }
        LogUtil.i("nav arrival display timeout, back to home");
        notifyVenusExit();
        if (mAMapNavi != null) {
            mAMapNavi.stopNavi();
        }
        Intent homeIntent = new Intent(this, HomeActivity.class);
        homeIntent.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        startActivity(homeIntent);
        finish();
    }

    private BroadcastReceiver exitFromVenusReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            EXIT_FROM_VENUS = true;
            runOnUiThread(() -> {
                if (!isFinishing() && !isDestroyed()) {
                    finish();
                }
            });
        }
    };
    /* VenusAppBaseActivity END */

    private void addAMapNaviListener() {
        LogUtil.mark();

        if (null != mAMapNavi) {
            mAMapNavi.addAMapNaviListener(aMapNaviListener);
        }
    }

    private void removeAMapNaviListener() {
        LogUtil.mark();

        if (null != mAMapNavi) {
            mAMapNavi.removeAMapNaviListener(aMapNaviListener);
        }
    }

    private VNCommonCallBack<Void> createSetViewNavCallback(String logTag) {
        return new VNCommonCallBack<Void>() {
            @Override
            public void onDelivered() {
            }

            @Override
            public void onSuccess(Void unused) {
                DeviceManager.getInstance().requestSetScreenOnScope(1, null);
                if (mSyncAgent != null) {
                    mSyncAgent.onViewOpened();
                }
            }

            @Override
            public void onError(int code, String msg) {
                if (!UserPromptHelper.shouldHandleSetViewError()) {
                    return;
                }
                runOnUiThread(() -> {
                    UserPromptHelper.showSetViewFailure(NaviActivity.this, logTag, code, msg);
                    finish();
                });
            }
        };
    }

    private boolean requiresRoadDataGate() {
        return mNavInfoMode == NavInfoMode.ENHANCED
                && DeviceManager.getInstance().getBoundDeviceModel() == Constants.DEVICE_MODEL_H6;
    }

    private void maybeEnterEnhancedNavigation() {
        RoadDataPackageManager.ValidationResult localValidation =
                mRoadDataPackageManager.validateInstalledPackage();

        //TODO 对接roadnet后支持开启小地图模式
        // continueEnterNavigation(true);
        enterWithoutMap();
    }

    private void continueEnterNavigation(boolean enableMapSync) {
        if (mNavInitialized) {
            return;
        }
        mNavInitialized = true;
        mSyncAgent = NavSyncAgent.create(getApplicationContext(), mNavInfoMode, mRemoteSink);
        mSyncAgent.setMapEnabled(enableMapSync);

        initKeepAliveTimer();
        DeviceManager.getInstance().addRemoteViewIdListener(mRemoteViewIdListener);

        if (!ENTER_FROM_VENUS) {
            notifyVenusEnter();
        }
        addAMapNaviListener();
    }

    private void enterWithoutMap() {
        continueEnterNavigation(false);
    }

    private void showRoadDataPreparingDialog() {
        dismissRoadDataPreparingDialog();
        if (isFinishing() || isDestroyed()) {
            return;
        }
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        int horizontal = dpToPx(24);
        int vertical = dpToPx(20);
        root.setPadding(horizontal, vertical, horizontal, vertical);

        ProgressBar progressBar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        progressBar.setIndeterminate(true);
        progressBar.setMax(100);
        LinearLayout.LayoutParams progressLayoutParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        root.addView(progressBar, progressLayoutParams);

        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle(R.string.roadnet_prepare_dialog_title)
                .setView(root)
                .setCancelable(false)
                .create();
        dialog.setCanceledOnTouchOutside(false);
        dialog.setOnDismissListener(unused -> {
            if (mRoadDataPreparingDialog == dialog) {
                mRoadDataPreparingDialog = null;
                mRoadDataPreparingProgressBar = null;
                mRoadDataPreparingMessageView = null;
            }
        });
        mRoadDataPreparingDialog = dialog;
        mRoadDataPreparingProgressBar = progressBar;
        mRoadDataPreparingMessageView = null;
        dialog.show();
        UserPromptHelper.applyDefaultDialogWidth(this, dialog);
    }

    private void updateRoadDataPreparingDialog(@NonNull String message,
                                               boolean indeterminate,
                                               int progress) {
        if (mRoadDataPreparingMessageView != null) {
            mRoadDataPreparingMessageView.setText(message);
        }
        if (mRoadDataPreparingProgressBar != null) {
            mRoadDataPreparingProgressBar.setIndeterminate(indeterminate);
            if (!indeterminate) {
                mRoadDataPreparingProgressBar.setProgress(progress);
            }
        }
    }

    private boolean isRoadnetUpdateSuppressed(@Nullable String datasetVersion) {
        if (TextUtils.isEmpty(datasetVersion)) {
            return false;
        }
        return TextUtils.equals(
                datasetVersion,
                MmkvUtil.decodeString(MMKV_ROADNET_SKIP_UPDATE_VERSION_KEY, ""));
    }

    private void suppressRoadnetUpdate(@NonNull String datasetVersion) {
        MmkvUtil.encode(MMKV_ROADNET_SKIP_UPDATE_VERSION_KEY, datasetVersion);
    }

    private void clearSuppressedRoadnetUpdate() {
        MmkvUtil.removeKey(MMKV_ROADNET_SKIP_UPDATE_VERSION_KEY);
    }

    private void dismissRoadDataPromptDialog() {
        if (mRoadDataPromptDialog != null) {
            DialogInterface dialog = mRoadDataPromptDialog;
            mRoadDataPromptDialog = null;
            dialog.dismiss();
        }
    }

    private void dismissRoadDataPreparingDialog() {
        if (mRoadDataPreparingDialog != null) {
            DialogInterface dialog = mRoadDataPreparingDialog;
            mRoadDataPreparingDialog = null;
            dialog.dismiss();
        }
    }

    private void dismissRoadDataResultDialog() {
        if (mRoadDataResultDialog != null) {
            DialogInterface dialog = mRoadDataResultDialog;
            mRoadDataResultDialog = null;
            dialog.dismiss();
        }
    }

    private void dismissRoadDataDialogs() {
        dismissRoadDataPromptDialog();
        dismissRoadDataPreparingDialog();
        dismissRoadDataResultDialog();
    }

    private int dpToPx(int dp) {
        return (int) (dp * getResources().getDisplayMetrics().density + 0.5f);
    }

    /**
     * 解析本次回调的转向图：仅图标类型变化时返回位图，未变化返回 null 表示不覆盖远端图标。
     * 返回的位图由代理按模式选择编码方式。
     */
    @Nullable
    private Bitmap resolveNavTurnIcon(NaviInfo naviInfo) {
        if (mLastIconType == naviInfo.getIconType()) {
            return null;
        }
        mLastIconType = naviInfo.getIconType();
        Bitmap bmp = naviInfo.getIconBitmap();
        if (null == bmp) { // 如果SDK回调中没有图像信息，则从本地组件中获取
            if (mIconNttvLocal.getDrawable() instanceof BitmapDrawable) {
                bmp = ((BitmapDrawable) mIconNttvLocal.getDrawable()).getBitmap();
            }
        }
        return bmp;
    }

    @Nullable
    private NavExtClient getNavExtClient() {
        if (navExtClient != null && navExtClient.isRegistered()) {
            return navExtClient;
        }
        navExtClient = H6ClientProvider.getInstance().getNavClient(navClientListener);
        return navExtClient;
    }

    private void releaseH6NavClient() {
        if (navExtClient == null) {
            return;
        }
        H6ClientProvider.getInstance().releaseNavClient(navExtClient);
        navExtClient = null;
    }

    private AMapNaviListener aMapNaviListener = new AMapNaviListener() {
        @Override
        public void onInitNaviFailure() {
            LogUtil.mark();
        }

        @Override
        public void onInitNaviSuccess() {
            LogUtil.mark();
        }

        @Override
        public void onStartNavi(int i) {
            LogUtil.mark();
            if (mSyncAgent != null) {
                mSyncAgent.onStartNavi();
            }
        }

        @Override
        public void onTrafficStatusUpdate() {
            LogUtil.mark();
        }

        @Override
        public void onLocationChange(AMapNaviLocation aMapNaviLocation) {
            LogUtil.mark();
            mCurSpeed = aMapNaviLocation.getSpeed();
            if (mSyncAgent != null) {
                mSyncAgent.onLocationChanged(aMapNaviLocation);
            }
        }

        @Override
        public void onGetNavigationText(int i, String s) {
            LogUtil.mark();
        }

        @Override
        public void onGetNavigationText(String s) {
            LogUtil.mark();
        }

        @Override
        public void onEndEmulatorNavi() {
            LogUtil.mark();
            // 模拟导航结束不会走 onArriveDestination，这里按同一套规则处理：先发到达态，再延迟退回主页面。
            if (mSyncAgent != null) {
                mSyncAgent.onArriveDestination();
            }
            scheduleArrivalExitToHome();
        }

        @Override
        public void onArriveDestination() {
            LogUtil.mark();
            if (mSyncAgent != null) {
                mSyncAgent.onArriveDestination();
            }
            scheduleArrivalExitToHome();
        }

        @Override
        public void onCalculateRouteFailure(int i) {
            LogUtil.mark();
        }

        @Override
        public void onReCalculateRouteForYaw() {
            LogUtil.mark();
        }

        @Override
        public void onReCalculateRouteForTrafficJam() {
            LogUtil.mark();
        }

        @Override
        public void onArrivedWayPoint(int i) {
            LogUtil.mark();
        }

        @Override
        public void onGpsOpenStatus(boolean b) {
            LogUtil.mark();
        }

        @Override
        public void onNaviInfoUpdate(NaviInfo naviInfo) {
            LogUtil.i(naviInfo.getCurStepRetainDistance() + "m : 图标（" + naviInfo.getIconType() + "） " + naviInfo.getNextRoadName() + " " + naviInfo.getIconBitmap());

            if (mSyncAgent != null) {
                mSyncAgent.onNaviInfoUpdated(naviInfo, resolveNavTurnIcon(naviInfo),
                        null == mAMapNavi ? null : mAMapNavi.getNaviPath());
            }
        }

        @Override
        public void updateCameraInfo(AMapNaviCameraInfo[] aMapNaviCameraInfos) {
            LogUtil.mark();
        }

        @Override
        public void updateIntervalCameraInfo(AMapNaviCameraInfo aMapNaviCameraInfo, AMapNaviCameraInfo aMapNaviCameraInfo1, int i) {
            LogUtil.mark();
        }

        @Override
        public void onServiceAreaUpdate(AMapServiceAreaInfo[] aMapServiceAreaInfos) {
            LogUtil.mark();
        }

        @Override
        public void showCross(AMapNaviCross aMapNaviCross) {
            LogUtil.mark();
        }

        @Override
        public void hideCross() {
            LogUtil.mark();
        }

        @Override
        public void showModeCross(AMapModelCross aMapModelCross) {
            LogUtil.mark();
        }

        @Override
        public void hideModeCross() {
            LogUtil.mark();
        }

        @Override
        public void showLaneInfo(AMapLaneInfo[] aMapLaneInfos, byte[] bytes, byte[] bytes1) {
            LogUtil.mark();
        }

        @Override
        public void showLaneInfo(AMapLaneInfo aMapLaneInfo) {
            LogUtil.mark();
        }

        @Override
        public void hideLaneInfo() {
            LogUtil.mark();
        }

        @Override
        public void onCalculateRouteSuccess(int[] ints) {
            LogUtil.mark();
        }

        @Override
        public void notifyParallelRoad(int i) {
            LogUtil.mark();
        }

        @Override
        public void OnUpdateTrafficFacility(AMapNaviTrafficFacilityInfo[] aMapNaviTrafficFacilityInfos) {
            LogUtil.mark();
        }

        @Override
        public void OnUpdateTrafficFacility(AMapNaviTrafficFacilityInfo aMapNaviTrafficFacilityInfo) {
            LogUtil.mark();
        }

        @Override
        public void updateAimlessModeStatistics(AimLessModeStat aimLessModeStat) {
            LogUtil.mark();
        }

        @Override
        public void updateAimlessModeCongestionInfo(AimLessModeCongestionInfo aimLessModeCongestionInfo) {
            LogUtil.mark();
        }

        @Override
        public void onPlayRing(int i) {
            LogUtil.mark();
        }

        @Override
        public void onCalculateRouteSuccess(AMapCalcRouteResult aMapCalcRouteResult) {
            LogUtil.mark();
        }

        @Override
        public void onCalculateRouteFailure(AMapCalcRouteResult aMapCalcRouteResult) {
            LogUtil.mark();
        }

        @Override
        public void onNaviRouteNotify(AMapNaviRouteNotifyData aMapNaviRouteNotifyData) {
            LogUtil.mark();
        }

        @Override
        public void onGpsSignalWeak(boolean b) {
            LogUtil.mark();
        }
    };

    /* INaviInfoCallback START */
    public static INaviInfoCallback iNaviInfoCallback = new INaviInfoCallback() {
        @Override
        public void onInitNaviFailure() {
            LogUtil.mark();
        }

        @Override
        public void onGetNavigationText(String s) {
            LogUtil.mark();
        }

        @Override
        public void onLocationChange(AMapNaviLocation aMapNaviLocation) {
            LogUtil.mark();
            mCurSpeed = aMapNaviLocation.getSpeed();
        }

        @Override
        public void onArriveDestination(boolean b) {
            LogUtil.mark();
        }

        @Override
        public void onStartNavi(int i) {
            LogUtil.mark();
        }

        @Override
        public void onCalculateRouteSuccess(int[] ints) {
            LogUtil.mark();
        }

        @Override
        public void onCalculateRouteFailure(int i) {
            LogUtil.mark();
        }

        @Override
        public void onStopSpeaking() {
            LogUtil.mark();
        }

        @Override
        public void onReCalculateRoute(int i) {
            LogUtil.mark();
        }

        @Override
        public void onExitPage(int i) {
            LogUtil.mark();
        }

        @Override
        public void onStrategyChanged(int i) {
            LogUtil.mark();
        }

        @Override
        public void onArrivedWayPoint(int i) {
            LogUtil.mark();
        }

        @Override
        public void onMapTypeChanged(int i) {
            LogUtil.mark();
        }

        @Override
        public void onNaviDirectionChanged(int i) {
            LogUtil.mark();
        }

        @Override
        public void onDayAndNightModeChanged(int i) {
            LogUtil.mark();
        }

        @Override
        public void onBroadcastModeChanged(int i) {
            LogUtil.mark();
        }

        @Override
        public void onScaleAutoChanged(boolean b) {
            LogUtil.mark();
        }

        @Override
        public View getCustomMiddleView() {
            LogUtil.mark();
            return null;
        }

        @Override
        public View getCustomNaviView() {
            LogUtil.mark();
            return null;
        }

        @Override
        public View getCustomNaviBottomView() {
            LogUtil.mark();
            return null;
        }
    };
    /* INaviInfoCallback END */
}
