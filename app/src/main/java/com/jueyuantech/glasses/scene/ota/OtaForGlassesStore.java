package com.jueyuantech.glasses.scene.ota;

import android.os.Handler;
import android.os.Looper;

import androidx.annotation.NonNull;

import com.jueyuantech.glasses.util.LogUtil;

import java.util.ArrayList;
import java.util.LinkedList;
import java.util.List;

/**
 * H6 直连 OTA 状态存储。
 *
 * <p>保存正式升级流程的运行快照（链路 / 数据通道 / 阶段 / 进度），并以单例向页面广播变更。</p>
 */
public final class OtaForGlassesStore {
    /** 直连升级流程阶段（取值见 {@code DIRECT_PHASE_*}）。 */
    public static final int DIRECT_PHASE_IDLE = 0;
    public static final int DIRECT_PHASE_TRANSFERRING = 1;
    public static final int DIRECT_PHASE_TRANSFER_DONE = 2;
    public static final int DIRECT_PHASE_UPGRADING = 3;
    public static final int DIRECT_PHASE_DONE = 4;
    public static final int DIRECT_PHASE_FAILED = 5;
    /**
     * 设备已持有相同整包（SEG_PREPARE SKIP，或 START 被拒 0x01 后核对为 Idle 且包长/执行量皆空）：
     * 属正向收尾态，页面按「无需升级」提示，不按失败处理。
     */
    public static final int DIRECT_PHASE_ALREADY_LATEST = 6;
    /**
     * 升级结果已确认，正在完成设备侧处理（清除设备侧升级记录）并确认设备回到空闲。
     * 这是「升级完成」的前置过渡态：此态下请勿退出，处理结束才置 {@link #DIRECT_PHASE_DONE}。
     */
    public static final int DIRECT_PHASE_FINALIZING = 7;
    /**
     * 传输前的设备准备态（boot2 前置检查/boot2 刷写、boot2 刷写后复位重连等待）：此阶段尚未开始主包传输，
     * 进度不具百分比语义，页面只呈现「准备中」，避免出现与实际过程不符的「传输中…0%」。
     */
    public static final int DIRECT_PHASE_PREPARING = 8;

    public interface Listener {
        void onSnapshotChanged(@NonNull Snapshot snapshot);
    }

    public static final class Snapshot {
        public boolean serviceRunning;
        public boolean packageReady;
        public boolean linkConnected;
        public boolean handshakeReady;
        public boolean bizReady;
        public boolean otaChanRunning;
        public String deviceName = "";
        public String deviceAddress = "";
        public String inputPackagePath = "";
        public String preparedRootPath = "";
        public String payloadPath = "";
        public String payloadName = "";
        public long payloadSize = -1L;
        public String payloadSha256Expected = "";
        public String payloadSha256Actual = "";
        public String signaturePath = "";
        public String signatureName = "";
        public long signatureSize = -1L;
        public int linkStage = 0;
        public int otaChanState = 0;
        public String stage = "Idle";
        public String detail = "";
        public String error = "";
        public long updatedAtMs;
        public int otaUploadProgress = 0;
        public String otaUploadProgressText = "(not started)";
        public boolean otaUploadCompleted;
        /** 执行窗自动轮询是否进行中（START 成功后由 Service 异步拉起）。 */
        public boolean stagePolling;
        /** 正式直连升级流程阶段，取值见 {@code DIRECT_PHASE_*}。 */
        public int directPhase = DIRECT_PHASE_IDLE;
        /**
         * 失败时的用户侧处置指引（非空时页面优先展示该文案；技术细节仍只进日志）。
         * 典型来源：0x84 NO_MEM 的断电重启引导、stage=10 自动清空记录收敛引导。
         */
        public String otaFailureGuide = "";
        /** 右耳数据区损坏状态（QUERY 85B 档 rap_fs_mount 窗内 bit0=0），每会话至多提示一次。 */
        public boolean rapFsCorrupt;

        public Snapshot() {
        }

