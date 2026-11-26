package com.jueyuantech.glasses;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.Activity;
import android.app.Dialog;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothManager;
import android.bluetooth.le.BluetoothLeScanner;
import android.bluetooth.le.ScanCallback;
import android.bluetooth.le.ScanRecord;
import android.bluetooth.le.ScanResult;
import android.bluetooth.le.ScanSettings;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.ParcelUuid;
import android.os.SystemClock;
import android.provider.OpenableColumns;
import android.text.TextUtils;
import android.util.SparseArray;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ProgressBar;
import android.widget.RelativeLayout;
import android.widget.TextView;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.widget.SwitchCompat;
import androidx.core.app.ActivityCompat;

import com.google.gson.Gson;
import com.jueyuantech.glasses.common.Constants;
import com.jueyuantech.glasses.device.DeviceManager;
import com.jueyuantech.glasses.login.PhoneNumberLoginActivity;
import com.jueyuantech.glasses.net.bean.v1.LatestFwInfoV1;
import com.jueyuantech.glasses.net.bean.v1.LatestFwRspV1;
import com.jueyuantech.glasses.net.bean.v2.LatestFwInfoV2;
import com.jueyuantech.glasses.net.bean.v2.LatestFwRspV2;
import com.jueyuantech.glasses.scene.ota.CaseOtaStore;
import com.jueyuantech.glasses.scene.ota.CaseBleGattClient;
import com.jueyuantech.glasses.scene.ota.OtaByCaseActivity;
import com.jueyuantech.glasses.scene.ota.OtaByCaseService;
import com.jueyuantech.glasses.scene.ota.OtaForGlassesActivity;
import com.jueyuantech.glasses.scene.ota.OtaForGlassesService;
import com.jueyuantech.glasses.util.LogUtil;
import com.jueyuantech.glasses.util.OtaErrorLocalizer;
import com.jueyuantech.glasses.util.MmkvUtil;
import com.jueyuantech.glasses.util.ToastUtil;
import com.jueyuantech.glasses.util.VersionUtil;
import com.jueyuantech.venussdk.VNCommon;
import com.jueyuantech.venussdk.bean.VNDeviceInfo;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import android.graphics.Paint;

public class DeviceInfoActivity extends AppCompatActivity implements View.OnClickListener, View.OnLongClickListener, CaseOtaStore.Listener {

    private Gson gson = new Gson();

    private static final String KEY_SHOW_FULL_H6_VERSION = "show_full_h6_version";
    private static final long EDITION_TAP_INTERVAL_MS = 500L;
    private static final int EDITION_TAP_COUNT_TO_UNLOCK = 10;
    private static final long FIRMWARE_TAP_INTERVAL_MS = 500L;
    private static final int FIRMWARE_TAP_COUNT_TO_SHOW_RAW = 10;

    private static final int PERMISSION_REQUEST_CODE_CASE_SCAN = 101;
    private static final long SCAN_TIMEOUT_MS = 10_000L;
    private static final long CASE_BATTERY_TIMEOUT_MS = 30_000L;
    /** 本地升级包拷贝到的私有子目录名。 */
    private static final String LOCAL_PACKAGE_TEMP_DIR = "VenusOTATemp";

    private ImageView mBackIv;
    private ImageView mDeviceIv;
    private Button mRemoveBtn;

    private TextView mDeviceNameTv;
    private TextView mVendorTv;
    private TextView mModelTv;
    private TextView mEditionTv;
    private TextView mMacTv;
    private TextView mSnTv;
    private RelativeLayout mAutoConnectRl;
    private SwitchCompat mAutoConnectSwitch;
    private RelativeLayout mSystemRecoveryRl;
    private View mSystemRecoveryDivider;

    private RelativeLayout mFirmwareRl, mBthRl;
    private TextView mFirmwareActionTv, mFirmwareTv, mBthTv;
    /** 本地固件升级入口（调试用）：仅工程开关打开且机型为 H6 时显示。 */
    private TextView mFirmwareLocalUpgradeTv;
    private View mFirmwareUpdateDotView;

    private RelativeLayout mCaseContainerRl;
    private ImageView mCaseIv;
    private TextView mCaseNameTv;
    private LinearLayout mCaseActionsLl;
    private TextView mCheckCaseBatteryBtn;
    private TextView mRemoveCaseBtn;
    private ProgressBar mCaseBatteryLoadingPb;

    private VNDeviceInfo mDeviceInfo;
    private int mEditionTapCount = 0;
    private long mLastEditionTapTime = 0L;
    private int mFirmwareTapCount = 0;
    private long mLastFirmwareTapTime = 0L;
    private boolean mShowFullH6Version = false;

    private final List<BluetoothDevice> scannedDevices = new ArrayList<>();
    @Nullable
    private BluetoothLeScanner bleScanner;
    @Nullable
    private AlertDialog scanDialog;
    @Nullable
    private BaseAdapter scanDialogAdapter;
    private int dialogCheckedIndex = -1;
    private boolean scanning;
    private boolean pendingScanAfterBluetoothEnable;

    private final android.os.Handler mainHandler = new android.os.Handler();
    private final ActivityResultLauncher<Intent> enableBluetoothLauncher =
            registerForActivityResult(new ActivityResultContracts.StartActivityForResult(), result -> {
                if (result.getResultCode() == RESULT_OK && pendingScanAfterBluetoothEnable) {
                    pendingScanAfterBluetoothEnable = false;
                    startCaseScanFlow();
                } else {
                    pendingScanAfterBluetoothEnable = false;
                    ToastUtil.toast(getApplicationContext(), getString(R.string.ota_toast_bt_disabled));
                }
            });
    private final ActivityResultLauncher<String[]> localPackagePickerLauncher =
            registerForActivityResult(new ActivityResultContracts.OpenDocument(), uri -> {
                if (uri == null) {
                    return;
                }
                handleLocalPackagePicked(uri);
            });
    private final Runnable scanTimeoutRunnable = new Runnable() {
        @Override
        public void run() {
            stopCaseScanIfRunning();
        }
    };

    private boolean mCaseBatteryQueryActive = false;
    private boolean mCaseBatteryQueryBoxSent = false;
    private boolean mActivityResumed = false;
    @Nullable
    private CaseOtaStore.Snapshot mCaseBatteryStartSnapshot;
    private long mCaseBatteryQueryStartedAtMs = 0L;
    private final Runnable caseBatteryTimeoutRunnable = new Runnable() {
        @Override
        public void run() {
            if (!mCaseBatteryQueryActive) {
                return;
            }
            finishCaseBatteryQuery(false, -1, getString(R.string.toast_case_battery_timeout));
        }
    };

