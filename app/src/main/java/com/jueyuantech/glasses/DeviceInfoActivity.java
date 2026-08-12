package com.jueyuantech.glasses;

import android.app.Dialog;
import android.bluetooth.BluetoothDevice;
import android.content.DialogInterface;
import android.content.Intent;
import android.os.Build;
import android.os.Bundle;
import android.os.SystemClock;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.RelativeLayout;
import android.widget.TextView;

import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.widget.SwitchCompat;

import com.google.gson.Gson;
import com.jueyuantech.glasses.common.Constants;
import com.jueyuantech.glasses.device.DeviceManager;
import com.jueyuantech.glasses.login.PhoneNumberLoginActivity;
import com.jueyuantech.glasses.net.bean.v1.LatestFwInfoV1;
import com.jueyuantech.glasses.net.bean.v1.LatestFwRspV1;
import com.jueyuantech.glasses.scene.ota.OtaByCaseActivity;
import com.jueyuantech.glasses.util.LogUtil;
import com.jueyuantech.glasses.util.ToastUtil;
import com.jueyuantech.glasses.util.VersionUtil;
import com.jueyuantech.venussdk.VNCommon;
import com.jueyuantech.venussdk.bean.VNDeviceInfo;

public class DeviceInfoActivity extends AppCompatActivity implements View.OnClickListener, View.OnLongClickListener {

    private Gson gson = new Gson();

    private static final String KEY_SHOW_FULL_H6_VERSION = "show_full_h6_version";
    private static final long EDITION_TAP_INTERVAL_MS = 500L;
    private static final int EDITION_TAP_COUNT_TO_UNLOCK = 10;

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

    private VNDeviceInfo mDeviceInfo;
    private int mEditionTapCount = 0;
    private long mLastEditionTapTime = 0L;
    private boolean mShowFullH6Version = false;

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
        mFirmwareActionTv = findViewById(R.id.tv_firmware_action);
        mFirmwareActionTv.setOnClickListener(this);
        mFirmwareActionTv.setOnLongClickListener(this);
        mFirmwareTv = findViewById(R.id.tv_firmware);
        mBthTv = findViewById(R.id.tv_bth);

        mRemoveBtn = findViewById(R.id.btn_remove);
        mRemoveBtn.setOnClickListener(this);
    }

    @Override
    protected void onResume() {
        super.onResume();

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
        refreshSystemRecoveryVisibility(isBound, boundModel);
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
            case R.id.tv_firmware_action:
                if (requireLogin()) {
                    return;
                }
                getLatestFw();
                break;
            case R.id.tv_edition:
                onEditionTap();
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
        mFirmwareActionTv.setText(FirmwareUpdateNoticeManager.hasNewVersionForCurrentDevice()
                ? R.string.ota_found_new
                : R.string.ota_check_updates);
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

    private void toDeviceOtaAct(LatestFwInfoV1 latestFwInfoV1, boolean inCaseCheck) {
        int model = DeviceManager.getInstance().getBoundDeviceModel();
        if (model != Constants.DEVICE_MODEL_H6 && !DeviceManager.getInstance().isDeviceConnected()) {
            ToastUtil.toast(DeviceInfoActivity.this, "Device is not connect");
            return;
        }

        Intent deviceOtaIntent = new Intent(this,
                model == Constants.DEVICE_MODEL_H6 ? OtaByCaseActivity.class : DeviceOtaActivity.class);
        deviceOtaIntent.putExtra("ota_type",
                model == Constants.DEVICE_MODEL_H6 ? OtaByCaseActivity.OTA_TYPE_1 : DeviceOtaActivity.OTA_TYPE_1);
        deviceOtaIntent.putExtra("ota_fw_info", latestFwInfoV1);
        if (model == Constants.DEVICE_MODEL_H6) {
            deviceOtaIntent.putExtra("in_case_check", inCaseCheck);
        }
        startActivity(deviceOtaIntent);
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

        // TODO backend service and toDeviceOtaAct

    }

    private void getFwById(int firmwareId) {
        if (null == mDeviceInfo) {
            return;
        }

        // TODO backend service and toDeviceOtaAct

    }

    private void getLatestFw() {
        if (null == mDeviceInfo) {
            return;
        }

        // TODO backend service and toDeviceOtaAct

    }
}
