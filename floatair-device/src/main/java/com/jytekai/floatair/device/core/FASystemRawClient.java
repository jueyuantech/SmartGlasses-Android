package com.jytekai.floatair.device.core;

import com.google.gson.Gson;
import com.google.gson.reflect.TypeToken;
import com.jueyuantech.venussdk.VNConstant;
import com.jueyuantech.venussdk.VNUtils;
import com.jueyuantech.venussdk.bean.DisplayConfig;
import com.jueyuantech.venussdk.bean.HeadGestureConfig;
import com.jueyuantech.venussdk.bean.TimeConfig;
import com.jueyuantech.venussdk.bean.VNDeviceInfo;
import com.jueyuantech.venussdk.bean.VNFile;
import com.jueyuantech.venussdk.bean.VNHomeMenuConfig;
import com.jueyuantech.venussdk.bean.VNNotificationInfo;
import com.jueyuantech.venussdk.bean.VNSttInfo;
import com.jueyuantech.venussdk.bean.VNRomUsage;
import com.jueyuantech.venussdk.bean.AppConfig;
import com.jueyuantech.venussdk.bean.VNSystemConfig;
import com.jueyuantech.venussdk.bean.VNSystemStatus;
import com.jueyuantech.venussdk.cb.VNCommonCallBack;
import com.jytekai.floatair.device.core.runtime.FAH6AppRegistry;
import com.jytekai.floatair.device.core.runtime.FAH6Runtime;
import com.jytekai.floatair.device.core.runtime.FAH6RuntimeListener;
import com.jytekai.floatair.device.core.runtime.biz.FABizEnvelope;
import com.jytekai.floatair.device.core.runtime.biz.FABizPayload;
import com.jytekai.floatair.device.core.runtime.biz.FABizSessionCallback;
import com.jytekai.floatair.device.log.FALog;

import android.util.Base64;

import java.lang.reflect.Type;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;

public class FASystemRawClient {
    private static final String TAG = "FASystemRawClient";
    private static final int SYSTEM_APP_ID = 0;
    private static final Gson GSON = new Gson();
    private static final int DEFAULT_NOTIFICATION_DURATION = 0;
    private static final int NOTIFICATION_ACTION_CLOSE = 0;
    private static final int NOTIFICATION_ACTION_SHOW = 1;
    private static final int NOTIFICATION_ACTION_UPDATE = 2;

    private final FAH6Runtime runtime;
    private final List<FASystemIndListener> systemIndListeners = new CopyOnWriteArrayList<>();
    private final FAH6RuntimeListener runtimeListener = new FAH6RuntimeListener() {
        @Override
        public void onSystemBizPayloadReceived(FABizPayload payload) {
            handleSystemInd(payload);
        }
    };

    private static final class ViewNameResp {
        private String viewName;
    }

    private static final class IntValueResp {
        private Integer brightness;
        private Integer fontSize;
        private Integer inactivityTimeout;
        private Integer poweroffTimeout;
        private Integer wearDetectionEnabled;
        private Integer autoBrightnessEnabled;
        private Integer touchpadEnabled;
        private Integer idleDetectionEnabled;
        private Integer notificationEnabled;
        private Integer keywordSpottingEnabled;
        private Integer imuDoubleTapEnabled;
        private Integer displayPosition;
        private String language;
        private DisplayConfig displayConfig;
    }

    public FASystemRawClient(FAH6Runtime runtime) {
        this.runtime = runtime;
        this.runtime.addListener(runtimeListener);
    }

    public void sendRaw(int linkType, byte[] payload, int timeoutMs) {
        runtime.sendRaw(linkType, payload, timeoutMs);
    }

    public void addSystemIndListener(FASystemIndListener listener) {
        if (listener != null && !systemIndListeners.contains(listener)) {
            systemIndListeners.add(listener);
        }
    }

    public void removeSystemIndListener(FASystemIndListener listener) {
        systemIndListeners.remove(listener);
    }

    public void getDeviceInfo(VNCommonCallBack<VNDeviceInfo> callback) {
        requestObjectPayload(SYSTEM_APP_ID, "DeviceInfo", "getAll", null, VNDeviceInfo.class, callback);
    }

    public void getSystemConfig(VNCommonCallBack<VNSystemConfig> callback) {
        requestObjectPayload(SYSTEM_APP_ID, "SystemConfig", "getAll", null, VNSystemConfig.class, callback);
    }

    public void getSystemStatus(VNCommonCallBack<VNSystemStatus> callback) {
        requestObjectPayload(SYSTEM_APP_ID, "SystemStatus", "getAll", null, VNSystemStatus.class, callback);
    }

    public void getView(VNCommonCallBack<Integer> callback) {
        requestObjectPayload(SYSTEM_APP_ID, "SystemControl", "getView", null, ViewNameResp.class, new VNCommonCallBack<ViewNameResp>() {
            @Override
            public void onDelivered() {
                if (callback != null) {
                    callback.onDelivered();
                }
            }

            @Override
            public void onSuccess(ViewNameResp data) {
                if (callback != null) {
                    String name = data != null ? data.viewName : null;
                    if (name != null && name.length() > 0) {
                        name = name.trim().toLowerCase();
                    }
                    callback.onSuccess(resolveViewIdByName(name));
                }
            }

            @Override
            public void onError(int code, String msg) {
                if (callback != null) {
                    callback.onError(code, msg);
                }
            }
        });
    }

    public void setView(int viewId, VNCommonCallBack<Void> callback) {
        Map<String, Object> req = new HashMap<>();
        String viewName = resolveViewNameById(viewId);
        if (viewName != null && viewName.length() > 0) {
            req.put("viewName", viewName);
        } else {
            req.put("viewId", viewId);
        }
        requestVoidPayload(SYSTEM_APP_ID, "SystemControl", "setView", req, callback);
    }

