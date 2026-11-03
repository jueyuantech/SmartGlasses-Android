package com.jueyuantech.glasses.amap.sync;

import android.content.Context;
import android.graphics.Bitmap;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.amap.api.navi.model.AMapNaviLocation;
import com.amap.api.navi.model.AMapNaviPath;
import com.amap.api.navi.model.NaviInfo;
import com.jueyuantech.glasses.common.Constants;
import com.jueyuantech.glasses.device.DeviceManager;

/**
 * 导航信息同步代理：把 AMap 的回调事件翻译成远端协议并下发。
 * 标准模式与增强模式是并列的同级实现，由 {@link #create} 按设置选出唯一实例，
 * 宿主（NaviActivity）只负责把 SDK 事件委托进来，不感知模式差异。
 */
public interface NavSyncAgent {
    /**
     * 远端已进入导航视图：标准模式补发积压的导航信息，增强模式进入空闲态。
     * 可能被多次调用（setView 回执与远端视图号上报），实现必须幂等。
     */
    void onViewOpened();

    /** 导航开始。 */
    void onStartNavi();

    /** 定位更新。 */
    void onLocationChanged(@Nullable AMapNaviLocation location);

    /**
     * 导航信息刷新。
     *
     * @param info     AMap 导航信息
     * @param turnIcon 转向图；null 表示图标未变化或 SDK 未提供，无需覆盖远端旧图标
     * @param path     当前导航路径，标准模式不使用
     */
    void onNaviInfoUpdated(@NonNull NaviInfo info, @Nullable Bitmap turnIcon, @Nullable AMapNaviPath path);

    /** 到达目的地。 */
    void onArriveDestination();

    /** 控制增强模式是否允许发送 setMap；标准模式忽略该设置。 */
    void setMapEnabled(boolean enabled);

    /** 宿主销毁，释放资源。 */
    void onRelease();

    /** 按设置创建代理；增强模式仅在 H6 上生效，其余情况回落到标准模式。 */
    static NavSyncAgent create(Context context, NavInfoMode mode, NavRemoteSink sink) {
        if (mode == NavInfoMode.ENHANCED
                && DeviceManager.getInstance().getBoundDeviceModel() == Constants.DEVICE_MODEL_H6) {
            return new EnhancedNavSyncAgent(context, sink);
        }
        return new StandardNavSyncAgent(sink);
    }
}
