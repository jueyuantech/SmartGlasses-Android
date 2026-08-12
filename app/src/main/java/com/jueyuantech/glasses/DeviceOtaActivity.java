package com.jueyuantech.glasses;

import android.Manifest;
import android.app.AlertDialog;
import android.app.Dialog;
import android.bluetooth.BluetoothDevice;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.PixelFormat;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Message;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.LayoutInflater;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.RelativeLayout;
import android.widget.SeekBar;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.app.ActivityCompat;

import com.jueyuantech.glasses.device.DeviceManager;
import com.jueyuantech.glasses.net.bean.v1.LatestFwInfoV1;
import com.jueyuantech.glasses.util.LogUtil;
import com.jueyuantech.glasses.util.ToastUtil;
import com.jueyuantech.glasses.util.VersionUtil;
import com.jueyuantech.venussdk.VNConstant;
import com.jueyuantech.venussdk.VNOTA;
import com.jueyuantech.venussdk.listener.VNOtaServiceListener;

import java.io.File;
import java.util.List;

public class DeviceOtaActivity extends AppCompatActivity implements View.OnClickListener {

    private static final boolean DEBUG = false;

    private static final int MIN_BATTERY_LEVEL_FOR_OTA = 40;

    private static final int PERMISSION_REQUEST_CODE_READ_PHONE_STATE = 101;
    private WindowManager mWindowManager;
    private View mPermissionTipView;

    private ImageView mBackIv, mHelpIv;
    private Button mDownloadBtn, mUpgradeBtn;
    private RelativeLayout mVersionInfoRl;
    private TextView mVersionNameTv;
    private TextView mVersionInfoTv;
    private RelativeLayout mProgressContainerRl;
    private TextView mProgressTv;
    private SeekBar mProgressSkb;
    private RelativeLayout mDebugButtonsContainerRl;
    
    // 调试按钮
    private Button mDebugInitBtn, mDebugConnectBtn, mDebugDisconnectBtn;
    private Button mDebugStartBtn, mDebugStopBtn, mDebugRefreshBtn;
    // 通用调试按钮
    private Button mDebugConnectCommonBtn, mDebugDisconnectCommonBtn, mDebugRefreshCommonBtn;

    private String user;
    private String filePath;
    private LatestFwInfoV1 fwInfoV1;

    public static final int OTA_TYPE_1 = 1;
    public static final int OTA_TYPE_2 = 2;
    public static final int OTA_TYPE_3 = 3;

    private int mCurType = OTA_TYPE_1;

