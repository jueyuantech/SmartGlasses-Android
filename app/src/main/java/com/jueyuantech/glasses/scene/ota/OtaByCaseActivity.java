package com.jueyuantech.glasses.scene.ota;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.Dialog;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothManager;
import android.bluetooth.le.BluetoothLeScanner;
import android.bluetooth.le.ScanCallback;
import android.bluetooth.le.ScanRecord;
import android.bluetooth.le.ScanResult;
import android.bluetooth.le.ScanSettings;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.os.BatteryManager;
import android.os.Build;
import android.os.Bundle;
import android.os.ParcelUuid;
import android.text.TextUtils;
import android.util.SparseArray;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.LayoutInflater;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.ListView;
import android.widget.RelativeLayout;
import android.widget.SeekBar;
import android.widget.TextView;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.app.ActivityCompat;

import com.jueyuantech.glasses.FirmwareUpdateNoticeManager;
import com.jueyuantech.glasses.HomeActivity;
import com.jueyuantech.glasses.R;
import com.jueyuantech.glasses.common.UserPromptHelper;
import com.jueyuantech.glasses.net.HttpRequestV1;
import com.jueyuantech.glasses.net.OkHttpException;
import com.jueyuantech.glasses.net.RequestParams;
import com.jueyuantech.glasses.net.ResponseDownloadCallback;
import com.jueyuantech.glasses.net.bean.v2.LatestFwInfoV2;
import com.jueyuantech.glasses.util.LogUtil;
import com.jueyuantech.glasses.util.ToastUtil;
import com.jueyuantech.glasses.util.VersionUtil;

import java.io.File;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

public class OtaByCaseActivity extends AppCompatActivity implements View.OnClickListener, CaseOtaStore.Listener {

    public static final int OTA_TYPE_1 = 1;
    public static final int OTA_TYPE_3 = 3;

    private static final int PERMISSION_REQUEST_CODE_CASE_SCAN = 102;
    private static final int MIN_CASE_BATTERY_LEVEL_FOR_OTA = 30;
    private static final int MIN_PHONE_BATTERY_LEVEL_FOR_OTA = 30;
    private static final long SCAN_TIMEOUT_MS = 10_000L;
    private static final long H6_RETRY_DELAY_MS = 1200L;
    private static final long H6_EXIT_GRACE_MS = 5000L;
    private static final long H6_BATTERY_CHECK_TIMEOUT_MS = 10_000L;
    private static final long H6_BATTERY_CHECK_FRESH_TIMEOUT_MS = 30_000L;
    /** 眼镜盒电量低于 OTA 阈值停留期间，主动查询电量的轮询间隔 */
    private static final long BATTERY_LOW_POLL_INTERVAL_MS = 30_000L;

    private static final int H6_STATE_IDLE = 0;
    private static final int H6_STATE_CONNECTING = 1;
    private static final int H6_STATE_WAIT_BOX_INFO = 2;
    private static final int H6_STATE_READY_UPLOAD = 3;
    private static final int H6_STATE_UPLOADING = 4;
    private static final int H6_STATE_WAIT_ZIP_PREPARE = 5;
    private static final int H6_STATE_READY_OTA = 6;
    private static final int H6_STATE_OTA_RUNNING = 7;
    private static final int H6_STATE_OTA_FAILED = 8;
    private static final int H6_STATE_COMPLETED = 9;
    private static final int H6_STATE_CHECK_BATTERY_BEFORE_UPLOAD = 10;
    private static final int H6_STATE_CHECK_BATTERY_BEFORE_OTA = 11;
    private static final int H6_STATE_CHECK_LEG_COMM = 12;
    private static final int H6_STATE_OTA_RUNNING_LEFT = 13;
    private static final int H6_STATE_OTA_RUNNING_RIGHT = 14;
    private static final int H6_STATE_QUERY_NAND_BEFORE_UPLOAD = 15;

    /** 步进条位置：{@link #STEP_NOT_STARTED} 表示固件尚未下载，全部步骤置灰。 */
    private static final int STEP_NOT_STARTED = 0;
    private static final int STEP_DOWNLOAD = 1;
    private static final int STEP_CONNECT_CASE = 2;
    private static final int STEP_TRANSFER = 3;
    private static final int STEP_WRITE = 4;

    private static final long H6_NAND_QUERY_TIMEOUT_MS = 30_000L;

    private static final int H6_BATTERY_CHECK_TARGET_NONE = 0;
    private static final int H6_BATTERY_CHECK_TARGET_UPLOAD = 1;
    private static final int H6_BATTERY_CHECK_TARGET_START_OTA = 2;
    private static final int H6_BATTERY_CHECK_TARGET_RETRY_OTA = 3;
    private static final int H6_LEG_COMM_CHECK_TARGET_NONE = 0;
    private static final int H6_LEG_COMM_CHECK_TARGET_START_OTA = 1;
    private static final int H6_LEG_COMM_CHECK_TARGET_RETRY_OTA = 2;
    private static final long H6_LEG_COMM_CHECK_TIMEOUT_MS = 10_000L;

    private ImageView mBackIv;
    private ImageView mHelpIv;
    private Button mDownloadBtn;
    private Button mUpgradeBtn;
    private TextView mReselectCaseTv;
    private TextView mProgressTv;
    private SeekBar mProgressSkb;
    private RelativeLayout mDebugButtonsContainerRl;

    private ImageView mOtaStep1Icon, mOtaStep2Icon, mOtaStep3Icon, mOtaStep4Icon;
    private TextView mOtaStep1Label, mOtaStep2Label, mOtaStep3Label, mOtaStep4Label;
    private View mOtaLine1, mOtaLine2, mOtaLine3;
    private TextView mOtaStageDescTv;
    private TextView mOtaKeepHintTv;
    private boolean mDownloadInProgress = false;

    private String filePath;
    @Nullable
    private LatestFwInfoV2 fwInfoV2;
    private int mCurType = OTA_TYPE_1;
    private boolean mNeedLegInCaseCheck = true;

    private final List<BluetoothDevice> scannedDevices = new ArrayList<>();
    @Nullable
    private BluetoothLeScanner bleScanner;
    @Nullable
    private BluetoothDevice selectedCaseDevice;
    @Nullable
    private AlertDialog scanDialog;
    @Nullable
    private BaseAdapter scanDialogAdapter;
    @Nullable
    private TextView scanEmptyHint;
    private int dialogCheckedIndex = -1;
    private boolean scanning;
    private boolean pendingScanAfterBluetoothEnable;

    private int h6State = H6_STATE_IDLE;
    private boolean h6BoxInfoRequested;
    private boolean h6ExitRequested;
    private boolean h6Completed;
    private boolean h6SuccessStopRequested;
    private long h6ExitRequestedAtMs;
    @Nullable
    private CaseOtaStore.Snapshot latestCaseSnapshot;

    private int h6BatteryCheckTarget = H6_BATTERY_CHECK_TARGET_NONE;
    private int h6BatteryCheckOriginState = H6_STATE_IDLE;
    private int h6BatteryCheckRestoreProgress;
    @NonNull
    private String h6BatteryCheckRestoreMessage = "";
    private long h6BatteryCheckRequestedAtMs;
    @Nullable
    private CaseOtaStore.Snapshot h6BatteryCheckStartSnapshot;
    private long h6LastBoxInfoReadyLogAtMs;
    private final Runnable h6BatteryCheckTimeoutRunnable = new Runnable() {
        @Override
        public void run() {
            if (!isBatteryCheckState(h6State)) {
                return;
            }
            CaseOtaStore.Snapshot latest = latestCaseSnapshot;
            if (latest != null
                    && latest.boxBattery >= 0
                    && latest.updatedAtMs >= h6BatteryCheckRequestedAtMs - 500L) {
                completeBatteryCheck(latest);
                return;
            }
            exitBatteryCheckToOrigin(getString(R.string.ota_toast_battery_read_failed));
        }
    };

    /** 眼镜盒电量低于阈值时，周期性主动查询电量，充够后自动恢复可升级 */
    private final Runnable batteryLowPollRunnable = new Runnable() {
        @Override
        public void run() {
            if (h6State != H6_STATE_WAIT_BOX_INFO) {
                return;
            }
            OtaByCaseService.sendAction(OtaByCaseActivity.this, OtaByCaseService.ACTION_QUERY_BOX);
            mainHandler.postDelayed(this, BATTERY_LOW_POLL_INTERVAL_MS);
        }
    };

    private void startBatteryLowPolling() {
        mainHandler.removeCallbacks(batteryLowPollRunnable);
        mainHandler.postDelayed(batteryLowPollRunnable, BATTERY_LOW_POLL_INTERVAL_MS);
    }

    private void stopBatteryLowPolling() {
        mainHandler.removeCallbacks(batteryLowPollRunnable);
    }

    private int h6LegCommCheckTarget = H6_LEG_COMM_CHECK_TARGET_NONE;
    private long h6LegCommCheckRequestedAtMs;
    @Nullable
    private CaseOtaStore.Snapshot h6LegCommCheckStartSnapshot;
    private boolean h6LeftOtaFinished;
    private boolean h6RightOtaFinished;
    private boolean h6LeftOtaActiveSeen;
    private boolean h6RightOtaActiveSeen;
    private long h6LastProcessedOtaSnapshotMs;
    private final Runnable h6LegCommCheckTimeoutRunnable = new Runnable() {
        @Override
        public void run() {
            if (h6State != H6_STATE_CHECK_LEG_COMM) {
                return;
            }
            failLegCommCheck();
        }
    };

    private long h6NandQueryRequestedAtMs;
    private boolean skipUploadDialogShown;
    @Nullable
    private AlertDialog skipUploadDialog;
    private final Runnable h6NandQueryTimeoutRunnable = new Runnable() {
        @Override
        public void run() {
            if (h6State != H6_STATE_QUERY_NAND_BEFORE_UPLOAD) {
                return;
            }
            exitNandQueryToStartUpload(null);
        }
    };

    private final android.os.Handler mainHandler = new android.os.Handler();
    private final ActivityResultLauncher<Intent> enableBluetoothLauncher =
            registerForActivityResult(new ActivityResultContracts.StartActivityForResult(), result -> {
                if (result.getResultCode() == RESULT_OK && pendingScanAfterBluetoothEnable) {
                    pendingScanAfterBluetoothEnable = false;
                    startScanFlow();
                } else {
                    pendingScanAfterBluetoothEnable = false;
                    ToastUtil.toast(getApplicationContext(), getString(R.string.ota_toast_enable_bluetooth));
                }
            });
    private final Runnable scanTimeoutRunnable = new Runnable() {
        @Override
        public void run() {
            stopScanIfRunning();
            if (scannedDevices.isEmpty()) {
                TextView hint = scanEmptyHint;
                if (hint != null) {
                    hint.setText(R.string.ota_dialog_no_case_found);
                }
            }
        }
    };
    private final Runnable h6ExitCompletionFallback = new Runnable() {
        @Override
        public void run() {
            if (isOtaRunningState(h6State) && h6ExitRequested) {
                completeH6Session();
            }
        }
    };

