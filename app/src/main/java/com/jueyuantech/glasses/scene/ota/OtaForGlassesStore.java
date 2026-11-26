package com.jueyuantech.glasses.scene.ota;

import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;

import androidx.annotation.NonNull;

import com.jueyuantech.glasses.util.LogUtil;
import com.jueyuantech.glasses.util.MmkvUtil;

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
    /**
     * 静默下载阶段：后台正在下载固件包，用户进入界面时显示下载进度。
     * 仅由静默准备流程写入，手动下载不经过此 phase（手动下载由 Activity 自己维护状态）。
     */
    public static final int DIRECT_PHASE_DOWNLOADING = 9;

    /** 本次直连升级会话的来源，取值见 {@code SESSION_ORIGIN_*}。 */
    public static final int SESSION_ORIGIN_NONE = 0;
    /**
     * 会话从「设备已持有云端最新就绪包」起步（跳过下载与传输，直接第 3 步）：页面隐藏阶段条。
     * 由服务在发起升级时按当时的「静默就绪」事实写入，与会话生命周期同寿——这样任何入口、
     * 任何页面实例（含通知入口新开的实例）都能渲染出同一种形态。
     */
    public static final int SESSION_ORIGIN_STAGED = 1;
    /** 用户手动完整流程（下载 + 传输 + 升级）：页面显示阶段条。 */
    public static final int SESSION_ORIGIN_FULL = 2;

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
        /** 静默下载阶段的进度（0-100）。 */
        public int downloadProgress = 0;
        public String downloadProgressText = "";
        /** 执行窗自动轮询是否进行中（START 成功后由 Service 异步拉起）。 */
        public boolean stagePolling;
        /** 用户主动进入手动升级后，静默任务正在停止/清场。 */
        public boolean silentCanceling;
        /** 正式直连升级流程阶段，取值见 {@code DIRECT_PHASE_*}。 */
        public int directPhase = DIRECT_PHASE_IDLE;
        /** 本次直连升级会话的来源，取值见 {@code SESSION_ORIGIN_*}；会话结束后复位为 NONE。 */
        public int sessionOrigin = SESSION_ORIGIN_NONE;
        /**
         * 失败时的用户侧处置指引（非空时页面优先展示该文案；技术细节仍只进日志）。
         * 典型来源：0x84 NO_MEM 的断电重启引导、stage=10 自动清空记录收敛引导。
         */
        public String otaFailureGuide = "";
        /** 右耳数据区损坏状态（QUERY 85B 档 rap_fs_mount 窗内 bit0=0），每会话至多提示一次。 */
        public boolean rapFsCorrupt;
        /** 探测确认设备侧存在未收尾的升级会话（App 重启后由链路就绪时的 QUERY 探测写入）。 */
        public boolean resumeDetected;
        /** 未收尾升级会话对应的原始升级包路径；为空表示本地包已失效，需重新下载。 */
        public String resumePackagePath = "";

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
            downloadProgress = source.downloadProgress;
            downloadProgressText = source.downloadProgressText;
            stagePolling = source.stagePolling;
            silentCanceling = source.silentCanceling;
            directPhase = source.directPhase;
            sessionOrigin = source.sessionOrigin;
            otaFailureGuide = source.otaFailureGuide;
            rapFsCorrupt = source.rapFsCorrupt;
            resumeDetected = source.resumeDetected;
            resumePackagePath = source.resumePackagePath;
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

    public void updateDownloadProgress(int progress, @NonNull String progressText) {
        synchronized (lock) {
            snapshot.downloadProgress = Math.max(0, Math.min(100, progress));
            snapshot.downloadProgressText = progressText;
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

    public void setSilentCanceling(boolean canceling) {
        synchronized (lock) {
            snapshot.silentCanceling = canceling;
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

    /**
     * 写入本次直连升级会话的来源（见 {@code SESSION_ORIGIN_*}）。
     *
     * <p>会话来源在会话建立时由服务按当时的实际状态写入，随快照广播给所有页面实例，
     * 使页面形态不再取决于「从哪个入口进来」。</p>
     */
    public void setSessionOrigin(int origin) {
        synchronized (lock) {
            snapshot.sessionOrigin = origin;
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

    /** 探测确认存在未收尾升级会话：写入快照供页面弹框引导，并保留包路径供继续升级使用。 */
    public void setResumeDetected(@NonNull String packagePath) {
        synchronized (lock) {
            snapshot.resumeDetected = true;
            snapshot.resumePackagePath = packagePath;
            snapshot.updatedAtMs = System.currentTimeMillis();
        }
        scheduleNotify();
    }

    /** 清除未收尾升级会话提示（用户已处理，或设备已确认为空闲）。 */
    public void clearResumeDetected() {
        synchronized (lock) {
            snapshot.resumeDetected = false;
            snapshot.resumePackagePath = "";
            snapshot.updatedAtMs = System.currentTimeMillis();
        }
        scheduleNotify();
    }

    // ===================== 未收尾升级会话的本地记录 =====================
    //
    // 升级进度以设备侧记录为准；App 进程重启后本地内存快照会丢失，故这里按设备序列号
    // 持久化「是否存在未收尾升级」，使 App 重启后仍能凭此线索重新探测设备侧状态并续走。

    /** 未收尾标记键前缀（后缀为设备序列号）。 */
    private static final String KEY_PENDING_PREFIX = "ota_direct_pending_";
    /** 未收尾会话对应的原始升级包路径键前缀（后缀为设备序列号）。 */
    private static final String KEY_PENDING_PACKAGE_PREFIX = "ota_direct_pending_package_";
    /** 未收尾会话登记时的目标固件版本名键前缀（后缀为设备序列号）。 */
    private static final String KEY_PENDING_FWTO_PREFIX = "ota_direct_pending_fwto_";
    /**
     * 未收尾会话「本次已上传主包体积」键前缀（后缀为设备序列号）。
     * 设备侧只回报 bundleLen，无法证明记录属于本次包；进程重启后内存态该值必丢，
     * 故此处显式落盘，供恢复时主包一致性校验（{@code isMainPackageSettled}）使用。
     */
    private static final String KEY_PENDING_BUNDLE_PREFIX = "ota_direct_pending_bundle_";
    /** 「静默就绪」标记键前缀（后缀为设备序列号）：静默已把云端最新包传到设备、可直接跳过前两步。 */
    private static final String KEY_SILENT_READY_PREFIX = "ota_direct_silent_ready_";
    /** 「静默就绪」对应的已暂存版本名键前缀（后缀为设备序列号）：供进入升级页时与云端最新版核对。 */
    private static final String KEY_SILENT_READY_VER_PREFIX = "ota_direct_silent_ready_ver_";
    /** 「静默就绪」对应的已暂存原始升级包路径键前缀（后缀为设备序列号）：进程重启后据此重新发起升级。 */
    private static final String KEY_SILENT_READY_PACKAGE_PREFIX = "ota_direct_silent_ready_package_";

    /** 记录某台设备存在未收尾的升级会话（不记录目标版本名，兼容旧调用）。 */
    public static void markUpgradePending(@NonNull String sn, @NonNull String packagePath) {
        markUpgradePending(sn, packagePath, "");
    }

    /**
     * 记录某台设备存在未收尾的升级会话，并落盘本次目标固件版本名。
     * 版本名用于重进探测时与云端最新版本核对：一致才提示继续升级。
     */
    public static void markUpgradePending(@NonNull String sn, @NonNull String packagePath,
                                          @NonNull String fwToVersion) {
        if (TextUtils.isEmpty(sn)) {
            return;
        }
        MmkvUtil.encode(KEY_PENDING_PREFIX + sn, true);
        MmkvUtil.encode(KEY_PENDING_PACKAGE_PREFIX + sn, packagePath);
        MmkvUtil.encode(KEY_PENDING_FWTO_PREFIX + sn, fwToVersion == null ? "" : fwToVersion);
    }

    /** 清除某台设备的未收尾记录。 */
    public static void clearUpgradePending(@NonNull String sn) {
        if (TextUtils.isEmpty(sn)) {
            return;
        }
        MmkvUtil.removeKey(KEY_PENDING_PREFIX + sn);
        MmkvUtil.removeKey(KEY_PENDING_PACKAGE_PREFIX + sn);
        MmkvUtil.removeKey(KEY_PENDING_FWTO_PREFIX + sn);
        MmkvUtil.removeKey(KEY_PENDING_BUNDLE_PREFIX + sn);
    }

    /**
     * 落盘本次未收尾会话「已上传主包体积」。
     *
     * <p>进程重启后内存态该值必丢，而设备侧只回报 bundleLen、无法自证属于本次包，
     * 故显式落盘以供恢复时主包一致性校验使用。仅在接受有效体积（&gt; 0）时写入。</p>
     */
    public static void markPendingBundleBytes(@NonNull String sn, long bundleBytes) {
        if (TextUtils.isEmpty(sn) || bundleBytes <= 0L) {
            return;
        }
        MmkvUtil.encode(KEY_PENDING_BUNDLE_PREFIX + sn, bundleBytes);
    }

    /** 取某台设备未收尾会话已上传的主包体积；无记录返回 0。 */
    public static long getPendingBundleBytes(@NonNull String sn) {
        if (TextUtils.isEmpty(sn)) {
            return 0L;
        }
        return MmkvUtil.decodeLong(KEY_PENDING_BUNDLE_PREFIX + sn);
    }

    /** 查询某台设备是否存在未收尾的升级会话。 */
    public static boolean isUpgradePending(@NonNull String sn) {
        if (TextUtils.isEmpty(sn)) {
            return false;
        }
        return MmkvUtil.decodeBoolean(KEY_PENDING_PREFIX + sn);
    }

    /** 取某台设备未收尾会话对应的原始升级包路径（可能为空）。 */
    @NonNull
    public static String getPendingPackagePath(@NonNull String sn) {
        if (TextUtils.isEmpty(sn)) {
            return "";
        }
        return MmkvUtil.decodeString(KEY_PENDING_PACKAGE_PREFIX + sn);
    }

    /** 取某台设备未收尾会话登记时的目标固件版本名（可能为空，旧记录/手动流程未记录时为空）。 */
    @NonNull
    public static String getPendingFwToVersion(@NonNull String sn) {
        if (TextUtils.isEmpty(sn)) {
            return "";
        }
        return MmkvUtil.decodeString(KEY_PENDING_FWTO_PREFIX + sn);
    }

    // ===================== 「静默就绪」标记 =====================
    //
    // 静默把云端最新包传到设备后置位：表示「可以直接跳过前两步、只执行第 3 步」。
    // 需持久化以跨进程存活（App 重启后设备仍持有该包）。

    /**
     * 标记某台设备的静默包已就绪（可直接跳过下载与传输），并记录其已暂存的版本名与原始升级包路径。
     *
     * <p>路径必须落盘：进程重启后内存态包路径会丢，届时需凭此重新发起升级，否则恢复时只能提示「升级包已失效」。</p>
     */
    public static void markSilentReady(@NonNull String sn, @NonNull String stagedVer,
                                       @NonNull String packagePath) {
        if (TextUtils.isEmpty(sn)) {
            return;
        }
        MmkvUtil.encode(KEY_SILENT_READY_PREFIX + sn, true);
        MmkvUtil.encode(KEY_SILENT_READY_VER_PREFIX + sn, stagedVer == null ? "" : stagedVer);
        MmkvUtil.encode(KEY_SILENT_READY_PACKAGE_PREFIX + sn, packagePath == null ? "" : packagePath);
    }

    /** 清除某台设备的「静默就绪」标记（连同其已暂存版本名与包路径）。 */
    public static void clearSilentReady(@NonNull String sn) {
        if (TextUtils.isEmpty(sn)) {
            return;
        }
        MmkvUtil.removeKey(KEY_SILENT_READY_PREFIX + sn);
        MmkvUtil.removeKey(KEY_SILENT_READY_VER_PREFIX + sn);
        MmkvUtil.removeKey(KEY_SILENT_READY_PACKAGE_PREFIX + sn);
    }

    /** 某台设备的静默包是否已就绪。 */
    public static boolean isSilentReady(@NonNull String sn) {
        if (TextUtils.isEmpty(sn)) {
            return false;
        }
        return MmkvUtil.decodeBoolean(KEY_SILENT_READY_PREFIX + sn);
    }

    /** 取某台设备「静默就绪」对应的已暂存版本名（未就绪或未记录时为空串）。 */
    @NonNull
    public static String getSilentReadyVersion(@NonNull String sn) {
        if (TextUtils.isEmpty(sn)) {
            return "";
        }
        return MmkvUtil.decodeString(KEY_SILENT_READY_VER_PREFIX + sn);
    }

    /** 取某台设备「静默就绪」对应的已暂存原始升级包路径（未就绪或未记录时为空串）。 */
    @NonNull
    public static String getSilentReadyPackagePath(@NonNull String sn) {
        if (TextUtils.isEmpty(sn)) {
            return "";
        }
        return MmkvUtil.decodeString(KEY_SILENT_READY_PACKAGE_PREFIX + sn);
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
            snapshot.sessionOrigin = SESSION_ORIGIN_NONE;
            snapshot.otaFailureGuide = "";
            // 未收尾升级的「已确认」属本次会话内的瞬态展示标记：它在下次会话须由探测重新确认，
            // 权威来源是持久化的未收尾记录（isUpgradePending），故这里一并复位，避免陈旧快照误弹框。
            snapshot.resumeDetected = false;
            snapshot.resumePackagePath = "";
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
            snapshot.sessionOrigin = SESSION_ORIGIN_NONE;
            snapshot.otaFailureGuide = "";
            snapshot.updatedAtMs = System.currentTimeMillis();
        }
        scheduleNotify();
    }

    /**
     * 静默准备失败/中断后的全量复位：把下载、传输阶段写入的所有瞬态字段清回初始值，
     * 避免下次进入页面看到上一次静默任务残留的进度、文案或失败指引。
     * 仅用于静默模式；成功传输完成（TRANSFER_DONE）不在此复位范围。
     */
    public void resetSilentPrepare() {
        synchronized (lock) {
            snapshot.directPhase = DIRECT_PHASE_IDLE;
            snapshot.sessionOrigin = SESSION_ORIGIN_NONE;
            snapshot.error = "";
            snapshot.detail = "";
            snapshot.stage = "Idle";
            snapshot.otaFailureGuide = "";
            snapshot.otaUploadProgress = 0;
            snapshot.otaUploadProgressText = "(not started)";
            snapshot.otaUploadCompleted = false;
            snapshot.downloadProgress = 0;
            snapshot.downloadProgressText = "";
            snapshot.silentCanceling = false;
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