    public void clearView(int viewId, VNCommonCallBack<Void> callback) {
        requestVoidPayload(viewId, null, "clearView", null, callback);
    }

    public void getFileList(VNCommonCallBack<List<VNFile>> callback) {
        requestFileList(null, callback);
    }

    public void getFileList(int fileType, VNCommonCallBack<List<VNFile>> callback) {
        String dir = FAFileTypeDirs.getDirByType(fileType);
        requestFileList(dir, new VNCommonCallBack<List<VNFile>>() {
            @Override
            public void onDelivered() {
                if (callback != null) {
                    callback.onDelivered();
                }
            }

            @Override
            public void onSuccess(List<VNFile> data) {
                if (callback == null) {
                    return;
                }
                List<VNFile> targetList = new ArrayList<>();
                if (data != null) {
                    for (VNFile file : data) {
                        if (file != null && file.getType() == 1 && dir.equals(file.getDir())) {
                            targetList.add(file);
                        }
                    }
                }
                callback.onSuccess(targetList);
            }

            @Override
            public void onError(int code, String msg) {
                if (callback != null) {
                    callback.onError(code, msg);
                }
            }
        });
    }

    public void getFileList(String dir, VNCommonCallBack<List<VNFile>> callback) {
        if (dir == null || dir.trim().length() == 0) {
            throw new IllegalArgumentException("dir cannot be null or empty.");
        }
        requestFileList(dir, callback);
    }

    public void setTimeConfig(TimeConfig timeConfig, VNCommonCallBack<Void> callback) {
        requestVoidPayload(SYSTEM_APP_ID, "SystemConfig", "setTimeConfig", buildTimeConfigReq(timeConfig), callback);
    }

    public void getRomUsage(VNCommonCallBack<VNRomUsage> callback) {
        requestObjectPayload(SYSTEM_APP_ID, "SystemStatus", "getRomUsage", null, VNRomUsage.class, callback);
    }

    /**
     * 主动查询设备附件（左、右两侧）的佩戴状态。
     * 对应 SystemStatus cmd = "getAttachmentState"，返回 data 形如
     * {"attachments":[{"attachmentSide":uint8,"attachmentType":uint8}]}。
     * 成功回调原样回传该 data（Map/List），由调用方自行解析。
     *
     * @param callback 成功时 onSuccess 携带原始 data，可能为 null
     */
    public void getAttachmentState(VNCommonCallBack<Object> callback) {
        requestRawPayload(SYSTEM_APP_ID, "SystemStatus", "getAttachmentState", null, callback);
    }

    public void unbind(VNCommonCallBack<Void> callback) {
        requestVoidPayload(SYSTEM_APP_ID, "SystemControl", "unbind", null, callback);
    }

    public void reboot(VNCommonCallBack<Void> callback) {
        requestVoidPayload(SYSTEM_APP_ID, "SystemControl", "reboot", null, callback);
    }

    public void recovery(VNCommonCallBack<Void> callback) {
        requestVoidPayload(SYSTEM_APP_ID, "SystemControl", "recovery", null, callback);
    }

    public void factoryReset(VNCommonCallBack<Void> callback) {
        requestVoidPayload(SYSTEM_APP_ID, "SystemControl", "factoryReset", null, callback);
    }

    public void getHomeMenuConfig(VNCommonCallBack<VNHomeMenuConfig> callback) {
        requestObjectPayload(SYSTEM_APP_ID, "SystemConfig", "getHomeMenuConfig", null, VNHomeMenuConfig.class, callback);
    }

    public void setHomeMenuConfig(VNHomeMenuConfig config, VNCommonCallBack<Void> callback) {
        requestVoidPayload(SYSTEM_APP_ID, "SystemConfig", "setHomeMenuConfig", config, callback);
    }

    public void addNotification(VNNotificationInfo notificationInfo, VNCommonCallBack<Void> callback) {
        requestVoidPayload(SYSTEM_APP_ID, "Notification", "addNotification",
                normalizeNotification(notificationInfo, true, NOTIFICATION_ACTION_SHOW), callback);
    }

    public void updateNotification(VNNotificationInfo notificationInfo, VNCommonCallBack<Void> callback) {
        requestVoidPayload(SYSTEM_APP_ID, "Notification", "updateNotification",
                normalizeNotification(notificationInfo, false, NOTIFICATION_ACTION_UPDATE), callback);
    }

    public void removeNotification(VNNotificationInfo notificationInfo, VNCommonCallBack<Void> callback) {
        Map<String, Object> req = new HashMap<>();
        if (notificationInfo != null) {
            req.put("id", normalizeNotificationId(notificationInfo.getId()));
            req.put("action", notificationInfo.getAction() == null
                    ? NOTIFICATION_ACTION_CLOSE : notificationInfo.getAction());
        }
        requestVoidPayload(SYSTEM_APP_ID, "Notification", "removeNotification", req, callback);
    }

    public void writeFile(VNFile vnFile, VNCommonCallBack<Void> callback) {
        requestVoidPayload(SYSTEM_APP_ID, "File", "writeFile", buildFileWriteReq(vnFile, false), callback);
    }

    public void writeFileByBinary(VNFile vnFile, VNCommonCallBack<Void> callback) {
        requestVoidPayload(SYSTEM_APP_ID, "File", "writeFileByBinary", buildFileWriteReq(vnFile, true), callback);
    }

    public void isFileExist(java.io.File file, int vnFileType, VNCommonCallBack<Void> callback) {
        String dir = FAFileTypeDirs.getDirByType(vnFileType);
        isFileExist(file, dir, callback);
    }

