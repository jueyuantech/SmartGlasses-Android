package com.jueyuantech.glasses;

import android.app.AlertDialog;
import android.bluetooth.BluetoothDevice;
import android.content.Intent;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Message;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.CompoundButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.RelativeLayout;
import android.widget.SeekBar;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.widget.SwitchCompat;

import com.google.gson.Gson;
import com.jueyuantech.glasses.common.Constants;
import com.jueyuantech.glasses.common.TestModeGate;
import com.jueyuantech.glasses.device.DeviceManager;
import com.jueyuantech.glasses.eng.fusion.FusionTestActivity;
import com.jueyuantech.glasses.scene.audio.RemoteAudioTestActivity;
import com.jueyuantech.glasses.util.LogUtil;
import com.jueyuantech.glasses.util.ToastUtil;
import com.jueyuantech.venussdk.VNConstant;
import com.jueyuantech.venussdk.VNCommon;
import com.jueyuantech.venussdk.bean.HeadGestureConfig;
import com.jueyuantech.venussdk.bean.VNSystemConfig;
import com.jueyuantech.venussdk.cb.VNCommonCallBack;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.Set;

public class DeviceConfigActivity extends AppCompatActivity implements View.OnClickListener {

    private Gson gson = new Gson();

    private String[] LANGUAGE_CONFIG_TITLE;
    private String[] LANGUAGE_CONFIG_KEY;

    private String[] AUTO_SLEEP_CONFIG_TITLE;
    private int[] AUTO_SLEEP_CONFIG_KEY;
    private String[] AUTO_POWEROFF_CONFIG_TITLE;
    private int[] AUTO_POWEROFF_CONFIG_KEY;

    private ImageView mBackIv;

    private RelativeLayout mBatteryLevelRl;
    private TextView mBatteryLevelTv;
    private ImageView mBatteryLevelIv;
    private ImageView mBatteryChargeIv;

    private View mBrightnessRl;
    private View mAutoBrightnessRl;
    private View mWearDetectionRl;
    private View mDeviceNotificationRl;
    private View mTouchpadRl;
    private View mKeywordSpottingRl;
    private View mIdleDetectionRl;
    private View mImuDoubleTapRl;

    private TextView mBrightnessTv;
    private LinearLayout mBrightnessDebugContainer;
    private TextView mBrightnessDecreaseTv, mBrightnessIncreaseTv;
    private SwitchCompat mAutoBrightnessEnabledSwitchBtn;
    private SeekBar mBrightnessSkb;
    private SwitchCompat mDeviceNotificationEnabledSwitchBtn;

    private TextView mTitleTv;
    private View mEngContainer;
    private View mMaintenanceContainer;
    private int mTitleTapCount = 0;
    private long mLastTitleTapTime = 0L;
    private static final long TITLE_TAP_INTERVAL_MS = 500L;
    private static final int BRIGHTNESS_MIN = 3;
    private static final int BRIGHTNESS_MAX = 255;
    private SwitchCompat mWearDetectionEnabledSwitchBtn;
    private SwitchCompat mHeadGestureUpEnabledSwitchBtn;
    private SwitchCompat mHeadGestureDownEnabledSwitchBtn;
    private SwitchCompat mKeywordSpottingEnabledSwitchBtn;
    private SwitchCompat mTouchpadEnabledSwitchBtn;
    private SwitchCompat mIdleDetectionEnabledSwitchBtn;
    private SwitchCompat mImuDoubleTapEnabledSwitchBtn;
    private RelativeLayout mHeadGestureRl;
    private RelativeLayout mLanguageRl, mAutoSleepRl, mAutoPoweroffRl;
    private TextView mLanguageTv, mAutoSleepTv, mAutoPoweroffTv;
    private RelativeLayout mDisplayDistanceLevelRl;
    private TextView mDisplayDistanceLevelTv;
    private RelativeLayout mMenuRl;
    private RelativeLayout mFactoryResetRl;
    private RelativeLayout mFuncPrompterLegacyRl;
    private RelativeLayout mFuncRemoteAudioTestRl, mFuncFusionTestRl;
    private ImageView mDeviceIv;
    private TextView mDeviceNameTv;

    private int mHeadGestureUpDeg = 25;
    private int mHeadGestureDownDeg = 15;
    private int mHeadGestureBaseDeg = 0;

    // 问题原因：
    // 1) getSystemConfig() 回来后会回填 UI（大量 setChecked/setProgress）。
    //    SwitchCompat 的 setChecked 会触发 onCheckedChanged，从而调用 setXXX + 再次拉取 getSystemConfig()，形成“回填 -> 回调 -> 再回填”的循环。
    // 2) 进入页面、连接态变化、切换开关、弹窗关闭等多个入口都会触发刷新，叠加后造成频繁请求与并发堆积。
    //
    // 解决思路：
    // - 回填 UI 时屏蔽开关回调（isApplyingSystemConfigToUi）
    // - 同一时间仅允许一个 getSystemConfig 在路上（systemConfigRequestInFlight），其余刷新合并为一次（systemConfigRefreshPending）
    // - 所有“需要刷新”的场景统一走 requestGetSystemConfig 做延迟合并/防抖
    private boolean isApplyingSystemConfigToUi = false;
    private boolean systemConfigRequestInFlight = false;
    private boolean systemConfigRefreshPending = false;
    private boolean factoryResetRequestInFlight = false;

    private static final long SYSTEM_CONFIG_REFRESH_DEBOUNCE_MS = 400L;
    private static final long SYSTEM_CONFIG_RETRY_DELAY_MS = 1000L;

