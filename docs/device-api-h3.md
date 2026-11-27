**English** | [简体中文](zh-CN/device-api-h3.md)

# Device Capabilities - H3

This document describes the device capabilities available through `DeviceManager` on the H3 model. It lists only the capabilities actually supported by H3. H3 is implemented by `H3DeviceManagerImpl`, which calls `VNCommon` directly underneath.

## Scope

- Glasses-side capabilities are sent over the SPP link.
- H3 (`DataPathV2`) does not support the floating-window assistant or KWS: assistant interfaces such as `openAssistant` / `closeAssistant` / `updateAssistantSttInfo`, assistant callbacks `onAssistantOpen` / `onAssistantClose`, and `setKeywordSpottingEnabled` all callback with `VNError.BIZ_UNSUPPORTED`. Text can still be sent to the full-screen AI view via `VNCommon.updateSttInfo(View.AI, ...)` (supported on both H3 and H6). For the related capabilities, see [Device Capabilities - H6](./device-api-h6.md).

## Device Information

| Method signature | Purpose |
| --- | --- |
| `void requestSystemStatus(VNCommonCallBack<VNSystemStatus> callback)` | Read system status, battery, and charging state |
| `void requestSystemConfig(VNCommonCallBack<VNSystemConfig> callback)` | Read system config |
| `void requestDeviceInfo(VNCommonCallBack<VNDeviceInfo> callback)` | Read device info |
| `void requestSystemConfigRefresh()` | Trigger a system config pull |
| `VNSystemConfig getCachedSystemConfig()` | Read cached system config |
| `VNDeviceInfo getDeviceInfo()` | Read cached device info |
| `void removeDeviceInfo()` | Clear cached device info |
| `int getSysState()` | Read cached system state |
| `int getChargeState()` | Read cached charging state |
| `int getBattery()` | Read cached battery level |
| `boolean isDeviceConnected()` | Whether connected |
| `int getCurrentRemoteViewId()` | Cached current remote View Id |

## Display

| Method signature | Purpose |
| --- | --- |
| `void requestCurrentView(VNCommonCallBack<Integer> callback)` | Read the current device-side View |
| `void requestSetView(int viewId, VNCommonCallBack<Void> callback)` | Switch the device-side View |
| `void requestClearView(int viewId, VNCommonCallBack<Void> callback)` | Clear the specified View |
| `void requestSetBrightness(int brightness, VNCommonCallBack<Void> callback)` | Set brightness |
| `void requestGetBrightness(VNCommonCallBack<Integer> callback)` | Read brightness |
| `void requestSetAutoBrightnessEnabled(int enabled, VNCommonCallBack<Void> callback)` | Auto-brightness toggle |
| `void requestSetDisplayConfig(DisplayConfig displayConfig, VNCommonCallBack<Void> callback)` | Send display config |

## System Configuration

| Method signature | Purpose |
| --- | --- |
| `void requestSetLanguage(String language, VNCommonCallBack<Void> callback)` | Set device language |
| `void requestSetInactivityTimeout(int timeout, VNCommonCallBack<Void> callback)` | Set inactivity screen-off timeout |
| `void requestSetPoweroffTimeout(int timeout, VNCommonCallBack<Void> callback)` | Set auto power-off timeout |
| `void requestSetWearDetectionEnabled(int enabled, VNCommonCallBack<Void> callback)` | Wear detection toggle |
| `void requestSetTouchpadEnabled(int enabled, VNCommonCallBack<Void> callback)` | Touchpad toggle |
| `void requestSetIdleDetectionEnabled(int enabled, VNCommonCallBack<Void> callback)` | Idle detection toggle |
| `void requestSetNotificationEnabled(int enabled, VNCommonCallBack<Void> callback)` | Master notification toggle |
| `void requestSetSysState(int sysState, VNCommonCallBack<Void> callback)` | Set device system state |