    public void isFileExist(java.io.File file, String dir, VNCommonCallBack<Void> callback) {
        VNFile vnFile = file != null ? VNUtils.initVNFile(file, dir) : null;
        if (vnFile != null) {
            requestVoidPayload(SYSTEM_APP_ID, "File", "isFileExist", buildFileExistReq(vnFile), callback);
            return;
        }

        Map<String, Object> req = new HashMap<>();
        req.put("dir", dir);
        req.put("name", file != null ? file.getName() : null);
        req.put("type", 1);
        if (file != null && file.exists() && file.isFile()) {
            req.put("size", file.length());
        }
        requestVoidPayload(SYSTEM_APP_ID, "File", "isFileExist", req, callback);
    }

    public void removeFile(VNFile vnFile, VNCommonCallBack<Void> callback) {
        Map<String, Object> req = new HashMap<>();
        if (vnFile != null) {
            req.put("dir", vnFile.getDir());
            req.put("name", vnFile.getName());
            req.put("type", vnFile.getType());
        }
        requestVoidPayload(SYSTEM_APP_ID, "File", "removeFile", req, callback);
    }

    public void clearFolder(int vnFileType, VNCommonCallBack<Void> callback) {
        String dir = FAFileTypeDirs.getDirByType(vnFileType);
        clearFolder(dir, callback);
    }

    public void clearFolder(String dir, VNCommonCallBack<Void> callback) {
        Map<String, Object> req = new HashMap<>();
        req.put("dir", dir);
        req.put("type", 0);
        requestVoidPayload(SYSTEM_APP_ID, "File", "clearFolder", req, callback);
    }

    public void getTimeConfig(VNCommonCallBack<TimeConfig> callback) {
        requestObjectPayload(SYSTEM_APP_ID, "SystemConfig", "getTimeConfig", null, TimeConfig.class, callback);
    }

    public void getBrightness(VNCommonCallBack<Integer> callback) {
        requestIntValue("SystemConfig", "getBrightness", "brightness", callback);
    }

    public void setBrightness(int brightness, VNCommonCallBack<Void> callback) {
        Map<String, Object> req = new HashMap<>();
        req.put("brightness", brightness);
        requestVoidPayload(SYSTEM_APP_ID, "SystemConfig", "setBrightness", req, callback);
    }

    public void getFontSize(VNCommonCallBack<Integer> callback) {
        requestIntValue("SystemConfig", "getFontSize", "fontSize", callback);
    }

    public void setFontSize(int fontSize, VNCommonCallBack<Void> callback) {
        Map<String, Object> req = new HashMap<>();
        req.put("fontSize", fontSize);
        requestVoidPayload(SYSTEM_APP_ID, "SystemConfig", "setFontSize", req, callback);
    }

    public void getLanguage(VNCommonCallBack<String> callback) {
        requestStringValue("SystemConfig", "getLanguage", "language", callback);
    }

    public void setLanguage(String language, VNCommonCallBack<Void> callback) {
        Map<String, Object> req = new HashMap<>();
        req.put("language", language);
        requestVoidPayload(SYSTEM_APP_ID, "SystemConfig", "setLanguage", req, callback);
    }

    public void getDisplayConfig(VNCommonCallBack<DisplayConfig> callback) {
        requestObjectValue("SystemConfig", "getDisplayConfig", "displayConfig", DisplayConfig.class, callback);
    }

    public void setDisplayConfig(DisplayConfig displayConfig, VNCommonCallBack<Void> callback) {
        Map<String, Object> req = new HashMap<>();
        req.put("displayConfig", displayConfig);
        requestVoidPayload(SYSTEM_APP_ID, "SystemConfig", "setDisplayConfig", req, callback);
    }

    public void setDisplayDistance(int distance, VNCommonCallBack<Void> callback) {
        Map<String, Object> req = new HashMap<>();
        req.put("distance", distance);
        requestVoidPayload(SYSTEM_APP_ID, "SystemConfig", "setDisplayDistance", req, callback);
    }

    public void setDisplayDistanceLevel(int level, VNCommonCallBack<Void> callback) {
        Map<String, Object> req = new HashMap<>();
        req.put("displayDistanceLevel", level);
        requestVoidPayload(SYSTEM_APP_ID, "SystemConfig", "setDisplayDistanceLevel", req, callback);
    }

    public void setDisplayPopupDepth(int depth, VNCommonCallBack<Void> callback) {
        Map<String, Object> req = new HashMap<>();
        req.put("depth", depth);
        requestVoidPayload(SYSTEM_APP_ID, "SystemConfig", "setDisplayPopupDepth", req, callback);
    }

    public void setDisplayPosition(int position, VNCommonCallBack<Void> callback) {
        Map<String, Object> req = new HashMap<>();
        req.put("displayPosition", position);
        requestVoidPayload(SYSTEM_APP_ID, "SystemConfig", "setDisplayPosition", req, callback);
    }

    public void getDisplayPosition(VNCommonCallBack<Integer> callback) {
        requestIntValue("SystemConfig", "getDisplayPosition", "displayPosition", callback);
    }

    public void openAssistant(VNCommonCallBack<Void> callback) {
        requestVoidPayload(SYSTEM_APP_ID, "SystemControl", "openAssistant", null, callback);
    }

    public void closeAssistant(VNCommonCallBack<Void> callback) {
        requestVoidPayload(SYSTEM_APP_ID, "SystemControl", "closeAssistant", null, callback);
    }

    public void openGuide(VNCommonCallBack<Void> callback) {
        requestVoidPayload(SYSTEM_APP_ID, "SystemControl", "openGuide", null, callback);
    }

    public void closeGuide(VNCommonCallBack<Void> callback) {
        requestVoidPayload(SYSTEM_APP_ID, "SystemControl", "closeGuide", null, callback);
    }

