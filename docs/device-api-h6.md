**English** | [简体中文](zh-CN/device-api-h6.md)

# Device Capabilities - H6

This document describes the device capabilities available through `DeviceManager` on the H6 model. H6 is implemented by `H6DeviceManagerImpl`; general system capabilities are sent via `FADeviceApiV3.system()`, and business scene capabilities are provided by `floatair-device`.

## Scope

- Glasses-side capabilities are sent over the SPP link.
- Case-related connection and OTA use BLE GATT.
- H6 supports an in-app business protocol entry point.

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

## View

| Method signature | Purpose |
| --- | --- |
| `void requestCurrentView(VNCommonCallBack<Integer> callback)` | Read the current device-side View |
| `void requestSetView(int viewId, VNCommonCallBack<Void> callback)` | Switch the device-side View |
| `void requestClearView(int viewId, VNCommonCallBack<Void> callback)` | Clear the specified View |

## Display

| Method signature | Purpose |
| --- | --- |
| `void requestSetBrightness(int brightness, VNCommonCallBack<Void> callback)` | Set brightness |
| `void requestGetBrightness(VNCommonCallBack<Integer> callback)` | Read brightness |
| `void requestSetAutoBrightnessEnabled(int enabled, VNCommonCallBack<Void> callback)` | Auto-brightness toggle |
| `void requestSetDisplayConfig(DisplayConfig displayConfig, VNCommonCallBack<Void> callback)` | Send display config |
| `void requestSetDisplayDistance(int distance, VNCommonCallBack<Void> callback)` | Set display distance |
| `void requestSetDisplayDistanceLevel(int level, VNCommonCallBack<Void> callback)` | Set display distance level |
| `void requestSetDisplayPopupDepth(int depth, VNCommonCallBack<Void> callback)` | Set popup depth of field |
| `void requestSetDisplayPosition(int position, VNCommonCallBack<Void> callback)` | Set display position |
| `void requestGetDisplayPosition(VNCommonCallBack<Integer> callback)` | Read display position |
| `void requestSetScreenOnScope(int scope, VNCommonCallBack<Void> callback)` | Set always-on screen scope |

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
| `void requestShowToast(@NonNull String text, @Nullable Integer position, @Nullable Integer duration, VNCommonCallBack<Void> callback)` | Show a Toast on the device side |
| `void requestSendKeepAlive()` | Send a keep-alive heartbeat |
| `void requestSendTouchEvent(int event)` | Send a touch event |

## AI Assistant

| Method signature | Purpose |
| --- | --- |
| `void requestOpenAssistant(VNCommonCallBack<Void> callback)` | Open the AI assistant |
| `void requestCloseAssistant(VNCommonCallBack<Void> callback)` | Close the AI assistant |
| `void requestUpdateAssistantSttInfo(VNSttInfo sttInfo, VNCommonCallBack<Void> callback)` | Update AI assistant caption info |

Related listeners:

- `DeviceAssistantListener.onAssistantOpen()`
- `DeviceAssistantListener.onAssistantClose()`
- `DeviceAssistantListener.onKeywordSpotting()`
- `DeviceUnsolicitedListener.onSttRequest()`

## HomeMenu

| Method signature | Purpose |
| --- | --- |
| `void requestGetHomeMenuConfig(VNCommonCallBack<VNHomeMenuConfig> callback)` | Read the HomeMenu config |
| `void requestSetHomeMenuConfig(VNHomeMenuConfig config, VNCommonCallBack<Void> callback)` | Send the HomeMenu config |

## Gestures and Wake Word

| Method signature | Purpose |
| --- | --- |
| `void requestSetHeadGestureConfig(HeadGestureConfig config, VNCommonCallBack<Void> callback)` | Set head-gesture recognition config (head up / head down) |
| `void requestSetKeywordSpottingEnabled(int enabled, VNCommonCallBack<Void> callback)` | Keyword wake word toggle |
| `void requestGetImuDoubleTapEnabled(VNCommonCallBack<Integer> callback)` | Read the IMU double-tap toggle |
| `void requestSetImuDoubleTapEnabled(int enabled, VNCommonCallBack<Void> callback)` | Set the IMU double-tap toggle |

> Voice wake is based on KWS (keyword spotting): the app controls the toggle via `requestSetKeywordSpottingEnabled`, and **the wake word itself cannot be configured through the interface and requires vendor customization**. This capability is supported on H6.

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
| `void requestRecovery(VNCommonCallBack<Void> callback)` | Enter recovery mode |
| `void requestFactoryReset(VNCommonCallBack<Void> callback)` | Factory reset |
| `void requestUnbind(VNCommonCallBack<Void> callback)` | Unbind on the device side |

## H6 Business Protocol Entry

