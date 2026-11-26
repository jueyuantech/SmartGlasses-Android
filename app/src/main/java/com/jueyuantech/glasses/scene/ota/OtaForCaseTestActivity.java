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
import android.bluetooth.le.ScanRecord;
import android.bluetooth.le.ScanResult;
import android.bluetooth.le.ScanSettings;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.ParcelUuid;
import android.text.TextUtils;
import android.util.SparseArray;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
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
import com.jueyuantech.glasses.common.UserPromptHelper;
import com.jueyuantech.glasses.util.LogUtil;

import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * 眼镜盒自身 OTA（self_ota）调试页。
 * 流程：扫描并选择盒子 → 连接 → 查询状态 → 上传固件 bin（zip 会自动解包出主 bin）
 * → 开始盒子自升级（self_ota start）→ 跟踪 self_ota 事件进度。
 */
public class OtaForCaseTestActivity extends AppCompatActivity implements OtaForCaseStore.Listener {
    private static final long SCAN_TIMEOUT_MS = 10_000L;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final List<BluetoothDevice> scannedDevices = new ArrayList<>();
    private final Map<String, Integer> discoveredRssi = new HashMap<>();

    private BluetoothLeScanner bleScanner;
    @Nullable
    private BluetoothDevice selectedDevice;
    @Nullable
    private AlertDialog scanDialog;
    @Nullable
    private BaseAdapter scanDialogAdapter;
    private int dialogCheckedIndex = -1;
    private volatile boolean scanning;

    private TextView tvSelectedDevice;
    private TextView tvConnectionState;
    private TextView tvFirmwareAsset;
    private TextView tvFirmwareBin;
    private TextView tvBoxInfo;
    private TextView tvStage;
    private TextView tvDetail;
    private TextView tvUploadState;
    private TextView tvUploadProgress;
    private TextView tvSelfOtaStatus;
    private TextView tvSelfOtaProgress;
    private TextView tvLogs;
    private ProgressBar pbUploadProgress;
    private ProgressBar pbSelfOtaProgress;
    private Button btnScanCase;
    private Button btnConnect;
    private Button btnDisconnect;
    private Button btnQueryBox;
    private Button btnQuerySelfOta;
    private Button btnUploadStart;
    private Button btnUploadStop;
    private Button btnUploadPause;
    private Button btnUploadResumeMemory;
    private Button btnUploadResumeQuery;
    private Button btnSelfOtaStart;
    private Button btnSelfOtaStatus;
    private Button btnRunAll;

