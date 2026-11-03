package com.jueyuantech.glasses;

import static com.jueyuantech.glasses.common.Constants.AGREEMENT_ACCEPTED;
import static com.jueyuantech.glasses.common.Constants.AGREEMENT_ACCEPT_DEFAULT;
import static com.jueyuantech.glasses.common.Constants.APP_IMPROVEMENT_DEFAULT;
import static com.jueyuantech.glasses.common.Constants.APP_IMPROVEMENT_DISABLED;
import static com.jueyuantech.glasses.common.Constants.APP_IMPROVEMENT_ENABLED;
import static com.jueyuantech.glasses.common.Constants.AGREEMENT_UNACCEPTED;
import static com.jueyuantech.glasses.common.Constants.APP_VERSION_DEFAULT;
import static com.jueyuantech.glasses.common.Constants.HEARTBEAT_DEFAULT;
import static com.jueyuantech.glasses.common.Constants.HEARTBEAT_ENABLED;
import static com.jueyuantech.glasses.common.Constants.MMKV_AGREEMENT_ACCEPT_KEY;
import static com.jueyuantech.glasses.common.Constants.MMKV_APP_IMPROVEMENT_KEY;
import static com.jueyuantech.glasses.common.Constants.MMKV_APP_VERSION_KEY;
import static com.jueyuantech.glasses.common.Constants.MMKV_HEARTBEAT_KEY;
import static com.jueyuantech.glasses.common.Constants.MMKV_NIGHT_MODE_KEY;
import static com.jueyuantech.glasses.common.Constants.NIGHT_MODE_DEFAULT;
import static com.jueyuantech.glasses.common.Constants.NIGHT_MODE_FOLLOW_SYSTEM;
import static com.jueyuantech.glasses.common.Constants.NIGHT_MODE_NO;
import static com.jueyuantech.glasses.common.Constants.NIGHT_MODE_YES;

import android.app.Activity;
import android.app.Application;
import android.content.ComponentCallbacks2;
import android.content.Context;
import android.content.Intent;
import android.os.Build;

import androidx.appcompat.app.AppCompatDelegate;

import com.jueyuantech.glasses.common.Constants;
import com.jueyuantech.glasses.db.DBWorker;
import com.jueyuantech.glasses.device.DeviceManager;
import com.jueyuantech.glasses.scene.assistant.AssistantSceneStore;
import com.jueyuantech.glasses.scene.assistant.AssistantController;
import com.jueyuantech.glasses.stt.woker.PrompterFollowWorker;
import com.jueyuantech.glasses.stt.woker.SttWorker;
import com.jueyuantech.glasses.util.MmkvUtil;
import com.iflytek.cloud.Setting;
import com.iflytek.cloud.SpeechUtility;
import com.jueyuantech.venussdk.VNOptions;
import com.jueyuantech.venussdk.VNSDK;
import com.tencent.mmkv.MMKV;

import me.jessyan.autosize.AutoAdaptStrategy;
import me.jessyan.autosize.AutoSize;
import me.jessyan.autosize.AutoSizeConfig;
import me.jessyan.autosize.DefaultAutoAdaptStrategy;

import java.io.File;

public class MyApplication extends Application {

    private static Context mContext;
    private static volatile boolean appInitialized = false;

    public MyApplication() {
        super();
    }

    @Override
    public void onCreate() {
        super.onCreate();
        mContext = getApplicationContext();

        // 大屏设备（平板，最短边 >= 600dp）上禁用 AutoSize 按手机竖屏设计稿 392dp 宽度等比缩放，
        // 否则所有页面都会被放大裁切。通过自定义适配策略全局关闭，覆盖全部 Activity。
        AutoSizeConfig.getInstance().setAutoAdaptStrategy(new AutoAdaptStrategy() {
            @Override
            public void applyAdapt(Object target, Activity activity) {
                if (activity != null
                        && activity.getResources().getConfiguration().smallestScreenWidthDp >= 600) {
                    AutoSize.cancelAdapt(activity);
                } else {
                    new DefaultAutoAdaptStrategy().applyAdapt(target, activity);
                }
            }
        });

        String rootDir = MMKV.initialize(this);
        MmkvUtil.getInstance();
        //LogUtil.i("MMKV root: " + rootDir);

        // 深色模式：必须在首个 Activity 创建前恢复用户选择
        applyNightMode();

        AssistantController.init(this);
        AssistantSceneStore.init(this);
        if (isAgreementAccepted()) {
            initApp();
        }
    }

    public static Context getInstance() {
        return mContext;
    }

    private void applyNightMode() {
        int mode = (int) MmkvUtil.decode(MMKV_NIGHT_MODE_KEY, NIGHT_MODE_DEFAULT);
        int delegateMode;
        switch (mode) {
            case NIGHT_MODE_NO:
                delegateMode = AppCompatDelegate.MODE_NIGHT_NO;
                break;
            case NIGHT_MODE_YES:
                delegateMode = AppCompatDelegate.MODE_NIGHT_YES;
                break;
            case NIGHT_MODE_FOLLOW_SYSTEM:
            default:
                delegateMode = AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM;
                break;
        }
        AppCompatDelegate.setDefaultNightMode(delegateMode);
    }