> The device does not provide a volume-control interface: volume follows the phone (host) system volume (the device acts as a Bluetooth device).

## Interaction

| Method signature | Purpose |
| --- | --- |
| `void requestShowProgress(int opa, @Nullable String text, VNCommonCallBack<Void> callback)` | Show a progress overlay |
| `void requestDismissProgress(VNCommonCallBack<Void> callback)` | Hide the progress overlay |
| `void requestSetUploadProgressVisible(int visible, VNCommonCallBack<Void> callback)` | Toggle upload progress overlay visibility |
| `void requestSendKeepAlive()` | Send a keep-alive heartbeat |
| `void requestSendTouchEvent(int event)` | Send a touch event |

> On H3, `requestShowProgress` / `requestDismissProgress` actually reuse the upload progress overlay (calling `setUploadProgressVisible(1)` / `setUploadProgressVisible(0)` respectively); the `opa` and `text` parameters have no effect.

## Notifications

| Method signature | Purpose |
| --- | --- |
| `void requestAddNotification(VNNotificationInfo notificationInfo, VNCommonCallBack<Void> callback)` | Add a notification |
| `void requestUpdateNotification(VNNotificationInfo notificationInfo, VNCommonCallBack<Void> callback)` | Update a notification |
| `void requestRemoveNotification(VNNotificationInfo notificationInfo, VNCommonCallBack<Void> callback)` | Remove a notification |

## Files

| Method signature | Purpose |
| --- | --- |
| `void requestFileList(VNCommonCallBack<List<VNFile>> callback)` | List files |
| `void requestFileList(int fileType, VNCommonCallBack<List<VNFile>> callback)` | List by file type |
| `void requestFileList(String dir, VNCommonCallBack<List<VNFile>> callback)` | List by directory |
| `void requestRomUsage(VNCommonCallBack<VNRomUsage> callback)` | Read ROM usage |
| `void requestWriteFile(VNFile vnFile, VNCommonCallBack<Void> callback)` | Write a file |
| `void requestWriteFileByBinary(VNFile vnFile, VNCommonCallBack<Void> callback)` | Write a file in binary mode |
| `void requestIsFileExist(File file, int vnFileType, VNCommonCallBack<Void> callback)` | Check whether a file exists by file type |
| `void requestIsFileExist(File file, String dir, VNCommonCallBack<Void> callback)` | Check whether a file exists by directory |
| `void requestRemoveFile(VNFile vnFile, VNCommonCallBack<Void> callback)` | Delete a file |
| `void requestClearFolder(int vnFileType, VNCommonCallBack<Void> callback)` | Clear a folder by file type |
| `void requestClearFolder(String dir, VNCommonCallBack<Void> callback)` | Clear by directory |

Scenes related to file transfer:

- [Gallery](./scenes/gallery.md)
- [Prompter](./scenes/prompter.md)

## Device Control

| Method signature | Purpose |
| --- | --- |
| `void requestReboot(VNCommonCallBack<Void> callback)` | Reboot the device |
| `void requestFactoryReset(VNCommonCallBack<Void> callback)` | Factory reset |
| `void requestUnbind(VNCommonCallBack<Void> callback)` | Unbind on the device side |

## Constants

### Connection Stage

| Constant | Value |
| --- | --- |
| `DISCONNECTED` | `0` |
| `CONNECTING` | `1` |
| `CONNECTED` | `2` |
| `BIZ_READY` | `4` |

H3 has no separate `HANDSHAKE_READY` stage; once the handshake is ready it is classified directly as `BIZ_READY`.

## Related Files

- [DeviceManager.java](../app/src/main/java/com/jueyuantech/glasses/device/DeviceManager.java)
- [H3DeviceManagerImpl.java](../app/src/main/java/com/jueyuantech/glasses/device/H3DeviceManagerImpl.java)
- [Device Management](./device-management.md)
- [Device Capabilities Navigation](./device-api.md)
