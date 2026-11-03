package com.jueyuantech.glasses.amap.sync;

import androidx.annotation.NonNull;

import com.jueyuantech.venussdk.bean.VNNavInfo;

import java.util.Map;

/**
 * 导航信息出站通道：把载荷投递到远端。
 * 标准模式只使用 {@link #updateNav}；增强模式只使用 {@link #setState} / {@link #setMap}。
 * 传输方式的选择（H6 私有链路或 VNCommon）由实现内部决定，代理不感知。
 */
public interface NavRemoteSink {
    /** 标准模式：下发完整导航快照。无投递回执。 */
    void updateNav(@NonNull VNNavInfo navInfo);

    /** 增强模式：下发三态状态快照。返回是否成功投递。 */
    boolean setState(@NonNull Map<String, Object> data);

    /** 增强模式：下发小地图完整帧。返回是否成功投递。 */
    boolean setMap(@NonNull Map<String, Object> data);
}