    /** 记录最近一次已弹过 Toast 的续传错误，避免同一错误重复弹 */
    private String mLastResumeToastError = "";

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
                        discoveredRssi.put(address, result.getRssi());
                        BaseAdapter adapter = scanDialogAdapter;
                        if (adapter != null) mainHandler.post(adapter::notifyDataSetChanged);
                        return;
                    }
                }
            }
            scannedDevices.add(device);
            discoveredRssi.put(address, result.getRssi());
            BaseAdapter adapter = scanDialogAdapter;
            if (adapter != null) mainHandler.post(adapter::notifyDataSetChanged);
        }

        @Override
        public void onScanFailed(int errorCode) {
            scanning = false;
            showToast("Scan failed: " + errorCode);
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
        setContentView(R.layout.activity_ota_for_case_test);
        bindViews();
        setupToolbar();
        btnScanCase.setOnClickListener(v -> onScanClicked());
        btnConnect.setOnClickListener(v -> onConnectClicked());
        btnDisconnect.setOnClickListener(v -> onDisconnectClicked());
        btnQueryBox.setOnClickListener(v -> dispatchAction(OtaForCaseService.ACTION_QUERY_STATUS));
        btnQuerySelfOta.setOnClickListener(v -> dispatchAction(OtaForCaseService.ACTION_SELF_OTA_STATUS));
        btnUploadStart.setOnClickListener(v -> dispatchAction(OtaForCaseService.ACTION_UPLOAD_START));
        btnUploadStop.setOnClickListener(v -> dispatchAction(OtaForCaseService.ACTION_UPLOAD_STOP));
        btnUploadPause.setOnClickListener(v -> dispatchAction(OtaForCaseService.ACTION_UPLOAD_PAUSE));
        btnUploadResumeMemory.setOnClickListener(v -> dispatchAction(OtaForCaseService.ACTION_UPLOAD_RESUME_MEM));
        btnUploadResumeQuery.setOnClickListener(v -> dispatchAction(OtaForCaseService.ACTION_UPLOAD_RESUME_QUERY));
        btnSelfOtaStart.setOnClickListener(v -> onSelfOtaStartClicked());
        btnSelfOtaStatus.setOnClickListener(v -> dispatchAction(OtaForCaseService.ACTION_SELF_OTA_STATUS));
        btnRunAll.setOnClickListener(v -> onRunAllClicked());
        updateAssetText();
        updateSelectedDeviceText();
        updateScanButtonText();
        onSnapshotChanged(OtaForCaseStore.getInstance().getSnapshot());
    }

    @Override
    protected void onResume() {
        super.onResume();
        OtaForCaseStore.getInstance().addListener(this);
    }

    @Override
    protected void onPause() {
        super.onPause();
        OtaForCaseStore.getInstance().removeListener(this);
        stopScanIfRunning();
    }

    @Override
    public void onSnapshotChanged(@NonNull OtaForCaseStore.Snapshot snapshot) {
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
            // Toast 醒目提示（续传失败 / 已是最新版本），同一错误只弹一次
            String lower = snapshot.error.toLowerCase(Locale.getDefault());
            if (lower.contains("resume") && !snapshot.error.equals(mLastResumeToastError)) {
                mLastResumeToastError = snapshot.error;
                showToast("续传失败: " + snapshot.error);
            } else if (snapshot.error.contains("当前已是最新版本")
                    && !snapshot.error.equals(mLastResumeToastError)) {
                mLastResumeToastError = snapshot.error;
                showToast(snapshot.error);
            }
        } else {
            mLastResumeToastError = "";
        }
        tvBoxInfo.setText(formatBoxInfo(snapshot));
        tvFirmwareAsset.setText("assets 固件包: " + (TextUtils.isEmpty(snapshot.firmwareAssetName)
                ? "(扫描 assets 中的 .zip)" : snapshot.firmwareAssetName));
        tvFirmwareBin.setText(formatFirmwareBin(snapshot));
        pbUploadProgress.setProgress(snapshot.uploadProgress);
        tvUploadProgress.setText(formatUploadProgress(snapshot));
        tvUploadState.setText("upload state: "
                + (TextUtils.isEmpty(snapshot.uploadSubState) ? "idle" : snapshot.uploadSubState)
                + " | session=" + (snapshot.uploadSessionActive ? "ACTIVE" : "idle")
                + " | paused=" + snapshot.uploadPaused
                + (snapshot.uploadSessionActive
                ? "\nnext_offset=" + snapshot.uploadNextOffset + "  next_seq=" + snapshot.uploadNextSeq : ""));
        // 正在上传 = 会话活跃且未暂停（覆盖 running / resume-query / resume-memory 三种发包状态）
        boolean isUploading = snapshot.uploadSessionActive && !snapshot.uploadPaused;
        boolean isPaused = snapshot.uploadPaused;
        boolean hasSession = snapshot.uploadSessionActive;
        boolean hasMemoryOffset = snapshot.uploadNextOffset > 0;
        boolean isConnected = snapshot.connected;
        // 开始上传：空闲且无会话时
        btnUploadStart.setEnabled(!isUploading && !hasSession);
        // 暂停：上传中且未暂停
        btnUploadPause.setEnabled(isUploading && !isPaused);
        // 续传(盒子端驱动)：已连接、非上传中即可用 —— 断连重连后也能 query 盒子续传
        btnUploadResumeQuery.setEnabled(isConnected && !isUploading);
        // 恢复(内存续传)：必须有 App 内存中的暂停会话与断点
        btnUploadResumeMemory.setEnabled(hasSession && isPaused && hasMemoryOffset);
        // 停止：存在会话即可
        btnUploadStop.setEnabled(hasSession);
        tvSelfOtaStatus.setText(formatSelfOtaStatus(snapshot));
        pbSelfOtaProgress.setProgress(selfOtaProgressPercent(snapshot));
        tvSelfOtaProgress.setText(formatSelfOtaProgress(snapshot));
        tvLogs.setText(TextUtils.isEmpty(snapshot.logsText) ? "(no logs)" : snapshot.logsText);
    }

    private int selfOtaProgressPercent(@NonNull OtaForCaseStore.Snapshot s) {
        if (s.selfOtaTotal > 0L && s.selfOtaWritten >= 0L) {
            return (int) Math.min(100L, (s.selfOtaWritten * 100L) / s.selfOtaTotal);
        }
        return 0;
    }

    @NonNull
    private String formatFirmwareBin(@NonNull OtaForCaseStore.Snapshot s) {
        if (TextUtils.isEmpty(s.firmwareBinName) && s.firmwareBinSize < 0L) {
            return "待上传 bin: (zip 会自动解包出主 bin)";
        }
        return "待上传 bin: " + s.firmwareBinName + "  (" + formatSize(s.firmwareBinSize) + ")";
    }

    @NonNull
    private String formatBoxInfo(@NonNull OtaForCaseStore.Snapshot s) {
        if (TextUtils.isEmpty(s.boxFwVersion) && s.boxBattery < 0 && TextUtils.isEmpty(s.caseState)) {
            return "(未查询，点击下方按钮)";
        }
        StringBuilder sb = new StringBuilder();
        if (!TextUtils.isEmpty(s.projectName)) sb.append("project: ").append(s.projectName).append('\n');
        if (!TextUtils.isEmpty(s.boxFwVersion)) sb.append("box_fw: ").append(s.boxFwVersion).append('\n');
        if (!TextUtils.isEmpty(s.idfVersion)) sb.append("idf: ").append(s.idfVersion).append('\n');
        if (s.boxBattery >= 0) sb.append("battery: ").append(s.boxBattery)
                .append("%  charging=").append(yesNo(s.boxCharging)).append('\n');
        if (!TextUtils.isEmpty(s.caseState)) sb.append("case_state: ").append(s.caseState).append('\n');
        if (!TextUtils.isEmpty(s.boxOtaState)) {
            sb.append("box_ota: ").append(s.boxOtaState);
            if (s.boxOtaStateRaw >= 0) sb.append(" (raw=").append(s.boxOtaStateRaw).append(')');
            sb.append('\n');
        }
        String out = sb.toString().trim();
        return out.isEmpty() ? "(未查询，点击下方按钮)" : out;
    }

    @NonNull
    private String formatSelfOtaStatus(@NonNull OtaForCaseStore.Snapshot s) {
        StringBuilder sb = new StringBuilder("self_ota: ");
        sb.append(TextUtils.isEmpty(s.selfOtaState) ? "(idle)" : s.selfOtaState);
        sb.append("   active=").append(yesNo(s.selfOtaActive));
        if (!TextUtils.isEmpty(s.selfOtaTarget)) sb.append("   target=").append(s.selfOtaTarget);
        return sb.toString();
    }

    @NonNull
    private String formatSelfOtaProgress(@NonNull OtaForCaseStore.Snapshot s) {
        if (s.selfOtaTotal < 0L || s.selfOtaWritten < 0L) {
            return "self_ota progress: (waiting start event)";
        }
        int pct = selfOtaProgressPercent(s);
        return String.format(Locale.US, "%d%% — %d / %d bytes",
                pct, s.selfOtaWritten, s.selfOtaTotal);
    }

    @NonNull
    private String formatUploadProgress(@NonNull OtaForCaseStore.Snapshot s) {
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

    private void bindViews() {
        tvSelectedDevice = findViewById(R.id.tv_selected_device);
        tvConnectionState = findViewById(R.id.tv_connection_state);
        tvFirmwareAsset = findViewById(R.id.tv_firmware_asset);
        tvFirmwareBin = findViewById(R.id.tv_firmware_bin);
        tvBoxInfo = findViewById(R.id.tv_box_info);
        tvStage = findViewById(R.id.tv_stage);
        tvDetail = findViewById(R.id.tv_detail);
        tvUploadState = findViewById(R.id.tv_upload_state);
        tvUploadProgress = findViewById(R.id.tv_upload_progress);
        tvSelfOtaStatus = findViewById(R.id.tv_self_ota_status);
        tvSelfOtaProgress = findViewById(R.id.tv_self_ota_progress);
        tvLogs = findViewById(R.id.tv_logs);
        pbUploadProgress = findViewById(R.id.pb_upload_progress);
        pbSelfOtaProgress = findViewById(R.id.pb_self_ota_progress);
        btnScanCase = findViewById(R.id.btn_scan_case);
        btnConnect = findViewById(R.id.btn_connect);
        btnDisconnect = findViewById(R.id.btn_disconnect);
        btnQueryBox = findViewById(R.id.btn_query_box);
        btnQuerySelfOta = findViewById(R.id.btn_query_self_ota);
        btnUploadStart = findViewById(R.id.btn_upload_start);
        btnUploadStop = findViewById(R.id.btn_upload_stop);
        btnUploadPause = findViewById(R.id.btn_upload_pause);
        btnUploadResumeMemory = findViewById(R.id.btn_upload_resume_memory);
        btnUploadResumeQuery = findViewById(R.id.btn_upload_resume_query);



        btnSelfOtaStart = findViewById(R.id.btn_self_ota_start);
        btnSelfOtaStatus = findViewById(R.id.btn_self_ota_status);
        btnRunAll = findViewById(R.id.btn_run_all);
    }

    private void setupToolbar() {
        ImageView ivBack = findViewById(R.id.iv_back);
        if (ivBack != null) ivBack.setOnClickListener(v -> finish());
        TextView tvTitle = findViewById(R.id.tv_title);
        if (tvTitle != null) tvTitle.setText("盒子自升级 OTA");
    }

    private void updateAssetText() {
        String asset = resolveAssetZipName();
        tvFirmwareAsset.setText("assets 固件包: " + (asset == null ? "(扫描 assets 中的 .zip)" : asset));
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
            LogUtil.w("Failed to list assets for BoxSelfOta: " + e.getMessage());
        }
        return null;
    }

    private void updateConnectionState(@NonNull OtaForCaseStore.Snapshot snapshot) {
        String state;
        if (snapshot.serviceRunning && snapshot.connected) {
            state = "已连接 (Service ON)";
        } else if (snapshot.serviceRunning) {
            state = "连接中 / Service已启动";
        } else if (snapshot.completed) {
            state = "升级完成 (Service OFF)";
        } else {
            state = "未连接";
        }
        if (!TextUtils.isEmpty(snapshot.error)) {
            state = state + " | error=" + snapshot.error;
        }
        tvConnectionState.setText("连接状态：" + state);
    }

    private void onScanClicked() {
        if (scanning) {
            stopScanIfRunning();
            return;
        }
        BluetoothAdapter bluetoothAdapter = resolveBluetoothAdapter();
        if (bluetoothAdapter == null) {
            showToast("蓝牙不可用");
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
            showToast("请先扫描并选择盒子 (Please select a device first)");
            return;
        }
        OtaForCaseService.sendAction(this,
                OtaForCaseService.ACTION_CONNECT,
                device.getAddress(),
                device.getName() == null ? "(unknown)" : device.getName());
    }

    private void onDisconnectClicked() {
        OtaForCaseService.stop(this);
    }

    private void onSelfOtaStartClicked() {
        BluetoothDevice device = selectedDevice;
        if (device == null) {
            showToast("请先选择盒子并连接");
            return;
        }
        OtaForCaseService.sendAction(this, OtaForCaseService.ACTION_SELF_OTA_START);
    }

    private void onRunAllClicked() {
        BluetoothDevice device = selectedDevice;
        if (device == null) {
            showToast("请先选择盒子 (需要先扫描并选中盒子)");
            return;
        }
        OtaForCaseService.sendAction(this,
                OtaForCaseService.ACTION_RUN_ALL,
                device.getAddress(),
                device.getName() == null ? "(unknown)" : device.getName());
    }

    private void dispatchAction(@NonNull String action) {
        OtaForCaseService.sendAction(this, action);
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
        selectedDevice = null;
        final DevicesAdapter adapter = new DevicesAdapter();
        scanDialogAdapter = adapter;
        AlertDialog.Builder dialogBuilder = new AlertDialog.Builder(this);
        dialogBuilder.setTitle("扫描盒子中...");
        dialogBuilder.setAdapter(adapter, null);
        dialogBuilder.setNegativeButton(android.R.string.cancel, (dialog, which) -> stopScanIfRunning());
        dialogBuilder.setNeutralButton("重新扫描", null);
        dialogBuilder.setPositiveButton(android.R.string.ok, null);
        dialogBuilder.setOnCancelListener(dialog -> stopScanIfRunning());
        final AlertDialog dialog = dialogBuilder.create();
        dialog.setCancelable(true);
        dialog.setCanceledOnTouchOutside(true);
        dialog.setOnShowListener(dialogInterface -> {
            Button neutral = dialog.getButton(AlertDialog.BUTTON_NEUTRAL);
            if (neutral != null) {
                neutral.setOnClickListener(v -> restartScanInDialog());
            }
            Button positive = dialog.getButton(AlertDialog.BUTTON_POSITIVE);
            positive.setOnClickListener(v -> {
                int idx = dialogCheckedIndex;
                if (idx < 0 || idx >= scannedDevices.size()) {
                    showToast("请先选择一台盒子设备");
                    return;
                }
                selectedDevice = scannedDevices.get(idx);
                updateSelectedDeviceText();
                stopScanIfRunning();
                dialog.dismiss();
            });
        });
        scanDialog = dialog;
        scanning = true;
        updateScanButtonText();
        dialog.show();
        ListView listView = dialog.getListView();
        if (listView != null) {
            listView.setOnItemClickListener((parent, view, position, id) -> {
                if (position < 0 || position >= scannedDevices.size()) return;
                dialogCheckedIndex = position;
                BaseAdapter dialogAdapter = scanDialogAdapter;
                if (dialogAdapter != null) dialogAdapter.notifyDataSetChanged();
            });
            ViewGroup.LayoutParams params = listView.getLayoutParams();
            params.height = dpToPx(Math.min(Math.max(scannedDevices.size(), 3), 5) * 76);
            listView.setLayoutParams(params);
            listView.setDividerHeight(dpToPx(2));
        }
        UserPromptHelper.applyDefaultDialogWidth(this, dialog);
        if (dialog.getWindow() != null) {
            WindowManager.LayoutParams lp = dialog.getWindow().getAttributes();
            lp.height = WindowManager.LayoutParams.WRAP_CONTENT;
            dialog.getWindow().setAttributes(lp);
        }
        bleScanner = bluetoothAdapter.getBluetoothLeScanner();
        if (bleScanner == null) {
            showToast("BLE 扫描器不可用");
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
                } catch (Exception ignore) {
                }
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
            } catch (Exception ignore) {
            }
        }
    }

    private void updateScanButtonText() {
        btnScanCase.setText(scanning ? "扫描中..." : "扫描盒子");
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
            showToast("蓝牙不可用");
            return;
        }
        startScan(adapter);
    }

    private void onBluetoothEnabledResult(int resultCode) {
        if (resultCode != Activity.RESULT_OK) {
            showToast("蓝牙未开启");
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
            tvSelectedDevice.setText("未选择设备");
            return;
        }
        @SuppressLint("MissingPermission") String name = device.getName();
        if (TextUtils.isEmpty(name)) name = "(unknown)";
        tvSelectedDevice.setText(name + "\n" + device.getAddress());
    }

    private void showToast(@NonNull String message) {
        if (MyApplication.getInstance() != null) {
            Toast.makeText(this, message, Toast.LENGTH_LONG).show();
        }
    }

    @SuppressLint("MissingPermission")
    private void restartScanInDialog() {
        BluetoothAdapter bluetoothAdapter = resolveBluetoothAdapter();
        if (bluetoothAdapter == null || !bluetoothAdapter.isEnabled()) {
            showToast("蓝牙不可用");
            return;
        }
        BluetoothLeScanner scanner = bluetoothAdapter.getBluetoothLeScanner();
        if (scanner == null) {
            showToast("BLE 扫描器不可用");
            return;
        }
        bleScanner = scanner;
        if (scanning) {
            scanning = false;
            mainHandler.removeCallbacksAndMessages(null);
            if (bleScanner != null) {
                try {
                    bleScanner.stopScan(scanCallback);
                } catch (Exception ignore) {
                }
            }
        }
        scannedDevices.clear();
        discoveredRssi.clear();
        selectedDevice = null;
        dialogCheckedIndex = -1;
        BaseAdapter adapter = scanDialogAdapter;
        if (adapter != null) adapter.notifyDataSetChanged();
        scanning = true;
        updateScanButtonText();
        ScanSettings settings = new ScanSettings.Builder()
                .setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY)
                .build();
        scanner.startScan(null, settings, scanCallback);
        mainHandler.postDelayed(this::stopScanIfRunning, SCAN_TIMEOUT_MS);
    }

    private boolean isCaseAdvertised(@NonNull ScanResult result) {
        ScanRecord record = result.getScanRecord();
        if (record == null) return false;
        ParcelUuid targetUuid = CaseBleGattClient.getServiceParcelUuid();
        List<ParcelUuid> serviceUuids = record.getServiceUuids();
        if (serviceUuids != null && serviceUuids.contains(targetUuid)) return true;
        if (record.getServiceData(targetUuid) != null) return true;
        SparseArray<byte[]> manufacturer = record.getManufacturerSpecificData();
        if (manufacturer != null) {
            for (int i = 0; i < manufacturer.size(); i++) {
                byte[] data = manufacturer.valueAt(i);
                if (containsUuid(data, CaseBleGattClient.SERVICE_UUID)) return true;
            }
        }
        return containsUuid(record.getBytes(), CaseBleGattClient.SERVICE_UUID);
    }

    private boolean containsUuid(@Nullable byte[] data, @NonNull UUID uuid) {
        if (data == null || data.length < 16) return false;
        byte[] uuidBytes = uuidToBytes(uuid);
        if (containsSequence(data, uuidBytes)) return true;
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
        if (data.length < sequence.length) return false;
        outer:
        for (int i = 0; i <= data.length - sequence.length; i++) {
            for (int j = 0; j < sequence.length; j++) {
                if (data[i + j] != sequence[j]) continue outer;
            }
            return true;
        }
        return false;
    }

    @NonNull
    private String resolveDeviceLabel(@NonNull BluetoothDevice device) {
        @SuppressLint("MissingPermission") String name = device.getName();
        return name == null ? device.getAddress() : name;
    }

    private int dpToPx(int dp) {
        return Math.round(dp * getResources().getDisplayMetrics().density);
    }

    @NonNull
    private static String formatSize(long sizeBytes) {
        if (sizeBytes < 0L) return "-";
        if (sizeBytes < 1024L) return sizeBytes + " B";
        if (sizeBytes < 1024L * 1024L) return String.format(Locale.US, "%.1f KB", sizeBytes / 1024.0);
        return String.format(Locale.US, "%.2f MB", sizeBytes / 1048576.0);
    }

    @NonNull
    private static String yesNo(boolean v) {
        return v ? "YES" : "NO";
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

        @SuppressLint({"InflateParams", "MissingPermission"})
        @Override
        public View getView(int position, View convertView, ViewGroup parent) {
            ViewHolder holder;
            View view = convertView;
            if (view == null) {
                view = LayoutInflater.from(OtaForCaseTestActivity.this)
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
            String baseName = resolveDeviceLabel(device);
            if (TextUtils.isEmpty(baseName)) baseName = "(unknown)";
            Integer rssi = discoveredRssi.get(address);
            String titleText = rssi == null ? baseName : baseName + "  (" + rssi + "dBm)";
            holder.title.setText(titleText);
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
