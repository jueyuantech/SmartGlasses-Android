package com.jueyuantech.glasses;

import android.content.Context;
import android.content.Intent;
import android.text.TextUtils;

import androidx.annotation.NonNull;
import androidx.core.content.ContextCompat;

import com.google.gson.Gson;
import com.jueyuantech.glasses.device.DeviceManager;
import com.jueyuantech.glasses.net.bean.v2.LatestFwInfoV2;
import com.jueyuantech.glasses.net.bean.v2.LatestFwRspV2;
import com.jueyuantech.glasses.scene.ota.OtaForGlassesService;
import com.jueyuantech.glasses.scene.ota.OtaForGlassesStore;
import com.jueyuantech.glasses.util.LogUtil;
import com.jueyuantech.glasses.util.MmkvUtil;
import com.jueyuantech.venussdk.bean.VNDeviceInfo;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

public final class FirmwareUpdateNoticeManager {

    private static final String KEY_HAS_NEW_PREFIX = "fw_update_has_new_";
    private static final String KEY_LAST_CHECK_PREFIX = "fw_update_last_check_";
    private static final String KEY_SILENT_OTA_ENABLED = "fw_update_silent_ota_enabled";
    private static final String KEY_LOCAL_UPGRADE_ENTRY_ENABLED = "fw_update_local_upgrade_entry_enabled";
    private static final long CHECK_INTERVAL_MS = 12L * 60L * 60L * 1000L;
    /** 静默因「电量尚未上报」等瞬时原因未启动时的短重试窗口（相对 12h 门槛提前的量）。 */
    private static final long CHECK_RETRY_FAST_MS = 2L * 60L * 1000L;
    private static final Gson GSON = new Gson();
    private static final Set<String> IN_FLIGHT_SN_SET =
            Collections.synchronizedSet(new HashSet<String>());
    private static final Set<SilentReadyPromptListener> PROMPT_LISTENERS =
            Collections.synchronizedSet(new HashSet<SilentReadyPromptListener>());

    /**
     * 「静默已完成、可直接升级」的提示回调：由检测侧复查云端确认后回调宿主弹窗。
     *
     * <p>返回 {@code true} 表示宿主已接管本次提示（后续按 12h 计）；返回 {@code false} 表示当前
     * 不便提示（如已退到后台），检测侧保持 lastCheck 过期，以便下次进入前台立即重试。</p>
     */
    public interface SilentReadyPromptListener {
        boolean onSilentReadyPrompt(@NonNull LatestFwInfoV2 fwInfo);
    }

    private FirmwareUpdateNoticeManager() {
    }

    public static void addSilentReadyPromptListener(@NonNull SilentReadyPromptListener listener) {
        PROMPT_LISTENERS.add(listener);
    }

    public static void removeSilentReadyPromptListener(@NonNull SilentReadyPromptListener listener) {
        PROMPT_LISTENERS.remove(listener);
    }

    public static void checkForCurrentDeviceIfNeeded() {
        boolean bound = DeviceManager.getInstance().isBound();
        boolean hasToken = UserManager.getInstance().hasToken();
        LogUtil.i("[fw-check] check start, bound=" + bound + ", hasToken=" + hasToken);
        if (!bound || !hasToken) {
            return;
        }

        VNDeviceInfo deviceInfo = DeviceManager.getInstance().getDeviceInfo();
        if (deviceInfo == null) {
            LogUtil.i("[fw-check] skip: deviceInfo null");
            return;
        }

        final String sn = getDeviceSn(deviceInfo);
        if (TextUtils.isEmpty(sn)) {
            LogUtil.i("skip fw startup check: sn empty");
            return;
        }

        long lastCheckTime = MmkvUtil.decodeLong(getLastCheckKey(sn));
        long sinceLastCheckMs = System.currentTimeMillis() - lastCheckTime;
        if (lastCheckTime > 0L && sinceLastCheckMs < CHECK_INTERVAL_MS) {
            LogUtil.i("[fw-check] skip: within 12h, lastCheck=" + lastCheckTime
                    + ", elapsedMin=" + (sinceLastCheckMs / 60000L)
                    + ", remainMin=" + ((CHECK_INTERVAL_MS - sinceLastCheckMs) / 60000L));
            return;
        }

        if (!IN_FLIGHT_SN_SET.add(sn)) {
            LogUtil.i("[fw-check] skip: in flight, sn=" + sn);
            return;
        }

        // TODO backend service

    }

    /**
     * [调试入口] 强制检测固件更新，跳过 12 小时间隔判断。
     * 用于调试时模拟特定设备信息，测试静默下载+传输流程。
     */
    public static void checkForDebug(String manufacturer, String model, String edition, String fwVer) {
        checkWithParams(manufacturer, model, edition, fwVer);
    }

