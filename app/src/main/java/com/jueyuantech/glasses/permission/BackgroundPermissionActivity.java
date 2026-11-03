package com.jueyuantech.glasses.permission;

import androidx.appcompat.app.AppCompatActivity;

import android.os.Build;
import android.os.Bundle;
import android.view.View;
import android.view.WindowManager;
import android.widget.ImageView;
import android.widget.RelativeLayout;

import com.jueyuantech.glasses.R;
import com.jueyuantech.glasses.util.PermissionUtil;

public class BackgroundPermissionActivity extends AppCompatActivity implements View.OnClickListener {

    private ImageView mBackIv;

    private RelativeLayout mPersistentNotificationContainerRl;
    private RelativeLayout mBatteryOptimizationContainerRl;
    private ImageView mGoPersistentNotificationIv;
    private ImageView mGoBatteryOptimizationIv;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_background_permission);

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            getWindow().addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS);
            getWindow().clearFlags(WindowManager.LayoutParams.FLAG_TRANSLUCENT_STATUS);
            getWindow().setStatusBarColor(getColor(R.color.bg_main_gradient_start));
        }

        mBackIv = findViewById(R.id.iv_back);
        mBackIv.setOnClickListener(this);
        mPersistentNotificationContainerRl = findViewById(R.id.rl_container_persistent_notification);
        mPersistentNotificationContainerRl.setOnClickListener(this);
        mBatteryOptimizationContainerRl = findViewById(R.id.rl_container_battery_optimization);
        mBatteryOptimizationContainerRl.setOnClickListener(this);
        mGoPersistentNotificationIv = findViewById(R.id.iv_go_persistent_notification);
        mGoBatteryOptimizationIv = findViewById(R.id.iv_go_battery_optimization);
        updateStatusIndicators();
    }

    @Override
    protected void onResume() {
        super.onResume();
        updateStatusIndicators();
    }

    @Override
    public void onClick(View v) {
        switch (v.getId()) {
            case R.id.iv_back:
                finish();
                break;
            case R.id.rl_container_persistent_notification:
                PermissionUtil.openPush(BackgroundPermissionActivity.this);
                break;
            case R.id.rl_container_battery_optimization:
                PermissionUtil.ignoreBatteryOptimization(BackgroundPermissionActivity.this);
                break;
        }
    }

    private void updateStatusIndicators() {
        if (mGoPersistentNotificationIv != null) {
            boolean enabled = PermissionUtil.isNotificationEnabled(this);
            mGoPersistentNotificationIv.setImageResource(enabled
                    ? R.drawable.baseline_check_circle_24
                    : R.drawable.baseline_arrow_forward_24);
        }

        if (mGoBatteryOptimizationIv != null) {
            boolean unrestricted = PermissionUtil.isBatteryUnrestricted(this);
            mGoBatteryOptimizationIv.setImageResource(unrestricted
                    ? R.drawable.baseline_check_circle_24
                    : R.drawable.baseline_arrow_forward_24);
        }
    }
}
