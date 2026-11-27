[English](../device-api-h3.md) | **简体中文**

# 设备能力-H3

本文档说明 H3 机型下 `DeviceManager` 可用的设备能力。本文档仅列出 H3 实际支持的能力。H3 由 `H3DeviceManagerImpl` 实现，底层直接调用 `VNCommon`。

## 范围说明

- 眼镜侧能力通过 SPP 链路下发。
- H3（`DataPathV2`）不支持悬浮窗助手与 KWS：`openAssistant` / `closeAssistant` / `updateAssistantSttInfo` 等助手接口与 `onAssistantOpen` / `onAssistantClose` 助手回调、`setKeywordSpottingEnabled` 均回调 `VNError.BIZ_UNSUPPORTED`。文本仍可经 `VNCommon.updateSttInfo(View.AI, ...)` 下发到全屏 AI 视图（H3 / H6 均支持）。相关能力见 [设备能力-H6](./device-api-h6.md)。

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

## 显示

| 方法签名 | 用途 |
| --- | --- |
| `void requestCurrentView(VNCommonCallBack<Integer> callback)` | 读取当前设备端 View |
| `void requestSetView(int viewId, VNCommonCallBack<Void> callback)` | 切换设备端 View |
| `void requestClearView(int viewId, VNCommonCallBack<Void> callback)` | 清除指定 View |
| `void requestSetBrightness(int brightness, VNCommonCallBack<Void> callback)` | 设置亮度 |
| `void requestGetBrightness(VNCommonCallBack<Integer> callback)` | 读取亮度 |
| `void requestSetAutoBrightnessEnabled(int enabled, VNCommonCallBack<Void> callback)` | 自动亮度开关 |
| `void requestSetDisplayConfig(DisplayConfig displayConfig, VNCommonCallBack<Void> callback)` | 下发显示配置 |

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
| `void requestSendKeepAlive()` | 发送心跳保活 |
| `void requestSendTouchEvent(int event)` | 发送触摸事件 |

> H3 下 `requestShowProgress` / `requestDismissProgress` 实际复用上传进度浮层（分别调用 `setUploadProgressVisible(1)` / `setUploadProgressVisible(0)`），`opa` 与 `text` 参数不生效。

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
| `void requestFactoryReset(VNCommonCallBack<Void> callback)` | 恢复出厂设置 |
| `void requestUnbind(VNCommonCallBack<Void> callback)` | 设备端解绑 |

## 常量

### 连接阶段

| 常量 | 值 |
| --- | --- |
| `DISCONNECTED` | `0` |
| `CONNECTING` | `1` |
| `CONNECTED` | `2` |
| `BIZ_READY` | `4` |

H3 无独立 `HANDSHAKE_READY` 阶段；握手就绪后直接归为 `BIZ_READY`。

## 相关文件

- [DeviceManager.java](../../app/src/main/java/com/jueyuantech/glasses/device/DeviceManager.java)
- [H3DeviceManagerImpl.java](../../app/src/main/java/com/jueyuantech/glasses/device/H3DeviceManagerImpl.java)
- [设备管理](./device-management.md)
- [设备能力导航](./device-api.md)