    @Override
    public void onSnapshotChanged(@NonNull CaseOtaStore.Snapshot snapshot) {
        if (!mCaseBatteryQueryActive) {
            return;
        }
        if (!TextUtils.isEmpty(snapshot.error)) {
            finishCaseBatteryQuery(false, -1, snapshot.error);
            return;
        }
        if (!mCaseBatteryQueryBoxSent && snapshot.connected) {
            mCaseBatteryQueryBoxSent = true;
            OtaByCaseService.sendAction(this, OtaByCaseService.ACTION_QUERY_BOX);
        }
        if (snapshot.connected && snapshot.boxBattery >= 0) {
            if (mCaseBatteryStartSnapshot != null) {
                if (snapshot.boxBattery != mCaseBatteryStartSnapshot.boxBattery
                        || snapshot.boxCharging != mCaseBatteryStartSnapshot.boxCharging
                        || snapshot.updatedAtMs > mCaseBatteryQueryStartedAtMs - 500L) {
                    finishCaseBatteryQuery(true, snapshot.boxBattery, null);
                    return;
                }
            } else {
                finishCaseBatteryQuery(true, snapshot.boxBattery, null);
                return;
            }
        }
        long now = System.currentTimeMillis();
        if (now - mCaseBatteryQueryStartedAtMs > CASE_BATTERY_TIMEOUT_MS) {
            finishCaseBatteryQuery(false, -1, getString(R.string.toast_case_battery_timeout));
        }
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_device_info);

