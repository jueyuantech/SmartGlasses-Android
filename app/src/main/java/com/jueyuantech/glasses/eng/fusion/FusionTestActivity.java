package com.jueyuantech.glasses.eng.fusion;

import android.os.Build;
import android.os.Bundle;
import android.util.Log;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;

import com.google.gson.Gson;
import com.jueyuantech.glasses.R;
import com.jueyuantech.glasses.common.Constants;
import com.jueyuantech.glasses.device.DeviceManager;
import com.jueyuantech.glasses.util.LogUtil;
import com.jueyuantech.venussdk.IVNApp;
import com.jueyuantech.venussdk.VNCommon;
import com.jueyuantech.venussdk.VNConstant;
import com.jueyuantech.venussdk.cb.VNAppCallBack;
import com.jueyuantech.venussdk.cb.VNCommonCallBack;
import com.jytekai.floatair.device.api.FloatairApp;
import com.jytekai.floatair.device.api.FloatairAppCallback;
import com.jytekai.floatair.device.api.FloatairAppHandle;
import com.jytekai.floatair.device.api.FloatairRequestCallback;
import com.jytekai.floatair.device.core.runtime.biz.FABizPayload;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.HashMap;
import java.util.Locale;

public class FusionTestActivity extends AppCompatActivity implements View.OnClickListener {

    private static final String TAG = "FusionTestActivity";
    private static final int APP_ID_IMAGE_FUSION = 1001;
    private static final String APP_NAME_IMAGE_FUSION = "imagefusion";
    private static final int APP_REGISTER_BIZ = 1000;
    private static final int APP_REGISTER_CMD = 1;
    private static final String CMD_GET_PARAMS = "getFusionParams";
    private static final String CMD_SET_PARAMS = "setFusionParams";
    private static final int MSG_TYPE_RELIABLE = 0x80;

    private ImageView mBackIv;
    private TextView mTvCallbackLog;
    private TextView mTvParams;
    private TextView mTvLeftXY;
    private TextView mTvRightXY;
    private Button mBtnEnter;
    private Button mBtnExit;
    private Button mBtnGetParams;
    private Button mBtnLeftUp;
    private Button mBtnLeftDown;
    private Button mBtnLeftLeft;
    private Button mBtnLeftRight;
    private Button mBtnRightUp;
    private Button mBtnRightDown;
    private Button mBtnRightLeft;
    private Button mBtnRightRight;
    private SimpleDateFormat mTimeFormat = new SimpleDateFormat("HH:mm:ss", Locale.getDefault());

    private int deviceModel;
    private int vnAppId;
    private IVNApp vnApp;
    private FloatairAppHandle h6AppHandle;
    private int mPacketSeq = 0;
    private boolean mSetParamsPending = false;
    private int mLX = 0;
    private int mLY = 0;
    private int mRX = 0;
    private int mRY = 0;
    private final Gson gson = new Gson();

    private VNAppCallBack vnAppCallBack = new VNAppCallBack() {
        @Override
        public void onMessage(String message) {
            Log.d(TAG, "VNAppCallBack " + message);
            if (deviceModel == Constants.DEVICE_MODEL_H6) {
                return;
            }

            String header = String.format("[%s] H3 message", mTimeFormat.format(new Date()));
            Log.d(TAG, header);
            appendCallbackLog(header);
            appendCallbackLog(message);
        }

    };

    private final FloatairAppCallback h6AppCallback = new FloatairAppCallback() {
        @Override
        public void onPayload(FloatairApp app, FABizPayload payload) {
            int appId = app != null ? app.getId() : -1;
            if (deviceModel != Constants.DEVICE_MODEL_H6 || appId != APP_ID_IMAGE_FUSION) {
                return;
            }
            handleH6Payload(payload);
        }
    };

