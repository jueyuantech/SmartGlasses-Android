[English](../device-api-h6.md) | **简体中文**

# 设备能力-H6

本文档说明 H6 机型下 `DeviceManager` 可用的设备能力。H6 由 `H6DeviceManagerImpl` 实现，通用系统能力经 `FADeviceApiV3.system()` 下发，业务场景能力由 `floatair-device` 承载。

## 范围说明

- 眼镜侧能力通过 SPP 链路下发。
- 眼镜盒相关连接与 OTA 使用 BLE GATT。
- H6 支持应用内业务协议入口。

## 设备信息

| 方法签名 | 用途 |
| --- | --- |
| `void requestSystemStatus(VNCommonCallBack<VNSystemStatus> callback)` | 读取系统状态、电量、充电状态 |
| `void requestSystemConfig(VNCommonCallBack<VNSystemConfig> callback)` | 读取系统配置 |
| `void requestDeviceInfo(VNCommonCallBack<VNDeviceInfo> callback)` | 读取设备信息 |
| `void requestSystemConfigRefresh()` | 触发一次系统配置拉取 |
| `VNSystemConfig getCachedSystemConfig()` | 读取系统配置缓存 |
| `VNDeviceInfo getDeviceInfo()` | 读取设备信息缓存 |
| `void removeDeviceInfo()` | 清除设备信息缓存 |
| `int getSysState()` | 读取系统状态缓存 |
| `int getChargeState()` | 读取充电状态缓存 |
| `int getBattery()` | 读取电量缓存 |
| `boolean isDeviceConnected()` | 是否已连接 |
| `int getCurrentRemoteViewId()` | 当前远端 View Id 缓存 |

## 视图

| 方法签名 | 用途 |
| --- | --- |
| `void requestCurrentView(VNCommonCallBack<Integer> callback)` | 读取当前设备端 View |
| `void requestSetView(int viewId, VNCommonCallBack<Void> callback)` | 切换设备端 View |
| `void requestClearView(int viewId, VNCommonCallBack<Void> callback)` | 清除指定 View |

## 显示

| 方法签名 | 用途 |
| --- | --- |
| `void requestSetBrightness(int brightness, VNCommonCallBack<Void> callback)` | 设置亮度 |
| `void requestGetBrightness(VNCommonCallBack<Integer> callback)` | 读取亮度 |
| `void requestSetAutoBrightnessEnabled(int enabled, VNCommonCallBack<Void> callback)` | 自动亮度开关 |
| `void requestSetDisplayConfig(DisplayConfig displayConfig, VNCommonCallBack<Void> callback)` | 下发显示配置 |
| `void requestSetDisplayDistance(int distance, VNCommonCallBack<Void> callback)` | 设置显示距离 |
| `void requestSetDisplayDistanceLevel(int level, VNCommonCallBack<Void> callback)` | 设置显示距离档位 |
| `void requestSetDisplayPopupDepth(int depth, VNCommonCallBack<Void> callback)` | 设置弹窗景深 |
| `void requestSetDisplayPosition(int position, VNCommonCallBack<Void> callback)` | 设置显示位置 |
| `void requestGetDisplayPosition(VNCommonCallBack<Integer> callback)` | 读取显示位置 |
| `void requestSetScreenOnScope(int scope, VNCommonCallBack<Void> callback)` | 设置屏幕常亮范围 |

## 系统配置

| 方法签名 | 用途 |
| --- | --- |
| `void requestSetLanguage(String language, VNCommonCallBack<Void> callback)` | 设置设备语言 |
| `void requestSetInactivityTimeout(int timeout, VNCommonCallBack<Void> callback)` | 设置无操作息屏超时 |
| `void requestSetPoweroffTimeout(int timeout, VNCommonCallBack<Void> callback)` | 设置自动关机超时 |
| `void requestSetWearDetectionEnabled(int enabled, VNCommonCallBack<Void> callback)` | 佩戴检测开关 |
| `void requestSetTouchpadEnabled(int enabled, VNCommonCallBack<Void> callback)` | 触控板开关 |
| `void requestSetIdleDetectionEnabled(int enabled, VNCommonCallBack<Void> callback)` | 闲置检测开关 |
| `void requestSetNotificationEnabled(int enabled, VNCommonCallBack<Void> callback)` | 通知总开关 |
| `void requestSetSysState(int sysState, VNCommonCallBack<Void> callback)` | 设置设备系统状态 |

> 设备不提供音量控制接口：音量跟随手机（上位机）系统音量（设备作为蓝牙设备）。

## 交互

| 方法签名 | 用途 |
| --- | --- |
| `void requestShowProgress(int opa, @Nullable String text, VNCommonCallBack<Void> callback)` | 显示进度浮层 |
| `void requestDismissProgress(VNCommonCallBack<Void> callback)` | 隐藏进度浮层 |
| `void requestSetUploadProgressVisible(int visible, VNCommonCallBack<Void> callback)` | 上传进度浮层显隐 |
| `void requestShowToast(@NonNull String text, @Nullable Integer position, @Nullable Integer duration, VNCommonCallBack<Void> callback)` | 在设备端显示 Toast |
| `void requestSendKeepAlive()` | 发送心跳保活 |
| `void requestSendTouchEvent(int event)` | 发送触摸事件 |

