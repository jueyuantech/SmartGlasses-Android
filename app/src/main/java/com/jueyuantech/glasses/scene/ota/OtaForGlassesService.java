package com.jueyuantech.glasses.scene.ota;

import android.annotation.SuppressLint;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.bluetooth.BluetoothDevice;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.ServiceInfo;
import android.os.BatteryManager;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;
import android.text.TextUtils;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.app.NotificationCompat;
import androidx.core.content.ContextCompat;

import com.google.gson.Gson;
import com.jueyuantech.glasses.FirmwareUpdateNoticeManager;
import com.jueyuantech.glasses.R;
import com.jueyuantech.glasses.common.Constants;
import com.jueyuantech.glasses.device.DeviceConnectionStage;
import com.jueyuantech.glasses.device.DeviceManager;
import com.jueyuantech.glasses.net.bean.v2.LatestFwInfoV2;
import com.jueyuantech.glasses.net.bean.v2.LatestFwRspV2;
import com.jueyuantech.venussdk.VNTwin;
import com.jueyuantech.venussdk.bean.VNDeviceInfo;
import com.jueyuantech.venussdk.ota.OtaBoot2Bundle;
import com.jueyuantech.venussdk.ota.OtaFileOpenBusyException;
import com.jueyuantech.venussdk.ota.OtaLabels;
import com.jueyuantech.venussdk.ota.OtaLinkUnavailableException;
import com.jueyuantech.venussdk.ota.OtaNoMemException;
import com.jueyuantech.venussdk.ota.OtaPackageBundle;
import com.jueyuantech.venussdk.ota.OtaPrepareResult;
import com.jueyuantech.venussdk.ota.OtaProtocolException;
import com.jueyuantech.venussdk.ota.OtaQueryResult;
import com.jueyuantech.venussdk.ota.OtaRelayTimeoutException;
import com.jueyuantech.venussdk.ota.VNTwinOtaChanListener;

import org.apache.commons.compress.archivers.sevenz.SevenZArchiveEntry;
import org.apache.commons.compress.archivers.sevenz.SevenZFile;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import okhttp3.Call;

/**
 * H6 直连 OTA 业务 Service。
 *
 * <p>只服务正式页 {@code OtaForGlassesActivity}：编排「传输（建链 → 识别升级包 → boot2 前置校验 →
 * 上传整包）」与「升级（START → 执行阶段轮询 → REBOOT 复核 → 收尾）」两条业务链，全流程自动决策，
 * 无人工阻塞点。SDK 侧只提供设备协议原子能力，业务状态机与轮询策略全部在本层。</p>
 *
 * <p>日志前缀约定：[ota-pkg] 升级包 / [ota-link] 链路 / [ota-chan] 数据通道 / [ota-main] 流程编排 /
 * [ota-cmd] 升级指令 / [boot2] boot2 刷写 / [boot2-gate] boot2 前置校验 / [rap-fs] 右耳数据区。</p>
 */
public class OtaForGlassesService extends Service {
    private interface ThrowingRunnable {
        void run() throws Exception;
    }

    // ===== Action 常量 =====
    /** 刷新一次运行态（链路/OtaChan/设备）并回写快照。 */
    public static final String ACTION_REFRESH_STATUS =
            "com.jueyuantech.glasses.action.H6_DIRECT_OTA_REFRESH_STATUS";
    /** 正式业务「传输」：建链 → 识别外部升级包 → 上传整包。 */
    public static final String ACTION_OTA_TRANSFER_EXTERNAL =
            "com.jueyuantech.glasses.action.H6_DIRECT_OTA_TRANSFER_EXTERNAL";
    /** 正式业务「升级」：START（0x09 自动走 boot2 前置刷写）→ 执行窗轮询 → REBOOT 复核。 */
    public static final String ACTION_OTA_START_DIRECT =
            "com.jueyuantech.glasses.action.H6_DIRECT_OTA_START_DIRECT";
    /**
     * 探测设备侧是否仍存在未收尾的升级会话。
     *
     * <p>App 进程重启后本地运行快照会丢失，但设备侧升级记录仍在。链路就绪后由页面发起本动作，
     * 经 QUERY 核对后决定是否提示用户继续未完成的升级。</p>
     */
    public static final String ACTION_PROBE_RESUME =
            "com.jueyuantech.glasses.action.H6_DIRECT_OTA_PROBE_RESUME";

    /**
     * 用户从恢复弹窗进入固件页：撤掉静默阶段遗留的前台通知。
     * 仅在非在途干活态执行；手动开始升级后由正式流程重新挂前台通知保活。
     */
    public static final String ACTION_DETACH_NOTIFICATION =
            "com.jueyuantech.glasses.action.H6_DIRECT_OTA_DETACH_NOTIFICATION";

    /** 正式业务传入的原始升级包路径（未解压；由 Service 统一解压与校验）。 */
    public static final String EXTRA_PACKAGE_PATH = "extra_package_path";

    /** 静默准备传入的固件信息 JSON（LatestFwRspV2 原始响应）。 */
    public static final String EXTRA_FW_INFO_JSON = "extra_fw_info_json";

    /** 正式业务透传的升级前固件版本，仅用于升级成功上报。 */
    public static final String EXTRA_FW_FROM = "extra_fw_from";
    /** 正式业务透传的目标固件版本，仅用于升级成功上报。 */
    public static final String EXTRA_FW_TO = "extra_fw_to";

    /**
     * 本地调试入口标记：本次传输使用用户从本地选择的升级包（无云端固件信息）。
     * 置位后服务侧跳过云端就绪判定与状态改写（不清红点、不清「静默就绪」、会话来源固定完整流程），
     * 且升级成功后不上报固件版本——避免调试行为污染正常业务状态。
     */
    public static final String EXTRA_LOCAL_PACKAGE = "extra_local_package";

    /**
     * 静默准备：后台自动完成固件下载 + 传输两阶段。
     * 由固件版本检测（FirmwareUpdateNoticeManager）在检测到新版本时触发。
     * 出错不提示用户，只记日志。
     */
    public static final String ACTION_SILENT_PREPARE =
            "com.jueyuantech.glasses.action.H6_DIRECT_OTA_SILENT_PREPARE";

    /**
     * 停止并清除当前静默任务：用户手动检测并升级时调用。
     * 一律「清除重来、不做续传」——打断在途静默任务，清除本地记录与静默态，交手动流程从下载起重走。
     */
    public static final String ACTION_SILENT_CANCEL =
            "com.jueyuantech.glasses.action.H6_DIRECT_OTA_SILENT_CANCEL";

    private static final String NOTIFICATION_CHANNEL_ID = "h6_direct_ota_channel";
    /** 结果通知渠道：与进度通知分离，终态才用，可被用户清除（进度渠道为低优先级静默）。 */
    private static final String RESULT_CHANNEL_ID = "h6_direct_ota_result_channel";
    private static final int FOREGROUND_ID = 10088;
    /** 结果通知 ID：与前台进度通知分离，便于终态独立挂载/清除。 */
    private static final int RESULT_NOTIFICATION_ID = 10089;
    /** 静默传输入口前的眼镜电量下限（%）*/
    private static final int MIN_GLASSES_BATTERY_FOR_OTA = 70;
    /** 静默传输入口前的手机电量下限（%） */
    private static final int MIN_PHONE_BATTERY_FOR_OTA = 30;
    /** 探测时联网核对云端版本的等待超时（ms）。 */
    private static final long CLOUD_FW_QUERY_TIMEOUT_MS = 15_000L;
    private static final long CONNECT_TIMEOUT_MS = 25_000L;
    /** 安全模式/OTA 复位后的重连宽限，放宽到 90s。 */
    private static final long SAFE_MODE_RECONNECT_GRACE_MS = 90_000L;
    /** biz 非阻塞等待窗口：OTA 指令通道只依赖 V3 链路握手(L3)，biz 只观察、不阻塞。 */
    private static final long BIZ_SOFT_WAIT_MS = 3_000L;
    /** REBOOT 后核对设备是否已回连：最多 5 次 QUERY，每次间隔 1.5s。 */
    private static final int RECONNECT_QUERY_RETRY_MAX = 5;
    private static final long RECONNECT_QUERY_RETRY_MS = 1_500L;
    /** 指令通道无响应静默期：窗口内 QUERY 超时/未连接不判失败。 */
    private static final long CMD_BLACKHOLE_TOLERANCE_MS = 20_000L;
    private static final long OTA_CHAN_TIMEOUT_MS = 15_000L;
    /** 阶段轮询节拍：每 2s 发一次 QUERY。 */
    private static final long STAGE_POLL_INTERVAL_MS = 2_000L;
    /** 自动轮询时单轮 QUERY 超时：用较短超时以加密核对节拍；手动点击查询仍用 SDK 默认 15s。 */
    private static final long POLL_QUERY_TIMEOUT_MS = 5_000L;
    /**
     * 连续多少轮 QUERY 拿不到有效回帧，即判定同步链路长滞并提前结束轮询。
     *
     * <p>无进展看护口径（5min）：安全模式核对/boot2 刷写期间设备可长时间静默
     * （含 RAP 安全态核对最坏 ~270s），故阈值取 150 轮 × 2s ≈ 300s，
     * 只有静默真的超过 5min 才判定设备失联并给断电指引。</p>
     */
    private static final int QUERY_NO_VALID_REPLY_GIVE_UP = 150;
    /** 上传后窗口：等设备完成 CRC/MD5/解压校验并上报 SEG_UPLOADED，预算 150 次 × 2s = 300s。 */
    private static final long UPLOAD_STAGE_WINDOW_MS = 150L * STAGE_POLL_INTERVAL_MS;
    /** 执行窗口（START 后等设备烧录到可重启阶段）：预算 1380 次 × 2s = 2760s。 */
    private static final long EXEC_WINDOW_MS = 1_380L * STAGE_POLL_INTERVAL_MS;
    /**
     * START 结果未知（无有效回帧）/被拒（0x01）后「接管执行窗」的预算：设备此时已过 START 并在自行
     * 校验/升级/备份，接管只是把已开始的升级看护到收尾，无需按完整执行窗预算等待，取 300 次 × 2s = 600s。
     * 到点仍未收尾按「窗口耗尽」处置（界面保留失败态待用户重试，重试会再次接管，不丢设备侧进度）。
     */
    private static final long START_TAKEOVER_WINDOW_MS = 300L * STAGE_POLL_INTERVAL_MS;
    /** 收尾窗口：REBOOT 后等设备真正断链复位的最长等待（设备右耳冷启动 + boot2 拷贝需 ≥30s）。 */
    private static final long REBOOT_DISCONNECT_WAIT_MS = 30_000L;
    /** 收尾窗口：设备复位后自动回连的等待时长，超时则显式断开并重建链路。 */
    private static final long REBOOT_RELINK_WAIT_MS = 45_000L;
    /** 收尾窗口：再次停在 stage=12（RAP_BTH_PENDING）时补发 REBOOT 的最大次数。 */
    private static final int CLOSE_OUT_REBOOT_RETRY_MAX = 2;
    /**
     * SEG_PREPARE busy(0x01) 的同参重试上限：0x01 属<b>持久性拒绝</b>——
     * 设备侧进度记录 stage ∉ {Idle(0), 上传中(1), 待收尾(8)} 时恒拒，同参重发同帧必拒，
     * 故同参<b>至多重试一次</b>；仍 busy 时不再盲退避，改由上层 QUERY 读 stage 分流。
     */
    private static final int PREPARE_BUSY_RETRY_MAX = 2;
    private static final long PREPARE_BUSY_BACKOFF_MS = 2_000L;
    /**
     * 重连后的指令通道无响应静默期：REBOOT/重连后约 20s 内 SEG_PREPARE 等命令超时均不判会话异常，
     * 按 5s 间隔重试，最多 6 次（约 30s）。
     */
    private static final long PREPARE_BLACKHOLE_RETRY_MS = 5_000L;
    private static final int PREPARE_BLACKHOLE_MAX_RETRIES = 6;
    /**
     * PREPARE 收到 {@code {0x10,0xFF}}（新固件回报设备侧中继超时，指令通道仍可达）时的幂等重试次数与退避。
     *
     * <p>与「主机侧无有效回帧」分开处置：中继超时是设备明确回报的「本次没赶上」，
     * 离线未清、指令通道未断，PREPARE 属可直接重发的幂等命令，故用较短退避、较少次数；
     * 主机侧等不到任何回帧则走上面的指令通道无响应静默期路径。</p>
     */
    private static final int PREPARE_RELAY_MAX_RETRIES = 3;
    private static final long PREPARE_RELAY_BACKOFF_MS = 2_000L;
    /**
     * 无进展处置阈值（stage|exec|lastError 三元组持续不变）：288s（约 5min，与「静默 ≥5min 才可疑」对齐）。
     * 命中且阶段为 stage=10 时自动 ABORT 清空设备侧记录（含挂起）→ 连续两次确认为 Idle → 引导同包重推。
     */
    private static final long FROZEN_CONVERGE_MS = 288_000L;
    /**
     * 保现场停滞提前结束轮询阈值：执行段已写满（exec=满）但阶段零推进持续 300s，即退出执行窗巡环、
     * 交还用户「重推整包 / 停止升级」两条出路（保现场停滞口径），不直接判定升级失败。
     */
    private static final long EXEC_STALL_EXIT_MS = 300_000L;
    /**
     * 备份腿自愈窗的保现场停滞提前结束轮询阈值（放宽至 ~15min）。
     *
     * <p>START 后若 QUERY 呈 {@code udataPending≠0 ∧ udataPhase=2}，即设备备份腿因对端断电/rsp 丢失
     * 进入超时重发自愈（设备侧 re-arm 重放），此时 exec 字节零推进属预期；该形态下「5min 静止判定」
     * 放宽至 ~15min（设备 SESSION_CAP 硬顶，耗尽后自行落 stage=10 转自动收尾）。</p>
     */
    private static final long EXEC_STALL_EXIT_BACKUP_HEAL_MS = 900_000L;
    private static final long BOOT2_PREPARE_RETRY_MS = 1_500L;
    private static final long BOOT2_RAP_PROBE_RETRY_MS = 3_000L;
    private static final long BOOT2_ABORT_RETRY_MS = 5_000L;
    private static final int BOOT2_ABORT_RETRY_MAX = 13;
    private static final int BOOT2_QUERY_IDLE_RETRY_MAX = 30;
    private static final int BOOT2_PREPARE_RETRY_MAX = 5;
    private static final int BOOT2_RAP_PROBE_RETRY_MAX = 3;
    private static final int BOOT2_START_RETRY_MAX = 5;
    private static final long ABORT_BUSY_RETRY_MS = 5_000L;
    private static final long ABORT_BUSY_MAX_MS = 60_000L;
    private static final long ABORT_IDLE_WAIT_MAX_MS = 30_000L;
    private static final long ABORT_IDLE_POLL_MS = 3_000L;
    /**
     * 设备侧 FILE 上传会话固定使用 sessionId=0（与 SDK {@code FILE_UPLOAD_SESSION_ID} 一致）：
     * 供残留会话清场时，在未重新 OPEN 之前显式关闭设备侧残留的 FILE 会话。
     */
    private static final int FILE_UPLOAD_SESSION_ID = 0;
    /**
     * START 被拒 0x01（STATE_ERR 状态校验拒绝）后，等待多久再 QUERY 核对的静止窗（3~5s）。
     */
    private static final long START_REFUSAL_QUERY_DELAY_MS = 4_000L;
    /** 主线程建链/断链动作的上限等待（SDK 建链只做发起，正常毫秒级返回）。 */
    private static final long MAIN_THREAD_LINK_ACTION_TIMEOUT_MS = 10_000L;

    /** D13 专属文案：连续多轮拿不到有效回帧时给用户的处置指引。 */
    private static final String D13_RECOVERY_HINT =
            "设备连续多轮无有效回帧，请同时断电≥15s 后重上电，等约 1 分钟再重连复探";

    private final ExecutorService sessionExecutor = Executors.newSingleThreadExecutor();
    /** 静默取消收敛专用线程：避免被在途静默任务占住 sessionExecutor 时无法执行取消。 */
    private final ExecutorService silentCancelExecutor = Executors.newSingleThreadExecutor();
    /** 执行窗轮询专用单线程：与 sessionExecutor 分离，避免 START 后的自动轮询堵住业务动作线程。 */
    private final ExecutorService stagePollerExecutor = Executors.newSingleThreadExecutor();
    private final DeviceManager deviceManager = DeviceManager.getInstance();
    private final OtaForGlassesStore store = OtaForGlassesStore.getInstance();
    /** 主线程 Handler：SDK 建链内部按“主线程创建”假设 new Handler()，连接动作必须在主线程发起。 */
    private final Handler mainHandler = new Handler(Looper.getMainLooper());

    @Nullable
    private NotificationManager notificationManager;
    @Nullable
    private NotificationCompat.Builder notificationBuilder;
    /**
     * 传输期间持有的 CPU WakeLock：前台 Service 已保活进程，但灭屏后 Doze 仍会挂起 CPU，
     * 导致蓝牙帧 ACK 等待超时、传输卡死。传输阶段持有，进入终态时释放。
     */
    @Nullable
    private PowerManager.WakeLock otaWakeLock;
    /** 进度刷新节流：进度回调高频触发，最多每 200ms 更新一次。 */
    private long lastNotificationProgressUpdateMs;
    /** 通知文案去重：与上次一致的文案+进度不重复 notify，避免无意义刷新。 */
    private String lastNotificationText = "";
    private int lastNotificationPercent = Integer.MIN_VALUE;
    /** 已就该终态发过收尾通知的相位：避免同一终态重复发通知；回到在途态时复位。 */
    private int lastTerminalNotifiedPhase = Integer.MIN_VALUE;
    /**
     * 静默模式标志：由固件检测自动触发的下载+传输流程。
     * 静默模式下：失败不提示用户、用户进入界面能看到进度但不被强制停留。
     */
    private volatile boolean silentMode = false;
    /**
     * 本地调试入口标志：本次传输由设备信息页的「本地升级」入口发起（本地包，无云端固件信息）。
     * 置位后跳过云端状态改写（红点 / 静默就绪 / 会话来源）与成功上报，其余链路与正式升级完全一致。
     * 每次传输入口按传入标记重设；静默准备一律复位，避免跨会话残留。
     */
    private volatile boolean localMode = false;
    /** 在途静默任务的句柄：用户手动升级时据此打断（清除重来、不续传）。 */
    private volatile Future<?> silentTaskFuture;
    /** 在途静默取消任务：避免重复发起清场。 */
    private volatile Future<?> silentCancelFuture;
    /** 静默取消标志：置位后静默任务在检查点处提前退出，由 finally 完成清理。 */
    private volatile boolean silentCancelRequested;
    /** 静默下载的网络句柄：用户手动升级时需真正 cancel 底层下载。 */
    @Nullable
    private volatile Call silentDownloadCall;
    /** 在途静默任务 token：用来废弃取消后的旧回调。 */
    private final AtomicInteger silentTaskTokenSeed = new AtomicInteger();
    private volatile int activeSilentTaskToken;

    private volatile boolean destroyed;
    private volatile boolean serviceStopping;
    private volatile int cachedQueryStage = -1;
    private volatile long cachedQueryBundleLen = -1L;
    /** 本次上传的整包体积（含 sha256/sig 的 bundle 长度），用于判定混装包是否含 phase2 段。 */
    private volatile long cachedUploadedBundleBytes = -1L;
    private volatile int cachedBoot2Kind = VNTwin.BOOT2_KIND_NOT_CHECKED;
    private volatile int cachedRapBoot2Kind = -1;
    private volatile boolean cachedBoot2DualCapable;
    /** 执行窗自动轮询是否进行中（供 UI 显示）。 */
    private volatile boolean stagePollingActive;
    /** QUERY 85B 档 rap_fs_mount 的日志去重：同一 stage 只记一行。 */
    private volatile int rapFsLoggedStage = -1;
    /** 右耳数据区损坏是否已提示过（每会话至多一次）。 */
    private volatile boolean rapFsDebrisNotified;
    /**
     * 入口只读 QUERY 探测结果：指令通道无任何有效回帧（疑旧固件不支持 SPP OTA，或链路已断）。
     *
     * <p>为 true 时入口前置校验不再盲发带 umount 副作用的 PREPARE（免空耗与 umount 卸载残留窗口）。
     * 每次入口探测按本次 QUERY 实况重设——任一次 QUERY 有回帧即自动放行。</p>
     */
    private volatile boolean commandChannelSilentSuspected;

    /** 页面透传的升级前固件版本，仅用于升级成功上报。 */
    private volatile String otaFwFrom = "";
    /** 页面透传的目标固件版本，仅用于升级成功上报。 */
    private volatile String otaFwTo = "";

    private final DeviceManager.DeviceServiceListener deviceServiceListener =
            state -> refreshRuntimeState("Device service state changed: " + state);

    private final VNTwinOtaChanListener otaChanListener = new VNTwinOtaChanListener() {
        @Override
        public void onStateChanged(int state) {
            boolean running = state == VNTwin.OTA_CHAN_STATE_STARTING
                    || state == VNTwin.OTA_CHAN_STATE_READY
                    || state == VNTwin.OTA_CHAN_STATE_STOPPING;
            store.updateOtaChanState(state, running,
                    getString(R.string.ota_direct_ota_state_format, otaChanStateText(state)));
            updateNotificationContent(buildNotificationText());
        }

        @Override
        public void onReady() {
            store.updateStage(
                    getString(R.string.ota_direct_stage_ota_ready),
                    getString(R.string.ota_direct_detail_ota_ready));
            store.appendLog("[ota-chan] OtaChan ready");
            updateNotificationContent(buildNotificationText());
        }

        @Override
        public void onDisconnected() {
            store.updateOtaChanState(VNTwin.OTA_CHAN_STATE_IDLE, false,
                    getString(R.string.ota_direct_detail_ota_disconnected));
            store.appendLog("[ota-chan] OtaChan disconnected");
            updateNotificationContent(buildNotificationText());
        }

        @Override
        public void onDataFrame(int frameType, byte[] payload) {
            int payloadSize = payload == null ? 0 : payload.length;
            store.appendLog("[ota-chan] RX " + frameTypeLabel(frameType)
                    + " len=" + payloadSize
                    + " preview=" + toHexPreview(payload, 24));
        }

        @Override
        public void onError(int code, String message) {
            String error = "OtaChan error(" + code + "): " + message;
            store.setError(error);
            // 静默模式失败不提示用户；其余情况仅在确有在途会话（已挂通知）时更新，避免误报。
            if (!silentMode) {
                updateNotificationContent(getString(R.string.ota_notif_failed));
            }
        }
    };

    /**
     * 向 Service 投递动作。
     *
     * <p>「长时后台作业」（传输/升级/静默准备）以前台服务方式拉起，保证进程在灭屏/后台期间存活；
     * 纯交互类动作（刷新状态、撤通知、探测续走、取消静默）走普通 {@code startService}，
     * 不因一次交互就在通知栏挂出/改动通知——通知只在确有在途作业时存在。</p>
     */
    public static void sendAction(@NonNull Context context, @NonNull String action) {
        Intent intent = new Intent(context, OtaForGlassesService.class);
        intent.setAction(action);
        if (requiresForegroundService(action)) {
            ContextCompat.startForegroundService(context, intent);
        } else {
            context.startService(intent);
        }
    }

