package com.jueyuantech.glasses.scene.ota;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.Activity;
import android.app.AlertDialog;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothManager;
import android.bluetooth.le.BluetoothLeScanner;
import android.bluetooth.le.ScanCallback;
import android.bluetooth.le.ScanResult;
import android.bluetooth.le.ScanSettings;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.ListView;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;

import com.jueyuantech.glasses.MyApplication;
import com.jueyuantech.glasses.R;
import com.jueyuantech.glasses.util.LogUtil;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

public class OtaByCaseTestActivity extends AppCompatActivity implements CaseOtaStore.Listener {
    private static final long SCAN_TIMEOUT_MS = 10_000L;
    private static final UUID OTA_SERVICE_UUID = UUID.fromString("55a60000-1ba3-cd8f-f34b-1af777568d10");

    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final List<BluetoothDevice> scannedDevices = new ArrayList<>();
    private final Map<String, Integer> discoveredRssi = new HashMap<>();
    private final DevicesAdapter devicesAdapter = new DevicesAdapter();

    private BluetoothLeScanner bleScanner;
    @Nullable
    private BluetoothDevice selectedDevice;
    @Nullable
    private AlertDialog scanDialog;
    @Nullable
    private BaseAdapter scanDialogAdapter;
    private int dialogCheckedIndex = -1;

    private TextView tvSelectedDevice;
    private TextView tvAssetName;
    private TextView tvCaseInfo;
    private TextView tvNandInfo;
    private TextView tvLeftInfo;
    private TextView tvLeftAddr;
    private TextView tvRightInfo;
    private TextView tvRightAddr;
    private TextView tvUploadQueryInfo;
    private TextView tvStage;
    private TextView tvDetail;
    private TextView tvUploadProgress;
    private TextView tvUploadSubState;
    private TextView tvOtaProgress;
    private TextView tvLegLeftProgress;
    private TextView tvLegRightProgress;
    private TextView tvLegOtaState;
    private TextView tvLogs;
    private TextView tvZipPrepare;
    private TextView tvConnectionState;
    private ProgressBar pbUploadProgress;
    private ProgressBar pbOtaProgress;
    private ProgressBar pbLegLeftProgress;
    private ProgressBar pbLegRightProgress;
    private Button btnScanCase;
    private Button btnConnect;
    private Button btnDisconnect;
    private Button btnStartOta;
    private Button btnStopOta;
    private Button btnQueryVersion;
    private Button btnQueryBox;
    private Button btnQueryAll;
    private Button btnQueryNand;
    private Button btnQueryLeft;
    private Button btnQueryLeftAddr;
    private Button btnQueryRight;
    private Button btnQueryRightAddr;
    private Button btnUploadQuery;
    private Button btnUploadStart;
    private Button btnUploadStartResume;
    private Button btnUploadPause;
    private Button btnUploadResume;
    private Button btnUploadStop;
    private Button btnOtaEnterLeft;
    private Button btnOtaExitLeft;
    private Button btnOtaEnterRight;
    private Button btnOtaExitRight;

    @Nullable
    private String assetZipName;
    private volatile boolean scanning;
    private final ScanCallback scanCallback = new ScanCallback() {
        @Override
        public void onScanResult(int callbackType, ScanResult result) {
            if (!scanning) return;
            BluetoothDevice device = result.getDevice();
            String address = device.getAddress();
            if (!scannedDevices.stream().anyMatch(d -> TextUtils.equals(d.getAddress(), address))) {
                scannedDevices.add(device);
            }
            discoveredRssi.put(address, result.getRssi());
            BaseAdapter adapter = scanDialogAdapter;
            if (adapter != null) {
                mainHandler.post(adapter::notifyDataSetChanged);
            }
        }

        @Override
        public void onScanFailed(int errorCode) {
            scanning = false;
            showToast(String.format(getString(R.string.ota_by_case_scan_failed), errorCode));
            mainHandler.post(() -> {
                updateScanButtonText();
                dismissScanDialog();
            });
        }
    };

