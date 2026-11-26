package com.jueyuantech.glasses;

import android.annotation.SuppressLint;
import android.app.Dialog;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.drawable.Drawable;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.view.animation.Animation;
import android.view.animation.RotateAnimation;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.RadioGroup;
import android.widget.RelativeLayout;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.widget.SwitchCompat;
import androidx.core.app.NotificationManagerCompat;
import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.bumptech.glide.Glide;
import com.jueyuantech.glasses.common.Constants;
import com.jueyuantech.glasses.common.TestModeGate;
import com.jueyuantech.glasses.device.DeviceManager;
import com.jueyuantech.glasses.util.BitmapUtil;
import com.jueyuantech.glasses.util.ToastUtil;
import com.jueyuantech.venussdk.VNCommon;
import com.jueyuantech.venussdk.VNUtils;
import com.jueyuantech.venussdk.bean.TimeConfig;
import com.jueyuantech.venussdk.bean.VNNotificationInfo;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Random;

public class NotificationPushConfigActivity extends AppCompatActivity implements View.OnClickListener {


    private static final int GRID_SPAN_COUNT = 4;
    private RelativeLayout mNotificationPushContainerRl;
    private SwitchCompat mNotificationPushStateTv;
    private Button mPkgResetBtn;
    private Button mPkgSelectAllBtn;
    private Button mPkgUnselectAllBtn;
    private View mNotificationTestConfigContainer;
    private View mAppContentLl;

    private ImageView mBackIv;

    private RecyclerView mFavoriteRcv;
    private RecyclerView mOtherRcv;
    private FavoriteFlowAdapter mFavoriteAdapter;
    private FavoriteFlowAdapter mOtherAdapter;

    private RelativeLayout mOtherHeaderRl;
    private ImageView mExpandArrowIv;
    /** 其他应用区域是否展开，默认折叠 */
    private boolean mOtherExpanded = false;

    private final ArrayList<PackageInfo> mFavoriteList = new ArrayList<>();
    private final ArrayList<PackageInfo> mOtherList = new ArrayList<>();
    private PackageManager packageManager;

