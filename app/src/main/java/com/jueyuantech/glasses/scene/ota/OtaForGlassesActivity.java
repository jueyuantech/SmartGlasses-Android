package com.jueyuantech.glasses.scene.ota;

import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.os.BatteryManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.RelativeLayout;
import android.widget.SeekBar;
import android.widget.TextView;

import androidx.activity.OnBackPressedCallback;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;

import com.jueyuantech.glasses.HomeActivity;
import com.jueyuantech.glasses.R;
import com.jueyuantech.glasses.common.UserPromptHelper;
import com.jueyuantech.glasses.device.DeviceManager;
import com.jueyuantech.glasses.net.bean.v2.LatestFwInfoV2;
import com.jueyuantech.glasses.util.LogUtil;
import com.jueyuantech.glasses.util.ToastUtil;
import com.jueyuantech.venussdk.bean.VNDeviceInfo;
import com.jueyuantech.venussdk.bean.VNSystemStatus;
import com.jueyuantech.venussdk.cb.VNCommonCallBack;

import java.io.File;
import java.io.Serializable;

import okhttp3.Call;

public class OtaForGlassesActivity extends AppCompatActivity
        implements View.OnClickListener, OtaForGlassesStore.Listener {

    public static final int OTA_TYPE_1 = 1;
    /** 入口标记：本次进入是「继续未完成的升级」（由主页在探测确认后拉起）。 */
    private static final String EXTRA_RESUME_UPGRADE = "extra_resume_upgrade";
    /** 入口标记：本次进入是「本地升级包」（调试用），无云端固件信息，直接从本地包起传。 */
    public static final String EXTRA_LOCAL_PACKAGE = "extra_local_package";
    /** 入口标记：本次进入前已请求停止静默任务，页面先以干净的手动升级起点渲染。 */
    private static final String EXTRA_MANUAL_TAKEOVER = "extra_manual_takeover";
    private static final String LOG_PREFIX = "[ota-direct] ";

    private static final int DIRECT_STATE_IDLE = 0;
    private static final int DIRECT_STATE_DOWNLOADING = 1;
    /** 升级包已下载到本地（未解压）；解压与校验由 Service 统一下沉处理。 */
    private static final int DIRECT_STATE_TRANSFER_READY = 2;
    private static final int DIRECT_STATE_TRANSFERRING = 3;
    private static final int DIRECT_STATE_TRANSFER_DONE = 4;
    private static final int DIRECT_STATE_UPGRADING = 5;
    private static final int DIRECT_STATE_DONE = 6;
    private static final int DIRECT_STATE_FAILED = 7;
    /** 设备已持有相同整包（无需升级）——正向收尾态，按「已是最新版本」呈现，非失败。 */
    private static final int DIRECT_STATE_ALREADY_LATEST = 8;
    /** 升级结果已确认，正在完成设备侧处理（清除设备侧记录）：过渡态，禁止用户以为可退出。 */
    private static final int DIRECT_STATE_FINALIZING = 9;
    /** 传输前的设备准备态（boot2 检查/boot2 刷写、重连等待）：既非传输、也非失败，只呈现「准备中」。 */
    private static final int DIRECT_STATE_PREPARING = 10;

    /** 步进条位置：{@link #STEP_NOT_STARTED} 表示整条链路尚未开始，全部步骤置灰。 */
    private static final int STEP_NOT_STARTED = 0;
    private static final int STEP_DOWNLOAD = 1;
    private static final int STEP_TRANSFER = 2;
    private static final int STEP_WRITE = 3;

    /** 直连升级「传输 / 升级」入口前的眼镜电量下限（%）：未达标一律拦截。 */
    private static final int MIN_GLASSES_BATTERY_FOR_OTA = 70;
    /** 直连升级「传输 / 升级」入口前的手机电量下限（%）。 */
    private static final int MIN_PHONE_BATTERY_FOR_OTA = 30;
    /** 眼镜电量未知时的异步刷新超时：超时按「读取失败」处理并阻断（不豁免）。 */
    private static final long BATTERY_READ_TIMEOUT_MS = 10_000L;

    private ImageView mBackIv;
    private ImageView mHelpIv;
    private Button mDownloadBtn;
    private Button mUpgradeBtn;
    private TextView mProgressTv;
    private SeekBar mProgressSkb;
    private RelativeLayout mDebugButtonsContainerRl;
    private ImageView mOtaStep1Icon;
    private ImageView mOtaStep2Icon;
    private ImageView mOtaStep3Icon;
    private TextView mOtaStep1Label;
    private TextView mOtaStep2Label;
    private TextView mOtaStep3Label;
    private View mOtaLine1;
    private View mOtaLine2;
    private View mOtaStepperCl;
    private TextView mOtaStageDescTv;
    private TextView mOtaKeepHintTv;

    private int mCurType = OTA_TYPE_1;
    private int mDirectState = DIRECT_STATE_IDLE;
    private boolean mDownloadInProgress = false;
    /** 右耳数据区损坏提示的本次页面内去重（服务侧已按会话去重，页面侧再兜一次）。 */
    private boolean mRapFsWarned = false;
    /** 眼镜电量异步刷新进行中：入口按钮呈现「读取电量…」并禁用，避免重复触发。 */
    private boolean mBatteryChecking = false;
    /** 本次进入是否为「继续未完成的升级」入口（按钮文案与进度提示按此呈现）。 */
    private boolean mResumeEntry = false;
    /** 本次进入是否为「本地升级包」入口（调试用）：无云端固件信息，直接从本地包起传。 */
    private boolean mLocalPackageEntry = false;
    /** 从设备页手动接管静默任务：取消收敛完成前，页面先按干净起点渲染。 */
    private boolean mManualTakeoverEntry = false;
    /** 用户已进入手动升级页，服务正在停止后台静默任务。 */
    private boolean mSilentCanceling = false;
    /** 本次进入是否为「静默就绪」入口：静默已传好云端最新包，隐藏阶段图标、直接第 3 步。 */
    private boolean mSilentReady = false;
    /**
     * 本次升级会话是否为「从已就绪包起步」（由服务写入快照的会话来源）。
     *
     * <p>与 {@link #mSilentReady}（入口判定）的区别：会话来源是会话级事实，入口判定只是首次进入
     * 时的推导。两者任一成立即按「跳过前两步」呈现，从而保证通知等无上下文的入口进来也一致。</p>
     */
    private boolean mSessionStaged = false;
    private final Handler mBatteryHandler = new Handler(Looper.getMainLooper());
    private final Runnable mBatteryReadTimeoutRunnable = this::onBatteryReadTimeout;
    @Nullable
    private Call mManualDownloadCall;
    @Nullable
    private LatestFwInfoV2 fwInfoV2;
    private String filePath;

    /**
     * 构造「继续未完成的升级」入口：由主页在链路就绪并探测确认设备侧仍有升级记录后调用。
     *
     * <p>携带确认到的原始升级包路径，页面按「可继续」态呈现，用户点主按钮即重新发起传输；
     * 设备侧的实际阶段分流由服务侧的会话前置核对完成。</p>
     */
    @NonNull
    public static Intent buildResumeIntent(@NonNull Context context, @NonNull String packagePath) {
        Intent intent = new Intent(context, OtaForGlassesActivity.class);
        intent.putExtra("ota_type", OTA_TYPE_1);
        intent.putExtra(EXTRA_RESUME_UPGRADE, true);
        intent.putExtra(OtaForGlassesService.EXTRA_PACKAGE_PATH, packagePath);
        return intent;
    }

    /**
     * 构造「静默就绪」入口：由主页在确认「静默已完成待升级」后调用。
     *
     * <p>携带本次要升级的云端固件信息即可：设备已持有该包，页面经 {@link #detectSilentReadyEntry()}
     * 判定后直接进入第 3 步「待升级」，跳过下载与传输。刻意不带 {@code extra_manual_takeover}，
     * 避免被当作「手动接管」走完整流程。</p>
     */
    @NonNull
    public static Intent buildSilentReadyIntent(@NonNull Context context, @NonNull LatestFwInfoV2 fwInfo) {
        Intent intent = new Intent(context, OtaForGlassesActivity.class);
        intent.putExtra("ota_type", OTA_TYPE_1);
        intent.putExtra("ota_fw_info_h6", fwInfo);
        return intent;
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_ota_for_glasses);

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            getWindow().addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS);
            getWindow().clearFlags(WindowManager.LayoutParams.FLAG_TRANSLUCENT_STATUS);
            getWindow().setStatusBarColor(getColor(R.color.bg_main_gradient_start));
        }

        mBackIv = findViewById(R.id.iv_back);
        mHelpIv = findViewById(R.id.iv_help);
        mDownloadBtn = findViewById(R.id.btn_download);
        mUpgradeBtn = findViewById(R.id.btn_upgrade);
        mProgressTv = findViewById(R.id.tv_progress);
        mProgressSkb = findViewById(R.id.skb_progress);
        mDebugButtonsContainerRl = findViewById(R.id.rl_container_debug_buttons);
        mOtaStep1Icon = findViewById(R.id.iv_ota_step1_icon);
        mOtaStep2Icon = findViewById(R.id.iv_ota_step2_icon);
        mOtaStep3Icon = findViewById(R.id.iv_ota_step3_icon);
        mOtaStep1Label = findViewById(R.id.tv_ota_step1_label);
        mOtaStep2Label = findViewById(R.id.tv_ota_step2_label);
        mOtaStep3Label = findViewById(R.id.tv_ota_step3_label);
        mOtaLine1 = findViewById(R.id.v_ota_line1);
        mOtaLine2 = findViewById(R.id.v_ota_line2);
        mOtaStepperCl = findViewById(R.id.cl_ota_stepper);
        mOtaStageDescTv = findViewById(R.id.tv_ota_stage_desc);
        mOtaKeepHintTv = findViewById(R.id.tv_ota_keep_hint);

        mBackIv.setOnClickListener(this);
        mDownloadBtn.setOnClickListener(this);
        mUpgradeBtn.setOnClickListener(this);
        mHelpIv.setVisibility(View.GONE);
        mDebugButtonsContainerRl.setVisibility(View.GONE);
        mProgressSkb.setOnTouchListener((v, event) -> true);

        // 统一接管系统返回（手势侧滑 / 返回键 / 系统返回按钮）：升级进行中弹二次确认，避免误退出中断任务。
        getOnBackPressedDispatcher().addCallback(this, new OnBackPressedCallback(true) {
            @Override
            public void handleOnBackPressed() {
                handleExitRequest();
            }
        });

        applyResumeEntryIfNeeded();
        applyLocalEntryIfNeeded();
        updateView();
    }

    @Override
    public void onClick(View v) {
        int id = v.getId();
        if (id == R.id.iv_back) {
            handleExitRequest();
            return;
        }
        if (shouldRenderCleanStart()) {
            ToastUtil.toast(getApplicationContext(), R.string.ota_direct_canceling_silent);
            return;
        }
        if (id == R.id.btn_download) {
            LatestFwInfoV2.PackageDTO directPackage = getDirectPackage();
            if (directPackage == null) {
                ToastUtil.toast(getApplicationContext(), R.string.ota_toast_fw_config_empty);
                return;
            }
            downloadFirmware(directPackage);
            return;
        }
        if (id == R.id.btn_upgrade) {
            onUpgradeBtnClicked();
            return;
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        OtaForGlassesStore.getInstance().addListener(this);
        OtaForGlassesStore.Snapshot snapshot = OtaForGlassesStore.getInstance().getSnapshot();
        renderSnapshot(snapshot);
        if (snapshot.serviceRunning) {
            OtaForGlassesService.sendAction(this, OtaForGlassesService.ACTION_REFRESH_STATUS);
        }
        // 从恢复弹窗进入：撤掉静默阶段遗留的前台通知；在途干活态由服务侧判断保留。
        if (mResumeEntry) {
            OtaForGlassesService.sendAction(this, OtaForGlassesService.ACTION_DETACH_NOTIFICATION);
        }
    }

    @Override
    protected void onPause() {
        OtaForGlassesStore.getInstance().removeListener(this);
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        Call downloadCall = mManualDownloadCall;
        if (downloadCall != null && !downloadCall.isCanceled()) {
            downloadCall.cancel();
        }
        mManualDownloadCall = null;
        if (isFinishing()) {
            OtaForGlassesStore store = OtaForGlassesStore.getInstance();
            // 本次成功结果已呈现且用户离开：消费掉收尾态。否则服务常驻（START_STICKY）会把「升级完成」
            // 一直留在 Store 里，下次进入被当作本次状态直接展示。
            boolean settledSuccess = mDirectState == DIRECT_STATE_DONE
                    || mDirectState == DIRECT_STATE_ALREADY_LATEST;
            store.resetSettledDirectPhase();
            // 升级包只在同一次页面会话内复用：离开页面即丢弃，避免下次进入（可能已检测到新版本）
            // 仍拿上一次的旧包直接跳过下载。在途传输 / 待升级 / 失败重试仍需要该包，予以保留。
            if (mayDropPreparedPackageOnExit()) {
                store.clearPreparedPackage(getString(R.string.ota_direct_detail_package_released));
            }
            if (settledSuccess) {
                // 成功收尾后离开页面：再兜一层，确保通知栏不残留「升级完成」常驻通知。
                OtaForGlassesService.sendAction(this, OtaForGlassesService.ACTION_DETACH_NOTIFICATION);
            }
        }
        cancelBatteryRefresh();
        super.onDestroy();
    }

    /** 离开页面即可丢弃升级包的态：包尚未投入使用（待下载 / 传输就绪），或本次已消费完毕（完成 / 已是最新）。 */
    private boolean mayDropPreparedPackageOnExit() {
        return mDirectState == DIRECT_STATE_IDLE
                || mDirectState == DIRECT_STATE_DOWNLOADING
                || mDirectState == DIRECT_STATE_TRANSFER_READY
                || mDirectState == DIRECT_STATE_DONE
                || mDirectState == DIRECT_STATE_ALREADY_LATEST;
    }

    /** 退出请求统一入口：升级进行中（传输 / 升级 / 设备侧处理确认）弹二次确认，其余情况直接退出。 */
    private void handleExitRequest() {
        if (isOtaInProgressState()) {
            showExitConfirmDialog();
        } else {
            finish();
        }
    }

    /** 升级进行中（传输 / 升级 / 设备侧处理确认）：此态下退出可能中断任务或影响设备侧记录清除。 */
    private boolean isOtaInProgressState() {
        return mDirectState == DIRECT_STATE_PREPARING
                || mDirectState == DIRECT_STATE_TRANSFERRING
                || mDirectState == DIRECT_STATE_UPGRADING
                || mDirectState == DIRECT_STATE_FINALIZING;
    }

    private void showExitConfirmDialog() {
        AlertDialog exitConfirmDialog = new AlertDialog.Builder(this)
                .setTitle(R.string.ota_direct_exit_confirm_title)
                .setMessage(R.string.ota_direct_exit_confirm_message)
                .setPositiveButton(R.string.ota_direct_exit_confirm_stay, null)
                .setNegativeButton(R.string.ota_direct_exit_confirm_exit, (dialog, which) -> finish())
                .create();
        exitConfirmDialog.show();
        UserPromptHelper.applyDefaultDialogWidth(this, exitConfirmDialog);
    }

    /** 升级完成后的退出动作：回首页并结束本页。 */
    private void navigateHome() {
        Intent intent = new Intent(this, HomeActivity.class);
        intent.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        startActivity(intent);
        finish();
    }

    private void updateView() {
        Intent intent = getIntent();
        mCurType = intent.getIntExtra("ota_type", OTA_TYPE_1);
        if (mCurType == OTA_TYPE_1) {
            fwInfoV2 = getSerializableExtraCompat(intent, "ota_fw_info_h6", LatestFwInfoV2.class);
        }
        mManualTakeoverEntry = intent.getBooleanExtra(EXTRA_MANUAL_TAKEOVER, false);

        OtaForGlassesStore.Snapshot snapshot = OtaForGlassesStore.getInstance().getSnapshot();
        mSilentCanceling = snapshot.silentCanceling;
        mSilentReady = detectSilentReadyEntry();
        // 会话来源是会话级事实：页面重建（含通知入口新开实例）时说不出入口上下文，
        // 但只要本次会话是从已就绪包起步的，就仍按「跳过前两步」呈现，与首次进入一致。
        mSessionStaged = snapshot.sessionOrigin == OtaForGlassesStore.SESSION_ORIGIN_STAGED;
        if (mLocalPackageEntry) {
            // 本地包入口：直接从本地包起传，停留在「待传输」；不受静默取消中的干净起点影响。
            mDirectState = DIRECT_STATE_TRANSFER_READY;
        } else if (shouldRenderCleanStart()) {
            mDirectState = DIRECT_STATE_IDLE;
        } else if (mSilentReady || mSessionStaged) {
            // 静默就绪入口：设备已持有云端最新包，跳过前两步，直接进入第 3 步「待升级」（需求 2.2.1）。
            mDirectState = DIRECT_STATE_TRANSFER_DONE;
        } else if (mDirectState == DIRECT_STATE_IDLE) {
            mDirectState = hasPreparedPackage(snapshot)
                    ? DIRECT_STATE_TRANSFER_READY
                    : DIRECT_STATE_IDLE;
        }
        renderProgressForState(snapshot);
        updateButtons();
    }

    /**
     * 静默就绪入口判定：仅当设备已就绪的静默包版本 == 本次要升级的云端版本名（与设计 §4.5 比较 B 同口径）
     * 时，视为「静默已就绪」——可直接跳过下载与传输、只执行第 3 步。云端版本已更新时不成立，回落完整流程。
     */
    private boolean detectSilentReadyEntry() {
        if (fwInfoV2 == null) {
            return false;
        }
        VNDeviceInfo deviceInfo = DeviceManager.getInstance().getDeviceInfo();
        String sn = deviceInfo == null ? null : deviceInfo.getSn();
        if (TextUtils.isEmpty(sn) || !OtaForGlassesStore.isSilentReady(sn)) {
            return false;
        }
        String stagedVer = OtaForGlassesStore.getSilentReadyVersion(sn);
        String cloudVer = fwInfoV2.getVerName();
        return !TextUtils.isEmpty(cloudVer) && cloudVer.equals(stagedVer);
    }

    /**
     * App 重启后继续未完成升级的入口：由主页在链路就绪并探测确认后，带包路径拉起本页。
     *
     * <p>页面按「可继续」态呈现，用户点主按钮即重新发起传输；真正的阶段分流（设备已接收 /
     * 执行推进中 / 需重传）由服务侧的会话前置核对完成，页面不自行判断。</p>
     */
    private void applyResumeEntryIfNeeded() {
        Intent intent = getIntent();
        if (!intent.getBooleanExtra(EXTRA_RESUME_UPGRADE, false)) {
            return;
        }
        // 本次已消费该提示：清掉快照中的探测结果，避免返回主页时重复弹框。
        OtaForGlassesStore.getInstance().clearResumeDetected();
        String resumePath = intent.getStringExtra(OtaForGlassesService.EXTRA_PACKAGE_PATH);
        if (TextUtils.isEmpty(resumePath)) {
            // 本地升级包已失效：回退到正常入口，由用户重新下载。
            ToastUtil.toast(getApplicationContext(), R.string.ota_direct_resume_package_missing);
            return;
        }
        mResumeEntry = true;
        filePath = resumePath;
        mDirectState = DIRECT_STATE_TRANSFER_READY;
    }

    /**
     * 本地升级包入口（调试用）：以本地包路径直接进入「待传输」态，跳过下载。
     *
     * <p>与恢复入口的区别：不消费恢复探测结果，不携带云端固件信息，也不参与静默就绪判定；
     * 后续传输 / 校验 / 升级链路与云端包完全一致。</p>
     */
    private void applyLocalEntryIfNeeded() {
        Intent intent = getIntent();
        if (!intent.getBooleanExtra(EXTRA_LOCAL_PACKAGE, false)) {
            return;
        }
        String path = intent.getStringExtra(OtaForGlassesService.EXTRA_PACKAGE_PATH);
        if (TextUtils.isEmpty(path)) {
            ToastUtil.toast(getApplicationContext(), R.string.ota_direct_resume_package_missing);
            finish();
            return;
        }
        mLocalPackageEntry = true;
        filePath = path;
        mDirectState = DIRECT_STATE_TRANSFER_READY;
    }

    public void onSnapshotChanged(@NonNull OtaForGlassesStore.Snapshot snapshot) {
        renderSnapshot(snapshot);
    }

    private void renderSnapshot(@NonNull OtaForGlassesStore.Snapshot snapshot) {
        mSilentCanceling = snapshot.silentCanceling;
        if (!snapshot.silentCanceling) {
            mManualTakeoverEntry = false;
        }
        applyServicePhase(snapshot);
        renderProgressForState(snapshot);
        updateButtons();
        maybeWarnRapFsCorrupt(snapshot);
    }

    /**
     * 右耳数据区损坏软观测（START 前预检窗 {@code stage=2} ∧ {@code rap_fs_mount} bit0=0）：
     * 每会话至多提示一次，文案为「损坏需重烧」（与硬出口 {@code ota_direct_rap_fs_corrupt} 区分）。
     */
    private void maybeWarnRapFsCorrupt(@NonNull OtaForGlassesStore.Snapshot snapshot) {
        if (!snapshot.rapFsCorrupt || mRapFsWarned) {
            return;
        }
        mRapFsWarned = true;
        ToastUtil.toast(getApplicationContext(), R.string.ota_direct_rap_fs_precheck_corrupt);
    }

    /**
     * 用服务侧阶段覆盖本地状态；服务未运行时一律作废，回落到「可传输 / 待下载」。
     */
    private void applyServicePhase(@NonNull OtaForGlassesStore.Snapshot snapshot) {
        if (shouldRenderCleanStart()) {
            // 本地包入口同样停在「待传输」，静默取消收敛后即可继续。
            mDirectState = mLocalPackageEntry ? DIRECT_STATE_TRANSFER_READY : DIRECT_STATE_IDLE;
            return;
        }
        mSessionStaged = snapshot.sessionOrigin == OtaForGlassesStore.SESSION_ORIGIN_STAGED;
        int phase = snapshot.serviceRunning
                ? snapshot.directPhase
                : OtaForGlassesStore.DIRECT_PHASE_IDLE;
        switch (phase) {
            case OtaForGlassesStore.DIRECT_PHASE_PREPARING:
                mDirectState = DIRECT_STATE_PREPARING;
                break;
            case OtaForGlassesStore.DIRECT_PHASE_DOWNLOADING:
                // 静默下载阶段：后台正在下载固件，同步显示下载进度
                mDirectState = DIRECT_STATE_DOWNLOADING;
                break;
            case OtaForGlassesStore.DIRECT_PHASE_TRANSFERRING:
                mDirectState = DIRECT_STATE_TRANSFERRING;
                break;
            case OtaForGlassesStore.DIRECT_PHASE_TRANSFER_DONE:
                mDirectState = DIRECT_STATE_TRANSFER_DONE;
                break;
            case OtaForGlassesStore.DIRECT_PHASE_UPGRADING:
                mDirectState = DIRECT_STATE_UPGRADING;
                break;
            case OtaForGlassesStore.DIRECT_PHASE_DONE:
                mDirectState = DIRECT_STATE_DONE;
                break;
            case OtaForGlassesStore.DIRECT_PHASE_FAILED:
                mDirectState = DIRECT_STATE_FAILED;
                break;
            case OtaForGlassesStore.DIRECT_PHASE_ALREADY_LATEST:
                mDirectState = DIRECT_STATE_ALREADY_LATEST;
                break;
            case OtaForGlassesStore.DIRECT_PHASE_FINALIZING:
                mDirectState = DIRECT_STATE_FINALIZING;
                break;
            default:
                if (mSilentReady || mSessionStaged) {
                    // 已就绪包起步：设备已持有云端最新包，服务未运行时也停在「待升级」第 3 步，
                    // 不回落下载/传输（否则会把用户误导去重新下载）。
                    mDirectState = DIRECT_STATE_TRANSFER_DONE;
                    break;
                }
                if (mDirectState >= DIRECT_STATE_TRANSFERRING) {
                    mDirectState = hasPreparedPackage(snapshot)
                            ? DIRECT_STATE_TRANSFER_READY
                            : DIRECT_STATE_IDLE;
                }
                break;
        }
    }

    private void renderProgressForState(@NonNull OtaForGlassesStore.Snapshot snapshot) {
        if (shouldRenderCleanStart()) {
            updateProgress(0, getString(R.string.ota_direct_progress_canceling_silent));
            return;
        }
        switch (mDirectState) {
            case DIRECT_STATE_DOWNLOADING:
                if (mDownloadInProgress) {
                    return;
                }
                // 静默下载阶段：从 Store 读取进度显示
                updateProgress(snapshot.otaUploadProgress,
                        getString(R.string.ota_direct_progress_downloading_with_percent,
                                snapshot.otaUploadProgress));
                return;
            case DIRECT_STATE_PREPARING:
                // 传输前的设备准备（boot2 检查/boot2 刷写、重连等待）：无百分比语义，只呈现「准备中」。
                updateProgress(0, getString(R.string.ota_direct_progress_preparing));
                return;
            case DIRECT_STATE_TRANSFERRING:
                updateProgress(snapshot.otaUploadProgress,
                        getString(R.string.ota_direct_progress_transferring_with_percent,
                                snapshot.otaUploadProgress));
                return;
            case DIRECT_STATE_TRANSFER_DONE:
                updateProgress(100, getString(R.string.ota_direct_progress_wait_upgrade));
                return;
            case DIRECT_STATE_UPGRADING:
                updateProgress(snapshot.otaUploadProgress,
                        getString(R.string.ota_direct_progress_upgrading_with_percent,
                                snapshot.otaUploadProgress));
                return;
            case DIRECT_STATE_DONE:
                updateProgress(100, getString(R.string.ota_direct_progress_upgrade_done));
                return;
            case DIRECT_STATE_ALREADY_LATEST:
                updateProgress(100, getString(R.string.ota_direct_progress_already_latest));
                return;
            case DIRECT_STATE_FINALIZING:
                updateProgress(100, getString(R.string.ota_direct_progress_finalizing));
                return;
            case DIRECT_STATE_FAILED:
                // 服务侧给出明确处置指引（NO_MEM 断电重启 / stage=10 已重置）时优先展示；
                // 否则按「传输失败 / 升级未确认」分流提示。
                if (!TextUtils.isEmpty(snapshot.otaFailureGuide)) {
                    updateProgress(0, snapshot.otaFailureGuide);
                } else {
                    updateProgress(0, getString(snapshot.otaUploadCompleted
                            ? R.string.ota_direct_progress_upgrade_unconfirmed
                            : R.string.ota_direct_progress_upgrade_failed));
                }
                return;
            case DIRECT_STATE_TRANSFER_READY:
                updateProgress(100, getString(mResumeEntry
                        ? R.string.ota_direct_resume_hint
                        : R.string.ota_direct_progress_wait_transfer));
                return;
            default:
                updateProgress(0, getString(R.string.ota_direct_progress_wait_download));
        }
    }

    private void onUpgradeBtnClicked() {
        OtaForGlassesStore.Snapshot snapshot = OtaForGlassesStore.getInstance().getSnapshot();
        switch (mDirectState) {
            case DIRECT_STATE_TRANSFER_READY:
                // 传输链入口先做电量核对（眼镜 ≥70% / 手机 ≥30%）：通过后再进入设备准备
                // （boot2 前置检查/boot2 刷写），避免电量不足时白跑一遍准备流程。
                runBatteryGatedAction(this::startDirectTransfer);
                return;
            case DIRECT_STATE_TRANSFER_DONE:
            case DIRECT_STATE_UPGRADING:
                // 升级入口同样先核对电量：传输耗时耗电，进入执行窗前需确证电量仍达标。
                runBatteryGatedAction(this::startDirectUpgrade);
                return;
            case DIRECT_STATE_FAILED:
                // 服务侧给出处置指引（NO_MEM 断电重启 / stage=10 已重置）时一律从「传输」重来；
                // 否则：传输已完成但升级未确认 → 仅重试升级，传输阶段就失败 → 重传。
                if (!TextUtils.isEmpty(snapshot.otaFailureGuide) || !snapshot.otaUploadCompleted) {
                    // 重传入口同样先做设备准备（含 boot2 前置校验）：先呈现「准备中」。
                    mDirectState = DIRECT_STATE_PREPARING;
                    updateButtons();
                    renderProgressForState(snapshot);
                    Intent retryIntent = new Intent(this, OtaForGlassesService.class);
                    retryIntent.setAction(OtaForGlassesService.ACTION_OTA_TRANSFER_EXTERNAL);
                    retryIntent.putExtra(OtaForGlassesService.EXTRA_PACKAGE_PATH, filePath);
                    putFirmwareVersions(retryIntent);
                    putLocalFlag(retryIntent);
                    ContextCompat.startForegroundService(this, retryIntent);
                } else {
                    mDirectState = DIRECT_STATE_UPGRADING;
                    updateButtons();
                    // 与「开始升级」一致：执行进度自 0 起算，不沿用快照里遗留的百分比。
                    updateProgress(0, getString(R.string.ota_direct_progress_upgrading_with_percent, 0));
                    OtaForGlassesService.sendAction(this, OtaForGlassesService.ACTION_OTA_START_DIRECT);
                }
                return;
            case DIRECT_STATE_DONE:
                navigateHome();
                return;
            default:
                break;
        }
    }

    /** 启动「传输」：进入设备准备态（boot2 前置检查/boot2 刷写）后交给 Service 上传整包。 */
    private void startDirectTransfer() {
        mDirectState = DIRECT_STATE_PREPARING;
        updateButtons();
        updateProgress(0, getString(R.string.ota_direct_progress_preparing));
        Intent transferIntent = new Intent(this, OtaForGlassesService.class);
        transferIntent.setAction(OtaForGlassesService.ACTION_OTA_TRANSFER_EXTERNAL);
        transferIntent.putExtra(OtaForGlassesService.EXTRA_PACKAGE_PATH, filePath);
        putFirmwareVersions(transferIntent);
        putLocalFlag(transferIntent);
        ContextCompat.startForegroundService(this, transferIntent);
    }

    /** 本地包入口透传「本地模式」标记：服务侧据此跳过云端就绪判定与状态改写。 */
    private void putLocalFlag(@NonNull Intent intent) {
        if (mLocalPackageEntry) {
            intent.putExtra(OtaForGlassesService.EXTRA_LOCAL_PACKAGE, true);
        }
    }

    /** 透传本次升级的固件版本区间：目标版本只存在于本页的最新版本信息里，服务侧拿不到。 */
    private void putFirmwareVersions(@NonNull Intent intent) {
        intent.putExtra(OtaForGlassesService.EXTRA_FW_FROM, currentGlassesFwVersion());
        if (fwInfoV2 != null && fwInfoV2.getVerName() != null) {
            intent.putExtra(OtaForGlassesService.EXTRA_FW_TO, fwInfoV2.getVerName());
        }
    }

    /** 升级前眼镜固件版本，取设备信息缓存；未连接或未取到时返回空串。 */
    @NonNull
    private String currentGlassesFwVersion() {
        VNDeviceInfo info = DeviceManager.getInstance().getDeviceInfo();
        String fw = info == null ? null : info.getFwVer();
        return fw == null ? "" : fw;
    }

    /** 启动「升级」：进入执行窗，交给 Service 发 START 并自动轮询。 */
    private void startDirectUpgrade() {
        mDirectState = DIRECT_STATE_UPGRADING;
        updateButtons();
        // 执行阶段进度自 0 起算：不得沿用快照里传输阶段遗留的 100%，
        // 否则会先闪出「设备升级中… 100%」再跳回 0%。
        updateProgress(0, getString(R.string.ota_direct_progress_upgrading_with_percent, 0));
        OtaForGlassesService.sendAction(this, OtaForGlassesService.ACTION_OTA_START_DIRECT);
    }

    /**
     * 传输 / 升级入口前的电量核对：眼镜 ≥70% 且手机 ≥30% 才放行。
     *
     * <p>眼镜电量优先取缓存；读到未知（-1）时异步刷新一次，回帧后再判定。读取失败（含超时）
     * 与电量不足一律阻断并提示，不做充电豁免。</p>
     *
     * <p><b>恢复（继续）流例外</b>：该流进入时设备处于 OTA 中间态，业务层按设计不在线
     * （见服务侧「biz 未就绪（OTA 期属正常）」），经业务层读眼镜电量结构性必然失败。
     * 已提交且已进行中的升级不应因读不到电量而阻断恢复，故恢复流只校验手机电量，
     * 跳过眼镜电量核对，直接续走；眼镜侧电量由其自身 OTA 引擎兜底。</p>
     */
    private void runBatteryGatedAction(@NonNull Runnable action) {
        if (mBatteryChecking) {
            return;
        }
        int phoneBattery = getPhoneBatteryPercent();
        if (phoneBattery < 0) {
            ToastUtil.toast(getApplicationContext(), R.string.ota_toast_battery_read_failed);
            return;
        }
        if (phoneBattery < MIN_PHONE_BATTERY_FOR_OTA) {
            ToastUtil.toast(getApplicationContext(), getString(
                    R.string.ota_toast_phone_battery_low_format, phoneBattery, MIN_PHONE_BATTERY_FOR_OTA));
            return;
        }
        if (mResumeEntry) {
            LogUtil.i(LOG_PREFIX + "resume entry: skip glasses battery gate (biz layer offline during OTA)");
            action.run();
            return;
        }
        int glassesBattery = DeviceManager.getInstance().getBattery();
        if (glassesBattery >= MIN_GLASSES_BATTERY_FOR_OTA) {
            action.run();
            return;
        }
        if (glassesBattery >= 0) {
            ToastUtil.toast(getApplicationContext(), getString(
                    R.string.ota_direct_battery_glasses_low, glassesBattery, MIN_GLASSES_BATTERY_FOR_OTA));
            return;
        }
        beginBatteryRefresh(action);
    }

    /** 眼镜电量未知时异步刷新一次；刷新完成（或超时）后再决定是否放行。 */
    private void beginBatteryRefresh(@NonNull Runnable action) {
        mBatteryChecking = true;
        updateButtons();
        mBatteryHandler.postDelayed(mBatteryReadTimeoutRunnable, BATTERY_READ_TIMEOUT_MS);
        DeviceManager.getInstance().requestSystemStatus(new VNCommonCallBack<VNSystemStatus>() {
            @Override
            public void onDelivered() {
            }

            @Override
            public void onSuccess(VNSystemStatus systemStatus) {
                mBatteryHandler.post(() -> finishBatteryRefresh(action,
                        systemStatus == null ? -1 : systemStatus.getBattery()));
            }

            @Override
            public void onError(int code, String msg) {
                mBatteryHandler.post(() -> finishBatteryRefresh(action, -1));
            }
        });
    }

    private void finishBatteryRefresh(@NonNull Runnable action, int glassesBattery) {
        if (!mBatteryChecking) {
            return;
        }
        mBatteryChecking = false;
        mBatteryHandler.removeCallbacks(mBatteryReadTimeoutRunnable);
        updateButtons();
        if (glassesBattery < 0) {
            ToastUtil.toast(getApplicationContext(), R.string.ota_toast_battery_read_failed);
            return;
        }
        if (glassesBattery < MIN_GLASSES_BATTERY_FOR_OTA) {
            ToastUtil.toast(getApplicationContext(), getString(
                    R.string.ota_direct_battery_glasses_low, glassesBattery, MIN_GLASSES_BATTERY_FOR_OTA));
            return;
        }
        action.run();
    }

    private void onBatteryReadTimeout() {
        if (!mBatteryChecking) {
            return;
        }
        mBatteryChecking = false;
        updateButtons();
        ToastUtil.toast(getApplicationContext(), R.string.ota_toast_battery_read_failed);
    }

    /** 离开页面时终止在途的电量刷新（回调到达后不再放行）。 */
    private void cancelBatteryRefresh() {
        mBatteryChecking = false;
        mBatteryHandler.removeCallbacks(mBatteryReadTimeoutRunnable);
    }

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
            LogUtil.w(LOG_PREFIX + "read phone battery failed: " + t.getMessage());
            return -1;
        }
    }

    @Nullable
    private LatestFwInfoV2.PackageDTO getDirectPackage() {
        return fwInfoV2 == null ? null : fwInfoV2.getDirectPackage();
    }

    private void downloadFirmware(@NonNull LatestFwInfoV2.PackageDTO directPackage) {
        if (fwInfoV2 == null) {
            ToastUtil.toast(getApplicationContext(), R.string.ota_toast_fw_config_empty);
            return;
        }
        File otaFilesDir = getExternalFilesDir("VenusOTATemp");
        if (otaFilesDir == null) {
            ToastUtil.toast(getApplicationContext(), R.string.ota_direct_progress_download_failed);
            return;
        }
        filePath = null;
        mDownloadInProgress = true;
        mDirectState = DIRECT_STATE_DOWNLOADING;
        updateButtons();
        updateProgress(0, getString(R.string.ota_direct_progress_downloading_with_percent, 0));

        // TODO backend service
        // filePath = ;
        // mDownloadInProgress = false;
        // mDirectState = DIRECT_STATE_TRANSFER_READY;
        // updateButtons();
        // updateProgress(100, getString(R.string.ota_direct_progress_wait_transfer));

    }

    /**
     * 按当前状态刷新按钮：一个按钮承担「开始传输 → 开始升级」两阶段，进行中置灰。
     */
    private void updateButtons() {
        if (shouldRenderCleanStart()) {
            showUpgradeButton(R.string.ota_direct_canceling_silent, false);
            updateStepperUi();
            return;
        }
        switch (mDirectState) {
            case DIRECT_STATE_IDLE: {
                // 无固件上下文（例如从历史残留通知直接进入）时不得给出可点的「开始下载」入口，
                // 否则点击只会落到「固件配置为空」。此时禁用入口并提示返回首页重新检测版本。
                boolean hasCloudPackage = getDirectPackage() != null;
                mDownloadBtn.setVisibility(View.VISIBLE);
                mDownloadBtn.setEnabled(!mDownloadInProgress && hasCloudPackage);
                mDownloadBtn.setText(R.string.ota_start_download);
                mUpgradeBtn.setVisibility(View.GONE);
                mOtaKeepHintTv.setText(R.string.ota_direct_fw_context_missing_hint);
                mOtaKeepHintTv.setVisibility(hasCloudPackage ? View.GONE : View.VISIBLE);
                break;
            }
            case DIRECT_STATE_DOWNLOADING:
                mDownloadBtn.setVisibility(View.VISIBLE);
                mDownloadBtn.setEnabled(false);
                mDownloadBtn.setText(R.string.ota_downloading);
                mUpgradeBtn.setVisibility(View.GONE);
                mOtaKeepHintTv.setVisibility(View.VISIBLE);
                break;
            case DIRECT_STATE_TRANSFER_READY:
                // 电量刷新期间按钮呈现「读取电量…」并禁用，避免重复触发入口。
                if (mBatteryChecking) {
                    showUpgradeButton(R.string.ota_btn_reading_battery, false);
                } else {
                    showUpgradeButton(mResumeEntry
                            ? R.string.ota_direct_resume_continue
                            : R.string.ota_direct_start_transfer, true);
                }
                break;
            case DIRECT_STATE_PREPARING:
                // 传输前的设备准备：非传输也非失败，按钮呈现「准备中…」并保持连接提示。
                showUpgradeButton(R.string.ota_direct_preparing, false);
                break;
            case DIRECT_STATE_TRANSFERRING:
                showUpgradeButton(R.string.ota_direct_transferring, false);
                break;
            case DIRECT_STATE_TRANSFER_DONE:
                // 电量刷新期间按钮呈现「读取电量…」并禁用，避免重复触发入口。
                if (mBatteryChecking) {
                    showUpgradeButton(R.string.ota_btn_reading_battery, false);
                } else {
                    showUpgradeButton(R.string.ota_direct_start_upgrade, true);
                }
                break;
            case DIRECT_STATE_UPGRADING:
                showUpgradeButton(R.string.ota_direct_upgrading, false);
                break;
            case DIRECT_STATE_DONE:
                // 升级完成后按钮可用，主按钮显示「完成」，点击返回首页。
                showUpgradeButton(R.string.ota_btn_complete, true);
                break;
            case DIRECT_STATE_ALREADY_LATEST:
                showUpgradeButton(R.string.ota_direct_upgrade_already_latest, false);
                break;
            case DIRECT_STATE_FINALIZING:
                showUpgradeButton(R.string.ota_direct_upgrade_finalizing, false);
                // 覆盖默认「保持页面」提示：明确当前是升级后处理阶段，退出可能影响设备侧记录清除。
                mOtaKeepHintTv.setText(R.string.ota_direct_finalizing_hint);
                break;
            case DIRECT_STATE_FAILED:
                showUpgradeButton(R.string.ota_direct_retry_upgrade, true);
                break;
            default:
                showUpgradeButton(R.string.ota_direct_start_transfer, true);
                break;
        }
        updateStepperUi();
    }

    /**
     * 是否按「手动接管中」的干净起点渲染：静默正在被停止，或本次是由手动接管入口进入。
     * 统一读缓存的 {@link #mSilentCanceling}（每次渲染前已由快照刷新），避免多处各读一处状态导致不一致。
     */
    private boolean shouldRenderCleanStart() {
        return mSilentCanceling || mManualTakeoverEntry;
    }

    private void showUpgradeButton(int textRes, boolean enabled) {
        mDownloadBtn.setVisibility(View.GONE);
        mUpgradeBtn.setVisibility(View.VISIBLE);
        mUpgradeBtn.setEnabled(enabled);
        mUpgradeBtn.setText(textRes);
        mOtaKeepHintTv.setText(R.string.ota_progress_keep_hint);
        mOtaKeepHintTv.setVisibility(enabled ? View.GONE : View.VISIBLE);
    }

    /**
     * 服务侧是否已持有可用的升级包（页面重建后用于直接跳到「开始传输」）。
     */
    private boolean hasPreparedPackage(@NonNull OtaForGlassesStore.Snapshot snapshot) {
        return snapshot.packageReady || !TextUtils.isEmpty(snapshot.payloadPath);
    }

    private void updateProgress(int progress, @NonNull String message) {
        mProgressSkb.setProgress(Math.max(0, Math.min(100, progress)));
        mProgressTv.setText(message);
        mOtaStageDescTv.setText(message);
    }

    private int resolveDirectStep() {
        if (mDirectState == DIRECT_STATE_IDLE && TextUtils.isEmpty(filePath)) {
            return STEP_NOT_STARTED;
        }
        if (mDirectState == DIRECT_STATE_DOWNLOADING) {
            return STEP_DOWNLOAD;
        }
        // 准备态（boot2 检查/boot2 刷写）仍在「传输」这一步内，不得因取值靠后被误判为升级步。
        if (mDirectState == DIRECT_STATE_PREPARING) {
            return STEP_TRANSFER;
        }
        if (mDirectState >= DIRECT_STATE_TRANSFER_DONE) {
            return STEP_WRITE;
        }
        // TRANSFER_READY / TRANSFERRING，以及「包已就绪等待开始」的 IDLE。
        return STEP_TRANSFER;
    }

    private void updateStepperUi() {
        if (mSilentReady || mSessionStaged) {
            // 从已就绪包起步：设备已持有云端最新包，隐藏阶段图标，仅以进度百分比呈现（需求 2.2.1）。
            mOtaStepperCl.setVisibility(View.GONE);
            return;
        }
        mOtaStepperCl.setVisibility(View.VISIBLE);
        int step = resolveDirectStep();
        boolean allDone = mDirectState == DIRECT_STATE_DONE
                || mDirectState == DIRECT_STATE_ALREADY_LATEST;
        boolean failed = mDirectState == DIRECT_STATE_FAILED;

        applyStepState(mOtaStep1Icon, mOtaStep1Label, STEP_DOWNLOAD, step, allDone, failed,
                R.drawable.ic_ota_download_active, R.drawable.ic_ota_download_inactive);
        applyStepState(mOtaStep2Icon, mOtaStep2Label, STEP_TRANSFER, step, allDone, failed,
                R.drawable.ic_ota_trans_active, R.drawable.ic_ota_trans_inactive);
        applyStepState(mOtaStep3Icon, mOtaStep3Label, STEP_WRITE, step, allDone, failed,
                R.drawable.ic_ota_write_active, R.drawable.ic_ota_write_inactive);

        mOtaLine1.setBackgroundResource(step > STEP_DOWNLOAD ? R.drawable.bg_ota_step_line_done : R.drawable.bg_ota_step_line_inactive);
        mOtaLine2.setBackgroundResource(step > STEP_TRANSFER ? R.drawable.bg_ota_step_line_done : R.drawable.bg_ota_step_line_inactive);
    }

    /**
     * 单步渲染：已完成（绿色对勾）/ 进行中（本步图标，失败时染黄）/ 未开始（灰色图标）。
     */
    private void applyStepState(@NonNull ImageView icon, @NonNull TextView label, int index,
                                int step, boolean allDone, boolean failed,
                                int activeRes, int inactiveRes) {
        boolean done = allDone || index < step;
        boolean current = !allDone && index == step;
        int labelColor = getColor(R.color.ota_step_inactive);

        if (done) {
            icon.setImageResource(R.drawable.ic_ota_step_done);
            icon.setImageTintList(null);
            labelColor = getColor(R.color.ota_step_done);
        } else if (current) {
            icon.setImageResource(activeRes);
            icon.setImageTintList(failed
                    ? ColorStateList.valueOf(getColor(R.color.ota_step_failed))
                    : null);
            labelColor = failed ? getColor(R.color.ota_step_failed) : getColor(R.color.ota_step_active);
        } else {
            icon.setImageResource(inactiveRes);
            icon.setImageTintList(null);
        }

        label.setTextColor(labelColor);
        label.setTypeface(null, current ? Typeface.BOLD : Typeface.NORMAL);
    }

    @Nullable
    @SuppressWarnings("deprecation")
    private <T extends Serializable> T getSerializableExtraCompat(@NonNull Intent intent,
                                                                  @NonNull String key,
                                                                  @NonNull Class<T> clazz) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            return intent.getSerializableExtra(key, clazz);
        }
        Object value = intent.getSerializableExtra(key);
        if (clazz.isInstance(value)) {
            return clazz.cast(value);
        }
        return null;
    }

}