    private static final int MSG_SYSTEM_CONFIG_GET = 3;
    private Handler handler = new Handler() {
        @Override
        public void handleMessage(@NonNull Message msg) {
            switch (msg.what) {
                case MSG_SYSTEM_CONFIG_GET:
                    // 统一从 Handler 触发，便于合并短时间内多次刷新请求
                    getSystemConfig();
                    break;
                default:
            }
            super.handleMessage(msg);
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_device_config);

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            getWindow().addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS);
            getWindow().clearFlags(WindowManager.LayoutParams.FLAG_TRANSLUCENT_STATUS);
            getWindow().setStatusBarColor(getColor(R.color.bg_main_gradient_start));
        }

        LANGUAGE_CONFIG_TITLE = getResources().getStringArray(R.array.language_config_title);
        LANGUAGE_CONFIG_KEY = getResources().getStringArray(R.array.language_config_key);

        AUTO_SLEEP_CONFIG_TITLE = getResources().getStringArray(R.array.auto_sleep_config_title);
        AUTO_SLEEP_CONFIG_KEY = getResources().getIntArray(R.array.auto_sleep_config_key);
        AUTO_POWEROFF_CONFIG_TITLE = getResources().getStringArray(R.array.auto_poweroff_config_title);
        AUTO_POWEROFF_CONFIG_KEY = getResources().getIntArray(R.array.auto_poweroff_config_key);

        mBackIv = findViewById(R.id.iv_back);
        mBackIv.setOnClickListener(this);

        mTitleTv = findViewById(R.id.tv_title);
        mTitleTv.setOnClickListener(this);
        mEngContainer = findViewById(R.id.rl_container_eng);
        mMaintenanceContainer = findViewById(R.id.rl_container_maintenance);

        mDeviceIv = findViewById(R.id.iv_device);
        mDeviceNameTv = findViewById(R.id.tv_device_name);

        mBatteryLevelRl = findViewById(R.id.rl_container_battery);
        mBatteryLevelTv = findViewById(R.id.tv_battery_level);
        mBatteryLevelIv = findViewById(R.id.iv_battery_level);
        mBatteryChargeIv = findViewById(R.id.iv_battery_charge);

        mBrightnessRl = findViewById(R.id.rl_container_brightness);
        mAutoBrightnessRl = findViewById(R.id.rl_container_auto_brightness);
        mWearDetectionRl = findViewById(R.id.rl_container_wear_detection);
        mDeviceNotificationRl = findViewById(R.id.rl_container_device_notification);
        mTouchpadRl = findViewById(R.id.rl_container_touchpad);
        mKeywordSpottingRl = findViewById(R.id.rl_container_keyword_spotting);
        mIdleDetectionRl = findViewById(R.id.rl_container_idle_detection);
        mImuDoubleTapRl = findViewById(R.id.rl_container_imu_double_tap);

        mLanguageRl = findViewById(R.id.rl_container_language);
        mLanguageRl.setOnClickListener(this);
        mDisplayDistanceLevelRl = findViewById(R.id.rl_container_display_distance_level);
        mDisplayDistanceLevelRl.setOnClickListener(this);
        mHeadGestureRl = findViewById(R.id.rl_container_head_gesture);
        mHeadGestureRl.setOnClickListener(this);
        mAutoSleepRl = findViewById(R.id.rl_container_auto_sleep);
        mAutoSleepRl.setOnClickListener(this);
        mAutoPoweroffRl = findViewById(R.id.rl_container_auto_poweroff);
        mAutoPoweroffRl.setOnClickListener(this);
        mMenuRl = findViewById(R.id.rl_container_menu);
        mMenuRl.setOnClickListener(this);
        mFactoryResetRl = findViewById(R.id.rl_container_factory_reset);
        mFactoryResetRl.setOnClickListener(this);
        mFuncPrompterLegacyRl = findViewById(R.id.rl_container_prompter_legacy);
        mFuncPrompterLegacyRl.setOnClickListener(this);
        mFuncRemoteAudioTestRl = findViewById(R.id.rl_container_remote_audio_test);
        mFuncRemoteAudioTestRl.setOnClickListener(this);
        mFuncFusionTestRl = findViewById(R.id.rl_container_fusion_test);
        mFuncFusionTestRl.setOnClickListener(this);

        mBrightnessTv = findViewById(R.id.tv_brightness);
        mBrightnessDecreaseTv = findViewById(R.id.tv_brightness_decrease);
        mBrightnessDecreaseTv.setOnClickListener(this);
        mBrightnessIncreaseTv = findViewById(R.id.tv_brightness_increase);
        mBrightnessIncreaseTv.setOnClickListener(this);
        mBrightnessDebugContainer = findViewById(R.id.ll_brightness_debug);
        mLanguageTv = findViewById(R.id.tv_language);
        mDisplayDistanceLevelTv = findViewById(R.id.tv_display_distance_level);
        mAutoSleepTv = findViewById(R.id.tv_auto_sleep);
        mAutoPoweroffTv = findViewById(R.id.tv_auto_poweroff);

        if (mDisplayDistanceLevelTv != null && mDisplayDistanceLevelTv.getText().length() == 0) {
            String[] titles = getResources().getStringArray(R.array.display_distance_level_title);
            int[] keys = getResources().getIntArray(R.array.display_distance_level_key);
            for (int i = 0; i < titles.length && i < keys.length; i++) {
                if (keys[i] == 1) {
                    mDisplayDistanceLevelTv.setText(titles[i]);
                    break;
                }
            }
        }

        mBrightnessSkb = findViewById(R.id.skb_brightness);
        mBrightnessSkb.setMax(BRIGHTNESS_MAX);
        mBrightnessSkb.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                mBrightnessTv.setText(String.valueOf(clampBrightness(seekBar.getProgress())));
            }

            @Override
            public void onStartTrackingTouch(SeekBar seekBar) {

            }

            @Override
            public void onStopTrackingTouch(SeekBar seekBar) {
                int target = clampBrightness(seekBar.getProgress());
                if (target != seekBar.getProgress()) {
                    seekBar.setProgress(target);
                }
                setBrightness(target);
            }
        });
        applyBrightnessToUi(mBrightnessSkb.getProgress());

        mAutoBrightnessEnabledSwitchBtn = findViewById(R.id.switch_auto_brightness_enabled);
        mAutoBrightnessEnabledSwitchBtn.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(CompoundButton buttonView, boolean isChecked) {
                // getSystemConfig() 回填 setChecked 时会触发该回调；回填阶段直接忽略，避免形成“回填->回调->刷新”的回环
                if (isApplyingSystemConfigToUi) {
                    return;
                }
                setAutoBrightnessEnabled(isChecked);
            }
        });

        mDeviceNotificationEnabledSwitchBtn = findViewById(R.id.switch_device_notification_enabled);
        mDeviceNotificationEnabledSwitchBtn.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(CompoundButton buttonView, boolean isChecked) {
                // getSystemConfig() 回填 setChecked 时会触发该回调；回填阶段直接忽略，避免形成“回填->回调->刷新”的回环
                if (isApplyingSystemConfigToUi) {
                    return;
                }
                setDeviceNotificationEnabled(isChecked);
            }
        });

        mWearDetectionEnabledSwitchBtn = findViewById(R.id.switch_wear_detection_enabled);
        mWearDetectionEnabledSwitchBtn.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(CompoundButton buttonView, boolean isChecked) {
                // getSystemConfig() 回填 setChecked 时会触发该回调；回填阶段直接忽略，避免形成“回填->回调->刷新”的回环
                if (isApplyingSystemConfigToUi) {
                    return;
                }
                setWearDetectionEnabled(isChecked);
            }
        });

        mHeadGestureUpEnabledSwitchBtn = findViewById(R.id.switch_head_gesture_up_enabled);
        mHeadGestureUpEnabledSwitchBtn.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(CompoundButton buttonView, boolean isChecked) {
                if (isApplyingSystemConfigToUi) {
                    return;
                }
                setHeadGestureUpEnabled(isChecked, true);
            }
        });

        mHeadGestureDownEnabledSwitchBtn = findViewById(R.id.switch_head_gesture_down_enabled);
        mHeadGestureDownEnabledSwitchBtn.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(CompoundButton buttonView, boolean isChecked) {
                if (isApplyingSystemConfigToUi) {
                    return;
                }
                setHeadGestureDownEnabled(isChecked, true);
            }
        });

        mKeywordSpottingEnabledSwitchBtn = findViewById(R.id.switch_keyword_spotting_enabled);
        mKeywordSpottingEnabledSwitchBtn.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(CompoundButton buttonView, boolean isChecked) {
                if (isApplyingSystemConfigToUi) {
                    return;
                }
                setKeywordSpottingEnabled(isChecked);
            }
        });

        mTouchpadEnabledSwitchBtn = findViewById(R.id.switch_touchpad_enabled);
        mTouchpadEnabledSwitchBtn.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(CompoundButton buttonView, boolean isChecked) {
                // getSystemConfig() 回填 setChecked 时会触发该回调；回填阶段直接忽略，避免形成“回填->回调->刷新”的回环
                if (isApplyingSystemConfigToUi) {
                    return;
                }
                setTouchpadEnabled(isChecked);
            }
        });

        mIdleDetectionEnabledSwitchBtn = findViewById(R.id.switch_idle_detection_enabled);
        mIdleDetectionEnabledSwitchBtn.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(CompoundButton buttonView, boolean isChecked) {
                // getSystemConfig() 回填 setChecked 时会触发该回调；回填阶段直接忽略，避免形成“回填->回调->刷新”的回环
                if (isApplyingSystemConfigToUi) {
                    return;
                }
                setIdleDetectionEnabled(isChecked);
            }
        });

        mImuDoubleTapEnabledSwitchBtn = findViewById(R.id.switch_imu_double_tap_enabled);
        mImuDoubleTapEnabledSwitchBtn.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(CompoundButton buttonView, boolean isChecked) {
                if (isApplyingSystemConfigToUi) {
                    return;
                }
                setImuDoubleTapEnabled(isChecked);
            }
        });

        applyFeatureVisibility();
    }

    @Override
    public void onStart() {
        super.onStart();
        DeviceManager.getInstance().addDeviceStatusListener(statusListener);
        DeviceManager.getInstance().addDeviceServiceListener(serviceListener);
    }

    @Override
    protected void onResume() {
        super.onResume();
        LogUtil.i("[DeviceConfigH6Dbg] onResume model=" + DeviceManager.getInstance().getBoundDeviceModel()
                + ", connected=" + DeviceManager.getInstance().isDeviceConnected()
                + ", inFlight=" + systemConfigRequestInFlight
                + ", pending=" + systemConfigRefreshPending);
        updateDeviceState();
        initDevice();
    }

    @Override
    protected void onPause() {
        super.onPause();
        handler.removeMessages(MSG_SYSTEM_CONFIG_GET);
    }

    @Override
    public void onStop() {
        super.onStop();
        DeviceManager.getInstance().removeDeviceStatusListener(statusListener);
        DeviceManager.getInstance().removeDeviceServiceListener(serviceListener);
    }

    @Override
    public void onClick(View v) {
        switch (v.getId()) {
            case R.id.iv_back:
                onBackPressed();
                break;
            case R.id.tv_title:
                long now = android.os.SystemClock.uptimeMillis();
                if (now - mLastTitleTapTime <= TITLE_TAP_INTERVAL_MS) {
                    mTitleTapCount++;
                } else {
                    // 超过时间间隔，重新开始计数
                    mTitleTapCount = 1;
                }
                mLastTitleTapTime = now;

                if (mTitleTapCount >= 10) {
                    if (mEngContainer.getVisibility() != View.VISIBLE) {
                        mEngContainer.setVisibility(View.VISIBLE);
                        ToastUtil.toast(getApplicationContext(), "工程功能已显示");
                    }
                    mTitleTapCount = 0; // 达到10次后清零，避免持续弹Toast
                }
                break;
            case R.id.rl_container_language:
                showLanguageConfigDialog();
                break;
            case R.id.rl_container_display_distance_level:
                showDisplayDistanceLevelDialog();
                break;
            case R.id.rl_container_head_gesture:
                showHeadGestureAngleDialog();
                break;
            case R.id.rl_container_auto_sleep:
                showAutoSleepConfigDialog();
                break;
            case R.id.rl_container_auto_poweroff:
                showAutoPoweroffConfigDialog();
                break;
            case R.id.rl_container_menu:
                toHomeMenuConfig();
                break;
            case R.id.rl_container_factory_reset:
                showFactoryResetConfirmDialog();
                break;
            case R.id.rl_container_prompter_legacy:
                toPrompterLegacyAct();
                break;
            case R.id.rl_container_remote_audio_test:
                toRemoteAudioTestAct();
                break;
            case R.id.rl_container_fusion_test:
                toFusionTestAct();
                break;
            case R.id.tv_brightness_decrease:
                decreaseBrightness();
                break;
            case R.id.tv_brightness_increase:
                increaseBrightness();
                break;
            default:
        }
    }

    private void showLanguageConfigDialog() {
        String lanStr = mLanguageTv.getText().toString();
        String lanKey = "";
        for (int i = 0; i < LANGUAGE_CONFIG_TITLE.length; i++) {
            if (LANGUAGE_CONFIG_TITLE[i].equals(lanStr)) {
                lanKey = LANGUAGE_CONFIG_KEY[i];
                break;
            }
        }

        LanguageConfigFragment languageConfigFragment = new LanguageConfigFragment(lanKey);
        languageConfigFragment.setListener(new LanguageConfigFragment.Listener() {
            @Override
            public void onDestroyView() {
                requestGetSystemConfig(0L);
            }
        });
        languageConfigFragment.show(getSupportFragmentManager(), "languageConfig");
    }

    private void showDisplayDistanceLevelDialog() {
        if (!DeviceManager.getInstance().isDeviceConnected()) {
            ToastUtil.toast(getApplicationContext(), R.string.tips_no_device_connected);
            return;
        }

        String[] titles = getResources().getStringArray(R.array.display_distance_level_title);
        int[] keys = getResources().getIntArray(R.array.display_distance_level_key);

        int checkedItem = 0;
        String cur = mDisplayDistanceLevelTv != null ? mDisplayDistanceLevelTv.getText().toString() : "";
        for (int i = 0; i < titles.length; i++) {
            if (titles[i].equals(cur)) {
                checkedItem = i;
                break;
            }
        }

        AlertDialog.Builder builder = new AlertDialog.Builder(this);
        builder.setTitle(R.string.title_app_settings_display_distance);
        builder.setSingleChoiceItems(titles, checkedItem, (dialog, which) -> {
            if (which < 0 || which >= keys.length || which >= titles.length) {
                dialog.dismiss();
                return;
            }
            DeviceManager.getInstance().requestSetDisplayDistanceLevel(keys[which], null);
            if (mDisplayDistanceLevelTv != null) {
                mDisplayDistanceLevelTv.setText(titles[which]);
            }
            dialog.dismiss();
        });
        builder.setNegativeButton(android.R.string.cancel, null);
        AlertDialog dialog = builder.show();
        if (dialog.getWindow() != null) {
            WindowManager.LayoutParams lp = dialog.getWindow().getAttributes();
            lp.width = getWindowManager().getDefaultDisplay().getWidth() / 10 * 8;
            dialog.getWindow().setAttributes(lp);
        }
    }

    private void refreshLanguageTitle(String lanKey) {
        String title = LANGUAGE_CONFIG_TITLE[0];
        for (int i = 0; i < LANGUAGE_CONFIG_TITLE.length; i++) {
            if (LANGUAGE_CONFIG_KEY[i].equals(lanKey)) {
                title = LANGUAGE_CONFIG_TITLE[i];
                break;
            }
        }
        mLanguageTv.setText(title);
    }

    private void initDevice() {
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
        applyFeatureVisibility();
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

    private void updateDeviceState() {
        if (DeviceManager.getInstance().isDeviceConnected()) {
            mBrightnessSkb.setEnabled(true);
            mAutoBrightnessEnabledSwitchBtn.setEnabled(true);
            mLanguageRl.setEnabled(true);
            if (mDisplayDistanceLevelRl != null) {
                mDisplayDistanceLevelRl.setEnabled(true);
            }
            mDeviceNotificationEnabledSwitchBtn.setEnabled(true);
            mWearDetectionEnabledSwitchBtn.setEnabled(true);
            mHeadGestureUpEnabledSwitchBtn.setEnabled(true);
            mHeadGestureDownEnabledSwitchBtn.setEnabled(true);
            if (mKeywordSpottingEnabledSwitchBtn != null) {
                mKeywordSpottingEnabledSwitchBtn.setEnabled(true);
            }
            mTouchpadEnabledSwitchBtn.setEnabled(true);
            mIdleDetectionEnabledSwitchBtn.setEnabled(true);
            if (mImuDoubleTapEnabledSwitchBtn != null) {
                mImuDoubleTapEnabledSwitchBtn.setEnabled(true);
            }
            mMenuRl.setEnabled(true);
            if (mFactoryResetRl != null) {
                mFactoryResetRl.setEnabled(true);
            }

            // 连接态可用时刷新一次系统配置；使用 requestGetSystemConfig 进行合并/去重
            requestGetSystemConfig(0L);
        } else {
            mBrightnessSkb.setEnabled(false);
            mAutoBrightnessEnabledSwitchBtn.setEnabled(false);
            mLanguageRl.setEnabled(false);
            if (mDisplayDistanceLevelRl != null) {
                mDisplayDistanceLevelRl.setEnabled(false);
            }
            mDeviceNotificationEnabledSwitchBtn.setEnabled(false);
            mWearDetectionEnabledSwitchBtn.setEnabled(false);
            mHeadGestureUpEnabledSwitchBtn.setEnabled(false);
            mHeadGestureDownEnabledSwitchBtn.setEnabled(false);
            if (mKeywordSpottingEnabledSwitchBtn != null) {
                mKeywordSpottingEnabledSwitchBtn.setEnabled(false);
            }
            mTouchpadEnabledSwitchBtn.setEnabled(false);
            mIdleDetectionEnabledSwitchBtn.setEnabled(false);
            if (mImuDoubleTapEnabledSwitchBtn != null) {
                mImuDoubleTapEnabledSwitchBtn.setEnabled(false);
            }
            mMenuRl.setEnabled(false);
            if (mFactoryResetRl != null) {
                mFactoryResetRl.setEnabled(false);
            }
        }
        applyFeatureVisibility();
    }

    private void requestGetSystemConfig(long delayMs) {
        // 合并刷新请求：短时间内多次调用只保留最后一次（防抖）
        LogUtil.i("[DeviceConfigH6Dbg] requestGetSystemConfig delay=" + delayMs
                + ", hasPendingMessage=" + handler.hasMessages(MSG_SYSTEM_CONFIG_GET)
                + ", inFlight=" + systemConfigRequestInFlight
                + ", pending=" + systemConfigRefreshPending);
        handler.removeMessages(MSG_SYSTEM_CONFIG_GET);
        handler.sendEmptyMessageDelayed(MSG_SYSTEM_CONFIG_GET, delayMs);
    }

    private void getSystemConfig() {
        LogUtil.i("[DeviceConfigH6Dbg] getSystemConfig enter model=" + DeviceManager.getInstance().getBoundDeviceModel()
                + ", connected=" + DeviceManager.getInstance().isDeviceConnected()
                + ", inFlight=" + systemConfigRequestInFlight
                + ", pending=" + systemConfigRefreshPending);
        if (!DeviceManager.getInstance().isDeviceConnected()) {
            LogUtil.i("[DeviceConfigH6Dbg] getSystemConfig skip because disconnected");
            return;
        }
        // 单次：如果当前已有请求在路上，则只标记“需要再刷新一次”，避免并发请求把设备/链路打爆
        if (systemConfigRequestInFlight) {
            systemConfigRefreshPending = true;
            LogUtil.i("[DeviceConfigH6Dbg] getSystemConfig skip because request already in-flight, pending refresh marked");
            return;
        }
        systemConfigRequestInFlight = true;
        LogUtil.i("[DeviceConfigH6Dbg] getSystemConfig call DeviceManager.requestSystemConfig()");

        DeviceManager.getInstance().requestSystemConfig(new VNCommonCallBack<VNSystemConfig>() {
            @Override
            public void onDelivered() {
                LogUtil.i("getSystemConfig onDelivered");
                LogUtil.i("[DeviceConfigH6Dbg] getSystemConfig onDelivered");
            }

            @Override
            public void onSuccess(VNSystemConfig systemConfig) {
                systemConfigRequestInFlight = false;
                LogUtil.i(gson.toJson(systemConfig));
                LogUtil.i("[DeviceConfigH6Dbg] getSystemConfig onSuccess configNull=" + (systemConfig == null)
                        + ", brightness=" + (systemConfig != null ? systemConfig.getBrightness() : null)
                        + ", autoBrightness=" + (systemConfig != null ? systemConfig.getAutoBrightnessEnabled() : null)
                        + ", language=" + (systemConfig != null ? systemConfig.getLanguage() : null)
                        + ", displayDistanceLevel=" + (systemConfig != null ? systemConfig.getDisplayDistanceLevel() : null));

                try {
                    // 回填 UI 期间会调用 setChecked/setProgress，可能触发各种监听器回调；
                    // 因此需要一个“回填保护”标记，避免触发 setXXX + getSystemConfig 的回环。
                    isApplyingSystemConfigToUi = true;
                    if (null != systemConfig.getBrightness()) {
                        applyBrightnessToUi(systemConfig.getBrightness());
                    }

                    if (null != systemConfig.getAutoBrightnessEnabled()) {
                        mAutoBrightnessEnabledSwitchBtn.setChecked(1 == systemConfig.getAutoBrightnessEnabled());
                    }

                    if (null != systemConfig.getLanguage()) {
                        refreshLanguageTitle(systemConfig.getLanguage());
                    }

                    if (null != systemConfig.getDisplayDistanceLevel()) {
                        applyDisplayDistanceLevelToUi(systemConfig.getDisplayDistanceLevel());
                    }

                    if (null != systemConfig.getNotificationEnabled()) {
                        mDeviceNotificationEnabledSwitchBtn.setChecked(1 == systemConfig.getNotificationEnabled());
                    }

                    if (null != systemConfig.getInactivityTimeout()) {
                        int inactivityTimeout = systemConfig.getInactivityTimeout();

                        String displayText = "";
                        for (int i = 0; i < AUTO_SLEEP_CONFIG_KEY.length; i++) {
                            if (AUTO_SLEEP_CONFIG_KEY[i] == inactivityTimeout) {
                                displayText = AUTO_SLEEP_CONFIG_TITLE[i];
                                break;
                            }
                        }

                        mAutoSleepTv.setText(displayText);
                    }

                    if (null != systemConfig.getPoweroffTimeout()) {
                        int poweroffTimeout = systemConfig.getPoweroffTimeout();

                        String displayText = "";
                        for (int i = 0; i < AUTO_POWEROFF_CONFIG_KEY.length; i++) {
                            if (AUTO_POWEROFF_CONFIG_KEY[i] == poweroffTimeout) {
                                displayText = AUTO_POWEROFF_CONFIG_TITLE[i];
                                break;
                            }
                        }

                        mAutoPoweroffTv.setText(displayText);
                    }

                    if (null != systemConfig.getWearDetectionEnabled()) {
                        mWearDetectionEnabledSwitchBtn.setChecked(1 == systemConfig.getWearDetectionEnabled());
                    }
                    if (null != systemConfig.getKeywordSpottingEnabled()) {
                        mKeywordSpottingEnabledSwitchBtn.setChecked(1 == systemConfig.getKeywordSpottingEnabled());
                    }

                    HeadGestureConfig headGestureConfig = systemConfig.getHeadGestureConfig();
                    if (headGestureConfig != null) {
                        if (headGestureConfig.getUpEnabled() != null) {
                            mHeadGestureUpEnabledSwitchBtn.setChecked(1 == headGestureConfig.getUpEnabled());
                        }
                        if (headGestureConfig.getDownEnabled() != null) {
                            mHeadGestureDownEnabledSwitchBtn.setChecked(1 == headGestureConfig.getDownEnabled());
                        }
                        if (headGestureConfig.getUpDeg() != null) {
                            mHeadGestureUpDeg = headGestureConfig.getUpDeg();
                        }
                        if (headGestureConfig.getDownDeg() != null) {
                            mHeadGestureDownDeg = headGestureConfig.getDownDeg();
                        }
                        if (headGestureConfig.getBaseDeg() != null) {
                            mHeadGestureBaseDeg = headGestureConfig.getBaseDeg();
                        }
                    }

                    if (null != systemConfig.getTouchpadEnabled()) {
                        mTouchpadEnabledSwitchBtn.setChecked(1 == systemConfig.getTouchpadEnabled());
                    }

                    if (null != systemConfig.getIdleDetectionEnabled()) {
                        mIdleDetectionEnabledSwitchBtn.setChecked(1 == systemConfig.getIdleDetectionEnabled());
                    }

                    if (null != systemConfig.getImuDoubleTapEnabled()) {
                        if (mImuDoubleTapEnabledSwitchBtn != null) {
                            mImuDoubleTapEnabledSwitchBtn.setChecked(1 == systemConfig.getImuDoubleTapEnabled());
                        }
                    }
                } catch (Exception e) {
                    e.printStackTrace();
                } finally {
                    isApplyingSystemConfigToUi = false;
                    // 如果在本次请求期间又有新的刷新需求（例如用户连续点开关、服务回调触发等），合并为一次刷新
                    if (systemConfigRefreshPending) {
                        LogUtil.i("[DeviceConfigH6Dbg] getSystemConfig success finished, schedule follow-up refresh");
                        systemConfigRefreshPending = false;
                        requestGetSystemConfig(SYSTEM_CONFIG_REFRESH_DEBOUNCE_MS);
                    }
                }
            }

            @Override
            public void onError(int code, String msg) {
                LogUtil.i("getSystemConfig onError code=" + code + ", msg=" + msg);
                systemConfigRequestInFlight = false;
                systemConfigRefreshPending = false;
                LogUtil.i("[DeviceConfigH6Dbg] getSystemConfig onError code=" + code + ", msg=" + msg);
                // 超时/失败走统一的重试入口，避免到处散落延迟逻辑
                requestGetSystemConfig(SYSTEM_CONFIG_RETRY_DELAY_MS);
            }
        });
    }

    private void getBrightness() {
        DeviceManager.getInstance().requestGetBrightness(null);
    }

    private void setBrightness(int brightness) {
        DeviceManager.getInstance().requestSetBrightness(clampBrightness(brightness), null);
    }

    private void applyBrightnessToUi(int brightness) {
        int clamped = clampBrightness(brightness);
        if (mBrightnessSkb != null) {
            mBrightnessSkb.setProgress(clamped);
        }
        if (mBrightnessTv != null) {
            mBrightnessTv.setText(String.valueOf(clamped));
        }
    }

    private void applyDisplayDistanceLevelToUi(int displayDistanceLevel) {
        if (mDisplayDistanceLevelTv == null) {
            return;
        }
        String[] titles = getResources().getStringArray(R.array.display_distance_level_title);
        int[] keys = getResources().getIntArray(R.array.display_distance_level_key);
        for (int i = 0; i < titles.length && i < keys.length; i++) {
            if (keys[i] == displayDistanceLevel) {
                mDisplayDistanceLevelTv.setText(titles[i]);
                return;
            }
        }
    }

    private static int clampBrightness(int brightness) {
        if (brightness < BRIGHTNESS_MIN) {
            return BRIGHTNESS_MIN;
        }
        if (brightness > BRIGHTNESS_MAX) {
            return BRIGHTNESS_MAX;
        }
        return brightness;
    }

    private void decreaseBrightness() {
        int current = clampBrightness(mBrightnessSkb.getProgress());
        int target = current - 1;
        if (target < BRIGHTNESS_MIN) {
            return;
        }
        setBrightness(target);
        applyBrightnessToUi(target);
    }

    private void increaseBrightness() {
        int current = clampBrightness(mBrightnessSkb.getProgress());
        int target = current + 1;
        if (target > BRIGHTNESS_MAX) {
            return;
        }
        setBrightness(target);
        applyBrightnessToUi(target);
    }

    private void setAutoBrightnessEnabled(boolean isChecked) {
        DeviceManager.getInstance().requestSetAutoBrightnessEnabled(isChecked ? VNConstant.EnableState.ENABLED : VNConstant.EnableState.DISABLED, null);
        requestGetSystemConfig(SYSTEM_CONFIG_REFRESH_DEBOUNCE_MS);
    }

    private void setDeviceNotificationEnabled(boolean isChecked) {
        DeviceManager.getInstance().requestSetNotificationEnabled(isChecked ? VNConstant.EnableState.ENABLED : VNConstant.EnableState.DISABLED, null);
        requestGetSystemConfig(SYSTEM_CONFIG_REFRESH_DEBOUNCE_MS);
    }

    private void setWearDetectionEnabled(boolean isChecked) {
        DeviceManager.getInstance().requestSetWearDetectionEnabled(isChecked ? VNConstant.EnableState.ENABLED : VNConstant.EnableState.DISABLED, null);
        requestGetSystemConfig(SYSTEM_CONFIG_REFRESH_DEBOUNCE_MS);
    }

    private void setKeywordSpottingEnabled(boolean isChecked) {
        DeviceManager.getInstance().requestSetKeywordSpottingEnabled(
                isChecked ? VNConstant.EnableState.ENABLED : VNConstant.EnableState.DISABLED,
                null
        );
        requestGetSystemConfig(SYSTEM_CONFIG_REFRESH_DEBOUNCE_MS);
    }

    private HeadGestureConfig buildHeadGestureConfig(Boolean upEnabledOverride, Boolean downEnabledOverride) {
        HeadGestureConfig cfg = new HeadGestureConfig();
        boolean upEnabled = upEnabledOverride != null
                ? upEnabledOverride
                : (mHeadGestureUpEnabledSwitchBtn != null && mHeadGestureUpEnabledSwitchBtn.isChecked());
        boolean downEnabled = downEnabledOverride != null
                ? downEnabledOverride
                : (mHeadGestureDownEnabledSwitchBtn != null && mHeadGestureDownEnabledSwitchBtn.isChecked());

        cfg.setUpEnabled(upEnabled ? 1 : 0);
        cfg.setDownEnabled(downEnabled ? 1 : 0);
        cfg.setUpDeg(mHeadGestureUpDeg);
        cfg.setDownDeg(mHeadGestureDownDeg);
        cfg.setBaseDeg(mHeadGestureBaseDeg);
        return cfg;
    }

    private void setHeadGestureUpEnabled(final boolean enabled, final boolean fromUserToggle) {
        HeadGestureConfig cfg = buildHeadGestureConfig(enabled, null);
        DeviceManager.getInstance().requestSetHeadGestureConfig(cfg, new VNCommonCallBack<Void>() {
            @Override
            public void onDelivered() {
            }

            @Override
            public void onSuccess(Void unused) {
                requestGetSystemConfig(SYSTEM_CONFIG_REFRESH_DEBOUNCE_MS);
            }

            @Override
            public void onError(int code, String msg) {
                if (fromUserToggle) {
                    ToastUtil.toast(getApplicationContext(), msg);
                    if (mHeadGestureUpEnabledSwitchBtn != null) {
                        isApplyingSystemConfigToUi = true;
                        mHeadGestureUpEnabledSwitchBtn.setChecked(!enabled);
                        isApplyingSystemConfigToUi = false;
                    }
                }
            }
        });
    }

    private void setHeadGestureDownEnabled(final boolean enabled, final boolean fromUserToggle) {
        HeadGestureConfig cfg = buildHeadGestureConfig(null, enabled);
        DeviceManager.getInstance().requestSetHeadGestureConfig(cfg, new VNCommonCallBack<Void>() {
            @Override
            public void onDelivered() {
            }

            @Override
            public void onSuccess(Void unused) {
                requestGetSystemConfig(SYSTEM_CONFIG_REFRESH_DEBOUNCE_MS);
            }

            @Override
            public void onError(int code, String msg) {
                if (fromUserToggle) {
                    ToastUtil.toast(getApplicationContext(), msg);
                    if (mHeadGestureDownEnabledSwitchBtn != null) {
                        isApplyingSystemConfigToUi = true;
                        mHeadGestureDownEnabledSwitchBtn.setChecked(!enabled);
                        isApplyingSystemConfigToUi = false;
                    }
                }
            }
        });
    }

    private void setTouchpadEnabled(boolean isChecked) {
        DeviceManager.getInstance().requestSetTouchpadEnabled(isChecked ? VNConstant.EnableState.ENABLED : VNConstant.EnableState.DISABLED, null);
        requestGetSystemConfig(SYSTEM_CONFIG_REFRESH_DEBOUNCE_MS);
    }

    private void setIdleDetectionEnabled(boolean isChecked) {
        DeviceManager.getInstance().requestSetIdleDetectionEnabled(isChecked ? VNConstant.EnableState.ENABLED : VNConstant.EnableState.DISABLED, null);
        requestGetSystemConfig(SYSTEM_CONFIG_REFRESH_DEBOUNCE_MS);
    }

    private void setImuDoubleTapEnabled(boolean isChecked) {
        DeviceManager.getInstance().requestSetImuDoubleTapEnabled(isChecked ? VNConstant.EnableState.ENABLED : VNConstant.EnableState.DISABLED, null);
        requestGetSystemConfig(SYSTEM_CONFIG_REFRESH_DEBOUNCE_MS);
    }

    private void showHeadGestureAngleDialog() {
        if (!DeviceManager.getInstance().isDeviceConnected()) {
            ToastUtil.toast(getApplicationContext(), R.string.tips_no_device_connected);
            return;
        }

        final int upMin = 30;
        final int upMax = 60;
        final int downMin = 20;
        final int downMax = 40;

        int padding = dp(20);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(padding, padding, padding, padding);

        LinearLayout previewRow = new LinearLayout(this);
        previewRow.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams previewRowLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                dp(260)
        );
        previewRow.setLayoutParams(previewRowLp);

        HeadGestureAvatarView upPreview = new HeadGestureAvatarView(this);
        upPreview.setFanDirection(true);
        upPreview.setAllowedRangeDegrees(upMin, upMax);
        upPreview.setPitchDegrees(clampInt(mHeadGestureUpDeg, upMin, upMax), false);
        LinearLayout.LayoutParams upPreviewLp = new LinearLayout.LayoutParams(
                0,
                ViewGroup.LayoutParams.MATCH_PARENT,
                1f
        );
        previewRow.addView(upPreview, upPreviewLp);

        HeadGestureAvatarView downPreview = new HeadGestureAvatarView(this);
        downPreview.setFanDirection(true);
        downPreview.setAllowedRangeDegrees(-downMax, -downMin);
        downPreview.setPitchDegrees(-clampInt(mHeadGestureDownDeg, downMin, downMax), false);
        LinearLayout.LayoutParams downPreviewLp = new LinearLayout.LayoutParams(
                0,
                ViewGroup.LayoutParams.MATCH_PARENT,
                1f
        );
        downPreviewLp.leftMargin = dp(12);
        previewRow.addView(downPreview, downPreviewLp);

        root.addView(previewRow);

        LinearLayout controlsRow = new LinearLayout(this);
        controlsRow.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams controlsRowLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
        );
        controlsRowLp.topMargin = dp(10);
        controlsRow.setLayoutParams(controlsRowLp);

        LinearLayout upCol = new LinearLayout(this);
        upCol.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams upColLp = new LinearLayout.LayoutParams(
                0,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                1f
        );
        upCol.setLayoutParams(upColLp);

        TextView upLabel = new TextView(this);
        int upInit = clampInt(mHeadGestureUpDeg, upMin, upMax);
        upLabel.setText("抬头阈值：+" + upInit + "°");
        upCol.addView(upLabel);

        SeekBar upSeek = new SeekBar(this);
        upSeek.setMax(upMax - upMin);
        upSeek.setProgress(upInit - upMin);
        upCol.addView(upSeek, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
        ));

        LinearLayout downCol = new LinearLayout(this);
        downCol.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams downColLp = new LinearLayout.LayoutParams(
                0,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                1f
        );
        downColLp.leftMargin = dp(12);
        downCol.setLayoutParams(downColLp);

        TextView downLabel = new TextView(this);
        int downInit = clampInt(mHeadGestureDownDeg, downMin, downMax);
        downLabel.setText("低头阈值：-" + downInit + "°");
        downCol.addView(downLabel);

        SeekBar downSeek = new SeekBar(this);
        downSeek.setMax(downMax - downMin);
        downSeek.setProgress(downInit - downMin);
        downCol.addView(downSeek, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
        ));

        controlsRow.addView(upCol);
        controlsRow.addView(downCol);
        root.addView(controlsRow);

        upSeek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                int v = clampInt(progress + upMin, upMin, upMax);
                upLabel.setText("抬头阈值：+" + v + "°");
                if (fromUser) {
                    upPreview.setPitchDegrees(v, true);
                }
            }

            @Override
            public void onStartTrackingTouch(SeekBar seekBar) {
            }

            @Override
            public void onStopTrackingTouch(SeekBar seekBar) {
            }
        });

        downSeek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                int v = clampInt(progress + downMin, downMin, downMax);
                downLabel.setText("低头阈值：-" + v + "°");
                if (fromUser) {
                    downPreview.setPitchDegrees(-v, true);
                }
            }

            @Override
            public void onStartTrackingTouch(SeekBar seekBar) {
            }

            @Override
            public void onStopTrackingTouch(SeekBar seekBar) {
            }
        });

        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("头势识别角度")
                .setView(root)
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(android.R.string.ok, (d, which) -> {
                    int upDeg = clampInt(upSeek.getProgress() + upMin, upMin, upMax);
                    int downDeg = clampInt(downSeek.getProgress() + downMin, downMin, downMax);
                    applyHeadGestureAngles(upDeg, downDeg);
                })
                .create();
        dialog.show();
    }

    private void applyHeadGestureAngles(int upDeg, int downDeg) {
        mHeadGestureUpDeg = clampInt(upDeg, 30, 60);
        mHeadGestureDownDeg = clampInt(downDeg, 20, 40);

        HeadGestureConfig cfg = buildHeadGestureConfig(null, null);

        DeviceManager.getInstance().requestSetHeadGestureConfig(cfg, new VNCommonCallBack<Void>() {
            @Override
            public void onDelivered() {
            }

            @Override
            public void onSuccess(Void unused) {
                requestGetSystemConfig(SYSTEM_CONFIG_REFRESH_DEBOUNCE_MS);
            }

            @Override
            public void onError(int code, String msg) {
                ToastUtil.toast(getApplicationContext(), msg);
            }
        });
    }

    private int dp(int v) {
        return (int) (getResources().getDisplayMetrics().density * v + 0.5f);
    }

    private static int clampInt(int v, int min, int max) {
        return Math.max(min, Math.min(max, v));
    }

    private void getRowSpace() {
        // TODO
    }

    private void setRowSpace(int rowSpace) {
        // TODO
    }

    private void toHomeMenuConfig() {
        Intent homeMenuIntent = new Intent();
        homeMenuIntent.setClass(this, HomeMenuActivity.class);
        startActivity(homeMenuIntent);
    }

    private void toPrompterLegacyAct() {
        Intent prompterLegacyIntent = new Intent(this, PrompterLegacyActivity.class);
        startActivity(prompterLegacyIntent);
    }

    private void toRemoteAudioTestAct() {
        Intent remoteAudioTestIntent = new Intent(this, RemoteAudioTestActivity.class);
        startActivity(remoteAudioTestIntent);
    }

    private void toFusionTestAct() {
        Intent fusionTestIntent = new Intent(this, FusionTestActivity.class);
        startActivity(fusionTestIntent);
    }

    private DeviceManager.DeviceServiceListener serviceListener = new DeviceManager.DeviceServiceListener() {
        @Override
        public void onStateChanged(int sysState) {
            updateDeviceState();
        }
    };

    private DeviceManager.DeviceStatusListener statusListener = new DeviceManager.DeviceStatusListener() {
        @Override
        public void onSysStateChanged(int sysState) {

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
        public void onBrightnessChanged(int brightness) {
            LogUtil.i("[DeviceConfigH6Dbg] onBrightnessChanged brightness=" + brightness);
            runOnUiThread(() -> applyBrightnessToUi(brightness));
        }

        @Override
        public void onViewChanged(int venusView) {

        }

        @Override
        public void onResourceErr() {

        }
    };

    private void showAutoSleepConfigDialog() {
        String autoSleepStr = mAutoSleepTv.getText().toString();
        int autoSleepKey = 0; // 默认值为0（Never）
        for (int i = 0; i < AUTO_SLEEP_CONFIG_TITLE.length; i++) {
            if (AUTO_SLEEP_CONFIG_TITLE[i].equals(autoSleepStr)) {
                autoSleepKey = AUTO_SLEEP_CONFIG_KEY[i];
                break;
            }
        }

        AutoSleepConfigFragment autoSleepConfigFragment = new AutoSleepConfigFragment(autoSleepKey);
        autoSleepConfigFragment.setListener(new AutoSleepConfigFragment.Listener() {
            @Override
            public void onDestroyView() {
                requestGetSystemConfig(0L);
            }
        });
        autoSleepConfigFragment.show(getSupportFragmentManager(), "autoSleepConfig");
    }

    private void showAutoPoweroffConfigDialog() {
        String autoPoweroffStr = mAutoPoweroffTv.getText().toString();
        int autoPoweroffKey = 0; // 默认值为0（Never）
        for (int i = 0; i < AUTO_POWEROFF_CONFIG_TITLE.length; i++) {
            if (AUTO_POWEROFF_CONFIG_TITLE[i].equals(autoPoweroffStr)) {
                autoPoweroffKey = AUTO_POWEROFF_CONFIG_KEY[i];
                break;
            }
        }

        AutoPoweroffConfigFragment autoPoweroffConfigFragment = new AutoPoweroffConfigFragment(autoPoweroffKey);
        autoPoweroffConfigFragment.setListener(new AutoPoweroffConfigFragment.Listener() {
            @Override
            public void onDestroyView() {
                requestGetSystemConfig(0L);
            }
        });
        autoPoweroffConfigFragment.show(getSupportFragmentManager(), "autoPoweroffConfig");
    }

    private void showFactoryResetConfirmDialog() {
        if (!DeviceManager.getInstance().isDeviceConnected()) {
            ToastUtil.toast(getApplicationContext(), R.string.tips_no_device_connected);
            return;
        }

        AlertDialog.Builder builder = new AlertDialog.Builder(this);
        builder.setTitle(R.string.dialog_title_factory_reset);
        builder.setMessage(R.string.dialog_message_factory_reset);
        builder.setNegativeButton(R.string.btn_cancel, null);
        builder.setPositiveButton(R.string.btn_sure, (dialog, which) -> requestFactoryReset());
        AlertDialog alertDialog = builder.create();
        alertDialog.show();
        if (alertDialog.getWindow() != null) {
            WindowManager.LayoutParams lp = alertDialog.getWindow().getAttributes();
            lp.width = getWindowManager().getDefaultDisplay().getWidth() / 10 * 8;
            alertDialog.getWindow().setAttributes(lp);
        }
    }

    private void requestFactoryReset() {
        if (factoryResetRequestInFlight) {
            return;
        }
        if (!DeviceManager.getInstance().isDeviceConnected()) {
            ToastUtil.toast(getApplicationContext(), R.string.tips_no_device_connected);
            return;
        }

        factoryResetRequestInFlight = true;
        DeviceManager.getInstance().requestFactoryReset(new VNCommonCallBack<Void>() {
            @Override
            public void onDelivered() {
                factoryResetRequestInFlight = false;
                ToastUtil.toast(getApplicationContext(), R.string.toast_factory_reset_sent);
                completeFactoryResetAndExit();
            }

            @Override
            public void onSuccess(Void unused) {
            }

            @Override
            public void onError(int code, String msg) {
                factoryResetRequestInFlight = false;
                ToastUtil.toast(getApplicationContext(),
                        msg == null || msg.trim().isEmpty() ? getString(R.string.tips_remote_config_sync_failed) : msg);
            }
        });
    }

    private void completeFactoryResetAndExit() {
        VNCommon.disconnect();
        DeviceManager.getInstance().removeBoundDevice();
        finish();
    }

    // 分型号配置项支持：根据绑定设备型号（H3/H6 等）控制各配置项的显示与可用性
    private static final String FEATURE_BRIGHTNESS = "brightness";
    private static final String FEATURE_AUTO_BRIGHTNESS = "auto_brightness";
    private static final String FEATURE_LANGUAGE = "language";
    private static final String FEATURE_DEVICE_NOTIFICATION = "device_notification";
    private static final String FEATURE_TOUCHPAD = "touchpad";
    private static final String FEATURE_HEAD_GESTURE = "head_gesture";
    private static final String FEATURE_KEYWORD_SPOTTING = "keyword_spotting";
    private static final String FEATURE_IDLE_DETECTION = "idle_detection";
    private static final String FEATURE_IMU_DOUBLE_TAP = "imu_double_tap";
    private static final String FEATURE_AUTO_SLEEP = "auto_sleep";
    private static final String FEATURE_AUTO_POWEROFF = "auto_poweroff";
    private static final String FEATURE_DISPLAY_DISTANCE = "display_distance";
    private static final String FEATURE_WEAR_DETECTION = "wear_detection";
    private static final String FEATURE_HOME_MENUS = "home_menus";
    private static final String FEATURE_FACTORY_RESET = "factory_reset";

    private static final Set<String> FEATURES_VISIBLE_ON_H3 = Collections.unmodifiableSet(new HashSet<>(Arrays.asList(
            FEATURE_BRIGHTNESS,
            FEATURE_AUTO_BRIGHTNESS,
            FEATURE_LANGUAGE,
            FEATURE_DEVICE_NOTIFICATION,
            FEATURE_TOUCHPAD,
            FEATURE_IDLE_DETECTION,
            FEATURE_AUTO_SLEEP,
            FEATURE_AUTO_POWEROFF
    )));

    private static final Set<String> FEATURES_VISIBLE_ON_H6 = Collections.unmodifiableSet(new HashSet<>(Arrays.asList(
            FEATURE_BRIGHTNESS,
            FEATURE_AUTO_BRIGHTNESS,
            FEATURE_LANGUAGE,
            FEATURE_DEVICE_NOTIFICATION,
            FEATURE_TOUCHPAD,
            FEATURE_HEAD_GESTURE,
            FEATURE_KEYWORD_SPOTTING,
            FEATURE_IDLE_DETECTION,
            FEATURE_IMU_DOUBLE_TAP,
            FEATURE_AUTO_SLEEP,
            FEATURE_DISPLAY_DISTANCE,
            FEATURE_WEAR_DETECTION,
            FEATURE_FACTORY_RESET
    )));

    private void applyFeatureVisibility() {
        int model = DeviceManager.getInstance().getBoundDeviceModel();
        Set<String> allowed = getAllowedFeaturesForModel(model);

        setVisible(mBrightnessRl, allowed.contains(FEATURE_BRIGHTNESS));
        setVisible(mAutoBrightnessRl, allowed.contains(FEATURE_AUTO_BRIGHTNESS));
        setVisible(mLanguageRl, allowed.contains(FEATURE_LANGUAGE));

        setVisible(mDeviceNotificationRl, allowed.contains(FEATURE_DEVICE_NOTIFICATION));
        setVisible(mTouchpadRl, allowed.contains(FEATURE_TOUCHPAD));
        setVisible(mHeadGestureRl, TestModeGate.isEnabled() && allowed.contains(FEATURE_HEAD_GESTURE));
        setVisible(mBrightnessDebugContainer, TestModeGate.isEnabled() && allowed.contains(FEATURE_BRIGHTNESS));
        setVisible(mKeywordSpottingRl, allowed.contains(FEATURE_KEYWORD_SPOTTING));
        setVisible(mIdleDetectionRl, TestModeGate.isEnabled() && allowed.contains(FEATURE_IDLE_DETECTION));
        setVisible(mImuDoubleTapRl, TestModeGate.isEnabled() && allowed.contains(FEATURE_IMU_DOUBLE_TAP));
        setVisible(mAutoSleepRl, allowed.contains(FEATURE_AUTO_SLEEP));
        setVisible(mAutoPoweroffRl, allowed.contains(FEATURE_AUTO_POWEROFF));

        setVisible(mDisplayDistanceLevelRl, allowed.contains(FEATURE_DISPLAY_DISTANCE));
        setVisible(mWearDetectionRl, allowed.contains(FEATURE_WEAR_DETECTION));
        setVisible(mMenuRl, allowed.contains(FEATURE_HOME_MENUS));
        setVisible(mFactoryResetRl, allowed.contains(FEATURE_FACTORY_RESET));
        setVisible(mMaintenanceContainer, allowed.contains(FEATURE_FACTORY_RESET));
    }

    private static Set<String> getAllowedFeaturesForModel(int model) {
        if (model == Constants.DEVICE_MODEL_H6) {
            return FEATURES_VISIBLE_ON_H6;
        }
        if (model == Constants.DEVICE_MODEL_H3) {
            return FEATURES_VISIBLE_ON_H3;
        }
        return Collections.emptySet();
    }

    private static void setVisible(View v, boolean visible) {
        if (v == null) {
            return;
        }
        v.setVisibility(visible ? View.VISIBLE : View.GONE);
    }
}