    public void updateAssistantSttInfo(VNSttInfo sttInfo, VNCommonCallBack<Void> callback) {
        requestVoidPayload(SYSTEM_APP_ID, "SystemControl", "updateAssistantSttInfo", sttInfo, callback);
    }

    public void setScreenOnScope(int scope, VNCommonCallBack<Void> callback) {
        Map<String, Object> req = new HashMap<>();
        req.put("scope", scope);
        requestVoidPayload(SYSTEM_APP_ID, "SystemControl", "setScreenOnScope", req, callback);
    }

    public void sendKeepAlive() {
        requestVoidPayload(SYSTEM_APP_ID, "SystemControl", "sendKeepAlive", null, null);
    }

    public void sendTouchEvent(int event) {
        Map<String, Object> req = new HashMap<>();
        req.put("event", event);
        requestVoidPayload(SYSTEM_APP_ID, "SystemControl", "sendTouchEvent", req, null);
    }

    public void setHeadGestureConfig(HeadGestureConfig config, VNCommonCallBack<Void> callback) {
        requestVoidPayload(SYSTEM_APP_ID, "SystemConfig", "setHeadGestureConfig", config, callback);
    }

    public void setUploadProgressVisible(int visible, VNCommonCallBack<Void> callback) {
        Map<String, Object> req = new HashMap<>();
        req.put("visible", visible);
        requestVoidPayload(SYSTEM_APP_ID, "SystemControl", "setUploadProgressVisible", req, callback);
    }

    public void showProgress(int opa, String text, VNCommonCallBack<Void> callback) {
        Map<String, Object> req = new HashMap<>();
        req.put("visible", 1);
        req.put("opa", opa);
        req.put("text", text);
        requestVoidPayload(SYSTEM_APP_ID, "SystemControl", "setProgressVisible", req, callback);
    }

    public void dismissProgress(VNCommonCallBack<Void> callback) {
        Map<String, Object> req = new HashMap<>();
        req.put("visible", 0);
        requestVoidPayload(SYSTEM_APP_ID, "SystemControl", "setProgressVisible", req, callback);
    }

    public void showToast(String text, Integer position, Integer duration, VNCommonCallBack<Void> callback) {
        Map<String, Object> req = new HashMap<>();
        req.put("text", text);
        if (position != null) {
            req.put("position", position);
        }
        if (duration != null) {
            req.put("duration", duration);
        }
        requestVoidPayload(SYSTEM_APP_ID, "Toast", "showToast", req, callback);
    }

    public void showTapMsgbox(String title, String hint, VNCommonCallBack<Void> callback) {
        Map<String, Object> req = new HashMap<>();
        req.put("title", title);
        req.put("hint", hint);
        requestVoidPayload(SYSTEM_APP_ID, "TapMsgbox", "showTapMsgbox", req, callback);
    }

    public void closeTapMsgbox(VNCommonCallBack<Void> callback) {
        requestVoidPayload(SYSTEM_APP_ID, "TapMsgbox", "closeTapMsgbox", new HashMap<>(), callback);
    }

    public void showDownloadProgress(String title, Integer progress, VNCommonCallBack<Void> callback) {
        Map<String, Object> req = new HashMap<>();
        req.put("title", title);
        if (progress != null) {
            req.put("progress", progress);
        }
        requestVoidPayload(SYSTEM_APP_ID, "TapMsgbox", "showDownloadProgress", req, callback);
    }

    public void closeDownloadProgress(VNCommonCallBack<Void> callback) {
        requestVoidPayload(SYSTEM_APP_ID, "TapMsgbox", "closeDownloadProgress", new HashMap<>(), callback);
    }

    public void setKeywordSpottingEnabled(int enabled, VNCommonCallBack<Void> callback) {
        Map<String, Object> req = new HashMap<>();
        req.put("keywordSpottingEnabled", enabled);
        requestVoidPayload(SYSTEM_APP_ID, "SystemConfig", "setKeywordSpottingEnabled", req, callback);
    }

    public void getKeywordSpottingEnabled(VNCommonCallBack<Integer> callback) {
        requestIntValue("SystemConfig", "getKeywordSpottingEnabled", "keywordSpottingEnabled", callback);
    }

    public void setSysState(int sysState, VNCommonCallBack<Void> callback) {
        Map<String, Object> req = new HashMap<>();
        req.put("sysState", sysState);
        requestVoidPayload(SYSTEM_APP_ID, "SystemStatus", "setSysState", req, callback);
    }

    public void getInactivityTimeout(VNCommonCallBack<Integer> callback) {
        requestIntValue("SystemConfig", "getInactivityTimeout", "inactivityTimeout", callback);
    }

    public void setInactivityTimeout(int timeout, VNCommonCallBack<Void> callback) {
        Map<String, Object> req = new HashMap<>();
        req.put("inactivityTimeout", timeout);
        requestVoidPayload(SYSTEM_APP_ID, "SystemConfig", "setInactivityTimeout", req, callback);
    }

    public void getPoweroffTimeout(VNCommonCallBack<Integer> callback) {
        requestIntValue("SystemConfig", "getPoweroffTimeout", "poweroffTimeout", callback);
    }

    public void setPoweroffTimeout(int timeout, VNCommonCallBack<Void> callback) {
        Map<String, Object> req = new HashMap<>();
        req.put("poweroffTimeout", timeout);
        requestVoidPayload(SYSTEM_APP_ID, "SystemConfig", "setPoweroffTimeout", req, callback);
    }

    public void getWearDetectionEnabled(VNCommonCallBack<Integer> callback) {
        requestIntValue("SystemConfig", "getWearDetectionEnabled", "wearDetectionEnabled", callback);
    }

    public void setWearDetectionEnabled(int enabled, VNCommonCallBack<Void> callback) {
        Map<String, Object> req = new HashMap<>();
        req.put("wearDetectionEnabled", enabled);
        requestVoidPayload(SYSTEM_APP_ID, "SystemConfig", "setWearDetectionEnabled", req, callback);
    }

