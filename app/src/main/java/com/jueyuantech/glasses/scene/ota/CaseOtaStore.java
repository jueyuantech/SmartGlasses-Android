package com.jueyuantech.glasses.scene.ota;

import android.os.Handler;
import android.os.Looper;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.jueyuantech.glasses.util.LogUtil;

import java.util.ArrayList;
import java.util.LinkedList;
import java.util.List;

public final class CaseOtaStore {
    public interface Listener {
        void onSnapshotChanged(@NonNull Snapshot snapshot);
    }

    public static final class Snapshot {
        public boolean serviceRunning;
        public boolean connected;
        public boolean completed;
        public String deviceName = "";
        public String deviceAddress = "";
        public String assetName = "";
        public String versionName = "";
        public String stage = "Idle";
        public String detail = "";
        public String error = "";
        public String boxFwVersion = "";
        public String projectName = "";
        public String idfVersion = "";
        public int boxBattery = -1;
        public boolean boxCharging;
        public boolean boxDischarging;
        public int boxVoltageMv = -1;
        public int boxCurrentMa = Integer.MIN_VALUE;
        public String caseState = "";
        public int wifiState = -1;
        public String boxOtaState = "";
        public int boxOtaStateRaw = -1;
        public String zipPrepareState = "";
        public int uploadProgress;
        public long uploadTransferredBytes;
        public long uploadTotalBytes;
        public long uploadSpeedBytesPerSec;
        public long uploadElapsedMs;
        public long uploadEtaMs = -1L;
        public int otaProgress = -1;
        public int activeLeg = -1;
        public boolean leftInOta;
        public boolean rightInOta;
        public String legOtaState = "";
        public int legLeftProgress = -1;
        public int legRightProgress = -1;
        public boolean legLeftInOta;
        public boolean legRightInOta;
        public int legTotalProgress;
        public boolean uploadSessionActive;
        public boolean uploadPaused;
        public long uploadNextOffset;
        public int uploadNextSeq;
        public String uploadSubState = "";
        public boolean nandMounted;
        public long nandTotal = -1L;
        public long nandUsed = -1L;
        public long nandFree = -1L;
        public float nandUsagePercent = Float.NaN;
        public String nandFirmwareZipVersion = "";
        public String nandFirmwareZipName = "";
        public long nandFirmwareZipSize = -1L;
        public String uploadQueryFormat = "";
        public long uploadQueryReceived = -1L;
        public long uploadQueryNextOffset = -1L;
        public boolean leftPresent;
        public boolean leftCharging;
        public int leftBattery = -1;
        public String leftState = "";
        public String leftRealId = "";
        public String leftFwVersion = "";
        public String leftOsVersion = "";
        public String leftBtAddress = "";
        public String leftBleAddress = "";
        public boolean rightPresent;
        public boolean rightCharging;
        public int rightBattery = -1;
        public String rightState = "";
        public String rightRealId = "";
        public String rightFwVersion = "";
        public String rightOsVersion = "";
        public String rightBtAddress = "";
        public String rightBleAddress = "";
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
            assetName = source.assetName;
            versionName = source.versionName;
            stage = source.stage;
            detail = source.detail;
            error = source.error;
            boxFwVersion = source.boxFwVersion;
            projectName = source.projectName;
            idfVersion = source.idfVersion;
            boxBattery = source.boxBattery;
            boxCharging = source.boxCharging;
            boxDischarging = source.boxDischarging;
            boxVoltageMv = source.boxVoltageMv;
            boxCurrentMa = source.boxCurrentMa;
            caseState = source.caseState;
            wifiState = source.wifiState;
            boxOtaState = source.boxOtaState;
            boxOtaStateRaw = source.boxOtaStateRaw;
            zipPrepareState = source.zipPrepareState;
            uploadProgress = source.uploadProgress;
            uploadTransferredBytes = source.uploadTransferredBytes;
            uploadTotalBytes = source.uploadTotalBytes;
            uploadSpeedBytesPerSec = source.uploadSpeedBytesPerSec;
            uploadElapsedMs = source.uploadElapsedMs;
            uploadEtaMs = source.uploadEtaMs;
            otaProgress = source.otaProgress;
            activeLeg = source.activeLeg;
            leftInOta = source.leftInOta;
            rightInOta = source.rightInOta;
            legOtaState = source.legOtaState;
            legLeftProgress = source.legLeftProgress;
            legRightProgress = source.legRightProgress;
            legLeftInOta = source.legLeftInOta;
            legRightInOta = source.legRightInOta;
            legTotalProgress = source.legTotalProgress;
            uploadSessionActive = source.uploadSessionActive;
            uploadPaused = source.uploadPaused;
            uploadNextOffset = source.uploadNextOffset;
            uploadNextSeq = source.uploadNextSeq;
            uploadSubState = source.uploadSubState;
            nandMounted = source.nandMounted;
            nandTotal = source.nandTotal;
            nandUsed = source.nandUsed;
            nandFree = source.nandFree;
            nandUsagePercent = source.nandUsagePercent;
            nandFirmwareZipVersion = source.nandFirmwareZipVersion;
            nandFirmwareZipName = source.nandFirmwareZipName;
            nandFirmwareZipSize = source.nandFirmwareZipSize;
            uploadQueryFormat = source.uploadQueryFormat;
            uploadQueryReceived = source.uploadQueryReceived;
            uploadQueryNextOffset = source.uploadQueryNextOffset;
            leftPresent = source.leftPresent;
            leftCharging = source.leftCharging;
            leftBattery = source.leftBattery;
            leftState = source.leftState;
            leftRealId = source.leftRealId;
            leftFwVersion = source.leftFwVersion;
            leftOsVersion = source.leftOsVersion;
            leftBtAddress = source.leftBtAddress;
            leftBleAddress = source.leftBleAddress;
            rightPresent = source.rightPresent;
            rightCharging = source.rightCharging;
            rightBattery = source.rightBattery;
            rightState = source.rightState;
            rightRealId = source.rightRealId;
            rightFwVersion = source.rightFwVersion;
            rightOsVersion = source.rightOsVersion;
            rightBtAddress = source.rightBtAddress;
            rightBleAddress = source.rightBleAddress;
            updatedAtMs = source.updatedAtMs;
            logsText = source.logsText;
        }
    }

    private static final int MAX_LOG_COUNT = 1000;
    private static final int DISPLAY_LOG_LINES = 150;
    private static final int MAX_LOGS_TEXT_LENGTH = 80 * 1024;
    private static final long NOTIFY_COALESCE_MS = 120L;
    private static final CaseOtaStore INSTANCE = new CaseOtaStore();

    public static CaseOtaStore getInstance() {
        return INSTANCE;
    }

    private final Object lock = new Object();
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final List<Listener> listeners = new LinkedList<>();
    private final Snapshot snapshot = new Snapshot();
    private final List<String> logsRing = new ArrayList<>(MAX_LOG_COUNT);
    private boolean notifyPending;
    private final Runnable notifyRunnable = this::dispatchPendingNotification;

    private CaseOtaStore() {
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
                             @NonNull String assetName,
                             @NonNull String versionName) {
        synchronized (lock) {
            snapshot.serviceRunning = true;
            snapshot.connected = false;
            snapshot.completed = false;
            snapshot.deviceName = deviceName;
            snapshot.deviceAddress = deviceAddress;
            snapshot.assetName = assetName;
            snapshot.versionName = versionName;
            snapshot.stage = "Preparing";
            snapshot.detail = "";
            snapshot.error = "";
            snapshot.boxFwVersion = "";
            snapshot.projectName = "";
            snapshot.idfVersion = "";
            snapshot.boxBattery = -1;
            snapshot.boxCharging = false;
            snapshot.boxDischarging = false;
            snapshot.boxVoltageMv = -1;
            snapshot.boxCurrentMa = Integer.MIN_VALUE;
            snapshot.caseState = "";
            snapshot.wifiState = -1;
            snapshot.boxOtaState = "";
            snapshot.boxOtaStateRaw = -1;
            snapshot.zipPrepareState = "";
            snapshot.uploadProgress = 0;
            snapshot.uploadTransferredBytes = 0L;
            snapshot.uploadTotalBytes = 0L;
            snapshot.uploadSpeedBytesPerSec = 0L;
            snapshot.uploadElapsedMs = 0L;
            snapshot.uploadEtaMs = -1L;
            snapshot.otaProgress = -1;
            snapshot.activeLeg = -1;
            snapshot.leftInOta = false;
            snapshot.rightInOta = false;
            snapshot.legOtaState = "";
            snapshot.legLeftProgress = -1;
            snapshot.legRightProgress = -1;
            snapshot.legLeftInOta = false;
            snapshot.legRightInOta = false;
            snapshot.legTotalProgress = 0;
            snapshot.uploadSessionActive = false;
            snapshot.uploadPaused = false;
            snapshot.uploadNextOffset = 0L;
            snapshot.uploadNextSeq = 0;
            snapshot.uploadSubState = "idle";
            snapshot.nandMounted = false;
            snapshot.nandTotal = -1L;
            snapshot.nandUsed = -1L;
            snapshot.nandFree = -1L;
            snapshot.nandUsagePercent = Float.NaN;
            snapshot.nandFirmwareZipVersion = "";
            snapshot.nandFirmwareZipName = "";
            snapshot.nandFirmwareZipSize = -1L;
            snapshot.uploadQueryFormat = "";
            snapshot.uploadQueryReceived = -1L;
            snapshot.uploadQueryNextOffset = -1L;
            snapshot.leftPresent = false;
            snapshot.leftCharging = false;
            snapshot.leftBattery = -1;
            snapshot.leftState = "";
            snapshot.leftRealId = "";
            snapshot.leftFwVersion = "";
            snapshot.leftOsVersion = "";
            snapshot.leftBtAddress = "";
            snapshot.leftBleAddress = "";
            snapshot.rightPresent = false;
            snapshot.rightCharging = false;
            snapshot.rightBattery = -1;
            snapshot.rightState = "";
            snapshot.rightRealId = "";
            snapshot.rightFwVersion = "";
            snapshot.rightOsVersion = "";
            snapshot.rightBtAddress = "";
            snapshot.rightBleAddress = "";
            logsRing.clear();
            snapshot.logsText = "(no logs)";
            snapshot.updatedAtMs = System.currentTimeMillis();
        }
        appendLog("Session created for " + deviceName + " (" + deviceAddress + ")");
        scheduleNotify();
    }

    public void resetLegOta() {
        synchronized (lock) {
            snapshot.legOtaState = "";
            snapshot.legLeftProgress = -1;
            snapshot.legRightProgress = -1;
            snapshot.legLeftInOta = false;
            snapshot.legRightInOta = false;
            snapshot.legTotalProgress = 0;
            snapshot.updatedAtMs = System.currentTimeMillis();
        }
        scheduleNotify();
    }

    public void markIdle(@NonNull String detail) {
        synchronized (lock) {
            snapshot.serviceRunning = false;
            snapshot.connected = false;
            snapshot.completed = false;
            snapshot.deviceName = "";
            snapshot.deviceAddress = "";
            snapshot.assetName = "";
            snapshot.versionName = "";
            snapshot.stage = "Idle";
            snapshot.detail = detail;
            snapshot.error = "";
            snapshot.boxFwVersion = "";
            snapshot.projectName = "";
            snapshot.idfVersion = "";
            snapshot.boxBattery = -1;
            snapshot.boxCharging = false;
            snapshot.boxDischarging = false;
            snapshot.boxVoltageMv = -1;
            snapshot.boxCurrentMa = Integer.MIN_VALUE;
            snapshot.caseState = "";
            snapshot.wifiState = -1;
            snapshot.boxOtaState = "";
            snapshot.boxOtaStateRaw = -1;
            snapshot.zipPrepareState = "";
            snapshot.uploadProgress = 0;
            snapshot.uploadTransferredBytes = 0L;
            snapshot.uploadTotalBytes = 0L;
            snapshot.uploadSpeedBytesPerSec = 0L;
            snapshot.uploadElapsedMs = 0L;
            snapshot.uploadEtaMs = -1L;
            snapshot.otaProgress = -1;
            snapshot.activeLeg = -1;
            snapshot.leftInOta = false;
            snapshot.rightInOta = false;
            snapshot.legOtaState = "";
            snapshot.legLeftProgress = -1;
            snapshot.legRightProgress = -1;
            snapshot.legLeftInOta = false;
            snapshot.legRightInOta = false;
            snapshot.legTotalProgress = 0;
            snapshot.uploadSessionActive = false;
            snapshot.uploadPaused = false;
            snapshot.uploadNextOffset = 0L;
            snapshot.uploadNextSeq = 0;
            snapshot.uploadSubState = "idle";
            snapshot.nandMounted = false;
            snapshot.nandTotal = -1L;
            snapshot.nandUsed = -1L;
            snapshot.nandFree = -1L;
            snapshot.nandUsagePercent = Float.NaN;
            snapshot.nandFirmwareZipVersion = "";
            snapshot.nandFirmwareZipName = "";
            snapshot.nandFirmwareZipSize = -1L;
            snapshot.uploadQueryFormat = "";
            snapshot.uploadQueryReceived = -1L;
            snapshot.uploadQueryNextOffset = -1L;
            snapshot.leftPresent = false;
            snapshot.leftCharging = false;
            snapshot.leftBattery = -1;
            snapshot.leftState = "";
            snapshot.leftRealId = "";
            snapshot.leftFwVersion = "";
            snapshot.leftOsVersion = "";
            snapshot.leftBtAddress = "";
            snapshot.leftBleAddress = "";
            snapshot.rightPresent = false;
            snapshot.rightCharging = false;
            snapshot.rightBattery = -1;
            snapshot.rightState = "";
            snapshot.rightRealId = "";
            snapshot.rightFwVersion = "";
            snapshot.rightOsVersion = "";
            snapshot.rightBtAddress = "";
            snapshot.rightBleAddress = "";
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
                                    boolean boxDischarging,
                                    int boxVoltageMv,
                                    int boxCurrentMa,
                                    @NonNull String caseState,
                                    int wifiState,
                                    @NonNull String boxOtaState,
                                    int boxOtaStateRaw) {
        synchronized (lock) {
            snapshot.boxBattery = boxBattery;
            snapshot.boxCharging = boxCharging;
            snapshot.boxDischarging = boxDischarging;
            snapshot.boxVoltageMv = boxVoltageMv;
            snapshot.boxCurrentMa = boxCurrentMa;
            snapshot.caseState = caseState;
            snapshot.wifiState = wifiState;
            snapshot.boxOtaState = boxOtaState;
            snapshot.boxOtaStateRaw = boxOtaStateRaw;
            snapshot.error = "";
            snapshot.updatedAtMs = System.currentTimeMillis();
        }
        scheduleNotify();
    }

    public void updateNandStatusInfo(boolean mounted,
                                     long total,
                                     long used,
                                     long free,
                                     float usagePercent,
                                     @Nullable String firmwareZipVersion,
                                     @Nullable String firmwareZipName,
                                     long firmwareZipSize) {
        synchronized (lock) {
            snapshot.nandMounted = mounted;
            snapshot.nandTotal = total;
            snapshot.nandUsed = used;
            snapshot.nandFree = free;
            snapshot.nandUsagePercent = usagePercent;
            snapshot.nandFirmwareZipVersion = firmwareZipVersion == null ? "" : firmwareZipVersion;
            snapshot.nandFirmwareZipName = firmwareZipName == null ? "" : firmwareZipName;
            snapshot.nandFirmwareZipSize = firmwareZipSize;
            snapshot.error = "";
            snapshot.updatedAtMs = System.currentTimeMillis();
        }
        scheduleNotify();
    }

    public void updateUploadQueryInfo(@Nullable String format,
                                      long received,
                                      long nextOffset) {
        synchronized (lock) {
            snapshot.uploadQueryFormat = format == null ? "" : format;
            snapshot.uploadQueryReceived = received;
            snapshot.uploadQueryNextOffset = nextOffset;
            snapshot.error = "";
            snapshot.updatedAtMs = System.currentTimeMillis();
        }
        scheduleNotify();
    }

    public void updateLegStatusInfo(int leg,
                                    boolean present,
                                    boolean charging,
                                    int battery,
                                    @Nullable String state,
                                    @Nullable String realId,
                                    @Nullable String fwVersion,
                                    @Nullable String osVersion) {
        if (leg != 0 && leg != 1) return;
        synchronized (lock) {
            if (leg == 0) {
                snapshot.leftPresent = present;
                snapshot.leftCharging = charging;
                snapshot.leftBattery = battery;
                snapshot.leftState = state == null ? "" : state;
                snapshot.leftRealId = realId == null ? "" : realId;
                snapshot.leftFwVersion = fwVersion == null ? "" : fwVersion;
                snapshot.leftOsVersion = osVersion == null ? "" : osVersion;
            } else {
                snapshot.rightPresent = present;
                snapshot.rightCharging = charging;
                snapshot.rightBattery = battery;
                snapshot.rightState = state == null ? "" : state;
                snapshot.rightRealId = realId == null ? "" : realId;
                snapshot.rightFwVersion = fwVersion == null ? "" : fwVersion;
                snapshot.rightOsVersion = osVersion == null ? "" : osVersion;
            }
            snapshot.error = "";
            snapshot.updatedAtMs = System.currentTimeMillis();
        }
        scheduleNotify();
    }

    public void updateLegBtAddressInfo(int leg,
                                       @Nullable String btAddress,
                                       @Nullable String bleAddress) {
        if (leg != 0 && leg != 1) return;
        synchronized (lock) {
            if (leg == 0) {
                snapshot.leftBtAddress = btAddress == null ? "" : btAddress;
                snapshot.leftBleAddress = bleAddress == null ? "" : bleAddress;
            } else {
                snapshot.rightBtAddress = btAddress == null ? "" : btAddress;
                snapshot.rightBleAddress = bleAddress == null ? "" : bleAddress;
            }
            snapshot.error = "";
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

    public void updateZipPrepareState(@NonNull String state, @NonNull String detail) {
        synchronized (lock) {
            snapshot.stage = "Zip Prepare";
            snapshot.zipPrepareState = state;
            snapshot.detail = detail;
            snapshot.error = "";
            snapshot.updatedAtMs = System.currentTimeMillis();
        }
        scheduleNotify();
    }

    public void updateOtaProgress(@NonNull String otaState,
                                  int activeLeg,
                                  int progress,
                                  boolean leftInOta,
                                  boolean rightInOta,
                                  @NonNull String detail) {
        synchronized (lock) {
            snapshot.stage = "Leg OTA";
            snapshot.detail = detail;
            snapshot.activeLeg = activeLeg;
            snapshot.otaProgress = progress;
            snapshot.leftInOta = leftInOta;
            snapshot.rightInOta = rightInOta;
            snapshot.zipPrepareState = otaState;
            snapshot.error = "";
            snapshot.updatedAtMs = System.currentTimeMillis();
        }
        scheduleNotify();
    }

    public void updateLegOtaProgress(@NonNull String otaState,
                                     int activeLeg,
                                     int progress,
                                     boolean leftInOta,
                                     boolean rightInOta) {
        synchronized (lock) {
            snapshot.stage = "Leg OTA";
            snapshot.legOtaState = otaState;
            snapshot.activeLeg = activeLeg;
            snapshot.leftInOta = leftInOta;
            snapshot.rightInOta = rightInOta;
            snapshot.legLeftInOta = leftInOta;
            snapshot.legRightInOta = rightInOta;
            if (progress >= 0) {
                if (activeLeg == 0) {
                    snapshot.legLeftProgress = Math.max(snapshot.legLeftProgress, progress);
                } else if (activeLeg == 1) {
                    snapshot.legRightProgress = Math.max(snapshot.legRightProgress, progress);
                }
            }
            int leftScore = scoreForLeg(snapshot.legLeftProgress, leftInOta);
            int rightScore = scoreForLeg(snapshot.legRightProgress, rightInOta);
            snapshot.legTotalProgress = (leftScore + rightScore) / 2;
            snapshot.otaProgress = snapshot.legTotalProgress;
            snapshot.error = "";
            snapshot.updatedAtMs = System.currentTimeMillis();
        }
        scheduleNotify();
    }

    private static int scoreForLeg(int rawProgress, boolean stillInOta) {
        if (rawProgress < 0) return 0;
        if (rawProgress >= 100 && !stillInOta) return 100;
        return Math.max(0, Math.min(100, rawProgress));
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
        LogUtil.i("OtaByCaseLog " + log);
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
        LogUtil.i("OtaByCaseLog " + fullLog);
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