    private final ScanCallback scanCallback = new ScanCallback() {
        @Override
        public void onScanResult(int callbackType, ScanResult result) {
            if (!scanning) return;
            if (!isCaseAdvertised(result)) return;
            BluetoothDevice device = result.getDevice();
            if (device == null) return;
            String address = device.getAddress();
            if (!TextUtils.isEmpty(address)) {
                for (BluetoothDevice scannedDevice : scannedDevices) {
                    if (TextUtils.equals(scannedDevice.getAddress(), address)) {
                        return;
                    }
                }
            }
            scannedDevices.add(device);
            BaseAdapter adapter = scanDialogAdapter;
            if (adapter != null) {
                adapter.notifyDataSetChanged();
            }
        }

        @Override
        public void onScanFailed(int errorCode) {
            scanning = false;
            updateProgress(0, getString(R.string.ota_progress_scan_failed_format, errorCode));
            updateButtons();
            dismissScanDialog();
        }
    };

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_ota_by_case);

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            getWindow().addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS);
            getWindow().clearFlags(WindowManager.LayoutParams.FLAG_TRANSLUCENT_STATUS);
            getWindow().setStatusBarColor(getColor(R.color.bg_main_gradient_start));
        }

        mBackIv = findViewById(R.id.iv_back);
        mHelpIv = findViewById(R.id.iv_help);
        mDownloadBtn = findViewById(R.id.btn_download);
        mUpgradeBtn = findViewById(R.id.btn_upgrade);
        mReselectCaseTv = findViewById(R.id.tv_reselect_case);
        mProgressTv = findViewById(R.id.tv_progress);
        mProgressSkb = findViewById(R.id.skb_progress);
        mDebugButtonsContainerRl = findViewById(R.id.rl_container_debug_buttons);

        mOtaStep1Icon = findViewById(R.id.iv_ota_step1_icon);
        mOtaStep2Icon = findViewById(R.id.iv_ota_step2_icon);
        mOtaStep3Icon = findViewById(R.id.iv_ota_step3_icon);
        mOtaStep4Icon = findViewById(R.id.iv_ota_step4_icon);
        mOtaStep1Label = findViewById(R.id.tv_ota_step1_label);
        mOtaStep2Label = findViewById(R.id.tv_ota_step2_label);
        mOtaStep3Label = findViewById(R.id.tv_ota_step3_label);
        mOtaStep4Label = findViewById(R.id.tv_ota_step4_label);
        mOtaLine1 = findViewById(R.id.v_ota_line1);
        mOtaLine2 = findViewById(R.id.v_ota_line2);
        mOtaLine3 = findViewById(R.id.v_ota_line3);
        mOtaStageDescTv = findViewById(R.id.tv_ota_stage_desc);
        mOtaKeepHintTv = findViewById(R.id.tv_ota_keep_hint);

        mBackIv.setOnClickListener(this);
        mDownloadBtn.setOnClickListener(this);
        mUpgradeBtn.setOnClickListener(this);
        mReselectCaseTv.setOnClickListener(this);
        mHelpIv.setVisibility(View.GONE);
        mDebugButtonsContainerRl.setVisibility(View.GONE);
        mProgressSkb.setOnTouchListener(new View.OnTouchListener() {
            @Override
            public boolean onTouch(View v, MotionEvent event) {
                return true;
            }
        });
    }

    @Override
    protected void onResume() {
        super.onResume();
        CaseOtaStore.getInstance().addListener(this);
        updateView();
        onSnapshotChanged(CaseOtaStore.getInstance().getSnapshot());
    }

    @Override
    protected void onPause() {
        super.onPause();
        CaseOtaStore.getInstance().removeListener(this);
        stopScanIfRunning();
        cancelBatteryCheckIfAny();
        cancelLegCommCheckIfAny();
        stopBatteryLowPolling();
    }

    @Override
    protected void onDestroy() {
        stopScanIfRunning();
        cancelBatteryCheckIfAny();
        stopBatteryLowPolling();
        mainHandler.removeCallbacks(h6ExitCompletionFallback);
        super.onDestroy();
    }

    @Override
    public void onSnapshotChanged(@NonNull CaseOtaStore.Snapshot snapshot) {
        latestCaseSnapshot = snapshot;
        if (h6Completed) {
            h6State = H6_STATE_COMPLETED;
            updateProgress(100, getString(R.string.ota_progress_upgrade_completed));
            updateButtons();
            return;
        }
        handleSnapshot(snapshot);
    }

    @Override
    public void onClick(View v) {
        int id = v.getId();
        if (id == R.id.iv_back) {
            if (shouldInterceptExit()) {
                showExitDialog();
            } else {
                finish();
            }
            return;
        }
        if (id == R.id.btn_download) {
            LatestFwInfoV2.PackageDTO byCasePackage = getByCasePackage();
            if (byCasePackage == null) {
                ToastUtil.toast(getApplicationContext(), getString(R.string.ota_toast_fw_config_empty));
                return;
            }
            downloadFirmware(byCasePackage);
            return;
        }
        if (id == R.id.tv_reselect_case) {
            promptReselectCase();
            return;
        }
        if (id == R.id.btn_upgrade) {
            handlePrimaryAction();
        }
    }

    @Override
    public boolean onKeyDown(int keyCode, KeyEvent event) {
        if (keyCode == KeyEvent.KEYCODE_BACK) {
            if (shouldInterceptExit()) {
                showExitDialog();
            } else {
                finish();
            }
            return false;
        }
        return super.onKeyDown(keyCode, event);
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, @NonNull String[] permissions, @NonNull int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == PERMISSION_REQUEST_CODE_CASE_SCAN) {
            if (allPermissionsGranted(grantResults)) {
                startScanFlow();
            } else {
                ToastUtil.toast(getApplicationContext(), getString(R.string.ota_toast_missing_bt_permission));
            }
        }
    }

    private void updateView() {
        Intent intent = getIntent();
        mCurType = intent.getIntExtra("ota_type", OTA_TYPE_1);
        mNeedLegInCaseCheck = intent.getBooleanExtra("need_leg_in_case_check", true);
        if (mCurType == OTA_TYPE_1) {
            fwInfoV2 = getSerializableExtraCompat(intent, "ota_fw_info_v2", LatestFwInfoV2.class);
        } else if (mCurType == OTA_TYPE_3) {
            filePath = intent.getStringExtra("filePath");
        }

        if (TextUtils.isEmpty(filePath)) {
            mDownloadBtn.setVisibility(View.VISIBLE);
            mDownloadBtn.setEnabled(true);
            mDownloadBtn.setText(R.string.ota_start_download);
            mUpgradeBtn.setVisibility(View.GONE);
            updateProgress(0, getString(R.string.ota_toast_download_pkg_first));
            updateStepperUi();
            return;
        }

        if (h6State == H6_STATE_IDLE && !h6Completed) {
            updateProgress(0, getString(R.string.ota_progress_pkg_ready));
        }
        updateButtons();
        updateStepperUi();
    }

    @Nullable
    private LatestFwInfoV2.PackageDTO getByCasePackage() {
        return fwInfoV2 == null ? null : fwInfoV2.getByCasePackage();
    }

    private void handlePrimaryAction() {
        switch (h6State) {
            case H6_STATE_IDLE:
                if (!ensureFirmwareReady()) {
                    return;
                }
                showPrepareDialog();
                break;
            case H6_STATE_READY_UPLOAD:
                startUpload();
                break;
            case H6_STATE_READY_OTA:
                if (isBatteryCheckState(h6State)
                        || h6BatteryCheckTarget != H6_BATTERY_CHECK_TARGET_NONE) {
                    return;
                }
                beginBatteryCheck(H6_BATTERY_CHECK_TARGET_START_OTA);
                break;
            case H6_STATE_OTA_FAILED:
                if (isBatteryCheckState(h6State)
                        || h6BatteryCheckTarget != H6_BATTERY_CHECK_TARGET_NONE) {
                    return;
                }
                beginBatteryCheck(H6_BATTERY_CHECK_TARGET_RETRY_OTA);
                break;
            case H6_STATE_COMPLETED:
                navigateHome();
                break;
            default:
                break;
        }
    }

    private boolean ensureFirmwareReady() {
        if (TextUtils.isEmpty(filePath)) {
            ToastUtil.toast(getApplicationContext(), getString(R.string.ota_toast_download_pkg_first));
            return false;
        }
        File file = new File(filePath);
        if (!file.exists() || !file.isFile() || !file.canRead()) {
            ToastUtil.toast(getApplicationContext(), getString(R.string.ota_toast_pkg_unavailable));
            return false;
        }
        return true;
    }

    private void showPrepareDialog() {
    AlertDialog alertDialog = new AlertDialog.Builder(this)
                .setTitle(R.string.ota_dialog_start_upgrade_title)
                .setMessage(R.string.ota_dialog_prepare_message)
                .setNegativeButton(R.string.ota_processing_negative, null)
                .setPositiveButton(R.string.ota_dialog_next, new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        startScanFlow();
                    }
                })
        .create();
        alertDialog.show();
        UserPromptHelper.applyDefaultDialogWidth(this, alertDialog);
    }

    private void startScanFlow() {
        if (!ensureFirmwareReady()) {
            return;
        }
        BluetoothAdapter bluetoothAdapter = resolveBluetoothAdapter();
        if (bluetoothAdapter == null) {
            ToastUtil.toast(getApplicationContext(), getString(R.string.ota_toast_bt_not_supported));
            return;
        }
        if (!bluetoothAdapter.isEnabled()) {
            pendingScanAfterBluetoothEnable = true;
            enableBluetoothLauncher.launch(new Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE));
            return;
        }
        List<String> missingPermissions = collectMissingCasePermissions();
        if (!missingPermissions.isEmpty()) {
            ActivityCompat.requestPermissions(this,
                    missingPermissions.toArray(new String[0]),
                    PERMISSION_REQUEST_CODE_CASE_SCAN);
            return;
        }
        beginScan(bluetoothAdapter);
    }

    @SuppressLint("MissingPermission")
    private void beginScan(@NonNull BluetoothAdapter bluetoothAdapter) {
        BluetoothLeScanner scanner = bluetoothAdapter.getBluetoothLeScanner();
        if (scanner == null) {
            ToastUtil.toast(getApplicationContext(), getString(R.string.ota_toast_bt_scanner_unavailable));
            return;
        }
        bleScanner = scanner;
        scannedDevices.clear();
        selectedCaseDevice = null;
        dialogCheckedIndex = -1;
        scanDialogAdapter = new DevicesAdapter();
        showScanDialog();
        h6State = H6_STATE_CONNECTING;
        updateProgress(0, getString(R.string.ota_progress_scanning_case));
        updateButtons();
        scanning = true;
        ScanSettings settings = new ScanSettings.Builder()
                .setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY)
                .build();
        mainHandler.removeCallbacks(scanTimeoutRunnable);
        scanner.startScan(null, settings, scanCallback);
        mainHandler.postDelayed(scanTimeoutRunnable, SCAN_TIMEOUT_MS);
    }

    private void showScanDialog() {
        BaseAdapter adapter = scanDialogAdapter;
        if (adapter == null) return;
        AlertDialog.Builder builder = new AlertDialog.Builder(this);
        builder.setTitle(R.string.ota_dialog_scan_case_title);
        builder.setAdapter(adapter, null);
        builder.setNegativeButton(R.string.ota_processing_negative, new DialogInterface.OnClickListener() {
            @Override
            public void onClick(DialogInterface dialog, int which) {
                stopScanIfRunning();
            }
        });
        builder.setNeutralButton(R.string.ota_dialog_rescan, null);
        builder.setPositiveButton(R.string.ota_dialog_connect, null);
        AlertDialog dialog = builder.create();
        dialog.setCancelable(true);
        dialog.setCanceledOnTouchOutside(true);
        dialog.setOnCancelListener(new DialogInterface.OnCancelListener() {
            @Override
            public void onCancel(DialogInterface dialogInterface) {
                handleScanDialogDismissed();
            }
        });
        dialog.setOnShowListener(new DialogInterface.OnShowListener() {
            @Override
            public void onShow(DialogInterface dialogInterface) {
                Button neutral = dialog.getButton(AlertDialog.BUTTON_NEUTRAL);
                if (neutral != null) {
                    neutral.setOnClickListener(new View.OnClickListener() {
                        @Override
                        public void onClick(View v) {
                            restartScanInDialog();
                        }
                    });
                }
                Button positive = dialog.getButton(AlertDialog.BUTTON_POSITIVE);
                positive.setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        if (dialogCheckedIndex < 0 || dialogCheckedIndex >= scannedDevices.size()) {
                            ToastUtil.toast(getApplicationContext(), getString(R.string.ota_toast_select_case));
                            return;
                        }
                        selectedCaseDevice = scannedDevices.get(dialogCheckedIndex);
                        stopScanIfRunning();
                        dialog.dismiss();
                        connectSelectedCase();
                    }
                });
            }
        });
        dialog.setOnDismissListener(new DialogInterface.OnDismissListener() {
            @Override
            public void onDismiss(DialogInterface dialogInterface) {
                handleScanDialogDismissed();
                scanDialog = null;
                scanDialogAdapter = null;
                scanEmptyHint = null;
            }
        });
        scanDialog = dialog;
        dialog.show();
        ListView listView = dialog.getListView();
        if (listView != null) {
            listView.setOnItemClickListener((parent, view, position, id) -> {
                dialogCheckedIndex = position;
                BaseAdapter dialogAdapter = scanDialogAdapter;
                if (dialogAdapter != null) {
                    dialogAdapter.notifyDataSetChanged();
                }
            });
            int fixedContentHeight = dpToPx(3 * 76);
            ViewGroup.LayoutParams params = listView.getLayoutParams();
            params.height = fixedContentHeight;
            listView.setLayoutParams(params);
            listView.setDividerHeight(dpToPx(2));
            listView.setPadding(dpToPx(12), 0, dpToPx(12), 0);

            TextView emptyHint = new TextView(OtaByCaseActivity.this);
            emptyHint.setText(R.string.ota_dialog_scanning_hint);
            emptyHint.setGravity(Gravity.CENTER);
            emptyHint.setPadding(dpToPx(24), 0, dpToPx(24), 0);
            ViewGroup emptyParent = (ViewGroup) listView.getParent();
            if (emptyParent != null) {
                emptyParent.addView(emptyHint, new ViewGroup.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        fixedContentHeight));
            }
            scanEmptyHint = emptyHint;
            listView.setEmptyView(emptyHint);
        }
        if (dialog.getWindow() != null) {
            WindowManager.LayoutParams lp = dialog.getWindow().getAttributes();
            lp.width = (int) (getResources().getDisplayMetrics().widthPixels * 0.75f);
            lp.height = WindowManager.LayoutParams.WRAP_CONTENT;
            dialog.getWindow().setAttributes(lp);
        }
    }

    private void connectSelectedCase() {
        BluetoothDevice device = selectedCaseDevice;
        if (device == null) {
            ToastUtil.toast(getApplicationContext(), getString(R.string.ota_toast_select_case_first));
            return;
        }
        cancelBatteryCheckIfAny();
        resetLocalFlagsForNewSession();
        h6State = H6_STATE_CONNECTING;
        updateProgress(0, getString(R.string.ota_progress_connecting_case_format, resolveDeviceLabel(device)));
        updateButtons();
        OtaByCaseService.sendAction(this,
                OtaByCaseService.ACTION_CONNECT,
                device.getAddress(),
                resolveDeviceLabel(device),
                filePath,
                null);
    }

    private void startUpload() {
        if (h6State == H6_STATE_UPLOADING || h6State == H6_STATE_QUERY_NAND_BEFORE_UPLOAD) {
            return;
        }
        if (TextUtils.isEmpty(filePath)) {
            ToastUtil.toast(getApplicationContext(), getString(R.string.ota_toast_download_pkg_first));
            return;
        }
        if (latestCaseSnapshot == null || !latestCaseSnapshot.connected) {
            ToastUtil.toast(getApplicationContext(), getString(R.string.ota_toast_case_not_connected));
            return;
        }
        File pkgFile = new File(filePath);
        if (!pkgFile.isFile() || pkgFile.length() <= 0) {
            ToastUtil.toast(getApplicationContext(), getString(R.string.ota_toast_pkg_unavailable));
            return;
        }
        beginNandQueryBeforeUpload();
    }

    private void startFormalUpgrade() {
        if (latestCaseSnapshot == null || !latestCaseSnapshot.connected) {
            ToastUtil.toast(getApplicationContext(), getString(R.string.ota_toast_case_not_connected));
            return;
        }
        CaseOtaStore.getInstance().resetLegOta();
        h6ExitRequested = false;
        h6SuccessStopRequested = false;
        h6LeftOtaFinished = false;
        h6RightOtaFinished = false;
        h6LeftOtaActiveSeen = false;
        h6RightOtaActiveSeen = false;
        h6LastProcessedOtaSnapshotMs = -1L;
        h6State = H6_STATE_OTA_RUNNING_LEFT;
        updateProgress(0, getString(R.string.ota_progress_starting_step1));
        updateButtons();
        OtaByCaseService.sendAction(this, OtaByCaseService.ACTION_OTA_ENTER_LEFT);
    }

    private void retryFormalUpgrade() {
        if (latestCaseSnapshot == null || !latestCaseSnapshot.connected) {
            ToastUtil.toast(getApplicationContext(), getString(R.string.ota_toast_case_connection_lost));
            return;
        }
        h6LeftOtaFinished = false;
        h6RightOtaFinished = false;
        h6LeftOtaActiveSeen = false;
        h6RightOtaActiveSeen = false;
        h6LastProcessedOtaSnapshotMs = -1L;
        updateProgress(Math.max(0, latestCaseSnapshot.legTotalProgress), getString(R.string.ota_progress_exiting_for_retry));
        OtaByCaseService.sendAction(this, OtaByCaseService.ACTION_OTA_EXIT_LEFT);
        OtaByCaseService.sendAction(this, OtaByCaseService.ACTION_OTA_EXIT_RIGHT);
        mainHandler.removeCallbacks(h6ExitCompletionFallback);
        mainHandler.postDelayed(new Runnable() {
            @Override
            public void run() {
                startFormalUpgrade();
            }
        }, H6_RETRY_DELAY_MS);
    }

    private void promptReselectCase() {
        AlertDialog alertDialog = new AlertDialog.Builder(this)
                .setTitle(R.string.ota_dialog_reselect_case_title)
                .setMessage(R.string.ota_dialog_reselect_case_message)
                .setNegativeButton(R.string.ota_processing_negative, null)
                .setPositiveButton(R.string.ota_dialog_reselect_case_positive, new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        restartSessionForReselect();
                    }
                })
                .create();
        alertDialog.show();
        UserPromptHelper.applyDefaultDialogWidth(this, alertDialog);
    }

    private void restartSessionForReselect() {
        resetUiToIdle(false);
        OtaByCaseService.stop(this);
        mainHandler.postDelayed(new Runnable() {
            @Override
            public void run() {
                startScanFlow();
            }
        }, 500L);
    }

    private void completeH6Session() {
        if (h6Completed) {
            return;
        }
        h6Completed = true;
        FirmwareUpdateNoticeManager.updateCurrentDeviceHasNewVersion(false);
        h6State = H6_STATE_COMPLETED;
        h6SuccessStopRequested = true;
        mainHandler.removeCallbacks(h6ExitCompletionFallback);
        updateProgress(100, getString(R.string.ota_progress_upgrade_completed));
        updateButtons();
        OtaByCaseService.stop(this);
    }

    private void navigateHome() {
        Intent intent = new Intent(this, HomeActivity.class);
        intent.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        startActivity(intent);
        finish();
    }

    private void handleSnapshot(@NonNull CaseOtaStore.Snapshot snapshot) {
        if (!snapshot.connected) {
            stopBatteryLowPolling();
        }
        if (isBatteryCheckState(h6State)) {
            if (!snapshot.connected) {
                cancelBatteryCheckIfAny();
            } else if (!TextUtils.isEmpty(snapshot.error)) {
                exitBatteryCheckToOrigin(getString(R.string.ota_toast_battery_read_failed));
                return;
            } else {
                String logs = snapshot.logsText;
                if (!TextUtils.isEmpty(logs)) {
                    int eol = logs.indexOf('\n');
                    String head = eol >= 0 ? logs.substring(0, eol) : logs;
                    if (head.startsWith("Box info ready:")
                            && snapshot.updatedAtMs > 0
                            && snapshot.updatedAtMs > h6LastBoxInfoReadyLogAtMs) {
                        h6LastBoxInfoReadyLogAtMs = snapshot.updatedAtMs;
                        mainHandler.removeCallbacks(h6BatteryCheckTimeoutRunnable);
                        mainHandler.postDelayed(h6BatteryCheckTimeoutRunnable,
                                H6_BATTERY_CHECK_FRESH_TIMEOUT_MS);
                    }
                }
                if (shouldCompleteBatteryCheck(snapshot)) {
                    completeBatteryCheck(snapshot);
                    return;
                }
                return;
            }
        }
        if (h6State == H6_STATE_CHECK_LEG_COMM) {
            if (!snapshot.connected) {
                cancelLegCommCheckIfAny();
                return;
            }
            if (!TextUtils.isEmpty(snapshot.error)) {
                failLegCommCheck();
                return;
            }
            boolean leftOk = !TextUtils.isEmpty(snapshot.leftBtAddress);
            boolean rightOk = !TextUtils.isEmpty(snapshot.rightBtAddress);
            if (leftOk && rightOk) {
                completeLegCommCheck();
                return;
            }
            return;
        }
        if (h6State == H6_STATE_QUERY_NAND_BEFORE_UPLOAD) {
            if (!snapshot.connected) {
                cancelNandQueryIfAny();
                return;
            }
            if (!TextUtils.isEmpty(snapshot.error)) {
                exitNandQueryToStartUpload(null);
                return;
            }
            boolean nameReady = !TextUtils.isEmpty(snapshot.nandFirmwareZipName);
            boolean sizeReady = snapshot.nandFirmwareZipSize >= 0;
            boolean snapshotFresh = snapshot.updatedAtMs <= 0
                    || snapshot.updatedAtMs >= h6NandQueryRequestedAtMs - 500L;
            if (nameReady && sizeReady && snapshotFresh) {
                handleNandQueryResult(snapshot);
                return;
            }
            return;
        }
        if (!TextUtils.isEmpty(snapshot.error)) {
            handleErrorSnapshot(snapshot);
            return;
        }

        if (snapshot.connected && !h6BoxInfoRequested) {
            h6BoxInfoRequested = true;
            h6State = H6_STATE_WAIT_BOX_INFO;
            updateProgress(0, getString(R.string.ota_progress_reading_case_state));
            updateButtons();
            OtaByCaseService.sendAction(this, OtaByCaseService.ACTION_QUERY_ALL);
        }

        if (isOtaRunningState(h6State)) {
            handleRunningOtaSnapshot(snapshot);
            return;
        }

        if (h6State == H6_STATE_UPLOADING || h6State == H6_STATE_WAIT_ZIP_PREPARE) {
            if (isZipPrepareFailed(snapshot)) {
                h6State = H6_STATE_READY_UPLOAD;
                updateProgress(100, getString(R.string.ota_progress_zip_verify_failed_format, resolveZipPrepareFailure(snapshot)));
                updateButtons();
                return;
            }
            if ("done".equals(snapshot.zipPrepareState)) {
                h6State = H6_STATE_READY_OTA;
                updateProgress(100, getString(R.string.ota_progress_pkg_verified_ready));
                updateButtons();
                return;
            }
            if (snapshot.uploadSessionActive || isUploadState(snapshot.uploadSubState)) {
                updateProgress(snapshot.uploadProgress, buildUploadProgressMessage(snapshot));
            } else if (isWaitingZipPrepare(snapshot)) {
                updateProgress(100, buildZipPrepareWaitingMessage(snapshot));
            }
            return;
        }

        if (isZipPrepareFailed(snapshot)) {
            h6State = H6_STATE_READY_UPLOAD;
            updateProgress(100, getString(R.string.ota_progress_zip_verify_failed_format, resolveZipPrepareFailure(snapshot)));
            updateButtons();
            return;
        }

        if (snapshot.uploadSessionActive || isUploadState(snapshot.uploadSubState)) {
            h6State = H6_STATE_UPLOADING;
            updateProgress(snapshot.uploadProgress,
                    buildUploadProgressMessage(snapshot));
            updateButtons();
            return;
        }

        if (isWaitingZipPrepare(snapshot)) {
            h6State = H6_STATE_WAIT_ZIP_PREPARE;
            updateProgress(100, buildZipPrepareWaitingMessage(snapshot));
            updateButtons();
            return;
        }

        if ("done".equals(snapshot.zipPrepareState)) {
            h6State = H6_STATE_READY_OTA;
            updateProgress(100, getString(R.string.ota_progress_pkg_verified_ready));
            updateButtons();
            return;
        }

        if (snapshot.connected) {
            updateConnectedState(snapshot);
        } else if (h6SuccessStopRequested) {
            updateButtons();
        }
    }

    private void handleRunningOtaSnapshot(@NonNull CaseOtaStore.Snapshot snapshot) {
        if (isOtaFailed(snapshot)) {
            h6State = H6_STATE_OTA_FAILED;
            h6ExitRequested = false;
            mainHandler.removeCallbacks(h6ExitCompletionFallback);
            updateProgress(Math.max(0, snapshot.legTotalProgress), getString(R.string.ota_progress_formal_upgrade_failed_format, resolveOtaFailure(snapshot)));
            updateButtons();
            return;
        }
        long nowMs = snapshot.updatedAtMs;
        if (nowMs > 0 && nowMs == h6LastProcessedOtaSnapshotMs) {
            return;
        }
        h6LastProcessedOtaSnapshotMs = nowMs;
        if (snapshot.leftInOta) {
            h6LeftOtaActiveSeen = true;
        }
        if (snapshot.rightInOta) {
            h6RightOtaActiveSeen = true;
        }
        boolean terminalState = "complete".equals(snapshot.legOtaState) || "idle".equals(snapshot.legOtaState);
        if (h6State == H6_STATE_OTA_RUNNING_LEFT && !h6LeftOtaFinished && h6LeftOtaActiveSeen) {
            if (terminalState && !snapshot.leftInOta) {
                h6LeftOtaFinished = true;
            } else if (snapshot.legLeftProgress >= 100 && !snapshot.leftInOta) {
                h6LeftOtaFinished = true;
            }
        }
        if (h6State == H6_STATE_OTA_RUNNING_RIGHT && !h6RightOtaFinished && h6RightOtaActiveSeen) {
            if (terminalState && !snapshot.rightInOta) {
                h6RightOtaFinished = true;
            } else if (snapshot.legRightProgress >= 100 && !snapshot.rightInOta) {
                h6RightOtaFinished = true;
            }
        }
        if (h6State == H6_STATE_OTA_RUNNING
                && !h6LeftOtaFinished
                && !h6RightOtaFinished
                && h6LeftOtaActiveSeen
                && h6RightOtaActiveSeen) {
            if (terminalState && !snapshot.leftInOta && !snapshot.rightInOta) {
                h6LeftOtaFinished = true;
                h6RightOtaFinished = true;
            } else if (snapshot.legLeftProgress >= 100
                    && snapshot.legRightProgress >= 100
                    && !snapshot.leftInOta
                    && !snapshot.rightInOta) {
                h6LeftOtaFinished = true;
                h6RightOtaFinished = true;
            }
        }
        if (h6State == H6_STATE_OTA_RUNNING_LEFT && h6LeftOtaFinished && !h6RightOtaFinished) {
            h6State = H6_STATE_OTA_RUNNING_RIGHT;
            updateProgress(50, getString(R.string.ota_progress_step2));
            updateButtons();
            OtaByCaseService.sendAction(this, OtaByCaseService.ACTION_OTA_ENTER_RIGHT);
        }
        int progress = Math.max(0, snapshot.legTotalProgress);
        updateProgress(progress, formatOtaProgress(snapshot));
        updateButtons();
        boolean bothDone = h6LeftOtaFinished && h6RightOtaFinished;
        if (bothDone && !h6ExitRequested) {
            h6ExitRequested = true;
            h6ExitRequestedAtMs = System.currentTimeMillis();
            updateProgress(100, getString(R.string.ota_progress_completing));
            OtaByCaseService.sendAction(this, OtaByCaseService.ACTION_OTA_EXIT_LEFT);
            OtaByCaseService.sendAction(this, OtaByCaseService.ACTION_OTA_EXIT_RIGHT);
            mainHandler.removeCallbacks(h6ExitCompletionFallback);
            mainHandler.postDelayed(h6ExitCompletionFallback, H6_EXIT_GRACE_MS);
            return;
        }
        if (h6ExitRequested && bothDone) {
            boolean legsExited = !snapshot.leftInOta && !snapshot.rightInOta
                    && !snapshot.legLeftInOta && !snapshot.legRightInOta;
            if (legsExited || System.currentTimeMillis() - h6ExitRequestedAtMs >= H6_EXIT_GRACE_MS) {
                completeH6Session();
            }
        }
    }

    private boolean isOtaRunningState(int state) {
        return state == H6_STATE_OTA_RUNNING
                || state == H6_STATE_OTA_RUNNING_LEFT
                || state == H6_STATE_OTA_RUNNING_RIGHT;
    }

    private void updateConnectedState(@NonNull CaseOtaStore.Snapshot snapshot) {
        int s = h6State;
        boolean allowed = s == H6_STATE_WAIT_BOX_INFO
                || s == H6_STATE_CONNECTING
                || s == H6_STATE_IDLE
                || s == H6_STATE_READY_UPLOAD;
        if (!allowed) {
            return;
        }
        if (snapshot.boxBattery < 0) {
            stopBatteryLowPolling();
            h6State = H6_STATE_WAIT_BOX_INFO;
            updateProgress(0, getString(R.string.ota_progress_reading_case_info));
            updateButtons();
            return;
        }
        if (snapshot.boxBattery < MIN_CASE_BATTERY_LEVEL_FOR_OTA) {
            h6State = H6_STATE_WAIT_BOX_INFO;
            updateProgress(0, getString(R.string.ota_progress_case_battery_low_format,
                    snapshot.boxBattery, MIN_CASE_BATTERY_LEVEL_FOR_OTA));
            updateButtons();
            startBatteryLowPolling();
            return;
        }
        stopBatteryLowPolling();
        h6State = H6_STATE_READY_UPLOAD;
        String chargingStr = snapshot.boxCharging
                ? getString(R.string.ota_progress_charging_yes)
                : getString(R.string.ota_progress_charging_no);
        updateProgress(0, getString(R.string.ota_progress_case_connected_format,
                snapshot.boxBattery, chargingStr));
        updateButtons();
    }

    private void handleErrorSnapshot(@NonNull CaseOtaStore.Snapshot snapshot) {
        String error = snapshot.error;
        stopBatteryLowPolling();
        if (isOtaRunningState(h6State) || h6State == H6_STATE_OTA_FAILED) {
            h6State = H6_STATE_OTA_FAILED;
            h6ExitRequested = false;
            mainHandler.removeCallbacks(h6ExitCompletionFallback);
            updateProgress(Math.max(0, snapshot.legTotalProgress), getString(R.string.ota_progress_formal_upgrade_failed_format, error));
            updateButtons();
            return;
        }
        if (h6State == H6_STATE_UPLOADING) {
            h6State = H6_STATE_READY_UPLOAD;
            updateProgress(Math.max(0, snapshot.uploadProgress), getString(R.string.ota_progress_upload_failed_format, error));
            updateButtons();
            return;
        }
        if (h6State == H6_STATE_WAIT_ZIP_PREPARE) {
            h6State = H6_STATE_READY_UPLOAD;
            updateProgress(100, getString(R.string.ota_progress_zip_verify_failed_format, error));
            updateButtons();
            return;
        }
        if (h6State == H6_STATE_CONNECTING) {
            h6State = H6_STATE_IDLE;
            updateProgress(0, getString(R.string.ota_progress_case_connect_failed_format, error));
            updateButtons();
            return;
        }
        if (h6State == H6_STATE_WAIT_BOX_INFO) {
            h6State = H6_STATE_IDLE;
            updateProgress(0, getString(R.string.ota_progress_case_info_read_failed_format, error));
            updateButtons();
            return;
        }
        updateProgress(0, error);
        updateButtons();
    }

    private boolean isUploadState(@Nullable String subState) {
        return "running".equals(subState)
                || "paused".equals(subState)
                || "starting".equals(subState)
                || "resuming".equals(subState)
                || "pausing".equals(subState)
                || "stopping".equals(subState);
    }

    private boolean isWaitingZipPrepare(@NonNull CaseOtaStore.Snapshot snapshot) {
        if ("done".equals(snapshot.zipPrepareState)) {
            return false;
        }
        if ("complete".equals(snapshot.uploadSubState)) {
            return true;
        }
        return "waiting".equals(snapshot.zipPrepareState)
                || "processing".equals(snapshot.zipPrepareState)
                || "running".equals(snapshot.zipPrepareState);
    }

    private boolean isZipPrepareFailed(@NonNull CaseOtaStore.Snapshot snapshot) {
        return "failed".equals(snapshot.zipPrepareState);
    }

    private boolean isOtaFailed(@NonNull CaseOtaStore.Snapshot snapshot) {
        return "failed".equals(snapshot.legOtaState) || "aborted".equals(snapshot.legOtaState);
    }

    @NonNull
    private String resolveZipPrepareFailure(@NonNull CaseOtaStore.Snapshot snapshot) {
        String detail = removeAckLines(snapshot.detail);
        return TextUtils.isEmpty(detail) ? getString(R.string.ota_progress_case_rejected_pkg) : detail;
    }

    @NonNull
    private String resolveOtaFailure(@NonNull CaseOtaStore.Snapshot snapshot) {
        String detail = removeAckLines(snapshot.detail);
        if (!TextUtils.isEmpty(detail) && !"Leg OTA".equals(detail)) {
            return detail;
        }
        return snapshot.legOtaState;
    }

    private boolean isCaseBatteryReady() {
        return latestCaseSnapshot != null && latestCaseSnapshot.boxBattery >= MIN_CASE_BATTERY_LEVEL_FOR_OTA;
    }

    private int getPhoneBatteryPercent() {
        try {
            IntentFilter filter = new IntentFilter(Intent.ACTION_BATTERY_CHANGED);
            Intent status = registerReceiver(null, filter);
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
            LogUtil.w("getPhoneBatteryPercent failed: " + t.getMessage());
            return -1;
        }
    }

    private boolean isBatteryCheckState(int state) {
        return state == H6_STATE_CHECK_BATTERY_BEFORE_UPLOAD
                || state == H6_STATE_CHECK_BATTERY_BEFORE_OTA;
    }

    private void beginBatteryCheck(int target) {
        if (isBatteryCheckState(h6State)
                || h6BatteryCheckTarget != H6_BATTERY_CHECK_TARGET_NONE) {
            return;
        }
        if (latestCaseSnapshot == null || !latestCaseSnapshot.connected) {
            ToastUtil.toast(getApplicationContext(), getString(R.string.ota_toast_case_not_connected));
            return;
        }
        cancelBatteryCheckIfAny();
        h6BatteryCheckTarget = target;
        h6BatteryCheckOriginState = h6State;
        h6BatteryCheckRestoreProgress = mProgressSkb.getProgress();
        CharSequence restore = mProgressTv.getText();
        h6BatteryCheckRestoreMessage = restore == null ? "" : restore.toString();
        h6BatteryCheckRequestedAtMs = System.currentTimeMillis();
        h6LastBoxInfoReadyLogAtMs = 0L;
        h6BatteryCheckStartSnapshot = new CaseOtaStore.Snapshot(latestCaseSnapshot);
        h6BatteryCheckStartSnapshot.boxBattery = -1;
        h6BatteryCheckStartSnapshot.boxCharging = false;
        h6BatteryCheckStartSnapshot.boxDischarging = false;
        h6BatteryCheckStartSnapshot.boxVoltageMv = -1;
        h6BatteryCheckStartSnapshot.boxCurrentMa = 0;
        h6BatteryCheckStartSnapshot.caseState = "";
        h6BatteryCheckStartSnapshot.wifiState = 0;
        h6BatteryCheckStartSnapshot.boxOtaState = "";
        h6BatteryCheckStartSnapshot.boxOtaStateRaw = 0;

        if (target == H6_BATTERY_CHECK_TARGET_UPLOAD) {
            h6State = H6_STATE_CHECK_BATTERY_BEFORE_UPLOAD;
            updateProgress(0, getString(R.string.ota_progress_reading_latest_battery));
        } else {
            h6State = H6_STATE_CHECK_BATTERY_BEFORE_OTA;
            updateProgress(100, getString(R.string.ota_progress_reading_latest_battery));
        }
        updateButtons();
        OtaByCaseService.sendAction(this, OtaByCaseService.ACTION_QUERY_BOX);
        mainHandler.postDelayed(h6BatteryCheckTimeoutRunnable, H6_BATTERY_CHECK_TIMEOUT_MS);
    }

    private boolean shouldCompleteBatteryCheck(@NonNull CaseOtaStore.Snapshot snapshot) {
        if (snapshot.boxBattery < 0) {
            return false;
        }
        CaseOtaStore.Snapshot start = h6BatteryCheckStartSnapshot;
        if (start == null) {
            return true;
        }
        if (snapshot.boxBattery != start.boxBattery) return true;
        if (snapshot.boxCharging != start.boxCharging) return true;
        if (snapshot.boxDischarging != start.boxDischarging) return true;
        if (snapshot.boxVoltageMv != start.boxVoltageMv) return true;
        if (snapshot.boxCurrentMa != start.boxCurrentMa) return true;
        if (!TextUtils.equals(snapshot.caseState, start.caseState)) return true;
        if (snapshot.wifiState != start.wifiState) return true;
        if (!TextUtils.equals(snapshot.boxOtaState, start.boxOtaState)) return true;
        if (snapshot.boxOtaStateRaw != start.boxOtaStateRaw) return true;
        String logs = snapshot.logsText;
        if (!TextUtils.isEmpty(logs)) {
            int eol = logs.indexOf('\n');
            String head = eol >= 0 ? logs.substring(0, eol) : logs;
            if (head.startsWith("Box info ready:")) {
                return snapshot.updatedAtMs >= h6BatteryCheckRequestedAtMs;
            }
        }
        return false;
    }

    private void completeBatteryCheck(@NonNull CaseOtaStore.Snapshot snapshot) {
        mainHandler.removeCallbacks(h6BatteryCheckTimeoutRunnable);
        int target = h6BatteryCheckTarget;
        h6BatteryCheckTarget = H6_BATTERY_CHECK_TARGET_NONE;
        h6BatteryCheckStartSnapshot = null;

        if (snapshot.boxBattery < MIN_CASE_BATTERY_LEVEL_FOR_OTA) {
            if (target == H6_BATTERY_CHECK_TARGET_UPLOAD) {
                updateConnectedState(snapshot);
            } else {
                restoreBatteryCheckOrigin();
                ToastUtil.toast(getApplicationContext(), getString(R.string.ota_toast_case_battery_low_format, MIN_CASE_BATTERY_LEVEL_FOR_OTA));
            }
            return;
        }

        int phoneBattery = getPhoneBatteryPercent();
        if (phoneBattery < 0) {
            ToastUtil.toast(getApplicationContext(), getString(R.string.ota_toast_phone_battery_unreadable));
        } else if (phoneBattery < MIN_PHONE_BATTERY_LEVEL_FOR_OTA) {
            restoreBatteryCheckOrigin();
            ToastUtil.toast(getApplicationContext(), getString(R.string.ota_toast_phone_battery_low_format, phoneBattery, MIN_PHONE_BATTERY_LEVEL_FOR_OTA));
            return;
        }

        if (target == H6_BATTERY_CHECK_TARGET_UPLOAD) {
            startUpload();
        } else if (target == H6_BATTERY_CHECK_TARGET_START_OTA) {
            if (mNeedLegInCaseCheck) {
                beginLegCommCheck(H6_LEG_COMM_CHECK_TARGET_START_OTA);
            } else {
                startFormalUpgrade();
            }
        } else if (target == H6_BATTERY_CHECK_TARGET_RETRY_OTA) {
            if (mNeedLegInCaseCheck) {
                beginLegCommCheck(H6_LEG_COMM_CHECK_TARGET_RETRY_OTA);
            } else {
                retryFormalUpgrade();
            }
        } else {
            restoreBatteryCheckOrigin();
        }
    }

    private void exitBatteryCheckToOrigin(@NonNull String toast) {
        mainHandler.removeCallbacks(h6BatteryCheckTimeoutRunnable);
        h6BatteryCheckTarget = H6_BATTERY_CHECK_TARGET_NONE;
        h6BatteryCheckStartSnapshot = null;
        restoreBatteryCheckOrigin();
        ToastUtil.toast(getApplicationContext(), toast);
    }

    private void restoreBatteryCheckOrigin() {
        h6State = h6BatteryCheckOriginState;
        updateButtons();
        updateProgress(h6BatteryCheckRestoreProgress, h6BatteryCheckRestoreMessage);
    }

    private void cancelBatteryCheckIfAny() {
        if (!isBatteryCheckState(h6State) && h6BatteryCheckTarget == H6_BATTERY_CHECK_TARGET_NONE) {
            return;
        }
        mainHandler.removeCallbacks(h6BatteryCheckTimeoutRunnable);
        h6BatteryCheckTarget = H6_BATTERY_CHECK_TARGET_NONE;
        h6BatteryCheckStartSnapshot = null;
        if (isBatteryCheckState(h6State)) {
            restoreBatteryCheckOrigin();
        }
    }

    private void beginLegCommCheck(int target) {
        CaseOtaStore store = CaseOtaStore.getInstance();
        h6LegCommCheckTarget = target;
        h6LegCommCheckStartSnapshot = new CaseOtaStore.Snapshot(store.getSnapshot());
        h6LegCommCheckRequestedAtMs = System.currentTimeMillis();
        h6LeftOtaFinished = false;
        h6RightOtaFinished = false;
        h6State = H6_STATE_CHECK_LEG_COMM;
        updateProgress(100, getString(R.string.ota_progress_checking_comm));
        updateButtons();
        store.updateLegBtAddressInfo(0, "", "");
        store.updateLegBtAddressInfo(1, "", "");
        OtaByCaseService.sendAction(this, OtaByCaseService.ACTION_QUERY_LEFT_BT_ADDR);
        OtaByCaseService.sendAction(this, OtaByCaseService.ACTION_QUERY_RIGHT_BT_ADDR);
        mainHandler.removeCallbacks(h6LegCommCheckTimeoutRunnable);
        mainHandler.postDelayed(h6LegCommCheckTimeoutRunnable, H6_LEG_COMM_CHECK_TIMEOUT_MS);
    }

    private void completeLegCommCheck() {
        mainHandler.removeCallbacks(h6LegCommCheckTimeoutRunnable);
        int target = h6LegCommCheckTarget;
        h6LegCommCheckTarget = H6_LEG_COMM_CHECK_TARGET_NONE;
        h6LegCommCheckStartSnapshot = null;
        if (target == H6_LEG_COMM_CHECK_TARGET_START_OTA) {
            startFormalUpgrade();
        } else if (target == H6_LEG_COMM_CHECK_TARGET_RETRY_OTA) {
            retryFormalUpgrade();
        } else {
            h6State = H6_STATE_READY_OTA;
            updateProgress(100, getString(R.string.ota_progress_pkg_verified_ready));
            updateButtons();
        }
    }

    private void failLegCommCheck() {
        cancelLegCommCheckIfAny();
        h6State = H6_STATE_OTA_FAILED;
        h6ExitRequested = false;
        mainHandler.removeCallbacks(h6ExitCompletionFallback);
        updateProgress(0, getString(R.string.ota_progress_comm_check_failed));
        updateButtons();
    }

    private void cancelLegCommCheckIfAny() {
        if (h6State != H6_STATE_CHECK_LEG_COMM && h6LegCommCheckTarget == H6_LEG_COMM_CHECK_TARGET_NONE) {
            return;
        }
        mainHandler.removeCallbacks(h6LegCommCheckTimeoutRunnable);
        h6LegCommCheckTarget = H6_LEG_COMM_CHECK_TARGET_NONE;
        h6LegCommCheckStartSnapshot = null;
        if (h6State == H6_STATE_CHECK_LEG_COMM) {
            h6State = H6_STATE_READY_OTA;
            updateProgress(100, getString(R.string.ota_progress_pkg_verified_ready));
            updateButtons();
        }
    }

    private void cancelNandQueryIfAny() {
        dismissSkipUploadDialogIfAny();
        if (h6State != H6_STATE_QUERY_NAND_BEFORE_UPLOAD) {
            return;
        }
        mainHandler.removeCallbacks(h6NandQueryTimeoutRunnable);
        h6State = H6_STATE_READY_UPLOAD;
        updateButtons();
    }

    private void dismissSkipUploadDialogIfAny() {
        AlertDialog dialog = skipUploadDialog;
        if (dialog != null && dialog.isShowing()) {
            try {
                dialog.dismiss();
            } catch (Exception ignored) {
            }
        }
        skipUploadDialog = null;
    }

    private void beginNandQueryBeforeUpload() {
        dismissSkipUploadDialogIfAny();
        skipUploadDialogShown = false;
        h6State = H6_STATE_QUERY_NAND_BEFORE_UPLOAD;
        updateProgress(0, getString(R.string.ota_progress_querying_nand_before_upload));
        updateButtons();
        h6NandQueryRequestedAtMs = System.currentTimeMillis();
        mainHandler.removeCallbacks(h6NandQueryTimeoutRunnable);
        mainHandler.postDelayed(h6NandQueryTimeoutRunnable, H6_NAND_QUERY_TIMEOUT_MS);
        OtaByCaseService.sendAction(this, OtaByCaseService.ACTION_QUERY_NAND);
    }

    private void exitNandQueryToStartUpload(@Nullable String toastMessage) {
        if (h6State != H6_STATE_QUERY_NAND_BEFORE_UPLOAD) {
            return;
        }
        mainHandler.removeCallbacks(h6NandQueryTimeoutRunnable);
        dismissSkipUploadDialogIfAny();
        skipUploadDialogShown = false;
        h6State = H6_STATE_UPLOADING;
        updateProgress(0, getString(R.string.ota_progress_uploading_pkg));
        updateButtons();
        if (!TextUtils.isEmpty(toastMessage)) {
            ToastUtil.toast(getApplicationContext(), toastMessage);
        }
        OtaByCaseService.sendAction(this, OtaByCaseService.ACTION_UPLOAD_START);
    }

    private void exitNandQueryToResumeUpload() {
        if (h6State != H6_STATE_QUERY_NAND_BEFORE_UPLOAD) {
            return;
        }
        mainHandler.removeCallbacks(h6NandQueryTimeoutRunnable);
        dismissSkipUploadDialogIfAny();
        skipUploadDialogShown = false;
        h6State = H6_STATE_UPLOADING;
        updateProgress(100, getString(R.string.ota_progress_user_skip_upload_waiting_verify));
        updateButtons();
        OtaByCaseService.sendAction(this, OtaByCaseService.ACTION_UPLOAD_START_RESUME);
    }

    private boolean matchZipWithSnapshot(@NonNull CaseOtaStore.Snapshot snapshot) {
        if (TextUtils.isEmpty(filePath)) {
            return false;
        }
        File localFile = new File(filePath);
        if (!localFile.isFile() || localFile.length() <= 0) {
            return false;
        }
        String localName = localFile.getName();
        long localSize = localFile.length();
        boolean nameMatch = TextUtils.equals(localName, snapshot.nandFirmwareZipName);
        boolean sizeMatch = snapshot.nandFirmwareZipSize > 0 && snapshot.nandFirmwareZipSize == localSize;
        return nameMatch && sizeMatch;
    }

    private void handleNandQueryResult(@NonNull CaseOtaStore.Snapshot snapshot) {
        if (skipUploadDialogShown) {
            return;
        }
        if (matchZipWithSnapshot(snapshot)) {
            showSkipUploadDialog();
        } else {
            exitNandQueryToStartUpload(null);
        }
    }

    private void showSkipUploadDialog() {
        if (skipUploadDialogShown) {
            return;
        }
        dismissSkipUploadDialogIfAny();
        skipUploadDialogShown = true;
        AlertDialog.Builder builder = new AlertDialog.Builder(this);
        builder.setMessage(getString(R.string.ota_dialog_skip_upload_message));
        builder.setNegativeButton(R.string.ota_dialog_skip_upload_negative, new DialogInterface.OnClickListener() {
            @Override
            public void onClick(DialogInterface dialog, int which) {
                dismissSkipUploadDialogIfAny();
                exitNandQueryToStartUpload(null);
            }
        });
        builder.setPositiveButton(R.string.ota_dialog_skip_upload_positive, new DialogInterface.OnClickListener() {
            @Override
            public void onClick(DialogInterface dialog, int which) {
                dismissSkipUploadDialogIfAny();
                exitNandQueryToResumeUpload();
            }
        });
        builder.setCancelable(false);
        AlertDialog alertDialog = builder.create();
        skipUploadDialog = alertDialog;
        alertDialog.show();
        if (alertDialog.getWindow() != null) {
            WindowManager.LayoutParams lp = alertDialog.getWindow().getAttributes();
            lp.width = (int) (getResources().getDisplayMetrics().widthPixels * 0.8f);
            lp.gravity = Gravity.CENTER;
            alertDialog.getWindow().setAttributes(lp);
        }
    }

    private void resetLocalFlagsForNewSession() {
        cancelBatteryCheckIfAny();
        cancelLegCommCheckIfAny();
        cancelNandQueryIfAny();
        stopBatteryLowPolling();
        dismissSkipUploadDialogIfAny();
        skipUploadDialogShown = false;
        h6Completed = false;
        h6BoxInfoRequested = false;
        h6ExitRequested = false;
        h6SuccessStopRequested = false;
        h6ExitRequestedAtMs = 0L;
        h6LeftOtaFinished = false;
        h6RightOtaFinished = false;
        h6LeftOtaActiveSeen = false;
        h6RightOtaActiveSeen = false;
        h6LastProcessedOtaSnapshotMs = -1L;
        mainHandler.removeCallbacks(h6ExitCompletionFallback);
        CaseOtaStore.getInstance().resetLegOta();
    }

    private void resetUiToIdle(boolean clearSelectedDevice) {
        resetLocalFlagsForNewSession();
        h6State = H6_STATE_IDLE;
        if (clearSelectedDevice) {
            selectedCaseDevice = null;
        }
        latestCaseSnapshot = null;
        updateButtons();
        if (!TextUtils.isEmpty(filePath)) {
            updateProgress(0, getString(R.string.ota_progress_pkg_ready));
        }
    }

    private void updateButtons() {
        if (TextUtils.isEmpty(filePath)) {
            mDownloadBtn.setVisibility(View.VISIBLE);
            mDownloadBtn.setEnabled(true);
            mDownloadBtn.setText(R.string.ota_start_download);
            mUpgradeBtn.setVisibility(View.GONE);
            mReselectCaseTv.setVisibility(View.GONE);
            mOtaKeepHintTv.setVisibility(View.GONE);
            updateStepperUi();
            return;
        }

        mUpgradeBtn.setVisibility(View.VISIBLE);
        switch (h6State) {
            case H6_STATE_IDLE:
                mUpgradeBtn.setEnabled(true);
                mUpgradeBtn.setText(R.string.ota_btn_start_upgrade);
                mDownloadBtn.setVisibility(View.GONE);
                mReselectCaseTv.setVisibility(View.GONE);
                break;
            case H6_STATE_CONNECTING:
                mUpgradeBtn.setEnabled(false);
                mUpgradeBtn.setText(R.string.ota_btn_connecting);
                mDownloadBtn.setVisibility(View.GONE);
                mReselectCaseTv.setVisibility(View.GONE);
                break;
            case H6_STATE_WAIT_BOX_INFO:
                mDownloadBtn.setVisibility(View.GONE);
                if (isCaseBatteryReady()) {
                    mUpgradeBtn.setEnabled(true);
                    mUpgradeBtn.setText(R.string.ota_dialog_next);
                    mReselectCaseTv.setVisibility(View.VISIBLE);
                    mReselectCaseTv.setEnabled(true);
                } else {
                    mUpgradeBtn.setEnabled(false);
                    mUpgradeBtn.setText(R.string.ota_btn_waiting_case_info);
                    mReselectCaseTv.setVisibility(View.VISIBLE);
                    mReselectCaseTv.setEnabled(true);
                }
                break;
            case H6_STATE_READY_UPLOAD:
                mUpgradeBtn.setEnabled(true);
                mUpgradeBtn.setText(R.string.ota_dialog_next);
                mDownloadBtn.setVisibility(View.GONE);
                mReselectCaseTv.setVisibility(View.VISIBLE);
                mReselectCaseTv.setEnabled(true);
                break;
            case H6_STATE_CHECK_BATTERY_BEFORE_UPLOAD:
                mUpgradeBtn.setEnabled(false);
                mUpgradeBtn.setText(R.string.ota_btn_reading_battery);
                mDownloadBtn.setVisibility(View.GONE);
                mReselectCaseTv.setVisibility(View.VISIBLE);
                mReselectCaseTv.setEnabled(false);
                break;
            case H6_STATE_QUERY_NAND_BEFORE_UPLOAD:
                mUpgradeBtn.setEnabled(false);
                mUpgradeBtn.setText(R.string.ota_btn_querying_case_pkg);
                mDownloadBtn.setVisibility(View.GONE);
                mReselectCaseTv.setVisibility(View.VISIBLE);
                mReselectCaseTv.setEnabled(false);
                break;
            case H6_STATE_UPLOADING:
                mUpgradeBtn.setEnabled(false);
                mUpgradeBtn.setText(R.string.ota_btn_uploading);
                mDownloadBtn.setVisibility(View.GONE);
                mReselectCaseTv.setVisibility(View.GONE);
                mOtaKeepHintTv.setVisibility(View.VISIBLE);
                break;
            case H6_STATE_WAIT_ZIP_PREPARE:
                mUpgradeBtn.setEnabled(false);
                mUpgradeBtn.setText(R.string.ota_btn_waiting_verify);
                mDownloadBtn.setVisibility(View.GONE);
                mReselectCaseTv.setVisibility(View.GONE);
                break;
            case H6_STATE_READY_OTA:
                mUpgradeBtn.setEnabled(true);
                mUpgradeBtn.setText(R.string.ota_dialog_next);
                mDownloadBtn.setVisibility(View.GONE);
                mReselectCaseTv.setVisibility(View.GONE);
                break;
            case H6_STATE_CHECK_BATTERY_BEFORE_OTA:
                mUpgradeBtn.setEnabled(false);
                mUpgradeBtn.setText(R.string.ota_btn_reading_battery);
                mDownloadBtn.setVisibility(View.GONE);
                if (h6BatteryCheckOriginState == H6_STATE_OTA_FAILED) {
                    mReselectCaseTv.setVisibility(View.VISIBLE);
                    mReselectCaseTv.setEnabled(false);
                } else {
                    mReselectCaseTv.setVisibility(View.GONE);
                }
                break;
            case H6_STATE_CHECK_LEG_COMM:
                mUpgradeBtn.setEnabled(false);
                mUpgradeBtn.setText(R.string.ota_btn_checking_comm);
                mDownloadBtn.setVisibility(View.GONE);
                if (h6LegCommCheckTarget == H6_LEG_COMM_CHECK_TARGET_RETRY_OTA) {
                    mReselectCaseTv.setVisibility(View.VISIBLE);
                    mReselectCaseTv.setEnabled(false);
                } else {
                    mReselectCaseTv.setVisibility(View.GONE);
                }
                break;
            case H6_STATE_OTA_RUNNING:
            case H6_STATE_OTA_RUNNING_LEFT:
            case H6_STATE_OTA_RUNNING_RIGHT:
                mUpgradeBtn.setEnabled(false);
                mUpgradeBtn.setText(R.string.ota_btn_upgrading);
                mDownloadBtn.setVisibility(View.GONE);
                mReselectCaseTv.setVisibility(View.GONE);
                break;
            case H6_STATE_OTA_FAILED:
                mUpgradeBtn.setEnabled(true);
                mUpgradeBtn.setText(R.string.ota_btn_retry_formal_upgrade);
                mDownloadBtn.setVisibility(View.GONE);
                mReselectCaseTv.setVisibility(View.VISIBLE);
                mReselectCaseTv.setEnabled(true);
                break;
            case H6_STATE_COMPLETED:
                mUpgradeBtn.setEnabled(true);
                mUpgradeBtn.setText(R.string.ota_btn_complete);
                mDownloadBtn.setVisibility(View.GONE);
                mReselectCaseTv.setVisibility(View.GONE);
                break;
            default:
                mUpgradeBtn.setEnabled(false);
                mDownloadBtn.setVisibility(View.GONE);
                mReselectCaseTv.setVisibility(View.GONE);
                break;
        }
        updateStepperUi();
    }

    private void updateProgress(int progress, @NonNull String message) {
        mProgressSkb.setProgress(Math.max(0, Math.min(100, progress)));
        mProgressTv.setText(message);
        if (mOtaStageDescTv != null) {
            mOtaStageDescTv.setText(message);
        }
    }

    private int resolveOtaStep() {
        if (mDownloadInProgress) {
            return STEP_DOWNLOAD;
        }
        if (TextUtils.isEmpty(filePath)) {
            return STEP_NOT_STARTED;
        }
        if (h6State == H6_STATE_CONNECTING
                || h6State == H6_STATE_WAIT_BOX_INFO
                || h6State == H6_STATE_READY_UPLOAD
                || h6State == H6_STATE_CHECK_BATTERY_BEFORE_UPLOAD
                || h6State == H6_STATE_QUERY_NAND_BEFORE_UPLOAD) {
            return STEP_CONNECT_CASE;
        }
        if (h6State == H6_STATE_UPLOADING
                || h6State == H6_STATE_WAIT_ZIP_PREPARE
                || h6State == H6_STATE_READY_OTA) {
            return STEP_TRANSFER;
        }
        if (h6State == H6_STATE_CHECK_BATTERY_BEFORE_OTA
                || h6State == H6_STATE_CHECK_LEG_COMM
                || h6State == H6_STATE_OTA_RUNNING
                || h6State == H6_STATE_OTA_RUNNING_LEFT
                || h6State == H6_STATE_OTA_RUNNING_RIGHT
                || h6State == H6_STATE_OTA_FAILED
                || h6State == H6_STATE_COMPLETED) {
            return STEP_WRITE;
        }
        // H6_STATE_IDLE：包已就绪，等待开始连接眼镜盒。
        return STEP_CONNECT_CASE;
    }

    @NonNull
    private String resolveStageDescText(int step) {
        switch (step) {
            case STEP_DOWNLOAD:
                return getString(R.string.ota_by_case_step_download);
            case STEP_CONNECT_CASE:
                return getString(R.string.ota_by_case_step_connect_case);
            case STEP_TRANSFER:
                return getString(R.string.ota_by_case_step_transfer);
            case STEP_WRITE:
                return getString(R.string.ota_by_case_step_write);
            default:
                return getString(R.string.ota_by_case_step_download);
        }
    }

    private void updateStepperUi() {
        if (mOtaStep1Icon == null) {
            return;
        }
        int step = resolveOtaStep();
        boolean allDone = h6State == H6_STATE_COMPLETED;
        boolean failed = h6State == H6_STATE_OTA_FAILED;

        applyStepState(mOtaStep1Icon, mOtaStep1Label, STEP_DOWNLOAD, step, allDone, failed,
                R.drawable.ic_ota_download_active, R.drawable.ic_ota_download_inactive);
        applyStepState(mOtaStep2Icon, mOtaStep2Label, STEP_CONNECT_CASE, step, allDone, failed,
                R.drawable.ic_ota_case_connect_active, R.drawable.ic_ota_case_connect_inactive);
        applyStepState(mOtaStep3Icon, mOtaStep3Label, STEP_TRANSFER, step, allDone, failed,
                R.drawable.ic_ota_trans_active, R.drawable.ic_ota_trans_inactive);
        applyStepState(mOtaStep4Icon, mOtaStep4Label, STEP_WRITE, step, allDone, failed,
                R.drawable.ic_ota_write_active, R.drawable.ic_ota_write_inactive);

        mOtaLine1.setBackgroundResource(step > STEP_DOWNLOAD ? R.drawable.bg_ota_step_line_done : R.drawable.bg_ota_step_line_inactive);
        mOtaLine2.setBackgroundResource(step > STEP_CONNECT_CASE ? R.drawable.bg_ota_step_line_done : R.drawable.bg_ota_step_line_inactive);
        mOtaLine3.setBackgroundResource(step > STEP_TRANSFER ? R.drawable.bg_ota_step_line_done : R.drawable.bg_ota_step_line_inactive);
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

    @NonNull
    private String formatOtaProgress(@NonNull CaseOtaStore.Snapshot snapshot) {
        return getString(R.string.ota_progress_formal_upgrading_format, Math.max(0, snapshot.legTotalProgress));
    }

    @Nullable
    private <T extends java.io.Serializable> T getSerializableExtraCompat(@NonNull Intent intent,
                                                                          @NonNull String key,
                                                                          @NonNull Class<T> clazz) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            return intent.getSerializableExtra(key, clazz);
        }
        Object value = intent.getSerializableExtra(key);
        return clazz.isInstance(value) ? clazz.cast(value) : null;
    }

    @NonNull
    private String buildUploadProgressMessage(@NonNull CaseOtaStore.Snapshot snapshot) {
        StringBuilder builder = new StringBuilder();
        builder.append(getString(R.string.ota_progress_uploading_format, snapshot.uploadProgress));
        String uploadDetail = removeAckLines(snapshot.detail);
        if (!TextUtils.isEmpty(uploadDetail)) {
            builder.append('\n').append(uploadDetail);
        }
        return builder.toString();
    }

    @NonNull
    private String buildZipPrepareWaitingMessage(@NonNull CaseOtaStore.Snapshot snapshot) {
        final String waitingDetail = getString(R.string.ota_progress_waiting_case_verify);
        StringBuilder builder = new StringBuilder();
        builder.append(getString(R.string.ota_progress_pkg_uploaded_waiting_verify));
        String detail = removeAckLines(snapshot.detail);
        if (!TextUtils.isEmpty(detail) && !"ZIP prepared".equals(detail) && !waitingDetail.equals(detail)) {
            builder.append('\n').append(detail);
        }
        return builder.toString();
    }

    @NonNull
    private String removeAckLines(@Nullable String text) {
        if (TextUtils.isEmpty(text)) {
            return "";
        }
        String[] lines = text.split("\\r?\\n");
        StringBuilder builder = new StringBuilder();
        for (String line : lines) {
            if (line == null) {
                continue;
            }
            String trimmed = line.trim();
            if (trimmed.isEmpty()) {
                continue;
            }
            String lowerLine = trimmed.toLowerCase(Locale.US);
            if (lowerLine.contains("ack")
                    || lowerLine.startsWith("sending ")
                    || lowerLine.startsWith("upload progress ")
                    || lowerLine.startsWith("upload start")
                    || lowerLine.startsWith("upload session started")
                    || lowerLine.startsWith("upload command completed")
                    || lowerLine.startsWith("upload complete")) {
                continue;
            }
            if (builder.length() > 0) {
                builder.append('\n');
            }
            builder.append(trimmed);
        }
        return builder.toString();
    }

    private void downloadFirmware(@NonNull LatestFwInfoV2.PackageDTO byCasePackage) {
        if (fwInfoV2 == null) {
            ToastUtil.toast(getApplicationContext(), getString(R.string.ota_toast_fw_config_empty));
            return;
        }
        mDownloadInProgress = true;
        mDownloadBtn.setEnabled(false);
        mDownloadBtn.setText(R.string.ota_downloading);
        updateProgress(0, getString(R.string.ota_progress_downloading_format, 0));
        updateStepperUi();

        File otaFilesDir = getExternalFilesDir("VenusOTATemp");
        RequestParams params = new RequestParams();
        params.put("id", String.valueOf(fwInfoV2.getId()));
        params.put("type", String.valueOf(byCasePackage.getType()));
        HttpRequestV1.downloadFirmware(params, otaFilesDir.getAbsolutePath(), new ResponseDownloadCallback() {
            @Override
            public void onProgress(final int progress) {
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        updateProgress(progress, getString(R.string.ota_progress_downloading_format, progress));
                    }
                });
            }

            @Override
            public void onSuccess(File file) {
                filePath = file.getAbsolutePath();
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        mDownloadInProgress = false;
                        processDownloadFinished();
                    }
                });
            }

            @Override
            public void onFailure(OkHttpException e) {
                LogUtil.i(e.getCode() + " " + e.getMsg());
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        mDownloadInProgress = false;
                        mDownloadBtn.setEnabled(true);
                        mDownloadBtn.setText(R.string.ota_start_download);
                        String failedMsg = getString(R.string.ota_toast_download_failed);
                        updateProgress(0, failedMsg);
                        ToastUtil.toast(getApplicationContext(), failedMsg);
                        updateStepperUi();
                    }
                });
            }
        });
    }

    private void processDownloadFinished() {
        resetUiToIdle(true);
        updateStepperUi();
    }

    private boolean shouldInterceptExit() {
        return h6State != H6_STATE_IDLE && h6State != H6_STATE_COMPLETED;
    }

    private void showExitDialog() {
        AlertDialog.Builder builder = new AlertDialog.Builder(this);
        builder.setMessage(getString(R.string.ota_processing_message));
        builder.setNegativeButton(R.string.ota_processing_negative, null);
        builder.setPositiveButton(R.string.ota_processing_positive, new DialogInterface.OnClickListener() {
            @Override
            public void onClick(DialogInterface dialog, int which) {
                OtaByCaseService.stop(OtaByCaseActivity.this);
                finish();
            }
        });

        Dialog alertDialog = builder.create();
        alertDialog.show();
        if (alertDialog.getWindow() != null) {
            WindowManager.LayoutParams lp = alertDialog.getWindow().getAttributes();
            lp.width = (int) (getResources().getDisplayMetrics().widthPixels * 0.8f);
            lp.gravity = Gravity.CENTER;
            alertDialog.getWindow().setAttributes(lp);
        }
    }

    private boolean allPermissionsGranted(@NonNull int[] grantResults) {
        if (grantResults.length == 0) {
            return false;
        }
        for (int grantResult : grantResults) {
            if (grantResult != PackageManager.PERMISSION_GRANTED) {
                return false;
            }
        }
        return true;
    }

    @NonNull
    private List<String> collectMissingCasePermissions() {
        List<String> missing = new ArrayList<>();
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            appendMissingPermission(missing, Manifest.permission.BLUETOOTH_SCAN);
            appendMissingPermission(missing, Manifest.permission.BLUETOOTH_CONNECT);
            appendMissingPermission(missing, Manifest.permission.BLUETOOTH_ADVERTISE);
        }
        appendMissingPermission(missing, Manifest.permission.ACCESS_FINE_LOCATION);
        return missing;
    }

    private void appendMissingPermission(@NonNull List<String> permissions, @NonNull String permission) {
        if (ActivityCompat.checkSelfPermission(this, permission) != PackageManager.PERMISSION_GRANTED) {
            permissions.add(permission);
        }
    }

    @Nullable
    private BluetoothAdapter resolveBluetoothAdapter() {
        BluetoothManager bluetoothManager = (BluetoothManager) getSystemService(Context.BLUETOOTH_SERVICE);
        return bluetoothManager == null ? null : bluetoothManager.getAdapter();
    }

    @SuppressLint("MissingPermission")
    private void stopScanIfRunning() {
        if (!scanning) {
            return;
        }
        scanning = false;
        mainHandler.removeCallbacks(scanTimeoutRunnable);
        BluetoothLeScanner scanner = bleScanner;
        if (scanner != null) {
            try {
                scanner.stopScan(scanCallback);
            } catch (Exception e) {
                LogUtil.w("stopScan failed: " + e.getMessage());
            }
        }
    }

    private void dismissScanDialog() {
        AlertDialog dialog = scanDialog;
        if (dialog != null && dialog.isShowing()) {
            dialog.dismiss();
        }
        scanDialog = null;
        scanDialogAdapter = null;
        scanEmptyHint = null;
    }

    private void handleScanDialogDismissed() {
        stopScanIfRunning();
        if (selectedCaseDevice == null && h6State == H6_STATE_CONNECTING) {
            resetUiToIdle(false);
        }
    }

    @SuppressLint("MissingPermission")
    private void restartScanInDialog() {
        BluetoothAdapter bluetoothAdapter = resolveBluetoothAdapter();
        if (bluetoothAdapter == null || !bluetoothAdapter.isEnabled()) {
            ToastUtil.toast(getApplicationContext(), getString(R.string.ota_toast_bt_disabled));
            return;
        }
        BluetoothLeScanner scanner = bluetoothAdapter.getBluetoothLeScanner();
        if (scanner == null) {
            ToastUtil.toast(getApplicationContext(), getString(R.string.ota_toast_bt_scanner_unavailable));
            return;
        }
        bleScanner = scanner;
        stopScanIfRunning();
        scannedDevices.clear();
        selectedCaseDevice = null;
        dialogCheckedIndex = -1;
        TextView emptyHint = scanEmptyHint;
        if (emptyHint != null) {
            emptyHint.setText(R.string.ota_dialog_scanning_hint);
        }
        BaseAdapter adapter = scanDialogAdapter;
        if (adapter != null) {
            adapter.notifyDataSetChanged();
        }
        scanning = true;
        ScanSettings settings = new ScanSettings.Builder()
                .setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY)
                .build();
        mainHandler.removeCallbacks(scanTimeoutRunnable);
        scanner.startScan(null, settings, scanCallback);
        mainHandler.postDelayed(scanTimeoutRunnable, SCAN_TIMEOUT_MS);
    }

    private boolean isCaseAdvertised(@NonNull ScanResult result) {
        ScanRecord record = result.getScanRecord();
        if (record == null) {
            return false;
        }
        ParcelUuid targetUuid = CaseBleGattClient.getServiceParcelUuid();
        List<ParcelUuid> serviceUuids = record.getServiceUuids();
        if (serviceUuids != null && serviceUuids.contains(targetUuid)) {
            return true;
        }
        byte[] serviceData = record.getServiceData(targetUuid);
        if (serviceData != null) {
            return true;
        }
        SparseArray<byte[]> manufacturer = record.getManufacturerSpecificData();
        if (manufacturer != null) {
            for (int i = 0; i < manufacturer.size(); i++) {
                byte[] data = manufacturer.valueAt(i);
                if (containsUuid(data, CaseBleGattClient.SERVICE_UUID)) {
                    return true;
                }
            }
        }
        byte[] rawBytes = record.getBytes();
        boolean matchRaw = containsUuid(rawBytes, CaseBleGattClient.SERVICE_UUID);
        if (matchRaw) {
            return true;
        }
        return false;
    }

    private boolean containsUuid(@Nullable byte[] data, @NonNull UUID uuid) {
        if (data == null || data.length < 16) {
            return false;
        }
        byte[] uuidBytes = uuidToBytes(uuid);
        if (containsSequence(data, uuidBytes)) {
            return true;
        }
        reverseBytes(uuidBytes);
        return containsSequence(data, uuidBytes);
    }

    @NonNull
    private byte[] uuidToBytes(@NonNull UUID uuid) {
        byte[] out = new byte[16];
        ByteBuffer.wrap(out)
                .putLong(uuid.getMostSignificantBits())
                .putLong(uuid.getLeastSignificantBits());
        return out;
    }

    private void reverseBytes(@NonNull byte[] data) {
        int left = 0;
        int right = data.length - 1;
        while (left < right) {
            byte tmp = data[left];
            data[left] = data[right];
            data[right] = tmp;
            left++;
            right--;
        }
    }

    private boolean containsSequence(@NonNull byte[] data, @NonNull byte[] sequence) {
        if (data.length < sequence.length) {
            return false;
        }
        outer:
        for (int i = 0; i <= data.length - sequence.length; i++) {
            for (int j = 0; j < sequence.length; j++) {
                if (data[i + j] != sequence[j]) {
                    continue outer;
                }
            }
            return true;
        }
        return false;
    }

    @NonNull
    private String resolveDeviceLabel(@NonNull BluetoothDevice device) {
        return device.getName() == null ? device.getAddress() : device.getName();
    }

    private int dpToPx(int dp) {
        return Math.round(dp * getResources().getDisplayMetrics().density);
    }

    private final class DevicesAdapter extends BaseAdapter {
        @Override
        public int getCount() {
            return scannedDevices.size();
        }

        @Override
        public Object getItem(int position) {
            return scannedDevices.get(position);
        }

        @Override
        public long getItemId(int position) {
            return position;
        }

        @SuppressLint("InflateParams")
        @Override
        public View getView(int position, View convertView, ViewGroup parent) {
            ViewHolder holder;
            View view = convertView;
            if (view == null) {
                view = LayoutInflater.from(OtaByCaseActivity.this)
                        .inflate(R.layout.item_h6_case_device, null, false);
                holder = new ViewHolder();
                holder.root = view.findViewById(R.id.layout_root);
                holder.title = view.findViewById(R.id.tv_name);
                holder.summary = view.findViewById(R.id.tv_summary);
                holder.selected = view.findViewById(R.id.iv_selected);
                view.setTag(holder);
            } else {
                holder = (ViewHolder) view.getTag();
            }
            BluetoothDevice device = scannedDevices.get(position);
            String address = device.getAddress();
            holder.title.setText(resolveDeviceLabel(device));
            holder.summary.setText(address);
            boolean selected = position == dialogCheckedIndex;
            holder.root.setSelected(selected);
            holder.selected.setVisibility(selected ? View.VISIBLE : View.INVISIBLE);
            return view;
        }

        final class ViewHolder {
            View root;
            TextView title;
            TextView summary;
            ImageView selected;
        }
    }
}
