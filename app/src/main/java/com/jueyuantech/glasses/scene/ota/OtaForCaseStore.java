package com.jueyuantech.glasses.scene.ota;

import android.os.Handler;
import android.os.Looper;

import androidx.annotation.NonNull;

import com.jueyuantech.glasses.util.LogUtil;

import java.util.ArrayList;
import java.util.LinkedList;
import java.util.List;

/**
 * 眼镜盒自身 OTA（self_ota）的全局状态存储。
 */
public final class OtaForCaseStore {
    public interface Listener {
        void onSnapshotChanged(@NonNull Snapshot snapshot);
    }

    public static final class Snapshot {
        public boolean serviceRunning;
        public boolean connected;
        public boolean completed;
        public String deviceName = "";
        public String deviceAddress = "";
        public String firmwareAssetName = "";
        public String firmwareBinName = "";
        public long firmwareBinSize = -1L;
        public String firmwareVersion = "";
        public String stage = "Idle";
        public String detail = "";
        public String error = "";
        public String boxFwVersion = "";
        public String projectName = "";
        public String idfVersion = "";
        public int boxBattery = -1;
        public boolean boxCharging;
        public String caseState = "";
        public String boxOtaState = "";
        public int boxOtaStateRaw = -1;
        public boolean selfOtaActive;
        public String selfOtaState = "";
        public long selfOtaWritten = -1L;
        public long selfOtaTotal = -1L;
        public String selfOtaTarget = "";
        public int uploadProgress;
        public long uploadTransferredBytes;
        public long uploadTotalBytes;
        public long uploadSpeedBytesPerSec;
        public long uploadElapsedMs;
        public long uploadEtaMs = -1L;
        public boolean uploadSessionActive;
        public boolean uploadPaused;
        public long uploadNextOffset;
        public int uploadNextSeq;
        public String uploadSubState = "";
        public long updatedAtMs;
        public String logsText = "";

        public Snapshot() {
        }

        public Snapshot(@NonNull Snapshot source) {
            serviceRunning = source.serviceRunning;
            connected = source.connected;
            completed = source.completed;
            deviceName = source.deviceName;
            deviceAddress = source.deviceAddress;
            firmwareAssetName = source.firmwareAssetName;
            firmwareBinName = source.firmwareBinName;
            firmwareBinSize = source.firmwareBinSize;
            firmwareVersion = source.firmwareVersion;
            stage = source.stage;
            detail = source.detail;
            error = source.error;
            boxFwVersion = source.boxFwVersion;
            projectName = source.projectName;
            idfVersion = source.idfVersion;
            boxBattery = source.boxBattery;
            boxCharging = source.boxCharging;
            caseState = source.caseState;
            boxOtaState = source.boxOtaState;
            boxOtaStateRaw = source.boxOtaStateRaw;
            selfOtaActive = source.selfOtaActive;
            selfOtaState = source.selfOtaState;
            selfOtaWritten = source.selfOtaWritten;
            selfOtaTotal = source.selfOtaTotal;
            selfOtaTarget = source.selfOtaTarget;
            uploadProgress = source.uploadProgress;
            uploadTransferredBytes = source.uploadTransferredBytes;
            uploadTotalBytes = source.uploadTotalBytes;
            uploadSpeedBytesPerSec = source.uploadSpeedBytesPerSec;
            uploadElapsedMs = source.uploadElapsedMs;
            uploadEtaMs = source.uploadEtaMs;
            uploadSessionActive = source.uploadSessionActive;
            uploadPaused = source.uploadPaused;
            uploadNextOffset = source.uploadNextOffset;
            uploadNextSeq = source.uploadNextSeq;
            uploadSubState = source.uploadSubState;
            updatedAtMs = source.updatedAtMs;
            logsText = source.logsText;
        }
    }

    private static final int MAX_LOG_COUNT = 1000;
    private static final int DISPLAY_LOG_LINES = 150;
    private static final int MAX_LOGS_TEXT_LENGTH = 80 * 1024;
    private static final long NOTIFY_COALESCE_MS = 120L;
    private static final OtaForCaseStore INSTANCE = new OtaForCaseStore();

    public static OtaForCaseStore getInstance() {
        return INSTANCE;
    }

