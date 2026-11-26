package com.jueyuantech.glasses;

import static com.jueyuantech.glasses.common.Constants.MMKV_TOUCHPAD_FLOATING_KEY;
import static com.jueyuantech.glasses.common.Constants.STT_FUNC_TRANSLATE;
import static com.jueyuantech.glasses.common.Constants.TOUCHPAD_FLOATING_DISABLED;
import static com.jueyuantech.glasses.common.Constants.TOUCHPAD_FLOATING_ENABLED;
import static com.jueyuantech.glasses.common.Constants.ACTION_TOUCHPAD_FLOATING_STATE_CHANGED;
import static com.jueyuantech.glasses.common.Constants.EXTRA_TOUCHPAD_FLOATING_ENABLED;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.widget.SwitchCompat;
import androidx.core.app.ActivityCompat;

import android.Manifest;
import android.app.Dialog;
import android.bluetooth.BluetoothAdapter;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.drawable.ColorDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.KeyEvent;
import android.view.LayoutInflater;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.RelativeLayout;
import android.widget.TextView;

import com.amap.api.maps.MapsInitializer;
import com.amap.api.navi.AmapNaviPage;
import com.amap.api.navi.AmapNaviParams;
import com.amap.api.navi.AmapNaviType;
import com.amap.api.navi.AmapPageType;
import com.google.android.material.snackbar.Snackbar;
import com.jueyuantech.glasses.amap.NaviActivity;
import com.jueyuantech.glasses.common.Constants;
import com.jueyuantech.glasses.common.ScreenCastGate;
import com.jueyuantech.glasses.common.TestModeGate;
import com.jueyuantech.glasses.common.UserPromptHelper;
import com.jueyuantech.glasses.device.DeviceConnectionStage;
import com.jueyuantech.glasses.device.DeviceManager;
import com.jueyuantech.glasses.net.bean.v2.LatestFwInfoV2;
import com.jueyuantech.glasses.permission.BackgroundPermissionActivity;
import com.jueyuantech.glasses.permission.PermissionGuideFragment;
import com.jueyuantech.glasses.scene.assistant.AssistantActivity;
import com.jueyuantech.glasses.scene.assistant.AssistantController;
import com.jueyuantech.glasses.scene.minutes.MinutesActivity;
import com.jueyuantech.glasses.scene.minutes.MinutesConstants;
import com.jueyuantech.glasses.scene.RemoteViewCoordinator;
import com.jueyuantech.glasses.scene.ota.OtaForGlassesActivity;
import com.jueyuantech.glasses.scene.ota.OtaForGlassesService;
import com.jueyuantech.glasses.scene.ota.OtaForGlassesStore;
import com.jueyuantech.glasses.scene.prompter.PrompterProActivity;
import com.jueyuantech.glasses.scene.sttcore.SttSceneSnapshot;
import com.jueyuantech.glasses.scene.sttcore.SttSceneStore;
import com.jueyuantech.glasses.scene.transcribe.TranscribeActivity;
import com.jueyuantech.glasses.scene.translate.TranslateActivity;
import com.jueyuantech.glasses.util.LogUtil;
import com.jueyuantech.glasses.util.MmkvUtil;
import com.jueyuantech.glasses.util.BroadcastUtil;
import com.jueyuantech.glasses.util.ToastUtil;
import com.jueyuantech.glasses.util.PermissionUtil;
import com.jueyuantech.glasses.util.VersionUtil;
import com.jueyuantech.glasses.login.PhoneNumberLoginActivity;
import com.jueyuantech.venussdk.VNConstant;
import com.jueyuantech.venussdk.bean.VNDeviceInfo;

public class HomeActivity extends AppCompatActivity implements View.OnClickListener, View.OnTouchListener {
    private static final boolean HOME_STT_PREVIEW_ENABLED = false;

    private final BluetoothAdapter bluetoothAdapter = BluetoothAdapter.getDefaultAdapter();
    private final SttSceneStore.Listener translateSceneListener = new SttSceneStore.Listener() {
        @Override
        public void onSceneSnapshotChanged(@NonNull SttSceneSnapshot snapshot) {
            runOnUiThread(new Runnable() {
                @Override
                public void run() {
                    updateSttPreviewText(snapshot.getPreviewText());
                    updateSettingsViews();
                }
            });
        }
    };

    private NotificationPushManager mNotificationPushManager;
    private SwitchCompat mNotificationSwitcher;
    private SwitchCompat mTouchPanelSwitcher;
    private SwitchCompat mScreenCastSwitcher;
    private boolean mScreenCastOn = false;

    private TextView mDeviceLabelTv;
    private ImageView mAvatarIv;
    private ImageView mDeviceIv;
    private TextView mSttPreviewTv;
    private View mAssistantFab;
    private RelativeLayout mDeviceAddRl;
    private RelativeLayout mDeviceConnectRl;
    private TextView mDeviceConnectActionTv;

    private RelativeLayout mBatteryLevelRl;
    private TextView mBatteryLevelTv;
    private ImageView mBatteryLevelIv;
    private ImageView mBatteryChargeIv;
    private ImageView mDeviceSysStateIv;
    private RelativeLayout mDeviceStatusRl;
    private RelativeLayout mTouchPanelRl;
    private RelativeLayout mScreenCastRl;
    private RelativeLayout mDeviceSettingRl;
    private RelativeLayout mFuncTranslateRl;
    private RelativeLayout mFuncTranscribeRl;
    private RelativeLayout mFuncMapRl;
    private RelativeLayout mFuncPrompterRl;
    private RelativeLayout mFuncMinutesRl;
    private RelativeLayout mFuncNotificationRl;
    private RelativeLayout mFuncAiRl;
    private RelativeLayout mFuncGalleryRl;
    private TextView mFuncTranslateRunningTv;
    private TextView mFuncTranscribeRunningTv;
    private TextView mFuncMapRunningTv;
    private TextView mFuncPrompterRunningTv;
    private TextView mFuncMinutesRunningTv;
    private TextView mFuncAiRunningTv;
    private TextView mFuncGalleryRunningTv;
    private RelativeLayout mDeviceBoundContainerRl;
    private RelativeLayout mBtStateContainerRl;
    private ImageView mBtStateIv;
    private TextView mBtStateTv;
    private TextView mHowToConnectTv;
    private TextView mBgPermissionTipTv;

    private WindowManager mWindowManager;
    private View mPermissionTipView;
    private Dialog mRecoveryModeDialog;
    public static boolean isForeground = false;

    private Dialog mOverlayPermissionDialog;
    private boolean mReceiverRegistered = false;
    private PermissionGuideFragment mPermissionGuideFragment;

    /** 未收尾升级的引导弹框（App 重启后，链路就绪并探测确认设备侧仍有升级记录时展示）。 */
    private AlertDialog mResumeUpgradeDialog;
    /** 本次前台期间是否已就未收尾升级提示过用户，避免同一前台周期内反复弹框。 */
    private boolean mResumeUpgradePrompted = false;
    /** 本次前台期间是否已向设备发起过未收尾升级探测，避免链路就绪回调反复触发查询。 */
    private boolean mResumeProbeSent = false;

    /** 静默已完成待升级的引导弹框（比对云端确认后展示，附加于小红点之上）。 */
    private AlertDialog mSilentReadyDialog;
    /** 本次前台期间是否已就「静默已完成待升级」提示过用户，避免同一前台周期内反复弹框。 */
    private boolean mSilentReadyPrompted = false;