    /**
     * 调试入口：用当前已连接眼镜的真实设备信息强制检测固件并触发静默下载+传输，
     * 不写死厂商/型号/版本参数。
     */
    public static void checkSilentWithRealDevice() {
        if (!isSilentOtaEnabled()) {
            LogUtil.i("[fw-check] 调试检测跳过: silent ota disabled");
            return;
        }
        VNDeviceInfo deviceInfo = DeviceManager.getInstance().getDeviceInfo();
        if (deviceInfo == null) {
            return;
        }
        checkWithParams(
                deviceInfo.getManufacturer(),
                deviceInfo.getModel(),
                deviceInfo.getEdition(),
                deviceInfo.getFwVer());
    }

    private static void checkWithParams(String manufacturer, String model, String edition, String fwVer) {
        if (!DeviceManager.getInstance().isBound() || !UserManager.getInstance().hasToken()) {
            LogUtil.i("[fw-check] 调试检测跳过: bound/hasToken 不满足");
            return;
        }
        final String sn = getDeviceSn(DeviceManager.getInstance().getDeviceInfo());
        if (TextUtils.isEmpty(sn)) {
            LogUtil.i("[fw-check] 调试检测跳过: sn empty");
            return;
        }
        // 清掉正在进行的标记，允许强制重发
        IN_FLIGHT_SN_SET.remove(sn);

        // TODO backend service
    }

    public static boolean hasNewVersionForCurrentDevice() {
        VNDeviceInfo deviceInfo = DeviceManager.getInstance().getDeviceInfo();
        String sn = getDeviceSn(deviceInfo);
        if (TextUtils.isEmpty(sn)) {
            return false;
        }
        return MmkvUtil.decodeBoolean(getHasNewKey(sn));
    }

    public static void updateCurrentDeviceHasNewVersion(boolean hasNewVersion) {
        VNDeviceInfo deviceInfo = DeviceManager.getInstance().getDeviceInfo();
        String sn = getDeviceSn(deviceInfo);
        if (TextUtils.isEmpty(sn)) {
            return;
        }
        MmkvUtil.encode(getHasNewKey(sn), hasNewVersion);
    }

    public static void ignoreCurrentDeviceNewVersion() {
        VNDeviceInfo deviceInfo = DeviceManager.getInstance().getDeviceInfo();
        String sn = getDeviceSn(deviceInfo);
        if (TextUtils.isEmpty(sn)) {
            return;
        }
        MmkvUtil.encode(getHasNewKey(sn), false);
        MmkvUtil.encode(getLastCheckKey(sn), System.currentTimeMillis());
    }

    public static boolean isSilentOtaEnabled() {
        return (boolean) MmkvUtil.decode(KEY_SILENT_OTA_ENABLED, false);
    }

    public static void setSilentOtaEnabled(boolean enabled) {
        MmkvUtil.encode(KEY_SILENT_OTA_ENABLED, enabled);
    }

    /**
     * 「本地固件升级入口」开关：仅控制设备信息页是否显示本地升级入口，
     * 默认关闭（正式包无入口），开关在工程模式页切换。
     */
    public static boolean isLocalUpgradeEntryEnabled() {
        return (boolean) MmkvUtil.decode(KEY_LOCAL_UPGRADE_ENTRY_ENABLED, true);
    }

    public static void setLocalUpgradeEntryEnabled(boolean enabled) {
        MmkvUtil.encode(KEY_LOCAL_UPGRADE_ENTRY_ENABLED, enabled);
    }

    /**
     * 触发静默准备：后台自动完成固件下载 + 传输两阶段
     * 仅 H6 眼镜直连包触发；Service 内部判断是否已在运行（避免重复触发）。
     * 静默模式下出错不提示用户，只记日志，下次检测周期再重试。
     */
    private static void triggerSilentPrepare(@NonNull String fwInfoJson) {
        if (!isSilentOtaEnabled()) {
            LogUtil.i("skip silent prepare: feature disabled");
            return;
        }
        try {
            Context context = MyApplication.getInstance();
            if (context == null) {
                LogUtil.w("skip silent prepare: context null");
                return;
            }
            Intent intent = new Intent(context, OtaForGlassesService.class);
            intent.setAction(OtaForGlassesService.ACTION_SILENT_PREPARE);
            intent.putExtra(OtaForGlassesService.EXTRA_FW_INFO_JSON, fwInfoJson);
            ContextCompat.startForegroundService(context, intent);
            LogUtil.i("silent prepare triggered by firmware check");
        } catch (Exception e) {
            LogUtil.w("trigger silent prepare failed: " + e.getMessage());
        }
    }

    /**
     * 静默准备回执：本轮检测视为「有效」，按 12h 门槛计。
     * 进入下载态、或属确定性失败（电量不足 / 无直连包 / 目录异常 / 已有任务等）时由 Service 调用。
     */
    public static void markSilentCheckConsumed(String sn) {
        if (TextUtils.isEmpty(sn)) {
            return;
        }
        refreshLastCheck(sn);
        LogUtil.i("[fw-check] silent outcome=consumed sn=" + sn);
    }

