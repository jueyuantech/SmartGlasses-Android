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
import android.text.TextUtils;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.app.NotificationCompat;
import androidx.core.content.ContextCompat;

import com.jueyuantech.glasses.R;

import org.json.JSONObject;

import java.io.File;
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

public class OtaByCaseService extends Service {
    private interface EventMatcher {
        boolean matches(@NonNull JSONObject event);
    }

    public static final String ACTION_CONNECT = "com.jueyuantech.glasses.action.OTA_CONNECT";
    public static final String ACTION_DISCONNECT = "com.jueyuantech.glasses.action.OTA_DISCONNECT";
    public static final String ACTION_QUERY_VERSION = "com.jueyuantech.glasses.action.OTA_QUERY_VERSION";
    public static final String ACTION_QUERY_BOX = "com.jueyuantech.glasses.action.OTA_QUERY_BOX";
    public static final String ACTION_QUERY_NAND = "com.jueyuantech.glasses.action.OTA_QUERY_NAND";
    public static final String ACTION_QUERY_LEFT = "com.jueyuantech.glasses.action.OTA_QUERY_LEFT";
    public static final String ACTION_QUERY_RIGHT = "com.jueyuantech.glasses.action.OTA_QUERY_RIGHT";
    public static final String ACTION_QUERY_LEFT_BT_ADDR = "com.jueyuantech.glasses.action.OTA_QUERY_LEFT_BT_ADDR";
    public static final String ACTION_QUERY_RIGHT_BT_ADDR = "com.jueyuantech.glasses.action.OTA_QUERY_RIGHT_BT_ADDR";
    public static final String ACTION_QUERY_ALL = "com.jueyuantech.glasses.action.OTA_QUERY_ALL";
    public static final String ACTION_UPLOAD_QUERY = "com.jueyuantech.glasses.action.OTA_UPLOAD_QUERY";
    public static final String ACTION_UPLOAD_START = "com.jueyuantech.glasses.action.OTA_UPLOAD_START";
    public static final String ACTION_UPLOAD_START_RESUME = "com.jueyuantech.glasses.action.OTA_UPLOAD_START_RESUME";
    public static final String ACTION_UPLOAD_PAUSE = "com.jueyuantech.glasses.action.OTA_UPLOAD_PAUSE";
    public static final String ACTION_UPLOAD_RESUME = "com.jueyuantech.glasses.action.OTA_UPLOAD_RESUME";
    public static final String ACTION_UPLOAD_STOP = "com.jueyuantech.glasses.action.OTA_UPLOAD_STOP";
    public static final String ACTION_OTA_ENTER_LEFT = "com.jueyuantech.glasses.action.OTA_ENTER_LEFT";
    public static final String ACTION_OTA_EXIT_LEFT = "com.jueyuantech.glasses.action.OTA_EXIT_LEFT";
    public static final String ACTION_OTA_ENTER_RIGHT = "com.jueyuantech.glasses.action.OTA_ENTER_RIGHT";
    public static final String ACTION_OTA_EXIT_RIGHT = "com.jueyuantech.glasses.action.OTA_EXIT_RIGHT";

    @Deprecated
    public static final String ACTION_START = "com.jueyuantech.glasses.action.OTA_BY_CASE_START";
    @Deprecated
    public static final String ACTION_STOP = "com.jueyuantech.glasses.action.OTA_BY_CASE_STOP";
    public static final String EXTRA_DEVICE_ADDRESS = "extra_device_address";
    public static final String EXTRA_DEVICE_NAME = "extra_device_name";
    public static final String EXTRA_FIRMWARE_PATH = "extra_firmware_path";
    public static final String EXTRA_ASSET_NAME = "extra_asset_name";

    private static final String ASSET_FILE_NAME = "ota_by_case.zip";
    private static final String NOTIFICATION_CHANNEL_ID = "ota_by_case_channel";
    private static final String NOTIFICATION_CHANNEL_NAME = "Ota By Case";
    private static final int FOREGROUND_ID = 10086;
    private static final int UPLOAD_ACK_EVERY = 8;
    private static final long CONNECT_TIMEOUT_MS = 15_000L;
    private static final long WRITE_TIMEOUT_MS = 8_000L;
    private static final long RESPONSE_TIMEOUT_MS = 10_000L;
    private static final long ZIP_PREPARE_TIMEOUT_MS = 120_000L;
    private static final long OTA_TIMEOUT_MS = 20 * 60_000L;

    private final ExecutorService sessionExecutor = Executors.newSingleThreadExecutor();
    private final LinkedBlockingQueue<JSONObject> eventQueue = new LinkedBlockingQueue<>();
    private final AtomicBoolean stopRequested = new AtomicBoolean(false);

    @Nullable
    private volatile Future<?> runningFuture;
    @Nullable
    private volatile CaseBleGattClient caseBleGattClient;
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

    private final AtomicBoolean uploadPausedFlag = new AtomicBoolean(false);
    private final AtomicBoolean uploadStopFlag = new AtomicBoolean(false);
    private final AtomicReference<Future<?>> uploadFutureRef = new AtomicReference<>(null);
    private volatile long uploadNextOffset = 0L;
    private volatile int uploadNextSeq = 0;

    public static void start(@NonNull Context context, @NonNull String address, @NonNull String name) {
        Intent intent = new Intent(context, OtaByCaseService.class);
        intent.setAction(ACTION_CONNECT);
        intent.putExtra(EXTRA_DEVICE_ADDRESS, address);
        intent.putExtra(EXTRA_DEVICE_NAME, name);
        ContextCompat.startForegroundService(context, intent);
    }

    public static void stop(@NonNull Context context) {
        Intent intent = new Intent(context, OtaByCaseService.class);
        intent.setAction(ACTION_DISCONNECT);
        ContextCompat.startForegroundService(context, intent);
    }

    public static void sendAction(@NonNull Context context, @NonNull String action) {
        Intent intent = new Intent(context, OtaByCaseService.class);
        intent.setAction(action);
        ContextCompat.startForegroundService(context, intent);
    }

    public static void sendAction(@NonNull Context context, @NonNull String action,
                                  @Nullable String address, @Nullable String name) {
        Intent intent = new Intent(context, OtaByCaseService.class);
        intent.setAction(action);
        if (address != null) intent.putExtra(EXTRA_DEVICE_ADDRESS, address);
        if (name != null) intent.putExtra(EXTRA_DEVICE_NAME, name);
        ContextCompat.startForegroundService(context, intent);
    }

    public static void sendAction(@NonNull Context context, @NonNull String action,
                                  @Nullable String address, @Nullable String name,
                                  @Nullable String firmwarePath, @Nullable String assetName) {
        Intent intent = new Intent(context, OtaByCaseService.class);
        intent.setAction(action);
        if (address != null) intent.putExtra(EXTRA_DEVICE_ADDRESS, address);
        if (name != null) intent.putExtra(EXTRA_DEVICE_NAME, name);
        if (firmwarePath != null) intent.putExtra(EXTRA_FIRMWARE_PATH, firmwarePath);
        if (assetName != null) intent.putExtra(EXTRA_ASSET_NAME, assetName);
        ContextCompat.startForegroundService(context, intent);
    }

