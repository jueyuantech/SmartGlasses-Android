**English** | [简体中文](../zh-CN/scenes/notification.md)

# Notification Push

This document describes the interaction between the app and the remote device in this scene: syncing phone system notifications to the glasses display, covering three operations—**add / update / remove**. The app does not process content; it only wraps the summary fields of the system `StatusBarNotification` into `VNNotificationInfo` and sends it, while the device side handles the actual pop-up, refresh, and dismissal.

## Scene Goal

- **Add**: the phone posts a notification → the glasses pop up the corresponding notification.
- **Remove**: the phone notification is cleared → the glasses dismiss the corresponding notification.
- **Update**: sent through the unified `DeviceManager.requestUpdateNotification`; the notification capture path in this scene does not produce an "update" (see "Device Interaction Entry Points").

## Device Interaction Entry Points

The only device-side entry points are three methods on `DeviceManager`, all of which take a `VNNotificationInfo` and a `VNCommonCallBack<Void>`:

| Operation | Entry method |
| --- | --- |
| Add | `DeviceManager.requestAddNotification(VNNotificationInfo, VNCommonCallBack<Void>)` |
| Update | `DeviceManager.requestUpdateNotification(VNNotificationInfo, VNCommonCallBack<Void>)` |
| Remove | `DeviceManager.requestRemoveNotification(VNNotificationInfo, VNCommonCallBack<Void>)` |

`DeviceManager` routes to the concrete implementation based on `getBoundDeviceModel()` (`getActiveDeviceManagerImpl()` / `ensureDeviceManagerImplByModel()`): H6 → `H6DeviceManagerImpl`, others → `H3DeviceManagerImpl`.

All three methods run `DeviceManager.interceptForH6ScreenOff(...)` before forwarding: when the bound model is H6, the device is connected, and the device is in screen-off state (`VNConstant.SysState.SCREEN_OFF`), the request is intercepted directly, `onError` is called back with the local error code `-10001` (`LOCAL_ERR_DEVICE_SCREEN_OFF`), and nothing is sent to the device.

Phone notifications are captured by `NotificationPushListenerService` (a `NotificationListenerService` subclass, declared in the manifest with `android.permission.BIND_NOTIFICATION_LISTENER_SERVICE`), which wraps the captured notification into `VNNotificationInfo` and calls the entry points above:

- `onNotificationPosted(sbn)`: after checking the push switch and the allowlist, it assembles the fields and calls `requestAddNotification(info, null)`.
- `onNotificationRemoved(sbn)`: after checking the allowlist, it assembles with only `setId(sbn.getId())` and calls `requestRemoveNotification(info, null)`.

> Note: the capture path does not distinguish "add" from "update"—every `onNotificationPosted` is sent as an "add"; `requestUpdateNotification` is called only by the test panel of `NotificationPushConfigActivity` and by `SpeechSceneErrorHelper` (voice-scene error hints), not by the notification capture path.

`HomeService` is a persistent foreground service (`android:foregroundServiceType="connectedDevice"`) used only to keep the device connection's context alive: it listens to connection state via `DeviceManager.addDeviceServiceListener(...)` to refresh the foreground notification, and is not involved in wrapping or forwarding notification content.

The `VNNotificationInfo` that is sent, per this project's actual usage:

| Field | Meaning / Value | Set by the capture path |
| --- | --- | --- |
| `id` | Notification ID, from `sbn.getId()` | Yes |
| `title` | Title, from `Notification.EXTRA_TITLE` | Yes |
| `msg` | Body, from `Notification.EXTRA_TEXT` | Yes |
| `postTime` | Post time (seconds), from `sbn.getPostTime() / 1000` | Yes |
| `timeConfig` | `TimeConfig`, with `time` as `yyyy-MM-dd HH:mm:ss` | Yes |
| `type` | 0=user notification / 1=system notification | Yes (fixed 0) |
| `duration` | 0=persistent waiting to close / 3=auto close | Yes (fixed 3) |
| `action` | 0=close / 1=show / 2=update | No |
| `iconBytes` | H6 icon bytes (`setIconBytes`) | Set in the H6 branch |
| `iconBitmap` | Non-H6 icon Base64 (`setIconBitmap`) | Set in the non-H6 branch |

The icon is obtained via `AppUtil.getAppIcon(context, packageName)` and then encoded per model (see the next section and "H6 vs. H3 Differences").

## H6 Integration

### Key Calls

On H6 it is sent over the `floatair-device` business protocol, with the following path:

```
DeviceManager.requestAddNotification / requestUpdateNotification / requestRemoveNotification
  └─ H6DeviceManagerImpl.addNotification / updateNotification / removeNotification
       └─ h6DeviceApi (FADeviceApiV3Impl).system()  // FASystemRawClient
            └─ requestVoidPayload(appId = 0 (SYSTEM_APP_ID), biz = "Notification", cmd = ...)
```

The three methods in `FASystemRawClient` use the command strings `addNotification` / `updateNotification` / `removeNotification` respectively, with the business domain fixed to `"Notification"` and `appId` set to the system app `0`.

Before sending, `FASystemRawClient` normalizes the fields of `VNNotificationInfo` (`normalizeNotification`) and trims fields per command:

- `addNotification`: `id`, `type`, `appIdentifier`, `iconBitmap` (taken directly from `iconBytes`, or `iconBitmap`'s Base64 decoded to bytes), `duration` (defaults to `DEFAULT_NOTIFICATION_DURATION`), `title`, `msg`, `level`, `action`, `postTime`, `timeConfig`.
- `updateNotification`: `id`, `title`, `msg`, `level`, `action`, `postTime`, `timeConfig`.
- `removeNotification`: only `id`, `action`.

Here `id` is normalized to a non-negative integer by `normalizeNotificationId` (negative IDs are AND'd with `0x7FFFFFFF`), and `add` / `update` / `remove` share the same mapping so the same notification can be updated and removed correctly.

Icon encoding is done in `NotificationPushListenerService` in a per-model branch: on H6 it uses `VNUtils.encodeBmpBytesOTSU(icon, 32, 32, false)` and `setIconBytes(...)`.

### Interaction Sequence

```mermaid
sequenceDiagram
    participant Sys as System notification
    participant LS as NotificationPushListenerService
    participant DM as DeviceManager
    participant H6 as H6DeviceManagerImpl
    participant FA as FASystemRawClient
    participant Dev as H6 glasses

    Note over LS: Add
    Sys->>LS: onNotificationPosted(sbn)
    LS->>LS: isPushEnable() and isPkgAllowed(pkg)
    LS->>LS: assemble VNNotificationInfo
    LS->>LS: encodeBmpBytesOTSU(icon,32,32,false) -> setIconBytes
    LS->>DM: requestAddNotification(info, null)
    DM->>DM: interceptForH6ScreenOff
    DM->>H6: addNotification(info, callback)
    H6->>FA: system().addNotification(info, callback)
    FA->>Dev: biz=Notification, cmd=addNotification
    Dev-->>FA: ACK / NAK
    FA-->>H6: onSuccess / onError
    H6-->>DM: callback passthrough (capture path passes null, not consumed)

    Note over LS: Remove
    Sys->>LS: onNotificationRemoved(sbn)
    LS->>LS: isPkgAllowed(pkg)
    LS->>DM: requestRemoveNotification(setId only, null)
    DM->>H6: removeNotification(info, callback)
    H6->>FA: system().removeNotification(info, callback)
    FA->>Dev: biz=Notification, cmd=removeNotification
    Dev-->>FA: ACK / NAK
```

## H3 Integration

### Key Calls

On H3 it calls VenusSDK's `VNCommon` directly (SPP link), with the following path:

```
DeviceManager.requestAddNotification / requestUpdateNotification / requestRemoveNotification
  └─ H3DeviceManagerImpl.addNotification / updateNotification / removeNotification
       └─ VNCommon.addNotification / updateNotification / removeNotification
```

Icon encoding is likewise done in `NotificationPushListenerService`: on non-H6 it uses `VNUtils.encodeBmpBase64OTSU(icon, 32, 32, false)` and `setIconBitmap(...)`.

### Interaction Sequence

```mermaid
sequenceDiagram
    participant Sys as System notification
    participant LS as NotificationPushListenerService
    participant DM as DeviceManager
    participant H3 as H3DeviceManagerImpl
    participant VN as VNCommon
    participant Dev as H3 glasses

    Note over LS: Add
    Sys->>LS: onNotificationPosted(sbn)
    LS->>LS: isPushEnable() and isPkgAllowed(pkg)
    LS->>LS: assemble VNNotificationInfo
    LS->>LS: encodeBmpBase64OTSU(icon,32,32,false) -> setIconBitmap
    LS->>DM: requestAddNotification(info, null)
    DM->>H3: addNotification(info, callback)
    H3->>VN: VNCommon.addNotification(info, callback)
    VN->>Dev: send add notification
    Dev-->>VN: result
    VN-->>H3: onSuccess / onError

    Note over LS: Remove
    Sys->>LS: onNotificationRemoved(sbn)
    LS->>LS: isPkgAllowed(pkg)
    LS->>DM: requestRemoveNotification(setId only, null)
    DM->>H3: removeNotification(info, callback)
    H3->>VN: VNCommon.removeNotification(info, callback)
    VN->>Dev: send remove notification
    Dev-->>VN: result
```

## H6 vs. H3 Differences

Both **share the same `DeviceManager` entry points** (`requestAddNotification` / `requestUpdateNotification` / `requestRemoveNotification`); all differences occur beneath `DeviceManager`:

| Dimension | H6 | H3 |
| --- | --- | --- |
| Implementation class | `H6DeviceManagerImpl` | `H3DeviceManagerImpl` |
| Underlying channel | `floatair-device` business protocol (`FADeviceApiV3.system()` / `FASystemRawClient`), `biz = "Notification"` | VenusSDK `VNCommon` (SPP link) |
| Command identifier | `addNotification` / `updateNotification` / `removeNotification` | Carried by the corresponding methods inside `VNCommon` |
| Icon carrier | `setIconBytes(VNUtils.encodeBmpBytesOTSU(icon, 32, 32, false))` | `setIconBitmap(VNUtils.encodeBmpBase64OTSU(icon, 32, 32, false))` |
| Screen-off interception | Yes: when H6 is connected and the screen is off, it is intercepted by `interceptForH6ScreenOff`, calling back `onError(-10001)` | No |
| Send field trimming | `FASystemRawClient.normalizeNotification` trims by cmd: `type` / `appIdentifier` / `iconBitmap` / `duration` are carried only by `addNotification`; `postTime` / `timeConfig` are carried by all three commands; `removeNotification` carries only `id` / `action` | Passes `VNNotificationInfo` directly, no extra trimming |

## Minimum Implementation Requirements

- **Grant "notification access"**: `NotificationPushManager.isNotificationListenerEnabled()` checks whether this package is in the enabled-listener list via `NotificationManagerCompat.getEnabledListenerPackages()`; push cannot be turned on without it.
- **The push switch is on**: `NotificationPushManager.isPushEnable()` (reading `MMKV_NOTIFICATION_PUSH_KEY`) is true; otherwise `onNotificationPosted` returns immediately.
- **The package name matches the allowlist**: `isPkgAllowed(packageName)` is true; otherwise nothing is forwarded.
- **The device is connected**: `DeviceManager` has bound a device and the connection succeeded; otherwise the call falls through to a no-op / error callback.
- **`POST_NOTIFICATIONS` permission**: declared in the manifest; the app list is filtered by whether that permission is declared (`NotificationPushManager.initPkgList()`).

## Implementation Reference

The following is app-internal context unrelated to device interaction, retained only to keep the path runnable.

- Capture service declaration ([AndroidManifest.xml](../../app/src/main/AndroidManifest.xml)): `NotificationPushListenerService` (`exported="true"`, `permission="android.permission.BIND_NOTIFICATION_LISTENER_SERVICE"`, `intent-filter` = `android.service.notification.NotificationListenerService`).
- Switch and allowlist ([NotificationPushManager.java](../../app/src/main/java/com/jueyuantech/glasses/NotificationPushManager.java)): `init(context)` does not load data when unauthorized or when the switch is off; `setPushEnable(true)` writes the switch and calls `wakeup()` (disables and re-enables the listener service component to trigger a rebind); the allowlist and frequently used apps are persisted in MMKV.
- Listener disconnect and reconnect: `NotificationPushListenerService.onListenerDisconnected()` calls `requestRebind(...)` on API ≥ N.
- Config and test page ([NotificationPushConfigActivity.java](../../app/src/main/java/com/jueyuantech/glasses/NotificationPushConfigActivity.java)): the switch, app selection, and a test panel controlled by `TestModeGate` (which can call the add/update/remove entry points separately; the default test notification ID is `1234`).
- Persistent foreground service ([HomeService.java](../../app/src/main/java/com/jueyuantech/glasses/HomeService.java)): keeps the connection alive and listens to connection state to refresh the foreground notification.
- Related files:
  - [DeviceManager.java](../../app/src/main/java/com/jueyuantech/glasses/device/DeviceManager.java)
  - [H3DeviceManagerImpl.java](../../app/src/main/java/com/jueyuantech/glasses/device/H3DeviceManagerImpl.java) · [H6DeviceManagerImpl.java](../../app/src/main/java/com/jueyuantech/glasses/device/H6DeviceManagerImpl.java)
  - [NotificationPushListenerService.java](../../app/src/main/java/com/jueyuantech/glasses/NotificationPushListenerService.java)
  - [FASystemRawClient.java](../../floatair-device/src/main/java/com/jytekai/floatair/device/core/FASystemRawClient.java)
