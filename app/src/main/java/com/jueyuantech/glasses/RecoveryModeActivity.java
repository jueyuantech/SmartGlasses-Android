package com.jueyuantech.glasses;

import android.content.res.AssetManager;
import android.os.Build;
import android.os.Bundle;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.ProgressBar;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;

import com.jueyuantech.glasses.util.LogUtil;
import com.jueyuantech.glasses.util.ToastUtil;
import com.jueyuantech.venussdk.IVNFileUploadTask;
import com.jueyuantech.venussdk.VNCommon;
import com.jueyuantech.venussdk.VNConstant;
import com.jueyuantech.venussdk.listener.VNFileUploadListener;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;

public class RecoveryModeActivity extends AppCompatActivity implements View.OnClickListener {

    private ImageView mBackIv;
    private ImageView mHelpIv;

    public static final String FOLDER_NAME = "VenusRecovery";
    private AssetManager assetManager;
    private File venusRecoveryFolder;

    private Button btnAction;
    private TextView tvStatus;
    private ProgressBar pbProgress;

    private enum RecoveryState {
        IDLE, RUNNING, FAILED
    }

    private RecoveryState mState = RecoveryState.IDLE;
    private int mAutoRetryCount = 0;
    private int mLastProgressBytes = -1;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_recovery_mode);

        assetManager = getAssets();

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            getWindow().addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS);
            getWindow().clearFlags(WindowManager.LayoutParams.FLAG_TRANSLUCENT_STATUS);
            getWindow().setStatusBarColor(getColor(R.color.bg_main_gradient_start));
        }

        mBackIv = findViewById(R.id.iv_back);
        mBackIv.setOnClickListener(this);
        mHelpIv = findViewById(R.id.iv_help);
        mHelpIv.setOnClickListener(this);

        btnAction = findViewById(R.id.btn_action);
        btnAction.setOnClickListener(this);
        tvStatus = findViewById(R.id.tv_status);
        pbProgress = findViewById(R.id.pb_progress);

        venusRecoveryFolder = getExternalFilesDir(FOLDER_NAME);
        loadFromAsset();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        if (vnFileUploadTask != null) {
            vnFileUploadTask.cancel();
        }
    }

    @Override
    public void onClick(View view) {
        switch (view.getId()) {
            case R.id.iv_back:
                onBackPressed();
                break;
            case R.id.btn_action:
                switch (mState) {
                    case IDLE:
                        recovery();
                        break;
                    case FAILED:
                        if (vnFileUploadTask != null) {
                            mState = RecoveryState.RUNNING;
                            btnAction.setText("Stop");
                            tvStatus.setText("Recovering...");
                            vnFileUploadTask.retry();
                        } else {
                            recovery();
                        }
                        break;
                    case RUNNING:
                        if (vnFileUploadTask != null) {
                            vnFileUploadTask.cancel();
                        } 
                        mState = RecoveryState.IDLE;
                        btnAction.setText("Start");
                        tvStatus.setText("Stopped");
                        break;
                }
                break;
        }
    }

    private void loadFromAsset() {
        try {
            File file = new File(venusRecoveryFolder, "font.ttf");
            file.createNewFile();

            InputStream inputStream = assetManager.open(FOLDER_NAME + File.separator + "recovery.bin");
            FileOutputStream outputStream = new FileOutputStream(file);
            byte[] buffer = new byte[1024];
            int read;
            while ((read = inputStream.read(buffer)) != -1) {
                outputStream.write(buffer, 0, read);
            }
            outputStream.flush();
            outputStream.close();
            inputStream.close();

            ToastUtil.toast(getApplicationContext(), "Loaded");
        } catch (IOException e) {
            e.printStackTrace();
            ToastUtil.toast(getApplicationContext(), "Load Err");
        }
    }

    private IVNFileUploadTask vnFileUploadTask;

    private void recovery() {
        File recoveryFile = new File(venusRecoveryFolder, "font.ttf");
        if (recoveryFile == null || !recoveryFile.exists()) {
            ToastUtil.toast(this, "Local file missing, cannot upload");
            return;
        }

        mState = RecoveryState.RUNNING;
        mAutoRetryCount = 0;
        mLastProgressBytes = -1;
        btnAction.setText("Stop");
        tvStatus.setText("Recovering...");
        pbProgress.setProgress(0);

        vnFileUploadTask = VNCommon.createFileTransferTask();
        vnFileUploadTask.init(recoveryFile, VNConstant.VNFile.Type.FONT, new VNFileUploadListener() {
            @Override
            public void onError(int i, String s) {
                LogUtil.i("i " + i + " s " + s);
                runOnUiThread(() -> {
                    if (mState != RecoveryState.RUNNING) return; // Ignore if stopped

                    if (mAutoRetryCount < 3) {
                        mAutoRetryCount++;
                        tvStatus.setText("Retrying... (" + mAutoRetryCount + ")");
                        vnFileUploadTask.retry();
                        return;
                    }

                    mState = RecoveryState.FAILED;
                    btnAction.setText("Retry");
                    tvStatus.setText("Failed: " + s);
                });
            }

            @Override
            public void onComplete() {
                runOnUiThread(() -> {
                    if (mState != RecoveryState.RUNNING) return;
                    mState = RecoveryState.IDLE;
                    btnAction.setText("Start");
                    tvStatus.setText("Success");
                    pbProgress.setProgress(100);
                    ToastUtil.toast(RecoveryModeActivity.this, "Finish");
                    finish();
                });
            }

            @Override
            public void onProgress(int cur, int total) {
                LogUtil.i(cur + "/" + total);
                runOnUiThread(() -> {
                    if (mState != RecoveryState.RUNNING) return;

                    if (cur != mLastProgressBytes) {
                        mLastProgressBytes = cur;
                        mAutoRetryCount = 0;
                    }

                    int progress = (int) (((float) cur / total) * 100);
                    pbProgress.setProgress(progress);
                    tvStatus.setText("Recovering... " + progress + "%");
                });
            }
        });
        vnFileUploadTask.start();
    }
}
