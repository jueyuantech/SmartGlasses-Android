package com.jueyuantech.glasses.amap.sync;

import android.content.Context;
import android.graphics.Bitmap;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.amap.api.navi.model.AMapNaviLocation;
import com.amap.api.navi.model.AMapNaviPath;
import com.amap.api.navi.model.NaviInfo;
import com.amap.api.navi.model.NaviLatLng;
import com.jueyuantech.glasses.amap.PhoneSpeedTracker;
import com.jueyuantech.glasses.amap.roadnet.NavigationMiniMapEncoder;
import com.jueyuantech.glasses.amap.roadnet.RoadRepository;
import com.jueyuantech.venussdk.VNConstant;
import com.jueyuantech.venussdk.VNUtils;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;

/**
 * 增强模式的导航同步代理：把 AMap 回调翻译成 {@code navigation} 业务下的 setState/setMap。
 * 导航文字走 setState 三态快照，小地图走 setMap 独立帧；节流与频率控制对齐参考实现，
 * 唯一的差异是出站通道使用不可靠报文。
 */
final class EnhancedNavSyncAgent implements NavSyncAgent {
    private static final String TAG = "EnhancedNavSync";
    private static final int NAV_MODE_DRIVER = 1;
    private static final long MIN_UPDATE_INTERVAL_MS = 500L;
    private static final long MIN_MAP_UPDATE_INTERVAL_MS = 1000L;
    private static final long CRUISING_UPDATE_INTERVAL_MS = 1000L;
    private static final long ARRIVAL_DISPLAY_DURATION_MS = 3000L;
    private static final double ROAD_PREFETCH_DISTANCE_METERS = 400.0;
    private static final int MAP_POSITION_NONE = 0xFF;

    private final NavRemoteSink sink;
    private final PhoneSpeedTracker phoneSpeedTracker;
    private final RoadRepository roadRepository;
    private final ExecutorService mapExecutor = Executors.newSingleThreadExecutor();
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final Runnable enterCruisingStateTask = this::enterCruisingStateAfterArrival;

    private boolean viewOpened;
    private boolean navStarted;
    private boolean started;
    private boolean finished;
    private long startedAtMs;
    private long lastSentAtMs;
    private long lastMapSentAtMs;
    private long lastCruisingSentAtMs;
    private int initialDistanceMeters;
    private float currentSpeedKmh;
    private float highestSpeedKmh;
    private float cruisingSpeedKmh;
    private AMapNaviLocation currentLocation;
    private boolean mapTaskRunning;
    private boolean mapEnabled = true;
    private boolean closed;
    private int mapGeneration;

    EnhancedNavSyncAgent(Context context, NavRemoteSink sink) {
        this.sink = sink;
        phoneSpeedTracker = new PhoneSpeedTracker(context, this::onPhoneSpeedChanged);
        roadRepository = new RoadRepository(context);
    }

    /** 导航视图打开后进入空闲态：先下发 state=0 速度表，并开始追踪手机巡航速度。 */
    @Override
    public void onViewOpened() {
        open();
        if (navStarted) {
            start();
        }
    }

    @Override
    public void onStartNavi() {
        navStarted = true;
        start();
    }

    @Override
    public void onLocationChanged(@Nullable AMapNaviLocation location) {
        if (location == null) {
            return;
        }
        currentSpeedKmh = Math.max(0f, location.getSpeed());
        highestSpeedKmh = Math.max(highestSpeedKmh, currentSpeedKmh);
        currentLocation = location;
        if (mapEnabled && !closed && !started && location.getCoord() != null) {
            roadRepository.requestAround(location.getCoord());
        }
    }

    @Override
    public void onNaviInfoUpdated(@NonNull NaviInfo info,
                                  @Nullable Bitmap turnIcon,
                                  @Nullable AMapNaviPath path) {
        onNaviInfoUpdated(info, encodeTurnIcon(turnIcon), path);
    }

    @Override
    public void onArriveDestination() {
        finish();
    }

    @Override
    public synchronized void setMapEnabled(boolean enabled) {
        if (mapEnabled == enabled) {
            return;
        }
        mapEnabled = enabled;
        ++mapGeneration;
        lastMapSentAtMs = 0L;
    }

    @Override
    public void onRelease() {
        close();
    }

    private synchronized void open() {
        if (viewOpened) {
            return;
        }
        if (!sink.setState(idleData(NavTextFormatter.formatSpeed(0f)))) {
            return;
        }
        viewOpened = true;
        lastCruisingSentAtMs = SystemClock.elapsedRealtime();
        phoneSpeedTracker.start();
    }

