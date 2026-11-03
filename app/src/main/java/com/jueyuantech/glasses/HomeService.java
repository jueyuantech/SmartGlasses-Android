package com.jueyuantech.glasses;

import static com.jueyuantech.glasses.common.Constants.ACTION_TOUCHPAD_FLOATING_STATE_CHANGED;
import static com.jueyuantech.glasses.common.Constants.EXTRA_TOUCHPAD_FLOATING_ENABLED;
import static com.jueyuantech.glasses.common.Constants.MMKV_TOUCHPAD_FLOATING_KEY;
import static com.jueyuantech.glasses.common.Constants.TOUCHPAD_FLOATING_DISABLED;
import static com.jueyuantech.glasses.common.Constants.TOUCHPAD_FLOATING_ENABLED;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.bluetooth.BluetoothDevice;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.graphics.Color;
import android.graphics.ColorMatrix;
import android.graphics.ColorMatrixColorFilter;
import android.graphics.PixelFormat;
import android.graphics.drawable.GradientDrawable;
import android.os.Binder;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.provider.Settings;
import android.util.DisplayMetrics;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
import android.view.View;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.RelativeLayout;
import android.widget.TextView;

import androidx.core.app.NotificationCompat;

import com.jueyuantech.glasses.common.Constants;
import com.jueyuantech.glasses.device.DeviceManager;
import com.jueyuantech.glasses.util.LogUtil;
import com.jueyuantech.glasses.util.MmkvUtil;
import com.jueyuantech.venussdk.VNConstant;
import com.jueyuantech.venussdk.VNTwin;
import com.jueyuantech.venussdk.listener.VNTwinScreenMirrorListener;

public class HomeService extends Service {

    private static final boolean DEBUG = true;

    public static final String ACTION_TOUCHPAD_FLOATING_SHOW = "com.jueyuantech.glasses.ACTION_TOUCHPAD_FLOATING_SHOW";
    public static final String ACTION_TOUCHPAD_FLOATING_HIDE = "com.jueyuantech.glasses.ACTION_TOUCHPAD_FLOATING_HIDE";
    public static final String ACTION_SCREEN_CAST_FLOATING_SHOW = "com.jueyuantech.glasses.ACTION_SCREEN_CAST_FLOATING_SHOW";
    public static final String ACTION_SCREEN_CAST_FLOATING_HIDE = "com.jueyuantech.glasses.ACTION_SCREEN_CAST_FLOATING_HIDE";

    private String CHANNEL_ID = "CHANNEL_ID_" + R.string.app_name;
    private String CHANNEL_NAME = "CHANNEL_NAME_" + R.string.app_name;
    private NotificationManager mNotificationManager;
    private NotificationChannel mNotificationChannel;
    private NotificationCompat.Builder mBuilder;

    private WindowManager mWindowManager;
    private View mTouchpadFloatingView;
    private WindowManager.LayoutParams mTouchpadFloatingLp;
    private AiwaysGestureManager mAiwaysGestureManager;

    private View mVnTwinFloatingView;
    private ImageView mVnTwinImageView;
    private ImageView mVnTwinSizeToggleView;
    private FrameLayout mVnTwinRootView;
    private RelativeLayout mVnTwinHeaderView;
    private View mVnTwinDragHandleView;
    private ImageView mVnTwinCloseView;
    private TextView mVnTwinThemeToggleView;
    private boolean mVnTwinDarkMode = true;
    private WindowManager.LayoutParams mVnTwinFloatingLp;
    private boolean mVnTwinLargeMode;
    private boolean mVnTwinHasSmallSnapshot;
    private int mVnTwinSmallX;
    private int mVnTwinSmallY;
    private int mVnTwinSmallW;
    private int mVnTwinSmallH;
    private long mVnTwinFrameCount;

    public HomeService() {
        if (DEBUG) LogUtil.mark();
    }

    @Override
    public void onCreate() {
        super.onCreate();

        if (DEBUG) LogUtil.mark();

        mNotificationManager = getSystemService(NotificationManager.class);
        mWindowManager = (WindowManager) getSystemService(WINDOW_SERVICE);
        DeviceManager.getInstance().addDeviceServiceListener(deviceServiceListener);
        createForeNotification();
    }

    private final IBinder mBinder = new LocalBinder();