| Method signature | Purpose |
| --- | --- |
| `FloatairAppHandle registerH6App(FloatairApp app, FloatairAppCallback callback)` | Register an H6 business app |
| `void sendH6BizRequest(int appId, String biz, String cmd, Object data, VNCommonCallBack<FABizPayload> callback)` | Send an H6 business request |
| `void addH6BizPayloadListener(H6BizPayloadListener listener)` | Register a business payload listener |
| `void removeH6BizPayloadListener(H6BizPayloadListener listener)` | Unregister a business payload listener |

The app specs registered by default are defined in `H6DeviceManagerImpl.buildH6AppSpecs()` and include:

- `transcribe`
- `translate`
- `prompter`
- `gallery`
- `imagefusion`
- `recorder`

Apps not on this list (such as `ai` and `nav`) are registered on demand by their respective extension clients before use. Registration directly determines whether business payloads actively reported by the device side can be dispatched to the app: reports whose `appId` is unregistered are dropped, while request-response replies are unaffected. For the registration and dispatch rules of custom apps, see [Custom Scene Development](./scenes/custom-scene-development.md).

For the protocol structure, encoding/decoding, and error codes, see [floatair-device Device Protocol](./floatair-device.md).

## Write-Operation Interception While the Screen Is Off

On the H6 model, when the device is connected and the system state is `VNConstant.SysState.SCREEN_OFF`, `DeviceManager` intercepts write operations locally and callbacks with `LOCAL_ERR_DEVICE_SCREEN_OFF = -10001`. The affected methods include:

- View and display: `requestClearView`, `requestSetBrightness`, `requestSetDisplayConfig`, `requestSetDisplayDistance`, `requestSetDisplayDistanceLevel`, `requestSetDisplayPopupDepth`, `requestSetDisplayPosition`
- System configuration: `requestSetLanguage`, `requestSetAutoBrightnessEnabled`, `requestSetInactivityTimeout`, `requestSetPoweroffTimeout`, `requestSetWearDetectionEnabled`, `requestSetTouchpadEnabled`, `requestSetIdleDetectionEnabled`, `requestSetNotificationEnabled`
- Interaction: `requestSetUploadProgressVisible`, `requestShowProgress`, `requestDismissProgress`, `requestShowToast`, `requestSendKeepAlive`, `requestSendTouchEvent`
- Files: `requestWriteFile`, `requestWriteFileByBinary`, `requestRemoveFile`, `requestClearFolder`
- AI assistant and gestures/wake word: `requestOpenAssistant`, `requestCloseAssistant`, `requestUpdateAssistantSttInfo`, `requestSetHeadGestureConfig`, `requestSetKeywordSpottingEnabled`, `requestSetHomeMenuConfig`, `requestSetImuDoubleTapEnabled`
- Device control and business protocol: `requestReboot`, `requestRecovery`, `requestFactoryReset`, `requestUnbind`, `sendH6BizRequest`

## OTA

OTA is not part of the `requestXxx` family of `DeviceManager`; it is implemented by separate foreground/background components:

- [OTA Direct to Glasses](./scenes/ota-glasses-direct.md)
- [OTA Via the Case](./scenes/ota-glasses-via-case.md)
- [OTA for the Case](./scenes/ota-case.md)

## Constants

### Connection Stage

| Constant | Value |
| --- | --- |
| `DISCONNECTED` | `0` |
| `CONNECTING` | `1` |
| `CONNECTED` | `2` |
| `HANDSHAKE_READY` | `3` |
| `BIZ_READY` | `4` |

### Error Codes

| Constant | Value | Meaning |
| --- | --- | --- |
| `LOCAL_ERR_DEVICE_SCREEN_OFF` | `-10001` | Write operation intercepted locally while the screen is off |
| `FAErrorCodes.LINK_TIMEOUT` | `1001` | Link timeout |
| `FAErrorCodes.LINK_SEND_FAILED` | `1002` | Link send failure |
| `FAErrorCodes.BIZ_TIMEOUT` | `2001` | Business timeout |
| `FAErrorCodes.BIZ_RESPONSE_ERROR` | `2002` | Business response error |
| `FAErrorCodes.BIZ_UNKNOWN_ERROR` | `2003` | Business unknown error |
| `FAErrorCodes.BIZ_UNSUPPORTED` | `2004` | The capability is not supported on the current model |
| `FAErrorCodes.BIZ_NOT_READY` | `2005` | Business not ready |
| `FAErrorCodes.BIZ_GUIDE_STEP_MISMATCH` | `19` | Guide step mismatch |

## Related Files

- [DeviceManager.java](../app/src/main/java/com/jueyuantech/glasses/device/DeviceManager.java)
- [H6DeviceManagerImpl.java](../app/src/main/java/com/jueyuantech/glasses/device/H6DeviceManagerImpl.java)
- [H6ClientProvider.java](../app/src/main/java/com/jueyuantech/glasses/device/H6ClientProvider.java)
- [FADeviceApiV3.java](../floatair-device/src/main/java/com/jytekai/floatair/device/api/FADeviceApiV3.java)
- [Device Management](./device-management.md)
- [Device Capabilities Navigation](./device-api.md)
- [floatair-device Device Protocol](./floatair-device.md)