    /** 导航开始：复位统计并清空小地图。导航视图未打开时忽略，等待 onViewOpened() 补发。 */
    private synchronized void start() {
        if (!viewOpened || started) {
            return;
        }
        mainHandler.removeCallbacks(enterCruisingStateTask);
        phoneSpeedTracker.stop();
        if (finished && !sink.setState(idleData(NavTextFormatter.formatSpeed(0f)))) {
            return;
        }
        started = true;
        finished = false;
        startedAtMs = SystemClock.elapsedRealtime();
        lastSentAtMs = 0L;
        lastMapSentAtMs = 0L;
        initialDistanceMeters = 0;
        currentSpeedKmh = 0f;
        highestSpeedKmh = 0f;
        cruisingSpeedKmh = 0f;
        currentLocation = null;
        ++mapGeneration;
        if (mapEnabled) {
            sendEmptyMap();
        }
    }

    /** 到达目的地：下发到达态，清空小地图，3 秒后回到巡航速度表。 */
    private synchronized void finish() {
        if (finished || !started) {
            return;
        }
        started = false;
        finished = true;
        ++mapGeneration;
        long usedMillis = Math.max(0L, SystemClock.elapsedRealtime() - startedAtMs);
        float usedHours = usedMillis / 3_600_000f;
        float averageSpeed = usedHours > 0f
                ? initialDistanceMeters / 1000f / usedHours
                : 0f;
        sink.setState(arrivedData(usedMillis, averageSpeed));
        if (mapEnabled) {
            sendEmptyMap();
        }
        phoneSpeedTracker.start();
        mainHandler.removeCallbacks(enterCruisingStateTask);
        mainHandler.postDelayed(enterCruisingStateTask, ARRIVAL_DISPLAY_DURATION_MS);
    }

    private synchronized void close() {
        closed = true;
        mainHandler.removeCallbacks(enterCruisingStateTask);
        phoneSpeedTracker.stop();
        ++mapGeneration;
        mapExecutor.shutdownNow();
        roadRepository.close();
    }

    /**
     * 导航信息刷新：下发导航文字快照，并按 1 秒节流触发小地图。
     *
     * @param iconBytes 转向图字节，为 null 表示图标未变化（不覆盖远端图标）
     * @param path      当前导航路径，用于投影前方路线
     */
    private synchronized void onNaviInfoUpdated(NaviInfo info,
                                                @Nullable byte[] iconBytes,
                                                @Nullable AMapNaviPath path) {
        if (info == null || finished || !started) {
            return;
        }
        initialDistanceMeters = Math.max(initialDistanceMeters, info.getPathRetainDistance());

        long now = SystemClock.elapsedRealtime();
        if (iconBytes == null && now - lastSentAtMs < MIN_UPDATE_INTERVAL_MS) {
            return;
        }
        lastSentAtMs = now;

        sink.setState(activeData(info, iconBytes));
        sendMiniMap(path, now);
    }

    private synchronized void enterCruisingStateAfterArrival() {
        if (closed || started || !finished) {
            return;
        }
        if (sink.setState(idleData(NavTextFormatter.formatSpeed(cruisingSpeedKmh)))) {
            finished = false;
            lastCruisingSentAtMs = SystemClock.elapsedRealtime();
        }
    }

    private synchronized void onPhoneSpeedChanged(float speedKmh) {
        cruisingSpeedKmh = Math.max(0f, speedKmh);
        if (closed || !viewOpened || started || finished) {
            return;
        }
        long now = SystemClock.elapsedRealtime();
        if (now - lastCruisingSentAtMs < CRUISING_UPDATE_INTERVAL_MS) {
            return;
        }
        if (sink.setState(idleData(NavTextFormatter.formatSpeed(cruisingSpeedKmh)))) {
            lastCruisingSentAtMs = now;
        }
    }

    private void sendMiniMap(@Nullable AMapNaviPath path, long now) {
        if (currentLocation == null || currentLocation.getCoord() == null
                || path == null || path.getCoordList() == null
                || closed || !mapEnabled || mapTaskRunning
                || now - lastMapSentAtMs < MIN_MAP_UPDATE_INTERVAL_MS) {
            return;
        }
        NaviLatLng location = new NaviLatLng(
                currentLocation.getCoord().getLatitude(),
                currentLocation.getCoord().getLongitude());
        List<NaviLatLng> routeCoordinates = new ArrayList<>(path.getCoordList());
        List<RoadRepository.Road> roads = roadRepository.roadsNear(location);
        int generation = mapGeneration;
        mapTaskRunning = true;
        lastMapSentAtMs = now;
        try {
            mapExecutor.execute(() -> encodeAndSendMiniMap(
                    routeCoordinates,
                    location,
                    roads,
                    generation));
        } catch (RejectedExecutionException error) {
            mapTaskRunning = false;
            lastMapSentAtMs = 0L;
        }
    }