    private NotificationPushManager mNotificationPushManager;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_notification_config);

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            getWindow().addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS);
            getWindow().clearFlags(WindowManager.LayoutParams.FLAG_TRANSLUCENT_STATUS);
            getWindow().setStatusBarColor(getColor(R.color.bg_main_gradient_start));
        }

        mBackIv = findViewById(R.id.iv_back);
        mBackIv.setOnClickListener(this);

        packageManager = getPackageManager();
        mNotificationPushManager = NotificationPushManager.getInstance();

        mNotificationPushContainerRl = findViewById(R.id.rl_container_notification_push);
        mNotificationPushContainerRl.setOnClickListener(this);
        mNotificationPushStateTv = findViewById(R.id.tv_state_notification_push);

        mPkgResetBtn = findViewById(R.id.btn_pkg_reset);
        mPkgResetBtn.setOnClickListener(this);
        mPkgSelectAllBtn = findViewById(R.id.btn_pkg_select_all);
        mPkgSelectAllBtn.setOnClickListener(this);
        mPkgUnselectAllBtn = findViewById(R.id.btn_pkg_unselect_all);
        mPkgUnselectAllBtn.setOnClickListener(this);
        mNotificationTestConfigContainer = findViewById(R.id.rl_footer);
        mAppContentLl = findViewById(R.id.ll_app_content);

        // 常用应用
        mFavoriteRcv = findViewById(R.id.rcv_favorite);
        mFavoriteRcv.setLayoutManager(new GridLayoutManager(this, GRID_SPAN_COUNT));
        mFavoriteAdapter = new FavoriteFlowAdapter(this, mFavoriteList);
        mFavoriteRcv.setAdapter(mFavoriteAdapter);

        // 其他应用
        mOtherRcv = findViewById(R.id.rcv_other);
        mOtherRcv.setLayoutManager(new GridLayoutManager(this, GRID_SPAN_COUNT));
        mOtherAdapter = new FavoriteFlowAdapter(this, mOtherList);
        mOtherRcv.setAdapter(mOtherAdapter);

        // 其他应用折叠/展开标题
        mOtherHeaderRl = findViewById(R.id.rl_header_other);
        mOtherHeaderRl.setOnClickListener(this);
        mExpandArrowIv = findViewById(R.id.iv_expand_arrow);
        applyOtherExpandedState(false);

        initNotiTestView();
    }

    @Override
    protected void onResume() {
        super.onResume();

        updateUI();
    }

    @SuppressLint("NotifyDataSetChanged")
    @Override
    public void onClick(View v) {
        switch (v.getId()) {
            case R.id.iv_back:
                onBackPressed();
                break;
            case R.id.rl_container_notification_push:
                switchNotificationPush();
                break;
            case R.id.btn_pkg_reset:
                mNotificationPushManager.resetAllowedPkgSet();
                updateUI();
                break;
            case R.id.btn_pkg_select_all:
                mNotificationPushManager.selectAllPkg();
                mFavoriteAdapter.notifyDataSetChanged();
                mOtherAdapter.notifyDataSetChanged();
                break;
            case R.id.btn_pkg_unselect_all:
                mNotificationPushManager.unselectAllPkg();
                mFavoriteAdapter.notifyDataSetChanged();
                mOtherAdapter.notifyDataSetChanged();
                break;
            case R.id.rl_header_other:
                mOtherExpanded = !mOtherExpanded;
                applyOtherExpandedState(true);
                break;
            case R.id.btn_generate_id:
                generateNewNotificationId();
                break;
            case R.id.btn_send_test_notification:
                sendConfiguredTestNotification();
                break;
            default:
        }
    }

    /**
     * 应用其他应用区域的展开/折叠状态
     */
    private void applyOtherExpandedState(boolean animate) {
        mOtherRcv.setVisibility(mOtherExpanded ? View.VISIBLE : View.GONE);

        float targetRotation = mOtherExpanded ? 180f : 0f;
        if (animate) {
            RotateAnimation anim = new RotateAnimation(
                    mExpandArrowIv.getRotation(), targetRotation,
                    Animation.RELATIVE_TO_SELF, 0.5f,
                    Animation.RELATIVE_TO_SELF, 0.5f);
            anim.setDuration(200);
            anim.setFillAfter(true);
            mExpandArrowIv.startAnimation(anim);
        } else {
            mExpandArrowIv.setRotation(targetRotation);
        }
    }

    @SuppressLint("NotifyDataSetChanged")
    private void updateUI() {
        updateNotificationTestConfigVisibility();

        boolean enable = mNotificationPushManager.isPushEnable();
        mNotificationPushStateTv.setChecked(enable);
        mAppContentLl.setAlpha(enable ? 1.0f : 0.4f);
        mAppContentLl.setEnabled(enable);
        mPkgResetBtn.setEnabled(enable);
        mPkgSelectAllBtn.setEnabled(enable);
        mPkgUnselectAllBtn.setEnabled(enable);
        mPkgResetBtn.setAlpha(enable ? 1.0f : 0.4f);
        mPkgSelectAllBtn.setAlpha(enable ? 1.0f : 0.4f);
        mPkgUnselectAllBtn.setAlpha(enable ? 1.0f : 0.4f);

        // 重新拉取应用列表（常用 / 其他）
        mFavoriteList.clear();
        mFavoriteList.addAll(mNotificationPushManager.getFavoritePkgList());
        mFavoriteAdapter.notifyDataSetChanged();

        mOtherList.clear();
        mOtherList.addAll(mNotificationPushManager.getOtherPkgList());
        mOtherAdapter.notifyDataSetChanged();
    }

    private void updateNotificationTestConfigVisibility() {
        if (mNotificationTestConfigContainer == null) {
            return;
        }
        mNotificationTestConfigContainer.setVisibility(TestModeGate.isEnabled() ? View.VISIBLE : View.GONE);
    }

    private void switchNotificationPush() {
        if (mNotificationPushManager.isPushEnable()) {
            mNotificationPushManager.setPushEnable(false);
        } else {
            if (NotificationPushManager.getInstance().isNotificationListenerEnabled()) {
                mNotificationPushManager.setPushEnable(true);
            } else {
                showGrantPermissionDialog();
            }
        }

        updateUI();
    }

    private void showGrantPermissionDialog() {
        AlertDialog.Builder builder = new AlertDialog.Builder(this);
        builder.setTitle(R.string.permission_dialog_notification_title);
        builder.setMessage(R.string.permission_dialog_notification_content);
        builder.setNegativeButton(R.string.btn_cancel, null);

        builder.setPositiveButton(R.string.btn_sure, new DialogInterface.OnClickListener() {
            @Override
            public void onClick(DialogInterface dialog, int which) {
                openNotificationListenSettings();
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

    public void openNotificationListenSettings() {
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


    class FavoriteFlowAdapter extends RecyclerView.Adapter<FavoriteFlowHolder> {

        public Context mContext;
        public ArrayList<PackageInfo> mPkgInfoList;

        public FavoriteFlowAdapter(Context context, ArrayList<PackageInfo> pkgInfoList) {
            mContext = context;
            mPkgInfoList = pkgInfoList;
        }

        @NonNull
        @Override
        public FavoriteFlowHolder onCreateViewHolder(ViewGroup parent, int viewType) {
            View view = LayoutInflater.from(parent.getContext()).inflate(R.layout.item_favorite_app_flow, parent, false);
            return new FavoriteFlowHolder(view);
        }

        @Override
        public void onBindViewHolder(FavoriteFlowHolder holder, @SuppressLint("RecyclerView") int position) {
            PackageInfo packageInfo = mPkgInfoList.get(position);
            Drawable icon = packageInfo.applicationInfo.loadIcon(packageManager);
            Bitmap bitmap = BitmapUtil.drawableToBitmap(icon);

            boolean allowed = mNotificationPushManager.isPkgAllowed(packageInfo.packageName);
            Glide.with(mContext).load(bitmap).into(holder.icon);

            holder.name.setText(packageInfo.applicationInfo.loadLabel(packageManager).toString());

            // 点击整个格子：切换推送开关
            holder.itemView.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    if (!mNotificationPushManager.isPushEnable()) return;
                    if (mNotificationPushManager.isPkgAllowed(packageInfo.packageName)) {
                        mNotificationPushManager.removePkgFromAllowed(packageInfo.packageName);
                    } else {
                        mNotificationPushManager.addPkgToAllowed(packageInfo.packageName);
                    }
                    notifyItemChanged(position);
                }
            });

            // 右上角勾选圈：显示推送开关状态
            holder.removeBtn.setImageResource(allowed
                    ? R.drawable.bg_radio_checked
                    : R.drawable.bg_radio_unchecked);
            holder.removeBtn.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    if (!mNotificationPushManager.isPushEnable()) return;
                    if (mNotificationPushManager.isPkgAllowed(packageInfo.packageName)) {
                        mNotificationPushManager.removePkgFromAllowed(packageInfo.packageName);
                    } else {
                        mNotificationPushManager.addPkgToAllowed(packageInfo.packageName);
                    }
                    notifyItemChanged(position);
                }
            });
        }

        @Override
        public int getItemCount() {
            return mPkgInfoList.size();
        }
    }

    class FavoriteFlowHolder extends RecyclerView.ViewHolder {
        public ImageView icon;
        public TextView name;
        public ImageView removeBtn;

        public FavoriteFlowHolder(View itemView) {
            super(itemView);
            icon = (ImageView) itemView.findViewById(R.id.iv_icon);
            name = (TextView) itemView.findViewById(R.id.tv_name);
            removeBtn = (ImageView) itemView.findViewById(R.id.btn_remove_favorite);
        }
    }

    /** 通知测试 */

    // 测试通知ID
    private int mCurrentNotificationId = 1234;
    // 通知测试配置控件
    private TextView mNotificationIdTv;
    private Button mGenerateIdBtn;
    private RadioGroup mNotificationTypeRg;
    private RadioGroup mNotificationActionRg;
    private RadioGroup mNotificationDurationRg;
    private Button mSendTestNotificationBtn;

    private void initNotiTestView() {
        mNotificationIdTv = findViewById(R.id.tv_notification_id);
        mGenerateIdBtn = findViewById(R.id.btn_generate_id);
        mGenerateIdBtn.setOnClickListener(this);

        mNotificationTypeRg = findViewById(R.id.rg_notification_type);
        mNotificationActionRg = findViewById(R.id.rg_notification_action);
        mNotificationDurationRg = findViewById(R.id.rg_notification_duration);
        mSendTestNotificationBtn = findViewById(R.id.btn_send_test_notification);
        mSendTestNotificationBtn.setOnClickListener(this);

        // 设置duration选择监听器，实现联动逻辑
        mNotificationDurationRg.setOnCheckedChangeListener(new RadioGroup.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(RadioGroup group, int checkedId) {
                if (checkedId == R.id.rb_duration_auto_close) {
                    // 当选择自动关闭时，自动选择"显示"并禁用action选择
                    mNotificationActionRg.check(R.id.rb_action_show);
                    setActionRadioGroupEnabled(false);
                } else {
                    // 当选择常驻等待关闭时，启用action选择
                    setActionRadioGroupEnabled(true);
                }
            }
        });

        // 初始化ID显示
        updateNotificationIdDisplay();
    }

    /**
     * 生成新的通知ID
     */
    private void generateNewNotificationId() {
        Random random = new Random();
        mCurrentNotificationId = random.nextInt(9000) + 1000; // 生成1000-9999的随机数
        updateNotificationIdDisplay();
    }

    /**
     * 更新通知ID显示
     */
    private void updateNotificationIdDisplay() {
        mNotificationIdTv.setText(String.valueOf(mCurrentNotificationId));
    }

    /**
     * 设置Action RadioGroup的启用状态
     */
    private void setActionRadioGroupEnabled(boolean enabled) {
        for (int i = 0; i < mNotificationActionRg.getChildCount(); i++) {
            mNotificationActionRg.getChildAt(i).setEnabled(enabled);
        }
    }

    /**
     * 获取选中的通知类型
     *
     * @return 0-用户，1-系统
     */
    private int getSelectedNotificationType() {
        int checkedId = mNotificationTypeRg.getCheckedRadioButtonId();
        if (checkedId == R.id.rb_type_system) {
            return 1;
        }
        return 0; // 默认用户
    }

    /**
     * 获取选中的通知操作
     *
     * @return 0-关闭，1-显示，2-更新
     */
    private int getSelectedNotificationAction() {
        int checkedId = mNotificationActionRg.getCheckedRadioButtonId();
        if (checkedId == R.id.rb_action_close) {
            return 0;
        } else if (checkedId == R.id.rb_action_update) {
            return 2;
        }
        return 1; // 默认显示
    }

    /**
     * 获取选中的通知持续时间
     *
     * @return 0-常驻等待关闭，3-自动关闭
     */
    private int getSelectedNotificationDuration() {
        int checkedId = mNotificationDurationRg.getCheckedRadioButtonId();
        if (checkedId == R.id.rb_duration_auto_close) {
            return 3;
        }
        return 0; // 默认常驻等待关闭
    }

    /**
     * 发送配置化的测试通知
     */
    private void sendConfiguredTestNotification() {
        if (!DeviceManager.getInstance().isDeviceConnected()) {
            ToastUtil.toast(this, "设备未连接");
            return;
        }

        int notificationType = getSelectedNotificationType();
        int notificationAction = getSelectedNotificationAction();
        int notificationDuration = getSelectedNotificationDuration();

        VNNotificationInfo notificationInfo = new VNNotificationInfo();
        notificationInfo.setId(mCurrentNotificationId);

        // 根据类型设置标题和内容
        String typeStr = notificationType == 0 ? "用户" : "系统";
        notificationInfo.setType(notificationType);

        String actionStr = "";
        switch (notificationAction) {
            case 0:
                actionStr = "关闭";
                break;
            case 1:
                actionStr = "显示";
                break;
            case 2:
                actionStr = "更新";
                break;
        }
        notificationInfo.setAction(notificationAction);

        String durationStr = notificationDuration == 0 ? "常驻等待关闭" : "自动关闭";
        notificationInfo.setDuration(notificationDuration);

        notificationInfo.setTitle(String.format("测试通知 [%s]", typeStr));
        notificationInfo.setMsg(String.format("ID: %d\n操作: %s\n持续: %s",
                mCurrentNotificationId, actionStr, durationStr));
        notificationInfo.setPostTime(System.currentTimeMillis() / 1000);

        SimpleDateFormat venusSysSdf = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss");
        TimeConfig timeConfig = new TimeConfig();
        timeConfig.setTime(venusSysSdf.format(new java.util.Date()));
        timeConfig.setTimestamp(System.currentTimeMillis());
        notificationInfo.setTimeConfig(timeConfig);

        // 设置应用图标
        try {
            Drawable appIcon = getApplicationContext().getDrawable(R.mipmap.ic_launcher);
            if (appIcon != null) {
                Bitmap iconBitmap = BitmapUtil.drawableToBitmap(appIcon);
                int model = DeviceManager.getInstance().getBoundDeviceModel();
                if (Constants.DEVICE_MODEL_H6 == model) {
                    notificationInfo.setIconBytes(VNUtils.encodeBmpBytesOTSU(iconBitmap, 32, 32, false));
                } else {
                    notificationInfo.setIconBitmap(VNUtils.encodeBmpBase64OTSU(iconBitmap, 32, 32, false));
                }
            }
        } catch (Exception e) {
            e.printStackTrace();
        }

        // 根据操作类型执行相应的通知操作
        switch (notificationAction) {
            case 0: // 关闭
                DeviceManager.getInstance().requestRemoveNotification(notificationInfo, null);
                ToastUtil.toast(this, "通知已关闭");
                break;
            case 1: // 显示
                DeviceManager.getInstance().requestAddNotification(notificationInfo, null);
                ToastUtil.toast(this, String.format("通知已发送 (ID: %d, 类型: %s, 持续: %s)",
                        mCurrentNotificationId, typeStr, durationStr));
                break;
            case 2: // 更新
                DeviceManager.getInstance().requestUpdateNotification(notificationInfo, null);
                ToastUtil.toast(this, String.format("通知已更新 (ID: %d, 类型: %s, 持续: %s)",
                        mCurrentNotificationId, typeStr, durationStr));
                break;
        }
    }
}