    /**
     * 静默准备回执：因「电量尚未上报」等瞬时原因未启动，按短窗口计，
     * 稍后由常规触发点（回前台 / 连接成功）自动重试。电量确实不足等持续性原因不走此路（等 12h）。
     */
    public static void markSilentCheckRetryFast(String sn) {
        if (TextUtils.isEmpty(sn)) {
            return;
        }
        // 令 now 前进 CHECK_RETRY_FAST_MS 后，(now' - lastCheck) 恰好达到 12h 门槛。
        long lastCheck = System.currentTimeMillis() - CHECK_INTERVAL_MS + CHECK_RETRY_FAST_MS;
        MmkvUtil.encode(getLastCheckKey(sn), lastCheck);
        LogUtil.i("[fw-check] silent outcome=retry-fast sn=" + sn
                + ", retryInMin=" + (CHECK_RETRY_FAST_MS / 60000L));
    }

    /** 刷新 lastCheck：统一入口，便于日志与口径一致。 */
    private static void refreshLastCheck(String sn) {
        long now = System.currentTimeMillis();
        MmkvUtil.encode(getLastCheckKey(sn), now);
        LogUtil.i("[fw-check] lastCheck updated sn=" + sn + ", at=" + now);
    }

    /**
     * 静默已完成（就绪包待升级）时的特殊回执：把 lastCheck 置为「已过期」，
     * 使用户下次进入 App / 连接成功时立即通过 12h 门槛、复查云端并弹窗提示，
     * 无需等待常规的 12h 周期。
     */
    public static void markSilentCheckReadyForPrompt(String sn) {
        if (TextUtils.isEmpty(sn)) {
            return;
        }
        long expired = System.currentTimeMillis() - CHECK_INTERVAL_MS - 1000L;
        MmkvUtil.encode(getLastCheckKey(sn), expired);
        LogUtil.i("[fw-check] silent outcome=ready-for-prompt sn=" + sn
                + ", lastCheck expired for next entry");
    }

    /**
     * 「稍后更新」：等同忽略本轮提示，按 12h 重计（红点保留，仅推迟弹窗）。
     * 12h 后或下次进入 App 复查时若静默就绪仍在，将再次提示。
     */
    public static void postponeSilentReadyPrompt() {
        VNDeviceInfo deviceInfo = DeviceManager.getInstance().getDeviceInfo();
        String sn = getDeviceSn(deviceInfo);
        if (TextUtils.isEmpty(sn)) {
            return;
        }
        refreshLastCheck(sn);
        LogUtil.i("[fw-check] silent ready prompt postponed sn=" + sn);
    }

    /** 本地「静默就绪」的已暂存版本是否与云端最新版本一致（比较 B 同口径）。 */
    private static boolean silentReadyMatchesCloud(String sn, String cloudVerName) {
        if (TextUtils.isEmpty(sn) || TextUtils.isEmpty(cloudVerName)) {
            return false;
        }
        return OtaForGlassesStore.isSilentReady(sn)
                && cloudVerName.equals(OtaForGlassesStore.getSilentReadyVersion(sn));
    }

    /** 回调宿主弹窗提示；任一听者接管即视为已提示（返回 true）。 */
    private static boolean notifySilentReadyPrompt(@NonNull LatestFwInfoV2 fwInfo) {
        List<SilentReadyPromptListener> snapshot;
        synchronized (PROMPT_LISTENERS) {
            snapshot = new ArrayList<>(PROMPT_LISTENERS);
        }
        boolean handled = false;
        for (SilentReadyPromptListener listener : snapshot) {
            if (listener.onSilentReadyPrompt(fwInfo)) {
                handled = true;
            }
        }
        return handled;
    }

    /** 把 V2 响应关键字段拼成一行，便于日志比对云端版本与本地版本。 */
    private static String describeV2(LatestFwRspV2 rsp) {
        LatestFwInfoV2 data = rsp == null ? null : rsp.getData();
        if (data == null) {
            return "rspData=null";
        }
        return "rspId=" + data.getId()
                + ", rspVerCode=" + data.getVerCode()
                + ", rspVerName=" + data.getVerName()
                + ", byCasePackage=" + (data.getByCasePackage() == null ? "null" : "yes")
                + ", directPackage=" + (data.getDirectPackage() == null ? "null" : "yes");
    }

    private static String getDeviceSn(VNDeviceInfo deviceInfo) {
        return deviceInfo == null ? "" : deviceInfo.getSn();
    }

    /** 当前已连接设备的实际固件版本串；取不到时返回空串。 */
    @NonNull
    private static String currentFwVer() {
        VNDeviceInfo deviceInfo = DeviceManager.getInstance().getDeviceInfo();
        String fwVer = deviceInfo == null ? null : deviceInfo.getFwVer();
        return fwVer == null ? "" : fwVer;
    }

    private static String getHasNewKey(String sn) {
        return KEY_HAS_NEW_PREFIX + sn;
    }

    private static String getLastCheckKey(String sn) {
        return KEY_LAST_CHECK_PREFIX + sn;
    }
}