    private final ActivityResultLauncher<String[]> requestScanPermissions = registerForActivityResult(
            new ActivityResultContracts.RequestMultiplePermissions(),
            this::onScanPermissionsResult
    );
    private final ActivityResultLauncher<Intent> enableBluetooth = registerForActivityResult(
            new ActivityResultContracts.StartActivityForResult(),
            result -> onBluetoothEnabledResult(result.getResultCode())
    );

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_ota_by_case_test);
        bindViews();
        setupToolbar();
        btnScanCase.setOnClickListener(v -> onScanClicked());
        btnConnect.setOnClickListener(v -> onConnectClicked());
        btnDisconnect.setOnClickListener(v -> onDisconnectClicked());
        btnStartOta.setOnClickListener(v -> onStartOtaClicked());
        btnStopOta.setOnClickListener(v -> onStopOtaClicked());
        btnQueryVersion.setOnClickListener(v -> dispatchAction(OtaByCaseService.ACTION_QUERY_VERSION));
        btnQueryBox.setOnClickListener(v -> dispatchAction(OtaByCaseService.ACTION_QUERY_BOX));
        btnQueryAll.setOnClickListener(v -> dispatchAction(OtaByCaseService.ACTION_QUERY_ALL));
        btnQueryNand.setOnClickListener(v -> dispatchAction(OtaByCaseService.ACTION_QUERY_NAND));
        btnQueryLeft.setOnClickListener(v -> dispatchAction(OtaByCaseService.ACTION_QUERY_LEFT));
        btnQueryLeftAddr.setOnClickListener(v -> dispatchAction(OtaByCaseService.ACTION_QUERY_LEFT_BT_ADDR));
        btnQueryRight.setOnClickListener(v -> dispatchAction(OtaByCaseService.ACTION_QUERY_RIGHT));
        btnQueryRightAddr.setOnClickListener(v -> dispatchAction(OtaByCaseService.ACTION_QUERY_RIGHT_BT_ADDR));
        btnUploadQuery.setOnClickListener(v -> dispatchAction(OtaByCaseService.ACTION_UPLOAD_QUERY));
        btnUploadStart.setOnClickListener(v -> dispatchAction(OtaByCaseService.ACTION_UPLOAD_START));
        btnUploadStartResume.setOnClickListener(v -> dispatchAction(OtaByCaseService.ACTION_UPLOAD_START_RESUME));
        btnUploadPause.setOnClickListener(v -> dispatchAction(OtaByCaseService.ACTION_UPLOAD_PAUSE));
        btnUploadResume.setOnClickListener(v -> dispatchAction(OtaByCaseService.ACTION_UPLOAD_RESUME));
        btnUploadStop.setOnClickListener(v -> dispatchAction(OtaByCaseService.ACTION_UPLOAD_STOP));
        btnOtaEnterLeft.setOnClickListener(v -> dispatchAction(OtaByCaseService.ACTION_OTA_ENTER_LEFT));
        btnOtaExitLeft.setOnClickListener(v -> dispatchAction(OtaByCaseService.ACTION_OTA_EXIT_LEFT));
        btnOtaEnterRight.setOnClickListener(v -> dispatchAction(OtaByCaseService.ACTION_OTA_ENTER_RIGHT));
        btnOtaExitRight.setOnClickListener(v -> dispatchAction(OtaByCaseService.ACTION_OTA_EXIT_RIGHT));
        assetZipName = resolveAssetZipName();
        updateAssetText();
        updateSelectedDeviceText();
        updateScanButtonText();
        onSnapshotChanged(CaseOtaStore.getInstance().getSnapshot());
    }

    @Override
    protected void onResume() {
        super.onResume();
        CaseOtaStore.getInstance().addListener(this);
    }

    @Override
    protected void onPause() {
        super.onPause();
        CaseOtaStore.getInstance().removeListener(this);
        stopScanIfRunning();
    }

    @Override
    public void onSnapshotChanged(@NonNull CaseOtaStore.Snapshot snapshot) {
        updateConnectionState(snapshot);
        if (!TextUtils.isEmpty(snapshot.deviceName) && !TextUtils.isEmpty(snapshot.deviceAddress)) {
            tvSelectedDevice.setText(snapshot.deviceName + "\n" + snapshot.deviceAddress);
        } else {
            updateSelectedDeviceText();
        }
        tvStage.setText(snapshot.stage);
        tvDetail.setText(snapshot.detail);
        if (!TextUtils.isEmpty(snapshot.error)) {
            tvDetail.append("\n[error] " + snapshot.error);
        }
        tvCaseInfo.setText(formatCaseInfo(snapshot));
        tvNandInfo.setText(formatNandInfo(snapshot));
        tvLeftInfo.setText(formatLegInfo(0, snapshot));
        tvLeftAddr.setText(formatLegAddr(0, snapshot));
        tvRightInfo.setText(formatLegInfo(1, snapshot));
        tvRightAddr.setText(formatLegAddr(1, snapshot));
        tvUploadQueryInfo.setText(formatUploadQueryInfo(snapshot));
        tvZipPrepare.setText(TextUtils.isEmpty(snapshot.zipPrepareState)
                ? "zip_prepare state: (waiting upload complete)"
                : "zip_prepare state: " + snapshot.zipPrepareState + (TextUtils.isEmpty(snapshot.detail) ? "" : " — " + snapshot.detail));
        pbUploadProgress.setProgress(snapshot.uploadProgress);
        tvUploadProgress.setText(formatUploadProgress(snapshot));
        tvUploadSubState.setText("upload state: "
                + (TextUtils.isEmpty(snapshot.uploadSubState) ? "idle" : snapshot.uploadSubState)
                + " | session=" + (snapshot.uploadSessionActive ? "ACTIVE" : "idle")
                + " | paused=" + snapshot.uploadPaused
                + (snapshot.uploadSessionActive ? "\nnext_offset=" + snapshot.uploadNextOffset + "  next_seq=" + snapshot.uploadNextSeq : ""));
        boolean skipOtaStageUpdate = snapshot.uploadSessionActive
                || "running".equals(snapshot.uploadSubState)
                || "paused".equals(snapshot.uploadSubState)
                || "starting".equals(snapshot.uploadSubState)
                || "resuming".equals(snapshot.uploadSubState)
                || "pausing".equals(snapshot.uploadSubState)
                || "stopping".equals(snapshot.uploadSubState);
        if (!skipOtaStageUpdate) {
            renderLegOtaGroup(snapshot);
        } else {
            pbOtaProgress.setProgress(0);
            tvOtaProgress.setText("上传阶段不显示镜腿OTA进度");
            pbLegLeftProgress.setProgress(0);
            pbLegRightProgress.setProgress(0);
            tvLegLeftProgress.setText("(waiting upload → zip_prepare → leg ota enter)");
            tvLegRightProgress.setText("(waiting upload → zip_prepare → leg ota enter)");
            tvLegOtaState.setText("子阶段: (waiting)");
        }
        String logsText = snapshot.logsText;
        if (logsText == null || logsText.isEmpty()) {
            logsText = getString(R.string.ota_by_case_logs_empty);
        }
        tvLogs.setText(logsText);
    }

    private void renderLegOtaGroup(@NonNull CaseOtaStore.Snapshot s) {
        pbOtaProgress.setProgress(Math.max(0, s.legTotalProgress));
        tvOtaProgress.setText(s.legTotalProgress <= 0 && s.legLeftProgress < 0 && s.legRightProgress < 0
                ? getString(R.string.ota_by_case_waiting_progress)
                : String.format(Locale.US, "总进度 %d%%", s.legTotalProgress));
        pbLegLeftProgress.setProgress(Math.max(0, s.legLeftProgress));
        pbLegRightProgress.setProgress(Math.max(0, s.legRightProgress));
        tvLegLeftProgress.setText(formatLegProgressLine(0, s.legLeftProgress, s.legLeftInOta));
        tvLegRightProgress.setText(formatLegProgressLine(1, s.legRightProgress, s.legRightInOta));
        String stateLabel = TextUtils.isEmpty(s.legOtaState) ? "(waiting leg_ota_enter)" : s.legOtaState;
        tvLegOtaState.setText("子阶段 ota_state: " + stateLabel);
    }

    @NonNull
    private static String formatLegProgressLine(int leg, int progress, boolean inOta) {
        String status;
        if (progress < 0) {
            status = inOta ? "未开始" : "未启动";
        } else if (!inOta && progress >= 100) {
            status = "已完成 (in_ota=false)";
        } else {
            status = (inOta ? "in_ota" : "idle");
        }
        String pct = progress < 0 ? "--" : String.valueOf(progress);
        return String.format(Locale.US, "leg=%d 进度 %s%%  状态: %s", leg, pct, status);
    }

    private void bindViews() {
        tvSelectedDevice = findViewById(R.id.tv_selected_device);
        tvAssetName = findViewById(R.id.tv_asset_name);
        tvCaseInfo = findViewById(R.id.tv_case_info);
        tvNandInfo = findViewById(R.id.tv_nand_info);
        tvLeftInfo = findViewById(R.id.tv_left_info);
        tvLeftAddr = findViewById(R.id.tv_left_addr);
        tvRightInfo = findViewById(R.id.tv_right_info);
        tvRightAddr = findViewById(R.id.tv_right_addr);
        tvUploadQueryInfo = findViewById(R.id.tv_upload_query_info);
        tvStage = findViewById(R.id.tv_stage);
        tvDetail = findViewById(R.id.tv_detail);
        tvUploadProgress = findViewById(R.id.tv_upload_progress);
        tvUploadSubState = findViewById(R.id.tv_upload_sub_state);
        tvOtaProgress = findViewById(R.id.tv_ota_progress);
        tvLegLeftProgress = findViewById(R.id.tv_leg_left_progress);
        tvLegRightProgress = findViewById(R.id.tv_leg_right_progress);
        tvLegOtaState = findViewById(R.id.tv_leg_ota_state);
        tvLogs = findViewById(R.id.tv_logs);
        tvZipPrepare = findViewById(R.id.tv_zip_prepare);
        tvConnectionState = findViewById(R.id.tv_connection_state);
        pbUploadProgress = findViewById(R.id.pb_upload_progress);
        pbOtaProgress = findViewById(R.id.pb_ota_progress);
        pbLegLeftProgress = findViewById(R.id.pb_leg_left_progress);
        pbLegRightProgress = findViewById(R.id.pb_leg_right_progress);
        btnScanCase = findViewById(R.id.btn_scan_case);
        btnConnect = findViewById(R.id.btn_connect);
        btnDisconnect = findViewById(R.id.btn_disconnect);
        btnStartOta = findViewById(R.id.btn_start_ota);
        btnStopOta = findViewById(R.id.btn_stop_ota);
        btnQueryVersion = findViewById(R.id.btn_query_version);
        btnQueryBox = findViewById(R.id.btn_query_box);
        btnQueryAll = findViewById(R.id.btn_query_all);
        btnQueryNand = findViewById(R.id.btn_query_nand);
        btnQueryLeft = findViewById(R.id.btn_query_left);
        btnQueryLeftAddr = findViewById(R.id.btn_query_left_addr);
        btnQueryRight = findViewById(R.id.btn_query_right);
        btnQueryRightAddr = findViewById(R.id.btn_query_right_addr);
        btnUploadQuery = findViewById(R.id.btn_upload_query);
        btnUploadStart = findViewById(R.id.btn_upload_start);
        btnUploadStartResume = findViewById(R.id.btn_upload_start_resume);
        btnUploadPause = findViewById(R.id.btn_upload_pause);
        btnUploadResume = findViewById(R.id.btn_upload_resume);
        btnUploadStop = findViewById(R.id.btn_upload_stop);
        btnOtaEnterLeft = findViewById(R.id.btn_ota_enter_left);
        btnOtaExitLeft = findViewById(R.id.btn_ota_exit_left);
        btnOtaEnterRight = findViewById(R.id.btn_ota_enter_right);
        btnOtaExitRight = findViewById(R.id.btn_ota_exit_right);
    }

    private void setupToolbar() {
        ImageView ivBack = findViewById(R.id.iv_back);
        if (ivBack != null) ivBack.setOnClickListener(v -> finish());
        TextView tvTitle = findViewById(R.id.tv_title);
        if (tvTitle != null) tvTitle.setText(R.string.ota_by_case_title);
    }

    @Nullable
    private String resolveAssetZipName() {
        try {
            String[] assets = getAssets().list("");
            if (assets == null) return null;
            for (String file : assets) {
                if (file.toLowerCase(Locale.US).endsWith(".zip")) return file;
            }
        } catch (Exception e) {
            LogUtil.w("Failed to list assets for OtaByCase: " + e.getMessage());
        }
        return null;
    }

    private void updateAssetText() {
        if (TextUtils.isEmpty(assetZipName)) {
            tvAssetName.setText("(no zip asset found under assets/)");
        } else {
            tvAssetName.setText(assetZipName);
        }
    }

    private void updateConnectionState(@NonNull CaseOtaStore.Snapshot snapshot) {
        String state;
        if (snapshot.serviceRunning && snapshot.connected) {
            state = "已连接 (Service ON)";
        } else if (snapshot.serviceRunning) {
            state = "连接中 / Service已启动";
        } else if (snapshot.completed) {
            state = "流程完成 (Service OFF)";
        } else {
            state = "未连接";
        }
        if (!TextUtils.isEmpty(snapshot.error)) {
            state = state + " | error=" + snapshot.error;
        }
        tvConnectionState.setText("连接状态：" + state);
    }

    private String formatCaseInfo(CaseOtaStore.Snapshot s) {
        if (TextUtils.isEmpty(s.boxFwVersion) && s.boxBattery < 0) {
            return getString(R.string.ota_by_case_case_info_empty);
        }
        StringBuilder sb = new StringBuilder();
        if (!TextUtils.isEmpty(s.projectName)) sb.append("project: ").append(s.projectName).append('\n');
        if (!TextUtils.isEmpty(s.boxFwVersion)) sb.append("box_fw: ").append(s.boxFwVersion).append('\n');
        if (!TextUtils.isEmpty(s.idfVersion)) sb.append("idf: ").append(s.idfVersion).append('\n');
        if (s.boxBattery >= 0) sb.append("battery: ").append(s.boxBattery).append("%  charging=").append(s.boxCharging).append("  discharging=").append(s.boxDischarging).append('\n');
        if (s.boxVoltageMv >= 0) sb.append("voltage: ").append(s.boxVoltageMv).append("mV");
        if (s.boxCurrentMa != Integer.MIN_VALUE) sb.append("  current=").append(s.boxCurrentMa).append("mA");
        sb.append('\n');
        if (!TextUtils.isEmpty(s.caseState)) sb.append("case_state: ").append(s.caseState).append('\n');
        if (s.wifiState >= 0) sb.append("wifi_state: ").append(s.wifiState).append('\n');
        if (!TextUtils.isEmpty(s.boxOtaState)) sb.append("box_ota: ").append(s.boxOtaState).append(" (raw=").append(s.boxOtaStateRaw).append(')');
        String out = sb.toString().trim();
        return out.isEmpty() ? getString(R.string.ota_by_case_case_info_empty) : out;
    }

    @NonNull
    private String formatNandInfo(@NonNull CaseOtaStore.Snapshot s) {
        if (s.nandTotal < 0L
                && s.nandFirmwareZipSize < 0L
                && TextUtils.isEmpty(s.nandFirmwareZipVersion)) {
            return "NAND: (未查询，点击下方按钮)";
        }
        StringBuilder sb = new StringBuilder();
        sb.append("mounted: ").append(s.nandMounted ? "YES" : "NO").append('\n');
        if (s.nandTotal > 0L) {
            sb.append("磁盘: ").append(formatSize(s.nandUsed)).append(" / ")
                    .append(formatSize(s.nandTotal));
            if (!Float.isNaN(s.nandUsagePercent)) {
                sb.append(String.format(Locale.US, "  (%.1f%%)", s.nandUsagePercent));
            }
            sb.append("   free=").append(formatSize(Math.max(0L, s.nandFree))).append('\n');
        }
        if (!TextUtils.isEmpty(s.nandFirmwareZipVersion)) {
            sb.append("zip_version: ").append(s.nandFirmwareZipVersion).append('\n');
        }
        if (!TextUtils.isEmpty(s.nandFirmwareZipName)) {
            sb.append("zip_name: ").append(s.nandFirmwareZipName).append('\n');
        }
        if (s.nandFirmwareZipSize >= 0L) {
            sb.append("zip_size: ").append(s.nandFirmwareZipSize)
                    .append(" (").append(formatSize(s.nandFirmwareZipSize)).append(')');
        }
        return sb.toString().trim();
    }

    @NonNull
    private String formatLegInfo(int leg, @NonNull CaseOtaStore.Snapshot s) {
        boolean present = leg == 0 ? s.leftPresent : s.rightPresent;
        boolean charging = leg == 0 ? s.leftCharging : s.rightCharging;
        int battery = leg == 0 ? s.leftBattery : s.rightBattery;
        String state = leg == 0 ? s.leftState : s.rightState;
        String realId = leg == 0 ? s.leftRealId : s.rightRealId;
        String fwVer = leg == 0 ? s.leftFwVersion : s.rightFwVersion;
        String osVer = leg == 0 ? s.leftOsVersion : s.rightOsVersion;
        if (!present && battery < 0 && TextUtils.isEmpty(state)) {
            return (leg == 0 ? "左腿" : "右腿") + ": (未查询或不在位)";
        }
        StringBuilder sb = new StringBuilder();
        sb.append("present: ").append(yesNo(present));
        sb.append("  charging: ").append(yesNo(charging));
        if (battery >= 0) sb.append("  battery: ").append(battery).append('%');
        sb.append('\n');
        if (!TextUtils.isEmpty(state)) sb.append("state: ").append(state).append("   ");
        if (!TextUtils.isEmpty(realId)) sb.append("real_id: ").append(realId).append('\n');
        if (!TextUtils.isEmpty(fwVer)) sb.append("fw_version(app): ").append(fwVer).append('\n');
        if (!TextUtils.isEmpty(osVer)) sb.append("os_version: ").append(osVer);
        return sb.toString().trim();
    }

    @NonNull
    private String formatLegAddr(int leg, @NonNull CaseOtaStore.Snapshot s) {
        String bt = leg == 0 ? s.leftBtAddress : s.rightBtAddress;
        String ble = leg == 0 ? s.leftBleAddress : s.rightBleAddress;
        String prefix = leg == 0 ? "左腿地址:" : "右腿地址:";
        if (TextUtils.isEmpty(bt) && TextUtils.isEmpty(ble)) {
            return prefix + " (未查询)";
        }
        StringBuilder sb = new StringBuilder(prefix).append('\n');
        if (!TextUtils.isEmpty(bt)) sb.append("  BT: ").append(bt).append('\n');
        if (!TextUtils.isEmpty(ble)) sb.append("  BLE: ").append(ble);
        return sb.toString().trim();
    }

    @NonNull
    private String formatUploadQueryInfo(@NonNull CaseOtaStore.Snapshot s) {
        if (TextUtils.isEmpty(s.uploadQueryFormat) && s.uploadQueryReceived < 0L) {
            return "Upload Query: (未查询，点击下方按钮)";
        }
        StringBuilder sb = new StringBuilder();
        if (!TextUtils.isEmpty(s.uploadQueryFormat)) {
            sb.append("format: ").append(s.uploadQueryFormat).append('\n');
        }
        if (s.uploadQueryReceived >= 0L) {
            sb.append("received: ").append(s.uploadQueryReceived)
                    .append(" (").append(formatSize(s.uploadQueryReceived)).append(')');
            if (s.uploadQueryNextOffset >= 0L && s.uploadQueryNextOffset != s.uploadQueryReceived) {
                sb.append("\nnext_offset: ").append(s.uploadQueryNextOffset);
            }
        }
        return sb.toString().trim();
    }

    @NonNull
    private static String formatSize(long sizeBytes) {
        if (sizeBytes < 0L) return "-";
        if (sizeBytes < 1024L) return sizeBytes + " B";
        if (sizeBytes < 1024L * 1024L) return String.format(Locale.US, "%.1f KB", sizeBytes / 1024.0);
        if (sizeBytes < 1024L * 1024L * 1024L) return String.format(Locale.US, "%.2f MB", sizeBytes / 1048576.0);
        return String.format(Locale.US, "%.2f GB", sizeBytes / 1073741824.0);
    }

    @NonNull
    private static String yesNo(boolean v) {
        return v ? "YES" : "NO";
    }

    private String formatUploadProgress(CaseOtaStore.Snapshot s) {
        if (s.uploadTotalBytes <= 0L) {
            return "(no upload yet) progress=" + s.uploadProgress + "%";
        }
        double speedKb = s.uploadSpeedBytesPerSec / 1024.0;
        long totalKb = s.uploadTotalBytes / 1024L;
        long doneKb = s.uploadTransferredBytes / 1024L;
        StringBuilder sb = new StringBuilder();
        sb.append(String.format(Locale.US, "%d%% — %d KB / %d KB  (%.1f KB/s)",
                s.uploadProgress, doneKb, totalKb, speedKb));
        if (s.uploadElapsedMs > 0L) {
            sb.append("  elapsed=").append(String.format(Locale.US, "%.1fs", s.uploadElapsedMs / 1000f));
        }
        if (s.uploadEtaMs >= 0L) {
            sb.append("  ETA=").append(String.format(Locale.US, "%.1fs", s.uploadEtaMs / 1000f));
        }
        return sb.toString();
    }

    private void onScanClicked() {
        if (scanning) {
            stopScanIfRunning();
            return;
        }
        BluetoothAdapter bluetoothAdapter = resolveBluetoothAdapter();
        if (bluetoothAdapter == null) {
            showToast(getString(R.string.ota_by_case_bluetooth_unavailable));
            return;
        }
        if (!bluetoothAdapter.isEnabled()) {
            enableBluetooth.launch(new Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE));
            return;
        }
        List<String> missing = collectMissingScanPermissions();
        if (!missing.isEmpty()) {
            requestScanPermissions.launch(missing.toArray(new String[0]));
            return;
        }
        startScan(bluetoothAdapter);
    }

    private void onConnectClicked() {
        BluetoothDevice device = selectedDevice;
        if (device == null) {
            showToast(getString(R.string.ota_by_case_select_device));
            return;
        }
        if (TextUtils.isEmpty(assetZipName)) {
            showToast(getString(R.string.ota_by_case_select_device));
            return;
        }
        OtaByCaseService.sendAction(this,
                OtaByCaseService.ACTION_CONNECT,
                device.getAddress(),
                device.getName() == null ? getString(R.string.ota_by_case_unknown_device) : device.getName());
    }

    private void onDisconnectClicked() {
        OtaByCaseService.stop(this);
    }

    private void onStartOtaClicked() {
        BluetoothDevice device = selectedDevice;
        if (device == null) {
            showToast(getString(R.string.ota_by_case_select_device));
            return;
        }
        CaseOtaStore.getInstance().appendLog(getString(R.string.ota_by_case_started));
        OtaByCaseService.start(this, device.getAddress(),
                device.getName() == null ? getString(R.string.ota_by_case_unknown_device) : device.getName());
    }

    private void onStopOtaClicked() {
        CaseOtaStore.getInstance().appendLog(getString(R.string.ota_by_case_stop_requested));
        OtaByCaseService.stop(this);
    }

    private void dispatchAction(@NonNull String action) {
        OtaByCaseService.sendAction(this, action);
    }

    private List<String> collectMissingScanPermissions() {
        List<String> missing = new ArrayList<>();
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            missing.add(Manifest.permission.BLUETOOTH_SCAN);
            missing.add(Manifest.permission.BLUETOOTH_CONNECT);
            missing.add(Manifest.permission.BLUETOOTH_ADVERTISE);
        }
        missing.add(Manifest.permission.ACCESS_FINE_LOCATION);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            missing.add(Manifest.permission.POST_NOTIFICATIONS);
        }
        missing.removeIf(p -> ContextCompat.checkSelfPermission(this, p) == PackageManager.PERMISSION_GRANTED);
        return missing;
    }

    @SuppressLint("MissingPermission")
    private void startScan(@NonNull BluetoothAdapter bluetoothAdapter) {
        scannedDevices.clear();
        discoveredRssi.clear();
        dialogCheckedIndex = -1;
        final DevicesAdapter adapter = new DevicesAdapter();
        scanDialogAdapter = adapter;
        ListView listView = new ListView(this);
        listView.setAdapter(adapter);
        listView.setChoiceMode(ListView.CHOICE_MODE_SINGLE);
        listView.setDividerHeight(1);
        listView.setOnItemClickListener((parent, view, position, id) -> {
            if (position < 0 || position >= scannedDevices.size()) return;
            dialogCheckedIndex = position;
        });
        AlertDialog.Builder dialogBuilder = new AlertDialog.Builder(this);
        dialogBuilder.setTitle(R.string.ota_by_case_scanning);
        dialogBuilder.setView(listView);
        dialogBuilder.setNegativeButton(android.R.string.cancel, new DialogInterface.OnClickListener() {
            @Override
            public void onClick(DialogInterface dialog, int which) {
                stopScanIfRunning();
            }
        });
        dialogBuilder.setPositiveButton(android.R.string.ok, null);
        dialogBuilder.setOnCancelListener(dialog -> stopScanIfRunning());
        scanDialog = dialogBuilder.create();
        scanDialog.setCancelable(true);
        scanDialog.setCanceledOnTouchOutside(false);
        scanDialog.setOnShowListener(dialog -> {
            Button confirm = scanDialog.getButton(AlertDialog.BUTTON_POSITIVE);
            confirm.setOnClickListener(v -> {
                int idx = dialogCheckedIndex;
                if (idx < 0 || idx >= scannedDevices.size()) {
                    showToast(getString(R.string.ota_by_case_select_device));
                    return;
                }
                selectedDevice = scannedDevices.get(idx);
                updateSelectedDeviceText();
                stopScanIfRunning();
            });
        });
        scanning = true;
        updateScanButtonText();
        scanDialog.show();
        bleScanner = bluetoothAdapter.getBluetoothLeScanner();
        if (bleScanner == null) {
            showToast(getString(R.string.ota_by_case_bluetooth_unavailable));
            scanning = false;
            updateScanButtonText();
            dismissScanDialog();
            return;
        }
        ScanSettings settings = new ScanSettings.Builder()
                .setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY)
                .build();
        bleScanner.startScan(null, settings, scanCallback);
        mainHandler.postDelayed(this::stopScanIfRunning, SCAN_TIMEOUT_MS);
    }

    private void stopScanIfRunning() {
        if (scanning) {
            scanning = false;
            mainHandler.removeCallbacksAndMessages(null);
            if (bleScanner != null) {
                try {
                    bleScanner.stopScan(scanCallback);
                } catch (Exception ignore) {}
            }
            bleScanner = null;
            updateScanButtonText();
        }
        dismissScanDialog();
    }

    private void dismissScanDialog() {
        AlertDialog dialog = scanDialog;
        scanDialog = null;
        scanDialogAdapter = null;
        if (dialog != null && dialog.isShowing()) {
            try {
                dialog.dismiss();
            } catch (Exception ignore) {}
        }
    }

    private void updateScanButtonText() {
        btnScanCase.setText(scanning ? getString(R.string.ota_by_case_scanning) : getString(R.string.ota_by_case_scan));
    }

    @Nullable
    private BluetoothAdapter resolveBluetoothAdapter() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            BluetoothManager bluetoothManager = getSystemService(BluetoothManager.class);
            return bluetoothManager == null ? null : bluetoothManager.getAdapter();
        }
        return BluetoothAdapter.getDefaultAdapter();
    }

    private void onScanPermissionsResult(@NonNull Map<String, Boolean> result) {
        for (Map.Entry<String, Boolean> entry : result.entrySet()) {
            if (Boolean.FALSE.equals(entry.getValue())) {
                showToast("Missing permission: " + entry.getKey());
                return;
            }
        }
        BluetoothAdapter adapter = resolveBluetoothAdapter();
        if (adapter == null) {
            showToast(getString(R.string.ota_by_case_bluetooth_unavailable));
            return;
        }
        startScan(adapter);
    }

    private void onBluetoothEnabledResult(int resultCode) {
        if (resultCode != Activity.RESULT_OK) {
            showToast(getString(R.string.ota_by_case_enable_bluetooth));
            return;
        }
        BluetoothAdapter adapter = resolveBluetoothAdapter();
        if (adapter != null) {
            List<String> missing = collectMissingScanPermissions();
            if (!missing.isEmpty()) {
                requestScanPermissions.launch(missing.toArray(new String[0]));
            } else {
                startScan(adapter);
            }
        }
    }

    private void updateSelectedDeviceText() {
        BluetoothDevice device = selectedDevice;
        if (device == null) {
            tvSelectedDevice.setText(R.string.ota_by_case_no_device);
            return;
        }
        @SuppressLint("MissingPermission") String name = device.getName();
        if (TextUtils.isEmpty(name)) name = getString(R.string.ota_by_case_unknown_device);
        tvSelectedDevice.setText(name + "\n" + device.getAddress());
    }

    private void showToast(@NonNull String message) {
        if (MyApplication.getInstance() != null) {
            Toast.makeText(this, message, Toast.LENGTH_LONG).show();
        }
    }

    private class DevicesAdapter extends BaseAdapter {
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

        @SuppressLint({"ViewHolder", "SetTextI18n", "MissingPermission"})
        @Override
        public View getView(int position, View convertView, ViewGroup parent) {
            if (convertView == null) {
                LayoutInflater inflater = (LayoutInflater) getSystemService(Context.LAYOUT_INFLATER_SERVICE);
                convertView = inflater.inflate(android.R.layout.simple_list_item_2, parent, false);
            }
            BluetoothDevice device = scannedDevices.get(position);
            TextView title = convertView.findViewById(android.R.id.text1);
            TextView subtitle = convertView.findViewById(android.R.id.text2);
            String name = device.getName();
            if (TextUtils.isEmpty(name)) name = getString(R.string.ota_by_case_unknown_device);
            Integer rssi = discoveredRssi.get(device.getAddress());
            title.setText(name + "  " + (rssi == null ? "" : "(" + rssi + "dBm)"));
            subtitle.setText(device.getAddress());
            return convertView;
        }
    }
}
