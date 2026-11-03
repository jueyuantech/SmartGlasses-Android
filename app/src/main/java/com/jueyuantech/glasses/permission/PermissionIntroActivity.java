package com.jueyuantech.glasses.permission;

import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.view.View;
import android.view.WindowManager;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;

import com.bumptech.glide.Glide;
import com.jueyuantech.glasses.R;

public class PermissionIntroActivity extends AppCompatActivity implements View.OnClickListener {

    public static final String EXTRA_PERMISSION_TYPE = "extra_permission_type";

    public static final int TYPE_NOTIFICATION_ACCESS = 1;
    public static final int TYPE_LOCATION = 2;

    private ImageView mBackIv;
    private TextView mPermissionTitleTv;
    private TextView mPermissionContentTv;
    private ImageView mGifIv;
    private TextView mGoSettingBtn;

    private int mPermissionType = -1;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_permission_intro);

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            getWindow().addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS);
            getWindow().clearFlags(WindowManager.LayoutParams.FLAG_TRANSLUCENT_STATUS);
            getWindow().setStatusBarColor(getColor(R.color.bg_main_gradient_start));
        }

        parseIntent();
        initViews();
        bindContent();
    }

    private void parseIntent() {
        Intent intent = getIntent();
        if (intent != null) {
            mPermissionType = intent.getIntExtra(EXTRA_PERMISSION_TYPE, -1);
        }
    }

    private void initViews() {
        mBackIv = findViewById(R.id.iv_back);
        mBackIv.setOnClickListener(this);

        mPermissionTitleTv = findViewById(R.id.tv_permission_title);
        mPermissionContentTv = findViewById(R.id.tv_permission_content);
        mGifIv = findViewById(R.id.iv_gif_guide);
        mGoSettingBtn = findViewById(R.id.btn_go_setting);
        mGoSettingBtn.setOnClickListener(this);
    }

    private void bindContent() {
        int titleRes;
        int contentRes;
        String gifAssetPath;

        switch (mPermissionType) {
            case TYPE_NOTIFICATION_ACCESS:
                titleRes = R.string.permission_dialog_notification_title;
                contentRes = R.string.permission_dialog_notification_content;
                gifAssetPath = "file:///android_asset/PermissionGuide/notification_read.gif";
                break;
            case TYPE_LOCATION:
                titleRes = R.string.permission_dialog_map_title;
                contentRes = R.string.permission_dialog_map_content;
                gifAssetPath = "file:///android_asset/PermissionGuide/location_fine.gif";
                break;
            default:
                finish();
                return;
        }

        mPermissionTitleTv.setText(titleRes);
        mPermissionContentTv.setText(contentRes);

        Glide.with(this)
                .asGif()
                .load(gifAssetPath)
                .into(mGifIv);
    }

    @Override
    public void onClick(View v) {
        switch (v.getId()) {
            case R.id.iv_back:
                finish();
                break;
            case R.id.btn_go_setting:
                handleGoSetting();
                break;
            default:
        }
    }

    private void handleGoSetting() {
        switch (mPermissionType) {
            case TYPE_NOTIFICATION_ACCESS:
                openNotificationListenSettings();
                break;
            case TYPE_LOCATION:
                openAppDetailsSettings();
                break;
            default:
        }
        finish();
    }

    private void openNotificationListenSettings() {
        try {
            Intent intent;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP_MR1) {
                intent = new Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS);
            } else {
                intent = new Intent("android.settings.ACTION_NOTIFICATION_LISTENER_SETTINGS");
            }
            startActivity(intent);
        } catch (Exception e) {
            e.printStackTrace();
        }
    }

    private void openAppDetailsSettings() {
        try {
            Intent intent = new Intent();
            intent.setAction(Settings.ACTION_APPLICATION_DETAILS_SETTINGS);
            Uri uri = Uri.fromParts("package", getPackageName(), null);
            intent.setData(uri);
            startActivity(intent);
        } catch (Exception e) {
            e.printStackTrace();
        }
    }
}