    /** 该动作是否属长时后台作业（须前台服务保活，并要求系统契约在前台通知中呈现进度）。 */
    private static boolean requiresForegroundService(@NonNull String action) {
        return ACTION_OTA_TRANSFER_EXTERNAL.equals(action)
                || ACTION_OTA_START_DIRECT.equals(action)
                || ACTION_SILENT_PREPARE.equals(action);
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
        // 不在此预挂前台通知：通知只在确有在途作业（由 onStartCommand 按动作类型拉起）时出现，
        // 避免服务常驻期间在通知栏残留一条与真实进度无关的「空闲」通知。
        store.setServiceRunning(true);
        store.updateStage(getString(R.string.ota_direct_stage_idle),
                getString(R.string.ota_direct_detail_service_created));
        refreshBoundDevice();
        refreshRuntimeState(getString(R.string.ota_direct_detail_status_refreshed));
        deviceManager.addDeviceServiceListener(deviceServiceListener);
        VNTwin.setOtaChanListener(otaChanListener);
        store.appendLog("OtaForGlassesService created");
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent == null || intent.getAction() == null) {
            return START_NOT_STICKY;
        }
        String action = intent.getAction();
        captureFirmwareVersions(intent);
        store.appendLog("[Action] " + simpleActionName(action));
        // 系统契约：以 startForegroundService 拉起时须在 5s 内 startForeground。故「长时后台作业」动作
        // 在此补挂/刷新前台通知；纯交互动作仅在已有在途作业（通知已挂）时同步，不在通知栏新挂/残留。
        if (requiresForegroundService(action)) {
            // 用「该动作将进入的阶段」作初始文案，避免挂起瞬间闪出与任务无关的旧文案。
            ensureForeground(initialNotificationTextFor(action));
        } else if (notificationBuilder != null) {
            updateNotificationContent(buildNotificationText());
        }
        switch (action) {
            case ACTION_REFRESH_STATUS:
                submitAsync(this::handleRefreshStatus);
                break;
            case ACTION_OTA_TRANSFER_EXTERNAL:
                // 本地调试入口标记随本次传输重设：正式入口不带该标记，即复位为非本地。
                localMode = intent.getBooleanExtra(EXTRA_LOCAL_PACKAGE, false);
                submitAsync(() -> handleTransferExternalPackage(
                        intent.getStringExtra(EXTRA_PACKAGE_PATH)));
                break;
            case ACTION_OTA_START_DIRECT:
                submitAsync(this::handleStartDirect);
                break;
            case ACTION_PROBE_RESUME:
                submitAsync(this::handleProbeResume);
                break;
            case ACTION_DETACH_NOTIFICATION:
                submitAsync(this::handleDetachNotification);
                break;
            case ACTION_SILENT_PREPARE:
                if (!FirmwareUpdateNoticeManager.isSilentOtaEnabled()) {
                    store.appendLog("[ota-silent] feature disabled, ignore silent prepare");
                    break;
                }
                silentCancelRequested = false;
                store.setSilentCanceling(false);
                // 静默准备是云端业务路径：复位本地调试标记，避免跨会话残留。
                localMode = false;
                final String silentFwInfoJson = intent.getStringExtra(EXTRA_FW_INFO_JSON);
                silentTaskFuture = sessionExecutor.submit(() -> {
                    try {
                        handleSilentPrepare(silentFwInfoJson);
                    } catch (Throwable throwable) {
                        store.setError(safeMessage(throwable));
                    }
                });
                break;
            case ACTION_SILENT_CANCEL:
                // 仅当确有在途静默任务时才打断：静默已完成（就绪包待升级）时不得误清，保护「静默就绪」。
                if (hasInFlightSilentTask()) {
                    // 先同步置取消标志并打断在途静默任务，使其阻塞中的下载等待尽快中断；
                    // 真正的清理与 ABORT 收敛走独立线程，避免被 sessionExecutor 中的在途静默任务堵住。
                    silentCancelRequested = true;
                    store.setSilentCanceling(true);
                    cancelSilentDownloadCall();
                    Future<?> task = silentTaskFuture;
                    if (task != null && !task.isDone()) {
                        task.cancel(true);
                    }
                    Future<?> cancelTask = silentCancelFuture;
                    if (cancelTask == null || cancelTask.isDone()) {
                        silentCancelFuture = silentCancelExecutor.submit(() -> {
                            try {
                                handleSilentCancel();
                            } catch (Throwable throwable) {
                                store.appendLog("[ota-silent] silent cancel failed: " + safeMessage(throwable));
                                store.setSilentCanceling(false);
                            }
                        });
                    }
                } else {
                    store.appendLog("[ota-silent] 无在途静默任务，忽略取消请求（保护已就绪的静默包）");
                    store.setSilentCanceling(false);
                }
                break;
            default:
                store.appendLog("Unknown action: " + action);
                break;
        }
        return START_STICKY;
    }

    @Override
    public void onDestroy() {
        destroyed = true;
        serviceStopping = true;
        releaseOtaWakeLock();
        try {
            deviceManager.removeDeviceServiceListener(deviceServiceListener);
        } catch (Throwable ignore) {
        }
        try {
            VNTwin.stopOtaChan();
        } catch (Throwable ignore) {
        }
        try {
            VNTwin.setOtaChanListener(null);
        } catch (Throwable ignore) {
        }
        sessionExecutor.shutdownNow();
        silentCancelExecutor.shutdownNow();
        stagePollerExecutor.shutdownNow();
        store.setStagePolling(false);
        store.markIdle(getString(R.string.ota_direct_detail_service_stopped));
        store.appendLog("OtaForGlassesService destroyed");
        super.onDestroy();
    }

    private void submitAsync(@NonNull ThrowingRunnable runnable) {
        sessionExecutor.submit(() -> {
            try {
                runnable.run();
            } catch (Throwable throwable) {
                String message = safeMessage(throwable);
                store.setError(message);
                if (!silentMode) {
                    updateNotificationContent(getString(R.string.ota_notif_failed));
                }
            }
        });
    }

    // ===================== 基础状态动作 =====================

    private void handleRefreshStatus() {
        refreshBoundDevice();
        int stage = deviceManager.getDeviceConnectionStage();
        refreshRuntimeState(getString(R.string.ota_direct_detail_status_refreshed));
        store.updateOtaChanState(VNTwin.getOtaChanState(), VNTwin.isOtaChanRunning(),
                getString(R.string.ota_direct_ota_state_format,
                        otaChanStateText(VNTwin.getOtaChanState())));
        store.updateLinkState(deviceManager.getDeviceConnectionStage(),
                isOtaCommandLinkAlive(),
                deviceManager.isLinkHandshakeReady(),
                stage >= DeviceConnectionStage.BIZ_READY,
                getString(R.string.ota_direct_link_stage_format, linkStageText(stage)));
        store.appendLog("[ota-link] 状态已刷新 stage=" + linkStageText(stage)
                + ", otaChan=" + otaChanStateText(VNTwin.getOtaChanState()));
        updateNotificationContent(buildNotificationText());
    }

    // ===================== OtaChan 数据通道 =====================

    private void handleCh29Connect() throws Exception {
        BluetoothDevice device = requireBoundH6Device();
        if (!deviceManager.isLinkHandshakeReady()) {
            throw new IOException(getString(R.string.ota_direct_link_not_ready));
        }
        store.updateStage(
                getString(R.string.ota_direct_stage_start_chan),
                getString(R.string.ota_direct_detail_start_chan));
        store.appendLog("[ota-chan] CONNECT begin (BBBB/29)");
        VNTwin.startOtaChan(device);
        waitForOtaChanState(VNTwin.OTA_CHAN_STATE_READY, OTA_CHAN_TIMEOUT_MS);
        store.updateStage(
                getString(R.string.ota_direct_stage_ota_ready),
                getString(R.string.ota_direct_detail_ota_ready));
        store.updateOtaChanState(VNTwin.getOtaChanState(), VNTwin.isOtaChanRunning(),
                getString(R.string.ota_direct_ota_state_format, otaChanStateText(VNTwin.getOtaChanState())));
        store.appendLog("[ota-chan] OtaChan ready");
        updateNotificationContent(buildNotificationText());
    }


    /**
     * 获取 CPU WakeLock：传输阶段用户可退出页面、灭屏，须保证 CPU 不休眠以维持蓝牙帧收发与 ACK 等待。
     */
    @SuppressLint("WakelockTimeout")
    private void acquireOtaWakeLock() {
        if (otaWakeLock != null && otaWakeLock.isHeld()) {
            return;
        }
        PowerManager pm = (PowerManager) getSystemService(Context.POWER_SERVICE);
        if (pm == null) {
            store.appendLog("[ota-wake] PowerManager unavailable, skip wake lock");
            return;
        }
        otaWakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "GlassesOta:transfer");
        otaWakeLock.setReferenceCounted(false);
        otaWakeLock.acquire();
        store.appendLog("[ota-wake] WakeLock acquired");
    }

    /** 释放 CPU WakeLock：传输进入终态或 Service 销毁时调用。 */
    private void releaseOtaWakeLock() {
        if (otaWakeLock != null && otaWakeLock.isHeld()) {
            try {
                otaWakeLock.release();
                store.appendLog("[ota-wake] WakeLock released");
            } catch (Throwable ignore) {
            }
        }
        otaWakeLock = null;
    }
    /**
     * 统一写入直连升级阶段；进入终态（完成 / 已是最新 / 失败）时释放 OTA 数据信道（OtaChan）。
     *
     * <p>SDK 的 {@code startAudio()} 以 {@code otaChanRunning} 为闸：该信道只要仍在运行，任何业务的
     * 音频采集都会被拒（翻译/转写会直接「启动失败」，错误码 2005 / `OtaChan is running`）。
     * 而 {@code otaChanRunning} 仅由 {@code stopOtaChan()} 清除，<b>不会随设备断链或复位自动复位</b>，
     * 因此流程走完必须显式释放，否则本进程内后续一切语音业务都会被它挡住。</p>
     *
     * <p>再次升级无需额外处理：{@code ensureOtaTransferReady()} 检测到信道非 READY 会自动重开。</p>
     */
    private void setDirectPhase(int phase) {
        store.setDirectPhase(phase);
        if (phase == OtaForGlassesStore.DIRECT_PHASE_DONE
                || phase == OtaForGlassesStore.DIRECT_PHASE_ALREADY_LATEST) {
            // 升级完成 / 设备已持有相同整包：本次升级会话已收尾，清掉本地未收尾记录。
            OtaForGlassesStore.clearUpgradePending(boundDeviceSn());
        }
        if (phase == OtaForGlassesStore.DIRECT_PHASE_DONE
                || phase == OtaForGlassesStore.DIRECT_PHASE_ALREADY_LATEST
                || phase == OtaForGlassesStore.DIRECT_PHASE_FAILED) {
            releaseOtaChan();
            releaseOtaWakeLock();
            // 终态：结束前台通知（成功/已最新即自动关闭；失败改发一条可清除的结果通知）。
            settleNotificationOnTerminal(phase);
        } else {
            // 回到在途态：允许下一次终态再次发收尾通知。
            lastTerminalNotifiedPhase = Integer.MIN_VALUE;
        }
    }

    /**
     * 终态收尾通知：先结束前台进度通知（使其随任务结束自动关闭、可被清除），
     * 失败态再补发一条普通结果通知，让用户离开页面后仍能感知失败并点回页面重试；
     * 成功 / 已最新属正向结果，直接自动关闭、不再打扰。
     */
    private void settleNotificationOnTerminal(int phase) {
        if (phase == lastTerminalNotifiedPhase) {
            return;
        }
        lastTerminalNotifiedPhase = phase;
        detachForegroundNotification();
        if (phase == OtaForGlassesStore.DIRECT_PHASE_FAILED && !silentMode) {
            // 失败指引/错误详情由调用方在本方法之后写入 Store，故延后到主线程再取，保证文案完整。
            mainHandler.post(this::postResultNotification);
        }
    }

    /** 释放 OTA 数据信道（幂等），避免残留阻塞后续业务（翻译/转写）的音频采集。 */
    private void releaseOtaChan() {
        if (!VNTwin.isOtaChanRunning()) {
            return;
        }
        store.appendLog("[ota-chan] 升级流程已结束，释放 OtaChan");
        VNTwin.stopOtaChan();
    }

    // ===================== 整包上传 =====================

    /**
     * 上传已就绪的升级包并等待设备确认接收（SEG_UPLOADED）。
     *
     * @return true 表示设备回 {@code SEG_PREPARE SKIP}（已持有相同整包，属正向「无需升级」，调用方不得再发 START）
     */
    private boolean uploadPreparedPackage(@NonNull PreparedPackage preparedPackage) throws Exception {
        store.appendLog("[ota-main] UPLOAD begin：SDK 当前不支持真断点续传，本次为整包重传");
        store.updateOtaUploadProgress(0, "building package bundle...", false);
        OtaPackageBundle bundle = VNTwin.buildOtaPackageBundle(
                readFileBytes(preparedPackage.payloadFile),
                readFileBytes(preparedPackage.sha256File),
                readFileBytes(preparedPackage.signatureFile));
        store.appendLog("[ota-main] bundle remotePath=" + bundle.uploadRemotePath
                + ", bytes=" + bundle.uploadBytes.length
                + ", sha256=" + bundle.pkgSha256Hex);
        registerUploadedBundleBytes(bundle.uploadBytes.length);
        store.updateOtaUploadProgress(0,
                buildOtaUploadProgressText(0L, bundle.uploadBytes.length, false), false);
        VNTwin.setOtaUploadListener((writtenBytes, totalBytes, uploadCompleted) -> {
            int percent = resolveUploadPercent(writtenBytes, totalBytes);
            store.updateOtaUploadProgress(percent,
                    buildOtaUploadProgressText(writtenBytes, totalBytes, uploadCompleted),
                    uploadCompleted);
            long now = SystemClock.elapsedRealtime();
            if (uploadCompleted || now - lastNotificationProgressUpdateMs >= 200L) {
                lastNotificationProgressUpdateMs = now;
                updateNotificationContent(buildNotificationText());
            }
        });
        OtaUploadResult uploadResult;
        try {
            uploadResult = uploadBundleTransaction(null, bundle);
        } finally {
            VNTwin.setOtaUploadListener(null);
        }
        if (uploadResult.skipped) {
            store.updateOtaUploadProgress(100, "device reported SEG_PREPARE SKIP.", true);
            store.appendLog("[ota-main] 上传被 SKIP（设备已持有相同整包）");
            return true;
        }
        store.updateOtaUploadProgress(100, "upload completed and device confirmed SEG_UPLOADED.", true);
        store.appendLog("[ota-main] 上传完成 sessionId=" + uploadResult.sessionId
                + ", openedSize=" + uploadResult.openedSize
                + ", writtenBytes=" + uploadResult.writtenBytes
                + ", writeAck=" + OtaLabels.formatOtaStatus(uploadResult.writeAckStatus)
                + ", close=" + OtaLabels.formatOtaStatus(uploadResult.closeStatus)
                + "，事务内已轮询确认 SEG_UPLOADED");
        updateNotificationContent(buildNotificationText());
        return false;
    }

    /** 会话前置核对的结论，决定上传阶段的分流走向。 */
    private enum PreCheckOutcome {
        /** QUERY 未果或设备无相关记录：按常规整包重传。 */
        UPLOAD,
        /** 设备已接收本包（stage=2 且包长一致）：跳过重传，等待发起升级。 */
        ALREADY_HOLD,
        /** 设备执行推进/待重启中（stage ∈ {3,4,5,6,7,12}）：跳过重传，交执行窗巡环接管。 */
        DEVICE_EXECUTING,
        /** 设备残留「上传半途」记录且清场未确证：不盲发重传，交界面按失败引导用户重试。 */
        RESET_FAILED
    }

    /**
     * 会话前置核对：上传前 QUERY 核对设备侧记录，判断设备当前处于哪种状态。
     *
     * <p>{@code SEG_PREPARE} 只受理 {@code stage ∈ {Idle(0), 上传中(1), 待收尾(8)}}，其余 stage 恒回
     * {@code busy(0x01)}（属持久性拒绝，非瞬态），盲目重传必然失败。故上传前先核对：</p>
     * <ul>
     *   <li>{@code stage=2(SEG_UPLOADED)} 且 {@code bundleLen} 与本包一致 → 设备已接收本包，跳过重传待发起升级；</li>
     *   <li>{@code stage ∈ {3,4,5,6,7,12}}（校验/升级/备份/待重启系）→ 设备执行推进中，跳过重传交巡环看护；</li>
     *   <li>{@code stage=1(上传中)} 且 {@code bundleLen>0}（上传半途被中断）→ 本 SDK 不支持断点续传，
     *       先 ABORT 清空设备侧进度簿、连续两次确认为 Idle，再走常规整包重传。</li>
     * </ul>
     *
     * <p>QUERY 未果不阻断：回落常规整包重传路径，由 {@code SEG_PREPARE} 侧兜底。但按回帧形态分类：
     * {@code {0x12,0xFF}} 中继超时=指令通道可达（非旧固件）；主机侧无任何回帧/链路不可用则置
     * {@link #commandChannelSilentSuspected}，交入口前置校验拦掉盲发的 PREPARE。</p>
     */
    private PreCheckOutcome preCheckDeviceState(@NonNull PreparedPackage preparedPackage) {
        long localBundleLen = preparedPackage.payloadFile.length();
        // 入口只读探测的静默标志按本次实况重设：任一次 QUERY 有回帧即自动放行（见 commandChannelSilentSuspected）。
        commandChannelSilentSuspected = false;
        OtaQueryResult queryResult;
        try {
            queryResult = VNTwin.queryOta();
        } catch (Exception queryError) {
            if (queryError instanceof OtaRelayTimeoutException) {
                // {0x12,0xFF}=新固件回报设备侧中继超时：指令通道可达、非旧固件，不置静默标志，按常规整包重传继续。
                store.appendLog("[ota-main] 会话前置核对 QUERY 中继超时（新固件回报设备侧 RPC 超时，指令通道可达）："
                        + safeMessage(queryError));
                return PreCheckOutcome.UPLOAD;
            }
            if (isOtaTransientReply(queryError)) {
                // 主机侧无任何回帧/链路不可用：疑右耳旧固件不支持 SPP OTA，或链路已断——置静默标志，
                // 交入口前置校验拦掉盲发的 PREPARE（免空耗与 umount 卸载残留窗口），改以可理解文案引导用户。
                commandChannelSilentSuspected = true;
                store.appendLog("[ota-main] 会话前置核对 QUERY 无任何回帧（非中继超时）——疑旧固件不支持 SPP OTA 或链路已断："
                        + safeMessage(queryError));
                return PreCheckOutcome.UPLOAD;
            }
            store.appendLog("[ota-main] 会话前置核对 QUERY 未果，按常规整包重传流程继续："
                    + safeMessage(queryError));
            return PreCheckOutcome.UPLOAD;
        }
        applyQuerySnapshot(queryResult);
        store.appendLog("[ota-main] 会话前置核对 QUERY stage=" + OtaLabels.formatOtaStage(queryResult.stage)
                + ", bundleLen=" + queryResult.bundleLen + ", localLen=" + localBundleLen);
        if (queryResult.stage == VNTwin.OTA_STAGE_SEG_UPLOADED
                && queryResult.bundleLen == localBundleLen) {
            return PreCheckOutcome.ALREADY_HOLD;
        }
        if (isDeviceExecutingOrPending(queryResult.stage)) {
            return PreCheckOutcome.DEVICE_EXECUTING;
        }
        if (queryResult.stage == VNTwin.OTA_STAGE_SEG_UPLOAD && queryResult.bundleLen > 0) {
            // 设备残留「上传半途」记录（stage=1 且已有接收字节）：本 SDK 不支持断点续传，
            // 直接整包重传会被设备按非零进度对照而拒绝回帧（FILE_ACK 恒不回，界面卡在「传输中 0%」）。
            // 故先 ABORT 清空设备侧进度簿、连续两次确认为 Idle，再走常规整包重传（丢弃已接收的这部分）。
            store.appendLog("[ota-main] 设备残留上传半途记录 stage=" + OtaLabels.formatOtaStage(queryResult.stage)
                    + ", 已接收=" + queryResult.bundleLen + " 字节；本 SDK 不支持断点续传，"
                    + "先 ABORT 清空设备侧进度簿再整包重传");
            if (!abortAndWaitIdle()) {
                store.appendLog("[ota-main] 上传半途记录清场未获 Idle 连续两次确认，按失败处置（不盲发重传）");
                return PreCheckOutcome.RESET_FAILED;
            }
            store.appendLog("[ota-main] 上传半途记录已清空回到 Idle，继续常规整包重传");
            // ABORT 只复位设备的 OTA 阶段/进度簿，不会关闭上次被中断的 FILE 会话；进程被划掉时
            // ch29 从未收到 FILE CLOSE，设备侧残留的 FILE 会话会导致重传数据面永不回 FILE_ACK
            // （界面卡在「传输中 0%」，且单纯 ABORT 或重建 ch29 都无法自愈）。故补 FILE CLOSE + 冷重启数据通道。
            closeStaleRemoteFileSession();
            restartOtaChanForCleanRetransmit();
            return PreCheckOutcome.UPLOAD;
        }
        return PreCheckOutcome.UPLOAD;
    }

    /**
     * 设备是否处于「执行推进 / 待重启」系阶段——即 {@code SEG_PREPARE} 恒回 {@code busy(0x01)} 的
     * 持久拒绝态：{@code SEG_VERIFYING(3), SEG_UPGRADING(4), LAP_BTH_PENDING(5),
     * RAP_BTH_DONE(6), SEG_BACKING_UP(7), RAP_BTH_PENDING(12)}。
     *
     * <p>这些阶段设备已过 START、正自行校验/升级/备份或等待重启，{@code SEG_PREPARE} 恒拒；
     * 正确处置是跳过重传、交执行窗巡环核对（含 stage=12 的 REBOOT 收尾），而非重传、重发 START 或清空设备侧记录盲动。</p>
     */
    private boolean isDeviceExecutingOrPending(int stage) {
        return stage == VNTwin.OTA_STAGE_SEG_VERIFYING
                || stage == VNTwin.OTA_STAGE_SEG_UPGRADING
                || stage == VNTwin.OTA_STAGE_LAP_BTH_PENDING
                || stage == VNTwin.OTA_STAGE_RAP_BTH_DONE
                || stage == VNTwin.OTA_STAGE_SEG_BACKING_UP
                || stage == VNTwin.OTA_STAGE_RAP_BTH_PENDING;
    }

    /**
     * 会话前置核对结论「设备已接收本包」：跳过整包重传，置传输完成、等待发起升级。
     */
    private void enterTransferDoneByPrecheck(@NonNull PreparedPackage preparedPackage) {
        // 跳过重传后本次上传主包体积仍需登记，供后续主包一致性校验（isMainPackageSettled）使用。
        registerUploadedBundleBytes(preparedPackage.payloadFile.length());
        store.updateOtaUploadProgress(100,
                "device already received this package (stage=SEG_UPLOADED), skip re-upload.", true);
        setDirectPhase(OtaForGlassesStore.DIRECT_PHASE_TRANSFER_DONE);
        store.updateStage("OTA Main", getString(R.string.ota_direct_stage_transfer_done));
        store.appendLog("[ota-main] 会话前置核对：设备已接收本包（stage=2 同包），跳过整包重传，等待发起升级");
        updateNotificationContent(buildNotificationText());
    }

    /**
     * 会话前置核对结论「设备执行推进/待重启中」：跳过整包重传，直接交执行窗巡环看护。
     */
    private void enterExecutingPollingByPrecheck(@NonNull PreparedPackage preparedPackage) {
        registerUploadedBundleBytes(preparedPackage.payloadFile.length());
        store.appendLog("[ota-main] 会话前置核对：设备执行中，跳过整包重传，转执行窗巡环接管");
        setDirectPhase(OtaForGlassesStore.DIRECT_PHASE_UPGRADING);
        store.updateStage("OTA Command", getString(R.string.ota_direct_stage_upgrading));
        store.updateOtaUploadProgress(0, "device executing start", true);
        updateNotificationContent(buildNotificationText());
        startDirectUpgradePolling();
    }

    /**
     * {@code SEG_PREPARE} 回 {@code busy(0x01)} 后的分流。
     *
     * <p>0x01 属持久性拒绝——设备侧进度记录 {@code stage ∉ {Idle, 上传中, 待收尾}} 时恒拒，
     * 同参重发同帧必拒，继续重试 prepare 纯属空转。此时唯一正确动作是 QUERY 读 stage 后按状态处置：</p>
     * <ul>
     *   <li>{@code stage=2(SEG_UPLOADED)} 且同包 → 设备已接收本包，免重传直接待发起升级；</li>
     *   <li>{@code stage ∈ {3,4,5,6,7,12}} → 设备执行推进/待重启中，交执行窗巡环看护；</li>
     *   <li>{@code stage=10(ABORT_NEED_RETRY)} → 断电收敛态，按 ABORT 清场后引导整包重传；</li>
     *   <li>其余（残留他包/未收尾）→ 按 ABORT 清空设备侧记录 → 引导用户重试走「清除后整包重传」。</li>
     * </ul>
     *
     * @return true 表示已在内部完成分流（调用方直接返回），false 表示 QUERY 未果无法分流
     *         （调用方按失败提示用户重试，不做清场盲动）。
     */
    private boolean routeAfterPrepareBusy(@NonNull PreparedPackage preparedPackage) {
        OtaQueryResult busyQuery = tryQueryOtaOnce();
        if (busyQuery == null) {
            store.appendLog("[ota-main] SEG_PREPARE busy 后 QUERY 分流未果，按失败提示重试（不做清场盲动）");
            return false;
        }
        store.appendLog("[ota-main] SEG_PREPARE busy 分流：stage="
                + OtaLabels.formatOtaStage(busyQuery.stage) + ", bundleLen=" + busyQuery.bundleLen
                + ", lastError=0x" + hexInt(busyQuery.lastError));
        if (busyQuery.stage == VNTwin.OTA_STAGE_SEG_UPLOADED
                && busyQuery.bundleLen == preparedPackage.payloadFile.length()) {
            enterTransferDoneByPrecheck(preparedPackage);
            return true;
        }
        if (isDeviceExecutingOrPending(busyQuery.stage)) {
            enterExecutingPollingByPrecheck(preparedPackage);
            return true;
        }
        if (busyQuery.stage == VNTwin.OTA_STAGE_ABORT_NEED_RETRY) {
            store.appendLog("[ota-main] SEG_PREPARE busy 分流：stage=10 断电收敛态，"
                    + "ABORT 清空设备侧记录后引导整包重传");
            boolean stage10Cleared = abortAndWaitIdle();
            store.appendLog("[ota-main] SEG_PREPARE busy 分流 stage=10 清场"
                    + (stage10Cleared ? "完成（连续两次确认为 Idle）" : "未获 Idle 连续两次确认"));
            // 清场未确证时不得谎报「已重置」，降级为保守提示（重试 + 断电重上电兜底）。
            String stage10Guide = stage10Cleared
                    ? getString(R.string.ota_direct_progress_stage10_converged)
                    : getString(R.string.ota_direct_session_clear_failed);
            setDirectPhase(OtaForGlassesStore.DIRECT_PHASE_FAILED);
            store.setOtaFailureGuide(stage10Guide);
            store.setError(stage10Guide);
            updateNotificationContent(getString(R.string.ota_notif_failed));
            return true;
        }
        store.appendLog("[ota-main] SEG_PREPARE busy 分流：stage=" + OtaLabels.formatOtaStage(busyQuery.stage)
                + " 属残留记录/未收尾，ABORT 清空设备侧记录后引导重试");
        boolean residualCleared = abortAndWaitIdle();
        store.appendLog("[ota-main] SEG_PREPARE busy 分流残留记录清场"
                + (residualCleared ? "完成（连续两次确认为 Idle）" : "未获 Idle 连续两次确认"));
        // 清场未确证时不得谎报「已清除」，降级为保守提示（重试 + 断电重上电兜底）。
        String residualGuide = residualCleared
                ? getString(R.string.ota_direct_prepare_busy_guide)
                : getString(R.string.ota_direct_session_clear_failed);
        setDirectPhase(OtaForGlassesStore.DIRECT_PHASE_FAILED);
        store.setOtaFailureGuide(residualGuide);
        store.setError(residualGuide);
        updateNotificationContent(getString(R.string.ota_notif_failed));
        return true;
    }

    /**
     * boot2 子会话 SEG_PREPARE 命中 {@code busy(0x01)} 时的分流（boot2 子会话先查）。
     *
     * <p>{@code 0x01} 是持久性拒绝——设备 LAP 进度记录 {@code stage ∉ {Idle(0), 上传中(1), 待收尾(8)}}
     * 时恒拒，同参重发必拒，故唯一正确动作是 QUERY 读 stage 后分流：</p>
     * <ul>
     *   <li>记录长度与本次 boot2 资产一致 → 设备已持有本包，<b>免重传</b>，按 SKIP 续走 START；</li>
     *   <li>执行/待重启系 {@code stage ∈ {3,4,5,6,7,12}} → 上一会话在途，<b>禁清设备侧记录</b>，
     *       本次 boot2 刷写放弃（清记录会破坏在途会话）；</li>
     *   <li>其余（残留他包/未收尾/断电收敛态）→ ABORT 清空设备侧记录 → Idle 连续两次确认 → 重新上传一次。</li>
     * </ul>
     *
     * @return 续走所需的 {@link OtaUploadResult}（免重传时 {@code skipped=true}）；
     *         null 表示无法安全分流，调用方按「boot2 刷写未确证」处置。
     */
    @Nullable
    private OtaUploadResult routeBoot2PrepareBusy(@NonNull OtaBoot2Bundle bundle) throws Exception {
        OtaQueryResult busyQuery = tryQueryOtaOnce();
        if (busyQuery == null) {
            store.appendLog("[boot2] SEG_PREPARE busy 后 QUERY 分流未果，按 boot2 刷写未确证处置（不清场盲动）");
            return null;
        }
        store.appendLog("[boot2] SEG_PREPARE busy 分流：stage="
                + OtaLabels.formatOtaStage(busyQuery.stage) + ", bundleLen=" + busyQuery.bundleLen
                + ", lastError=0x" + hexInt(busyQuery.lastError));
        if (busyQuery.stage == VNTwin.OTA_STAGE_SEG_UPLOADED
                && busyQuery.bundleLen == bundle.uploadBytes.length) {
            store.appendLog("[boot2] 设备已持有本 boot2 包（stage=2 同长度），免重传，续走 START");
            OtaUploadResult skipped = new OtaUploadResult();
            skipped.remotePath = bundle.uploadRemotePath;
            skipped.segPrepareStatus = 0x03;
            skipped.skipped = true;
            return skipped;
        }
        if (isDeviceExecutingOrPending(busyQuery.stage)) {
            store.appendLog("[boot2] 设备执行/待重启中（stage=" + OtaLabels.formatOtaStage(busyQuery.stage)
                    + "），禁清设备侧记录，本次 boot2 刷写放弃，请待本轮会话结束后重试");
            return null;
        }
        store.appendLog("[boot2] 残留记录/断电收敛态（stage=" + OtaLabels.formatOtaStage(busyQuery.stage)
                + "），ABORT 清空设备侧记录后重新上传一次");
        if (!abortAndWaitIdle()) {
            store.appendLog("[boot2] ABORT 后未获 Idle 连续两次确认，按 boot2 刷写未确证处置");
            return null;
        }
        try {
            return uploadBundleTransaction(bundle, null);
        } catch (OtaPrepareBusyException again) {
            store.appendLog("[boot2] 清场后 SEG_PREPARE 仍 busy，放弃本次 boot2 刷写：" + safeMessage(again));
            return null;
        }
    }



    /**
     * 静默准备：解析固件信息 → 下载整包 → 自动走传输流程。
     * 全程静默：出错不弹 Toast，只写日志。
     * 若已有升级任务在跑（directPhase != IDLE）则直接跳过，避免冲突。
     */
    private void handleSilentPrepare(@Nullable String fwInfoJson) {
        if (TextUtils.isEmpty(fwInfoJson)) {
            store.appendLog("[ota-silent] fwInfoJson empty, skip");
            FirmwareUpdateNoticeManager.markSilentCheckConsumed(boundDeviceSn());
            return;
        }
        // 已有任务在跑不重复触发
        int currentPhase = store.getSnapshot().directPhase;
        if (currentPhase != OtaForGlassesStore.DIRECT_PHASE_IDLE) {
            store.appendLog("[ota-silent] already running phase=" + currentPhase + ", skip");
            FirmwareUpdateNoticeManager.markSilentCheckConsumed(boundDeviceSn());
            return;
        }
        final int silentTaskToken = silentTaskTokenSeed.incrementAndGet();
        activeSilentTaskToken = silentTaskToken;
        silentMode = true;
        // 静默流程不做恢复续走：清掉该设备历史残留的未收尾记录，
        // 避免重进 App 时被旧 pending 标记误判为「未完成升级」而弹恢复框。
        OtaForGlassesStore.clearUpgradePending(boundDeviceSn());
        // 本次静默对检测窗口的归宿：默认「有效」(12h)；仅「电量未上报」这类瞬时未就绪 → 短窗口重试。
        boolean retryFastCheck = false;
        try {
            if (silentCancelRequested) {
                store.appendLog("[ota-silent] cancelled before prepare, skip");
                return;
            }

            LatestFwRspV2 rsp = new Gson().fromJson(fwInfoJson, LatestFwRspV2.class);
            if (rsp == null || rsp.getData() == null) {
                store.appendLog("[ota-silent] parse fw info failed, skip. json=" + fwInfoJson);
                return;
            }
            LatestFwInfoV2 fwInfo = rsp.getData();
            LatestFwInfoV2.PackageDTO directPackage = fwInfo.getDirectPackage();
            if (directPackage == null) {
                store.appendLog("[ota-silent] no direct package, skip");
                return;
            }

            // 传输前电量门槛 静默模式：不达标不下载、不传输、不提示用户，记日志+埋点后跳过，等下次触发再检查。
            int phoneBattery = getPhoneBatteryPercent();
            if (phoneBattery < 0) {
                store.appendLog("[ota-silent] phone battery unknown, skip");
                retryFastCheck = true;
                return;
            }
            if (phoneBattery < MIN_PHONE_BATTERY_FOR_OTA) {
                store.appendLog("[ota-silent] phone battery low: " + phoneBattery + "%, skip");
                return;
            }
            int glassesBattery = deviceManager.getBattery();
            if (glassesBattery < 0) {
                store.appendLog("[ota-silent] glasses battery unknown, skip");
                retryFastCheck = true;
                return;
            }
            if (glassesBattery < MIN_GLASSES_BATTERY_FOR_OTA) {
                store.appendLog("[ota-silent] glasses battery low: " + glassesBattery + "%, skip");
                return;
            }

            // 记录固件版本供上报
            VNDeviceInfo deviceInfo = deviceManager.getDeviceInfo();
            otaFwFrom = deviceInfo == null || deviceInfo.getFwVer() == null ? "" : deviceInfo.getFwVer();
            otaFwTo = fwInfo.getVerName() == null ? "" : fwInfo.getVerName();

            store.appendLog("[ota-silent] start silent download, fwId=" + fwInfo.getId()
                    + ", type=" + directPackage.getType());

            // 下载阶段：更新 Store 状态，用户进入界面时能看到下载进度
            store.setDirectPhase(OtaForGlassesStore.DIRECT_PHASE_DOWNLOADING);
            store.updateOtaUploadProgress(0, getString(R.string.ota_direct_progress_downloading_with_percent, 0), false);

            // 同步等待下载完成（sessionExecutor 单线程，阻塞不影响其他业务）
            File otaDir = getExternalFilesDir("VenusOTATemp");
            if (otaDir == null) {
                store.appendLog("[ota-silent] external files dir null, skip");
                return;
            }
            final CountDownLatch downloadLatch = new CountDownLatch(1);
            final File[] downloadedFile = new File[1];
            final Exception[] downloadError = new Exception[1];

            // TODO backend service: downloadFirmware
            // silentDownloadCall = downloadCall;

            // 同步等待下载完成（sessionExecutor 单线程，阻塞不影响其他业务）
            // 5 分钟超时：回调一直不来时按下载失败处理，避免线程永久阻塞占用单线程池
            boolean downloaded = downloadLatch.await(300, TimeUnit.SECONDS);
            if (!downloaded) {
                downloadError[0] = new Exception("download timeout after 300s");
            }
            if (downloadError[0] != null || downloadedFile[0] == null) {
                store.appendLog("[ota-silent] download failed: "
                        + (downloadError[0] == null ? "null file" : downloadError[0].getMessage()));
                return;
            }
            store.appendLog("[ota-silent] download success: " + downloadedFile[0].getAbsolutePath());
            if (silentCancelRequested) {
                store.appendLog("[ota-silent] cancelled after download, skip transfer");
                return;
            }

            // 下载完成，自动走传输流程（复用现有传输逻辑，静默路径跳过 boot2 前置校验）
            handleTransferExternalPackage(downloadedFile[0].getAbsolutePath());
        } catch (Throwable t) {
            // 静默模式：任何异常都只记日志，不提示用户；但仍上报埋点
            store.appendLog("[ota-silent] silent prepare error: " + safeMessage(t));
        } finally {
            // 静默模式分两种结局：
            //  · 传输完成（TRANSFER_DONE / ALREADY_LATEST）：包已就绪，做检查点②（比较 B）核对，
            //    通过则置「静默就绪」+ 红点，且不登记未收尾记录（静默完成不弹「继续升级」框，需求 2.6）；
            //  · 失败/中断/下载中：复位静默瞬态、清掉旧记录，不弹恢复框，等下次版本检测（12h 节奏）重走。
            int finalPhase = store.getSnapshot().directPhase;
            boolean silentCompleted = finalPhase == OtaForGlassesStore.DIRECT_PHASE_TRANSFER_DONE
                    || finalPhase == OtaForGlassesStore.DIRECT_PHASE_ALREADY_LATEST;
            boolean silentReadyMarked = false;
            if (silentMode && !silentCancelRequested && silentCompleted) {
                silentReadyMarked = verifyAndMarkSilentReady();
            } else if (silentMode && !silentCancelRequested) {
                store.appendLog("[ota-silent] silent prepare not completed, reset to IDLE");
                store.resetSilentPrepare();
                OtaForGlassesStore.clearSilentReady(boundDeviceSn());
                // 静默未完成：一并清除未收尾记录，中断后不弹恢复提示
                OtaForGlassesStore.clearUpgradePending(boundDeviceSn());
                // 失败/中断态清空本次记录的固件版本，避免污染下次手动升级的埋点版本号
                otaFwFrom = "";
                otaFwTo = "";
                // 未实际完成下载/传输：释放占用（信道/唤醒锁）并撤掉前台通知，不在后台残留
                releaseOtaChan();
                releaseOtaWakeLock();
                detachForegroundNotification();
            }
            clearSilentDownloadCall(null, silentTaskToken);
            if (activeSilentTaskToken == silentTaskToken) {
                activeSilentTaskToken = 0;
            }
            silentMode = false;
            // 回执检测侧：决定 lastCheck 按 12h 计还是短窗口重试。
            // 静默已完成待升级 → 置为过期，令下次进入 App 即复查并弹窗提示（不必等 12h）；
            // 仅「电量未上报」这类瞬时未就绪走短窗口重试；其余（含进入下载态、电量不足、无包、目录异常等）按 12h 计。
            String reportSn = boundDeviceSn();
            if (silentReadyMarked) {
                FirmwareUpdateNoticeManager.markSilentCheckReadyForPrompt(reportSn);
            } else if (retryFastCheck) {
                FirmwareUpdateNoticeManager.markSilentCheckRetryFast(reportSn);
            } else {
                FirmwareUpdateNoticeManager.markSilentCheckConsumed(reportSn);
            }
        }
    }

    /**
     * 检查点②（提示前）：静默传输完成后核对「云端最新 == 已暂存版本」（比较 B，见设计 §4.7）。
     *
     * <p>通过 → 置「静默就绪」+ 红点：静默已把云端最新包传到设备，用户随后点「升级」可跳过前两步
     * （比较 A「设备需升级」由此蕴含成立）。不通过（云端已更新 / 已无直连包 / 无有效响应）→
     * 不提示用户，复位静默瞬态、清除就绪标记，交下次版本检测周期（12h）重新静默，<b>不做立即重试</b>。</p>
     *
     * @return 是否已置「静默就绪」（true 时检测侧会把 lastCheck 置为过期，令下次进入 App 即弹窗提示）
     */
    private boolean verifyAndMarkSilentReady() {
        String sn = boundDeviceSn();
        CloudLatestFw cloud = fetchCloudLatestDirectFw();
        boolean stillLatest = cloud != null && cloud.hasDirectPackage
                && !TextUtils.isEmpty(otaFwTo) && otaFwTo.equals(cloud.verName);
        if (stillLatest) {
            // 一并落盘已暂存的原始升级包路径：进程重启后内存态包路径会丢，届时据此重新发起升级。
            String stagedPath = store.getSnapshot().inputPackagePath;
            OtaForGlassesStore.markSilentReady(sn, otaFwTo, stagedPath == null ? "" : stagedPath);
            // 红点：静默路径置红点必然满足比较 A（已暂存版本一定比已烧录新），故此处直接置位。
            FirmwareUpdateNoticeManager.updateCurrentDeviceHasNewVersion(true);
            store.appendLog("[ota-silent] 静默完成：云端版本 " + cloud.verName
                    + " 与已暂存一致，置「静默就绪」与红点，sn=" + sn);
        } else {
            String reason = cloud == null ? "云端核对无有效响应"
                    : (!cloud.hasDirectPackage ? "云端已无直连升级包" : "云端已更新为 " + cloud.verName);
            store.appendLog("[ota-silent] 静默完成但比较 B 未通过（" + reason + "，已暂存=" + otaFwTo
                    + "）：不置红点/就绪，复位静默瞬态待下次周期重新静默");
            store.resetSilentPrepare();
            OtaForGlassesStore.clearSilentReady(sn);
            OtaForGlassesStore.clearUpgradePending(sn);
            otaFwFrom = "";
            otaFwTo = "";
        }
        // 静默任务已收尾：释放 OTA 信道与唤醒锁、撤掉前台通知，避免后台残留（尤其信道会阻塞音频业务）。
        releaseOtaChan();
        releaseOtaWakeLock();
        detachForegroundNotification();
        return stillLatest;
    }

    /**
     * 停止并清除当前静默任务（用户手动「检测并升级」时调用）。
     *
     * <p>纪律：一律「清除重来、不做续传」——打断在途静默任务，复位静默写入的瞬态状态，
     * 清除未收尾记录与「静默就绪」标记，撤掉前台通知，交手动流程从下载起重走。</p>
     *
     * <p>本方法经 {@code silentCancelExecutor} 独立线程执行，避免被 {@code sessionExecutor}
     * 中的在途静默任务堵住。打断在途任务所需的「置 {@link #silentCancelRequested}、cancel future、
     * cancel 下载 Call」均已由 {@code onStartCommand} 在投递前同步完成，此处不再重复。</p>
     */
    private void handleSilentCancel() {
        int phase = store.getSnapshot().directPhase;
        boolean shouldAbortDeviceSession = phase == OtaForGlassesStore.DIRECT_PHASE_PREPARING
                || phase == OtaForGlassesStore.DIRECT_PHASE_TRANSFERRING
                || phase == OtaForGlassesStore.DIRECT_PHASE_TRANSFER_DONE;
        if (shouldAbortDeviceSession || VNTwin.isOtaChanRunning()) {
            store.appendLog("[ota-silent] 尝试清除设备侧静默记录");
            boolean cleared = abortAndWaitIdle();
            store.appendLog("[ota-silent] 设备侧静默记录清除" + (cleared ? "成功" : "未确认"));
        }
        silentTaskFuture = null;
        silentDownloadCall = null;
        activeSilentTaskToken = 0;
        silentMode = false;

        String sn = boundDeviceSn();
        store.appendLog("[ota-silent] 清除静默任务：复位状态、清未收尾记录与静默就绪标记，sn=" + sn);
        // 复位静默写入的下载/传输瞬态字段，避免残留进度或失败指引。
        store.resetSilentPrepare();
        // 清除重来：手动流程必须从下载起走，不复用静默阶段已准备出的本地升级包。
        store.clearPreparedPackage("[ota-silent] manual takeover cleared prepared package");
        // 清除重来：清未收尾记录与「静默就绪」标记，手动流程从下载起完整重走。
        OtaForGlassesStore.clearUpgradePending(sn);
        OtaForGlassesStore.clearSilentReady(sn);
        releaseOtaChan();
        releaseOtaWakeLock();
        // 撤掉静默遗留的前台通知，不在通知栏残留进度。
        detachForegroundNotification();
        // 注：silentCanceling 已由上方 resetSilentPrepare() 一并复位并广播，无需重复置位。
    }

    private boolean hasInFlightSilentTask() {
        Future<?> cancelTask = silentCancelFuture;
        if (cancelTask != null && !cancelTask.isDone()) {
            return true;
        }
        Future<?> task = silentTaskFuture;
        if (task != null && !task.isDone()) {
            return true;
        }
        Call downloadCall = silentDownloadCall;
        if (downloadCall != null && !downloadCall.isCanceled()) {
            return true;
        }
        int phase = store.getSnapshot().directPhase;
        return silentMode && (phase == OtaForGlassesStore.DIRECT_PHASE_DOWNLOADING
                || phase == OtaForGlassesStore.DIRECT_PHASE_PREPARING
                || phase == OtaForGlassesStore.DIRECT_PHASE_TRANSFERRING);
    }

    private boolean isSilentTaskTokenActive(int taskToken) {
        return !silentCancelRequested && isSilentTaskTokenCurrent(taskToken);
    }

    private boolean isSilentTaskTokenCurrent(int taskToken) {
        return activeSilentTaskToken == taskToken;
    }

    private void cancelSilentDownloadCall() {
        Call downloadCall = silentDownloadCall;
        if (downloadCall == null || downloadCall.isCanceled()) {
            return;
        }
        try {
            downloadCall.cancel();
            store.appendLog("[ota-silent] cancel underlying download call");
        } catch (Throwable throwable) {
            store.appendLog("[ota-silent] cancel download call failed: " + safeMessage(throwable));
        }
    }

    private void clearSilentDownloadCall(@Nullable Call expectedCall, int taskToken) {
        if (!isSilentTaskTokenCurrent(taskToken)) {
            return;
        }
        if (expectedCall == null || silentDownloadCall == expectedCall) {
            silentDownloadCall = null;
        }
    }

    /** 读取手机当前电量百分比，读取失败返回 -1 */
    private int getPhoneBatteryPercent() {
        try {
            Intent status = registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
            if (status == null) {
                return -1;
            }
            int level = status.getIntExtra(BatteryManager.EXTRA_LEVEL, -1);
            int scale = status.getIntExtra(BatteryManager.EXTRA_SCALE, -1);
            if (level < 0 || scale <= 0) {
                return -1;
            }
            return (int) (level * 100f / scale);
        } catch (Throwable t) {
            store.appendLog("[ota-silent] read phone battery failed: " + t.getMessage());
            return -1;
        }
    }

    // ===================== 直连升级（正式业务） =====================
    //
    // 全流程自动决策：链路自行建立、不停机等待人工应答，阶段通过 Store.directPhase 回传正式页。

    /**
     * 正式业务「传输」：建链 → 识别升级包 → <b>会话前置核对</b> → boot2 前置校验 → 上传整包 → 等设备确认接收。
     *
     * <p>前置核对须先于 boot2 前置校验：设备侧若已残留上一轮主包会话记录（stage 非受理态），
     * boot2 刷写的 {@code SEG_PREPARE} 必恒回 {@code busy(0x01)}，先跑前置校验会卡在「boot2 刷写未完成」。</p>
     */
    private void handleTransferExternalPackage(@Nullable String packagePath) {
        // 入口即登记未收尾会话：本流程从此刻起可能改动设备侧升级记录，
        // 一旦进程被杀，下次启动可凭此记录重新探测设备侧状态并续走。
        // 静默流程例外：静默传输被任何场景中断后不弹恢复提示，不登记 pending，
        // 等下次版本检测重新走下载+传输流程；手动流程仍正常登记以便恢复续走。
        if (!silentMode) {
            markUpgradePending(packagePath);
        }
        // 传输阶段后台执行：灭屏后持 WakeLock 保证蓝牙传输不中断。
        acquireOtaWakeLock();
        store.setOtaFailureGuide("");
        // 会话起点：清掉上次升级可能残留的右耳数据区告警（与 clearFailureGuide 同处复位，保证本次从干净态开始）。
        resetRapFsDebrisSession();
        if (!silentMode) {
            // 入口先进入「设备准备」：boot2 前置检查/boot2 刷写、boot2 刷写后复位重连等待都发生在主包传输之前，
            // 此期间不具百分比语义，界面呈现「准备中」而非与实际不符的「传输中…0%」。
            // 静默流程完全不涉及 boot2（不读、不判、不刷、不做 PREPARE），故不进入「设备准备」态，
            // 直接沿用 handleSilentPrepare 写入的「下载中」态，直至真正开始上传再置 TRANSFERRING。
            setDirectPhase(OtaForGlassesStore.DIRECT_PHASE_PREPARING);
            store.updateStage("OTA Main", getString(R.string.ota_direct_stage_preparing));
        }
        boolean skipped;
        try {
            ensureDirectUpgradeLink();
            PreparedPackage preparedPackage = resolveDirectPackage(packagePath);
            // 会话前置核对：必须先于 boot2 前置校验执行。设备侧若已残留主包会话记录
            // （stage ∉ {Idle(0), 上传中(1), 待收尾(8)}），boot2 刷写的 SEG_PREPARE 必恒回 busy(0x01)
            // （持久性拒绝）——先跑前置校验会卡在「boot2 刷写未完成」，用户重试必然原样复现。
            PreCheckOutcome preCheckOutcome = preCheckDeviceState(preparedPackage);
            // 本地调试入口（localMode）：版本策略「全部放行」——不做「设备已持有同包」的短路，
            // 一律继续走常规整包上传；设备侧若确已持有同包，SEG_PREPARE 会回 busy 并在 QUERY 分流处兜底。
            if (preCheckOutcome == PreCheckOutcome.ALREADY_HOLD && !localMode) {
                // 检查点①命中：设备已持有本整包，跳过传输，直接进检查点②（静默完成 / 手动待发起升级）。
                enterTransferDoneByPrecheck(preparedPackage);
                return;
            }
            if (preCheckOutcome == PreCheckOutcome.DEVICE_EXECUTING) {
                if (silentMode) {
                    // 静默不碰业务逻辑：设备正在执行推进/待重启时不得接管轮询，放弃本轮静默，留下次周期/手动流程处置。
                    store.appendLog("[ota-silent] 设备执行推进/待重启中，静默不接管、放弃本轮");
                    return;
                }
                enterExecutingPollingByPrecheck(preparedPackage);
                return;
            }
            if (preCheckOutcome == PreCheckOutcome.RESET_FAILED) {
                if (silentMode) {
                    // 静默不提示用户：残留「上传半途」记录清场未确证时放弃本轮，留下次周期重走。
                    store.appendLog("[ota-silent] 设备残留上传记录清场未确证，静默放弃本轮");
                    return;
                }
                // 设备残留「上传半途」记录且清场未确证：不盲发整包重传（必被设备拒回帧而卡死），
                // 按失败提示用户重试（清场未确证时不得谎报「已重置」，降级为保守提示）。
                String resetFailedGuide = getString(R.string.ota_direct_session_clear_failed);
                setDirectPhase(OtaForGlassesStore.DIRECT_PHASE_FAILED);
                store.setOtaFailureGuide(resetFailedGuide);
                store.setError(resetFailedGuide);
                updateNotificationContent(getString(R.string.ota_notif_failed));
                return;
            }
            // 静默流程完全不涉及 boot2：跳过 boot2 前置校验（正式升级时若判定需刷 boot2，按原逻辑重传整包兜底）。
            if (!silentMode && !ensureBoot2ReadyBeforeUpload()) {
                return;
            }
            // 设备准备已确证完成，此刻才正式进入主包传输：置 TRANSFERRING，进度自 0 起算。
            ensureDirectUpgradeLink();
            setDirectPhase(OtaForGlassesStore.DIRECT_PHASE_TRANSFERRING);
            store.updateStage("OTA Main", getString(R.string.ota_direct_stage_transferring));
            try {
                skipped = uploadPreparedPackage(preparedPackage);
            } catch (OtaPrepareBusyException prepareBusy) {
                // SEG_PREPARE 回 busy(0x01)（持久性拒绝）：同参重发恒拒，改走 QUERY 读 stage 分流。
                store.appendLog(safeMessage(prepareBusy) + "，转 QUERY 分流");
                if (!routeAfterPrepareBusy(preparedPackage)) {
                    setDirectPhase(OtaForGlassesStore.DIRECT_PHASE_FAILED);
                    store.setOtaFailureGuide(getString(R.string.ota_direct_prepare_busy_guide));
                    store.setError(getString(R.string.ota_direct_prepare_busy_guide));
                    updateNotificationContent(getString(R.string.ota_notif_failed));
                }
                return;
            }
        } catch (Throwable throwable) {
            setDirectPhase(OtaForGlassesStore.DIRECT_PHASE_FAILED);
            store.setError(safeMessage(throwable));
            updateNotificationContent(getString(R.string.ota_notif_failed));
            return;
        }
        if (skipped) {
            // 设备报告 SEG_PREPARE SKIP：已持有相同整包，属正向收尾（免上传、免 START）。
            // 若继续 START，设备必以 0x01 STATE_ERR 拒绝。
            settleAlreadyLatest();
            return;
        }
        setDirectPhase(OtaForGlassesStore.DIRECT_PHASE_TRANSFER_DONE);
        store.updateStage("OTA Main", getString(R.string.ota_direct_stage_transfer_done));
        store.appendLog("[ota-main] TRANSFER done，等待发起升级");
        updateNotificationContent(buildNotificationText());
    }

    /**
     * 正向收尾：「设备已持有相同整包」。
     *
     * <p>触发场景：① 上传前设备回 {@code SEG_PREPARE SKIP}（整包 SHA256 相同）；② START 被拒
     * {@code 0x01} 后 QUERY 核对为 {@code Idle(0)} 且包长与执行量皆空（无包可升，等同已最新）。
     * 两种场景都不得按失败处理，也禁止再发 START（必被 {@code 0x01} 状态校验拒绝）。</p>
     */
    private void settleAlreadyLatest() {
        store.updateOtaUploadProgress(100, getString(R.string.ota_direct_progress_already_latest), true);
        store.updateStage("OTA Main", getString(R.string.ota_direct_stage_already_latest));
        setDirectPhase(OtaForGlassesStore.DIRECT_PHASE_ALREADY_LATEST);
        store.setError("");
        store.appendLog("[ota-main] 设备已持有相同整包（免上传），按「无需升级」正向收尾");
        updateNotificationContent(getString(R.string.ota_notif_completed));
        // 正向收尾同样清掉告警：本次未发生升级，不应把上一次的瞬态告警带到下一次。
        resetRapFsDebrisSession();
    }

    /**
     * 取用本次要上传的升级包：优先使用正式页给定路径；路径缺失时复用 Service 侧已就绪的包
     * （正式页重建后本地路径丢失，但包仍在设备本地磁盘上）。
     */
    @NonNull
    private PreparedPackage resolveDirectPackage(@Nullable String packagePath) throws Exception {
        if (packagePath == null || packagePath.trim().isEmpty()) {
            store.appendLog("[ota-pkg] 未携带包路径，复用 Service 侧已就绪的升级包");
            return requirePreparedPackage();
        }
        File packageFile = new File(packagePath);
        store.setInputPackagePath(packageFile.getAbsolutePath());
        store.appendLog("[ota-pkg] 识别正式升级包 " + packageFile.getAbsolutePath());
        PreparedPackage preparedPackage = preparePackage(packageFile);
        store.setPreparedPackage(
                preparedPackage.preparedRoot.getAbsolutePath(),
                preparedPackage.payloadFile.getAbsolutePath(),
                preparedPackage.payloadFile.getName(),
                preparedPackage.payloadFile.length(),
                preparedPackage.expectedSha256,
                preparedPackage.actualSha256,
                preparedPackage.signatureFile.getAbsolutePath(),
                preparedPackage.signatureFile.getName(),
                preparedPackage.signatureFile.length());
        return preparedPackage;
    }

    /**
     * boot2 成功后，主包会话必须按新轮次重启：丢弃旧 prepared/uploaded 快照，仅保留原始包来源重新 prepare。
     *
     * <p>设备回 {@code 0x09 BOOT2_REQUIRED} 时已清掉设备侧主包记录。此后若继续复用旧 prepared package 或
     * 直接重发 START，就会落入「Package not prepared yet」或设备回 {@code 0x03 ALL_SKIP} 的假收敛。
     * 因此一律按「新的整包升级轮次」重启：保留原始包路径、清空旧主包运行态、重新 prepare 并整包重传。</p>
     *
     * @param preservedSilentReadyPath 进入升级前读取到的静默就绪包路径。调用方会在进入升级时清除 silent-ready 标记，
     *                                 故需提前缓存，供 boot2 后重启主包流程兜底使用。
     * @return true 表示整包已重传完成，可继续发 START；false 表示已在内部完成失败/分流处置，调用方直接返回。
     */
    private boolean restartMainUpgradeAfterBoot2(@Nullable String preservedSilentReadyPath) throws Exception {
        String restartPackagePath = resolveBoot2RestartPackagePath(preservedSilentReadyPath);
        if (TextUtils.isEmpty(restartPackagePath)) {
            String missingGuide = getString(R.string.ota_direct_resume_package_missing);
            store.appendLog("[ota-cmd] boot2 后主包来源缺失，无法重建整包流程：" + missingGuide);
            setDirectPhase(OtaForGlassesStore.DIRECT_PHASE_FAILED);
            store.setOtaFailureGuide(missingGuide);
            store.setError(missingGuide);
            updateNotificationContent(getString(R.string.ota_notif_failed));
            return false;
        }

        // 设备已因 0x09 清掉主包记录：当前 prepared/uploaded 快照全部作废，但未收尾记录要改指向可重建的原始包。
        markUpgradePending(restartPackagePath);
        resetMainPackageStateForBoot2Restart();

        ensureDirectUpgradeLink();
        PreparedPackage preparedPackage = resolveDirectPackage(restartPackagePath);
        setDirectPhase(OtaForGlassesStore.DIRECT_PHASE_TRANSFERRING);
        store.updateStage("OTA Main", getString(R.string.ota_direct_stage_transferring));
        store.appendLog("[ota-cmd] boot2 刷写完成，丢弃旧主包会话并按新轮次重传整包 path=" + restartPackagePath);
        try {
            if (uploadPreparedPackage(preparedPackage)) {
                // boot2 刷写刚清过记录，此处仍回 SKIP 属异常（记录未清干净），仅告警，继续 START 交后续判定兜底。
                store.appendLog("[ota-main][warn] boot2 后新轮次重传仍被 SKIP（记录疑似未清），继续 START 待设备判定");
            }
            return true;
        } catch (OtaPrepareBusyException prepareBusy) {
            store.appendLog(safeMessage(prepareBusy) + "，boot2 后重传转 QUERY 分流");
            if (!routeAfterPrepareBusy(preparedPackage)) {
                setDirectPhase(OtaForGlassesStore.DIRECT_PHASE_FAILED);
                store.setOtaFailureGuide(getString(R.string.ota_direct_prepare_busy_guide));
                store.setError(getString(R.string.ota_direct_prepare_busy_guide));
                updateNotificationContent(getString(R.string.ota_notif_failed));
            }
            return false;
        }
    }

    /** 解析 boot2 后重启主包流程要使用的原始包路径。 */
    @NonNull
    private String resolveBoot2RestartPackagePath(@Nullable String preservedSilentReadyPath) {
        String sn = boundDeviceSn();
        OtaForGlassesStore.Snapshot snapshot = store.getSnapshot();
        String path = snapshot.inputPackagePath;
        if (path == null || path.trim().isEmpty()) {
            path = OtaForGlassesStore.getPendingPackagePath(sn);
        }
        if ((path == null || path.trim().isEmpty()) && preservedSilentReadyPath != null) {
            path = preservedSilentReadyPath;
        }
        if (path == null || path.trim().isEmpty()) {
            path = OtaForGlassesStore.getSilentReadyPackagePath(sn);
        }
        if (path == null || path.trim().isEmpty()) {
            store.appendLog("[ota-pkg] boot2 后无可用原始包路径（input/pending/silent-ready 均为空）");
            return "";
        }
        store.appendLog("[ota-pkg] boot2 后重启主包流程使用原始包路径 " + path);
        return path;
    }

    /** boot2 后主包必须按新轮次重启：清空旧 prepared/uploaded 快照，避免误复用。 */
    private void resetMainPackageStateForBoot2Restart() {
        store.clearPreparedPackage("[ota-main] boot2 required: discard current prepared package and rebuild from source");
        cachedUploadedBundleBytes = -1L;
        OtaForGlassesStore.markPendingBundleBytes(boundDeviceSn(), 0L);
        store.updateOtaUploadProgress(0, getString(R.string.ota_direct_progress_wait_download), false);
    }

    /**
     * 正式业务「升级」：START →（0x09 自动 boot2 前置刷写后重试一次）→ 后台执行窗轮询。
     */
    private void handleStartDirect() {
        markUpgradePending(null);
        // 直接发 START 不经过传输/前置核对，内存态主包体积不会重新赋值；跨进程（如静默就绪后重启再点升级）
        // 时须自持久化记录恢复，否则收尾窗主包一致性校验无据，界面会卡在 100%。
        restoreUploadedBundleBytesIfNeeded();
        // 本次会话来源只定性一次（会话建立时）：按「是否从静默就绪包起步」写入，供所有页面实例
        // 派生展示形态。必须取 clearSilentReady 之前的实况；重试路径（会话已定性）不覆盖，
        // 否则静默就绪起步的会话会在失败重试后回落成显示阶段条。
        // 本地调试入口（localMode）例外：不经云端、不消费「静默就绪」包，会话来源固定为完整流程，
        // 且不清红点、不清静默就绪标记——避免调试行为污染正常业务状态。
        String preservedSilentReadyPackagePath = OtaForGlassesStore.getSilentReadyPackagePath(boundDeviceSn());
        if (localMode) {
            store.setSessionOrigin(OtaForGlassesStore.SESSION_ORIGIN_FULL);
            store.appendLog("[ota-main] 本地调试入口：跳过云端状态改写（红点/静默就绪/会话来源）");
        } else {
            if (OtaForGlassesStore.isSilentReady(boundDeviceSn())) {
                store.setSessionOrigin(OtaForGlassesStore.SESSION_ORIGIN_STAGED);
            } else if (store.getSnapshot().sessionOrigin == OtaForGlassesStore.SESSION_ORIGIN_NONE) {
                store.setSessionOrigin(OtaForGlassesStore.SESSION_ORIGIN_FULL);
            }
            // 用户已进入升级：清除红点（设计 §4.6 C2）与「静默就绪」标记（就绪包已被本次升级消费）。
            FirmwareUpdateNoticeManager.updateCurrentDeviceHasNewVersion(false);
            OtaForGlassesStore.clearSilentReady(boundDeviceSn());
        }
        setDirectPhase(OtaForGlassesStore.DIRECT_PHASE_UPGRADING);
        store.updateStage("OTA Command", getString(R.string.ota_direct_stage_upgrading));
        // 执行阶段进度语义与传输阶段不同（执行量自 0 起算）：必须显式复位，
        // 否则界面会先渲染传输终点的 100%，再跳回 0% 重新爬升。
        store.updateOtaUploadProgress(0, "device executing start", true);
        try {
            requireOtaCommandLinkReady();
            int status = startDirectUpgradeOnce();
            store.appendLog("[ota-cmd] START(direct) status=" + OtaLabels.formatOtaStatus(status));
            if (status == 0x09) {
                // 兜底：boot2 前置校验已在上传前拦过一轮，此处只可能因设备侧状态变化（如换回原厂 boot2）再遇。
                store.appendLog("[ota-cmd] 0x09 BOOT2_REQUIRED，自动执行 boot2 前置刷写");
                store.updateStage("BOOT2", getString(R.string.ota_direct_stage_boot2_install));
                // boot2 刷写属「设备准备」：避免界面在 boot2 刷写+复位重连等待期卡在「设备升级中…0%」。
                setDirectPhase(OtaForGlassesStore.DIRECT_PHASE_PREPARING);
                if (!runBoot2FullSession()) {
                    store.appendLog("[ota-cmd] boot2 前置刷写未确证，停止本轮升级");
                    setDirectPhase(OtaForGlassesStore.DIRECT_PHASE_FAILED);
                    store.setOtaFailureGuide(getString(R.string.ota_direct_boot2_gate_swap_failed));
                    store.setError(getString(R.string.ota_direct_boot2_gate_swap_failed));
                    updateNotificationContent(getString(R.string.ota_notif_failed));
                    return;
                }
                // boot2 刷写会清掉设备侧主包记录。此后旧主包会话一律作废，必须从原始包来源重新 prepare+整包重传。
                if (!restartMainUpgradeAfterBoot2(preservedSilentReadyPackagePath)) {
                    return;
                }
                setDirectPhase(OtaForGlassesStore.DIRECT_PHASE_UPGRADING);
                store.updateStage("OTA Command", getString(R.string.ota_direct_stage_upgrading));
                // boot2 刷写后重传主包已把进度推到 100%，重新进入执行阶段同样需要复位。
                store.updateOtaUploadProgress(0, "device executing start", true);
                status = startDirectUpgradeOnce();
                store.appendLog("[ota-cmd] START(direct) 重试 status=" + OtaLabels.formatOtaStatus(status));
            }
            if (status == 0x00) {
                startDirectUpgradePolling();
                return;
            }
            // 0x01 被拒与「无有效回帧(-1)」都属「START 结果未知/未受理」：设备可能已过 START 正在推进
            // （切链/重启使回帧丢失是最常见来源），故一律先 QUERY 核对设备实际状态再分流，
            // 不把 -1 直接当失败（startDirectUpgradeOnce 的「超时≠失败」口径在此兑现）。
            if ((status == 0x01 || status < 0) && convergeAfterStartRefusal(status)) {
                return;
            }
            if (status == 0x0D) {
                // 0x0D=ERR_UDATA_CONFLICT：设备已拒绝当前升级包，重发 START 恒被拒。
                // 处置：ABORT 清空设备侧记录回正常待命，失败态引导「重试」走整包重传（清除后重新传输）。
                store.appendLog("[ota-cmd] START 被拒 0x0D（ERR_UDATA_CONFLICT）：ABORT 清空设备侧记录后引导整包重传");
                boolean udataCleared = abortAndWaitIdle();
                store.appendLog("[ota-cmd] START 0x0D 清场"
                        + (udataCleared ? "完成（连续两次确认为 Idle）" : "未获 Idle 连续两次确认"));
                // 清场未确证时不得谎报「已清除」，降级为保守提示（重试 + 断电重上电兜底）。
                String udataRefusal = udataCleared
                        ? describeStartRefusal(status)
                        : getString(R.string.ota_direct_session_clear_failed);
                setDirectPhase(OtaForGlassesStore.DIRECT_PHASE_FAILED);
                store.setOtaFailureGuide(udataRefusal);
                store.setError(udataRefusal);
                updateNotificationContent(getString(R.string.ota_notif_failed));
                return;
            }
            String refusal = describeStartRefusal(status);
            setDirectPhase(OtaForGlassesStore.DIRECT_PHASE_FAILED);
            store.setError(refusal);
        } catch (Throwable throwable) {
            setDirectPhase(OtaForGlassesStore.DIRECT_PHASE_FAILED);
            store.setError(safeMessage(throwable));
            updateNotificationContent(getString(R.string.ota_notif_failed));
            return;
        }
        updateNotificationContent(getString(R.string.ota_notif_failed));
    }

    /**
     * 发送一次 START 并读状态；指令通道无有效回帧（设备忙 / 指令通道静默）时返回 -1，超时不等价于失败。
     */
    private int startDirectUpgradeOnce() {
        try {
            return VNTwin.startOtaUpgrade();
        } catch (Exception startError) {
            if (isOtaTransientReply(startError)) {
                store.appendLog("[ota-cmd] START 无有效回帧（超时≠失败）：" + safeMessage(startError));
            } else {
                store.appendLog("[ota-cmd] START 异常：" + safeMessage(startError));
            }
            return -1;
        }
    }

    @NonNull
    private String describeStartRefusal(int status) {
        if (status < 0) {
            return getString(R.string.ota_direct_start_no_reply);
        }
        switch (status & 0xFF) {
            case 0x01:
                return getString(R.string.ota_direct_start_busy);
            case 0x03:
                return getString(R.string.ota_direct_start_all_skip);
            case 0x09:
                return getString(R.string.ota_direct_start_boot2_again);
            case 0x0D:
                return getString(R.string.ota_direct_start_udata_conflict);
            default:
                return getString(R.string.ota_direct_start_failed, OtaLabels.formatOtaStatus(status));
        }
    }

    /**
     * START 未被受理（被拒 {@code 0x01} 或无有效回帧 {@code -1}）后的正式页自动收尾（对用户零操作）。
     *
     * <p>{@code 0x01} 是 START 专属码表的 {@code STATE_ERR}（状态校验拒绝），BUSY 才是 {@code 0x02}；
     * 它非瞬态，反复重试 START 必被拒。{@code -1} 是本机码：中继超时/链路不可用/设备切链导致没读到回帧，
     * 「超时≠失败」，同样不能直接判失败。两者的共同点是<b>START 结果未知</b>，只能靠 QUERY 读设备实际状态分流。
     * 纪律：禁反复重试 START、禁发 REBOOT（可受理的 stage 恒为 {5,6,8,12}）。
     * 隔 {@link #START_REFUSAL_QUERY_DELAY_MS} 后 QUERY 核对，按 stage 分流：
     * stage=10 交 {@link #triageStage10} 按错误码分类收尾（含 0xDEAD0001 需人工处理 / 清空设备侧记录族自动 ABORT + 连续两次确认为 Idle）；
     * stage=2（记录已就绪）重探一次 START；stage=12 转 REBOOT 收尾；
     * 执行系 stage（3/4/5/6/7/8：设备已在校验/升级/备份或停在待重启/收尾态）接管执行窗看护，<b>不判失败</b>；
     * 其余交回通用失败分支。</p>
     *
     * @param startStatus START 的返回（{@code 0x01} 被拒 / 负数为无有效回帧），仅用于日志区分来源
     * @return true 表示已按自动收尾流程处置（调用方不必再置 FAILED）
     */
    private boolean convergeAfterStartRefusal(int startStatus) {
        if (startStatus < 0) {
            store.appendLog("[ota-cmd] START 无有效回帧（超时≠失败，按结果未知处置），隔 "
                    + (START_REFUSAL_QUERY_DELAY_MS / 1000) + "s QUERY 核对设备实际状态（禁重试 START / 禁 REBOOT）");
        } else {
            store.appendLog("[ota-cmd] START 被拒 0x01（STATE_ERR 状态校验拒绝），隔 "
                    + (START_REFUSAL_QUERY_DELAY_MS / 1000) + "s QUERY 核对收尾（禁重试 START / 禁 REBOOT）");
        }
        try {
            Thread.sleep(START_REFUSAL_QUERY_DELAY_MS);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            return false;
        }
        OtaQueryResult queryResult = tryQueryOtaOnce();
        if (queryResult == null) {
            store.appendLog("[ota-cmd] START 拒绝后核对未获有效回帧，交回通用失败分支");
            return false;
        }
        int stage = queryResult.stage;
        store.appendLog("[ota-cmd] START 拒绝后核对 stage=" + OtaLabels.formatOtaStage(stage)
                + ", lastError=0x" + hexInt(queryResult.lastError));
        try {
            if (stage == VNTwin.OTA_STAGE_ABORT_NEED_RETRY) {
                boolean resumed = triageStage10(queryResult);
                if (resumed) {
                    return true;
                }
                setDirectPhase(OtaForGlassesStore.DIRECT_PHASE_FAILED);
                if (store.getSnapshot().otaFailureGuide.isEmpty()) {
                    store.setOtaFailureGuide(getString(R.string.ota_direct_progress_stage10_converged));
                }
                store.setError(getString(R.string.ota_direct_progress_stage10_converged));
                updateNotificationContent(getString(R.string.ota_notif_failed));
                return true;
            }
            if (stage == VNTwin.OTA_STAGE_SEG_UPLOADED) {
                store.appendLog("[ota-cmd] 核对为 SEG_UPLOADED（记录已就绪），重探一次 START");
                int retryStatus = startDirectUpgradeOnce();
                store.appendLog("[ota-cmd] START 重探 status=" + OtaLabels.formatOtaStatus(retryStatus));
                if (retryStatus == 0x00) {
                    startDirectUpgradePolling();
                    return true;
                }
                return false;
            }
            if (stage == VNTwin.OTA_STAGE_RAP_BTH_PENDING) {
                store.appendLog("[ota-cmd] 核对为 RapBthPending，转 REBOOT 收尾");
                rebootOtaTolerant();
                if (pollOtaCloseOutWindow(queryResult)) {
                    settleDirectUpgrade(queryResult.stage);
                } else {
                    setDirectPhase(OtaForGlassesStore.DIRECT_PHASE_FAILED);
                    store.setError(getString(R.string.ota_direct_progress_upgrade_unconfirmed));
                    updateNotificationContent(getString(R.string.ota_notif_failed));
                }
                return true;
            }
            // 执行系阶段（设备已过 START，正在校验/升级/备份，或已停在待重启/收尾态）：设备侧有真实推进，
            // 只是 START 回帧丢了（-1）或被状态校验拒（0x01）。此处若交回通用失败分支，就会出现
            // 「设备照常烧录完、App 侧没有巡环看护、界面一直显示失败」的假失败（stage=12 已在上面单独转 REBOOT）。
            // 处置：复用执行窗巡环接管看护——不判失败、不干等、不 ABORT；到 {5,6,8,12} 由执行窗自动 REBOOT 收尾。
            if (isDeviceExecutingOrPending(stage) || stage == VNTwin.OTA_STAGE_COMPLETE_PENDING) {
                store.appendLog("[ota-cmd] 核对 stage=" + OtaLabels.formatOtaStage(stage)
                        + " 属执行系（设备已在推进升级），接管执行窗看护（不判失败）");
                startDirectUpgradePolling(START_TAKEOVER_WINDOW_MS);
                return true;
            }
            if (stage == VNTwin.OTA_STAGE_IDLE
                    && queryResult.bundleLen == 0L && queryResult.execBytesTotal == 0L) {
                // 核对为 Idle 且包长/执行量皆空：设备无包可升，等同「已持有相同整包 / 无需升级」。
                // 典型来源：重推同包时 SEG_PREPARE 已 SKIP，START 因无记录被状态校验拒 0x01。
                // 属正向收尾，禁按失败处理、禁再发 START（必被 0x01 拒）。
                store.appendLog("[ota-cmd] 核对为 Idle(0) 且 bundleLen=0/exec=0/0，判定设备无包可升（已是最新）");
                settleAlreadyLatest();
                return true;
            }
        } catch (Exception convergeError) {
            store.appendLog("[ota-cmd] START 拒绝后核对收尾异常：" + safeMessage(convergeError));
            return false;
        }
        store.appendLog("[ota-cmd] 核对 stage=" + OtaLabels.formatOtaStage(stage)
                + " 不在自动收尾范围内，交回通用失败分支");
        return false;
    }

    /**
     * 正式链路的建链前置：链路未就绪时主动连接已绑定设备并等待 L3，随后确保数据通道（ch29）就绪。
     */
    private void ensureDirectUpgradeLink() throws Exception {
        if (isOtaCommandLinkAlive()) {
            store.appendLog("[ota-link] 正式链路已就绪，跳过重连");
        } else {
            BluetoothDevice device = requireBoundH6Device();
            store.appendLog("[ota-link] 正式链路未就绪，主动连接 " + device.getAddress());
            store.updateStage("OTA Link", getString(R.string.ota_direct_stage_connecting));
            runOnMainAndWait(() -> {
                deviceManager.setTemporaryReconnectSuppressed(false);
                deviceManager.connectBoundDevice();
            });
            awaitOtaCommandLink(CONNECT_TIMEOUT_MS);
            refreshBoundDevice();
        }
        ensureOtaTransferReady();
    }

    /**
     * 执行窗自动轮询：START 成功后异步起后台核对。
     */
    private void startDirectUpgradePolling() {
        startDirectUpgradePolling(EXEC_WINDOW_MS);
    }

    /**
     * 执行窗自动轮询（可指定预算）。
     *
     * @param idleWindowMs 巡环总时长上限；START 直接成功走 {@link #EXEC_WINDOW_MS}，
     *                     而「START 结果未知/被拒后接管」走 {@link #START_TAKEOVER_WINDOW_MS}（设备已在推进，无需等满）
     */
    private void startDirectUpgradePolling(long idleWindowMs) {
        if (stagePollingActive) {
            store.appendLog("[ota-main] 执行窗轮询已在运行，忽略重复启动");
            return;
        }
        stagePollingActive = true;
        store.setStagePolling(true);
        store.appendLog("[ota-main] 正式执行窗轮询启动（" + (idleWindowMs / 1000) + "s 预算）");
        stagePollerExecutor.submit(() -> {
            try {
                OtaQueryResult result = pollOtaStage(
                        "exec-direct", false,
                        STAGE_POLL_INTERVAL_MS, idleWindowMs,
                        stageSet(VNTwin.OTA_STAGE_SEG_UPLOAD, VNTwin.OTA_STAGE_SEG_UPLOADED,
                                VNTwin.OTA_STAGE_SEG_VERIFYING, VNTwin.OTA_STAGE_SEG_UPGRADING,
                                VNTwin.OTA_STAGE_SEG_BACKING_UP, VNTwin.OTA_STAGE_ABORT_NEED_RETRY),
                        stageSet(VNTwin.OTA_STAGE_LAP_BTH_PENDING, VNTwin.OTA_STAGE_RAP_BTH_DONE,
                                VNTwin.OTA_STAGE_COMPLETE_PENDING, VNTwin.OTA_STAGE_COMPLETE,
                                VNTwin.OTA_STAGE_RAP_BTH_PENDING),
                        stageSet(VNTwin.OTA_STAGE_ABORT),
                        QUERY_NO_VALID_REPLY_GIVE_UP);
                if (result == null) {
                    store.appendLog("[ota-main] 正式执行窗轮询结束（窗口耗尽 / 被停止 / D13 提前结束 / 服务退出）");
                    setDirectPhase(OtaForGlassesStore.DIRECT_PHASE_FAILED);
                    store.setError(getString(R.string.ota_direct_upgrade_poll_interrupted));
                    updateNotificationContent(getString(R.string.ota_notif_failed));
                    return;
                }
                if (result.stage == VNTwin.OTA_STAGE_ABORT_NEED_RETRY) {
                    // stage=10 无进展到点：自动 ABORT 清空设备侧记录（含挂起）→ 连续两次确认为 Idle → 引导同包重推。
                    store.appendLog("[ota-main] 正式链读到 stage=10（ABORT_NEED_RETRY），自动 ABORT 清空记录收尾");
                    boolean cleared = abortAndWaitIdle();
                    store.appendLog("[ota-main] stage=10 自动收尾" + (cleared ? "完成（连续两次确认为 Idle）" : "未确证"));
                    setDirectPhase(OtaForGlassesStore.DIRECT_PHASE_FAILED);
                    store.setOtaFailureGuide(getString(R.string.ota_direct_progress_stage10_converged));
                    store.setError(getString(R.string.ota_direct_progress_stage10_converged));
                    updateNotificationContent(getString(R.string.ota_notif_failed));
                    return;
                }
                if (result.stage == VNTwin.OTA_STAGE_RAP_BTH_PENDING) {
                    reportPhase1CloseOut(result);
                }
                store.appendLog("[ota-main] 到达 stage=" + OtaLabels.formatOtaStage(result.stage)
                        + "，进入收尾判定");
                boolean settled;
                if (result.stage == VNTwin.OTA_STAGE_COMPLETE && isMainPackageSettled(result)) {
                    // 设备已自报完成且记录与本次上传包一致，无需再 REBOOT。
                    settled = true;
                } else {
                    rebootOtaTolerant();
                    settled = pollOtaCloseOutWindow(result);
                }
                if (settled) {
                    settleDirectUpgrade(result.stage);
                } else {
                    setDirectPhase(OtaForGlassesStore.DIRECT_PHASE_FAILED);
                    store.setError(getString(R.string.ota_direct_progress_upgrade_unconfirmed));
                    store.appendLog("[ota-main][warn] 收尾窗未确认升级完成，置 FAILED 等待重试");
                    updateNotificationContent(getString(R.string.ota_notif_failed));
                }
            } catch (OtaSessionClearedException cleared) {
                // 设备侧为上一轮遗留的死会话（校验/推流系阶段零写入零推进）：已 ABORT 清空残留记录，
                // 用户点「重试」即可重新走通，无需断电重上电。
                store.appendLog("[ota-main] 死会话已清场退出：" + safeMessage(cleared));
                setDirectPhase(OtaForGlassesStore.DIRECT_PHASE_FAILED);
                store.setOtaFailureGuide(getString(R.string.ota_direct_session_cleared_guide));
                store.setError(getString(R.string.ota_direct_session_cleared_guide));
                updateNotificationContent(getString(R.string.ota_notif_failed));
            } catch (OtaExecStalledException stalled) {
                // 保现场停滞：设备执行段已写满但阶段长时间零推进。置失败态并给出两条出路
                // （重试重推整包 / 断电重上电），交由用户决策；不按「升级失败」直接收场。
                store.appendLog("[ota-main] 执行窗保现场停滞退出：" + safeMessage(stalled));
                setDirectPhase(OtaForGlassesStore.DIRECT_PHASE_FAILED);
                store.setOtaFailureGuide(getString(R.string.ota_direct_exec_stalled_guide));
                store.setError(getString(R.string.ota_direct_exec_stalled_guide));
                updateNotificationContent(getString(R.string.ota_notif_failed));
            } catch (Throwable throwable) {
                setDirectPhase(OtaForGlassesStore.DIRECT_PHASE_FAILED);
                store.setError(safeMessage(throwable));
                updateNotificationContent(getString(R.string.ota_notif_failed));
            } finally {
                stagePollingActive = false;
                store.setStagePolling(false);
            }
        });
    }

    /**
     * REBOOT 之后的「收尾窗」：等设备真正复位断链 → 重建链路 → 继续 QUERY 轮询，直到设备自报
     * {@code CompletePending(8)}/{@code Complete(11)} 或执行量满格，才允许认定升级完成。
     *
     * <p>与执行窗解耦：执行窗只负责「推进到可受理阶段」，是否真的完成由本方法判定。
     * {@code stage=12(RAP_BTH_PENDING)} 是两阶段屏障中间态，设备不会自行推进，必须 REBOOT 后
     * 走「断链 → 重连 → phase2 自动续执 → stage=8 收尾」流程；在此态直接置 DONE 即误判为升级成功。</p>
     *
     * @return true 表示已确认升级完成；false 表示窗口内未确认（超时 / 再次 parked / 被停止 / 设备自报失败）
     */
    private boolean pollOtaCloseOutWindow(@NonNull OtaQueryResult phase1Result) throws Exception {
        store.appendLog("[ota-main] 收尾窗启动（起点 stage=" + OtaLabels.formatOtaStage(phase1Result.stage)
                + ", exec=" + phase1Result.execBytesDone + "/" + phase1Result.execBytesTotal + "）");
        boolean linkDropped = waitForRebootDisconnect(REBOOT_DISCONNECT_WAIT_MS);
        ensureCloseOutLink(linkDropped);
        // 复位断链期：给出「正在重启」的正向文案，避免长时间静止被误判为卡死。
        store.updateStage("OTA Main", getString(R.string.ota_direct_stage_rebooting));

        long deadline = SystemClock.elapsedRealtime() + EXEC_WINDOW_MS;
        int noValidReplyStreak = 0;
        int rebootRetries = 0;
        while (SystemClock.elapsedRealtime() < deadline) {
            if (destroyed || serviceStopping) {
                store.appendLog("[ota-main] 收尾窗被中止（服务退出）");
                return false;
            }
            SystemClock.sleep(STAGE_POLL_INTERVAL_MS);
            OtaQueryResult queryResult;
            try {
                queryResult = VNTwin.queryOta(POLL_QUERY_TIMEOUT_MS);
            } catch (IOException transientError) {
                if (!isOtaTransientReply(transientError)) {
                    throw transientError;
                }
                noValidReplyStreak++;
                store.appendLog("[ota-main] 收尾窗本轮无有效回帧（" + noValidReplyStreak
                        + "/" + QUERY_NO_VALID_REPLY_GIVE_UP + "）：" + safeMessage(transientError));
                if (noValidReplyStreak == 1) {
                    // 刚进入静默期：设备正在写入升级数据，给出正向等待文案（非卡死）。
                    store.updateStage("OTA Main", getString(R.string.ota_direct_stage_writing));
                }
                if (isOtaLinkUnavailable(transientError)) {
                    // 设备仍在安全模式/复位窗内，重连后继续，不判失败。
                    try {
                        ensureCloseOutLink(true);
                        noValidReplyStreak = 0;
                    } catch (Exception reconnectError) {
                        store.appendLog("[ota-main] 收尾窗重连未完成：" + safeMessage(reconnectError));
                    }
                }
                if (noValidReplyStreak >= QUERY_NO_VALID_REPLY_GIVE_UP) {
                    store.appendLog("[ota-main] 收尾窗连续 " + noValidReplyStreak + " 轮无有效回帧："
                            + D13_RECOVERY_HINT);
                    store.updateStage("OTA Main", D13_RECOVERY_HINT);
                    return false;
                }
                continue;
            }
            noValidReplyStreak = 0;
            applyQuerySnapshot(queryResult);
            reportExecutionProgress(queryResult);
            int stage = queryResult.stage;
            store.appendLog("[ota-main] 收尾窗 stage=" + OtaLabels.formatOtaStage(stage)
                    + ", exec=" + queryResult.execBytesDone + "/" + queryResult.execBytesTotal
                    + ", lastError=0x" + hexInt(queryResult.lastError));
            if (stage == VNTwin.OTA_STAGE_RAP_BTH_DONE) {
                // stage=6 右耳桥接期设备不推进执行量，进度会长时间静止；给出「正在写入」文案避免误判卡死。
                store.updateStage("OTA Main", getString(R.string.ota_direct_stage_writing));
            }
            if (stage == VNTwin.OTA_STAGE_COMPLETE_PENDING || stage == VNTwin.OTA_STAGE_COMPLETE) {
                // 双保险：stage 到位还不够，设备侧记录必须与本次上传的主包同源，
                // 否则是 boot2 刷写残留记录（bundleLen 仅 ~43KB、exec=0/0）伪装的「已完成」。
                if (isMainPackageSettled(queryResult)) {
                    store.appendLog("[ota-main] 收尾窗确认设备已完成 stage=" + OtaLabels.formatOtaStage(stage));
                    return true;
                }
                store.appendLog("[ota-main] 收尾窗读到 stage=" + OtaLabels.formatOtaStage(stage)
                        + " 但主包一致性校验未过，继续等待真实主包完成");
            }
            if (queryResult.execBytesTotal > 0L
                    && queryResult.execBytesDone >= queryResult.execBytesTotal
                    && queryResult.bundleLen == cachedUploadedBundleBytes) {
                store.appendLog("[ota-main] 收尾窗确认执行量已满格 exec="
                        + queryResult.execBytesDone + "/" + queryResult.execBytesTotal);
                return true;
            }
            if (stage == VNTwin.OTA_STAGE_ABORT || stage == VNTwin.OTA_STAGE_ABORT_NEED_RETRY) {
                store.appendLog("[ota-main] 收尾窗设备自报失败 stage=" + OtaLabels.formatOtaStage(stage)
                        + ", lastError=0x" + hexInt(queryResult.lastError));
                return false;
            }
            if (stage == VNTwin.OTA_STAGE_RAP_BTH_PENDING) {
                if (rebootRetries >= CLOSE_OUT_REBOOT_RETRY_MAX) {
                    store.appendLog("[ota-main] 收尾窗仍停在 stage=12，REBOOT 重试已达上限（"
                            + rebootRetries + "）");
                    return false;
                }
                rebootRetries++;
                store.appendLog("[ota-main] 收尾窗再次读到 stage=12，补发 REBOOT（" + rebootRetries
                        + "/" + CLOSE_OUT_REBOOT_RETRY_MAX + "）");
                rebootOtaTolerant();
                ensureCloseOutLink(waitForRebootDisconnect(REBOOT_DISCONNECT_WAIT_MS));
            }
        }
        store.appendLog("[ota-main] 收尾窗已达总时长上限仍未确认升级完成");
        return false;
    }

    /**
     * 升级结果已确认后的统一收尾。
     *
     * <p>结果确认≠任务终点：设备侧升级记录仍需清除并回到空闲。若此时立刻置「升级完成」，用户会
     * 误认为可以退出（实测尾期可达 30s~90s）。因此先进入 {@code DIRECT_PHASE_FINALIZING}
     * 过渡态，明确提示仍需等待，待 {@link #abortAndWaitIdle()} 清空记录并连续两次确认为 Idle（或窗口耗尽）
     * 后才置 {@code DIRECT_PHASE_DONE}。清空记录的结果不得翻转本次已完成判定。</p>
     *
     * @param initialStage 收尾判定前的阶段（仅用于日志留痕）
     */
    private void settleDirectUpgrade(int initialStage) {
        store.appendLog("[ota-main] 正式升级链收尾确认完成 initial="
                + OtaLabels.formatOtaStage(initialStage)
                + " / settled=" + OtaLabels.formatOtaStage(cachedQueryStage)
                + "，进入设备侧处理确认");
        store.updateOtaUploadProgress(100,
                getString(R.string.ota_direct_progress_finalizing), false);
        store.updateStage("OTA Main", getString(R.string.ota_direct_stage_finalizing));
        setDirectPhase(OtaForGlassesStore.DIRECT_PHASE_FINALIZING);
        updateNotificationContent(getString(R.string.ota_direct_stage_finalizing));
        // 整包完成后补一次收尾 ABORT 清空设备侧记录，避免记录残留导致下次升级 SEG_PREPARE busy。
        boolean closeOutCleared = abortAndWaitIdle();
        store.appendLog("[ota-main] 设备侧处理"
                + (closeOutCleared ? "完成（连续两次确认为 Idle）" : "未确证（不影响本次完成判定）"));
        store.updateOtaUploadProgress(100,
                getString(R.string.ota_direct_progress_upgrade_done), true);
        store.updateStage("OTA Main", getString(R.string.ota_direct_stage_upgrade_done));
        setDirectPhase(OtaForGlassesStore.DIRECT_PHASE_DONE);
        updateNotificationContent(getString(R.string.ota_notif_completed));
        // 升级完成即收干净：本次升级期间若因设备瞬态挂载失败（安全窗未 remount）锁存过告警，
        // 在此清除，避免升级成功后重进页面仍复弹「右耳数据区损坏」。
        resetRapFsDebrisSession();
    }

    /** 记录页面透传的固件版本区间，仅用于升级成功上报；重复指令不带版本时保留已有值。 */
    private void captureFirmwareVersions(@NonNull Intent intent) {
        String from = intent.getStringExtra(EXTRA_FW_FROM);
        if (from != null && !from.isEmpty()) {
            otaFwFrom = from;
        }
        String to = intent.getStringExtra(EXTRA_FW_TO);
        if (to != null && !to.isEmpty()) {
            otaFwTo = to;
        }
    }

    /**
     * 收尾窗第一关：等设备真正复位断链（REBOOT 后通常数秒内断开）。
     *
     * @return true 表示观察到断链；false 表示超时未见（纯 LAP 包场景链路本就不断，属正常）
     */
    private boolean waitForRebootDisconnect(long timeoutMs) {
        long deadline = SystemClock.elapsedRealtime() + timeoutMs;
        while (!destroyed && SystemClock.elapsedRealtime() < deadline) {
            if (!isOtaCommandLinkAlive()) {
                store.appendLog("[ota-link] 收尾窗确认设备已断链复位");
                return true;
            }
            SystemClock.sleep(500L);
        }
        store.appendLog("[ota-link] 收尾窗未观察到断链（纯 LAP 包场景链路不断，属正常）");
        return false;
    }

    /**
     * 收尾窗第二关：确保后续 QUERY 打在「设备复位之后」的链路上。
     *
     * <p>不复用 {@link #reconnectBoot2Link()} 的「链路仍活即跳过」早退——REBOOT 生效前链路可能
     * 仍显示为活，此时 QUERY 只会读到重启前的旧快照（正是误判为「升级完成」的来源之一）。</p>
     *
     * @param linkDropped 是否已观测到断链；已断链时先等设备自动回连，否则（若链路仍就绪）直接沿用
     */
    private void ensureCloseOutLink(boolean linkDropped) throws Exception {
        boolean linkUsable = linkDropped
                ? awaitLinkHandshakeReady(REBOOT_RELINK_WAIT_MS)
                : deviceManager.isLinkHandshakeReady();
        if (linkUsable) {
            store.appendLog("[ota-link] 收尾窗链路可用（"
                    + (linkDropped ? "设备已自动回连" : "纯 LAP 包场景无需复位链路") + "，L3 就绪）");
            refreshBoundDevice();
            refreshRuntimeState(getString(R.string.ota_direct_detail_link_ready));
            return;
        }
        if (deviceManager.isDeviceConnected()) {
            runOnMainAndWait(() -> {
                deviceManager.setTemporaryReconnectSuppressed(true);
                deviceManager.disconnectCurrentDevice();
            });
            try {
                waitForDisconnected(6_000L);
            } catch (Exception timeoutError) {
                store.appendLog("[ota-link] 收尾窗断开等待超时，继续重连");
            }
        }
        BluetoothDevice device = requireBoundH6Device();
        store.appendLog("[ota-link] 收尾窗重连 " + device.getAddress()
                + "（宽限 " + SAFE_MODE_RECONNECT_GRACE_MS + "ms）");
        runOnMainAndWait(() -> {
            deviceManager.setTemporaryReconnectSuppressed(false);
            deviceManager.connectBoundDevice();
        });
        awaitOtaCommandLink(SAFE_MODE_RECONNECT_GRACE_MS);
        refreshBoundDevice();
        refreshRuntimeState(getString(R.string.ota_direct_detail_link_ready));
    }

    /** 在给定窗口内等待 V3 链路握手（L3）就绪，不抛异常。 */
    private boolean awaitLinkHandshakeReady(long timeoutMs) {
        long deadline = SystemClock.elapsedRealtime() + timeoutMs;
        while (!destroyed && SystemClock.elapsedRealtime() < deadline) {
            if (deviceManager.isLinkHandshakeReady()) {
                return true;
            }
            SystemClock.sleep(300L);
        }
        return false;
    }

    /**
     * 单次上传事务（App 侧编排：SDK 只提供原子操作，不提供整套上传编排）。
     *
     * <p>上传分 8 步：</p>
     * <ol>
     *   <li>数据通道（OtaChan）就绪校验；</li>
     *   <li>SEG_PREPARE：0x01 busy 同参至多重试一次（持久性拒绝），0x03 SKIP 短路，0x06 RAP 离线直接失败；</li>
     *   <li>计算上传内容 MD5；</li>
     *   <li>SET_BUNDLE_MD5（0x82 表示设备侧内容已一致，容许）；</li>
     *   <li>FILE OPEN：回 0x07 busy 时 ABORT 清空记录后重推一次；</li>
     *   <li>滑窗传数据 + WRITE_ACK 收尾 + FILE CLOSE（尽力而为，不重试）；</li>
     *   <li>第 6 步出错时兜底 QUERY：命中 SEG_UPLOADED 且 bundleLen 等于本次长度则认作已暂存；</li>
     *   <li>上传后窗轮询直到 SEG_UPLOADED。</li>
     * </ol>
     *
     * @param boot2Bundle 非 null 走 boot2 资产（SEG_PREPARE 带 target）；为 null 时 {@code pkgBundle} 必须非 null
     * @param pkgBundle   非 null 走整包（SEG_PREPARE 带 pkgLength）
     */
    @NonNull
    private OtaUploadResult uploadBundleTransaction(@Nullable OtaBoot2Bundle boot2Bundle,
                                                           @Nullable OtaPackageBundle pkgBundle) throws Exception {
        boolean boot2 = boot2Bundle != null;
        byte[] uploadBytes = boot2 ? boot2Bundle.uploadBytes : pkgBundle.uploadBytes;
        String remotePath = boot2 ? boot2Bundle.uploadRemotePath : pkgBundle.uploadRemotePath;
        byte[] md5Bytes = computeDigestBytes(uploadBytes, "MD5");
        String tag = boot2 ? "[boot2]" : "[ota-main]";

        OtaUploadResult result = new OtaUploadResult();
        result.remotePath = remotePath;

        // ① 数据通道就绪（含 ch29 按需拉起 + SDK 侧硬校验）
        ensureOtaTransferReady();

        // ② SEG_PREPARE
        int segPrepareStatus = prepareBundleForUpload(boot2Bundle, pkgBundle);
        result.segPrepareStatus = segPrepareStatus;
        store.appendLog(tag + " SEG_PREPARE rx status=" + OtaLabels.formatOtaStatus(segPrepareStatus));
        if (segPrepareStatus == 0x03) {
            result.skipped = true;
            store.appendLog(tag + " SEG_PREPARE SKIP（设备已持有相同资产），跳过上传");
            return result;
        }
        if (segPrepareStatus == 0x06) {
            throw new IOException("SEG_PREPARE 0x06：RAP（右耳）离线，需双耳同时在线后重试");
        }
        if (segPrepareStatus == 0x01) {
            // 0x01 busy 属持久性拒绝：同参重发恒拒，交上层按 QUERY 的 stage 分流。
            throw new OtaPrepareBusyException(tag + " SEG_PREPARE busy(0x01)");
        }
        if (segPrepareStatus != 0x00) {
            throw new IOException("SEG_PREPARE failed: " + OtaLabels.formatOtaStatus(segPrepareStatus));
        }

        // ③④ SET_BUNDLE_MD5
        int md5Status = VNTwin.setOtaBundleMd5(md5Bytes);
        result.setBundleMd5Status = md5Status;
        store.appendLog(tag + " SET_BUNDLE_MD5 rx status=" + OtaLabels.formatOtaStatus(md5Status));

        // ⑤ FILE OPEN（0x07 busy → 清空记录后重推一次；0x84 NO_MEM → 直接终止，不并入重传流程）
        int[] opened;
        try {
            opened = VNTwin.openRemoteFile(remotePath);
        } catch (OtaNoMemException noMem) {
            store.appendLog(tag + " FILE OPEN 回 0x84 NO_MEM（设备内存不足），直接终止不并入重传流程："
                    + safeMessage(noMem));
            throw noMem;
        } catch (OtaFileOpenBusyException openBusy) {
            store.appendLog(tag + " FILE OPEN 被拒 0x07 busy：" + safeMessage(openBusy)
                    + "，ABORT 清空记录后重推一次");
            int abortStatus = VNTwin.abortOta();
            store.appendLog(tag + " 清空记录 ABORT rx status=" + OtaLabels.formatOtaStatus(abortStatus));
            if (abortStatus != 0x00) {
                throw openBusy;
            }
            result.openBusyResetUsed = true;
            result.setBundleMd5Status = VNTwin.setOtaBundleMd5(md5Bytes);
            int retryPrepareStatus = prepareBundleForUpload(boot2Bundle, pkgBundle);
            result.segPrepareStatus = retryPrepareStatus;
            if (retryPrepareStatus == 0x01) {
                // 清场后仍 busy：同属 0x01 持久性拒绝，交上层按 QUERY 的 stage 分流，不再空转。
                throw new OtaPrepareBusyException(tag + " SEG_PREPARE busy(0x01)");
            }
            if (retryPrepareStatus != 0x00) {
                throw new IOException("清空记录后 SEG_PREPARE 未通过：" + OtaLabels.formatOtaStatus(retryPrepareStatus));
            }
            opened = VNTwin.openRemoteFile(remotePath);
        }
        result.sessionId = opened[0];
        result.openedSize = opened[1];
        result.openStatus = 0x00;
        store.appendLog(tag + " FILE OPEN ok sessionId=" + result.sessionId
                + ", openedSize=" + result.openedSize);

        // ⑥ 滑窗传数据 + WRITE_ACK + CLOSE
        try {
            result.writeAckStatus = VNTwin.uploadOpenedFile(result.sessionId, uploadBytes, md5Bytes);
            result.writtenBytes = uploadBytes.length;
            store.appendLog(tag + " WRITE_ACK rx status=" + OtaLabels.formatOtaStatus(result.writeAckStatus));
            try {
                result.closeStatus = VNTwin.closeRemoteFile(result.sessionId);
            } catch (IOException closeError) {
                // FILE CLOSE 是尽力而为：丢投不影响 START/QUERY 推进，不重试也不判失败。
                result.closeStatus = -1;
                store.appendLog(tag + " FILE CLOSE 未确认（尽力而为，不重试）：" + safeMessage(closeError));
            }
        } catch (OtaNoMemException noMem) {
            // 0x84 NO_MEM：直接终止，不并入重传流程，也不做「已暂存」兜底核对（设备根本没接收整包）。
            store.appendLog(tag + " WRITE_ACK 回 0x84 NO_MEM（设备内存不足），直接终止不并入重传流程："
                    + safeMessage(noMem));
            throw noMem;
        } catch (Exception uploadError) {
            // ⑦ 兜底核对：上传中途出错时设备可能已接收整包
            OtaQueryResult fallback = tryQueryOtaOnce();
            if (fallback != null
                    && fallback.stage == VNTwin.OTA_STAGE_SEG_UPLOADED
                    && fallback.bundleLen == uploadBytes.length) {
                store.appendLog(tag + " 上传异常但 QUERY 确认已暂存（stage=SegUploaded, bundleLen="
                        + fallback.bundleLen + "），按上传成功处理：" + safeMessage(uploadError));
                result.writtenBytes = uploadBytes.length;
                return result;
            }
            throw uploadError;
        }

        // ⑧ 上传后窗：等设备完成落盘校验并上报 SEG_UPLOADED
        OtaQueryResult staged = pollOtaStage(
                boot2 ? "boot2-upload" : "upload", boot2,
                STAGE_POLL_INTERVAL_MS, UPLOAD_STAGE_WINDOW_MS,
                stageSet(VNTwin.OTA_STAGE_SEG_UPLOAD, VNTwin.OTA_STAGE_SEG_VERIFYING),
                stageSet(VNTwin.OTA_STAGE_SEG_UPLOADED),
                stageSet(VNTwin.OTA_STAGE_ABORT, VNTwin.OTA_STAGE_ABORT_NEED_RETRY),
                QUERY_NO_VALID_REPLY_GIVE_UP);
        if (staged == null) {
            throw new IOException("上传后窗内未确认 SEG_UPLOADED（被停止或按 D13 提前结束）");
        }
        store.appendLog(tag + " 上传后窗确认 stage=" + OtaLabels.formatOtaStage(staged.stage)
                + ", bundleLen=" + staged.bundleLen);
        return result;
    }

    /**
     * SEG_PREPARE 一步：0x01 busy 属持久性拒绝，同参<b>至多重试一次</b>（禁盲退避）；
     * 无回帧（重连后指令通道无响应静默期）按 5s 间隔重试至多 6 次。仍 busy 时原样返回 0x01，
     * 由调用方按 QUERY 的 stage 分流。其余状态原样返回给调用方按错误码分类处理。
     */
    private int prepareBundleForUpload(@Nullable OtaBoot2Bundle boot2Bundle,
                                       @Nullable OtaPackageBundle pkgBundle) throws Exception {
        int busyAttempt = 0;
        int blackholeAttempt = 0;
        while (true) {
            int status;
            try {
                status = boot2Bundle != null
                        ? VNTwin.segPrepareBoot2(boot2Bundle)
                        : VNTwin.segPrepareOtaPkg(
                                pkgBundle.pkgLength, pkgBundle.sha256Bytes, pkgBundle.signatureBytes);
            } catch (IOException blackHole) {
                if (!isOtaTransientReply(blackHole)) {
                    throw blackHole;
                }
                // 重连/REBOOT 后指令通道无响应静默期内 SEG_PREPARE 超时属预期，不判会话异常，续重试。
                blackholeAttempt++;
                if (blackholeAttempt > PREPARE_BLACKHOLE_MAX_RETRIES) {
                    throw blackHole;
                }
                store.appendLog("[ota-main] SEG_PREPARE 无有效回帧（重连后指令通道静默期属预期），"
                        + (PREPARE_BLACKHOLE_RETRY_MS / 1000) + "s 后重试 "
                        + blackholeAttempt + "/" + PREPARE_BLACKHOLE_MAX_RETRIES
                        + "：" + safeMessage(blackHole));
                SystemClock.sleep(PREPARE_BLACKHOLE_RETRY_MS);
                continue;
            }
            if (status != 0x01) {
                return status;
            }
            busyAttempt++;
            if (busyAttempt >= PREPARE_BUSY_RETRY_MAX) {
                return status;
            }
            store.appendLog((boot2Bundle != null ? "[boot2]" : "[ota-main]")
                    + " SEG_PREPARE 0x01 busy（持久性拒绝），"
                    + (PREPARE_BUSY_BACKOFF_MS / 1000) + "s 后同参重试恰一次");
            SystemClock.sleep(PREPARE_BUSY_BACKOFF_MS);
        }
    }

    /**
     * 单次 QUERY 兜底核对：任何异常都返回 null，由调用方自行判定。
     */
    @Nullable
    private OtaQueryResult tryQueryOtaOnce() {
        try {
            OtaQueryResult queryResult = VNTwin.queryOta();
            applyQuerySnapshot(queryResult);
            return queryResult;
        } catch (Exception queryError) {
            store.appendLog("[ota-main] 兜底 QUERY 未果：" + safeMessage(queryError));
            return null;
        }
    }

    /**
     * 保现场停滞退出信号：执行段已写满但阶段长时间零推进。
     *
     * <p>属「设备保现场停稳」而非升级失败——退出巡环交还用户决策（重推整包 / 停止升级），
     * 由调用方置失败态并给出两条出路引导。</p>
     */
    private static class OtaExecStalledException extends Exception {
        OtaExecStalledException(String message) {
            super(message);
        }
    }

    /**
     * 死会话清场退出信号：设备侧停在校验/推流系阶段且零写入零推进，属上一轮遗留的死会话。
     *
     * <p>该状态下设备侧没有任何已写进度可毁，故直接 {@code ABORT} 清空残留记录，
     * 使用户点「重试」即可真正走通（无需断电重上电）。</p>
     */
    private static class OtaSessionClearedException extends Exception {
        OtaSessionClearedException(String message) {
            super(message);
        }
    }

    /**
     * SEG_PREPARE 回 {@code busy(0x01)} 的上抛信号。
     *
     * <p>{@code 0x01} 属持久性拒绝——同参重发同帧必拒，故不再盲目退避重试，
     * 而是上抛给调用方按 QUERY 读 stage 分流。</p>
     */
    private static class OtaPrepareBusyException extends Exception {
        OtaPrepareBusyException(String message) {
            super(message);
        }
    }

    /** 执行段是否已写满（设备已把执行数据全部落盘，仅剩阶段推进）。 */
    private static boolean isExecSegmentSettled(@NonNull OtaQueryResult queryResult) {
        return queryResult.execBytesTotal > 0 && queryResult.execBytesDone >= queryResult.execBytesTotal;
    }

    /**
     * 是否处于校验/推流系阶段：{@code SEG_VERIFYING(3)} / {@code SEG_UPGRADING(4)}。
     *
     * <p>安全模式轮重连后设备先做 RAP 安全态核对（最坏 ~270s），期间
     * stage=3/4 恒定、exec 零推进属预期，故判定提前结束轮询阈值须 ≥5min 静止。</p>
     */
    private static boolean isVerifyOrUpgradeStage(int stage) {
        return stage == VNTwin.OTA_STAGE_SEG_VERIFYING
                || stage == VNTwin.OTA_STAGE_SEG_UPGRADING;
    }

    /**
     * 是否处于「备份腿自愈窗」：udata 有未落盘项且处于 phase=2。
     *
     * <p>该形态是设备备份腿在对端断电/rsp 丢失后的超时重发自愈（设备侧 re-arm 重放），
     * exec 零推进属预期，故判定阈值放宽，且不得发 START/ABORT/REBOOT 打断自愈。</p>
     */
    private static boolean isBackupLegSelfHealing(@NonNull OtaQueryResult queryResult) {
        return queryResult.udataPending != 0 && queryResult.udataPhase == 2;
    }

    /**
     * 阶段轮询（App 侧统一实现）。
     *
     * <p>纪律：每轮只发一次 QUERY；中继超时、本地无回帧、链路不可用一律续巡且重置成功计数；
     * 连续 {@code noValidReplyToGiveUp} 轮拿不到有效回帧即按 D13 提前结束轮询；总时长上限到点抛「窗口耗尽」。</p>
     *
     * @param tag                日志标签
     * @param boot2              boot2 会话为 true：链路不可用时先重连（安全模式断链恢复）
     * @param pollIntervalMs     轮询节拍
     * @param idleWindowMs       总时长上限
     * @param continueStages     继续等待的阶段
     * @param terminalStages     正常退出（返回结果）的阶段
     * @param failStages         判失败（抛异常）的阶段
     * @param noValidReplyToGiveUp 连续多少轮拿不到有效回帧即按 D13 提前结束轮询
     * @return 命中 terminalStages 的 QUERY 结果；被停止 / 按 D13 提前结束时返回 null
     */
    @Nullable
    private OtaQueryResult pollOtaStage(@NonNull String tag,
                                               boolean boot2,
                                               long pollIntervalMs, long idleWindowMs,
                                               @NonNull Set<Integer> continueStages,
                                               @NonNull Set<Integer> terminalStages,
                                               @NonNull Set<Integer> failStages,
                                               int noValidReplyToGiveUp) throws Exception {
        long deadline = SystemClock.elapsedRealtime() + idleWindowMs;
        int noValidReplyStreak = 0;
        // 无进展计时：stage|exec|lastError 三元组长时间不变即视为设备无进展。
        String frozenSig = "";
        long frozenSinceMs = -1L;
        store.appendLog("[ota-main] " + tag + " 轮询开始（节拍 " + pollIntervalMs
                + "ms，预算 " + idleWindowMs + "ms）");
        while (SystemClock.elapsedRealtime() < deadline) {
            if (destroyed || serviceStopping) {
                store.appendLog("[ota-main] " + tag + " 轮询被中止（服务退出）");
                return null;
            }
            SystemClock.sleep(pollIntervalMs);
            OtaQueryResult queryResult;
            try {
                queryResult = VNTwin.queryOta(POLL_QUERY_TIMEOUT_MS);
            } catch (IOException transientError) {
                if (!isOtaTransientReply(transientError)) {
                    throw transientError;
                }
                noValidReplyStreak++;
                store.appendLog("[ota-main] " + tag + " 本轮无有效回帧（" + noValidReplyStreak
                        + "/" + noValidReplyToGiveUp + "）：" + safeMessage(transientError));
                if (isOtaLinkUnavailable(transientError) && boot2) {
                    // 安全模式/掉电重启期间链路会真断，boot2 会话必须重连后再继续等待推进。
                    store.appendLog("[ota-main] " + tag + " 链路不可用，尝试重连后继续轮询");
                    try {
                        reconnectBoot2Link();
                        noValidReplyStreak = 0;
                    } catch (Exception reconnectError) {
                        store.appendLog("[ota-main] " + tag + " 重连未完成：" + safeMessage(reconnectError));
                    }
                }
                if (noValidReplyStreak >= noValidReplyToGiveUp) {
                    store.appendLog("[ota-main] " + tag + " 连续 " + noValidReplyStreak
                            + " 轮无有效回帧：" + D13_RECOVERY_HINT);
                    store.updateStage(boot2 ? "BOOT2" : "OTA Main", D13_RECOVERY_HINT);
                    return null;
                }
                continue;
            }
            noValidReplyStreak = 0;
            applyQuerySnapshot(queryResult);
            reportExecutionProgress(queryResult);
            int stage = queryResult.stage;
            store.appendLog("[ota-main] " + tag + " poll stage=" + OtaLabels.formatOtaStage(stage)
                    + ", bundleLen=" + queryResult.bundleLen
                    + ", seg=" + queryResult.segWritten + "/" + queryResult.segSize
                    + ", exec=" + queryResult.execBytesDone + "/" + queryResult.execBytesTotal
                    + ", udataPending=" + queryResult.udataPending
                    + ", udataPhase=" + queryResult.udataPhase
                    + ", lastError=0x" + hexInt(queryResult.lastError));
            // 无进展计时：stage=10 到点自动收尾交调用方处理，其余阶段到点按保现场停滞提前结束轮询（不判定失败）。
            String currentSig = stage + "|" + queryResult.execBytesDone + "|" + queryResult.lastError;
            long nowMs = SystemClock.elapsedRealtime();
            if (!currentSig.equals(frozenSig)) {
                frozenSig = currentSig;
                frozenSinceMs = nowMs;
            } else {
                long frozenMs = nowMs - frozenSinceMs;
                if (stage == VNTwin.OTA_STAGE_ABORT_NEED_RETRY && frozenMs >= FROZEN_CONVERGE_MS) {
                    store.appendLog("[ota-main] " + tag + " stage=10 无进展 " + (frozenMs / 1000)
                            + "s——交自动收尾流程 ABORT 清空设备侧记录");
                    return queryResult;
                }
                // 备份腿自愈窗（udataPending≠0 ∧ phase=2）零推进属预期，提前结束轮询阈值放宽至 ~15min。
                long stallExitMs = isBackupLegSelfHealing(queryResult)
                        ? EXEC_STALL_EXIT_BACKUP_HEAL_MS : EXEC_STALL_EXIT_MS;
                // 保现场停滞提前结束轮询（不判定失败）：命中任一即退——
                //  ① 执行段已写满（数据全部落盘，仅剩阶段推进）且零推进达阈值；
                //  ② 校验/推流系 stage∈{3,4} 零推进达阈值——此期 exec 可能仍为 0（设备在核对/校验），
                //     安全模式核对最坏 ~270s 属预期，判定阈值须 ≥5min 静止。
                if (!boot2 && frozenMs >= stallExitMs
                        && (isExecSegmentSettled(queryResult) || isVerifyOrUpgradeStage(stage))) {
                    // 校验/推流系阶段零写入（exec=0）的停滞：设备侧是上一轮遗留的死会话，
                    // 没有任何已写进度可毁——直接 ABORT 清空残留记录，让「重试」能真正走通
                    // （stage=10 时本机自动执行 ABORT 的同类口径）。
                    if (queryResult.execBytesDone == 0 && isVerifyOrUpgradeStage(stage)) {
                        store.appendLog("[ota-main] " + tag + " 死会话停滞：stage="
                                + OtaLabels.formatOtaStage(stage) + " 零写入零推进 " + (frozenMs / 1000)
                                + "s——ABORT 清空设备侧残留记录");
                        if (abortAndWaitIdle()) {
                            throw new OtaSessionClearedException(tag + " 设备侧残留记录已清除");
                        }
                        store.appendLog("[ota-main] " + tag + " ABORT 清场未获 Idle 连续两次确认，按保现场停滞处置");
                    }
                    store.appendLog("[ota-main] " + tag + " 保现场停滞：exec=" + queryResult.execBytesDone
                            + "/" + queryResult.execBytesTotal + "、stage="
                            + OtaLabels.formatOtaStage(stage) + " 零推进 " + (frozenMs / 1000)
                            + "s——退出巡环，交还「重推整包 / 停止升级」两条出路");
                    throw new OtaExecStalledException(tag + " 保现场停滞 stage="
                            + OtaLabels.formatOtaStage(stage));
                }
            }
            if (terminalStages.contains(stage)) {
                return queryResult;
            }
            if (failStages.contains(stage)) {
                throw new IOException(tag + " 阶段失败 stage=" + OtaLabels.formatOtaStage(stage)
                        + ", lastError=0x" + hexInt(queryResult.lastError));
            }
            if (continueStages.contains(stage)) {
                continue;
            }
            // 未登记的阶段按「继续观察」处理。
        }
        throw new IOException(tag + " 轮询窗口耗尽（" + idleWindowMs + "ms）");
    }

    /**
     * stage=10（ABORT_NEED_RETRY）按错误码分类处理。
     *
     * @return true 表示 START 续程成功并已启动执行窗轮询（调用方不必再置失败态）
     */
    private boolean triageStage10(@NonNull OtaQueryResult queryResult) throws Exception {
        String lastErrorHex = "0x" + hexInt(queryResult.lastError);
        store.appendLog("[ota-main] stage=10 错误码分类处理 begin lastError=" + lastErrorHex);

        if (isMainStage10ManualTerminal(queryResult.lastError)) {
            // 0xDEAD0001 人工终态：START/ABORT/REBOOT 皆无效，勿自动重试——停流程并引导售后。
            store.appendLog("[ota-main] 0xDEAD0001：boot 自愈失败，需人工串口重写，停流程");
            store.setOtaFailureGuide(getString(R.string.ota_direct_progress_boot_selfheal_failed));
            return false;
        }
        if (isMainStage10RightFsCorrupted(queryResult.lastError)) {
            store.appendLog("[ota-main] 0xDEAD0007：右耳 FS 损坏，执行 ABORT 清空记录");
            if (abortAndWaitIdle()) {
                store.appendLog("[ota-main] 已清空记录回到 Idle，需重刷右耳固件后再试");
                store.setOtaFailureGuide(getString(R.string.ota_direct_rap_fs_corrupt));
            } else {
                store.appendLog("[ota-main] 清空记录未确认");
            }
            return false;
        }
        if (isMainStage10AbortClearFamily(queryResult.lastError)) {
            store.appendLog("[ota-main] 清空记录族（0xDEAD0003/0005/0006），执行 ABORT 清空记录");
            if (abortAndWaitIdle()) {
                store.appendLog("[ota-main] 已清空记录，可重新上传");
            } else {
                store.appendLog("[ota-main] 清空记录未确认");
            }
            return false;
        }
        if (isMainStage10UploadValidationFamily(queryResult.lastError)) {
            store.appendLog("[ota-main] 上传校验拒绝族（" + lastErrorHex + "），执行 ABORT 清空记录");
            if (abortAndWaitIdle()) {
                store.appendLog("[ota-main] 已清空记录，需重新上传整包");
            } else {
                store.appendLog("[ota-main] 清空记录未确认");
            }
            return false;
        }
        if (isMainStage10BootConverged(queryResult.lastError)) {
            // boot 已收敛（0xDEAD0002），自动 START 续烧（禁 REBOOT）；被拒 0x01 时 probeStartResume 内自动 ABORT 清空记录。
            store.appendLog("[ota-main] 0xDEAD0002：boot 已收敛，自动 START 续烧（免重传）");
            return probeStartResume(queryResult);
        }
        // 其余可续程族自动 START 探测续程；被拒 0x01 → probeStartResume 内自动 ABORT 清空记录 → 连续两次确认为 Idle → 引导重推。
        store.appendLog("[ota-main] stage=10 其他可续程族，自动 START 探测续程");
        return probeStartResume(queryResult);
    }

    /**
     * stage=10 续程：START 探测一次；被拒 0x01 时自动 ABORT + 连续两次确认为 Idle。不做自动 REBOOT。
     *
     * @return true 表示 START 探测成功并已启动正式执行窗轮询
     */
    private boolean probeStartResume(@NonNull OtaQueryResult queryResult) throws Exception {
        store.appendLog("[ota-main] stage=10 START 探测 tx");
        int startStatus;
        try {
            startStatus = VNTwin.startOtaUpgrade();
        } catch (IOException probeNoReply) {
            if (!isOtaTransientReply(probeNoReply)) {
                throw probeNoReply;
            }
            store.appendLog("[ota-main] stage=10 START 探测无有效回帧（超时≠失败）：" + safeMessage(probeNoReply));
            return false;
        }
        store.appendLog("[ota-main] stage=10 START 探测 rx status=" + OtaLabels.formatOtaStatus(startStatus));
        if (startStatus == 0x00) {
            store.appendLog("[ota-main] stage=10 START 探测成功，转入执行窗轮询（自动收尾）");
            startDirectUpgradePolling();
            return true;
        }
        if (startStatus == 0x01) {
            store.appendLog("[ota-main] stage=10 START 探测被拒 0x01，自动 ABORT 清空记录（含挂起）+ 连续两次确认为 Idle");
            if (abortAndWaitIdle()) {
                store.appendLog("[ota-main] 已清空记录回到 Idle，引导同包重推");
                store.setOtaFailureGuide(getString(R.string.ota_direct_progress_stage10_converged));
            } else {
                store.appendLog("[ota-main] 清空记录未确认");
            }
            return false;
        }
        store.appendLog("[ota-main] stage=10 START 探测未成功：" + OtaLabels.formatOtaStatus(startStatus));
        return false;
    }

    /**
     * ABORT 清空设备侧记录 + 连续两次确认为 Idle：ABORT 被拒 busy 时每 5s 重试（上限 60s）；受理后 ≤30s 内每 3s QUERY，
     * 需连续 2 次 stage=0 才算成功。
     *
     * <p>ABORT 回 {@code 0x04}（D25 fast-busy）是「重连静默期内未获回帧」时由本机上报的状态
     * （非设备码），视同 busy 继续有界重试即可——**不得以 0x04 判定为旧固件**（旧固件的判据只有 QUERY/PREPARE 静默无回帧）。</p>
     */
    private boolean abortAndWaitIdle() {
        int abortStatus = 0x01;
        long abortDeadline = SystemClock.elapsedRealtime() + ABORT_BUSY_MAX_MS;
        while (SystemClock.elapsedRealtime() < abortDeadline) {
            try {
                abortStatus = VNTwin.abortOta();
            } catch (Exception abortError) {
                store.appendLog("[ota-main] ABORT 异常：" + safeMessage(abortError) + "，5s 后重试");
                abortStatus = 0x01;
            }
            if (abortStatus == 0x04) {
                // D25 fast-busy：静默期内未获回帧的本机上报，非设备码，视同 busy 续试，勿判旧固件。
                store.appendLog("[ota-main] ABORT rx 0x04（D25 fast-busy：静默期内未获回帧，视同 busy 续试，勿判旧固件）");
            } else {
                store.appendLog("[ota-main] ABORT rx status=" + OtaLabels.formatOtaStatus(abortStatus));
            }
            if (abortStatus == 0x00) {
                break;
            }
            SystemClock.sleep(ABORT_BUSY_RETRY_MS);
        }
        if (abortStatus != 0x00) {
            store.appendLog("[ota-main] ABORT 受理失败，放弃清空记录");
            return false;
        }
        store.appendLog("[ota-main] ABORT 已受理，等待连续两次确认为 Idle");
        long idleDeadline = SystemClock.elapsedRealtime() + ABORT_IDLE_WAIT_MAX_MS;
        int idleConfirmedRounds = 0;
        while (SystemClock.elapsedRealtime() < idleDeadline) {
            SystemClock.sleep(ABORT_IDLE_POLL_MS);
            OtaQueryResult idleQuery;
            try {
                idleQuery = VNTwin.queryOta();
            } catch (Exception queryError) {
                store.appendLog("[ota-main] Idle 确证 QUERY 异常：" + safeMessage(queryError));
                idleConfirmedRounds = 0;
                continue;
            }
            applyQuerySnapshot(idleQuery);
            if (idleQuery.stage == VNTwin.OTA_STAGE_IDLE) {
                idleConfirmedRounds++;
                if (idleConfirmedRounds >= 2) {
                    store.appendLog("[ota-main] 连续两次确认为 Idle，通过");
                    return true;
                }
            } else {
                idleConfirmedRounds = 0;
            }
        }
        store.appendLog("[ota-main] ABORT 已受理但未在窗口内确认 Idle");
        return false;
    }

    /**
     * 关闭设备侧残留的 FILE 上传会话（FILE CLOSE，sessionId=0），属尽力而为、不重试、不判失败。
     *
     * <p>背景：进程被「最近任务划掉」时不会走 {@code Service.onDestroy}，ch29 被粗暴掐断，
     * 设备侧那次 FILE 会话从未收到 FILE CLOSE 而残留半开。此后设备的控制面仍正常
     * （ABORT/QUERY/FILE OPEN 均有应答），但数据面不再回 FILE_ACK——重传卡在「传输中 0%」、
     * 约 4×65s 后抛 {@code FILE_ACK timed out.}。实测单纯 ABORT 或重建 ch29 都无法自愈。</p>
     */
    private void closeStaleRemoteFileSession() {
        try {
            int closeStatus = VNTwin.closeRemoteFile(FILE_UPLOAD_SESSION_ID);
            store.appendLog("[ota-main] 残留 FILE 会话清场 FILE CLOSE rx status="
                    + OtaLabels.formatOtaStatus(closeStatus));
        } catch (Exception closeError) {
            store.appendLog("[ota-main] 残留 FILE 会话清场 FILE CLOSE 未确认（尽力而为，不判失败）："
                    + safeMessage(closeError));
        }
    }

    /**
     * 冷重启 OTA 数据通道（OtaChan）：停掉当前 ch29 连接，令后续上传重新建链。
     *
     * <p>用于残留会话清场后，强制丢弃可能仍被设备侧绑定到旧 FILE 会话的 ch29 数据通路；
     * 重建由随后 {@link #ensureOtaTransferReady()} 在检测到信道非 READY 时自动完成。</p>
     */
    private void restartOtaChanForCleanRetransmit() {
        if (!VNTwin.isOtaChanRunning()) {
            return;
        }
        store.appendLog("[ota-chan] 残留会话清场：冷重启 OtaChan（先停，上传链路随后重建）");
        VNTwin.stopOtaChan();
    }

    /**
     * 容错 REBOOT：被拒或超时都不判失败，返回 0x00 表示受理，其它值/-1 表示“未确认”。
     * 被拒属可疑信号，升级为警告并落到状态行，最终以重连后 QUERY 结果为准。
     */
    private int rebootOtaTolerant() {
        try {
            int status = VNTwin.rebootAfterOta();
            if (status == 0x00) {
                store.appendLog("[ota-main] REBOOT 受理");
            } else {
                String warning = "REBOOT 被拒 0x" + hexInt(status & 0xFF) + "，未确认收尾（以重连后 QUERY 为准）";
                store.appendLog("[ota-main][warn] " + warning);
                store.updateStage(store.getSnapshot().stage, warning);
            }
            return status;
        } catch (Exception rebootError) {
            store.appendLog("[ota-main] REBOOT 无有效回帧（设备先复位，超时≠失败）：" + safeMessage(rebootError));
            return -1;
        }
    }

    // ===================== boot2 =====================

    /**
     * boot2 独立会话：PREPARE → 构建 → 上传 → START(busy 重试) → 烧录轮询 → 容错 REBOOT → 重连 → 复核。
     * 被 boot2 前置校验复用。
     *
     * @return true=boot2 刷写并复核通过（含设备已持有相同 boot2 的 ALL_SKIP 幂等情形）；false=未确证，调用方不得续走
     */
    private boolean runBoot2FullSession() throws Exception {
        requireOtaCommandLinkReady();
        store.updateStage("BOOT2", "boot2 独立会话");
        store.appendLog("[boot2] START flow begin");
        OtaPrepareResult prepareResult = VNTwin.prepareBoot2();
        applyPrepareSnapshot(prepareResult);
        store.appendLog("[boot2] entry PREPARE rx status=" + OtaLabels.formatOtaStatus(prepareResult.status)
                + ", boot2Kind=" + OtaLabels.boot2KindText(prepareResult.boot2Kind, false)
                + ", rapBoot2Kind=" + OtaLabels.boot2KindText(prepareResult.rapBoot2Kind, true));
        if (prepareResult.status != 0x00) {
            store.appendLog("[boot2] entry PREPARE 失败，停止");
            return false;
        }
        if (prepareResult.boot2Kind == VNTwin.BOOT2_KIND_READ_FAIL) {
            store.appendLog("[boot2] boot2 探测 READ_FAIL，禁止 boot2 刷写");
            return false;
        }
        OtaBoot2Bundle bundle = buildEmbeddedBoot2Bundle(prepareResult);
        store.appendLog("[boot2] 上传 boot2 资产 tx target=" + bundle.targetText()
                + ", uploadBytes=" + bundle.uploadBytes.length
                + ", remotePath=" + bundle.uploadRemotePath);
        OtaUploadResult uploadResult;
        try {
            uploadResult = uploadBundleTransaction(bundle, null);
        } catch (OtaPrepareBusyException prepareBusy) {
            // SEG_PREPARE busy(0x01)（持久性拒绝）：同参重发恒拒，改走 QUERY 读 stage 分流。
            store.appendLog(safeMessage(prepareBusy) + "，转 QUERY 分流");
            uploadResult = routeBoot2PrepareBusy(bundle);
            if (uploadResult == null) {
                return false;
            }
        }
        store.appendLog("[boot2] 上传 rx skipped=" + uploadResult.skipped
                + ", writeAckStatus=" + OtaLabels.formatOtaStatus(uploadResult.writeAckStatus)
                + ", closeStatus=" + OtaLabels.formatOtaStatus(uploadResult.closeStatus));
        if (uploadResult.skipped) {
            store.appendLog("[boot2] 上传被 SKIP（设备已持有相同 boot2 包），直接尝试 START");
        }
        store.appendLog("[boot2] START tx");
        int startStatus = startBoot2WithRetry();
        store.appendLog("[boot2] START rx status=" + OtaLabels.formatOtaStatus(startStatus));
        if (startStatus == 0x03) {
            closeOutBoot2AllSkip();
            store.appendLog("[boot2] START ALL_SKIP，已清空记录回到 Idle");
            store.appendLog("[boot2] 独立会话完成 verified=true（设备已持有相同 boot2 版本，boot2 刷写幂等通过）");
            return true;
        }
        if (startStatus != 0x00) {
            store.appendLog("[boot2] START 被拒：" + OtaLabels.formatOtaStatus(startStatus));
            return false;
        }
        // 烧录轮询：链路真断（安全模式/掉电重启）时由 pollOtaStage 自动重连后再继续等待推进。
        OtaQueryResult burnResult = pollOtaStage(
                "boot2-burn", true,
                STAGE_POLL_INTERVAL_MS, EXEC_WINDOW_MS,
                stageSet(VNTwin.OTA_STAGE_SEG_UPLOAD, VNTwin.OTA_STAGE_SEG_UPLOADED,
                        VNTwin.OTA_STAGE_SEG_VERIFYING, VNTwin.OTA_STAGE_SEG_UPGRADING,
                        VNTwin.OTA_STAGE_SEG_BACKING_UP),
                stageSet(VNTwin.OTA_STAGE_IDLE, VNTwin.OTA_STAGE_LAP_BTH_PENDING,
                        VNTwin.OTA_STAGE_RAP_BTH_DONE, VNTwin.OTA_STAGE_COMPLETE_PENDING,
                        VNTwin.OTA_STAGE_COMPLETE, VNTwin.OTA_STAGE_RAP_BTH_PENDING),
                stageSet(VNTwin.OTA_STAGE_ABORT, VNTwin.OTA_STAGE_ABORT_NEED_RETRY),
                QUERY_NO_VALID_REPLY_GIVE_UP);
        if (burnResult == null) {
            store.appendLog("[boot2] 烧录轮询结束（被停止 / D13 提前结束 / 服务退出）");
            return false;
        }
        int preRebootStage = burnResult.stage;
        store.appendLog("[boot2] burn poll exit stage=" + OtaLabels.formatOtaStage(preRebootStage)
                + ", lastError=0x" + hexInt(burnResult.lastError));
        if (preRebootStage == VNTwin.OTA_STAGE_IDLE
                && burnResult.todoCount > 0 && burnResult.doneCount < 1) {
            throw new IOException("boot2 burn failed: stage returned to idle without completed segments.");
        }
        if (!OtaLabels.isRebootAcceptStage(preRebootStage)) {
            store.appendLog("[boot2] 烧录结束但 stage 不可受理 REBOOT：" + OtaLabels.formatOtaStage(preRebootStage));
            return false;
        }
        store.appendLog("[boot2] REBOOT tx（容错）");
        rebootOtaTolerant();
        store.appendLog("[boot2] 重连并复核 boot2");
        reconnectBoot2Link();
        Boot2VerifyResult verifyResult = verifyBoot2AfterReconnect();
        store.appendLog("[boot2] 复核 verified=" + verifyResult.verified + ", message=" + verifyResult.message);
        store.appendLog("[boot2] 独立会话完成\n" + verifyResult.toDebugString());
        store.updateStage("BOOT2", "boot2 独立会话完成 verified=" + verifyResult.verified);
        updateNotificationContent(buildNotificationText());
        return verifyResult.verified;
    }

    /**
     * boot2 前置校验：这是上传主包之前的必经前置步。五段线性：
     * <ol>
     *   <li>① 入口只读 QUERY 探测（{@link #commandChannelSilentSuspected}）见指令通道无任何回帧 →
     *       拦下盲发的 PREPARE，直接给引导文案；</li>
     *   <li>② PREPARE 无有效回帧 / {@code READ_FAIL} → 安全中止；</li>
     *   <li>③ {@code NotChecked}（探针未确证）→ 重发 PREPARE 重探一次（固件自动重采，无副作用）；</li>
     *   <li>④ 左耳或右耳仍为原厂 {@code VendorDora} → 链式 boot2 刷写 {@link #runBoot2FullSession()}；</li>
     *   <li>⑤ boot2 刷写后重 PREPARE 刷新复核，仍报 DORA/READ_FAIL 即判「boot2 刷写未生效，勿续走」。</li>
     * </ol>
     *
     * <p><b>为什么要提前</b>：含 lap BTH 的主包在旧 boot2 上行为未验证，且设备对主包 START 会以
     * {@code 0x09 BOOT2_REQUIRED} 拒收并<b>清掉刚上传的主包记录</b>——正是「boot2 刷写后未重传主包就重发 START」
     * 会拿到 {@code 0x03 ALL_SKIP} 误报「已是最新」的根源。前置校验把 boot2 刷写提到上传之前，设备清空记录后
     * 上传的主包天然是干净的（boot2 刷写后须完整重传整包）。</p>
     *
     * <p>正式页无决策弹窗入口，DORA/未确证一律按「照常 boot2 刷写」自动执行
     * （boot2 刷写 SKIP 幂等：设备已是该版本则自动跳过，不产生额外动作）。</p>
     *
     * @return true=可以继续上传主包；false=已置失败文案，调用方须终止本轮
     */
    private boolean ensureBoot2ReadyBeforeUpload() {
        store.updateStage("BOOT2", getString(R.string.ota_direct_stage_boot2_check));
        // 入口只读探测已见指令通道无任何回帧（疑旧固件/断链）时不再盲发 PREPARE：
        // PREPARE 带 umount 副作用且必空耗满超时窗，直接给可理解的引导文案。
        if (commandChannelSilentSuspected) {
            store.appendLog("[boot2-gate] 入口只读 QUERY 探测见指令通道无任何回帧，拦下盲发的 PREPARE（免空耗与 umount 卸载残留窗口）");
            failBoot2Gate(getString(R.string.ota_direct_boot2_gate_unresponsive));
            return false;
        }
        OtaPrepareResult gate = prepareOtaForBoot2Gate("boot2 前置校验");
        if (gate == null) {
            failBoot2Gate(getString(R.string.ota_direct_boot2_gate_no_reply));
            return false;
        }
        if (gate.boot2Kind == VNTwin.BOOT2_KIND_READ_FAIL) {
            failBoot2Gate(getString(R.string.ota_direct_boot2_gate_read_fail));
            return false;
        }
        if (gate.boot2Kind == VNTwin.BOOT2_KIND_NOT_CHECKED) {
            store.appendLog("[boot2-gate] boot2 探针未确证（NotChecked）——重发 PREPARE 重探一次（固件自动重采，无副作用）");
            OtaPrepareResult reprobe = prepareOtaForBoot2Gate("boot2 前置校验重探");
            if (reprobe != null) {
                gate = reprobe;
            }
            if (gate.boot2Kind == VNTwin.BOOT2_KIND_READ_FAIL) {
                store.appendLog("[boot2-gate] 重探后 boot2 探测 READ_FAIL，禁止 boot2 刷写");
                failBoot2Gate(getString(R.string.ota_direct_boot2_gate_read_fail));
                return false;
            }
        }
        boolean rapNeedSwap = gate.rapBoot2Kind == VNTwin.BOOT2_KIND_VENDOR_DORA
                && gate.hasBoot2DualCapability();
        boolean lapNeedSwap = gate.boot2Kind == VNTwin.BOOT2_KIND_VENDOR_DORA
                || gate.boot2Kind == VNTwin.BOOT2_KIND_NOT_CHECKED;
        if (!lapNeedSwap && !rapNeedSwap) {
            store.appendLog("[boot2-gate] 前置校验通过（无需 boot2 刷写）：左耳="
                    + OtaLabels.boot2KindText(gate.boot2Kind, false) + " 右耳="
                    + OtaLabels.boot2KindText(gate.rapBoot2Kind, true));
            return true;
        }
        store.appendLog("[boot2-gate] 需前置刷写：左耳=" + OtaLabels.boot2KindText(gate.boot2Kind, false)
                + " 右耳=" + OtaLabels.boot2KindText(gate.rapBoot2Kind, true)
                + "——自动执行 boot2 刷写（SKIP 幂等：已是我方版则设备自动跳过）");
        boolean swapped;
        try {
            swapped = runBoot2FullSession();
        } catch (Throwable swapError) {
            swapped = false;
            store.appendLog("[boot2-gate] boot2 前置刷写异常：" + safeMessage(swapError));
        }
        if (!swapped) {
            store.appendLog("[boot2-gate] boot2 前置刷写未成功/未确证，升级未开始");
            failBoot2Gate(getString(R.string.ota_direct_boot2_gate_swap_failed));
            return false;
        }
        // boot2 刷写 REBOOT 断链重连后能力位清零，须重 PREPARE 刷新复核。
        OtaPrepareResult refreshed = prepareOtaForBoot2Gate("boot2 刷写后刷新");
        if (refreshed == null) {
            store.appendLog("[boot2-gate] boot2 刷写后 PREPARE 刷新失败（未获有效回帧）");
            failBoot2Gate(getString(R.string.ota_direct_boot2_gate_refresh_failed));
            return false;
        }
        if (refreshed.boot2Kind == VNTwin.BOOT2_KIND_VENDOR_DORA
                || refreshed.boot2Kind == VNTwin.BOOT2_KIND_READ_FAIL) {
            store.appendLog("[boot2-gate] boot2 刷写复核未过：左耳 boot2="
                    + OtaLabels.boot2KindText(refreshed.boot2Kind, false) + "——boot2 刷写未生效，勿续走");
            failBoot2Gate(getString(R.string.ota_direct_boot2_gate_swap_ineffective));
            return false;
        }
        store.appendLog("[boot2-gate] 前置校验通过（boot2 刷写完成）：左耳="
                + OtaLabels.boot2KindText(refreshed.boot2Kind, false) + " 右耳="
                + OtaLabels.boot2KindText(refreshed.rapBoot2Kind, true) + "——续走上传主包");
        return true;
    }

    /**
     * 前置校验专用 PREPARE：无有效回帧或非 0x00 状态一律返回 null（交调用方按「安全优先」处置）。
     *
     * <p>按回帧形态分类处置，避免把「设备可达但慢」误报成「检查连接」：
     * <ul>
     *   <li>{@code {0x10,0xFF}}（{@link OtaRelayTimeoutException}）= 新固件回报设备侧中继超时，指令通道可达，
     *       属幂等命令，按 {@link #PREPARE_RELAY_BACKOFF_MS} 退避重试至多 {@link #PREPARE_RELAY_MAX_RETRIES} 次；</li>
     *   <li>本地无回帧 / 链路不可用（{@link OtaProtocolException}/{@link OtaLinkUnavailableException}）
     *       = 重连后指令通道无响应静默期属预期，按 {@link #PREPARE_BLACKHOLE_RETRY_MS} 重试至多
     *       {@link #PREPARE_BLACKHOLE_MAX_RETRIES} 次（约 30s），耗尽方可判定失败。</li>
     * </ul>
     */
    @Nullable
    private OtaPrepareResult prepareOtaForBoot2Gate(@NonNull String tag) {
        int relayAttempt = 0;
        int blackholeAttempt = 0;
        while (true) {
            try {
                OtaPrepareResult result = VNTwin.prepareOta();
                applyPrepareSnapshot(result);
                store.appendLog("[boot2-gate] " + tag + " PREPARE rx status=" + OtaLabels.formatOtaStatus(result.status)
                        + ", boot2Kind=" + OtaLabels.boot2KindText(result.boot2Kind, false)
                        + ", rapBoot2Kind=" + OtaLabels.boot2KindText(result.rapBoot2Kind, true)
                        + ", dual=" + result.hasBoot2DualCapability());
                if (result.status != 0x00) {
                    return null;
                }
                return result;
            } catch (Exception prepareError) {
                if (prepareError instanceof OtaRelayTimeoutException) {
                    // {0x10,0xFF}：新固件回报设备侧中继超时，指令通道可达——幂等重试若干次。
                    relayAttempt++;
                    if (relayAttempt > PREPARE_RELAY_MAX_RETRIES) {
                        store.appendLog("[boot2-gate] " + tag + " PREPARE 中继超时重试耗尽（"
                                + PREPARE_RELAY_MAX_RETRIES + " 次）：" + safeMessage(prepareError));
                        return null;
                    }
                    store.appendLog("[boot2-gate] " + tag + " PREPARE 中继超时（设备回 {0x10,0xFF}），"
                            + (PREPARE_RELAY_BACKOFF_MS / 1000) + "s 后重试 " + relayAttempt + "/"
                            + PREPARE_RELAY_MAX_RETRIES + "：" + safeMessage(prepareError));
                    SystemClock.sleep(PREPARE_RELAY_BACKOFF_MS);
                } else if (isOtaTransientReply(prepareError)) {
                    // 本地无回帧/链路不可用：重连后指令通道无响应静默期属预期，按 5s 间隔重试至多 6 次。
                    blackholeAttempt++;
                    if (blackholeAttempt > PREPARE_BLACKHOLE_MAX_RETRIES) {
                        store.appendLog("[boot2-gate] " + tag + " PREPARE 无有效回帧（静默期重试已耗尽 "
                                + PREPARE_BLACKHOLE_MAX_RETRIES + " 次）：" + safeMessage(prepareError));
                        return null;
                    }
                    store.appendLog("[boot2-gate] " + tag + " PREPARE 无有效回帧（重连后指令通道静默期属预期），"
                            + (PREPARE_BLACKHOLE_RETRY_MS / 1000) + "s 后重试 " + blackholeAttempt + "/"
                            + PREPARE_BLACKHOLE_MAX_RETRIES + "：" + safeMessage(prepareError));
                    SystemClock.sleep(PREPARE_BLACKHOLE_RETRY_MS);
                } else {
                    store.appendLog("[boot2-gate] " + tag + " PREPARE 异常：" + safeMessage(prepareError));
                    return null;
                }
            }
        }
    }

    private void failBoot2Gate(@NonNull String message) {
        setDirectPhase(OtaForGlassesStore.DIRECT_PHASE_FAILED);
        store.setOtaFailureGuide(message);
        store.setError(message);
        updateNotificationContent(getString(R.string.ota_notif_failed));
    }

    @NonNull
    private OtaBoot2Bundle buildEmbeddedBoot2Bundle(@NonNull OtaPrepareResult prepareResult) throws Exception {
        return VNTwin.buildBoot2Bundle(
                prepareResult,
                readAssetBytes("boot2/nuttx_otacopy.bin"),
                readAssetBytes("boot2/nuttx_otacopy.bin.sha256"),
                readAssetBytes("boot2/nuttx_otacopy.bin.sig"),
                readAssetBytes("boot2/nuttx_otacopy.bin.7z"));
    }

    private int startBoot2WithRetry() throws Exception {
        int status = 0x02;
        for (int attempt = 0; attempt < BOOT2_START_RETRY_MAX && status == 0x02; attempt++) {
            if (attempt > 0) {
                store.appendLog("[boot2] START busy, retry " + attempt + "/" + (BOOT2_START_RETRY_MAX - 1));
                SystemClock.sleep(STAGE_POLL_INTERVAL_MS);
            }
            status = VNTwin.startBoot2();
        }
        return status;
    }

    private void closeOutBoot2AllSkip() throws Exception {
        int abortStatus = 0x01;
        for (int round = 0; round < BOOT2_ABORT_RETRY_MAX; round++) {
            abortStatus = VNTwin.abortOta();
            if (abortStatus == 0x00) {
                break;
            }
            if (round < BOOT2_ABORT_RETRY_MAX - 1) {
                store.appendLog("[boot2] ALL_SKIP cleanup ABORT status="
                        + OtaLabels.formatOtaStatus(abortStatus)
                        + ", retry " + (round + 1) + "/" + (BOOT2_ABORT_RETRY_MAX - 1));
                SystemClock.sleep(BOOT2_ABORT_RETRY_MS);
            }
        }
        if (abortStatus != 0x00) {
            throw new IOException("boot2 ALL_SKIP cleanup ABORT failed: "
                    + OtaLabels.formatOtaStatus(abortStatus));
        }
        for (int round = 0; round < BOOT2_QUERY_IDLE_RETRY_MAX; round++) {
            OtaQueryResult queryResult = VNTwin.queryBoot2();
            if (queryResult.stage == VNTwin.OTA_STAGE_IDLE) {
                return;
            }
            SystemClock.sleep(1000L);
        }
        throw new IOException("boot2 ALL_SKIP cleanup did not return to idle.");
    }


    /**
     * boot2 刷写 REBOOT 后的强制重连（禁止因「链路仍活即跳过」而略过）。
     *
     * <p>REBOOT 与设备复位之间有 ~2s 受理窗，此刻链路仍显示为活属正常，不作「不断链」判据
     * （同 {@link #ensureCloseOutLink} 纪律）。必须无条件等设备复位落地再回连，否则
     * ① PREPARE 读到重启前旧快照（误判为「boot2 刷写完成」）；② 续传主包被 2s 后的复位打断
     * （设备回 0x05 INVALID_FD，曾导致首次升级失败）。</p>
     */
    private void reconnectBoot2Link() throws Exception {
        // 复位窗内禁自动回连，避免设备重启落地前 App 提前回连读到旧链路。
        runOnMainAndWait(() -> deviceManager.setTemporaryReconnectSuppressed(true));
        if (isOtaCommandLinkAlive()) {
            runOnMainAndWait(deviceManager::disconnectCurrentDevice);
            try {
                waitForDisconnected(CONNECT_TIMEOUT_MS);
            } catch (Exception ignored) {
                store.appendLog("[ota-link] boot2 断链等待超时，继续按复位窗等待");
            }
        }
        store.appendLog("[ota-link] boot2 REBOOT 后等待设备复位落地 "
                + (REBOOT_DISCONNECT_WAIT_MS / 1000) + "s");
        long settleDeadline = SystemClock.elapsedRealtime() + REBOOT_DISCONNECT_WAIT_MS;
        while (!destroyed && SystemClock.elapsedRealtime() < settleDeadline) {
            SystemClock.sleep(500L);
        }
        requireBoundH6Device();
        runOnMainAndWait(() -> {
            deviceManager.setTemporaryReconnectSuppressed(false);
            deviceManager.connectBoundDevice();
        });
        awaitOtaCommandLink(SAFE_MODE_RECONNECT_GRACE_MS);
        refreshBoundDevice();
        refreshRuntimeState(getString(R.string.ota_direct_detail_link_ready));
    }

    @NonNull
    private Boot2VerifyResult verifyBoot2AfterReconnect() throws Exception {
        OtaPrepareResult prepareResult = null;
        String lastPrepareError = "";
        for (int attempt = 0; attempt < BOOT2_PREPARE_RETRY_MAX; attempt++) {
            try {
                if (attempt > 0) {
                    SystemClock.sleep(BOOT2_PREPARE_RETRY_MS);
                }
                prepareResult = VNTwin.prepareBoot2();
                break;
            } catch (IOException prepareError) {
                lastPrepareError = safeMessage(prepareError);
                store.appendLog("[boot2] verify PREPARE failed: " + lastPrepareError);
            }
        }
        if (prepareResult == null) {
            throw new IOException("boot2 verify PREPARE failed after reconnect: " + lastPrepareError);
        }
        if (prepareResult.status != 0x00) {
            throw new IOException("boot2 verify PREPARE returned "
                    + OtaLabels.formatOtaStatus(prepareResult.status));
        }
        OtaPrepareResult verifiedPrepare = prepareResult;
        int rapProbeCount = 0;
        if (verifiedPrepare.hasBoot2DualCapability()
                && verifiedPrepare.boot2Kind == VNTwin.BOOT2_KIND_OTHER
                && verifiedPrepare.rapBoot2Kind == VNTwin.BOOT2_KIND_NOT_CHECKED) {
            while (rapProbeCount < BOOT2_RAP_PROBE_RETRY_MAX
                    && verifiedPrepare.rapBoot2Kind == VNTwin.BOOT2_KIND_NOT_CHECKED) {
                rapProbeCount++;
                SystemClock.sleep(BOOT2_RAP_PROBE_RETRY_MS);
                try {
                    OtaPrepareResult probeResult = VNTwin.prepareBoot2();
                    if (probeResult.status == 0x00) {
                        verifiedPrepare = probeResult;
                    }
                } catch (IOException probeError) {
                    store.appendLog("[boot2] RAP probe PREPARE failed: " + safeMessage(probeError));
                }
            }
        }
        Boot2VerifyResult result = new Boot2VerifyResult();
        result.prepareResult = verifiedPrepare;
        result.rapProbeCount = rapProbeCount;
        if (verifiedPrepare.boot2Kind == VNTwin.BOOT2_KIND_OTHER
                || verifiedPrepare.boot2Kind == VNTwin.BOOT2_KIND_NOT_CHECKED) {
            if (verifiedPrepare.hasBoot2DualCapability()
                    && verifiedPrepare.boot2Kind == VNTwin.BOOT2_KIND_OTHER) {
                if (verifiedPrepare.rapBoot2Kind == VNTwin.BOOT2_KIND_NOT_CHECKED) {
                    result.verified = false;
                    result.message = "right boot2 probe is still NotChecked after reconnect.";
                    return result;
                }
                if (verifiedPrepare.rapBoot2Kind != VNTwin.BOOT2_KIND_OTHER) {
                    result.verified = false;
                    result.message = "right boot2 is not switched to the embedded version.";
                    return result;
                }
                if (verifiedPrepare.boot2Crc32 != verifiedPrepare.rapBoot2Crc32) {
                    result.verified = false;
                    result.message = "dual boot2 CRC values do not match.";
                    return result;
                }
            }
            result.verified = true;
            result.message = "boot2 verify passed after reconnect.";
            return result;
        }
        result.verified = false;
        result.message = verifiedPrepare.boot2Kind == VNTwin.BOOT2_KIND_VENDOR_DORA
                ? "device still reports vendor DORA boot2 after swap."
                : "device reports READ_FAIL after boot2 swap.";
        return result;
    }

    // ===================== 通用工具 =====================

    @NonNull
    private BluetoothDevice requireBoundH6Device() throws IOException {
        refreshBoundDevice();
        if (!deviceManager.isBound()) {
            throw new IOException(getString(R.string.ota_direct_device_not_bound));
        }
        BluetoothDevice device = deviceManager.getBoundDevice();
        if (device == null) {
            throw new IOException(getString(R.string.ota_direct_device_not_found));
        }
        if (deviceManager.getBoundDeviceModel() != Constants.DEVICE_MODEL_H6) {
            throw new IOException(getString(R.string.ota_direct_h6_only));
        }
        return device;
    }

    /**
     * 在主线程序列化执行一次设备建链/断链动作，并同步等待其返回。
     *
     * <p>SDK 的连接链路内部按“主线程创建”假设使用了无参 {@code new Handler()}（如
     * {@code BesBaseService.mMsgHandler}）。OTA 会话跑在后台线程，若直接在此发起重连会抛
     * {@code Can't create handler inside thread ... that has not called Looper.prepare()}
     * 导致重连静默失败（设备复位后的后续推进因此中断）。</p>
     */
    private void runOnMainAndWait(@NonNull Runnable action) throws Exception {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            action.run();
            return;
        }
        final AtomicReference<Exception> failure = new AtomicReference<>();
        final CountDownLatch latch = new CountDownLatch(1);
        mainHandler.post(() -> {
            try {
                action.run();
            } catch (Exception actionError) {
                failure.set(actionError);
            } finally {
                latch.countDown();
            }
        });
        if (!latch.await(MAIN_THREAD_LINK_ACTION_TIMEOUT_MS, TimeUnit.MILLISECONDS)) {
            throw new IOException("主线程建链动作超时（"
                    + MAIN_THREAD_LINK_ACTION_TIMEOUT_MS + "ms 内未返回）");
        }
        if (failure.get() != null) {
            throw failure.get();
        }
    }

    /**
     * 链路是否在位：App 级连接成功（依赖 biz 握手）**或** V3 链路握手成功（L3）。
     * OTA 期间对端不回复 biz，App 级连接态永远不为 CONNECT_SUCCESS，只能靠 L3 判定。
     */
    private boolean isOtaCommandLinkAlive() {
        return deviceManager.isDeviceConnected() || deviceManager.isLinkHandshakeReady();
    }

    private void requireOtaCommandLinkReady() throws IOException {
        requireBoundH6Device();
        if (!deviceManager.isLinkHandshakeReady()) {
            throw new IOException(getString(R.string.ota_direct_link_not_ready));
        }
    }

    /**
     * 等待 OTA 指令通道就绪：硬等 V3 链路握手（L3），到点即认为可发 OTA 指令；
     * 之后对 biz 做一段非阻塞等待——只观察、超时仅记日志，不阻塞也不判失败。
     */
    private void awaitOtaCommandLink(long timeoutMs) throws Exception {
        waitForConnectionStage(DeviceConnectionStage.HANDSHAKE_READY, timeoutMs);
        awaitBizReadySoft(BIZ_SOFT_WAIT_MS);
    }

    private void awaitBizReadySoft(long timeoutMs) {
        if (deviceManager.getDeviceConnectionStage() >= DeviceConnectionStage.BIZ_READY) {
            store.appendLog("[ota-link] biz 握手已就绪");
            return;
        }
        long deadline = SystemClock.elapsedRealtime() + timeoutMs;
        while (!destroyed && SystemClock.elapsedRealtime() < deadline) {
            if (deviceManager.getDeviceConnectionStage() >= DeviceConnectionStage.BIZ_READY) {
                store.appendLog("[ota-link] biz 握手已就绪");
                return;
            }
            SystemClock.sleep(200L);
        }
        store.appendLog("[ota-link] biz 未就绪（OTA 期属正常，不阻塞 OTA 命令）");
    }

    @NonNull
    private PreparedPackage requirePreparedPackage() throws IOException {
        OtaForGlassesStore.Snapshot snapshot = store.getSnapshot();
        if (!snapshot.packageReady || snapshot.payloadPath.isEmpty() || snapshot.signaturePath.isEmpty()) {
            throw new IOException("Package not prepared yet.");
        }
        File payloadFile = new File(snapshot.payloadPath);
        File signatureFile = new File(snapshot.signaturePath);
        if (!payloadFile.isFile()) {
            throw new IOException("Prepared payload is missing.");
        }
        if (!signatureFile.isFile()) {
            throw new IOException("Prepared signature is missing.");
        }
        PreparedPackage preparedPackage = new PreparedPackage();
        preparedPackage.preparedRoot = snapshot.preparedRootPath.isEmpty()
                ? payloadFile.getParentFile() : new File(snapshot.preparedRootPath);
        preparedPackage.payloadFile = payloadFile;
        preparedPackage.signatureFile = signatureFile;
        preparedPackage.expectedSha256 = snapshot.payloadSha256Expected;
        preparedPackage.actualSha256 = snapshot.payloadSha256Actual;
        preparedPackage.sha256File = new File(payloadFile.getAbsolutePath() + ".sha256");
        return preparedPackage;
    }

    private void ensureOtaTransferReady() throws Exception {
        requireOtaCommandLinkReady();
        if (VNTwin.getOtaChanState() != VNTwin.OTA_CHAN_STATE_READY) {
            handleCh29Connect();
        }
    }

    private void applyPrepareSnapshot(@NonNull OtaPrepareResult prepareResult) {
        cachedBoot2Kind = prepareResult.boot2Kind;
        cachedRapBoot2Kind = prepareResult.rapBoot2Kind;
        cachedBoot2DualCapable = prepareResult.hasBoot2DualCapability();
    }

    private void applyQuerySnapshot(@NonNull OtaQueryResult queryResult) {
        cachedQueryStage = queryResult.stage;
        cachedQueryBundleLen = queryResult.bundleLen;
        // 85B 档 rap_fs_mount 与 86B 档 barrier_flags 需逐帧留痕，恒记（供远程排查核对）。
        noteRapFsFrame(queryResult);
        // 「右耳数据区损坏需重烧」仅允许在「START 前预检窗」判定（见 isRapFsPrecheckWindow）。
        // 会话中/窗内任何其它 stage（3/4/5/6/7/8/10/12）出现 rap_fs bit0=0 一律不弹——
        // 窗内 RAP 自检改 raw 魔数判据，phase2 回灌期分区刚被擦除、raw 判据必然无效。
        if (isRapFsPrecheckWindow(queryResult)) {
            noteRapFsDebris(queryResult);
        }
    }

    /**
     * 「START 前预检窗」闸：
     * 仅 {@code stage=2}（SEG_UPLOADED，上传完成、未 START，设备仍在窗外、RAP 侧 stat 活测有效）
     * 且无在途 udata 回灌（{@code barrier_flags.bit2=0}）时，{@code rap_fs} 的 bit0 才是有效损坏判据。
     *
     * <p>短档无 {@code barrier_flags} 字段（{@code -1}）时按「无在途回灌」处理。</p>
     */
    private boolean isRapFsPrecheckWindow(@NonNull OtaQueryResult queryResult) {
        return queryResult.stage == VNTwin.OTA_STAGE_SEG_UPLOADED
                && (queryResult.barrierFlags < 0
                || (queryResult.barrierFlags & VNTwin.BARRIER_BIT2_UDATA_PENDING) == 0);
    }

    /**
     * QUERY 85B 档 {@code rap_fs_mount} 需逐帧记录（同一 stage 只记一行，供远程排查核对）。
     *
     * <p>取值：{@code 0x00-0xFE}=挂载态低位直接值；{@code 0xFF}=未上报哨兵（旧世代/未采，勿判全死）；
     * 短档无该字段显 {@code none}（仅会话带记录时存在，勿据静默判失败）。</p>
     */
    private void noteRapFsFrame(@NonNull OtaQueryResult queryResult) {
        if (queryResult.stage == rapFsLoggedStage) {
            return;
        }
        rapFsLoggedStage = queryResult.stage;
        String fsToken;
        if (queryResult.rapFsMount >= 0) {
            fsToken = String.format(Locale.US, "0x%02X", queryResult.rapFsMount);
        } else if (queryResult.respLen >= 85) {
            fsToken = "0xFF";
        } else {
            fsToken = "none";
        }
        String bfToken = queryResult.barrierFlags >= 0
                ? String.format(Locale.US, "0x%02X", queryResult.barrierFlags)
                : "none";
        store.appendLog("[rap-fs] rap_fs=" + fsToken + " bf=" + bfToken + " len=" + queryResult.respLen);
    }

    /**
     * 85B 档 bit0=0（{@code /jyt_c} 未挂载）→ 专属告警「右耳数据区损坏需重烧」，
     * 每会话至多一次。bit1/bit2 窗内恒 0 属设计态，不得判为损坏——只看 bit0。
     *
     * <p>调用方须先确认落在 START 前预检窗（{@link #isRapFsPrecheckWindow}）——
     * 会话中/窗内的 {@code rap_fs=0x00} 一律不得据以弹窗。</p>
     */
    private void noteRapFsDebris(@NonNull OtaQueryResult queryResult) {
        noteRapFsFrame(queryResult);
        int mask = queryResult.rapFsMount;
        if (mask < 0 || (mask & 0x01) != 0) {
            return;
        }
        if (rapFsDebrisNotified) {
            return;
        }
        rapFsDebrisNotified = true;
        store.appendLog("[rap-fs] 右耳数据区损坏需重烧（QUERY 85B rap_fs_mount=0x"
                + String.format(Locale.US, "%02X", mask)
                + " bit0=0——/jyt_c 未挂载；窗内 bit1/bit2 恒 0 属设计态，不判为损坏）");
        store.setRapFsCorrupt();
    }

    /**
     * 会话级告警复位：清页面标志与服务侧逐帧/去重记录。
     *
     * <p>该告警的语义是「每会话至多一次」，因此必须在<b>会话起点</b>（开始传输）与
     * <b>正向收尾</b>（升级完成 / 无需升级）处复位，否则标志会在进程内跨会话存活，导致
     * 升级成功后再进页面仍复弹「右耳数据区损坏」（在会话起点复位）。</p>
     */
    private void resetRapFsDebrisSession() {
        rapFsLoggedStage = -1;
        rapFsDebrisNotified = false;
        store.clearRapFsCorrupt();
    }

    /**
     * 混装包判据：解压后执行总量大于上传包体积，
     * 说明包内含远程/右耳段，执行需分 phase1/phase2 两段。
     */
    private boolean isPhase2MixedPackage(long execBytesTotal) {
        return cachedUploadedBundleBytes > 0L && execBytesTotal > cachedUploadedBundleBytes;
    }

    /**
     * 主包一致性校验（双保险）：设备自报完成时，其记录必须与本次上传的主包同源，避免把 boot2 刷写
     * 遗留的残留记录（体积仅 ~43KB、执行计划恒 0/0）误判为「主升级完成」。
     *
     * <p>双重判据：① {@code bundleLen} 必须等于本次上传的主包体积（boot2 残留为 43652B，主包为 12MB
     * 级，天然区分）；② 设备须给出非零执行计划（boot2 残留恒为 {@code exec=0/0}，真实主包执行计划必非零）。</p>
     */
    private boolean isMainPackageSettled(@NonNull OtaQueryResult queryResult) {
        if (cachedUploadedBundleBytes <= 0L) {
            store.appendLog("[ota-main] 主包一致性校验未过：本次上传主包体积未知，不据 stage 直接判完成");
            return false;
        }
        if (queryResult.bundleLen != cachedUploadedBundleBytes) {
            store.appendLog("[ota-main] 主包一致性校验未过：设备记录 bundleLen=" + queryResult.bundleLen
                    + " ≠ 本次上传主包 " + cachedUploadedBundleBytes + "（疑似 boot2 残留记录）");
            return false;
        }
        if (queryResult.execBytesTotal <= 0L) {
            store.appendLog("[ota-main] 主包一致性校验未过：执行计划为 0/0（疑似 boot2 残留记录）");
            return false;
        }
        store.appendLog("[ota-main] 主包一致性校验通过：bundleLen=" + queryResult.bundleLen
                + " 与本次上传主包一致，exec=" + queryResult.execBytesDone + "/" + queryResult.execBytesTotal);
        return true;
    }

    /**
     * stage=12（RAP_BTH_PENDING）phase1 收尾呈现：混装包此时只跑完 phase1，
     * 进度不得置 100，保留 phase1 百分比并提示待 REBOOT 后设备自动续执。
     */
    private void reportPhase1CloseOut(@NonNull OtaQueryResult queryResult) {
        if (!isPhase2MixedPackage(queryResult.execBytesTotal)) {
            store.appendLog("[ota-main] stage=12 单段包已执行完成，可直接 REBOOT 收尾");
            return;
        }
        if (queryResult.execBytesTotal > 0L && queryResult.execBytesDone < queryResult.execBytesTotal) {
            int percent = resolveUploadPercent(queryResult.execBytesDone, queryResult.execBytesTotal);
            store.updateOtaUploadProgress(percent, "phase1 " + percent + "%（挂起文件系统段待重启后续执）", true);
            store.updateStage("OTA Main", "phase1 执行完成（挂起文件系统段待重启后续执）");
            store.appendLog("[ota-main] stage=12 phase1 收尾 exec=" + queryResult.execBytesDone
                    + "/" + queryResult.execBytesTotal + "（" + percent + "%），待 REBOOT 后设备自动续执");
            return;
        }
        store.appendLog("[ota-main] stage=12 phase1 执行已满，可直接 REBOOT 收尾");
    }

    /**
     * 设备执行阶段的进度回填：仅在设备给出总执行量时折算百分比，无总量时保持既有进度（不回退、不清零）。
     *
     * <p>{@code uploadCompleted} 语义为「升级包已完整传输到设备」——进入执行阶段时该事实已成立，
     * 故固定传 true；执行百分比仅由 {@code progress} 承载（供正式页 FAILED 时区分「重试升级」与「重传」）。</p>
     */
    private void reportExecutionProgress(@NonNull OtaQueryResult queryResult) {
        long totalBytes = queryResult.execBytesTotal;
        if (totalBytes <= 0L) {
            return;
        }
        long doneBytes = Math.max(0L, Math.min(queryResult.execBytesDone, totalBytes));
        store.updateOtaUploadProgress(
                resolveUploadPercent(doneBytes, totalBytes),
                "device executing\nbytes=" + doneBytes + "/" + totalBytes
                        + "\nprogress=" + resolveUploadPercent(doneBytes, totalBytes) + "%",
                true);
        updateNotificationContent(buildNotificationText());
    }

    private int resolveUploadPercent(long writtenBytes, long totalBytes) {
        if (totalBytes <= 0L) {
            return 0;
        }
        return (int) Math.max(0L, Math.min(100L, (writtenBytes * 100L) / totalBytes));
    }

    @NonNull
    private String buildOtaUploadProgressText(long writtenBytes, long totalBytes, boolean uploadCompleted) {
        String prefix = uploadCompleted ? "upload completed" : "uploading package";
        return prefix
                + "\nbytes=" + writtenBytes + "/" + totalBytes
                + "\nprogress=" + resolveUploadPercent(writtenBytes, totalBytes) + "%";
    }

    private boolean isMainStage10AbortClearFamily(int lastError) {
        return lastError == 0xDEAD0003
                || lastError == 0xDEAD0005
                || lastError == 0xDEAD0006;
    }

    private boolean isMainStage10ManualTerminal(int lastError) {
        return lastError == 0xDEAD0001;
    }

    private boolean isMainStage10BootConverged(int lastError) {
        return lastError == 0xDEAD0002;
    }

    private boolean isMainStage10RightFsCorrupted(int lastError) {
        return lastError == 0xDEAD0007;
    }

    private boolean isMainStage10UploadValidationFamily(int lastError) {
        long unsignedError = Integer.toUnsignedLong(lastError);
        return (unsignedError & 0xFFFFFF00L) == 0x80000100L
                || unsignedError == 0x1L
                || unsignedError == 0x2L
                || unsignedError == 0x4L;
    }

    private void refreshRuntimeState(@NonNull String detail) {
        int stage = deviceManager.getDeviceConnectionStage();
        boolean linkConnected = isOtaCommandLinkAlive();
        boolean handshakeReady = deviceManager.isLinkHandshakeReady();
        boolean bizReady = stage >= DeviceConnectionStage.BIZ_READY;
        store.updateLinkState(stage, linkConnected, handshakeReady, bizReady, detail);
    }

    @SuppressLint("MissingPermission")
    private void refreshBoundDevice() {
        BluetoothDevice device = deviceManager.getBoundDevice();
        if (device == null) {
            return;
        }
        String name = device.getName();
        if (name == null || name.isEmpty()) {
            name = "(unknown)";
        }
        store.setBoundDevice(name, device.getAddress());
    }

    /** 当前绑定设备的序列号；未绑定或尚未取到设备信息时返回空白串。 */
    @NonNull
    private String boundDeviceSn() {
        VNDeviceInfo deviceInfo = deviceManager.getDeviceInfo();
        String sn = deviceInfo == null ? null : deviceInfo.getSn();
        return sn == null ? "" : sn;
    }

    /** 登记本次升级会话为「未收尾」（按设备序列号持久化，App 重启后据此重新探测）。 */
    private void markUpgradePending(@Nullable String packagePath) {
        markUpgradePending(packagePath, otaFwTo);
    }

    private void markUpgradePending(@Nullable String packagePath, @NonNull String fwToVersion) {
        String sn = boundDeviceSn();
        if (sn.isEmpty()) {
            return;
        }
        String path = packagePath;
        if (path == null || path.trim().isEmpty()) {
            path = store.getSnapshot().inputPackagePath;
        }
        if (path == null || path.trim().isEmpty()) {
            // 进程重启后内存态 inputPackagePath 已丢：回落到「静默就绪」已落盘的暂存包路径，
            // 避免落盘空路径导致恢复时提示「升级包已失效」而无法继续。
            path = OtaForGlassesStore.getSilentReadyPackagePath(sn);
        }
        if (path == null || path.trim().isEmpty()) {
            store.appendLog("[ota-pkg] 未收尾登记无可用的升级包路径（packagePath/inputPackagePath/静默暂存路径均为空），恢复时将提示需重新下载");
        }
        OtaForGlassesStore.markUpgradePending(sn, path == null ? "" : path, fwToVersion);
    }

    /**
     * 登记「本次已上传主包体积」：同时更新内存态并落盘。
     *
     * <p>该值是主包一致性校验（{@link #isMainPackageSettled}）的唯一依据，设备侧只回报 bundleLen、
     * 无法自证属于本次包，故必须落盘以跨进程存活；否则进程重启后校验无据，收尾窗会一直等待导致卡在 100%。</p>
     */
    private void registerUploadedBundleBytes(long bundleBytes) {
        cachedUploadedBundleBytes = bundleBytes;
        OtaForGlassesStore.markPendingBundleBytes(boundDeviceSn(), bundleBytes);
    }

    /**
     * 恢复「本次已上传主包体积」：内存态缺失时自持久化记录读回。
     *
     * <p>用于「静默就绪后手动点升级」（{@link #handleStartDirect} 直接发 START，不经过传输/前置核对，
     * 不会重新赋值）等跨进程场景，避免收尾判定因体积未知而永久无法通过。</p>
     */
    private void restoreUploadedBundleBytesIfNeeded() {
        if (cachedUploadedBundleBytes > 0L) {
            return;
        }
        long persisted = OtaForGlassesStore.getPendingBundleBytes(boundDeviceSn());
        if (persisted > 0L) {
            cachedUploadedBundleBytes = persisted;
            store.appendLog("[ota-main] 本次上传主包体积自持久化记录恢复：" + persisted + "B");
        } else {
            store.appendLog("[ota-main] 本次上传主包体积持久化记录为空，无法恢复（一致性校验将不接受据 stage 直接判完成）");
        }
    }

    /**
     * 探测设备侧是否仍存在未收尾的升级会话（App 重启后由页面在链路就绪时发起）。
     *
     * <p>判据从严：只有 QUERY 明确回报「非空闲」才认定存在未收尾会话并提示继续；
     * 无有效回帧（旧固件不支持 SPP OTA，或设备正处在复位静默期）一律不作判定，
     * 保留本地记录等待下一次探测。</p>
     */
    private void handleProbeResume() {
        String sn = boundDeviceSn();
        if (sn.isEmpty() || !OtaForGlassesStore.isUpgradePending(sn)) {
            return;
        }
        if (isDirectSessionActive()) {
            // 本次会话仍在推进（例如用户中途退出页面、升级仍在后台继续）：
            // 任务本就在跑、无需提示「继续」，且并行 QUERY 会与流程自身争夺同一条指令通道，故跳过探测。
            store.appendLog("[ota-main] 探测未收尾升级：本次升级会话仍在推进，跳过探测");
            return;
        }
        if (!deviceManager.isLinkHandshakeReady()) {
            // 冷启动后链路尚未握手：OTA 只依赖链路握手（L3），故这里等待指令通道就绪后再查询。
            store.appendLog("[ota-main] 探测未收尾升级：指令通道未就绪，等待最长 "
                    + (CONNECT_TIMEOUT_MS / 1000) + "s");
            try {
                waitForConnectionStage(DeviceConnectionStage.HANDSHAKE_READY, CONNECT_TIMEOUT_MS);
            } catch (Exception linkError) {
                store.appendLog("[ota-main] 探测未收尾升级：指令通道始终未就绪，跳过本次探测");
                return;
            }
        }
        store.appendLog("[ota-main] 探测未收尾升级会话 sn=" + sn);

        // 版本一致性核对：云端最新版本名须与本次登记的目标版本名一致，才提示继续升级。
        // 旧记录/手动流程未记录版本名时跳过本核对，沿用原有设备侧判定。
        String pendingFwTo = OtaForGlassesStore.getPendingFwToVersion(sn);
        if (!TextUtils.isEmpty(pendingFwTo)) {
            CloudLatestFw cloudFw = fetchCloudLatestDirectFw();
            if (cloudFw == null) {
                // 联网未取到有效响应：保守不作判定，保留本地记录等下次探测，不误清。
                store.appendLog("[ota-main] 探测：云端版本核对无有效响应，保留记录待下次探测");
                return;
            }
            if (!cloudFw.hasDirectPackage) {
                store.appendLog("[ota-main] 探测：云端已无直连升级包，清除未收尾记录");
                discardPendingUpgrade(sn);
                return;
            }
            if (!pendingFwTo.equals(cloudFw.verName)) {
                store.appendLog("[ota-main] 探测：云端版本 " + cloudFw.verName
                        + " 与记录版本 " + pendingFwTo + " 不一致，清除未收尾记录");
                discardPendingUpgrade(sn);
                return;
            }
            store.appendLog("[ota-main] 探测：云端版本 " + cloudFw.verName + " 与记录一致");
        }

        OtaQueryResult queryResult = tryQueryOtaOnce();
        if (queryResult == null) {
            store.appendLog("[ota-main] 探测未收尾升级：QUERY 无有效回帧，不作判定");
            return;
        }
        if (queryResult.stage == VNTwin.OTA_STAGE_IDLE) {
            store.appendLog("[ota-main] 探测未收尾升级：设备已空闲，清除本地记录");
            OtaForGlassesStore.clearUpgradePending(sn);
            store.clearResumeDetected();
            return;
        }
        if (queryResult.stage == VNTwin.OTA_STAGE_SEG_UPLOAD
                || queryResult.stage == VNTwin.OTA_STAGE_SEG_UPLOADED) {
            // 需求 2.6：传输类阶段（上传中/待收尾）不弹「升级未完成」框——其语义是「传输已完成、待升级」，
            // 且 App 异常断开重连后常回落到该阶段，此时弹框会让用户莫名。仅保留升级入口/红点，不弹框。
            store.appendLog("[ota-main] 探测未收尾升级：设备停在传输类阶段 stage="
                    + OtaLabels.formatOtaStage(queryResult.stage) + "，不弹「升级未完成」框");
            store.clearResumeDetected();
            return;
        }
        store.appendLog("[ota-main] 探测未收尾升级：确认存在未收尾会话 stage="
                + OtaLabels.formatOtaStage(queryResult.stage));
        store.setResumeDetected(OtaForGlassesStore.getPendingPackagePath(sn));
    }

    /** 云端最新直连升级信息（探测核对用）。 */
    private static class CloudLatestFw {
        boolean hasDirectPackage;
        @NonNull
        String verName = "";
    }

    /**
     * 同步拉取云端最新直连升级信息。
     *
     * @return 云端版本信息；设备信息缺失 / 请求失败 / 解析失败 / 超时返回 {@code null}，
     * 调用方按「无法判定」保守保留记录。
     */
    @Nullable
    private CloudLatestFw fetchCloudLatestDirectFw() {
        VNDeviceInfo deviceInfo = deviceManager.getDeviceInfo();
        if (deviceInfo == null) {
            return null;
        }

        // TODO backend service: 拉取云端最新版本
        CloudLatestFw latestFw = new CloudLatestFw();
        return latestFw;
    }

    /** 版本核对不一致 / 云端无包：清除未收尾记录与本地已备升级包快照，不弹恢复提示。 */
    private void discardPendingUpgrade(@NonNull String sn) {
        OtaForGlassesStore.clearUpgradePending(sn);
        store.clearResumeDetected();
        store.clearPreparedPackage(getString(R.string.ota_direct_detail_package_released));
    }

    /**
     * 正式直连升级会话是否仍在推进（准备 / 传输 / 升级 / 设备侧收尾，或执行窗轮询进行中）。
     *
     * <p>会话推进期间不发起未收尾探测：任务本就在跑、无需提示「继续」，
     * 且探测的 QUERY 会与流程自身争夺同一条指令通道。
     * 「待升级」（包已上传、等用户点升级）不在其列——该态下后台无推进动作，
     * 探测既无冲突，也能顺势引导用户回来续走。</p>
     */
    private boolean isDirectSessionActive() {
        int phase = store.getSnapshot().directPhase;
        return phase == OtaForGlassesStore.DIRECT_PHASE_PREPARING
                || phase == OtaForGlassesStore.DIRECT_PHASE_TRANSFERRING
                || phase == OtaForGlassesStore.DIRECT_PHASE_UPGRADING
                || phase == OtaForGlassesStore.DIRECT_PHASE_FINALIZING
                || stagePollingActive;
    }

    private void waitForConnectionStage(int targetStage, long timeoutMs) throws Exception {
        long deadline = SystemClock.elapsedRealtime() + timeoutMs;
        int lastStage = -1;
        while (!destroyed && SystemClock.elapsedRealtime() < deadline) {
            int currentStage = deviceManager.getDeviceConnectionStage();
            if (currentStage != lastStage) {
                lastStage = currentStage;
                store.appendLog("[ota-link] 链路阶段：" + linkStageText(currentStage));
            }
            if (currentStage >= targetStage) {
                return;
            }
            SystemClock.sleep(200L);
        }
        throw new IOException(getString(R.string.ota_err_timeout));
    }

    private void waitForDisconnected(long timeoutMs) throws Exception {
        long deadline = SystemClock.elapsedRealtime() + timeoutMs;
        while (!destroyed && SystemClock.elapsedRealtime() < deadline) {
            if (!deviceManager.isDeviceConnected()) {
                return;
            }
            SystemClock.sleep(200L);
        }
        throw new IOException(getString(R.string.ota_err_timeout));
    }

    private void waitForOtaChanState(int targetState, long timeoutMs) throws Exception {
        long deadline = SystemClock.elapsedRealtime() + timeoutMs;
        while (!destroyed && SystemClock.elapsedRealtime() < deadline) {
            int state = VNTwin.getOtaChanState();
            if (state == targetState) {
                return;
            }
            if (state == VNTwin.OTA_CHAN_STATE_ERROR) {
                throw new IOException(getString(R.string.ota_err_unknown));
            }
            SystemClock.sleep(150L);
        }
        throw new IOException(getString(R.string.ota_err_timeout));
    }

    @NonNull
    private PreparedPackage preparePackage(@NonNull File input) throws Exception {
        if (!input.exists()) {
            throw new IOException(getString(R.string.ota_firmware_file_unavailable) + input.getAbsolutePath());
        }
        if (input.isDirectory()) {
            return buildPreparedPackageFromDirectory(input);
        }
        if (looksLikePreparedPayload(input)) {
            return buildPreparedPackage(
                    input.getParentFile() == null ? input.getAbsoluteFile().getParentFile() : input.getParentFile(),
                    input,
                    new File(input.getAbsolutePath() + ".sha256"),
                    new File(input.getAbsolutePath() + ".sig"));
        }
        return extractAndBuildPreparedPackage(input);
    }

    @NonNull
    private PreparedPackage extractAndBuildPreparedPackage(@NonNull File archiveFile) throws Exception {
        File prepareRoot = new File(getFilesDir(), "ota/direct/prepare/" + System.currentTimeMillis());
        File stagingDir = new File(prepareRoot, "incoming.staging");
        File readyDir = new File(prepareRoot, "ready");
        deleteRecursively(prepareRoot);
        if (!stagingDir.mkdirs()) {
            throw new IOException(getString(R.string.ota_failed_to_create_work_dir));
        }
        extractSevenZip(archiveFile, stagingDir);
        PreparedPackage stagingPackage = buildPreparedPackageFromDirectory(stagingDir);
        if (readyDir.exists()) {
            deleteRecursively(readyDir);
        }
        if (!stagingDir.renameTo(readyDir)) {
            throw new IOException(getString(R.string.ota_direct_publish_failed));
        }
        return buildPreparedPackage(
                readyDir,
                new File(readyDir, relativeToRoot(stagingPackage.payloadFile, stagingDir)),
                new File(readyDir, relativeToRoot(stagingPackage.sha256File, stagingDir)),
                new File(readyDir, relativeToRoot(stagingPackage.signatureFile, stagingDir)));
    }

    @NonNull
    private PreparedPackage buildPreparedPackageFromDirectory(@NonNull File directory) throws Exception {
        File payloadFile = findPreparedComponent(directory, "payload.7z", ".7z");
        File sha256File = findPreparedComponent(directory, "payload.7z.sha256", ".7z.sha256");
        File signatureFile = findPreparedComponent(directory, "payload.7z.sig", ".7z.sig");
        return buildPreparedPackage(directory, payloadFile, sha256File, signatureFile);
    }

    @NonNull
    private PreparedPackage buildPreparedPackage(@Nullable File preparedRoot,
                                                 @NonNull File payloadFile,
                                                 @NonNull File sha256File,
                                                 @NonNull File signatureFile) throws Exception {
        if (preparedRoot == null) {
            preparedRoot = payloadFile.getParentFile();
        }
        if (preparedRoot == null) {
            throw new IOException(getString(R.string.ota_direct_invalid_prepared_package));
        }
        if (!payloadFile.isFile()) {
            throw new IOException(getString(R.string.ota_direct_missing_payload));
        }
        if (!sha256File.isFile()) {
            throw new IOException(getString(R.string.ota_direct_missing_sha256));
        }
        if (!signatureFile.isFile()) {
            throw new IOException(getString(R.string.ota_direct_missing_signature));
        }
        String expectedSha256 = readExpectedSha256(sha256File);
        String actualSha256 = computeSha256(payloadFile);
        if (!expectedSha256.equalsIgnoreCase(actualSha256)) {
            throw new IOException(getString(R.string.ota_direct_sha_mismatch));
        }
        PreparedPackage preparedPackage = new PreparedPackage();
        preparedPackage.preparedRoot = preparedRoot;
        preparedPackage.payloadFile = payloadFile;
        preparedPackage.sha256File = sha256File;
        preparedPackage.signatureFile = signatureFile;
        preparedPackage.expectedSha256 = expectedSha256;
        preparedPackage.actualSha256 = actualSha256;
        return preparedPackage;
    }

    @NonNull
    private File findPreparedComponent(@NonNull File root,
                                       @NonNull String preferredName,
                                       @NonNull String suffix) throws IOException {
        List<File> preferredMatches = new ArrayList<>();
        List<File> fallbackMatches = new ArrayList<>();
        collectPreparedComponents(root, preferredName, suffix, preferredMatches, fallbackMatches);
        if (preferredMatches.size() == 1) {
            return preferredMatches.get(0);
        }
        if (preferredMatches.size() > 1) {
            throw new IOException(getString(R.string.ota_direct_duplicate_component, preferredName));
        }
        if (fallbackMatches.size() == 1) {
            return fallbackMatches.get(0);
        }
        if (fallbackMatches.size() > 1) {
            throw new IOException(getString(R.string.ota_direct_duplicate_component, suffix));
        }
        throw new IOException(getString(R.string.ota_direct_missing_component, preferredName));
    }

    private void collectPreparedComponents(@NonNull File current,
                                           @NonNull String preferredName,
                                           @NonNull String suffix,
                                           @NonNull List<File> preferredMatches,
                                           @NonNull List<File> fallbackMatches) {
        File[] children = current.listFiles();
        if (children == null) {
            return;
        }
        for (File child : children) {
            if (child.isDirectory()) {
                collectPreparedComponents(child, preferredName, suffix, preferredMatches, fallbackMatches);
                continue;
            }
            String name = child.getName().toLowerCase(Locale.US);
            if (name.equals(preferredName.toLowerCase(Locale.US))) {
                preferredMatches.add(child);
            } else if (name.endsWith(suffix.toLowerCase(Locale.US))) {
                fallbackMatches.add(child);
            }
        }
    }

    private boolean looksLikePreparedPayload(@NonNull File input) {
        if (!input.isFile()) {
            return false;
        }
        String name = input.getName().toLowerCase(Locale.US);
        if (!name.endsWith(".7z") || name.endsWith(".7z.sha256") || name.endsWith(".7z.sig")) {
            return false;
        }
        File sha256File = new File(input.getAbsolutePath() + ".sha256");
        File signatureFile = new File(input.getAbsolutePath() + ".sig");
        return sha256File.isFile() && signatureFile.isFile();
    }

    private void extractSevenZip(@NonNull File archiveFile, @NonNull File outputDir) throws IOException {
        byte[] buffer = new byte[64 * 1024];
        try (SevenZFile sevenZFile = new SevenZFile(archiveFile)) {
            SevenZArchiveEntry entry;
            while ((entry = sevenZFile.getNextEntry()) != null) {
                if (entry.isDirectory()) {
                    File entryDir = resolveArchiveEntry(outputDir, entry.getName());
                    if (!entryDir.isDirectory() && !entryDir.mkdirs()) {
                        throw new IOException(getString(R.string.ota_direct_extract_failed));
                    }
                    continue;
                }
                File destination = resolveArchiveEntry(outputDir, entry.getName());
                File parent = destination.getParentFile();
                if (parent != null && !parent.isDirectory() && !parent.mkdirs()) {
                    throw new IOException(getString(R.string.ota_direct_extract_failed));
                }
                try (FileOutputStream outputStream = new FileOutputStream(destination, false)) {
                    int read;
                    while ((read = sevenZFile.read(buffer, 0, buffer.length)) > 0) {
                        outputStream.write(buffer, 0, read);
                    }
                    outputStream.getFD().sync();
                }
            }
        }
    }

    @NonNull
    private File resolveArchiveEntry(@NonNull File rootDir, @NonNull String entryName) throws IOException {
        File destination = new File(rootDir, entryName);
        String rootPath = rootDir.getCanonicalPath() + File.separator;
        String destinationPath = destination.getCanonicalPath();
        if (!destinationPath.startsWith(rootPath)) {
            throw new IOException(getString(R.string.ota_direct_illegal_entry));
        }
        return destination;
    }

    @NonNull
    private String readExpectedSha256(@NonNull File sha256File) throws Exception {
        byte[] bytes = readAllBytes(sha256File, 4096);
        String text = new String(bytes, StandardCharsets.UTF_8).trim();
        Matcher matcher = Pattern.compile("([A-Fa-f0-9]{64})").matcher(text);
        if (!matcher.find()) {
            throw new IOException(getString(R.string.ota_direct_invalid_sha256));
        }
        return matcher.group(1).toLowerCase(Locale.US);
    }

    @NonNull
    private String computeSha256(@NonNull File file) throws Exception {
        return bytesToHex(computeDigest(file, "SHA-256"));
    }

    @NonNull
    private byte[] computeDigest(@NonNull File file, @NonNull String algorithm) throws Exception {
        MessageDigest digest = MessageDigest.getInstance(algorithm);
        byte[] buffer = new byte[64 * 1024];
        try (FileInputStream inputStream = new FileInputStream(file)) {
            int read;
            while ((read = inputStream.read(buffer)) != -1) {
                digest.update(buffer, 0, read);
            }
        }
        return digest.digest();
    }

    @NonNull
    private byte[] computeDigestBytes(@NonNull byte[] data, @NonNull String algorithm) throws Exception {
        return MessageDigest.getInstance(algorithm).digest(data);
    }

    /** 阶段集合字面量：用于 {@link #pollOtaStage} 的 continue/terminal/fail 三集。 */
    @NonNull
    private static Set<Integer> stageSet(int... stages) {
        Set<Integer> result = new HashSet<>();
        for (int stage : stages) {
            result.add(stage);
        }
        return result;
    }

    @NonNull
    private byte[] readFileBytes(@NonNull File file) throws IOException {
        long length = file.length();
        if (length > Integer.MAX_VALUE) {
            throw new IOException("File is too large to read into memory.");
        }
        return readAllBytes(file, (int) Math.max(length, 0L));
    }

    @NonNull
    private byte[] readAssetBytes(@NonNull String assetPath) throws IOException {
        try (InputStream inputStream = getAssets().open(assetPath);
             ByteArrayOutputStream outputStream = new ByteArrayOutputStream()) {
            byte[] buffer = new byte[8192];
            int read;
            while ((read = inputStream.read(buffer)) != -1) {
                outputStream.write(buffer, 0, read);
            }
            return outputStream.toByteArray();
        }
    }

    @NonNull
    private byte[] readAllBytes(@NonNull File file, int maxBytes) throws IOException {
        int size = (int) Math.min(Math.max(file.length(), 0L), maxBytes);
        byte[] buffer = new byte[size];
        try (FileInputStream inputStream = new FileInputStream(file)) {
            int offset = 0;
            while (offset < size) {
                int read = inputStream.read(buffer, offset, size - offset);
                if (read < 0) {
                    break;
                }
                offset += read;
            }
            if (offset == size) {
                return buffer;
            }
            byte[] actual = new byte[offset];
            System.arraycopy(buffer, 0, actual, 0, offset);
            return actual;
        }
    }

    @NonNull
    private String bytesToHex(@NonNull byte[] data) {
        StringBuilder builder = new StringBuilder(data.length * 2);
        for (byte b : data) {
            builder.append(Character.forDigit((b >> 4) & 0x0F, 16));
            builder.append(Character.forDigit(b & 0x0F, 16));
        }
        return builder.toString();
    }

    @NonNull
    private String toHexPreview(@Nullable byte[] data, int maxBytes) {
        if (data == null || data.length == 0) {
            return "(empty)";
        }
        int take = Math.min(maxBytes, data.length);
        StringBuilder builder = new StringBuilder(take * 3 + 16);
        for (int i = 0; i < take; i++) {
            if (i > 0) {
                builder.append(' ');
            }
            int value = data[i] & 0xFF;
            builder.append(Character.forDigit((value >> 4) & 0x0F, 16));
            builder.append(Character.forDigit(value & 0x0F, 16));
        }
        if (take < data.length) {
            builder.append(" ...");
        }
        return builder.toString();
    }

    @NonNull
    private String relativeToRoot(@NonNull File file, @NonNull File root) {
        String rootPath = root.getAbsolutePath();
        String filePath = file.getAbsolutePath();
        if (filePath.startsWith(rootPath)) {
            String relative = filePath.substring(rootPath.length());
            if (relative.startsWith(File.separator)) {
                return relative.substring(1);
            }
            return relative;
        }
        return file.getName();
    }

    private void deleteRecursively(@Nullable File target) {
        if (target == null || !target.exists()) {
            return;
        }
        if (target.isDirectory()) {
            File[] children = target.listFiles();
            if (children != null) {
                for (File child : children) {
                    deleteRecursively(child);
                }
            }
        }
        //noinspection ResultOfMethodCallIgnored
        target.delete();
    }

    private void ensureForeground(@NonNull String contentText) {
        PendingIntent pendingIntent = buildContentPendingIntent(0);
        ensureProgressChannel();
        // 新一轮在途作业开始：清掉上一次遗留的失败结果通知，避免旧结论误导。
        if (notificationManager != null) {
            notificationManager.cancel(RESULT_NOTIFICATION_ID);
        }
        notificationBuilder = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                ? new NotificationCompat.Builder(this, NOTIFICATION_CHANNEL_ID)
                : new NotificationCompat.Builder(this);
        notificationBuilder.setContentTitle(getString(R.string.ota_direct_notification_title));
        notificationBuilder.setSmallIcon(R.mipmap.ic_launcher);
        notificationBuilder.setOngoing(true);
        notificationBuilder.setContentIntent(pendingIntent);
        // 新建的 builder 必须写入一次内容：先复位去重基线，避免被上一轮的值判为「无变化」。
        lastNotificationText = "";
        lastNotificationPercent = Integer.MIN_VALUE;
        // 新会话开始：允许该会话再次发终态收尾通知。
        lastTerminalNotifiedPhase = Integer.MIN_VALUE;
        applyNotificationContent(contentText, notificationBuilder);
        Notification notification = notificationBuilder.build();
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(FOREGROUND_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE);
        } else {
            startForeground(FOREGROUND_ID, notification);
        }
    }

    /**
     * 更新前台通知文案/进度。
     *
     * <p>仅在确有在途作业（前台通知已挂）时生效：无在途会话时一律不改通知，避免通知栏残留
     * 「空闲/失败」这类与实际进度无关的条目。文案与进度均无变化时不重复 notify。</p>
     */
    private void updateNotificationContent(@NonNull String contentText) {
        if (notificationBuilder == null || notificationManager == null) {
            return;
        }
        int phase = store.getSnapshot().directPhase;
        if (phase == OtaForGlassesStore.DIRECT_PHASE_DONE
                || phase == OtaForGlassesStore.DIRECT_PHASE_ALREADY_LATEST) {
            // 成功终态后一律不允许再挂/更新前台进度通知：否则任何一次迟到的状态刷新
            // （页面 onResume 的状态刷新等）都会把「升级完成」重新挂成常驻通知。
            detachForegroundNotification();
            return;
        }
        if (!applyNotificationContent(contentText, notificationBuilder)) {
            return;
        }
        notificationBuilder.setOngoing(true);
        notificationManager.notify(FOREGROUND_ID, notificationBuilder.build());
    }

    /**
     * 依据当前阶段与进度写入通知文案与进度条（文案里不出现内部阶段标签/boot2 等细节）。
     *
     * @return true 表示文案或进度相对上次确有变化（调用方据此决定是否真正 notify）。
     */
    private boolean applyNotificationContent(@NonNull String stageText,
                                             @NonNull NotificationCompat.Builder builder) {
        int percent = buildNotificationProgressPercent();
        String text = percent >= 0
                ? getString(R.string.ota_notif_subtitle_with_percent, stageText, percent)
                : stageText;
        boolean changed = !text.equals(lastNotificationText) || percent != lastNotificationPercent;
        lastNotificationText = text;
        lastNotificationPercent = percent;
        builder.setContentText(text);
        if (percent >= 0) {
            builder.setProgress(100, percent, false);
        } else {
            builder.setProgress(0, 0, false);
        }
        return changed;
    }

    /** 当前阶段是否有百分比进度：仅「下载/传输/升级」三个阶段有，其余隐藏进度条（返回 -1）。 */
    private int buildNotificationProgressPercent() {
        OtaForGlassesStore.Snapshot snapshot = store.getSnapshot();
        switch (snapshot.directPhase) {
            case OtaForGlassesStore.DIRECT_PHASE_DOWNLOADING:
            case OtaForGlassesStore.DIRECT_PHASE_TRANSFERRING:
            case OtaForGlassesStore.DIRECT_PHASE_UPGRADING:
                return snapshot.otaUploadProgress;
            default:
                return -1;
        }
    }

    private void ensureProgressChannel() {
        if (notificationManager == null || Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
            return;
        }
        if (notificationManager.getNotificationChannel(NOTIFICATION_CHANNEL_ID) == null) {
            NotificationChannel channel = new NotificationChannel(
                    NOTIFICATION_CHANNEL_ID,
                    getString(R.string.ota_direct_notification_channel),
                    NotificationManager.IMPORTANCE_LOW);
            notificationManager.createNotificationChannel(channel);
        }
    }

    private void ensureResultChannel() {
        if (notificationManager == null || Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
            return;
        }
        if (notificationManager.getNotificationChannel(RESULT_CHANNEL_ID) == null) {
            NotificationChannel channel = new NotificationChannel(
                    RESULT_CHANNEL_ID,
                    getString(R.string.ota_notif_result_channel),
                    NotificationManager.IMPORTANCE_DEFAULT);
            notificationManager.createNotificationChannel(channel);
        }
    }

    /** 通知点击语义 = 「回到当前升级会话的页面」：复用已有实例、带到前台，不带业务 extra。 */
    private PendingIntent buildContentPendingIntent(int requestCode) {
        Intent activityIntent = new Intent(this, OtaForGlassesActivity.class);
        activityIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                | Intent.FLAG_ACTIVITY_CLEAR_TOP
                | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        return PendingIntent.getActivity(
                this,
                requestCode,
                activityIntent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    /**
     * 失败结果通知：普通（可清除、点击即消）通知，走独立结果渠道，让用户离开页面后仍能感知失败，
     * 点击回到页面重试。仅在非静默失败时发。
     */
    private void postResultNotification() {
        if (notificationManager == null) {
            return;
        }
        ensureResultChannel();
        String guide = store.getSnapshot().otaFailureGuide;
        CharSequence text = TextUtils.isEmpty(guide) ? getString(R.string.ota_notif_failed) : guide;
        NotificationCompat.Builder builder = new NotificationCompat.Builder(this, RESULT_CHANNEL_ID)
                .setContentTitle(getString(R.string.ota_direct_notification_title))
                .setContentText(text)
                .setStyle(new NotificationCompat.BigTextStyle().bigText(text))
                .setSmallIcon(R.mipmap.ic_launcher)
                .setAutoCancel(true)
                .setOngoing(false)
                .setContentIntent(buildContentPendingIntent(1));
        notificationManager.notify(RESULT_NOTIFICATION_ID, builder.build());
    }

    /**
     * 静默流程被前置校验/电量门槛拦截、未实际下载传输时，撤掉前台通知，不在通知栏残留；
     * 下次真正需要展示通知时由 ensureForeground 重新挂载。
     */
    private void detachForegroundNotification() {
        try {
            // true：移除前台服务并连带撤掉通知
            stopForeground(true);
            if (notificationManager != null) {
                // 前台进度通知与上一次的失败结果通知一并撤掉：避免成功收尾后通知栏残留无关条目。
                // 失败结果通知在 settleNotificationOnTerminal 中于本方法之后（主线程）重新发出，不受影响。
                notificationManager.cancel(FOREGROUND_ID);
                notificationManager.cancel(RESULT_NOTIFICATION_ID);
            }
        } catch (Throwable ignore) {
        }
        notificationBuilder = null;
        lastNotificationText = "";
        lastNotificationPercent = Integer.MIN_VALUE;
    }

    /**
     * 恢复弹窗进入固件页：撤掉静默阶段遗留的前台通知。
     * 下载 / 准备 / 传输 / 升级 / 收尾等在途干活态保留通知，避免误撤保活通知。
     */
    private void handleDetachNotification() {
        int phase = store.getSnapshot().directPhase;
        boolean inProgress = phase == OtaForGlassesStore.DIRECT_PHASE_PREPARING
                || phase == OtaForGlassesStore.DIRECT_PHASE_DOWNLOADING
                || phase == OtaForGlassesStore.DIRECT_PHASE_TRANSFERRING
                || phase == OtaForGlassesStore.DIRECT_PHASE_UPGRADING
                || phase == OtaForGlassesStore.DIRECT_PHASE_FINALIZING
                || stagePollingActive;
        if (inProgress) {
            store.appendLog("[ota-notif] 在途阶段 phase=" + phase + "，保留前台通知");
            return;
        }
        store.appendLog("[ota-notif] 恢复入口进入固件页，撤掉静默遗留通知 phase=" + phase);
        detachForegroundNotification();
    }

    /**
     * 拉起前台通知瞬间的初始文案：按「该动作将进入的阶段」给出，避免挂起瞬间闪出与任务无关的旧文案。
     * 静默准备从「获取升级包」开始；外部包传输先进入「设备预处理」；升级直达「设备升级中」。
     * 全程不出现「上传/下载」及 boot2 等内部字样。
     */
    @NonNull
    private String initialNotificationTextFor(@NonNull String action) {
        switch (action) {
            case ACTION_OTA_START_DIRECT:
                return getString(R.string.ota_notif_stage_upgrading);
            case ACTION_OTA_TRANSFER_EXTERNAL:
                return getString(R.string.ota_notif_stage_device_preparing);
            case ACTION_SILENT_PREPARE:
            default:
                return getString(R.string.ota_notif_stage_fetching_pkg);
        }
    }

    /**
     * 通知文案：全部面向用户，按直连升级阶段（{@code DIRECT_PHASE_*}）给出，不出现任何内部
     * 阶段标签（OTA Main/OTA Command/BOOT2 等），也不出现「上传/下载」与 boot2 字样。
     */
    @NonNull
    private String buildNotificationText() {
        OtaForGlassesStore.Snapshot snapshot = store.getSnapshot();
        switch (snapshot.directPhase) {
            case OtaForGlassesStore.DIRECT_PHASE_DOWNLOADING:
                return getString(R.string.ota_notif_stage_fetching_pkg);
            case OtaForGlassesStore.DIRECT_PHASE_PREPARING:
                return getString(R.string.ota_notif_stage_device_preparing);
            case OtaForGlassesStore.DIRECT_PHASE_TRANSFERRING:
                return getString(R.string.ota_notif_stage_transferring);
            case OtaForGlassesStore.DIRECT_PHASE_TRANSFER_DONE:
                return getString(R.string.ota_direct_stage_transfer_done);
            case OtaForGlassesStore.DIRECT_PHASE_UPGRADING:
                return getString(R.string.ota_notif_stage_upgrading);
            case OtaForGlassesStore.DIRECT_PHASE_FINALIZING:
                return getString(R.string.ota_direct_stage_finalizing);
            case OtaForGlassesStore.DIRECT_PHASE_DONE:
                return getString(R.string.ota_notif_completed);
            case OtaForGlassesStore.DIRECT_PHASE_ALREADY_LATEST:
                return getString(R.string.ota_direct_stage_already_latest);
            case OtaForGlassesStore.DIRECT_PHASE_FAILED:
                return getString(R.string.ota_notif_failed);
            default:
                break;
        }
        // 兜底：按链路就绪态给通用可读描述；不暴露内部阶段标签。
        if (snapshot.linkConnected && snapshot.handshakeReady) {
            return getString(R.string.ota_direct_notification_link_ready);
        }
        return getString(R.string.ota_notif_idle);
    }

    @NonNull
    private String simpleActionName(@NonNull String action) {
        int idx = action.lastIndexOf('.');
        return idx >= 0 ? action.substring(idx + 1) : action;
    }

    @NonNull
    private String safeMessage(@Nullable Throwable throwable) {
        if (throwable == null) {
            return "";
        }
        String message = throwable.getMessage();
        return message == null ? throwable.getClass().getSimpleName() : message;
    }

    /**
     * OTA 回帧瞬时错误（无有效回帧 / 协议空帧 / 中继超时 / 链路闪断）：一律按「结果未知」续巡或重试，
     * 不得据此判失败。
     *
     * <p>SDK 侧协议空帧（如 QUERY 回帧短于 14 字节）已在 SDK 内归位为 {@link OtaProtocolException}；
     * 三类命名异常同为 {@link IOException} 子类，本方法即全流程唯一的「瞬时回帧错误」判定入口。</p>
     */
    private static boolean isOtaTransientReply(@Nullable Throwable throwable) {
        return throwable instanceof OtaProtocolException
                || throwable instanceof OtaRelayTimeoutException
                || throwable instanceof OtaLinkUnavailableException;
    }

    /** OTA 链路不可用（真断链语义）：需重连后续巡，而非当作设备迟滞。 */
    private static boolean isOtaLinkUnavailable(@Nullable Throwable throwable) {
        return throwable instanceof OtaLinkUnavailableException;
    }

    @NonNull
    private String hexInt(int value) {
        return Integer.toHexString(value).toUpperCase(Locale.US);
    }

    @NonNull
    private String linkStageText(int stage) {
        switch (stage) {
            case DeviceConnectionStage.CONNECTING:
                return getString(R.string.ota_direct_link_connecting);
            case DeviceConnectionStage.CONNECTED:
                return getString(R.string.ota_direct_link_connected);
            case DeviceConnectionStage.HANDSHAKE_READY:
                return getString(R.string.ota_direct_link_handshake_ready);
            case DeviceConnectionStage.BIZ_READY:
                return getString(R.string.ota_direct_link_biz_ready);
            default:
                return getString(R.string.ota_direct_link_disconnected);
        }
    }

    @NonNull
    private String otaChanStateText(int state) {
        switch (state) {
            case VNTwin.OTA_CHAN_STATE_STARTING:
                return getString(R.string.ota_direct_ota_starting);
            case VNTwin.OTA_CHAN_STATE_READY:
                return getString(R.string.ota_direct_ota_ready);
            case VNTwin.OTA_CHAN_STATE_STOPPING:
                return getString(R.string.ota_direct_ota_stopping);
            case VNTwin.OTA_CHAN_STATE_ERROR:
                return getString(R.string.ota_direct_ota_error);
            default:
                return getString(R.string.ota_direct_ota_idle);
        }
    }

    @NonNull
    private String frameTypeLabel(int frameType) {
        switch (frameType) {
            case VNTwin.OTA_FRAME_TYPE_FILE_DATA:
                return "FILE_DATA";
            case VNTwin.OTA_FRAME_TYPE_FILE_ACK:
                return "FILE_ACK";
            default:
                return "0x" + Integer.toHexString(frameType).toUpperCase(Locale.US);
        }
    }

    private static final class Boot2VerifyResult {
        boolean verified;
        int rapProbeCount;
        String message = "";
        OtaPrepareResult prepareResult;

        @NonNull
        String toDebugString() {
            return "verified=" + verified
                    + "\nrapProbeCount=" + rapProbeCount
                    + "\nmessage=" + message
                    + "\nprepare\n" + (prepareResult == null ? "(null)" : prepareResult.toDebugString());
        }
    }

    private static final class PreparedPackage {
        File preparedRoot;
        File payloadFile;
        File sha256File;
        File signatureFile;
        String expectedSha256;
        String actualSha256;
    }
}