        public Snapshot(@NonNull Snapshot source) {
            serviceRunning = source.serviceRunning;
            packageReady = source.packageReady;
            linkConnected = source.linkConnected;
            handshakeReady = source.handshakeReady;
            bizReady = source.bizReady;
            otaChanRunning = source.otaChanRunning;
            deviceName = source.deviceName;
            deviceAddress = source.deviceAddress;
            inputPackagePath = source.inputPackagePath;
            preparedRootPath = source.preparedRootPath;
            payloadPath = source.payloadPath;
            payloadName = source.payloadName;
            payloadSize = source.payloadSize;
            payloadSha256Expected = source.payloadSha256Expected;
            payloadSha256Actual = source.payloadSha256Actual;
            signaturePath = source.signaturePath;
            signatureName = source.signatureName;
            signatureSize = source.signatureSize;
            linkStage = source.linkStage;
            otaChanState = source.otaChanState;
            stage = source.stage;
            detail = source.detail;
            error = source.error;
            updatedAtMs = source.updatedAtMs;
            otaUploadProgress = source.otaUploadProgress;
            otaUploadProgressText = source.otaUploadProgressText;
            otaUploadCompleted = source.otaUploadCompleted;
            stagePolling = source.stagePolling;
            directPhase = source.directPhase;
            otaFailureGuide = source.otaFailureGuide;
            rapFsCorrupt = source.rapFsCorrupt;
        }
    }

    private static final long NOTIFY_COALESCE_MS = 100L;
    private static final OtaForGlassesStore INSTANCE = new OtaForGlassesStore();

    public static OtaForGlassesStore getInstance() {
        return INSTANCE;
    }

    private final Object lock = new Object();
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final List<Listener> listeners = new LinkedList<>();
    private final Snapshot snapshot = new Snapshot();
    private boolean notifyPending;
    private final Runnable notifyRunnable = this::dispatchPendingNotification;