    public void getAutoBrightnessEnabled(VNCommonCallBack<Integer> callback) {
        requestIntValue("SystemConfig", "getAutoBrightnessEnabled", "autoBrightnessEnabled", callback);
    }

    public void setAutoBrightnessEnabled(int enabled, VNCommonCallBack<Void> callback) {
        Map<String, Object> req = new HashMap<>();
        req.put("autoBrightnessEnabled", enabled);
        requestVoidPayload(SYSTEM_APP_ID, "SystemConfig", "setAutoBrightnessEnabled", req, callback);
    }

    public void getTouchpadEnabled(VNCommonCallBack<Integer> callback) {
        requestIntValue("SystemConfig", "getTouchpadEnabled", "touchpadEnabled", callback);
    }

    public void setTouchpadEnabled(int enabled, VNCommonCallBack<Void> callback) {
        Map<String, Object> req = new HashMap<>();
        req.put("touchpadEnabled", enabled);
        requestVoidPayload(SYSTEM_APP_ID, "SystemConfig", "setTouchpadEnabled", req, callback);
    }

    public void getIdleDetectionEnabled(VNCommonCallBack<Integer> callback) {
        requestIntValue("SystemConfig", "getIdleDetectionEnabled", "idleDetectionEnabled", callback);
    }

    public void setIdleDetectionEnabled(int enabled, VNCommonCallBack<Void> callback) {
        Map<String, Object> req = new HashMap<>();
        req.put("idleDetectionEnabled", enabled);
        requestVoidPayload(SYSTEM_APP_ID, "SystemConfig", "setIdleDetectionEnabled", req, callback);
    }

    public void getNotificationEnabled(VNCommonCallBack<Integer> callback) {
        requestIntValue("SystemConfig", "getNotificationEnabled", "notificationEnabled", callback);
    }

    public void setNotificationEnabled(int enabled, VNCommonCallBack<Void> callback) {
        Map<String, Object> req = new HashMap<>();
        req.put("notificationEnabled", enabled);
        requestVoidPayload(SYSTEM_APP_ID, "SystemConfig", "setNotificationEnabled", req, callback);
    }

    public void getImuDoubleTapEnabled(VNCommonCallBack<Integer> callback) {
        requestIntValue("SystemConfig", "getImuDoubleTapEnabled", "imuDoubleTapEnabled", callback);
    }

    public void setImuDoubleTapEnabled(int enabled, VNCommonCallBack<Void> callback) {
        Map<String, Object> req = new HashMap<>();
        req.put("imuDoubleTapEnabled", enabled);
        requestVoidPayload(SYSTEM_APP_ID, "SystemConfig", "setImuDoubleTapEnabled", req, callback);
    }

    public void setAppConfig(AppConfig config, VNCommonCallBack<Void> callback) {
        requestVoidPayload(SYSTEM_APP_ID, "DeviceConnection", "setAppConfig", config, callback);
    }

    private void requestFileList(String dir, VNCommonCallBack<List<VNFile>> callback) {
        Map<String, Object> req = null;
        if (dir != null) {
            req = new HashMap<>();
            req.put("dir", dir);
        }
        Type fileListType = new TypeToken<List<VNFile>>() {}.getType();
        requestTypedPayload(SYSTEM_APP_ID, "File", "getFileList", req, fileListType, new VNCommonCallBack<List<VNFile>>() {
            @Override
            public void onDelivered() {
                if (callback != null) {
                    callback.onDelivered();
                }
            }

            @Override
            public void onSuccess(List<VNFile> data) {
                if (callback == null) {
                    return;
                }
                if (dir == null) {
                    callback.onSuccess(data);
                    return;
                }
                List<VNFile> filteredList = new ArrayList<>();
                if (data != null) {
                    for (VNFile file : data) {
                        if (file != null && dir.equals(file.getDir())) {
                            filteredList.add(file);
                        }
                    }
                }
                callback.onSuccess(filteredList);
            }

            @Override
            public void onError(int code, String msg) {
                if (callback != null) {
                    callback.onError(code, msg);
                }
            }
        });
    }

    private <T> void requestObjectPayload(int appId,
                                          String biz,
                                          String cmd,
                                          Object requestData,
                                          Class<T> targetClass,
                                          VNCommonCallBack<T> callback) {
        runtime.sendBizRequest(appId, biz, cmd, requestData, new FABizSessionCallback() {
            @Override
            public void onDelivered() {
                if (callback != null) {
                    callback.onDelivered();
                }
            }

            @Override
            public void onSuccess(FABizEnvelope envelope) {
                if (callback == null) {
                    return;
                }
                Object payloadData = envelope != null && envelope.getPayload() != null
                        ? envelope.getPayload().getData()
                        : null;
                T result = convertData(payloadData, targetClass);
                if (result != null) {
                    callback.onSuccess(result);
                } else {
                    callback.onError(FAErrorCodes.BIZ_UNKNOWN_ERROR, "Parse Failed");
                }
            }

            @Override
            public void onError(int code, String message) {
                if (callback != null) {
                    callback.onError(code, message);
                }
            }
        });
    }

    private <T> void requestTypedPayload(int appId,
                                         String biz,
                                         String cmd,
                                         Object requestData,
                                         Type targetType,
                                         VNCommonCallBack<T> callback) {
        runtime.sendBizRequest(appId, biz, cmd, requestData, new FABizSessionCallback() {
            @Override
            public void onDelivered() {
                if (callback != null) {
                    callback.onDelivered();
                }
            }

            @Override
            public void onSuccess(FABizEnvelope envelope) {
                if (callback == null) {
                    return;
                }
                Object payloadData = envelope != null && envelope.getPayload() != null
                        ? envelope.getPayload().getData()
                        : null;
                T result = convertData(payloadData, targetType);
                if (result != null) {
                    callback.onSuccess(result);
                } else {
                    callback.onError(FAErrorCodes.BIZ_UNKNOWN_ERROR, "Parse Failed");
                }
            }

            @Override
            public void onError(int code, String message) {
                if (callback != null) {
                    callback.onError(code, message);
                }
            }
        });
    }