## AI 助手

| 方法签名 | 用途 |
| --- | --- |
| `void requestOpenAssistant(VNCommonCallBack<Void> callback)` | 打开 AI 助手 |
| `void requestCloseAssistant(VNCommonCallBack<Void> callback)` | 关闭 AI 助手 |
| `void requestUpdateAssistantSttInfo(VNSttInfo sttInfo, VNCommonCallBack<Void> callback)` | 更新 AI 助手字幕信息 |

相关监听：

- `DeviceAssistantListener.onAssistantOpen()`
- `DeviceAssistantListener.onAssistantClose()`
- `DeviceAssistantListener.onKeywordSpotting()`
- `DeviceUnsolicitedListener.onSttRequest()`

## HomeMenu

| 方法签名 | 用途 |
| --- | --- |
| `void requestGetHomeMenuConfig(VNCommonCallBack<VNHomeMenuConfig> callback)` | 读取 HomeMenu 配置 |
| `void requestSetHomeMenuConfig(VNHomeMenuConfig config, VNCommonCallBack<Void> callback)` | 下发 HomeMenu 配置 |

## 动作与唤醒

| 方法签名 | 用途 |
| --- | --- |
| `void requestSetHeadGestureConfig(HeadGestureConfig config, VNCommonCallBack<Void> callback)` | 设置头势识别配置（抬头 / 低头） |
| `void requestSetKeywordSpottingEnabled(int enabled, VNCommonCallBack<Void> callback)` | 关键词唤醒开关 |
| `void requestGetImuDoubleTapEnabled(VNCommonCallBack<Integer> callback)` | 读取 IMU 双击开关 |
| `void requestSetImuDoubleTapEnabled(int enabled, VNCommonCallBack<Void> callback)` | 设置 IMU 双击开关 |

> 语音唤醒基于 KWS（关键词唤醒）：App 侧通过 `requestSetKeywordSpottingEnabled` 控制开关，**唤醒词本身不可通过接口配置，需联系厂商定制**。该能力由 H6 支持。

## 通知

| 方法签名 | 用途 |
| --- | --- |
| `void requestAddNotification(VNNotificationInfo notificationInfo, VNCommonCallBack<Void> callback)` | 新增通知 |
| `void requestUpdateNotification(VNNotificationInfo notificationInfo, VNCommonCallBack<Void> callback)` | 更新通知 |
| `void requestRemoveNotification(VNNotificationInfo notificationInfo, VNCommonCallBack<Void> callback)` | 移除通知 |

## 文件

| 方法签名 | 用途 |
| --- | --- |
| `void requestFileList(VNCommonCallBack<List<VNFile>> callback)` | 列出文件 |
| `void requestFileList(int fileType, VNCommonCallBack<List<VNFile>> callback)` | 按文件类型列出 |
| `void requestFileList(String dir, VNCommonCallBack<List<VNFile>> callback)` | 按目录列出 |
| `void requestRomUsage(VNCommonCallBack<VNRomUsage> callback)` | 读取 ROM 使用情况 |
| `void requestWriteFile(VNFile vnFile, VNCommonCallBack<Void> callback)` | 写入文件 |
| `void requestWriteFileByBinary(VNFile vnFile, VNCommonCallBack<Void> callback)` | 以二进制方式写入文件 |
| `void requestIsFileExist(File file, int vnFileType, VNCommonCallBack<Void> callback)` | 按文件类型判断文件是否存在 |
| `void requestIsFileExist(File file, String dir, VNCommonCallBack<Void> callback)` | 按目录判断文件是否存在 |
| `void requestRemoveFile(VNFile vnFile, VNCommonCallBack<Void> callback)` | 删除文件 |
| `void requestClearFolder(int vnFileType, VNCommonCallBack<Void> callback)` | 按文件类型清空目录 |
| `void requestClearFolder(String dir, VNCommonCallBack<Void> callback)` | 按目录清空 |

文件传输相关场景：

- [相册](./scenes/gallery.md)
- [提词器](./scenes/prompter.md)

## 设备控制

| 方法签名 | 用途 |
| --- | --- |
| `void requestReboot(VNCommonCallBack<Void> callback)` | 重启设备 |
| `void requestRecovery(VNCommonCallBack<Void> callback)` | 进入恢复模式 |
| `void requestFactoryReset(VNCommonCallBack<Void> callback)` | 恢复出厂设置 |
| `void requestUnbind(VNCommonCallBack<Void> callback)` | 设备端解绑 |

## H6 业务协议入口

| 方法签名 | 用途 |
| --- | --- |
| `FloatairAppHandle registerH6App(FloatairApp app, FloatairAppCallback callback)` | 注册 H6 业务应用 |
| `void sendH6BizRequest(int appId, String biz, String cmd, Object data, VNCommonCallBack<FABizPayload> callback)` | 发送 H6 业务请求 |
| `void addH6BizPayloadListener(H6BizPayloadListener listener)` | 注册业务报文监听 |
| `void removeH6BizPayloadListener(H6BizPayloadListener listener)` | 注销业务报文监听 |