    private void encodeAndSendMiniMap(List<NaviLatLng> routeCoordinates,
                                      NaviLatLng location,
                                      List<RoadRepository.Road> roads,
                                      int generation) {
        NavigationMiniMapEncoder.Frame frame = null;
        try {
            NaviLatLng prefetchCenter = NavigationMiniMapEncoder.findPointAhead(
                    routeCoordinates,
                    location,
                    ROAD_PREFETCH_DISTANCE_METERS);
            if (prefetchCenter != null) {
                roadRepository.requestAround(prefetchCenter);
            }
            frame = NavigationMiniMapEncoder.encode(routeCoordinates, location, roads);
        } catch (RuntimeException error) {
            Log.w(TAG, "navigation map encoding failed", error);
        }
        final NavigationMiniMapEncoder.Frame encodedFrame = frame;
        synchronized (this) {
            if (encodedFrame != null && !closed && started && !finished
                    && generation == mapGeneration) {
                if (!sink.setMap(mapData(
                        encodedFrame.positionX,
                        encodedFrame.positionY,
                        encodedFrame.segments))) {
                    lastMapSentAtMs = 0L;
                }
            }
            mapTaskRunning = false;
        }
    }

    private void sendEmptyMap() {
        sink.setMap(mapData(MAP_POSITION_NONE, MAP_POSITION_NONE, new int[0][]));
    }

    @Nullable
    private static byte[] encodeTurnIcon(@Nullable Bitmap turnIcon) {
        if (turnIcon == null) {
            return null;
        }
        try {
            return VNUtils.encodeBmpBytesFromChannel(turnIcon, 48, 48, VNConstant.ColorChannel.G);
        } catch (Exception e) {
            e.printStackTrace();
            return null;
        }
    }

    private static Map<String, Object> idleData(String speed) {
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("state", 0);
        data.put("speed", speed);
        return data;
    }

    private Map<String, Object> activeData(NaviInfo info, @Nullable byte[] iconBytes) {
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("state", 1);
        data.put("mode", NAV_MODE_DRIVER);
        data.put("speed", NavTextFormatter.formatSpeed(currentSpeedKmh));
        data.put("remainingDistance", NavTextFormatter.formatDistance(info.getPathRetainDistance()));
        data.put("remainingTime", NavTextFormatter.formatTimeFromSeconds(info.getPathRetainTime()));
        data.put("arrivalTime", formatArrivalTime(info.getPathRetainTime()));
        data.put("maneuverDistance", NavTextFormatter.formatDistance(info.getCurStepRetainDistance()));
        data.put("roadName", formatRoadName(info.getNextRoadName()));
        if (iconBytes != null) {
            data.put("iconBytes", iconBytes);
        }
        return data;
    }

    private Map<String, Object> arrivedData(long usedMillis, float averageSpeed) {
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("state", 2);
        data.put("mode", NAV_MODE_DRIVER);
        data.put("distance", NavTextFormatter.formatDistance(initialDistanceMeters));
        data.put("usedTime", NavTextFormatter.formatTimeFromSeconds((int) (usedMillis / 1000L)));
        data.put("averageSpeed", NavTextFormatter.formatSpeed(averageSpeed));
        data.put("highestSpeed", NavTextFormatter.formatSpeed(highestSpeedKmh));
        return data;
    }

    private static Map<String, Object> mapData(int positionX, int positionY, int[][] segments) {
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("positionX", positionX);
        data.put("positionY", positionY);
        data.put("segments", segments == null ? new int[0][] : segments);
        return data;
    }

    private static String formatRoadName(@Nullable String roadName) {
        if (roadName == null || roadName.trim().isEmpty()) {
            return "--";
        }
        return roadName;
    }

    private static String formatArrivalTime(int remainingSeconds) {
        long arrivalMillis = System.currentTimeMillis()
                + Math.max(0, remainingSeconds) * 1000L;
        return new SimpleDateFormat("HH:mm", Locale.US).format(new Date(arrivalMillis));
    }
}