    private void handleH6Payload(FABizPayload payload) {
        String cmd = payload != null ? payload.getCmd() : "";
        int type = payload != null ? payload.getType() : -1;
        int seq = payload != null ? payload.getSeq() : -1;
        Object data = payload != null ? payload.getData() : null;

        String header = String.format("[%s] H6 seq=%d, cmd=%s, type=%d",
                mTimeFormat.format(new Date()), seq, cmd, type);
        Log.d(TAG, header);
        appendCallbackLog(header);
        if (data == null) return;

        if (CMD_GET_PARAMS.equals(cmd) || CMD_SET_PARAMS.equals(cmd)) {
            FusionParams params = parseFusionParams(data);
            if (params != null) {
                applyFusionParams(params, true);
            }
        }

    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_fusion_test_activity);

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            getWindow().addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS);
            getWindow().clearFlags(WindowManager.LayoutParams.FLAG_TRANSLUCENT_STATUS);
            getWindow().setStatusBarColor(getColor(R.color.bg_main_gradient_start));
        }

        deviceModel = DeviceManager.getInstance().getBoundDeviceModel();
        switch (deviceModel) {
            case Constants.DEVICE_MODEL_H3:
                break;
            case Constants.DEVICE_MODEL_H6:
                vnAppId = APP_ID_IMAGE_FUSION;
                h6AppHandle = DeviceManager.getInstance()
                        .registerH6App(new FloatairApp(APP_ID_IMAGE_FUSION, APP_NAME_IMAGE_FUSION), h6AppCallback);
                break;
            default:
                vnAppId = APP_ID_IMAGE_FUSION;
                vnApp = VNCommon.registerApp(vnAppId, APP_NAME_IMAGE_FUSION, APP_REGISTER_BIZ, APP_REGISTER_CMD);
        }

        if (vnApp != null) {
            vnApp.setCallBack(vnAppCallBack);
        }

        mBackIv = findViewById(R.id.iv_back);
        mBackIv.setOnClickListener(this);

        // 初始化
        mTvCallbackLog = findViewById(R.id.tv_callback_log);
        mTvParams = findViewById(R.id.tv_params);
        mTvLeftXY = findViewById(R.id.tv_left_xy);
        mTvRightXY = findViewById(R.id.tv_right_xy);

        mBtnEnter = findViewById(R.id.btn_enter);
        mBtnExit = findViewById(R.id.btn_exit);
        mBtnGetParams = findViewById(R.id.btn_get_params);
        mBtnLeftUp = findViewById(R.id.btn_left_up);
        mBtnLeftDown = findViewById(R.id.btn_left_down);
        mBtnLeftLeft = findViewById(R.id.btn_left_left);
        mBtnLeftRight = findViewById(R.id.btn_left_right);
        mBtnRightUp = findViewById(R.id.btn_right_up);
        mBtnRightDown = findViewById(R.id.btn_right_down);
        mBtnRightLeft = findViewById(R.id.btn_right_left);
        mBtnRightRight = findViewById(R.id.btn_right_right);

        if (mBtnEnter != null) mBtnEnter.setOnClickListener(this);
        if (mBtnExit != null) mBtnExit.setOnClickListener(this);
        if (mBtnGetParams != null) mBtnGetParams.setOnClickListener(this);
        if (mBtnLeftUp != null) mBtnLeftUp.setOnClickListener(this);
        if (mBtnLeftDown != null) mBtnLeftDown.setOnClickListener(this);
        if (mBtnLeftLeft != null) mBtnLeftLeft.setOnClickListener(this);
        if (mBtnLeftRight != null) mBtnLeftRight.setOnClickListener(this);
        if (mBtnRightUp != null) mBtnRightUp.setOnClickListener(this);
        if (mBtnRightDown != null) mBtnRightDown.setOnClickListener(this);
        if (mBtnRightLeft != null) mBtnRightLeft.setOnClickListener(this);
        if (mBtnRightRight != null) mBtnRightRight.setOnClickListener(this);

        refreshParamViews();
        updateControlsEnabledState();
    }

    @Override
    public void onClick(View v) {
        switch (v.getId()) {
            case R.id.iv_back:
                onBackPressed();
                break;
            case R.id.btn_enter:
                enterFusionView();
                break;
            case R.id.btn_exit:
                exitFusionView();
                break;
            case R.id.btn_get_params:
                requestGetParams();
                break;
            case R.id.btn_left_up:
                adjustLeft(0, -1);
                break;
            case R.id.btn_left_down:
                adjustLeft(0, 1);
                break;
            case R.id.btn_left_left:
                adjustLeft(-1, 0);
                break;
            case R.id.btn_left_right:
                adjustLeft(1, 0);
                break;
            case R.id.btn_right_up:
                adjustRight(0, -1);
                break;
            case R.id.btn_right_down:
                adjustRight(0, 1);
                break;
            case R.id.btn_right_left:
                adjustRight(-1, 0);
                break;
            case R.id.btn_right_right:
                adjustRight(1, 0);
                break;
            default:
        }
    }

    @Override
    public void onBackPressed() {
        exitFusionView();
        super.onBackPressed();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        if (vnApp != null) {
            vnApp.setCallBack(null);
        }
        if (h6AppHandle != null) {
            h6AppHandle.unregister();
            h6AppHandle = null;
        }
    }

    private VNCommonCallBack<FABizPayload> createPayloadCallback(String operation, PayloadHandler handler) {
        return new VNCommonCallBack<FABizPayload>() {
            @Override
            public void onDelivered() {
                String message = String.format("[%s] %s onDelivered", mTimeFormat.format(new Date()), operation);
                LogUtil.d(message);
                appendCallbackLog(message);
            }

            @Override
            public void onSuccess(FABizPayload payload) {
                String message = String.format("[%s] %s onSuccess", mTimeFormat.format(new Date()), operation);
                LogUtil.d(message);
                appendCallbackLog(message);
                if (handler != null) {
                    handler.onSuccess(payload);
                }
            }

            @Override
            public void onError(int code, String msg) {
                String message = String.format("[%s] %s onError", mTimeFormat.format(new Date()), operation + " " + code + " " + msg);
                LogUtil.d(message);
                appendCallbackLog(message);
                if (handler != null) {
                    handler.onError(code, msg);
                }
            }
        };
    }

    private void appendCallbackLog(String message) {
        if (mTvCallbackLog == null) return;
        runOnUiThread(() -> {
            String currentText = mTvCallbackLog.getText().toString();
            if (currentText.equals("listener callback events will be displayed here...")) {
                mTvCallbackLog.setText(message);
            } else {
                mTvCallbackLog.setText(currentText + "\n" + message);
            }
        });
    }

    private void sendH3Message(String msg, VNCommonCallBack vnCommonCallBack) {
        if (vnApp == null) return;
        vnApp.sendMessage(msg, vnCommonCallBack);
    }

    private void sendH6Payload(String cmd, Object msg, VNCommonCallBack<FABizPayload> cb) {
        if (deviceModel == Constants.DEVICE_MODEL_H6) {
            if (h6AppHandle != null && h6AppHandle.isActive()) {
                h6AppHandle.sendBizRequest(null, cmd, msg, toFloatairRequestCallback(cb));
            } else {
                DeviceManager.getInstance().sendH6BizRequest(vnAppId, null, cmd, msg, cb);
            }
            return;
        }
        appendCallbackLog("H6 biz path only");
        if (cb != null) {
            cb.onError(-1, "H6 biz path only");
        }
    }

    private FloatairRequestCallback<FABizPayload> toFloatairRequestCallback(VNCommonCallBack<FABizPayload> callback) {
        return new FloatairRequestCallback<FABizPayload>() {
            @Override
            public void onDelivered() {
                if (callback != null) {
                    callback.onDelivered();
                }
            }

            @Override
            public void onSuccess(FABizPayload data) {
                if (callback != null) {
                    callback.onSuccess(data);
                }
            }

            @Override
            public void onError(int code, String message) {
                if (callback != null) {
                    callback.onError(code, message);
                }
            }
        };
    }

    private void enterFusionView() {
        if (deviceModel != Constants.DEVICE_MODEL_H6) {
            appendCallbackLog("H6 only");
            return;
        }
        DeviceManager.getInstance().requestSetView(APP_ID_IMAGE_FUSION, createVoidCallback("setView imagefusion"));
    }

    private void exitFusionView() {
        if (deviceModel != Constants.DEVICE_MODEL_H6) {
            return;
        }
        DeviceManager.getInstance().requestSetView(VNConstant.View.HOME, createVoidCallback("setView home"));
    }

    private VNCommonCallBack<Void> createVoidCallback(String operation) {
        return new VNCommonCallBack<Void>() {
            @Override
            public void onDelivered() {
                appendCallbackLog(String.format("[%s] %s onDelivered", mTimeFormat.format(new Date()), operation));
            }

            @Override
            public void onSuccess(Void unused) {
                appendCallbackLog(String.format("[%s] %s onSuccess", mTimeFormat.format(new Date()), operation));
            }

            @Override
            public void onError(int code, String msg) {
                appendCallbackLog(String.format("[%s] %s onError %d %s", mTimeFormat.format(new Date()), operation, code, msg));
            }
        };
    }

    private void requestGetParams() {
        if (deviceModel != Constants.DEVICE_MODEL_H6) {
            appendCallbackLog("H6 only");
            return;
        }
        if (mSetParamsPending) {
            appendCallbackLog("setFusionParams pending");
            return;
        }

        sendH6Payload(CMD_GET_PARAMS, null, createPayloadCallback(CMD_GET_PARAMS, new PayloadHandler() {
            @Override
            public void onSuccess(FABizPayload payload) {
                Object data = payload != null ? payload.getData() : null;
                FusionParams params = parseFusionParams(data);
                if (params != null) {
                    applyFusionParams(params, true);
                }
            }

            @Override
            public void onError(int code, String msg) {
            }
        }));
    }

    private void adjustLeft(int dx, int dy) {
        if (mSetParamsPending) return;
        mLX += dx;
        mLY += dy;
        refreshParamViews();
        requestSetParams();
    }

    private void adjustRight(int dx, int dy) {
        if (mSetParamsPending) return;
        mRX += dx;
        mRY += dy;
        refreshParamViews();
        requestSetParams();
    }

    private void requestSetParams() {
        if (deviceModel != Constants.DEVICE_MODEL_H6) {
            appendCallbackLog("H6 only");
            return;
        }

        HashMap<String, Object> req = new HashMap<>();
        req.put("lX", mLX);
        req.put("lY", mLY);
        req.put("rX", mRX);
        req.put("rY", mRY);

        mSetParamsPending = true;
        updateControlsEnabledState();

        sendH6Payload(CMD_SET_PARAMS, req, createPayloadCallback(CMD_SET_PARAMS, new PayloadHandler() {
            @Override
            public void onSuccess(FABizPayload payload) {
                Object data = payload != null ? payload.getData() : null;
                FusionParams params = parseFusionParams(data);
                if (params != null) {
                    applyFusionParams(params, false);
                }
                mSetParamsPending = false;
                updateControlsEnabledState();
            }

            @Override
            public void onError(int code, String msg) {
                mSetParamsPending = false;
                updateControlsEnabledState();
            }
        }));
    }

    private void updateControlsEnabledState() {
        boolean isH6 = deviceModel == Constants.DEVICE_MODEL_H6;
        boolean arrowEnabled = isH6 && !mSetParamsPending;

        if (mBtnLeftUp != null) mBtnLeftUp.setEnabled(arrowEnabled);
        if (mBtnLeftDown != null) mBtnLeftDown.setEnabled(arrowEnabled);
        if (mBtnLeftLeft != null) mBtnLeftLeft.setEnabled(arrowEnabled);
        if (mBtnLeftRight != null) mBtnLeftRight.setEnabled(arrowEnabled);
        if (mBtnRightUp != null) mBtnRightUp.setEnabled(arrowEnabled);
        if (mBtnRightDown != null) mBtnRightDown.setEnabled(arrowEnabled);
        if (mBtnRightLeft != null) mBtnRightLeft.setEnabled(arrowEnabled);
        if (mBtnRightRight != null) mBtnRightRight.setEnabled(arrowEnabled);
        if (mBtnGetParams != null) mBtnGetParams.setEnabled(isH6 && !mSetParamsPending);
    }

    private void refreshParamViews() {
        if (mTvParams != null) {
            mTvParams.setText(String.format(Locale.getDefault(),
                    "lX=%d lY=%d rX=%d rY=%d", mLX, mLY, mRX, mRY));
        }
        if (mTvLeftXY != null) {
            mTvLeftXY.setText(String.format(Locale.getDefault(), "lX=%d lY=%d", mLX, mLY));
        }
        if (mTvRightXY != null) {
            mTvRightXY.setText(String.format(Locale.getDefault(), "rX=%d rY=%d", mRX, mRY));
        }
    }

    private void applyFusionParams(FusionParams params, boolean refreshImmediately) {
        if (params.lX != null) mLX = params.lX;
        if (params.lY != null) mLY = params.lY;
        if (params.rX != null) mRX = params.rX;
        if (params.rY != null) mRY = params.rY;
        if (refreshImmediately) {
            refreshParamViews();
        } else {
            refreshParamViews();
        }
    }

    private FusionParams parseFusionParams(Object data) {
        if (data == null) return null;
        try {
            return gson.fromJson(gson.toJson(data), FusionParams.class);
        } catch (Throwable t) {
            return null;
        }
    }

    private static class FusionParams {
        Integer lX;
        Integer lY;
        Integer rX;
        Integer rY;
    }

    private interface PayloadHandler {
        void onSuccess(FABizPayload payload);

        void onError(int code, String msg);
    }
}