    private static final int MSG_PROGRESS_UPDATE = 1;
    private static final int MSG_DOWNLOAD_FINISHED = 2;
    private Handler mHandler = new Handler() {
        @Override
        public void handleMessage(@NonNull Message msg) {
            super.handleMessage(msg);
            switch (msg.what) {
                case MSG_PROGRESS_UPDATE:
                    try {
                        String progressStr = (String) msg.obj;
                        mProgressTv.setText(progressStr);
                        mProgressSkb.setProgress((int) Math.floor(Float.parseFloat(progressStr)));
                    } catch (Exception e) {
                        e.printStackTrace();
                    }
                    break;
                case MSG_DOWNLOAD_FINISHED:
                    processDownloadFinished();
                    break;
                default:
            }
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_device_ota);

        mWindowManager = (WindowManager) getSystemService(Context.WINDOW_SERVICE);

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            getWindow().addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS);
            getWindow().clearFlags(WindowManager.LayoutParams.FLAG_TRANSLUCENT_STATUS);
            getWindow().setStatusBarColor(getColor(R.color.bg_main_gradient_start));
        }

        mBackIv = findViewById(R.id.iv_back);
        mBackIv.setOnClickListener(this);
        
        mHelpIv = findViewById(R.id.iv_help);
        mHelpIv.setOnClickListener(this);

        mDownloadBtn = findViewById(R.id.btn_download);
        mDownloadBtn.setOnClickListener(this);
        mUpgradeBtn = findViewById(R.id.btn_upgrade);
        mUpgradeBtn.setOnClickListener(this);
        mProgressContainerRl = findViewById(R.id.rl_container_progress);
        mVersionInfoRl = findViewById(R.id.rl_container_version_info);
        mVersionNameTv = findViewById(R.id.tv_version_name);
        mVersionInfoTv = findViewById(R.id.tv_version_info);
        mProgressTv = findViewById(R.id.tv_progress);
        mProgressSkb = findViewById(R.id.skb_progress);
        mProgressSkb.setOnTouchListener(new View.OnTouchListener() {
            @Override
            public boolean onTouch(View v, MotionEvent event) {
                return true;
            }
        });
        
        // 初始化调试按钮
        initDebugButtons();
    }

    @Override
    protected void onResume() {
        super.onResume();
        LogUtil.mark();
        updateView();
    }

    @Override
    public void onClick(View v) {
        switch (v.getId()) {
            case R.id.iv_back:
                if (isUpgrading) {
                    showExistDialog();
                } else {
                    finish();
                }
                break;
            case R.id.iv_help:
                // 切换调试按钮容器的显示和隐藏
                if (mDebugButtonsContainerRl.getVisibility() == View.VISIBLE) {
                    mDebugButtonsContainerRl.setVisibility(View.GONE);
                } else {
                    mDebugButtonsContainerRl.setVisibility(View.VISIBLE);
                }
                break;
            case R.id.btn_download:
                LatestFwInfoV1.PkgConfigDTO firstPkgConfig = getFirstPkgConfig();
                if (firstPkgConfig == null) {
                    ToastUtil.toast(getApplicationContext(), "固件配置为空，无法下载");
                    return;
                }
                downloadFirmware(firstPkgConfig);
                break;
            case R.id.btn_upgrade:
                //upgrade();
                ToastUtil.toast(getApplicationContext(), "升级策略无法确定");
                break;
            // 调试按钮点击事件
            case R.id.btn_debug_init:
                debugInit();
                break;
            case R.id.btn_debug_connect:
                debugConnect();
                break;
            case R.id.btn_debug_disconnect:
                debugDisconnect();
                break;
            case R.id.btn_debug_start:
                debugStart();
                break;
            case R.id.btn_debug_stop:
                debugStop();
                break;
            case R.id.btn_debug_refresh:
                debugRefreshStatus();
                break;
            // 通用调试按钮点击事件
            case R.id.btn_debug_connect_common:
                debugConnectCommon();
                break;
            case R.id.btn_debug_disconnect_common:
                debugDisconnectCommon();
                break;
            case R.id.btn_debug_refresh_common:
                debugRefreshCommonStatus();
                break;
        }
    }

    @Override
    public boolean onKeyDown(int keyCode, KeyEvent event) {
        if (keyCode == KeyEvent.KEYCODE_BACK) {
            if (isUpgrading) {
                showExistDialog();
            } else {
                finish();
            }
            return false;
        }
        return super.onKeyDown(keyCode, event);
    }

    private void showExistDialog() {
        AlertDialog.Builder builder = new AlertDialog.Builder(this);
        builder.setMessage(getString(R.string.ota_processing_title));
        builder.setMessage(getString(R.string.ota_processing_message));
        builder.setNegativeButton(R.string.ota_processing_negative, null);

        builder.setPositiveButton(R.string.ota_processing_positive, new DialogInterface.OnClickListener() {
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

    private void updateView() {
        Intent intent = getIntent();
        mCurType = intent.getIntExtra("ota_type", OTA_TYPE_1);
        if (OTA_TYPE_1 == mCurType) {
            fwInfoV1 = (LatestFwInfoV1) intent.getSerializableExtra("ota_fw_info");
            mVersionNameTv.setText(VersionUtil.formatFwInfoVersion(fwInfoV1, false));
            mVersionInfoTv.setText(fwInfoV1.getVerDesc());

            user = "firmware";
            if (TextUtils.isEmpty(filePath)) {
                mDownloadBtn.setVisibility(View.VISIBLE);
                mUpgradeBtn.setVisibility(View.GONE);
            } else {
                mDownloadBtn.setVisibility(View.GONE);
                mUpgradeBtn.setVisibility(View.VISIBLE);
            }
        } else if (OTA_TYPE_2 == mCurType) {

        } else if (OTA_TYPE_3 == mCurType) {
            mVersionInfoTv.setText("Local upgrade");
            user = intent.getStringExtra("user");
            filePath = intent.getStringExtra("filePath");
            mDownloadBtn.setVisibility(View.GONE);
            mUpgradeBtn.setVisibility(View.VISIBLE);
        }
    }

    private LatestFwInfoV1.PkgConfigDTO getFirstPkgConfig() {
        if (fwInfoV1 == null) {
            return null;
        }
        List<LatestFwInfoV1.PkgConfigDTO> pkgConfigList = fwInfoV1.getPkgConfig();
        if (pkgConfigList == null || pkgConfigList.isEmpty()) {
            return null;
        }
        return pkgConfigList.get(0);
    }

    private void refreshUI(String msg) {
        runOnUiThread(new Runnable() {
            @Override
            public void run() {
                mProgressTv.setText(msg);
            }
        });
    }

    private boolean isConfigReady() {
        File otaFile = new File(filePath);
        if (otaFile.exists() && otaFile.canRead() /* && crc */) {

        } else {
            LogUtil.e("file check failed");
            ToastUtil.toast(this, "file check failed");
            return false;
        }

        BluetoothDevice device = DeviceManager.getInstance().getBoundDevice();
        if (null == device) {
            LogUtil.e("device check failed");
            ToastUtil.toast(this, "device check failed");
            return false;
        }

        if ("firmware".equals(user)) {
            LogUtil.i("firmware");
        } else if ("bth".equals(user)) {
            LogUtil.i("bth");
        } else {
            LogUtil.e("user check failed");
            ToastUtil.toast(this, "user check failed");
            return false;
        }

        return true;
    }

    private int maxRetries = 3;
    private int retryCount = 0;
    private Handler handler = new Handler();
    private Runnable serviceStateCheckRunnable = new Runnable() {
        @Override
        public void run() {
            if (retryCount < maxRetries) {
                if (DeviceManager.getInstance().isDeviceConnected()) {
                    retryCount++;
                    handler.postDelayed(this, 1000);
                    refreshUI("reset datapath " + retryCount);
                } else {
                    startVenusOta();
                }
            } else {
                refreshUI("reset datapath failed");
            }
        }
    };

    private void upgrade() {
        if (TextUtils.isEmpty(user) || TextUtils.isEmpty(filePath)) {
            ToastUtil.toast(getApplicationContext(), R.string.ota_latest_already);
            return;
        }

        if (!isConfigReady()) {
            return;
        }

        if (DeviceManager.getInstance().getBattery() < MIN_BATTERY_LEVEL_FOR_OTA) {
            ToastUtil.toast(getApplicationContext(), getString(R.string.ota_battery_low, MIN_BATTERY_LEVEL_FOR_OTA));
            return;
        }

        if (isReadPhoneStatePermissionGranted()) {
            // Permission granted, proceed
        } else {
            showPermissionTip(
                    getString(R.string.permission_dialog_phone_state_title),
                    getString(R.string.permission_dialog_phone_state_content)
            );
            ActivityCompat.requestPermissions(this, new String[]{
                    Manifest.permission.READ_PHONE_STATE
            }, PERMISSION_REQUEST_CODE_READ_PHONE_STATE);
            return;
        }

        mUpgradeBtn.setEnabled(false);
        mUpgradeBtn.setText(R.string.ota_upgrading);

        DeviceManager.getInstance().setTemporaryReconnectSuppressed(true);
        if (DeviceManager.getInstance().isDeviceConnected()) {
            DeviceManager.getInstance().disconnectCurrentDevice();
            retryCount = 1;
            mHandler.postDelayed(serviceStateCheckRunnable, 1000);
            refreshUI("reset datapath");
        } else {
            startVenusOta();
        }
    }

    private void startVenusOta() {
        int otaUser = VNConstant.Ota.User.FIRMWARE;
        if ("firmware".equals(user)) {
            LogUtil.i("firmware");
            otaUser = VNConstant.Ota.User.FIRMWARE;
        } else if ("bth".equals(user)) {
            LogUtil.i("bth");
            otaUser = VNConstant.Ota.User.BTH;
        }
        VNOTA.setOtaServiceListener(venusOtaServiceListener);
        VNOTA.initOta(
                DeviceManager.getInstance().getBoundDevice(),
                filePath,
                otaUser);
        VNOTA.connect(DeviceManager.getInstance().getBoundDevice());
    }

    private void showSuccessDialog() {
        FirmwareUpdateNoticeManager.updateCurrentDeviceHasNewVersion(false);
        AlertDialog.Builder builder = new AlertDialog.Builder(this);
        builder.setMessage("升级成功");
        builder.setCancelable(false);
        builder.setPositiveButton(R.string.btn_sure, (dialog, id) -> {
            finish();
        });
        AlertDialog dialog = builder.create();
        dialog.show();
    }

    private void showErrorDialog(String msg) {
        AlertDialog.Builder builder = new AlertDialog.Builder(this);
        builder.setTitle("升级失败");
        builder.setMessage(msg);
        builder.setCancelable(false);
        builder.setPositiveButton(R.string.btn_sure, (dialog, id) -> {
            finish();
        });
        AlertDialog dialog = builder.create();
        dialog.show();
    }

    private boolean isUpgrading = false;
    private VNOtaServiceListener venusOtaServiceListener = new VNOtaServiceListener() {
        @Override
        public void onConnected() {
            LogUtil.mark();
            isUpgrading = true;
            VNOTA.startOta();
        }

        @Override
        public void onDisconnected() {
            LogUtil.mark();
            isUpgrading = false;
            //DeviceManager.getInstance().setTemporaryReconnectSuppressed(false);
            runOnUiThread(new Runnable() {
                @Override
                public void run() {
                    mUpgradeBtn.setEnabled(true);
                    mUpgradeBtn.setText(R.string.ota_start_upgrade);
                }
            });
        }

        @Override
        public void onSuccess() {
            LogUtil.mark();
            isUpgrading = false;

            VNOTA.disconnect();
            DeviceManager.getInstance().removeDeviceInfo();
            DeviceManager.getInstance().setTemporaryReconnectSuppressed(false);

            runOnUiThread(new Runnable() {
                @Override
                public void run() {
                    showSuccessDialog();
                }
            });
        }

        @Override
        public void onError(int errCode, String message) {
            LogUtil.mark();
            isUpgrading = false;

            VNOTA.disconnect();
            DeviceManager.getInstance().setTemporaryReconnectSuppressed(false);

            refreshUI(message);
            String originalMsg = message;
            if (VNConstant.Ota.ErrorCode.IMAGE_SIZE_ERROR == errCode) {
                originalMsg = getString(R.string.ota_error_image_size);
            }
            final String finalMsg = originalMsg;
            runOnUiThread(new Runnable() {
                @Override
                public void run() {
                    showErrorDialog(finalMsg);
                }
            });
        }

        @Override
        public void onStateChanged(int code, String message) {
            refreshUI(message);
        }

        @Override
        public void onProgressChanged(String progress) {
            Message.obtain(mHandler, MSG_PROGRESS_UPDATE, progress).sendToTarget();
        }
    };

    private void downloadFirmware(LatestFwInfoV1.PkgConfigDTO pkgConfig) {
        mDownloadBtn.setEnabled(false);
        mDownloadBtn.setText(R.string.ota_downloading);

        File otaFilesDir = getExternalFilesDir("VenusOTATemp");

        // TODO backend service

    }

    private void processDownloadFinished() {
        mDownloadBtn.setVisibility(View.GONE);
        mUpgradeBtn.setVisibility(View.VISIBLE);
    }

    /**
     * 初始化调试按钮
     */
    private void initDebugButtons() {
        // 初始化调试按钮容器并设置为隐藏
        mDebugButtonsContainerRl = findViewById(R.id.rl_container_debug_buttons);
        mDebugButtonsContainerRl.setVisibility(View.GONE);
        
        mDebugInitBtn = findViewById(R.id.btn_debug_init);
        mDebugConnectBtn = findViewById(R.id.btn_debug_connect);
        mDebugDisconnectBtn = findViewById(R.id.btn_debug_disconnect);
        mDebugStartBtn = findViewById(R.id.btn_debug_start);
        mDebugStopBtn = findViewById(R.id.btn_debug_stop);
        mDebugRefreshBtn = findViewById(R.id.btn_debug_refresh);
        
        // 初始化通用调试按钮
        mDebugConnectCommonBtn = findViewById(R.id.btn_debug_connect_common);
        mDebugDisconnectCommonBtn = findViewById(R.id.btn_debug_disconnect_common);
        mDebugRefreshCommonBtn = findViewById(R.id.btn_debug_refresh_common);
        
        mDebugInitBtn.setOnClickListener(this);
        mDebugConnectBtn.setOnClickListener(this);
        mDebugDisconnectBtn.setOnClickListener(this);
        mDebugStartBtn.setOnClickListener(this);
        mDebugStopBtn.setOnClickListener(this);
        mDebugRefreshBtn.setOnClickListener(this);
        
        // 设置通用调试按钮点击事件
        mDebugConnectCommonBtn.setOnClickListener(this);
        mDebugDisconnectCommonBtn.setOnClickListener(this);
        mDebugRefreshCommonBtn.setOnClickListener(this);
    }
    
    /**
     * 调试功能 - 初始化
     */
    private void debugInit() {
        if (TextUtils.isEmpty(user) || TextUtils.isEmpty(filePath)) {
            ToastUtil.toast(getApplicationContext(), "请先选择固件文件");
            return;
        }
        
        if (!isConfigReady()) {
            return;
        }
        
        int otaUser = VNConstant.Ota.User.FIRMWARE;
        if ("firmware".equals(user)) {
            LogUtil.i("firmware");
            otaUser = VNConstant.Ota.User.FIRMWARE;
        } else if ("bth".equals(user)) {
            LogUtil.i("bth");
            otaUser = VNConstant.Ota.User.BTH;
        }
        
        VNOTA.setOtaServiceListener(venusOtaServiceListener);
        VNOTA.initOta(
                DeviceManager.getInstance().getBoundDevice(),
                filePath,
                otaUser);
        
        refreshUI("初始化完成");
    }
    
    /**
     * 调试功能 - 连接
     */
    private void debugConnect() {
        if (!VNOTA.isConnected()) {
            VNOTA.connect(DeviceManager.getInstance().getBoundDevice());
            refreshUI("正在连接...");
        } else {
            refreshUI("已连接");
        }
    }
    
    /**
     * 调试功能 - 断开连接
     */
    private void debugDisconnect() {
        if (VNOTA.isConnected()) {
            VNOTA.disconnect();
            refreshUI("已断开连接");
        } else {
            refreshUI("未连接");
        }
    }
    
    /**
     * 调试功能 - 开始
     */
    private void debugStart() {
        VNOTA.startOta();
        refreshUI("开始OTA");
    }
    
    /**
     * 调试功能 - 停止
     */
    private void debugStop() {
        VNOTA.stopOta();
        refreshUI("停止OTA");
    }
    
    /**
     * 调试功能 - 刷新连接状态
     */
    private void debugRefreshStatus() {
        boolean isConnected = VNOTA.isConnected();
        refreshUI("连接状态: " + (isConnected ? "已连接" : "未连接"));
    }
    
    /**
     * 调试功能 - 连接通用
     */
    private void debugConnectCommon() {
        if (!DeviceManager.getInstance().isDeviceConnected()) {
            BluetoothDevice boundedDevice = DeviceManager.getInstance().getBoundDevice();
            int boundedDeviceModel = DeviceManager.getInstance().getBoundDeviceModel();
            DeviceManager.getInstance().connect(boundedDevice, boundedDeviceModel);
            refreshUI("正在通用连接...");
        } else {
            refreshUI("已通用连接");
        }
    }
    
    /**
     * 调试功能 - 断开通用连接
     */
    private void debugDisconnectCommon() {
        if (DeviceManager.getInstance().isDeviceConnected()) {
            // 使用通用方式断开连接，可以根据实际情况修改
            DeviceManager.getInstance().setTemporaryReconnectSuppressed(true);
            DeviceManager.getInstance().disconnectCurrentDevice();
            refreshUI("已断开通用连接");
        } else {
            refreshUI("未通用连接");
        }
    }
    
    /**
     * 调试功能 - 刷新通用连接状态
     */
    private void debugRefreshCommonStatus() {
        boolean isConnected = DeviceManager.getInstance().isDeviceConnected();
        refreshUI("通用连接状态: " + (isConnected ? "已连接" : "未连接"));
    }

    /* Permission Check START */
    @Override
    protected void onDestroy() {
        dismissPermissionTip();
        super.onDestroy();
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, @NonNull String[] permissions, @NonNull int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        switch (requestCode) {
            case PERMISSION_REQUEST_CODE_READ_PHONE_STATE:
                dismissPermissionTip();
                if (grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
                    upgrade();
                } else {
                    ToastUtil.toast(getApplicationContext(), "Permission Denied");
                }
                break;
            default:
                break;
        }
    }

    private void showPermissionTip(String title, String content) {
        if (null == mPermissionTipView) {
            mPermissionTipView = LayoutInflater.from(this).inflate(R.layout.view_top_tip, null);
        }

        TextView titleTv = mPermissionTipView.findViewById(R.id.tv_title);
        titleTv.setText(title);
        TextView contentTv = mPermissionTipView.findViewById(R.id.tv_content);
        contentTv.setText(content);

        if (null != mWindowManager) {
            WindowManager.LayoutParams layoutParams = new WindowManager.LayoutParams();
            layoutParams.flags = WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL |    //不拦截页面点击事件
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE |
                    WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE;
            layoutParams.format = PixelFormat.TRANSLUCENT;
            layoutParams.gravity = Gravity.TOP;
            mWindowManager.addView(mPermissionTipView, layoutParams);
        }
    }

    private void dismissPermissionTip() {
        if (null != mPermissionTipView) {
            try {
                mWindowManager.removeViewImmediate(mPermissionTipView);
            } catch (Exception e) {
                e.printStackTrace();
            }
        }
    }

    private boolean isReadPhoneStatePermissionGranted() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            return ActivityCompat.checkSelfPermission(this, Manifest.permission.READ_PHONE_STATE) == PackageManager.PERMISSION_GRANTED;
        } else {
            return true;
        }
    }
    /* Permission Check END */
}
