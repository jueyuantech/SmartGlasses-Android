package com.jueyuantech.glasses;

import android.content.Context;

import com.jueyuantech.glasses.bean.MemberProfile;
import com.jueyuantech.glasses.util.LogUtil;
import com.jueyuantech.glasses.util.MmkvUtil;

public class UserManager {

    private static volatile UserManager singleton;
    private Context mContext;

    private static final String MMKV_KEY_USER_TOKEN = "userToken";
    private static final String MMKV_KEY_MEMBER_PROFILE = "memberProfile";

    private UserManager(Context context) {
        mContext = context.getApplicationContext();

        initUser();
    }

    public static UserManager getInstance() {
        if (singleton == null) {
            throw new IllegalStateException("UserManager is not initialized. Call init() before getInstance().");
        }
        return singleton;
    }

    /**
     * 初始化方法，应该在Application中调用
     *
     * @param context
     */
    public static void init(Context context) {
        if (singleton == null) {
            synchronized (UserManager.class) {
                if (singleton == null) {
                    singleton = new UserManager(context);
                }
            }
        }
    }

    public void initUser() {
        LogUtil.mark();
        if (hasToken()) {

        }
        if (hasToken() && loadMemberProfile() == null) {
            clearLoginState();
        }
    }

    public boolean isLoggedIn() {
        return hasToken() && hasMemberProfile();
    }

    public void login(String token) {
        // Step 1: 持久化
        saveToken(token);
    }

    public void logout() {
        clearLoginState();
    }

    public void clearLoginState() {
        removeToken();
        removeMemberProfile();
    }

    /* Token start */
    public Boolean hasToken() {
        return MmkvUtil.getInstance().have(MMKV_KEY_USER_TOKEN);
    }

    public void saveToken(String token) {
        MmkvUtil.encode(MMKV_KEY_USER_TOKEN, token);
    }

    public String loadToken() {
        return MmkvUtil.decodeString(MMKV_KEY_USER_TOKEN, "");
    }

    public void removeToken() {
        MmkvUtil.getInstance().removeKey(MMKV_KEY_USER_TOKEN);
    }
    /* Token end */

    /* MemberProfile start */
    public Boolean hasMemberProfile() {
        return MmkvUtil.getInstance().have(MMKV_KEY_MEMBER_PROFILE);
    }

    public void saveMemberProfile(MemberProfile profile) {
        MmkvUtil.getInstance().encodeParcelable(MMKV_KEY_MEMBER_PROFILE, profile);
    }

    public MemberProfile loadMemberProfile() {
        try {
            return (MemberProfile) MmkvUtil.getInstance().decodeParcelable(MMKV_KEY_MEMBER_PROFILE, MemberProfile.class);
        } catch (Throwable t) {
            LogUtil.w("loadMemberProfile failed: " + t.getMessage());
            return null;
        }
    }

    public void removeMemberProfile() {
        MmkvUtil.getInstance().removeKey(MMKV_KEY_MEMBER_PROFILE);
    }
    /* MemberProfile end */
}
