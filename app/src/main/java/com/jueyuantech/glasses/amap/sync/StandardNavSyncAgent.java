package com.jueyuantech.glasses.amap.sync;

import android.graphics.Bitmap;
import android.os.Handler;
import android.os.Looper;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.amap.api.navi.model.AMapNaviLocation;
import com.amap.api.navi.model.AMapNaviPath;
import com.amap.api.navi.model.NaviInfo;
import com.google.gson.Gson;
import com.jueyuantech.glasses.common.Constants;
import com.jueyuantech.glasses.device.DeviceManager;
import com.jueyuantech.glasses.util.LogUtil;
import com.jueyuantech.venussdk.VNConstant;
import com.jueyuantech.venussdk.VNUtils;
import com.jueyuantech.venussdk.bean.VNNavInfo;

/**
 * 标准模式：把 AMap 信息组装成 VNNavInfo 下发，并在视图就绪前积压、就绪后补发，
 * 每次下发再补 200/800ms 两次重发以抵御不可靠链路丢包。
 */
final class StandardNavSyncAgent implements NavSyncAgent {
    private static final long NAV_SYNC_RETRY_SHORT_MS = 200L;
    private static final long NAV_SYNC_RETRY_LONG_MS = 800L;

    private final NavRemoteSink sink;
    private final Gson gson = new Gson();
    private final Handler syncHandler = new Handler(Looper.getMainLooper());
    @Nullable
    private VNNavInfo pendingNavInfo;
    private int syncGeneration;
    private float currentSpeedKmh;

    StandardNavSyncAgent(NavRemoteSink sink) {
        this.sink = sink;
    }

    @Override
    public void onViewOpened() {
        dispatchPendingNavInfo("onViewOpened", false);
    }

    @Override
    public void onStartNavi() {
        // 标准模式不区分导航开始事件
    }

    @Override
    public void onLocationChanged(@Nullable AMapNaviLocation location) {
        if (location != null) {
            currentSpeedKmh = Math.max(0f, location.getSpeed());
        }
    }

    @Override
    public void onNaviInfoUpdated(@NonNull NaviInfo info,
                                  @Nullable Bitmap turnIcon,
                                  @Nullable AMapNaviPath path) {
        VNNavInfo navInfo = new VNNavInfo();
        navInfo.setIconType(info.getIconType());
        if (turnIcon != null) {
            try {
                if (DeviceManager.getInstance().getBoundDeviceModel() == Constants.DEVICE_MODEL_H6) {
                    navInfo.setIconBytes(VNUtils.encodeBmpBytesFromChannel(turnIcon, 48, 48, VNConstant.ColorChannel.G));
                } else {
                    navInfo.setIconBitmap(VNUtils.encodeBmpBase64FromChannel(turnIcon, 48, 48, VNConstant.ColorChannel.G));
                }
            } catch (Exception e) {
                e.printStackTrace();
            }
        }
        navInfo.setCurStepRetainDistance(NavTextFormatter.formatDistance(info.getCurStepRetainDistance()));
        navInfo.setNextRoadName(info.getNextRoadName());
        navInfo.setSpeed(NavTextFormatter.formatSpeed(currentSpeedKmh));
        navInfo.setRemainDistance(NavTextFormatter.formatDistance(info.getPathRetainDistance()));
        navInfo.setRemainTime(NavTextFormatter.formatTimeFromSeconds(info.getPathRetainTime()));
        navInfo.setNavMode(1);

        pendingNavInfo = navInfo;
        dispatchPendingNavInfo("onNaviInfoUpdate", true);
    }

    @Override
    public void onArriveDestination() {
        // 标准模式不区分到达事件
    }

    @Override
    public void setMapEnabled(boolean enabled) {
        // 标准模式没有 setMap 通道
    }

    @Override
    public void onRelease() {
        syncHandler.removeCallbacksAndMessages(null);
        pendingNavInfo = null;
        syncGeneration++;
    }

    private void dispatchPendingNavInfo(String reason, boolean scheduleRetry) {
        final VNNavInfo navInfo = pendingNavInfo;
        if (navInfo == null) {
            LogUtil.i("nav sync skipped: no pending nav info, reason=" + reason);
            return;
        }
        final int generation = ++syncGeneration;
        syncHandler.removeCallbacksAndMessages(null);
        pushNavInfo(navInfo, reason);
        if (!scheduleRetry) {
            return;
        }
        scheduleNavInfoRetry(navInfo, generation, NAV_SYNC_RETRY_SHORT_MS, reason + "#retry1");
        scheduleNavInfoRetry(navInfo, generation, NAV_SYNC_RETRY_LONG_MS, reason + "#retry2");
    }

    private void scheduleNavInfoRetry(VNNavInfo navInfo, int generation, long delayMs, String reason) {
        syncHandler.postDelayed(() -> {
            if (generation != syncGeneration) {
                return;
            }
            if (pendingNavInfo != navInfo) {
                return;
            }
            pushNavInfo(navInfo, reason);
        }, delayMs);
    }

    private void pushNavInfo(VNNavInfo navInfo, String reason) {
        LogUtil.i("nav sync push reason=" + reason + " payload=" + gson.toJson(navInfo));
        sink.updateNav(navInfo);
    }
}