    public static void setNightMode(int mode) {
        MmkvUtil.encode(MMKV_NIGHT_MODE_KEY, mode);
        int delegateMode;
        switch (mode) {
            case NIGHT_MODE_NO:
                delegateMode = AppCompatDelegate.MODE_NIGHT_NO;
                break;
            case NIGHT_MODE_YES:
                delegateMode = AppCompatDelegate.MODE_NIGHT_YES;
                break;
            case NIGHT_MODE_FOLLOW_SYSTEM:
            default:
                delegateMode = AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM;
                break;
        }
        AppCompatDelegate.setDefaultNightMode(delegateMode);
    }

    public static void initApp() {
        if (appInitialized) {
            return;
        }
        synchronized (MyApplication.class) {
            if (appInitialized) {
                return;
            }
            appInitialized = true;
        }
        initExternalFilesDir();

        int heartbeat = (int) MmkvUtil.decode(MMKV_HEARTBEAT_KEY, HEARTBEAT_DEFAULT);
        VNOptions options = new VNOptions();
        //options.setAppId("");
        options.setHeartbeatEnabled(heartbeat == HEARTBEAT_ENABLED);
        VNSDK.init(mContext, options);

        DeviceManager.init(mContext);
        UserManager.init(mContext);
        SttWorker.init(mContext);
        PrompterFollowWorker.init(mContext);
        DBWorker.init(mContext);
        NotificationPushManager.getInstance().init(mContext);

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            mContext.startForegroundService(new Intent(mContext, HomeService.class));
        } else {
            mContext.startService(new Intent(mContext, HomeService.class));
        }
    }

    private static void initExternalFilesDir() {
        File imageFilesDir = mContext.getExternalFilesDir("VenusImage");
        if (!imageFilesDir.exists()) {
            imageFilesDir.mkdir();
        }
        File otaFilesDir = mContext.getExternalFilesDir("VenusOTA");
        if (!otaFilesDir.exists()) {
            otaFilesDir.mkdir();
        }
        File ftpFilesDir = mContext.getExternalFilesDir("VenusFTP");
        if (!ftpFilesDir.exists()) {
            ftpFilesDir.mkdir();
        }
        File mockFilesDir = mContext.getExternalFilesDir("VenusMock");
        if (!mockFilesDir.exists()) {
            mockFilesDir.mkdir();
        }
    }

    private static boolean mscInitialize = false;

    public static void initializeMsc(Context context, String appId) {
        if (mscInitialize) return;
        // 应用程序入口处调用，避免手机内存过小，杀死后台进程后通过历史intent进入Activity造成SpeechUtility对象为null
        // 如在Application中调用初始化，需要在Mainifest中注册该Applicaiton
        // 注意：此接口在非主进程调用会返回null对象，如需在非主进程使用语音功能，请增加参数：SpeechConstant.FORCE_LOGIN+"=true"
        // 参数间使用半角“,”分隔。
        // 设置你申请的应用appid,请勿在'='与appid之间添加空格及空转义符

        // 注意： appid 必须和下载的SDK保持一致，否则会出现10407错误

        SpeechUtility.createUtility(context, "appid=" + appId);

        // 以下语句用于设置日志开关（默认开启），设置成false时关闭语音云SDK日志打印
        Setting.setShowLog(true);
        mscInitialize = true;
    }

    public static boolean isAgreementAccepted() {
        return AGREEMENT_ACCEPTED == (int) MmkvUtil.decode(MMKV_AGREEMENT_ACCEPT_KEY, AGREEMENT_ACCEPT_DEFAULT);
    }

    public static void acceptAgreement() {
        MmkvUtil.encode(MMKV_AGREEMENT_ACCEPT_KEY, AGREEMENT_ACCEPTED);
    }

    public static boolean isAppImprovementEnabled() {
        return APP_IMPROVEMENT_ENABLED == (int) MmkvUtil.decode(MMKV_APP_IMPROVEMENT_KEY, APP_IMPROVEMENT_DEFAULT);
    }

    public static void setAppImprovementEnabled(boolean enabled) {
        MmkvUtil.encode(MMKV_APP_IMPROVEMENT_KEY, enabled ? APP_IMPROVEMENT_ENABLED : APP_IMPROVEMENT_DISABLED);
    }

    public static void withdrawAgreement() {
        MmkvUtil.encode(MMKV_AGREEMENT_ACCEPT_KEY, AGREEMENT_UNACCEPTED);
        setAppImprovementEnabled(false);
    }

    @Override
    public void onTrimMemory(int level) {
        super.onTrimMemory(level);

    }

    @Override
    public void onLowMemory() {
        super.onLowMemory();

    }
}