    public class LocalBinder extends Binder {
        HomeService getService() {
            if (DEBUG) LogUtil.mark();
            return HomeService.this;
        }
    }

    @Override
    public IBinder onBind(Intent intent) {
        // TODO: Return the communication channel to the service.
        //throw new UnsupportedOperationException("Not yet implemented");

        if (DEBUG) LogUtil.mark();
        return mBinder;
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        super.onStartCommand(intent, flags, startId);

        if (DEBUG) LogUtil.mark();

        if (intent != null) {
            String action = intent.getAction();
            if (ACTION_TOUCHPAD_FLOATING_SHOW.equals(action)) {
                setTouchpadFloatingEnabled(true);
            } else if (ACTION_TOUCHPAD_FLOATING_HIDE.equals(action)) {
                setTouchpadFloatingEnabled(false);
            } else if (ACTION_SCREEN_CAST_FLOATING_SHOW.equals(action)) {
                setVnTwinFloatingEnabled(true);
            } else if (ACTION_SCREEN_CAST_FLOATING_HIDE.equals(action)) {
                setVnTwinFloatingEnabled(false);
            }
        }

        updateView();

        return START_STICKY;
    }

    @Override
    public void onDestroy() {
        hideTouchpadFloatingView();
        hideVnTwinFloatingView();
        DeviceManager.getInstance().removeDeviceServiceListener(deviceServiceListener);
        super.onDestroy();
    }

