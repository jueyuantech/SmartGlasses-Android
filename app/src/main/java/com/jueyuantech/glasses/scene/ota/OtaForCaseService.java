package com.jueyuantech.glasses.scene.ota;

import android.annotation.SuppressLint;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.IBinder;
import android.os.SystemClock;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.app.NotificationCompat;
import androidx.core.content.ContextCompat;

import com.jueyuantech.glasses.R;

import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.zip.CRC32;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * 眼镜盒自身 OTA（self_ota）前台服务。
 */
public class OtaForCaseService extends Service {
    private interface EventMatcher {
        boolean matches(@NonNull JSONObject event);
    }

    public static final String ACTION_CONNECT = "com.jueyuantech.glasses.action.BOX_SELF_OTA_CONNECT";
    public static final String ACTION_DISCONNECT = "com.jueyuantech.glasses.action.BOX_SELF_OTA_DISCONNECT";
    public static final String ACTION_QUERY_STATUS = "com.jueyuantech.glasses.action.BOX_SELF_OTA_QUERY_STATUS";
    public static final String ACTION_UPLOAD_QUERY = "com.jueyuantech.glasses.action.BOX_SELF_OTA_UPLOAD_QUERY";
    public static final String ACTION_UPLOAD_START = "com.jueyuantech.glasses.action.BOX_SELF_OTA_UPLOAD_START";
    public static final String ACTION_UPLOAD_STOP = "com.jueyuantech.glasses.action.BOX_SELF_OTA_UPLOAD_STOP";
    public static final String ACTION_UPLOAD_PAUSE = "com.jueyuantech.glasses.action.BOX_SELF_OTA_UPLOAD_PAUSE";
    public static final String ACTION_UPLOAD_RESUME_MEM = "com.jueyuantech.glasses.action.BOX_SELF_OTA_UPLOAD_RESUME_MEM";
    public static final String ACTION_UPLOAD_RESUME_QUERY = "com.jueyuantech.glasses.action.BOX_SELF_OTA_UPLOAD_RESUME_QUERY";
    public static final String ACTION_SELF_OTA_STATUS = "com.jueyuantech.glasses.action.BOX_SELF_OTA_STATUS";
    public static final String ACTION_SELF_OTA_START = "com.jueyuantech.glasses.action.BOX_SELF_OTA_START";
    public static final String ACTION_RUN_ALL = "com.jueyuantech.glasses.action.BOX_SELF_OTA_RUN_ALL";

    public static final String EXTRA_DEVICE_ADDRESS = "extra_device_address";
    public static final String EXTRA_DEVICE_NAME = "extra_device_name";
    public static final String EXTRA_FIRMWARE_PATH = "extra_firmware_path";
    public static final String EXTRA_ASSET_NAME = "extra_asset_name";
    /**
     * 本地固件包测试：{h6_case_main_v1.01_3cde573_20260829_split_bin.zip}（assets 下）
     */
    private static final String ASSET_FILE_NAME = "h6_case_main_v1.01_3cde573_20260829_split_bin.zip";
    private static final String NOTIFICATION_CHANNEL_ID = "box_self_ota_channel";
    private static final String NOTIFICATION_CHANNEL_NAME = "Box Self OTA";
    private static final int FOREGROUND_ID = 10087;
    private static final int UPLOAD_ACK_EVERY = 8;
    private static final long CONNECT_TIMEOUT_MS = 15_000L;
    private static final long WRITE_TIMEOUT_MS = 8_000L;
    private static final long RESPONSE_TIMEOUT_MS = 10_000L;
    private static final long SELF_OTA_TIMEOUT_MS = 15 * 60_000L;

    private final ExecutorService sessionExecutor = Executors.newSingleThreadExecutor();
    private final LinkedBlockingQueue<JSONObject> eventQueue = new LinkedBlockingQueue<>();
    private final AtomicBoolean stopRequested = new AtomicBoolean(false);

    @Nullable
    private volatile Future<?> runningFuture;
    @Nullable
    private volatile CaseBleGattClient caseBleGattClient;
    private volatile String connectedDeviceAddress = "";
    @Nullable
    private volatile java.util.concurrent.CountDownLatch readyLatch;

    @Nullable
    private NotificationManager notificationManager;
    @Nullable
    private NotificationCompat.Builder notificationBuilder;

    private volatile String pendingError = "";
    private volatile String disconnectReason = "";
    private volatile long currentUploadSize;
    private volatile long uploadStartElapsedMs;
    @Nullable
    private volatile String configuredFirmwarePath;
    @Nullable
    private volatile String configuredAssetName = ASSET_FILE_NAME;

    private final AtomicBoolean uploadStopFlag = new AtomicBoolean(false);
    private final AtomicBoolean uploadPausedFlag = new AtomicBoolean(false);
    private final AtomicReference<Future<?>> uploadFutureRef = new AtomicReference<>(null);
    private volatile long uploadNextOffset = 0L;
    private volatile int uploadNextSeq = 0;

    // ---------------------------------------------------------------------
    // 静态入口
    // ---------------------------------------------------------------------
    public static void start(@NonNull Context context, @NonNull String address, @NonNull String name) {
        Intent intent = new Intent(context, OtaForCaseService.class);
        intent.setAction(ACTION_CONNECT);
        intent.putExtra(EXTRA_DEVICE_ADDRESS, address);
        intent.putExtra(EXTRA_DEVICE_NAME, name);
        ContextCompat.startForegroundService(context, intent);
    }

    public static void stop(@NonNull Context context) {
        Intent intent = new Intent(context, OtaForCaseService.class);
        intent.setAction(ACTION_DISCONNECT);
        ContextCompat.startForegroundService(context, intent);
    }

    public static void sendAction(@NonNull Context context, @NonNull String action) {
        Intent intent = new Intent(context, OtaForCaseService.class);
        intent.setAction(action);
        ContextCompat.startForegroundService(context, intent);
    }

    public static void sendAction(@NonNull Context context, @NonNull String action,
                                  @Nullable String address, @Nullable String name) {
        Intent intent = new Intent(context, OtaForCaseService.class);
        intent.setAction(action);
        if (address != null) intent.putExtra(EXTRA_DEVICE_ADDRESS, address);
        if (name != null) intent.putExtra(EXTRA_DEVICE_NAME, name);
        ContextCompat.startForegroundService(context, intent);
    }

    public static void sendAction(@NonNull Context context, @NonNull String action,
                                  @Nullable String address, @Nullable String name,
                                  @Nullable String firmwarePath, @Nullable String assetName) {
        Intent intent = new Intent(context, OtaForCaseService.class);
        intent.setAction(action);
        if (address != null) intent.putExtra(EXTRA_DEVICE_ADDRESS, address);
        if (name != null) intent.putExtra(EXTRA_DEVICE_NAME, name);
        if (firmwarePath != null) intent.putExtra(EXTRA_FIRMWARE_PATH, firmwarePath);
        if (assetName != null) intent.putExtra(EXTRA_ASSET_NAME, assetName);
        ContextCompat.startForegroundService(context, intent);
    }

