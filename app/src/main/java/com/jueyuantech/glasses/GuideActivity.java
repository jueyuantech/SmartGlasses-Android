package com.jueyuantech.glasses;

import android.os.Build;
import android.os.Bundle;
import android.view.View;
import android.view.WindowManager;
import android.webkit.WebView;
import android.widget.ImageView;

import androidx.appcompat.app.AppCompatActivity;

import com.jueyuantech.glasses.common.Constants;
import com.jueyuantech.glasses.device.DeviceManager;

public class GuideActivity extends AppCompatActivity implements View.OnClickListener{
    private static final String GUIDE_URL_H3 = "https://www.jueyuantech.com/guide/index-h3.html";
    private static final String GUIDE_URL_H6 = "https://www.jueyuantech.com/guide/index-h6.html";

    private ImageView mBackIv;
    private WebView mContentWv;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_guide);

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            getWindow().addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS);
            getWindow().clearFlags(WindowManager.LayoutParams.FLAG_TRANSLUCENT_STATUS);
            getWindow().setStatusBarColor(getColor(R.color.bg_main_gradient_start));
        }

        mBackIv = findViewById(R.id.iv_back);
        mBackIv.setOnClickListener(this);
        mContentWv = findViewById(R.id.wv_content);

        // TODO backend service

    }

    @Override
    public void onClick(View v) {
        switch (v.getId()) {
            case R.id.iv_back:
                finish();
                break;
        }
    }

    private String getGuideUrl() {
        int deviceModel = DeviceManager.getInstance().getBoundDeviceModel();
        if (deviceModel == Constants.DEVICE_MODEL_H3) {
            return GUIDE_URL_H3;
        }
        return GUIDE_URL_H6;
    }
}