    private OtaForGlassesStore() {
        snapshot.updatedAtMs = System.currentTimeMillis();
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

    public void setServiceRunning(boolean running) {
        synchronized (lock) {
            snapshot.serviceRunning = running;
            snapshot.updatedAtMs = System.currentTimeMillis();
        }
        scheduleNotify();
    }

    public void setBoundDevice(@NonNull String name, @NonNull String address) {
        synchronized (lock) {
            snapshot.deviceName = name;
            snapshot.deviceAddress = address;
            snapshot.updatedAtMs = System.currentTimeMillis();
        }
        scheduleNotify();
    }

    public void setInputPackagePath(@NonNull String path) {
        synchronized (lock) {
            snapshot.inputPackagePath = path;
            snapshot.updatedAtMs = System.currentTimeMillis();
        }
        scheduleNotify();
    }

    public void setPreparedPackage(@NonNull String preparedRootPath,
                                   @NonNull String payloadPath,
                                   @NonNull String payloadName,
                                   long payloadSize,
                                   @NonNull String payloadSha256Expected,
                                   @NonNull String payloadSha256Actual,
                                   @NonNull String signaturePath,
                                   @NonNull String signatureName,
                                   long signatureSize) {
        synchronized (lock) {
            snapshot.packageReady = true;
            snapshot.preparedRootPath = preparedRootPath;
            snapshot.payloadPath = payloadPath;
            snapshot.payloadName = payloadName;
            snapshot.payloadSize = payloadSize;
            snapshot.payloadSha256Expected = payloadSha256Expected;
            snapshot.payloadSha256Actual = payloadSha256Actual;
            snapshot.signaturePath = signaturePath;
            snapshot.signatureName = signatureName;
            snapshot.signatureSize = signatureSize;
            snapshot.error = "";
            snapshot.updatedAtMs = System.currentTimeMillis();
        }
        scheduleNotify();
    }

    public void clearPreparedPackage(@NonNull String detail) {
        synchronized (lock) {
            snapshot.packageReady = false;
            snapshot.preparedRootPath = "";
            snapshot.payloadPath = "";
            snapshot.payloadName = "";
            snapshot.payloadSize = -1L;
            snapshot.payloadSha256Expected = "";
            snapshot.payloadSha256Actual = "";
            snapshot.signaturePath = "";
            snapshot.signatureName = "";
            snapshot.signatureSize = -1L;
            snapshot.detail = detail;
            snapshot.updatedAtMs = System.currentTimeMillis();
        }
        scheduleNotify();
    }

    public void updateLinkState(int linkStage,
                                boolean linkConnected,
                                boolean handshakeReady,
                                boolean bizReady,
                                @NonNull String detail) {
        synchronized (lock) {
            snapshot.linkStage = linkStage;
            snapshot.linkConnected = linkConnected;
            snapshot.handshakeReady = handshakeReady;
            snapshot.bizReady = bizReady;
            snapshot.detail = detail;
            snapshot.error = "";
            snapshot.updatedAtMs = System.currentTimeMillis();
        }
        scheduleNotify();
    }

    public void updateOtaChanState(int otaChanState,
                                   boolean otaChanRunning,
                                   @NonNull String detail) {
        synchronized (lock) {
            snapshot.otaChanState = otaChanState;
            snapshot.otaChanRunning = otaChanRunning;
            snapshot.detail = detail;
            snapshot.error = "";
            snapshot.updatedAtMs = System.currentTimeMillis();
        }
        scheduleNotify();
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

    public void updateOtaUploadProgress(int progress,
                                        @NonNull String progressText,
                                        boolean uploadCompleted) {
        synchronized (lock) {
            snapshot.otaUploadProgress = Math.max(0, Math.min(100, progress));
            snapshot.otaUploadProgressText = progressText;
            snapshot.otaUploadCompleted = uploadCompleted;
            snapshot.updatedAtMs = System.currentTimeMillis();
        }
        scheduleNotify();
    }

    public void setStagePolling(boolean polling) {
        synchronized (lock) {
            snapshot.stagePolling = polling;
            snapshot.updatedAtMs = System.currentTimeMillis();
        }
        scheduleNotify();
    }

    /** 写入正式直连升级流程阶段（取值见 {@code DIRECT_PHASE_*}）。 */
    public void setDirectPhase(int phase) {
        synchronized (lock) {
            snapshot.directPhase = phase;
            snapshot.updatedAtMs = System.currentTimeMillis();
        }
        scheduleNotify();
    }

    /** 写入失败时的用户侧处置指引（页面优先展示；传空串即清除）。 */
    public void setOtaFailureGuide(@NonNull String guide) {
        synchronized (lock) {
            snapshot.otaFailureGuide = guide;
            snapshot.updatedAtMs = System.currentTimeMillis();
        }
        scheduleNotify();
    }

    /** 标记右耳数据区损坏状态（页面据此每会话至多提示一次）。 */
    public void setRapFsCorrupt() {
        synchronized (lock) {
            snapshot.rapFsCorrupt = true;
            snapshot.updatedAtMs = System.currentTimeMillis();
        }
        scheduleNotify();
    }

    /** 复位右耳数据区损坏状态（会话起点与升级完成收尾时调用，保证下一次为干净状态）。 */
    public void clearRapFsCorrupt() {
        synchronized (lock) {
            snapshot.rapFsCorrupt = false;
            snapshot.updatedAtMs = System.currentTimeMillis();
        }
        scheduleNotify();
    }

    public void setError(@NonNull String error) {
        synchronized (lock) {
            snapshot.error = error;
            snapshot.detail = error;
            snapshot.updatedAtMs = System.currentTimeMillis();
        }
        appendLog("Error: " + error);
        scheduleNotify();
    }

    public void markIdle(@NonNull String detail) {
        synchronized (lock) {
            snapshot.serviceRunning = false;
            snapshot.otaChanRunning = false;
            snapshot.otaChanState = 0;
            snapshot.linkConnected = false;
            snapshot.handshakeReady = false;
            snapshot.bizReady = false;
            snapshot.linkStage = 0;
            snapshot.stage = "Idle";
            snapshot.detail = detail;
            // 服务销毁即本次会话结束：一并复位流程阶段与失败指引，
            // 避免下次页面进入时把上一次的终态（如「升级完成」）当作本次状态展示。
            snapshot.directPhase = DIRECT_PHASE_IDLE;
            snapshot.otaFailureGuide = "";
            snapshot.updatedAtMs = System.currentTimeMillis();
        }
        scheduleNotify();
    }

    /**
     * 复位「已被页面消费的成功收尾态」（升级完成 / 设备已是最新），下次进入页面按当前实况重新判定。
     *
     * <p>失败态不复位：它的处置指引（如 NO_MEM 需断电重启）与「重试」入口要留给下次进入；
     * 传输、升级等运行态同样保持不动，以便中途退出后再次进入仍能看到正在进行的任务。</p>
     */
    public void resetSettledDirectPhase() {
        synchronized (lock) {
            if (snapshot.directPhase != DIRECT_PHASE_DONE
                    && snapshot.directPhase != DIRECT_PHASE_ALREADY_LATEST) {
                return;
            }
            snapshot.directPhase = DIRECT_PHASE_IDLE;
            snapshot.otaFailureGuide = "";
            snapshot.updatedAtMs = System.currentTimeMillis();
        }
        scheduleNotify();
    }

    public void appendLog(@NonNull String log) {
        LogUtil.i("GlassesDirectOta " + log);
    }

    private void scheduleNotify() {
        synchronized (lock) {
            if (notifyPending) {
                return;
            }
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