    private void createForeNotification() {
        Intent homeIntent = new Intent(this, HomeActivity.class);
        PendingIntent pendingIntent = PendingIntent.getActivity(this, 0, homeIntent, PendingIntent.FLAG_MUTABLE);

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            if (DEBUG) LogUtil.mark();

            mNotificationChannel = mNotificationManager.getNotificationChannel(CHANNEL_ID);
            if (null == mNotificationChannel) {
                mNotificationChannel = new NotificationChannel(CHANNEL_ID, CHANNEL_NAME, NotificationManager.IMPORTANCE_HIGH);
                mNotificationManager.createNotificationChannel(mNotificationChannel);
            }

            mBuilder = new NotificationCompat.Builder(this, CHANNEL_ID);
        } else {
            if (DEBUG) LogUtil.mark();
            mBuilder = new NotificationCompat.Builder(this);
        }
        mBuilder.setContentIntent(pendingIntent);
        mBuilder.setSmallIcon(R.mipmap.ic_launcher);
    }

    private void updateView() {
        if (DeviceManager.getInstance().isDeviceConnected()) {
            updateNotification(
                    getString(R.string.notification_title_device_connected),
                    getString(R.string.notification_content_device_connected)
            );
        } else {
            updateNotification(
                    getString(R.string.notification_title_device_not_connected),
                    getString(R.string.notification_content_device_not_connected)
            );
            setTouchpadFloatingEnabled(false);
            hideVnTwinFloatingView();
        }
    }

    private void updateNotification(String title, String content) {
        if (mBuilder == null) {
            createForeNotification();
        }
        mBuilder.setContentTitle(title);
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.N) {
            mBuilder.setContentTitle(getResources().getString(R.string.app_name));
        }
        mBuilder.setContentText(content);

        Notification notification = mBuilder.build();
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(R.string.app_name, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE);
        } else {
            startForeground(R.string.app_name, notification);
        }
    }

    private DeviceManager.DeviceServiceListener deviceServiceListener = new DeviceManager.DeviceServiceListener() {
        @Override
        public void onStateChanged(int sysState) {
            updateView();
        }
    };

    private void setTouchpadFloatingEnabled(boolean enabled) {
        if (enabled) {
            if (!DeviceManager.getInstance().isDeviceConnected()) {
                MmkvUtil.encode(MMKV_TOUCHPAD_FLOATING_KEY, TOUCHPAD_FLOATING_DISABLED);
                hideTouchpadFloatingView();
                broadcastTouchpadFloatingState(false);
                return;
            }
            if (!canDrawOverlays()) {
                MmkvUtil.encode(MMKV_TOUCHPAD_FLOATING_KEY, TOUCHPAD_FLOATING_DISABLED);
                hideTouchpadFloatingView();
                broadcastTouchpadFloatingState(false);
                return;
            }
            showTouchpadFloatingView();
            MmkvUtil.encode(MMKV_TOUCHPAD_FLOATING_KEY, TOUCHPAD_FLOATING_ENABLED);
            broadcastTouchpadFloatingState(true);
        } else {
            MmkvUtil.encode(MMKV_TOUCHPAD_FLOATING_KEY, TOUCHPAD_FLOATING_DISABLED);
            hideTouchpadFloatingView();
            broadcastTouchpadFloatingState(false);
        }
    }

    private void broadcastTouchpadFloatingState(boolean enabled) {
        Intent intent = new Intent(ACTION_TOUCHPAD_FLOATING_STATE_CHANGED);
        intent.putExtra(EXTRA_TOUCHPAD_FLOATING_ENABLED, enabled);
        sendBroadcast(intent);
    }

    private void broadcastScreenCastFloatingState(boolean enabled) {
        Intent intent = new Intent(Constants.ACTION_SCREEN_CAST_FLOATING_STATE_CHANGED);
        intent.putExtra(Constants.EXTRA_SCREEN_CAST_FLOATING_ENABLED, enabled);
        sendBroadcast(intent);
    }

    private boolean canDrawOverlays() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            return Settings.canDrawOverlays(this);
        }
        return true;
    }

    private void setVnTwinFloatingEnabled(boolean enabled) {
        if (enabled) {
            if (!canDrawOverlays()) {
                hideVnTwinFloatingView();
                broadcastScreenCastFloatingState(false);
                return;
            }
            if (!DeviceManager.getInstance().isBound()
                    || DeviceManager.getInstance().getBoundDeviceModel() != Constants.DEVICE_MODEL_H6) {
                hideVnTwinFloatingView();
                broadcastScreenCastFloatingState(false);
                return;
            }
            if (!DeviceManager.getInstance().isDeviceConnected()) {
                hideVnTwinFloatingView();
                broadcastScreenCastFloatingState(false);
                return;
            }
            if (mVnTwinFloatingView != null && mVnTwinFloatingView.getParent() != null) {
                return;
            }
            showVnTwinFloatingView();
            broadcastScreenCastFloatingState(true);
        } else {
            hideVnTwinFloatingView();
            broadcastScreenCastFloatingState(false);
        }
    }

    private void showVnTwinFloatingView() {
        if (mWindowManager == null) {
            return;
        }
        if (mVnTwinFloatingView == null) {
            mVnTwinFloatingView = createVnTwinFloatingView();
        }
        if (mVnTwinFloatingLp == null) {
            int type = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                    ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                    : WindowManager.LayoutParams.TYPE_PHONE;

            WindowManager.LayoutParams lp = new WindowManager.LayoutParams();
            lp.type = type;
            lp.flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE;
            lp.format = PixelFormat.TRANSLUCENT;
            lp.gravity = Gravity.TOP | Gravity.START;

            int widthDp = 260;
            int heightDp = 230;
            lp.width = dpToPx(widthDp);
            lp.height = dpToPx(heightDp);

            DisplayMetrics displayMetrics = new DisplayMetrics();
            try {
                mWindowManager.getDefaultDisplay().getRealMetrics(displayMetrics);
            } catch (Exception e) {
                mWindowManager.getDefaultDisplay().getMetrics(displayMetrics);
            }
            lp.x = Math.max(0, (displayMetrics.widthPixels - lp.width) / 2);
            lp.y = dpToPx(340);
            mVnTwinFloatingLp = lp;
        }

        try {
            mWindowManager.addView(mVnTwinFloatingView, mVnTwinFloatingLp);
        } catch (Exception e) {
            try {
                mWindowManager.updateViewLayout(mVnTwinFloatingView, mVnTwinFloatingLp);
            } catch (Exception ignored) {
            }
        }

        mVnTwinFrameCount = 0;
        VNTwin.setScreenMirrorListener(vnTwinScreenMirrorListener);
        if (!VNTwin.isScreenMirrorRunning()) {
            BluetoothDevice dev = DeviceManager.getInstance().getBoundDevice();
            VNTwin.startScreenMirror(dev);
        }
    }

    private void hideVnTwinFloatingView() {
        mVnTwinFrameCount = 0;
        VNTwin.stopScreenMirror();
        VNTwin.setScreenMirrorListener(null);

        if (mWindowManager == null || mVnTwinFloatingView == null) {
            return;
        }
        try {
            mWindowManager.removeViewImmediate(mVnTwinFloatingView);
        } catch (Exception ignored) {
        }
    }

    private View createVnTwinFloatingView() {
        FrameLayout root = new FrameLayout(this);
        int padding = dpToPx(8);
        root.setPadding(padding, padding, padding, padding);

        mVnTwinRootView = root;

        RelativeLayout container = new RelativeLayout(this);
        FrameLayout.LayoutParams containerLp = new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
        );
        root.addView(container, containerLp);

        RelativeLayout header = new RelativeLayout(this);
        header.setId(View.generateViewId());
        RelativeLayout.LayoutParams headerLp = new RelativeLayout.LayoutParams(
                RelativeLayout.LayoutParams.MATCH_PARENT,
                dpToPx(40)
        );
        headerLp.addRule(RelativeLayout.ALIGN_PARENT_TOP);

        mVnTwinHeaderView = header;
        container.addView(header, headerLp);

        ImageView close = new ImageView(this);
        close.setId(View.generateViewId());
        close.setImageResource(R.drawable.baseline_close_24);
        close.setScaleType(ImageView.ScaleType.CENTER);
        RelativeLayout.LayoutParams closeLp = new RelativeLayout.LayoutParams(dpToPx(40), dpToPx(40));
        closeLp.addRule(RelativeLayout.ALIGN_PARENT_END);
        closeLp.addRule(RelativeLayout.CENTER_VERTICAL);
        header.addView(close, closeLp);
        mVnTwinCloseView = close;
        close.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                setVnTwinFloatingEnabled(false);
            }
        });

        mVnTwinSizeToggleView = new ImageView(this);
        mVnTwinSizeToggleView.setId(View.generateViewId());
        mVnTwinSizeToggleView.setImageResource(R.drawable.baseline_zoom_24);
        mVnTwinSizeToggleView.setScaleType(ImageView.ScaleType.CENTER);
        RelativeLayout.LayoutParams toggleLp = new RelativeLayout.LayoutParams(dpToPx(32), dpToPx(32));
        toggleLp.addRule(RelativeLayout.LEFT_OF, close.getId());
        toggleLp.addRule(RelativeLayout.CENTER_VERTICAL);
        header.addView(mVnTwinSizeToggleView, toggleLp);
        mVnTwinSizeToggleView.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                toggleVnTwinWindowSize();
            }
        });

        TextView themeToggle = new TextView(this);
        themeToggle.setId(View.generateViewId());
        themeToggle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        themeToggle.setPadding(dpToPx(10), dpToPx(4), dpToPx(10), dpToPx(4));
        themeToggle.setClickable(true);
        themeToggle.setFocusable(true);
        RelativeLayout.LayoutParams themeLp = new RelativeLayout.LayoutParams(
                RelativeLayout.LayoutParams.WRAP_CONTENT,
                RelativeLayout.LayoutParams.WRAP_CONTENT
        );
        themeLp.addRule(RelativeLayout.ALIGN_PARENT_START);
        themeLp.addRule(RelativeLayout.CENTER_VERTICAL);
        themeLp.leftMargin = dpToPx(6);
        header.addView(themeToggle, themeLp);
        mVnTwinThemeToggleView = themeToggle;
        themeToggle.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                mVnTwinDarkMode = !mVnTwinDarkMode;
                applyVnTwinTheme();
            }
        });

        View dragHandle = new View(this);
        RelativeLayout.LayoutParams dragHandleLp = new RelativeLayout.LayoutParams(dpToPx(46), dpToPx(4));
        dragHandleLp.addRule(RelativeLayout.CENTER_IN_PARENT);
        header.addView(dragHandle, dragHandleLp);
        mVnTwinDragHandleView = dragHandle;

        mVnTwinImageView = new ImageView(this);
        mVnTwinImageView.setScaleType(ImageView.ScaleType.FIT_CENTER);
        mVnTwinImageView.setBackgroundColor(Color.TRANSPARENT);
        mVnTwinImageView.setColorFilter(createLumaToGreenFilter());
        RelativeLayout.LayoutParams imageLp = new RelativeLayout.LayoutParams(
                RelativeLayout.LayoutParams.MATCH_PARENT,
                RelativeLayout.LayoutParams.MATCH_PARENT
        );
        imageLp.addRule(RelativeLayout.BELOW, header.getId());
        imageLp.topMargin = dpToPx(8);
        container.addView(mVnTwinImageView, imageLp);

        header.setOnTouchListener(new VnTwinDragTouchListener());
        applyVnTwinTheme();
        return root;
    }

    private void applyVnTwinTheme() {
        if (mVnTwinRootView == null || mVnTwinHeaderView == null || mVnTwinDragHandleView == null || mVnTwinThemeToggleView == null) {
            return;
        }

        int rootColor = mVnTwinDarkMode ? Color.parseColor("#CC0B0B0B") : Color.parseColor("#CCFFFFFF");
        int rootStrokeColor = mVnTwinDarkMode ? Color.parseColor("#33FFFFFF") : Color.parseColor("#22000000");
        GradientDrawable rootBg = new GradientDrawable();
        rootBg.setColor(rootColor);
        rootBg.setCornerRadius(dpToPx(14));
        rootBg.setStroke(dpToPx(1), rootStrokeColor);
        mVnTwinRootView.setBackground(rootBg);

        int headerColor = mVnTwinDarkMode ? Color.parseColor("#14FFFFFF") : Color.parseColor("#0F000000");
        GradientDrawable headerBg = new GradientDrawable();
        headerBg.setColor(headerColor);
        headerBg.setCornerRadius(dpToPx(12));
        mVnTwinHeaderView.setBackground(headerBg);

        int dragColor = mVnTwinDarkMode ? Color.parseColor("#66FFFFFF") : Color.parseColor("#33000000");
        GradientDrawable dragBg = new GradientDrawable();
        dragBg.setColor(dragColor);
        dragBg.setCornerRadius(dpToPx(2));
        mVnTwinDragHandleView.setBackground(dragBg);

        int iconTint = mVnTwinDarkMode ? Color.WHITE : Color.BLACK;
        if (mVnTwinCloseView != null) {
            mVnTwinCloseView.setColorFilter(iconTint);
        }
        if (mVnTwinSizeToggleView != null) {
            mVnTwinSizeToggleView.setColorFilter(iconTint);
        }

        String toggleText = mVnTwinDarkMode ? "浅色" : "深色";
        int toggleTextColor = mVnTwinDarkMode ? Color.parseColor("#E6FFFFFF") : Color.parseColor("#E6000000");
        int toggleBgColor = mVnTwinDarkMode ? Color.parseColor("#1FFFFFFF") : Color.parseColor("#14000000");
        GradientDrawable toggleBg = new GradientDrawable();
        toggleBg.setColor(toggleBgColor);
        toggleBg.setCornerRadius(dpToPx(10));
        toggleBg.setStroke(dpToPx(1), mVnTwinDarkMode ? Color.parseColor("#33FFFFFF") : Color.parseColor("#22000000"));
        mVnTwinThemeToggleView.setBackground(toggleBg);
        mVnTwinThemeToggleView.setTextColor(toggleTextColor);
        mVnTwinThemeToggleView.setText(toggleText);
    }

    private void toggleVnTwinWindowSize() {
        if (mWindowManager == null || mVnTwinFloatingView == null || mVnTwinFloatingLp == null) {
            return;
        }

        DisplayMetrics displayMetrics = new DisplayMetrics();
        try {
            mWindowManager.getDefaultDisplay().getRealMetrics(displayMetrics);
        } catch (Exception e) {
            mWindowManager.getDefaultDisplay().getMetrics(displayMetrics);
        }
        int displayW = displayMetrics.widthPixels;
        int displayH = displayMetrics.heightPixels;

        if (!mVnTwinLargeMode) {
            mVnTwinSmallX = mVnTwinFloatingLp.x;
            mVnTwinSmallY = mVnTwinFloatingLp.y;
            mVnTwinSmallW = mVnTwinFloatingLp.width;
            mVnTwinSmallH = mVnTwinFloatingLp.height;
            mVnTwinHasSmallSnapshot = true;

            float ratio = mVnTwinSmallH / (float) Math.max(1, mVnTwinSmallW);
            int marginPx = dpToPx(12);
            int availableW = Math.max(1, displayW - marginPx * 2);
            int availableH = Math.max(1, displayH - marginPx * 2);

            int targetW = availableW;
            int targetH = Math.round(targetW * ratio);
            if (targetH > availableH) {
                targetH = availableH;
                targetW = Math.round(targetH / ratio);
            }

            mVnTwinFloatingLp.width = targetW;
            mVnTwinFloatingLp.height = targetH;
            mVnTwinFloatingLp.x = Math.max(0, marginPx + (availableW - targetW) / 2);
            mVnTwinFloatingLp.y = Math.max(0, marginPx + (availableH - targetH) / 2);
            mVnTwinLargeMode = true;
        } else if (mVnTwinHasSmallSnapshot) {
            mVnTwinFloatingLp.width = mVnTwinSmallW;
            mVnTwinFloatingLp.height = mVnTwinSmallH;
            mVnTwinFloatingLp.x = Math.max(0, Math.min(mVnTwinSmallX, displayW - mVnTwinSmallW));
            mVnTwinFloatingLp.y = Math.max(0, Math.min(mVnTwinSmallY, displayH - mVnTwinSmallH));
            mVnTwinLargeMode = false;
        }

        try {
            mWindowManager.updateViewLayout(mVnTwinFloatingView, mVnTwinFloatingLp);
        } catch (Exception ignored) {
        }
    }

    private final VNTwinScreenMirrorListener vnTwinScreenMirrorListener = new VNTwinScreenMirrorListener() {
        @Override
        public void onConnected() {
            if (DEBUG) LogUtil.i("VNTwin screen mirror connected");
        }

        @Override
        public void onDisconnected() {
            if (DEBUG) LogUtil.i("VNTwin screen mirror disconnected");
        }

        @Override
        public void onFrame(android.graphics.Bitmap bitmap, int width, int height, int bpp) {
            mVnTwinFrameCount++;
            if (DEBUG && (mVnTwinFrameCount <= 3 || (mVnTwinFrameCount % 30 == 0))) {
                LogUtil.i("VNTwin frame#" + mVnTwinFrameCount + " " + width + "x" + height + " bpp=" + bpp);
            }
            if (mVnTwinImageView != null) {
                mVnTwinImageView.setImageBitmap(bitmap);
            }
        }

        @Override
        public void onError(int code, String message) {
            if (DEBUG) LogUtil.w("VNTwin screen mirror error: " + code + ", " + message);
        }
    };

    private void showTouchpadFloatingView() {
        if (mWindowManager == null) {
            return;
        }
        if (mTouchpadFloatingView == null) {
            mTouchpadFloatingView = createTouchpadFloatingView();
        }
        if (mTouchpadFloatingLp == null) {
            int type = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                    ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                    : WindowManager.LayoutParams.TYPE_PHONE;

            WindowManager.LayoutParams lp = new WindowManager.LayoutParams();
            lp.type = type;
            lp.flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE;
            lp.format = PixelFormat.TRANSLUCENT;
            lp.gravity = Gravity.TOP | Gravity.START;
            int widthDp = 200;
            int heightDp = Math.round(widthDp * (320f / 260f));
            lp.width = dpToPx(widthDp);
            lp.height = dpToPx(heightDp);

            int margin = dpToPx(16);
            DisplayMetrics displayMetrics = new DisplayMetrics();
            try {
                mWindowManager.getDefaultDisplay().getRealMetrics(displayMetrics);
            } catch (Exception e) {
                mWindowManager.getDefaultDisplay().getMetrics(displayMetrics);
            }
            lp.x = Math.max(0, displayMetrics.widthPixels - lp.width - margin);
            lp.y = Math.max(0, displayMetrics.heightPixels - lp.height - margin - dpToPx(100));
            mTouchpadFloatingLp = lp;
        }
        try {
            mWindowManager.addView(mTouchpadFloatingView, mTouchpadFloatingLp);
        } catch (Exception e) {
            try {
                mWindowManager.updateViewLayout(mTouchpadFloatingView, mTouchpadFloatingLp);
            } catch (Exception ignored) {
            }
        }
    }

    private void hideTouchpadFloatingView() {
        if (mWindowManager == null || mTouchpadFloatingView == null) {
            return;
        }
        try {
            mWindowManager.removeViewImmediate(mTouchpadFloatingView);
        } catch (Exception ignored) {
        }
    }

    private View createTouchpadFloatingView() {
        FrameLayout root = new FrameLayout(this);
        int padding = dpToPx(8);
        root.setPadding(padding, padding, padding, padding);

        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Color.parseColor("#E6FFFFFF"));
        bg.setCornerRadius(dpToPx(14));
        bg.setStroke(dpToPx(1), Color.parseColor("#22000000"));
        root.setBackground(bg);

        RelativeLayout container = new RelativeLayout(this);
        FrameLayout.LayoutParams containerLp = new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
        );
        root.addView(container, containerLp);

        RelativeLayout header = new RelativeLayout(this);
        header.setId(View.generateViewId());
        RelativeLayout.LayoutParams headerLp = new RelativeLayout.LayoutParams(
                RelativeLayout.LayoutParams.MATCH_PARENT,
                dpToPx(40)
        );
        headerLp.addRule(RelativeLayout.ALIGN_PARENT_TOP);

        GradientDrawable headerBg = new GradientDrawable();
        headerBg.setColor(Color.parseColor("#0F000000"));
        headerBg.setCornerRadius(dpToPx(12));
        header.setBackground(headerBg);

        container.addView(header, headerLp);

        ImageView close = new ImageView(this);
        close.setId(View.generateViewId());
        close.setImageResource(R.drawable.baseline_close_24);
        close.setScaleType(ImageView.ScaleType.CENTER);
        RelativeLayout.LayoutParams closeLp = new RelativeLayout.LayoutParams(dpToPx(40), dpToPx(40));
        closeLp.addRule(RelativeLayout.ALIGN_PARENT_END);
        closeLp.addRule(RelativeLayout.CENTER_VERTICAL);
        header.addView(close, closeLp);

        close.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                setTouchpadFloatingEnabled(false);
            }
        });

        View dragHandle = new View(this);
        GradientDrawable dragHandleBg = new GradientDrawable();
        dragHandleBg.setColor(Color.parseColor("#33000000"));
        dragHandleBg.setCornerRadius(dpToPx(2));
        dragHandle.setBackground(dragHandleBg);
        RelativeLayout.LayoutParams dragHandleLp = new RelativeLayout.LayoutParams(dpToPx(46), dpToPx(4));
        dragHandleLp.addRule(RelativeLayout.CENTER_IN_PARENT);
        header.addView(dragHandle, dragHandleLp);

        GesturePanelBg panel = new GesturePanelBg(this);
        RelativeLayout.LayoutParams panelLp = new RelativeLayout.LayoutParams(
                RelativeLayout.LayoutParams.MATCH_PARENT,
                RelativeLayout.LayoutParams.MATCH_PARENT
        );
        panelLp.addRule(RelativeLayout.BELOW, header.getId());
        panelLp.topMargin = dpToPx(8);
        container.addView(panel, panelLp);

        mAiwaysGestureManager = new AiwaysGestureManager(this, touchpadGestureListener);
        panel.setOnTouchListener(new View.OnTouchListener() {
            @Override
            public boolean onTouch(View v, MotionEvent event) {
                if (mAiwaysGestureManager != null) {
                    mAiwaysGestureManager.onTouchEvent(event);
                }
                return true;
            }
        });

        header.setOnTouchListener(new DragTouchListener());
        return root;
    }

    private class DragTouchListener implements View.OnTouchListener {
        private float lastRawX;
        private float lastRawY;
        private int startX;
        private int startY;

        @Override
        public boolean onTouch(View v, MotionEvent event) {
            if (mWindowManager == null || mTouchpadFloatingLp == null) {
                return false;
            }
            switch (event.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    lastRawX = event.getRawX();
                    lastRawY = event.getRawY();
                    startX = mTouchpadFloatingLp.x;
                    startY = mTouchpadFloatingLp.y;
                    return true;
                case MotionEvent.ACTION_MOVE:
                    float dx = event.getRawX() - lastRawX;
                    float dy = event.getRawY() - lastRawY;
                    mTouchpadFloatingLp.x = startX + Math.round(dx);
                    mTouchpadFloatingLp.y = startY + Math.round(dy);
                    try {
                        mWindowManager.updateViewLayout(mTouchpadFloatingView, mTouchpadFloatingLp);
                    } catch (Exception ignored) {
                    }
                    return true;
                default:
                    return false;
            }
        }
    }

    private class VnTwinDragTouchListener implements View.OnTouchListener {
        private float lastRawX;
        private float lastRawY;
        private int startX;
        private int startY;

        @Override
        public boolean onTouch(View v, MotionEvent event) {
            if (mWindowManager == null || mVnTwinFloatingLp == null) {
                return false;
            }
            switch (event.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    lastRawX = event.getRawX();
                    lastRawY = event.getRawY();
                    startX = mVnTwinFloatingLp.x;
                    startY = mVnTwinFloatingLp.y;
                    return true;
                case MotionEvent.ACTION_MOVE:
                    float dx = event.getRawX() - lastRawX;
                    float dy = event.getRawY() - lastRawY;
                    mVnTwinFloatingLp.x = startX + Math.round(dx);
                    mVnTwinFloatingLp.y = startY + Math.round(dy);
                    try {
                        mWindowManager.updateViewLayout(mVnTwinFloatingView, mVnTwinFloatingLp);
                    } catch (Exception ignored) {
                    }
                    return true;
                default:
                    return false;
            }
        }
    }

    private final AiwaysGestureManager.AiwaysGestureListener touchpadGestureListener = new AiwaysGestureManager.AiwaysGestureListener() {
        @Override
        public boolean onSingleTapUp(MotionEvent motionEvent) {
            DeviceManager.getInstance().requestSendTouchEvent(VNConstant.TouchEvent.SINGLE_TAP);
            return false;
        }

        @Override
        public boolean onDoubleTap(MotionEvent motionEvent) {
            DeviceManager.getInstance().requestSendTouchEvent(VNConstant.TouchEvent.DOUBLE_TAP);
            return false;
        }

        @Override
        public void onLongPress(MotionEvent e) {
            DeviceManager.getInstance().requestSendTouchEvent(VNConstant.TouchEvent.LONG_PRESS);
        }

        @Override
        public boolean onDown(MotionEvent e) {
            return false;
        }

        @Override
        public boolean onUp(MotionEvent motionEvent) {
            return false;
        }

        @Override
        public boolean onScale(ScaleGestureDetector detector) {
            return false;
        }

        @Override
        public boolean onScaleBegin(ScaleGestureDetector detector) {
            return false;
        }

        @Override
        public void onScaleEnd(ScaleGestureDetector detector) {
        }

        @Override
        public boolean singleFingeronSlipProcess(MotionEvent e1, MotionEvent e2, float dx, float dy) {
            return false;
        }

        @Override
        public boolean singleFingerSlipAction(AiwaysGestureManager.GestureEvent gestureEvent, MotionEvent startEvent, MotionEvent endEvent, float velocity) {
            switch (gestureEvent) {
                case SINGLE_GINGER_LEFT_SLIP:
                    DeviceManager.getInstance().requestSendTouchEvent(VNConstant.TouchEvent.SLIP_LEFT);
                    break;
                case SINGLE_GINGER_RIGHT_SLIP:
                    DeviceManager.getInstance().requestSendTouchEvent(VNConstant.TouchEvent.SLIP_RIGHT);
                    break;
                case SINGLE_GINGER_UP_SLIP:
                    DeviceManager.getInstance().requestSendTouchEvent(VNConstant.TouchEvent.SLIP_UP);
                    break;
                case SINGLE_GINGER_DOWN_SLIP:
                    DeviceManager.getInstance().requestSendTouchEvent(VNConstant.TouchEvent.SLIP_DOWN);
                    break;
                default:
            }
            return false;
        }

        @Override
        public boolean mutiFingerSlipProcess(AiwaysGestureManager.GestureEvent gestureEvent, float startX, float startY, float endX, float endY, float moveX, float moveY) {
            return false;
        }

        @Override
        public boolean mutiFingerSlipAction(AiwaysGestureManager.GestureEvent gestureEvent, float startX, float startY, float endX, float endY, float velocityX, float velocityY) {
            return false;
        }
    };

    private static ColorMatrixColorFilter createLumaToGreenFilter() {
        float r = 0.299f;
        float g = 0.587f;
        float b = 0.114f;
        return new ColorMatrixColorFilter(new ColorMatrix(new float[]{
                0, 0, 0, 0, 0,
                0, 0, 0, 0, 255,
                0, 0, 0, 0, 0,
                r, g, b, 0, 0
        }));
    }

    private int dpToPx(int dp) {
        return Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, dp, getResources().getDisplayMetrics()));
    }
}