    private final Object lock = new Object();
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final List<Listener> listeners = new LinkedList<>();
    private final Snapshot snapshot = new Snapshot();
    private final List<String> logsRing = new ArrayList<>(MAX_LOG_COUNT);
    private boolean notifyPending;
    private final Runnable notifyRunnable = this::dispatchPendingNotification;

    private OtaForCaseStore() {
        snapshot.updatedAtMs = System.currentTimeMillis();
        snapshot.logsText = "(no logs)";
    }

    public void addListener(@NonNull Listener listener) {
        Snapshot current;
        synchronized (lock) {
            if (!listeners.contains(listener)) {
                listeners.add(listener);
            }
            current = new Snapshot(snapshot);
        }
        mainHandler.post(() -> listener.onSnapshotChanged(current));
    }

    public void removeListener(@NonNull Listener listener) {
        synchronized (lock) {
            listeners.remove(listener);
        }
    }

    @NonNull
    public Snapshot getSnapshot() {
        synchronized (lock) {
            return new Snapshot(snapshot);
        }
    }

    public void beginSession(@NonNull String deviceName,
                             @NonNull String deviceAddress,
                             @NonNull String firmwareAssetName,
                             @NonNull String firmwareVersion) {
        synchronized (lock) {
            snapshot.serviceRunning = true;
            snapshot.connected = false;
            snapshot.completed = false;
            snapshot.deviceName = deviceName;
            snapshot.deviceAddress = deviceAddress;
            snapshot.firmwareAssetName = firmwareAssetName;
            snapshot.firmwareVersion = firmwareVersion;
            snapshot.firmwareBinName = "";
            snapshot.firmwareBinSize = -1L;
            snapshot.stage = "Preparing";
            snapshot.detail = "";
            snapshot.error = "";
            snapshot.boxFwVersion = "";
            snapshot.projectName = "";
            snapshot.idfVersion = "";
            snapshot.boxBattery = -1;
            snapshot.boxCharging = false;
            snapshot.caseState = "";
            snapshot.boxOtaState = "";
            snapshot.boxOtaStateRaw = -1;
            snapshot.selfOtaActive = false;
            snapshot.selfOtaState = "";
            snapshot.selfOtaWritten = -1L;
            snapshot.selfOtaTotal = -1L;
            snapshot.selfOtaTarget = "";
            snapshot.uploadProgress = 0;
            snapshot.uploadTransferredBytes = 0L;
            snapshot.uploadTotalBytes = 0L;
            snapshot.uploadSpeedBytesPerSec = 0L;
            snapshot.uploadElapsedMs = 0L;
            snapshot.uploadEtaMs = -1L;
            snapshot.uploadSessionActive = false;
            snapshot.uploadPaused = false;
            snapshot.uploadNextOffset = 0L;
            snapshot.uploadNextSeq = 0;
            snapshot.uploadSubState = "idle";
            logsRing.clear();
            snapshot.logsText = "(no logs)";
            snapshot.updatedAtMs = System.currentTimeMillis();
        }
        appendLog("Session created for " + deviceName + " (" + deviceAddress + ")");
        scheduleNotify();
    }

    public void markIdle(@NonNull String detail) {
        synchronized (lock) {
            snapshot.serviceRunning = false;
            snapshot.connected = false;
            snapshot.completed = false;
            snapshot.deviceName = "";
            snapshot.deviceAddress = "";
            snapshot.firmwareAssetName = "";
            snapshot.firmwareVersion = "";
            snapshot.firmwareBinName = "";
            snapshot.firmwareBinSize = -1L;
            snapshot.stage = "Idle";
            snapshot.detail = detail;
            snapshot.error = "";
            snapshot.selfOtaActive = false;
            snapshot.selfOtaState = "";
            snapshot.selfOtaWritten = -1L;
            snapshot.selfOtaTotal = -1L;
            snapshot.selfOtaTarget = "";
            snapshot.uploadSessionActive = false;
            snapshot.uploadPaused = false;
            snapshot.uploadSubState = "idle";
            snapshot.updatedAtMs = System.currentTimeMillis();
        }
        scheduleNotify();
    }

