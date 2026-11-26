package com.jueyuantech.glasses;

import androidx.appcompat.app.AppCompatActivity;

import android.app.AlertDialog;
import android.content.Intent;
import android.os.Build;
import android.os.Bundle;
import android.view.View;
import android.view.WindowManager;
import android.widget.ImageView;
import android.widget.RelativeLayout;
import android.widget.TextView;

import com.jueyuantech.glasses.bean.MemberProfile;
import com.jueyuantech.glasses.common.Constants;
import com.jueyuantech.glasses.common.UserPromptHelper;
import com.jueyuantech.glasses.device.DeviceManager;
import com.jueyuantech.glasses.login.PhoneNumberLoginActivity;
import com.jueyuantech.glasses.permission.BackgroundPermissionActivity;
import com.jueyuantech.glasses.permission.NormalPermissionActivity;
import com.jueyuantech.glasses.util.MmkvUtil;
import com.jueyuantech.glasses.util.ToastUtil;

public class ProfileActivity extends AppCompatActivity implements View.OnClickListener {

    private ImageView mBackIv;
    private TextView mUserNameTv;
    private View mDevicesUpdateDotView;
    private View mAboutUpdateDotView;
    private RelativeLayout mAccountContainerRl;
    private RelativeLayout mDevicesContainerRl;
    private RelativeLayout mPermissionContainerRl;
    private RelativeLayout mBackgroundPermissionContainerRl;
    private RelativeLayout mNightModeContainerRl;
    private TextView mNightModeTv;
    private RelativeLayout mGuideContainerRl;
    private RelativeLayout mFeedbackContainerRl;
    private RelativeLayout mAboutContainerRl;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_profile);

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            getWindow().addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS);
            getWindow().clearFlags(WindowManager.LayoutParams.FLAG_TRANSLUCENT_STATUS);
            getWindow().setStatusBarColor(getColor(R.color.bg_main_gradient_start));
        }

        mBackIv = findViewById(R.id.iv_back);
        mBackIv.setOnClickListener(this);

        mUserNameTv = findViewById(R.id.tv_user_name);
        mUserNameTv.setOnClickListener(this);
        mAboutContainerRl = findViewById(R.id.rl_container_about);
        mAboutContainerRl.setOnClickListener(this);
        mDevicesContainerRl = findViewById(R.id.rl_container_devices);
        mDevicesContainerRl.setOnClickListener(this);
        mDevicesUpdateDotView = findViewById(R.id.view_devices_update_dot);
        mAboutUpdateDotView = findViewById(R.id.view_about_update_dot);
        mPermissionContainerRl = findViewById(R.id.rl_container_permission);
        mPermissionContainerRl.setOnClickListener(this);
        mBackgroundPermissionContainerRl = findViewById(R.id.rl_container_background_permission);
        mBackgroundPermissionContainerRl.setOnClickListener(this);
        mNightModeContainerRl = findViewById(R.id.rl_container_night_mode);
        mNightModeContainerRl.setOnClickListener(this);
        mNightModeTv = findViewById(R.id.tv_night_mode);
        mGuideContainerRl = findViewById(R.id.rl_container_guide);
        mGuideContainerRl.setOnClickListener(this);
        mFeedbackContainerRl = findViewById(R.id.rl_container_feedback);
        mFeedbackContainerRl.setOnClickListener(this);
        mAccountContainerRl = findViewById(R.id.rl_container_account);
        mAccountContainerRl.setOnClickListener(this);
    }

    @Override
    public void onResume() {
        super.onResume();

        if (UserManager.getInstance().isLoggedIn()) {
            MemberProfile profile = UserManager.getInstance().loadMemberProfile();
            mUserNameTv.setText(profile == null ? "" : profile.getDisplayNumber());
        } else {
            mUserNameTv.setText(R.string.label_not_logged_in);
        }

        if (mDevicesUpdateDotView != null) {
            mDevicesUpdateDotView.setVisibility(
                    FirmwareUpdateNoticeManager.hasNewVersionForCurrentDevice()
                            ? View.VISIBLE : View.GONE);
        }

        refreshNightModeTitle();
    }

    @Override
    public void onClick(View v) {
        switch (v.getId()) {
            case R.id.iv_back:
                onBackPressed();
                break;
            case R.id.tv_user_name:
            case R.id.rl_container_account:
                if (UserManager.getInstance().isLoggedIn()) {
                    toAccountAct();
                } else {
                    toPhoneNumberLoginAct();
                }
                break;
            case R.id.rl_container_devices:
                toDevicesAct();
                break;
            case R.id.rl_container_permission:
                toPermissionAct();
                break;
            case R.id.rl_container_background_permission:
                toBackgroundPermissionAct();
                break;
            case R.id.rl_container_night_mode:
                showNightModeDialog();
                break;
            case R.id.rl_container_guide:
                toGuideAct();
                break;
            case R.id.rl_container_feedback:
                if (UserManager.getInstance().isLoggedIn()) {
                    toFeedbackAct();
                } else {
                    ToastUtil.toast(ProfileActivity.this, R.string.label_not_logged_in);
                }
                break;
            case R.id.rl_container_about:
                toAboutAct();
                break;
            default:
        }
    }

    private void toAccountAct() {
        Intent accountIntent = new Intent(this, AccountActivity.class);
        startActivity(accountIntent);
    }

    private void toDevicesAct() {
        if (DeviceManager.getInstance().isBound()) {
            Intent deviceInfoIntent = new Intent(this, DeviceInfoActivity.class);
            startActivity(deviceInfoIntent);
        } else {
            ToastUtil.toast(this, R.string.tips_no_device_bound);
        }
    }

    private void toPhoneNumberLoginAct() {
        Intent phoneNumberLoginIntent = new Intent(this, PhoneNumberLoginActivity.class);
        startActivity(phoneNumberLoginIntent);
    }

    private void toPermissionAct() {
        Intent permissionIntent = new Intent(this, NormalPermissionActivity.class);
        startActivity(permissionIntent);
    }

    private void toBackgroundPermissionAct() {
        Intent backgroundPermissionIntent = new Intent(this, BackgroundPermissionActivity.class);
        startActivity(backgroundPermissionIntent);
    }

    private void refreshNightModeTitle() {
        if (mNightModeTv == null) return;
        String[] titles = getResources().getStringArray(R.array.night_mode_title);
        int cur = (int) MmkvUtil.decode(Constants.MMKV_NIGHT_MODE_KEY, Constants.NIGHT_MODE_DEFAULT);
        int idx;
        switch (cur) {
            case Constants.NIGHT_MODE_NO:  idx = 1; break;
            case Constants.NIGHT_MODE_YES: idx = 2; break;
            case Constants.NIGHT_MODE_FOLLOW_SYSTEM:
            default:                       idx = 0; break;
        }
        if (idx >= 0 && idx < titles.length) {
            mNightModeTv.setText(titles[idx]);
        }
    }

    private void showNightModeDialog() {
        String[] titles = getResources().getStringArray(R.array.night_mode_title);
        int cur = (int) MmkvUtil.decode(Constants.MMKV_NIGHT_MODE_KEY, Constants.NIGHT_MODE_DEFAULT);
        int checkedItem;
        switch (cur) {
            case Constants.NIGHT_MODE_NO:  checkedItem = 1; break;
            case Constants.NIGHT_MODE_YES: checkedItem = 2; break;
            case Constants.NIGHT_MODE_FOLLOW_SYSTEM:
            default:                       checkedItem = 0; break;
        }

        AlertDialog.Builder builder = new AlertDialog.Builder(this);
        builder.setTitle(R.string.title_app_settings_night_mode);
        builder.setSingleChoiceItems(titles, checkedItem, (dialog, which) -> {
            if (which < 0 || which >= titles.length) {
                dialog.dismiss();
                return;
            }
            int mode;
            switch (which) {
                case 1:  mode = Constants.NIGHT_MODE_NO; break;
                case 2:  mode = Constants.NIGHT_MODE_YES; break;
                case 0:
                default: mode = Constants.NIGHT_MODE_FOLLOW_SYSTEM; break;
            }
            MyApplication.setNightMode(mode);
            dialog.dismiss();
            // recreate 当前 Activity，让主题/配置立即生效；
            // onCreate 会重新走 refreshNightModeTitle()，右侧文字自动刷新。
            recreate();
        });
        builder.setNegativeButton(android.R.string.cancel, null);
        AlertDialog dialog = builder.show();
        if (dialog.getWindow() != null) {
            WindowManager.LayoutParams lp = dialog.getWindow().getAttributes();
            lp.width = getWindowManager().getDefaultDisplay().getWidth() / 10 * 8;
            dialog.getWindow().setAttributes(lp);
        }
    }

    private void toGuideAct() {
        if (!UserPromptHelper.ensureNetworkAvailable(this, "profile.guide")) {
            return;
        }
        Intent guideIntent = new Intent(this, GuideActivity.class);
        startActivity(guideIntent);
    }

    private void toFeedbackAct() {
        if (!UserPromptHelper.ensureNetworkAvailable(this, "profile.feedback")) {
            return;
        }
        Intent feedbackIntent = new Intent(this, FeedbackActivity.class);
        startActivity(feedbackIntent);
    }

    private void toAboutAct() {
        Intent aboutIntent = new Intent(this, AboutActivity.class);
        startActivity(aboutIntent);
    }
}