        if (null != savedInstanceState) {
            mShowFullH6Version = savedInstanceState.getBoolean(KEY_SHOW_FULL_H6_VERSION, false);
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            getWindow().addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS);
            getWindow().clearFlags(WindowManager.LayoutParams.FLAG_TRANSLUCENT_STATUS);
            getWindow().setStatusBarColor(getColor(R.color.bg_main_gradient_start));
        }

        mBackIv = findViewById(R.id.iv_back);
        mBackIv.setOnClickListener(this);

        mDeviceIv = findViewById(R.id.iv_device);

        mDeviceNameTv = findViewById(R.id.tv_device_name);
        mVendorTv = findViewById(R.id.tv_vendor);
        mModelTv = findViewById(R.id.tv_model);
        mEditionTv = findViewById(R.id.tv_edition);
        mEditionTv.setOnClickListener(this);
        mMacTv = findViewById(R.id.tv_mac);
        mSnTv = findViewById(R.id.tv_sn);
        mAutoConnectRl = findViewById(R.id.rl_container_auto_connect);
        mAutoConnectRl.setOnClickListener(this);
        mAutoConnectSwitch = findViewById(R.id.switch_auto_connect);
        mAutoConnectSwitch.setClickable(false);
        mSystemRecoveryRl = findViewById(R.id.rl_container_system_recovery);
        mSystemRecoveryDivider = findViewById(R.id.view_divider_system_recovery);
        if (mSystemRecoveryRl != null) {
            mSystemRecoveryRl.setOnClickListener(this);
        }

        mFirmwareRl = findViewById(R.id.rl_container_firmware);
        mFirmwareRl.setOnClickListener(this);
        mFirmwareActionTv = findViewById(R.id.tv_firmware_action);
        mFirmwareActionTv.setOnClickListener(this);
        mFirmwareActionTv.setOnLongClickListener(this);
        mFirmwareLocalUpgradeTv = findViewById(R.id.tv_firmware_local_upgrade);
        mFirmwareLocalUpgradeTv.setOnClickListener(this);
        mFirmwareTv = findViewById(R.id.tv_firmware);
        mFirmwareUpdateDotView = findViewById(R.id.view_firmware_update_dot);
        mBthTv = findViewById(R.id.tv_bth);

        mRemoveBtn = findViewById(R.id.btn_remove);
        mRemoveBtn.setOnClickListener(this);

        mCaseContainerRl = findViewById(R.id.rl_container_case);
        mCaseContainerRl.setOnClickListener(this);
        mCaseIv = findViewById(R.id.iv_case);
        mCaseNameTv = findViewById(R.id.tv_case_name);
        mCaseNameTv.setOnClickListener(this);
        mCaseActionsLl = findViewById(R.id.ll_case_actions);
        mCheckCaseBatteryBtn = findViewById(R.id.btn_check_case_battery);
        mCheckCaseBatteryBtn.setOnClickListener(this);
        mCheckCaseBatteryBtn.setText(R.string.check_case_battery);
        mCheckCaseBatteryBtn.setPaintFlags(mCheckCaseBatteryBtn.getPaintFlags() | Paint.UNDERLINE_TEXT_FLAG);
        mRemoveCaseBtn = findViewById(R.id.btn_remove_case);
        mRemoveCaseBtn.setOnClickListener(this);
        mRemoveCaseBtn.setText(R.string.remove_case);
        mRemoveCaseBtn.setPaintFlags(mRemoveCaseBtn.getPaintFlags() | Paint.UNDERLINE_TEXT_FLAG);
        mCaseBatteryLoadingPb = findViewById(R.id.pb_case_battery_loading);
    }

    @Override
    protected void onResume() {
        super.onResume();
        mActivityResumed = true;
        CaseOtaStore.getInstance().addListener(this);

        boolean isBound = DeviceManager.getInstance().isBound();
        int boundModel = DeviceManager.getInstance().getBoundDeviceModel();
        if (DeviceManager.getInstance().isBound()) {
            BluetoothDevice device = DeviceManager.getInstance().getBoundDevice();
            mDeviceNameTv.setText(device.getName());

            int model = DeviceManager.getInstance().getBoundDeviceModel();
            if (Constants.DEVICE_MODEL_H6 == model) {
                mDeviceIv.setImageResource(R.mipmap.ic_device_model_h6);
            } else {
                mDeviceIv.setImageResource(R.mipmap.ic_device_model_h3);
            }
        } else {
            mDeviceNameTv.setText("");
            mDeviceIv.setImageResource(R.mipmap.ic_device_model_h6);
        }
        mAutoConnectSwitch.setChecked(DeviceManager.getInstance().isUserAutoConnectEnabled());

        mDeviceInfo = DeviceManager.getInstance().getDeviceInfo();
        if (null != mDeviceInfo) {
            mVendorTv.setText(mDeviceInfo.getManufacturer());
            mModelTv.setText(mDeviceInfo.getModel());
            mEditionTv.setText(mDeviceInfo.getEdition());
            mMacTv.setText(mDeviceInfo.getBtMac());
            mSnTv.setText(mDeviceInfo.getSn());
            refreshVersionTexts();
        }
        refreshFirmwareActionText();
        refreshLocalUpgradeEntryVisibility();
        refreshSystemRecoveryVisibility(isBound, boundModel);
        refreshCaseView();
    }

    @Override
    protected void onPause() {
        super.onPause();
        mActivityResumed = false;
        CaseOtaStore.getInstance().removeListener(this);
        stopCaseScanIfRunning();
        cancelCaseBatteryQueryIfAny();
    }

    @Override
    protected void onDestroy() {
        stopCaseScanIfRunning();
        cancelCaseBatteryQueryIfAny();
        mainHandler.removeCallbacks(scanTimeoutRunnable);
        mainHandler.removeCallbacks(caseBatteryTimeoutRunnable);
        super.onDestroy();
    }

    @Override
    public void onClick(View v) {
        switch (v.getId()) {
            case R.id.iv_back:
                onBackPressed();
                break;
            case R.id.rl_container_auto_connect:
                toggleAutoConnect();
                break;
            case R.id.rl_container_system_recovery:
                if (requireLogin()) {
                    return;
                }
                showSystemRecoveryDialog();
                break;
            case R.id.btn_remove:
                showRemoveConfirmDialog();
                break;
            case R.id.rl_container_firmware:
                onFirmwareTap();
                break;
            case R.id.tv_firmware_action:
                if (requireLogin()) {
                    return;
                }
                getLatestFw();
                break;
            case R.id.tv_firmware_local_upgrade:
                onLocalUpgradeTap();
                break;
            case R.id.tv_edition:
                onEditionTap();
                break;
            case R.id.rl_container_case:
            case R.id.tv_case_name:
                if (!DeviceManager.getInstance().isCaseBound()) {
                    if (requireLogin()) {
                        return;
                    }
                    startCaseScanFlow();
                }
                break;
            case R.id.btn_check_case_battery:
                if (requireLogin()) {
                    return;
                }
                beginCheckCaseBattery();
                break;
            case R.id.btn_remove_case:
                showRemoveCaseConfirmDialog();
                break;
            default:
        }
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putBoolean(KEY_SHOW_FULL_H6_VERSION, mShowFullH6Version);
    }

    @Override
    public boolean onLongClick(View v) {
        switch (v.getId()) {
            case R.id.tv_firmware_action:
                if (requireLogin()) {
                    return true;
                }
                showFirmwareIdInputDialog();
                return true;
            default:
                return false;
        }
    }

    private boolean requireLogin() {
        if (UserManager.getInstance().isLoggedIn()) {
            return false;
        }
        Intent intent = new Intent(this, PhoneNumberLoginActivity.class);
        startActivity(intent);
        return true;
    }

    private void toggleAutoConnect() {
        boolean enabled = !mAutoConnectSwitch.isChecked();
        mAutoConnectSwitch.setChecked(enabled);
        DeviceManager.getInstance().setUserAutoConnectEnabled(enabled);
    }

    private void onEditionTap() {
        if (mShowFullH6Version || null == mDeviceInfo) {
            return;
        }

        int model = DeviceManager.getInstance().getBoundDeviceModel();
        if (Constants.DEVICE_MODEL_H6 != model) {
            return;
        }

        long now = SystemClock.uptimeMillis();
        if (now - mLastEditionTapTime <= EDITION_TAP_INTERVAL_MS) {
            mEditionTapCount++;
        } else {
            mEditionTapCount = 1;
        }
        mLastEditionTapTime = now;

        if (mEditionTapCount >= EDITION_TAP_COUNT_TO_UNLOCK) {
            mShowFullH6Version = true;
            mEditionTapCount = 0;
            refreshVersionTexts();
        }
    }

    private void onFirmwareTap() {
        if (mDeviceInfo == null) {
            return;
        }

        long now = SystemClock.uptimeMillis();
        if (now - mLastFirmwareTapTime <= FIRMWARE_TAP_INTERVAL_MS) {
            mFirmwareTapCount++;
        } else {
            mFirmwareTapCount = 1;
        }
        mLastFirmwareTapTime = now;

        if (mFirmwareTapCount >= FIRMWARE_TAP_COUNT_TO_SHOW_RAW) {
            mFirmwareTapCount = 0;
            showRawVersionDialog();
        }
    }

    private void showRawVersionDialog() {
        AlertDialog.Builder builder = new AlertDialog.Builder(this);
        builder.setMessage(buildRawVersionDialogMessage());
        builder.setPositiveButton(R.string.btn_sure, null);
        Dialog alertDialog = builder.create();
        alertDialog.show();
        applyDialogWidth(alertDialog, 8);
    }

    @NonNull
    private String buildRawVersionDialogMessage() {
        String fwVer = mDeviceInfo == null ? "" : mDeviceInfo.getFwVer();
        String bthVer = mDeviceInfo == null ? "" : mDeviceInfo.getBthVer();
        return fallbackVersionText(fwVer) + "\n" + fallbackVersionText(bthVer);
    }

    @NonNull
    private String fallbackVersionText(@Nullable String version) {
        return TextUtils.isEmpty(version) ? "-" : version;
    }

    private void refreshVersionTexts() {
        if (null == mDeviceInfo) {
            return;
        }

        int model = DeviceManager.getInstance().getBoundDeviceModel();
        boolean isH6 = Constants.DEVICE_MODEL_H6 == model;
        boolean showFull = !isH6 || mShowFullH6Version;

        String fwVer = mDeviceInfo.getFwVer();
        String bthVer = mDeviceInfo.getBthVer();

        mFirmwareTv.setText(VersionUtil.formatVersion(fwVer, showFull));
        mBthTv.setText(VersionUtil.formatVersion(bthVer, showFull));
    }

    private void refreshFirmwareActionText() {
        if (mFirmwareActionTv == null) {
            return;
        }
        boolean hasNewVersion = FirmwareUpdateNoticeManager.hasNewVersionForCurrentDevice();
        mFirmwareActionTv.setText(hasNewVersion
                ? R.string.ota_found_new
                : R.string.ota_check_updates);
        if (mFirmwareUpdateDotView != null) {
            mFirmwareUpdateDotView.setVisibility(hasNewVersion ? View.VISIBLE : View.GONE);
        }
    }

    /** 本地升级入口显隐：工程页开关打开且机型为 H6 时显示。 */
    private void refreshLocalUpgradeEntryVisibility() {
        if (mFirmwareLocalUpgradeTv == null) {
            return;
        }
        boolean enabled = FirmwareUpdateNoticeManager.isLocalUpgradeEntryEnabled();
        boolean isH6 = Constants.DEVICE_MODEL_H6 == DeviceManager.getInstance().getBoundDeviceModel();
        mFirmwareLocalUpgradeTv.setVisibility(enabled && isH6 ? View.VISIBLE : View.GONE);
    }

    /** 本地升级入口点击：选择本地升级包 → 拷贝到私有目录 → 拉起升级页。 */
    private void onLocalUpgradeTap() {
        if (Constants.DEVICE_MODEL_H6 != DeviceManager.getInstance().getBoundDeviceModel()) {
            return;
        }
        if (!DeviceManager.getInstance().isDeviceConnected()) {
            ToastUtil.toast(this, R.string.toast_device_not_connected);
            return;
        }
        localPackagePickerLauncher.launch(new String[]{"*/*"});
    }

    private void handleLocalPackagePicked(@NonNull Uri uri) {
        ToastUtil.toast(this, R.string.ota_local_package_importing);
        new Thread(new Runnable() {
            @Override
            public void run() {
                final File copied = copyUriToLocalPackageDir(uri);
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        if (isFinishing() || isDestroyed()) {
                            return;
                        }
                        if (copied == null) {
                            ToastUtil.toast(getApplicationContext(), R.string.ota_local_package_copy_failed);
                            return;
                        }
                        toLocalUpgradeAct(copied.getAbsolutePath());
                    }
                });
            }
        }).start();
    }

    @Nullable
    private File copyUriToLocalPackageDir(@NonNull Uri uri) {
        InputStream in = null;
        FileOutputStream out = null;
        try {
            File dir = new File(getExternalFilesDir(null), LOCAL_PACKAGE_TEMP_DIR);
            if (!dir.exists() && !dir.mkdirs()) {
                return null;
            }
            String name = queryDisplayName(uri);
            if (TextUtils.isEmpty(name)) {
                name = "local_ota_package.bin";
            }
            File dst = new File(dir, name);
            in = getContentResolver().openInputStream(uri);
            if (in == null) {
                return null;
            }
            out = new FileOutputStream(dst);
            byte[] buf = new byte[8192];
            int len;
            while ((len = in.read(buf)) > 0) {
                out.write(buf, 0, len);
            }
            out.flush();
            return dst;
        } catch (Exception e) {
            LogUtil.e("local package copy failed: " + e);
            return null;
        } finally {
            try {
                if (in != null) {
                    in.close();
                }
            } catch (Exception ignored) {
            }
            try {
                if (out != null) {
                    out.close();
                }
            } catch (Exception ignored) {
            }
        }
    }

    @Nullable
    private String queryDisplayName(@NonNull Uri uri) {
        android.database.Cursor cursor = null;
        try {
            cursor = getContentResolver().query(uri,
                    new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null);
            if (cursor != null && cursor.moveToFirst()) {
                int idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME);
                if (idx >= 0) {
                    return cursor.getString(idx);
                }
            }
        } catch (Exception ignored) {
        } finally {
            if (cursor != null) {
                cursor.close();
            }
        }
        return null;
    }

    /** 以「本地包」形态进入直连升级页：不改动云端状态，仅停止在途静默任务避免并发。 */
    private void toLocalUpgradeAct(@NonNull String packagePath) {
        if (!DeviceManager.getInstance().isDeviceConnected()) {
            ToastUtil.toast(this, R.string.toast_device_not_connected);
            return;
        }
        OtaForGlassesService.sendAction(this, OtaForGlassesService.ACTION_SILENT_CANCEL);
        Intent intent = new Intent(this, OtaForGlassesActivity.class);
        intent.putExtra("ota_type", OtaForGlassesActivity.OTA_TYPE_1);
        intent.putExtra(OtaForGlassesActivity.EXTRA_LOCAL_PACKAGE, true);
        intent.putExtra(OtaForGlassesService.EXTRA_PACKAGE_PATH, packagePath);
        startActivity(intent);
        finish();
    }

    private void showFirmwareIdInputDialog() {
        AlertDialog.Builder builder = new AlertDialog.Builder(this);
        builder.setTitle("Eng OTA Mode");

        final EditText input = new EditText(this);
        input.setHint("Input Firmware Id");
        input.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);
        builder.setView(input);

        builder.setPositiveButton("Sure", new DialogInterface.OnClickListener() {
            @Override
            public void onClick(DialogInterface dialog, int which) {
                String firmwareIdStr = input.getText().toString();
                if (!TextUtils.isEmpty(firmwareIdStr)) {
                    try {
                        int firmwareId = Integer.parseInt(firmwareIdStr);
                        getFwById(firmwareId);
                    } catch (NumberFormatException e) {
                        e.printStackTrace();
                    }
                }
            }
        });
        builder.setNegativeButton("Cancel", null);

        builder.show();
    }

    private void showRemoveConfirmDialog() {
        AlertDialog.Builder builder = new AlertDialog.Builder(this);
        builder.setMessage(getString(R.string.tips_remove));
        builder.setNegativeButton(R.string.btn_cancel, new DialogInterface.OnClickListener() {
            @Override
            public void onClick(DialogInterface dialog, int which) {

            }
        });

        builder.setPositiveButton(R.string.btn_sure, new DialogInterface.OnClickListener() {
            @Override
            public void onClick(DialogInterface dialog, int which) {
                VNCommon.disconnect();
                DeviceManager.getInstance().removeBoundDevice();
                showRemoveResultDialog();
            }
        });

        Dialog mAlertDialog = builder.create();
        mAlertDialog.show();
        if (mAlertDialog.getWindow() != null) {
            WindowManager.LayoutParams lp = mAlertDialog.getWindow().getAttributes();
            lp.width = getWindowManager().getDefaultDisplay().getWidth() / 10 * 8; // 宽度，可根据屏幕宽度进行计算
            lp.gravity = Gravity.CENTER;
            mAlertDialog.getWindow().setAttributes(lp);
        }
    }

    private void showRemoveResultDialog() {
        AlertDialog.Builder builder = new AlertDialog.Builder(this);
        builder.setMessage(getString(R.string.tips_removed));
        builder.setCancelable(false);

        builder.setPositiveButton(R.string.btn_sure, new DialogInterface.OnClickListener() {
            @Override
            public void onClick(DialogInterface dialog, int which) {
                finish();
            }
        });

        Dialog mAlertDialog = builder.create();
        mAlertDialog.show();
        if (mAlertDialog.getWindow() != null) {
            WindowManager.LayoutParams lp = mAlertDialog.getWindow().getAttributes();
            lp.width = getWindowManager().getDefaultDisplay().getWidth() / 10 * 8; // 宽度，可根据屏幕宽度进行计算
            lp.gravity = Gravity.CENTER;
            mAlertDialog.getWindow().setAttributes(lp);
        }
    }

    private void refreshSystemRecoveryVisibility(boolean isBound, int boundModel) {
        boolean visible = isBound
                && boundModel == Constants.DEVICE_MODEL_H6
                && mDeviceInfo != null;
        if (mSystemRecoveryRl != null) {
            mSystemRecoveryRl.setVisibility(visible ? View.VISIBLE : View.GONE);
        }
        if (mSystemRecoveryDivider != null) {
            mSystemRecoveryDivider.setVisibility(visible ? View.VISIBLE : View.GONE);
        }
    }

    private void showSystemRecoveryDialog() {
        AlertDialog.Builder builder = new AlertDialog.Builder(this);
        builder.setTitle(R.string.dialog_title_system_recovery);
        builder.setMessage(getString(R.string.dialog_message_system_recovery));
        builder.setNegativeButton(R.string.btn_cancel, null);
        builder.setPositiveButton(R.string.btn_go_system_recovery, new DialogInterface.OnClickListener() {
            @Override
            public void onClick(DialogInterface dialog, int which) {
                requestSystemRecoveryLatest();
            }
        });

        Dialog alertDialog = builder.create();
        alertDialog.show();
        applyDialogWidth(alertDialog, 8);
    }

    private void applyDialogWidth(Dialog dialog, int width10) {
        if (dialog == null || dialog.getWindow() == null) {
            return;
        }
        WindowManager.LayoutParams lp = dialog.getWindow().getAttributes();
        lp.width = getWindowManager().getDefaultDisplay().getWidth() / 10 * width10;
        lp.gravity = Gravity.CENTER;
        dialog.getWindow().setAttributes(lp);
    }

    private void requestSystemRecoveryLatest() {
        if (mDeviceInfo == null) {
            return;
        }
        int model = DeviceManager.getInstance().getBoundDeviceModel();
        if (model == Constants.DEVICE_MODEL_H6) {
            requestSystemRecoveryLatestForH6();
        } else {
            requestSystemRecoveryLatestForH3();
        }
    }

    private void requestSystemRecoveryLatestForH3() {
        // TODO

    }

    private void requestSystemRecoveryLatestForH6() {
        // TODO

    }

    private void getFwById(int firmwareId) {
        if (null == mDeviceInfo) {
            return;
        }

        // TODO

    }

    private void getLatestFw() {
        if (null == mDeviceInfo) {
            return;
        }
        int model = DeviceManager.getInstance().getBoundDeviceModel();
        if (model == Constants.DEVICE_MODEL_H6) {
            getLatestFwForH6();
        } else {
            getLatestFwForH3();
        }
    }

    private void getLatestFwForH3() {
        // TODO

    }

    void showH3FirmwareDialog(LatestFwInfoV1 latestFwInfoV1) {
        AlertDialog.Builder builder = new AlertDialog.Builder(this);
        builder.setTitle(getString(R.string.ota_found_new));
        builder.setMessage(VersionUtil.formatFwInfoVersion(latestFwInfoV1, false) + "\n" + latestFwInfoV1.getVerDesc());
        builder.setNegativeButton(R.string.btn_cancel, null);
        builder.setNeutralButton(R.string.ota_ignore, new DialogInterface.OnClickListener() {
            @Override
            public void onClick(DialogInterface dialog, int which) {
                FirmwareUpdateNoticeManager.ignoreCurrentDeviceNewVersion();
                refreshFirmwareActionText();
            }
        });
        builder.setPositiveButton(R.string.ota_btn_new, new DialogInterface.OnClickListener() {
            @Override
            public void onClick(DialogInterface dialog, int which) {
                finish();
                startH3OtaActivity(latestFwInfoV1);
            }
        });

        Dialog mAlertDialog = builder.create();
        mAlertDialog.show();
        if (mAlertDialog.getWindow() != null) {
            WindowManager.LayoutParams lp = mAlertDialog.getWindow().getAttributes();
            lp.width = getWindowManager().getDefaultDisplay().getWidth() / 10 * 8;
            lp.gravity = Gravity.CENTER;
            mAlertDialog.getWindow().setAttributes(lp);
        }
    }

    private void startH3OtaActivity(LatestFwInfoV1 latestFwInfoV1) {
        if (!DeviceManager.getInstance().isDeviceConnected()) {
            ToastUtil.toast(DeviceInfoActivity.this, R.string.toast_device_not_connected);
        } else {
            Intent intent = new Intent(this, DeviceOtaActivity.class);
            intent.putExtra("ota_type", DeviceOtaActivity.OTA_TYPE_1);
            intent.putExtra("ota_fw_info", latestFwInfoV1);
            startActivity(intent);
        }
    }

    private void getLatestFwForH6() {
        // TODO

    }

    void showH6FirmwareDialog(LatestFwInfoV2 latestFwInfoV2) {
        AlertDialog.Builder builder = new AlertDialog.Builder(this);
        builder.setTitle(getString(R.string.ota_found_new));
        builder.setMessage(VersionUtil.formatVersion(latestFwInfoV2.getVerName(), false) + "\n" + latestFwInfoV2.getVerDesc());
        builder.setNegativeButton(R.string.btn_cancel, null);
        builder.setNeutralButton(R.string.ota_ignore, new DialogInterface.OnClickListener() {
            @Override
            public void onClick(DialogInterface dialog, int which) {
                FirmwareUpdateNoticeManager.ignoreCurrentDeviceNewVersion();
                refreshFirmwareActionText();
            }
        });
        builder.setPositiveButton(R.string.ota_btn_new, new DialogInterface.OnClickListener() {
            @Override
            public void onClick(DialogInterface dialog, int which) {
                openH6UpgradeFlow(latestFwInfoV2, false);
            }
        });

        Dialog mAlertDialog = builder.create();
        mAlertDialog.show();
        if (mAlertDialog.getWindow() != null) {
            WindowManager.LayoutParams lp = mAlertDialog.getWindow().getAttributes();
            lp.width = getWindowManager().getDefaultDisplay().getWidth() / 10 * 8;
            lp.gravity = Gravity.CENTER;
            mAlertDialog.getWindow().setAttributes(lp);
        }
    }

    private void openH6UpgradeFlow(@NonNull LatestFwInfoV2 latestFwInfoV2, boolean inCaseCheck) {
        boolean hasByCase = latestFwInfoV2.getByCasePackage() != null;
        boolean hasDirect = latestFwInfoV2.getDirectPackage() != null;
        if (hasByCase && hasDirect) {
            showH6UpgradeModeDialog(latestFwInfoV2, inCaseCheck);
            return;
        }
        if (hasByCase) {
            toH6ByCaseOtaAct(latestFwInfoV2, inCaseCheck);
            return;
        }
        if (hasDirect) {
            toH6DirectOtaAct(latestFwInfoV2);
            return;
        }
        ToastUtil.toast(getApplicationContext(), R.string.ota_latest_already);
    }

    private void showH6UpgradeModeDialog(@NonNull LatestFwInfoV2 latestFwInfoV2, boolean inCaseCheck) {
        String[] items = new String[]{
                getString(R.string.ota_mode_by_case),
                getString(R.string.ota_mode_direct)
        };
        AlertDialog.Builder builder = new AlertDialog.Builder(this);
        builder.setTitle(R.string.ota_mode_select_title);
        builder.setItems(items, new DialogInterface.OnClickListener() {
            @Override
            public void onClick(DialogInterface dialog, int which) {
                if (which == 0) {
                    toH6ByCaseOtaAct(latestFwInfoV2, inCaseCheck);
                } else {
                    toH6DirectOtaAct(latestFwInfoV2);
                }
            }
        });
        Dialog dialog = builder.create();
        dialog.show();
        applyDialogWidth(dialog, 8);
    }

    void toH6ByCaseOtaAct(@NonNull LatestFwInfoV2 latestFwInfoV2, boolean inCaseCheck) {
        if (latestFwInfoV2.getByCasePackage() == null) {
            ToastUtil.toast(getApplicationContext(), R.string.ota_latest_already);
            return;
        }
        Intent deviceOtaIntent = new Intent(this, OtaByCaseActivity.class);
        deviceOtaIntent.putExtra("ota_type", OtaByCaseActivity.OTA_TYPE_1);
        deviceOtaIntent.putExtra("ota_fw_info_v2", latestFwInfoV2);
        deviceOtaIntent.putExtra("need_leg_in_case_check", inCaseCheck);
        startActivity(deviceOtaIntent);
        finish();
    }

    private void toH6DirectOtaAct(@NonNull LatestFwInfoV2 latestFwInfoV2) {
        if (!DeviceManager.getInstance().isDeviceConnected()) {
            ToastUtil.toast(DeviceInfoActivity.this, R.string.toast_device_not_connected);
            return;
        }
        // 需求 2.3.1（场景 S3）：用户手动走直连升级时，先停止并清除「在途」静默任务（一律清除重来、不做续传）。
        // 若静默已完成（就绪包待升级），Service 侧会识别为「无在途任务」而忽略，保护「静默就绪」不被误清。
        OtaForGlassesService.sendAction(this, OtaForGlassesService.ACTION_SILENT_CANCEL);
        Intent intent = new Intent(this, OtaForGlassesActivity.class);
        intent.putExtra("ota_type", OtaForGlassesActivity.OTA_TYPE_1);
        intent.putExtra("ota_fw_info_h6", latestFwInfoV2);
        intent.putExtra("extra_manual_takeover", true);
        startActivity(intent);
        finish();
    }

    private void refreshCaseView() {
        DeviceManager dm = DeviceManager.getInstance();
        boolean caseBound = dm.isCaseBound();
        String name = dm.getBoundCaseName();
        if (caseBound) {
            mCaseNameTv.setText(name);
            mCaseNameTv.setTextColor(mDeviceNameTv.getCurrentTextColor());
            mCaseNameTv.setPaintFlags(mCaseNameTv.getPaintFlags() & (~Paint.UNDERLINE_TEXT_FLAG));
            mCaseActionsLl.setVisibility(View.VISIBLE);
        } else {
            mCaseNameTv.setText(R.string.bind_case_prompt);
            mCaseNameTv.setTextColor(getColor(R.color.venus_green));
            mCaseNameTv.setPaintFlags(mCaseNameTv.getPaintFlags() | Paint.UNDERLINE_TEXT_FLAG);
            mCaseActionsLl.setVisibility(View.GONE);
        }
    }

    private void startCaseScanFlow() {
        BluetoothAdapter adapter = resolveBluetoothAdapter();
        if (adapter == null) {
            ToastUtil.toast(getApplicationContext(), getString(R.string.ota_toast_bt_disabled));
            return;
        }
        if (!adapter.isEnabled()) {
            pendingScanAfterBluetoothEnable = true;
            enableBluetoothLauncher.launch(new Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE));
            return;
        }
        List<String> missing = collectMissingCasePermissions();
        if (!missing.isEmpty()) {
            ActivityCompat.requestPermissions(this, missing.toArray(new String[0]), PERMISSION_REQUEST_CODE_CASE_SCAN);
            return;
        }
        beginCaseScan();
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, @NonNull String[] permissions, @NonNull int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode != PERMISSION_REQUEST_CODE_CASE_SCAN) {
            return;
        }
        if (allPermissionsGranted(grantResults)) {
            beginCaseScan();
        } else {
            ToastUtil.toast(getApplicationContext(), "缺少蓝牙扫描所需权限");
        }
    }

    @NonNull
    private List<String> collectMissingCasePermissions() {
        List<String> missing = new ArrayList<>();
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            if (ActivityCompat.checkSelfPermission(this, Manifest.permission.BLUETOOTH_SCAN) != PackageManager.PERMISSION_GRANTED) {
                missing.add(Manifest.permission.BLUETOOTH_SCAN);
            }
            if (ActivityCompat.checkSelfPermission(this, Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED) {
                missing.add(Manifest.permission.BLUETOOTH_CONNECT);
            }
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            if (ActivityCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
                missing.add(Manifest.permission.ACCESS_FINE_LOCATION);
            }
        }
        return missing;
    }

    private boolean allPermissionsGranted(@NonNull int[] grantResults) {
        if (grantResults.length == 0) {
            return false;
        }
        for (int r : grantResults) {
            if (r != PackageManager.PERMISSION_GRANTED) {
                return false;
            }
        }
        return true;
    }

    @Nullable
    private BluetoothAdapter resolveBluetoothAdapter() {
        BluetoothManager bm = (BluetoothManager) getSystemService(BLUETOOTH_SERVICE);
        return bm == null ? null : bm.getAdapter();
    }

    @SuppressLint("MissingPermission")
    private void beginCaseScan() {
        if (scanning) {
            return;
        }
        BluetoothAdapter adapter = resolveBluetoothAdapter();
        if (adapter == null) {
            ToastUtil.toast(getApplicationContext(), getString(R.string.ota_toast_bt_disabled));
            return;
        }
        BluetoothLeScanner scanner = adapter.getBluetoothLeScanner();
        if (scanner == null) {
            ToastUtil.toast(getApplicationContext(), getString(R.string.ota_toast_bt_scanner_unavailable));
            return;
        }
        bleScanner = scanner;
        scannedDevices.clear();
        dialogCheckedIndex = -1;
        scanning = true;
        ScanSettings settings = new ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build();
        try {
            scanner.startScan(null, settings, scanCallback);
        } catch (Exception e) {
            scanning = false;
            ToastUtil.toast(getApplicationContext(), "启动扫描失败");
            return;
        }
        mainHandler.removeCallbacks(scanTimeoutRunnable);
        mainHandler.postDelayed(scanTimeoutRunnable, SCAN_TIMEOUT_MS);
        showCaseScanDialog();
    }

    @SuppressLint("MissingPermission")
    private void stopCaseScanIfRunning() {
        BluetoothLeScanner scanner = bleScanner;
        if (scanner != null && scanning) {
            try {
                scanner.stopScan(scanCallback);
            } catch (Exception ignored) {
            }
        }
        scanning = false;
        bleScanner = null;
        mainHandler.removeCallbacks(scanTimeoutRunnable);
        handleCaseScanDialogDismissed(false);
    }

    private final ScanCallback scanCallback = new ScanCallback() {
        @Override
        public void onScanResult(int callbackType, ScanResult result) {
            if (!scanning) {
                return;
            }
            if (result == null || result.getDevice() == null || result.getScanRecord() == null) {
                return;
            }
            if (!isCaseAdvertised(result.getScanRecord())) {
                return;
            }
            BluetoothDevice device = result.getDevice();
            String address = device.getAddress();
            if (TextUtils.isEmpty(address)) {
                return;
            }
            boolean exists = false;
            for (BluetoothDevice bd : scannedDevices) {
                if (address.equals(bd.getAddress())) {
                    exists = true;
                    break;
                }
            }
            if (!exists) {
                scannedDevices.add(device);
                if (scanDialogAdapter != null) {
                    scanDialogAdapter.notifyDataSetChanged();
                }
            }
        }

        @Override
        public void onBatchScanResults(List<ScanResult> results) {
            if (!scanning || results == null) {
                return;
            }
            for (ScanResult r : results) {
                onScanResult(-1, r);
            }
        }

        @Override
        public void onScanFailed(int errorCode) {
            if (!scanning) {
                return;
            }
            scanning = false;
            ToastUtil.toast(getApplicationContext(),
                    getString(R.string.ota_progress_scan_failed_format, errorCode));
        }
    };

    private boolean isCaseAdvertised(@Nullable ScanRecord record) {
        if (record == null) {
            return false;
        }
        ParcelUuid target = CaseBleGattClient.getServiceParcelUuid();
        if (target == null) {
            return false;
        }
        List<ParcelUuid> serviceUuids = record.getServiceUuids();
        if (serviceUuids != null && containsUuid(serviceUuids, target)) {
            return true;
        }
        SparseArray<byte[]> manufacturerSpecificData = record.getManufacturerSpecificData();
        if (manufacturerSpecificData != null) {
            for (int i = 0; i < manufacturerSpecificData.size(); i++) {
                byte[] bytes = manufacturerSpecificData.valueAt(i);
                if (bytes != null && containsUuid(bytes, target.getUuid())) {
                    return true;
                }
            }
        }
        byte[] raw = record.getBytes();
        if (raw != null && containsUuid(raw, target.getUuid())) {
            return true;
        }
        byte[] targetBytes = uuidToBytes(target.getUuid());
        if (targetBytes == null) {
            return false;
        }
        byte[] reversed = reverseBytes(targetBytes);
        return containsSequence(raw, targetBytes) || containsSequence(raw, reversed);
    }

    private boolean containsUuid(List<ParcelUuid> uuids, ParcelUuid target) {
        UUID targetUuid = target.getUuid();
        for (ParcelUuid p : uuids) {
            if (targetUuid.equals(p.getUuid())) {
                return true;
            }
        }
        return false;
    }

    private boolean containsUuid(byte[] bytes, UUID uuid) {
        byte[] target = uuidToBytes(uuid);
        if (target == null) {
            return false;
        }
        byte[] reversed = reverseBytes(target);
        return containsSequence(bytes, target) || containsSequence(bytes, reversed);
    }

    @Nullable
    private byte[] uuidToBytes(UUID uuid) {
        if (uuid == null) {
            return null;
        }
        ByteBuffer bb = ByteBuffer.wrap(new byte[16]);
        bb.putLong(uuid.getMostSignificantBits());
        bb.putLong(uuid.getLeastSignificantBits());
        return bb.array();
    }

    private byte[] reverseBytes(byte[] in) {
        if (in == null) {
            return null;
        }
        int len = in.length;
        byte[] out = new byte[len];
        for (int i = 0; i < len; i++) {
            out[len - 1 - i] = in[i];
        }
        return out;
    }

    private boolean containsSequence(@Nullable byte[] haystack, @Nullable byte[] needle) {
        if (haystack == null || needle == null || haystack.length < needle.length) {
            return false;
        }
        outer:
        for (int i = 0; i <= haystack.length - needle.length; i++) {
            for (int j = 0; j < needle.length; j++) {
                if (haystack[i + j] != needle[j]) {
                    continue outer;
                }
            }
            return true;
        }
        return false;
    }

    @SuppressLint("MissingPermission")
    private void showCaseScanDialog() {
        dismissCaseScanDialog();
        ListView listView = new ListView(this);
        scanDialogAdapter = new BaseAdapter() {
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

            @SuppressLint("ViewHolder")
            @Override
            public View getView(int position, View convertView, ViewGroup parent) {
                LayoutInflater inflater = LayoutInflater.from(DeviceInfoActivity.this);
                View row = inflater.inflate(R.layout.item_h6_case_device, parent, false);
                TextView name = row.findViewById(R.id.tv_name);
                TextView addr = row.findViewById(R.id.tv_summary);
                ImageView selection = row.findViewById(R.id.iv_selected);
                View root = row.findViewById(R.id.layout_root);
                BluetoothDevice bd = scannedDevices.get(position);
                name.setText(resolveCaseDeviceLabel(bd));
                addr.setText(bd.getAddress());
                boolean selected = position == dialogCheckedIndex;
                if (root != null) {
                    root.setSelected(selected);
                }
                selection.setVisibility(selected ? View.VISIBLE : View.INVISIBLE);
                return row;
            }
        };
        listView.setAdapter(scanDialogAdapter);
        listView.setChoiceMode(ListView.CHOICE_MODE_SINGLE);
        listView.setOnItemClickListener((parent, view, position, id) -> {
            dialogCheckedIndex = position;
            scanDialogAdapter.notifyDataSetChanged();
        });
        int p12 = dpToPx(this, 12);
        int p14 = dpToPx(this, 14);
        AlertDialog.Builder builder = new AlertDialog.Builder(this)
                .setTitle(R.string.ota_dialog_scan_case_title)
                .setMessage(R.string.ota_progress_scanning_case)
                .setNegativeButton(getString(R.string.btn_cancel), (dialog, which) -> {
                })
                .setNeutralButton(R.string.ota_dialog_rescan, (dialog, which) -> {
                })
                .setPositiveButton(R.string.ota_dialog_connect, (dialog, which) -> {
                });
        AlertDialog dialog = builder.create();
        scanDialog = dialog;
        dialog.setView(listView, p14, p12, p14, p12);
        dialog.setCanceledOnTouchOutside(false);
        dialog.setOnDismissListener(d -> handleCaseScanDialogDismissed(true));
        dialog.show();
        applyDialogWidth(dialog, 8);
        dialog.getButton(AlertDialog.BUTTON_NEGATIVE).setOnClickListener(v -> stopCaseScanIfRunning());
        dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener(v -> restartCaseScanInDialog());
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            if (dialogCheckedIndex < 0 || dialogCheckedIndex >= scannedDevices.size()) {
                ToastUtil.toast(getApplicationContext(), R.string.ota_toast_select_case);
                return;
            }
            BluetoothDevice device = scannedDevices.get(dialogCheckedIndex);
            @SuppressLint("MissingPermission")
            String name = device.getName() == null ? "" : device.getName();
            String address = device.getAddress();
            stopCaseScanIfRunning();
            if (!TextUtils.isEmpty(address)) {
                DeviceManager.getInstance().setBoundCase(name, address);
                refreshCaseView();
            }
        });
    }

    private void dismissCaseScanDialog() {
        AlertDialog d = scanDialog;
        scanDialog = null;
        scanDialogAdapter = null;
        if (d != null && d.isShowing()) {
            d.dismiss();
        }
    }

    private void restartCaseScanInDialog() {
        stopCaseScanIfRunning();
        mainHandler.post(() -> {
            if (isFinishing()) {
                return;
            }
            startCaseScanFlow();
        });
    }

    private void handleCaseScanDialogDismissed(boolean fromUser) {
        if (scanning) {
            BluetoothLeScanner scanner = bleScanner;
            if (scanner != null) {
                try {
                    scanner.stopScan(scanCallback);
                } catch (Exception ignored) {
                }
            }
            scanning = false;
            bleScanner = null;
            mainHandler.removeCallbacks(scanTimeoutRunnable);
        }
        dismissCaseScanDialog();
    }

    @SuppressLint("MissingPermission")
    private String resolveCaseDeviceLabel(BluetoothDevice device) {
        if (device == null) {
            return "Unknown";
        }
        try {
            String name = device.getName();
            if (!TextUtils.isEmpty(name)) {
                return name;
            }
        } catch (SecurityException ignored) {
        }
        String addr = device.getAddress();
        return TextUtils.isEmpty(addr) ? "Unknown" : addr;
    }

    private int dpToPx(Activity activity, int dp) {
        if (activity == null) {
            return dp;
        }
        float density = activity.getResources().getDisplayMetrics().density;
        return (int) (dp * density + 0.5f);
    }

    private void showRemoveCaseConfirmDialog() {
        AlertDialog.Builder builder = new AlertDialog.Builder(this);
        builder.setTitle(R.string.dialog_title_remove_case);
        builder.setMessage(R.string.dialog_message_remove_case);
        builder.setNegativeButton(R.string.btn_cancel, null);
        builder.setPositiveButton(R.string.btn_sure, (dialog, which) -> {
            DeviceManager.getInstance().removeBoundCase();
            refreshCaseView();
        });
        Dialog alertDialog = builder.create();
        alertDialog.show();
        applyDialogWidth(alertDialog, 8);
    }

    private void beginCheckCaseBattery() {
        if (mCaseBatteryQueryActive) {
            return;
        }
        DeviceManager dm = DeviceManager.getInstance();
        if (!dm.isCaseBound()) {
            ToastUtil.toast(getApplicationContext(), getString(R.string.toast_case_not_bound));
            return;
        }
        String address = dm.getBoundCaseAddress();
        if (TextUtils.isEmpty(address)) {
            ToastUtil.toast(getApplicationContext(), getString(R.string.toast_case_not_bound));
            return;
        }
        BluetoothAdapter adapter = resolveBluetoothAdapter();
        if (adapter == null || !adapter.isEnabled()) {
            ToastUtil.toast(getApplicationContext(), getString(R.string.ota_toast_bt_disabled));
            return;
        }
        List<String> missing = collectMissingCasePermissions();
        if (!missing.isEmpty()) {
            ActivityCompat.requestPermissions(this, missing.toArray(new String[0]), PERMISSION_REQUEST_CODE_CASE_SCAN);
            return;
        }
        mCaseBatteryQueryActive = true;
        mCaseBatteryLoadingPb.setVisibility(View.VISIBLE);
        mCheckCaseBatteryBtn.setEnabled(false);
        mCaseBatteryQueryBoxSent = false;
        mCaseBatteryStartSnapshot = CaseOtaStore.getInstance().getSnapshot();
        mCaseBatteryQueryStartedAtMs = System.currentTimeMillis();
        mainHandler.removeCallbacks(caseBatteryTimeoutRunnable);
        mainHandler.postDelayed(caseBatteryTimeoutRunnable, CASE_BATTERY_TIMEOUT_MS);
        OtaByCaseService.sendAction(this, OtaByCaseService.ACTION_CONNECT, address, dm.getBoundCaseName());
    }

    private void cancelCaseBatteryQueryIfAny() {
        if (!mCaseBatteryQueryActive) {
            return;
        }
        mCaseBatteryLoadingPb.setVisibility(View.INVISIBLE);
        mCheckCaseBatteryBtn.setEnabled(true);
        mCaseBatteryQueryActive = false;
        mCaseBatteryQueryBoxSent = false;
        mCaseBatteryStartSnapshot = null;
        mainHandler.removeCallbacks(caseBatteryTimeoutRunnable);
        OtaByCaseService.sendAction(this, OtaByCaseService.ACTION_STOP);
    }

    private void finishCaseBatteryQuery(boolean success, int boxBatteryPct, @Nullable String error) {
        if (!mCaseBatteryQueryActive) {
            return;
        }
        mCaseBatteryQueryActive = false;
        mCaseBatteryQueryBoxSent = false;
        mCaseBatteryStartSnapshot = null;
        mCaseBatteryLoadingPb.setVisibility(View.INVISIBLE);
        mCheckCaseBatteryBtn.setEnabled(true);
        mainHandler.removeCallbacks(caseBatteryTimeoutRunnable);
        OtaByCaseService.sendAction(this, OtaByCaseService.ACTION_STOP);
        if (success) {
            showCaseBatteryDialog(boxBatteryPct);
            return;
        }
        String msg = TextUtils.isEmpty(error)
                ? getString(R.string.toast_case_battery_timeout)
                : OtaErrorLocalizer.localize(getApplicationContext(), error);
        ToastUtil.toast(getApplicationContext(), msg);
    }

    private void showCaseBatteryDialog(int boxBatteryPct) {
        AlertDialog.Builder builder = new AlertDialog.Builder(this);
        builder.setTitle(R.string.dialog_title_case_battery);
        builder.setMessage(getString(R.string.dialog_message_case_battery_format, boxBatteryPct));
        builder.setPositiveButton(R.string.btn_sure, null);
        Dialog alertDialog = builder.create();
        alertDialog.show();
        applyDialogWidth(alertDialog, 8);
    }
}