    private final BroadcastReceiver touchpadFloatingStateReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            if (intent == null) {
                return;
            }
            if (!ACTION_TOUCHPAD_FLOATING_STATE_CHANGED.equals(intent.getAction())) {
                return;
            }
            boolean enabled = intent.getBooleanExtra(EXTRA_TOUCHPAD_FLOATING_ENABLED, false);
            updateTouchpadFloatingSwitch(enabled);
        }
    };

    private final BroadcastReceiver screenCastFloatingStateReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            if (intent == null) {
                return;
            }
            if (!Constants.ACTION_SCREEN_CAST_FLOATING_STATE_CHANGED.equals(intent.getAction())) {
                return;
            }
            boolean enabled = intent.getBooleanExtra(Constants.EXTRA_SCREEN_CAST_FLOATING_ENABLED, false);
            mScreenCastOn = enabled;
            updateScreenCastSwitch(enabled);
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_home);

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            getWindow().addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS);
            getWindow().clearFlags(WindowManager.LayoutParams.FLAG_TRANSLUCENT_STATUS);
            getWindow().setStatusBarColor(getColor(R.color.bg_main_gradient_start));
        }

        mWindowManager = (WindowManager) getSystemService(Context.WINDOW_SERVICE);

        mNotificationPushManager = NotificationPushManager.getInstance();

        mDeviceLabelTv = findViewById(R.id.tv_label_device);

        mAvatarIv = findViewById(R.id.iv_avatar);
        mAvatarIv.setOnClickListener(this);
        mAvatarIv.setOnTouchListener(this);

        mDeviceIv = findViewById(R.id.iv_device);
        mDeviceIv.setOnClickListener(this);
        mDeviceIv.setOnTouchListener(this);

        mSttPreviewTv = findViewById(R.id.tv_stt_preview);
        updateSttPreviewVisibility();

        mAssistantFab = findViewById(R.id.fab_assistant);
        mAssistantFab.setOnClickListener(this);
        mAssistantFab.setOnTouchListener(this);
        updateAssistantFabVisibility();

        mDeviceAddRl = findViewById(R.id.rl_container_add_device);
        mDeviceAddRl.setOnClickListener(this);
        mDeviceAddRl.setOnTouchListener(this);
        mDeviceConnectRl = findViewById(R.id.rl_container_connect_device);
        mDeviceConnectRl.setOnClickListener(this);
        mDeviceConnectRl.setOnTouchListener(this);
        mDeviceConnectActionTv = findViewById(R.id.tv_connect_device_action);

        mBatteryLevelRl = findViewById(R.id.rl_container_battery);
        mBatteryLevelRl.setOnClickListener(this);
        mBatteryLevelRl.setOnTouchListener(this);
        mBatteryLevelTv = findViewById(R.id.tv_battery_level);
        mBatteryLevelIv = findViewById(R.id.iv_battery_level);
        mBatteryChargeIv = findViewById(R.id.iv_battery_charge);

        mDeviceStatusRl = findViewById(R.id.rl_container_device_status);
        mDeviceSysStateIv = findViewById(R.id.iv_device_sys_state);

        mFuncTranslateRl = findViewById(R.id.rl_func_translate);
        mFuncTranslateRl.setOnClickListener(this);
        mFuncTranslateRl.setOnTouchListener(this);

        mFuncTranscribeRl = findViewById(R.id.rl_func_transcribe);
        mFuncTranscribeRl.setOnClickListener(this);
        mFuncTranscribeRl.setOnTouchListener(this);

        mFuncMapRl = findViewById(R.id.rl_func_nav);
        mFuncMapRl.setOnClickListener(this);
        mFuncMapRl.setOnTouchListener(this);

        mFuncPrompterRl = findViewById(R.id.rl_func_prompter);
        mFuncPrompterRl.setOnClickListener(this);
        mFuncPrompterRl.setOnTouchListener(this);

        mFuncMinutesRl = findViewById(R.id.rl_func_minutes);
        mFuncMinutesRl.setOnClickListener(this);
        mFuncMinutesRl.setOnTouchListener(this);

        mFuncNotificationRl = findViewById(R.id.rl_container_notification_push);
        mFuncNotificationRl.setOnClickListener(this);
        mFuncNotificationRl.setOnTouchListener(this);

        mNotificationSwitcher = findViewById(R.id.switch_notification);
        mNotificationSwitcher.setClickable(false);

        mFuncAiRl = findViewById(R.id.rl_func_ai);
        mFuncAiRl.setOnClickListener(this);
        mFuncAiRl.setOnTouchListener(this);

        mFuncGalleryRl = findViewById(R.id.rl_func_gallery);
        mFuncGalleryRl.setOnClickListener(this);
        mFuncGalleryRl.setOnTouchListener(this);
        mFuncTranslateRunningTv = findViewById(R.id.tv_func_translate_running);
        mFuncTranscribeRunningTv = findViewById(R.id.tv_func_transcribe_running);
        mFuncMapRunningTv = findViewById(R.id.tv_func_nav_running);
        mFuncPrompterRunningTv = findViewById(R.id.tv_func_prompter_running);
        mFuncMinutesRunningTv = findViewById(R.id.tv_func_minutes_running);
        mFuncAiRunningTv = findViewById(R.id.tv_func_ai_running);
        mFuncGalleryRunningTv = findViewById(R.id.tv_func_gallery_running);
        updateTestModeViews();

        mTouchPanelRl = findViewById(R.id.rl_container_touch_panel);
        mTouchPanelRl.setOnClickListener(this);
        mTouchPanelRl.setOnTouchListener(this);

        mTouchPanelSwitcher = findViewById(R.id.switch_touch_panel);
        mTouchPanelSwitcher.setClickable(false);

        mScreenCastRl = findViewById(R.id.rl_container_screen_cast);
        mScreenCastRl.setOnClickListener(this);
        mScreenCastRl.setOnTouchListener(this);

        mScreenCastSwitcher = findViewById(R.id.switch_screen_cast);
        mScreenCastSwitcher.setClickable(false);

        mDeviceSettingRl = findViewById(R.id.rl_container_device_settings);
        mDeviceSettingRl.setOnClickListener(this);
        mDeviceSettingRl.setOnTouchListener(this);

        mDeviceBoundContainerRl = findViewById(R.id.rl_container_device_bound);

        mBtStateContainerRl = findViewById(R.id.rl_container_bt_state);
        mBtStateContainerRl.setOnClickListener(this);
        mBtStateContainerRl.setOnTouchListener(this);
        mBtStateIv = findViewById(R.id.iv_bt_state);
        mBtStateTv = findViewById(R.id.tv_bt_state);
        mHowToConnectTv = findViewById(R.id.tv_how_to_connect);
        if (mHowToConnectTv != null) {
            mHowToConnectTv.setPaintFlags(mHowToConnectTv.getPaintFlags() | Paint.UNDERLINE_TEXT_FLAG);
            mHowToConnectTv.setOnClickListener(this);
            mHowToConnectTv.setOnTouchListener(this);
        }
        mBgPermissionTipTv = findViewById(R.id.tv_bg_permission_tip);
        if (mBgPermissionTipTv != null) {
            mBgPermissionTipTv.setPaintFlags(mBgPermissionTipTv.getPaintFlags() | Paint.UNDERLINE_TEXT_FLAG);
            mBgPermissionTipTv.setOnClickListener(this);
            mBgPermissionTipTv.setOnTouchListener(this);
        }

        IntentFilter intentFilter = new IntentFilter();
        intentFilter.addAction(ACTION_TOUCHPAD_FLOATING_STATE_CHANGED);
        BroadcastUtil.registerNotExported(this, touchpadFloatingStateReceiver, intentFilter);
        IntentFilter screenCastFilter = new IntentFilter();
        screenCastFilter.addAction(Constants.ACTION_SCREEN_CAST_FLOATING_STATE_CHANGED);
        BroadcastUtil.registerNotExported(this, screenCastFloatingStateReceiver, screenCastFilter);
        mReceiverRegistered = true;

        initScreenCastEntry();

        if (savedInstanceState == null) {
            showPermissionGuide();
        }
    }

    @Override
    public void onStart() {
        super.onStart();
        DeviceManager.getInstance().addDeviceStatusListener(statusListener);
        DeviceManager.getInstance().addDeviceServiceListener(serviceListener);
        DeviceManager.getInstance().addRemoteViewIdListener(remoteViewIdListener);
        OtaForGlassesStore.getInstance().addListener(otaResumeListener);
        FirmwareUpdateNoticeManager.addSilentReadyPromptListener(silentReadyPromptListener);

        checkDiscoverPermissionAndInit();
    }

    @Override
    public void onResume() {
        super.onResume();
        isForeground = true;

        FirmwareUpdateNoticeManager.checkForCurrentDeviceIfNeeded();
        updateTestModeViews();
        updateSettingsViews();
        updateDeviceViews();
        updateMinutesEntryVisibility();
        updateRunningFeatureTags();

        // 每次回到前台重新探测一次设备侧是否仍有未收尾的升级，避免上次链路未就绪时漏判。
        mResumeUpgradePrompted = false;
        mResumeProbeSent = false;
        mSilentReadyPrompted = false;
        maybeProbeResumeUpgrade();

        if (HOME_STT_PREVIEW_ENABLED) {
            SttSceneStore.getInstance().addListener(translateSceneListener);
        }
    }

    @Override
    protected void onPause() {
        if (HOME_STT_PREVIEW_ENABLED) {
            SttSceneStore.getInstance().removeListener(translateSceneListener);
        }

        dismissPermissionTip();
        if (mOverlayPermissionDialog != null && mOverlayPermissionDialog.isShowing()) {
            mOverlayPermissionDialog.dismiss();
        }
        super.onPause();
        isForeground = false;
    }

    @Override
    public void onStop() {
        super.onStop();
        DeviceManager.getInstance().removeDeviceStatusListener(statusListener);
        DeviceManager.getInstance().removeDeviceServiceListener(serviceListener);
        DeviceManager.getInstance().removeRemoteViewIdListener(remoteViewIdListener);
        OtaForGlassesStore.getInstance().removeListener(otaResumeListener);
        FirmwareUpdateNoticeManager.removeSilentReadyPromptListener(silentReadyPromptListener);
        if (mResumeUpgradeDialog != null && mResumeUpgradeDialog.isShowing()) {
            mResumeUpgradeDialog.dismiss();
        }
        if (mSilentReadyDialog != null && mSilentReadyDialog.isShowing()) {
            mSilentReadyDialog.dismiss();
        }
    }

    @Override
    protected void onDestroy() {
        if (mReceiverRegistered) {
            unregisterReceiver(touchpadFloatingStateReceiver);
            unregisterReceiver(screenCastFloatingStateReceiver);
            mReceiverRegistered = false;
        }
        super.onDestroy();
    }

    @Override
    public void onClick(View v) {
        switch (v.getId()) {
            case R.id.iv_avatar:
                toProfileAct();
                break;
            case R.id.iv_device:
                if (redirectToBindingIfUnbind()) {
                    return;
                }
                if (showSthIfNoConnected()) {
                    return;
                }
                if (ScreenCastGate.isEnabled() && !mScreenCastOn) {
                    toggleScreenCast();
                }
                break;
            case R.id.rl_container_add_device:
                if (requireLogin()) {
                    return;
                }
                showModelSelectDialog();
                break;
            case R.id.rl_container_connect_device:
                if (!DeviceManager.getInstance().isBound()) {
                    return;
                }
                if (!UserPromptHelper.ensureBluetoothEnabled(this, bluetoothAdapter, "home.manualConnect")) {
                    return;
                }
                int stage = DeviceManager.getInstance().getDeviceConnectionStage();
                if (DeviceManager.getInstance().isConnectionAttemptInProgress()
                        || stage == DeviceConnectionStage.CONNECTING
                        || stage == DeviceConnectionStage.CONNECTED
                        || stage == DeviceConnectionStage.HANDSHAKE_READY) {
                    return;
                }
                if (stage == DeviceConnectionStage.BIZ_READY) {
                    DeviceManager.getInstance().disconnectCurrentDevice();
                } else {
                    DeviceManager.getInstance().connectBoundDeviceManually();
                    updateSearchingConnectingViews();
                    updateManualConnectButton(DeviceConnectionStage.CONNECTING);
                }
                break;
            case R.id.rl_func_translate:
                if (requireLogin()) {
                    return;
                }
                if (redirectToBindingIfUnbind()) {
                    return;
                }
                if (showSthIfNoConnected()) {
                    return;
                }
                if (isSttPermissionGranted()) {
                    toTranslateAct();
                } else {
                    showPermissionTip(
                            getString(R.string.permission_dialog_stt_title),
                            getString(R.string.permission_dialog_stt_content)
                    );
                    requestPermissions(new String[]{
                            android.Manifest.permission.RECORD_AUDIO
                    }, PERMISSION_REQUEST_CODE_STT);
                }
                break;
            case R.id.rl_func_transcribe:
                if (requireLogin()) {
                    return;
                }
                if (redirectToBindingIfUnbind()) {
                    return;
                }
                if (showSthIfNoConnected()) {
                    return;
                }
                if (isSttPermissionGranted()) {
                    toTranscribeAct();
                } else {
                    showPermissionTip(
                            getString(R.string.permission_dialog_stt_title),
                            getString(R.string.permission_dialog_stt_content)
                    );
                    requestPermissions(new String[]{
                            android.Manifest.permission.RECORD_AUDIO
                    }, PERMISSION_REQUEST_CODE_TRANSCRIBE);
                }
                break;
            case R.id.rl_func_nav:
                if (requireLogin()) {
                    return;
                }
                if (redirectToBindingIfUnbind()) {
                    return;
                }
                if (showSthIfNoConnected()) {
                    return;
                }
                if (isMapPermissionGranted()) {
                    openMapScene();
                } else {
                    showPermissionTip(
                            getString(R.string.permission_dialog_map_title),
                            getString(R.string.permission_dialog_map_content)
                    );
                    requestPermissions(new String[]{
                            android.Manifest.permission.ACCESS_FINE_LOCATION,
                            android.Manifest.permission.ACCESS_BACKGROUND_LOCATION
                    }, PERMISSION_REQUEST_CODE_MAP);
                }
                break;
            case R.id.rl_func_prompter:
                if (requireLogin()) {
                    return;
                }
                if (redirectToBindingIfUnbind()) {
                    return;
                }
                if (showSthIfNoConnected()) {
                    return;
                }
                openPrompterScene();
                break;
            case R.id.rl_func_minutes:
                if (requireLogin()) {
                    return;
                }
                if (redirectToBindingIfUnbind()) {
                    return;
                }
                if (showSthIfNoConnected()) {
                    return;
                }
                if (isSttPermissionGranted()) {
                    toMinutesAct();
                } else {
                    showPermissionTip(
                            getString(R.string.permission_dialog_stt_title),
                            getString(R.string.permission_dialog_stt_content)
                    );
                    requestPermissions(new String[]{
                            Manifest.permission.RECORD_AUDIO
                    }, PERMISSION_REQUEST_CODE_MINUTES);
                }
                break;
            case R.id.rl_container_notification_push:
                if (requireLogin()) {
                    return;
                }
                toNotificationConfigAct();
                break;
            case R.id.rl_func_ai:
                if (requireLogin()) {
                    return;
                }
                if (redirectToBindingIfUnbind()) {
                    return;
                }
                if (showSthIfNoConnected()) {
                    return;
                }
                if (!UserPromptHelper.ensureNetworkAvailable(this, "home.openAssistantActivity")) {
                    return;
                }
                if (isSttPermissionGranted()) {
                    openAssistantScene();
                } else {
                    showPermissionTip(
                            getString(R.string.permission_dialog_stt_title),
                            getString(R.string.permission_dialog_stt_content)
                    );
                    requestPermissions(new String[]{
                            Manifest.permission.RECORD_AUDIO
                    }, PERMISSION_REQUEST_CODE_AI_SCENE);
                }
                break;
            case R.id.fab_assistant:
                if (requireLogin()) {
                    return;
                }
                if (redirectToBindingIfUnbind()) {
                    return;
                }
                if (showSthIfNoConnected()) {
                    return;
                }
                if (!UserPromptHelper.ensureNetworkAvailable(this, "home.openFloatingAssistant")) {
                    return;
                }
                if (isSttPermissionGranted()) {
                    AssistantController.getInstance().onAssistantOpen();
                } else {
                    showPermissionTip(
                            getString(R.string.permission_dialog_stt_title),
                            getString(R.string.permission_dialog_stt_content)
                    );
                    requestPermissions(new String[]{
                            Manifest.permission.RECORD_AUDIO
                    }, PERMISSION_REQUEST_CODE_ASSISTANT_DIALOG);
                }
                break;
            case R.id.rl_func_gallery:
                if (requireLogin()) {
                    return;
                }
                if (redirectToBindingIfUnbind()) {
                    return;
                }
                if (showSthIfNoConnected()) {
                    return;
                }
                openGalleryScene();
                break;
            case R.id.rl_container_touch_panel:
                if (requireLogin()) {
                    return;
                }
                if (redirectToBindingIfUnbind()) {
                    return;
                }
                if (showSthIfNoConnected()) {
                    return;
                }
                toggleTouchpadFloating();
                break;
            case R.id.rl_container_screen_cast:
                if (requireLogin()) {
                    return;
                }
                if (redirectToBindingIfUnbind()) {
                    return;
                }
                if (showSthIfNoConnected()) {
                    return;
                }
                toggleScreenCast();
                break;
            case R.id.rl_container_device_settings:
                if (requireLogin()) {
                    return;
                }
                if (redirectToBindingIfUnbind()) {
                    return;
                }
                if (showSthIfNoConnected()) {
                    return;
                }
                toDeviceSettingAct();
                break;
            case R.id.tv_bg_permission_tip:
                Intent bgPermissionIntent = new Intent(this, BackgroundPermissionActivity.class);
                startActivity(bgPermissionIntent);
                break;
            case R.id.tv_how_to_connect:
                AlertDialog howToConnectDialog = new AlertDialog.Builder(this)
                        .setTitle(R.string.dialog_title_how_to_connect_glasses)
                        .setMessage(R.string.dialog_message_how_to_connect_glasses)
                        .setPositiveButton(R.string.btn_sure, new DialogInterface.OnClickListener() {
                            @Override
                            public void onClick(DialogInterface dialog, int which) {
                                dialog.dismiss();
                            }
                        })
                        .create();
                howToConnectDialog.show();
                UserPromptHelper.applyDefaultDialogWidth(this, howToConnectDialog);
                break;
            default:
        }
    }

    @Override
    public boolean onTouch(View view, MotionEvent event) {
        switch (event.getAction()) {
            case MotionEvent.ACTION_DOWN:
                view.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
                break;
            case MotionEvent.ACTION_UP:
                //view.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY_RELEASE);
                break;
        }
        return false;
    }

    @Override
    public boolean onKeyDown(int keyCode, KeyEvent event) {
        if (keyCode == KeyEvent.KEYCODE_BACK) {
            moveTaskToBack(true);
            return true;
        }
        return super.onKeyDown(keyCode, event);
    }

    private boolean requireLogin() {
        return false;

        // TODO
        /*
        if (UserManager.getInstance().isLoggedIn()) {
            return false;
        }
        Intent intent = new Intent(this, PhoneNumberLoginActivity.class);
        startActivity(intent);
        return true;
        */
    }

    private boolean redirectToBindingIfUnbind() {
        if (DeviceManager.getInstance().isBound()) {
            return false;
        } else {
            showModelSelectDialog();
            return true;
        }
    }

    private boolean showSthIfNoConnected() {
        if (DeviceManager.getInstance().isDeviceConnected()) {
            return false;
        } else {
            ToastUtil.toast(this, R.string.tips_no_device_connected);
            return true;
        }
    }

    private void showPermissionGuide() {
        if (PermissionGuideFragment.areAllRequiredPermissionsGranted(this)) {
            return;
        }
        if (mPermissionGuideFragment != null && mPermissionGuideFragment.isAdded()) {
            return;
        }
        mPermissionGuideFragment = PermissionGuideFragment.newInstance("", "");
        mPermissionGuideFragment.show(getSupportFragmentManager(), "PermissionGuideFragment");
    }

    private void showPermissionTip(String title, String content) {
        if (null == mPermissionTipView) {
            mPermissionTipView = LayoutInflater.from(this).inflate(R.layout.view_top_tip, null);
        }

        TextView titleTv = mPermissionTipView.findViewById(R.id.tv_title);
        titleTv.setText(title);
        TextView contentTv = mPermissionTipView.findViewById(R.id.tv_content);
        contentTv.setText(content);

        if (null != mWindowManager && mPermissionTipView.getParent() == null) {
            WindowManager.LayoutParams layoutParams = new WindowManager.LayoutParams();
            layoutParams.flags = WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL |    //不拦截页面点击事件
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE |
                    WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE;
            layoutParams.format = PixelFormat.TRANSLUCENT;
            layoutParams.gravity = Gravity.TOP;
            try {
                mWindowManager.addView(mPermissionTipView, layoutParams);
            } catch (Exception e) {
                e.printStackTrace();
            }
        }
    }

    private void dismissPermissionTip() {
        if (null != mPermissionTipView && null != mWindowManager) {
            if (mPermissionTipView.getParent() == null) {
                return;
            }
            try {
                mWindowManager.removeViewImmediate(mPermissionTipView);
            } catch (Exception e) {
                e.printStackTrace();
            }
        }
    }

    /* Permission Check START */
    private void checkDiscoverPermissionAndInit() {
        if (DeviceManager.getInstance().isBound()) {
            if (isDiscoverPermissionGranted()) {
                DeviceManager.getInstance().initDevice();
            } else {
                requestDiscoverPermissions();
            }
        } else {
            // Do nothing, no device bound to Connect
        }
    }

    private boolean isDiscoverPermissionGranted() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            return ActivityCompat.checkSelfPermission(this, Manifest.permission.BLUETOOTH_SCAN) == PackageManager.PERMISSION_GRANTED &&
                    ActivityCompat.checkSelfPermission(this, Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED;
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            return ActivityCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED;
        } else {
            return true;
        }
    }

    private boolean isSttPermissionGranted() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            return ActivityCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED;
        } else {
            return true;
        }
    }

    private boolean isMapPermissionGranted() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            return ActivityCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
                    && ActivityCompat.checkSelfPermission(this, Manifest.permission.ACCESS_BACKGROUND_LOCATION) == PackageManager.PERMISSION_GRANTED;
        } else {
            return true;
        }
    }

    private static final int PERMISSION_REQUEST_CODE_DISCOVER = 1;
    private static final int PERMISSION_REQUEST_CODE_STT = 2;
    private static final int PERMISSION_REQUEST_CODE_TRANSCRIBE = 10;
    private static final int PERMISSION_REQUEST_CODE_ASSISTANT_DIALOG = 3;
    private static final int PERMISSION_REQUEST_CODE_AI_SCENE = 8;
    private static final int PERMISSION_REQUEST_CODE_MAP = 4;
    private static final int PERMISSION_REQUEST_CODE_MINUTES = 9;

    private void requestDiscoverPermissions() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            ActivityCompat.requestPermissions(this,
                    new String[]{
                            android.Manifest.permission.BLUETOOTH_SCAN,
                            android.Manifest.permission.BLUETOOTH_CONNECT
                    }, PERMISSION_REQUEST_CODE_DISCOVER);
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            ActivityCompat.requestPermissions(this,
                    new String[]{
                            android.Manifest.permission.ACCESS_FINE_LOCATION
                    }, PERMISSION_REQUEST_CODE_DISCOVER);
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, @NonNull String[] permissions, @NonNull int[] grantResults) {
        boolean granted = true;
        for (int result : grantResults) {
            if (result != PackageManager.PERMISSION_GRANTED) {
                granted = false;
            }
        }
        switch (requestCode) {
            case PERMISSION_REQUEST_CODE_DISCOVER:
                if (granted) {
                    DeviceManager.getInstance().initDevice();
                } else {
                    showGrantPermissionDialog(requestCode);
                }
                break;
            case PERMISSION_REQUEST_CODE_STT:
                if (granted) {
                    if (requireLogin()) {
                        return;
                    }
                    toTranslateAct();
                } else {
                    showGrantPermissionDialog(requestCode);
                }
                break;
            case PERMISSION_REQUEST_CODE_TRANSCRIBE:
                if (granted) {
                    if (requireLogin()) {
                        return;
                    }
                    toTranscribeAct();
                } else {
                    showGrantPermissionDialog(requestCode);
                }
                break;
            case PERMISSION_REQUEST_CODE_ASSISTANT_DIALOG:
                if (granted) {
                    if (requireLogin()) {
                        return;
                    }
                    AssistantController.getInstance().onAssistantOpen();
                } else {
                    showGrantPermissionDialog(requestCode);
                }
                break;
            case PERMISSION_REQUEST_CODE_AI_SCENE:
                if (granted) {
                    if (requireLogin()) {
                        return;
                    }
                    openAssistantScene();
                } else {
                    showGrantPermissionDialog(requestCode);
                }
                break;
            case PERMISSION_REQUEST_CODE_MAP:
                if (granted) {
                    if (requireLogin()) {
                        return;
                    }
                    openMapScene();
                } else {
                    showGrantPermissionDialog(requestCode);
                }
                break;
            case PERMISSION_REQUEST_CODE_MINUTES:
                if (granted) {
                    if (requireLogin()) {
                        return;
                    }
                    toMinutesAct();
                } else {
                    showGrantPermissionDialog(requestCode);
                }
                break;
            default:

        }

        dismissPermissionTip();
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
    }

    private void showGrantPermissionDialog(int permissionCode) {
        int titleResId;
        int contentResId;
        switch (permissionCode) {
            case PERMISSION_REQUEST_CODE_STT:
            case PERMISSION_REQUEST_CODE_TRANSCRIBE:
            case PERMISSION_REQUEST_CODE_ASSISTANT_DIALOG:
            case PERMISSION_REQUEST_CODE_AI_SCENE:
            case PERMISSION_REQUEST_CODE_MINUTES:
                titleResId = R.string.permission_dialog_stt_title;
                contentResId = R.string.permission_dialog_stt_content;
                break;
            case PERMISSION_REQUEST_CODE_MAP:
                titleResId = R.string.permission_dialog_map_title;
                contentResId = R.string.permission_dialog_map_content;
                break;
            default:
                titleResId = R.string.permission_dialog_discover_title;
                contentResId = R.string.permission_dialog_discover_content;
        }

        AlertDialog.Builder builder = new AlertDialog.Builder(this);
        builder.setTitle(titleResId);
        builder.setMessage(contentResId);
        builder.setNegativeButton(R.string.btn_cancel, new DialogInterface.OnClickListener() {
            @Override
            public void onClick(DialogInterface dialog, int which) {

            }
        });

        builder.setPositiveButton(R.string.btn_sure, new DialogInterface.OnClickListener() {
            @Override
            public void onClick(DialogInterface dialog, int which) {
                toPermissionGrantAct();
            }
        });

        Dialog mAlertDialog = builder.create();
        mAlertDialog.show();
        if (mAlertDialog.getWindow() != null) {
            WindowManager.LayoutParams lp = mAlertDialog.getWindow().getAttributes();
            lp.width = getWindowManager().getDefaultDisplay().getWidth() / 10 * 9;
            lp.gravity = Gravity.CENTER;
            mAlertDialog.getWindow().setAttributes(lp);
        }
    }

    private void toPermissionGrantAct() {
        Intent intent = new Intent();
        intent.setAction(Settings.ACTION_APPLICATION_DETAILS_SETTINGS);
        Uri uri = Uri.fromParts("package", getPackageName(), null);
        intent.setData(uri);
        startActivity(intent);
    }
    /* Permission Check END */

    private void updateSettingsViews() {
        if (mNotificationPushManager.isPushEnable()) {
            mNotificationSwitcher.setChecked(true);
        } else {
            mNotificationSwitcher.setChecked(false);
        }

        updateTouchpadFloatingSwitch(isTouchpadFloatingEnabled());
    }

    private void updateSttPreviewVisibility() {
        if (mSttPreviewTv == null) {
            return;
        }
        mSttPreviewTv.setVisibility(HOME_STT_PREVIEW_ENABLED ? View.VISIBLE : View.GONE);
        if (!HOME_STT_PREVIEW_ENABLED) {
            mSttPreviewTv.setText("");
        }
    }

    private void updateSttPreviewText(String previewText) {
        if (!HOME_STT_PREVIEW_ENABLED || mSttPreviewTv == null) {
            return;
        }
        mSttPreviewTv.setText(previewText == null ? "" : previewText);
    }

    private void updateTestModeViews() {
        if (mFuncGalleryRl != null) {
            mFuncGalleryRl.setVisibility(TestModeGate.isEnabled() ? View.VISIBLE : View.GONE);
        }
        updateRunningFeatureTags();
    }

    private void updateMinutesEntryVisibility() {
        if (mFuncMinutesRl == null) {
            return;
        }
        if (!DeviceManager.getInstance().isBound()) {
            mFuncMinutesRl.setVisibility(View.GONE);
            return;
        }
        int model = DeviceManager.getInstance().getBoundDeviceModel();
        mFuncMinutesRl.setVisibility(model == Constants.DEVICE_MODEL_H6 ? View.VISIBLE : View.GONE);
        updateRunningFeatureTags();
    }

    private void updateRunningFeatureTags() {
        updateRunningFeatureTags(RemoteViewCoordinator.getActiveRemoteViewId());
    }

    private void updateRunningFeatureTags(int activeViewId) {
        hideRunningFeatureTags();
        switch (activeViewId) {
            case VNConstant.View.TRANSLATE:
                setRunningFeatureTagVisible(mFuncTranslateRl, mFuncTranslateRunningTv, true);
                break;
            case VNConstant.View.TRANSCRIBE:
                setRunningFeatureTagVisible(mFuncTranscribeRl, mFuncTranscribeRunningTv, true);
                break;
            case VNConstant.View.MAP:
                setRunningFeatureTagVisible(mFuncMapRl, mFuncMapRunningTv, true);
                break;
            case VNConstant.View.PROMPTER:
                setRunningFeatureTagVisible(mFuncPrompterRl, mFuncPrompterRunningTv, true);
                break;
            case VNConstant.View.AI:
                setRunningFeatureTagVisible(mFuncAiRl, mFuncAiRunningTv, true);
                break;
            case VNConstant.View.GALLERY:
                setRunningFeatureTagVisible(mFuncGalleryRl, mFuncGalleryRunningTv, true);
                break;
            case MinutesConstants.REMOTE_VIEW_ID:
                setRunningFeatureTagVisible(mFuncMinutesRl, mFuncMinutesRunningTv, true);
                break;
            default:
                break;
        }
    }

    private void hideRunningFeatureTags() {
        setRunningFeatureTagVisible(mFuncTranslateRl, mFuncTranslateRunningTv, false);
        setRunningFeatureTagVisible(mFuncTranscribeRl, mFuncTranscribeRunningTv, false);
        setRunningFeatureTagVisible(mFuncMapRl, mFuncMapRunningTv, false);
        setRunningFeatureTagVisible(mFuncPrompterRl, mFuncPrompterRunningTv, false);
        setRunningFeatureTagVisible(mFuncMinutesRl, mFuncMinutesRunningTv, false);
        setRunningFeatureTagVisible(mFuncAiRl, mFuncAiRunningTv, false);
        setRunningFeatureTagVisible(mFuncGalleryRl, mFuncGalleryRunningTv, false);
    }

    private void setRunningFeatureTagVisible(View entryView, TextView tagView, boolean visible) {
        if (tagView == null) {
            return;
        }
        boolean shouldShow = visible
                && entryView != null
                && entryView.getVisibility() == View.VISIBLE;
        tagView.setVisibility(shouldShow ? View.VISIBLE : View.GONE);
    }

    private String viewVisibilityOf(View view) {
        if (view == null) {
            return "null";
        }
        int visibility = view.getVisibility();
        if (visibility == View.VISIBLE) {
            return "visible";
        }
        if (visibility == View.INVISIBLE) {
            return "invisible";
        }
        return "gone";
    }

    private boolean isTouchpadFloatingEnabled() {
        return MmkvUtil.decodeInt(MMKV_TOUCHPAD_FLOATING_KEY) == TOUCHPAD_FLOATING_ENABLED;
    }

    private void updateTouchpadFloatingSwitch(boolean enabled) {
        if (mTouchPanelSwitcher != null) {
            mTouchPanelSwitcher.setChecked(enabled);
        }
    }

    private void toggleTouchpadFloating() {
        boolean targetEnabled = !isTouchpadFloatingEnabled();
        if (targetEnabled) {
            if (!canDrawOverlays()) {
                updateTouchpadFloatingSwitch(false);
                showOverlayPermissionConfirmDialog();
                return;
            }
            MmkvUtil.encode(MMKV_TOUCHPAD_FLOATING_KEY, TOUCHPAD_FLOATING_ENABLED);
            updateTouchpadFloatingSwitch(true);
            requestTouchpadFloatingShow();
        } else {
            MmkvUtil.encode(MMKV_TOUCHPAD_FLOATING_KEY, TOUCHPAD_FLOATING_DISABLED);
            updateTouchpadFloatingSwitch(false);
            requestTouchpadFloatingHide();
        }
    }

    private void initScreenCastEntry() {
        if (!isScreenCastModelWhitelisted()) {
            mScreenCastRl.setVisibility(View.GONE);
            return;
        }
        mScreenCastRl.setVisibility(View.VISIBLE);
        updateScreenCastSwitch(false);
    }

    private boolean isScreenCastModelWhitelisted() {
        if (DeviceManager.getInstance().getBoundDeviceModel() != Constants.DEVICE_MODEL_H6) {
            return false;
        }
        com.jueyuantech.venussdk.bean.VNDeviceInfo info = DeviceManager.getInstance().getDeviceInfo();
        if (info == null) {
            return false;
        }

        return "JYTek".equals(info.getManufacturer()) && "H6".equals(info.getModel())
                && ("jytek".equals(info.getEdition()) || "jyopen".equals(info.getEdition()));
    }

    private void updateScreenCastSwitch(boolean enabled) {
        if (mScreenCastSwitcher != null) {
            mScreenCastSwitcher.setChecked(enabled);
        }
    }

    private void toggleScreenCast() {
        boolean targetEnabled = !mScreenCastOn;
        if (targetEnabled) {
            if (!canDrawOverlays()) {
                updateScreenCastSwitch(false);
                showOverlayPermissionConfirmDialog();
                return;
            }
            mScreenCastOn = true;
            updateScreenCastSwitch(true);
            requestScreenCastFloatingShow();
        } else {
            mScreenCastOn = false;
            updateScreenCastSwitch(false);
            requestScreenCastFloatingHide();
        }
    }

    private void requestScreenCastFloatingHide() {
        Intent intent = new Intent(this, HomeService.class);
        intent.setAction(HomeService.ACTION_SCREEN_CAST_FLOATING_HIDE);
        startService(intent);
    }

    private void showOverlayPermissionConfirmDialog() {
        if (mOverlayPermissionDialog != null && mOverlayPermissionDialog.isShowing()) {
            return;
        }

        LayoutInflater inflater = LayoutInflater.from(this);
        View dialogView = inflater.inflate(R.layout.dialog_agreement, null);
        TextView titleTv = dialogView.findViewById(R.id.tv_title);
        titleTv.setText(R.string.permission_dialog_overlay_title);
        titleTv.setTextColor(androidx.core.content.ContextCompat.getColor(this, R.color.title_color_dark));
        TextView contentTv = dialogView.findViewById(R.id.tv_content);
        contentTv.setText(R.string.permission_dialog_overlay_content);
        contentTv.setTextColor(androidx.core.content.ContextCompat.getColor(this, R.color.title_color_dark));
        Button positiveBtn = dialogView.findViewById(R.id.btn_positive);
        positiveBtn.setText(R.string.btn_sure);
        positiveBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (mOverlayPermissionDialog != null) {
                    mOverlayPermissionDialog.dismiss();
                }
                requestOverlayPermission();
            }
        });
        Button negativeBtn = dialogView.findViewById(R.id.btn_negative);
        negativeBtn.setText(R.string.btn_cancel);
        negativeBtn.setTextColor(androidx.core.content.ContextCompat.getColor(this, R.color.blue_button_bg));
        negativeBtn.setBackgroundResource(R.drawable.bg_secondary_action);
        negativeBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (mOverlayPermissionDialog != null) {
                    mOverlayPermissionDialog.dismiss();
                }
            }
        });

        AlertDialog.Builder builder = new AlertDialog.Builder(this);
        builder.setView(dialogView);
        mOverlayPermissionDialog = builder.create();
        mOverlayPermissionDialog.setCancelable(true);
        mOverlayPermissionDialog.setCanceledOnTouchOutside(true);
        mOverlayPermissionDialog.show();

        Window window = mOverlayPermissionDialog.getWindow();
        if (window != null) {
            WindowManager.LayoutParams lp = window.getAttributes();
            lp.width = getWindowManager().getDefaultDisplay().getWidth() / 10 * 10;
            lp.gravity = Gravity.BOTTOM;
            window.setAttributes(lp);
            window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            window.setDimAmount(0.1f);
        }
    }

    private boolean canDrawOverlays() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            return Settings.canDrawOverlays(this);
        }
        return true;
    }

    private void requestOverlayPermission() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) {
            return;
        }
        Intent intent = new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + getPackageName()));
        try {
            startActivity(intent);
        } catch (Exception e) {
            toPermissionGrantAct();
        }
    }

    private void requestTouchpadFloatingShow() {
        Intent intent = new Intent(this, HomeService.class);
        intent.setAction(HomeService.ACTION_TOUCHPAD_FLOATING_SHOW);
        startService(intent);
    }

    private void requestTouchpadFloatingHide() {
        Intent intent = new Intent(this, HomeService.class);
        intent.setAction(HomeService.ACTION_TOUCHPAD_FLOATING_HIDE);
        startService(intent);
    }

    private void requestScreenCastFloatingShow() {
        if (!canDrawOverlays()) {
            showOverlayPermissionConfirmDialog();
            return;
        }
        Intent intent = new Intent(this, HomeService.class);
        intent.setAction(HomeService.ACTION_SCREEN_CAST_FLOATING_SHOW);
        startService(intent);
    }

    private int getMirrorSource() {
        Object value = MmkvUtil.decode(
                Constants.MMKV_MIRROR_SOURCE_KEY,
                Constants.MIRROR_SOURCE_DEFAULT
        );
        if (value instanceof Integer) {
            return (Integer) value;
        }
        return Constants.MIRROR_SOURCE_DEFAULT;
    }

    private void updateDeviceViews() {
        if (DeviceManager.getInstance().isBound()) {
            mDeviceBoundContainerRl.setVisibility(View.VISIBLE);
            int model = DeviceManager.getInstance().getBoundDeviceModel();
            boolean manualMode = !DeviceManager.getInstance().isUserAutoConnectEnabled();
            boolean bluetoothEnabled = bluetoothAdapter != null && bluetoothAdapter.isEnabled();
            if (Constants.DEVICE_MODEL_H6 == model) {
                mDeviceIv.setImageResource(R.mipmap.ic_device_model_h6);
            } else {
                mDeviceIv.setImageResource(R.mipmap.ic_device_model_h3);
            }
            mDeviceAddRl.setVisibility(View.GONE);
            mDeviceConnectRl.setVisibility((manualMode || !bluetoothEnabled) ? View.VISIBLE : View.GONE);
            updateAssistantFabVisibility();
            updateMinutesEntryVisibility();

            int stage = DeviceManager.getInstance().getDeviceConnectionStage();
            updateManualConnectButton(stage);
            if (!bluetoothEnabled) {
                mBtStateTv.setText(R.string.bt_state_disconnected);
                mBtStateTv.setTextColor(getResources().getColor(R.color.gray_700));
                mBtStateIv.setImageResource(R.drawable.ic_device_state_disconnected);
                if (mHowToConnectTv != null) {
                    mHowToConnectTv.setVisibility(View.GONE);
                }

                hideBgPermissionTip();
                mBatteryLevelRl.setVisibility(View.GONE);
                mDeviceStatusRl.setVisibility(View.GONE);
                disableTouchpadFloatingIfEnabled();
            } else if (stage == DeviceConnectionStage.BIZ_READY) {
                mBtStateTv.setText(R.string.bt_state_connected);
                mBtStateTv.setTextColor(getResources().getColor(R.color.venus_green));
                mBtStateIv.setImageResource(R.drawable.ic_device_state_connected);
                if (mHowToConnectTv != null) {
                    mHowToConnectTv.setVisibility(View.GONE);
                }

                updateBgPermissionTip();
                mBatteryLevelRl.setVisibility(View.VISIBLE);
                mDeviceStatusRl.setVisibility(View.VISIBLE);
            } else if (DeviceManager.getInstance().isConnectionAttemptInProgress()) {
                mBtStateTv.setText(R.string.bt_state_search_connecting);
                mBtStateTv.setTextColor(getResources().getColor(R.color.venus_green));
                mBtStateIv.setImageResource(R.drawable.ic_device_state_connectting);
                if (mHowToConnectTv != null) {
                    mHowToConnectTv.setVisibility(View.VISIBLE);
                }

                hideBgPermissionTip();
                mBatteryLevelRl.setVisibility(View.GONE);
                mDeviceStatusRl.setVisibility(View.GONE);
                disableTouchpadFloatingIfEnabled();
            } else if (stage == DeviceConnectionStage.CONNECTING
                    || stage == DeviceConnectionStage.CONNECTED
                    || stage == DeviceConnectionStage.HANDSHAKE_READY) {
                if (stage == DeviceConnectionStage.HANDSHAKE_READY) {
                    mBtStateTv.setText(R.string.bt_state_connecting_sync);
                } else if (stage == DeviceConnectionStage.CONNECTED) {
                    mBtStateTv.setText(R.string.bt_state_connecting_init);
                } else {
                    mBtStateTv.setText(R.string.bt_state_connecting);
                }
                mBtStateTv.setTextColor(getResources().getColor(R.color.venus_green));
                mBtStateIv.setImageResource(R.drawable.ic_device_state_connectting);
                if (mHowToConnectTv != null) {
                    mHowToConnectTv.setVisibility(View.GONE);
                }

                hideBgPermissionTip();
                mBatteryLevelRl.setVisibility(View.GONE);
                mDeviceStatusRl.setVisibility(View.GONE);
                disableTouchpadFloatingIfEnabled();
            } else {
                mBtStateTv.setText(R.string.bt_state_disconnected);
                mBtStateTv.setTextColor(getResources().getColor(R.color.gray_700));
                mBtStateIv.setImageResource(R.drawable.ic_device_state_disconnected);
                if (mHowToConnectTv != null) {
                    mHowToConnectTv.setVisibility(View.GONE);
                }

                hideBgPermissionTip();
                mBatteryLevelRl.setVisibility(View.GONE);
                mDeviceStatusRl.setVisibility(View.GONE);
                disableTouchpadFloatingIfEnabled();
            }
        } else {
            mDeviceBoundContainerRl.setVisibility(View.GONE);
            mDeviceIv.setImageResource(R.mipmap.ic_device_model_h6_offline);
            mDeviceAddRl.setVisibility(View.VISIBLE);
            mDeviceConnectRl.setVisibility(View.GONE);
            updateAssistantFabVisibility();
            updateMinutesEntryVisibility();
            hideBgPermissionTip();
            disableTouchpadFloatingIfEnabled();
        }
        initScreenCastEntry();
    }

    private void updateManualConnectButton(int stage) {
        if (mDeviceConnectRl == null || mDeviceConnectActionTv == null) {
            return;
        }
        boolean bluetoothEnabled = bluetoothAdapter != null && bluetoothAdapter.isEnabled();
        if (!DeviceManager.getInstance().isBound()) {
            mDeviceConnectRl.setVisibility(View.GONE);
            return;
        }
        if (!bluetoothEnabled) {
            mDeviceConnectRl.setVisibility(View.VISIBLE);
            mDeviceConnectActionTv.setText(R.string.go_connect);
            mDeviceConnectRl.setEnabled(true);
            mDeviceConnectRl.setAlpha(1f);
            return;
        }
        if (DeviceManager.getInstance().isUserAutoConnectEnabled()) {
            mDeviceConnectRl.setVisibility(View.GONE);
            return;
        }
        mDeviceConnectRl.setVisibility(View.VISIBLE);
        if (stage == DeviceConnectionStage.BIZ_READY) {
            mDeviceConnectActionTv.setText(R.string.disconnect_device);
            mDeviceConnectRl.setEnabled(true);
            mDeviceConnectRl.setAlpha(1f);
            return;
        }
        if (DeviceManager.getInstance().isConnectionAttemptInProgress()
                || stage == DeviceConnectionStage.CONNECTING
                || stage == DeviceConnectionStage.CONNECTED
                || stage == DeviceConnectionStage.HANDSHAKE_READY) {
            mDeviceConnectActionTv.setText(R.string.bt_state_search_connecting);
            mDeviceConnectRl.setEnabled(false);
            mDeviceConnectRl.setAlpha(0.6f);
            return;
        }
        mDeviceConnectActionTv.setText(R.string.connect_device);
        mDeviceConnectRl.setEnabled(true);
        mDeviceConnectRl.setAlpha(1f);
    }

    private void updateAssistantFabVisibility() {
        if (mAssistantFab == null) {
            return;
        }
        if (!DeviceManager.getInstance().isBound()) {
            mAssistantFab.setVisibility(View.GONE);
            return;
        }
        int model = DeviceManager.getInstance().getBoundDeviceModel();
        mAssistantFab.setVisibility(model == Constants.DEVICE_MODEL_H6 ? View.VISIBLE : View.GONE);
    }

    private void updateBgPermissionTip() {
        if (mBgPermissionTipTv == null) {
            return;
        }
        boolean notificationEnabled = PermissionUtil.isNotificationEnabled(this);
        boolean batteryUnrestricted = PermissionUtil.isBatteryUnrestricted(this);

        if (notificationEnabled && batteryUnrestricted) {
            mBgPermissionTipTv.setVisibility(View.GONE);
            return;
        }

        mBgPermissionTipTv.setText(R.string.home_bg_permission_tip);
        mBgPermissionTipTv.setVisibility(View.VISIBLE);
    }

    private void hideBgPermissionTip() {
        if (mBgPermissionTipTv != null) {
            mBgPermissionTipTv.setVisibility(View.GONE);
        }
    }

    private void disableTouchpadFloatingIfEnabled() {
        if (!isTouchpadFloatingEnabled()) {
            return;
        }
        MmkvUtil.encode(MMKV_TOUCHPAD_FLOATING_KEY, TOUCHPAD_FLOATING_DISABLED);
        updateTouchpadFloatingSwitch(false);
        requestTouchpadFloatingHide();
    }

    private void updateBatteryLevel(int batteryLevel) {
        LogUtil.i("batteryLevel=" + batteryLevel);
        if (batteryLevel < 0) {
            mBatteryLevelRl.setVisibility(View.GONE);
        } else {
            mBatteryLevelTv.setText(batteryLevel + "%");
            if (batteryLevel >= 0 && batteryLevel <= 10) {
                mBatteryLevelIv.setImageResource(R.drawable.ic_battery_level_0);
            } else if (batteryLevel > 10 && batteryLevel <= 20) {
                mBatteryLevelIv.setImageResource(R.drawable.ic_battery_level_1);
            } else if (batteryLevel > 20 && batteryLevel <= 55) {
                mBatteryLevelIv.setImageResource(R.drawable.ic_battery_level_2);
            } else if (batteryLevel > 55 && batteryLevel <= 90) {
                mBatteryLevelIv.setImageResource(R.drawable.ic_battery_level_3);
            } else if (batteryLevel > 90 && batteryLevel <= 100) {
                mBatteryLevelIv.setImageResource(R.drawable.ic_battery_level_4);
            }

            mBatteryLevelRl.setVisibility(View.VISIBLE);
        }
    }

    private void updateSearchingConnectingViews() {
        mBtStateTv.setText(R.string.bt_state_search_connecting);
        mBtStateTv.setTextColor(getResources().getColor(R.color.venus_green));
        mBtStateIv.setImageResource(R.drawable.ic_device_state_connectting);
        if (mHowToConnectTv != null) {
            mHowToConnectTv.setVisibility(View.VISIBLE);
        }
    }

    private void toProfileAct() {
        Intent profileIntent = new Intent();
        profileIntent.setClass(this, ProfileActivity.class);
        startActivity(profileIntent);
    }

    private void toScanAct(int model) {
        Intent scanIntent = new Intent();
        scanIntent.setClass(this, Scan2Activity.class);
        scanIntent.putExtra("model", model);
        startActivity(scanIntent);
    }

    private void toTranslateAct() {
        Intent translateIntent = new Intent(this, TranslateActivity.class);
        translateIntent.putExtra("func", STT_FUNC_TRANSLATE);
        startActivity(translateIntent);
    }

    private void toTranscribeAct() {
        Intent transcribeIntent = new Intent(this, TranscribeActivity.class);
        startActivity(transcribeIntent);
    }

    private void toTouchPanelAct() {
        Intent touchPanelIntent = new Intent(this, GestureActivity.class);
        startActivity(touchPanelIntent);
    }

    private void toDeviceSettingAct() {
        Intent deviceConfigIntent = new Intent(this, DeviceConfigActivity.class);
        startActivity(deviceConfigIntent);
    }

    private void toMapAct() {
        // 这一步操作就设置高德地图中的隐私合规，不然可能会出现地图无法正确加载的问题
        MapsInitializer.updatePrivacyShow(this, true, true);
        MapsInitializer.updatePrivacyAgree(this, true);

        AmapNaviPage.getInstance().showRouteActivity(
                getApplicationContext(),
                new AmapNaviParams(null, null, null, AmapNaviType.DRIVER, AmapPageType.ROUTE),
                NaviActivity.iNaviInfoCallback,
                NaviActivity.class);
    }

    private void toGalleryAct() {
        Intent galleryIntent = new Intent(this, GalleryActivity.class);
        startActivity(galleryIntent);
    }

    private void toPrompterLegacyAct() {
        Intent prompterLegacyIntent = new Intent(this, PrompterLegacyActivity.class);
        startActivity(prompterLegacyIntent);
    }

    private void toPrompterAct() {
        Class<?> cls = PrompterActivity.class;
        if (DeviceManager.getInstance().getBoundDeviceModel() == Constants.DEVICE_MODEL_H6) {
            cls = PrompterProActivity.class;
        }
        Intent prompterIntent = new Intent(this, cls);
        startActivity(prompterIntent);
    }

    private void toMinutesAct() {
        Intent minutesIntent = new Intent(this, MinutesActivity.class);
        startActivity(minutesIntent);
    }

    private void toNotificationConfigAct() {
        Intent notificationConfigIntent = new Intent(this, NotificationPushConfigActivity.class);
        startActivity(notificationConfigIntent);
    }

    private void toAssistantAct() {
        Intent assistantIntent = new Intent(this, AssistantActivity.class);
        startActivity(assistantIntent);
    }

    private void openMapScene() {
        openSceneWithRemoteGuard(VNConstant.View.MAP, R.string.func_nav, this::toMapAct);
    }

    private void openGalleryScene() {
        openSceneWithRemoteGuard(VNConstant.View.GALLERY, R.string.title_gallery, this::toGalleryAct);
    }

    private void openPrompterScene() {
        if (DeviceManager.getInstance().getBoundDeviceModel() == Constants.DEVICE_MODEL_H6) {
            toPrompterAct();
            return;
        }
        openSceneWithRemoteGuard(VNConstant.View.PROMPTER, R.string.func_prompter, this::toPrompterAct);
    }

    private void openAssistantScene() {
        openSceneWithRemoteGuard(VNConstant.View.AI, R.string.func_ai, this::toAssistantAct);
    }

    private void openSceneWithRemoteGuard(int targetViewId, int targetTitleResId, Runnable proceed) {
        int blockingViewId = RemoteViewCoordinator.getActiveRemoteViewId();
        if (!RemoteViewCoordinator.isBlockingView(blockingViewId, targetViewId)) {
            proceed.run();
            return;
        }
        AlertDialog alertDialog = new AlertDialog.Builder(this)
                .setTitle(R.string.stt_switch_scene_title)
                .setMessage(getString(
                        R.string.stt_switch_scene_message,
                        RemoteViewCoordinator.getViewTitle(this, blockingViewId),
                        getString(targetTitleResId)
                ))
                .setPositiveButton(R.string.stt_switch_scene_confirm, (dialog, which) ->
                        RemoteViewCoordinator.stopViewAndGoHome(
                                this,
                                blockingViewId,
                                () -> runOnUiThread(proceed),
                                (code, msg) -> runOnUiThread(() -> UserPromptHelper.showSetViewFailure(
                                        HomeActivity.this,
                                        "home.setView",
                                        code,
                                        msg
                                ))
                        ))
                .setNegativeButton(R.string.btn_cancel, null)
                .create();
        alertDialog.show();
        UserPromptHelper.applyDefaultDialogWidth(this, alertDialog);
    }

    private void showRecoveryModeDialog() {
        if (mRecoveryModeDialog != null && mRecoveryModeDialog.isShowing()) {
            return;
        }

        AlertDialog.Builder builder = new AlertDialog.Builder(this);
        builder.setMessage("Device recovery required. ");
        builder.setNegativeButton(R.string.btn_cancel, null);
        builder.setPositiveButton(R.string.btn_sure, new DialogInterface.OnClickListener() {
            @Override
            public void onClick(DialogInterface dialog, int which) {
                toRecoveryModeAct();
            }
        });

        mRecoveryModeDialog = builder.create();
        mRecoveryModeDialog.show();
        if (mRecoveryModeDialog.getWindow() != null) {
            WindowManager.LayoutParams lp = mRecoveryModeDialog.getWindow().getAttributes();
            lp.width = getWindowManager().getDefaultDisplay().getWidth() / 10 * 9;
            lp.gravity = Gravity.CENTER;
            mRecoveryModeDialog.getWindow().setAttributes(lp);
        }
    }

    private void toRecoveryModeAct() {
        Intent recoveryModeIntent = new Intent(this, RecoveryModeActivity.class);
        startActivity(recoveryModeIntent);
    }

    /**
     * 未收尾升级探测：本地记录该设备存在未完成升级时，请服务向设备查询一次升级状态。
     * 此处不判链路是否就绪——冷启动时链路往往尚未握手，交由服务等待指令通道就绪后再查询；
     * 真正的判定同样由服务完成，此处只负责在合适时机发起。
     */
    private void maybeProbeResumeUpgrade() {
        if (mResumeProbeSent) {
            return;
        }
        String sn = boundDeviceSn();
        if (TextUtils.isEmpty(sn) || !OtaForGlassesStore.isUpgradePending(sn)) {
            return;
        }
        mResumeProbeSent = true;
        OtaForGlassesService.sendAction(this, OtaForGlassesService.ACTION_PROBE_RESUME);
    }

    /** 探测确认设备侧存在未收尾升级后，弹框引导用户前往继续升级。 */
    private void handleOtaResumeSnapshot(@NonNull OtaForGlassesStore.Snapshot snapshot) {
        if (!isForeground || !snapshot.resumeDetected || mResumeUpgradePrompted) {
            return;
        }
        showResumeUpgradeDialog(snapshot.resumePackagePath);
    }

    private void showResumeUpgradeDialog(@NonNull String packagePath) {
        if (mResumeUpgradeDialog != null && mResumeUpgradeDialog.isShowing()) {
            return;
        }
        // 优先「升级未完成」：让位前先撤掉可能正展示的「静默已完成待升级」弹框，两者不同时出现。
        if (mSilentReadyDialog != null && mSilentReadyDialog.isShowing()) {
            mSilentReadyDialog.dismiss();
        }
        mResumeUpgradePrompted = true;
        AlertDialog.Builder builder = new AlertDialog.Builder(this);
        builder.setTitle(R.string.ota_direct_resume_dialog_title);
        builder.setMessage(R.string.ota_direct_resume_hint);
        builder.setNegativeButton(R.string.ota_direct_resume_dialog_later, null);
        builder.setPositiveButton(R.string.ota_direct_resume_continue, (dialog, which) ->
                startActivity(OtaForGlassesActivity.buildResumeIntent(this, packagePath)));
        mResumeUpgradeDialog = builder.create();
        mResumeUpgradeDialog.show();
        UserPromptHelper.applyDefaultDialogWidth(this, mResumeUpgradeDialog);
    }

    /** 静默就绪提示回调（检测侧比对云端确认后触发）。 */
    private final FirmwareUpdateNoticeManager.SilentReadyPromptListener silentReadyPromptListener =
            this::handleSilentReadyPrompt;

    /**
     * 展示「静默已完成待升级」提示。
     *
     * @return true 表示已接管本次提示（含让位于「升级未完成」）；false 表示当前不便提示
     * （已退到后台），检测侧保持 lastCheck 过期以便下次进入前台立即重试。
     */
    private boolean handleSilentReadyPrompt(LatestFwInfoV2 fwInfo) {
        if (!isForeground) {
            return false;
        }
        if (mSilentReadyPrompted) {
            return true;
        }
        String sn = boundDeviceSn();
        if (!TextUtils.isEmpty(sn) && OtaForGlassesStore.isUpgradePending(sn)) {
            // 优先「升级未完成」：本地仍有未收尾升级记录，交由恢复探测流程提示，本次不弹。
            LogUtil.i("[fw-check] silent-ready prompt skipped: upgrade pending sn=" + sn);
            return true;
        }
        if ((mResumeUpgradeDialog != null && mResumeUpgradeDialog.isShowing())
                || OtaForGlassesStore.getInstance().getSnapshot().resumeDetected) {
            // 优先「升级未完成」：恢复弹框已在/将展示，本次不弹。
            LogUtil.i("[fw-check] silent-ready prompt skipped: resume prompt present");
            return true;
        }
        showSilentReadyDialog(fwInfo);
        return true;
    }

    /** 「版本更新：新版本{版本号}已就绪」弹框；「稍后更新」等同忽略，「去升级」走静默就绪通道。 */
    private void showSilentReadyDialog(@NonNull LatestFwInfoV2 fwInfo) {
        if (mSilentReadyDialog != null && mSilentReadyDialog.isShowing()) {
            return;
        }
        mSilentReadyPrompted = true;
        String verName = fwInfo.getVerName() == null ? "" : fwInfo.getVerName();
        AlertDialog.Builder builder = new AlertDialog.Builder(this);
        builder.setTitle(R.string.ota_silent_ready_dialog_title);
        builder.setMessage(getString(R.string.ota_silent_ready_dialog_message,
                VersionUtil.formatVersion(verName, false)));
        builder.setNegativeButton(R.string.ota_silent_ready_dialog_later, (dialog, which) ->
                FirmwareUpdateNoticeManager.postponeSilentReadyPrompt());
        builder.setPositiveButton(R.string.ota_btn_new, (dialog, which) ->
                startActivity(OtaForGlassesActivity.buildSilentReadyIntent(this, fwInfo)));
        builder.setOnCancelListener(dialog -> FirmwareUpdateNoticeManager.postponeSilentReadyPrompt());
        mSilentReadyDialog = builder.create();
        mSilentReadyDialog.setCanceledOnTouchOutside(false);
        mSilentReadyDialog.show();
        UserPromptHelper.applyDefaultDialogWidth(this, mSilentReadyDialog);
    }

    /** 取当前已绑定设备的序列号；未绑定或读取失败时返回空串。 */
    @NonNull
    private String boundDeviceSn() {
        VNDeviceInfo deviceInfo = DeviceManager.getInstance().getDeviceInfo();
        String sn = deviceInfo == null ? null : deviceInfo.getSn();
        return sn == null ? "" : sn;
    }

    private void showModelSelectDialog() {
        ModelSelectFragment modelSelectFragment = new ModelSelectFragment();
        modelSelectFragment.setListener(new ModelSelectFragment.Listener() {
            @Override
            public void onConfirm(int model) {
                toScanAct(model);
            }
        });
        modelSelectFragment.show(getSupportFragmentManager(), "modelSelect");
    }

    /** OTA 状态存储监听：探测确认设备侧存在未收尾升级后，弹框引导用户继续升级。 */
    private final OtaForGlassesStore.Listener otaResumeListener = new OtaForGlassesStore.Listener() {
        @Override
        public void onSnapshotChanged(@NonNull OtaForGlassesStore.Snapshot snapshot) {
            handleOtaResumeSnapshot(snapshot);
        }
    };

    private DeviceManager.DeviceServiceListener serviceListener = new DeviceManager.DeviceServiceListener() {
        @Override
        public void onStateChanged(int sysState) {
            updateDeviceViews();
            maybeProbeResumeUpgrade();
            // 设备连接成功后触发版本检测（与「进入 Home」共用同一 12h 门槛）：
            // 静默能力判定需读设备实际固件版本，故触发时点落在「连接成功」。
            if (DeviceManager.getInstance().isDeviceConnected()) {
                FirmwareUpdateNoticeManager.checkForCurrentDeviceIfNeeded();
            }
        }
    };

    private DeviceManager.DeviceStatusListener statusListener = new DeviceManager.DeviceStatusListener() {
        @Override
        public void onSysStateChanged(int sysState) {
            LogUtil.i(sysState);
            if (VNConstant.SysState.SCREEN_OFF == sysState) {
                mDeviceSysStateIv.setVisibility(View.VISIBLE);
            } else {
                mDeviceSysStateIv.setVisibility(View.GONE);
            }
        }

        @Override
        public void onChargeStateChanged(int chargeState) {
            if (VNConstant.ChargeState.CHARGING == chargeState) {
                mBatteryChargeIv.setVisibility(View.VISIBLE);
            } else {
                mBatteryChargeIv.setVisibility(View.GONE);
            }
        }

        @Override
        public void onBatteryChanged(int battery) {
            updateBatteryLevel(battery);
        }

        @Override
        public void onViewChanged(int venusView) {
            runOnUiThread(() -> {
                if (VNConstant.View.HOME == venusView) {
                    updateSttPreviewText("");
                }
                updateRunningFeatureTags(venusView);
            });
        }

        @Override
        public void onResourceErr() {
            if (isForeground) {
                showRecoveryModeDialog();
            }
        }
    };

    private final DeviceManager.RemoteViewIdListener remoteViewIdListener = new DeviceManager.RemoteViewIdListener() {
        @Override
        public void onRemoteViewIdUpdated(int viewId) {
            runOnUiThread(() -> {
                if (!isForeground) {
                    return;
                }
                updateRunningFeatureTags(viewId);
            });
        }
    };

    private void toastUiThread(String msg) {
        runOnUiThread(new Runnable() {
            @Override
            public void run() {
                ToastUtil.toast(getApplicationContext(), msg);
            }
        });
    }

    private void showLoginSnakeBar(String msg) {
        Snackbar snackbar = Snackbar.make(findViewById(android.R.id.content), msg, Snackbar.LENGTH_LONG);
        snackbar.setActionTextColor(Color.WHITE);
        snackbar.setAction(R.string.label_go_login, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                toProfileAct();
            }
        });
        View snackBarView = snackbar.getView();
        ViewGroup.LayoutParams layoutParams = snackBarView.getLayoutParams();
        // 重新设置属性参数
        FrameLayout.LayoutParams cl = new FrameLayout.LayoutParams(layoutParams.width, layoutParams.height);
        // 设置显示位置在上居中
        cl.gravity = Gravity.TOP | Gravity.CENTER_HORIZONTAL;
        cl.leftMargin = 20;
        cl.rightMargin = 20;
        snackBarView.setLayoutParams(cl);
        snackbar.show();
    }
}