    private void requestVoidPayload(int appId, String biz, String cmd, Object requestData, VNCommonCallBack<Void> callback) {
        runtime.sendBizRequest(appId, biz, cmd, requestData, new FABizSessionCallback() {
            @Override
            public void onDelivered() {
                if (callback != null) {
                    callback.onDelivered();
                }
            }

            @Override
            public void onSuccess(FABizEnvelope envelope) {
                if (callback != null) {
                    callback.onSuccess(null);
                }
            }

            @Override
            public void onError(int code, String message) {
                if (callback != null) {
                    callback.onError(code, message);
                }
            }
        });
    }

    private void requestRawPayload(int appId, String biz, String cmd, Object requestData, VNCommonCallBack<Object> callback) {
        runtime.sendBizRequest(appId, biz, cmd, requestData, new FABizSessionCallback() {
            @Override
            public void onDelivered() {
                if (callback != null) {
                    callback.onDelivered();
                }
            }

            @Override
            public void onSuccess(FABizEnvelope envelope) {
                if (callback == null) {
                    return;
                }
                Object payloadData = envelope != null && envelope.getPayload() != null
                        ? envelope.getPayload().getData()
                        : null;
                callback.onSuccess(payloadData);
            }

            @Override
            public void onError(int code, String message) {
                if (callback != null) {
                    callback.onError(code, message);
                }
            }
        });
    }

    private Map<String, Object> buildTimeConfigReq(TimeConfig timeConfig) {
        Map<String, Object> req = new HashMap<>();
        if (timeConfig == null) {
            return req;
        }
        req.put("timestamp", timeConfig.getTimestamp());
        req.put("userFormat", timeConfig.getUserFormat());
        req.put("time", timeConfig.getTime());
        return req;
    }

    private void requestIntValue(String biz, String cmd, String field, VNCommonCallBack<Integer> callback) {
        requestObjectPayload(SYSTEM_APP_ID, biz, cmd, null, IntValueResp.class, new VNCommonCallBack<IntValueResp>() {
            @Override
            public void onDelivered() {
                if (callback != null) {
                    callback.onDelivered();
                }
            }

            @Override
            public void onSuccess(IntValueResp data) {
                if (callback == null) {
                    return;
                }
                Integer value = null;
                if (data != null) {
                    switch (field) {
                        case "brightness":
                            value = data.brightness;
                            break;
                        case "fontSize":
                            value = data.fontSize;
                            break;
                        case "inactivityTimeout":
                            value = data.inactivityTimeout;
                            break;
                        case "poweroffTimeout":
                            value = data.poweroffTimeout;
                            break;
                        case "wearDetectionEnabled":
                            value = data.wearDetectionEnabled;
                            break;
                        case "autoBrightnessEnabled":
                            value = data.autoBrightnessEnabled;
                            break;
                        case "touchpadEnabled":
                            value = data.touchpadEnabled;
                            break;
                        case "idleDetectionEnabled":
                            value = data.idleDetectionEnabled;
                            break;
                        case "notificationEnabled":
                            value = data.notificationEnabled;
                            break;
                        case "keywordSpottingEnabled":
                            value = data.keywordSpottingEnabled;
                            break;
                        case "imuDoubleTapEnabled":
                            value = data.imuDoubleTapEnabled;
                            break;
                        case "displayPosition":
                            value = data.displayPosition;
                            break;
                        default:
                    }
                }
                if (value != null) {
                    callback.onSuccess(value);
                } else {
                    callback.onError(FAErrorCodes.BIZ_UNKNOWN_ERROR, "Parse Failed");
                }
            }

            @Override
            public void onError(int code, String msg) {
                if (callback != null) {
                    callback.onError(code, msg);
                }
            }
        });
    }

    private void requestStringValue(String biz, String cmd, String field, VNCommonCallBack<String> callback) {
        requestObjectPayload(SYSTEM_APP_ID, biz, cmd, null, IntValueResp.class, new VNCommonCallBack<IntValueResp>() {
            @Override
            public void onDelivered() {
                if (callback != null) {
                    callback.onDelivered();
                }
            }

            @Override
            public void onSuccess(IntValueResp data) {
                if (callback == null) {
                    return;
                }
                String value = null;
                if (data != null) {
                    if ("language".equals(field)) {
                        value = data.language;
                    }
                }
                if (value != null) {
                    callback.onSuccess(value);
                } else {
                    callback.onError(FAErrorCodes.BIZ_UNKNOWN_ERROR, "Parse Failed");
                }
            }

            @Override
            public void onError(int code, String msg) {
                if (callback != null) {
                    callback.onError(code, msg);
                }
            }
        });
    }

    private <T> void requestObjectValue(String biz, String cmd, String field, Class<T> targetClass, VNCommonCallBack<T> callback) {
        requestObjectPayload(SYSTEM_APP_ID, biz, cmd, null, IntValueResp.class, new VNCommonCallBack<IntValueResp>() {
            @Override
            public void onDelivered() {
                if (callback != null) {
                    callback.onDelivered();
                }
            }

            @Override
            public void onSuccess(IntValueResp data) {
                if (callback == null) {
                    return;
                }
                Object valueObj = null;
                if (data != null) {
                    if ("displayConfig".equals(field)) {
                        valueObj = data.displayConfig;
                    }
                }
                T value = convertData(valueObj, targetClass);
                if (value != null) {
                    callback.onSuccess(value);
                } else {
                    callback.onError(FAErrorCodes.BIZ_UNKNOWN_ERROR, "Parse Failed");
                }
            }

            @Override
            public void onError(int code, String msg) {
                if (callback != null) {
                    callback.onError(code, msg);
                }
            }
        });
    }

