package com.jueyuantech.glasses;

import static com.jueyuantech.glasses.common.Constants.MMKV_NOTIFICATION_FAVORITE_PKG_SET_KEY;
import static com.jueyuantech.glasses.common.Constants.MMKV_NOTIFICATION_PUSH_KEY;
import static com.jueyuantech.glasses.common.Constants.MMKV_NOTIFICATION_PUSH_PKG_SET_KEY;
import static com.jueyuantech.glasses.common.Constants.NOTIFICATION_PUSH_DISABLED;
import static com.jueyuantech.glasses.common.Constants.NOTIFICATION_PUSH_ENABLED;

import android.content.ComponentName;
import android.content.Context;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.text.TextUtils;

import androidx.core.app.NotificationManagerCompat;

import com.jueyuantech.glasses.util.LogUtil;
import com.jueyuantech.glasses.util.MmkvUtil;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

public class NotificationPushManager {

    private volatile static NotificationPushManager mInstance;

    private Context mContext;

    private List<PackageInfo> mPkgList = new ArrayList<>();
    private PackageManager mPackageManager;

    private NotificationPushManager() {

    }

    public static NotificationPushManager getInstance() {
        if (mInstance == null) {
            synchronized (NotificationPushManager.class) {
                if (mInstance == null) {
                    mInstance = new NotificationPushManager();
                }
            }
        }
        return mInstance;
    }

    public void init(Context context) {
        mContext = context;
        mPackageManager = mContext.getPackageManager();

        if (!isNotificationListenerEnabled()) {
            return;
        }

        if (!isPushEnable()) {
            return;
        }

        initData();
    }

    private void initData() {
        initPkgList();
        loadAllowedPkg();
        loadFavoritePkg();
    }

    public void release() {

    }

    public List<PackageInfo> getPkgList() {
        return mPkgList;
    }

    public void setPushEnable(boolean enable) {
        // TODO start of stop service
        if (enable) {
            MmkvUtil.encode(MMKV_NOTIFICATION_PUSH_KEY, NOTIFICATION_PUSH_ENABLED);
            wakeup();

            initData();
            //startService();
        } else {
            MmkvUtil.encode(MMKV_NOTIFICATION_PUSH_KEY, NOTIFICATION_PUSH_DISABLED);
            //stopService();
        }
    }

    public boolean isPushEnable() {
        int notificationPush = MmkvUtil.decodeInt(MMKV_NOTIFICATION_PUSH_KEY);
        return NOTIFICATION_PUSH_ENABLED == notificationPush;
    }

    private void initPkgList() {
        mPkgList.clear();
        List<PackageInfo> pkgList = mPackageManager.getInstalledPackages(PackageManager.GET_PERMISSIONS);
        for (int i = 0; i < pkgList.size(); i++) {
            boolean hasPostNotificationPermission = false;
            PackageInfo packageInfo = pkgList.get(i);
            if (null != packageInfo.requestedPermissions) {
                for (String permission : packageInfo.requestedPermissions) {
                    if ("android.permission.POST_NOTIFICATIONS".equals(permission)) {
                        // FIXME has AND granted
                        hasPostNotificationPermission = true;
                        break;
                    }
                }
            }

            if (hasPostNotificationPermission) {
                mPkgList.add(packageInfo);
            }
        }
    }

    /**
     * 切换通知监听器服务
     */
    private void wakeup() {
        LogUtil.mark();
        mPackageManager.setComponentEnabledSetting(new ComponentName(mContext, NotificationPushListenerService.class),
                PackageManager.COMPONENT_ENABLED_STATE_DISABLED, PackageManager.DONT_KILL_APP);

        mPackageManager.setComponentEnabledSetting(new ComponentName(mContext, NotificationPushListenerService.class),
                PackageManager.COMPONENT_ENABLED_STATE_ENABLED, PackageManager.DONT_KILL_APP);
    }

    public boolean isNotificationListenerEnabled() {
        Set<String> packageNames = NotificationManagerCompat.getEnabledListenerPackages(mContext);
        if (packageNames.contains(mContext.getPackageName())) {
            return true;
        }
        return false;
    }

    // ==================== 允许推送的包名集合 ====================

    private Set<String> mAllowedPkgSet = new HashSet<>();