默认注册的应用规格见 `H6DeviceManagerImpl.buildH6AppSpecs()`，包括：

- `transcribe`
- `translate`
- `prompter`
- `gallery`
- `imagefusion`
- `recorder`

未列入该清单的应用（如 `ai`、`nav`）由各自的扩展客户端在使用前按需注册。注册直接决定设备端主动上报的业务报文能否分发给 App：未注册 `appId` 的上报会被丢弃，而请求—响应的应答不受影响。自定义应用的注册与分发规则见 [自定义场景开发](./scenes/custom-scene-development.md)。

协议结构、编解码与错误码见 [floatair-device 设备协议](./floatair-device.md)。

## 屏幕关闭写操作拦截

H6 型号下，当设备已连接且系统状态为 `VNConstant.SysState.SCREEN_OFF` 时，`DeviceManager` 会在本地拦截写操作并回调 `LOCAL_ERR_DEVICE_SCREEN_OFF = -10001`。受影响的方法包括：

- 视图与显示：`requestClearView`、`requestSetBrightness`、`requestSetDisplayConfig`、`requestSetDisplayDistance`、`requestSetDisplayDistanceLevel`、`requestSetDisplayPopupDepth`、`requestSetDisplayPosition`
- 系统配置：`requestSetLanguage`、`requestSetAutoBrightnessEnabled`、`requestSetInactivityTimeout`、`requestSetPoweroffTimeout`、`requestSetWearDetectionEnabled`、`requestSetTouchpadEnabled`、`requestSetIdleDetectionEnabled`、`requestSetNotificationEnabled`
- 交互：`requestSetUploadProgressVisible`、`requestShowProgress`、`requestDismissProgress`、`requestShowToast`、`requestSendKeepAlive`、`requestSendTouchEvent`
- 文件：`requestWriteFile`、`requestWriteFileByBinary`、`requestRemoveFile`、`requestClearFolder`
- AI 助手与动作唤醒：`requestOpenAssistant`、`requestCloseAssistant`、`requestUpdateAssistantSttInfo`、`requestSetHeadGestureConfig`、`requestSetKeywordSpottingEnabled`、`requestSetHomeMenuConfig`、`requestSetImuDoubleTapEnabled`
- 设备控制与业务协议：`requestReboot`、`requestRecovery`、`requestFactoryReset`、`requestUnbind`、`sendH6BizRequest`

## OTA

OTA 不属于 `DeviceManager` 的 `requestXxx` 家族，由独立前后台组件实现：

- [OTA 直连眼镜](./scenes/ota-glasses-direct.md)
- [OTA 经眼镜盒](./scenes/ota-glasses-via-case.md)
- [OTA 眼镜盒](./scenes/ota-case.md)

## 常量

### 连接阶段

| 常量 | 值 |
| --- | --- |
| `DISCONNECTED` | `0` |
| `CONNECTING` | `1` |
| `CONNECTED` | `2` |
| `HANDSHAKE_READY` | `3` |
| `BIZ_READY` | `4` |

### 错误码

| 常量 | 值 | 含义 |
| --- | --- | --- |
| `LOCAL_ERR_DEVICE_SCREEN_OFF` | `-10001` | 屏幕关闭时写操作被本地拦截 |
| `FAErrorCodes.LINK_TIMEOUT` | `1001` | 链路超时 |
| `FAErrorCodes.LINK_SEND_FAILED` | `1002` | 链路发送失败 |
| `FAErrorCodes.BIZ_TIMEOUT` | `2001` | 业务超时 |
| `FAErrorCodes.BIZ_RESPONSE_ERROR` | `2002` | 业务响应错误 |
| `FAErrorCodes.BIZ_UNKNOWN_ERROR` | `2003` | 业务未知错误 |
| `FAErrorCodes.BIZ_UNSUPPORTED` | `2004` | 当前型号不支持该能力 |
| `FAErrorCodes.BIZ_NOT_READY` | `2005` | 业务未就绪 |
| `FAErrorCodes.BIZ_GUIDE_STEP_MISMATCH` | `19` | 引导步骤不匹配 |

## 相关文件

- [DeviceManager.java](../../app/src/main/java/com/jueyuantech/glasses/device/DeviceManager.java)
- [H6DeviceManagerImpl.java](../../app/src/main/java/com/jueyuantech/glasses/device/H6DeviceManagerImpl.java)
- [H6ClientProvider.java](../../app/src/main/java/com/jueyuantech/glasses/device/H6ClientProvider.java)
- [FADeviceApiV3.java](../../floatair-device/src/main/java/com/jytekai/floatair/device/api/FADeviceApiV3.java)
- [设备管理](./device-management.md)
- [设备能力导航](./device-api.md)
- [floatair-device 设备协议](./floatair-device.md)