    private Map<String, Object> buildFileWriteReq(VNFile vnFile, boolean binary) {
        Map<String, Object> req = new HashMap<>();
        if (vnFile != null) {
            req.put("dir", vnFile.getDir());
            req.put("name", vnFile.getName());
            req.put("type", vnFile.getType());
            req.put("size", vnFile.getSize());
            req.put("crc32", vnFile.getCrc32());
            VNFile.PktBean pkt = vnFile.getPkt();
            Map<String, Object> pktMap = new HashMap<>();
            if (pkt != null) {
                pktMap.put("total", pkt.getTotal());
                pktMap.put("cur", pkt.getCur());
                pktMap.put("crc32", pkt.getCrc32());
                if (binary) {
                    pktMap.put("raw", resolvePktBytes(pkt));
                } else {
                    pktMap.put("bytes", resolvePktBytes(pkt));
                }
            } else {
                pktMap.put("total", 1);
                pktMap.put("cur", 1);
                pktMap.put("crc32", 0);
                if (binary) {
                    pktMap.put("raw", new byte[0]);
                } else {
                    pktMap.put("bytes", new byte[0]);
                }
            }
            req.put("pkt", pktMap);
        }
        return req;
    }

    private Map<String, Object> buildFileExistReq(VNFile vnFile) {
        Map<String, Object> req = new HashMap<>();
        if (vnFile == null) {
            return req;
        }
        req.put("dir", vnFile.getDir());
        req.put("name", vnFile.getName());
        req.put("type", vnFile.getType());
        req.put("size", vnFile.getSize());
        req.put("crc32", vnFile.getCrc32());
        return req;
    }

    private byte[] resolvePktBytes(VNFile.PktBean pkt) {
        if (pkt == null) {
            return new byte[0];
        }
        byte[] bytes = pkt.getBytes();
        if (bytes != null) {
            return bytes;
        }
        String raw = pkt.getRaw();
        if (raw == null || raw.length() == 0) {
            return new byte[0];
        }
        try {
            return Base64.decode(raw, Base64.DEFAULT);
        } catch (IllegalArgumentException ignored) {
            return new byte[0];
        }
    }

    private Map<String, Object> normalizeNotification(VNNotificationInfo info, boolean withFullFields, int defaultAction) {
        Map<String, Object> req = new HashMap<>();
        if (info == null) {
            return req;
        }
        req.put("id", normalizeNotificationId(info.getId()));
        if (withFullFields) {
            req.put("type", info.getType());
            req.put("appIdentifier", info.getAppIdentifier());
            req.put("iconBitmap", resolveNotificationIconBytes(info));
            req.put("duration", info.getDuration() == null
                    ? DEFAULT_NOTIFICATION_DURATION : info.getDuration());
        }
        req.put("title", info.getTitle());
        req.put("msg", info.getMsg());
        req.put("level", info.getLevel());
        req.put("action", info.getAction() == null ? defaultAction : info.getAction());
        // SDK v1.8.2 起通知时间参数改为 timeConfig
        req.put("postTime", info.getPostTime());
        Map<String, Object> timeConfigReq = buildTimeConfigReq(info.getTimeConfig());
        if (!timeConfigReq.isEmpty()) {
            req.put("timeConfig", timeConfigReq);
        }
        return req;
    }

    /**
     * 通知 id 归一化：固件只接受非负整数，而微信等应用的通知 id 是 hash 值、经常为负
     * （如 -1554533969），原样下发会被判“参数错误”。这里统一映射为稳定的非负 id，
     * add / update / remove 走同一套映射，保证同一条通知能被正确更新和删除。
     */
    private static int normalizeNotificationId(Integer id) {
        if (id == null) {
            return 0;
        }
        return id < 0 ? (id & 0x7FFFFFFF) : id;
    }

    private byte[] resolveNotificationIconBytes(VNNotificationInfo info) {
        if (info == null) {
            return new byte[0];
        }
        byte[] bytes = info.getIconBytes();
        if (bytes != null) {
            return bytes;
        }
        String base64 = info.getIconBitmap();
        if (base64 == null || base64.length() == 0) {
            return new byte[0];
        }
        try {
            return Base64.decode(base64, Base64.DEFAULT);
        } catch (IllegalArgumentException ignored) {
            return new byte[0];
        }
    }

    private <T> T convertData(Object data, Class<T> targetClass) {
        if (data == null) {
            return null;
        }
        try {
            return GSON.fromJson(GSON.toJson(data), targetClass);
        } catch (Exception ignored) {
            return null;
        }
    }

    private <T> T convertData(Object data, Type targetType) {
        if (data == null) {
            return null;
        }
        try {
            return GSON.fromJson(GSON.toJson(data), targetType);
        } catch (Exception ignored) {
            return null;
        }
    }