    /**
     * 默认允许推送的包名，同时也是默认常用应用。
     */
    public Set<String> getDefaultAllowedPkgs() {
        Set<String> defaults = new LinkedHashSet<>();
        defaults.add("com.tencent.mobileqq"); //QQ
        defaults.add("com.tencent.mm"); //WX 微信
        defaults.add("com.android.mms"); //MMS 短信
        defaults.add("com.hihonor.mms"); //HONOR 荣耀短信
        defaults.add("com.google.android.apps.messaging"); //Google Messages
        defaults.add("com.android.incallui"); //来电
        defaults.add("com.android.server.telecom"); //未接来电
        defaults.add("com.tencent.wework"); //企业微信
        defaults.add("com.alibaba.android.rimet"); //钉钉
        defaults.add("com.ss.android.ugc.aweme"); //抖音
        defaults.add("com.sina.weibo"); //微博
        defaults.add("com.netease.cloudmusic"); //网易云音乐
        defaults.add("com.eg.android.AlipayGphone"); //支付宝
        defaults.add("com.taobao.taobao"); //淘宝
        defaults.add("com.xunmeng.pindu"); //拼多多
        defaults.add("com.jingdong.app.mall"); //京东
        return defaults;
    }

    public void resetAllowedPkgSet() {
        mAllowedPkgSet.clear();
        mAllowedPkgSet.addAll(getDefaultAllowedPkgs());

        saveAllowedPkg();
        loadAllowedPkg();

        // 恢复默认时，常用应用也回到默认
        resetFavoritePkgSet();
    }

    public void selectAllPkg() {
        mAllowedPkgSet.clear();
        for (PackageInfo packageInfo : mPkgList) {
            mAllowedPkgSet.add(packageInfo.packageName);
        }
        saveAllowedPkg();
        loadAllowedPkg();
    }

    public void unselectAllPkg() {
        mAllowedPkgSet.clear();
        saveAllowedPkg();
        loadAllowedPkg();
    }

    public void addPkgToAllowed(String pkgName) {
        if (TextUtils.isEmpty(pkgName)) {
            return;
        }
        if (!isPkgAllowed(pkgName)) {
            mAllowedPkgSet.add(pkgName);

            saveAllowedPkg();
            loadAllowedPkg();
        }
    }

    public void removePkgFromAllowed(String pkgName) {
        if (TextUtils.isEmpty(pkgName)) {
            return;
        }
        if (isPkgAllowed(pkgName)) {
            mAllowedPkgSet.remove(pkgName);

            saveAllowedPkg();
            loadAllowedPkg();
        }
    }

    public boolean isPkgAllowed(String pkgName) {
        if (TextUtils.isEmpty(pkgName)) {
            return false;
        }

        return mAllowedPkgSet.contains(pkgName);
    }

    private void saveAllowedPkg() {
        MmkvUtil.encodeSet(MMKV_NOTIFICATION_PUSH_PKG_SET_KEY, mAllowedPkgSet);
    }

    private void loadAllowedPkg() {
        mAllowedPkgSet.clear();
        mAllowedPkgSet.addAll(MmkvUtil.decodeStringSet(MMKV_NOTIFICATION_PUSH_PKG_SET_KEY));
    }

    // ==================== 常用应用包名集合 ====================

    private final Set<String> mFavoritePkgSet = new HashSet<>();

    /**
     * 默认常用应用，与默认允许推送的应用保持一致。
     */
    public Set<String> getDefaultFavoritePkgs() {
        return getDefaultAllowedPkgs();
    }

    public void resetFavoritePkgSet() {
        mFavoritePkgSet.clear();
        mFavoritePkgSet.addAll(getDefaultFavoritePkgs());
        saveFavoritePkg();
        loadFavoritePkg();
    }



    /**
     * 返回常用应用列表中、且当前已安装的 PackageInfo，保持 mPkgList 中的顺序。
     */
    public List<PackageInfo> getFavoritePkgList() {
        List<PackageInfo> result = new ArrayList<>();
        for (PackageInfo info : mPkgList) {
            if (mFavoritePkgSet.contains(info.packageName)) {
                result.add(info);
            }
        }
        return result;
    }

    /**
     * 返回非常用应用列表中、且当前已安装的 PackageInfo，保持 mPkgList 中的顺序。
     */
    public List<PackageInfo> getOtherPkgList() {
        List<PackageInfo> result = new ArrayList<>();
        for (PackageInfo info : mPkgList) {
            if (!mFavoritePkgSet.contains(info.packageName)) {
                result.add(info);
            }
        }
        return result;
    }

    private void saveFavoritePkg() {
        MmkvUtil.encodeSet(MMKV_NOTIFICATION_FAVORITE_PKG_SET_KEY, mFavoritePkgSet);
    }

    private void loadFavoritePkg() {
        mFavoritePkgSet.clear();
        Set<String> saved = MmkvUtil.decodeStringSet(MMKV_NOTIFICATION_FAVORITE_PKG_SET_KEY);
        if (saved == null) {
            // 首次使用，写入默认常用应用
            mFavoritePkgSet.addAll(getDefaultFavoritePkgs());
            saveFavoritePkg();
        } else {
            mFavoritePkgSet.addAll(saved);
        }
    }
}