    // ---------------------------------------------------------------------
    // Service 生命周期
    // ---------------------------------------------------------------------
    @Nullable
    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    @Override
    public void onCreate() {
        super.onCreate();
        notificationManager = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
        ensureForeground("欢迎使用SmartGlasses");
        OtaForCaseStore.getInstance().setServiceRunning(true);
        OtaForCaseStore.getInstance().markIdle("Service created (idle)");
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent == null || intent.getAction() == null) {
            return START_NOT_STICKY;
        }
        String action = intent.getAction();
        OtaForCaseStore store = OtaForCaseStore.getInstance();
        store.appendLog("[Action] " + simpleActionName(action));
        configureFirmwareSource(intent.getStringExtra(EXTRA_FIRMWARE_PATH),
                intent.getStringExtra(EXTRA_ASSET_NAME));

        if (ACTION_DISCONNECT.equals(action)) {
            disconnectAndShutdown("User requested disconnect");
            return START_NOT_STICKY;
        }

        switch (action) {
            case ACTION_CONNECT: {
                String deviceAddress = intent.getStringExtra(EXTRA_DEVICE_ADDRESS);
                String deviceName = intent.getStringExtra(EXTRA_DEVICE_NAME);
                if (deviceAddress == null || deviceAddress.isEmpty()) {
                    store.setError("Missing device address for CONNECT");
                    break;
                }
                if (deviceName == null || deviceName.isEmpty()) deviceName = deviceAddress;
                final String fn = deviceName;
                prepareForNewSessionStart();
                submitAsync(() -> handleConnect(fn, deviceAddress));
                break;
            }
            case ACTION_QUERY_STATUS:
                submitAsync(this::handleQueryStatus);
                break;
            case ACTION_UPLOAD_QUERY:
                submitAsync(this::handleUploadQuery);
                break;
            case ACTION_UPLOAD_START:
                submitAsync(this::handleUploadStart);
                break;
            case ACTION_UPLOAD_PAUSE:
                handleUploadPause();
                break;
            case ACTION_UPLOAD_RESUME_MEM:
                submitAsync(this::handleUploadResumeMemory);
                break;
            case ACTION_UPLOAD_RESUME_QUERY:
                submitAsync(this::handleUploadResumeQuery);
                break;
            case ACTION_UPLOAD_STOP:
                handleUploadStop();
                break;
            case ACTION_SELF_OTA_STATUS:
                submitAsync(this::handleSelfOtaStatus);
                break;
            case ACTION_SELF_OTA_START:
                submitAsync(this::handleSelfOtaStart);
                break;
            case ACTION_RUN_ALL: {
                String deviceAddress = intent.getStringExtra(EXTRA_DEVICE_ADDRESS);
                String deviceName = intent.getStringExtra(EXTRA_DEVICE_NAME);
                if (deviceAddress == null || deviceAddress.isEmpty()) {
                    store.setError("Missing device address for RUN_ALL");
                    break;
                }
                if (deviceName == null || deviceName.isEmpty()) deviceName = deviceAddress;
                final String fn = deviceName;
                prepareForNewSessionStart();
                submitAsync(() -> handleRunAll(fn, deviceAddress));
                break;
            }
            default:
                store.appendLog("Unknown action: " + action);
                break;
        }
        return START_STICKY;
    }

    @Override
    public void onDestroy() {
        disconnectAndShutdown("Service destroyed");
        sessionExecutor.shutdown();
        super.onDestroy();
    }

    private String simpleActionName(@NonNull String action) {
        int idx = action.lastIndexOf('.');
        return idx >= 0 ? action.substring(idx + 1) : action;
    }

    private void submitAsync(@NonNull Runnable runnable) {
        runningFuture = sessionExecutor.submit(() -> {
            try {
                runnable.run();
            } catch (Throwable t) {
                String msg = t.getMessage() == null ? t.getClass().getSimpleName() : t.getMessage();
                OtaForCaseStore.getInstance().appendLog("[AsyncTask] Exception: " + msg);
                OtaForCaseStore.getInstance().setError(msg);
            }
        });
    }

    private void disconnectAndShutdown(@NonNull String reason) {
        stopRequested.set(true);
        uploadStopFlag.set(true);
        uploadPausedFlag.set(false);
        pendingError = "";
        disconnectReason = reason;
        configuredFirmwarePath = null;
        configuredAssetName = ASSET_FILE_NAME;
        eventQueue.offer(new JSONObject());
        closeGattClient();
        OtaForCaseStore.getInstance().markIdle(reason);
        OtaForCaseStore.getInstance().setServiceRunning(false);
        stopSelf();
    }

    private void prepareForNewSessionStart() {
        stopRequested.set(false);
        uploadStopFlag.set(false);
        uploadPausedFlag.set(false);
        pendingError = "";
        disconnectReason = "";
        eventQueue.clear();
    }

    // ---------------------------------------------------------------------
    // 连接
    // ---------------------------------------------------------------------
    private void handleConnect(@NonNull String deviceName, @NonNull String deviceAddress) {
        OtaForCaseStore store = OtaForCaseStore.getInstance();
        try {
            File firmware = resolveFirmwareSourceFile();
            String assetName = firmware.getName();
            String versionName = stripExtension(assetName);
            store.beginSession(deviceName, deviceAddress, assetName, versionName);
            store.appendLog("Firmware package ready: " + assetName
                    + " size=" + firmware.length());
            ensureForeground("Connected");
            connectAndAwaitReady(deviceName, deviceAddress);
            store.updateStage("Connected", "GATT ready");
            updateNotificationContent("已连接");
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            store.setError("Interrupted during connect");
        } catch (Exception error) {
            String message = error.getMessage() == null ? error.getClass().getSimpleName() : error.getMessage();
            store.setError(message);
        }
    }

    @SuppressLint("MissingPermission")
    private void connectAndAwaitReady(@NonNull String deviceName, @NonNull String deviceAddress) throws Exception {
        final OtaForCaseStore store = OtaForCaseStore.getInstance();
        // 复用已就绪的同设备连接，避免盒子单连接冲突导致新连接 CCCD 写入失败
        CaseBleGattClient existing = caseBleGattClient;
        if (existing != null && existing.isReady() && deviceAddress.equals(connectedDeviceAddress)) {
            store.setConnected(true, "Connected to " + deviceName);
            store.appendLog("Reuse existing GATT connection");
            updateNotificationContent("已连接");
            return;
        }
        // 换设备或连接不可用：先关闭旧连接再新建
        if (existing != null) {
            try {
                existing.close();
            } catch (Exception ignore) {
            }
            caseBleGattClient = null;
        }
        connectedDeviceAddress = "";
        readyLatch = new java.util.concurrent.CountDownLatch(1);
        caseBleGattClient = new CaseBleGattClient(this, new CaseBleGattClient.Listener() {
            @Override
            public void onReady() {
                store.setConnected(true, "Connected to " + deviceName);
                store.appendLog("GATT ready");
                updateNotificationContent("已连接");
                java.util.concurrent.CountDownLatch latch = readyLatch;
                if (latch != null) latch.countDown();
            }

            @Override
            public void onDisconnected(@NonNull String reason) {
                disconnectReason = reason;
                store.setConnected(false, reason);
                store.appendLog("Disconnected: " + reason);
                JSONObject stopEvent = new JSONObject();
                try {
                    stopEvent.put("_disconnect", reason);
                } catch (Exception ignore) {
                }
                eventQueue.offer(stopEvent);
                java.util.concurrent.CountDownLatch latch = readyLatch;
                if (latch != null) latch.countDown();
            }

            @Override
            public void onEvent(@NonNull JSONObject payload, @NonNull String raw) {
                store.appendRxLog(raw);
                handleIncomingEvent(payload);
                eventQueue.offer(payload);
            }

            @Override
            public void onError(@NonNull String error) {
                pendingError = error;
                store.appendLog("BLE error: " + error);
                JSONObject stopEvent = new JSONObject();
                try {
                    stopEvent.put("_error", error);
                } catch (Exception ignore) {
                }
                eventQueue.offer(stopEvent);
                java.util.concurrent.CountDownLatch latch = readyLatch;
                if (latch != null) latch.countDown();
            }
        });
        store.updateStage("Connecting", "Connecting to " + deviceName);
        updateNotificationContent("连接中");
        caseBleGattClient.connect(deviceAddress);
        java.util.concurrent.CountDownLatch latch = readyLatch;
        if (latch == null || !latch.await(CONNECT_TIMEOUT_MS, TimeUnit.MILLISECONDS)) {
            throw new IOException("Connect timeout");
        }
        if (!pendingError.isEmpty()) throw new IOException(pendingError);
        if (!disconnectReason.isEmpty() && (caseBleGattClient == null || !caseBleGattClient.isReady())) {
            throw new IOException(disconnectReason);
        }
        connectedDeviceAddress = deviceAddress;
    }

    // ---------------------------------------------------------------------
    // 查询
    // ---------------------------------------------------------------------
    private void handleQueryStatus() {
        try {
            queryVersionOnly();
            queryBoxOnly();
            querySelfOtaStatusOnly();
        } catch (Exception e) {
            OtaForCaseStore.getInstance().setError(e.getMessage() == null
                    ? e.getClass().getSimpleName() : e.getMessage());
        }
    }

    private void queryVersionOnly() throws Exception {
        OtaForCaseStore store = OtaForCaseStore.getInstance();
        store.appendLog("Query status/version");
        JSONObject command = new JSONObject();
        command.put("cmd", "status");
        command.put("action", "version");
        JSONObject result = sendCommandAndAwaitWithReadFallback(command,
                event -> "status".equals(event.optString("cmd"))
                        && event.optBoolean("success")
                        && "version".equals(event.optString("section")),
                RESPONSE_TIMEOUT_MS, "status version");
        store.updateBoxVersionInfo(
                result.optString("box_fw_version"),
                result.optString("project_name"),
                result.optString("idf_version"));
        store.appendLog("Version info ready: fw=" + result.optString("box_fw_version"));
    }

    private void queryBoxOnly() throws Exception {
        OtaForCaseStore store = OtaForCaseStore.getInstance();
        store.appendLog("Query status/box");
        JSONObject command = new JSONObject();
        command.put("cmd", "status");
        command.put("action", "box");
        JSONObject result = sendCommandAndAwaitWithReadFallback(command,
                event -> "status".equals(event.optString("cmd"))
                        && event.optBoolean("success")
                        && "box".equals(event.optString("section")),
                RESPONSE_TIMEOUT_MS, "status box");
        applyBoxStatus(result);
        store.appendLog("Box info ready: battery="
                + (result.has("soc") ? result.optInt("soc", -1) : result.optInt("box_battery", -1)) + "%");
    }

    private void querySelfOtaStatusOnly() throws Exception {
        OtaForCaseStore store = OtaForCaseStore.getInstance();
        store.appendLog("Query self_ota status");
        JSONObject command = new JSONObject();
        command.put("cmd", "self_ota");
        command.put("action", "status");
        JSONObject result = sendCommandAndAwaitWithReadFallback(command,
                event -> "self_ota".equals(event.optString("cmd"))
                        && event.optBoolean("success")
                        && "status".equals(event.optString("action")),
                RESPONSE_TIMEOUT_MS, "self_ota status");
        boolean active = result.optBoolean("active", false);
        store.updateSelfOtaStatus(active);
        store.appendLog("self_ota status ready: active=" + active);
    }

    private void handleSelfOtaStatus() {
        try {
            querySelfOtaStatusOnly();
        } catch (Exception e) {
            OtaForCaseStore.getInstance().setError(e.getMessage() == null
                    ? e.getClass().getSimpleName() : e.getMessage());
        }
    }

    // ---------------------------------------------------------------------
    // 固件解析（zip → 主 bin；或直接 bin）
    // ---------------------------------------------------------------------
    private void handleUploadQuery() {
        try {
            queryUploadOnly();
        } catch (Exception e) {
            OtaForCaseStore.getInstance().setError(e.getMessage() == null
                    ? e.getClass().getSimpleName() : e.getMessage());
        }
    }

    private void queryUploadOnly() throws Exception {
        OtaForCaseStore store = OtaForCaseStore.getInstance();
        store.appendLog("Query upload (format=bin)");
        JSONObject command = new JSONObject();
        command.put("cmd", "upload");
        command.put("action", "query");
        command.put("format", "bin");
        JSONObject result = sendCommandAndAwaitWithReadFallback(command,
                event -> "upload".equals(event.optString("cmd"))
                        && event.optBoolean("success")
                        && "query".equals(event.optString("action")),
                RESPONSE_TIMEOUT_MS, "upload query");
        long received = result.optLong("received", -1L);
        long nextOffset = result.has("next_offset")
                ? result.optLong("next_offset", -1L)
                : received;
        store.appendLog("Upload query ready: received=" + received + " next_offset=" + nextOffset);
    }

    private void handleUploadStart() {
        try {
            String upToDate = checkFirmwareUpToDate();
            if (upToDate != null) {
                OtaForCaseStore.getInstance().appendLog(upToDate);
                OtaForCaseStore.getInstance().setError(upToDate);
                return;
            }
            File binFile = resolveTargetBin();
            OtaForCaseStore.getInstance().setFirmwareBin(binFile.getName(), binFile.length());
            currentUploadSize = binFile.length();
            uploadStopFlag.set(false);
            uploadPausedFlag.set(false);
            uploadNextOffset = 0L;
            uploadNextSeq = 0;
            OtaForCaseStore.getInstance().updateUploadRuntimeState(false, false, 0L, 0, "starting");
            startBinUpload(binFile.length(), false);
            OtaForCaseStore.getInstance().updateUploadRuntimeState(true, false, 0L, 0, "running");
            Future<?> f = sessionExecutor.submit(() -> {
                try {
                    uploadFile(binFile, 0L, 0);
                    waitForUploadComplete();
                    OtaForCaseStore.getInstance().updateUploadRuntimeState(
                            false, false, binFile.length(), uploadNextSeq, "complete");
                    OtaForCaseStore.getInstance().appendLog("bin upload complete, ready for self_ota start");
                } catch (Throwable t) {
                    handleUploadTaskException(t);
                }
            });
            uploadFutureRef.set(f);
        } catch (Exception e) {
            String msg = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
            OtaForCaseStore.getInstance().setError(msg);
        }
    }

    /**
     * Pause：仅APP本地标记，不下发任何命令；盒端保留已接收缓存
     */
    private void handleUploadPause() {
        if (!OtaForCaseStore.getInstance().getSnapshot().uploadSessionActive) {
            OtaForCaseStore.getInstance().appendLog("Pause ignored: no upload session active");
            return;
        }
        uploadPausedFlag.set(true);
        OtaForCaseStore store = OtaForCaseStore.getInstance();
        store.appendLog("Upload pause requested【APP‑local only，NO box pause cmd】");
        store.updateUploadRuntimeState(true, true, uploadNextOffset, uploadNextSeq, "pausing");
    }

    /**
     * 内存续传 ：用于BLE未断开，只是APP主动暂停；断连后禁止使用
     * 直接复用内存中的 offset/seq，不查询盒子。BLE 断连后禁止使用
     */
    private void handleUploadResumeMemory() {
        OtaForCaseStore store = OtaForCaseStore.getInstance();
        OtaForCaseStore.Snapshot snap = store.getSnapshot();
        if (!snap.uploadSessionActive || !snap.uploadPaused) {
            store.setError("Resume-Memory: 当前没有可续传的已暂停会话 (请先开始上传再暂停)");
            return;
        }
        if (uploadNextOffset <= 0) {
            store.setError("Resume-Memory: 内存中没有有效断点 (offset=" + uploadNextOffset + ")");
            return;
        }
        try {
            File binFile = resolveTargetBin();
            uploadPausedFlag.set(false);
            uploadStopFlag.set(false);
            store.updateUploadRuntimeState(true, false, uploadNextOffset, uploadNextSeq, "resume-memory");
            Future<?> f = sessionExecutor.submit(() -> {
                try {
                    uploadFile(binFile, uploadNextOffset, uploadNextSeq);
                    waitForUploadComplete();
                    store.updateUploadRuntimeState(false, false, binFile.length(), uploadNextSeq, "complete");
                    store.appendLog("Upload(memory resume) complete");
                } catch (Throwable t) {
                    handleUploadTaskException(t);
                }
            });
            uploadFutureRef.set(f);
        } catch (Exception e) {
            store.setError(e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage());
        }
    }

    /**
     * Resume-Query（续传，断连重连/暂停后均可）：
     * 以盒子端实际状态为准 —— 先 query 拿 next_offset，再 start(resume=true, format=bin)。
     * 盒子端有已上传的残留数据即可续传。
     */
    private void handleUploadResumeQuery() {
        OtaForCaseStore store = OtaForCaseStore.getInstance();
        try {
            // 1) 查询盒子当前已收数据（received / next_offset）
            JSONObject queryResult = queryUploadOnlyInner();
            long boxNextOffset = queryResult.optLong("next_offset", -1L);
            if (boxNextOffset < 0) {
                boxNextOffset = queryResult.optLong("received", 0L);
            }
            store.appendLog("Resume-Query: box next_offset=" + boxNextOffset);

            // 2) 校验盒子端是否真有可续传数据
            File binFile = resolveTargetBin();
            long totalSize = binFile.length();
            if (boxNextOffset <= 0) {
                store.setError("Resume-Query: 盒端无已上传数据 (next_offset=0)，请用【开始上传】从头开始");
                return;
            }
            if (boxNextOffset >= totalSize) {
                store.appendLog("Resume-Query: 盒端已收到完整固件 (" + boxNextOffset
                        + " bytes)，无需续传，可直接点【开始盒子升级】");
                store.updateUploadRuntimeState(false, false, boxNextOffset, 0, "complete");
                return;
            }

            // 3) 下发 upload start resume=true，盒子内部 seek 到 next_offset
            uploadPausedFlag.set(false);
            uploadStopFlag.set(false);
            uploadNextOffset = boxNextOffset;
            uploadNextSeq = 0;
            JSONObject started = startBinUpload(totalSize, true);
            long resumeOffsetRaw = started.optLong("next_offset", boxNextOffset);
            final long resumeOffset = resumeOffsetRaw < 0 ? boxNextOffset : resumeOffsetRaw;
            uploadNextOffset = resumeOffset;
            store.updateUploadRuntimeState(true, false, resumeOffset, 0, "resume-query");

            // 4) 从 resumeOffset 继续发包
            Future<?> f = sessionExecutor.submit(() -> {
                try {
                    uploadFile(binFile, resumeOffset, 0);
                    waitForUploadComplete();
                    store.updateUploadRuntimeState(false, false, totalSize, uploadNextSeq, "complete");
                    store.appendLog("Upload(query-resume) complete");
                } catch (Throwable t) {
                    handleUploadTaskException(t);
                }
            });
            uploadFutureRef.set(f);
        } catch (Exception e) {
            String msg = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
            store.setError(msg);
        }
    }

    private JSONObject queryUploadOnlyInner() throws Exception {
        OtaForCaseStore store = OtaForCaseStore.getInstance();
        store.appendLog("Query upload (format=bin) for resume‑query");
        JSONObject command = new JSONObject();
        command.put("cmd", "upload");
        command.put("action", "query");
        command.put("format", "bin");
        JSONObject result = sendCommandAndAwaitWithReadFallback(command,
                event -> "upload".equals(event.optString("cmd"))
                        && event.optBoolean("success")
                        && "query".equals(event.optString("action")),
                RESPONSE_TIMEOUT_MS, "upload query(resume‑query)");
        long received = result.optLong("received", -1L);
        long nextOffset = result.has("next_offset")
                ? result.optLong("next_offset", -1L)
                : received;
        store.appendLog("Upload query(resume‑query) ready: received=" + received + " next_offset=" + nextOffset);
        return result;
    }

    private void handleUploadTaskException(Throwable t) {
        OtaForCaseStore store = OtaForCaseStore.getInstance();
        if (uploadStopFlag.get()) {
            store.appendLog("Upload stopped by user");
            store.updateUploadRuntimeState(false, false, uploadNextOffset, uploadNextSeq, "stopped");
        } else if (uploadPausedFlag.get()) {
            store.appendLog("Upload paused at offset=" + uploadNextOffset + " seq=" + uploadNextSeq);
            store.updateUploadRuntimeState(true, true, uploadNextOffset, uploadNextSeq, "paused");
        } else {
            String msg = t.getMessage() == null ? t.getClass().getSimpleName() : t.getMessage();
            store.appendLog("Upload failed: " + msg);
            store.updateUploadRuntimeState(false, false, uploadNextOffset, uploadNextSeq, "error");
            store.setError(msg);
        }
    }

    private void handleUploadStop() {
        uploadStopFlag.set(true);
        OtaForCaseStore store = OtaForCaseStore.getInstance();
        store.appendLog("Upload stop requested; sending abort to box...");
        store.updateUploadRuntimeState(false, false, uploadNextOffset, uploadNextSeq, "stopping");
        eventQueue.offer(new JSONObject());
        sendUploadAbortBestEffortAsync();
    }

    // ---------------------------------------------------------------------
    // self_ota 控制
    // ---------------------------------------------------------------------
    private void handleSelfOtaStart() {
        try {
            startSelfOta();
            waitForSelfOtaTerminal();
            OtaForCaseStore.getInstance().setCompleted("Box self OTA finished (box rebooting)");
        } catch (Exception e) {
            String msg = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
            OtaForCaseStore.getInstance().setError(msg);
        }
    }

    private void startSelfOta() throws Exception {
        OtaForCaseStore store = OtaForCaseStore.getInstance();
        store.appendLog("Start box self OTA");
        JSONObject command = new JSONObject();
        command.put("cmd", "self_ota");
        command.put("action", "start");
        sendCommandAndAwaitWithReadFallback(command,
                event -> "self_ota".equals(event.optString("cmd"))
                        && event.optBoolean("success")
                        && "start".equals(event.optString("action")),
                RESPONSE_TIMEOUT_MS, "self_ota start");
        store.appendLog("self_ota start accepted by box");
    }

    private void waitForSelfOtaTerminal() throws Exception {
        JSONObject terminal = waitForEvent(event -> "self_ota".equals(event.optString("event"))
                        && isTerminalSelfOtaState(event.optString("state")),
                SELF_OTA_TIMEOUT_MS, "self_ota");
        String state = terminal.optString("state");
        if ("failed".equals(state)) {
            throw new IOException("self_ota failed: " + terminal.optString("error"));
        }
        OtaForCaseStore.getInstance().appendLog("self_ota terminal state: " + state);
    }

    private boolean isTerminalSelfOtaState(@NonNull String state) {
        return "done".equals(state) || "rebooting".equals(state) || "failed".equals(state);
    }

    // ---------------------------------------------------------------------
    // 一键全自动
    // ---------------------------------------------------------------------
    private void handleRunAll(@NonNull String deviceName, @NonNull String deviceAddress) {
        OtaForCaseStore store = OtaForCaseStore.getInstance();
        try {
            File firmware = resolveFirmwareSourceFile();
            String assetName = firmware.getName();
            String versionName = stripExtension(assetName);
            store.beginSession(deviceName, deviceAddress, assetName, versionName);
            store.appendLog("Firmware package ready: " + assetName + " size=" + firmware.length());
            connectAndAwaitReady(deviceName, deviceAddress);
            store.updateStage("Connected", "GATT ready");
            queryVersionOnly();
            queryBoxOnly();
            querySelfOtaStatusOnly();
            if (store.getSnapshot().selfOtaActive) {
                throw new IOException("self_ota already active on box; wait for it to finish");
            }
            String upToDate = checkFirmwareUpToDate();
            if (upToDate != null) {
                throw new IOException(upToDate);
            }
            File binFile = resolveTargetBin();
            store.setFirmwareBin(binFile.getName(), binFile.length());
            store.appendLog("Target bin: " + binFile.getName() + " size=" + binFile.length());
            currentUploadSize = binFile.length();
            startBinUpload(binFile.length(), false);
            uploadFile(binFile, 0L, 0);
            waitForUploadComplete();
            store.appendLog("bin upload complete; starting self_ota...");
            startSelfOta();
            waitForSelfOtaTerminal();
            store.setCompleted("Box self OTA completed (box will reboot)");
            updateNotificationContent("完成");
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            store.setError("Interrupted during self OTA");
        } catch (Exception error) {
            String message = error.getMessage() == null ? error.getClass().getSimpleName() : error.getMessage();
            store.setError(message);
            updateNotificationContent("失败");
        }
    }

    // ---------------------------------------------------------------------
    // 上传（format=bin）
    // ---------------------------------------------------------------------
    private JSONObject startBinUpload(long fileSize, boolean resume) throws Exception {
        uploadStartElapsedMs = SystemClock.elapsedRealtime();
        publishUploadProgress(0L, "Upload start (format=bin)");
        updateNotificationContent("升级中...");
        JSONObject command = new JSONObject();
        command.put("cmd", "upload");
        command.put("action", "start");
        command.put("format", "bin");
        command.put("ack_every", UPLOAD_ACK_EVERY);
        command.put("size", fileSize);
        if (resume) {
            command.put("resume", true);
        }
        return sendCommandAndAwaitWithReadFallback(command,
                event -> ("upload".equals(event.optString("cmd"))
                        && event.optBoolean("success")
                        && ("started".equals(event.optString("action"))
                        || "complete".equals(event.optString("action"))))
                        || ("upload_progress".equals(event.optString("event"))
                        && event.optLong("received", -1L) >= 0L
                        && event.optLong("total", fileSize) == fileSize),
                RESPONSE_TIMEOUT_MS, "upload start(bin)");
    }

    private void uploadFile(@NonNull File file, long startOffset, int startSeq) throws Exception {
        CaseBleGattClient gattClient = requireGattClient();
        long fileLength = file.length();
        if (startOffset > fileLength) {
            throw new IOException("Resume offset " + startOffset + " exceeds file size " + fileLength);
        }
        int payloadSize = gattClient.getRecommendedUploadPayloadSize();
        int ackWindow = Math.max(1, UPLOAD_ACK_EVERY);
        OtaForCaseStore store = OtaForCaseStore.getInstance();
        store.appendLog("Upload tuned: mtu=" + gattClient.getNegotiatedMtu()
                + " payload=" + payloadSize
                + " ackEvery=" + ackWindow
                + " startOffset=" + startOffset);
        final int batchLogCapacity = Math.max(ackWindow, 8);
        final ArrayList<String> batchLogs = new ArrayList<>(batchLogCapacity);
        long lastProgressPublishMs = 0L;
        try (InputStream inputStream = new FileInputStream(file)) {
            if (startOffset > 0) {
                long skipped = inputStream.skip(startOffset);
                if (skipped != startOffset) {
                    throw new IOException("Failed to skip to offset " + startOffset + " (skipped " + skipped + ")");
                }
            }
            byte[] payloadBuffer = new byte[payloadSize];
            int seq = startSeq;
            long offset = startOffset;
            int sentSinceAck = 0;
            int read;
            while ((read = inputStream.read(payloadBuffer)) != -1) {
                if (uploadStopFlag.get()) {
                    store.appendLog("Upload stop flag set; breaking send loop at offset=" + offset);
                    throw new InterruptedException("Stopped");
                }
                if (uploadPausedFlag.get()) {
                    // 暂停：立即退出上传任务并释放单线程 executor，断点已由 uploadNextOffset/uploadNextSeq 同步保存
                    store.appendLog("Upload paused at offset=" + offset + " seq=" + seq + " (thread released)");
                    throw new InterruptedException("Paused at offset=" + offset + " seq=" + seq);
                }
                byte[] packet = buildPacket(payloadBuffer, read, offset, seq);
                if (!gattClient.writeData(packet, WRITE_TIMEOUT_MS)) {
                    throw new IOException("Write upload packet failed at seq=" + seq + " offset=" + offset);
                }
                int crcDisplay = packetCrcTrailer(packet);
                batchLogs.add(String.format(Locale.US,
                        "→ TX DATA seq=%d offset=%d len=%d crc32=0x%08X",
                        seq, offset, read, crcDisplay));
                offset += read;
                seq++;
                sentSinceAck++;
                uploadNextOffset = offset;
                uploadNextSeq = seq;
                long now = SystemClock.elapsedRealtime();
                if (now - lastProgressPublishMs >= 500L || offset >= fileLength) {
                    publishUploadProgress(offset, "Sending " + offset + "/" + fileLength);
                    lastProgressPublishMs = now;
                }
                if (sentSinceAck >= ackWindow || offset >= fileLength) {
                    if (!batchLogs.isEmpty()) {
                        store.appendLogsBatch(batchLogs);
                        batchLogs.clear();
                    }
                    int expectedSeq = seq - 1;
                    JSONObject ack = waitForEvent(event -> "upload".equals(event.optString("cmd"))
                            && event.optBoolean("success")
                            && "ack".equals(event.optString("action"))
                            && event.optInt("seq", -1) == expectedSeq, RESPONSE_TIMEOUT_MS, "upload ack");
                    long received = ack.optLong("received", offset);
                    offset = received;
                    uploadNextOffset = offset;
                    publishUploadProgress(offset, "Ack seq=" + ack.optInt("seq", -1) + ", received=" + offset);
                    sentSinceAck = 0;
                }
            }
        } finally {
            if (!batchLogs.isEmpty()) {
                try {
                    store.appendLogsBatch(batchLogs);
                } catch (Exception ignore) {
                }
                batchLogs.clear();
            }
        }
    }

    private void waitForUploadComplete() throws Exception {
        JSONObject complete = waitForEvent(event -> "upload".equals(event.optString("cmd"))
                && event.optBoolean("success")
                && "complete".equals(event.optString("action")), RESPONSE_TIMEOUT_MS, "upload complete");
        publishUploadProgress(currentUploadSize, "Upload complete (" + complete.optInt("size", 0) + " bytes)");
    }


    @NonNull
    private JSONObject sendCommandAndAwaitWithReadFallback(@NonNull JSONObject command,
                                                           @NonNull EventMatcher matcher,
                                                           long timeoutMs,
                                                           @NonNull String operation) throws Exception {
        try {
            return sendCommandAndAwait(command, matcher, timeoutMs, operation);
        } catch (IOException error) {
            String msg = error.getMessage() == null ? "" : error.getMessage();
            if (!msg.endsWith(" timeout")) {
                throw error;
            }
            JSONObject fallback = tryReadLastEventForMatcher(matcher, operation);
            if (fallback != null) {
                return fallback;
            }
            throw error;
        }
    }

    @Nullable
    private JSONObject tryReadLastEventForMatcher(@NonNull EventMatcher matcher,
                                                  @NonNull String operation) {
        OtaForCaseStore store = OtaForCaseStore.getInstance();
        CaseBleGattClient gattClient;
        try {
            gattClient = requireGattClient();
        } catch (Exception e) {
            return null;
        }
        store.appendLog("Notify timeout, fallback to read last event...");
        long deadline = SystemClock.uptimeMillis() + 1200L;
        while (SystemClock.uptimeMillis() < deadline) {
            String raw = gattClient.readLastEventRaw(1500L);
            if (raw != null && !raw.isEmpty()) {
                try {
                    JSONObject payload = new JSONObject(raw);
                    store.appendRxLog(raw);
                    handleIncomingEvent(payload);
                    eventQueue.offer(payload);
                    if (matcher.matches(payload)) {
                        store.appendLog("Fallback read matched: " + operation);
                        return payload;
                    }
                } catch (Exception ignore) {
                }
            }
            SystemClock.sleep(120L);
        }
        return null;
    }

    @NonNull
    private JSONObject sendCommandAndAwait(@NonNull JSONObject command,
                                           @NonNull EventMatcher matcher,
                                           long timeoutMs,
                                           @NonNull String operation) throws Exception {
        OtaForCaseStore store = OtaForCaseStore.getInstance();
        CaseBleGattClient gattClient = requireGattClient();
        store.appendTxLog(command.toString());
        if (!gattClient.writeCommand(command.toString(), WRITE_TIMEOUT_MS)) {
            throw new IOException("Failed to write " + operation);
        }
        return waitForEvent(matcher, timeoutMs, operation);
    }

    @NonNull
    private JSONObject waitForEvent(@NonNull EventMatcher matcher, long timeoutMs, @NonNull String operation) throws Exception {
        long deadline = System.currentTimeMillis() + timeoutMs;
        while (System.currentTimeMillis() < deadline) {
            if (stopRequested.get()) throw new InterruptedException("Stopped");
            if (uploadStopFlag.get() && operation.startsWith("upload")) {
                throw new InterruptedException("Upload stopped");
            }
            if (!pendingError.isEmpty()) throw new IOException(pendingError);
            long remainMs = Math.max(100L, deadline - System.currentTimeMillis());
            JSONObject event = eventQueue.poll(Math.min(remainMs, 1000L), TimeUnit.MILLISECONDS);
            if (event == null) continue;
            if (event.has("_disconnect"))
                throw new IOException(event.optString("_disconnect", "Disconnected"));
            if (event.has("_error")) throw new IOException(event.optString("_error", "BLE error"));
            if (isFailureEvent(event)) throw new IOException(extractErrorMessage(event));
            if (matcher.matches(event)) return event;
        }
        throw new IOException(operation + " timeout");
    }

    private boolean isFailureEvent(@NonNull JSONObject event) {
        if (event.has("success") && !event.optBoolean("success", true)) return true;
        return "self_ota".equals(event.optString("event")) && "failed".equals(event.optString("state"));
    }

    @NonNull
    private String extractErrorMessage(@NonNull JSONObject event) {
        String error = event.optString("error");
        if (!error.isEmpty()) return error;
        String cmd = event.optString("cmd");
        if (!cmd.isEmpty()) return cmd + " failed";
        String eventName = event.optString("event");
        if (!eventName.isEmpty()) return eventName + " failed";
        return "Unknown OTA error";
    }

    private void handleIncomingEvent(@NonNull JSONObject payload) {
        OtaForCaseStore store = OtaForCaseStore.getInstance();
        String cmd = payload.optString("cmd");
        String event = payload.optString("event");
        if ("upload".equals(cmd)) {
            String action = payload.optString("action");
            if ("ack".equals(action)) {
                publishUploadProgress(payload.optLong("received", 0L),
                        "Ack seq=" + payload.optInt("seq", -1) + ", received=" + payload.optLong("received", 0L));
            } else if ("started".equals(action)) {
                publishUploadProgress(0L, "Upload session started (offset=" + payload.optLong("next_offset", 0L) + ")");
            } else if ("complete".equals(action)) {
                publishUploadProgress(currentUploadSize, "Upload command completed");
            } else if ("aborted".equals(action)) {
                store.appendLog("Upload aborted by box");
                store.updateUploadRuntimeState(false, false, uploadNextOffset, uploadNextSeq, "aborted");
            } else if ("query".equals(action) && payload.optBoolean("success")) {
                long received = payload.optLong("received", -1L);
                store.appendLog("Upload query (event): format=" + payload.optString("format")
                        + " received=" + received);
            }
            return;
        }
        if ("upload_progress".equals(event)) {
            long received = payload.optLong("received", 0L);
            publishUploadProgress(received, "Upload progress " + payload.optInt("progress", 0) + "%");
            return;
        }
        if ("self_ota".equals(event)) {
            String state = payload.optString("state");
            String error = payload.optString("error");
            store.appendLog("self_ota event: state=" + state
                    + (error.isEmpty() ? "" : " error=" + error)
                    + (payload.has("written") ? " written=" + payload.optLong("written") : "")
                    + (payload.has("total") ? " total=" + payload.optLong("total") : ""));
            store.updateSelfOtaEvent(state,
                    payload.optLong("written", -1L),
                    payload.optLong("total", -1L),
                    payload.optString("target"),
                    error);
            if ("failed".equals(state)) {
                store.setError("self_ota failed: " + error);
            }
            return;
        }
        if ("status".equals(cmd)) {
            String section = payload.optString("section");
            if ("version".equals(section)) {
                store.updateBoxVersionInfo(
                        payload.optString("box_fw_version"),
                        payload.optString("project_name"),
                        payload.optString("idf_version"));
            } else if ("box".equals(section)) {
                applyBoxStatus(payload);
            }
        }
    }

    private void applyBoxStatus(@NonNull JSONObject payload) {
        OtaForCaseStore store = OtaForCaseStore.getInstance();
        int battery = payload.has("soc")
                ? payload.optInt("soc", -1)
                : payload.optInt("box_battery", -1);
        boolean charging = payload.optBoolean("charging",
                payload.optBoolean("box_charging", false));
        store.updateBoxStatusInfo(
                battery,
                charging,
                payload.optString("case_state"),
                payload.optString("ota"),
                payload.optInt("ota_state_raw", -1));
    }

    // ---------------------------------------------------------------------
    // 固件文件解析
    // ---------------------------------------------------------------------
    private void configureFirmwareSource(@Nullable String firmwarePath, @Nullable String assetName) {
        if (firmwarePath != null) {
            configuredFirmwarePath = firmwarePath;
        }
        if (assetName != null && !assetName.isEmpty()) {
            configuredAssetName = assetName;
        }
        if (configuredAssetName == null || configuredAssetName.isEmpty()) {
            configuredAssetName = ASSET_FILE_NAME;
        }
    }

    @NonNull
    private File resolveFirmwareSourceFile() throws IOException {
        String firmwarePath = configuredFirmwarePath;
        if (firmwarePath != null && !firmwarePath.isEmpty()) {
            File file = new File(firmwarePath);
            if (!file.exists() || !file.isFile() || !file.canRead()) {
                throw new IOException("Firmware file unavailable: " + firmwarePath);
            }
            return file;
        }
        String assetName = resolveAssetFileName();
        if (assetName == null) {
            assetName = ASSET_FILE_NAME;
        }
        configuredAssetName = assetName;
        return copyAssetToWorkingFile(assetName);
    }

    @Nullable
    private String resolveAssetFileName() {
        try {
            String[] assets = getAssets().list("");
            if (assets == null) return null;
            for (String file : assets) {
                if (file.toLowerCase(Locale.US).endsWith(".zip")) return file;
            }
        } catch (Exception ignore) {
        }
        return null;
    }

    @NonNull
    private File copyAssetToWorkingFile(@NonNull String assetName) throws IOException {
        File workDir = new File(getFilesDir(), "box_self_ota");
        if (!workDir.exists() && !workDir.mkdirs()) {
            throw new IOException("Failed to create ota work dir");
        }
        File targetFile = new File(workDir, assetName);
        try (InputStream inputStream = getAssets().open(assetName);
             FileOutputStream outputStream = new FileOutputStream(targetFile, false)) {
            byte[] buffer = new byte[8192];
            int read;
            while ((read = inputStream.read(buffer)) != -1) {
                outputStream.write(buffer, 0, read);
            }
            outputStream.flush();
        }
        return targetFile;
    }

    /**
     * 解析出要上传的 bin 文件：
     * - 若固件源本身是 .bin → 直接用
     * - 若固件源是 .zip → 解包出主 bin（优先 h6_case.bin，其次 *_case.bin，兜底取最大 .bin）
     */
    @NonNull
    private File resolveTargetBin() throws IOException {
        File source = resolveFirmwareSourceFile();
        String lowerName = source.getName().toLowerCase(Locale.US);
        if (lowerName.endsWith(".bin")) {
            OtaForCaseStore.getInstance().appendLog("Firmware is already a .bin: " + source.getName());
            return source;
        }
        if (!lowerName.endsWith(".zip")) {
            throw new IOException("Unsupported firmware format: " + source.getName()
                    + " (expect .zip or .bin)");
        }
        String targetBin = pickTargetBinName(source);
        File workDir = new File(getFilesDir(), "box_self_ota");
        if (!workDir.exists() && !workDir.mkdirs()) {
            throw new IOException("Failed to create ota work dir");
        }
        File out = new File(workDir, targetBin);
        try (ZipInputStream zis = new ZipInputStream(new FileInputStream(source));
             FileOutputStream fos = new FileOutputStream(out, false)) {
            ZipEntry entry;
            boolean found = false;
            while ((entry = zis.getNextEntry()) != null) {
                if (entry.isDirectory()) continue;
                if (targetBin.equals(entry.getName())) {
                    found = true;
                    byte[] buffer = new byte[16384];
                    int n;
                    while ((n = zis.read(buffer)) != -1) {
                        fos.write(buffer, 0, n);
                    }
                    fos.flush();
                    break;
                }
            }
            if (!found) {
                throw new IOException("Target bin " + targetBin + " not found in zip");
            }
        }
        OtaForCaseStore.getInstance().appendLog("Extracted bin from zip: " + targetBin
                + " size=" + out.length());
        return out;
    }

    @NonNull
    private String pickTargetBinName(@NonNull File zipFile) throws IOException {
        final ArrayList<String> candidates = new ArrayList<>();
        long largestSize = -1L;
        String largestName = null;
        try (ZipInputStream zis = new ZipInputStream(new FileInputStream(zipFile))) {
            ZipEntry entry;
            while ((entry = zis.getNextEntry()) != null) {
                if (entry.isDirectory()) continue;
                String name = entry.getName();
                String lower = name.toLowerCase(Locale.US);
                if (!lower.endsWith(".bin")) continue;
                if (lower.contains("bootloader")
                        || lower.contains("partition-table")
                        || lower.contains("ota_data_initial")) {
                    continue;
                }
                candidates.add(name);
                if (entry.getSize() > largestSize) {
                    largestSize = entry.getSize();
                    largestName = name;
                }
            }
        }
        if (candidates.isEmpty()) {
            throw new IOException("No flashable .bin found in zip (need h6_case.bin / app image)");
        }
        for (String c : candidates) {
            if ("h6_case.bin".equalsIgnoreCase(c)) return c;
        }
        for (String c : candidates) {
            String lower = c.toLowerCase(Locale.US);
            if (lower.endsWith("_case.bin") || lower.endsWith("case.bin")) return c;
        }
        return largestName == null ? candidates.get(0) : largestName;
    }


    private void sendUploadAbortBestEffortAsync() {
        Thread thread = new Thread(() -> {
            try {
                CaseBleGattClient gattClient = requireGattClient();
                JSONObject command = new JSONObject();
                command.put("cmd", "upload");
                command.put("action", "abort");
                OtaForCaseStore.getInstance().appendTxLog(command.toString());
                boolean sent = gattClient.writeCommand(command.toString(), WRITE_TIMEOUT_MS);
                if (sent) {
                    OtaForCaseStore.getInstance().appendLog("Upload abort command sent");
                } else {
                    OtaForCaseStore.getInstance().appendLog("Upload abort command failed to send");
                }
            } catch (Exception error) {
                String msg = error.getMessage() == null ? error.getClass().getSimpleName() : error.getMessage();
                OtaForCaseStore.getInstance().appendLog("Upload abort command failed: " + msg);
            }
        }, "box-self-ota-abort");
        thread.setDaemon(true);
        thread.start();
    }

    private void closeGattClient() {
        CaseBleGattClient gattClient = caseBleGattClient;
        caseBleGattClient = null;
        if (gattClient != null) gattClient.close();
        readyLatch = null;
    }

    @NonNull
    private CaseBleGattClient requireGattClient() throws IOException {
        CaseBleGattClient gattClient = caseBleGattClient;
        if (gattClient == null || !gattClient.isReady()) {
            throw new IOException(getString(R.string.ota_ble_gatt_client_not_ready));
        }
        return gattClient;
    }

    @NonNull
    private byte[] buildPacket(@NonNull byte[] payloadBuffer, int payloadLength, long offset, int seq) {
        CRC32 crc32 = new CRC32();
        crc32.update(payloadBuffer, 0, payloadLength);
        ByteBuffer byteBuffer = ByteBuffer.allocate(12 + payloadLength).order(ByteOrder.LITTLE_ENDIAN);
        byteBuffer.putInt((int) (offset & 0xFFFFFFFFL));
        byteBuffer.putShort((short) seq);
        byteBuffer.putShort((short) payloadLength);
        byteBuffer.putInt((int) crc32.getValue());
        byteBuffer.put(payloadBuffer, 0, payloadLength);
        return byteBuffer.array();
    }

    private int packetCrcTrailer(@NonNull byte[] packet) {
        if (packet.length < 12) return 0;
        return ByteBuffer.wrap(packet, 8, 4).order(ByteOrder.LITTLE_ENDIAN).getInt() & 0xFFFFFFFF;
    }

    @NonNull
    private String stripExtension(@NonNull String fileName) {
        int dotIndex = fileName.lastIndexOf('.');
        return dotIndex > 0 ? fileName.substring(0, dotIndex) : fileName;
    }

    /**
     * 从字符串中提取版本号核心（如 "V1.01-2-g0be7ee2" → "1.01-2"，
     * "h6_case_main_v1.01-2_3cde573_20260829_split_bin" → "1.01-2"，
     * "h6_case_main_v1.01_3cde573" → "1.01"）。
     * 提取不到返回空串。
     */
    @NonNull
    private static String extractVersionCore(@Nullable String raw) {
        if (raw == null) return "";
        java.util.regex.Matcher m = java.util.regex.Pattern
                .compile("(?i)(?:^|[^\\d])(\\d+\\.\\d+(?:\\.\\d+)*(?:-[0-9a-z]+)?)")
                .matcher(raw);
        return m.find() ? m.group(1) : "";
    }

    /**
     * 判断盒子当前安装版本是否已等于待上传固件版本。
     * 规则：分别提取盒端 box_fw_version 与待上传固件名的版本号核心
     * （如 "1.01-2"），二者相等即认为已是最新版本。
     * @return null = 可上传；非 null = 提示文案（阻止上传）
     */
    @Nullable
    private String checkFirmwareUpToDate() {
        OtaForCaseStore.Snapshot snap = OtaForCaseStore.getInstance().getSnapshot();
        String boxCore = extractVersionCore(snap.boxFwVersion);
        String fwCore = extractVersionCore(snap.firmwareVersion);
        if (boxCore.isEmpty() || fwCore.isEmpty()) {
            return null; // 任一端版本未知（未查询到/文件名无版本号），不做拦截
        }
        if (fwCore.equalsIgnoreCase(boxCore)) {
            return "当前已是最新版本 (box=" + snap.boxFwVersion + ")，无需重复升级";
        }
        return null;
    }

    // ---------------------------------------------------------------------
    // 前台通知
    // ---------------------------------------------------------------------
    private void ensureForeground(@NonNull String contentText) {
        Intent activityIntent = new Intent(this, OtaForCaseTestActivity.class);
        PendingIntent pendingIntent = PendingIntent.getActivity(
                this, 0, activityIntent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        if (notificationManager != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationChannel channel = notificationManager.getNotificationChannel(NOTIFICATION_CHANNEL_ID);
            if (channel == null) {
                channel = new NotificationChannel(NOTIFICATION_CHANNEL_ID, NOTIFICATION_CHANNEL_NAME, NotificationManager.IMPORTANCE_LOW);
                notificationManager.createNotificationChannel(channel);
            }
        }
        notificationBuilder = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                ? new NotificationCompat.Builder(this, NOTIFICATION_CHANNEL_ID)
                : new NotificationCompat.Builder(this);
        notificationBuilder.setContentTitle("OTA眼镜盒");
        notificationBuilder.setContentText(contentText);
        notificationBuilder.setSmallIcon(R.mipmap.ic_launcher);
        notificationBuilder.setOngoing(true);
        notificationBuilder.setContentIntent(pendingIntent);
        Notification notification = notificationBuilder.build();
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(FOREGROUND_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE);
        } else {
            startForeground(FOREGROUND_ID, notification);
        }
    }

    private void updateNotificationContent(@NonNull String contentText) {
        if (notificationBuilder == null || notificationManager == null) {
            ensureForeground(contentText);
            return;
        }
        notificationBuilder.setContentText(contentText);
        notificationManager.notify(FOREGROUND_ID, notificationBuilder.build());
    }

    private void publishUploadProgress(long transferredBytes, @NonNull String detail) {
        long totalBytes = Math.max(0L, currentUploadSize);
        long clampedTransferred = totalBytes > 0L ? Math.min(transferredBytes, totalBytes) : Math.max(0L, transferredBytes);
        long elapsedMs = uploadStartElapsedMs > 0L ? Math.max(0L, SystemClock.elapsedRealtime() - uploadStartElapsedMs) : 0L;
        long speedBytesPerSec = elapsedMs > 0L ? (clampedTransferred * 1000L) / elapsedMs : 0L;
        long etaMs = (speedBytesPerSec > 0L && totalBytes > clampedTransferred)
                ? ((totalBytes - clampedTransferred) * 1000L) / speedBytesPerSec
                : -1L;
        int progress = totalBytes == 0L ? 0 : (int) Math.min(100L, (clampedTransferred * 100L) / totalBytes);
        OtaForCaseStore.getInstance().updateUploadProgress(
                progress, clampedTransferred, totalBytes,
                speedBytesPerSec, elapsedMs, etaMs, detail);
    }
}