    private void handleSystemInd(FABizPayload payload) {
        if (payload == null) {
            return;
        }
        if (!"SystemInd".equals(payload.getBiz())) {
            return;
        }
        for (FASystemIndListener listener : systemIndListeners) {
            listener.onSystemPayload(payload);
        }

        String cmd = payload.getCmd();
        if (cmd == null || cmd.length() == 0) {
            FALog.w(TAG, "ignore SystemInd because cmd is empty");
            return;
        }

        Object data = payload.getData();
        switch (cmd) {
            case "onChargeStateChanged": {
                Integer chargeState = extractIntFromData(data, "chargeState");
                if (chargeState != null) {
                    for (FASystemIndListener listener : systemIndListeners) {
                        listener.onChargeStateChanged(chargeState);
                    }
                }
                return;
            }
            case "onBatteryChanged": {
                Integer battery = extractIntFromData(data, "battery");
                if (battery != null) {
                    for (FASystemIndListener listener : systemIndListeners) {
                        listener.onBatteryChanged(battery);
                    }
                }
                return;
            }
            case "onSysStateChanged": {
                Integer sysState = extractIntFromData(data, "sysState");
                if (sysState != null) {
                    for (FASystemIndListener listener : systemIndListeners) {
                        listener.onSysStateChanged(sysState);
                    }
                }
                return;
            }
            case "onAssistantOpen":
                for (FASystemIndListener listener : systemIndListeners) {
                    listener.onAssistantOpen();
                }
                return;
            case "onAssistantClose":
                for (FASystemIndListener listener : systemIndListeners) {
                    listener.onAssistantClose();
                }
                return;
            case "onKeywordSpotting":
                for (FASystemIndListener listener : systemIndListeners) {
                    listener.onKeywordSpotting();
                }
                return;
            case "onGuideOpen":
                for (FASystemIndListener listener : systemIndListeners) {
                    listener.onGuideOpen();
                }
                return;
            case "onGuideClose":
                for (FASystemIndListener listener : systemIndListeners) {
                    listener.onGuideClose();
                }
                return;
            case "onViewChangedByName": {
                String viewName = extractStringFromData(data, "viewName");
                if (viewName != null && viewName.length() > 0) {
                    int viewId = resolveViewIdByName(viewName.trim().toLowerCase());
                    for (FASystemIndListener listener : systemIndListeners) {
                        listener.onViewChanged(viewId, viewName);
                    }
                }
                return;
            }
            case "onTouchEvent": {
                Integer event = extractIntFromData(data, "event");
                if (event != null) {
                    for (FASystemIndListener listener : systemIndListeners) {
                        listener.onTouchEvent(event);
                    }
                }
                return;
            }
            case "onBrightnessChanged": {
                Integer brightness = extractIntFromData(data, "brightness");
                if (brightness != null) {
                    FALog.i(TAG, "onBrightnessChanged brightness=" + brightness);
                    for (FASystemIndListener listener : systemIndListeners) {
                        listener.onBrightnessChanged(brightness);
                    }
                }
                return;
            }
            case "onAttachmentTypeChanged": {
                Integer attachmentSide = extractIntFromData(data, "attachmentSide");
                Integer attachmentType = extractIntFromData(data, "attachmentType");
                if (attachmentSide != null && attachmentType != null) {
                    FALog.i(TAG, "onAttachmentTypeChanged side=" + attachmentSide + ", type=" + attachmentType);
                    for (FASystemIndListener listener : systemIndListeners) {
                        listener.onAttachmentStateChanged(attachmentSide, attachmentType);
                    }
                }
                return;
            }
            default:
                FALog.i(TAG, "ignore unknown SystemInd cmd=" + cmd + " data=" + String.valueOf(data));
        }
    }

    private Integer extractIntFromData(Object data, String key) {
        if (data == null || key == null || key.length() == 0) {
            return null;
        }
        Object value = extractFieldValue(data, key);
        if (value instanceof Number) {
            return ((Number) value).intValue();
        }
        if (value instanceof String) {
            try {
                return Integer.parseInt((String) value);
            } catch (NumberFormatException ignored) {
                return null;
            }
        }
        return null;
    }

    private String extractStringFromData(Object data, String key) {
        if (data == null || key == null || key.length() == 0) {
            return null;
        }
        Object value = extractFieldValue(data, key);
        return value instanceof String ? (String) value : null;
    }

    private Object extractFieldValue(Object data, String key) {
        if (!(data instanceof Map)) {
            return null;
        }
        return ((Map<?, ?>) data).get(key);
    }

    private int resolveViewIdByName(String pageName) {
        if (pageName == null || pageName.length() == 0) {
            return VNConstant.View.UNKNOWN;
        }
        switch (pageName) {
            case "home":
                return VNConstant.View.HOME;
            case "transcribe":
                return VNConstant.View.TRANSCRIBE;
            case "translate":
                return VNConstant.View.TRANSLATE;
            case "navigation":
                return VNConstant.View.MAP;
            case "prompter":
                return VNConstant.View.PROMPTER;
            case "music":
                return VNConstant.View.MUSIC;
            case "gallery":
                return VNConstant.View.GALLERY;
            case "ai":
                return VNConstant.View.AI;
            case "reader":
                return VNConstant.View.READER;
            case "recorder":
                return 1002;
            default:
                Integer appId = runtime.getAppRegistry().findAppIdByName(pageName);
                return appId != null ? appId : VNConstant.View.UNKNOWN;
        }
    }

    private String resolveViewNameById(int viewId) {
        switch (viewId) {
            case VNConstant.View.HOME:
                return "home";
            case VNConstant.View.TRANSCRIBE:
                return "transcribe";
            case VNConstant.View.TRANSLATE:
                return "translate";
            case VNConstant.View.MAP:
                return "navigation";
            case VNConstant.View.PROMPTER:
                return "prompter";
            case VNConstant.View.MUSIC:
                return "music";
            case VNConstant.View.GALLERY:
                return "gallery";
            case VNConstant.View.AI:
                return "ai";
            case VNConstant.View.READER:
                return "reader";
            case 1002:
                return "recorder";
            default:
                FAH6AppRegistry.RegisteredApp registeredApp = runtime.getAppRegistry().get(viewId);
                if (registeredApp != null && registeredApp.getAppSpec() != null) {
                    return registeredApp.getAppSpec().getName();
                }
                return null;
        }
    }
}