    @Nullable
    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    @Override
    public void onCreate() {
        super.onCreate();
        notificationManager = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
        ensureForeground(getString(R.string.ota_notif_idle));
        CaseOtaStore.getInstance().setServiceRunning(true);
        CaseOtaStore.getInstance().markIdle("Service created (idle)");
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent == null || intent.getAction() == null) {
            return START_NOT_STICKY;
        }
        String action = intent.getAction();
        CaseOtaStore store = CaseOtaStore.getInstance();
        store.appendLog("[Action] " + simpleActionName(action));
        configureFirmwareSource(intent.getStringExtra(EXTRA_FIRMWARE_PATH), intent.getStringExtra(EXTRA_ASSET_NAME));

        if (ACTION_STOP.equals(action) || ACTION_DISCONNECT.equals(action)) {
            disconnectAndShutdown("User requested disconnect");
            return START_NOT_STICKY;
        }

        if (ACTION_START.equals(action)) {
            String deviceAddress = intent.getStringExtra(EXTRA_DEVICE_ADDRESS);
            String deviceName = intent.getStringExtra(EXTRA_DEVICE_NAME);
            if (deviceAddress != null && !deviceAddress.isEmpty()) {
                prepareForNewSessionStart();
                submitAsync(() -> handleLegacyAutoRun(deviceAddress, deviceName == null ? deviceAddress : deviceName));
            }
            return START_STICKY;
        }