    public void setServiceRunning(boolean running) {
        synchronized (lock) {
            snapshot.serviceRunning = running;
            snapshot.updatedAtMs = System.currentTimeMillis();
        }
        scheduleNotify();
    }

    public void appendTxLog(@NonNull String message) {
        appendLog("→ TX " + message);
    }

    public void appendRxLog(@NonNull String message) {
        appendLog("← RX " + message);
    }

    public void updateStage(@NonNull String stage, @NonNull String detail) {
        synchronized (lock) {
            snapshot.stage = stage;
            snapshot.detail = detail;
            snapshot.error = "";
            snapshot.updatedAtMs = System.currentTimeMillis();
        }
        scheduleNotify();
    }

    public void setConnected(boolean connected, @NonNull String detail) {
        synchronized (lock) {
            snapshot.connected = connected;
            snapshot.detail = detail;
            snapshot.error = "";
            snapshot.updatedAtMs = System.currentTimeMillis();
        }
        scheduleNotify();
    }

    public void setFirmwareBin(@NonNull String binName, long binSize) {
        synchronized (lock) {
            snapshot.firmwareBinName = binName;
            snapshot.firmwareBinSize = binSize;
            snapshot.updatedAtMs = System.currentTimeMillis();
        }
        scheduleNotify();
    }

    public void updateBoxVersionInfo(@NonNull String boxFwVersion,
                                     @NonNull String projectName,
                                     @NonNull String idfVersion) {
        synchronized (lock) {
            snapshot.boxFwVersion = boxFwVersion;
            snapshot.projectName = projectName;
            snapshot.idfVersion = idfVersion;
            snapshot.error = "";
            snapshot.updatedAtMs = System.currentTimeMillis();
        }
        scheduleNotify();
    }

    public void updateBoxStatusInfo(int boxBattery,
                                    boolean boxCharging,
                                    @NonNull String caseState,
                                    @NonNull String boxOtaState,
                                    int boxOtaStateRaw) {
        synchronized (lock) {
            snapshot.boxBattery = boxBattery;
            snapshot.boxCharging = boxCharging;
            snapshot.caseState = caseState;
            snapshot.boxOtaState = boxOtaState;
            snapshot.boxOtaStateRaw = boxOtaStateRaw;
            snapshot.error = "";
            snapshot.updatedAtMs = System.currentTimeMillis();
        }
        scheduleNotify();
    }

    public void updateSelfOtaStatus(boolean active) {
        synchronized (lock) {
            snapshot.selfOtaActive = active;
            snapshot.updatedAtMs = System.currentTimeMillis();
        }
        scheduleNotify();
    }

    public void updateSelfOtaEvent(@NonNull String state,
                                   long written,
                                   long total,
                                   @NonNull String target,
                                   @NonNull String error) {
        synchronized (lock) {
            snapshot.selfOtaState = state;
            snapshot.selfOtaWritten = written;
            snapshot.selfOtaTotal = total;
            snapshot.selfOtaTarget = target;
            if (!error.isEmpty()) {
                snapshot.error = error;
            }
            if ("start".equals(state) || "progress".equals(state)) {
                snapshot.stage = "Box Self OTA";
                snapshot.detail = "self_ota state=" + state;
            }
            snapshot.updatedAtMs = System.currentTimeMillis();
        }
        scheduleNotify();
    }

    public void updateUploadRuntimeState(boolean sessionActive,
                                         boolean paused,
                                         long nextOffset,
                                         int nextSeq,
                                         @NonNull String subState) {
        synchronized (lock) {
            snapshot.uploadSessionActive = sessionActive;
            snapshot.uploadPaused = paused;
            snapshot.uploadNextOffset = nextOffset;
            snapshot.uploadNextSeq = nextSeq;
            snapshot.uploadSubState = subState;
            snapshot.updatedAtMs = System.currentTimeMillis();
        }
        scheduleNotify();
    }

