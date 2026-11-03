package com.jueyuantech.glasses.scene.ota;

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
import android.view.KeyEvent;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.RelativeLayout;
import android.widget.SeekBar;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;

import com.jueyuantech.glasses.HomeActivity;
import com.jueyuantech.glasses.R;
import com.jueyuantech.glasses.device.DeviceManager;
import com.jueyuantech.glasses.net.HttpRequestV1;
import com.jueyuantech.glasses.net.OkHttpException;
import com.jueyuantech.glasses.net.RequestParams;
import com.jueyuantech.glasses.net.ResponseDownloadCallback;
import com.jueyuantech.glasses.net.bean.v2.LatestFwInfoV2;
import com.jueyuantech.glasses.util.LogUtil;
import com.jueyuantech.glasses.util.ToastUtil;
import com.jueyuantech.venussdk.bean.VNSystemStatus;
import com.jueyuantech.venussdk.cb.VNCommonCallBack;

import java.io.File;
import java.io.Serializable;

public class OtaForGlassesActivity extends AppCompatActivity
        implements View.OnClickListener, OtaForGlassesStore.Listener {

    public static final int OTA_TYPE_1 = 1;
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
    private TextView mOtaStageDescTv;
    private TextView mOtaKeepHintTv;
    private TextView mStopUpgradeTv;

    private int mCurType = OTA_TYPE_1;
    private int mDirectState = DIRECT_STATE_IDLE;
    private boolean mDownloadInProgress = false;
    /** 右耳数据区损坏提示的本次页面内去重（服务侧已按会话去重，页面侧再兜一次）。 */
    private boolean mRapFsWarned = false;
    /** 眼镜电量异步刷新进行中：入口按钮呈现「读取电量…」并禁用，避免重复触发。 */
    private boolean mBatteryChecking = false;
    private final Handler mBatteryHandler = new Handler(Looper.getMainLooper());
    private final Runnable mBatteryReadTimeoutRunnable = this::onBatteryReadTimeout;
    @Nullable
    private LatestFwInfoV2 fwInfoV2;
    private String filePath;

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
        mOtaStageDescTv = findViewById(R.id.tv_ota_stage_desc);
        mOtaKeepHintTv = findViewById(R.id.tv_ota_keep_hint);
        mStopUpgradeTv = findViewById(R.id.tv_stop_upgrade);

        mBackIv.setOnClickListener(this);
        mDownloadBtn.setOnClickListener(this);
        mUpgradeBtn.setOnClickListener(this);
        mStopUpgradeTv.setOnClickListener(this);
        mHelpIv.setVisibility(View.GONE);
        mDebugButtonsContainerRl.setVisibility(View.GONE);
        mProgressSkb.setOnTouchListener((v, event) -> true);

        updateView();
    }

    @Override
    public void onClick(View v) {
        int id = v.getId();
        if (id == R.id.iv_back) {
            finish();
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
        if (id == R.id.tv_stop_upgrade) {
            showStopUpgradeDialog();
        }
    }

    /** 升级执行窗轮询中随时可中止：停止后服务侧按「升级未确认」收尾，本页可重试。 */
    private void showStopUpgradeDialog() {
        new AlertDialog.Builder(this)
                .setTitle(R.string.ota_direct_stop_upgrade)
                .setMessage(R.string.ota_direct_stop_upgrade_confirm)
                .setPositiveButton(R.string.ota_direct_stop_upgrade_negative, null)
                .setNegativeButton(R.string.ota_direct_stop_upgrade_positive,
                        (dialog, which) -> OtaForGlassesService.sendAction(
                                this, OtaForGlassesService.ACTION_STOP_POLLING))
                .show();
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
    }

    @Override
    protected void onPause() {
        OtaForGlassesStore.getInstance().removeListener(this);
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        if (isFinishing()) {
            OtaForGlassesStore store = OtaForGlassesStore.getInstance();
            // 本次成功结果已呈现且用户离开：消费掉收尾态。否则服务常驻（START_STICKY）会把「升级完成」
            // 一直留在 Store 里，下次进入被当作本次状态直接展示。
            store.resetSettledDirectPhase();
            // 升级包只在同一次页面会话内复用：离开页面即丢弃，避免下次进入（可能已检测到新版本）
            // 仍拿上一次的旧包直接跳过下载。在途传输 / 待升级 / 失败重试仍需要该包，予以保留。
            if (mayDropPreparedPackageOnExit()) {
                store.clearPreparedPackage(getString(R.string.ota_direct_detail_package_released));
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

    @Override
    public boolean onKeyDown(int keyCode, KeyEvent event) {
        if (keyCode == KeyEvent.KEYCODE_BACK) {
            if (isOtaInProgressState()) {
                // 传输 / 升级 / 设备侧处理确认中：返回键二次确认，避免误退出中断任务。
                showExitConfirmDialog();
                return true;
            }
            finish();
            return false;
        }
        return super.onKeyDown(keyCode, event);
    }

    /** 升级进行中（传输 / 升级 / 设备侧处理确认）：此态下退出可能中断任务或影响设备侧记录清除。 */
    private boolean isOtaInProgressState() {
        return mDirectState == DIRECT_STATE_PREPARING
                || mDirectState == DIRECT_STATE_TRANSFERRING
                || mDirectState == DIRECT_STATE_UPGRADING
                || mDirectState == DIRECT_STATE_FINALIZING;
    }

    private void showExitConfirmDialog() {
        new AlertDialog.Builder(this)
                .setTitle(R.string.ota_direct_exit_confirm_title)
                .setMessage(R.string.ota_direct_exit_confirm_message)
                .setPositiveButton(R.string.ota_direct_exit_confirm_stay, null)
                .setNegativeButton(R.string.ota_direct_exit_confirm_exit, (dialog, which) -> finish())
                .show();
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

        if (mDirectState == DIRECT_STATE_IDLE) {
            mDirectState = hasPreparedPackage(OtaForGlassesStore.getInstance().getSnapshot())
                    ? DIRECT_STATE_TRANSFER_READY
                    : DIRECT_STATE_IDLE;
        }
        renderProgressForState(OtaForGlassesStore.getInstance().getSnapshot());
        updateButtons();
    }

    @Override
    public void onSnapshotChanged(@NonNull OtaForGlassesStore.Snapshot snapshot) {
        renderSnapshot(snapshot);
    }

    private void renderSnapshot(@NonNull OtaForGlassesStore.Snapshot snapshot) {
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
        int phase = snapshot.serviceRunning
                ? snapshot.directPhase
                : OtaForGlassesStore.DIRECT_PHASE_IDLE;
        switch (phase) {
            case OtaForGlassesStore.DIRECT_PHASE_PREPARING:
                mDirectState = DIRECT_STATE_PREPARING;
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
                if (mDirectState >= DIRECT_STATE_TRANSFERRING) {
                    mDirectState = hasPreparedPackage(snapshot)
                            ? DIRECT_STATE_TRANSFER_READY
                            : DIRECT_STATE_IDLE;
                }
                break;
        }
    }

    private void renderProgressForState(@NonNull OtaForGlassesStore.Snapshot snapshot) {
        switch (mDirectState) {
            case DIRECT_STATE_DOWNLOADING:
                // 下载链自己维护进度，此处不覆盖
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
                updateProgress(100, getString(R.string.ota_direct_progress_wait_transfer));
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
        ContextCompat.startForegroundService(this, transferIntent);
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

        RequestParams params = new RequestParams();
        params.put("id", String.valueOf(fwInfoV2.getId()));
        params.put("type", String.valueOf(directPackage.getType()));
        HttpRequestV1.downloadFirmware(params, otaFilesDir.getAbsolutePath(), new ResponseDownloadCallback() {
            @Override
            public void onProgress(int progress) {
                runOnUiThread(() -> updateProgress(progress,
                        getString(R.string.ota_direct_progress_downloading_with_percent, progress)));
            }

            @Override
            public void onSuccess(File file) {
                LogUtil.i(LOG_PREFIX + "download finished, file=" + file.getAbsolutePath()
                        + ", size=" + file.length());
                runOnUiThread(() -> {
                    // 下载到的原始升级包（未解压）直接交给 Service：解压、SHA256 校验由 Service 统一完成。
                    filePath = file.getAbsolutePath();
                    mDownloadInProgress = false;
                    mDirectState = DIRECT_STATE_TRANSFER_READY;
                    updateButtons();
                    updateProgress(100, getString(R.string.ota_direct_progress_wait_transfer));
                });
            }

            @Override
            public void onFailure(OkHttpException e) {
                runOnUiThread(() -> {
                    LogUtil.i(e.getCode() + " " + e.getMsg());
                    mDownloadInProgress = false;
                    mDirectState = DIRECT_STATE_IDLE;
                    updateButtons();
                    updateProgress(0, getString(R.string.ota_direct_progress_download_failed));
                    ToastUtil.toast(getApplicationContext(), R.string.ota_direct_progress_download_failed);
                });
            }
        });
    }

    /**
     * 按当前状态刷新按钮：一个按钮承担「开始传输 → 开始升级」两阶段，进行中置灰并给出中止出口。
     */
    private void updateButtons() {
        // 中止出口只在执行窗轮询阶段出现（服务侧 ACTION_STOP_POLLING 仅对该阶段生效）。
        mStopUpgradeTv.setVisibility(View.GONE);
        switch (mDirectState) {
            case DIRECT_STATE_IDLE:
                mDownloadBtn.setVisibility(View.VISIBLE);
                mDownloadBtn.setEnabled(!mDownloadInProgress);
                mDownloadBtn.setText(R.string.ota_start_download);
                mUpgradeBtn.setVisibility(View.GONE);
                mOtaKeepHintTv.setVisibility(View.GONE);
                break;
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
                    showUpgradeButton(R.string.ota_direct_start_transfer, true);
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
                mStopUpgradeTv.setVisibility(View.VISIBLE);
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