        switch (action) {
            case ACTION_CONNECT: {
                String deviceAddress = intent.getStringExtra(EXTRA_DEVICE_ADDRESS);
                String deviceName = intent.getStringExtra(EXTRA_DEVICE_NAME);
                if (deviceAddress == null || deviceAddress.isEmpty()) {
                    store.setError(getString(R.string.ota_missing_device_address_for_connect));
                    break;
                }
                if (deviceName == null || deviceName.isEmpty()) deviceName = deviceAddress;
                final String fn = deviceName;
                prepareForNewSessionStart();
                submitAsync(() -> handleConnect(fn, deviceAddress));
                break;
            }
            case ACTION_QUERY_VERSION:
                submitAsync(this::handleQueryVersion);
                break;
            case ACTION_QUERY_BOX:
                submitAsync(this::handleQueryBox);
                break;
            case ACTION_QUERY_NAND:
                submitAsync(this::handleQueryNand);
                break;
            case ACTION_QUERY_LEFT:
                submitAsync(() -> handleQueryLeg(0, "left"));
                break;
            case ACTION_QUERY_RIGHT:
                submitAsync(() -> handleQueryLeg(1, "right"));
                break;
            case ACTION_QUERY_LEFT_BT_ADDR:
                submitAsync(() -> handleQueryLegBtAddr(0, "left_bt_addr"));
                break;
            case ACTION_QUERY_RIGHT_BT_ADDR:
                submitAsync(() -> handleQueryLegBtAddr(1, "right_bt_addr"));
                break;
            case ACTION_QUERY_ALL:
                submitAsync(() -> {
                    handleQueryVersion();
                    handleQueryBox();
                    handleQueryNand();
                    handleQueryLeg(0, "left");
                    handleQueryLeg(1, "right");
                });
                break;
            case ACTION_UPLOAD_QUERY:
                submitAsync(this::handleUploadQuery);
                break;
            case ACTION_UPLOAD_START:
                submitAsync(this::handleUploadStart);
                break;
            case ACTION_UPLOAD_START_RESUME:
                submitAsync(this::handleUploadStartResume);
                break;
            case ACTION_UPLOAD_PAUSE:
                handleUploadPause();
                break;
            case ACTION_UPLOAD_RESUME:
                handleUploadResume();
                break;
            case ACTION_UPLOAD_STOP:
                handleUploadStop();
                break;
            case ACTION_OTA_ENTER_LEFT:
                submitAsync(() -> handleOtaEnterExit(0, true));
                break;
            case ACTION_OTA_EXIT_LEFT:
                submitAsync(() -> handleOtaEnterExit(0, false));
                break;
            case ACTION_OTA_ENTER_RIGHT:
                submitAsync(() -> handleOtaEnterExit(1, true));
                break;
            case ACTION_OTA_EXIT_RIGHT:
                submitAsync(() -> handleOtaEnterExit(1, false));
                break;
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
        if (runningFuture != null && !runningFuture.isDone()) {
            CaseOtaStore.getInstance().appendLog("Previous async task still running, queued behind it");
        }
        runningFuture = sessionExecutor.submit(() -> {
            try {
                runnable.run();
            } catch (Throwable t) {
                String msg = t.getMessage() == null ? t.getClass().getSimpleName() : t.getMessage();
                CaseOtaStore.getInstance().appendLog("[AsyncTask] Exception: " + msg);
                CaseOtaStore.getInstance().setError(msg);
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
        sendBestEffortExitCommands();
        closeGattClient();
        CaseOtaStore.getInstance().markIdle(reason);
        CaseOtaStore.getInstance().setServiceRunning(false);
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

    // =========================================================================
    // Connect
    // =========================================================================
    private void handleConnect(@NonNull String deviceName, @NonNull String deviceAddress) {
        CaseOtaStore store = CaseOtaStore.getInstance();
        Thread.interrupted();
        try {
            String displayName;
            String versionName;
            long firmwareSize = 0L;
            boolean firmwareReady = true;
            try {
                File firmwareFile = resolveConfiguredFirmwareFile();
                displayName = firmwareFile.getName();
                versionName = stripExtension(displayName);
                firmwareSize = firmwareFile.length();
                store.appendLog("Firmware ready: " + displayName + " size=" + firmwareSize);
            } catch (IOException ignored) {
                displayName = "(battery-check)";
                versionName = "";
                firmwareReady = false;
                store.appendLog("No firmware configured; connecting in battery-check mode");
            }
            store.beginSession(deviceName, deviceAddress, displayName, versionName);
            ensureForeground(getString(R.string.ota_notif_connecting));
            if (firmwareReady) {
                currentUploadSize = firmwareSize;
            }
            connectAndAwaitReady(deviceName, deviceAddress);
            store.updateStage("Connected", "GATT ready");
            updateNotificationContent(getString(R.string.ota_notif_connected));
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            store.setError(getString(R.string.ota_interrupted_during_connect));
            updateNotificationContent(getString(R.string.ota_notif_failed));
        } catch (Exception error) {
            String message = error.getMessage() == null ? error.getClass().getSimpleName() : error.getMessage();
            store.setError(message);
            updateNotificationContent(getString(R.string.ota_notif_failed));
        }
    }

    @Deprecated
    private void handleLegacyAutoRun(@NonNull String deviceName, @NonNull String deviceAddress) {
        CaseOtaStore store = CaseOtaStore.getInstance();
        try {
            File assetFile = resolveConfiguredFirmwareFile();
            String displayName = assetFile.getName();
            String versionName = stripExtension(displayName);
            ensureForeground(getString(R.string.ota_notif_uploading));
            store.beginSession(deviceName, deviceAddress, displayName, versionName);
            currentUploadSize = assetFile.length();
            store.updateStage("Preparing", "Firmware ready: " + assetFile.getName());
            connectAndAwaitReady(deviceName, deviceAddress);
            queryCaseBasicInfo();
            startZipUpload(versionName, assetFile.length(), false, 0L);
            uploadFile(assetFile, 0L, 0);
            waitForUploadComplete();
            waitForZipPrepareDone();
            startLegOta(0);
            startLegOta(1);
            waitForTerminalOtaState();
            store.setCompleted(getString(R.string.ota_completed));
            updateNotificationContent(getString(R.string.ota_notif_completed));
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            store.setError(getString(R.string.ota_interrupted));
        } catch (Exception error) {
            String message = error.getMessage() == null ? error.getClass().getSimpleName() : error.getMessage();
            store.setError(message);
            updateNotificationContent(getString(R.string.ota_notif_failed));
        }
    }

    @SuppressLint("MissingPermission")
    private void connectAndAwaitReady(@NonNull String deviceName, @NonNull String deviceAddress) throws Exception {
        final CaseOtaStore store = CaseOtaStore.getInstance();
        readyLatch = new java.util.concurrent.CountDownLatch(1);
        caseBleGattClient = new CaseBleGattClient(this, new CaseBleGattClient.Listener() {
            @Override
            public void onReady() {
                store.setConnected(true, "Connected to " + deviceName);
                store.appendLog("GATT ready");
                updateNotificationContent(getString(R.string.ota_notif_connected));
                java.util.concurrent.CountDownLatch latch = readyLatch;
                if (latch != null) latch.countDown();
            }

            @Override
            public void onDisconnected(@NonNull String reason) {
                disconnectReason = reason;
                store.setConnected(false, reason);
                store.appendLog("Disconnected: " + reason);
                JSONObject stopEvent = new JSONObject();
                try { stopEvent.put("_disconnect", reason); } catch (Exception ignore) {}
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
                try { stopEvent.put("_error", error); } catch (Exception ignore) {}
                eventQueue.offer(stopEvent);
                java.util.concurrent.CountDownLatch latch = readyLatch;
                if (latch != null) latch.countDown();
            }
        });
        store.updateStage("Connecting", "Connecting to " + deviceName);
        updateNotificationContent(getString(R.string.ota_notif_connecting));
        caseBleGattClient.connect(deviceAddress);
        java.util.concurrent.CountDownLatch latch = readyLatch;
        if (latch == null || !latch.await(CONNECT_TIMEOUT_MS, TimeUnit.MILLISECONDS)) {
            throw new IOException(getString(R.string.ota_connect_timeout));
        }
        if (!pendingError.isEmpty()) throw new IOException(pendingError);
        if (!disconnectReason.isEmpty() && (caseBleGattClient == null || !caseBleGattClient.isReady())) {
            throw new IOException(disconnectReason);
        }
    }

    // =========================================================================
    // Query
    // =========================================================================
    private void handleQueryVersion() {
        try {
            queryVersionOnly();
        } catch (Exception e) {
            CaseOtaStore.getInstance().setError(e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage());
        }
    }

    private void handleQueryBox() {
        try {
            queryBoxOnly();
        } catch (Exception e) {
            CaseOtaStore.getInstance().setError(e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage());
        }
    }

    private void handleQueryNand() {
        try {
            queryNandOnly();
        } catch (Exception e) {
            CaseOtaStore.getInstance().setError(e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage());
        }
    }

    private void handleQueryLeg(int leg, @NonNull String action) {
        try {
            queryLegOnly(leg, action);
        } catch (Exception e) {
            CaseOtaStore.getInstance().setError(e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage());
        }
    }

    private void handleQueryLegBtAddr(int leg, @NonNull String action) {
        try {
            queryLegBtAddrOnly(leg, action);
        } catch (Exception e) {
            CaseOtaStore.getInstance().setError(e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage());
        }
    }

    private void handleUploadQuery() {
        try {
            queryUploadOnly();
        } catch (Exception e) {
            CaseOtaStore.getInstance().setError(e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage());
        }
    }

    private void queryCaseBasicInfo() throws Exception {
        queryVersionOnly();
        queryBoxOnly();
    }

    private void queryNandOnly() throws Exception {
        CaseOtaStore store = CaseOtaStore.getInstance();
        store.appendLog("Query status/nand");
        JSONObject cmd = new JSONObject();
        cmd.put("cmd", "status");
        cmd.put("action", "nand");
        JSONObject result = sendCommandAndAwaitWithReadFallback(cmd,
                event -> "status".equals(event.optString("cmd"))
                        && event.optBoolean("success")
                        && "nand".equals(event.optString("section")),
                RESPONSE_TIMEOUT_MS, "status nand");
        applyNandStatus(result);
        store.appendLog("NAND info ready: mounted=" + result.optBoolean("mounted")
                + " zip_version=" + result.optString("firmware_zip_version")
                + " zip_size=" + result.optLong("firmware_zip_size", -1L));
    }

    private void queryLegOnly(int leg, @NonNull String action) throws Exception {
        if (leg != 0 && leg != 1) throw new IllegalArgumentException("Leg must be 0 or 1");
        CaseOtaStore store = CaseOtaStore.getInstance();
        store.appendLog("Query status/" + action);
        JSONObject cmd = new JSONObject();
        cmd.put("cmd", "status");
        cmd.put("action", action);
        JSONObject result = sendCommandAndAwaitWithReadFallback(cmd,
                event -> "status".equals(event.optString("cmd"))
                        && event.optBoolean("success")
                        && action.equals(event.optString("section")),
                RESPONSE_TIMEOUT_MS, "status " + action);
        CaseOtaStore.getInstance().updateLegStatusInfo(leg,
                result.optBoolean("present", false),
                result.optBoolean("charging", false),
                result.has("battery") ? result.optInt("battery", -1) : -1,
                result.optString("state"),
                result.optString("real_id"),
                result.optString("fw_version"),
                result.optString("os_version"));
        store.appendLog("Leg " + leg + " info ready: present=" + result.optBoolean("present")
                + " battery=" + result.optInt("battery", -1) + "% state=" + result.optString("state"));
    }

    private void queryLegBtAddrOnly(int leg, @NonNull String action) throws Exception {
        if (leg != 0 && leg != 1) throw new IllegalArgumentException("Leg must be 0 or 1");
        CaseOtaStore store = CaseOtaStore.getInstance();
        store.appendLog("Query status/" + action);
        JSONObject cmd = new JSONObject();
        cmd.put("cmd", "status");
        cmd.put("action", action);
        JSONObject result = sendCommandAndAwaitWithReadFallback(cmd,
                event -> "status".equals(event.optString("cmd"))
                        && event.optBoolean("success")
                        && action.equals(event.optString("section")),
                RESPONSE_TIMEOUT_MS, "status " + action);
        CaseOtaStore.getInstance().updateLegBtAddressInfo(leg,
                result.optString("bt_address"),
                result.optString("ble_address"));
        store.appendLog("Leg " + leg + " address ready: bt=" + result.optString("bt_address")
                + " ble=" + result.optString("ble_address"));
    }

    private void queryUploadOnly() throws Exception {
        CaseOtaStore store = CaseOtaStore.getInstance();
        store.appendLog("Query upload (format=zip)");
        JSONObject cmd = new JSONObject();
        cmd.put("cmd", "upload");
        cmd.put("action", "query");
        cmd.put("format", "zip");
        JSONObject result = sendCommandAndAwaitWithReadFallback(cmd,
                event -> "upload".equals(event.optString("cmd"))
                        && event.optBoolean("success")
                        && "query".equals(event.optString("action")),
                RESPONSE_TIMEOUT_MS, "upload query");
        String format = result.optString("format", "zip");
        long received = result.optLong("received", -1L);
        long nextOffset = result.has("next_offset")
                ? result.optLong("next_offset", -1L)
                : received;
        CaseOtaStore.getInstance().updateUploadQueryInfo(format, received, nextOffset);
        store.appendLog("Upload query ready: format=" + format + " received=" + received + " next_offset=" + nextOffset);
    }

    private void queryVersionOnly() throws Exception {
        CaseOtaStore store = CaseOtaStore.getInstance();
        store.appendLog("Query status/version");
        JSONObject versionCommand = new JSONObject();
        versionCommand.put("cmd", "status");
        versionCommand.put("action", "version");
        JSONObject version = sendCommandAndAwaitWithReadFallback(versionCommand,
                event -> "status".equals(event.optString("cmd"))
                        && event.optBoolean("success")
                        && "version".equals(event.optString("section")),
                RESPONSE_TIMEOUT_MS, "status version");
        store.updateBoxVersionInfo(
                version.optString("box_fw_version"),
                version.optString("project_name"),
                version.optString("idf_version")
        );
        store.appendLog("Version info ready: fw=" + version.optString("box_fw_version"));
    }

    private void queryBoxOnly() throws Exception {
        CaseOtaStore store = CaseOtaStore.getInstance();
        store.appendLog("Query status/box");
        JSONObject boxCommand = new JSONObject();
        boxCommand.put("cmd", "status");
        boxCommand.put("action", "box");
        JSONObject box = sendCommandAndAwaitWithReadFallback(boxCommand,
                event -> "status".equals(event.optString("cmd"))
                        && event.optBoolean("success")
                        && "box".equals(event.optString("section")),
                RESPONSE_TIMEOUT_MS, "status box");
        applyBoxStatus(box);
        store.appendLog("Box info ready: battery=" + extractBoxBattery(box) + "%");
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
        CaseOtaStore store = CaseOtaStore.getInstance();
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

    // =========================================================================
    // Upload start / pause / resume / stop
    // =========================================================================
    private void handleUploadStart() {
        try {
            final File assetFile = resolveConfiguredFirmwareFile();
            currentUploadSize = assetFile.length();
            final String versionName = stripExtension(assetFile.getName());
            uploadPausedFlag.set(false);
            uploadStopFlag.set(false);
            uploadNextOffset = 0L;
            uploadNextSeq = 0;
            CaseOtaStore.getInstance().updateUploadRuntimeState(
                    false, false, 0L, 0, "starting");
            startZipUpload(versionName, assetFile.length(), false, 0L);
            CaseOtaStore.getInstance().updateUploadRuntimeState(
                    true, false, 0L, 0, "running");
            Future<?> f = sessionExecutor.submit(() -> {
                try {
                    uploadFile(assetFile, 0L, 0);
                    waitForUploadComplete();
                    CaseOtaStore.getInstance().updateUploadRuntimeState(
                            false, false,
                            assetFile.length(), uploadNextSeq, "complete");
                    CaseOtaStore.getInstance().updateZipPrepareState("waiting", "等待眼镜盒验证升级包...");
                    CaseOtaStore.getInstance().appendLog("Upload session finished, waiting for zip_prepare...");
                    waitForZipPrepareDoneAsync();
                } catch (Throwable t) {
                    CaseOtaStore store = CaseOtaStore.getInstance();
                    if (uploadStopFlag.get()) {
                        store.appendLog("Upload stopped by user");
                        store.updateUploadRuntimeState(false, false,
                                uploadNextOffset, uploadNextSeq, "stopped");
                    } else if (uploadPausedFlag.get()) {
                        store.appendLog("Upload paused at offset=" + uploadNextOffset + " seq=" + uploadNextSeq);
                        store.updateUploadRuntimeState(true, true,
                                uploadNextOffset, uploadNextSeq, "paused");
                    } else {
                        String msg = t.getMessage() == null ? t.getClass().getSimpleName() : t.getMessage();
                        store.appendLog("Upload failed: " + msg);
                        store.updateUploadRuntimeState(false, false,
                                uploadNextOffset, uploadNextSeq, "error");
                        store.setError(msg);
                    }
                }
            });
            uploadFutureRef.set(f);
        } catch (Exception e) {
            String msg = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
            CaseOtaStore.getInstance().setError(msg);
        }
    }

    private void handleUploadStartResume() {
        try {
            CaseOtaStore store = CaseOtaStore.getInstance();
            CaseOtaStore.Snapshot snap = store.getSnapshot();
            String versionName = snap.nandFirmwareZipVersion;
            long fileSize = snap.nandFirmwareZipSize;
            if (TextUtils.isEmpty(versionName) || fileSize <= 0L) {
                store.appendLog("Resume-Start requires prior NAND firmware info: click 'Get NAND' first (need version+size from box)");
                store.setError(getString(R.string.ota_nand_firmware_info_missing));
                return;
            }
            final File assetFile = resolveConfiguredFirmwareFile();
            final long localSize = assetFile.length();
            if (localSize != fileSize) {
                store.appendLog("Resume-Start warning: NAND reported size=" + fileSize
                        + " vs local asset size=" + localSize
                        + "; using NAND size as upload size per box expectation");
            }
            currentUploadSize = fileSize;
            uploadPausedFlag.set(false);
            uploadStopFlag.set(false);
            uploadNextOffset = 0L;
            uploadNextSeq = 0;
            store.updateUploadRuntimeState(false, false, 0L, 0, "starting(resume)");
            JSONObject startedResult = startZipUpload(versionName, fileSize, true, 0L);
            long resumeOffset = startedResult != null
                    ? startedResult.optLong("next_offset", startedResult.optLong("received", 0L))
                    : 0L;
            int resumeSeq = 0;
            uploadNextOffset = resumeOffset;
            uploadNextSeq = resumeSeq;
            final long finalResumeOffset = resumeOffset;
            final int finalResumeSeq = resumeSeq;
            store.updateUploadRuntimeState(true, false, resumeOffset, resumeSeq, "running(resume)");
            if (finalResumeOffset >= fileSize) {
                store.appendLog("Resume-Start: box reports file already complete at offset=" + finalResumeOffset
                        + "; skipping upload bytes and waiting for zip_prepare / complete");
                Future<?> f = sessionExecutor.submit(() -> {
                    try {
                        waitForUploadComplete();
                        CaseOtaStore store12 = CaseOtaStore.getInstance();
                        store12.updateUploadRuntimeState(false, false,
                                fileSize, 0, "complete(resume-skip)");
                        store12.updateZipPrepareState("waiting", "等待眼镜盒验证升级包(resume)...");
                        store12.appendLog("Resume-Start skip-upload done; waiting for zip_prepare...");
                        waitForZipPrepareDoneAsync();
                    } catch (Throwable t) {
                        if (t instanceof InterruptedException) {
                            Thread.currentThread().interrupt();
                            return;
                        }
                        String msg = t.getMessage() == null ? t.getClass().getSimpleName() : t.getMessage();
                        CaseOtaStore store12 = CaseOtaStore.getInstance();
                        store12.appendLog("Resume-Start skip-upload failed: " + msg);
                        store12.updateUploadRuntimeState(false, false,
                                uploadNextOffset, uploadNextSeq, "error");
                        store12.setError(msg);
                    }
                });
                uploadFutureRef.set(f);
            } else {
                Future<?> f = sessionExecutor.submit(() -> {
                    try {
                        uploadFile(assetFile, finalResumeOffset, finalResumeSeq);
                        waitForUploadComplete();
                        CaseOtaStore store12 = CaseOtaStore.getInstance();
                        store12.updateUploadRuntimeState(false, false,
                                fileSize, uploadNextSeq, "complete(resume)");
                        store12.updateZipPrepareState("waiting", "等待眼镜盒验证升级包(resume)...");
                        store12.appendLog("Resume-Start upload finished; waiting for zip_prepare...");
                        waitForZipPrepareDoneAsync();
                    } catch (Throwable t) {
                        if (t instanceof InterruptedException) {
                            Thread.currentThread().interrupt();
                            CaseOtaStore.getInstance().appendLog("Resume upload interrupted");
                            return;
                        }
                        CaseOtaStore store12 = CaseOtaStore.getInstance();
                        if (uploadStopFlag.get()) {
                            store12.appendLog("Resume upload stopped");
                            store12.updateUploadRuntimeState(false, false,
                                    uploadNextOffset, uploadNextSeq, "stopped");
                        } else if (uploadPausedFlag.get()) {
                            store12.appendLog("Resume upload paused at offset=" + uploadNextOffset + " seq=" + uploadNextSeq);
                            store12.updateUploadRuntimeState(true, true,
                                    uploadNextOffset, uploadNextSeq, "paused");
                        } else {
                            String msg = t.getMessage() == null ? t.getClass().getSimpleName() : t.getMessage();
                            store12.appendLog("Resume upload failed: " + msg);
                            store12.updateUploadRuntimeState(false, false,
                                    uploadNextOffset, uploadNextSeq, "error");
                            store12.setError(msg);
                        }
                    }
                });
                uploadFutureRef.set(f);
            }
        } catch (Exception e) {
            String msg = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
            CaseOtaStore.getInstance().setError(msg);
        }
    }

    private void handleUploadPause() {
        CaseOtaStore store = CaseOtaStore.getInstance();
        if (!store.getSnapshot().uploadSessionActive) {
            store.appendLog("Pause ignored: no upload session active");
            return;
        }
        uploadPausedFlag.set(true);
        store.updateUploadRuntimeState(true, true,
                uploadNextOffset, uploadNextSeq, "pausing");
        store.appendLog("Upload pause requested...");
    }

    private void handleUploadResume() {
        CaseOtaStore store = CaseOtaStore.getInstance();
        CaseOtaStore.Snapshot snap = store.getSnapshot();
        if (!snap.uploadSessionActive) {
            store.appendLog("Resume ignored: box-side upload session is not active. Re-click 'Start Upload' to begin a fresh session.");
            return;
        }
        if (!snap.uploadPaused && !"paused".equals(snap.uploadSubState)) {
            store.appendLog("Resume ignored: upload is not in paused state");
            return;
        }
        try {
            final File assetFile = resolveConfiguredFirmwareFile();
            final long resumeOffset = snap.uploadNextOffset;
            final int resumeSeq = snap.uploadNextSeq;
            uploadPausedFlag.set(false);
            uploadStopFlag.set(false);
            store.updateUploadRuntimeState(true, false,
                    resumeOffset, resumeSeq, "resuming");
            store.appendLog("Resuming upload from offset=" + resumeOffset + " seq=" + resumeSeq);
            Future<?> f = sessionExecutor.submit(() -> {
                try {
                    uploadFile(assetFile, resumeOffset, resumeSeq);
                    waitForUploadComplete();
                    CaseOtaStore.getInstance().updateUploadRuntimeState(
                            false, false,
                            assetFile.length(), uploadNextSeq, "complete");
                    CaseOtaStore.getInstance().updateZipPrepareState("waiting", "等待眼镜盒验证升级包...");
                    CaseOtaStore.getInstance().appendLog("Upload (resumed) finished; waiting for zip_prepare...");
                    waitForZipPrepareDoneAsync();
                } catch (Throwable t) {
                    CaseOtaStore store1 = CaseOtaStore.getInstance();
                    if (uploadStopFlag.get()) {
                        store1.appendLog("Upload stopped by user");
                        store1.updateUploadRuntimeState(false, false,
                                uploadNextOffset, uploadNextSeq, "stopped");
                    } else if (uploadPausedFlag.get()) {
                        store1.appendLog("Upload paused at offset=" + uploadNextOffset + " seq=" + uploadNextSeq);
                        store1.updateUploadRuntimeState(true, true,
                                uploadNextOffset, uploadNextSeq, "paused");
                    } else {
                        String msg = t.getMessage() == null ? t.getClass().getSimpleName() : t.getMessage();
                        store1.appendLog("Upload failed: " + msg);
                        store1.updateUploadRuntimeState(false, false,
                                uploadNextOffset, uploadNextSeq, "error");
                        store1.setError(msg);
                    }
                }
            });
            uploadFutureRef.set(f);
        } catch (Exception e) {
            String msg = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
            store.setError(msg);
        }
    }

    private void handleUploadStop() {
        uploadStopFlag.set(true);
        uploadPausedFlag.set(false);
        CaseOtaStore store = CaseOtaStore.getInstance();
        store.appendLog("Upload stop requested; sending abort to box...");
        store.updateUploadRuntimeState(false, false,
                uploadNextOffset, uploadNextSeq, "stopping");
        eventQueue.offer(new JSONObject());
        sendUploadAbortBestEffortAsync();
    }

    private JSONObject startZipUpload(@NonNull String versionName, long fileSize, boolean resume, long forcedOffset) throws Exception {
        uploadStartElapsedMs = SystemClock.elapsedRealtime();
        publishUploadProgress(0L, "Upload start" + (resume ? " (resume=true)" : ""));
        updateNotificationContent(resume ? getString(R.string.ota_notif_uploading_resume) : getString(R.string.ota_notif_uploading));
        JSONObject command = new JSONObject();
        command.put("cmd", "upload");
        command.put("action", "start");
        command.put("format", "zip");
        command.put("version", versionName);
        command.put("ack_every", UPLOAD_ACK_EVERY);
        command.put("size", fileSize);
        if (resume) {
            command.put("resume", true);
        }
        JSONObject startResult = sendCommandAndAwaitWithReadFallback(command,
                event -> ("upload".equals(event.optString("cmd"))
                        && event.optBoolean("success")
                        && ("started".equals(event.optString("action"))
                            || "complete".equals(event.optString("action"))))
                        || ("upload_progress".equals(event.optString("event"))
                        && event.optLong("received", -1L) >= 0L
                        && event.optLong("total", fileSize) == fileSize),
                RESPONSE_TIMEOUT_MS, "upload start" + (resume ? " resume=true" : ""));
        if ("upload_progress".equals(startResult.optString("event"))) {
            CaseOtaStore.getInstance().appendLog("Upload start confirmed by upload_progress");
        } else if ("complete".equals(startResult.optString("action"))) {
            CaseOtaStore.getInstance().appendLog("Upload start (resume) → box returned complete directly (file already at target size)");
        }
        return startResult;
    }

    private void uploadFile(@NonNull File file, long startOffset, int startSeq) throws Exception {
        CaseBleGattClient gattClient = requireGattClient();
        long fileLength = file.length();
        if (startOffset > fileLength) {
            throw new IOException(getString(R.string.ota_resume_offset_exceeds_file_size) + startOffset + "/" + fileLength);
        }
        int payloadSize = gattClient.getRecommendedUploadPayloadSize();
        int ackWindow = Math.max(1, UPLOAD_ACK_EVERY);
        CaseOtaStore store = CaseOtaStore.getInstance();
        store.appendLog("Upload tuned: mtu=" + gattClient.getNegotiatedMtu()
                + " payload=" + payloadSize
                + " ackEvery=" + ackWindow
                + " startOffset=" + startOffset
                + " startSeq=" + startSeq);
        final int batchLogCapacity = Math.max(ackWindow, 8);
        final ArrayList<String> batchLogs = new ArrayList<>(batchLogCapacity);
        long lastProgressPublishMs = 0L;
        try (InputStream inputStream = new java.io.FileInputStream(file)) {
            if (startOffset > 0) {
                long skipped = inputStream.skip(startOffset);
                if (skipped != startOffset) {
                    throw new IOException(getString(R.string.ota_failed_to_skip_offset) + startOffset + " (实际跳过: " + skipped + ")");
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
                    throw new InterruptedException(getString(R.string.ota_stopped));
                }
                while (uploadPausedFlag.get() && !uploadStopFlag.get()) {
                    store.updateUploadRuntimeState(true, true, offset, seq, "paused");
                    Thread.sleep(100);
                    if (uploadStopFlag.get()) {
                        throw new InterruptedException(getString(R.string.ota_stopped));
                    }
                }
                byte[] packet = buildPacket(payloadBuffer, read, offset, seq);
                if (!gattClient.writeData(packet, WRITE_TIMEOUT_MS)) {
                    throw new IOException(getString(R.string.ota_write_upload_packet_failed) + "seq=" + seq + " offset=" + offset);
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

    private int packetCrcTrailer(@NonNull byte[] packet) {
        if (packet.length < 12) return 0;
        return ByteBuffer.wrap(packet, 8, 4).order(ByteOrder.LITTLE_ENDIAN).getInt() & 0xFFFFFFFF;
    }

    private void waitForUploadComplete() throws Exception {
        JSONObject complete = waitForEvent(event -> "upload".equals(event.optString("cmd"))
                && event.optBoolean("success")
                && "complete".equals(event.optString("action")), RESPONSE_TIMEOUT_MS, "upload complete");
        publishUploadProgress(currentUploadSize, "Upload complete (" + complete.optInt("size", 0) + " bytes)");
    }

    private void waitForZipPrepareDoneAsync() {
        try {
            waitForZipPrepareDone();
        } catch (Exception e) {
            String msg = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
            CaseOtaStore.getInstance().appendLog("zip_prepare wait error: " + msg);
            CaseOtaStore.getInstance().setError(msg);
        }
    }

    private void waitForZipPrepareDone() throws Exception {
        long deadline = System.currentTimeMillis() + ZIP_PREPARE_TIMEOUT_MS;
        while (System.currentTimeMillis() < deadline) {
            JSONObject zipPrepare = waitForEvent(
                    event -> "zip_prepare".equals(event.optString("event")),
                    Math.max(1000L, deadline - System.currentTimeMillis()),
                    "zip prepare"
            );
            String state = zipPrepare.optString("state");
            if ("failed".equals(state)) {
                throw new IOException(getString(R.string.ota_zip_prepare_failed) + zipPrepare.optString("error"));
            }
            if ("done".equals(state)) {
                CaseOtaStore.getInstance().updateZipPrepareState(state, "ZIP prepared");
                return;
            }
            CaseOtaStore.getInstance().updateZipPrepareState(state, "等待眼镜盒验证升级包...");
            CaseOtaStore.getInstance().appendLog("ZIP prepare intermediate state: " + state);
        }
        throw new IOException(getString(R.string.ota_zip_prepare_timeout));
    }

    // =========================================================================
    // OTA leg enter / exit
    // =========================================================================
    private void handleOtaEnterExit(int leg, boolean enter) {
        try {
            if (enter) {
                startLegOta(leg);
            } else {
                exitLegOta(leg);
            }
        } catch (Exception e) {
            String msg = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
            CaseOtaStore.getInstance().setError(msg);
        }
    }

    private void startLegOta(int leg) throws Exception {
        CaseOtaStore.getInstance().appendLog("Start OTA for leg " + leg);
        JSONObject command = new JSONObject();
        command.put("cmd", "ota");
        command.put("action", "enter");
        command.put("leg", leg);
        sendCommandAndAwait(command, event -> "ota".equals(event.optString("cmd"))
                && event.optBoolean("success")
                && "enter".equals(event.optString("action"))
                && event.optInt("leg", -1) == leg, RESPONSE_TIMEOUT_MS, "ota enter leg=" + leg);
        CaseOtaStore.getInstance().appendLog("Leg " + leg + " OTA enter OK");
    }

    private void exitLegOta(int leg) throws Exception {
        CaseOtaStore.getInstance().appendLog("Exit OTA for leg " + leg);
        CaseBleGattClient gattClient = requireGattClient();
        JSONObject command = new JSONObject();
        command.put("cmd", "ota");
        command.put("action", "exit");
        command.put("leg", leg);
        CaseOtaStore.getInstance().appendTxLog(command.toString());
        boolean ok = gattClient.writeCommand(command.toString(), WRITE_TIMEOUT_MS);
        if (!ok) {
            CaseOtaStore.getInstance().appendLog("OTA exit write failed (leg " + leg + "); proceeding anyway (best-effort)");
        } else {
            CaseOtaStore.getInstance().appendLog("Leg " + leg + " OTA exit sent");
        }
    }

    private void waitForTerminalOtaState() throws Exception {
        JSONObject terminal = waitForEvent(event -> "ota_progress".equals(event.optString("event"))
                && isTerminalOtaState(event.optString("ota_state"))
                && !event.optBoolean("left_in_ota", false)
                && !event.optBoolean("right_in_ota", false), OTA_TIMEOUT_MS, "leg ota");
        String otaState = terminal.optString("ota_state");
        if (!"complete".equals(otaState)) {
            throw new IOException(getString(R.string.ota_terminal_state) + otaState);
        }
    }

    private boolean isTerminalOtaState(@NonNull String otaState) {
        return "complete".equals(otaState) || "failed".equals(otaState) || "aborted".equals(otaState);
    }

    // =========================================================================
    // Command helpers
    // =========================================================================
    @NonNull
    private JSONObject sendCommandAndAwait(@NonNull JSONObject command,
                                           @NonNull EventMatcher matcher,
                                           long timeoutMs,
                                           @NonNull String operation) throws Exception {
        CaseOtaStore store = CaseOtaStore.getInstance();
        if (!stopRequested.get()) {}
        CaseBleGattClient gattClient = requireGattClient();
        store.appendTxLog(command.toString());
        if (!gattClient.writeCommand(command.toString(), WRITE_TIMEOUT_MS)) {
            throw new IOException(getString(R.string.ota_failed_to_write) + operation);
        }
        return waitForEvent(matcher, timeoutMs, operation);
    }

    @NonNull
    private JSONObject waitForEvent(@NonNull EventMatcher matcher, long timeoutMs, @NonNull String operation) throws Exception {
        long deadline = System.currentTimeMillis() + timeoutMs;
        while (System.currentTimeMillis() < deadline) {
            if (stopRequested.get()) throw new InterruptedException(getString(R.string.ota_stopped));
            if (uploadStopFlag.get() && isUploadOperation(operation)) {
                throw new InterruptedException(getString(R.string.ota_upload_stopped));
            }
            if (!pendingError.isEmpty()) throw new IOException(pendingError);
            long remainMs = Math.max(100L, deadline - System.currentTimeMillis());
            JSONObject event = eventQueue.poll(Math.min(remainMs, 1000L), TimeUnit.MILLISECONDS);
            if (event == null) continue;
            if (event.has("_disconnect")) throw new IOException(event.optString("_disconnect", getString(R.string.ota_disconnected)));
            if (event.has("_error")) throw new IOException(event.optString("_error", getString(R.string.ota_ble_error)));
            if (isFailureEvent(event)) throw new IOException(extractErrorMessage(event));
            if (matcher.matches(event)) return event;
        }
        throw new IOException(operation + getString(R.string.ota_operation_timeout));
    }

    private boolean isFailureEvent(@NonNull JSONObject event) {
        if (event.has("success") && !event.optBoolean("success", true)) return true;
        if ("zip_prepare".equals(event.optString("event")) && "failed".equals(event.optString("state"))) return true;
        if ("self_ota".equals(event.optString("event")) && "failed".equals(event.optString("state"))) return true;
        return false;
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
        CaseOtaStore store = CaseOtaStore.getInstance();
        String cmd = payload.optString("cmd");
        String event = payload.optString("event");
        if ("upload".equals(cmd)) {
            String action = payload.optString("action");
            if ("ack".equals(action)) {
                long received = payload.optLong("received", 0L);
                publishUploadProgress(received, "Ack seq=" + payload.optInt("seq", -1) + ", received=" + received);
            } else if ("started".equals(action)) {
                publishUploadProgress(payload.optLong("received", 0L), "Upload session started (offset=" + payload.optLong("next_offset", 0L) + ")");
            } else if ("complete".equals(action)) {
                publishUploadProgress(currentUploadSize, "Upload command completed");
            } else if ("aborted".equals(action)) {
                store.appendLog("Upload aborted by box");
                store.updateUploadRuntimeState(false, false,
                        uploadNextOffset, uploadNextSeq, "aborted");
            } else if ("query".equals(action) && payload.optBoolean("success")) {
                String format = payload.optString("format", "zip");
                long received = payload.optLong("received", -1L);
                long nextOffset = payload.has("next_offset")
                        ? payload.optLong("next_offset", -1L)
                        : received;
                CaseOtaStore.getInstance().updateUploadQueryInfo(format, received, nextOffset);
            }
            return;
        }
        if ("upload_progress".equals(event)) {
            long received = payload.optLong("received", 0L);
            publishUploadProgress(received, "Upload progress " + payload.optInt("progress", 0) + "%");
            return;
        }
        if ("zip_prepare".equals(event)) {
            String state = payload.optString("state");
            String detail = "ZIP prepare " + state;
            String error = payload.optString("error");
            if (!error.isEmpty()) detail = detail + ": " + error;
            store.updateZipPrepareState(state, detail);
            if ("failed".equals(state)) {
                store.setError(detail);
            }
            return;
        }
        if ("ota_progress".equals(event)) {
            String otaState = payload.optString("ota_state");
            int leg = payload.optInt("leg", -1);
            int progress = payload.optInt("progress", -1);
            boolean leftInOta = payload.optBoolean("left_in_ota", false);
            boolean rightInOta = payload.optBoolean("right_in_ota", false);
            store.appendRxLog(String.format(Locale.US,
                    "ota_progress state=%s leg=%d progress=%d left_in_ota=%s right_in_ota=%s",
                    otaState, leg, progress, leftInOta, rightInOta));
            store.updateLegOtaProgress(otaState, leg, progress, leftInOta, rightInOta);
            if ("failed".equals(otaState) || "aborted".equals(otaState)) {
                store.setError(getString(R.string.ota_terminal_state)+ otaState);
            }
            return;
        }
        if ("ota".equals(cmd)) {
            store.appendLog("OTA command " + payload.optString("action") + " leg=" + payload.optInt("leg", -1));
            return;
        }
        if ("status".equals(cmd)) {
            String section = payload.optString("section");
            if ("version".equals(section)) {
                store.updateBoxVersionInfo(
                        payload.optString("box_fw_version"),
                        payload.optString("project_name"),
                        payload.optString("idf_version")
                );
            } else if ("box".equals(section)) {
                applyBoxStatus(payload);
            } else if ("nand".equals(section)) {
                applyNandStatus(payload);
            } else if ("left".equals(section)) {
                store.updateLegStatusInfo(0,
                        payload.optBoolean("present", false),
                        payload.optBoolean("charging", false),
                        payload.has("battery") ? payload.optInt("battery", -1) : -1,
                        payload.optString("state"),
                        payload.optString("real_id"),
                        payload.optString("fw_version"),
                        payload.optString("os_version"));
            } else if ("right".equals(section)) {
                store.updateLegStatusInfo(1,
                        payload.optBoolean("present", false),
                        payload.optBoolean("charging", false),
                        payload.has("battery") ? payload.optInt("battery", -1) : -1,
                        payload.optString("state"),
                        payload.optString("real_id"),
                        payload.optString("fw_version"),
                        payload.optString("os_version"));
            } else if ("left_bt_addr".equals(section)) {
                store.updateLegBtAddressInfo(0,
                        payload.optString("bt_address"),
                        payload.optString("ble_address"));
            } else if ("right_bt_addr".equals(section)) {
                store.updateLegBtAddressInfo(1,
                        payload.optString("bt_address"),
                        payload.optString("ble_address"));
            } else if (TextUtils.isEmpty(section) && payload.optBoolean("success")) {
                if (payload.has("nand")) {
                    applyNandStatus(payload.optJSONObject("nand"));
                }
                if (payload.has("left")) {
                    applyLegJson(0, payload.optJSONObject("left"));
                }
                if (payload.has("right")) {
                    applyLegJson(1, payload.optJSONObject("right"));
                }
            }
        }
    }

    private void applyNandStatus(@Nullable JSONObject payload) {
        if (payload == null) return;
        CaseOtaStore store = CaseOtaStore.getInstance();
        store.updateNandStatusInfo(
                payload.optBoolean("mounted", false),
                payload.has("total") ? payload.optLong("total", -1L) : -1L,
                payload.has("used") ? payload.optLong("used", -1L) : -1L,
                payload.has("free") ? payload.optLong("free", -1L) : -1L,
                payload.has("usage_percent") ? (float) payload.optDouble("usage_percent", Double.NaN) : Float.NaN,
                payload.has("firmware_zip_version") ? payload.optString("firmware_zip_version") : null,
                payload.has("firmware_zip_name") ? payload.optString("firmware_zip_name") : null,
                payload.has("firmware_zip_size") ? payload.optLong("firmware_zip_size", -1L) : -1L);
    }

    private void applyLegJson(int leg, @Nullable JSONObject legJson) {
        if (legJson == null) return;
        CaseOtaStore store = CaseOtaStore.getInstance();
        store.updateLegStatusInfo(leg,
                legJson.optBoolean("present", false),
                legJson.optBoolean("charging", false),
                legJson.has("battery") ? legJson.optInt("battery", -1) : -1,
                legJson.optString("state"),
                legJson.optString("real_id"),
                legJson.optString("fw_version"),
                legJson.has("device_info")
                        ? legJson.optJSONObject("device_info").optString("os_version")
                        : legJson.optString("os_version"));
        if (legJson.has("device_info")) {
            JSONObject di = legJson.optJSONObject("device_info");
            store.updateLegBtAddressInfo(leg,
                    di.optString("bt_address"),
                    di.optString("ble_address"));
        }
    }

    private void applyBoxStatus(@NonNull JSONObject payload) {
        boolean charging = payload.optBoolean("charging",
                payload.optBoolean("box_charging", false));
        int currentMa = payload.has("current")
                ? payload.optInt("current", Integer.MIN_VALUE)
                : payload.optInt("box_current_ma", Integer.MIN_VALUE);
        CaseOtaStore.getInstance().updateBoxStatusInfo(
                extractBoxBattery(payload),
                charging,
                !charging && currentMa < 0,
                payload.has("voltage")
                        ? payload.optInt("voltage", -1)
                        : payload.optInt("box_voltage_mv", -1),
                currentMa,
                payload.optString("case_state"),
                payload.optInt("wifi", -1),
                payload.optString("ota"),
                payload.optInt("ota_state_raw", -1)
        );
    }

    private int extractBoxBattery(@NonNull JSONObject payload) {
        return payload.has("soc")
                ? payload.optInt("soc", -1)
                : payload.optInt("box_battery", -1);
    }

    private boolean isUploadOperation(@NonNull String operation) {
        return operation.startsWith("upload");
    }

    private void sendUploadAbortBestEffortAsync() {
        Thread thread = new Thread(() -> {
            try {
                CaseBleGattClient gattClient = requireGattClient();
                JSONObject command = new JSONObject();
                command.put("cmd", "upload");
                command.put("action", "abort");
                CaseOtaStore.getInstance().appendTxLog(command.toString());
                boolean sent = gattClient.writeCommand(command.toString(), WRITE_TIMEOUT_MS);
                if (sent) {
                    CaseOtaStore.getInstance().appendLog("Upload abort command sent");
                } else {
                    CaseOtaStore.getInstance().appendLog("Upload abort command failed to send");
                }
            } catch (Exception error) {
                String msg = error.getMessage() == null ? error.getClass().getSimpleName() : error.getMessage();
                CaseOtaStore.getInstance().appendLog("Upload abort command failed: " + msg);
            }
        }, "case-upload-abort");
        thread.setDaemon(true);
        thread.start();
    }

    private void sendBestEffortExitCommands() {
        CaseBleGattClient gattClient = caseBleGattClient;
        if (gattClient == null || !gattClient.isReady()) return;
        try {
            JSONObject left = new JSONObject();
            left.put("cmd", "ota");
            left.put("action", "exit");
            left.put("leg", 0);
            gattClient.writeCommand(left.toString(), 1000L);
        } catch (Exception ignore) {}
        try {
            JSONObject right = new JSONObject();
            right.put("cmd", "ota");
            right.put("action", "exit");
            right.put("leg", 1);
            gattClient.writeCommand(right.toString(), 1000L);
        } catch (Exception ignore) {}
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
    private File copyAssetToWorkingFile(@NonNull String assetName) throws IOException {
        File workDir = new File(getFilesDir(), "case_ota");
        if (!workDir.exists() && !workDir.mkdirs()) {
            throw new IOException(getString(R.string.ota_failed_to_create_work_dir));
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
    private File resolveConfiguredFirmwareFile() throws IOException {
        String firmwarePath = configuredFirmwarePath;
        if (firmwarePath != null && !firmwarePath.isEmpty()) {
            File file = new File(firmwarePath);
            if (!file.exists() || !file.isFile() || !file.canRead()) {
                throw new IOException(getString(R.string.ota_firmware_file_unavailable) + firmwarePath);
            }
            return file;
        }
        String assetName = configuredAssetName;
        if (assetName == null || assetName.isEmpty()) {
            assetName = ASSET_FILE_NAME;
        }
        return copyAssetToWorkingFile(assetName);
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

    @NonNull
    private String stripExtension(@NonNull String fileName) {
        int dotIndex = fileName.lastIndexOf('.');
        return dotIndex > 0 ? fileName.substring(0, dotIndex) : fileName;
    }

    private void ensureForeground(@NonNull String contentText) {
        Class<?> activityClass = TextUtils.isEmpty(configuredFirmwarePath)
                ? OtaByCaseTestActivity.class
                : OtaByCaseActivity.class;
        Intent activityIntent = new Intent(this, activityClass);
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
        notificationBuilder.setContentTitle(getString(R.string.ota_by_case_title));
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
        CaseOtaStore.getInstance().updateUploadProgress(
                progress, clampedTransferred, totalBytes,
                speedBytesPerSec, elapsedMs, etaMs, detail);
    }
}