    public void updateUploadProgress(int progress,
                                     long transferredBytes,
                                     long totalBytes,
                                     long speedBytesPerSec,
                                     long elapsedMs,
                                     long etaMs,
                                     @NonNull String detail) {
        synchronized (lock) {
            snapshot.stage = "Uploading";
            snapshot.uploadProgress = Math.max(0, Math.min(progress, 100));
            snapshot.uploadTransferredBytes = Math.max(0L, transferredBytes);
            snapshot.uploadTotalBytes = Math.max(0L, totalBytes);
            snapshot.uploadSpeedBytesPerSec = Math.max(0L, speedBytesPerSec);
            snapshot.uploadElapsedMs = Math.max(0L, elapsedMs);
            snapshot.uploadEtaMs = etaMs;
            snapshot.detail = detail;
            snapshot.error = "";
            snapshot.updatedAtMs = System.currentTimeMillis();
        }
        scheduleNotify();
    }

    public void setCompleted(@NonNull String detail) {
        synchronized (lock) {
            snapshot.serviceRunning = false;
            snapshot.connected = false;
            snapshot.completed = true;
            snapshot.stage = "Completed";
            snapshot.detail = detail;
            snapshot.error = "";
            snapshot.updatedAtMs = System.currentTimeMillis();
        }
        appendLog(detail);
        scheduleNotify();
    }

    public void setError(@NonNull String error) {
        synchronized (lock) {
            snapshot.completed = false;
            snapshot.error = error;
            snapshot.stage = "Failed";
            snapshot.detail = error;
            snapshot.updatedAtMs = System.currentTimeMillis();
        }
        appendLog("Error: " + error);
        scheduleNotify();
    }

    public void appendLog(@NonNull String log) {
        LogUtil.i("BoxSelfOtaLog " + log);
        synchronized (lock) {
            logsRing.add(0, log);
            while (logsRing.size() > MAX_LOG_COUNT) {
                logsRing.remove(logsRing.size() - 1);
            }
            snapshot.logsText = buildDisplayLogsText();
            snapshot.updatedAtMs = System.currentTimeMillis();
        }
        scheduleNotify();
    }

    public void appendLogsBatch(@NonNull List<String> batch) {
        if (batch.isEmpty()) return;
        StringBuilder fullLog = new StringBuilder(batch.size() * 80);
        for (int i = 0, n = batch.size(); i < n; i++) {
            if (i > 0) fullLog.append('\n');
            fullLog.append(batch.get(i));
        }
        LogUtil.i("BoxSelfOtaLog " + fullLog);
        synchronized (lock) {
            for (int i = batch.size() - 1; i >= 0; i--) {
                logsRing.add(0, batch.get(i));
            }
            while (logsRing.size() > MAX_LOG_COUNT) {
                logsRing.remove(logsRing.size() - 1);
            }
            snapshot.logsText = buildDisplayLogsText();
            snapshot.updatedAtMs = System.currentTimeMillis();
        }
        scheduleNotify();
    }

    @NonNull
    private String buildDisplayLogsText() {
        if (logsRing.isEmpty()) return "(no logs)";
        int total = logsRing.size();
        int take = Math.min(DISPLAY_LOG_LINES, total);
        StringBuilder sb = new StringBuilder(Math.max(16, take * 60));
        for (int i = 0; i < take; i++) {
            if (i > 0) sb.append('\n');
            sb.append(logsRing.get(i));
            if (sb.length() >= MAX_LOGS_TEXT_LENGTH) {
                break;
            }
        }
        if (take < total) {
            sb.insert(0, "[show latest " + take + "/" + total + " lines]\n");
        }
        String text = sb.toString();
        if (text.length() > MAX_LOGS_TEXT_LENGTH) {
            text = text.substring(0, MAX_LOGS_TEXT_LENGTH) + "\n...[truncated]";
        }
        return text;
    }

    private void scheduleNotify() {
        synchronized (lock) {
            if (notifyPending) return;
            notifyPending = true;
        }
        mainHandler.postDelayed(notifyRunnable, NOTIFY_COALESCE_MS);
    }

    private void dispatchPendingNotification() {
        Snapshot current;
        List<Listener> listenerSnapshot;
        synchronized (lock) {
            notifyPending = false;
            current = new Snapshot(snapshot);
            listenerSnapshot = new ArrayList<>(listeners);
        }
        for (Listener listener : listenerSnapshot) {
            listener.onSnapshotChanged(current);
        }
    }
}
